package com.nuvio.tv.core.image

import android.os.SystemClock
import android.view.KeyEvent
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore

/** Knows when the remote is moving fast through a page: an arrow held down, or tapped quickly. */
object RemoteScroll {
    private const val FAST_MS = 250L
    private const val STOPPED_AFTER_MS = 300L
    private var lastArrowAt = 0L
    @Volatile private var movingUntil = 0L

    val isMoving: Boolean get() = SystemClock.uptimeMillis() < movingUntil

    fun onKeyDown(keyCode: Int) {
        if (keyCode !in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT) return
        val now = SystemClock.uptimeMillis()
        if (now - lastArrowAt <= FAST_MS) movingUntil = now + STOPPED_AFTER_MS
        lastArrowAt = now
    }
}

/**
 * Lets [permits] pictures be decoded at once, but only one while the page is moving: decoding takes the processor
 * the scroll needs. The rest start as soon as it stops. After Nuvio Arc's HomePosterLoading.
 */
internal class ScrollAwareDecodeLock(
    permits: Int,
    private val isMoving: () -> Boolean = { RemoteScroll.isMoving }
) : Semaphore {
    private val all = Semaphore(permits)
    private var running = 0

    override val availablePermits: Int get() = all.availablePermits

    override suspend fun acquire() {
        all.acquire()
        try {
            while (!start()) delay(RECHECK_MS)
        } catch (e: Throwable) {
            all.release()
            throw e
        }
    }

    override fun tryAcquire(): Boolean {
        if (!all.tryAcquire()) return false
        return start().also { if (!it) all.release() }
    }

    override fun release() {
        synchronized(this) { running-- }
        all.release()
    }

    private fun start(): Boolean = synchronized(this) {
        (running == 0 || !isMoving()).also { if (it) running++ }
    }

    private companion object {
        const val RECHECK_MS = 40L
    }
}
