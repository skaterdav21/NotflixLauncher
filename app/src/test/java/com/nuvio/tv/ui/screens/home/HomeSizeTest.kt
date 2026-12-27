package com.nuvio.tv.ui.screens.home

import androidx.compose.ui.unit.Density
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeSizeTest {
    private val tv = Density(density = 2f, fontScale = 1f)

    @Test
    fun `the default leaves Home as it was`() {
        assertEquals(tv, HomeSize().density(tv))
        assertEquals(960, HomeSize().screenDp(960))
        assertTrue(100 in HomeSize.OPTIONS)
    }

    @Test
    fun `a size saved before the five steps moves to the nearest one`() {
        val moved = mapOf(70 to 75, 75 to 75, 85 to 90, 95 to 100, 100 to 100, 105 to 100, 110 to 110, 115 to 110)
        assertEquals(moved, moved.mapValues { HomeSize.nearestOption(it.key) })
    }

    @Test
    fun `the screen stays covered at every size`() {
        for (percent in HomeSize.OPTIONS) {
            val size = HomeSize(interfacePercent = percent)
            val density = size.density(tv).density
            for ((dp, px) in listOf(960 to 1920f, 540 to 1080f)) {
                val covered = size.screenDp(dp) * density
                assertTrue("$percent%: $covered of $px", covered > px - 0.01f && covered < px + density)
            }
        }
    }

    @Test
    fun `text size changes only the text and stops at the largest supported`() {
        val large = HomeSize(textPercent = 115)
        assertEquals(2f, large.density(tv).density, 0f)
        assertEquals(1.15f, large.density(tv).fontScale, 0.001f)
        assertEquals(1.15f, large.density(Density(2f, 1.15f)).fontScale, 0.001f)
        assertEquals(0.8f, HomeSize(textPercent = 80).density(tv).fontScale, 0.001f)
    }
}
