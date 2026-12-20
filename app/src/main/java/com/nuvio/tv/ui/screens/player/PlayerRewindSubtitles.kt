package com.nuvio.tv.ui.screens.player

import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Subtitles on rewind (Reddit request, 11-12): with subtitles off, a short jump back turns on a
 * subtitle in the viewer's language until playback is past the point the jump started from.
 */
internal object RewindSubtitleRules {
    /** Longer jumps are going back to a scene, not to a line that was missed. */
    const val MAX_REWIND_MS = 60_000L
    const val MIN_REWIND_MS = 2_000L
    /** Kept on a little past the starting point so the missed line ends on screen. */
    const val TAIL_MS = 3_000L

    fun isShortRewind(fromMs: Long, toMs: Long): Boolean = (fromMs - toMs) in MIN_REWIND_MS..MAX_REWIND_MS

    /** The first full (not forced) track in the first language that has one. */
    fun pickTrack(tracks: List<TrackInfo>, languages: List<String>): Int? {
        for (language in languages) {
            if (language.isBlank() || PlayerSubtitleUtils.normalizeLanguageCode(language) == "none") continue
            tracks.firstOrNull { !it.isForced && PlayerSubtitleUtils.matchesLanguageCode(it.language, language) }
                ?.let { return it.index }
        }
        return null
    }
}

/** Called before a user seek; turns subtitles on for a short rewind when the setting asks for it. */
internal fun PlayerRuntimeController.maybeShowSubtitlesOnRewind(fromMs: Long, toMs: Long) {
    val state = _uiState.value
    if (!state.subtitleStyle.subtitlesOnRewind || !RewindSubtitleRules.isShortRewind(fromMs, toMs)) return
    val until = fromMs + RewindSubtitleRules.TAIL_MS
    if (rewindSubtitleTrackIndex != null) {
        rewindSubtitleUntilMs = maxOf(rewindSubtitleUntilMs, until)
        return
    }
    if (state.selectedSubtitleTrackIndex >= 0 || state.selectedAddonSubtitle != null) return
    if (state.serverSubtitleTracks.isNotEmpty() || hasBurnedInServerSubtitle) return
    val style = state.subtitleStyle
    val audioLanguage = state.audioTracks.getOrNull(state.selectedAudioTrackIndex)?.language
    val index = RewindSubtitleRules.pickTrack(
        state.subtitleTracks,
        listOfNotNull(style.preferredLanguage, style.secondaryPreferredLanguage, audioLanguage, Locale.getDefault().language)
    ) ?: return
    selectSubtitleTrack(index)
    rewindSubtitleTrackIndex = index
    rewindSubtitleUntilMs = until
    rewindSubtitleJob?.cancel()
    rewindSubtitleJob = scope.launch {
        while (isActive) {
            delay(500)
            val position = currentPlaybackPositionMs() ?: continue
            if (position >= rewindSubtitleUntilMs) break
        }
        // Only undo our own choice: a track the user picked meanwhile stays.
        if (rewindSubtitleTrackIndex != null && _uiState.value.selectedSubtitleTrackIndex == rewindSubtitleTrackIndex &&
            _uiState.value.selectedAddonSubtitle == null
        ) {
            disableSubtitles()
        }
        rewindSubtitleTrackIndex = null
    }
}

/** A subtitle choice by the user (or a new stream) ends the temporary subtitles without undoing anything. */
internal fun PlayerRuntimeController.forgetRewindSubtitles() {
    rewindSubtitleJob?.cancel()
    rewindSubtitleJob = null
    rewindSubtitleTrackIndex = null
}
