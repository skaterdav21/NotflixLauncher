package com.nuvio.tv.core.tmdb

import com.nuvio.tv.data.remote.api.TmdbImage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import android.util.Log
import com.nuvio.tv.data.local.NotflixIntegrationConfig
import com.nuvio.tv.data.remote.api.TmdbApi
import com.nuvio.tv.data.remote.api.TmdbCollectionPart
import com.nuvio.tv.data.remote.api.TmdbDiscoverResult
import com.nuvio.tv.data.remote.api.TmdbEpisode
import com.nuvio.tv.data.remote.api.TmdbPersonCreditCast
import com.nuvio.tv.data.remote.api.TmdbPersonCreditsResponse
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaCastMember
import com.nuvio.tv.domain.model.MetaCompany
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.MetaTrailer
import com.nuvio.tv.domain.model.PersonDetail
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

private const val TAG = "TmdbMetadataService"
internal const val TMDB_TRAILER_FALLBACK_LANGUAGE = "en-US"
internal const val TMDB_SEASON_REQUEST_CONCURRENCY = 4
internal val YOUTUBE_VIDEO_ID_REGEX = Regex("^[a-zA-Z0-9_-]{11}$")
private const val TMDB_TALK_GENRE_ID = 10767
private val TALK_SHOW_HOST_CHARACTER_REGEX = Regex("\\b(co-?)?host(s|ess)?\\b", RegexOption.IGNORE_CASE)

