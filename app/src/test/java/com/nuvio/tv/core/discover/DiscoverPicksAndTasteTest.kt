package com.nuvio.tv.core.discover

import com.nuvio.tv.domain.model.DiscoverExclusions
import com.nuvio.tv.domain.model.DiscoverPick
import com.nuvio.tv.domain.model.DiscoverPool
import com.nuvio.tv.domain.model.DiscoverProfile
import com.nuvio.tv.domain.model.DiscoverRating
import com.nuvio.tv.domain.model.DiscoverRatingEntry
import com.nuvio.tv.domain.model.DiscoverTitle
import com.nuvio.tv.domain.model.WatchedItem
import com.nuvio.tv.ui.screens.discover.discoverEpisodeFits
import com.nuvio.tv.ui.screens.discover.discoverShapingTitles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscoverPicksAndTasteTest {
    private fun pick(id: Int, rating: Float = 7f, votes: Int = 10000, seed: String? = null, genres: List<Int> = emptyList()) =
        DiscoverPick(tmdbId = id, tv = false, name = "T$id", rating = rating, votes = votes, seedName = seed, genres = genres)

    private fun entry(id: String, rating: DiscoverRating, at: Long = 0, poster: String? = null) =
        DiscoverRatingEntry(DiscoverTitle(id, "movie", id, poster), rating, at)

    private fun watched(id: String, at: Long, type: String = "movie", poster: String? = null) =
        WatchedItem(contentId = id, contentType = type, title = id, season = null, episode = null, watchedAt = at, poster = poster)

    @Test
    fun `the reason says only what is known, shared picks first`() {
        assertEquals(DiscoverWhy.SuitsEveryone, discoverWhy(pick(1, seed = "Ted"), null, suitsEveryone = true))
        assertEquals(DiscoverWhy.Close("Ted"), discoverWhy(pick(1, seed = "Ted"), DiscoverPickDetail(ended = true)))
        assertEquals(DiscoverWhy.Finished, discoverWhy(pick(1), DiscoverPickDetail(ended = true)))
        assertEquals(DiscoverWhy.Gem, discoverWhy(pick(1, 8f, 1000), null))
        assertEquals(DiscoverWhy.WellRated, discoverWhy(pick(1, 7.2f), null))
        assertEquals(DiscoverWhy.New, discoverWhy(pick(1, 5f), null))
        assertEquals(DiscoverWhy.New, discoverWhy(DiscoverPick(tmdbId = 1, tv = false, name = "x"), null))
    }

    @Test
    fun `a well known series is not called little seen`() {
        val series = DiscoverPick(tmdbId = 2, tv = true, name = "S", rating = 7.9f, votes = 3000)
        assertEquals(DiscoverWhy.WellRated, discoverWhy(series, null))
        assertEquals(DiscoverWhy.Gem, discoverWhy(series.copy(votes = DISCOVER_GEM_MAX_VOTES_TV), null))
        assertEquals(DiscoverWhy.Gem, discoverWhy(pick(1, 7.9f, 3000), null))
    }

    @Test
    fun `a long show does not count as a quick episode`() {
        assertFalse(discoverEpisodeFits(DiscoverPickDetail(minutes = 42)))
        assertTrue(discoverEpisodeFits(DiscoverPickDetail(minutes = 22)))
        assertTrue(discoverEpisodeFits(DiscoverPickDetail(minutes = null)))
        assertTrue(discoverEpisodeFits(null))
    }

    @Test
    fun `ordering keeps out what must never be offered`() {
        val out = discoverOrderPicks(
            listOf(pick(1), pick(2), pick(3, genres = listOf(27)), pick(2)),
            null,
            DiscoverExclusions(tmdbKeys = setOf("movie:1"), genres = setOf(27)),
            1L
        )
        assertEquals(listOf("movie:2"), out.map { it.key })
    }

    @Test
    fun `titles from the profile's pool come first and carry their seed`() {
        val pool = DiscoverPool(picked = listOf(pick(9, seed = "Parks")))
        repeat(20) { seed ->
            val out = discoverOrderPicks(listOf(pick(1, 9f), pick(2, 9f), pick(9)), pool, DiscoverExclusions(), seed.toLong())
            assertEquals(9, out.first().tmdbId)
            assertEquals("Parks", out.first().seedName)
        }
    }

    @Test
    fun `a title in the profile's own language and genres comes before one in neither`() {
        val pool = DiscoverPool(picked = (10..19).map { pick(it, genres = listOf(18)).copy(language = "ko") })
        repeat(20) { seed ->
            val out = discoverOrderPicks(
                listOf(pick(1, genres = listOf(35)).copy(language = "en"), pick(2, genres = listOf(18)).copy(language = "ko")),
                pool, DiscoverExclusions(), seed.toLong()
            )
            assertEquals(2, out.first().tmdbId)
        }
    }

    @Test
    fun `any row can be put in taste order, and without picks it keeps its own order`() {
        data class Item(val id: Int, val genres: List<Int>, val language: String)
        val pool = DiscoverPool(picked = (10..19).map { pick(it, genres = listOf(18)).copy(language = "ja") })
        val items = listOf(Item(1, listOf(28), "en"), Item(2, listOf(18), "ja"))
        val ordered = discoverOrderByTaste(items, pool, 3L, { "movie:${it.id}" }, { it.genres }, { it.language }, { 7f })
        assertEquals(listOf(2, 1), ordered.map { it.id })
        assertEquals(items, discoverOrderByTaste(items, null, 3L, { "movie:${it.id}" }, { it.genres }, { it.language }, { 7f }))
    }

    @Test
    fun `the same seed gives the same order, another usually differs`() {
        val list = (1..30).map { pick(it) }
        val a = discoverOrderPicks(list, null, DiscoverExclusions(), 5L).map { it.tmdbId }
        assertEquals(a, discoverOrderPicks(list, null, DiscoverExclusions(), 5L).map { it.tmdbId })
        assertFalse(a == discoverOrderPicks(list, null, DiscoverExclusions(), 6L).map { it.tmdbId })
    }

    @Test
    fun `anything anyone in the room has seen stays out`() {
        val other = DiscoverGroupMember(null, DiscoverExclusions(tmdbKeys = setOf("movie:1")))
        val out = discoverOrderPicks(listOf(pick(1), pick(2)), null, DiscoverExclusions(), 1L, listOf(other))
        assertEquals(listOf("movie:2"), out.map { it.key })
    }

    @Test
    fun `with two people a title counts by whoever it suits least`() {
        val mine = DiscoverPool(picked = listOf(pick(9)))
        val theirs = DiscoverGroupMember(DiscoverPool(picked = listOf(pick(8), pick(7))), DiscoverExclusions())
        val both = DiscoverGroupMember(DiscoverPool(picked = listOf(pick(7))), DiscoverExclusions())
        val mineAndBoth = DiscoverPool(picked = listOf(pick(9), pick(7)))
        repeat(20) { seed ->
            val out = discoverOrderPicks(listOf(pick(9), pick(8), pick(7)), mineAndBoth, DiscoverExclusions(), seed.toLong(), listOf(both))
            assertEquals(7, out.first().tmdbId)
        }
        repeat(20) { seed ->
            val out = discoverOrderPicks(listOf(pick(9), pick(8)), mine, DiscoverExclusions(), seed.toLong(), listOf(theirs))
            assertEquals(2, out.size)
        }
    }

    @Test
    fun `bars are shares of the top value, loved counts more, not for me not at all`() {
        val titles = listOf(
            DiscoverTasteTitle("a", genres = listOf(18), decade = 2010, countries = listOf("US")),
            DiscoverTasteTitle("b", genres = listOf(35), decade = 2020, countries = listOf("GB")),
            DiscoverTasteTitle("c", genres = listOf(27), decade = 1980, countries = listOf("FR"))
        )
        val s = discoverTasteSummary(titles, mapOf("a" to entry("a", DiscoverRating.LOVE), "c" to entry("c", DiscoverRating.NOT_FOR_ME)))
        assertEquals(listOf("18", "35"), s.genres.map { it.key })
        assertEquals(1f, s.genres[0].share, 0.001f)
        assertEquals(1f / 3f, s.genres[1].share, 0.001f)
        assertFalse(s.decades.any { it.key == "1980" })
    }

    @Test
    fun `decades run oldest to newest and name the two biggest`() {
        val titles = listOf(2020, 2020, 2020, 1990, 1990, 1970).mapIndexed { i, d -> DiscoverTasteTitle("t$i", decade = d) }
        val s = discoverTasteSummary(titles, emptyMap())
        assertEquals(listOf("1970", "1990", "2020"), s.decades.map { it.key })
        assertEquals(listOf("1990", "2020"), s.topDecades)
    }

    @Test
    fun `directors and actors come apart, each with its own limit`() {
        val cast = (1..20).map { DiscoverTastePerson(it, "A$it") }
        val crew = (101..120).map { DiscoverTastePerson(it, "D$it", crew = true) }
        val titles = (1..3).map { DiscoverTasteTitle("t$it", people = cast + crew) }
        val s = discoverTasteSummary(titles, emptyMap())
        assertEquals(12, s.directors.size)
        assertTrue(s.directors.all { it.crew })
        assertEquals(12, s.actors.size)
        assertFalse(s.actors.any { it.crew })
    }

    @Test
    fun `a person needs two titles, and one title never counts them twice`() {
        val p = DiscoverTastePerson(1, "Denis", crew = true)
        val once = listOf(DiscoverTasteTitle("a", people = listOf(p, p)))
        assertTrue(discoverTasteSummary(once, emptyMap()).directors.isEmpty())
        val twice = listOf(DiscoverTasteTitle("a", people = listOf(p)), DiscoverTasteTitle("b", people = listOf(p)))
        assertEquals(listOf(p), discoverTasteSummary(twice, emptyMap()).directors)
    }

    @Test
    fun `no history gives an empty page`() {
        assertTrue(discoverTasteSummary(emptyList(), emptyMap()).isEmpty)
    }

    @Test
    fun `thumbs count on top of the latest titles, and a disliked title is looked up too`() {
        val many = (1..500).map { watched("w$it", it.toLong()) }
        val targets = discoverTasteTargets(many, listOf(entry("r1", DiscoverRating.LOVE), entry("w500", DiscoverRating.NOT_FOR_ME)))
        assertEquals(DISCOVER_TASTE_TITLES + 1, targets.size)
        assertEquals("w500", targets.first().first)
        assertTrue(targets.any { it.first == "r1" })
        assertTrue(targets.any { it.first == "w500" })
    }

    @Test
    fun `a rewatched title counts once and series are not films`() {
        val t = discoverTasteTargets(listOf(watched("s", 1, "series"), watched("s", 2, "series"), watched("m", 3)), emptyList())
        assertEquals(listOf("m" to false, "s" to true), t)
    }

    @Test
    fun `nudge picks the best known title not rated or skipped`() {
        val pool = DiscoverPool(picked = listOf(pick(1, votes = 100), pick(2, votes = 5000), pick(3, votes = 9000)))
        assertEquals(3, discoverNudge(pool, DiscoverProfile(), emptySet())?.tmdbId)
        assertEquals(2, discoverNudge(pool, DiscoverProfile(), setOf("movie:3"))?.tmdbId)
        val rated = DiscoverProfile(ratings = mapOf("tmdb:3" to entry("tmdb:3", DiscoverRating.LIKE)))
        assertEquals(2, discoverNudge(pool, rated, emptySet())?.tmdbId)
        assertNull(discoverNudge(null, DiscoverProfile(), emptySet()))
    }

    @Test
    fun `a title rated under another id is not asked about again`() {
        val pool = DiscoverPool(picked = listOf(pick(3, votes = 9000), pick(2, votes = 5000)))
        val rated = DiscoverProfile(ratings = mapOf("tt1" to DiscoverRatingEntry(DiscoverTitle("tt1", "movie", "T3"), DiscoverRating.LIKE, 0)))
        assertEquals(2, discoverNudge(pool, rated, emptySet())?.tmdbId)
    }

    @Test
    fun `titles shaping the picks lead with thumbs and need a poster`() {
        val profile = DiscoverProfile(ratings = mapOf("a" to entry("a", DiscoverRating.LOVE, poster = "p")))
        val list = discoverShapingTitles(listOf(watched("b", 1, poster = "q"), watched("c", 2)), profile)
        assertEquals(listOf("a", "b"), list.map { it.id })
        assertEquals(DiscoverRating.LOVE, list[0].rating)
        assertNull(list[1].rating)
    }

    @Test
    fun `titles rank by how much was watched and the thumb given`() {
        fun episodes(id: String, count: Int) = (1..count).map { com.nuvio.tv.domain.model.WatchedItem(id, "series", id, 1, it, it.toLong(), "p") }
        val history = episodes("short", 2) + episodes("long", 40) + episodes("loved", 6) + episodes("disliked", 90)
        val profile = DiscoverProfile(ratings = mapOf(
            "loved" to entry("loved", DiscoverRating.LOVE),
            "disliked" to entry("disliked", DiscoverRating.NOT_FOR_ME)
        ))
        assertEquals(listOf("loved", "long", "short"), discoverShapingTitles(history, profile).map { it.id })
    }

    @Test
    fun `people rank by watches and a disliked title pulls them down`() {
        val star = DiscoverTastePerson(1, "Star")
        val other = DiscoverTastePerson(2, "Other")
        val titles = listOf(
            DiscoverTasteTitle("a", people = listOf(star, other)),
            DiscoverTasteTitle("b", people = listOf(star, other)),
            DiscoverTasteTitle("c", people = listOf(star))
        )
        assertEquals(listOf(star, other), discoverTasteSummary(titles, emptyMap(), watches = mapOf("a" to 30)).actors)
        val disliked = mapOf("c" to entry("c", DiscoverRating.NOT_FOR_ME))
        assertEquals("the penalty keeps a disliked star below", other, discoverTasteSummary(titles, disliked, watches = mapOf("a" to 1, "b" to 1)).actors.first())
    }

    @Test
    fun `a failed lookup rests before it is tried again`() {
        val now = 1_000_000_000L
        val failed = DiscoverTasteTitle("a", failedAt = now)
        assertFalse(failed.needsLookUp(now + 1000))
        assertTrue(failed.needsLookUp(now + DISCOVER_FAILED_RETRY_MS))
        assertTrue((null as DiscoverTasteTitle?).needsLookUp(now))
    }

    @Test
    fun `not for me counts at once over an older list`() {
        fun rated(id: String, name: String, rating: DiscoverRating) = id to DiscoverRatingEntry(DiscoverTitle(id, "movie", name), rating, 1)
        val profile = DiscoverProfile(ratings = mapOf(
            rated("tmdb:5", "Moon", DiscoverRating.NOT_FOR_ME),
            rated("tmdb:6", "Sun", DiscoverRating.LOVE)
        ))
        val now = com.nuvio.tv.domain.model.DiscoverExclusions().withNotForMe(profile)
        assertTrue(now.blocks(DiscoverPick(5, false, "Another name")))
        assertTrue(now.blocks(DiscoverPick(7, false, "Moon")))
        assertFalse(now.blocks(DiscoverPick(6, false, "Sun")))
    }

    @Test
    fun `shaping tiles use the backdrop already known for a title`() {
        val profile = DiscoverProfile(ratings = mapOf("a" to entry("a", DiscoverRating.LOVE, poster = "p")))
        val list = discoverShapingTitles(listOf(watched("b", 1, poster = "q")), profile, mapOf("a" to "wide"))
        assertEquals("wide", list.single { it.id == "a" }.backdrop)
        assertNull(list.single { it.id == "b" }.backdrop)
    }
}
