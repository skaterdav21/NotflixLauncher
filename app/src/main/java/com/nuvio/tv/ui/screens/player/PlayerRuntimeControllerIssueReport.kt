package com.nuvio.tv.ui.screens.player

import android.net.Uri
import com.nuvio.tv.core.player.LastPlaybackDiagnostics
import com.nuvio.tv.core.util.plainMessage
import com.nuvio.tv.data.repository.PlaybackIssueErrorInput
import com.nuvio.tv.data.repository.PlaybackIssuePlaybackSettingsInput
import com.nuvio.tv.data.repository.PlaybackIssueReportInput
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal fun PlayerRuntimeController.submitPlaybackIssueReport() {
    val state = _uiState.value
    if (!state.playbackIssueReportsEnabled) return
    if (state.playbackIssueReportStatus == PlaybackIssueReportStatus.Sending ||
        state.playbackIssueReportStatus == PlaybackIssueReportStatus.Sent
    ) return
    val timeline = _playbackTimeline.value
    val isStalker = com.nuvio.tv.core.player.isStalkerPlaybackAddress(currentStreamUrl) || mediaSourceFactory.stalkerMediaPolicy != null
    val diagnosticSnapshot = lastPlaybackDiagnosticsForReport.takeIf { it.timestampMs > 0L }
        ?: LastPlaybackDiagnostics(
            timestampMs = System.currentTimeMillis(),
            host = currentStreamUrl.reportSafeHost(),
            result = state.error?.let { "Error: $it" } ?: "Pending"
        )
    val diagnostics = if (isStalker) diagnosticSnapshot.copy(host = "stalker", streamUrl = null, headersJson = null,
        result = diagnosticSnapshot.result.takeIf { it in setOf("Pending", "Played") } ?: "Stalker playback failed") else diagnosticSnapshot
    val rawReportError = lastPlaybackIssueError
        ?: PlaybackIssueErrorInput(
            displayMessage = state.error,
            errorCode = null,
            errorCodeName = null,
            exceptionClass = null,
            causeClass = null,
            causeMessage = null,
            httpStatus = null
        )
    val reportError = if (isStalker) rawReportError.copy(
        displayMessage = if (state.error == null) null else "Stalker playback failed",
        causeMessage = null
    ) else rawReportError
    val audioTrack = state.audioTracks.reportTrackLabel(state.selectedAudioTrackIndex)
    val subtitleTrack = state.subtitleTracks.reportTrackLabel(state.selectedSubtitleTrackIndex)
    val reportReason = PlayerStartupLoadingPolicy.loadingStallReportReason(
        showLoadingOverlay = state.showLoadingOverlay,
        hasRenderedFirstFrame = hasRenderedFirstFrame,
        error = state.error,
    )
    val loadingInput = buildPlaybackIssueLoadingInput(reportReason)
    val playbackAnalyticsInput = playbackAnalyticsDiagnostics.snapshot(
        player = _exoPlayer,
        hasRenderedFirstFrame = hasRenderedFirstFrame,
        rebufferCount = rebufferCount,
        rebufferTotalMs = rebufferTotalMs,
        rebufferStartedAtMs = rebufferStartedAtMs
    ).copy(startupStages = loadingInput.events)
    val input = PlaybackIssueReportInput(
        diagnostics = diagnostics,
        error = reportError,
        title = title,
        contentName = contentName,
        contentId = contentId,
        contentType = contentType,
        videoId = currentVideoId,
        season = currentSeason,
        episode = currentEpisode,
        episodeTitle = currentEpisodeTitle,
        releaseYear = year,
        streamUrl = if (isStalker) "" else currentStreamUrl,
        streamMimeType = currentStreamMimeType,
        streamName = state.currentStreamName,
        addonName = currentAddonName,
        videoHash = currentVideoHash,
        videoSize = currentVideoSize,
        requestHeaders = if (isStalker) emptyMap() else currentHeaders,
        responseHeaders = if (isStalker) emptyMap() else currentStreamResponseHeaders,
        playerEngine = currentInternalPlayerEngine.name,
        loading = loadingInput,
        positionMs = timeline.currentPosition.takeIf { it > 0L },
        durationMs = timeline.duration.takeIf { it > 0L },
        bufferedPositionMs = timeline.bufferedPosition.takeIf { it > 0L },
        selectedAudioTrack = if (isStalker) null else audioTrack,
        selectedSubtitleTrack = if (isStalker) null else subtitleTrack,
        isTorrentStream = isTorrentStream,
        playbackSettings = buildPlaybackIssuePlaybackSettingsInput(),
        playbackAnalytics = playbackAnalyticsInput
    )

    val requestVersion = playbackIssueReportRequestVersion.incrementAndGet()
    _uiState.update {
        it.copy(
            playbackIssueReportStatus = PlaybackIssueReportStatus.Sending,
            playbackIssueReportId = null,
            playbackIssueReportError = null
        )
    }
    scope.launch {
        val result = playbackIssueReportRepository.submit(input)
        _uiState.update { current ->
            if (playbackIssueReportRequestVersion.get() != requestVersion ||
                current.playbackIssueReportStatus != PlaybackIssueReportStatus.Sending
            ) {
                current
            } else {
                result.fold(
                    onSuccess = { reportId ->
                        current.copy(
                            playbackIssueReportStatus = PlaybackIssueReportStatus.Sent,
                            playbackIssueReportId = reportId,
                            playbackIssueReportError = null
                        )
                    },
                    onFailure = { error ->
                        current.copy(
                            playbackIssueReportStatus = PlaybackIssueReportStatus.Failed,
                            playbackIssueReportId = null,
                            playbackIssueReportError = plainMessage(context, error.message)
                        )
                    }
                )
            }
        }
    }
}

