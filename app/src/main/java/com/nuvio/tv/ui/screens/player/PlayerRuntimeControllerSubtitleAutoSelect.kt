package com.nuvio.tv.ui.screens.player

import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.Player
import kotlinx.coroutines.flow.update

internal fun PlayerRuntimeController.tryAutoSelectPreferredSubtitleFromAvailableTracks() {
    val subtitlesOffInSettings =
        _uiState.value.subtitleStyle.preferredLanguage.trim().equals("none", ignoreCase = true)
    if (com.nuvio.tv.youtube.YouTubeProgress.isYouTubeId(contentId) &&
        (!com.nuvio.tv.youtube.YouTubeSettings.autoSubtitles(context) || subtitlesOffInSettings)) {
        if (!isUserExplicitSubtitleSelection) {
            if (!youtubeSubtitleStartApplied && (if (isUsingMpvEngine()) mpvView != null else _exoPlayer != null)) {
                youtubeSubtitleStartApplied = true
                disableSubtitles()
                autoSubtitleSelected = true
            }
            return
        }
        youtubeSubtitleStartApplied = true
    }
    // Temporary subtitles on rewind: the automatic choice must not replace them, or they would stay on.
    if (rewindSubtitleTrackIndex != null) return
    if (isUserExplicitSubtitleSelection) {
        Log.d(PlayerRuntimeController.TAG, "AUTO_SUB stop: user explicitly selected current subtitle")
        return
    }
    if (hasBurnedInServerSubtitle) {
        Log.d(PlayerRuntimeController.TAG, "AUTO_SUB stop: server is burning in a subtitle")
        return
    }
    val state = _uiState.value
    val preferredTargets = subtitleLanguageTargets()
    val primaryTarget = preferredTargets.firstOrNull()

    if (autoSubtitleSelected) {
        val currentSelectedLang = when {
            state.selectedAddonSubtitle != null -> state.selectedAddonSubtitle?.lang
            state.selectedSubtitleTrackIndex >= 0 -> state.subtitleTracks.getOrNull(state.selectedSubtitleTrackIndex)?.language
            else -> null
        }
        val isPrimarySatisfied = primaryTarget != null && currentSelectedLang != null &&
            PlayerSubtitleUtils.matchesLanguageCode(currentSelectedLang, primaryTarget)
        val hasBetterAddonMatch = !isPrimarySatisfied && primaryTarget != null &&
            state.addonSubtitles.any { PlayerSubtitleUtils.matchesLanguageCode(it.lang, primaryTarget) }

        if (!hasBetterAddonMatch) return
    }
    val selectedAudioTrack = selectedAudioTrackForSubtitleMatching(state)
    val useForcedSubtitles = state.subtitleStyle.useForcedSubtitles
    val forcedTarget = when {
        !useForcedSubtitles -> null
        primaryTarget != null && selectedAudioTrack != null && audioMatchesSubtitleTargetForForced(selectedAudioTrack, primaryTarget) ->
            primaryTarget
        primaryTarget == null &&
            selectedAudioTrack != null &&
            selectedAudioMatchesResolvedPreferredAudio(selectedAudioTrack) ->
            selectedAudioLanguageTarget(selectedAudioTrack)
        else -> null
    }
    val forcedOnly = forcedTarget != null
    val targets = when {
        forcedTarget != null -> listOf(forcedTarget)
        primaryTarget != null -> preferredTargets
        else -> emptyList()
    }
    Log.d(
        PlayerRuntimeController.TAG,
        "AUTO_SUB eval: targets=$targets, forcedOnly=$forcedOnly, selectedAudio=${selectedAudioTrack?.language}/${selectedAudioTrack?.name}, scannedText=$hasScannedTextTracksOnce, " +
            "internalCount=${state.subtitleTracks.size}, selectedInternal=${state.selectedSubtitleTrackIndex}, " +
            "addonCount=${state.addonSubtitles.size}, selectedAddon=${state.selectedAddonSubtitle?.lang}"
    )
    if (useForcedSubtitles && selectedAudioTrack == null) {
        Log.d(PlayerRuntimeController.TAG, "AUTO_SUB defer: selected audio track unknown")
        return
    }
    if (targets.isEmpty()) {
        autoSubtitleSelected = true
        Log.d(PlayerRuntimeController.TAG, "AUTO_SUB stop: preferred=none")
        if (isUsingMpvEngine()) {
            mpvView?.disableSubtitles()
        }
        return
    }

    val internalIndex = findBestInternalSubtitleTrackIndex(
        subtitleTracks = state.subtitleTracks,
        targets = targets,
        forcedOnly = forcedOnly,
        normalOnly = !forcedOnly,
        selectedAudioTrack = selectedAudioTrack
    )
    if (internalIndex >= 0 && hasScannedTextTracksOnce) {
        // Determine which target position this internal match satisfies,
        // taking regional variant into account so that e.g. a PT-BR track
        // is not treated as a primary match when the user wants PT.
        val matchedTrack = state.subtitleTracks[internalIndex]
        val trackVariant = PlayerSubtitleUtils.detectTrackLanguageVariant(
            language = matchedTrack.language,
            name = matchedTrack.name,
            trackId = matchedTrack.trackId
        )
        val matchedTargetPosition = targets.indexOfFirst { target ->
            val normalizedTarget = PlayerSubtitleUtils.normalizeLanguageCode(target)
            trackVariant == normalizedTarget ||
                    PlayerSubtitleUtils.matchesLanguageCode(trackVariant, target)
        }
        val addonSubtitlesLoaded = !state.isLoadingAddonSubtitles
        if (matchedTargetPosition > 0 && !addonSubtitlesLoaded) {
            Log.d(
                PlayerRuntimeController.TAG,
                "AUTO_SUB defer: internal match is secondary target pos=$matchedTargetPosition, addons still loading"
            )
            return
        }
        // If internal match is secondary and a primary addon match exists, prefer the addon.
        if (matchedTargetPosition > 0 && addonSubtitlesLoaded) {
            val primaryTarget = targets.first()
            val primaryAddonMatch = state.addonSubtitles.firstOrNull { subtitle ->
                PlayerSubtitleUtils.matchesLanguageCode(subtitle.lang, primaryTarget)
            }
            if (primaryAddonMatch != null) {
                autoSubtitleSelected = true
                Log.d(
                    PlayerRuntimeController.TAG,
                    "AUTO_SUB pick addon (primary) over internal (secondary): addon lang=${primaryAddonMatch.lang} vs internal variant=$trackVariant"
                )
                selectAddonSubtitle(primaryAddonMatch)
                maybeRunAutomaticSubtitleSync(primaryAddonMatch) // AutoSync hook
                return
            }
        }
        autoSubtitleSelected = true
        val currentInternal = state.selectedSubtitleTrackIndex
        val currentAddon = state.selectedAddonSubtitle
        if (currentInternal != internalIndex || currentAddon != null) {
            Log.d(PlayerRuntimeController.TAG, "AUTO_SUB pick internal index=$internalIndex lang=${state.subtitleTracks[internalIndex].language}")
            selectSubtitleTrack(internalIndex)
            _uiState.update { it.copy(selectedSubtitleTrackIndex = internalIndex, selectedAddonSubtitle = null) }
        } else {
            Log.d(PlayerRuntimeController.TAG, "AUTO_SUB stop: preferred internal already selected")
        }
        return
    }

    if (forcedOnly) {
        val requiredForcedTarget = forcedTarget ?: return
        if (!hasScannedTextTracksOnce) {
            Log.d(PlayerRuntimeController.TAG, "AUTO_SUB defer forced: text tracks not scanned yet")
            return
        }
        if (state.isLoadingAddonSubtitles) {
            // Disable any non-forced subtitle ExoPlayer auto-selected while we wait.
            val hasNonForcedSubtitleActive = state.selectedSubtitleTrackIndex >= 0 &&
                state.subtitleTracks.getOrNull(state.selectedSubtitleTrackIndex)?.isForced != true
            if (hasNonForcedSubtitleActive) {
                Log.d(PlayerRuntimeController.TAG, "AUTO_SUB forced: disabling non-forced subtitle while addons load")
                disableSubtitles()
                _uiState.update { it.copy(selectedSubtitleTrackIndex = -1) }
            }
            Log.d(PlayerRuntimeController.TAG, "AUTO_SUB defer forced: addon subtitles still loading")
            return
        }
        val forcedAddonMatch = state.addonSubtitles.firstOrNull { subtitle ->
            addonSubtitleIsForced(subtitle) &&
                addonSubtitleMatchesLanguage(subtitle, requiredForcedTarget) &&
                selectedAudioTrack != null &&
                addonSubtitleMatchesSelectedAudioLanguage(subtitle, selectedAudioTrack)
        }
        if (forcedAddonMatch != null) {
            autoSubtitleSelected = true
            Log.d(PlayerRuntimeController.TAG, "AUTO_SUB pick forced addon lang=${forcedAddonMatch.lang} id=${forcedAddonMatch.id}")
            selectAddonSubtitle(forcedAddonMatch)
            return
        }
        autoSubtitleSelected = true
        Log.d(PlayerRuntimeController.TAG, "AUTO_SUB stop: forced subtitles requested but no forced match found")
        disableSubtitles()
        return
    }

    val selectedAddon = state.selectedAddonSubtitle
    val selectedAddonMatchesTarget = selectedAddon != null &&
        (!useForcedSubtitles || !addonSubtitleIsForced(selectedAddon)) &&
        targets.any { target -> PlayerSubtitleUtils.matchesLanguageCode(selectedAddon.lang, target) }
    if (selectedAddonMatchesTarget) {
        val matchingSelectedAddon = selectedAddon ?: return
        val selectedMatchesPrimary = PlayerSubtitleUtils.matchesLanguageCode(
            matchingSelectedAddon.lang, targets.first()
        )
        if (selectedMatchesPrimary) {
            autoSubtitleSelected = true
            maybeRunAutomaticSubtitleSync(matchingSelectedAddon) // AutoSync hook
            Log.d(PlayerRuntimeController.TAG, "AUTO_SUB stop: matching addon already selected (primary match)")
            return
        }
        Log.d(
            PlayerRuntimeController.TAG,
            "AUTO_SUB: selected addon ${matchingSelectedAddon.lang} matches secondary target, checking for primary addon"
        )
    }

    // Wait until we have at least one full text-track scan to avoid choosing addon too early.
    if (!hasScannedTextTracksOnce) {
        Log.d(PlayerRuntimeController.TAG, "AUTO_SUB defer addon fallback: text tracks not scanned yet")
        return
    }

    val playerReady = if (isUsingMpvEngine()) {
        mpvView != null
    } else {
        _exoPlayer?.playbackState == Player.STATE_READY
    }
    if (!playerReady) {
        Log.d(PlayerRuntimeController.TAG, "AUTO_SUB defer addon fallback: player not ready")
        return
    }

    val addonMatch = run {
        // Try each target in priority order so primary language is preferred over secondary.
        for (target in targets) {
            val match = state.addonSubtitles.firstOrNull { subtitle ->
                (!useForcedSubtitles || !addonSubtitleIsForced(subtitle)) &&
                    PlayerSubtitleUtils.matchesLanguageCode(subtitle.lang, target)
            }
            if (match != null) {
                Log.d(
                    PlayerRuntimeController.TAG,
                    "AUTO_SUB addon fallback: target=$target matched addon lang=${match.lang} id=${match.id} " +
                            "(addons=${state.addonSubtitles.size}, targets=$targets)"
                )
                return@run match
            }
        }
        null
    }
    if (addonMatch != null) {
        autoSubtitleSelected = true
        Log.d(PlayerRuntimeController.TAG, "AUTO_SUB pick addon lang=${addonMatch.lang} id=${addonMatch.id}")
        selectAddonSubtitle(addonMatch)
        maybeRunAutomaticSubtitleSync(addonMatch) // AutoSync hook
    } else {
        Log.d(PlayerRuntimeController.TAG, "AUTO_SUB no addon match for targets=$targets")
    }
}

