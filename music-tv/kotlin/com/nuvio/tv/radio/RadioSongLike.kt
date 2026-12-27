package com.nuvio.tv.radio

import com.nuvio.tv.music.InAppMusic
import android.content.Context
import android.widget.Toast
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.model.SearchFilter
import com.music.bitchord.data.model.SearchResult
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.sources.TrackMatcher
import com.nuvio.tv.R
import com.nuvio.tv.core.media.NowPlayingLike
import com.nuvio.tv.music.MusicLikes
import com.nuvio.tv.music.MusicRuntime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Saves the song a radio station is playing: the station's "Artist - Title" is looked up on
 * YouTube Music, and the best match goes into Liked Songs (and the account's likes when signed in)
 * or into one of your playlists.
 */
object RadioSongLike {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** The song on air and the radio song id (radio:<uuid>) of the station it came from. */
    data class OnAir(val songId: String, val text: String)

    private val _onAir = MutableStateFlow<OnAir?>(null)
    val onAir: StateFlow<OnAir?> = _onAir.asStateFlow()

    /** What earlier likes found, so their heart shows as liked though YouTube Music names them differently. */
    private val found = ConcurrentHashMap<TrackMatcher.Target, String>()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    /** Notes the song on air for [songId], from the stream's metadata, and returns its text. */
    fun noteOnAir(songId: String?, text: String?): String? {
        if (songId != null && text != null) {
            _onAir.value = OnAir(songId, text)
            RadioScrobble.onAir(songId, InAppMusic.state.value.song?.title.orEmpty(), text)
        }
        return text
    }

    /** What's on air for the playing radio [song], or null when the station hasn't said. */
    fun onAirFor(song: Song?): String? =
        _onAir.value?.takeIf { song != null && RadioStation.isRadio(song) && it.songId == song.videoId }?.text

    /** Splits "Artist - Title". Text with no dash is taken as the title alone. */
    internal fun parse(text: String): TrackMatcher.Target? {
        val clean = text.trim()
        if (clean.isBlank()) return null
        val dash = clean.indexOf(" - ")
        if (dash < 0) return TrackMatcher.Target(title = clean)
        val artist = clean.substring(0, dash).trim()
        val title = clean.substring(dash + 3).trim()
        return if (title.isBlank()) TrackMatcher.Target(title = artist) else TrackMatcher.Target(title = title, artist = artist)
    }

    /** The heart of the playing radio [song]: likes what's on air, or takes it out of Liked Songs when it is in there. */
    fun toggleOnAir(context: Context, song: Song?) {
        val target = onAirFor(song)?.let(::parse)
        if (target == null || !unlike(target)) saveOnAir(context, song, playlistId = null)
    }

    /** Likes the song [target] names, or takes it out of Liked Songs when it is in there. [exact] as in [like]. */
    fun toggle(context: Context, target: TrackMatcher.Target, exact: Boolean) {
        if (!unlike(target)) like(context, target, exact)
    }

    /** Takes every liked version of [target] out, in the library and on the account; false when none is liked. */
    private fun unlike(target: TrackMatcher.Target): Boolean {
        val liked = MusicRuntime.current?.musicLibrary?.liked?.value.orEmpty()
        val songs = NowPlayingLike.findAll(liked, target)
        songs.forEach { MusicLikes.toggle(it.toSong()) }
        return songs.isNotEmpty()
    }

    /**
     * Adds what's on air for the playing radio [song] to the playlist [playlistId], or to Liked
     * Songs when it is null. Says how it went in a toast.
     */
    fun saveOnAir(context: Context, song: Song?, playlistId: String?) {
        val text = onAirFor(song)
        val target = text?.let(::parse)
        val app = context.applicationContext
        if (text == null || target == null) {
            toast(app, app.getString(R.string.radio_like_no_song))
            return
        }
        save(app, text, target, playlistId, exact = false)
    }

    /**
     * Likes the song [target] names. With [exact] only when YouTube Music has that very song, not a near match.
     * Says how it went in a toast.
     */
    private fun like(context: Context, target: TrackMatcher.Target, exact: Boolean) {
        val text = listOf(target.artist, target.title).filter { it.isNotBlank() }.joinToString(" - ")
        save(context.applicationContext, text, target, playlistId = null, exact = exact)
    }

    /** The YouTube Music song an earlier like found for [target]. */
    internal fun foundId(target: TrackMatcher.Target): String? = found[target]

    private fun save(app: Context, text: String, target: TrackMatcher.Target, playlistId: String?, exact: Boolean) {
        if (_busy.value) return
        _busy.value = true
        scope.launch {
            val match = runCatching { find(target, exact) }.getOrNull()
            if (match != null) found[target] = match.videoId
            val message = if (match == null) app.getString(R.string.radio_like_not_found, text)
            else runCatching { keep(app, match, playlistId) }.getOrElse { app.getString(R.string.radio_like_not_found, text) }
            _busy.value = false
            withContext(Dispatchers.Main) { toast(app, message) }
        }
    }

    /** Puts [match] in the playlist [playlistId], or in Liked Songs when it is null, and says so. */
    private suspend fun keep(app: Context, match: Song, playlistId: String?): String {
        val music = InAppMusic.open(app)
        val library = music.musicLibrary
        library.init(app)
        val name = "${match.title} \u00b7 ${match.artist}"
        if (playlistId != null) {
            library.addToPlaylist(playlistId, match)
            return app.getString(R.string.radio_playlist_done, name, library.playlists.value.firstOrNull { it.id == playlistId }?.name.orEmpty())
        }
        if (!library.isLiked(match.videoId) && library.toggleLike(match)) music.musicAccountRepository.syncLike(match, true)
        return app.getString(R.string.radio_like_done, name)
    }

    internal suspend fun find(target: TrackMatcher.Target, exact: Boolean = false): Song? {
        val query = listOf(target.artist, target.title).filter { it.isNotBlank() }.joinToString(" ")
        val rows = YtMusicRepository.search(query, SearchFilter.SONGS).getOrThrow()
        val candidates = rows.mapNotNull {
            when (it) {
                is SearchResult.TopTrack -> it.song
                is SearchResult.Track -> it.song
                else -> null
            }
        }.filter { it.videoId.isNotBlank() }
        if (exact) return TrackMatcher.bestOfficialAudioForVideo(candidates, target)
        return TrackMatcher.best(candidates, target) ?: candidates.firstOrNull { !it.isVideo }
    }

    private fun toast(context: Context, message: String) {
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }
}
