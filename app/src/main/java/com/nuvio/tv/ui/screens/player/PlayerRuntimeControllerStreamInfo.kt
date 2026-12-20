package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.R
import com.nuvio.tv.core.player.DolbyVisionConversionStats
import com.nuvio.tv.core.player.DolbyVisionMetadataFormatter
import com.nuvio.tv.core.player.DoviBridge
import com.nuvio.tv.data.local.InternalPlayerEngine

internal fun PlayerRuntimeController.buildStreamInfoData(): StreamInfoData {
    val state = _uiState.value
    val selectedAudio = state.audioTracks.firstOrNull { it.isSelected }
    val selectedSubtitle = state.subtitleTracks.firstOrNull { it.isSelected }
    val addonSub = state.selectedAddonSubtitle

    val activeVideoFormat = _exoPlayer?.videoFormat
    val matchedFormat = _exoPlayer?.currentTracks?.groups
        ?.firstOrNull { it.type == androidx.media3.common.C.TRACK_TYPE_VIDEO && it.isSelected }
        ?.let { group ->
            (0 until group.length)
                .map { group.getTrackFormat(it) }
                .firstOrNull { it.id == activeVideoFormat?.id || (it.bitrate > 0 && it.bitrate == activeVideoFormat?.bitrate) }
        }

    val videoWidth = matchedFormat?.width?.takeIf { it > 0 } ?: activeVideoFormat?.width?.takeIf { it > 0 } ?: currentVideoWidth
    val videoHeight = matchedFormat?.height?.takeIf { it > 0 } ?: activeVideoFormat?.height?.takeIf { it > 0 } ?: currentVideoHeight
    val videoBitrate = activeVideoFormat?.bitrate?.takeIf { it > 0 } ?: currentVideoBitrate
    val videoCodec = activeVideoFormat?.let { format ->
        CustomDefaultTrackNameProvider.resolveCodecName(format.sampleMimeType, format.codecs)
    } ?: currentVideoCodec
    val videoDolbyVisionInfo = if (currentInternalPlayerEngine == InternalPlayerEngine.EXOPLAYER) {
        val effectiveMime = activeVideoFormat?.sampleMimeType ?: currentVideoTrackMimeType
        val effectiveCodecs = activeVideoFormat?.codecs ?: currentVideoTrackCodecs
        val effectiveColorTransfer =
            activeVideoFormat?.colorInfo?.colorTransfer ?: currentVideoTrackColorTransfer
        DolbyVisionMetadataFormatter.formatStreamInfoLabel(
            rpuMetadata = DolbyVisionConversionStats.getLastRpuMetadata(),
            sourceProfile = DolbyVisionConversionStats.getLastSourceProfile(),
            blSignalCompatibilityId = DolbyVisionConversionStats.getLastBlSignalCompatibilityId(),
            activeVideoMimeType = effectiveMime,
            activeVideoCodecs = effectiveCodecs,
            colorTransfer = effectiveColorTransfer,
            convertedToDv81 = DoviBridge.getConversionSuccessCount() > 0L ||
                DolbyVisionConversionStats.getCodecStringRewriteCount() > 0L,
            playingBaseLayerFallback = isMapDv7ToHevcActiveForCurrentPlayback,
            conversionMode = DolbyVisionConversionStats.getLastSelectedConversionMode(),
            activeVideoDecoderName = currentVideoDecoderName
        )
    } else {
        null
    }

    return StreamInfoData(
        addonName = currentAddonName,
        addonLogo = currentAddonLogo,
        streamName = state.currentStreamName,
        streamDescription = currentStreamDescription,
        filename = currentFilename,
        fileSize = currentVideoSize,
        videoCodec = videoCodec,
        videoDolbyVisionInfo = videoDolbyVisionInfo,
        videoWidth = videoWidth,
        videoHeight = videoHeight,
        videoFrameRate = state.detectedFrameRate.takeIf { it > 0f },
        videoBitrate = videoBitrate,
        fileBitrate = PlayerBitrateEstimator.fileBitrateBps(
            currentVideoSize,
            playbackTimeline.value.duration
        ),
        audioCodec = selectedAudio?.codec,
        audioChannels = selectedAudio?.channelCount?.let {
            CustomDefaultTrackNameProvider.getChannelLayoutName(it)
        },
        audioSampleRate = selectedAudio?.sampleRate,
        audioLanguage = selectedAudio?.language,
        subtitleName = selectedSubtitle?.name ?: addonSub?.lang,
        subtitleCodec = selectedSubtitle?.codec,
        subtitleLanguage = selectedSubtitle?.language ?: addonSub?.lang,
        subtitleSource = when {
            addonSub != null -> context.getString(R.string.stream_info_subtitle_source_addon)
            selectedSubtitle != null -> context.getString(R.string.stream_info_subtitle_source_embedded)
            else -> null
        },
        playerEngine = when (currentInternalPlayerEngine) {
            com.nuvio.tv.data.local.InternalPlayerEngine.EXOPLAYER -> context.getString(R.string.playback_engine_exoplayer)
            com.nuvio.tv.data.local.InternalPlayerEngine.MVP_PLAYER -> context.getString(R.string.playback_engine_mvplayer)
            com.nuvio.tv.data.local.InternalPlayerEngine.AUTO -> null
        },
        serverPlayback = serverPlaybackSummary()
    )
}

internal fun formatTorrentSpeed(context: android.content.Context, bytesPerSec: Long): String {
    return when {
        bytesPerSec >= 1_048_576 -> context.getString(R.string.unit_speed_mb_s, String.format("%.1f", bytesPerSec / 1_048_576.0))
        bytesPerSec >= 1_024 -> context.getString(R.string.unit_speed_kb_s, String.format("%.0f", bytesPerSec / 1_024.0))
        else -> context.getString(R.string.unit_speed_b_s, bytesPerSec)
    }
}
