package com.nuvio.tv.core.discover

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscoverMoodArtTest {
    @Test
    fun `every mood offered has a picture of its own in that list`() {
        DiscoverWatch.entries.forEach { watch ->
            listOf(false, true).forEach { family ->
                val pictures = DiscoverMood.choicesFor(watch, family).map { discoverMoodArt(it, watch, family) }
                assertTrue(pictures.all { it.startsWith("https://") })
                assertEquals(pictures.size, pictures.toSet().size)
            }
        }
    }

    @Test
    fun `every list of moods fills the two rows`() {
        DiscoverWatch.entries.forEach { watch ->
            listOf(false, true).forEach { family -> assertEquals(12, DiscoverMood.choicesFor(watch, family).size) }
        }
    }

    @Test
    fun `series moods show series and film moods show films`() {
        listOf(false, true).forEach { family ->
            DiscoverMood.choicesFor(DiscoverWatch.SERIES, family).forEach { mood ->
                assertNotEquals(discoverMoodArt(mood, DiscoverWatch.MOVIE, family), discoverMoodArt(mood, DiscoverWatch.SERIES, family))
            }
        }
    }

    @Test
    fun `anime romance has its own anime picture`() {
        assertNotEquals(discoverMoodArt(DiscoverMood.ROMANTIC, DiscoverWatch.MOVIE, false), discoverMoodArt(DiscoverMood.ROMANTIC, DiscoverWatch.ANIME, false))
    }

    @Test
    fun `family night swaps the grown-up pictures`() {
        listOf(DiscoverMood.LAUGH, DiscoverMood.ACTION, DiscoverMood.EDGE, DiscoverMood.DARK, DiscoverMood.TEARS, DiscoverMood.WEIRD).forEach { mood ->
            assertNotEquals(discoverMoodArt(mood, DiscoverWatch.ANYTHING, false), discoverMoodArt(mood, DiscoverWatch.ANYTHING, true))
        }
    }
}