@Singleton
class TmdbMetadataService(
    internal val tmdbApi: TmdbApi,
    internal val ioDispatcher: CoroutineDispatcher,
    private val integrationConfig: NotflixIntegrationConfig
) {
    @Inject
    constructor(tmdbApi: TmdbApi, integrationConfig: NotflixIntegrationConfig) :
        this(tmdbApi, Dispatchers.IO, integrationConfig)

    internal fun tmdbKey(): String = integrationConfig.tmdbApiKey()
    @Volatile private var missingKeyLogged = false
    internal fun tmdbEnabled(): Boolean {
        if (integrationConfig.isTmdbEnabled()) return true
        if (!missingKeyLogged) {
            missingKeyLogged = true
            Log.i(TAG, "TMDB disabled: configure the API key in Settings > Integration > Notflix")
        }
        return false
    }

    // In-memory caches
    private val enrichmentCache = ConcurrentHashMap<String, TmdbEnrichment>()
    private val _enrichmentVersion = MutableStateFlow(0L)
    val enrichmentVersion = _enrichmentVersion.asStateFlow()
    internal val episodeCache = ConcurrentHashMap<String, Map<Pair<Int, Int>, TmdbEpisodeEnrichment>>()
    private val enrichmentInFlight = ConcurrentHashMap<String, CompletableDeferred<TmdbEnrichment?>>()
    internal val episodeInFlight = ConcurrentHashMap<String, CompletableDeferred<Map<Pair<Int, Int>, TmdbEpisodeEnrichment>>>()
    internal val personCache = ConcurrentHashMap<String, PersonDetail>()
    internal val moreLikeThisCache = ConcurrentHashMap<String, List<MetaPreview>>()
    internal val entityHeaderCache = ConcurrentHashMap<String, TmdbEntityHeader>()
    internal val entityRailCache = ConcurrentHashMap<String, List<MetaPreview>>()
    internal val entityBrowseCache = ConcurrentHashMap<String, TmdbEntityBrowseData>()

    /** The original title from an enrichment that is already in memory; TMDB is not asked. */
    fun cachedOriginalTitle(tmdbId: String, contentType: ContentType): String? {
        val prefix = "$tmdbId:${contentType.name}:"
        return enrichmentCache.entries.firstOrNull { it.key.startsWith(prefix) }?.value?.originalTitle
    }

    /**
     * M61: the translated title from an enrichment already in memory, for grids that show a title
     * without ever opening a card (Notflix search). It never issues a request: a miss means the
     * title stays as the addon sent it.
     */
    fun cachedLocalizedTitle(tmdbId: String, contentType: ContentType, language: String): String? =
        cachedEnrichment(tmdbId, contentType, language)?.localizedTitle

    /** A cache miss never turns a restored card or search label into another network request. */
    fun cachedEnrichment(tmdbId: String, contentType: ContentType, language: String): TmdbEnrichment? {
        if (!tmdbEnabled()) return null
        val normalized = normalizeTmdbLanguage(language)
        val cached = enrichmentCache["$tmdbId:${contentType.name}:$normalized"]
        val alternate = when (contentType) {
            ContentType.SERIES -> ContentType.TV
            ContentType.TV -> ContentType.SERIES
            else -> return cached
        }
        return cached ?: enrichmentCache["$tmdbId:${alternate.name}:$normalized"]
    }

    suspend fun fetchEnrichment(
        tmdbId: String,
        contentType: ContentType,
        language: String = "en"
    ): TmdbEnrichment? =
        withContext(ioDispatcher) {
            if (!tmdbEnabled()) return@withContext null
            val normalizedLanguage = normalizeTmdbLanguage(language)
            val cacheKey = "$tmdbId:${contentType.name}:$normalizedLanguage"
            enrichmentCache[cacheKey]?.let { return@withContext it }
            enrichmentInFlight[cacheKey]?.let { return@withContext it.await() }

            val numericId = tmdbId.toIntOrNull() ?: return@withContext null
            val requestDeferred = CompletableDeferred<TmdbEnrichment?>()
            enrichmentInFlight.putIfAbsent(cacheKey, requestDeferred)?.let { existing ->
                return@withContext existing.await()
            }
            val tmdbType = when (contentType) {
                ContentType.SERIES, ContentType.TV -> "tv"
                else -> "movie"
            }

            try {
                val includeImageLanguage = buildString {
                    append(normalizedLanguage.substringBefore("-"))
                    append(",")
                    append(normalizedLanguage)
                    append(",en,null")
                }

                // Fetch details, credits, images, alt titles, and trailers in parallel
                val (details, credits, images, ageRating, altTitles, trailers) = coroutineScope {
                    val detailsDeferred = async {
                        when (tmdbType) {
                            "tv" -> tmdbApi.getTvDetails(numericId, tmdbKey(), normalizedLanguage)
                            else -> tmdbApi.getMovieDetails(numericId, tmdbKey(), normalizedLanguage)
                        }.body()
                    }
                    val creditsDeferred = async {
                        when (tmdbType) {
                            "tv" -> {
                                val aggregate = tmdbApi.getTvAggregateCredits(numericId, tmdbKey(), normalizedLanguage).body()
                                aggregate?.let { mapAggregateCreditsToStandard(it) }
                            }
                            else -> tmdbApi.getMovieCredits(numericId, tmdbKey(), normalizedLanguage).body()
                        }
                    }
                    val imagesDeferred = async {
                        when (tmdbType) {
                            "tv" -> tmdbApi.getTvImages(numericId, tmdbKey(), includeImageLanguage)
                            else -> tmdbApi.getMovieImages(numericId, tmdbKey(), includeImageLanguage)
                        }.body()
                    }
                    val ageRatingDeferred = async {
                        when (tmdbType) {
                            "tv" -> {
                                val ratings = tmdbApi.getTvContentRatings(numericId, tmdbKey()).body()?.results.orEmpty()
                                selectTvAgeRating(ratings, normalizedLanguage)
                            }
                            else -> {
                                val releases = tmdbApi.getMovieReleaseDates(numericId, tmdbKey()).body()?.results.orEmpty()
                                selectMovieAgeRating(releases, normalizedLanguage)
                            }
                        }
                    }
                    val altTitlesDeferred = async {
                        runCatching {
                            val resp = when (tmdbType) {
                                "tv" -> tmdbApi.getTvAlternativeTitles(numericId, tmdbKey()).body()
                                else -> tmdbApi.getMovieAlternativeTitles(numericId, tmdbKey()).body()
                            }
                            (resp?.movieTitles ?: resp?.tvTitles).orEmpty()
                                .mapNotNull { it.title?.trim()?.takeIf(String::isNotBlank) }
                        }.getOrDefault(emptyList())
                    }
                    val trailersDeferred = async {
                        fetchTmdbTrailers(
                            tmdbId = numericId,
                            tmdbType = tmdbType,
                            preferredLanguage = normalizedLanguage
                        )
                    }
                    Sextuple(
                        detailsDeferred.await(),
                        creditsDeferred.await(),
                        imagesDeferred.await(),
                        ageRatingDeferred.await(),
                        altTitlesDeferred.await(),
                        trailersDeferred.await()
                    )
                }

                val needsCastEnglishFallback = !normalizedLanguage.startsWith("en") &&
                    !normalizedLanguage.startsWith("ja") &&
                    !normalizedLanguage.startsWith("ko") &&
                    !normalizedLanguage.startsWith("zh") &&
                    (
                        credits?.cast.orEmpty().any { member ->
                            val name = member.name
                            val original = member.originalName
                            !name.isNullOrBlank() && containsCjkOrHangul(name) && (original.isNullOrBlank() || containsCjkOrHangul(original))
                        } ||
                        credits?.crew.orEmpty().any { member ->
                            val name = member.name
                            val original = member.originalName
                            !name.isNullOrBlank() && containsCjkOrHangul(name) && (original.isNullOrBlank() || containsCjkOrHangul(original))
                        } ||
                        details?.createdBy.orEmpty().any { creatorItem ->
                            val name = creatorItem.name
                            val original = creatorItem.originalName
                            !name.isNullOrBlank() && containsCjkOrHangul(name) && (original.isNullOrBlank() || containsCjkOrHangul(original))
                        }
                    )

                val englishFallbackNames = if (needsCastEnglishFallback) {
                    runCatching {
                        val englishCredits = when (tmdbType) {
                            "tv" -> tmdbApi.getTvAggregateCredits(numericId, tmdbKey(), "en-US").body()?.let { mapAggregateCreditsToStandard(it) }
                            else -> tmdbApi.getMovieCredits(numericId, tmdbKey(), "en-US").body()
                        }
                        val englishTvDetails = if (tmdbType == "tv" && !details?.createdBy.isNullOrEmpty()) {
                            tmdbApi.getTvDetails(numericId, tmdbKey(), "en-US").body()
                        } else null

                        buildMap<Int, String> {
                            englishCredits?.cast?.forEach { member ->
                                val id = member.id
                                val name = member.name?.trim()?.takeIf { it.isNotBlank() }
                                if (id != null && name != null) put(id, name)
                            }
                            englishCredits?.crew?.forEach { member ->
                                val id = member.id
                                val name = member.name?.trim()?.takeIf { it.isNotBlank() }
                                if (id != null && name != null) put(id, name)
                            }
                            englishTvDetails?.createdBy?.forEach { creatorItem ->
                                val id = creatorItem.id
                                val name = creatorItem.name?.trim()?.takeIf { it.isNotBlank() }
                                if (id != null && name != null) put(id, name)
                            }
                        }
                    }.getOrElse {
                        Log.w(TAG, "Failed to fetch English credits fallback for $numericId: ${it.message}")
                        emptyMap()
                    }
                } else {
                    emptyMap()
                }

                val genres = details?.genres?.mapNotNull { genre ->
                    genre.name.trim().takeIf { name -> name.isNotBlank() }
                } ?: emptyList()
                // Beta.4: TMDB leaves the overview empty when it has no translation; show the English
                // one instead of an empty card (titles already fall back the same way).
                val localizedOverview = details?.overview?.takeIf { it.isNotBlank() }
                val description = localizedOverview
                    ?: if (normalizedLanguage.startsWith("en")) null else runCatching {
                        when (tmdbType) {
                            "tv" -> tmdbApi.getTvDetails(numericId, tmdbKey(), "en-US").body()
                            else -> tmdbApi.getMovieDetails(numericId, tmdbKey(), "en-US").body()
                        }?.overview?.takeIf { it.isNotBlank() }
                    }.getOrNull()
                val status = details?.status?.trim()?.takeIf { it.isNotBlank() }
                val releaseInfo = if (tmdbType == "tv") {
                    details?.firstAirDate.yearPart()?.let { startYear ->
                        buildShowYearRange(startYear, details?.lastAirDate.yearPart(), status)
                    }
                } else {
                    details?.releaseDate.yearPart()
                }
                val rating = details?.voteAverage
                val runtime = details?.runtime ?: details?.episodeRunTime?.firstOrNull()
                val countries = details?.productionCountries
                    ?.mapNotNull { it.iso31661?.trim()?.uppercase()?.takeIf { code -> code.isNotBlank() } }
                    ?.takeIf { it.isNotEmpty() }
                    ?: details?.originCountry?.takeIf { it.isNotEmpty() }
                val language = details?.originalLanguage?.takeIf { it.isNotBlank() }
                val rawLocalizedTitle = (details?.title ?: details?.name)?.takeIf { it.isNotBlank() }
                val originalTitle = (details?.originalTitle ?: details?.originalName)
                    ?.trim()?.takeIf { it.isNotBlank() }

                // If TMDB returned the original title because no translation
                // exists for the user's language, treat as no localized title
                // so the caller keeps the addon-provided title instead.
                val droppedUntranslatedTitle = rawLocalizedTitle != null &&
                    originalTitle != null &&
                    rawLocalizedTitle == originalTitle &&
                    !normalizedLanguage.startsWith("en") &&
                    language != null &&
                    !normalizedLanguage.startsWith(language)
                var localizedTitle = if (droppedUntranslatedTitle) null else rawLocalizedTitle
                val isCjkLanguage = normalizedLanguage.startsWith("ja") ||
                    normalizedLanguage.startsWith("ko") ||
                    normalizedLanguage.startsWith("zh")
                if (
                    normalizedLanguage != "en" &&
                    !isCjkLanguage &&
                    containsCjkOrHangul(localizedTitle ?: originalTitle ?: "")
                ) {
                    val englishTitle = runCatching {
                        when (tmdbType) {
                            "tv" -> tmdbApi.getTvDetails(numericId, tmdbKey(), "en").body()
                            else -> tmdbApi.getMovieDetails(numericId, tmdbKey(), "en").body()
                        }?.let { englishDetails ->
                            (englishDetails.title ?: englishDetails.name)
                                ?.trim()
                                ?.takeIf { it.isNotBlank() && !containsCjkOrHangul(it) }
                        }
                    }.getOrNull()
                    localizedTitle = resolveDisplayLabel(
                        localized = rawLocalizedTitle,
                        original = originalTitle,
                        fallbackEnglish = englishTitle,
                        preferredLanguage = normalizedLanguage
                    )
                }
                val productionCompanies = details?.productionCompanies
                    .orEmpty()
                    .mapNotNull { company ->
                        val name = company.name?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                        MetaCompany(
                            name = name,
                            logo = buildImageUrl(company.logoPath, size = "w300"),
                            tmdbId = company.id
                        )
                    }
                val networks = details?.networks
                    .orEmpty()
                    .mapNotNull { network ->
                        val name = network.name?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                        MetaCompany(
                            name = name,
                            logo = buildImageUrl(network.logoPath, size = "w300"),
                            tmdbId = network.id
                        )
                    }
                val poster = buildImageUrl(
                    images?.posters?.let { selectBestLocalizedImagePath(it, normalizedLanguage) }
                        ?: details?.posterPath,
                    size = "w500"
                )
                val backdrop = buildImageUrl(
                    images?.backdrops?.let { selectBestBackdropPath(it, normalizedLanguage) }
                        ?: details?.backdropPath,
                    size = "w1280"
                )

                val collectionId = details?.belongsToCollection?.id
                val collectionName = details?.belongsToCollection?.name

                val logoPath = images?.logos?.let {
                    selectBestLocalizedImagePath(it, normalizedLanguage)
                }

                val logo = buildImageUrl(logoPath, size = "w500")

                val castMembers = credits?.cast
                    .orEmpty()
                    .mapNotNull { member ->
                        val name = resolveDisplayLabel(
                            localized = member.name,
                            original = member.originalName,
                            fallbackEnglish = member.id?.let { englishFallbackNames[it] },
                            preferredLanguage = normalizedLanguage
                        )?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                        MetaCastMember(
                            name = name,
                            character = member.character?.takeIf { it.isNotBlank() },
                            photo = buildImageUrl(member.profilePath, size = "w500"),
                            tmdbId = member.id
                        )
                    }

                val creatorMembers = if (tmdbType == "tv") {
                    details?.createdBy
                        .orEmpty()
                        .mapNotNull { creatorItem ->
                            val tmdbPersonId = creatorItem.id ?: return@mapNotNull null
                            val name = resolveDisplayLabel(
                                localized = creatorItem.name,
                                original = creatorItem.originalName,
                                fallbackEnglish = englishFallbackNames[tmdbPersonId],
                                preferredLanguage = normalizedLanguage
                            )?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                            MetaCastMember(
                                name = name,
                                character = "Creator",
                                photo = buildImageUrl(creatorItem.profilePath, size = "w500"),
                                tmdbId = tmdbPersonId
                            )
                        }
                        .distinctBy { it.tmdbId ?: it.name.lowercase(Locale.US) }
                } else {
                    emptyList()
                }

                val creator = if (tmdbType == "tv") {
                    details?.createdBy
                        .orEmpty()
                        .mapNotNull { creatorItem ->
                            resolveDisplayLabel(
                                localized = creatorItem.name,
                                original = creatorItem.originalName,
                                fallbackEnglish = creatorItem.id?.let { englishFallbackNames[it] },
                                preferredLanguage = normalizedLanguage
                            )?.takeIf { it.isNotBlank() }
                        }
                } else {
                    emptyList()
                }

                val directorCrew = credits?.crew
                    .orEmpty()
                    .filter { it.job.equals("Director", ignoreCase = true) }

                val directorMembers = directorCrew
                    .mapNotNull { member ->
                        val tmdbPersonId = member.id ?: return@mapNotNull null
                        val name = resolveDisplayLabel(
                            localized = member.name,
                            original = member.originalName,
                            fallbackEnglish = englishFallbackNames[tmdbPersonId],
                            preferredLanguage = normalizedLanguage
                        )?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                        MetaCastMember(
                            name = name,
                            character = "Director",
                            photo = buildImageUrl(member.profilePath, size = "w500"),
                            tmdbId = tmdbPersonId
                        )
                    }
                    .distinctBy { it.tmdbId ?: it.name.lowercase(Locale.US) }

                val director = directorCrew
                    .mapNotNull { member ->
                        resolveDisplayLabel(
                            localized = member.name,
                            original = member.originalName,
                            fallbackEnglish = member.id?.let { englishFallbackNames[it] },
                            preferredLanguage = normalizedLanguage
                        )?.takeIf { it.isNotBlank() }
                    }

                val writerCrew = credits?.crew
                    .orEmpty()
                    .filter { crew ->
                        val job = crew.job?.lowercase(Locale.US) ?: ""
                        job.contains("writer") || job.contains("screenplay")
                    }

                val writerMembers = writerCrew
                    .mapNotNull { member ->
                        val tmdbPersonId = member.id ?: return@mapNotNull null
                        val name = resolveDisplayLabel(
                            localized = member.name,
                            original = member.originalName,
                            fallbackEnglish = englishFallbackNames[tmdbPersonId],
                            preferredLanguage = normalizedLanguage
                        )?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                        MetaCastMember(
                            name = name,
                            character = "Writer",
                            photo = buildImageUrl(member.profilePath, size = "w500"),
                            tmdbId = tmdbPersonId
                        )
                    }
                    .distinctBy { it.tmdbId ?: it.name.lowercase(Locale.US) }

                val writer = writerCrew
                    .mapNotNull { member ->
                        resolveDisplayLabel(
                            localized = member.name,
                            original = member.originalName,
                            fallbackEnglish = member.id?.let { englishFallbackNames[it] },
                            preferredLanguage = normalizedLanguage
                        )?.takeIf { it.isNotBlank() }
                    }

                // Only expose either Director or Writer people (prefer Director).
                val hasCreator = creatorMembers.isNotEmpty() || creator.isNotEmpty()
                val hasDirector = directorMembers.isNotEmpty() || director.isNotEmpty()

                val exposedDirectorMembers = when {
                    tmdbType == "tv" && hasCreator -> creatorMembers
                    tmdbType != "tv" && hasDirector -> directorMembers
                    else -> emptyList()
                }
                val exposedWriterMembers = when {
                    tmdbType == "tv" && hasCreator -> emptyList()
                    tmdbType != "tv" && hasDirector -> emptyList()
                    else -> writerMembers
                }

                val exposedDirector = when {
                    tmdbType == "tv" && hasCreator -> creator
                    tmdbType != "tv" && hasDirector -> director
                    else -> emptyList()
                }
                val exposedWriter = when {
                    tmdbType == "tv" && hasCreator -> emptyList()
                    tmdbType != "tv" && hasDirector -> emptyList()
                    else -> writer
                }

                if (
                    genres.isEmpty() && description == null && backdrop == null && logo == null &&
                    poster == null && castMembers.isEmpty() && director.isEmpty() && writer.isEmpty() &&
                    releaseInfo == null && rating == null && runtime == null && countries.isNullOrEmpty() && language == null &&
                    productionCompanies.isEmpty() && networks.isEmpty() && ageRating == null && status == null &&
                    trailers.isEmpty()
                ) {
                    return@withContext null
                }

                val enrichment = TmdbEnrichment(
                    localizedTitle = localizedTitle,
                    description = description,
                    genres = genres,
                    backdrop = backdrop,
                    logo = logo,
                    poster = poster,
                    directorMembers = exposedDirectorMembers,
                    writerMembers = exposedWriterMembers,
                    castMembers = castMembers,
                    releaseInfo = releaseInfo,
                    rating = rating,
                    runtimeMinutes = runtime,
                    director = exposedDirector,
                    writer = exposedWriter,
                    productionCompanies = productionCompanies,
                    networks = networks,
                    ageRating = ageRating,
                    status = status,
                    countries = countries,
                    language = language,
                    collectionId = collectionId,
                    collectionName = collectionName,
                    originalTitle = originalTitle,
                    alternativeTitles = altTitles,
                    trailers = trailers,
                    descriptionTranslated = localizedOverview != null || normalizedLanguage.startsWith("en")
                )
                enrichmentCache[cacheKey] = enrichment
                _enrichmentVersion.update { it + 1 }
                requestDeferred.complete(enrichment)
                enrichment
            } catch (e: CancellationException) {
                requestDeferred.cancel(e)
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to fetch TMDB enrichment: ${e.message}", e)
                requestDeferred.complete(null)
                null
            } finally {
                if (!requestDeferred.isCompleted) {
                    requestDeferred.complete(null)
                }
                enrichmentInFlight.remove(cacheKey, requestDeferred)
            }
        }

    internal val collectionCache = ConcurrentHashMap<String, TmdbMovieCollection>()

    internal fun String?.yearPart(): String? {
        val value = this?.trim()?.takeIf { it.length >= 4 }?.take(4) ?: return null
        return value.takeIf { it.all(Char::isDigit) }
    }

    /**
     * Backdrops in the Hero billboard overlay our own localized logo/title on top, so clean
     * textless artwork (iso6391 == null) looks best, followed by the user's language, before
     * falling back to English or other languages.
     */
    private fun selectBestBackdropPath(
        images: List<TmdbImage>,
        normalizedLanguage: String
    ): String? {
        if (images.isEmpty()) return null
        val languageCode = normalizedLanguage.substringBefore("-")
        val explicitRegion = normalizedLanguage.substringAfter("-", "").uppercase(Locale.US).takeIf { it.length == 2 }
        val regionCode = explicitRegion
            ?: LANGUAGE_DEFAULT_REGION[languageCode]
            ?: DEFAULT_LANGUAGE_REGIONS[languageCode]
        return images
            .sortedWith(
                compareByDescending<TmdbImage> { it.iso6391 == null }
                    .thenByDescending { it.iso6391 == languageCode && it.iso31661 == regionCode }
                    .thenByDescending { it.iso6391 == languageCode && it.iso31661 == null }
                    .thenByDescending { it.iso6391 == languageCode }
                    .thenByDescending { it.iso6391 == "en" }
            )
            .firstOrNull()
            ?.filePath
    }

    companion object {
        internal val DEFAULT_LANGUAGE_REGIONS = mapOf(
            "pt" to "PT",
            "es" to "ES"
        )
        internal const val ENTITY_RAIL_MAX_ITEMS = 20
        internal const val TOP_RATED_VOTE_COUNT_FLOOR = 200
    }
}

