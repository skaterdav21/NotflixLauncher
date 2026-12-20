package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.core.player.decodeRawPgs
import com.nuvio.tv.ui.screens.player.audiosync.AudioSyncTaps
import android.content.Context
import android.graphics.RectF
import android.os.Handler
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.upstream.BandwidthMeter
import com.nuvio.tv.core.player.DolbyVisionCodecFallback
import com.nuvio.tv.core.player.MovieStartupTrace
import com.nuvio.tv.ui.screens.player.iec.IecPassthroughAudioSink

internal class SubtitleOffsetRenderersFactory(
    context: Context,
    private val startupTrace: MovieStartupTrace.Attempt?,
    private val subtitleDelayUsProvider: () -> Long,
    private val audioDelayUsProvider: () -> Long,
    private val shouldNormalizeCuePositionProvider: () -> Boolean,
    private val shouldStripSdhProvider: () -> Boolean,
    private val isBuiltInSubtitleProvider: () -> Boolean,
    private val subtitleTrackKeyProvider: () -> Any? = { null },
    private val isSidecarAddonSubtitleActiveProvider: () -> Boolean = { false },
    private val videoBoundsFractionProvider: () -> RectF?,
    private val gainAudioProcessor: GainAudioProcessor,
    private val nightModeAudioProcessor: NightModeAudioProcessor,
    private val downmixEnabled: Boolean,
    private val audioOutputChannels: com.nuvio.tv.data.local.AudioOutputChannels,
    private val downmixNormalizationEnabled: Boolean,
    private val downmixLfeLevel: Float,
    private val forceOpticalPassthrough: Boolean,
    private val bluetoothForcePcm: Boolean = false,
    private val playbackSpeedProvider: () -> Float,
    private val initialForcePcm: Boolean = false,
    /**
     * When true, [EXTENSION_RENDERER_MODE_PREFER] applies to audio only — video stays on the
     * platform MediaCodec path so Bluetooth PCM policy does not force software video decode.
     */
    private val preferSoftwareAudioOnly: Boolean = false,
    private val mapDv7ToHevc: Boolean = false,
    private val isInBackgroundProvider: () -> Boolean = { false },
    private val onPlaybackSpeedAwareAudioSinkCreated: (PlaybackSpeedAwareAudioSink) -> Unit,
    private val onFfmpegAudioRendererChanged: (FfmpegAudioRenderer?) -> Unit,
    private val onCuesShown: (List<Cue>) -> Unit = {},
    private val presentCues: (List<Cue>) -> List<Cue> = { it }
) : DefaultRenderersFactory(context) {

    override fun buildVideoRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        eventHandler: Handler,
        eventListener: VideoRendererEventListener,
        allowedVideoJoiningTimeMs: Long,
        out: ArrayList<Renderer>
    ) {
        val videoExtensionMode = when {
            !preferSoftwareAudioOnly -> extensionRendererMode
            extensionRendererMode == EXTENSION_RENDERER_MODE_PREFER -> EXTENSION_RENDERER_MODE_ON
            else -> extensionRendererMode
        }
        val built = ArrayList<Renderer>()
        super.buildVideoRenderers(
            context,
            videoExtensionMode,
            mediaCodecSelector,
            enableDecoderFallback,
            eventHandler,
            eventListener,
            allowedVideoJoiningTimeMs,
            built
        )
        // Same settings as the platform renderer it replaces; the factory's own DV7 setting only reaches that one.
        for (renderer in built) {
            if (renderer::class.java == MediaCodecVideoRenderer::class.java) {
                val builder = MediaCodecVideoRenderer.Builder(context)
                    .setCodecAdapterFactory(observeStartupVideoCodecFactory(getCodecAdapterFactory(), startupTrace))
                    .setMediaCodecSelector(mediaCodecSelector)
                    .setAllowedJoiningTimeMs(allowedVideoJoiningTimeMs)
                    .setEnableDecoderFallback(enableDecoderFallback)
                    .setEventHandler(eventHandler)
                    .setEventListener(eventListener)
                    .setMaxDroppedFramesToNotify(DefaultRenderersFactory.MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY)
                    .setMapDV7ToHevc(mapDv7ToHevc)
                out.add(HardwareFirstVideoRenderer(builder, startupTrace, isInBackgroundProvider))
            } else {
                out.add(renderer)
            }
        }
    }

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean
    ): AudioSink {
        // Bluetooth: pin Media3-equivalent DEFAULT (PCM-only) so TV HDMI profiles / force-optical
        // cannot advertise AC3/DTS passthrough while audio is routed to A2DP.
        // Non-BT optical: pin expanded capabilities. Otherwise keep live Builder(context).
        val builder = when {
            bluetoothForcePcm -> {
                DefaultAudioSink.Builder()
                    .setAudioCapabilities(AudioOutputRouteDetector.bluetoothPcmOnlyCapabilities())
                    .setAudioTrackBufferSizeProvider(BluetoothAudioTrackBufferSizing.createProvider())
            }
            forceOpticalPassthrough -> {
                @Suppress("DEPRECATION")
                DefaultAudioSink.Builder()
                    .setAudioCapabilities(buildStableAudioCapabilities(context, true))
            }
            else -> DefaultAudioSink.Builder(context)
        }
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .setAudioProcessors(arrayOf(gainAudioProcessor, nightModeAudioProcessor))
        val baseAudioSink = builder.build()
        // Arc-style HBR output: TrueHD is packed as Dolby MAT (or IEC 61937 MAT bursts),
        // and DTS-HD is packaged into IEC 61937 bursts on a compatible HDMI route.
        // The inner sink retains DefaultAudioSink as its safe decode/PCM fallback.
        var speedAwareSink: PlaybackSpeedAwareAudioSink? = null
        val iecAudioSink = IecPassthroughAudioSink(
            sink = AudioSyncTaps.wrapAudioSink(baseAudioSink),
            hbrIecEnabled = !bluetoothForcePcm && !forceOpticalPassthrough,
            outputRouteKey = { AudioOutputRouteDetector.detect(context)?.key },
            onIecBecameReady = {
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    speedAwareSink?.notifyAudioProcessingRequirementChanged()
                }
            }
        )
        // Keep the existing PCM/speed/Bluetooth policy as the outer sink wrapper.
        val playbackSpeedAwareAudioSink = PlaybackSpeedAwareAudioSink(
            sink = iecAudioSink,
            initialForcePcm = initialForcePcm,
            forcePcmForBluetooth = bluetoothForcePcm,
            forcePcmForAudioProcessing = {
                nightModeAudioProcessor.isNightModeEnabled() || gainAudioProcessor.isActive()
            }
        )
        speedAwareSink = playbackSpeedAwareAudioSink
        playbackSpeedAwareAudioSink.setInitialPlaybackSpeed(playbackSpeedProvider())
        onPlaybackSpeedAwareAudioSinkCreated(playbackSpeedAwareAudioSink)
        return playbackSpeedAwareAudioSink
    }

    override fun buildAudioRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        audioSink: AudioSink,
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        out: ArrayList<Renderer>
    ) {
        val playbackAwareSink = audioSink as? PlaybackSpeedAwareAudioSink
        val startIndex = out.size
        super.buildAudioRenderers(
            context,
            extensionRendererMode,
            mediaCodecSelector,
            enableDecoderFallback,
            audioSink,
            eventHandler,
            eventListener,
            out
        )
        if (playbackAwareSink != null && out.size > startIndex) {
            val mediaCodecAudioRendererIndex = (startIndex until out.size)
                .firstOrNull { index -> out[index] is MediaCodecAudioRenderer }
                ?: startIndex
            out[mediaCodecAudioRendererIndex] =
                PlaybackSpeedAwareAudioRenderer(
                    rendererContext = context,
                    codecAdapterFactory = getCodecAdapterFactory(),
                    mediaCodecSelector = mediaCodecSelector,
                    enableDecoderFallback = enableDecoderFallback,
                    eventHandler = eventHandler,
                    eventListener = eventListener,
                    playbackSpeedAwareAudioSink = playbackAwareSink
                )
        }
        applyFfmpegRendererSettings(out)
    }

    override fun buildTextRenderers(
        context: Context,
        output: TextOutput,
        outputLooper: android.os.Looper,
        extensionRendererMode: Int,
        out: ArrayList<Renderer>
    ) {
        val normalizingOutput = CueNormalizingTextOutput(
            delegate = BraceCommentSanitizingTextOutput(
                SdhFilteringTextOutput(
                    CueTrackingTextOutput(StyledCueTextOutput(output, presentCues), onCuesShown),
                    shouldStripSdhProvider
                )
            ),
            shouldNormalizeCuePositionProvider = shouldNormalizeCuePositionProvider,
            isBuiltInSubtitleProvider = isBuiltInSubtitleProvider,
            subtitleTrackKeyProvider = subtitleTrackKeyProvider,
            isSidecarAddonSubtitleActiveProvider = isSidecarAddonSubtitleActiveProvider,
            videoBoundsFractionProvider = videoBoundsFractionProvider
        )
        val startIndex = out.size
        super.buildTextRenderers(context, normalizingOutput, outputLooper, extensionRendererMode, out)
        for (index in startIndex until out.size) {
            // PGS reaches the renderer raw (PgsPassthroughSubtitleParserFactory), so it decodes
            // only the selected track.
            out[index].decodeRawPgs()
            out[index] = SubtitleOffsetRenderer(
                baseRenderer = out[index],
                subtitleDelayUsProvider = subtitleDelayUsProvider,
                audioDelayUsProvider = audioDelayUsProvider
            )
        }
    }

    private fun applyFfmpegRendererSettings(out: ArrayList<Renderer>) {
        val ffmpegRenderers = out.filterIsInstance<FfmpegAudioRenderer>()
        ffmpegRenderers.forEach { renderer ->
            renderer.applyDownmixSettings(
                downmixEnabled = downmixEnabled,
                audioOutputChannels = audioOutputChannels,
                downmixNormalizationEnabled = downmixNormalizationEnabled,
                lfeMixLevel = downmixLfeLevel,
                forceOpticalPassthrough = forceOpticalPassthrough
            )
        }
        onFfmpegAudioRendererChanged(ffmpegRenderers.firstOrNull())
    }
}
internal fun FfmpegAudioRenderer.applyDownmixSettings(
    downmixEnabled: Boolean,
    audioOutputChannels: com.nuvio.tv.data.local.AudioOutputChannels,
    downmixNormalizationEnabled: Boolean,
    lfeMixLevel: Float,
    forceOpticalPassthrough: Boolean
) {
    setForceOpticalPassthrough(forceOpticalPassthrough)
    if (downmixEnabled) {
        setAudioOutputChannels(
            audioOutputChannels.ffmpegLayoutName,
            audioOutputChannels.channelCount
        )
        setDownmixNormalizationEnabled(downmixNormalizationEnabled)
        setLfeMixLevel(lfeMixLevel)
    } else {
        setAudioOutputChannels(null, 0)
        setDownmixNormalizationEnabled(false)
        setLfeMixLevel(0f)
    }
}

