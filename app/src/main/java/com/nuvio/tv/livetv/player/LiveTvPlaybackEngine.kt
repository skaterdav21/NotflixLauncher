package com.nuvio.tv.livetv.player

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import android.util.Log
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import com.nuvio.tv.ui.screens.settings.MemoryBudget
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.nuvio.tv.livetv.player.LiveTvPlaybackController.Companion.C_TIME_UNSET
import com.nuvio.tv.livetv.player.LiveTvPlaybackController.Companion.MOTION_CHECKS
import com.nuvio.tv.livetv.player.LiveTvPlaybackController.Companion.MOTION_INTERVAL_MS
import com.nuvio.tv.livetv.player.LiveTvPlaybackController.Companion.MOTION_SETTLE_MS
import com.nuvio.tv.livetv.player.LiveTvPlaybackController.Companion.MOTION_STILL_CHECKS
import com.nuvio.tv.livetv.player.LiveTvPlaybackController.Companion.TAG

/**
 * How much the player may download ahead, in bytes, from how much memory the app really gets.
 * Uses the same figure as the image cache and the main player ([MemoryBudget.heapMb]): on a
 * 1 GB box that reports a 512 MB "large" heap it can't back, that is half the reported heap,
 * so the download-ahead is about 75 MB there instead of about 150 MB.
 */
internal fun LiveTvPlaybackController.playerBufferPolicy() = LiveTvBufferPolicy.forDevice(
    MemoryBudget.heapMb,
    com.nuvio.tv.ui.screens.player.NuvioExoPlayerPerformanceHelper.getDevicePhysicalRamBytes(context)
)
/** The sink and load control are fixed when ExoPlayer is created. Give each pane
 * its own buffer state so it can regain the full TV policy without a second tune. */
internal fun LiveTvPlaybackController.buildPanePlayer(buffer: AdaptiveLiveBuffer, bytes: Int): ExoPlayer {
    buffer.paneBytes = bytes
    return buildPlayer(buffer)
}

