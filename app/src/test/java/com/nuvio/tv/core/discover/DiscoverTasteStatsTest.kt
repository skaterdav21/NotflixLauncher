package com.nuvio.tv.core.discover

import com.nuvio.tv.domain.model.WatchedItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

class DiscoverTasteStatsTest {
    private val now = LocalDateTime.of(2026, 12, 23, 20, 0).toInstant(ZoneOffset.UTC)
    private fun on(day: Int, month: Int = 12) = LocalDateTime.of(2026, month, day, 21, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
    private fun film(id: String, at: Long) = WatchedItem(contentId = id, contentType = "movie", title = id, season = null, episode = null, watchedAt = at)
    private fun episode(id: String, number: Int, at: Long) = WatchedItem(contentId = id, contentType = "series", title = id, season = 1, episode = number, watchedAt = at)
    private fun fact(id: String, vararg genres: Int, runtime: Int? = null) = DiscoverTasteTitle(id, genres = genres.toList(), runtime = runtime, poster = "p")
    private fun stats(watched: List<WatchedItem>, facts: List<DiscoverTasteTitle> = emptyList(), span: DiscoverStatsSpan = DiscoverStatsSpan.ALL) =
        discoverStats(watched, facts, emptyMap(), span, now, ZoneOffset.UTC, DayOfWeek.MONDAY)

    @Test
    fun `each episode counts once, and a show marked whole counts as a title only`() {
        val out = stats(
            listOf(
                episode("a", 1, on(1)), episode("a", 1, on(5)), episode("a", 2, on(2)), film("f", on(3)),
                WatchedItem(contentId = "whole", contentType = "series", title = "whole", season = null, episode = null, watchedAt = 0)
            )
        )
        assertEquals(3, out.titles)
        assertEquals(2, out.episodes)
        assertEquals(listOf("a" to 2), out.mostWatched.map { it.name to it.episodes })
    }

    @Test
    fun `an unknown length is the usual one for its kind`() {
        val watched = listOf(episode("a", 1, on(1)), episode("b", 1, on(1)), film("f", on(1)))
        assertEquals(40 * 2 to 110, stats(watched).let { it.showMinutes to it.filmMinutes })
        val known = stats(watched, listOf(fact("a", runtime = 20), fact("f", runtime = 90)))
        assertEquals(20 * 2 to 90, known.showMinutes to known.filmMinutes)
    }

    @Test
    fun `a span leaves out what is older and what has no date, the month stays whole`() {
        val watched = listOf(film("old", on(10, 11)), film("undated", 0), film("start", on(2)), film("monday", on(21)), film("today", on(23) - 7_200_000))
        assertEquals(5, stats(watched).titles)
        assertEquals(3, stats(watched, span = DiscoverStatsSpan.MONTH).titles)
        val week = stats(watched, span = DiscoverStatsSpan.WEEK)
        assertEquals(2, week.titles)
        assertEquals(3, week.month!!.activeDays)
        assertEquals(23, week.month!!.plays.size)
    }

    @Test
    fun `the busiest day is the one with the most finished on it`() {
        val month = stats(listOf(film("a", on(4)), film("b", on(9)), film("c", on(9)))).month!!
        assertEquals(LocalDate.of(2026, 12, 9), month.busiest)
        assertNull(stats(listOf(film("a", on(4, 11)))).month!!.busiest)
    }

    @Test
    fun `genres are ranked, the smaller ones go together and the percents make 100`() {
        val genres = listOf(35, 18, 80, 16, 27, 99, 37, 36)
        val watched = genres.flatMapIndexed { index, _ -> List(9 - index) { film("$index-$it", on(1)) } }
        val facts = genres.flatMapIndexed { index, genre -> List(9 - index) { fact("$index-$it", genre) } }
        val lines = stats(watched, facts).genres
        assertEquals(listOf(35, 18, 80, 16, 27, 99, null), lines.map { it.genre })
        assertEquals(100, lines.sumOf { it.percent })
        assertEquals(5, lines.last().titles)
        assertEquals(4, lines.first().examples.size)
    }

    @Test
    fun `nothing watched gives nothing to show`() {
        val out = stats(emptyList())
        assertEquals(0, out.titles)
        assertEquals(0, out.minutes)
        assertEquals(emptyList<DiscoverStatsGenre>(), out.genres)
    }
}
