package com.nuvio.tv.ui.screens.player

import android.util.Log
import com.nuvio.tv.data.local.AVAILABLE_SUBTITLE_LANGUAGES
import com.nuvio.tv.domain.model.Subtitle
import java.util.Locale
import com.nuvio.tv.ui.util.languageCodeToName

internal fun PlayerRuntimeController.subtitleLanguageTargets(): List<String> {
    val preferred = _uiState.value.subtitleStyle.preferredLanguage.lowercase()
    if (preferred == "none") return emptyList()
    val secondary = _uiState.value.subtitleStyle.secondaryPreferredLanguage?.lowercase()
    return listOfNotNull(preferred, secondary)
}

internal fun PlayerRuntimeController.findBestInternalSubtitleTrackIndex(
    subtitleTracks: List<TrackInfo>,
    targets: List<String>,
    forcedOnly: Boolean = false,
    normalOnly: Boolean = false,
    selectedAudioTrack: TrackInfo? = null
): Int {
    for ((targetPosition, target) in targets.withIndex()) {
        if (forcedOnly) {
            val forcedIndex = findBestForcedSubtitleTrackIndex(
                subtitleTracks = subtitleTracks,
                target = target,
                selectedAudioTrack = selectedAudioTrack
            )
            if (forcedIndex >= 0) return forcedIndex
            if (targetPosition == 0) return -1
            continue
        }
        val normalizedTarget = PlayerSubtitleUtils.normalizeLanguageCode(target)
        val candidateIndexes = subtitleTracks.indices.filter { index ->
            val track = subtitleTracks[index]
            (!normalOnly || !track.isForced) && subtitleTrackMatchesLanguage(track, target)
        }
        if (candidateIndexes.isEmpty()) {
            if (normalizedTarget == "pt-br") {
                val brazilianFromGenericPt = findBrazilianPortugueseInGenericPtTracks(subtitleTracks, normalOnly)
                if (brazilianFromGenericPt >= 0) {
                    Log.d(
                        PlayerRuntimeController.TAG,
                        "AUTO_SUB pick internal pt-br via generic-pt tags index=$brazilianFromGenericPt"
                    )
                    return brazilianFromGenericPt
                }
                if (targetPosition == 0) {
                    return -1
                }
            }
            if (normalizedTarget == "es-419") {
                val latinoFromGenericEs = findLatinoSpanishInGenericEsTracks(subtitleTracks, normalOnly)
                if (latinoFromGenericEs >= 0) {
                    Log.d(
                        PlayerRuntimeController.TAG,
                        "AUTO_SUB pick internal es-419 via generic-es tags index=$latinoFromGenericEs"
                    )
                    return latinoFromGenericEs
                }
                if (targetPosition == 0) {
                    return -1
                }
            }
            continue
        }
        val preferredCandidateIndexes = candidateIndexes.filter { index -> !subtitleTracks[index].isForced }
            .takeIf { it.isNotEmpty() }
            ?: if (normalOnly) {
                // Forced tracks are the only candidates but we explicitly want non-forced.
                // Continue to the next target or let addon fallback handle it.
                continue
            } else {
                candidateIndexes
            }
        if (preferredCandidateIndexes.size == 1) {
            // For regional targets, verify the single candidate is actually the right variant.
            // A track with language="por" matches both "pt" and "pt-br" by language code,
            // but may be the wrong accent based on its name tags.
            if (normalizedTarget == "pt" || normalizedTarget == "es") {
                val track = subtitleTracks[preferredCandidateIndexes.first()]
                val variant = PlayerSubtitleUtils.detectTrackLanguageVariant(
                    language = track.language,
                    name = track.name,
                    trackId = track.trackId
                )
                if (variant != normalizedTarget && variant != track.language?.lowercase()) {
                    // Single candidate is a different variant (e.g. PT-BR when we want PT).
                    // Skip it so the search can continue to secondary target or addon fallback.
                    continue
                }
            }
            return preferredCandidateIndexes.first()
        }

        if (normalizedTarget == "pt" || normalizedTarget == "pt-br") {
            val tieBroken = breakPortugueseSubtitleTie(
                subtitleTracks = subtitleTracks,
                candidateIndexes = preferredCandidateIndexes,
                normalizedTarget = normalizedTarget
            )
            if (tieBroken >= 0) return tieBroken
        }
        if (normalizedTarget == "es" || normalizedTarget == "es-419") {
            val tieBroken = breakSpanishSubtitleTie(
                subtitleTracks = subtitleTracks,
                candidateIndexes = preferredCandidateIndexes,
                normalizedTarget = normalizedTarget
            )
            if (tieBroken >= 0) return tieBroken
        }
        return preferredCandidateIndexes.first()
    }
    return -1
}

