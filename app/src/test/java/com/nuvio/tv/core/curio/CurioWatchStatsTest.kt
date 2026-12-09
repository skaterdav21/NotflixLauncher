package com.nuvio.tv.core.curio

import com.nuvio.tv.domain.model.WatchProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CurioWatchStatsTest {

    private val duration = 7_200_000L

    /** A film or an episode played to [fraction] of a two-hour runtime. */
    private fun entry(
        id: String,
        fraction: Float,
        season: Int? = null,
        episode: Int? = null,
    ) = WatchProgress(
        contentId = id,
        contentType = if (season == null) "movie" else "series",
        name = id,
        poster = null,
        backdrop = null,
        logo = null,
        videoId = "$id:${season ?: 0}:${episode ?: 0}",
        season = season,
        episode = episode,
        episodeTitle = null,
        // Rounded, so 0.9 of two hours is exactly 6,480,000 ms rather than a float's 6,479,999.
        position = Math.round(duration * fraction.toDouble()),
        duration = duration,
        lastWatched = 1L,
    )

    @Test
    fun `no history means no watch time, no genres and level one`() {
        val stats = buildCurioWatchStats(emptyList(), emptyMap())

        assertEquals(0L, stats.totalWatchedMs)
        assertEquals(0, stats.titlesWatched)
        assertTrue(stats.genres.isEmpty())
        assertEquals(0L, stats.xp)
        assertEquals(1, stats.level)
    }

    @Test
    fun `films and series are split in the balance by the time played`() {
        val stats = buildCurioWatchStats(
            progress = listOf(entry("m1", 0.9f), entry("s1", 0.5f, season = 1, episode = 1)),
            genresById = emptyMap(),
        )

        assertEquals(6_480_000L, stats.movieWatchedMs)
        assertEquals(3_600_000L, stats.seriesWatchedMs)
        assertEquals((6_480_000f / 10_080_000f).toDouble(), stats.movieShare.toDouble(), 0.001)
    }

    @Test
    fun `a title only started is not counted as watched, but its time still is`() {
        val stats = buildCurioWatchStats(listOf(entry("m1", 0.3f)), emptyMap())

        assertEquals(0, stats.titlesWatched)
        assertEquals(2_160_000L, stats.totalWatchedMs)
    }

    @Test
    fun `a show is one title however many episodes, and each episode is counted once`() {
        val stats = buildCurioWatchStats(
            progress = listOf(
                entry("s1", 0.9f, season = 1, episode = 1),
                entry("s1", 0.9f, season = 1, episode = 2),
                entry("s1", 0.5f, season = 1, episode = 3),
            ),
            genresById = emptyMap(),
        )

        assertEquals(1, stats.titlesWatched)
        assertEquals(2, stats.episodesWatched)
    }

    @Test
    fun `genres are shared out among the watched titles that carry them`() {
        val stats = buildCurioWatchStats(
            progress = listOf(entry("m1", 0.9f), entry("m2", 0.9f), entry("m3", 0.9f)),
            genresById = mapOf(
                "m1" to listOf("Drama", "Comedy"),
                "m2" to listOf("Drama"),
                // m3 has no known genres, so it adds to watch time but not to the Taste DNA.
            ),
        )

        assertEquals(listOf("drama", "comedy"), stats.genres.map { it.genre })
        assertEquals((2f / 3f).toDouble(), stats.genres[0].share.toDouble(), 0.001)
        assertEquals((1f / 3f).toDouble(), stats.genres[1].share.toDouble(), 0.001)
        assertEquals(2, stats.titlesWithGenres)
        assertEquals(0f, stats.othersShare, 0.001f)
    }

    @Test
    fun `genres past the seventh are folded into others`() {
        val progress = (1..8).map { entry("t$it", 0.9f) }
        val genresById = (1..8).associate { "t$it" to listOf("Genre $it") }

        val stats = buildCurioWatchStats(progress, genresById)

        assertEquals(7, stats.genres.size)
        assertEquals(0.125, stats.othersShare.toDouble(), 0.001)
    }

    @Test
    fun `a genre is normalised so Sci-Fi and sci fi are one slice`() {
        val stats = buildCurioWatchStats(
            progress = listOf(entry("m1", 0.9f), entry("m2", 0.9f)),
            genresById = mapOf("m1" to listOf("Sci-Fi"), "m2" to listOf("sci fi")),
        )

        assertEquals(listOf("sci fi"), stats.genres.map { it.genre })
        assertEquals(2, stats.genres[0].titles)
    }

    @Test
    fun `xp is a minute per minute played plus a bonus for each finished title`() {
        // One film at 90% of a two-hour runtime is 108 minutes, plus the finished-title bonus.
        val stats = buildCurioWatchStats(listOf(entry("m1", 0.9f)), emptyMap())

        assertEquals(133L, stats.xp)
        assertEquals(1, stats.level)
    }

    @Test
    fun `enough xp reaches the next level and shows how far through it you are`() {
        // Two full films: 2 x (120 minutes + 25 bonus) = 290 XP, which is past the 200 XP that level two needs.
        val stats = buildCurioWatchStats(
            progress = listOf(entry("m1", 1f), entry("m2", 1f)),
            genresById = emptyMap(),
        )

        assertEquals(290L, stats.xp)
        assertEquals(2, stats.level)
        assertEquals(200L, stats.levelFloorXp)
        assertEquals(600L, stats.nextLevelXp)
        assertEquals((90f / 400f).toDouble(), stats.levelProgress.toDouble(), 0.001)
    }

    @Test
    fun `each level costs more XP than the one before`() {
        assertEquals(0L, CurioLevels.xpToReach(1))
        assertEquals(200L, CurioLevels.xpToReach(2))
        assertEquals(600L, CurioLevels.xpToReach(3))
        assertEquals(1200L, CurioLevels.xpToReach(4))
        assertEquals(1, CurioLevels.levelFor(0L))
        assertEquals(1, CurioLevels.levelFor(199L))
        assertEquals(2, CurioLevels.levelFor(200L))
        assertEquals(2, CurioLevels.levelFor(599L))
        assertEquals(3, CurioLevels.levelFor(600L))
    }

    @Test
    fun `a film-heavy viewing is a film fan, and an even split is balanced`() {
        val films = buildCurioWatchStats(listOf(entry("m1", 0.9f), entry("m2", 0.9f), entry("m3", 0.9f)), emptyMap())
        val even = buildCurioWatchStats(
            listOf(entry("m1", 0.9f), entry("s1", 0.9f, season = 1, episode = 1)),
            emptyMap(),
        )

        assertEquals(listOf(CurioTrait.FilmFan), curioTraitsOf(films))
        assertEquals(listOf(CurioTrait.Balanced), curioTraitsOf(even))
    }

    @Test
    fun `ten or more episodes make a binge-ready viewer`() {
        val episodes = (1..10).map { entry("s1", 0.9f, season = 1, episode = it) }
        val stats = buildCurioWatchStats(episodes, emptyMap())

        assertTrue(curioTraitsOf(stats).contains(CurioTrait.BingeReady))
    }

    @Test
    fun `no viewing earns no traits`() {
        assertTrue(curioTraitsOf(buildCurioWatchStats(emptyList(), emptyMap())).isEmpty())
    }

    @Test
    fun `the title held is the one for the highest level reached`() {
        assertEquals(0, curioLevelTitleIndex(1))
        assertEquals(0, curioLevelTitleIndex(2))
        assertEquals(1, curioLevelTitleIndex(3))
        assertEquals(3, curioLevelTitleIndex(14))
        assertEquals(4, curioLevelTitleIndex(15))
        assertEquals(8, curioLevelTitleIndex(50))
        assertEquals(8, curioLevelTitleIndex(99))
        assertEquals(9, CURIO_LEVEL_TITLE_STARTS.size)
    }
}