private data class Sextuple<A, B, C, D, E, F>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D,
    val fifth: E,
    val sixth: F
)

// Fallback regions for language codes that don't carry a region tag (e.g. "fr"
// instead of "fr-FR"). Without this, non-hyphenated locales fall straight through
// to the US/GB defaults in preferredRegions and users see American ratings.
internal val LANGUAGE_DEFAULT_REGION: Map<String, String> = mapOf(
    "ar" to "SA", "bg" to "BG", "bs" to "BA", "cs" to "CZ", "da" to "DK",
    "de" to "DE", "el" to "GR", "es" to "ES", "et" to "EE", "fi" to "FI",
    "fr" to "FR", "he" to "IL", "hi" to "IN", "hr" to "HR", "hu" to "HU",
    "id" to "ID", "it" to "IT", "ja" to "JP", "ko" to "KR", "lt" to "LT",
    "lv" to "LV", "nl" to "NL", "no" to "NO", "pl" to "PL", "pt" to "PT",
    "ro" to "RO", "ru" to "RU", "sk" to "SK", "sl" to "SI", "sr" to "RS",
    "sv" to "SE", "th" to "TH", "tr" to "TR", "uk" to "UA", "vi" to "VN",
    "zh" to "CN"
)

private fun preferredRegions(normalizedLanguage: String): List<String> {
    val languageCode = normalizedLanguage.substringBefore("-").lowercase(Locale.US)
    val fromLanguage = normalizedLanguage.substringAfter("-", "").uppercase(Locale.US).takeIf { it.length == 2 }
        ?: LANGUAGE_DEFAULT_REGION[languageCode]
    return buildList {
        if (!fromLanguage.isNullOrBlank()) add(fromLanguage)
        add("US")
        add("GB")
    }.distinct()
}

