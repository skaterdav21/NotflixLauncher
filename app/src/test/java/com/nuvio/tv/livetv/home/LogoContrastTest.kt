package com.nuvio.tv.livetv.home

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogoContrastTest {
    private val darkRed = 0xFF4A1418.toInt()
    private val black = 0xFF000000.toInt()
    private val white = 0xFFFFFFFF.toInt()
    private val red = 0xFFE2001A.toInt()
    private val yellow = 0xFFFDE100.toInt()
    private val navy = 0xFF0A1A3A.toInt()

    private fun logo(vararg parts: Pair<Int, Int>) = parts.flatMap { (color, share) -> List(share) { color } }.toIntArray()

    @Test
    fun `a white logo goes straight on the card`() = assertFalse(LogoContrast.needsTile(logo(white to 100), darkRed))

    @Test
    fun `black and navy logos keep the tile`() {
        assertTrue(LogoContrast.needsTile(logo(black to 100), darkRed))
        assertTrue(LogoContrast.needsTile(logo(navy to 100), darkRed))
    }

    @Test
    fun `a colourful crest with some black goes without`() =
        assertFalse(LogoContrast.needsTile(logo(red to 45, yellow to 20, white to 15, black to 20), darkRed))

    @Test
    fun `a mostly dark crest keeps the tile`() =
        assertTrue(LogoContrast.needsTile(logo(black to 55, red to 25, white to 20), darkRed))

    @Test
    fun `the card's colour decides`() = assertTrue(LogoContrast.needsTile(logo(red to 100), red))

    @Test
    fun `an empty picture needs nothing`() = assertFalse(LogoContrast.needsTile(IntArray(0), darkRed))
}
