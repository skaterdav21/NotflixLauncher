package com.nuvio.tv.core.media

import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Where what's playing comes from: another app, or Nuvio's own Music, or a OneTube video carried on as audio. */
enum class NowPlayingSource { EXTERNAL, MUSIC, ONETUBE }

/** Launcher: what is playing in the background (Spotify, Plexamp, YouTube Music… or Nuvio's own Music and OneTube). */
@Immutable
data class NowPlayingInfo(
    val packageName: String,
    val appLabel: String,
    val title: String,
    /** The artist, or whatever the app puts under the title. */
    val subtitle: String,
    val art: ImageBitmap?,
    val isPlaying: Boolean,
    val canSkipPrevious: Boolean,
    val canSkipNext: Boolean,
    val source: NowPlayingSource = NowPlayingSource.EXTERNAL,
    /** The art as an address, when there is no picture ([art]) to hand (Nuvio's own Music and OneTube). */
    val artUrl: String? = null,
    /** [NowPlayingSource.ONETUBE]: the video. */
    val videoId: String? = null
)

/**
 * Launcher: the stock Android TV home shows a "Now playing" card for media playing in another app. A Home app can
 * read the same thing from Android's media sessions, which needs notification access: the launcher's notification
 * listener already has it (first-run setup), so [start] is called when that listener connects.
 *
 * Everything here runs on the main thread.
 */
object NowPlaying {
    private const val TAG = "NowPlaying"
    private const val ART_MAX_PX = 160

    private val main = Handler(Looper.getMainLooper())
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Another app's session. */
    private val _external = MutableStateFlow<NowPlayingInfo?>(null)
    /** Another app's session, playing or paused, whatever the card shows (that app's entry in the side menu). */
    val external: StateFlow<NowPlayingInfo?> get() = _external
    /** Nuvio's own Music, or a OneTube video carried on as audio ([attachInApp]). */
    private val _inApp = MutableStateFlow<NowPlayingInfo?>(null)
    /** Nuvio's own audio, playing or paused, whatever the card shows (the side menu's dot on Music / OneTube). */
    val inApp: StateFlow<NowPlayingInfo?> get() = _inApp

    private var appWasPlaying = false
    private var extWasPlaying = false
    /** Nuvio's own audio started playing more recently than the other app's. */
    private var preferInApp = false

    /**
     * What to show, or null when nothing is playing or paused. Whatever is playing wins. When both or neither are,
     * the one that started playing last stays, so pausing it keeps its card instead of switching to the other.
     */
    val current: StateFlow<NowPlayingInfo?> = combine(_external, _inApp) { ext, app ->
        val appPlaying = app?.isPlaying == true
        val extPlaying = ext?.isPlaying == true
        if (appPlaying && !appWasPlaying) preferInApp = true
        if (extPlaying && !extWasPlaying) preferInApp = false
        appWasPlaying = appPlaying
        extWasPlaying = extPlaying
        when {
            appPlaying && !extPlaying -> app
            extPlaying && !appPlaying -> ext
            preferInApp -> app ?: ext
            else -> ext ?: app
        }
    }.stateIn(mainScope, SharingStarted.Eagerly, null)

    /**
     * What Home's Now playing card shows: background audio only. It comes in when audio starts playing in the
     * background (Nuvio's own, or another app's heard while Nuvio is on screen, not a video watched in that app),
     * stays while paused so it can be resumed, and goes after [PAUSED_KEEP_MS] paused, or at once when something
     * else starts: a film, show, Live TV or OneTube video in Nuvio, or a video in another app.
     */
    private val _card = MutableStateFlow<NowPlayingInfo?>(null)
    val card: StateFlow<NowPlayingInfo?> get() = _card
    private const val PAUSED_KEEP_MS = 10 * 60_000L
    /** Source/package the card is following, or null. */
    private var followed: String? = null
    private var pausedExpiry: Job? = null
    private var appOnScreen = true
    private var ownPlayer = false
    /** Closed by a long press ([stopPlaying]): kept off the card until it has stopped and plays again. */
    private var dismissed: String? = null

    /** Nuvio came on screen or went off it (MainActivity's lifecycle). */
    fun onAppVisible(visible: Boolean) {
        appOnScreen = visible
        updateCard()
    }

    /** Nuvio's own player (films, shows, Live TV full screen, OneTube videos) is on screen or not. */
    fun onOwnPlayer(active: Boolean) {
        ownPlayer = active
        updateCard()
    }

    private fun NowPlayingInfo.key() = "$source/$packageName"

    private fun follow(key: String?) {
        if (followed == key) return
        followed = key
        pausedExpiry?.cancel()
        pausedExpiry = null
    }

