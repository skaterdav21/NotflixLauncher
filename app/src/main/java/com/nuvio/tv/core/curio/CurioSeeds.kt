package com.nuvio.tv.core.curio

import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.WatchProgress
import kotlin.math.ln1p

/**
 * Turns watch history into the taste anchors Curio ranks against.
 *
 * Two rules matter here:
 *
 * **A series is one seed, not one per episode.** Watching ten episodes of a show must not crowd
 * the other seven seeds out of the eight available; the show is the taste, the episode is not.
 *
 * **How it was watched decides how much it counts.** A finished series say much more about taste
 * than one that was abandoned after ten minutes, so the weight comes from completion and from the
 * profile's own reaction.
 */
internal object CurioSeeds {

    /**
     * Builds seeds from [history], newest first.
     *
     * Genres are left empty on purpose: they live in the catalog, not the history, so the caller
     * fills them in from the metadata it already loaded. A seed without them simply contributes
     * no affinity and no taste of its own.
     */
    fun build(
        history: List<WatchProgress>,
        reactions: CurioReactions = CurioReactions(),
        dismissed: Set<String> = emptySet(),
        limit: Int = CURIO_SEED_LIMIT,
        /** Episodes this profile has watched, per show, keyed by the lowercased content id. */
        episodesWatched: Map<String, Int> = emptyMap(),
    ): List<CurioSeed> =
        history
            .asSequence()
            .filter { it.contentId.isNotBlank() && it.name.isNotBlank() }
            .filterNot { it.curioSeedKey() in dismissed }
            .groupBy { it.curioSeedKey() }
            .mapNotNull { (key, entries) -> seedFor(key, entries, reactions, episodesWatched) }
            // The most recent taste leads, and the eight seeds come from the eight latest shows.
            // Deduplicated on kind and id: a film and a series can share an addon id, and they are
            // different tastes, so keying on the id alone would silently drop one of them.
            .sortedByDescending { it.lastWatched }
            .distinctBy { CurioDeckBuilder.keyFor(it.kind, it.id) }
            .take(limit)
            .mapIndexed { index, entry ->
                CurioSeed(
                    id = entry.id,
                    name = entry.name,
                    kind = entry.kind,
                    genres = emptySet(),
                    weight = entry.weight,
                    recency = index,
                )
            }

    /**
     * A series is seeded once, from its most recent episode, and judged by the whole show rather
     * than by that one episode.
     */
    private fun seedFor(
        key: String,
        entries: List<WatchProgress>,
        reactions: CurioReactions,
        episodesWatched: Map<String, Int>,
    ): SeedEntry? {
        val newest = entries.maxByOrNull { it.lastWatched } ?: return null
        val isSeries = entries.any { it.season != null && it.episode != null } ||
            newest.contentType.equals("series", ignoreCase = true)
        val completion = if (isSeries) {
            // A show counts as finished when its latest episode was finished; that is the only
            // signal the history carries, and it is the same rule Continue Watching uses.
            val base = if (newest.curioCountsAsFinished()) SERIES_FINISHED else seriesProgressWeight(entries)
            // How many episodes were watched says how much the profile stayed with the show. The
            // show is still one seed; this only sets how hard that one seed pulls.
            val contentId = key.substringAfter(':')
            val watchedEpisodes = maxOf(
                episodesWatched[contentId] ?: 0,
                entries.mapNotNullTo(HashSet<Pair<Int, Int>>()) { e -> e.season?.let { s -> e.episode?.let { s to it } } }.size,
            )
            base * episodeDepthWeight(watchedEpisodes)
        } else {
            when {
                newest.curioCountsAsFinished() -> MOVIE_FINISHED
                else -> progressWeight(newest.progressPercentage)
            }
        }
        val reactionWeight = when (key) {
            in reactions.loved -> LOVE_WEIGHT
            in reactions.liked -> LIKE_WEIGHT
            else -> 1.0
        }
        return SeedEntry(
            id = newest.contentId,
            name = newest.name,
            kind = if (isSeries) CurioKind.Series else CurioKind.Movie,
            weight = completion * reactionWeight,
            lastWatched = newest.lastWatched,
        )
    }

