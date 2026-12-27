package com.nuvio.tv.youtube

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.music.bitchord.data.model.Song
import com.nuvio.tv.music.InAppMusic
import com.nuvio.tv.music.MusicVideoSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/**
 * A nuTube video carries on when you leave it with one of the player's two buttons: Play Audio in Background (the
 * sound alone) or Picture-in-Picture (its picture too, in Nuvio's small window). Leaving any other way stops it, unless
 * Settings › Music keeps videos playing ([YouTubeSettings.keepPlayingOnBack]): a playing one then goes on as audio. The
 * video player only lives while its screen is open, so the sound is handed to Music's background player (InAppMusic),
 * at the same moment. Opening the video again starts it where the audio got to, and the audio stops once the video is
 * playing.
 *
 * Everything here runs on the main thread.
 */
object NuTubeBackground {
    private const val TAG = "NuTubeBackground"
    /** After the player screen goes: long enough to see whether another video took its place (up next, a new pick). */
    private const val SETTLE_MS = 400L
    /** After one of the two buttons it is known to carry on: no silence to wait out. */
    private const val PRESSED_SETTLE_MS = 50L
    /** Not worth carrying on this close to the end. */
    private const val END_MARGIN_MS = 5_000L
    /** Paused this long, the video is let go: the audio stops and Now playing no longer shows it. */
    private const val IDLE_MS = 10 * 60 * 1000L

    /** How a video carries on: its sound alone, or with its picture in the small window. */
    enum class CarryOn { AUDIO, WINDOW }

    /** What the player was showing, kept up to date while it plays. */
    data class Snapshot(
        val videoId: String,
        val title: String,
        val channel: String?,
        val poster: String?,
        val positionMs: Long,
        val durationMs: Long,
        val playing: Boolean,
        val live: Boolean,
        /** When [positionMs] was read (elapsedRealtime). The player reports its position every half second or so. */
        val atMs: Long = android.os.SystemClock.elapsedRealtime()
    )

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var startJob: Job? = null
    private var syncJob: Job? = null
    private var idleJob: Job? = null
    private var appContext: Context? = null

    private val _route = MutableStateFlow<String?>(null)
    /** The route on screen now, to watch (the small window hides over a player). */
    val route: StateFlow<String?> = _route.asStateFlow()

    /** The route on screen now, set by the nav host. */
    var currentRoute: String?
        get() = _route.value
        set(value) { _route.value = value }

    /** Nuvio is on screen (MainActivity's onStart / onStop): closing the app never starts the audio. */
    @Volatile var appVisible: Boolean = true

    private val _videoId = MutableStateFlow<String?>(null)
    /** The nuTube video playing as audio right now, or null. */
    val videoId: StateFlow<String?> = _videoId.asStateFlow()

    /** A video to open in the player again. [fromNuTube]: chosen from nuTube in the side menu (Back returns there). */
    data class Reopen(val videoId: String, val fromNuTube: Boolean)

    private val _reopen = MutableSharedFlow<Reopen>(extraBufferCapacity = 1)
    /** Videos to open in the player again (OK on the Now playing card, or nuTube in the side menu). */
    val reopenRequests: SharedFlow<Reopen> = _reopen.asSharedFlow()

    /** The button just pressed in the player, until its screen has gone. */
    private var leavingAs: CarryOn? = null

    /** The video carried on ([videoId]) shows its picture in the small window too. */
    var inWindow by androidx.compose.runtime.mutableStateOf(false)
        private set

    /** One of the player's two buttons: the video carries on as [mode] once the player closes, which the caller does next. */
    fun carryOnAs(mode: CarryOn) { leavingAs = mode }

    /** A phone's video was pulled down to the small window: it sits at the bottom right, and a paused one stays paused. */
    fun shrunk(context: Context, playing: Boolean) {
        com.nuvio.tv.launcher.PipWindow.toCorner(context)
        stayPaused = !playing
    }
    private var stayPaused = false

