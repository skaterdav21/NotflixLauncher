package com.nuvio.tv.core.discover

import com.nuvio.tv.domain.model.DiscoverRatingEntry
import com.nuvio.tv.domain.model.WatchedItem
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale
import kotlin.math.roundToInt

private const val STATS_GENRES = 6
const val DISCOVER_STATS_GENRE_TITLES = 4
private const val STATS_MOST_WATCHED = 4

/** Used until a title of the same kind with a known length has been watched: TMDB leaves many shows' length out. */
private const val USUAL_EPISODE_MINUTES = 40
private const val USUAL_FILM_MINUTES = 110

/** How far back Your Stats counts. */
enum class DiscoverStatsSpan { ALL, MONTH, WEEK }

data class DiscoverStatsTitle(val id: String, val type: String, val name: String, val poster: String?, val backdrop: String?, val episodes: Int)

/** One line of the genre list. [genre] is null for every smaller genre taken together. */
data class DiscoverStatsGenre(val genre: Int?, val titles: Int, val share: Float, val percent: Int, val examples: List<DiscoverStatsTitle>)

/** What was finished on each day of the month [first] starts, up to [today]. */
data class DiscoverStatsMonth(val first: LocalDate, val today: LocalDate, val weekStart: DayOfWeek, val plays: List<Int>) {
    val activeDays: Int get() = plays.count { it > 0 }
    val busiest: LocalDate? get() = plays.max().takeIf { it > 0 }?.let { first.plusDays(plays.indexOf(it).toLong()) }
}

data class DiscoverStats(
    val titles: Int = 0,
    val episodes: Int = 0,
    val showMinutes: Int = 0,
    val filmMinutes: Int = 0,
    val genres: List<DiscoverStatsGenre> = emptyList(),
    val mostWatched: List<DiscoverStatsTitle> = emptyList(),
    val decades: List<DiscoverTasteBar> = emptyList(),
    val countries: List<DiscoverTasteBar> = emptyList(),
    val month: DiscoverStatsMonth? = null
) {
    val minutes: Int get() = showMinutes + filmMinutes
}

private fun WatchedItem.isFilm() = contentType.trim().lowercase() == "movie"

/**
 * Your Stats, from the watch history and the facts already looked up. Each episode counts once however often it was
 * seen, as the history keeps only the last time. The month always covers this month, whatever the [span].
 */
fun discoverStats(
    watched: List<WatchedItem>,
    facts: List<DiscoverTasteTitle>,
    ratings: Map<String, DiscoverRatingEntry>,
    span: DiscoverStatsSpan,
    now: Instant = Instant.now(),
    zone: ZoneId = ZoneId.systemDefault(),
    weekStart: DayOfWeek = WeekFields.of(Locale.getDefault()).firstDayOfWeek
): DiscoverStats {
    val today = now.atZone(zone).toLocalDate()
    val history = watched.filter { it.contentId.isNotBlank() }.sortedByDescending { it.watchedAt }
        .distinctBy { Triple(it.contentId, it.season, it.episode) }
    val from = when (span) {
        DiscoverStatsSpan.ALL -> null
        DiscoverStatsSpan.MONTH -> today.withDayOfMonth(1)
        DiscoverStatsSpan.WEEK -> today.with(TemporalAdjusters.previousOrSame(weekStart))
    }?.atStartOfDay(zone)?.toInstant()?.toEpochMilli()
    val counted = if (from == null) history else history.filter { it.watchedAt >= from }
    val known = facts.associateBy { it.contentId }
    val byTitle = counted.groupBy { it.contentId }

    val titles = byTitle.map { (id, items) ->
        val fact = known[id]
        DiscoverStatsTitle(
            id = id,
            type = if (items.first().isFilm()) "movie" else "series",
            name = items.first().title.ifBlank { fact?.name.orEmpty() },
            poster = items.firstNotNullOfOrNull { it.poster } ?: fact?.poster,
            backdrop = fact?.backdrop,
            episodes = if (items.first().isFilm()) 0 else items.count { it.episode != null }
        )
    }
    val (films, shows) = titles.partition { it.type == "movie" }
    fun usual(of: List<DiscoverStatsTitle>, otherwise: Int) =
        of.mapNotNull { known[it.id]?.runtime?.takeIf { minutes -> minutes > 0 } }.takeIf { it.isNotEmpty() }?.average()?.roundToInt() ?: otherwise
    fun length(title: DiscoverStatsTitle, usual: Int) = known[title.id]?.runtime?.takeIf { it > 0 } ?: usual
    val usualEpisode = usual(shows, USUAL_EPISODE_MINUTES)
    val usualFilm = usual(films, USUAL_FILM_MINUTES)

    val inSpan = facts.filter { it.contentId in byTitle }
    val bars = discoverTasteSummary(inSpan, ratings)
    return DiscoverStats(
        titles = titles.size,
        episodes = shows.sumOf { it.episodes },
        showMinutes = shows.sumOf { it.episodes * length(it, usualEpisode) },
        filmMinutes = films.sumOf { length(it, usualFilm) },
        genres = genreLines(titles, known),
        mostWatched = shows.filter { it.episodes > 0 && it.name.isNotBlank() }.sortedByDescending { it.episodes }.take(STATS_MOST_WATCHED),
        decades = bars.decades,
        countries = bars.countries,
        month = monthOf(history, today, zone, weekStart)
    )
}

/** Every title counts once for each of its genres; the shares are of all those counts together, so they add up to 100. */
private fun genreLines(titles: List<DiscoverStatsTitle>, known: Map<String, DiscoverTasteTitle>): List<DiscoverStatsGenre> {
    val byGenre = LinkedHashMap<Int, MutableList<DiscoverStatsTitle>>()
    titles.forEach { title ->
        known[title.id]?.genres.orEmpty().distinct()
            .filter { (DiscoverSlices.byId("genre_$it")?.titleRes ?: 0) != 0 }
            .forEach { byGenre.getOrPut(it) { mutableListOf() } += title }
    }
    val all = byGenre.values.sumOf { it.size }.takeIf { it > 0 } ?: return emptyList()
    fun line(genre: Int?, of: List<DiscoverStatsTitle>, tags: Int, percent: Int) =
        DiscoverStatsGenre(genre, of.size, tags.toFloat() / all, percent, of.filter { it.poster != null }.take(DISCOVER_STATS_GENRE_TITLES))
    val ranked = byGenre.entries.sortedByDescending { it.value.size }
    // One genre left over is shown by its own name.
    val shown = if (ranked.size <= STATS_GENRES + 1) ranked else ranked.take(STATS_GENRES)
    val lines = shown.map { (genre, of) -> line(genre, of, of.size, (of.size * 100f / all).roundToInt()) }
    val rest = ranked.drop(shown.size)
    if (rest.isEmpty()) return lines
    return lines + line(null, rest.flatMap { it.value }.distinctBy { it.id }, rest.sumOf { it.value.size }, (100 - lines.sumOf { it.percent }).coerceAtLeast(0))
}

private fun monthOf(history: List<WatchedItem>, today: LocalDate, zone: ZoneId, weekStart: DayOfWeek): DiscoverStatsMonth {
    val first = today.withDayOfMonth(1)
    val plays = IntArray(today.dayOfMonth)
    history.forEach { item ->
        val day = Instant.ofEpochMilli(item.watchedAt).atZone(zone).toLocalDate()
        if (day in first..today) plays[day.dayOfMonth - 1]++
    }
    return DiscoverStatsMonth(first, today, weekStart, plays.toList())
}
