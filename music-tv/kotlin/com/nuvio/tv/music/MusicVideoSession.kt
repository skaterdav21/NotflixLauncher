package com.nuvio.tv.music

import android.os.SystemClock
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.model.Song
import com.nuvio.tv.radio.RadioStation
import com.nuvio.tv.ui.navigation.Screen
import com.nuvio.tv.youtube.NuTubeBackground
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A queue item that has a video on YouTube; your own files and stations are sound only. */
internal fun Song.hasMusicVideo(): Boolean =
    localUri == null &&
        !videoId.startsWith("local:") &&
        !videoId.startsWith("webdav:") &&
        !videoId.startsWith("navidrome:") &&
        !videoId.startsWith(MusicEmbyStore.PREFIX) &&
        !RadioStation.isRadio(this)

/** The place in the queue [direction] (1 or -1) from the current song, or null at its end. */
internal fun musicVideoTarget(state: MusicPlayerStore.State, direction: Int): Int? {
    if (state.index !in state.queue.indices) return null
    val target = state.index + direction
    return when {
        target in state.queue.indices -> target
        state.repeatMode == RepeatMode.ALL && state.queue.size > 1 -> if (direction > 0) 0 else state.queue.lastIndex
        else -> null
    }
}

/** Where a video is: the player's [atMs], but still [lastMs] while it loads, as the player says 0 until it has [played]. */
internal fun musicVideoPlace(lastMs: Long, atMs: Long, played: Boolean): Long = if (atMs > 0L || played) atMs else lastMs

/**
 * The playing song's music video, open in nuTube's player. The video starts where the song was, Previous and Next (and
 * the end of the video) move through Music's queue, and Back returns to Now Playing with the song carrying on from where
 * the video got to. The song itself stays paused meanwhile. Main thread.
 */
internal object MusicVideoSession {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watch: Job? = null
    private val lookup = MusicVideoLookup(scope)
    private var video: Song? = null
    @Volatile private var positionMs = 0L
    private var playedMs = 0L
    private var lastTickMs = 0L
    private var counted = false
    /** Music has already moved on by itself (the queue ended, or a song without a video), so Back only shows it. */
    private var songPlays = false

    private val player: MusicPlayerStore? get() = MusicRuntime.current?.musicPlayer

    /** The song's [song] video is about to open at [startMs]. */
    fun begin(song: Song, startMs: Long) {
        show(song, startMs)
        songPlays = false
        watch?.cancel()
        watch = scope.launch {
            var opened = false
            NuTubeBackground.route.collect { route ->
                when {
                    route?.startsWith("player") == true -> opened = true
                    !opened -> Unit
                    route == Screen.Music.route -> returnToSong()
                    else -> end()
                }
            }
        }
    }

    /** True while [videoId] is the music video showing. */
    fun owns(videoId: String?): Boolean = videoId != null && video?.videoId == videoId

    /** Where [videoId] starts, or null when it isn't Music's (nuTube's own saved place counts then). */
    fun startOf(videoId: String?): Long? = positionMs.takeIf { owns(videoId) }

    /** The queue is set to play one song over and over, so its video repeats too. */
    val repeatsOne: Boolean
        get() = player?.state?.value?.let { it.repeatMode == RepeatMode.ONE || (it.repeatMode == RepeatMode.ALL && it.queue.size <= 1) } == true

    /** What follows in the queue, for nuTube's Up Next card. */
    val nextSong: Song?
        get() = player?.state?.value?.let { state -> musicVideoTarget(state, 1)?.let(state.queue::get) }

    /** nuTube's player shows [videoId]: another video picked there ends this. */
    fun onPlayerShows(videoId: String?) {
        if (video != null && !owns(videoId)) end()
    }

    /** Where the video is. Enough of it counts as a listen, as a song does. */
    fun onProgress(videoId: String, atMs: Long, durationMs: Long, playing: Boolean) {
        val current = video?.takeIf { it.videoId == videoId } ?: return
        positionMs = musicVideoPlace(positionMs, atMs, played = playedMs > 0L)
        val now = SystemClock.elapsedRealtime()
        if (playing && lastTickMs > 0L) playedMs += (now - lastTickMs).coerceIn(0L, 2_000L)
        lastTickMs = if (playing) now else 0L
        if (!counted && playedMs >= minOf(30_000L, durationMs / 2)) {
            counted = true
            MusicListeningStore.record(current)
            player?.markListened(player?.state?.value?.song?.videoId.orEmpty())
        }
    }

    /**
     * Moves the queue by [direction] and gives its video to [onVideo]. A song without one plays in Music instead
     * ([onLeave]: the player should close). [onNone]: the queue has nothing there; when the video [ended] by itself,
     * Music then does what it does at the end of its queue.
     */
    fun move(direction: Int, ended: Boolean, onVideo: (Song) -> Unit, onLeave: () -> Unit, onNone: () -> Unit) {
        val music = player ?: return onNone()
        val target = musicVideoTarget(music.state.value, direction)
        if (target == null) {
            if (ended) {
                songPlays = true
                music.next(auto = true)
            }
            return onNone()
        }
        val song = music.state.value.queue[target]
        lookup.cancel()
        if (!song.hasMusicVideo() || MusicAddonRegistry.isAddonTrack(song.videoId)) {
            songPlays = true
            music.jumpTo(target)
            return onLeave()
        }
        music.jumpTo(target, play = false)
        lookup.select(song, resolve = { track ->
            withContext(Dispatchers.IO) { runCatching { YtMusicRepository.resolveVideo(track) }.getOrNull() }
        }) { found ->
            show(found, 0L)
            onVideo(found)
        }
    }

    /** The video carries on elsewhere, or something else was opened: the song stays paused where it was. */
    fun end() {
        video = null
        lookup.cancel()
        watch?.cancel()
    }

    private fun show(song: Song, startMs: Long) {
        video = song
        positionMs = startMs.coerceAtLeast(0L)
        playedMs = 0L
        lastTickMs = 0L
        counted = false
    }

    private fun returnToSong() {
        val shown = video ?: return
        val music = player
        val at = positionMs
        // Skipped on, and closed before the next video was found: that song starts from its beginning.
        val skipping = lookup.waiting
        if (music != null && !songPlays) {
            music.jumpTo(music.state.value.index, if (skipping) 0L else music.audioPositionForVideo(shown.videoId, at))
        }
        MusicLaunch.openNowPlaying()
        end()
    }
}
