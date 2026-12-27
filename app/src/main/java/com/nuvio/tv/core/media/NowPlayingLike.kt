package com.nuvio.tv.core.media

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.music.bitchord.data.sources.TrackMatcher
import com.nuvio.tv.music.InAppMusic
import com.nuvio.tv.music.MusicLikes
import com.nuvio.tv.music.MusicMatchKeys
import com.nuvio.tv.music.MusicRuntime
import com.nuvio.tv.music.StoredSong
import com.nuvio.tv.radio.RadioSongLike
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The heart on the Now Playing cards: whether the song is in Liked Songs, and what pressing it does. */
class NowPlayingHeart(val liked: Boolean, val toggle: () -> Unit)

/**
 * The heart for [now], or null when there is no song to like (a nuTube video, a station that doesn't say what's on,
 * an app that names no artist, Music that won't open). Nuvio's own Music likes the song itself. A radio station and
 * another app only give a title and artist, so that song is looked up on YouTube Music.
 */
@Composable
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
fun rememberNowPlayingHeart(now: NowPlayingInfo): NowPlayingHeart? {
    val context = LocalContext.current
    // Liked Songs belong to Music, which is closed until something needs it.
    LaunchedEffect(Unit) {
        runCatching { InAppMusic.open(context).let { music -> withContext(Dispatchers.IO) { music.musicLibrary.init(context) } } }
    }
    val library = MusicRuntime.open.collectAsState().value?.musicLibrary ?: return null
    val onAir by RadioSongLike.onAir.collectAsState()
    val songs by library.liked.collectAsState()
    if (now.source == NowPlayingSource.MUSIC) {
        val id = now.videoId ?: return null
        return NowPlayingHeart(remember(songs, id) { songs.any { it.videoId == id } }) {
            InAppMusic.state.value.song?.takeIf { it.videoId == id }?.let(MusicLikes::toggle)
        }
    }
    val named = remember(now.source, now.title, now.subtitle, now.videoId, onAir) { NowPlayingLike.named(now, onAir) }
        ?: return null
    // Keyed, so a new song never shows the heart of the one before it.
    val liked = key(named) {
        produceState(false, songs) {
            value = withContext(Dispatchers.Default) { NowPlayingLike.findAll(songs, named).isNotEmpty() }
        }.value
    }
    return NowPlayingHeart(liked) { RadioSongLike.toggle(context, named, exact = now.source == NowPlayingSource.EXTERNAL) }
}

internal object NowPlayingLike {
    /** The song named by the station on air or by another app, or null when that isn't known. */
    fun named(now: NowPlayingInfo, onAir: RadioSongLike.OnAir?): TrackMatcher.Target? = when (now.source) {
        NowPlayingSource.RADIO -> onAir?.takeIf { it.songId == now.videoId }?.let { RadioSongLike.parse(it.text) }
        NowPlayingSource.EXTERNAL -> TrackMatcher.Target(now.title, now.subtitle).takeIf { now.subtitle.isNotBlank() }
        NowPlayingSource.MUSIC, NowPlayingSource.NUTUBE -> null
    }

    /** The liked songs [named] is: by exact title and artist (an album and a single version can both be liked), or by what an earlier like found. */
    fun findAll(songs: List<StoredSong>, named: TrackMatcher.Target): List<StoredSong> {
        val foundId = RadioSongLike.foundId(named)
        val key = MusicMatchKeys.song(named.title, named.artist).takeIf { named.artist.isNotBlank() }
        return songs.filter {
            it.videoId == foundId || (key != null && it.artist.isNotBlank() && MusicMatchKeys.song(it.title, it.artist) == key)
        }
    }
}