    /** A phone's video is being pulled down: its sound is looked up meanwhile, so it carries on sooner. */
    fun getReady(context: Context, videoId: String?) {
        videoId ?: return
        scope.launch { runCatching { InAppMusic.getReady(context, videoId) } }
    }

    /** True while [song] is a nuTube video carried on as audio (Music leaves it alone then). */
    fun owns(song: Song?): Boolean = song != null && song.videoId == _videoId.value

    /** The nuTube player screen has gone. Carries the video on when one of its two buttons closed it, or the setting says to.
     *  A [musicVideo] left any other way goes back to its song in Music. */
    fun onPlayerLeft(context: Context, last: Snapshot?, musicVideo: Boolean = false) {
        val pressed = leavingAs
        leavingAs = null
        last ?: return
        val mode = pressed ?: if (last.playing && !musicVideo && YouTubeSettings.keepPlayingOnBack(context)) CarryOn.AUDIO else return
        // Where the video actually stopped: its last reported position plus the time since (it was playing until
        // now), so the sound neither repeats nor skips what was just heard.
        val since = (android.os.SystemClock.elapsedRealtime() - last.atMs).coerceIn(0L, 2_000L)
        val stoppedAt = last.copy(
            positionMs = (last.positionMs + if (last.playing) since else 0L)
                .let { if (last.durationMs > 0) it.coerceAtMost(last.durationMs) else it }
        )
        startAfterLeaving(context, stoppedAt, mode, if (pressed != null) PRESSED_SETTLE_MS else SETTLE_MS)
    }

    private fun startAfterLeaving(context: Context, last: Snapshot, mode: CarryOn, settle: Long) {
        val app = context.applicationContext
        // A live one only in the window, which plays it itself (NuTubeLiveWindow).
        if (last.live && mode != CarryOn.WINDOW) return
        if (!last.live && last.durationMs > 0 && last.positionMs >= last.durationMs - END_MARGIN_MS) return
        main.postDelayed({
            // Another video (up next, previous, a related pick) took its place, or the app is closing: nothing to carry on.
            if (currentRoute?.startsWith("player") == true || !appVisible) return@postDelayed
            start(app, last, mode)
        }, settle)
    }

    private var current: Snapshot? = null

    /** Where [videoId]'s sound carries on from, for the window's picture while the sound itself is still loading. */
    internal fun startedAt(videoId: String): Long = current?.takeIf { it.videoId == videoId }?.positionMs ?: 0L

    private fun start(context: Context, s: Snapshot, mode: CarryOn) {
        current = s
        Log.i(TAG, "carrying on ${s.videoId} as $mode from ${s.positionMs / 1000}s")
        appContext = context
        inWindow = mode == CarryOn.WINDOW
        if (s.live) {
            InAppMusic.pause()
            NuTubeLiveWindow.open(s.videoId, plays = !stayPaused)
            stayPaused = false
            _videoId.value = s.videoId
            return
        }
        _videoId.value = s.videoId
        val song = Song(
            videoId = s.videoId,
            title = s.title,
            artist = s.channel.orEmpty(),
            thumbnailUrl = s.poster?.takeIf { it.isNotBlank() } ?: "https://i.ytimg.com/vi/${s.videoId}/hqdefault.jpg",
            isVideo = true
        )
        startJob?.cancel()
        val quiet = stayPaused
        stayPaused = false
        startJob = scope.launch {
            // The links the video just played from. Not worth a wait: without them Music looks the video up itself.
            kotlinx.coroutines.withTimeoutOrNull(LINKS_MS) { runCatching { InAppMusic.getReady(context, s.videoId) } }
            InAppMusic.playFrom(context, song, s.positionMs)
            if (quiet) InAppMusic.pause()
        }
        followProgress(context, s)
    }

