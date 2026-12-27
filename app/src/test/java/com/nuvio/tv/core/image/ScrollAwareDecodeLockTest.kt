package com.nuvio.tv.core.image

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ScrollAwareDecodeLockTest {
    @Test
    fun `one at a time while moving, all of them once stopped`() = runTest {
        var moving = true
        val lock = ScrollAwareDecodeLock(3) { moving }
        var started = 0
        repeat(4) { backgroundScope.launch { lock.acquire(); started++ } }
        advanceTimeBy(500)
        assertEquals(1, started)
        lock.release()
        advanceTimeBy(500)
        assertEquals("the next takes its turn", 2, started)
        moving = false
        advanceTimeBy(500)
        assertEquals(4, started)
        repeat(3) { lock.release() }
        assertEquals(3, lock.availablePermits)
    }

    @Test
    fun `a picture given up while waiting frees its place`() = runTest {
        val lock = ScrollAwareDecodeLock(2) { true }
        assertTrue(lock.tryAcquire())
        val waiting = launch { lock.acquire() }
        advanceTimeBy(100)
        waiting.cancel()
        waiting.join()
        lock.release()
        assertEquals(2, lock.availablePermits)
    }
}