private fun findBestForcedSubtitleTrackIndex(
    subtitleTracks: List<TrackInfo>,
    target: String,
    selectedAudioTrack: TrackInfo?
): Int {
    // isForced is set from both the ExoPlayer SELECTION_FLAG_FORCED and name/label/id containing "forced"
    val directMatch = subtitleTracks.indexOfFirst { track ->
        track.isForced &&
            subtitleTrackMatchesLanguage(track, target) &&
            selectedAudioTrack != null &&
            subtitleTrackMatchesSelectedAudioLanguage(track, selectedAudioTrack)
    }
    if (directMatch >= 0) return directMatch

    // For regional variants (pt-br, es-419) the track may have a generic language code
    // (e.g. "pt") but carry regional tags in its name/trackId. Use detectTrackLanguageVariant
    // to resolve the actual variant and match against the target.
    val normalizedTarget = PlayerSubtitleUtils.normalizeLanguageCode(target)
    if (normalizedTarget == "pt-br" || normalizedTarget == "es-419") {
        return subtitleTracks.indexOfFirst { track ->
            track.isForced &&
                selectedAudioTrack != null &&
                subtitleTrackMatchesSelectedAudioLanguage(track, selectedAudioTrack) &&
                PlayerSubtitleUtils.detectTrackLanguageVariant(
                    language = track.language,
                    name = track.name,
                    trackId = track.trackId
                ) == normalizedTarget
        }
    }
    return -1
}

private fun subtitleTrackMatchesLanguage(track: TrackInfo, target: String): Boolean {
    return trackMatchesLanguage(
        name = track.name,
        language = track.language,
        trackId = track.trackId,
        target = target
    )
}

private fun audioTrackMatchesLanguage(track: TrackInfo, target: String): Boolean {
    return trackMatchesLanguage(
        name = track.name,
        language = track.language,
        trackId = track.trackId,
        target = target
    )
}

private fun trackMatchesLanguage(
    name: String?,
    language: String?,
    trackId: String?,
    target: String
): Boolean {
    if (PlayerSubtitleUtils.matchesLanguageCode(language, target)) return true
    val normalizedTarget = PlayerSubtitleUtils.normalizeLanguageCode(target)
    val targetName = languageCodeToName(target).lowercase(Locale.ROOT)
    val haystack = listOfNotNull(name, language, trackId)
        .joinToString(" ")
        .lowercase(Locale.ROOT)
    return languageCodeAppearsInHaystack(haystack, normalizedTarget) ||
        (targetName.isNotBlank() && haystack.contains(targetName))
}

internal fun PlayerRuntimeController.selectedAudioMatchesResolvedPreferredAudio(track: TrackInfo): Boolean {
    return mpvPreferredAudioLanguages.any { target -> audioTrackMatchesLanguage(track, target) }
}

private fun languageCodeAppearsInHaystack(haystack: String, normalizedTarget: String): Boolean {
    if (normalizedTarget.isBlank()) return false
    var searchFrom = 0
    while (searchFrom <= haystack.length - normalizedTarget.length) {
        val matchIndex = haystack.indexOf(normalizedTarget, startIndex = searchFrom)
        if (matchIndex < 0) return false

        val before = matchIndex - 1
        val after = matchIndex + normalizedTarget.length
        val startsAtBoundary = before < 0 || !haystack[before].isLetterOrDigit()
        val endsAtBoundary = after >= haystack.length || !haystack[after].isLetterOrDigit()
        if (startsAtBoundary && endsAtBoundary) return true

        searchFrom = matchIndex + 1
    }
    return false
}

private fun subtitleTrackMatchesSelectedAudioLanguage(
    subtitleTrack: TrackInfo,
    selectedAudioTrack: TrackInfo
): Boolean {
    selectedAudioLanguageTarget(selectedAudioTrack)?.let { audioLanguage ->
        if (subtitleTrackMatchesLanguage(subtitleTrack, audioLanguage)) return true
    }

    val subtitleLanguageName = subtitleTrack.language
        ?.takeIf { it.isNotBlank() && !it.equals("und", ignoreCase = true) }
        ?.let { languageCodeToName(it).lowercase(Locale.ROOT) }
    val audioHaystack = listOfNotNull(
        selectedAudioTrack.name,
        selectedAudioTrack.language,
        selectedAudioTrack.trackId
    ).joinToString(" ").lowercase(Locale.ROOT)
    return !subtitleLanguageName.isNullOrBlank() && audioHaystack.contains(subtitleLanguageName)
}

internal fun selectedAudioTrackForSubtitleMatching(state: PlayerUiState): TrackInfo? {
    return state.audioTracks.getOrNull(state.selectedAudioTrackIndex)
        ?: state.audioTracks.firstOrNull { it.isSelected }
}

