package com.nuvio.tv.ui.screens.player

import android.util.Log
import com.nuvio.tv.data.local.InternalPlayerEngine

internal fun PlayerRuntimeController.normalizeTrackMatchValue(value: String?): String? = value
    ?.lowercase()
    ?.replace(Regex("\\s+"), " ")
    ?.trim()
    ?.takeIf { it.isNotBlank() }

internal fun PlayerRuntimeController.maybeRestorePendingAudioSelectionAfterSubtitleRefresh(
    audioTracks: List<TrackInfo>
): Int? {
    val pending = pendingAudioSelectionAfterSubtitleRefresh ?: return null
    if (pending.streamUrl != currentStreamUrl) {
        logSwitchTrace(
            stage = "restore-audio-after-subtitle-refresh",
            message = "action=clear reason=stream-mismatch pendingStream=${pending.streamUrl} currentStream=$currentStreamUrl"
        )
        pendingAudioSelectionAfterSubtitleRefresh = null
        return null
    }
    if (audioTracks.isEmpty()) return null

    val targetLang = normalizeTrackMatchValue(pending.language)
    val targetName = normalizeTrackMatchValue(pending.name)

    fun languageMatches(trackLanguage: String?): Boolean {
        val trackLang = normalizeTrackMatchValue(trackLanguage)
        return !targetLang.isNullOrBlank() &&
                !trackLang.isNullOrBlank() &&
                (trackLang == targetLang ||
                        trackLang.startsWith("$targetLang-") ||
                        trackLang.startsWith("${targetLang}_"))
    }

    val exactNameIndex = if (!targetName.isNullOrBlank()) {
        audioTracks.indexOfFirst { track ->
            normalizeTrackMatchValue(track.name) == targetName
        }
    } else {
        -1
    }

    val nameContainsIndex = if (exactNameIndex < 0 && !targetName.isNullOrBlank()) {
        audioTracks.indexOfFirst { track ->
            normalizeTrackMatchValue(track.name)?.contains(targetName) == true
        }
    } else {
        -1
    }

    val languageIndex = if (exactNameIndex < 0 && nameContainsIndex < 0) {
        audioTracks.indexOfFirst { track -> languageMatches(track.language) }
    } else {
        -1
    }

    val index = when {
        exactNameIndex >= 0 -> exactNameIndex
        nameContainsIndex >= 0 -> nameContainsIndex
        else -> languageIndex
    }

    pendingAudioSelectionAfterSubtitleRefresh = null
    if (index < 0) {
        logSwitchTrace(
            stage = "restore-audio-after-subtitle-refresh",
            message = "result=no-match lang=$targetLang name=$targetName candidates=${describeTrackCandidatesForRestoreLog(audioTracks)}"
        )
        Log.d(
            PlayerRuntimeController.TAG,
            "Audio restore skipped after subtitle refresh: no match for lang=$targetLang name=$targetName"
        )
        return null
    }

    val restoredTrack = audioTracks[index]
    logSwitchTrace(
        stage = "restore-audio-after-subtitle-refresh",
        message = "result=match index=$index lang=${restoredTrack.language} name=${restoredTrack.name}"
    )
    Log.d(
        PlayerRuntimeController.TAG,
        "Restoring audio after subtitle refresh index=$index lang=${restoredTrack.language} name=${restoredTrack.name}"
    )
    selectAudioTrack(index)
    return index
}

internal fun PlayerRuntimeController.findMatchingTrackIndex(
    tracks: List<TrackInfo>,
    target: PlayerRuntimeController.RememberedTrackSelection
): Int {
    val strictIndex = findStrictMatchingTrackIndex(
        tracks = tracks,
        target = target
    )
    if (strictIndex >= 0) {
        logSwitchTrace(
            stage = "track-match-regular",
            message = "result=strict index=$strictIndex target=${describeRememberedTrackForSwitchTrace(target)}"
        )
        return strictIndex
    }

    val fallbackIndex = findLanguageFallbackTrackIndex(
        tracks = tracks,
        target = target
    )
    logSwitchTrace(
        stage = "track-match-regular",
        message = "result=language-fallback index=$fallbackIndex target=${describeRememberedTrackForSwitchTrace(target)}"
    )
    return fallbackIndex
}