    /**
     * Keeps nuTube's own resume point (and your YouTube history) at the audio's position, so the video opens where
     * the audio got to. Stops following once Music moves on to something else.
     */
    private fun followProgress(context: Context, s: Snapshot) {
        syncJob?.cancel()
        syncJob = scope.launch {
            var lastSaved = -1L
            var seen = false
            InAppMusic.state.collect { state ->
                val ours = state.song?.videoId == s.videoId && _videoId.value == s.videoId
                if (ours) seen = true
                // Until Music has picked the track up, the state still shows what it had before.
                if (!ours) {
                    if (seen) {
                        // Music moved on to something else (a song picked in Music): that is what shows now.
                        if (_videoId.value == s.videoId) _videoId.value = null
                        idleJob?.cancel()
                        idleJob = null
                        syncJob?.cancel()
                    }
                    return@collect
                }
                // Left paused for a long while: let it go.
                if (state.isPlaying || state.isBuffering) {
                    idleJob?.cancel()
                    idleJob = null
                } else if (idleJob == null) {
                    idleJob = scope.launch {
                        kotlinx.coroutines.delay(IDLE_MS)
                        Log.i(TAG, "paused for a long while; letting ${s.videoId} go")
                        stop()
                    }
                }
                val pos = state.positionMs
                if (pos <= 0L || kotlin.math.abs(pos - lastSaved) < 1_000L) return@collect
                lastSaved = pos
                save(context, s, pos, state.durationMs.takeIf { it > 0 } ?: s.durationMs)
            }
        }
    }

    private fun save(context: Context, s: Snapshot, positionMs: Long, durationMs: Long) {
        val contentId = YouTubeProgress.ID_PREFIX + s.videoId
        com.nuvio.tv.livetv.record.RecordingResume.save(context, contentId, positionMs, durationMs)
        YouTubeProgress.record(context, contentId, positionMs, durationMs, s.title, s.channel, s.poster)
    }

    /** OK on the Now playing card: open the video again, where the audio got to. */
    fun requestReopen(videoId: String) {
        _reopen.tryEmit(Reopen(videoId, fromNuTube = false))
    }

    /**
     * nuTube picked in the side menu while its video plays as audio: the video opens again (over the nuTube page),
     * instead of the page alone. False when nothing is carried on, or when the video is in the small window (which has
     * its own Full Screen), so the menu opens the page as usual.
     */
    fun reopenFromMenu(): Boolean {
        if (inWindow) return false
        val id = _videoId.value ?: return false
        return _reopen.tryEmit(Reopen(id, fromNuTube = true))
    }

    /**
     * A video is playing in the player (any video): the carried-on audio stops. Its position was already saved, so
     * the same video picks up from it.
     */
    fun onVideoPlaying() {
        val id = _videoId.value ?: return
        Log.i(TAG, "video is playing; stopping the audio")
        // Keep the exact spot, in case this wasn't the same video and it is opened again later.
        val s = current
        val ctx = appContext
        if (s != null && ctx != null && s.videoId == id && !s.live) {
            save(ctx, s, InAppMusic.currentPositionMs(), InAppMusic.state.value.durationMs.takeIf { it > 0 } ?: s.durationMs)
        }
        InAppMusic.pause()
        release()
    }

    /** The carried-on audio reached the end of the video: it counts as watched, as in the player. */
    fun onAudioEnded() {
        val s = current
        val ctx = appContext
        if (s != null && ctx != null && s.durationMs > 0) save(ctx, s, s.durationMs, s.durationMs)
        release()
    }

    /**
     * Something else takes over (a film, a show or Live TV starting), or it sat paused too long: the carried-on
     * audio stops and Now playing lets it go. Its place in the video was already saved.
     */
    fun stop() {
        if (_videoId.value == null) return
        InAppMusic.pause()
        release()
    }

    private fun release() {
        startJob?.cancel()
        startJob = null
        syncJob?.cancel()
        syncJob = null
        idleJob?.cancel()
        idleJob = null
        _videoId.value = null
        NuTubeLiveWindow.close()
        com.nuvio.tv.core.media.NowPlaying.forgetInApp()
    }

