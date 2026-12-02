package com.notflix.mobile.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NotflixPlayerButtonsTest {
    private val all = NotflixPlayerActions.configurable

    @Test
    fun the_ids_are_the_ones_of_the_tv() {
        assertEquals(
            listOf(
                "audio_subtitles", "episodes", "next_episode", "speed", "sources", "aspect", "stream_info",
                "chapters", "skip_segment", "sharpen", "party", "engine", "external", "report",
            ),
            all.map { it.id },
        )
        assertEquals("more", NotflixPlayerAction.MORE.id)
        assertFalse(all.any { it == NotflixPlayerAction.MORE })
    }

    @Test
    fun defaults_keep_the_promoter_order() {
        assertEquals(listOf("audio_subtitles", "episodes", "next_episode", "speed"), NotflixPlayerActions.defaults)
        assertEquals(NotflixPlayerActions.defaults, NotflixPlayerActions.decode(null))
    }

    @Test
    fun configuration_rejects_duplicates_unknown_ids_and_a_selectable_more() {
        assertEquals(listOf("sources", "speed"), NotflixPlayerActions.normalize(listOf("unknown", "sources", "sources", "more", "speed")))
        assertEquals(NotflixPlayerActions.defaults, NotflixPlayerActions.decode("future-or-corrupt"))
        assertEquals(emptyList(), NotflixPlayerActions.decode(""))
    }

    @Test
    fun the_saved_form_is_a_comma_separated_list_that_round_trips() {
        val ids = listOf("sources", "speed", "report")
        assertEquals("sources,speed,report", NotflixPlayerActions.encode(ids))
        assertEquals(ids, NotflixPlayerActions.decode(NotflixPlayerActions.encode(ids)))
        assertEquals("", NotflixPlayerActions.encode(emptyList()))
    }

    @Test
    fun the_maximum_is_five_and_removing_one_allows_another() {
        val selected = NotflixPlayerActions.normalize(all.map { it.id })
        assertEquals(5, selected.size)
        assertEquals(selected, NotflixPlayerActions.toggle(selected, "aspect"))
        val without = NotflixPlayerActions.toggle(selected, selected.first())
        assertEquals(without + "aspect", NotflixPlayerActions.toggle(without, "aspect"))
    }

    @Test
    fun reordering_keeps_the_members_and_the_bounds() {
        val ids = listOf("sources", "speed", "aspect")
        assertEquals(listOf("speed", "sources", "aspect"), NotflixPlayerActions.move(ids, "speed", -1))
        assertEquals(listOf("sources", "aspect", "speed"), NotflixPlayerActions.move(ids, "speed", 1))
        assertEquals(ids, NotflixPlayerActions.move(ids, "sources", -1))
        assertEquals(ids, NotflixPlayerActions.move(ids, "aspect", 1))
    }

    // What the phone draws: (name, TV id). Subtitles and audio are one TV button; Video settings has none.
    private val phone = listOf(
        "next" to "next_episode", "subtitles" to "audio_subtitles", "audio" to "audio_subtitles",
        "episodes" to "episodes", "speed" to "speed", "aspect" to "aspect", "info" to "stream_info",
        "video settings" to null,
    )

    private fun arranged(selected: List<String>) = NotflixPlayerActions.arrange(phone, selected) { it.second }

    @Test
    fun the_chosen_buttons_come_first_in_the_chosen_order_and_the_rest_wait_behind_more() {
        val (items, visible) = arranged(listOf("speed", "audio_subtitles", "episodes"))
        assertEquals(listOf("speed", "subtitles", "audio", "episodes"), items.take(visible).map { it.first })
        assertEquals(setOf("next", "aspect", "info", "video settings"), items.drop(visible).map { it.first }.toSet())
        assertEquals(phone.size, items.size)
    }

    @Test
    fun a_button_the_phone_does_not_have_is_not_drawn_but_stays_in_the_saved_list() {
        val saved = listOf("speed", "sharpen", "skip_segment", "party")
        val (items, visible) = arranged(saved)
        assertEquals(listOf("speed"), items.take(visible).map { it.first })
        assertEquals(saved, NotflixPlayerActions.normalize(saved))
        assertTrue(NotflixPlayerActions.notOnPhone.containsAll(listOf("sharpen", "skip_segment", "party")))
    }

    @Test
    fun an_empty_selection_leaves_only_more_and_the_default_selection_shows_five_icons() {
        assertEquals(0, arranged(emptyList()).second)
        assertEquals(5, arranged(NotflixPlayerActions.defaults).second)
        assertEquals(phone.size, arranged(emptyList()).first.size)
    }
}
