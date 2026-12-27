package com.nuvio.tv.livetv.calendar

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.nuvio.tv.livetv.ui.formatClock
import java.time.LocalDate

/** "S2 · E5 · Tonight 10:00 PM · FX". */
internal fun entryLine(e: CalendarEntry, use24h: Boolean, c: android.content.Context): String = listOfNotNull(
    e.episodeCode,
    e.league,
    dayWord(c, e.day, LocalDate.now()) + (e.airMs?.takeIf { !e.streaming }?.let { " " + formatClock(it, use24h) } ?: ""),
    e.guide?.channelName ?: e.network
).joinToString(" · ")