    private fun updateCard() {
        val now = current.value
        val key = now?.key()
        if (dismissed != null && (key != dismissed || now?.isPlaying != true)) dismissed = null
        when {
            now == null -> follow(null)
            key == dismissed -> follow(null)
            now.isPlaying -> {
                // Background audio: Nuvio's own, or another app's while Nuvio is on screen. Anything else playing
                // (a video in another app) ends the card it had.
                if (now.source != NowPlayingSource.EXTERNAL || appOnScreen) follow(key) else if (followed != key) follow(null)
                if (followed == key) { pausedExpiry?.cancel(); pausedExpiry = null }
            }
            followed != key -> Unit
            // Paused because a film, show, Live TV or OneTube video started: it goes at once.
            ownPlayer -> follow(null)
            pausedExpiry == null -> pausedExpiry = mainScope.launch {
                delay(PAUSED_KEEP_MS)
                pausedExpiry = null
                follow(null)
                updateCard()
            }
        }
        _card.value = now?.takeIf { key != null && key == followed }
    }

    init {
        mainScope.launch { current.collect { updateCard() } }
    }

    private val _navRequests = MutableSharedFlow<String>(extraBufferCapacity = 1)
    /** Pages to open (OK on the card for Nuvio's own Music). MainActivity navigates. */
    val navRequests: SharedFlow<String> = _navRequests.asSharedFlow()

    private var inAppJob: Job? = null
    /** Music has played since the app started: a queue restored from last time doesn't count as "paused". */
    private var inAppHeard = false

    /**
     * Follows Nuvio's own Music player (which also plays OneTube videos carried on as audio). Called once by
     * MainActivity; works without notification access.
     */
    fun attachInApp(context: Context) {
        if (inAppJob != null) return
        val app = context.applicationContext
        val musicLabel = runCatching { app.getString(com.nuvio.tv.R.string.music_nav_label) }.getOrDefault("Music")
        inAppJob = mainScope.launch {
            com.nuvio.tv.music.MusicPlayer.state.collect { s ->
                val song = s.song
                if (s.isPlaying || s.isBuffering) inAppHeard = true
                _inApp.value = if (song == null || !inAppHeard) null else {
                    val oneTube = com.nuvio.tv.youtube.OneTubeBackground.owns(song)
                    NowPlayingInfo(
                        packageName = app.packageName,
                        appLabel = if (oneTube) "OneTube" else musicLabel,
                        title = song.title,
                        subtitle = song.artist,
                        art = null,
                        artUrl = song.thumbnailUrl,
                        isPlaying = s.isPlaying || s.isBuffering,
                        // A carried-on video is one video, not a queue.
                        canSkipPrevious = !oneTube,
                        canSkipNext = !oneTube,
                        source = if (oneTube) NowPlayingSource.ONETUBE else NowPlayingSource.MUSIC,
                        videoId = song.videoId
                    )
                }
            }
        }
    }

    /** Nuvio's own audio was handed back to a video: stop showing it until Music plays again. */
    fun forgetInApp() {
        inAppHeard = false
        _inApp.value = null
    }

    /** OK on the card for Nuvio's own audio: Music opens its page, a OneTube video opens again where it got to. */
    fun openInApp(info: NowPlayingInfo) {
        when (info.source) {
            NowPlayingSource.ONETUBE -> info.videoId?.let(com.nuvio.tv.youtube.OneTubeBackground::requestReopen)
            NowPlayingSource.MUSIC -> _navRequests.tryEmit(com.nuvio.tv.ui.navigation.Screen.Music.route)
            NowPlayingSource.EXTERNAL -> Unit
        }
    }

