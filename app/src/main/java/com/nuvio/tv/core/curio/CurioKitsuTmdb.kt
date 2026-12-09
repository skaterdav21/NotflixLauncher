package com.nuvio.tv.core.curio

import android.content.Context
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.data.remote.api.KitsuApi
import com.nuvio.tv.data.remote.api.TmdbApi
import com.nuvio.tv.livetv.calendar.AnimeIdMap
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Finds the TMDB id of a Kitsu anime, so its trailer can be looked up the same way as any other title.
 *
 * First asks Fribb's anime-list, which maps a Kitsu id straight to its TMDB show or film. Only when that has no
 * answer does it fall back to Kitsu's own mappings: the TheTVDB id, looked up in TMDB. A title with no match in
 * either has no trailer.
 */
@Singleton
class CurioKitsuTmdb @Inject constructor(
    @ApplicationContext private val context: Context,
    private val kitsuApi: KitsuApi,
    private val tmdbApi: TmdbApi,
) {
    /** Found ids, keyed by Kitsu id and media type. Only found ids are kept, so a failed lookup is tried again. */
    private val found = HashMap<String, String>()
    private val fribb = AnimeIdMap(File(context.filesDir, "curio"))

    /** The TMDB id for the Kitsu title [kitsuId] (the number after "kitsu:"), or null. [mediaType] is "movie" or "series". */
    suspend fun tmdbIdFor(kitsuId: String, mediaType: String): String? {
        val key = "$kitsuId:$mediaType"
        found[key]?.let { return it }

        fribbTmdbId(kitsuId, mediaType)?.let { id ->
            found[key] = id
            return id
        }

        // Kitsu writes a season as "305074/2" (series id, then season number), so only the id before the slash is the series.
        val tvdbId = runCatching { kitsuApi.mappings(kitsuId).data }.getOrNull()
            ?.firstNotNullOfOrNull { mapping ->
                mapping.attributes.takeIf { it.externalSite == "thetvdb" }?.externalId
            }
            ?.substringBefore('/')
            ?.toIntOrNull()
            ?: return null

        val response = runCatching {
            tmdbApi.findByExternalId(tvdbId.toString(), BuildConfig.TMDB_API_KEY, "tvdb_id").body()
        }.getOrNull() ?: return null
        val tmdbId = if (mediaType == "movie") {
            response.movieResults?.firstOrNull()?.id
        } else {
            response.tvResults?.firstOrNull()?.id
        } ?: return null

        found[key] = tmdbId.toString()
        return tmdbId.toString()
    }

    /**
     * The TMDB id Fribb's list gives a Kitsu title, or null when it has none. The list is refreshed at most weekly,
     * and a failed refresh keeps the last one. Any failure here only means the fallback is used.
     */
    private suspend fun fribbTmdbId(kitsuId: String, mediaType: String): String? = try {
        try {
            fribb.refreshIfDue()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Keep the last index.
        }
        val row = fribb.lookup(listOf("k:$kitsuId"))["k:$kitsuId"]
        (if (mediaType == "movie") row?.tmdbMovie else row?.tmdbTv)?.toString()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
}
