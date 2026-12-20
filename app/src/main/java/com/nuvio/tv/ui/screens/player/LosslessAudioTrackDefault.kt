package com.nuvio.tv.ui.screens.player

import kotlinx.coroutines.flow.update

/**
 * Chooses a lossless audio track as the default when the viewer has not chosen or
 * remembered a track. This selection policy is independent from IEC bitstream output.
 */
internal object LosslessAudioTrackDefault {
    const val TIER_TRUEHD = 4
    const val TIER_DTS_HD_MA = 3
    const val TIER_FLAC = 2
    const val TIER_PCM = 1

    private val commentaryHints = listOf(
        "commentary", "descriptive", "description", "narration", "narrator"
    )

    fun losslessTier(codec: String?, name: String?): Int? {
        val c = codec?.trim()?.lowercase().orEmpty()
        val n = name?.trim()?.lowercase().orEmpty()

        if (c == "truehd" || c == "mlp" || "truehd" in n || "true hd" in n) {
            return TIER_TRUEHD
        }

        val saysMasterAudio = "dts-hd ma" in n || "dts hd ma" in n ||
            "dtshd ma" in n || "master audio" in n ||
            Regex("\\bma\\b").containsMatchIn(n)
        // Do not treat generic DTS-HD as Master Audio: DTS-HD HRA is not lossless.
        // Prefer it only when the track label explicitly identifies MA.
        if (saysMasterAudio || c == "dts-hd-ma" || c == "dtshd-ma") {
            return TIER_DTS_HD_MA
        }

        if (c == "flac" || c == "alac" || "flac" in n || "alac" in n) {
            return TIER_FLAC
        }
        if (c == "pcm" || c == "wav" || c.startsWith("pcm_") ||
            "lpcm" in n || "linear pcm" in n
        ) {
            return TIER_PCM
        }
        return null
    }

    fun isCommentaryLike(name: String?): Boolean {
        val normalized = name?.lowercase() ?: return false
        return commentaryHints.any { it in normalized }
    }

    private fun isCommentary(track: TrackInfo): Boolean =
        isCommentaryLike(track.name) || track.role == TrackRole.COMMENTARY ||
            track.role == TrackRole.AUDIO_DESCRIPTION

    private fun languagePool(
        tracks: List<TrackInfo>,
        preferredLanguages: List<String>,
        languageMatches: (String?, String) -> Boolean
    ): List<TrackInfo> = preferredLanguages
        .asSequence()
        .map { language ->
            tracks.filter { languageMatches(it.language, language) && !isCommentary(it) }
        }
        .firstOrNull { it.isNotEmpty() }
        ?: tracks

    fun pickDefaultIndex(
        tracks: List<TrackInfo>,
        preferredLanguages: List<String>,
        languageMatches: (String?, String) -> Boolean
    ): Int? {
        if (tracks.isEmpty()) return null
        val pool = languagePool(tracks, preferredLanguages, languageMatches)
        val ranked = pool.mapNotNull { track ->
            losslessTier(track.codec, track.name)?.let { tier -> track to tier }
        }
        val tiers = ranked.groupBy({ it.second }, { it.first })
            .toSortedMap(compareByDescending { it })
        for ((_, tierTracks) in tiers) {
            val mainTracks = tierTracks.filterNot { isCommentary(it) }
            if (mainTracks.isNotEmpty()) return mostChannels(mainTracks)
        }
        return null
    }

    fun pickInsteadOfCommentary(
        tracks: List<TrackInfo>,
        selectedIndex: Int,
        preferredLanguages: List<String>,
        languageMatches: (String?, String) -> Boolean
    ): Int? {
        val selected = tracks.firstOrNull { it.index == selectedIndex } ?: return null
        if (!isCommentary(selected)) return null
        val mainTracks = tracks.filterNot { isCommentary(it) }
        if (mainTracks.isEmpty()) return null
        return mostChannels(languagePool(mainTracks, preferredLanguages, languageMatches))
    }

    private fun mostChannels(tracks: List<TrackInfo>): Int = tracks
        .sortedWith(compareByDescending<TrackInfo> { it.channelCount ?: 0 }.thenBy { it.index })
        .first()
        .index
}

/**
 * Runs after saved choices are restored. It never persists or overrides a user selection.
 */
internal fun PlayerRuntimeController.applyLosslessAudioDefaultIfUnset(
    audioTracks: List<TrackInfo>
) {
    // Once per stream: a new URL re-arms the default.
    if (losslessAudioDefaultStreamUrl != currentStreamUrl) {
        losslessAudioDefaultStreamUrl = currentStreamUrl
        losslessAudioDefaultAppliedForStream = false
    }
    if (audioTracks.isEmpty() || losslessAudioDefaultAppliedForStream) return
    losslessAudioDefaultAppliedForStream = true

    val hasSavedAudioChoice = rememberedTrackPreference?.audio != null ||
        persistedTrackPreference?.audio != null ||
        loadedTrackPreference?.audio != null ||
        pendingEngineSwitchTrackPreference?.preference?.audio != null
    if (hasSavedAudioChoice) return

    val selectedIndex = audioTracks.indexOfFirst { it.isSelected }
        .takeIf { it >= 0 } ?: _uiState.value.selectedAudioTrackIndex
    val languageMatches: (String?, String) -> Boolean = { trackLanguage, preferredLanguage ->
        PlayerSubtitleUtils.matchesLanguageCode(trackLanguage, preferredLanguage)
    }
    val losslessPick = LosslessAudioTrackDefault.pickDefaultIndex(
        tracks = audioTracks,
        preferredLanguages = mpvPreferredAudioLanguages,
        languageMatches = languageMatches
    )
    val pick = losslessPick ?: LosslessAudioTrackDefault.pickInsteadOfCommentary(
        tracks = audioTracks,
        selectedIndex = selectedIndex,
        preferredLanguages = mpvPreferredAudioLanguages,
        languageMatches = languageMatches
    )
    if (pick == null || pick == selectedIndex) return

    selectAudioTrack(pick)
    _uiState.update { it.copy(selectedAudioTrackIndex = pick) }
}
