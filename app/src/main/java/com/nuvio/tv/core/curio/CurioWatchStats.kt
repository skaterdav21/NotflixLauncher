package com.nuvio.tv.core.curio

import com.nuvio.tv.domain.model.WatchProgress

/** A genre's slice of the Taste DNA: how many watched titles carry it, and its share of every genre tag. */
data class CurioGenreShare(
    val genre: String,
    val titles: Int,
    val share: Float,
)

/**
 * What the Watch stats page shows about this profile's viewing.
 *
 * It is worked out from the profile's own watch history, so it is per profile like the rest of Curio.
 * Watch time is how far each title was played, which is an approximation: a title watched twice counts once.
 */
data class CurioWatchStats(
    val movieWatchedMs: Long,
    val seriesWatchedMs: Long,
    /** Films and shows with enough of them played to count as watched. */
    val titlesWatched: Int,
    /** Distinct episodes watched across every show. */
    val episodesWatched: Int,
    /** The largest genres, biggest first. Every other genre is folded into [othersShare]. */
    val genres: List<CurioGenreShare>,
    val othersShare: Float,
    /** Watched titles whose genres are known from the catalogues Curio can see. */
    val titlesWithGenres: Int,
    val xp: Long,
    val level: Int,
) {
    val totalWatchedMs: Long get() = movieWatchedMs + seriesWatchedMs

    /** Share of watch time that went to films, from 0 to 1. */
    val movieShare: Float
        get() = if (totalWatchedMs <= 0L) 0f else movieWatchedMs.toFloat() / totalWatchedMs

    /** Share of watch time that went to series, from 0 to 1. */
    val seriesShare: Float
        get() = if (totalWatchedMs <= 0L) 0f else seriesWatchedMs.toFloat() / totalWatchedMs

    /** Total XP needed to reach the current level, and to reach the next one. */
    val levelFloorXp: Long get() = CurioLevels.xpToReach(level)
    val nextLevelXp: Long get() = CurioLevels.xpToReach(level + 1)

    /** How far through the current level the XP is, from 0 to 1. */
    val levelProgress: Float
        get() {
            val span = nextLevelXp - levelFloorXp
            return if (span <= 0L) 0f else ((xp - levelFloorXp).toFloat() / span).coerceIn(0f, 1f)
        }
}

/**
 * XP and levels. Watching earns XP, and each level costs more than the one before, so early levels come
 * quickly and later ones take a longer run of viewing.
 */
internal object CurioLevels {
    /** Every minute played is worth one XP. */
    const val XP_PER_MINUTE = 1L

    /** Each finished film or episode adds this much on top of its minutes. */
    const val XP_PER_FINISHED_TITLE = 25L

    /** Total XP needed to reach [level]. Level 1 needs none, and each level costs 200 more than the last. */
    fun xpToReach(level: Int): Long = if (level <= 1) 0L else 100L * (level - 1) * level

    /** The level the given XP has reached. */
    fun levelFor(xp: Long): Int {
        var level = 1
        while (xpToReach(level + 1) <= xp) level++
        return level
    }
}

/**
 * The levels at which a new title is unlocked, lowest first. A profile holds the title of the highest
 * level it has reached. The UI keeps one name for each of these, so the two lists must stay the same length.
 */
internal val CURIO_LEVEL_TITLE_STARTS: List<Int> = listOf(1, 3, 5, 10, 15, 20, 30, 40, 50)

/** Index into [CURIO_LEVEL_TITLE_STARTS] of the title held at [level]. */
internal fun curioLevelTitleIndex(level: Int): Int =
    CURIO_LEVEL_TITLE_STARTS.indexOfLast { level >= it }.coerceAtLeast(0)

/** A title counts as watched once this much of it has played. This is the same bar Curio uses for taste. */
internal const val CURIO_STATS_WATCHED_FRACTION = 0.8f

/** How many genres get their own slice before the rest are folded into Others. */
private const val CURIO_STATS_GENRE_SLICES = 7

/**
 * Builds the stats page from a profile's watch history.
 *
 * [genresById] maps a lowercased content id to its genres, taken from the catalogues already loaded. A
 * title with no entry there still counts toward watch time and XP, but it has no genre to add to the Taste DNA.
 */
