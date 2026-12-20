package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RewindSubtitleRulesTest {
    private val tracks = listOf(
        SubtitleTrack(index = 0, id = "0", label = "English forced", language = "eng", isForced = true),
        SubtitleTrack(index = 1, id = "1", label = "English", language = "eng"),
        SubtitleTrack(index = 2, id = "2", label = "Español", language = "spa"),
    )

    @Test
    fun only_a_short_jump_back_counts() {
        assertTrue(RewindSubtitleRules.isShortRewind(fromMs = 60_000, toMs = 50_000))
        assertFalse(RewindSubtitleRules.isShortRewind(fromMs = 60_000, toMs = 59_500))
        assertFalse(RewindSubtitleRules.isShortRewind(fromMs = 600_000, toMs = 300_000))
        assertFalse(RewindSubtitleRules.isShortRewind(fromMs = 50_000, toMs = 60_000))
    }

    @Test
    fun the_first_language_with_a_full_track_wins_and_forced_tracks_are_skipped() {
        assertEquals(2, RewindSubtitleRules.pickTrack(tracks, listOf(SubtitleLanguageOption.NONE, "es", "en")))
        assertEquals(1, RewindSubtitleRules.pickTrack(tracks, listOf("fr", "en")))
        assertNull(RewindSubtitleRules.pickTrack(tracks, listOf("fr")))
        assertNull(RewindSubtitleRules.pickTrack(tracks.take(1), listOf("en")))
    }
}
