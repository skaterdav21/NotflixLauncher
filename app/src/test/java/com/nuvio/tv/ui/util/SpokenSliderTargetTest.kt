package com.nuvio.tv.ui.util

import org.junit.Assert.assertEquals
import org.junit.Test

class SpokenSliderTargetTest {
    private val range = 0f..100f

    @Test
    fun `a nudge smaller than a step moves a whole step`() {
        assertEquals(60f, spokenSliderTarget(value = 50f, target = 52f, step = 10f, range = range), 0f)
        assertEquals(40f, spokenSliderTarget(value = 50f, target = 48f, step = 10f, range = range), 0f)
    }

    @Test
    fun `a jump further than a step goes where it was asked`() {
        assertEquals(80f, spokenSliderTarget(value = 50f, target = 80f, step = 10f, range = range), 0f)
    }

    @Test
    fun `it never leaves the range`() {
        assertEquals(100f, spokenSliderTarget(value = 95f, target = 97f, step = 10f, range = range), 0f)
        assertEquals(0f, spokenSliderTarget(value = 5f, target = -20f, step = 10f, range = range), 0f)
    }

    @Test
    fun `the same value stays put`() {
        assertEquals(50f, spokenSliderTarget(value = 50f, target = 50f, step = 10f, range = range), 0f)
    }
}