internal fun buildCurioWatchStats(
    progress: List<WatchProgress>,
    genresById: Map<String, List<String>>,
): CurioWatchStats {
    val movieMs = progress.filterNot { it.isSeriesEntry() }.sumOf { it.playedMs() }
    val seriesMs = progress.filter { it.isSeriesEntry() }.sumOf { it.playedMs() }

    val watched = progress.filter { it.progressPercentage >= CURIO_STATS_WATCHED_FRACTION }
    val watchedTitles = watched.groupBy { it.titleKey() }
    val episodesWatched = watched
        .filter { it.isSeriesEntry() }
        .mapTo(HashSet()) { Triple(it.contentId.trim().lowercase(), it.season, it.episode) }
        .size

    // Each watched title adds one to every genre it carries, so a film that is both drama and comedy counts for both.
    val tags = HashMap<String, Int>()
    var titlesWithGenres = 0
    for (key in watchedTitles.keys) {
        val genres = genresById[key.substringAfter(':')].orEmpty()
            .map(::normalizeGenre)
            .filter { it.isNotBlank() }
            .distinct()
        if (genres.isEmpty()) continue
        titlesWithGenres++
        for (genre in genres) tags[genre] = (tags[genre] ?: 0) + 1
    }
    val totalTags = tags.values.sum()
    val ranked = tags.entries.sortedWith(
        compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }
    )
    val top = if (totalTags == 0) emptyList<CurioGenreShare>() else ranked
        .take(CURIO_STATS_GENRE_SLICES)
        .map { (genre, titles) -> CurioGenreShare(genre = genre, titles = titles, share = titles.toFloat() / totalTags) }
    val othersShare = if (totalTags == 0) 0f else (1f - top.sumOf { it.share.toDouble() }.toFloat()).coerceAtLeast(0f)

    val minutes = (movieMs + seriesMs) / 60_000L
    val xp = minutes * CurioLevels.XP_PER_MINUTE + watched.size.toLong() * CurioLevels.XP_PER_FINISHED_TITLE

    return CurioWatchStats(
        movieWatchedMs = movieMs,
        seriesWatchedMs = seriesMs,
        titlesWatched = watchedTitles.size,
        episodesWatched = episodesWatched,
        genres = top,
        othersShare = othersShare,
        titlesWithGenres = titlesWithGenres,
        xp = xp,
        level = CurioLevels.levelFor(xp),
    )
}

/** A short label for how a viewing leans, shown as a chip beside the Taste DNA. */
internal enum class CurioTrait { Balanced, FilmFan, SeriesDevotee, BingeReady, WideTaste }

/** The traits this viewing earns, most telling first. At most three are shown, so the chips fit on one row. */
internal fun curioTraitsOf(stats: CurioWatchStats): List<CurioTrait> = buildList {
    if (stats.totalWatchedMs > 0L) {
        when {
            stats.movieShare >= 0.7f -> add(CurioTrait.FilmFan)
            stats.seriesShare >= 0.7f -> add(CurioTrait.SeriesDevotee)
            stats.movieShare in 0.35f..0.65f -> add(CurioTrait.Balanced)
        }
    }
    if (stats.episodesWatched >= 10) add(CurioTrait.BingeReady)
    if (stats.genres.size >= 5) add(CurioTrait.WideTaste)
}.take(3)

/** The genre spelling the Taste DNA groups by. Matches how localizedGenreLabel reads a genre, so "Sci-Fi" and "sci fi" are one slice. */
internal fun normalizeGenre(genre: String): String = genre.lowercase().trim().replace("-", " ")

private fun WatchProgress.isSeriesEntry(): Boolean =
    season != null || contentType.equals("series", ignoreCase = true)

/**
 * How long was played, in ms. Progress synced from another service can arrive with no position but a
 * percentage, so the percentage of the duration is used when the position is missing.
 */
private fun WatchProgress.playedMs(): Long {
    if (position > 0L) return position
    return (progressPercentage * duration.coerceAtLeast(0L)).toLong()
}

private fun WatchProgress.titleKey(): String =
    "${if (isSeriesEntry()) "series" else "movie"}:${contentId.trim().lowercase()}"
