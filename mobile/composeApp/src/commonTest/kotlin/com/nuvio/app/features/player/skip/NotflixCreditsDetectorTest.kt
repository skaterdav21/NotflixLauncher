package com.nuvio.app.features.player.skip

import com.nuvio.app.features.player.ChapterSkipIntervals
import com.nuvio.app.features.player.PlayerChapter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class NotflixCreditsDetectorTest {

    @Test
    fun generic_trailing_chapter_detects_credits_in_mobile() {
        val durationMs = 45L * 60_000L
        val chapters = listOf(
            PlayerChapter(0L, "Chapter 1"),
            PlayerChapter(12L * 60_000L, "Chapter 2"),
            PlayerChapter(28L * 60_000L, "Chapter 3"),
            PlayerChapter(43L * 60_000L, "Chapter 4"),
        )
        val intervals = ChapterSkipIntervals.fromChapters(chapters, durationMs)
        val outro = intervals.firstOrNull { it.type == "outro" }
        assertNotNull(outro)
        assertEquals("chapters-trailing", outro.provider)
        assertEquals(43.0 * 60.0, outro.startTime, 0.1)
    }

    @Test
    fun subtitle_tail_detects_credits_and_filters_sdh_and_fansub() {
        val srt = """
            1
            00:42:55,000 --> 00:43:00,000
            We'll see what happens next.

            2
            00:43:15,000 --> 00:43:50,000
            ♪ [theme music] ♪

            3
            00:44:45,000 --> 00:44:50,000
            Subtítulos por Argenteam
        """.trimIndent()

        val durationMs = 45L * 60_000L
        val lastEnd = NotflixCreditsDetector.extractLastDialogueEndMs(srt)
        assertEquals(43L * 60_000L, lastEnd)

        val result = NotflixCreditsDetector.withSubtitleCredits(emptyList(), lastEnd, durationMs)
        val outro = result.single()
        assertEquals("subtitles-tail", outro.provider)
        assertEquals(43.0 * 60.0 + 3.0, outro.startTime, 0.1)
    }

    @Test
    fun adaptive_fallback_scales_with_duration() {
        assertEquals(30_000L, NotflixCreditsDetector.adaptiveFallbackRemainingMs(24L * 60_000L))
        assertEquals(55_000L, NotflixCreditsDetector.adaptiveFallbackRemainingMs(44L * 60_000L))
        assertEquals(85_000L, NotflixCreditsDetector.adaptiveFallbackRemainingMs(60L * 60_000L))
        assertFalse(NotflixCreditsDetector.isRealSpokenDialogue("Subtitles by OpenSubtitles"))
        assertTrue(NotflixCreditsDetector.isRealSpokenDialogue("Let's go."))
    }
}