internal fun selectMovieAgeRating(
    countries: List<com.nuvio.tv.data.remote.api.TmdbMovieReleaseDateCountry>,
    normalizedLanguage: String
): String? {
    val preferred = preferredRegions(normalizedLanguage)
    val byRegion = countries.associateBy { it.iso31661?.uppercase(Locale.US) }
    preferred.forEach { region ->
        val regionRatings = byRegion[region]?.releaseDates.orEmpty().map { it.certification }
        val rating = strictestAgeRating(regionRatings)
            ?: regionRatings.mapNotNull { it?.trim() }.firstOrNull { it.isNotBlank() }
        if (!rating.isNullOrBlank()) return rating
    }
    // M68: none of the preferred countries has a certificate; use the strictest of all the rest
    // instead of whichever happens to come first. An unknown label never beats a known one.
    return strictestAgeRating(
        countries.flatMap { country -> country.releaseDates.orEmpty().map { it.certification } }
    )
}

internal fun selectTvAgeRating(
    ratings: List<com.nuvio.tv.data.remote.api.TmdbTvContentRatingItem>,
    normalizedLanguage: String
): String? {
    val preferred = preferredRegions(normalizedLanguage)
    val byRegion = ratings.associateBy { it.iso31661?.uppercase(Locale.US) }
    preferred.forEach { region ->
        val rating = byRegion[region]?.rating?.trim()
        if (!rating.isNullOrBlank()) return rating
    }
    // M68: same rule as movies for the remaining countries.
    return strictestAgeRating(ratings.map { it.rating })
}

