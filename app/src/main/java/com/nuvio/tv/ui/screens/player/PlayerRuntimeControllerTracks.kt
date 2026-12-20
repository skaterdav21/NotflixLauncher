package com.nuvio.tv.ui.screens.player

import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Tracks
import androidx.media3.common.util.Util
import androidx.media3.common.util.UnstableApi
import com.nuvio.tv.core.player.FrameRateUtils
import com.nuvio.tv.data.local.InternalPlayerEngine
import com.nuvio.tv.domain.model.Subtitle
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale
import com.nuvio.tv.ui.util.languageCodeToName
import com.nuvio.tv.core.player.snapToStandardRate

@UnstableApi
internal fun PlayerRuntimeController.updateAvailableTracks(tracks: Tracks) {
    logSwitchTrace(
        stage = "exo-tracks-update-start",
        message = "groupCount=${tracks.groups.size} uiAudioIndex=${_uiState.value.selectedAudioTrackIndex} " +
                "uiSubtitleIndex=${_uiState.value.selectedSubtitleTrackIndex}"
    )
    val audioTracks = mutableListOf<TrackInfo>()
    val subtitleTracks = mutableListOf<TrackInfo>()
    var selectedAudioIndex = -1
    var selectedSubtitleIndex = -1

    var hasVideoTrack = false
    var firstVideoFormat: Format? = null
    var selectedVideoFormat: Format? = null
    var bestVideoTrackSupport = C.FORMAT_UNSUPPORTED_TYPE
    var selectedVideoTrackSupport = C.FORMAT_UNSUPPORTED_TYPE

    tracks.groups.forEachIndexed { groupIndex, trackGroup ->
        val trackType = trackGroup.type

        when (trackType) {
            C.TRACK_TYPE_VIDEO -> {
                if (trackGroup.length > 0) {
                    hasVideoTrack = true
                    if (firstVideoFormat == null) {
                        firstVideoFormat = trackGroup.getTrackFormat(0)
                    }
                }

                for (i in 0 until trackGroup.length) {
                    val support = trackGroup.getTrackSupport(i)
                    if (formatSupportRank(support) > formatSupportRank(bestVideoTrackSupport)) {
                        bestVideoTrackSupport = support
                    }
                    if (trackGroup.isTrackSelected(i)) {
                        val format = trackGroup.getTrackFormat(i)
                        val currentSelected = selectedVideoFormat
                        if (currentSelected == null || format.width > currentSelected.width ||
                            (format.width == currentSelected.width && (format.bitrate > currentSelected.bitrate))
                        ) {
                            selectedVideoFormat = format
                            selectedVideoTrackSupport = support
                        }
                    }
                }

                selectedVideoFormat?.let { format ->
                    if (format.frameRate > 0f) {
                        val raw = format.frameRate
                        val snapped = FrameRateUtils.snapToStandardRate(raw)
                        val ambiguousCinemaTrack = PlayerFrameRateHeuristics.isAmbiguousCinema24(raw)
                        if (!ambiguousCinemaTrack) {
                            frameRateProbeJob?.cancel()
                        }
                        _uiState.update { currentState ->
                            if (currentState.detectedFrameRateSource == FrameRateSource.PROBE &&
                                currentState.detectedFrameRate > 0f
                            ) {
                                currentState
                            } else {
                                currentState.copy(
                                    detectedFrameRateRaw = raw,
                                    detectedFrameRate = snapped,
                                    detectedFrameRateSource = FrameRateSource.TRACK
                                )
                            }
                        }
                    }
                    // Extract video codec, resolution, and bitrate for stream info
                    currentVideoCodec = CustomDefaultTrackNameProvider.resolveCodecName(format.sampleMimeType, format.codecs)
                    currentVideoWidth = format.width.takeIf { it > 0 }
                    currentVideoHeight = format.height.takeIf { it > 0 }
                    currentVideoBitrate = format.bitrate.takeIf { it > 0 }
                }
            }
            C.TRACK_TYPE_AUDIO -> {
                for (i in 0 until trackGroup.length) {
                    val format = trackGroup.getTrackFormat(i)
                    val isSelected = trackGroup.isTrackSelected(i)
                    if (isSelected) selectedAudioIndex = audioTracks.size

                    val codecName = CustomDefaultTrackNameProvider.formatNameFromMime(format.sampleMimeType)
                    val channelLayout = CustomDefaultTrackNameProvider.getChannelLayoutName(
                        format.channelCount
                    )
                    val langDisplay = format.language?.takeIf { it != "und" }?.let {
                        com.nuvio.tv.ui.util.languageCodeToName(it)
                    }
                    val baseName = format.label ?: langDisplay ?: context.getString(com.nuvio.tv.R.string.player_track_audio_fallback, audioTracks.size + 1)
                    val suffix = listOfNotNull(codecName, channelLayout).joinToString(" ")
                    val displayName = if (suffix.isNotEmpty()) "$baseName ($suffix)" else baseName

                    audioTracks.add(
                        TrackInfo(
                            index = audioTracks.size,
                            name = displayName,
                            language = format.language,
                            trackId = format.id,
                            codec = codecName,
                            channelCount = format.channelCount.takeIf { it > 0 },
                            isSelected = isSelected,
                            sampleRate = format.sampleRate.takeIf { it > 0 },
                            role = when {
                                format.roleFlags and C.ROLE_FLAG_COMMENTARY != 0 -> TrackRole.COMMENTARY
                                format.roleFlags and C.ROLE_FLAG_DESCRIBES_VIDEO != 0 -> TrackRole.AUDIO_DESCRIPTION
                                else -> null
                            }
                        )
                    )
                }
            }
            C.TRACK_TYPE_TEXT -> {
                for (i in 0 until trackGroup.length) {
                    val format = trackGroup.getTrackFormat(i)
                    // Skip addon subtitle tracks — they are managed separately
                    if (format.id?.contains(PlayerRuntimeController.ADDON_SUBTITLE_TRACK_ID_PREFIX) == true) continue
                    val isSelected = trackGroup.isTrackSelected(i)
                    if (isSelected) selectedSubtitleIndex = subtitleTracks.size

                    val hasForcedFlag = (format.selectionFlags and C.SELECTION_FLAG_FORCED) != 0
                    val trackTexts = listOfNotNull(format.label, format.language, format.id)
                    val nameHintForced = trackTexts.any { it.contains("forced", ignoreCase = true) }
                    val isSongsAndSigns = trackTexts.any {
                        it.contains("songs", ignoreCase = true) && it.contains("sign", ignoreCase = true)
                    }

                    subtitleTracks.add(
                        TrackInfo(
                            index = subtitleTracks.size,
                            name = format.label ?: format.language ?: context.getString(com.nuvio.tv.R.string.player_track_subtitle_fallback, subtitleTracks.size + 1),
                            language = format.language,
                            trackId = format.id,
                            codec = CustomDefaultTrackNameProvider.formatNameFromMime(format.sampleMimeType)
                                ?: CustomDefaultTrackNameProvider.formatNameFromMime(format.codecs),
                            isForced = hasForcedFlag || nameHintForced || isSongsAndSigns,
                            isSelected = isSelected
                        )
                    )
                }
            }
        }
    }

    currentStreamHasVideoTrack = hasVideoTrack
    val effectiveVideoFormat = selectedVideoFormat ?: firstVideoFormat
    val isHdrVideo = effectiveVideoFormat?.isHdrVideoFormat() == true ||
        _exoPlayer?.videoFormat?.isHdrVideoFormat() == true
    if (effectiveVideoFormat != null) {
        currentVideoTrackMimeType = effectiveVideoFormat.sampleMimeType
        currentVideoTrackCodecs = effectiveVideoFormat.codecs
        currentVideoTrackWidth = effectiveVideoFormat.width.coerceAtLeast(0)
        currentVideoTrackHeight = effectiveVideoFormat.height.coerceAtLeast(0)
        currentVideoTrackBitrate = effectiveVideoFormat.bitrate
        currentVideoTrackColorTransfer = effectiveVideoFormat.colorInfo?.colorTransfer
        currentVideoTrackSelected = selectedVideoFormat != null
        currentVideoTrackBestSupport = if (selectedVideoFormat != null) {
            selectedVideoTrackSupport
        } else {
            bestVideoTrackSupport
        }
        currentVideoTrackIsLikelyVc1 = Vc1VideoFormatHeuristics.isLikelyVc1(
            sampleMimeType = effectiveVideoFormat.sampleMimeType,
            codecs = effectiveVideoFormat.codecs,
            label = effectiveVideoFormat.label
        )
        playbackAnalyticsDiagnostics.onVideoTrackSnapshot(
            format = effectiveVideoFormat,
            support = Util.getFormatSupportString(currentVideoTrackBestSupport),
            selected = currentVideoTrackSelected
        )
        val videoTrackSignature = buildString {
            append(currentVideoTrackMimeType ?: "unknown")
            append('|')
            append(currentVideoTrackCodecs ?: "unknown")
            append('|')
            append(currentVideoTrackWidth)
            append('x')
            append(currentVideoTrackHeight)
            append("|vc1=")
            append(currentVideoTrackIsLikelyVc1)
            append("|selected=")
            append(currentVideoTrackSelected)
            append("|support=")
            append(Util.getFormatSupportString(currentVideoTrackBestSupport))
            append("|vc1TrackBypass=")
            append(isVc1TrackSelectionBypassActiveForCurrentPlayback)
        }
        if (videoTrackSignature != lastLoggedVideoTrackSignature) {
            lastLoggedVideoTrackSignature = videoTrackSignature
            Log.i(
                PlayerRuntimeController.TAG,
                "VIDEO_TRACK: mime=${currentVideoTrackMimeType ?: "unknown"} " +
                        "codecs=${currentVideoTrackCodecs ?: "unknown"} " +
                        "size=${currentVideoTrackWidth}x${currentVideoTrackHeight} " +
                        "vc1=$currentVideoTrackIsLikelyVc1 " +
                        "selected=$currentVideoTrackSelected " +
                        "support=${Util.getFormatSupportString(currentVideoTrackBestSupport)} " +
                        "vc1TrackBypassActive=$isVc1TrackSelectionBypassActiveForCurrentPlayback"
            )
        }
        if (currentVideoTrackIsLikelyVc1 &&
            !currentVideoTrackSelected &&
            !isVc1TrackSelectionBypassActiveForCurrentPlayback
        ) {
            val currentPosition = _exoPlayer?.currentPosition ?: 0L
            vc1TrackSelectionBypassStreamUrls.add(currentStreamUrl)
            Log.w(
                PlayerRuntimeController.TAG,
                "VIDEO_TRACK: VC-1 present but unselected (audio-only); forcing video selection so the decoder can fail visibly " +
                    "support=${Util.getFormatSupportString(currentVideoTrackBestSupport)} positionMs=$currentPosition"
            )
            retryCurrentStreamWithVc1TrackSelectionBypass(currentPosition)
            return
        }
    } else {
        currentVideoTrackMimeType = null
        currentVideoTrackCodecs = null
        currentVideoTrackWidth = 0
        currentVideoTrackHeight = 0
        currentVideoTrackColorTransfer = null
        currentVideoTrackSelected = false
        currentVideoTrackBestSupport = C.FORMAT_UNSUPPORTED_TYPE
        currentVideoTrackIsLikelyVc1 = false
        lastLoggedVideoTrackSignature = null
    }

    hasScannedTextTracksOnce = true
    Log.d(
        PlayerRuntimeController.TAG,
        "TRACKS updated: internalSubs=${subtitleTracks.size}, selectedInternalIndex=$selectedSubtitleIndex, " +
                "selectedAddon=${_uiState.value.selectedAddonSubtitle?.lang}, " +
                "pendingAddonLang=$pendingAddonSubtitleLanguage, pendingAddonTrackId=$pendingAddonSubtitleTrackId"
    )

    val pendingAddonTrackId = pendingAddonSubtitleTrackId
    if (!pendingAddonTrackId.isNullOrBlank()) {
        if (applyAddonSubtitleOverride(pendingAddonTrackId)) {
            Log.d(PlayerRuntimeController.TAG, "Selecting pending addon subtitle track id=$pendingAddonTrackId")
            pendingAddonSubtitleTrackId = null
            pendingAddonSubtitleLanguage = null
        }
    }

    val pendingLang = pendingAddonSubtitleLanguage
    if (
        pendingAddonSubtitleTrackId.isNullOrBlank() &&
        pendingLang != null &&
        subtitleTracks.isNotEmpty() &&
        _uiState.value.selectedAddonSubtitle == null
    ) {
        val preferredIndex = findBestInternalSubtitleTrackIndex(
            subtitleTracks = subtitleTracks,
            targets = listOf(pendingLang)
        )
        if (preferredIndex >= 0) {
            selectSubtitleTrack(preferredIndex)
            selectedSubtitleIndex = preferredIndex
        } else {
            Log.d(
                PlayerRuntimeController.TAG,
                "Skipping pending subtitle track switch: no text track matches language=$pendingLang"
            )
        }
        pendingAddonSubtitleLanguage = null
    }

    maybeRestorePendingAudioSelectionAfterSubtitleRefresh(audioTracks)?.let { restoredIndex ->
        selectedAudioIndex = restoredIndex
    }

    _uiState.update { state ->
        val finalSubtitleIndex = when {
            state.selectedAddonSubtitle != null -> -1
            selectedSubtitleIndex >= 0 -> selectedSubtitleIndex
            else -> state.selectedSubtitleTrackIndex
        }
        state.copy(
            audioTracks = audioTracks,
            subtitleTracks = subtitleTracks,
            selectedAudioTrackIndex = selectedAudioIndex,
            selectedSubtitleTrackIndex = finalSubtitleIndex,
            isHdrVideo = isHdrVideo
        )
    }
    updateAudioControlAvailability(audioTracks, selectedAudioIndex)
    logSwitchTrace(
        stage = "exo-tracks-update-end",
        message = "audioCount=${audioTracks.size} subtitleCount=${subtitleTracks.size} " +
                "selectedAudioIndex=$selectedAudioIndex selectedSubtitleIndex=$selectedSubtitleIndex"
    )
    rememberEffectiveExoSubtitleSelectionForEngineSwitch(
        subtitleTracks = subtitleTracks,
        selectedSubtitleIndex = selectedSubtitleIndex
    )
    applyPersistedTrackPreference(
        audioTracks = audioTracks,
        subtitleTracks = subtitleTracks
    )
    applyLosslessAudioDefaultIfUnset(audioTracks)
    if (currentStreamHasVideoTrack) {
        maybeScheduleFirstFrameWatchdog()
    } else {
        cancelFirstFrameWatchdog()
    }
    tryAutoSelectPreferredSubtitleFromAvailableTracks()
    maybeAdjustLibassPipelineForTracks(tracks)
}

