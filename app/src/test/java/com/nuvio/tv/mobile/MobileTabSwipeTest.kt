package com.nuvio.tv.mobile

import androidx.compose.runtime.BroadcastFrameClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MobileTabSwipeTest {
    @Test fun `far enough or fast enough goes to the tab beside it`() {
        assertEquals(1, tabStep(-0.3f, 0f, 0, 3))
        assertEquals(-1, tabStep(0.3f, 0f, 1, 3))
        assertEquals(1, tabStep(-0.05f, -2_000f, 0, 3))
        assertEquals(0, tabStep(-0.1f, -100f, 0, 3))
    }

    @Test fun `a flick back the other way stays`() = assertEquals(0, tabStep(-0.1f, 2_000f, 1, 3))

    @Test fun `nothing before the first or after the last`() {
        assertEquals(0, tabStep(0.6f, 0f, 0, 3))
        assertEquals(0, tabStep(-0.6f, 0f, 2, 3))
    }

    private val clock = BroadcastFrameClock()
    private var now = 0L

    private fun TestScope.page() = TabPull(CoroutineScope(coroutineContext + clock + Job()))

    private fun TestScope.frames(count: Int) = repeat(count) {
        runCurrent()
        now += 16_000_000L
        clock.sendFrame(now)
        runCurrent()
    }

    @Test fun `a late finger movement doesn't leave the page half way`() = runTest {
        val page = page()
        var picked = 0
        page.pull(-400f)
        page.settle(-1_000f) { picked++ }
        frames(3)
        page.pull(-12f)
        frames(40)
        assertEquals(1, picked)
        assertEquals(0f, page.shift, 0.01f)
    }

    @Test fun `movements told before the finger's start still count`() = runTest {
        val page = page()
        page.pull(-300f)
        page.take()
        page.pull(-100f)
        assertEquals(-400f, page.pulled, 0.01f)
        assertEquals(-400f, page.shift, 0.01f)
    }

    @Test fun `quick swipes each count, whether the last one was still on its way out or in`() = runTest {
        val page = page()
        var picked = 0
        page.pull(-400f)
        page.settle(-1_000f) { picked++ }
        frames(3)
        page.take()
        assertEquals("the tab it was going to comes", 1, picked)
        assertEquals("a new swipe starts from nothing", 0f, page.shift, 0.01f)
        page.pull(-300f)
        page.settle(-1_000f) { picked++ }
        frames(12)
        page.take()
        assertEquals("and only once", 2, picked)
        page.pull(30f)
        page.settle(0f) { picked++ }
        frames(40)
        assertEquals(2, picked)
        assertEquals(0f, page.shift, 0.01f)
    }
}
