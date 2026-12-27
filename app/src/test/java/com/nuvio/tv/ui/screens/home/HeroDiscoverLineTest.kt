package com.nuvio.tv.ui.screens.home

import org.junit.Assert.assertEquals
import org.junit.Test

class HeroDiscoverLineTest {

    @Test
    fun `the description gives up a line when Discover's line is shown`() {
        assertEquals(3, heroDescriptionLines(4, discoverLine = true))
        assertEquals(4, heroDescriptionLines(4, discoverLine = false))
    }

    @Test
    fun `the description always keeps one line`() {
        assertEquals(1, heroDescriptionLines(1, discoverLine = true))
    }
}