internal fun PlayerRuntimeController.findMatchingTrackIndexForEngineSwitchToMpv(
    tracks: List<TrackInfo>,
    target: PlayerRuntimeController.RememberedTrackSelection,
    sourceEngine: InternalPlayerEngine
): Int {
    val strictIndex = findStrictMatchingTrackIndex(
        tracks = tracks,
        target = target
    )
    if (strictIndex >= 0) {
        logSwitchTrace(
            stage = "track-match-switch",
            message = "result=strict index=$strictIndex sourceEngine=$sourceEngine target=${describeRememberedTrackForSwitchTrace(target)}"
        )
        return strictIndex
    }

    if (sourceEngine == InternalPlayerEngine.EXOPLAYER && isUsingMpvEngine()) {
        val hintedIndex = findEngineSwitchHintTrackIndex(
            tracks = tracks,
            target = target
        )
        if (hintedIndex >= 0) {
            logSwitchTrace(
                stage = "track-match-switch",
                message = "result=hint index=$hintedIndex sourceEngine=$sourceEngine target=${describeRememberedTrackForSwitchTrace(target)}"
            )
            return hintedIndex
        }
    }

    val fallbackIndex = findLanguageFallbackTrackIndex(
        tracks = tracks,
        target = target
    )
    logSwitchTrace(
        stage = "track-match-switch",
        message = "result=language-fallback index=$fallbackIndex sourceEngine=$sourceEngine " +
                "target=${describeRememberedTrackForSwitchTrace(target)}"
    )
    return fallbackIndex
}

internal fun PlayerRuntimeController.describeTrackInfoForRestoreLog(track: TrackInfo): String {
    return "index=${track.index} lang=${track.language} name=${track.name} id=${track.trackId} " +
            "forced=${track.isForced} selected=${track.isSelected}"
}

internal fun PlayerRuntimeController.describeTrackCandidatesForRestoreLog(
    tracks: List<TrackInfo>
): String {
    return tracks.joinToString(prefix = "[", postfix = "]") { track ->
        "{${describeTrackInfoForRestoreLog(track)}}"
    }
}

internal fun PlayerRuntimeController.describeRememberedTrackForSwitchTrace(
    selection: PlayerRuntimeController.RememberedTrackSelection?
): String {
    if (selection == null) return "none"
    return "lang=${selection.language} name=${selection.name} trackId=${selection.trackId} " +
            "indexHint=${selection.indexHint} languageIndexHint=${selection.languageIndexHint} " +
            "forcedHint=${selection.isForcedHint}"
}

internal fun PlayerRuntimeController.describeRememberedSubtitleForSwitchTrace(
    selection: PlayerRuntimeController.RememberedSubtitleSelection?
): String {
    return when (selection) {
        null -> "none"
        PlayerRuntimeController.RememberedSubtitleSelection.Disabled -> "disabled"
        is PlayerRuntimeController.RememberedSubtitleSelection.Internal ->
            "internal:${describeRememberedTrackForSwitchTrace(selection.track)}"
        is PlayerRuntimeController.RememberedSubtitleSelection.Addon ->
            "addon:${selection.language}/${selection.addonName}/${selection.id}"
    }
}

private fun PlayerRuntimeController.findStrictMatchingTrackIndex(
    tracks: List<TrackInfo>,
    target: PlayerRuntimeController.RememberedTrackSelection
): Int {
    val targetTrackId = normalizeTrackMatchValue(target.trackId)
    val targetName = normalizeTrackMatchValue(target.name)
    val targetLang = normalizeTrackMatchValue(target.language)

    val exactTrackIdIndex = if (!targetTrackId.isNullOrBlank()) {
        tracks.indexOfFirst { track ->
            normalizeTrackMatchValue(track.trackId) == targetTrackId &&
                    (targetLang.isNullOrBlank() || normalizeTrackMatchValue(track.language) == targetLang) &&
                    (targetName.isNullOrBlank() || normalizeTrackMatchValue(track.name) == targetName ||
                            normalizeTrackMatchValue(track.name)?.contains(targetName) == true)
        }
    } else {
        -1
    }
    if (exactTrackIdIndex >= 0) return exactTrackIdIndex

    val exactNameIndex = if (!targetName.isNullOrBlank()) {
        tracks.indexOfFirst { track ->
            normalizeTrackMatchValue(track.name) == targetName &&
                    (targetLang.isNullOrBlank() || normalizeTrackMatchValue(track.language) == targetLang)
        }
    } else {
        -1
    }
    if (exactNameIndex >= 0) return exactNameIndex

    val nameContainsIndex = if (!targetName.isNullOrBlank()) {
        tracks.indexOfFirst { track ->
            normalizeTrackMatchValue(track.name)?.contains(targetName) == true &&
                    (targetLang.isNullOrBlank() || normalizeTrackMatchValue(track.language) == targetLang)
        }
    } else {
        -1
    }
    if (nameContainsIndex >= 0) return nameContainsIndex

    return -1
}

