package com.nuvio.tv.youtube

import com.nuvio.tv.mobile.PreviewSpot
import com.nuvio.tv.mobile.previewPick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A phone's nuTube extras: previews in the list, Like under a video, the bell, your own pages, Autoplay's switch. */
class NuTubePhoneExtrasTest {
    private fun spots(vararg tops: Pair<String, Int>) = tops.map { (key, top) -> PreviewSpot(key, top, top + 100) }

    @Test
    fun `the first video that shows whole previews, once the page stands still`() {
        val spots = spots("a" to -40, "b" to 160, "c" to 360)
        assertNull(previewPick(spots, 500, null, moving = true))
        assertEquals("b", previewPick(spots, 500, null, moving = false))
        assertNull(previewPick(spots("a" to -40, "b" to 160), 200, null, moving = false))
    }

    @Test
    fun `a preview goes on while half of it is in view, and gives way when the page stops`() {
        val spots = spots("a" to -40, "b" to 160)
        assertEquals("a", previewPick(spots, 500, "a", moving = true))
        assertEquals("b", previewPick(spots, 500, "a", moving = false))
        assertNull(previewPick(spots("a" to -60, "b" to 160), 500, "a", moving = true))
        assertEquals("b", previewPick(spots("a" to 0, "b" to 160), 500, "b", moving = false))
    }

    @Test
    fun `a like shows at once, waits for its answer, and goes back when it fails`() {
        val likes = QuickLikes()
        assertEquals(true, likes.flip("v"))
        assertNull(likes.flip("v"))
        likes.sent("v", on = true, ok = true)
        assertTrue(likes.of("v"))
        assertEquals(false, likes.flip("v"))
        likes.sent("v", on = false, ok = false)
        assertTrue(likes.of("v"))
    }

    @Test
    fun `another account starts without the likes`() {
        val likes = QuickLikes()
        likes.use("one"); likes.flip("v"); likes.sent("v", on = true, ok = true)
        likes.use(null); likes.use("one")
        assertTrue(likes.of("v"))
        likes.use("two")
        assertFalse(likes.of("v"))
    }

    @Test
    fun `the bell's dot is for what the last list didn't have`() {
        assertFalse(bellHasNew(listOf("a"), null))
        assertFalse(bellHasNew(listOf("a"), setOf("a", "b")))
        assertTrue(bellHasNew(listOf("c", "a"), setOf("a", "b")))
    }

    @Test
    fun `your own lists are not filtered`() {
        assertTrue(YtUiState().isFiltered)
        assertFalse(YtUiState(tab = YtTab.LIBRARY).isFiltered)
        assertTrue(YtUiState(tab = YtTab.LIBRARY, subTitle = "A channel").isFiltered)
        assertFalse(YtUiState(subTitle = "History", yours = YtYours.HISTORY).isFiltered)
        assertTrue(YtUiState(subTitle = "New", yours = YtYours.BELL).isFiltered)
        assertTrue(YtUiState(subTitle = "History", yours = YtYours.HISTORY).isHistory)
    }

    @Test
    fun `Autoplay's switch ends on Play Next or Stop After`() {
        fun after(mode: NuTubeRepeat) = (1..mode.pressesToAutoplay()).fold(mode) { now, _ -> now.next() }
        assertEquals(NuTubeRepeat.STOP, after(NuTubeRepeat.NEXT))
        assertEquals(NuTubeRepeat.NEXT, after(NuTubeRepeat.STOP))
        assertEquals(NuTubeRepeat.NEXT, after(NuTubeRepeat.ONE))
    }
}
