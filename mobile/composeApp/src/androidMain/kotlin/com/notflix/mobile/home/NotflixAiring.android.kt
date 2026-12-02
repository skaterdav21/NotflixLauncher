package com.notflix.mobile.home

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

internal actual fun notflixLocalEpochDay(epochMs: Long): Long =
    Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()

internal actual fun notflixWeekdayName(epochDay: Long, localeTag: String): String {
    val locale = Locale.forLanguageTag(localeTag)
    return LocalDate.ofEpochDay(epochDay).dayOfWeek.getDisplayName(TextStyle.FULL, locale)
        .replaceFirstChar { it.titlecase(locale) }
}

internal actual fun notflixLocalTime(epochMs: Long, localeTag: String): String =
    java.time.format.DateTimeFormatter.ofLocalizedTime(java.time.format.FormatStyle.SHORT)
        .withLocale(Locale.forLanguageTag(localeTag))
        .format(Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()))
