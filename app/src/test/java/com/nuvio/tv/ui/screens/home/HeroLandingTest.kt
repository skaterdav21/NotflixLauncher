package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.ui.screens.ambient.AmbientSlide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The full-screen hero's shading, colour, drift and text line (HeroLandingShade/Art/Slides). */
class HeroLandingTest {
    private fun alphaAt(pixels: IntArray, width: Int, x: Int, y: Int) = pixels[y * width + x] ushr 24

    @Test
    fun `the fade is dark on the left and at the bottom, and clear over the subject`() {
        val w = HERO_FADE_WIDTH
        val h = HERO_FADE_HEIGHT
        val fade = heroFadePixels(w, h, 0xFF0D0D0D.toInt())
        assertTrue(alphaAt(fade, w, 0, h / 3) > 200)
        assertTrue(alphaAt(fade, w, w - 1, h - 1) > 230)
        assertTrue(alphaAt(fade, w, w * 3 / 4, h / 3) <= 1)
        assertEquals(0x0D0D0D, fade[0] and 0xFFFFFF)
    }

    @Test
    fun `the glow is faint, strongest at the bottom left, and gone across the page`() {
        val w = HERO_GLOW_WIDTH
        val h = HERO_GLOW_HEIGHT
        val glow = heroGlowPixels(w, h, 0xFFFF0000.toInt())
        assertTrue(alphaAt(glow, w, w / 5, h - 1) in 35..42)
        assertEquals(0, alphaAt(glow, w, w - 1, 0))
    }

    @Test
    fun `a small bright title outvotes a grey sky`() {
        val art = IntArray(48 * 27) { if (it < 60) 0xFFE02020.toInt() else 0xFF808890.toInt() }
        assertEquals(0xFFE02020.toInt(), heroArtColor(art))
        assertNull(heroArtColor(IntArray(48 * 27) { 0xFF808080.toInt() }))
    }

    @Test
    fun `an accent is light enough to read`() {
        for (color in listOf(0xFF0000A0, 0xFFE02020, 0xFF204010)) {
            val c = heroAccent(color.toInt())
            val light = 0.2126 * (c shr 16 and 0xFF) + 0.7152 * (c shr 8 and 0xFF) + 0.0722 * (c and 0xFF)
            assertTrue("$light", light >= 126)
        }
    }

    @Test
    fun `the drift eases there and back, and picks up where it stopped`() {
        assertEquals(0f, heroDriftAt(0f), 0.001f)
        assertEquals(1f, heroDriftAt(18_000f), 0.001f)
        assertEquals(0f, heroDriftAt(36_000f), 0.001f)
        for (x in listOf(0f, 0.1f, 0.5f, 0.8f, 1f)) assertEquals(x, inverseSmoothStep(smoothStep(0f, 1f, x)), 0.001f)
    }

    @Test
    fun `the drift gives up only on a box that keeps dropping frames`() {
        val smooth = HeroDriftPace()
        assertFalse((1..500).any { smooth.tooSlow(if (it % 10 == 0) 90f else 33f) })
        val slow = HeroDriftPace()
        assertTrue((1..HeroDriftPace.WINDOW).any { slow.tooSlow(90f) })
    }

    @Test
    fun `the text line leaves out what is not known`() {
        val slide = AmbientSlide("1", "Dune", "", null, listOf("Sci-Fi", "Drama", "Action"), rating = "7.9", year = "1984")
        assertEquals("Movie  •  1984  •  ★ 7.9  •  Sci-Fi  •  Drama", heroMetaLine("Movie", slide))
        assertEquals("Movie", heroMetaLine("Movie", slide.copy(genres = emptyList(), rating = null, year = null)))
    }

    @Test
    fun `the whole first row shows under the hero, whatever its cards' size`() {
        val screen = 1080f
        val margin = 32f
        val viewport = 562 // the rows fill the bottom of the screen, from 518 down
        for (row in listOf(200, 304, 410)) {
            val peek = HeroPeek().apply { measured(row, viewport) }
            val rowTop = screen - viewport + peek.shiftPx(screen, margin)
            assertEquals(screen - margin, rowTop + row, 0.01f)
            assertEquals(rowTop, screen - peek.heightPx(screen, margin), 0.01f)
        }
        // Taller than the rows' own space: they stay where they are, never pushed up.
        assertEquals(0f, HeroPeek().apply { measured(600, viewport) }.shiftPx(screen, margin), 0.01f)
    }
}
