package com.nuvio.tv.core.tmdb

import android.content.Context
import com.nuvio.tv.R
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.data.local.NotflixIntegrationConfig
import com.nuvio.tv.data.local.TmdbSettingsDataStore
import com.nuvio.tv.data.remote.api.TmdbApi
import com.nuvio.tv.data.remote.api.TmdbCollectionSearchResult
import com.nuvio.tv.data.remote.api.TmdbCompanySearchResult
import com.nuvio.tv.data.remote.api.TmdbDetailsResponse
import com.nuvio.tv.data.remote.api.TmdbDiscoverResult
import com.nuvio.tv.data.remote.api.TmdbListItem
import com.nuvio.tv.data.remote.api.TmdbPersonCreditCast
import com.nuvio.tv.data.remote.api.TmdbPersonCreditCrew
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.RatingSource
import com.nuvio.tv.domain.model.TmdbCollectionMediaType
import com.nuvio.tv.domain.model.TmdbCollectionFilters
import com.nuvio.tv.domain.model.TmdbCollectionSort
import com.nuvio.tv.domain.model.TmdbCollectionSource
import com.nuvio.tv.domain.model.TmdbCollectionSourceType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import dagger.hilt.android.qualifiers.ApplicationContext

/** M68: minimum size of a certificate-filtered KIDS row before it is completed. */
private const val CERTIFIED_ROW_MIN = 20
private const val CERTIFIED_FALLBACK_COUNTRY = "US"
private const val CERTIFIED_FALLBACK_RATING = "G"

data class TmdbSourceImportMetadata(
    val title: String? = null,
    val coverImageUrl: String? = null
)

private const val IDS_PAGE = 20
private const val IDS_AT_ONCE = 4