private fun PlayerRuntimeController.findLanguageFallbackTrackIndex(
    tracks: List<TrackInfo>,
    target: PlayerRuntimeController.RememberedTrackSelection
): Int {
    val targetLang = normalizeTrackMatchValue(target.language)
    val result = if (!targetLang.isNullOrBlank()) {
        // Detect the regional variant from the remembered selection's name/language
        val targetVariant = PlayerSubtitleUtils.detectTrackLanguageVariant(
            language = target.language,
            name = target.name,
            trackId = target.trackId
        )
        val langCandidates = tracks.indices.filter { index ->
            val trackLang = normalizeTrackMatchValue(tracks[index].language)
            !trackLang.isNullOrBlank() &&
                    (trackLang == targetLang ||
                            trackLang.startsWith("$targetLang-") ||
                            trackLang.startsWith("${targetLang}_"))
        }

        // If the remembered track was forced, only consider forced candidates.
        // This prevents restoring a non-forced subtitle when the user had a forced
        // track selected (e.g. switching episodes where the new one lacks forced subs).
        val filteredCandidates = if (target.isForcedHint == true) {
            langCandidates.filter { index -> tracks[index].isForced }
        } else {
            langCandidates
        }

        if (filteredCandidates.size <= 1) {
            filteredCandidates.firstOrNull() ?: -1
        } else {
            filteredCandidates.firstOrNull { index ->
                val trackVariant = PlayerSubtitleUtils.detectTrackLanguageVariant(
                    language = tracks[index].language,
                    name = tracks[index].name,
                    trackId = tracks[index].trackId
                )
                trackVariant == targetVariant
            } ?: filteredCandidates.first()
        }
    } else {
        -1
    }
    logSwitchTrace(
        stage = "track-match-language-fallback",
        message = "targetLang=$targetLang result=$result target=${describeRememberedTrackForSwitchTrace(target)}"
    )
    return result
}

