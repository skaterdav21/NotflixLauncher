package com.nuvio.tv.youtube

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.music.bitchord.data.model.Song
import com.nuvio.tv.music.MusicPlayer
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
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/**
 * A OneTube video carries on as audio when you leave it (Settings → OneTube → Keep playing in the
 * background). The video player only lives while its screen is open, so the sound is handed to Music's background
 * player (MusicPlayer), at the same moment. Opening the video again starts it where the audio got to, and the audio
 * stops once the video is playing.
 *
 * Everything here runs on the main thread.
 */
object OneTubeBackground {
    private const val TAG = "OneTubeBackground"
    /** After the player screen goes: long enough to see whether another video took its place (up next, a new pick). */
    private const val SETTLE_MS = 400L
    /** Not worth carrying on this close to the end. */
    private const val END_MARGIN_MS = 5_000L
    /** Paused this long, the video is let go: the audio stops and Now playing no longer shows it. */
    private const val IDLE_MS = 10 * 60 * 1000L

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
    /** The OneTube video playing as audio right now, or null. */
    val videoId: StateFlow<String?> = _videoId.asStateFlow()

    /** A video to open in the player again. [fromOneTube]: chosen from OneTube in the side menu (Back returns there). */
    data class Reopen(val videoId: String, val fromOneTube: Boolean)

    private val _reopen = MutableSharedFlow<Reopen>(extraBufferCapacity = 1)
    /** Videos to open in the player again (OK on the Now playing card, or OneTube in the side menu). */
    val reopenRequests: SharedFlow<Reopen> = _reopen.asSharedFlow()

    private const val PREFS = "onetube_background"
    private const val KEY_ENABLED = "keep_playing"

    /** Settings → OneTube → Keep playing in the background (off by default). */
    fun enabled(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, on: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, on).apply()
    }

    /** True while [song] is a OneTube video carried on as audio (Music leaves it alone then). */
    fun owns(song: Song?): Boolean = song != null && song.videoId == _videoId.value

    /** The OneTube player screen has gone. Carries the video on as audio when that's switched on. */
    fun onPlayerLeft(context: Context, last: Snapshot?) {
        last ?: return
        // Where the video actually stopped: its last reported position plus the time since (it was playing until
        // now), so the sound neither repeats nor skips what was just heard.
        val since = (android.os.SystemClock.elapsedRealtime() - last.atMs).coerceIn(0L, 2_000L)
        val stoppedAt = last.copy(
            positionMs = (last.positionMs + if (last.playing) since else 0L)
                .let { if (last.durationMs > 0) it.coerceAtMost(last.durationMs) else it }
        )
        startAfterLeaving(context, stoppedAt)
    }

    private fun startAfterLeaving(context: Context, last: Snapshot) {
        val app = context.applicationContext
        if (!enabled(app)) return
        if (last.live || !last.playing) return
        if (last.durationMs > 0 && last.positionMs >= last.durationMs - END_MARGIN_MS) return
        main.postDelayed({
            // Another video (up next, previous, a related pick) took its place, or the app is closing: nothing to carry on.
            if (currentRoute?.startsWith("player") == true || !appVisible) return@postDelayed
            start(app, last)
        }, SETTLE_MS)
    }

    private var current: Snapshot? = null

    private fun start(context: Context, s: Snapshot) {
        current = s
        Log.i(TAG, "carrying on ${s.videoId} as audio from ${s.positionMs / 1000}s")
        appContext = context
        MusicPlayer.init(context)
        _videoId.value = s.videoId
        val song = Song(
            videoId = s.videoId,
            title = s.title,
            artist = s.channel.orEmpty(),
            thumbnailUrl = s.poster?.takeIf { it.isNotBlank() } ?: "https://i.ytimg.com/vi/${s.videoId}/hqdefault.jpg",
            isVideo = true
        )
        MusicPlayer.playFrom(song, s.positionMs)
        followProgress(context, s)
    }

    /**
     * Keeps OneTube's own resume point (and your YouTube history) at the audio's position, so the video opens where
     * the audio got to. Stops following once Music moves on to something else.
     */
    private fun followProgress(context: Context, s: Snapshot) {
        syncJob?.cancel()
        syncJob = scope.launch {
            var lastSaved = -1L
            var seen = false
            MusicPlayer.state.collect { state ->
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
        _reopen.tryEmit(Reopen(videoId, fromOneTube = false))
    }

    /**
     * OneTube picked in the side menu while its video plays as audio: the video opens again (over the OneTube page),
     * instead of the page alone. False when nothing is carried on, so the menu opens the page as usual.
     */
    fun reopenFromMenu(): Boolean {
        val id = _videoId.value ?: return false
        return _reopen.tryEmit(Reopen(id, fromOneTube = true))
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
        if (s != null && ctx != null && s.videoId == id) {
            save(ctx, s, MusicPlayer.currentPositionMs(), MusicPlayer.state.value.durationMs.takeIf { it > 0 } ?: s.durationMs)
        }
        MusicPlayer.pause()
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
        MusicPlayer.pause()
        release()
    }

    private fun release() {
        syncJob?.cancel()
        syncJob = null
        idleJob?.cancel()
        idleJob = null
        _videoId.value = null
        com.nuvio.tv.core.media.NowPlaying.forgetInApp()
    }

    /** True while a carried-on video is sounding, so starting a player shouldn't silence it yet. */
    val isCarrying: Boolean get() = _videoId.value != null
}

/** Settings → OneTube: the switch for [OneTubeBackground]. */
@androidx.compose.runtime.Composable
fun OneTubeBackgroundSettingRow() {
    val context = androidx.compose.ui.platform.LocalContext.current
    var on by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(OneTubeBackground.enabled(context)) }
    com.nuvio.tv.ui.screens.settings.SettingsToggleRow(
        title = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.launcher_mx_onetube_bg_title),
        subtitle = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.launcher_mx_onetube_bg_sub),
        checked = on,
        onToggle = {
            on = !on
            OneTubeBackground.setEnabled(context, on)
        }
    )
}

