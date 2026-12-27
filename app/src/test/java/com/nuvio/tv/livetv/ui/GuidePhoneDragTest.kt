package com.nuvio.tv.livetv.ui

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuidePhoneDragTest {
    private val own = Rect(0f, 100f, 1000f, 660f)
    private val drag = GuidePhoneDrag().apply { window = Rect(400f, 1700f, 960f, 2015f) }

    @Test fun restsInItsOwnPlace() {
        assertEquals(own, drag.place(own))
        assertEquals(null, drag.place(null))
    }

    @Test fun endsExactlyWhereTheSmallWindowSits() {
        drag.down = 1f
        assertEquals(drag.window, drag.place(own))
    }

    @Test fun pulledUpItGrowsAroundItsMiddle() {
        drag.up = 1f
        val grown = drag.place(own)!!
        assertEquals(own.center.x, grown.center.x, 0.01f)
        assertEquals(own.center.y, grown.center.y, 0.01f)
        assertTrue(grown.width > own.width)
    }

    @Test fun letGoTooSoonItGoesBackUnlessThrown() {
        drag.down = 0.1f
        assertFalse(drag.goesToWindow(0f, 700f))
        assertTrue(drag.goesToWindow(900f, 700f))
        drag.down = 0.5f
        assertTrue(drag.goesToWindow(0f, 700f))
        assertFalse(drag.goesToWindow(-900f, 700f)) // thrown back up
    }
}
