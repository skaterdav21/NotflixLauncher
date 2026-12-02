package com.notflix.mobile.calendar

import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The TV's calendar rules (`CalendarRepository`). */
class NotflixCalendarTest {
    @Test fun impossible_dates_are_rejected_instead_of_rolling_into_the_next_month() {
        listOf("2026-02-29", "2024-02-30", "2026-04-31", "1900-02-29", "2026-00-10", "2026-01-00")
            .forEach { assertNull(epochDayOf(it), it) }
        assertEquals(epochDayOf("2024-03-01")!! - 1, epochDayOf("2024-02-29"))
        assertEquals(epochDayOf("2000-03-01")!! - 1, epochDayOf("2000-02-29"))
    }

    private val utcDay: (Long) -> Long = { it.floorDiv(86_400_000L) }
    private val today = 20_774L // 2026-11-17

    private fun next(id: String, released: String?, nextUp: Boolean = true) = ContinueWatchingItem(
        parentMetaId = id, parentMetaType = "series", videoId = id, title = "Show $id", subtitle = "", imageUrl = null,
        seasonNumber = 2, episodeNumber = 3, released = released, isNextUp = nextUp,
        resumePositionMs = 0, durationMs = 0, progressFraction = 0f,
    )

    @Test
    fun iso_dates_become_day_numbers() {
        assertEquals(0L, epochDayOf("1970-01-01"))
        assertEquals(today, epochDayOf("2026-11-17"))
        assertNull(epochDayOf("2026-11-17T10:00:00Z"))
    }

    @Test
    fun a_date_without_time_stays_its_day_and_an_instant_keeps_its_time() {
        val dateOnly = next("a", "2026-11-18").toCalendarEntry(utcDay)!!
        assertEquals(today + 1, dateOnly.epochDay)
        assertNull(dateOnly.airEpochMs)
        val timed = next("b", "2026-11-19T21:00:00Z").toCalendarEntry(utcDay)!!
        assertEquals(today + 2, timed.epochDay)
        assertEquals(1_795_122_000_000L, timed.airEpochMs)
        assertNull(next("c", null).toCalendarEntry(utcDay))
        assertNull(next("d", "2026-11-18", nextUp = false).toCalendarEntry(utcDay))
    }

    @Test
    fun days_group_inside_the_thirty_day_window_by_time_then_name() {
        val entries = listOf(
            next("late", "2026-11-18T22:00:00Z"), next("b", "2026-11-18"), next("a", "2026-11-18"),
            next("past", "2026-11-16"), next("far", "2026-12-17"), next("edge", "2026-12-16"),
        ).mapNotNull { it.toCalendarEntry(utcDay) }
        val days = groupByLocalDay(entries, today)
        assertEquals(listOf(today + 1, today + 29), days.map { it.epochDay })
        assertEquals(listOf("a", "b", "late"), days.first().entries.map { it.contentId })
    }
}
