package com.nuvio.tv.ui.util

import java.util.Formatter
import java.time.ZoneOffset
import java.time.LocalDate
import android.text.format.DateUtils
import android.content.Context
import android.text.format.DateFormat
import java.util.Locale

/**
 * The pattern for a date written the way [locale]'s region writes it: "EEEdMMM" is "Thu, Dec 24" in the US and
 * "Thu 24 Dec" in the UK. [parts] says what is in it (EEE or EEEE, d, MMM or MMMM, y); the order and the commas are the
 * region's. For SimpleDateFormat and DateTimeFormatter. A date with a day and a month always goes through this, never
 * through a pattern typed into a page.
 */
internal fun datePattern(parts: String, locale: Locale = Locale.getDefault()): String {
    val known: String? = DateFormat.getBestDateTimePattern(locale, parts)
    return known?.ifBlank { null } ?: Regex("(.)\\1*").findAll(parts).joinToString(" ") { if (it.value == "y") "yyyy" else it.value }
}

/** "December 21 – 27", or "Dec 28 – Jan 3" across two months: from [start] to [end], as the region writes it. [short]: always "Dec". */
internal fun dateRange(context: Context, start: LocalDate, end: LocalDate, short: Boolean = false): String {
    fun noon(day: LocalDate) = day.atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
    val month = if (short || start.month != end.month) DateUtils.FORMAT_ABBREV_MONTH else 0
    return DateUtils.formatDateRange(
        context, Formatter(StringBuilder(), Locale.getDefault()), noon(start), noon(end),
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_NO_YEAR or month, "UTC",
    ).toString()
}
