package com.nuvio.tv.core.curio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * When Curio's end-of-playback prompt is allowed to appear.
 *
 * The rule that matters to a viewer is that it never nags: answering once, however it is
 * answered, means that film or season is never asked about again.
 */
class CurioRatingPromptTest {

    private fun state(
        loved: List<String> = emptyList(),
        liked: List<String> = emptyList(),
        dismissed: List<String> = emptyList(),
        prompted: List<String> = emptyList(),
    ) = CurioStore.CurioState(loved, liked, dismissed, prompted)

    private fun due(
        state: CurioStore.CurioState,
        promptKey: String,
        reactionKey: String = promptKey,
    ): Boolean = state.isPromptDue(promptKey, reactionKey)

    @Test
    fun `a fresh film can prompt`() {
        assertTrue(due(state(), "movie:tt1"))
    }

    @Test
    fun `a film already asked about is never asked again`() {
        assertFalse(due(state(prompted = listOf("movie:tt1")), "movie:tt1"))
    }

    @Test
    fun `a loved film is not prompted again`() {
        assertFalse(due(state(loved = listOf("movie:tt1")), "movie:tt1"))
    }

    @Test
    fun `a hidden film is not prompted again`() {
        assertFalse(due(state(dismissed = listOf("movie:tt1")), "movie:tt1"))
    }

    @Test
    fun `a season is asked about once, then never for the whole show`() {
        // The prompt key is per season, but the reaction applies to the show.
        val answered = state(prompted = listOf("series:tt2:season:1"))

        assertFalse(due(answered, "series:tt2:season:1"))
        assertTrue(
            "a different season is a fresh question",
            due(answered, "series:tt2:season:2"),
        )
    }

    @Test
    fun `loving a show stops the prompt for all its seasons`() {
        val lovedShow = state(loved = listOf("series:tt2"))

        assertFalse(due(lovedShow, "series:tt2:season:3", reactionKey = "series:tt2"))
    }

    @Test
    fun `a film and a show with the same id are asked about separately`() {
        val answered = state(prompted = listOf("movie:tt1"))

        assertTrue(due(answered, "series:tt1:season:1"))
    }
}
