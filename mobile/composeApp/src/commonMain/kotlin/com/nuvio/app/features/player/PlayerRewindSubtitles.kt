package com.nuvio.app.features.player

import androidx.compose.ui.text.intl.Locale
import com.notflix.mobile.player.NotflixPlaybackGesturePrefs
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Subtitles on rewind (same rule as the TV): with subtitles off, a short jump back turns on a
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
    fun pickTrack(tracks: List<SubtitleTrack>, languages: List<String>): Int? {
        for (language in languages) {
            if (language.isBlank() || language.equals(SubtitleLanguageOption.NONE, ignoreCase = true)) continue
            tracks.firstOrNull { !it.isForced && SubtitleLanguageMatching.matchesLanguageCode(it.language, language) }
                ?.let { return it.index }
        }
        return null
    }
}

/** Called on a user seek; turns subtitles on for a short rewind when the setting asks for it. */
internal fun PlayerScreenRuntime.maybeShowSubtitlesOnRewind(fromMs: Long, toMs: Long) {
    NotflixPlaybackGesturePrefs.ensureLoaded()
    if (!NotflixPlaybackGesturePrefs.subtitlesOnRewind.value || !RewindSubtitleRules.isShortRewind(fromMs, toMs)) return
    val until = fromMs + RewindSubtitleRules.TAIL_MS
    if (rewindSubtitleTrackIndex != null) {
        rewindSubtitleUntilMs = maxOf(rewindSubtitleUntilMs, until)
        return
    }
    if (selectedSubtitleIndex >= 0 || selectedAddonSubtitleId != null || useCustomSubtitles) return
    if (serverSubtitleTracks.isNotEmpty()) return
    val audioLanguage = audioTracks.firstOrNull { it.isSelected }?.language
    val index = RewindSubtitleRules.pickTrack(
        subtitleTracks,
        listOfNotNull(
            playerSettingsUiState.preferredSubtitleLanguage,
            playerSettingsUiState.secondaryPreferredSubtitleLanguage,
            audioLanguage,
            Locale.current.language,
        ),
    ) ?: return
    val controller = playerController ?: return
    controller.selectSubtitleTrack(index)
    selectedSubtitleIndex = index
    rewindSubtitleTrackIndex = index
    rewindSubtitleUntilMs = until
    rewindSubtitleJob?.cancel()
    rewindSubtitleJob = scope.launch {
        while (isActive) {
            delay(500)
            if (playbackSnapshot.positionMs >= rewindSubtitleUntilMs) break
        }
        // Only undo our own choice: a track the user picked meanwhile stays.
        val ours = rewindSubtitleTrackIndex
        if (ours != null && selectedSubtitleIndex == ours && selectedAddonSubtitleId == null && !useCustomSubtitles) {
            playerController?.selectSubtitleTrack(-1)
            selectedSubtitleIndex = -1
        }
        rewindSubtitleTrackIndex = null
    }
}

/** A subtitle choice by the user ends the temporary subtitles without undoing anything. */
internal fun PlayerScreenRuntime.forgetRewindSubtitles() {
    rewindSubtitleJob?.cancel()
    rewindSubtitleJob = null
    rewindSubtitleTrackIndex = null
}
