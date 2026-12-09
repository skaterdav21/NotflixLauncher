package com.nuvio.tv.core.curio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * When the end-of-playback question may be asked.
 *
 * The rule a viewer feels is frequency: a film once, a season once, and never after an episode
 * that was merely one of many.
 */
class CurioPromptGateTest {

    private fun movie(
        reachedEnd: Boolean = true,
        suppressed: Boolean = false,
    ) = CurioPromptGate.shouldAsk(
        isMovie = true,
        hasNextEpisode = false,
        reachedEnd = reachedEnd,
        suppressedByPlayer = suppressed,
    )

    private fun episode(
        hasNext: Boolean,
        watched: Int = 5,
        reachedEnd: Boolean = true,
        suppressed: Boolean = false,
    ) = CurioPromptGate.shouldAsk(
        isMovie = false,
        hasNextEpisode = hasNext,
        episodesWatched = watched,
        reachedEnd = reachedEnd,
        suppressedByPlayer = suppressed,
    )

    @Test
    fun `a film asks when it ends`() {
        assertTrue(movie())
    }

    @Test
    fun `a film left before the end does not ask`() {
        assertFalse(movie(reachedEnd = false))
    }

    @Test
    fun `a mid-season episode never asks`() {
        assertFalse("there is another episode to watch", episode(hasNext = true))
    }

    @Test
    fun `a season finale asks`() {
        assertTrue(episode(hasNext = false))
    }

    @Test
    fun `a series finale asks`() {
        assertTrue(episode(hasNext = false, watched = 40))
    }

    @Test
    fun `a show watched for one episode is not judged`() {
        assertFalse(
            "one episode is not enough to have an opinion about a show",
            episode(hasNext = false, watched = 1),
        )
    }

    @Test
    fun `the player can suppress the question entirely`() {
        assertFalse(movie(suppressed = true))
        assertFalse(episode(hasNext = false, suppressed = true))
    }

    @Test
    fun `a film is asked about by its own key`() {
        assertEquals("movie:tt1", CurioPromptGate.promptKey(CurioKind.Movie, "tt1"))
    }

    @Test
    fun `a season is asked about by its own key, per season`() {
        assertEquals("series:tt2:season:1", CurioPromptGate.promptKey(CurioKind.Series, "tt2", 1))
        assertEquals("series:tt2:season:2", CurioPromptGate.promptKey(CurioKind.Series, "tt2", 2))
    }

    @Test
    fun `the answer is stored against the whole show, whatever season was asked`() {
        assertEquals("series:tt2", CurioPromptGate.reactionKey(CurioKind.Series, "tt2"))
    }

    @Test
    fun `rating one season stops the question for later seasons`() {
        // Answering season 1 stores the reaction against the show, so season 2 is never due.
        val answered = CurioStore.CurioState(loved = listOf("series:tt2"))
        val seasonTwoPrompt = CurioPromptGate.promptKey(CurioKind.Series, "tt2", 2)

        assertFalse(answered.isPromptDue(seasonTwoPrompt, CurioPromptGate.reactionKey(CurioKind.Series, "tt2")))
    }
}
