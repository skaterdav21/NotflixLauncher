package com.nuvio.tv.ui.screens.discover

import com.nuvio.tv.core.discover.DiscoverMood
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscoverKidsMoodsTest {
    @Test
    fun `a mood with nothing that fits is left out, unless it is the one showing`() {
        val start = DiscoverScreenState(kids = true)
        val empty = start.copy(emptyMoods = setOf(start.moodKey(DiscoverMood.WEIRD)))
        assertFalse(DiscoverMood.WEIRD in empty.moods())
        assertTrue(DiscoverMood.LAUGH in empty.moods())
        assertTrue(DiscoverMood.WEIRD in empty.copy(tab = DiscoverTab.Feeling(DiscoverMood.WEIRD)).moods())
    }

    @Test
    fun `an empty mood for films can still show for series`() {
        val start = DiscoverScreenState(kids = true)
        val empty = start.copy(emptyMoods = setOf(start.moodKey(DiscoverMood.WEIRD)))
        val series = empty.copy(answers = empty.answers.pressWatch(com.nuvio.tv.core.discover.DiscoverWatch.SERIES))
        assertTrue(DiscoverMood.WEIRD in series.moods())
    }

    @Test
    fun `a profile without a limit keeps every mood`() {
        assertTrue(DiscoverMood.SCARY in DiscoverScreenState().moods())
        assertFalse(DiscoverMood.SCARY in DiscoverScreenState(kids = true).moods())
    }
}
