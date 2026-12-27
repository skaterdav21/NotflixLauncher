package com.nuvio.tv.radio

import android.content.Context
import com.nuvio.tv.music.MusicProfilePrefs
import com.nuvio.tv.music.MusicRuntime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Sends the songs radio stations name to Last.fm, when turned on in Music settings (off by default).
 * A stream only says "Artist - Title" when a song starts, with no length, so a song counts once the next
 * one starts on the same station and it was heard for at least a minute (and no more than 15, which
 * means playback was paused in between). Jingles, ads, news and the station's own name aren't sent.
 */
object RadioScrobble {
    private const val PREFS_NAME = "nuvio_radio_scrobble"
    private const val KEY_ENABLED = "scrobble_to_lastfm"
    private const val MIN_HEARD_MS = 60_000L
    private const val MAX_HEARD_MS = 15 * 60_000L

    /** Words that mark a station's own announcements rather than a song, and web addresses. */
    private val NOT_SONGS = Regex(
        """\b(advert\w*|commercial|reclame|werbung|jingle|news|nieuws|nachrichten|traffic|verkeer|unknown)\b|www\.|https?:"""
    )

    private data class Heard(val stationSongId: String, val artist: String, val title: String, val startedAtMs: Long)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var current: Heard? = null

    private val _enabled = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val prefs = MusicProfilePrefs(PREFS_NAME) { _enabled.value = it.boolean(KEY_ENABLED) }

    fun init(context: Context) = prefs.init(context)

    fun reload() = prefs.reload()

    fun removeProfile(context: Context, id: Int) = prefs.removeProfile(context, id)

    fun setEnabled(on: Boolean) {
        _enabled.value = on
        current = null
        prefs.put(KEY_ENABLED, on)
    }

    /** The station playing as radio song [songId] (named [stationName]) now says [text] is on air. */
    @Synchronized
    fun onAir(songId: String, stationName: String, text: String) {
        if (!_enabled.value) return
        val now = System.currentTimeMillis()
        val before = current
        val song = songOf(text, stationName)
        // The same song said again (streams repeat it): nothing changes.
        if (before != null && before.stationSongId == songId && song != null && before.artist == song.first && before.title == song.second) return
        current = song?.let { Heard(songId, it.first, it.second, now) }
        if (before != null && before.stationSongId == songId) {
            val heard = now - before.startedAtMs
            if (heard in MIN_HEARD_MS..MAX_HEARD_MS) {
                scope.launch { MusicRuntime.current?.musicScrobbler?.radioScrobble(before.artist, before.title, before.startedAtMs / 1000L, heard) }
            }
        }
        if (song != null) {
            scope.launch { MusicRuntime.current?.musicScrobbler?.radioNowPlaying(song.first, song.second) }
        }
    }

    /** Artist and title from the stream's text, or null when it doesn't read as a song. */
    internal fun songOf(text: String, stationName: String): Pair<String, String>? {
        val target = RadioSongLike.parse(text) ?: return null
        val artist = target.artist.trim()
        val title = target.title.trim()
        if (artist.length < 2 || title.length < 2) return null
        if (title.all { it.isDigit() || it.isWhitespace() }) return null
        val station = stationName.trim().lowercase()
        val lower = text.lowercase()
        if (station.isNotBlank() && (station in lower || artist.lowercase() in station || title.lowercase() in station)) return null
        if (NOT_SONGS.containsMatchIn(lower)) return null
        return artist to title
    }
}
