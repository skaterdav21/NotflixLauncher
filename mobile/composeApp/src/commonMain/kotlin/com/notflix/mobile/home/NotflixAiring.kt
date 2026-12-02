package com.notflix.mobile.home

import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.features.watchprogress.parseReleaseDateToEpochMs

/** Day number (days since 1970-01-01) of an instant in the device's time zone. */
internal expect fun notflixLocalEpochDay(epochMs: Long): Long

/** Full weekday name of a day number in the given language («lunes», «Monday»…). */
internal expect fun notflixWeekdayName(epochDay: Long, localeTag: String): String

internal enum class AiringDayLabel { TODAY, TOMORROW, WEEKDAY }

/** An upcoming episode inside the local 7-day window (the TV's `AiringEntry`). */
internal data class AiringEntry(
    val item: ContinueWatchingItem,
    val epochDay: Long,
    val releaseEpochMs: Long,
    val dayLabel: AiringDayLabel,
)

/**
 * The TV's `airingThisWeek`: next episodes of followed series not yet aired, from today to today + 7
 * (today included, day 8 left out) in the device's zone. Without a date it does not enter. Soonest
 * first, one per series, at most [limit].
 */
internal fun airingThisWeek(
    upcoming: List<ContinueWatchingItem>,
    nowEpochMs: Long,
    localDay: (Long) -> Long = ::notflixLocalEpochDay,
    limit: Int = 20,
): List<AiringEntry> {
    val today = localDay(nowEpochMs)
    val endExclusive = today + 7
    return upcoming.asSequence()
        .filter { it.isNextUp }
        .mapNotNull { item ->
            val release = parseReleaseDateToEpochMs(item.released)?.takeIf { it > nowEpochMs } ?: return@mapNotNull null
            val day = localDay(release)
            if (day < today || day >= endExclusive) return@mapNotNull null
            val label = when (day) {
                today -> AiringDayLabel.TODAY
                today + 1 -> AiringDayLabel.TOMORROW
                else -> AiringDayLabel.WEEKDAY
            }
            AiringEntry(item, day, release, label)
        }
        .sortedWith(compareBy<AiringEntry> { it.releaseEpochMs }.thenBy { it.item.parentMetaId })
        .distinctBy { it.item.parentMetaId }
        .take(limit)
        .toList()
}

/** Short local time of an instant in the given language («21:00», «9:00 PM»). */
internal expect fun notflixLocalTime(epochMs: Long, localeTag: String): String