internal fun selectedAudioLanguageTarget(track: TrackInfo): String? {
    track.language
        ?.takeIf { it.isNotBlank() && !it.equals("und", ignoreCase = true) }
        ?.let { return it }

    val haystack = listOfNotNull(track.name, track.trackId)
        .joinToString(" ")
        .lowercase(Locale.ROOT)
    return AVAILABLE_SUBTITLE_LANGUAGES.firstOrNull { language ->
        val code = language.code.lowercase(Locale.ROOT)
        val name = languageCodeToName(language.code).lowercase(Locale.ROOT)
        languageCodeAppearsInHaystack(haystack, code) || (name.isNotBlank() && haystack.contains(name))
    }?.code
}

internal fun addonSubtitleIsForced(subtitle: Subtitle): Boolean {
    return listOf(subtitle.id, subtitle.url, subtitle.addonName).any {
        it.contains("forced", ignoreCase = true)
    }
}

internal fun addonSubtitleMatchesLanguage(subtitle: Subtitle, target: String): Boolean {
    if (PlayerSubtitleUtils.matchesLanguageCode(subtitle.lang, target)) return true
    val normalizedTarget = PlayerSubtitleUtils.normalizeLanguageCode(target)
    val targetName = languageCodeToName(target).lowercase(Locale.ROOT)
    val haystack = listOf(subtitle.lang, subtitle.id, subtitle.url, subtitle.addonName)
        .joinToString(" ")
        .lowercase(Locale.ROOT)
    return languageCodeAppearsInHaystack(haystack, normalizedTarget) ||
        (targetName.isNotBlank() && haystack.contains(targetName))
}

internal fun addonSubtitleMatchesSelectedAudioLanguage(
    subtitle: Subtitle,
    selectedAudioTrack: TrackInfo
): Boolean {
    selectedAudioLanguageTarget(selectedAudioTrack)?.let { audioLanguage ->
        if (addonSubtitleMatchesLanguage(subtitle, audioLanguage)) return true
    }

    val subtitleLanguageName = subtitle.lang
        .takeIf { it.isNotBlank() && !it.equals("und", ignoreCase = true) }
        ?.let { languageCodeToName(it).lowercase(Locale.ROOT) }
    val audioHaystack = listOfNotNull(
        selectedAudioTrack.name,
        selectedAudioTrack.language,
        selectedAudioTrack.trackId
    ).joinToString(" ").lowercase(Locale.ROOT)
    return !subtitleLanguageName.isNullOrBlank() && audioHaystack.contains(subtitleLanguageName)
}

internal fun PlayerRuntimeController.findBrazilianPortugueseInGenericPtTracks(
    subtitleTracks: List<TrackInfo>,
    normalOnly: Boolean = false
): Int {
    val genericPtIndexes = subtitleTracks.indices.filter { index ->
        if (normalOnly && subtitleTracks[index].isForced) return@filter false
        val trackLanguage = subtitleTracks[index].language ?: return@filter false
        PlayerSubtitleUtils.normalizeLanguageCode(trackLanguage) == "pt"
    }
    if (genericPtIndexes.isEmpty()) return -1

    val brazilianNonForced = genericPtIndexes.filter { index ->
        !subtitleTracks[index].isForced &&
                subtitleHasAnyTag(subtitleTracks[index], PlayerSubtitleUtils.BRAZILIAN_TAGS) &&
                !subtitleHasAnyTag(subtitleTracks[index], PlayerSubtitleUtils.EUROPEAN_PT_TAGS)
    }
    if (brazilianNonForced.isNotEmpty()) return brazilianNonForced.first()

    return genericPtIndexes.firstOrNull { index ->
        subtitleHasAnyTag(subtitleTracks[index], PlayerSubtitleUtils.BRAZILIAN_TAGS) &&
                !subtitleHasAnyTag(subtitleTracks[index], PlayerSubtitleUtils.EUROPEAN_PT_TAGS)
    } ?: genericPtIndexes.firstOrNull { index ->
        subtitleHasAnyTag(subtitleTracks[index], PlayerSubtitleUtils.BRAZILIAN_TAGS)
    } ?: -1
}

internal fun PlayerRuntimeController.breakPortugueseSubtitleTie(
    subtitleTracks: List<TrackInfo>,
    candidateIndexes: List<Int>,
    normalizedTarget: String
): Int {
    fun hasBrazilianTags(index: Int): Boolean {
        return subtitleHasAnyTag(subtitleTracks[index], PlayerSubtitleUtils.BRAZILIAN_TAGS)
    }

    fun hasEuropeanTags(index: Int): Boolean {
        return subtitleHasAnyTag(subtitleTracks[index], PlayerSubtitleUtils.EUROPEAN_PT_TAGS)
    }

    return if (normalizedTarget == "pt-br") {
        candidateIndexes.firstOrNull { hasBrazilianTags(it) && !hasEuropeanTags(it) }
            ?: candidateIndexes.firstOrNull { hasBrazilianTags(it) }
            ?: candidateIndexes.first()
    } else {
        candidateIndexes.firstOrNull { hasEuropeanTags(it) && !hasBrazilianTags(it) }
            ?: candidateIndexes.firstOrNull { hasEuropeanTags(it) }
            ?: candidateIndexes.firstOrNull { !hasBrazilianTags(it) }
            ?: candidateIndexes.first()
    }
}