private fun formatSupportRank(@C.FormatSupport formatSupport: Int): Int {
    return when (formatSupport) {
        C.FORMAT_HANDLED -> 4
        C.FORMAT_EXCEEDS_CAPABILITIES -> 3
        C.FORMAT_UNSUPPORTED_DRM -> 2
        C.FORMAT_UNSUPPORTED_SUBTYPE -> 1
        else -> 0
    }
}

private fun PlayerRuntimeController.rememberEffectiveExoSubtitleSelectionForEngineSwitch(
    subtitleTracks: List<TrackInfo>,
    selectedSubtitleIndex: Int
) {
    if (isUsingMpvEngine()) return

    val selection = when {
        selectedSubtitleIndex >= 0 -> {
            val selectedTrack = subtitleTracks.getOrNull(selectedSubtitleIndex) ?: return
            PlayerRuntimeController.RememberedSubtitleSelection.Internal(
                track = buildRememberedInternalSubtitleSelectionForEngineSwitch(
                    state = _uiState.value,
                    language = selectedTrack.language,
                    name = selectedTrack.name,
                    trackId = selectedTrack.trackId,
                    isForced = selectedTrack.isForced,
                    selectedUiTrackOverride = selectedTrack
                )
            )
        }
        _uiState.value.selectedAddonSubtitle != null -> {
            val addon = _uiState.value.selectedAddonSubtitle ?: return
            PlayerRuntimeController.RememberedSubtitleSelection.Addon(
                id = addon.id,
                url = addon.url,
                language = addon.lang,
                addonName = addon.addonName
            )
        }
        else -> null
    }

    if (selection != null) {
        logSwitchTrace(
            stage = "remember-effective-exo-subtitle",
            message = "selection=${describeRememberedSubtitleForSwitchTrace(selection)} selectedSubtitleIndex=$selectedSubtitleIndex"
        )
        effectiveSubtitleSelectionForEngineSwitch =
            PlayerRuntimeController.ExplicitSubtitleSelectionForEngineSwitch(
                streamUrl = currentStreamUrl,
                selection = selection
            )
    } else {
        logSwitchTrace(
            stage = "remember-effective-exo-subtitle",
            message = "selection=none selectedSubtitleIndex=$selectedSubtitleIndex addonSelected=${_uiState.value.selectedAddonSubtitle != null}"
        )
    }
}