/** The raw label whose level is the strictest; unrecognized labels are ignored. */
private fun strictestAgeRating(candidates: List<String?>): String? =
    candidates
        .mapNotNull { raw -> raw?.trim()?.takeIf { it.isNotBlank() } }
        .mapNotNull { raw -> com.nuvio.tv.core.profile.ageLevelOf(raw)?.let { raw to it } }
        .maxByOrNull { it.second.ordinal }
        ?.first

internal fun TmdbEpisode.toEnrichment(seasonPoster: String?): TmdbEpisodeEnrichment {
    val title = name?.takeIf { it.isNotBlank() }
    val overview = overview?.takeIf { it.isNotBlank() }
    val thumbnail = stillPath?.takeIf { it.isNotBlank() }?.let { "https://image.tmdb.org/t/p/w500$it" }
    val airDate = airDate?.takeIf { it.isNotBlank() }
    return TmdbEpisodeEnrichment(
        title = title,
        overview = overview,
        thumbnail = thumbnail,
        airDate = airDate,
        runtimeMinutes = runtime,
        seasonPoster = seasonPoster,
        voteAverage = voteAverage?.takeIf { it > 0.0 && (voteCount == null || voteCount > 0) }
    )
}

internal fun discoverResultsContainCjkTitles(results: List<TmdbDiscoverResult>): Boolean {
    return results.any { result ->
        containsCjkOrHangul(result.title ?: result.name ?: return@any false)
    }
}

