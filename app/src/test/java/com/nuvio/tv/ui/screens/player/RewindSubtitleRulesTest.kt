package com.nuvio.tv.ui.screens.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RewindSubtitleRulesTest {
    private val tracks = listOf(
        TrackInfo(index = 0, name = "English forced", language = "eng", isForced = true),
        TrackInfo(index = 1, name = "English", language = "eng"),
        TrackInfo(index = 2, name = "Español", language = "spa"),
    )

    @Test
    fun `only a short jump back counts`() {
        assertTrue(RewindSubtitleRules.isShortRewind(fromMs = 60_000, toMs = 50_000))
        assertFalse(RewindSubtitleRules.isShortRewind(fromMs = 60_000, toMs = 59_500))
        assertFalse(RewindSubtitleRules.isShortRewind(fromMs = 600_000, toMs = 300_000))
        assertFalse(RewindSubtitleRules.isShortRewind(fromMs = 50_000, toMs = 60_000))
    }

    @Test
    fun `the first language with a full track wins and forced tracks are skipped`() {
        assertEquals(2, RewindSubtitleRules.pickTrack(tracks, listOf("none", "es", "en")))
        assertEquals(1, RewindSubtitleRules.pickTrack(tracks, listOf("fr", "en")))
        assertNull(RewindSubtitleRules.pickTrack(tracks, listOf("fr")))
        assertNull(RewindSubtitleRules.pickTrack(tracks.take(1), listOf("en")))
    }
}