internal fun PlayerRuntimeController.maybeAdjustLibassPipelineForTracks(tracks: Tracks) {
    if (libassPipelineSwitchInFlight) return

    val hasAssSsaTrack = tracks.hasAssSsaTextTrack()
    if (hasAssSsaTrack) {
        hasDetectedAssSsaTrackForCurrentStream = true
    }

    // Rebuild to add video effects when ASS is actively selected and mode is VIDEO_EFFECT.
    // setVideoEffects must be called before prepare(), so we need a full player rebuild.
    // Skip rebuild for DV content - DVFP corrupts Dolby Vision output.
    val hasDvVideoTrack = tracks.groups.any { group ->
        group.isSelected && group.type == C.TRACK_TYPE_VIDEO &&
            (0 until group.length).any { i ->
                group.getTrackFormat(i).sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION
            }
    }
    val needsVideoEffectRebuild = tracks.hasSelectedAssSsaTextTrack() &&
        activeAssVideoEffect == null &&
        activePlayerUsesLibass &&
        _uiState.value.libassRenderMode == com.nuvio.tv.data.local.LibassRenderMode.VIDEO_EFFECT &&
        !hasDvVideoTrack

    // Don't rebuild just to drop libass, except when it's holding the MKV extractor on a DV
    // file and blocking conversion; then drop it so the DV extractor runs.
    val desiredUseLibass = requestedUseLibassByUser && hasDetectedAssSsaTrackForCurrentStream
    val needsLibassPipelineSwitch = desiredUseLibass != activePlayerUsesLibass &&
        (desiredUseLibass || run {
            val libassBlockingDvConvert = activePlayerUsesLibass &&
                    isExperimentalDv7ToDv81ActiveForCurrentPlayback &&
                    tracks.hasDolbyVisionConvertibleVideoTrack()
            libassBlockingDvConvert
        })

    if (!needsLibassPipelineSwitch && !needsVideoEffectRebuild) return

    val player = _exoPlayer ?: return
    val resumePosition = player.currentPosition.takeIf { it > 0L }
    libassPipelineOverrideForCurrentStream = desiredUseLibass
    libassPipelineSwitchInFlight = true

    _uiState.update { state ->
        state.copy(
            pendingSeekPosition = resumePosition ?: state.pendingSeekPosition,
            showLoadingOverlay = state.loadingOverlayEnabled
        )
    }

    scope.launch {
        releasePlayer(flushPlaybackState = true, keepTorrentStream = true)
        reinitializeCurrentStream()
    }
}