internal fun LiveTvPlaybackController.buildPlayer(buffer: AdaptiveLiveBuffer = adaptiveBuffer): ExoPlayer {
    val pane = buffer.paneBytes > 0
    val passthrough = !pane && audioPassthrough
    val renderers = object : DefaultRenderersFactory(context) {
        override fun buildVideoRenderers(
            context: android.content.Context,
            extensionRendererMode: Int,
            mediaCodecSelector: androidx.media3.exoplayer.mediacodec.MediaCodecSelector,
            enableDecoderFallback: Boolean,
            eventHandler: android.os.Handler,
            eventListener: androidx.media3.exoplayer.video.VideoRendererEventListener,
            allowedVideoJoiningTimeMs: Long,
            out: ArrayList<androidx.media3.exoplayer.Renderer>
        ) {
            val first = out.size
            super.buildVideoRenderers(context, extensionRendererMode, mediaCodecSelector,
                enableDecoderFallback, eventHandler, eventListener, allowedVideoJoiningTimeMs, out)
            // Preserve extension ordering and replace only the standard video renderer.
            val index = (first until out.size).firstOrNull {
                out[it].javaClass == androidx.media3.exoplayer.video.MediaCodecVideoRenderer::class.java
            } ?: return
            // Keep this builder in sync with the Live TV factory defaults.
            out[index] = LiveCadenceVideoRenderer(
                androidx.media3.exoplayer.video.MediaCodecVideoRenderer.Builder(context)
                    .setCodecAdapterFactory(codecAdapterFactory)
                    .setMediaCodecSelector(mediaCodecSelector)
                    .setAllowedJoiningTimeMs(allowedVideoJoiningTimeMs)
                    .setEnableDecoderFallback(enableDecoderFallback)
                    .setEventHandler(eventHandler)
                    .setEventListener(eventListener)
                    .setMaxDroppedFramesToNotify(MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY)
            )
        }

        override fun buildAudioSink(
            context: android.content.Context,
            enableFloatOutput: Boolean,
            enableAudioTrackPlaybackParams: Boolean
        ): androidx.media3.exoplayer.audio.AudioSink? {
            // Without a Context, the sink keeps these PCM-only capabilities. Builder(context)
            // replaces them with the device's HDMI capabilities, allowing passthrough again.
            @Suppress("DEPRECATION")
            val sink = if (passthrough) super.buildAudioSink(context, enableFloatOutput, enableAudioTrackPlaybackParams)
            else androidx.media3.exoplayer.audio.DefaultAudioSink.Builder()
                .setAudioCapabilities(androidx.media3.exoplayer.audio.AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .build()
            return sink?.let { buffer.wrapAudioSink(it, enableAudioTrackPlaybackParams) }
        }

        // Amlogic: H.264 channels that don't announce a frame rate get the one their video
        // declares, handed to the decoder (see LiveH264Cadence). Other boxes: as before.
        override fun getCodecAdapterFactory(): androidx.media3.exoplayer.mediacodec.MediaCodecAdapter.Factory {
            val base = super.getCodecAdapterFactory()
            if (!com.nuvio.tv.livetv.multiview.MultiviewVideoWindows.isAmlogic) return base
            return androidx.media3.exoplayer.mediacodec.MediaCodecAdapter.Factory { configuration ->
                configuration.mediaFormat?.let { LiveH264Cadence.apply(it) }
                base.createAdapter(configuration)
            }
        }
    }
        .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        .setEnableDecoderFallback(true)
        .apply {
            if (pane && com.nuvio.tv.livetv.multiview.MultiviewVideoWindows.feedFrameByFrame)
                forceDisableMediaCodecAsynchronousQueueing()
        }
        // Asked each time a decoder opens: software only for a channel whose hardware
        // decoder failed (see onPlayerError), hardware as normal everywhere else.
        .setMediaCodecSelector { mime, secure, tunneling ->
            val all = androidx.media3.exoplayer.mediacodec.MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling)
            if (!decoderFallback.usesSoftware(currentChannel?.key, mime) ||
                !androidx.media3.common.MimeTypes.isVideo(mime)
            ) all else all.filter { it.softwareOnly }.ifEmpty { all }
        }
    // Buffer size setting: how much is downloaded ahead. Bigger rides out a shaky connection or
    // a slow provider; smaller starts channels a little faster.
    val (minMs, maxMs, startMs, rebufferMs) = when (bufferSize) {
        // None: as little as the player can play with (a second or two ahead): closest to
        // live and the quickest channel changes, but any hiccup in the stream shows as a pause.
        "none" -> listOf(1_500, 4_000, 250, 500)
        "small" -> listOf(10_000, 30_000, 1_000, 2_000)
        "large" -> listOf(40_000, 90_000, 3_000, 6_000)
        "xlarge" -> listOf(60_000, 150_000, 5_000, 10_000)
        else -> listOf(25_000, 60_000, 2_000, 4_000)
    }
    val bufferPolicy = playerBufferPolicy()
    val targetBufferBytes = bufferPolicy.targetBytes
    val loadControl = DefaultLoadControl.Builder()
        .setBufferDurationsMs(minMs, maxMs, startMs, rebufferMs)
        .setPrioritizeTimeOverSizeThresholds(bufferPolicy.prioritizeTime)
        // The download-ahead lives in the app's memory. The player's own cap (about 130 MB
        // for video) is more than half of what a cheap stick gives an app, which made the
        // whole app stutter as memory ran short. Capped to about 30% of the memory the app can
        // really use (see playerBufferPolicy):
        // the same on boxes with plenty, smaller on low-memory ones. On small heaps the
        // byte target also stops loading before the duration minimum on 1-2 GiB devices:
        // high-bitrate video
        // must not consume the UI/decoder's memory to satisfy a large buffer setting.
        .setTargetBufferBytes(targetBufferBytes)
        .build()
    return ExoPlayer.Builder(context, renderers)
        // Full-screen MatchFrameRate owns display switching. Previews and the Off setting
        // must not leave Media3's automatic Surface frame-rate hints active.
        .setVideoChangeFrameRateStrategy(androidx.media3.common.C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF)
        // On low-memory TVs, also stops downloading further ahead while memory is nearly full.
        .setLoadControl(buffer.wrapLoadControl(loadControl, targetBufferBytes))
        // Take part in Android's audio focus like other media apps: when something else starts
        // playing sound (another app, a launcher's video wallpaper with sound…), Live TV pauses.
        .setAudioAttributes(
            androidx.media3.common.AudioAttributes.Builder()
                .setUsage(androidx.media3.common.C.USAGE_MEDIA)
                .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            /* handleAudioFocus = */ !pane
        )
        .build()
        .also { if (!pane) bindLivePlayer(it) }
}

