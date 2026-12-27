package com.nuvio.tv.livetv.calendar

import com.nuvio.tv.ui.components.skinCard
import com.nuvio.tv.R
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.nuvio.tv.ui.util.datePattern
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import android.content.Context

@OptIn(ExperimentalFoundationApi::class)

internal fun whenOf(e: CalendarEntry): Long =
    calendarWhenOf(e, ZoneId.systemDefault())

internal fun dayWord(c: android.content.Context, day: LocalDate, today: LocalDate): String = when (ChronoUnit.DAYS.between(today, day)) {
    0L -> c.getString(R.string.iptv_calendar_day_today)
    1L -> c.getString(R.string.iptv_calendar_day_tomorrow)
    -1L -> c.getString(R.string.iptv_calendar_day_yesterday)
    in 2L..6L -> day.format(DateTimeFormatter.ofPattern("EEEE"))
    else -> day.format(DateTimeFormatter.ofPattern(datePattern("EEEMMMd")))
}

/** Whether it has a show or movie page to open (shows TVmaze alone knows, like many news shows, don't). */
internal fun hasPage(e: CalendarEntry): Boolean = !e.contentId.startsWith("tvmaze:")
