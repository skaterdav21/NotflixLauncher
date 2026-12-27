@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.record

import androidx.compose.runtime.Composable
import com.nuvio.tv.R
import com.nuvio.tv.ui.util.datePattern
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.nuvio.tv.livetv.mui.muiScreenBackground
import com.nuvio.tv.livetv.mui.muiPageFrame

internal fun dateLabel(c: android.content.Context, ms: Long): String {
    val day = shortDayLabel(c, ms)
    return day + ", " + SimpleDateFormat(com.nuvio.tv.livetv.ui.LiveClock.timePattern(), Locale.getDefault()).format(Date(ms))
}

/** "Today", "Tomorrow", "Yesterday", the weekday within a week, else the date. */
internal fun shortDayLabel(c: android.content.Context, ms: Long): String {
    val diff = dayOffset(ms)
    return when {
        diff == 0L -> c.getString(R.string.iptv_recui_today)
        diff == 1L -> c.getString(R.string.iptv_recui_tomorrow)
        diff == -1L -> c.getString(R.string.iptv_recui_yesterday)
        diff in -6L..6L -> SimpleDateFormat("EEE", Locale.getDefault()).format(Date(ms))
        else -> SimpleDateFormat(datePattern("EEEdMMM"), Locale.getDefault()).format(Date(ms))
    }
}

/** Calendar days from today to [ms]: 0 today, 1 tomorrow, -1 yesterday. */
internal fun dayOffset(ms: Long): Long {
    val cal = java.util.Calendar.getInstance()
    fun dayIndex(t: Long): Long {
        cal.timeInMillis = t
        return cal.get(java.util.Calendar.YEAR) * 400L + cal.get(java.util.Calendar.DAY_OF_YEAR)
    }
    return dayIndex(ms) - dayIndex(System.currentTimeMillis())
}

internal fun durationLabel(c: android.content.Context, sec: Double): String {
    val m = (sec / 60).toInt()
    return if (m >= 60) c.getString(R.string.iptv_recui_duration_h, m / 60, m % 60) else c.getString(R.string.iptv_recui_minutes, m)
}

internal fun sizeLabel(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f GB", bytes / (1024.0 * 1024 * 1024))
    bytes >= 1024L * 1024 -> String.format(Locale.US, "%.0f MB", bytes / (1024.0 * 1024))
    else -> "${bytes / 1024} KB"
}

/** "8:30 PM" / "20:30" for a time of day in minutes after midnight. */
internal fun repeatTime(minuteOfDay: Int, use24h: Boolean): String {
    val c = java.util.Calendar.getInstance().apply {
        set(java.util.Calendar.HOUR_OF_DAY, minuteOfDay / 60); set(java.util.Calendar.MINUTE, minuteOfDay % 60)
    }
    return java.text.SimpleDateFormat(if (use24h) "HH:mm" else "h:mm a", java.util.Locale.getDefault()).format(c.time)
}

/** This page is drawn at the design's size, like the guide and Sports. */
@Composable
internal fun ModernWrap(content: @Composable () -> Unit) {
    com.nuvio.tv.livetv.mui.MuiTheme { com.nuvio.tv.livetv.mui.MuiScale { content() } }
}