private class CueNormalizingTextOutput(
    private val delegate: TextOutput,
    private val shouldNormalizeCuePositionProvider: () -> Boolean,
    private val isBuiltInSubtitleProvider: () -> Boolean,
    private val subtitleTrackKeyProvider: () -> Any?,
    private val isSidecarAddonSubtitleActiveProvider: () -> Boolean,
    private val videoBoundsFractionProvider: () -> RectF?
) : TextOutput {

    private val rtlSession = PlayerSubtitleRtlFix.newSession()
    private var lastRtlTrackKey: Any? = null
    private var lastRtlBuiltIn: Boolean? = null

    override fun onCues(cueGroup: CueGroup) {
        if (isSidecarAddonSubtitleActiveProvider()) {
            return
        }
        val cues = cueGroup.cues
        if (cues.isEmpty()) {
            delegate.onCues(cueGroup)
            return
        }
        var modifiedList: ArrayList<Cue>? = null
        val count = cues.size
        for (i in 0 until count) {
            val original = cues[i]
            val processed = processCue(original)
            if (processed !== original) {
                if (modifiedList == null) {
                    modifiedList = ArrayList(count)
                    for (j in 0 until i) {
                        modifiedList.add(cues[j])
                    }
                }
                modifiedList.add(processed)
            } else {
                modifiedList?.add(original)
            }
        }
        val processedCues = modifiedList ?: cues
        val mergedCues = PlayerSubtitleUtils.mergeOverlappingCues(processedCues)
        delegate.onCues(CueGroup(mergedCues, cueGroup.presentationTimeUs))
    }

    @Deprecated("Uses the deprecated Media3 callback for text outputs.")
    override fun onCues(cues: List<Cue>) {
        if (isSidecarAddonSubtitleActiveProvider()) {
            return
        }
        if (cues.isEmpty()) {
            delegate.onCues(cues)
            return
        }
        var modifiedList: ArrayList<Cue>? = null
        val count = cues.size
        for (i in 0 until count) {
            val original = cues[i]
            val processed = processCue(original)
            if (processed !== original) {
                if (modifiedList == null) {
                    modifiedList = ArrayList(count)
                    for (j in 0 until i) {
                        modifiedList.add(cues[j])
                    }
                }
                modifiedList.add(processed)
            } else {
                modifiedList?.add(original)
            }
        }
        val processedCues = modifiedList ?: cues
        val mergedCues = PlayerSubtitleUtils.mergeOverlappingCues(processedCues)
        delegate.onCues(mergedCues)
    }

    private fun processCue(cue: Cue): Cue {
        var processed = SubtitleMojibakeSanitizer.sanitizeCue(cue)
        val isBuiltIn = isBuiltInSubtitleProvider()
        val trackKey = subtitleTrackKeyProvider()
        if (trackKey != lastRtlTrackKey || isBuiltIn != lastRtlBuiltIn) {
            lastRtlTrackKey = trackKey
            lastRtlBuiltIn = isBuiltIn
            rtlSession.reset()
        }
        processed = if (isBuiltIn) {
            rtlSession.fixCue(processed)
        } else {
            PlayerSubtitleRtlFix.fixCueText(processed)
        }
        if (shouldNormalizeCuePositionProvider()) {
            processed = PlayerSubtitleUtils.normalizeBottomCuePosition(processed)
        }
        if (processed.bitmap != null) {
            val bounds = videoBoundsFractionProvider()
            if (bounds != null && bounds.width() > 0f && bounds.height() > 0f) {
                val isIdentity = bounds.left == 0f && bounds.top == 0f
                    && bounds.width() == 1f && bounds.height() == 1f
                if (!isIdentity) {
                    processed = remapBitmapCueToVideoBounds(processed, bounds)
                }
            }
        }
        return processed
    }

    private fun remapBitmapCueToVideoBounds(cue: Cue, bounds: RectF): Cue {
        val builder = cue.buildUpon()
        if (cue.position != Cue.DIMEN_UNSET) {
            builder.setPosition(bounds.left + cue.position * bounds.width())
        }
        if (cue.size != Cue.DIMEN_UNSET) {
            builder.setSize(cue.size * bounds.width())
        }
        if (cue.lineType == Cue.LINE_TYPE_FRACTION && cue.line != Cue.DIMEN_UNSET) {
            builder.setLine(bounds.top + cue.line * bounds.height(), Cue.LINE_TYPE_FRACTION)
        }
        if (cue.bitmapHeight != Cue.DIMEN_UNSET) {
            builder.setBitmapHeight(cue.bitmapHeight * bounds.height())
        }
        return builder.build()
    }
}