    /**
     * Whether Curio should treat this as watched to the end, for weighting a taste.
     *
     * The app's own completion mark is 90%, and credits usually begin before that, so someone who
     * leaves the moment the credits roll is recorded as unfinished. They did finish the film; they
     * simply did not sit through the names. Curio therefore counts anything past
     * [CURIO_FINISHED_FRACTION] as finished.
     *
     * This is Curio's own view only. Nothing is written back: the watch history, the watched
     * badges, Continue Watching and tracker sync all keep their existing behaviour, so a title
     * that was left during the credits still shows as unfinished everywhere it did before.
     */
    private fun WatchProgress.curioCountsAsFinished(): Boolean =
        isCompleted() || progressPercentage >= CURIO_FINISHED_FRACTION

    /**
     * How far through a show the profile is, from how many of its episodes were started.
     *
     * This is deliberately gentle: without an episode count there is no way to know how much of
     * the show is left, so a show with several episodes started counts as clearly enjoyed but is
     * not called finished.
     */
    private fun seriesProgressWeight(entries: List<WatchProgress>): Double {
        val started = entries.count { it.position > 0L || it.progressPercentage > 0f }
        val finished = entries.count { it.curioCountsAsFinished() }
        return when {
            finished >= SERIES_FINISHED_EPISODES -> SERIES_WELL_WATCHED
            started >= 2 -> SERIES_STARTED
            else -> progressWeight(entries.maxOfOrNull { it.progressPercentage } ?: 0f)
        }
    }

    /**
     * A multiplier from 0.85 (one episode) up to 1.25 (a long run), rising with the log of the count
     * so the first few episodes say the most and a binge does not swamp every other taste.
     */
    internal fun episodeDepthWeight(episodes: Int): Double {
        if (episodes <= 0) return 1.0
        val depth = ln1p(episodes.toDouble()) / ln1p(CURIO_EPISODE_SATURATION.toDouble())
        return EPISODE_DEPTH_FLOOR + (EPISODE_DEPTH_CEILING - EPISODE_DEPTH_FLOOR) * depth.coerceAtMost(1.0)
    }

    private fun progressWeight(fraction: Float): Double = when {
        fraction >= 0.5f -> 1.0
        fraction >= 0.1f -> 0.7
        fraction > 0f -> 0.5
        else -> 1.0
    }

    /** A film and a series are different seeds even when an addon gave them the same id. */
    private fun WatchProgress.curioSeedKey(): String {
        val kind = if (season != null || contentType.equals("series", ignoreCase = true)) "series" else "movie"
        return "$kind:${contentId.trim().lowercase()}"
    }

    private data class SeedEntry(
        val id: String,
        val name: String,
        val kind: CurioKind,
        val weight: Double,
        val lastWatched: Long,
    )
}

/** The kind a title belongs on. An anime is a series as far as the shelf is concerned. */
internal fun curioKindOf(type: ContentType): CurioKind? = when (type) {
    ContentType.MOVIE -> CurioKind.Movie
    ContentType.SERIES, ContentType.TV -> CurioKind.Series
    else -> null
}

private const val MOVIE_FINISHED = 1.3
private const val SERIES_FINISHED = 1.25
private const val SERIES_WELL_WATCHED = 1.1
private const val SERIES_STARTED = 0.9
private const val SERIES_FINISHED_EPISODES = 3
/** Episode count at which a show's depth weight stops rising. */
internal const val CURIO_EPISODE_SATURATION = 12
private const val EPISODE_DEPTH_FLOOR = 0.85
private const val EPISODE_DEPTH_CEILING = 1.25
/**
 * A deliberate rating counts for far more than an inferred one.
 *
 * Someone who taps "love it" has said so on purpose, where finishing a film is only evidence; the
 * gap between the two is what makes the row follow what they say rather than what they do.
 */
private const val LOVE_WEIGHT = 3.0
private const val LIKE_WEIGHT = 2.0

/**
 * Past this point a title counts as finished for Curio's weighting.
 *
 * Below the app's own 90% completion mark on purpose: credits start before the end, and leaving
 * as they roll is finishing the film. This does not change what the app records as watched.
 */
private const val CURIO_FINISHED_FRACTION = 0.88f
