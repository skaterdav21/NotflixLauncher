package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.ui.screens.player.SmoothPlaybackWatch.Look
import com.nuvio.tv.ui.screens.player.SmoothPlaybackWatch.Verdict
import org.junit.Assert.assertEquals
import org.junit.Test

class SmoothPlaybackWatchTest {
    private val watch = SmoothPlaybackWatch()
    private var now = 1_000_000L
    private var position = 60_000L

    private fun look(waiting: Boolean, active: Boolean = true, url: String = "https://a/film") =
        watch.look(now, Look(url, active, waiting, position, 7_200_000L))

    /** One look a second; returns the first verdict that isn't fine, and after how many seconds. */
    private fun run(seconds: Int, waiting: Boolean, active: Boolean = true): Pair<Verdict, Int> {
        repeat(seconds) {
            now += 1_000
            if (!waiting && active) position += 1_000
            val verdict = look(waiting, active)
            if (verdict != Verdict.FINE) return verdict to it + 1
        }
        return Verdict.FINE to seconds
    }

    @Test
    fun smoothPlaybackIsFine() = assertEquals(Verdict.FINE, run(600, waiting = false).first)

    @Test
    fun standingStillIsStuck() {
        run(30, waiting = false)
        assertEquals(Verdict.STUCK to 7, run(60, waiting = true))
    }

    @Test
    fun oneShortStopIsFine() {
        run(30, waiting = false)
        assertEquals(Verdict.FINE, run(6, waiting = true).first)
        assertEquals(Verdict.FINE, run(300, waiting = false).first)
    }

    @Test
    fun stoppingAgainAndAgainIsNoticed() {
        run(30, waiting = false)
        repeat(2) {
            assertEquals(Verdict.FINE, run(5, waiting = true).first)
            assertEquals(Verdict.FINE, run(15, waiting = false).first)
        }
        assertEquals(Verdict.KEEPS_STOPPING, run(5, waiting = true).first)
    }

    @Test
    fun stopsFarApartDoNotAddUp() {
        run(30, waiting = false)
        repeat(6) { // each stop is short of stuck
            assertEquals(Verdict.FINE, run(5, waiting = true).first)
            assertEquals(Verdict.FINE, run(200, waiting = false).first)
        }
    }

    @Test
    fun waitingAfterASkipGetsLongerAndIsNoStop() {
        run(30, waiting = false)
        repeat(4) {
            position += 600_000
            assertEquals(Verdict.FINE, run(8, waiting = true).first)
            assertEquals(Verdict.FINE, run(10, waiting = false).first)
        }
        position -= 900_000
        assertEquals(Verdict.STUCK to 13, run(60, waiting = true))
    }

    @Test
    fun aPauseIsNoStop() {
        run(30, waiting = false)
        assertEquals(Verdict.FINE, run(600, waiting = true, active = false).first)
    }

    @Test
    fun theEndOfTheVideoIsLeftAlone() {
        position = 7_190_000L
        assertEquals(Verdict.FINE, run(60, waiting = true).first)
    }

    @Test
    fun anotherSourceStartsAfresh() {
        run(30, waiting = false)
        run(5, waiting = true)
        now += 1_000
        assertEquals(Verdict.FINE, look(waiting = true, url = "https://b/film"))
    }

    /** Plays [seconds] while what is loaded ahead changes by [perSecondMs]. */
    private fun melt(seconds: Int, from: Long, perSecondMs: Long): Pair<Verdict, Long> {
        var ahead = from
        repeat(seconds) {
            now += 1_000
            position += 1_000
            ahead = (ahead + perSecondMs).coerceAtLeast(500)
            val verdict = watch.look(now, Look("https://a/film", true, false, position, 7_200_000L, ahead))
            if (verdict != Verdict.FINE) return verdict to ahead
        }
        return Verdict.FINE to ahead
    }

    @Test
    fun aSourceThatRunsOutIsNoticedBeforeItStops() {
        val (verdict, ahead) = melt(100, 60_000, -950)
        assertEquals(Verdict.RUNNING_OUT, verdict)
        assertEquals("while there is time left", true, ahead > 9_000)
    }

    @Test
    fun aSmallButSteadyBufferIsFine() {
        assertEquals(Verdict.FINE, melt(300, 6_000, 0).first)
        assertEquals("slowly shrinking may still turn", Verdict.FINE, melt(20, 11_000, -300).first)
    }
}