private class SubtitleOffsetRenderer(
    private val baseRenderer: Renderer,
    private val subtitleDelayUsProvider: () -> Long,
    private val audioDelayUsProvider: () -> Long
) : ForwardingRenderer(baseRenderer) {

    override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
        val subtitleOffsetUs = subtitleDelayUsProvider()
        val audioOffsetUs = audioDelayUsProvider()
        val adjustedPositionUs = (positionUs + audioOffsetUs - subtitleOffsetUs).coerceAtLeast(0L)
        
        super.render(adjustedPositionUs, elapsedRealtimeUs)
    }
}

internal fun createDolbyVisionFallbackCodecSelector(
    convertToDv81Active: Boolean = false
): MediaCodecSelector {
    // Stripping DV7 to its HEVC base layer is handled by the renderer (setMapDV7ToHevc),
    // which only touches profile 7. We must NOT force video/dolby-vision to the HEVC
    // decoder here: that also catches DV5, which has no HDR10 base layer and ends up
    // decoded without its reshaping (wrong colors). DV5 keeps the DV decoder.
    if (convertToDv81Active) {
        return MediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
            val defaults = MediaCodecSelector.DEFAULT.getDecoderInfos(
                mimeType, requiresSecureDecoder, requiresTunnelingDecoder
            )
            if (mimeType != MimeTypes.VIDEO_DOLBY_VISION || defaults.isNotEmpty()) {
                return@MediaCodecSelector defaults
            }
            DolbyVisionCodecFallback.findDvDecodersIgnoringProfile()
        }
    }
    return MediaCodecSelector.DEFAULT
}