    private val inAppShown: Boolean get() = current.value?.source?.let { it != NowPlayingSource.EXTERNAL } == true
    private var appContext: Context? = null
    private var manager: MediaSessionManager? = null
    private var sessions: List<MediaController> = emptyList()
    private val watched = mutableMapOf<MediaSession.Token, Pair<MediaController, MediaController.Callback>>()
    private var shown: MediaController? = null
    private var artSource: Bitmap? = null
    private var art: ImageBitmap? = null

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        onSessionsChanged(list.orEmpty())
    }

    /** [listener] is the app's enabled notification listener: it is what lets the launcher see other apps' sessions. */
    fun start(context: Context, listener: ComponentName) {
        main.post {
            if (manager != null) return@post
            val ctx = context.applicationContext
            val msm = ctx.getSystemService(MediaSessionManager::class.java) ?: return@post
            runCatching {
                msm.addOnActiveSessionsChangedListener(sessionsListener, listener, main)
                appContext = ctx
                manager = msm
                onSessionsChanged(msm.getActiveSessions(listener))
            }.onFailure { Log.w(TAG, "Media sessions not available", it) }
        }
    }

    fun stop() {
        main.post {
            runCatching { manager?.removeOnActiveSessionsChangedListener(sessionsListener) }
            manager = null
            onSessionsChanged(emptyList())
        }
    }

    fun playPause() {
        if (inAppShown) { com.nuvio.tv.music.MusicPlayer.toggle(); return }
        val c = shown ?: return
        if (c.playbackState?.state.isPlayingState()) c.transportControls.pause() else c.transportControls.play()
    }

    /**
     * Holding OK on the card's song: stops what is playing and closes the card. Nuvio's own Music (or a OneTube video
     * carried on as audio) is stopped and cleared, like holding the Music pill; another app is told to stop (pause if
     * it can't). The card stays closed until that audio plays again.
     */
    fun stopPlaying(context: Context) {
        val now = _card.value ?: return
        dismissed = now.key()
        if (now.source == NowPlayingSource.EXTERNAL) {
            val c = shown?.takeIf { it.packageName == now.packageName }
            val actions = c?.playbackState?.actions ?: 0L
            if (actions and PlaybackState.ACTION_STOP != 0L) c?.transportControls?.stop() else c?.transportControls?.pause()
        } else {
            com.nuvio.tv.youtube.OneTubeBackground.stop()
            com.nuvio.tv.music.MusicPlaybackService.stopAndClear(context)
        }
        updateCard()
    }

    fun skipNext() {
        if (inAppShown) com.nuvio.tv.music.MusicPlayer.next() else shown?.transportControls?.skipToNext()
    }

    fun skipPrevious() {
        if (inAppShown) com.nuvio.tv.music.MusicPlayer.previous() else shown?.transportControls?.skipToPrevious()
    }

    /**
     * Opens the app that is playing, on its own player screen when it offers one (the session's activity), the way
     * the stock home's card does. Falls back to [fallback] for any other package (a pinned app, say).
     */
    fun open(context: Context, packageName: String, fallback: () -> Boolean): Boolean {
        val c = shown?.takeIf { it.packageName == packageName }
        val pending = c?.sessionActivity
        if (pending != null) {
            val sent = runCatching {
                if (Build.VERSION.SDK_INT >= 34) {
                    val options = ActivityOptions.makeBasic()
                        .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                        .toBundle()
                    pending.send(context, 0, null, null, null, null, options)
                } else {
                    pending.send()
                }
            }.isSuccess
            if (sent) return true
        }
        return fallback()
    }

    private fun onSessionsChanged(list: List<MediaController>) {
        val own = appContext?.packageName
        // Nuvio's own players (films, Live TV, OneTube, Music) have their own screens: only other apps count.
        sessions = list.filter { it.packageName != own }
        val tokens = sessions.map { it.sessionToken }.toSet()
        watched.keys.filter { it !in tokens }.forEach { token ->
            watched.remove(token)?.let { (controller, callback) -> runCatching { controller.unregisterCallback(callback) } }
        }
        sessions.forEach { controller ->
            if (controller.sessionToken in watched) return@forEach
            val callback = object : MediaController.Callback() {
                override fun onPlaybackStateChanged(state: PlaybackState?) = refresh()
                override fun onMetadataChanged(metadata: MediaMetadata?) = refresh()
                override fun onSessionDestroyed() = refresh()
            }
            runCatching { controller.registerCallback(callback, main) }
            watched[controller.sessionToken] = controller to callback
        }
        refresh()
    }

    private fun refresh() {
        // Android lists sessions most important first. Something playing wins; else the first paused one, which the
        // stock home also keeps showing so it can be resumed.
        val live = sessions.filter { it.playbackState?.state.isShowableState() }
        val pick = live.firstOrNull { it.playbackState?.state.isPlayingState() } ?: live.firstOrNull()
        shown = pick
        _external.value = pick?.let(::infoFor)
    }

    private fun infoFor(c: MediaController): NowPlayingInfo? {
        val meta = c.metadata
        val description = meta?.description
        val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: description?.title?.toString()
        if (title.isNullOrBlank()) return null
        val subtitle = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: description?.subtitle?.toString()
            ?: ""
        val source = meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
            ?: description?.iconBitmap
        if (source !== artSource) {
            artSource = source
            art = source?.let { runCatching { scaled(it).asImageBitmap() }.getOrNull() }
        }
        val actions = c.playbackState?.actions ?: 0L
        val pm = appContext?.packageManager
        val label = pm?.let { runCatching { it.getApplicationLabel(it.getApplicationInfo(c.packageName, 0)).toString() }.getOrNull() }
            ?: c.packageName
        return NowPlayingInfo(
            packageName = c.packageName,
            appLabel = label,
            title = title,
            subtitle = subtitle,
            art = art,
            isPlaying = c.playbackState?.state.isPlayingState(),
            canSkipPrevious = actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L,
            canSkipNext = actions and PlaybackState.ACTION_SKIP_TO_NEXT != 0L
        )
    }

    /** Album art can be full size; the card shows it at 40dp. */
    private fun scaled(b: Bitmap): Bitmap {
        val longest = maxOf(b.width, b.height)
        if (longest <= ART_MAX_PX) return b
        val s = ART_MAX_PX.toFloat() / longest
        return Bitmap.createScaledBitmap(b, (b.width * s).toInt().coerceAtLeast(1), (b.height * s).toInt().coerceAtLeast(1), true)
    }

    private fun Int?.isPlayingState() = this == PlaybackState.STATE_PLAYING ||
        this == PlaybackState.STATE_BUFFERING ||
        this == PlaybackState.STATE_CONNECTING

    private fun Int?.isShowableState() = isPlayingState() || this == PlaybackState.STATE_PAUSED ||
        this == PlaybackState.STATE_FAST_FORWARDING || this == PlaybackState.STATE_REWINDING ||
        this == PlaybackState.STATE_SKIPPING_TO_NEXT || this == PlaybackState.STATE_SKIPPING_TO_PREVIOUS ||
        this == PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM
}
