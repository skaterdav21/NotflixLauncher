package com.nuvio.tv.ui.screens.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeShortRowsTest {
    @Test
    fun `a long row opens a step at a time`() {
        val rows = HomeShortRows(enabled = true)
        assertEquals(30, rows.limit("a"))
        rows.open("a")
        rows.open("a")
        assertEquals(90, rows.limit("a"))
        assertEquals("other rows are untouched", 30, rows.limit("b"))
    }

    @Test
    fun `without Performance Mode rows are whole`() {
        val rows = HomeShortRows(enabled = false)
        rows.open("a")
        assertEquals(Int.MAX_VALUE, rows.limit("a"))
    }

    @Test
    fun `the baked shade is solid beside the text and clear over the picture`() {
        fun alpha(rtl: Boolean, x: Int, y: Int) = modernHeroShadePixels(100, 100, 0xFF101010.toInt(), fullScreen = false, rtl = rtl)[y * 100 + x] ushr 24
        assertTrue(alpha(false, 0, 10) >= 254)
        assertTrue(alpha(false, 80, 10) <= 1)
        assertTrue("reversed for right-to-left", alpha(true, 99, 10) >= 254 && alpha(true, 20, 10) <= 1)
        assertTrue(alpha(false, 80, 99) >= 254)
    }
}