/** Only Android's software decoders for video; audio and everything else keep [base]. */
internal fun softwareVideoCodecSelector(base: MediaCodecSelector): MediaCodecSelector =
    MediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
        val all = base.getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunnelingDecoder)
        if (!MimeTypes.isVideo(mimeType)) return@MediaCodecSelector all
        val software = all.filter { it.softwareOnly }
        // Nothing in software (protected streams, Dolby Vision): keep the hardware list so the
        // stream still gets its normal error and MPV button.
        software.ifEmpty { all }
    }

internal fun DefaultRenderersFactory.applyMapDv7ToHevcIfSupported(enabled: Boolean): DefaultRenderersFactory {
    return runCatching {
        val method = javaClass.getMethod("setMapDV7ToHevc", Boolean::class.javaPrimitiveType)
        method.invoke(this, enabled)
        this
    }.getOrElse { this }
}

private fun buildStableAudioCapabilities(context: Context, forceOpticalPassthrough: Boolean = false): AudioCapabilities {
    val detected = AudioCapabilities.getCapabilities(context, AudioAttributes.DEFAULT, null)
    val supportedEncodings = mutableListOf<Int>()
    val knownEncodings = intArrayOf(
        C.ENCODING_PCM_16BIT, C.ENCODING_AC3, C.ENCODING_AC4, C.ENCODING_DTS,
        C.ENCODING_E_AC3_JOC, C.ENCODING_E_AC3, C.ENCODING_DOLBY_TRUEHD
    )
    for (encoding in knownEncodings) {
        if (detected.supportsEncoding(encoding)) {
            supportedEncodings += encoding
        }
    }
    if ((detected.supportsEncoding(C.ENCODING_DTS_HD) || detected.supportsEncoding(C.ENCODING_DTS_UHD_P2)) && C.ENCODING_DTS !in supportedEncodings) {
        supportedEncodings += C.ENCODING_DTS
    }
    if (forceOpticalPassthrough) {
        val forced = intArrayOf(
            C.ENCODING_AC3,
            C.ENCODING_E_AC3,
            C.ENCODING_E_AC3_JOC,
            C.ENCODING_DTS,
            C.ENCODING_DTS_HD
        )
        for (encoding in forced) {
            if (encoding !in supportedEncodings) {
                supportedEncodings += encoding
            }
        }
    }
    val maxChannelCount = if (forceOpticalPassthrough) {
        maxOf(detected.maxChannelCount, 8)
    } else {
        detected.maxChannelCount
    }
    return AudioCapabilities(supportedEncodings.toIntArray(), maxChannelCount)
}

internal class SafeBandwidthMeter(
    private val delegate: BandwidthMeter,
    private val isHls: Boolean
) : BandwidthMeter {
    override fun getBitrateEstimate(): Long {
        val raw = delegate.bitrateEstimate
        return if (isHls) maxOf(raw, 25_000_000L) else raw
    }

    override fun getTimeToFirstByteEstimateUs(): Long = delegate.timeToFirstByteEstimateUs

    override fun getTransferListener(): androidx.media3.datasource.TransferListener? = delegate.transferListener

    override fun addEventListener(
        eventHandler: android.os.Handler,
        eventListener: BandwidthMeter.EventListener
    ) {
        delegate.addEventListener(eventHandler, eventListener)
    }

    override fun removeEventListener(eventListener: BandwidthMeter.EventListener) {
        delegate.removeEventListener(eventListener)
    }
}