@Singleton
class TmdbCollectionSourceResolver @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val tmdbApi: TmdbApi,
    private val tmdbSettingsDataStore: TmdbSettingsDataStore,
    private val integrationConfig: NotflixIntegrationConfig
) {
    private fun string(resId: Int): String = appContext.getString(resId)
    private fun tmdbKey(): String = integrationConfig.tmdbApiKey()
    private fun tmdbError(): String = string(R.string.notflix_provider_tmdb_missing)

    fun resolve(source: TmdbCollectionSource, page: Int = 1): Flow<NetworkResult<CatalogRow>> = flow {
        emit(NetworkResult.Loading)
        if (!integrationConfig.isTmdbEnabled()) {
            emit(NetworkResult.Error(tmdbError()))
            return@flow
        }
        val result = runCatching {
            withContext(Dispatchers.IO) {
                val rawLanguage = tmdbSettingsDataStore.settings.first().language
                val language = when (rawLanguage.trim().replace('_', '-').lowercase()) {
                    "es" -> "es-ES"
                    "es-419" -> "es-MX"
                    "pt-br" -> "pt-BR"
                    "pt" -> "pt-PT"
                    "fr" -> "fr-FR"
                    "de" -> "de-DE"
                    "it" -> "it-IT"
                    else -> rawLanguage
                }
                if (source.ids.isNotEmpty()) return@withContext resolveIds(source, language, page)
                when (source.sourceType) {
                    TmdbCollectionSourceType.LIST -> resolveList(source, language, page)
                    TmdbCollectionSourceType.COLLECTION -> resolveCollection(source, language)
                    TmdbCollectionSourceType.PERSON,
                    TmdbCollectionSourceType.DIRECTOR -> resolvePersonCredits(source, language)
                    TmdbCollectionSourceType.COMPANY,
                    TmdbCollectionSourceType.NETWORK,
                    TmdbCollectionSourceType.DISCOVER -> resolveDiscover(source, language, page)
                }
            }
        }
        result.fold(
            onSuccess = { emit(NetworkResult.Success(it)) },
            onFailure = {
                if (it is CancellationException) throw it
                emit(NetworkResult.Error(it.message ?: string(R.string.tmdb_error_load_source)))
            }
        )
    }

    suspend fun searchCompanies(query: String): List<TmdbCompanySearchResult> = withContext(Dispatchers.IO) {
        if (query.isBlank() || !integrationConfig.isTmdbEnabled()) return@withContext emptyList()
        tmdbApi.searchCompanies(tmdbKey(), query.trim()).body()?.results.orEmpty()
    }

    suspend fun searchCollections(query: String): List<TmdbCollectionSearchResult> = withContext(Dispatchers.IO) {
        if (query.isBlank() || !integrationConfig.isTmdbEnabled()) return@withContext emptyList()
        val language = tmdbSettingsDataStore.settings.first().language
        tmdbApi.searchCollections(tmdbKey(), query.trim(), language).body()?.results.orEmpty()
    }

    suspend fun listImportMetadata(id: Int): TmdbSourceImportMetadata = withContext(Dispatchers.IO) {
        if (!integrationConfig.isTmdbEnabled()) error(tmdbError())
        val language = tmdbSettingsDataStore.settings.first().language
        val body = tmdbApi.getListDetails(id, tmdbKey(), language, 1).body()
            ?: error(string(R.string.tmdb_error_list_not_found))
        TmdbSourceImportMetadata(
            title = body.name?.takeIf { it.isNotBlank() }
        )
    }

    suspend fun collectionImportMetadata(id: Int): TmdbSourceImportMetadata = withContext(Dispatchers.IO) {
        if (!integrationConfig.isTmdbEnabled()) error(tmdbError())
        val language = tmdbSettingsDataStore.settings.first().language
        val body = tmdbApi.getCollectionDetails(id, tmdbKey(), language).body()
            ?: error(string(R.string.tmdb_error_collection_not_found))
        TmdbSourceImportMetadata(
            title = body.name?.takeIf { it.isNotBlank() },
            coverImageUrl = imageUrl(body.posterPath, "w500") ?: imageUrl(body.backdropPath, "w1280")
        )
    }

    suspend fun companyImportMetadata(id: Int): TmdbSourceImportMetadata = withContext(Dispatchers.IO) {
        if (!integrationConfig.isTmdbEnabled()) error(tmdbError())
        val body = tmdbApi.getCompanyDetails(id, tmdbKey()).body()
            ?: error(string(R.string.tmdb_error_company_not_found))
        TmdbSourceImportMetadata(
            title = body.name?.takeIf { it.isNotBlank() },
            coverImageUrl = imageUrl(body.logoPath, "w500")
        )
    }

    suspend fun networkImportMetadata(id: Int): TmdbSourceImportMetadata = withContext(Dispatchers.IO) {
        if (!integrationConfig.isTmdbEnabled()) error(tmdbError())
        val body = tmdbApi.getNetworkDetails(id, tmdbKey()).body()
            ?: error(string(R.string.tmdb_error_network_not_found))
        TmdbSourceImportMetadata(
            title = body.name?.takeIf { it.isNotBlank() },
            coverImageUrl = imageUrl(body.logoPath, "w500")
        )
    }

    suspend fun personImportMetadata(id: Int): TmdbSourceImportMetadata = withContext(Dispatchers.IO) {
        if (!integrationConfig.isTmdbEnabled()) error(tmdbError())
        val language = tmdbSettingsDataStore.settings.first().language
        val body = tmdbApi.getPersonDetails(id, tmdbKey(), language).body()
            ?: error(string(R.string.tmdb_error_person_not_found))
        TmdbSourceImportMetadata(
            title = body.name?.takeIf { it.isNotBlank() },
            coverImageUrl = imageUrl(body.profilePath, "w500")
        )
    }

    suspend fun searchKeywords(query: String): Map<Int, String> = withContext(Dispatchers.IO) {
        if (query.isBlank() || !integrationConfig.isTmdbEnabled()) return@withContext emptyMap()
        tmdbApi.searchKeywords(tmdbKey(), query.trim()).body()?.results.orEmpty()
            .mapNotNull { result ->
                val name = result.name?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                result.id to name
            }
            .toMap()
    }

    suspend fun genres(mediaType: TmdbCollectionMediaType): Map<Int, String> = withContext(Dispatchers.IO) {
        if (!integrationConfig.isTmdbEnabled()) return@withContext emptyMap()
        val language = tmdbSettingsDataStore.settings.first().language
        val response = when (mediaType) {
            TmdbCollectionMediaType.MOVIE -> tmdbApi.getMovieGenres(tmdbKey(), language)
            TmdbCollectionMediaType.TV -> tmdbApi.getTvGenres(tmdbKey(), language)
        }
        response.body()?.genres.orEmpty().associate { it.id to it.name }
    }

    fun parseTmdbId(input: String): Int? {
        val trimmed = input.trim()
        trimmed.toIntOrNull()?.let { return it }
        return Regex("""(?:list|collection|company|network|person)/(\d+)""")
            .find(trimmed)
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
            ?: Regex("""[?&]id=(\d+)""")
                .find(trimmed)
                ?.groupValues
                ?.getOrNull(1)
                ?.toIntOrNull()
    }

    private suspend fun resolveList(source: TmdbCollectionSource, language: String, page: Int): CatalogRow {
        val id = source.tmdbId ?: error(string(R.string.tmdb_error_missing_list_id))
        val body = tmdbApi.getListDetails(id, tmdbKey(), language, page).body()
            ?: error(string(R.string.tmdb_error_list_not_found))
        val items = body.items.orEmpty()
            .mapNotNull { it.toPreview() }
            .sortedFor(source.sortBy)
            .distinctBy { "${it.apiType}:${it.id}" }
        return row(
            source = source.copy(title = source.title.ifBlank { body.name ?: string(R.string.collections_editor_tmdb_default_list) }),
            page = body.page ?: page,
            hasMore = (body.page ?: page) < (body.totalPages ?: page),
            items = items
        )
    }

    private suspend fun resolveCollection(source: TmdbCollectionSource, language: String): CatalogRow {
        val id = source.tmdbId ?: error(string(R.string.tmdb_error_missing_collection_id))
        val body = tmdbApi.getCollectionDetails(id, tmdbKey(), language).body()
            ?: error(string(R.string.tmdb_error_collection_not_found))
        val items = body.parts.orEmpty()
            .mapNotNull {
                val title = it.title?.takeIf { value -> value.isNotBlank() } ?: return@mapNotNull null
                MetaPreview(
                    id = "tmdb:${it.id}",
                    type = ContentType.MOVIE,
                    rawType = "movie",
                    name = title,
                    poster = imageUrl(it.posterPath, "w500") ?: imageUrl(it.backdropPath, "w780"),
                    posterShape = PosterShape.POSTER,
                    background = imageUrl(it.backdropPath, "w1280"),
                    logo = null,
                    description = it.overview?.takeIf { value -> value.isNotBlank() },
                    releaseInfo = it.releaseDate?.take(4),
                    released = it.releaseDate?.takeIf { value -> value.isNotBlank() },
                    imdbRating = it.voteAverage?.toFloat(),
                    ratingSource = RatingSource.TMDB,
                    voteCount = it.voteCount,
                    genres = emptyList()
                )
            }
            .sortedFor(source.sortBy)
        return row(
            source = source.copy(title = source.title.ifBlank { body.name ?: string(R.string.collections_editor_tmdb_collection) }),
            page = 1,
            hasMore = false,
            items = items
        )
    }

    private suspend fun resolvePersonCredits(source: TmdbCollectionSource, language: String): CatalogRow {
        val id = source.tmdbId ?: error(string(R.string.tmdb_error_missing_person_id))
        val body = tmdbApi.getPersonCombinedCredits(id, tmdbKey(), language).body()
            ?: error(string(R.string.tmdb_error_person_credits_not_found))
        val items = when (source.sourceType) {
            TmdbCollectionSourceType.DIRECTOR -> body.crew.orEmpty()
                .filter { it.job.equals("Director", ignoreCase = true) }
                .mapNotNull { it.toPreview(source.mediaType) }
            else -> body.cast.orEmpty().mapNotNull { it.toPreview(source.mediaType) }
        }
            .distinctBy { "${it.apiType}:${it.id}" }
            .sortedFor(source.sortBy)
        return row(
            source = source,
            page = 1,
            hasMore = false,
            items = items
        )
    }

    private suspend fun resolveDiscover(source: TmdbCollectionSource, language: String, page: Int): CatalogRow {
        val mediaType = if (source.sourceType == TmdbCollectionSourceType.NETWORK) {
            TmdbCollectionMediaType.TV
        } else {
            source.mediaType
        }
        val filters = source.filters
        val today = LocalDate.now().toString()
        val response = when (mediaType) {
            TmdbCollectionMediaType.MOVIE -> tmdbApi.discoverMovies(
                apiKey = tmdbKey(),
                language = language,
                page = page,
                sortBy = movieSort(source.sortBy),
                withCompanies = when (source.sourceType) {
                    TmdbCollectionSourceType.COMPANY -> source.tmdbId?.toString()
                    else -> filters.withCompanies
                },
                releaseDateLte = filters.releaseDateLte,
                voteCountGte = filters.voteCountGte,
                withGenres = filters.withGenres,
                releaseDateGte = filters.releaseDateGte,
                voteAverageGte = filters.voteAverageGte,
                voteAverageLte = filters.voteAverageLte,
                withOriginalLanguage = filters.withOriginalLanguage,
                withOriginCountry = filters.withOriginCountry,
                withKeywords = filters.withKeywords,
                withoutKeywords = filters.withoutKeywords,
                year = filters.year,
                watchRegion = if (!filters.withWatchProviders.isNullOrBlank() || !filters.withoutWatchProviders.isNullOrBlank()) {
                    filters.watchRegion?.takeIf { it.isNotBlank() } ?: "US"
                } else null,
                withWatchProviders = filters.withWatchProviders,
                withWatchMonetizationTypes = if (!filters.withWatchProviders.isNullOrBlank()) "flatrate|free|ads|rent|buy" else null,
                withoutCompanies = filters.withoutCompanies,
                withoutGenres = filters.withoutGenres,
                withoutWatchProviders = filters.withoutWatchProviders,
                voteCountLte = filters.voteCountLte,
                // M68: certified rows ask TMDB to filter by age on its side.
                withRuntimeLte = filters.withRuntimeLte ?: filters.runtimeLte,
                withRuntimeGte = filters.withRuntimeGte ?: filters.runtimeGte,
                certificationCountry = filters.certificationCountry,
                certification = filters.certification,
                certificationLte = filters.certificationLte,
                includeAdult = false
            ).body()
            TmdbCollectionMediaType.TV -> tmdbApi.discoverTv(
                apiKey = tmdbKey(),
                language = language,
                page = page,
                sortBy = tvSort(source.sortBy),
                withCompanies = when (source.sourceType) {
                    TmdbCollectionSourceType.COMPANY -> source.tmdbId?.toString()
                    else -> filters.withCompanies
                },
                withNetworks = when (source.sourceType) {
                    TmdbCollectionSourceType.NETWORK -> source.tmdbId?.toString()
                    else -> filters.withNetworks
                },
                firstAirDateLte = filters.releaseDateLte ?: if (source.sourceType == TmdbCollectionSourceType.NETWORK) today else null,
                withStatus = if (source.sourceType == TmdbCollectionSourceType.NETWORK) "0|3|4" else filters.withStatus,
                voteCountGte = filters.voteCountGte,
                withGenres = filters.withGenres,
                firstAirDateGte = filters.releaseDateGte,
                voteAverageGte = filters.voteAverageGte,
                voteAverageLte = filters.voteAverageLte,
                withOriginalLanguage = filters.withOriginalLanguage,
                withOriginCountry = filters.withOriginCountry,
                withKeywords = filters.withKeywords,
                withoutKeywords = filters.withoutKeywords,
                firstAirDateYear = filters.year,
                watchRegion = if (!filters.withWatchProviders.isNullOrBlank() || !filters.withoutWatchProviders.isNullOrBlank()) {
                    filters.watchRegion?.takeIf { it.isNotBlank() } ?: "US"
                } else null,
                withWatchProviders = filters.withWatchProviders,
                withWatchMonetizationTypes = if (!filters.withWatchProviders.isNullOrBlank()) "flatrate|free|ads|rent|buy" else null,
                withoutCompanies = filters.withoutCompanies,
                withoutGenres = filters.withoutGenres,
                withoutWatchProviders = filters.withoutWatchProviders,
                voteCountLte = filters.voteCountLte,
                withRuntimeLte = filters.withRuntimeLte,
                withRuntimeGte = filters.withRuntimeGte,
                certificationCountry = filters.certificationCountry,
                certificationLte = filters.certificationLte,
                withType = filters.withType
            ).body()
        } ?: error(string(R.string.tmdb_error_discover_no_data))
        val certifiedTp = mediaType == TmdbCollectionMediaType.MOVIE &&
            isCertifiedAllAgesFilter(filters)
        val initialItems = response.results.orEmpty()
            .mapNotNull { result ->
                result.toPreview(mediaType)?.let { preview ->
                    // Trust server-certified Discover queries so Kids rows skip 20+ redundant HTTP calls.
                    if (certifiedTp && preview.ageRating.isNullOrBlank()) preview.copy(ageRating = "TP") else preview
                }
            }
            .distinctBy { it.id }
        val items = if (mediaType == TmdbCollectionMediaType.MOVIE) {
            completeCertifiedMovies(initialItems, filters, source, language, page)
        } else {
            initialItems
        }
        return row(
            source = source.copy(mediaType = mediaType),
            page = response.page ?: page,
            hasMore = (response.page ?: page) < (response.totalPages ?: page) && items.isNotEmpty(),
            items = items
        )
    }

    private fun isCertifiedAllAgesFilter(filters: TmdbCollectionFilters): Boolean {
        val country = filters.certificationCountry?.uppercase().orEmpty()
        val cert = filters.certification?.uppercase().orEmpty()
        val certLte = filters.certificationLte?.uppercase().orEmpty()
        return (country == "ES" && (cert == "A|AI" || cert == "A" || certLte == "A" || certLte == "AI")) ||
            (country == "US" && (cert == "G" || certLte == "G"))
    }

    /** M68: complete certified Kids movie rows in parallel (US G + page 2) for a rich, instant catalog. */
    private suspend fun completeCertifiedMovies(
        items: List<MetaPreview>,
        filters: TmdbCollectionFilters,
        source: TmdbCollectionSource,
        language: String,
        page: Int
    ): List<MetaPreview> {
        if (page != 1 || filters.certificationCountry != "ES" ||
            (filters.certification != "A|Ai" && filters.certificationLte != "A")
        ) return items
        val targetSize = 20
        if (items.size >= targetSize) return items
        val extra = try {
            resolveDiscover(
                source.copy(
                    filters = filters.copy(
                        certificationCountry = CERTIFIED_FALLBACK_COUNTRY,
                        certification = CERTIFIED_FALLBACK_RATING,
                        certificationLte = null
                    )
                ),
                language,
                page = 1
            ).items
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }
        val seen = items.mapTo(mutableSetOf()) { it.id }
        return items + extra.asSequence().filter { seen.add(it.id) }
            .take((targetSize - items.size).coerceAtLeast(0)).toList()
    }

    /** A fixed list of titles, a page at a time. */
    private suspend fun resolveIds(source: TmdbCollectionSource, language: String, page: Int): CatalogRow {
        val tv = source.mediaType == TmdbCollectionMediaType.TV
        val wanted = source.ids.drop((page - 1) * IDS_PAGE).take(IDS_PAGE)
        val gate = Semaphore(IDS_AT_ONCE)
        val items = coroutineScope {
            wanted.map { id ->
                async {
                    gate.withPermit {
                        val body = runCatching {
                            if (tv) tmdbApi.getTvDetails(id, tmdbKey(), language)
                            else tmdbApi.getMovieDetails(id, tmdbKey(), language)
                        }.getOrNull()?.body()
                        body?.toPreview(source.mediaType)
                    }
                }
            }.awaitAll().filterNotNull()
        }
        if (wanted.isNotEmpty() && items.isEmpty()) error(string(R.string.tmdb_error_load_source))
        return row(source, page, hasMore = page * IDS_PAGE < source.ids.size, items = items)
    }

    private fun TmdbDetailsResponse.toPreview(mediaType: TmdbCollectionMediaType): MetaPreview? {
        val shown = title?.takeIf { it.isNotBlank() }
            ?: name?.takeIf { it.isNotBlank() }
            ?: originalTitle?.takeIf { it.isNotBlank() }
            ?: originalName?.takeIf { it.isNotBlank() }
            ?: return null
        val series = mediaType == TmdbCollectionMediaType.TV
        val date = (if (series) firstAirDate else releaseDate)?.takeIf { it.isNotBlank() }
        return MetaPreview(
            id = "tmdb:$id",
            type = if (series) ContentType.SERIES else ContentType.MOVIE,
            rawType = if (series) "series" else "movie",
            name = shown,
            poster = imageUrl(posterPath, "w500") ?: imageUrl(backdropPath, "w780"),
            posterShape = PosterShape.POSTER,
            background = imageUrl(backdropPath, "w1280"),
            logo = null,
            description = overview?.takeIf { it.isNotBlank() },
            releaseInfo = date?.take(4),
            released = date,
            imdbRating = voteAverage?.toFloat(),
            voteCount = null,
            genres = emptyList(),
            originalLanguage = originalLanguage,
            tmdbGenreIds = genres?.map { it.id }
        )
    }

    private fun row(source: TmdbCollectionSource, page: Int, hasMore: Boolean, items: List<MetaPreview>): CatalogRow {
        val mediaType = if (source.mediaType == TmdbCollectionMediaType.TV) "series" else source.mediaType.value
        return CatalogRow(
            addonId = "tmdb",
            addonName = "TMDB",
            addonBaseUrl = "",
            catalogId = source.key(),
            catalogName = source.title,
            type = ContentType.fromString(mediaType),
            rawType = mediaType,
            items = items,
            isLoading = false,
            hasMore = hasMore,
            currentPage = page,
            supportsSkip = hasMore,
            skipStep = 20
        )
    }

    private fun List<MetaPreview>.sortedFor(sortBy: String): List<MetaPreview> {
        return when (sortBy) {
            TmdbCollectionSort.ORIGINAL.value -> this
            TmdbCollectionSort.VOTE_AVERAGE_DESC.value -> sortedWith(
                compareByDescending<MetaPreview> { it.imdbRating ?: -1f }
                    .thenByDescending { it.releaseInfo ?: "" }
            )
            TmdbCollectionSort.VOTE_COUNT_DESC.value -> sortedWith(
                compareByDescending<MetaPreview> { it.voteCount ?: -1 }
                    .thenByDescending { it.imdbRating ?: -1f }
            )
            TmdbCollectionSort.RELEASE_DATE_DESC.value,
            TmdbCollectionSort.FIRST_AIR_DATE_DESC.value -> sortedByDescending { it.releaseInfo ?: "" }
            TmdbCollectionSort.POPULAR_DESC.value -> this
            else -> this
        }
    }

    private fun TmdbListItem.toPreview(): MetaPreview? {
        val media = mediaType?.lowercase(Locale.US)
        val contentType = when (media) {
            "tv" -> ContentType.SERIES
            else -> ContentType.MOVIE
        }
        val rawType = if (contentType == ContentType.SERIES) "series" else "movie"
        val title = title?.takeIf { it.isNotBlank() }
            ?: name?.takeIf { it.isNotBlank() }
            ?: originalTitle?.takeIf { it.isNotBlank() }
            ?: originalName?.takeIf { it.isNotBlank() }
            ?: return null
        return MetaPreview(
            id = "tmdb:$id",
            type = contentType,
            rawType = rawType,
            name = title,
            poster = imageUrl(posterPath, "w500") ?: imageUrl(backdropPath, "w780"),
            posterShape = PosterShape.POSTER,
            background = imageUrl(backdropPath, "w1280"),
            logo = null,
            description = overview?.takeIf { it.isNotBlank() },
            releaseInfo = (releaseDate ?: firstAirDate)?.take(4),
            released = (releaseDate ?: firstAirDate)?.takeIf { it.isNotBlank() },
            imdbRating = voteAverage?.toFloat(),
            ratingSource = RatingSource.TMDB,
            voteCount = voteCount,
            genres = emptyList()
        )
    }

    private fun TmdbDiscoverResult.toPreview(mediaType: TmdbCollectionMediaType): MetaPreview? {
        val title = title?.takeIf { it.isNotBlank() }
            ?: name?.takeIf { it.isNotBlank() }
            ?: originalTitle?.takeIf { it.isNotBlank() }
            ?: originalName?.takeIf { it.isNotBlank() }
            ?: return null
        val contentType = if (mediaType == TmdbCollectionMediaType.TV) ContentType.SERIES else ContentType.MOVIE
        val rawType = if (mediaType == TmdbCollectionMediaType.TV) "series" else "movie"
        return MetaPreview(
            id = "tmdb:$id",
            type = contentType,
            rawType = rawType,
            name = title,
            poster = imageUrl(posterPath, "w500") ?: imageUrl(backdropPath, "w780"),
            posterShape = PosterShape.POSTER,
            background = imageUrl(backdropPath, "w1280"),
            logo = null,
            description = overview?.takeIf { it.isNotBlank() },
            releaseInfo = when (mediaType) {
                TmdbCollectionMediaType.MOVIE -> releaseDate?.take(4)
                TmdbCollectionMediaType.TV -> firstAirDate?.take(4)
            },
            released = when (mediaType) {
                TmdbCollectionMediaType.MOVIE -> releaseDate?.takeIf { it.isNotBlank() }
                TmdbCollectionMediaType.TV -> firstAirDate?.takeIf { it.isNotBlank() }
            },
            imdbRating = voteAverage?.toFloat(),
            ratingSource = RatingSource.TMDB,
            voteCount = voteCount,
            genres = emptyList(),
            originalLanguage = originalLanguage,
            tmdbGenreIds = genreIds
        )
    }

    private fun TmdbPersonCreditCast.toPreview(mediaType: TmdbCollectionMediaType): MetaPreview? {
        if (!matchesMediaType(mediaType, this.mediaType)) return null
        val title = title?.takeIf { it.isNotBlank() }
            ?: name?.takeIf { it.isNotBlank() }
            ?: return null
        val contentType = if (mediaType == TmdbCollectionMediaType.TV) ContentType.SERIES else ContentType.MOVIE
        val rawType = if (mediaType == TmdbCollectionMediaType.TV) "series" else "movie"
        return MetaPreview(
            id = "tmdb:$id",
            type = contentType,
            rawType = rawType,
            name = title,
            poster = imageUrl(posterPath, "w500") ?: imageUrl(backdropPath, "w780"),
            posterShape = PosterShape.POSTER,
            background = imageUrl(backdropPath, "w1280"),
            logo = null,
            description = overview?.takeIf { it.isNotBlank() },
            releaseInfo = when (mediaType) {
                TmdbCollectionMediaType.MOVIE -> releaseDate?.take(4)
                TmdbCollectionMediaType.TV -> firstAirDate?.take(4)
            },
            released = when (mediaType) {
                TmdbCollectionMediaType.MOVIE -> releaseDate?.takeIf { it.isNotBlank() }
                TmdbCollectionMediaType.TV -> firstAirDate?.takeIf { it.isNotBlank() }
            },
            imdbRating = voteAverage?.toFloat(),
            ratingSource = RatingSource.TMDB,
            voteCount = voteCount,
            genres = emptyList()
        )
    }

    private fun TmdbPersonCreditCrew.toPreview(mediaType: TmdbCollectionMediaType): MetaPreview? {
        if (!matchesMediaType(mediaType, this.mediaType)) return null
        val title = title?.takeIf { it.isNotBlank() }
            ?: name?.takeIf { it.isNotBlank() }
            ?: return null
        val contentType = if (mediaType == TmdbCollectionMediaType.TV) ContentType.SERIES else ContentType.MOVIE
        val rawType = if (mediaType == TmdbCollectionMediaType.TV) "series" else "movie"
        return MetaPreview(
            id = "tmdb:$id",
            type = contentType,
            rawType = rawType,
            name = title,
            poster = imageUrl(posterPath, "w500") ?: imageUrl(backdropPath, "w780"),
            posterShape = PosterShape.POSTER,
            background = imageUrl(backdropPath, "w1280"),
            logo = null,
            description = overview?.takeIf { it.isNotBlank() },
            releaseInfo = when (mediaType) {
                TmdbCollectionMediaType.MOVIE -> releaseDate?.take(4)
                TmdbCollectionMediaType.TV -> firstAirDate?.take(4)
            },
            released = when (mediaType) {
                TmdbCollectionMediaType.MOVIE -> releaseDate?.takeIf { it.isNotBlank() }
                TmdbCollectionMediaType.TV -> firstAirDate?.takeIf { it.isNotBlank() }
            },
            imdbRating = voteAverage?.toFloat(),
            ratingSource = RatingSource.TMDB,
            voteCount = voteCount,
            genres = emptyList()
        )
    }

    private fun TmdbCollectionSource.key(): String {
        return buildString {
            append("tmdb_")
            append(sourceType.name.lowercase(Locale.US))
            tmdbId?.let {
                append("_")
                append(it)
            }
            append("_")
            append(mediaType.value)
            append("_")
            append(sortBy.replace('.', '_'))
            filters.hashCode().takeIf { sourceType == TmdbCollectionSourceType.DISCOVER }?.let {
                append("_")
                append(it.toUInt().toString(16))
            }
            if (ids.isNotEmpty()) {
                append("_ids_")
                append(ids.hashCode().toUInt().toString(16))
            }
        }
    }

    private fun matchesMediaType(expected: TmdbCollectionMediaType, actual: String?): Boolean {
        return when (expected) {
            TmdbCollectionMediaType.MOVIE -> actual == "movie"
            TmdbCollectionMediaType.TV -> actual == "tv"
        }
    }

    private fun movieSort(sortBy: String): String {
        return when (sortBy) {
            "first_air_date.desc" -> "primary_release_date.desc"
            TmdbCollectionSort.VOTE_COUNT_DESC.value -> TmdbCollectionSort.VOTE_COUNT_DESC.value
            else -> sortBy.ifBlank { "popularity.desc" }
        }
    }

    private fun tvSort(sortBy: String): String {
        return when (sortBy) {
            "primary_release_date.desc" -> "first_air_date.desc"
            TmdbCollectionSort.VOTE_COUNT_DESC.value -> TmdbCollectionSort.VOTE_COUNT_DESC.value
            else -> sortBy.ifBlank { "popularity.desc" }
        }
    }

    private fun imageUrl(path: String?, size: String): String? {
        val clean = path?.takeIf { it.isNotBlank() } ?: return null
        return "https://image.tmdb.org/t/p/$size$clean"
    }
}