private fun Tracks.hasAssSsaTextTrack(): Boolean {
    groups.forEach { trackGroup ->
        if (trackGroup.type != C.TRACK_TYPE_TEXT) return@forEach
        for (index in 0 until trackGroup.length) {
            val format = trackGroup.getTrackFormat(index)
            if (format.sampleMimeType == MimeTypes.TEXT_SSA) return true

            val hasAssCodec = format.codecs
                ?.split(',')
                ?.asSequence()
                ?.map { it.trim().lowercase(Locale.US) }
                ?.any { codec ->
                    codec == MimeTypes.TEXT_SSA ||
                            codec == "s_text/ass" ||
                            codec == "s_text/ssa" ||
                            codec.endsWith("/x-ssa")
                } == true
            if (hasAssCodec) return true
        }
    }
    return false
}

private fun Tracks.hasSelectedAssSsaTextTrack(): Boolean {
    groups.forEach { trackGroup ->
        if (trackGroup.type != C.TRACK_TYPE_TEXT || !trackGroup.isSelected) return@forEach
        for (index in 0 until trackGroup.length) {
            if (!trackGroup.isTrackSelected(index)) continue
            val format = trackGroup.getTrackFormat(index)
            if (format.sampleMimeType == MimeTypes.TEXT_SSA) return true

            val hasAssCodec = format.codecs
                ?.split(',')
                ?.asSequence()
                ?.map { it.trim().lowercase(Locale.US) }
                ?.any { codec ->
                    codec == MimeTypes.TEXT_SSA ||
                            codec == "s_text/ass" ||
                            codec == "s_text/ssa" ||
                            codec.endsWith("/x-ssa")
                } == true
            if (hasAssCodec) return true
        }
    }
    return false
}

