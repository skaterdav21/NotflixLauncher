package com.nuvio.tv.livetv.mui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue

// Modern Guide title pacing contributed by ghbarker (2026) for Nuvio + IPTV.
/** A single press or reversal updates the panel in the same frame as the cursor. */
internal class GuideTitlePace {
    private companion object {
        const val RAPID_TAP_MS = 170L
    }

    private var direction = -1
    private var lastDown = 0L
    private var holding = false
    var waitMs by mutableLongStateOf(0L)
        private set

    fun press(code: Int, at: Long, repeat: Boolean) {
        // A real hold ends on key-up. Allow for slow remotes, but
        // also settle if focus stops at the edge or the remote loses key-up.
        waitMs = when {
            repeat -> 375L
            code == direction && !holding && at - lastDown in 0L..RAPID_TAP_MS -> RAPID_TAP_MS
            else -> 0L
        }
        direction = code
        lastDown = at
        holding = repeat
    }

    fun release(code: Int) {
        if (holding && code == direction) reset()
    }

    fun reset() {
        direction = -1
        holding = false
        waitMs = 0L
    }
}
