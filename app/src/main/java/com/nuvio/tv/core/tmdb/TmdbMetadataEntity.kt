package com.nuvio.tv.core.tmdb

import com.nuvio.tv.domain.model.RatingSource
import android.util.Log
import com.nuvio.tv.data.remote.api.TmdbDiscoverResult
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.withContext
import com.nuvio.tv.core.tmdb.TmdbMetadataService.Companion.ENTITY_RAIL_MAX_ITEMS
import com.nuvio.tv.core.tmdb.TmdbMetadataService.Companion.TOP_RATED_VOTE_COUNT_FLOOR
import com.nuvio.tv.BuildConfig

private const val TAG = "TmdbMetadataService"
private val TMDB_API_KEY = BuildConfig.TMDB_API_KEY

suspend fun TmdbMetadataService.fetchEntityBrowse(
    entityKind: TmdbEntityKind,
    entityId: Int,
    sourceType: String,
    fallbackName: String? = null,
    language: String = "en"
): TmdbEntityBrowseData? = withContext(ioDispatcher) {
    if (!tmdbEnabled()) return@withContext null
    val normalizedLanguage = normalizeTmdbLanguage(language)
    val normalizedSourceType = normalizeEntitySourceType(sourceType)
    val cacheKey = "${entityKind.routeValue}:$entityId:$normalizedSourceType:$normalizedLanguage"
    entityBrowseCache[cacheKey]?.let { return@withContext it }

    val header = fetchEntityHeader(
        entityKind = entityKind,
        entityId = entityId,
        fallbackName = fallbackName,
        language = normalizedLanguage
    )

    val rails = buildEntityMediaOrder(entityKind, normalizedSourceType)
        .flatMap { mediaType ->
            TmdbEntityRailType.values().mapNotNull { railType ->
                val pageResult = fetchEntityRailPage(
                    entityKind = entityKind,
                    entityId = entityId,
                    mediaType = mediaType,
                    railType = railType,
                    language = normalizedLanguage,
                    page = 1
                )
                val items = pageResult.items
                if (items.isEmpty()) {
                    null
                } else {
                    TmdbEntityRail(
                        mediaType = mediaType,
                        railType = railType,
                        items = items,
                        currentPage = 1,
                        hasMore = pageResult.hasMore,
                        isLoading = false
                    )
                }
            }
        }

    if (header == null && rails.isEmpty()) return@withContext null

    val data = TmdbEntityBrowseData(
        header = header ?: TmdbEntityHeader(
            id = entityId,
            kind = entityKind,
            name = fallbackName?.takeIf { it.isNotBlank() } ?: "Unknown",
            logo = null,
            originCountry = null,
            secondaryLabel = null,
            description = null
        ),
        rails = rails
    )
    entityBrowseCache[cacheKey] = data
    data
}
internal suspend fun TmdbMetadataService.fetchEntityHeader(
    entityKind: TmdbEntityKind,
    entityId: Int,
    fallbackName: String?,
    language: String
): TmdbEntityHeader? {
    val cacheKey = "${entityKind.routeValue}:$entityId:$language:header"
    entityHeaderCache[cacheKey]?.let { return it }

    val header = try {
        when (entityKind) {
            TmdbEntityKind.COMPANY -> {
                val body = tmdbApi.getCompanyDetails(entityId, tmdbKey()).body()
                if (body == null) {
                    null
                } else {
                    TmdbEntityHeader(
                        id = body.id,
                        kind = entityKind,
                        name = body.name?.takeIf { it.isNotBlank() }
                            ?: fallbackName?.takeIf { it.isNotBlank() }
                            ?: "Unknown",
                        logo = buildImageUrl(body.logoPath, size = "w500"),
                        originCountry = body.originCountry?.takeIf { it.isNotBlank() },
                        secondaryLabel = body.headquarters?.takeIf { it.isNotBlank() },
                        description = body.description?.takeIf { it.isNotBlank() }
                    )
                }
            }

            TmdbEntityKind.NETWORK -> {
                val body = tmdbApi.getNetworkDetails(entityId, tmdbKey()).body()
                if (body == null) {
                    null
                } else {
                    TmdbEntityHeader(
                        id = body.id,
                        kind = entityKind,
                        name = body.name?.takeIf { it.isNotBlank() }
                            ?: fallbackName?.takeIf { it.isNotBlank() }
                            ?: "Unknown",
                        logo = buildImageUrl(body.logoPath, size = "w500"),
                        originCountry = body.originCountry?.takeIf { it.isNotBlank() },
                        secondaryLabel = body.headquarters?.takeIf { it.isNotBlank() },
                        description = null
                    )
                }
            }
        }
    } catch (e: Exception) {
        Log.w(TAG, "Failed to fetch ${entityKind.routeValue} header for $entityId: ${e.message}")
        null
    } ?: fallbackName?.takeIf { it.isNotBlank() }?.let {
        TmdbEntityHeader(
            id = entityId,
            kind = entityKind,
            name = it,
            logo = null,
            originCountry = null,
            secondaryLabel = null,
            description = null
        )
    }

    if (header != null) {
        entityHeaderCache[cacheKey] = header
    }
    return header
}
suspend fun TmdbMetadataService.fetchEntityRailPage(
    entityKind: TmdbEntityKind,
    entityId: Int,
    mediaType: TmdbEntityMediaType,
    railType: TmdbEntityRailType,
    language: String,
    page: Int
): TmdbEntityRailPageResult {
    if (!tmdbEnabled()) return TmdbEntityRailPageResult(items = emptyList(), hasMore = false)
    if (entityKind == TmdbEntityKind.NETWORK && mediaType == TmdbEntityMediaType.MOVIE) {
        return TmdbEntityRailPageResult(items = emptyList(), hasMore = false)
    }

    val cacheKey = "${entityKind.routeValue}:$entityId:${mediaType.value}:${railType.value}:$language:page:$page"
    entityRailCache[cacheKey]?.let { cached ->
        return TmdbEntityRailPageResult(
            items = cached,
            hasMore = cached.isNotEmpty()
        )
    }

    val today = LocalDate.now().toString()
    val voteCountFloor = if (railType == TmdbEntityRailType.TOP_RATED) TOP_RATED_VOTE_COUNT_FLOOR else null
    val result = try {
        suspend fun loadDiscover(requestLanguage: String) = when (mediaType) {
            TmdbEntityMediaType.MOVIE -> {
                tmdbApi.discoverMovies(
                    apiKey = tmdbKey(),
                    language = requestLanguage,
                    page = page,
                    sortBy = movieSortBy(railType),
                    withCompanies = entityId.toString(),
                    releaseDateLte = if (railType == TmdbEntityRailType.RECENT) today else null,
                    voteCountGte = voteCountFloor
                ).body()
            }

            TmdbEntityMediaType.TV -> {
                tmdbApi.discoverTv(
                    apiKey = tmdbKey(),
                    language = requestLanguage,
                    page = page,
                    sortBy = tvSortBy(railType),
                    withCompanies = if (entityKind == TmdbEntityKind.COMPANY) entityId.toString() else null,
                    withNetworks = if (entityKind == TmdbEntityKind.NETWORK) entityId.toString() else null,
                    firstAirDateLte = if (railType == TmdbEntityRailType.RECENT || entityKind == TmdbEntityKind.NETWORK) today else null,
                    voteCountGte = voteCountFloor,
                    withStatus = if (entityKind == TmdbEntityKind.NETWORK) "0|3|4" else null
                ).body()
            }
        }

        val response = loadDiscover(language)
        val results = response?.results.orEmpty()
        val totalPages = response?.totalPages ?: page

        val isCjkLanguage = language.startsWith("ja") ||
            language.startsWith("ko") ||
            language.startsWith("zh")
        val englishTitlesById = if (
            language != "en" &&
            !isCjkLanguage &&
            discoverResultsContainCjkTitles(results)
        ) {
            englishDiscoverTitlesById(loadDiscover("en")?.results.orEmpty())
        } else {
            emptyMap()
        }

        val mappedItems = results
            .filter { it.id > 0 }
            .mapNotNull { discoverItem ->
                mapEntityDiscoverResult(
                    result = discoverItem,
                    mediaType = mediaType,
                    preferredLanguage = language,
                    englishTitlesById = englishTitlesById
                )
            }
            .take(ENTITY_RAIL_MAX_ITEMS)

        TmdbEntityRailPageResult(
            items = mappedItems,
            hasMore = page < totalPages && mappedItems.isNotEmpty()
        )
    } catch (e: Exception) {
        Log.w(
            TAG,
            "Failed to fetch ${entityKind.routeValue} rail ${railType.value}/${mediaType.value} for $entityId: ${e.message}"
        )
        TmdbEntityRailPageResult(items = emptyList(), hasMore = false)
    }

    if (result.items.isNotEmpty()) {
        entityRailCache[cacheKey] = result.items
    }
    return result
}
internal fun TmdbMetadataService.mapEntityDiscoverResult(
    result: TmdbDiscoverResult,
    mediaType: TmdbEntityMediaType,
    preferredLanguage: String,
    englishTitlesById: Map<Int, String>
): MetaPreview? {
    val title = resolveDisplayLabel(
        localized = result.title ?: result.name,
        original = result.originalTitle ?: result.originalName,
        fallbackEnglish = englishTitlesById[result.id],
        preferredLanguage = preferredLanguage
    ) ?: return null

    val poster = buildImageUrl(result.posterPath, size = "w500")
        ?: buildImageUrl(result.backdropPath, size = "w780")
        ?: return null
    val background = buildImageUrl(result.backdropPath, size = "w1280")
    val releaseInfo = when (mediaType) {
        TmdbEntityMediaType.MOVIE -> result.releaseDate?.take(4)
        TmdbEntityMediaType.TV -> result.firstAirDate?.take(4)
    }

    return MetaPreview(
        id = "tmdb:${result.id}",
        type = if (mediaType == TmdbEntityMediaType.TV) ContentType.SERIES else ContentType.MOVIE,
        name = title,
        poster = poster,
        posterShape = PosterShape.POSTER,
        background = background,
        logo = null,
        description = result.overview?.takeIf { it.isNotBlank() },
        releaseInfo = releaseInfo,
        imdbRating = result.voteAverage?.toFloat(),
        ratingSource = RatingSource.TMDB,
        genres = emptyList()
    )
}
internal fun TmdbMetadataService.buildEntityMediaOrder(
    entityKind: TmdbEntityKind,
    sourceType: String
): List<TmdbEntityMediaType> {
    if (entityKind == TmdbEntityKind.NETWORK) {
        return listOf(TmdbEntityMediaType.TV)
    }

    return when (normalizeEntitySourceType(sourceType)) {
        "movie" -> listOf(TmdbEntityMediaType.MOVIE, TmdbEntityMediaType.TV)
        else -> listOf(TmdbEntityMediaType.TV, TmdbEntityMediaType.MOVIE)
    }
}
internal fun TmdbMetadataService.normalizeEntitySourceType(sourceType: String): String {
    return when (sourceType.trim().lowercase(Locale.US)) {
        "movie" -> "movie"
        "tv", "series", "show" -> "tv"
        else -> "tv"
    }
}
internal fun TmdbMetadataService.movieSortBy(railType: TmdbEntityRailType): String = when (railType) {
    TmdbEntityRailType.POPULAR -> "popularity.desc"
    TmdbEntityRailType.TOP_RATED -> "vote_average.desc"
    TmdbEntityRailType.RECENT -> "primary_release_date.desc"
}
internal fun TmdbMetadataService.tvSortBy(railType: TmdbEntityRailType): String = when (railType) {
    TmdbEntityRailType.POPULAR -> "popularity.desc"
    TmdbEntityRailType.TOP_RATED -> "vote_average.desc"
    TmdbEntityRailType.RECENT -> "first_air_date.desc"
}
internal fun TmdbMetadataService.buildShowYearRange(startYear: String, endYear: String?, status: String?): String {
    val isEnded = status != null && status != "Returning Series" && status != "In Production"
    return when {
        isEnded && endYear != null && endYear != startYear -> "$startYear-$endYear"
        isEnded -> startYear
        else -> "$startYear-"
    }
}