private fun PlayerRuntimeController.buildPlaybackIssuePlaybackSettingsInput(): PlaybackIssuePlaybackSettingsInput {
    val settings = currentPlayerSettingsForReport
    val state = _uiState.value
    val effectiveDecoderPriority = cachedDecoderPriority
    return PlaybackIssuePlaybackSettingsInput(
        playerPreference = settings.playerPreference.name,
        internalPlayerEngine = settings.internalPlayerEngine.name,
        resolvedInternalPlayerEngine = currentInternalPlayerEngine.name,
        autoSwitchInternalPlayerOnError = settings.autoSwitchInternalPlayerOnError,
        decoderPriority = settings.decoderPriority,
        decoderPriorityName = decoderPriorityReportName(settings.decoderPriority),
        effectiveDecoderPriority = effectiveDecoderPriority,
        effectiveDecoderPriorityName = decoderPriorityReportName(effectiveDecoderPriority),
        downmixEnabled = settings.downmixEnabled,
        audioOutputChannels = settings.audioOutputChannels.settingValue,
        maintainOriginalAudioOnDownmix = settings.maintainOriginalAudioOnDownmix,
        tunnelingEnabled = settings.tunnelingEnabled,
        tunnelingEffective = state.tunnelingEnabled,
        forceOpticalPassthrough = settings.forceOpticalPassthrough,
        skipSilence = settings.skipSilence,
        audioAmplificationDb = settings.audioAmplificationDb,
        centerMixLevelDb = settings.centerMixLevelDb,
        persistAudioAmplification = settings.persistAudioAmplification,
        rememberAudioDelayPerDevice = settings.rememberAudioDelayPerDevice,
        preferredAudioLanguage = settings.preferredAudioLanguage,
        secondaryPreferredAudioLanguage = settings.secondaryPreferredAudioLanguage,
        preferredSubtitleLanguage = settings.subtitleStyle.preferredLanguage,
        secondaryPreferredSubtitleLanguage = settings.subtitleStyle.secondaryPreferredLanguage,
        useForcedSubtitles = settings.subtitleStyle.useForcedSubtitles,
        showOnlyPreferredSubtitleLanguages = settings.subtitleStyle.showOnlyPreferredLanguages,
        useLibass = settings.useLibass,
        activePlayerUsesLibass = requestedUseLibassByUser && !isUsingMpvEngine(),
        libassRenderType = settings.libassRenderType.name,
        addonSubtitleStartupMode = "SIDECAR",
        externalPlayerForwardSubtitles = settings.externalPlayerForwardSubtitles,
        subtitleOrganizationMode = settings.subtitleOrganizationMode.name,
        loadingOverlayEnabled = settings.loadingOverlayEnabled,
        showPlayerLoadingStatus = settings.showPlayerLoadingStatus,
        playbackIssueReportsEnabled = settings.playbackIssueReportsEnabled,
        dv5ToDv81Enabled = settings.dv5ToDv81Enabled,
        dv7ToDv81PreserveMappingEnabled = settings.dv7ToDv81PreserveMappingEnabled,
        dv7HandlingMode = settings.dv7HandlingMode.name,
        dv7LibdoviModeOverride = settings.dv7LibdoviModeOverride,
        stripHdr10PlusSei = settings.stripHdr10PlusSei,
        mpvHardwareDecodeMode = settings.mpvHardwareDecodeMode.name,
        frameRateMatchingMode = settings.frameRateMatchingMode.name,
        resolutionMatchingEnabled = settings.resolutionMatchingEnabled,
        resizeMode = settings.resizeMode,
        aspectMode = state.aspectMode.name,
        bufferEngineEnabled = settings.bufferEngineEnabled,
        minBufferMs = settings.bufferSettings.minBufferMs,
        maxBufferMs = settings.bufferSettings.maxBufferMs,
        bufferForPlaybackMs = settings.bufferSettings.bufferForPlaybackMs,
        bufferForPlaybackAfterRebufferMs = settings.bufferSettings.bufferForPlaybackAfterRebufferMs,
        targetBufferSizeMb = settings.bufferSettings.targetBufferSizeMb,
        backBufferDurationMs = settings.bufferSettings.backBufferDurationMs,
        effectiveBackBufferDurationMs = effectiveBackBufferDurationMs,
        retainBackBufferFromKeyframe = settings.bufferSettings.retainBackBufferFromKeyframe,
        parallelNetworkEnabled = settings.parallelNetworkEnabled,
        bufferBudgetManaged = settings.bufferBudgetManaged,
        allowLargeTargetBuffer = settings.allowLargeTargetBuffer,
        vodCacheEnabled = settings.vodCacheEnabled,
        vodCacheSizeMode = settings.vodCacheSizeMode.name,
        vodCacheSizeMb = settings.vodCacheSizeMb,
        useParallelConnections = settings.useParallelConnections,
        parallelConnectionCount = settings.parallelConnectionCount,
        parallelChunkSizeKb = settings.parallelChunkSizeKb,
        enableHttp2 = false,
        nuvioPerformanceModeEnabled = settings.nuvioPerformanceModeEnabled,
        streamAutoPlayMode = settings.streamAutoPlayMode.name,
        streamAutoPlaySource = settings.streamAutoPlaySource.name,
        streamAutoPlayNextEpisodeEnabled = settings.streamAutoPlayNextEpisodeEnabled,
        streamAutoPlayPreferBingeGroupForNextEpisode = settings.streamAutoPlayPreferBingeGroupForNextEpisode,
        streamAutoPlayReuseBingeGroup = settings.streamAutoPlayReuseBingeGroup,
        streamAutoPlayTimeoutSeconds = settings.streamAutoPlayTimeoutSeconds,
        stillWatchingEnabled = settings.stillWatchingEnabled,
        stillWatchingEpisodeThreshold = settings.stillWatchingEpisodeThreshold,
        nextEpisodeThresholdMode = settings.nextEpisodeThresholdMode.name,
        nextEpisodeThresholdPercent = settings.nextEpisodeThresholdPercent,
        nextEpisodeThresholdMinutesBeforeEnd = settings.nextEpisodeThresholdMinutesBeforeEnd,
        streamReuseLastLinkEnabled = settings.streamReuseLastLinkEnabled,
        streamReuseLastLinkCacheHours = settings.streamReuseLastLinkCacheHours,
        adaptiveVodBufferEnabled = settings.adaptiveVodBufferEnabled
    )
}

private fun decoderPriorityReportName(priority: Int): String =
    when (priority) {
        0 -> "DEVICE_ONLY"
        2 -> "PREFER_APP"
        else -> "PREFER_DEVICE"
    }

private fun List<TrackInfo>.reportTrackLabel(selectedIndex: Int): String? {
    val track = firstOrNull { it.index == selectedIndex } ?: getOrNull(selectedIndex) ?: return null
    return buildString {
        append(track.name)
        track.language?.takeIf { it.isNotBlank() }?.let { append(" | ").append(it) }
        track.codec?.takeIf { it.isNotBlank() }?.let { append(" | ").append(it) }
        track.channelCount?.let { append(" | ").append(it).append("ch") }
    }
}

private fun String.reportSafeHost(): String {
    if (com.nuvio.tv.core.player.isStalkerPlaybackAddress(this)) return "stalker"
    return runCatching { Uri.parse(this).host ?: "unknown" }.getOrDefault("unknown")
}