internal fun englishDiscoverTitlesById(results: List<TmdbDiscoverResult>): Map<Int, String> {
    val titles = LinkedHashMap<Int, String>()
    results.forEach { result ->
        val text = result.title?.trim()?.takeIf { it.isNotBlank() }
            ?: result.name?.trim()?.takeIf { it.isNotBlank() }
            ?: return@forEach
        if (!containsCjkOrHangul(text)) {
            titles.putIfAbsent(result.id, text)
        }
    }
    return titles
}

internal fun personCreditsContainCjkTitles(credits: TmdbPersonCreditsResponse?): Boolean {
    if (credits == null) return false
    return credits.cast.orEmpty().any { containsCjkOrHangul(it.title ?: it.name ?: return@any false) } ||
        credits.crew.orEmpty().any { containsCjkOrHangul(it.title ?: it.name ?: return@any false) }
}

internal fun englishCreditTitlesById(credits: TmdbPersonCreditsResponse?): Map<Int, String> {
    if (credits == null) return emptyMap()
    val titles = LinkedHashMap<Int, String>()
    fun putTitle(id: Int, title: String?, name: String?) {
        val text = title?.trim()?.takeIf { it.isNotBlank() }
            ?: name?.trim()?.takeIf { it.isNotBlank() }
            ?: return
        if (!containsCjkOrHangul(text)) {
            titles.putIfAbsent(id, text)
        }
    }
    credits.cast.orEmpty().forEach { putTitle(it.id, it.title, it.name) }
    credits.crew.orEmpty().forEach { putTitle(it.id, it.title, it.name) }
    return titles
}

