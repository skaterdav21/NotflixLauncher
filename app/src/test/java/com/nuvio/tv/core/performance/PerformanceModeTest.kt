package com.nuvio.tv.core.performance

import com.nuvio.tv.core.performance.PerformanceMode.Setting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PerformanceModeTest {
    private val gb = 1024L * 1024 * 1024

    @Test
    fun `real RAM decides what a small box is`() {
        assertTrue(isSmallBox(934_536L * 1024))
        assertTrue(isSmallBox((1.5 * gb).toLong()))
        assertTrue(isSmallBox(2 * gb))
        assertFalse(isSmallBox((2.8 * gb).toLong())) // a 3 GB box
        assertFalse("unknown is not small", isSmallBox(0))
    }

    @Test
    fun `automatic follows the box and the choice always wins`() {
        assertFalse(PerformanceMode.decide(Setting.AUTOMATIC, smallBox = false, struggled = false))
        assertTrue(PerformanceMode.decide(Setting.AUTOMATIC, smallBox = true, struggled = false))
        assertTrue(PerformanceMode.decide(Setting.AUTOMATIC, smallBox = false, struggled = true))
        assertFalse(PerformanceMode.decide(Setting.OFF, smallBox = true, struggled = true))
        assertTrue(PerformanceMode.decide(Setting.ON, smallBox = false, struggled = false))
    }

    @Test
    fun `only stuttering that goes on counts`() {
        fun SlowFrameWatch.window(lateFrames: Int) = (1..SlowFrameWatch.WINDOW).map { struggling(it <= lateFrames) }.last()
        val bad = SlowFrameWatch.WINDOW / 4
        val watch = SlowFrameWatch()
        repeat(3) { assertFalse(watch.window(bad)) }
        assertFalse("one good stretch starts it over", watch.window(bad - 1))
        repeat(3) { assertFalse(watch.window(bad)) }
        assertTrue(watch.window(bad))
    }

    @Test
    fun `lighter backdrops keep their shape`() {
        assertEquals(1920, PerformanceMode.backdropPx(1920, 1920, lighter = false))
        assertEquals(960, PerformanceMode.backdropPx(1920, 1920, lighter = true))
        assertEquals(540, PerformanceMode.backdropPx(1080, 1920, lighter = true))
        assertEquals(720, PerformanceMode.backdropPx(720, 960, lighter = true))
    }
}
