package com.nuvio.tv.core.tmdb

import android.util.Log
import com.nuvio.tv.data.remote.api.TmdbVideoResult
import com.nuvio.tv.domain.model.MetaTrailer
import java.util.Locale
import com.nuvio.tv.BuildConfig

private const val TAG = "TmdbMetadataService"
private val TMDB_API_KEY = BuildConfig.TMDB_API_KEY

internal suspend fun TmdbMetadataService.fetchTmdbTrailers(
    tmdbId: Int,
    tmdbType: String,
    preferredLanguage: String
): List<MetaTrailer> {
    val localizedResults = when (tmdbType) {
        "tv" -> runCatching {
            tmdbApi.getTvVideos(tmdbId, tmdbKey(), preferredLanguage).body()?.results.orEmpty()
        }.getOrElse {
            Log.w(TAG, "Failed to fetch localized TV trailers for $tmdbId: ${it.message}")
            emptyList()
        }

        else -> runCatching {
            tmdbApi.getMovieVideos(tmdbId, tmdbKey(), preferredLanguage).body()?.results.orEmpty()
        }.getOrElse {
            Log.w(TAG, "Failed to fetch localized movie trailers for $tmdbId: ${it.message}")
            emptyList()
        }
    }

    val mergedResults = if (
        localizedResults.isNotEmpty() ||
        preferredLanguage.equals(TMDB_TRAILER_FALLBACK_LANGUAGE, ignoreCase = true)
    ) {
        localizedResults
    } else {
        val fallbackResults = when (tmdbType) {
            "tv" -> runCatching {
                tmdbApi.getTvVideos(tmdbId, tmdbKey(), TMDB_TRAILER_FALLBACK_LANGUAGE)
                    .body()?.results.orEmpty()
            }.getOrElse {
                Log.w(TAG, "Failed to fetch fallback TV trailers for $tmdbId: ${it.message}")
                emptyList()
            }

            else -> runCatching {
                tmdbApi.getMovieVideos(tmdbId, tmdbKey(), TMDB_TRAILER_FALLBACK_LANGUAGE)
                    .body()?.results.orEmpty()
            }.getOrElse {
                Log.w(TAG, "Failed to fetch fallback movie trailers for $tmdbId: ${it.message}")
                emptyList()
            }
        }
        localizedResults + fallbackResults
    }

    return rankTmdbTrailers(mergedResults, preferredLanguage)
        .mapNotNull { video ->
            val ytId = video.key?.trim()?.takeIf { YOUTUBE_VIDEO_ID_REGEX.matches(it) } ?: return@mapNotNull null
            MetaTrailer(
                source = "TMDB",
                type = video.type?.takeIf(String::isNotBlank),
                name = video.name?.takeIf(String::isNotBlank),
                ytId = ytId,
                lang = video.iso6391?.takeIf(String::isNotBlank)
            )
        }
        .distinctBy { it.ytId }
}
internal fun TmdbMetadataService.rankTmdbTrailers(results: List<TmdbVideoResult>, preferredLanguage: String): List<TmdbVideoResult> {
    fun typePriority(type: String?): Int = when (type?.trim()?.lowercase(Locale.US)) {
        "trailer" -> 0
        "teaser" -> 1
        "clip" -> 2
        "featurette" -> 3
        else -> 4
    }

    return results
        .asSequence()
        .filter { video ->
            video.site.equals("YouTube", ignoreCase = true) &&
                !video.key.isNullOrBlank()
        }
        .sortedWith(
            // Notflix: Latin American Spanish before Castilian when that is the chosen language.
            compareBy<TmdbVideoResult> { com.nuvio.tv.data.trailer.regionRank(it.iso31661, preferredLanguage) }
                .thenBy { typePriority(it.type) }
                .thenByDescending { it.official == true }
                .thenByDescending { it.publishedAt.orEmpty() }
        )
        .toList()
}

suspend fun TmdbMetadataService.fetchEpisodeRatings(
    tmdbId: Int,
    seasonNumbers: List<Int>,
    language: String = "en"
): Map<Pair<Int, Int>, Double> {
    if (tmdbId <= 0 || seasonNumbers.isEmpty()) return emptyMap()
    return fetchEpisodeEnrichment(
        tmdbId = tmdbId.toString(),
        seasonNumbers = seasonNumbers,
        language = language
    ).mapNotNull { (key, info) ->
        info.voteAverage?.takeIf { it > 0.0 }?.let { key to it }
    }.toMap()
}