private fun PlayerRuntimeController.findEngineSwitchHintTrackIndex(
    tracks: List<TrackInfo>,
    target: PlayerRuntimeController.RememberedTrackSelection
): Int {
    val indexHint = target.indexHint?.takeIf { it >= 0 } ?: -1
    val languageIndexHint = target.languageIndexHint?.takeIf { it >= 0 }
    val targetForced = target.isForcedHint
    val sparseMetadata = hasSparseMpvSubtitleMetadataForEngineSwitch(tracks)
    val targetVariant = PlayerSubtitleUtils.detectTrackLanguageVariant(
        language = target.language,
        name = target.name,
        trackId = target.trackId
    )

    val baseCandidates = tracks.indices.filter { index ->
        val track = tracks[index]
        target.language.isNullOrBlank() ||
                PlayerSubtitleUtils.matchesLanguageCode(track.language, target.language) ||
                PlayerSubtitleUtils.detectTrackLanguageVariant(
                    language = track.language,
                    name = track.name,
                    trackId = track.trackId
                ) == targetVariant
    }
    val sparseCandidates = if (sparseMetadata) {
        if (targetForced == null) {
            tracks.indices.toList()
        } else {
            tracks.indices.filter { index -> tracks[index].isForced == targetForced }
                .ifEmpty { tracks.indices.toList() }
        }
    } else {
        emptyList()
    }

    if (baseCandidates.isEmpty()) {
        if (indexHint in sparseCandidates) {
            logSwitchTrace(
                stage = "track-match-hint",
                message = "result=indexHint-from-sparse index=$indexHint " +
                        "indexHint=$indexHint languageIndexHint=$languageIndexHint targetForced=$targetForced"
            )
            return indexHint
        }
        if (languageIndexHint != null && languageIndexHint in sparseCandidates.indices) {
            val resolved = sparseCandidates[languageIndexHint]
            logSwitchTrace(
                stage = "track-match-hint",
                message = "result=languageIndexHint-from-sparse index=$resolved " +
                        "indexHint=$indexHint languageIndexHint=$languageIndexHint targetForced=$targetForced"
            )
            return resolved
        }
        logSwitchTrace(
            stage = "track-match-hint",
            message = "result=-1 reason=empty-base-and-no-sparse-match indexHint=$indexHint languageIndexHint=$languageIndexHint " +
                    "targetForced=$targetForced sparseMetadata=$sparseMetadata"
        )
        return -1
    }

    val preferredCandidates = if (targetForced == null) {
        baseCandidates
    } else {
        baseCandidates.filter { index -> tracks[index].isForced == targetForced }
            .ifEmpty { baseCandidates }
    }

    if (indexHint in preferredCandidates) {
        logSwitchTrace(
            stage = "track-match-hint",
            message = "result=indexHint-preferred index=$indexHint indexHint=$indexHint languageIndexHint=$languageIndexHint " +
                    "targetForced=$targetForced baseCandidates=$baseCandidates preferredCandidates=$preferredCandidates sparseMetadata=$sparseMetadata"
        )
        return indexHint
    }
    if (languageIndexHint != null && languageIndexHint in preferredCandidates.indices) {
        val resolved = preferredCandidates[languageIndexHint]
        logSwitchTrace(
            stage = "track-match-hint",
            message = "result=languageIndexHint-preferred index=$resolved indexHint=$indexHint languageIndexHint=$languageIndexHint " +
                    "targetForced=$targetForced baseCandidates=$baseCandidates preferredCandidates=$preferredCandidates sparseMetadata=$sparseMetadata"
        )
        return resolved
    }
    if (indexHint in baseCandidates) {
        logSwitchTrace(
            stage = "track-match-hint",
            message = "result=indexHint-base index=$indexHint indexHint=$indexHint languageIndexHint=$languageIndexHint " +
                    "targetForced=$targetForced baseCandidates=$baseCandidates preferredCandidates=$preferredCandidates sparseMetadata=$sparseMetadata"
        )
        return indexHint
    }
    if (indexHint in sparseCandidates) {
        logSwitchTrace(
            stage = "track-match-hint",
            message = "result=indexHint-sparse index=$indexHint indexHint=$indexHint languageIndexHint=$languageIndexHint " +
                    "targetForced=$targetForced baseCandidates=$baseCandidates preferredCandidates=$preferredCandidates sparseMetadata=$sparseMetadata"
        )
        return indexHint
    }
    if (languageIndexHint != null && languageIndexHint in sparseCandidates.indices) {
        val resolved = sparseCandidates[languageIndexHint]
        logSwitchTrace(
            stage = "track-match-hint",
            message = "result=languageIndexHint-sparse index=$resolved indexHint=$indexHint languageIndexHint=$languageIndexHint " +
                    "targetForced=$targetForced baseCandidates=$baseCandidates preferredCandidates=$preferredCandidates sparseMetadata=$sparseMetadata"
        )
        return resolved
    }

    logSwitchTrace(
        stage = "track-match-hint",
        message = "result=-1 reason=no-hint-match indexHint=$indexHint languageIndexHint=$languageIndexHint " +
                "targetForced=$targetForced baseCandidates=$baseCandidates preferredCandidates=$preferredCandidates " +
                "sparseCandidates=$sparseCandidates sparseMetadata=$sparseMetadata"
    )
    return -1
}

internal fun PlayerRuntimeController.hasSparseMpvSubtitleMetadataForEngineSwitch(
    tracks: List<TrackInfo>
): Boolean {
    if (tracks.isEmpty()) return false
    val sparseCount = tracks.count { track ->
        val normalizedName = normalizeTrackMatchValue(track.name)
        track.language.isNullOrBlank() &&
                (
                        normalizedName.isNullOrBlank() ||
                                normalizedName == "subtitle" ||
                                normalizedName.startsWith("subtitle ")
                        )
    }
    return sparseCount > 0 && sparseCount * 2 >= tracks.size
}
