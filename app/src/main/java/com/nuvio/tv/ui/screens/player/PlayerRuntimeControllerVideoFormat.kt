package com.nuvio.tv.ui.screens.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Tracks
import androidx.media3.container.NalUnitUtil
import com.nuvio.tv.core.player.FrameRateUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import com.nuvio.tv.core.player.detectFrameRateFromSource

private val DV_CODEC_PREFIX = Regex("^(dvhe|dvh1|dvav|dva1|dav1)\\.")

/**
 * The format reaching the decoder is what is actually playing, and it can carry colour info the
 * track formats lack (in-band SPS, segmented streams), so it settles HDR in both directions.
 */
internal fun PlayerRuntimeController.onVideoInputFormatForHdr(format: Format) {
    val isHdrVideo = format.isHdrVideoFormat()
    if (_uiState.value.isHdrVideo != isHdrVideo) {
        _uiState.update { it.copy(isHdrVideo = isHdrVideo) }
    }
}

/** PQ (HDR10/HDR10+), HLG or Dolby Vision video, whose bright output calls for the HDR subtitle style. */
internal fun Format.isHdrVideoFormat(): Boolean {
    val transfer = colorInfo?.colorTransfer?.takeIf { it != Format.NO_VALUE } ?: hevcSpsColorTransfer()
    if (transfer == C.COLOR_TRANSFER_ST2084 || transfer == C.COLOR_TRANSFER_HLG) return true
    if (sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION) return true
    return DV_CODEC_PREFIX.containsMatchIn(codecs?.lowercase(Locale.US).orEmpty())
}

/**
 * Transfer characteristics from the HEVC SPS in the initialization data. Matroska files without a
 * Colour element only carry their HDR signalling there, and Dolby Vision streams played on their
 * HDR10 base layer arrive as plain HEVC, so the container gives no colour info for either.
 */
internal fun Format.hevcSpsColorTransfer(): Int? {
    if (sampleMimeType != MimeTypes.VIDEO_H265) return null
    for (data in initializationData) {
        val prefixFlags = BooleanArray(3)
        var start = NalUnitUtil.findNalUnit(data, 0, data.size, prefixFlags)
        while (start < data.size) {
            val next = NalUnitUtil.findNalUnit(data, start + 3, data.size, prefixFlags)
            if (NalUnitUtil.getH265NalUnitType(data, start) == H265_NAL_UNIT_TYPE_SPS) {
                return runCatching {
                    NalUnitUtil.parseH265SpsNalUnit(data, start + 3, next, null).colorTransfer
                }.getOrNull()?.takeIf { it != Format.NO_VALUE }
            }
            start = next
        }
    }
    return null
}

// Profiles that the DolbyVisionExtractorsFactory actually converts (7 always, 5 when enabled).
private val DV_CONVERTIBLE_CODEC = Regex("^(dvhe|dvh1|dvav|dva1)\\.0?[57]\\.")

internal fun Tracks.hasDolbyVisionConvertibleVideoTrack(): Boolean {
    groups.forEach { trackGroup ->
        if (trackGroup.type != C.TRACK_TYPE_VIDEO) return@forEach
        for (index in 0 until trackGroup.length) {
            val codec = trackGroup.getTrackFormat(index).codecs?.lowercase(Locale.US).orEmpty()
            if (DV_CONVERTIBLE_CODEC.containsMatchIn(codec)) return true
        }
    }
    return false
}

internal fun PlayerRuntimeController.startFrameRateProbe(
    url: String,
    headers: Map<String, String>,
    frameRateMatchingEnabled: Boolean,
    preserveCurrentDetection: Boolean = false,
    allowAmbiguousTrackOverride: Boolean = false
) {
    frameRateProbeJob?.cancel()
    _uiState.update { state ->
        if (!preserveCurrentDetection) {
            state.clearFrameRateDetection().copy(afrProbeRunning = false)
        } else {
            state.copy(afrProbeRunning = false)
        }
    }
    if (!frameRateMatchingEnabled) return

    val token = ++frameRateProbeToken
    frameRateProbeJob = scope.launch(Dispatchers.IO) {
        try {
            delay(PlayerRuntimeController.TRACK_FRAME_RATE_GRACE_MS)
            if (!isActive) return@launch
            val stateSnapshot = withContext(Dispatchers.Main) { _uiState.value }
            val trackAlreadySet = stateSnapshot.detectedFrameRateSource == FrameRateSource.TRACK &&
                    stateSnapshot.detectedFrameRate > 0f
            if (trackAlreadySet) {
                if (!allowAmbiguousTrackOverride) return@launch

                val trackRaw = if (stateSnapshot.detectedFrameRateRaw > 0f) {
                    stateSnapshot.detectedFrameRateRaw
                } else {
                    stateSnapshot.detectedFrameRate
                }
                if (!PlayerFrameRateHeuristics.isAmbiguousCinema24(trackRaw)) return@launch
            }

            withContext(Dispatchers.Main) {
                if (token == frameRateProbeToken) {
                    _uiState.update { it.copy(afrProbeRunning = true) }
                }
            }

            val detection = FrameRateUtils.detectFrameRateFromSource(context, url, headers)
                ?: return@launch
            if (!isActive) return@launch
            withContext(Dispatchers.Main) {
                if (token == frameRateProbeToken) {
                    val state = _uiState.value
                    val shouldApplyInitial = state.detectedFrameRate <= 0f
                    val shouldOverrideAmbiguousTrack = allowAmbiguousTrackOverride &&
                            PlayerFrameRateHeuristics.shouldProbeOverrideTrack(state, detection)

                    if (shouldApplyInitial || shouldOverrideAmbiguousTrack) {
                        _uiState.update {
                            it.copy(
                                detectedFrameRateRaw = detection.raw,
                                detectedFrameRate = detection.snapped,
                                detectedFrameRateSource = FrameRateSource.PROBE
                            )
                        }
                    }
                }
            }
        } finally {
            withContext(NonCancellable + Dispatchers.Main) {
                if (token == frameRateProbeToken) {
                    _uiState.update { it.copy(afrProbeRunning = false) }
                }
            }
        }
    }
}
