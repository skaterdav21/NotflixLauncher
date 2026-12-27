package com.nuvio.tv.music

import android.content.Context
import com.music.bitchord.data.model.Song
import com.nuvio.tv.R
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.livetv.ui.plainError
import com.nuvio.tv.music.spotifyweb.SPOTIFY_LIKED
import com.nuvio.tv.music.spotifyweb.SpotifyLibrary
import com.nuvio.tv.music.spotifyweb.SpotifyPlaylist
import com.nuvio.tv.music.spotifyweb.SpotifyToken
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/** [playlists] of the linked account, Liked Songs first; empty when none is linked. */
data class MusicSpotifyState(val playlists: List<SpotifyPlaylist> = emptyList(), val loading: Boolean = false, val error: String? = null)

/** Under a playlist's name: that it is Spotify's, and whose. */
internal val SpotifyPlaylist.line: String get() = listOfNotNull("Spotify", owner?.takeIf { it.isNotBlank() }).joinToString(" · ")

/**
 * The linked Spotify account in Music: its playlists and Liked Songs, read live, so what you change in Spotify shows here.
 * Each opens as an ordinary playlist page ([MusicSpotifyPage]) and plays from YouTube Music. Main thread.
 */
class MusicSpotifyStore internal constructor(private val library: MusicRuntime) {
    private val scope = CoroutineScope(SupervisorJob(library.job) + Dispatchers.Main.immediate)
    private val json = Json { ignoreUnknownKeys = true }
    private val _state = MutableStateFlow(MusicSpotifyState())
    val state: StateFlow<MusicSpotifyState> = _state.asStateFlow()

    private var spotify: SpotifyLibrary? = null
    private var matcher: MusicSpotifyMatcher? = null
    private var reading: Job? = null
    private var readAt = 0L

    private fun spotify(app: Context) = spotify
        ?: SpotifyLibrary(SpotifyToken(app) { library.musicSpotifyWebSession.cookie(app) }).also { spotify = it }

    @Synchronized
    internal fun matcher(app: Context) = matcher ?: MusicSpotifyMatcher(library, app).also { matcher = it }

    /** Shows the playlists saved last time, then reads them again when that was a while ago or [force]d. */
    fun refresh(context: Context, force: Boolean = false) {
        val app = context.applicationContext
        if (reading?.isActive == true) return
        reading = scope.launch {
            withContext(Dispatchers.IO) { library.musicSpotifyWebSession.init(app) }
            if (!library.musicSpotifyWebSession.state.value.connected) return@launch
            if (_state.value.playlists.isEmpty()) withContext(Dispatchers.IO) { saved(app) }?.let { saved ->
                readAt = saved.at
                _state.update { it.copy(playlists = saved.playlists) }
            }
            if (!force && System.currentTimeMillis() - readAt in 0 until FRESH_MS) return@launch
            _state.update { it.copy(loading = true, error = null) }
            try {
                val liked = SpotifyPlaylist(SPOTIFY_LIKED, app.withAppLocale().getString(R.string.music_p2_liked_songs), imageUrl = LIKED_COVER)
                val playlists = listOf(liked) + spotify(app).playlists()
                readAt = System.currentTimeMillis()
                _state.value = MusicSpotifyState(playlists)
                withContext(Dispatchers.IO) { save(app, Saved(readAt, playlists)) }
                if (library.musicSpotifyWebSession.state.value.accountName == null) {
                    runCatching { spotify(app).accountName() }.getOrNull()?.let(library.musicSpotifyWebSession::setName)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = errorText(app, e)) }
            }
        }
    }

    /** A new sign-in: keeps it and reads its library. */
    fun signedIn(context: Context, cookie: String) {
        disconnect(context)
        library.musicSpotifyWebSession.save(context, cookie)
        refresh(context, force = true)
    }

    fun disconnect(context: Context) {
        reading?.cancel()
        spotify = null
        readAt = 0L
        _state.value = MusicSpotifyState()
        library.musicSpotifyWebSession.clear(context)
        SpotifyToken.clearCookies()
        file(context).delete()
    }

    /** Opens the page of [browseId] ([SPOTIFY_PAGE_PREFIX] and an id). Its caller closes it. */
    internal fun open(context: Context, browseId: String): MusicSpotifyPage {
        val app = context.applicationContext
        val spotify = spotify(app)
        return MusicSpotifyPage(scope, matcher(app), PlayerQueue(app)) { onPage -> spotify.tracks(browseId.removePrefix(SPOTIFY_PAGE_PREFIX), onPage) }
            .also { it.load() }
    }

    private inner class PlayerQueue(private val app: Context) : MusicSpotifyPage.Queue {
        private val player get() = library.musicPlayer
        override val songs get() = player.state.value.queue
        override fun play(songs: List<Song>, index: Int) {
            player.init(app)
            player.playQueue(songs, index)
        }
        override fun add(songs: List<Song>) = player.extendQueue(songs)
    }

    private fun errorText(app: Context, error: Throwable) = plainError(app, error, app.withAppLocale().getString(R.string.music_error_page))

    @Serializable
    private class Saved(val at: Long, val playlists: List<SpotifyPlaylist>)

    private fun file(context: Context) = File(context.filesDir, library.name("music_spotify.json"))
    private fun saved(app: Context): Saved? = runCatching { json.decodeFromString<Saved>(file(app).readText()) }.getOrNull()
    private fun save(app: Context, saved: Saved) {
        if (!library.removed) runCatching { file(app).writeText(json.encodeToString(saved)) }
    }

    private companion object {
        const val FRESH_MS = 30 * 60_000L
        /** Spotify's own picture for Liked Songs. */
        const val LIKED_COVER = "https://misc.scdn.co/liked-songs/liked-songs-640.png"
    }
}
