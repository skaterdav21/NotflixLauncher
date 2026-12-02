package com.notflix.mobile.hidden

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NotflixHiddenTitlesTest {

    private val hiddenFilm = HiddenTitlesData().hide("movie:tt1", "Film", "poster", nowMs = 1_000)

    @Test
    fun the_key_is_type_and_id_in_lower_case_and_trimmed() {
        assertEquals("movie:tt1234567", hiddenTitleKey(" Movie ", " tt1234567 "))
        assertEquals("series:tt9", hiddenTitleKey("series", "tt9"))
    }

    @Test
    fun hiding_records_the_title_and_the_time_of_the_change() {
        assertEquals(setOf("movie:tt1"), hiddenFilm.keys)
        assertEquals(HiddenTitleMetadata("Film", "poster"), hiddenFilm.metadata["movie:tt1"])
        assertEquals(HiddenTitleChange(h = true, t = 1_000), hiddenFilm.changes["movie:tt1"])
        assertTrue(hiddenFilm.isHidden("Movie", "tt1"))
    }

    @Test
    fun showing_again_removes_it_but_keeps_the_dated_change() {
        val shown = hiddenFilm.show("movie:tt1", nowMs = 2_000)
        assertTrue(shown.keys.isEmpty())
        assertTrue(shown.metadata.isEmpty())
        assertEquals(HiddenTitleChange(h = false, t = 2_000), shown.changes["movie:tt1"])
        assertFalse(shown.isHidden("movie", "tt1"))
    }

    @Test
    fun hiding_again_keeps_the_previous_title_when_the_new_one_is_blank() {
        val again = hiddenFilm.hide("movie:tt1", title = " ", poster = null, nowMs = 3_000)
        assertEquals(HiddenTitleMetadata("Film", "poster"), again.metadata["movie:tt1"])
        assertEquals(3_000, again.changes.getValue("movie:tt1").t)
    }

    @Test
    fun the_stored_formats_are_those_of_the_tv() {
        val data = hiddenFilm.hide("series:tt2", "Show", null, nowMs = 5)
        assertEquals(
            """{"movie:tt1":{"h":true,"t":1000},"series:tt2":{"h":true,"t":5}}""",
            HiddenTitlesCodec.encodeChanges(data.changes),
        )
        assertEquals(data.metadata, HiddenTitlesCodec.decodeMetadata(HiddenTitlesCodec.encodeMetadata(data.metadata)))
        assertEquals(data.changes, HiddenTitlesCodec.decodeChanges(HiddenTitlesCodec.encodeChanges(data.changes)))
    }

    @Test
    fun missing_or_unreadable_storage_is_an_empty_state_never_a_crash() {
        assertTrue(HiddenTitlesCodec.decodeMetadata("").isEmpty())
        assertTrue(HiddenTitlesCodec.decodeMetadata("not-json").isEmpty())
        assertTrue(HiddenTitlesCodec.decodeChanges("{").isEmpty())
        assertNull(HiddenTitlesData().metadata["x"])
    }

    @Test
    fun the_list_screen_shows_last_hidden_first_with_title_and_poster_or_the_id() {
        val data = HiddenTitlesData()
            .hide("movie:tt1", "First", "poster-1", nowMs = 10)
            .hide("series:tt2", null, null, nowMs = 20)
        val shown = data.asPreviews()
        assertEquals(listOf("tt2", "tt1"), shown.map { it.id })
        assertEquals(listOf("series", "movie"), shown.map { it.type })
        assertEquals("tt2", shown[0].name)
        assertNull(shown[0].poster)
        assertEquals("First", shown[1].name)
        assertEquals("poster-1", shown[1].poster)
    }
}
