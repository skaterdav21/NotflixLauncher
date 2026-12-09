package com.nuvio.tv.core.tmdb

import android.util.Log
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.data.remote.api.TmdbApi
import java.util.concurrent.ConcurrentHashMap

/**
 * Launcher: lets [TmdbService.ensureTmdbId] resolve `tvdb:` IDs (what many anime and TV catalogs use) to a TMDB ID
 * through TMDB's find-by-TVDB-ID lookup, so those items get the same TMDB posters, logos, translated synopses and
 * episode data as items that carry an IMDb or TMDB ID. Fork file.
 */
object TvdbToTmdb {
    private const val TAG = "TvdbToTmdb"
    private val cache = ConcurrentHashMap<String, Int>()

    /** The numeric TVDB id inside ids like "tvdb:81189", "series:tvdb:81189" or "tvdb:81189:2:5"; null for other ids. */
    fun tvdbIdOf(videoId: String): String? {
        val id = videoId.trim().removePrefix("series:").removePrefix("movie:")
        if (!id.startsWith("tvdb:", ignoreCase = true)) return null
        return id.substring(5).substringBefore(':').substringBefore('/').trim()
            .takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
    }

    /** [mediaType] is "movie", or anything else for a series. Null when TMDB has no match or the call fails. */
    suspend fun resolve(api: TmdbApi, tvdbId: String, mediaType: String): Int? {
        val movie = mediaType.equals("movie", ignoreCase = true) || mediaType.equals("film", ignoreCase = true)
        val key = "$tvdbId:${if (movie) "movie" else "tv"}"
        cache[key]?.let { return it }
        return try {
            val response = api.findByExternalId(tvdbId, BuildConfig.TMDB_API_KEY, "tvdb_id")
            val body = response.body()
            val found = if (movie) body?.movieResults?.firstOrNull() else body?.tvResults?.firstOrNull()
            found?.id?.also { cache[key] = it }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "TVDB $tvdbId -> TMDB lookup failed: ${e.message}")
            null
        }
    }
}
