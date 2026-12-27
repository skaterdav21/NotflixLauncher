package com.nuvio.tv.music

import android.content.Context
import com.music.bitchord.data.model.Song
import com.nuvio.tv.R
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.livetv.ui.plainError
import com.nuvio.tv.music.spotifyweb.Query
import com.nuvio.tv.music.spotifyweb.SPOTIFY_USER_AGENT
import com.nuvio.tv.music.spotifyweb.SpotifyTrack
import com.nuvio.tv.music.spotifyweb.allPages
import com.nuvio.tv.music.spotifyweb.parseTracks
import com.nuvio.tv.music.spotifyweb.playlistVariables
import com.nuvio.tv.music.spotifyweb.spotifyQuery
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** What an import is doing or did: the text to show, in the app's language. */
data class SpotifyImportState(
    val busy: Boolean = false,
    val progress: String? = null,
    val result: String? = null,
    val error: String? = null
)

/**
 * Copies a public Spotify playlist into a playlist of yours. The track list is read from the playlist's embed page, and
 * past its first 100 with the visitor's token that page carries, so no Spotify account is needed.
 */
class MusicSpotifyImportStore internal constructor(private val library: MusicRuntime) {
    private val scope = CoroutineScope(SupervisorJob(library.job) + Dispatchers.Main)
    private val _state = MutableStateFlow(SpotifyImportState())
    val state: StateFlow<SpotifyImportState> = _state.asStateFlow()

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    private val idPattern = Regex("""(?:playlist/|playlist:)([A-Za-z0-9]+)""")

    /** Starts copying [playlistUrl]; the phone page and the TV both follow [state]. Main or any thread. */
    @Synchronized
    fun start(context: Context, playlistUrl: String) {
        if (_state.value.busy) return
        val texts = context.applicationContext.withAppLocale()
        if (idPattern.find(playlistUrl) == null) {
            _state.value = SpotifyImportState(error = texts.getString(R.string.music_integrations_paste_spotify_link))
            return
        }
        _state.value = SpotifyImportState(busy = true, progress = texts.getString(R.string.music_integrations_reading_playlist))
        scope.launch {
            _state.value = copyPlaylist(context.applicationContext, playlistUrl).fold(
                onSuccess = { SpotifyImportState(result = it) },
                onFailure = {
                    if (it is CancellationException) throw it
                    SpotifyImportState(error = plainError(texts, it, texts.getString(R.string.music_integrations_import_failed)))
                }
            )
        }
    }

    private suspend fun copyPlaylist(app: Context, playlistUrl: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val id = idPattern.find(playlistUrl.trim())?.groupValues?.getOrNull(1).orEmpty()
            val texts = app.withAppLocale()
            library.musicLibrary.init(app)
            val state = parseState(fetch("https://open.spotify.com/embed/playlist/$id"))
            val entity = state.getJSONObject("data").getJSONObject("entity")
            val name = entity.optString("name").ifBlank { texts.getString(R.string.music_screen_playlist) }
            val first = embedTracks(entity) ?: error(texts.getString(R.string.music_lib_none_found))
            val tracks = first + if (first.size < EMBED_LIMIT) emptyList() else restOf(id, state)
            val total = tracks.size
            val matcher = library.musicSpotify.matcher(app)
            val matchedSongs = ArrayList<Song>()
            tracks.chunked(MusicSpotifyMatcher.AT_ONCE).forEachIndexed { group, chunk ->
                matchedSongs += coroutineScope { chunk.map { async { matcher.find(it) } }.awaitAll() }.filterNotNull()
                val done = group * MusicSpotifyMatcher.AT_ONCE + chunk.size
                _state.value = SpotifyImportState(busy = true, progress = texts.getString(R.string.music_integrations_matched_tracks, done, total))
                if (done < total) delay(matcher.pauseMs)
            }
            matcher.save()
            if (matchedSongs.isEmpty()) {
                error(texts.getString(R.string.music_lib_none_found))
            }
            withContext(Dispatchers.Main) {
                val playlist = library.musicLibrary.createPlaylist(name)
                val added = matchedSongs.count { library.musicLibrary.addToPlaylist(playlist.id, it) }
                texts.getString(R.string.music_integrations_imported_tracks, added, total, playlist.name)
            }
        }
    }

    private fun fetch(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", SPOTIFY_USER_AGENT)
            .build()
        client.newCall(request).execute().use { response ->
            require(response.isSuccessful) { "Spotify returned HTTP ${response.code}." }
            return response.body?.string().orEmpty()
        }
    }

    /** The tracks after the embed page's first [EMBED_LIMIT]; none when Spotify won't give them. */
    private suspend fun restOf(id: String, state: JSONObject): List<SpotifyTrack> {
        val token = state.optJSONObject("settings")?.optJSONObject("session")?.optString("accessToken").orEmpty()
        if (token.isEmpty()) return emptyList()
        val headers = mapOf(
            "Authorization" to "Bearer $token", "app-platform" to "WebPlayer", "Accept" to "application/json", "User-Agent" to SPOTIFY_USER_AGENT
        )
        return try {
            allPages(start = EMBED_LIMIT) { offset -> parseTracks(spotifyQuery(Query.PLAYLIST, playlistVariables(id, offset), headers)) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun embedTracks(entity: JSONObject): List<SpotifyTrack>? {
        val list = entity.optJSONArray("trackList") ?: return null
        return (0 until list.length()).mapNotNull { i ->
            val track = list.optJSONObject(i) ?: return@mapNotNull null
            SpotifyTrack(
                id = track.optString("uri").substringAfterLast(':'),
                title = track.optString("title").trim(),
                artist = track.optString("subtitle").replace('\u00a0', ' ').trim(),
                durationMs = track.optInt("duration")
            ).takeIf { it.title.isNotEmpty() }
        }
    }

    private fun parseState(html: String): JSONObject {
        val match = Regex("""<script id="__NEXT_DATA__" type="application/json">(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)
            .find(html) ?: error("Spotify didn't return playlist details.")
        return JSONObject(match.groupValues[1]).getJSONObject("props").getJSONObject("pageProps").getJSONObject("state")
    }

    private companion object {
        /** The embed page lists no more than this. */
        const val EMBED_LIMIT = 100
    }
}