internal fun PlayerRuntimeController.findLatinoSpanishInGenericEsTracks(
    subtitleTracks: List<TrackInfo>,
    normalOnly: Boolean = false
): Int {
    val genericEsIndexes = subtitleTracks.indices.filter { index ->
        if (normalOnly && subtitleTracks[index].isForced) return@filter false
        val trackLanguage = subtitleTracks[index].language ?: return@filter false
        PlayerSubtitleUtils.normalizeLanguageCode(trackLanguage) == "es"
    }
    if (genericEsIndexes.isEmpty()) return -1

    val latinoNonForced = genericEsIndexes.filter { index ->
        !subtitleTracks[index].isForced &&
                subtitleHasAnyTag(subtitleTracks[index], PlayerSubtitleUtils.LATINO_TAGS) &&
                !subtitleHasAnyTag(subtitleTracks[index], PlayerSubtitleUtils.CASTILIAN_TAGS)
    }
    if (latinoNonForced.isNotEmpty()) return latinoNonForced.first()

    return genericEsIndexes.firstOrNull { index ->
        subtitleHasAnyTag(subtitleTracks[index], PlayerSubtitleUtils.LATINO_TAGS) &&
                !subtitleHasAnyTag(subtitleTracks[index], PlayerSubtitleUtils.CASTILIAN_TAGS)
    } ?: genericEsIndexes.firstOrNull { index ->
        subtitleHasAnyTag(subtitleTracks[index], PlayerSubtitleUtils.LATINO_TAGS)
    } ?: -1
}

internal fun PlayerRuntimeController.breakSpanishSubtitleTie(
    subtitleTracks: List<TrackInfo>,
    candidateIndexes: List<Int>,
    normalizedTarget: String
): Int {
    fun hasLatinoTags(index: Int): Boolean {
        return subtitleHasAnyTag(subtitleTracks[index], PlayerSubtitleUtils.LATINO_TAGS)
    }

    fun hasCastilianTags(index: Int): Boolean {
        return subtitleHasAnyTag(subtitleTracks[index], PlayerSubtitleUtils.CASTILIAN_TAGS)
    }

    return if (normalizedTarget == "es-419") {
        candidateIndexes.firstOrNull { hasLatinoTags(it) && !hasCastilianTags(it) }
            ?: candidateIndexes.firstOrNull { hasLatinoTags(it) }
            ?: candidateIndexes.first()
    } else {
        candidateIndexes.firstOrNull { hasCastilianTags(it) && !hasLatinoTags(it) }
            ?: candidateIndexes.firstOrNull { hasCastilianTags(it) }
            ?: candidateIndexes.firstOrNull { !hasLatinoTags(it) }
            ?: candidateIndexes.first()
    }
}

internal fun PlayerRuntimeController.subtitleHasAnyTag(track: TrackInfo, tags: List<String>): Boolean {
    val haystack = listOfNotNull(track.name, track.language, track.trackId)
        .joinToString(" ")
        .lowercase(Locale.ROOT)
    return tags.any { tag -> haystack.contains(tag) }
}

/**
 * Checks whether the selected audio track matches the subtitle target language for the purpose
 * of activating forced-only subtitle mode. This is more lenient than [audioTrackMatchesLanguage]
 * for regional variants: if the target is "pt-br" and the audio language is generic "pt",
 * we consider it a match because the audio is likely Brazilian Portuguese even without explicit
 * regional tags. Same logic applies to "es-419" matching generic "es" audio.
 */
internal fun audioMatchesSubtitleTargetForForced(audioTrack: TrackInfo, target: String): Boolean {
    if (audioTrackMatchesLanguage(audioTrack, target)) return true

    val normalizedTarget = PlayerSubtitleUtils.normalizeLanguageCode(target)
    val baseTarget = normalizedTarget.substringBefore('-')
    if (baseTarget == normalizedTarget) return false // not a regional variant

    // Check if the audio track's base language matches the target's base language.
    // e.g. audio="pt" matches target="pt-br", audio="es" matches target="es-419"
    val audioVariant = PlayerSubtitleUtils.detectTrackLanguageVariant(
        language = audioTrack.language,
        name = audioTrack.name,
        trackId = audioTrack.trackId
    )
    // If audio is generic base (e.g. "pt") or the same regional variant (e.g. "pt-br"), match.
    return audioVariant == baseTarget || audioVariant == normalizedTarget
}
