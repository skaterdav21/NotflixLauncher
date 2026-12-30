package com.nuvio.tv.core.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationSoundsTest {
    @Test
    fun `every single press ticks, however quick`() {
        assertNotNull(NavigationSounds.volumeFor(held = false, sinceLastMs = 5))
    }

    @Test
    fun `a held arrow ticks quieter and not on every repeat`() {
        assertNull(NavigationSounds.volumeFor(held = true, sinceLastMs = 50))
        assertTrue(NavigationSounds.volumeFor(true, 150)!! < NavigationSounds.volumeFor(false, 150)!!)
        // Android repeats a held key about every 50 ms.
        var last = 0L
        val ticks = (50L..1_000L step 50).count { at -> (NavigationSounds.volumeFor(true, at - last) != null).also { if (it) last = at } }
        assertEquals(6, ticks)
    }
}
