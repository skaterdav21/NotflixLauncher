package com.nuvio.tv.core.apps

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppTileShapeTest {

    @Test
    fun `unknown or missing key falls back to the banner`() {
        assertEquals(AppTileShape.BANNER, AppTileShape.fromKey(null))
        assertEquals(AppTileShape.BANNER, AppTileShape.fromKey("hexagon"))
    }

    @Test
    fun `every shape round trips through its key`() {
        AppTileShape.values().forEach { assertEquals(it, AppTileShape.fromKey(it.key)) }
    }

    @Test
    fun `only the banner shows the tv banner art`() {
        assertFalse(AppTileShape.BANNER.usesIcon)
        assertTrue(AppTileShape.ROUNDED_SQUARE.usesIcon)
        assertTrue(AppTileShape.CIRCLE.usesIcon)
        assertTrue(AppTileShape.SQUARE.usesIcon)
    }

    @Test
    fun `square shapes are as tall as the banner`() {
        val banner = 160.dp
        assertEquals(banner, AppTileShapeStore.widthFor(banner, AppTileShape.BANNER))
        // A 16:9 banner 160 wide is 90 tall, so a square tile is 90 wide.
        assertEquals(90.dp, AppTileShapeStore.widthFor(banner, AppTileShape.CIRCLE))
        assertEquals(90.dp, AppTileShapeStore.widthFor(banner, AppTileShape.SQUARE))
        assertEquals(90.dp, AppTileShapeStore.widthFor(banner, AppTileShape.ROUNDED_SQUARE))
    }

    @Test
    fun `sizes go up in order, from Small at half of Compact`() {
        val widths = AppsRowSize.values().map { it.widthDp }
        assertEquals(widths.sorted(), widths)
        assertEquals(AppsRowSize.SMALL, AppsRowSize.values().first())
        assertEquals(AppsRowSize.COMPACT.widthDp, AppsRowSize.SMALL.widthDp * 2)
    }
}