internal fun PlayerRuntimeController.applySubtitlePreferences(preferred: String, secondary: String?) {
    if (isUserExplicitSubtitleSelection) return
    if (isUsingMpvEngine()) {
        mpvView?.applySubtitleLanguagePreferences(preferred, secondary)
        if (preferred == "none") {
            mpvView?.disableSubtitles()
            _uiState.update {
                it.copy(
                    selectedSubtitleTrackIndex = -1,
                    selectedAddonSubtitle = null
                )
            }
        }
        return
    }

    _exoPlayer?.let { player ->
        val builder = player.trackSelectionParameters.buildUpon()

        if (preferred == "none") {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            builder.setPreferredTextLanguage(null)
        } else {
            val userDisabledSubtitles = autoSubtitleSelected &&
                    _uiState.value.selectedSubtitleTrackIndex == -1 &&
                    _uiState.value.selectedAddonSubtitle == null
            // Suppress ExoPlayer auto-select when forced mode is active —
            // our custom logic handles track selection.
            val useForcedSubtitles = _uiState.value.subtitleStyle.useForcedSubtitles
            val shouldSuppressExoAutoSelect = useForcedSubtitles && !autoSubtitleSelected
            // Add-on sidecar and external libass subtitles render outside Media3 with TEXT disabled;
            // re-enabling it would bring an embedded subtitle back next to them.
            val addonRendersOutsideMedia3 =
                isSidecarAddonSubtitleActive() || isLibassExternalAddonSubtitleActive()
            if (!userDisabledSubtitles && !shouldSuppressExoAutoSelect && !addonRendersOutsideMedia3) {
                builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            }
            if (!shouldSuppressExoAutoSelect) {
                builder.setPreferredTextLanguage(preferred)
            }
        }

        // Update forced flag handling: when forced subtitles are disabled,
        // tell ExoPlayer to ignore SELECTION_FLAG_FORCED.
        val useForcedSubtitles = _uiState.value.subtitleStyle.useForcedSubtitles
        val currentFlags = player.trackSelectionParameters.ignoredTextSelectionFlags
        val newFlags = if (!useForcedSubtitles) {
            currentFlags or C.SELECTION_FLAG_FORCED
        } else {
            currentFlags and C.SELECTION_FLAG_FORCED.inv()
        }
        builder.setIgnoredTextSelectionFlags(newFlags)

        player.trackSelectionParameters = builder.build()
    }
}