    /** True while a carried-on video is sounding, so starting a player shouldn't silence it yet. */
    val isCarrying: Boolean get() = _videoId.value != null
}

private const val LINKS_MS = 1_500L

/** This close to the sound, the video takes over as it is. */
private const val NEAR_MS = 2_500L

/** The grown window covers a video that still loads for at most this long: shorter, and a slow one showed black. */
private const val GROWN_COVERS_MS = 8_000L

/**
 * The nuTube player screen's part in [NuTubeBackground]: keeps what the player shows (read in a coroutine, so the
 * screen doesn't recompose on every tick), hands it to the audio when the screen goes, and stops carried-on audio once
 * a video plays (moving the same video to exactly where the audio is first, so nothing is heard twice). If the video
 * never starts, the audio stops after a while anyway rather than playing over the player.
 */
@androidx.compose.runtime.Composable
fun NuTubeBackgroundPlayerHooks(
    arguments: android.os.Bundle?,
    videoId: String?,
    player: com.nuvio.tv.ui.screens.player.PlayerViewModel,
    info: () -> YtVideoInfo?
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val snapshot = androidx.compose.runtime.remember(videoId) { arrayOfNulls<NuTubeBackground.Snapshot>(1) }
    val musicVideo = androidx.compose.runtime.remember(videoId) { MusicVideoSession.owns(videoId) }
    androidx.compose.runtime.LaunchedEffect(videoId) {
        MusicVideoSession.onPlayerShows(videoId)
        val id = videoId ?: return@LaunchedEffect
        kotlinx.coroutines.flow.combine(player.playbackTimeline, player.uiState) { t, ui -> t to ui.isPlaying }
            .collect { (t, playing) ->
                val i = info()
                val live = t.isLive || i?.isLive == true || arguments?.getString("youtubeLive") == "true"
                // A live video often has no length.
                if (t.duration <= 0 && !live) return@collect
                MusicVideoSession.onProgress(id, t.currentPosition, t.duration, playing)
                snapshot[0] = NuTubeBackground.Snapshot(
                    videoId = id,
                    title = i?.title ?: arguments?.getString("title").orEmpty(),
                    channel = i?.author,
                    poster = arguments?.getString("poster"),
                    positionMs = t.currentPosition,
                    durationMs = t.duration,
                    playing = playing,
                    live = live
                )
            }
    }
    androidx.compose.runtime.DisposableEffect(videoId) {
        onDispose { if (videoId != null) NuTubeBackground.onPlayerLeft(context, snapshot[0], musicVideo) }
    }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        player.uiState.collect { ui ->
            if (!ui.isPlaying) return@collect
            val carried = NuTubeBackground.videoId.value ?: return@collect
            if (carried == videoId && NuTubeLiveWindow.videoId != carried) {
                val audioAt = InAppMusic.currentPositionMs()
                // From the small window it starts about where the sound is: another jump would only make it load again.
                val near = NuTubeHandoff.growing != null && kotlin.math.abs(player.playbackTimeline.value.currentPosition - audioAt) < NEAR_MS
                if (audioAt > 0 && !near) player.onEvent(com.nuvio.tv.ui.screens.player.PlayerEvent.OnSeekTo(audioAt))
                // The grown window stands in for the video until it plays from there.
                if (NuTubeHandoff.growing != null && !near) kotlinx.coroutines.withTimeoutOrNull(GROWN_COVERS_MS) {
                    kotlinx.coroutines.delay(100L)
                    player.uiState.first { it.isPlaying && !it.isBuffering }
                }
            }
            NuTubeBackground.onVideoPlaying()
            NuTubeHandoff.grown()
        }
    }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(15_000L)
        NuTubeBackground.onVideoPlaying()
        NuTubeHandoff.grown()
    }
}
