package com.notflix.mobile.personal

import kotlin.test.Test
import kotlin.test.assertEquals

class NotflixWatchLogTest {
    private fun entry(hour: Long, ms: Long, episode: Int? = 1, name: String = "Show") =
        NotflixWatchLogEntry(hour, "series", "tt1", 1, episode, ms, name)

    @Test
    fun onlyRealPlayingTimeCounts() {
        val clock = NotflixPlayingClock(maxGapMs = 5_000)
        clock.tick(playing = true, nowMs = 0)
        clock.tick(playing = true, nowMs = 1_000)
        clock.tick(playing = true, nowMs = 2_000)
        clock.tick(playing = false, nowMs = 3_000) // paused
        clock.tick(playing = true, nowMs = 61_000)
        clock.tick(playing = true, nowMs = 90_000) // stalled: the gap does not count
        clock.tick(playing = true, nowMs = 90_500)
        assertEquals(2_500L, clock.take())
        assertEquals(0L, clock.take())
    }

    @Test
    fun sameHourAndEpisodeAddUp() {
        var log = NotflixWatchLogFormat.add(emptyList(), entry(10, 60_000), 100)
        log = NotflixWatchLogFormat.add(log, entry(10, 30_000), 100)
        log = NotflixWatchLogFormat.add(log, entry(10, 5_000, episode = 2), 100)
        log = NotflixWatchLogFormat.add(log, entry(11, 1_000), 100)
        assertEquals(listOf(90_000L, 5_000L, 1_000L), log.map { it.playedMs })
    }

    @Test
    fun roundTripAndLimitKeepTheNewest() {
        val log = listOf(entry(5, 1_000, name = "A\tB"), NotflixWatchLogEntry(6, "movie", "tt2", null, null, 2_000, "Film"))
        val decoded = NotflixWatchLogFormat.decode(NotflixWatchLogFormat.encode(log))
        assertEquals(listOf(entry(5, 1_000, name = "A B"), log[1]), decoded)
        val trimmed = NotflixWatchLogFormat.add(decoded, entry(7, 1_000), maxEntries = 2)
        assertEquals(listOf(6L, 7L), trimmed.map { it.epochHour })
        assertEquals(emptyList(), NotflixWatchLogFormat.decode("garbage\nmore"))
    }
}