/**
 * The OneTube player screen's part in [OneTubeBackground]: keeps what the player shows (read in a coroutine, so the
 * screen doesn't recompose on every tick), hands it to the audio when the screen goes, and stops carried-on audio once
 * a video plays (moving the same video to exactly where the audio is first, so nothing is heard twice). If the video
 * never starts, the audio stops after a while anyway rather than playing over the player.
 */
@androidx.compose.runtime.Composable
fun OneTubeBackgroundPlayerHooks(
    arguments: android.os.Bundle?,
    videoId: String?,
    player: com.nuvio.tv.ui.screens.player.PlayerViewModel,
    info: () -> YtVideoInfo?
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val snapshot = androidx.compose.runtime.remember(videoId) { arrayOfNulls<OneTubeBackground.Snapshot>(1) }
    androidx.compose.runtime.LaunchedEffect(videoId) {
        val id = videoId ?: return@LaunchedEffect
        kotlinx.coroutines.flow.combine(player.playbackTimeline, player.uiState) { t, ui -> t to ui.isPlaying }
            .collect { (t, playing) ->
                if (t.duration <= 0) return@collect
                val i = info()
                snapshot[0] = OneTubeBackground.Snapshot(
                    videoId = id,
                    title = i?.title ?: arguments?.getString("title").orEmpty(),
                    channel = i?.author,
                    poster = arguments?.getString("poster"),
                    positionMs = t.currentPosition,
                    durationMs = t.duration,
                    playing = playing,
                    live = t.isLive || i?.isLive == true || arguments?.getString("youtubeLive") == "true"
                )
            }
    }
    androidx.compose.runtime.DisposableEffect(videoId) {
        onDispose { if (videoId != null) OneTubeBackground.onPlayerLeft(context, snapshot[0]) }
    }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        player.uiState.collect { ui ->
            if (!ui.isPlaying) return@collect
            val carried = OneTubeBackground.videoId.value ?: return@collect
            if (carried == videoId) {
                val audioAt = MusicPlayer.currentPositionMs()
                if (audioAt > 0) player.onEvent(com.nuvio.tv.ui.screens.player.PlayerEvent.OnSeekTo(audioAt))
            }
            OneTubeBackground.onVideoPlaying()
        }
    }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(15_000L)
        OneTubeBackground.onVideoPlaying()
    }
}