internal fun TmdbPersonCreditCast.isTalkShowGuestAppearance(): Boolean {
    if (genreIds.orEmpty().none { it == TMDB_TALK_GENRE_ID }) return false
    return character?.let { TALK_SHOW_HOST_CHARACTER_REGEX.containsMatchIn(it) } != true
}

internal fun collectionPartsContainCjkTitles(parts: List<TmdbCollectionPart>): Boolean {
    return parts.any { containsCjkOrHangul(it.title ?: return@any false) }
}

internal fun englishCollectionTitlesById(parts: List<TmdbCollectionPart>): Map<Int, String> {
    val titles = LinkedHashMap<Int, String>()
    parts.forEach { part ->
        val text = part.title?.trim()?.takeIf { it.isNotBlank() } ?: return@forEach
        if (!containsCjkOrHangul(text)) {
            titles.putIfAbsent(part.id, text)
        }
    }
    return titles
}

internal fun containsCjkOrHangul(text: String): Boolean {
    return text.any { ch ->
        ch in '\u3040'..'\u30FF' ||  // Hiragana + Katakana
        ch in '\u4E00'..'\u9FFF' ||  // CJK Unified Ideographs
        ch in '\u3400'..'\u4DBF' ||  // CJK Extension A
        ch in '\uAC00'..'\uD7AF' ||  // Hangul Syllables
        ch in '\u1100'..'\u11FF' ||  // Hangul Jamo
        ch in '\u3130'..'\u318F'     // Hangul Compatibility Jamo
    }
}

internal fun resolveDisplayLabel(
    localized: String?,
    original: String?,
    fallbackEnglish: String? = null,
    preferredLanguage: String
): String? {
    val name = localized?.trim()?.takeIf { it.isNotBlank() }
    val originalLabel = original?.trim()?.takeIf { it.isNotBlank() }
    val fallback = fallbackEnglish?.trim()?.takeIf { it.isNotBlank() }

    if (name == null) return originalLabel ?: fallback
    val lang = preferredLanguage.lowercase(Locale.US)

    // User explicitly prefers CJK / Hangul
    if (lang.startsWith("ja") || lang.startsWith("ko") || lang.startsWith("zh")) {
        return name
    }

    // If already Latin or non-CJK script, keep localized label
    if (!containsCjkOrHangul(name)) {
        return name
    }

    // Label is CJK/Hangul: if original is Latin (Romaji/stage name), use it
    if (originalLabel != null && !containsCjkOrHangul(originalLabel)) {
        return originalLabel
    }

    // If English fallback exists and is Latin / non-CJK, prefer it
    if (fallback != null && !containsCjkOrHangul(fallback)) {
        return fallback
    }

    // Otherwise fallback to whatever non-null exists
    return fallback ?: originalLabel ?: name
}
