package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.data.repository.SkipInterval
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotflixCreditsDetectorTest {

    @Test
    fun generic_trailing_chapter_detects_credits_when_four_or_more_chapters() {
        val durationMs = 45L * 60_000L // 45 min
        val chapters = listOf(
            PlayerChapter(0L, "Chapter 1"),
            PlayerChapter(10L * 60_000L, "Chapter 2"),
            PlayerChapter(25L * 60_000L, "Chapter 3"),
            PlayerChapter(43L * 60_000L, "Chapter 4"), // last 2 min (<= 15%, in 35s..5m)
        )
        val result = PlayerChapters.withChapterCredits(emptyList(), chapters, durationMs)
        val outro = result.firstOrNull { it.type == "outro" }
        assertNotNull(outro)
        assertEquals("chapters-trailing", outro?.provider)
        assertEquals(43.0 * 60.0, outro!!.startTime, 0.1)
    }

    @Test
    fun generic_trailing_chapter_is_ignored_when_too_long_or_too_short() {
        val durationMs = 45L * 60_000L
        val tooLong = listOf(
            PlayerChapter(0L, "Chapter 1"),
            PlayerChapter(10L * 60_000L, "Chapter 2"),
            PlayerChapter(20L * 60_000L, "Chapter 3"),
            PlayerChapter(35L * 60_000L, "Chapter 4"), // 10 min > 5 min
        )
        assertTrue(PlayerChapters.withChapterCredits(emptyList(), tooLong, durationMs).isEmpty())

        val tooShort = listOf(
            PlayerChapter(0L, "Chapter 1"),
            PlayerChapter(10L * 60_000L, "Chapter 2"),
            PlayerChapter(20L * 60_000L, "Chapter 3"),
            PlayerChapter(44L * 60_000L + 45_000L, "Chapter 4"), // 15 s < 35 s
        )
        assertTrue(PlayerChapters.withChapterCredits(emptyList(), tooShort, durationMs).isEmpty())
    }

    @Test
    fun srt_subtitle_tail_ignores_music_sdh_and_fansub_credits() {
        val srt = """
            1
            00:42:55,000 --> 00:43:00,000
            <i>We'll find out tomorrow.</i>

            2
            00:43:10,000 --> 00:43:40,000
            ♪ [theme music playing] ♪

            3
            00:44:50,000 --> 00:44:55,000
            Subtítulos por OpenSubtitles.org - www.opensubtitles.org
        """.trimIndent()

        val durationMs = 45L * 60_000L
        val lastDialogue = NotflixCreditsDetector.extractLastDialogueEndMs(srt)
        assertEquals(43L * 60_000L, lastDialogue)

        val result = NotflixCreditsDetector.withSubtitleCredits(emptyList(), lastDialogue, durationMs)
        val outro = result.firstOrNull { it.type == "outro" }
        assertNotNull(outro)
        assertEquals("subtitles-tail", outro?.provider)
        assertEquals(43.0 * 60.0 + 3.0, outro!!.startTime, 0.1)
    }

    @Test
    fun ass_subtitle_tail_strips_override_tags_and_detects_end_of_dialogue() {
        val ass = """
            [Events]
            Dialogue: 0,0:21:55.00,0:22:00.00,Default,,0,0,0,,{\an8}See you next week!
            Dialogue: 0,0:22:10.00,0:23:20.00,Default,,0,0,0,,♪ Ending theme ♪
            Dialogue: 0,0:23:25.00,0:23:29.00,Default,,0,0,0,,Synced and corrections by Addic7ed
        """.trimIndent()

        val durationMs = 23L * 60_000L + 30_000L // 23:30
        val lastDialogue = NotflixCreditsDetector.extractLastDialogueEndMs(ass)
        assertEquals(22L * 60_000L, lastDialogue)

        val result = NotflixCreditsDetector.withSubtitleCredits(emptyList(), lastDialogue, durationMs)
        assertEquals("subtitles-tail", result.single().provider)
        assertEquals(22.0 * 60.0 + 3.0, result.single().startTime, 0.1)
    }

    @Test
    fun subtitle_credits_never_override_existing_introdb_or_chapter_outro() {
        val existing = listOf(SkipInterval(startTime = 2500.0, endTime = 2700.0, type = "outro", provider = "introdb"))
        val result = NotflixCreditsDetector.withSubtitleCredits(existing, 2580_000L, 2700_000L)
        assertEquals(1, result.size)
        assertEquals("introdb", result.single().provider)
    }

    @Test
    fun adaptive_fallback_scales_with_episode_length() {
        assertEquals(30_000L, NotflixCreditsDetector.adaptiveFallbackRemainingMs(22L * 60_000L))
        assertEquals(55_000L, NotflixCreditsDetector.adaptiveFallbackRemainingMs(45L * 60_000L))
        assertEquals(85_000L, NotflixCreditsDetector.adaptiveFallbackRemainingMs(62L * 60_000L))
        assertFalse(NotflixCreditsDetector.isRealSpokenDialogue("[applause]"))
        assertTrue(NotflixCreditsDetector.isRealSpokenDialogue("Run!"))
        assertNull(NotflixCreditsDetector.extractLastDialogueEndMs(""))
    }
}
