package com.nuvio.tv.core.tmdb

import com.nuvio.tv.domain.model.RatingSource
import android.util.Log
import com.nuvio.tv.data.remote.api.TmdbRecommendationResult
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import com.nuvio.tv.BuildConfig

private const val TAG = "TmdbMetadataService"
private val TMDB_API_KEY = BuildConfig.TMDB_API_KEY

suspend fun TmdbMetadataService.fetchEpisodeEnrichment(
    tmdbId: String,
    seasonNumbers: List<Int>,
    language: String = "en"
): Map<Pair<Int, Int>, TmdbEpisodeEnrichment> = withContext(ioDispatcher) {
    if (!tmdbEnabled()) return@withContext emptyMap()
    val normalizedLanguage = normalizeTmdbLanguage(language)
    val cacheKey = "$tmdbId:${seasonNumbers.sorted().joinToString(",")}:$normalizedLanguage"
    episodeCache[cacheKey]?.let { return@withContext it }
    episodeInFlight[cacheKey]?.let { return@withContext it.await() }

    val numericId = tmdbId.toIntOrNull() ?: return@withContext emptyMap()
    val requestDeferred = CompletableDeferred<Map<Pair<Int, Int>, TmdbEpisodeEnrichment>>()
    episodeInFlight.putIfAbsent(cacheKey, requestDeferred)?.let { existing ->
        return@withContext existing.await()
    }
    try {
        val semaphore = Semaphore(TMDB_SEASON_REQUEST_CONCURRENCY)
        val seasonResults = coroutineScope {
            seasonNumbers.distinct().map { season ->
                async {
                    semaphore.withPermit {
                        try {
                            val response = tmdbApi.getTvSeasonDetails(
                                numericId,
                                season,
                                tmdbKey(),
                                normalizedLanguage
                            )
                            val body = response.body()
                            val seasonPoster = body?.posterPath?.takeIf { it.isNotBlank() }?.let { "https://image.tmdb.org/t/p/w500$it" }
                            body?.episodes.orEmpty().mapNotNull { episode ->
                                val episodeNumber = episode.episodeNumber ?: return@mapNotNull null
                                (season to episodeNumber) to episode.toEnrichment(seasonPoster)
                            }.toMap()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.w(TAG, "Failed to fetch TMDB season $season: ${e.message}")
                            emptyMap()
                        }
                    }
                }
            }.awaitAll()
        }

        val finalResult = buildMap {
            seasonResults.forEach(::putAll)
        }
        if (finalResult.isNotEmpty()) {
            episodeCache[cacheKey] = finalResult
        }
        requestDeferred.complete(finalResult)
        finalResult
    } catch (e: CancellationException) {
        requestDeferred.cancel(e)
        throw e
    } finally {
        if (!requestDeferred.isCompleted) {
            requestDeferred.complete(emptyMap())
        }
        episodeInFlight.remove(cacheKey, requestDeferred)
    }
}
suspend fun TmdbMetadataService.fetchMoreLikeThis(
    tmdbId: String,
    contentType: ContentType,
    language: String = "en",
    maxItems: Int = 12
): List<MetaPreview> = withContext(ioDispatcher) {
    if (!tmdbEnabled()) return@withContext emptyList()
    val normalizedLanguage = normalizeTmdbLanguage(language)
    val itemLimit = maxItems.coerceAtLeast(1)
    val cacheKey = "$tmdbId:${contentType.name}:$normalizedLanguage:more_like:$itemLimit"
    moreLikeThisCache[cacheKey]?.let { return@withContext it }

    val numericId = tmdbId.toIntOrNull() ?: return@withContext emptyList()
    val tmdbType = when (contentType) {
        ContentType.SERIES, ContentType.TV -> "tv"
        else -> "movie"
    }

    val includeImageLanguage = buildString {
        append(normalizedLanguage.substringBefore("-"))
        append(",")
        append(normalizedLanguage)
        append(",en,null")
    }

    try {
        val recommendations = when (tmdbType) {
            "tv" -> tmdbApi.getTvRecommendations(numericId, tmdbKey(), normalizedLanguage).body()
            else -> tmdbApi.getMovieRecommendations(numericId, tmdbKey(), normalizedLanguage).body()
        }

        val rawResults = recommendations?.results
            .orEmpty()
            .filter { it.id > 0 }
        val languageCode = normalizedLanguage.substringBefore("-")
        val sortedResults = rawResults
            .sortedWith(
                compareByDescending<TmdbRecommendationResult> {
                    it.originalLanguage?.equals(languageCode, ignoreCase = true) == true
                }
                    .thenByDescending { it.voteCount ?: 0 }
                    .thenByDescending { it.voteAverage ?: 0.0 }
            )
        val qualityFilteredResults = sortedResults.filter { rec ->
            val voteCount = rec.voteCount ?: 0
            val voteAverage = rec.voteAverage ?: 0.0
            val localized = rec.originalLanguage?.equals(languageCode, ignoreCase = true) == true
            localized || voteCount >= 20 || voteAverage >= 6.0
        }
        val recommendationResults = (if (qualityFilteredResults.isNotEmpty()) {
            qualityFilteredResults
        } else {
            sortedResults
        }).take(itemLimit)

        val items = coroutineScope {
            recommendationResults.map { rec ->
                async {
                    val recTmdbType = when (rec.mediaType?.trim()?.lowercase()) {
                        "tv" -> "tv"
                        "movie" -> "movie"
                        else -> tmdbType
                    }
                    val recContentType = if (recTmdbType == "tv") ContentType.SERIES else ContentType.MOVIE
                    val title = rec.title?.takeIf { it.isNotBlank() }
                        ?: rec.name?.takeIf { it.isNotBlank() }
                        ?: rec.originalTitle?.takeIf { it.isNotBlank() }
                        ?: rec.originalName?.takeIf { it.isNotBlank() }
                        ?: return@async null

                    val localizedBackdropPath = runCatching {
                        when (recTmdbType) {
                            "tv" -> tmdbApi.getTvImages(rec.id, tmdbKey(), includeImageLanguage).body()
                            else -> tmdbApi.getMovieImages(rec.id, tmdbKey(), includeImageLanguage).body()
                        }
                    }.getOrNull()?.let { images ->
                        selectBestLocalizedImagePath(
                            images = images.backdrops.orEmpty(),
                            normalizedLanguage = normalizedLanguage
                        )
                    }

                    val backdrop = buildImageUrl(localizedBackdropPath ?: rec.backdropPath, size = "w1280")
                    val fallbackPoster = buildImageUrl(rec.posterPath, size = "w780")

                    val releaseInfo = if (recTmdbType == "tv") {
                        val startYear = rec.firstAirDate.yearPart()
                        if (startYear != null) {
                            val tvDetails = runCatching {
                                tmdbApi.getTvDetails(rec.id, tmdbKey(), normalizedLanguage).body()
                            }.getOrNull()
                            val status = tvDetails?.status
                            val endYear = tvDetails?.lastAirDate.yearPart()
                            buildShowYearRange(startYear, endYear, status)
                        } else null
                    } else {
                        rec.releaseDate.yearPart()
                    }

                    MetaPreview(
                        id = "tmdb:${rec.id}",
                        type = recContentType,
                        name = title,
                        poster = backdrop ?: fallbackPoster,
                        posterShape = PosterShape.LANDSCAPE,
                        background = backdrop,
                        logo = null,
                        description = rec.overview?.takeIf { it.isNotBlank() },
                        releaseInfo = releaseInfo,
                        imdbRating = rec.voteAverage?.toFloat(),
                        ratingSource = RatingSource.TMDB,
                        genres = emptyList(),
                        landscapePoster = backdrop,
                        rawPosterUrl = fallbackPoster
                    )
                }
            }.awaitAll().filterNotNull()
        }

        moreLikeThisCache[cacheKey] = items
        items
    } catch (e: Exception) {
        Log.w(TAG, "Failed to fetch recommendations for $tmdbId: ${e.message}")
        emptyList()
    }
}
suspend fun TmdbMetadataService.fetchMovieCollection(
    collectionId: Int,
    language: String = "en"
): TmdbMovieCollection = withContext(ioDispatcher) {
    if (!tmdbEnabled()) return@withContext TmdbMovieCollection(name = null, items = emptyList())
    val normalizedLanguage = normalizeTmdbLanguage(language)
    val cacheKey = "$collectionId:$normalizedLanguage:collection"
    collectionCache[cacheKey]?.let { return@withContext it }

    try {
        val collectionResponse = tmdbApi.getCollectionDetails(collectionId, tmdbKey(), normalizedLanguage).body()
        val rawParts = collectionResponse?.parts.orEmpty()
        val isCjkLanguage = normalizedLanguage.startsWith("ja") ||
            normalizedLanguage.startsWith("ko") ||
            normalizedLanguage.startsWith("zh")
        val englishCollection = if (
            normalizedLanguage != "en" &&
            !isCjkLanguage &&
            (
                containsCjkOrHangul(collectionResponse?.name ?: "") ||
                collectionPartsContainCjkTitles(rawParts)
            )
        ) {
            runCatching {
                tmdbApi.getCollectionDetails(collectionId, tmdbKey(), "en").body()
            }.getOrNull()
        } else {
            null
        }
        val englishTitlesById = englishCollectionTitlesById(englishCollection?.parts.orEmpty())
        val resolvedCollectionName = resolveDisplayLabel(
            localized = collectionResponse?.name,
            original = null,
            fallbackEnglish = englishCollection?.name,
            preferredLanguage = normalizedLanguage
        )

        // Show in release order
        val sortedParts = rawParts.sortedBy { it.releaseDate?.takeIf(String::isNotBlank) ?: "9999" }

        val includeImageLanguage = buildString {
            append(normalizedLanguage.substringBefore("-"))
            append(",")
            append(normalizedLanguage)
            append(",en,null")
        }

        val items = coroutineScope {
            sortedParts.map { part ->
                async {
                    val title = resolveDisplayLabel(
                        localized = part.title,
                        original = part.originalTitle,
                        fallbackEnglish = englishTitlesById[part.id],
                        preferredLanguage = normalizedLanguage
                    ) ?: return@async null

                    val localizedBackdropPath = runCatching {
                        tmdbApi.getMovieImages(part.id, tmdbKey(), includeImageLanguage).body()
                    }.getOrNull()?.let { images ->
                        selectBestLocalizedImagePath(
                            images = images.backdrops.orEmpty(),
                            normalizedLanguage = normalizedLanguage
                        )
                    }

                    val backdrop = buildImageUrl(localizedBackdropPath ?: part.backdropPath, size = "w1280")
                    val fallbackPoster = buildImageUrl(part.posterPath, size = "w780")
                    val releaseInfo = part.releaseDate?.take(4)

                    MetaPreview(
                        id = "tmdb:${part.id}",
                        type = ContentType.MOVIE,
                        name = title,
                        poster = backdrop ?: fallbackPoster,
                        posterShape = PosterShape.LANDSCAPE,
                        background = backdrop,
                        logo = null,
                        description = part.overview?.takeIf { it.isNotBlank() },
                        releaseInfo = releaseInfo,
                        imdbRating = part.voteAverage?.toFloat(),
                        ratingSource = RatingSource.TMDB,
                        genres = emptyList(),
                        landscapePoster = backdrop,
                        rawPosterUrl = fallbackPoster
                    )
                }
            }.awaitAll().filterNotNull()
        }
        val collection = TmdbMovieCollection(
            name = resolvedCollectionName,
            items = items
        )
        collectionCache[cacheKey] = collection
        collection
    } catch (e: Exception) {
        Log.w(TAG, "Failed to fetch collection for $collectionId: ${e.message}")
        TmdbMovieCollection(name = null, items = emptyList())
    }
}