internal fun LiveTvPlaybackController.bindLivePlayer(player: ExoPlayer) = player.run {
            playWhenReady = true
            addListener(listener)
            // Choppy video ("slide show"): how many frames the box couldn't show in time,
            // in the start-up report, so we can see when it starts and what was going on.
            setVideoFrameMetadataListener(frameListener)
            addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
                private var droppedTotal = 0L
                private var lastReportAt = 0L
                private fun eventId(event: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime): String? {
                    if (tuneMediaId == null || event.windowIndex !in 0 until event.timeline.windowCount) return null
                    return event.timeline.getWindow(event.windowIndex, androidx.media3.common.Timeline.Window()).mediaItem.mediaId
                }
                override fun onRenderedFirstFrame(
                    eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                    output: Any, renderTimeMs: Long,
                ) {
                    tuneReport.firstFrame(eventId(eventTime))
                }
                override fun onPlaybackStateChanged(
                    eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                    state: Int,
                ) {
                    if (state == Player.STATE_BUFFERING && fastPausePosition == null) tuneReport.buffering(eventId(eventTime))
                    if (state == Player.STATE_ENDED) onFastSourceEnded(eventId(eventTime))
                }
                override fun onPlayerError(
                    eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                    error: PlaybackException,
                ) {
                    onFastSourceEnded(eventId(eventTime))
                }
                override fun onDroppedVideoFrames(
                    eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                    droppedFrames: Int,
                    elapsedMs: Long
                ) {
                    droppedTotal += droppedFrames
                    val now = System.currentTimeMillis()
                    if (droppedFrames >= 10 && now - lastReportAt > 30_000) {
                        lastReportAt = now
                        val rt = Runtime.getRuntime()
                        val usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024)
                        com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
                            "Video dropped $droppedFrames frames in ${elapsedMs / 1000}s ($droppedTotal so far; app memory ${usedMb} of ${rt.maxMemory() / (1024 * 1024)} MB)"
                        )
                    }
                }
            })
}

// ---------------------------------------------------------------- picture watchdog
/** Starts the stream again on the screen it's now on (what channel up/down did by hand). */
internal fun LiveTvPlaybackController.restartOnNewScreen(p: ExoPlayer) {
    motionJob?.cancel()
    if (fastLive != null) { bufferFailed(); return }
    val archive = _state.value.catchupTitle != null
    val pos = p.currentPosition
    // A replay or highlight carries on where it was, as catch-up does.
    val ownAt = ownReplayResumeAt(p)
    p.stop()
    archiveStartPending = false
    p.prepare()
    if (archive && pos > 0) p.seekTo(pos) else if (ownAt != C_TIME_UNSET && ownAt > 0) p.seekTo(ownAt)
    p.playWhenReady = true
}
/**
 * The first picture after a move isn't enough: on some TV chips one frame reaches the new
 * screen and then the picture stops while the sound goes on (Sports window to full screen).
 * For a few seconds, check the picture keeps changing; if it stays still for several checks
 * in a row while the sound plays, restart the stream on this screen. Once per move.
 */
internal fun LiveTvPlaybackController.checkPictureKeepsMoving(p: ExoPlayer) {
    motionJob?.cancel()
    val key = currentChannel?.key ?: return
    motionJob = scope.launch {
        delay(MOTION_SETTLE_MS)
        var lastFrames = -1
        var lastPicture: IntArray? = null
        var still = 0
        repeat(MOTION_CHECKS) {
            if (currentChannel?.key != key || _player !== p || !p.isPlaying ||
                p.playbackState != Player.STATE_READY || _state.value.error != null) return@launch
            // Frames the decoder put on screen, and a tiny copy of what the screen shows.
            val frames = p.videoDecoderCounters?.let { c -> c.ensureUpdated(); c.renderedOutputBufferCount } ?: -1
            val picture = LivePictureCheck.sample(p)
            val noNewFrames = frames >= 0 && lastFrames >= 0 && frames == lastFrames
            val samePicture = picture != null && lastPicture != null && picture.contentEquals(lastPicture)
            still = if (noNewFrames || samePicture) still + 1 else 0
            if (still >= MOTION_STILL_CHECKS) {
                Log.w(TAG, "Picture stopped after moving the video; restarting the stream")
                com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Picture froze after moving ${currentChannel?.name}; restarted")
                restartOnNewScreen(p)
                return@launch
            }
            lastFrames = frames
            lastPicture = picture
            delay(MOTION_INTERVAL_MS)
        }
    }
}
internal fun LiveTvPlaybackController.stuck(p: ExoPlayer, requireReady: Boolean): Boolean {
    if (!awaitingFrame || !p.playWhenReady || currentChannel == null || _state.value.error != null) return false
    return if (requireReady) p.playbackState == Player.STATE_READY && p.isPlaying
    else p.playbackState == Player.STATE_BUFFERING || p.playbackState == Player.STATE_READY
}