internal const val H265_NAL_UNIT_TYPE_SPS = 33

internal fun PlayerRuntimeController.applyPersistedTrackPreference(
    audioTracks: List<TrackInfo>,
    subtitleTracks: List<TrackInfo>
) {
    val switchPending = pendingEngineSwitchTrackPreference
        ?.takeIf { it.streamUrl == currentStreamUrl }
    if (pendingEngineSwitchTrackPreference != null && switchPending == null) {
        logSwitchTrace(
            stage = "restore-switch-pref-clear",
            message = "reason=stream-mismatch pendingStream=${pendingEngineSwitchTrackPreference?.streamUrl} currentStream=$currentStreamUrl"
        )
        pendingEngineSwitchTrackPreference = null
    }
    val usingSwitchPending = switchPending != null
    val subtitlesOffInSettings =
        _uiState.value.subtitleStyle.preferredLanguage.trim().equals("none", ignoreCase = true)
    val dropRememberedSubtitle = switchPending == null && !isUserExplicitSubtitleSelection &&
        (subtitlesOffInSettings ||
            (com.nuvio.tv.youtube.YouTubeProgress.isYouTubeId(contentId) &&
                !com.nuvio.tv.youtube.YouTubeSettings.autoSubtitles(context)))
    val pendingCandidate = (switchPending?.preference ?: persistedTrackPreference)?.let { preference ->
        if (dropRememberedSubtitle) preference.copy(subtitle = null) else preference
    }
    logSwitchTrace(
        stage = "restore-enter",
        message = "usingSwitchPending=$usingSwitchPending switchPending=${switchPending != null} persisted=${persistedTrackPreference != null} " +
                "audioTracks=${audioTracks.size} subtitleTracks=${subtitleTracks.size} " +
                "uiAudioIndex=${_uiState.value.selectedAudioTrackIndex} uiSubtitleIndex=${_uiState.value.selectedSubtitleTrackIndex} " +
                "pendingAudio=${describeRememberedTrackForSwitchTrace(pendingCandidate?.audio)} " +
                "pendingSubtitle=${describeRememberedSubtitleForSwitchTrace(pendingCandidate?.subtitle)}"
    )
    val pending: PlayerRuntimeController.TrackPreference = pendingCandidate ?: run {
        logSwitchTrace(
            stage = "restore-skip",
            message = "reason=no-pending-preference"
        )
        return
    }
    val switchSourceEngine = switchPending?.sourceEngine
    var updatedPending = pending
    var updatedSubtitleIndex: Int? = null
    var updatedAddonSubtitle: com.nuvio.tv.domain.model.Subtitle? = null

    pending.audio?.let { audioSelection ->
        if (audioTracks.isEmpty()) {
            logSwitchTrace(
                stage = "restore-audio",
                message = "result=defer reason=no-audio-tracks"
            )
            Log.d(PlayerRuntimeController.TAG, "TRACK_PREF restore: audio deferred (no tracks yet)")
        } else {
            val index = findMatchingTrackIndex(audioTracks, audioSelection)
            if (index >= 0) {
                val alreadySelected = audioTracks.getOrNull(index)?.isSelected == true
                logSwitchTrace(
                    stage = "restore-audio",
                    message = "result=match index=$index alreadySelected=$alreadySelected " +
                            "target=${describeRememberedTrackForSwitchTrace(audioSelection)} " +
                            "matched=${audioTracks.getOrNull(index)?.let { describeTrackInfoForRestoreLog(it) }}"
                )
                if (!alreadySelected) {
                    Log.d(PlayerRuntimeController.TAG, "TRACK_PREF restore: audio index=$index lang=${audioTracks[index].language} name=${audioTracks[index].name}")
                    selectAudioTrack(index)
                    _uiState.update { it.copy(selectedAudioTrackIndex = index) }
                } else {
                    Log.d(PlayerRuntimeController.TAG, "TRACK_PREF restore: audio index=$index already selected, clearing")
                    updatedPending = updatedPending.copy(audio = null)
                }
            } else {
                logSwitchTrace(
                    stage = "restore-audio",
                    message = "result=no-match target=${describeRememberedTrackForSwitchTrace(audioSelection)} " +
                            "candidates=${describeTrackCandidatesForRestoreLog(audioTracks)}"
                )
                Log.d(PlayerRuntimeController.TAG, "TRACK_PREF restore: audio no match for lang=${audioSelection.language} name=${audioSelection.name}, clearing")
                updatedPending = updatedPending.copy(audio = null)
            }
        }
    }

    when (val subtitleSelection = pending.subtitle) {
        null -> Unit
        PlayerRuntimeController.RememberedSubtitleSelection.Disabled -> {
            val alreadyDisabled = subtitleTracks.none { it.isSelected }
            logSwitchTrace(
                stage = "restore-subtitle-disabled",
                message = "alreadyDisabled=$alreadyDisabled subtitleTrackCount=${subtitleTracks.size}"
            )
            if (!alreadyDisabled) {
                Log.d(PlayerRuntimeController.TAG, "TRACK_PREF restore: subtitle disabled (re-applying)")
                autoSubtitleSelected = true
                isUserExplicitSubtitleSelection = true
                subtitleDisabledByPersistedPreference = true
                disableSubtitles()
                updatedSubtitleIndex = -1
            } else {
                Log.d(PlayerRuntimeController.TAG, "TRACK_PREF restore: subtitle already disabled, clearing")
                autoSubtitleSelected = true
                isUserExplicitSubtitleSelection = true
                subtitleDisabledByPersistedPreference = true
                updatedSubtitleIndex = -1
                updatedPending = updatedPending.copy(subtitle = null)
            }
        }
        is PlayerRuntimeController.RememberedSubtitleSelection.Internal -> {
            if (subtitleTracks.isEmpty()) {
                logSwitchTrace(
                    stage = "restore-subtitle-internal",
                    message = "result=defer reason=no-subtitle-tracks target=${describeRememberedTrackForSwitchTrace(subtitleSelection.track)}"
                )
                Log.d(PlayerRuntimeController.TAG, "TRACK_PREF restore: internal subtitle deferred (no tracks yet)")
            } else {
                val index = if (usingSwitchPending && switchSourceEngine != null) {
                    findMatchingTrackIndexForEngineSwitchToMpv(
                        tracks = subtitleTracks,
                        target = subtitleSelection.track,
                        sourceEngine = switchSourceEngine
                    )
                } else {
                    findMatchingTrackIndex(subtitleTracks, subtitleSelection.track)
                }
                logSwitchTrace(
                    stage = "restore-subtitle-internal",
                    message = "mode=${if (usingSwitchPending && switchSourceEngine != null) "switch-hint-aware" else "regular"} " +
                            "sourceEngine=$switchSourceEngine resultIndex=$index target=${describeRememberedTrackForSwitchTrace(subtitleSelection.track)}"
                )
                if (index >= 0) {
                    val alreadySelected = subtitleTracks.getOrNull(index)?.isSelected == true
                    logSwitchTrace(
                        stage = "restore-subtitle-internal-match",
                        message = "index=$index alreadySelected=$alreadySelected " +
                                "matched=${subtitleTracks.getOrNull(index)?.let { describeTrackInfoForRestoreLog(it) }}"
                    )
                    if (!alreadySelected) {
                        Log.d(PlayerRuntimeController.TAG, "TRACK_PREF restore: internal subtitle index=$index (re-applying)")
                        autoSubtitleSelected = true
                        isUserExplicitSubtitleSelection = true
                        selectSubtitleTrack(index)
                        updatedSubtitleIndex = index
                        updatedPending = updatedPending.copy(subtitle = null)
                    } else {
                        Log.d(PlayerRuntimeController.TAG, "TRACK_PREF restore: internal subtitle index=$index already selected, keeping for pipeline restart")
                        autoSubtitleSelected = true
                        isUserExplicitSubtitleSelection = true
                        updatedSubtitleIndex = index
                    }
                } else {
                    val shouldDeferSwitchRestore = usingSwitchPending &&
                            switchSourceEngine == InternalPlayerEngine.EXOPLAYER &&
                            isUsingMpvEngine() &&
                            hasSparseMpvSubtitleMetadataForEngineSwitch(subtitleTracks)
                    logSwitchTrace(
                        stage = "restore-subtitle-internal-no-match",
                        message = "shouldDeferSwitchRestore=$shouldDeferSwitchRestore " +
                                "target=${describeRememberedTrackForSwitchTrace(subtitleSelection.track)} " +
                                "candidates=${describeTrackCandidatesForRestoreLog(subtitleTracks)}"
                    )
                    val resolvedVariant = PlayerSubtitleUtils.detectTrackLanguageVariant(
                        language = subtitleSelection.track.language,
                        name = subtitleSelection.track.name,
                        trackId = subtitleSelection.track.trackId
                    )
                    if (shouldDeferSwitchRestore) {
                        logSwitchTrace(
                            stage = "restore-subtitle-internal-no-match",
                            message = "action=defer reason=sparse-mpv-metadata"
                        )
                    } else {
                        val state = _uiState.value
                        val addonFallback = state.addonSubtitles.firstOrNull { subtitle ->
                            PlayerSubtitleUtils.matchesLanguageCode(subtitle.lang, resolvedVariant)
                        }
                        if (addonFallback != null) {
                            logSwitchTrace(
                                stage = "restore-subtitle-internal-fallback-addon",
                                message = "addonId=${addonFallback.id} addonLang=${addonFallback.lang} variant=$resolvedVariant"
                            )
                            Log.d(
                                PlayerRuntimeController.TAG,
                                "TRACK_PREF restore: internal no match, falling back to addon lang=${addonFallback.lang} variant=$resolvedVariant"
                            )
                            autoSubtitleSelected = true
                            isUserExplicitSubtitleSelection = true
                            subtitleAddonRestoredByPersistedPreference = true
                            pendingRestoredAddonSubtitle = addonFallback
                            selectAddonSubtitle(addonFallback)
                            maybeRunAutomaticSubtitleSync(addonFallback) // AutoSync hook
                            updatedAddonSubtitle = addonFallback
                            updatedPending = updatedPending.copy(subtitle = null)
                        } else {
                            logSwitchTrace(
                                stage = "restore-subtitle-internal-no-match",
                                message = "action=clear reason=no-addon-fallback variant=$resolvedVariant"
                            )
                            Log.d(PlayerRuntimeController.TAG, "TRACK_PREF restore: internal subtitle no match, no addon fallback for variant=$resolvedVariant, clearing")
                            updatedPending = updatedPending.copy(subtitle = null)
                        }
                    }
                }
            }
        }
        is PlayerRuntimeController.RememberedSubtitleSelection.Addon -> {
            val state = _uiState.value
            // Only restore addon subtitle on exact match (same addon + same track ID).
            // Looser matches (same addon + same language, or any addon + same language)
            // should NOT override the normal auto-selection logic which prefers embedded
            // tracks over addon subtitles.
            val addonMatch = state.addonSubtitles.firstOrNull { subtitle ->
                subtitle.addonName == subtitleSelection.addonName && subtitle.id == subtitleSelection.id
            }
            if (addonMatch != null) {
                logSwitchTrace(
                    stage = "restore-subtitle-addon",
                    message = "result=match addonId=${addonMatch.id} addonLang=${addonMatch.lang} addon=${addonMatch.addonName}"
                )
                Log.d(
                    PlayerRuntimeController.TAG,
                    "Restoring same-series addon subtitle lang=${addonMatch.lang} id=${addonMatch.id}"
                )
                autoSubtitleSelected = true
                isUserExplicitSubtitleSelection = true
                subtitleAddonRestoredByPersistedPreference = true
                pendingRestoredAddonSubtitle = addonMatch
                selectAddonSubtitle(addonMatch)
                // The user's own pick for this series: try it first and keep it if it fits;
                // only when it does not, look for another same-language subtitle that does.
                maybeRunAutomaticSubtitleSync(
                    addonMatch,
                    com.nuvio.tv.ui.screens.player.autosync.AutoSyncCandidateScope.SELECTED_THEN_SEARCH
                ) // AutoSync hook
                updatedAddonSubtitle = addonMatch
                val shouldKeepPendingUntilMpvConfirmsSelection =
                    usingSwitchPending && isUsingMpvEngine()
                val addonSelectedInMpv =
                    !shouldKeepPendingUntilMpvConfirmsSelection ||
                            isMpvAddonSubtitleTrackActive(addonMatch)
                if (addonSelectedInMpv) {
                    updatedPending = updatedPending.copy(subtitle = null)
                } else {
                    logSwitchTrace(
                        stage = "restore-subtitle-addon",
                        message = "result=defer-clear reason=mpv-addon-not-active-yet " +
                                "addonId=${addonMatch.id} addonLang=${addonMatch.lang}"
                    )
                }
            } else {
                val addonSubtitlesStillLoading = state.isLoadingAddonSubtitles || state.addonSubtitles.isEmpty()
                if (addonSubtitlesStillLoading) {
                    // Addon subtitles haven't loaded yet — keep the preference
                    // so it can be restored once they arrive. Block auto-selection
                    // to prevent internal tracks from overriding the user's choice.
                    logSwitchTrace(
                        stage = "restore-subtitle-addon",
                        message = "result=defer targetAddonId=${subtitleSelection.id} targetLang=${subtitleSelection.language} " +
                            "addonPool=${state.addonSubtitles.size} isLoadingAddonSubtitles=${state.isLoadingAddonSubtitles}"
                    )
                    autoSubtitleSelected = true
                    isUserExplicitSubtitleSelection = true
                    subtitleAddonRestoredByPersistedPreference = true
                } else {
                    logSwitchTrace(
                        stage = "restore-subtitle-addon",
                        message = "result=no-exact-match targetAddonId=${subtitleSelection.id} targetLang=${subtitleSelection.language} " +
                            "addonPool=${state.addonSubtitles.size}, falling back to auto-selection"
                    )
                    // Clear the persisted subtitle preference so tryAutoSelectPreferredSubtitleFromAvailableTracks
                    // can run its normal logic (prefer embedded over addon).
                    updatedPending = updatedPending.copy(subtitle = null)
                    // Reset auto-select flag in case it was set during the defer
                    // phase — allows tryAutoSelect to pick an embedded track.
                    autoSubtitleSelected = false
                    isUserExplicitSubtitleSelection = false
                    subtitleAddonRestoredByPersistedPreference = false
                }
            }
        }
    }

    _uiState.update { state ->
        state.copy(
            selectedSubtitleTrackIndex = updatedSubtitleIndex ?: state.selectedSubtitleTrackIndex,
            selectedAddonSubtitle = updatedAddonSubtitle ?: if (updatedSubtitleIndex != null) null else state.selectedAddonSubtitle
        )
    }
    val normalizedPending = updatedPending.takeUnless { it.audio == null && it.subtitle == null }
    if (usingSwitchPending) {
        logSwitchTrace(
            stage = "restore-exit-switch",
            message = "remainingAudio=${describeRememberedTrackForSwitchTrace(normalizedPending?.audio)} " +
                    "remainingSubtitle=${describeRememberedSubtitleForSwitchTrace(normalizedPending?.subtitle)}"
        )
        pendingEngineSwitchTrackPreference = normalizedPending?.let { preference ->
            PlayerRuntimeController.PendingEngineSwitchTrackPreference(
                streamUrl = currentStreamUrl,
                preference = preference,
                sourceEngine = switchSourceEngine ?: currentInternalPlayerEngine
            )
        }
    } else {
        logSwitchTrace(
            stage = "restore-exit-persisted",
            message = "remainingAudio=${describeRememberedTrackForSwitchTrace(normalizedPending?.audio)} " +
                    "remainingSubtitle=${describeRememberedSubtitleForSwitchTrace(normalizedPending?.subtitle)}"
        )
        persistedTrackPreference = normalizedPending
    }
}
