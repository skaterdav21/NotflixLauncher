package com.nuvio.tv.cameras

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.HandlerThread
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One camera playing. A dropped stream is connected again; a Home Assistant camera that has no stream shows its still
 * picture every second instead. How the player is set up is from Glassio (GPL-3.0, github.com/mohammadmrh12/glassio).
 *
 * [light]: a film is playing too. TVs have few hardware video decoders, so on a small or older one the camera's small
 * stream is decoded by the processor instead of taking the film's. Everything here runs on the main thread.
 */
@OptIn(UnstableApi::class)
internal class CameraPlayer(private val context: Context, private val camera: Camera, light: Boolean, private val scope: CoroutineScope) {
    enum class State { CONNECTING, LIVE, PAUSED, FAILED }

    private enum class Stream { WAITING, PLAYING, OVER }

    private val light = light && fewDecoders(context)
    private val thread = playbackThread()
    private val stream = MutableStateFlow(Stream.WAITING)
    private var job: Job? = null

    private val _state = MutableStateFlow(State.CONNECTING)
    val state: StateFlow<State> = _state.asStateFlow()
    /** The picture's width over its height. */
    private val _shape = MutableStateFlow(WIDE)
    val shape: StateFlow<Float> = _shape.asStateFlow()
    /** The still picture of a camera without a stream. */
    private val _picture = MutableStateFlow<Bitmap?>(null)
    val picture: StateFlow<Bitmap?> = _picture.asStateFlow()

    val player: ExoPlayer = ExoPlayer.Builder(context)
        .setRenderersFactory(
            DefaultRenderersFactory(context).setEnableDecoderFallback(true).apply {
                if (this@CameraPlayer.light) setMediaCodecSelector { mime, secure, tunneling ->
                    MediaCodecUtil.getDecoderInfos(mime, secure, tunneling).sortedBy { !it.softwareOnly }
                }
            }
        )
        // Live wants little buffer: the usual amounts put the picture seconds behind.
        .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(3_000, 6_000, 500, 1_000).build())
        .setPlaybackLooper(thread.looper)
        .build()

    init {
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) stream.value = Stream.PLAYING
                if (playbackState == Player.STATE_ENDED) stream.value = Stream.OVER
            }

            override fun onPlayerError(error: PlaybackException) {
                // The code only: the message can hold the camera's link, and so its password.
                Log.w(TAG, "camera stopped: ${error.errorCodeName}")
                stream.value = Stream.OVER
            }

            override fun onVideoSizeChanged(size: VideoSize) {
                if (size.width > 0 && size.height > 0) _shape.value = size.width * size.pixelWidthHeightRatio / size.height
            }
        })
        hear(false)
    }

    fun start() {
        job?.cancel()
        job = scope.launch { play() }
    }

    fun pause() {
        stopPlaying()
        _state.value = State.PAUSED
    }

    /** Stops the camera; [start] connects again. */
    fun stopPlaying() {
        job?.cancel()
        job = null
        player.stop()
    }

    /** Whether the camera is heard. Unheard, its sound isn't even decoded. */
    fun hear(on: Boolean) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, !on).build()
    }

    fun release() {
        job?.cancel()
        player.release()
        thread.quitSafely()
    }

    private suspend fun play() {
        _picture.value = null
        val id = camera.homeAssistantId
        val login = if (id != null) Cameras.homeAssistant(context) else null
        if (id != null && login == null) { _state.value = State.FAILED; return }
        var failures = 0
        while (failures < TRIES) {
            _state.value = State.CONNECTING
            val link = if (id != null && login != null) HomeAssistantCameras.stream(login, id) ?: break
                else if (light) lightLink(camera.link) else camera.link
            failures = if (playStream(link)) 0 else failures + 1
            player.stop()
            delay(RETRY_MS)
        }
        if (id != null && login != null) showPictures(login, id)
        _state.value = State.FAILED
    }

    /** Plays [link] until it stops; false when it never started. */
    private suspend fun playStream(link: String): Boolean {
        val item = MediaItem.fromUri(link)
        stream.value = Stream.WAITING
        if (link.startsWith("rtsp", ignoreCase = true)) {
            player.setMediaSource(RtspMediaSource.Factory().setForceUseRtpTcp(true).setTimeoutMs(8_000).createMediaSource(item))
        } else player.setMediaItem(item)
        player.prepare()
        player.playWhenReady = true
        if (withTimeoutOrNull(START_MS) { stream.first { it != Stream.WAITING } } != Stream.PLAYING) return false
        _state.value = State.LIVE
        stream.first { it == Stream.OVER }
        return true
    }

    /** A still picture every second, until several in a row don't come. */
    private suspend fun showPictures(login: HomeAssistantLogin, id: String) {
        var missed = 0
        while (missed < 5) {
            val now = HomeAssistantCameras.picture(login, id)
            if (now == null) missed++ else {
                missed = 0
                _shape.value = now.width.toFloat() / now.height
                _picture.value = now
                _state.value = State.LIVE
            }
            delay(1_000)
        }
        _picture.value = null
    }

    private companion object {
        const val TAG = "CameraPlayer"
        const val WIDE = 16f / 9f
        const val TRIES = 3
        const val RETRY_MS = 1_500L
        const val START_MS = 15_000L

        fun fewDecoders(context: Context): Boolean {
            val memory = ActivityManager.MemoryInfo()
            (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(memory)
            return memory.totalMem < 3L * 1024 * 1024 * 1024 || Build.VERSION.SDK_INT <= Build.VERSION_CODES.R
        }

        /**
         * The player's thread. It goes on after an exception: Media3's RTSP client throws on a reply it can't read
         * (a camera that leaves out a header), which would close the app. The stream then goes on or times out.
         */
        fun playbackThread(): HandlerThread = HandlerThread("camera-player", Process.THREAD_PRIORITY_AUDIO).apply {
            start()
            Handler(looper).post {
                while (true) {
                    try {
                        Looper.loop()
                        return@post
                    } catch (e: RuntimeException) {
                        Log.w(TAG, "a camera's reply was left out: ${e.javaClass.simpleName}")
                    }
                }
            }
        }
    }
}
