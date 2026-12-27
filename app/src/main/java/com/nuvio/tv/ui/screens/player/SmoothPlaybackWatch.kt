package com.nuvio.tv.ui.screens.player

import kotlin.math.abs

/**
 * Tells whether the source that is playing keeps up. Looked at about once a second; pure, so it can be tested.
 *
 * It runs out when what is loaded ahead melts away nearly as fast as it is played ([Verdict.RUNNING_OUT]): the picture is
 * about to stop, and another source found now may spare the viewer that.
 *
 * Two ways to fail outright: it stands still for [STUCK_MS] in one go, or it stopped [STOPS] times within [WINDOW_MS] for
 * [STOPPED_MS] together. Waiting after a skip is normal and gets [STUCK_AFTER_SKIP_MS]; such a wait is no stop.
 */
internal class SmoothPlaybackWatch {
    enum class Verdict { FINE, RUNNING_OUT, STUCK, KEEPS_STOPPING }

    /** [active]: past its first picture, in front, not paused by the viewer. */
    data class Look(
        val url: String, val active: Boolean, val waiting: Boolean, val positionMs: Long, val durationMs: Long,
        /** Loaded ahead of the picture while more is being loaded; null when nothing is, or the player can't say. */
        val aheadMs: Long? = null
    )

    private class Stop(val at: Long, var ms: Long)

    private var url = ""
    private var lastAt = 0L
    private var lastPosition = -1L
    private var skippedAt = NEVER
    private var waitingSince = NEVER
    private var waitIsSkip = false
    private val stops = ArrayDeque<Stop>()
    /** When, and how much was loaded ahead then. */
    private val ahead = ArrayDeque<Pair<Long, Long>>()

    fun look(now: Long, look: Look): Verdict {
        if (look.url != url) {
            url = look.url
            restart()
        }
        val passed = now - lastAt
        val moved = look.positionMs - lastPosition
        // Playing up to double speed moves two seconds a second; anything beyond that was a skip.
        if (lastPosition >= 0 && (moved < -SKIP_SLACK_MS || abs(moved) > passed * 2 + SKIP_SLACK_MS)) {
            skippedAt = now
            waitingSince = NEVER
            ahead.clear()
        }
        lastAt = now
        lastPosition = look.positionMs
        val atTheEnd = look.durationMs > 0 && look.durationMs - look.positionMs < END_MS
        if (!look.active || !look.waiting || atTheEnd) {
            waitingSince = NEVER
            return if (look.active && !atTheEnd && runsOut(now, look.aheadMs)) Verdict.RUNNING_OUT else Verdict.FINE
        }
        ahead.clear()
        if (waitingSince == NEVER) {
            waitingSince = now
            waitIsSkip = now - skippedAt < AFTER_SKIP_MS
            if (!waitIsSkip) stops.addLast(Stop(now, 0))
        }
        val waited = now - waitingSince
        if (waited >= if (waitIsSkip) STUCK_AFTER_SKIP_MS else STUCK_MS) return Verdict.STUCK
        if (waitIsSkip) return Verdict.FINE
        stops.last().ms = waited
        while (stops.isNotEmpty() && now - stops.first().at > WINDOW_MS) stops.removeFirst()
        return if (stops.size >= STOPS && stops.sumOf { it.ms } >= STOPPED_MS) Verdict.KEEPS_STOPPING else Verdict.FINE
    }

    private fun runsOut(now: Long, aheadMs: Long?): Boolean {
        if (aheadMs == null) {
            ahead.clear()
            return false
        }
        ahead.addLast(now to aheadMs)
        while (now - ahead.first().first > MELT_OVER_MS) ahead.removeFirst()
        val (since, before) = ahead.first()
        return aheadMs < LOW_MS && now - since >= MELT_OVER_MS - 1_500 && before - aheadMs >= (now - since) * MELTS
    }

    /** Forgets what it saw, so a source that was kept gets a fresh start. */
    fun restart() {
        lastPosition = -1L
        skippedAt = NEVER
        waitingSince = NEVER
        stops.clear()
        ahead.clear()
    }

    companion object {
        /** Short: the search for another source takes a few seconds too, and is dropped when the video picks up again. */
        const val STUCK_MS = 6_000L
        const val STUCK_AFTER_SKIP_MS = 12_000L
        const val STOPS = 3
        const val STOPPED_MS = 9_000L
        const val WINDOW_MS = 3 * 60_000L
        /** Little enough left to act, enough to find another source with. */
        const val LOW_MS = 12_000L
        private const val MELT_OVER_MS = 10_000L
        /** Loses this much of every second played, so less than half of what is needed comes in. */
        private const val MELTS = 0.6
        private const val AFTER_SKIP_MS = 4_000L
        private const val SKIP_SLACK_MS = 3_000L
        private const val END_MS = 20_000L
        private const val NEVER = Long.MIN_VALUE / 2
    }
}
