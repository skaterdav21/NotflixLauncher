package com.notflix.mobile.home

import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.NSTimeZone
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.localTimeZone
import platform.Foundation.timeZoneForSecondsFromGMT

// Not compiled or run (no Mac available); mirrors the Android version.
internal actual fun notflixLocalEpochDay(epochMs: Long): Long {
    val date = NSDate.dateWithTimeIntervalSince1970(epochMs / 1_000.0)
    val offsetMs = NSTimeZone.localTimeZone.secondsFromGMTForDate(date) * 1_000L
    return (epochMs + offsetMs).floorDiv(86_400_000L)
}

internal actual fun notflixWeekdayName(epochDay: Long, localeTag: String): String {
    // Noon UTC of that day, read in UTC: always the same calendar day.
    val date = NSDate.dateWithTimeIntervalSince1970(epochDay * 86_400.0 + 43_200.0)
    val name = NSDateFormatter().apply {
        locale = NSLocale(localeIdentifier = localeTag)
        timeZone = NSTimeZone.timeZoneForSecondsFromGMT(0)
        dateFormat = "EEEE"
    }.stringFromDate(date)
    return name.replaceFirstChar { it.titlecase() }
}

internal actual fun notflixLocalTime(epochMs: Long, localeTag: String): String =
    NSDateFormatter().apply {
        locale = NSLocale(localeIdentifier = localeTag)
        timeZone = NSTimeZone.localTimeZone
        dateStyle = platform.Foundation.NSDateFormatterNoStyle
        timeStyle = platform.Foundation.NSDateFormatterShortStyle
    }.stringFromDate(NSDate.dateWithTimeIntervalSince1970(epochMs / 1_000.0))
