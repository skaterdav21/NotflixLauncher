package com.nuvio.tv.core.discover

import com.nuvio.tv.core.ratinglimit.RatingLimit
import com.nuvio.tv.core.ratinglimit.RatingLimitGate
import com.nuvio.tv.domain.model.DiscoverExclusions
import com.nuvio.tv.domain.model.DiscoverPick
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

class DiscoverCountryShelfTest {
    private val today = LocalDate.of(2026, 12, 6)

    private fun candidate(id: Int, popularity: Double, tv: Boolean = false, opened: String? = null) =
        DiscoverCountryCandidate(DiscoverPick(tmdbId = id, tv = tv, name = "Title $id", poster = "p$id"), popularity, opened)

    private fun list(count: Int, tv: Boolean = false) = (1..count).map { candidate(it, (100 - it).toDouble(), tv) }

    private fun keys(vararg ids: Int) = DiscoverExclusions(tmdbKeys = ids.map { "movie:$it" }.toSet())

    @Test
    fun `the Top 10 asks for subscription titles in the country from the last two years`() {
        val query = discoverCountryQuery(DiscoverCountryRow.TOP, "es", today, family = false)
        assertEquals("flatrate", query.monetization)
        assertEquals("ES", query.movie!!.watchRegion)
        assertEquals("ES", query.tv!!.watchRegion)
        assertEquals("2024-12-06", query.movie!!.releaseDateGte)
        assertEquals("2026-12-06", query.movie!!.releaseDateLte)
        assertEquals("2024-12-06", query.tv!!.releaseDateGte)
        assertTrue(query.tv!!.withoutGenres!!.split(',').containsAll(listOf("10763", "10764", "10766", "10767")))
        assertNull(query.movie!!.certificationCountry)
    }

    @Test
    fun `in cinemas asks for theatrical openings in the country over the last six weeks, films only`() {
        val query = discoverCountryQuery(DiscoverCountryRow.CINEMA, "AU", today, family = false)
        assertNull(query.tv)
        assertEquals("AU", query.region)
        assertEquals("2|3", query.releaseType)
        assertEquals("2026-10-25", query.openedFrom)
        assertEquals("2026-12-06", query.openedTo)
        assertNull(query.monetization)
    }

    @Test
    fun `made in uses the From country tune's own limits`() {
        val query = discoverCountryQuery(DiscoverCountryRow.MADE, "ES", today, family = false)
        val tune = DiscoverAnswers(tunes = setOf(DiscoverTune.FROM_COUNTRY)).slice(today, "ES")
        assertEquals(tune.movie, query.movie)
        assertEquals(tune.tv, query.tv)
        assertEquals("ES", query.movie!!.withOriginCountry)
        assertEquals("es", query.movie!!.withOriginalLanguage)
        assertEquals(20, query.movie!!.voteCountGte)
        assertEquals(5, query.tv!!.voteCountGte)
        assertEquals(6.0, query.movie!!.voteAverageGte!!, 0.0)
    }

    @Test
    fun `Family night and kids profiles ask every row for family ratings and no horror`() {
        DiscoverCountryRow.entries.forEach { row ->
            val query = discoverCountryQuery(row, "AU", today, family = true)
            listOfNotNull(query.movie, query.tv).forEach { f ->
                assertEquals(row.name, "AU", f.certificationCountry)
                assertTrue(row.name, f.withoutGenres!!.split(',').contains("27"))
            }
        }
        assertEquals("PG", discoverCountryQuery(DiscoverCountryRow.TOP, "AU", today, family = true).movie!!.certificationLte)
    }

    @Test
    fun `films and series are merged into one list by popularity, each title once`() {
        val movies = listOf(candidate(1, 50.0), candidate(2, 10.0))
        val series = listOf(candidate(3, 70.0, tv = true), candidate(4, 30.0, tv = true), candidate(1, 99.0))
        assertEquals(listOf("tv:3", "movie:1", "tv:4", "movie:2"), discoverCountryMerge(movies, series).map { it.pick.key })
    }

    @Test
    fun `the Top 10 keeps watched titles and marks them, other rows leave them out`() {
        val candidates = list(12)
        val watched = keys(2)
        val top = discoverCountryShown(DiscoverCountryRow.TOP, discoverCountryCandidates(DiscoverCountryRow.TOP, candidates, DiscoverExclusions(), watched), watched)
        assertEquals(10, top.size)
        assertEquals((1..10).toList(), top.map { it.rank })
        assertTrue(top[1].watched)
        assertFalse(top[0].watched)
        val made = discoverCountryCandidates(DiscoverCountryRow.MADE, candidates, DiscoverExclusions(), watched)
        assertFalse(made.any { it.pick.tmdbId == 2 })
    }

    @Test
    fun `the Top 10 still leaves out what the profile said never to show, and the ranks close up`() {
        val allowed = discoverCountryCandidates(DiscoverCountryRow.TOP, list(12), keys(1), DiscoverExclusions())
        val top = discoverCountryShown(DiscoverCountryRow.TOP, allowed, DiscoverExclusions())
        assertEquals(2, top.first().pick.tmdbId)
        assertEquals(1, top.first().rank)
    }

    @Test
    fun `a row with fewer than ten titles is hidden`() {
        DiscoverCountryRow.entries.forEach { row ->
            assertTrue(row.name, discoverCountryShown(row, list(9), DiscoverExclusions()).isEmpty())
            assertEquals(row.name, 10, discoverCountryShown(row, list(10), DiscoverExclusions()).size)
        }
    }

    @Test
    fun `cinema and made in rows hold up to twenty titles with no numbers, cinema keeps its dates`() {
        val films = (1..25).map { candidate(it, (100 - it).toDouble(), opened = "2026-11-2$it".take(10)) }
        val shown = discoverCountryShown(DiscoverCountryRow.CINEMA, films, DiscoverExclusions())
        assertEquals(DISCOVER_COUNTRY_ROW_MOST, shown.size)
        assertTrue(shown.all { it.rank == null && !it.watched })
        assertEquals(films.first().opened, shown.first().opened)
    }

    @Test
    fun `the opening day is the earliest theatrical date, digital releases do not count`() {
        val dates = listOf(4 to "2026-10-01T00:00:00.000Z", 3 to "2026-11-20T00:00:00.000Z", 2 to "2026-11-14T00:00:00.000Z", null to "2026-01-01")
        assertEquals("2026-11-14", discoverCountryOpened(dates))
        assertNull(discoverCountryOpened(listOf(4 to "2026-10-01", 5 to "2026-10-02")))
    }

    @Test
    fun `a kids profile's rating limit applies to every row before the threshold`() = runBlocking {
        val gate = mockk<RatingLimitGate>()
        coEvery { gate.keepFitting(any(), any<List<Any>>(), any(), any()) } answers {
            val idOf = arg<(Any) -> Pair<String, String>>(3)
            secondArg<List<Any>>().filter { idOf(it).first.removePrefix("tmdb:").toInt() % 2 == 0 }
        }
        val limit = DiscoverLimit(gate, RatingLimit.PG)
        DiscoverCountryRow.entries.forEach { row ->
            val shown = discoverCountryRowFor(row, list(30), DiscoverExclusions(), DiscoverExclusions(), DiscoverExclusions(), limit)
            assertTrue(row.name, shown.isNotEmpty())
            assertTrue(row.name, shown.all { it.pick.tmdbId % 2 == 0 })
            assertTrue(row.name, discoverCountryRowFor(row, list(18), DiscoverExclusions(), DiscoverExclusions(), DiscoverExclusions(), limit).isEmpty())
        }
        val top = discoverCountryRowFor(DiscoverCountryRow.TOP, list(30), DiscoverExclusions(), DiscoverExclusions(), DiscoverExclusions(), limit)
        assertEquals(listOf(2, 4, 6, 8, 10, 12, 14, 16, 18, 20), top.map { it.pick.tmdbId })
        assertEquals((1..10).toList(), top.map { it.rank })
    }

    @Test
    fun `without a limit a row is only Discover's leave-outs and its own rules`() = runBlocking {
        val shown = discoverCountryRowFor(DiscoverCountryRow.CINEMA, list(12), DiscoverExclusions(), keys(1, 2), DiscoverExclusions(), null)
        assertEquals(10, shown.size)
        assertEquals(3, shown.first().pick.tmdbId)
        assertTrue(discoverCountryRowFor(DiscoverCountryRow.CINEMA, list(12), DiscoverExclusions(), keys(1, 2, 3), DiscoverExclusions(), null).isEmpty())
    }

    @Test
    fun `rows are kept for a day per country, language and Family night`() {
        assertEquals("ES|es-ES|x", discoverCountryKey("es", "es-ES", false))
        assertEquals("ES|es-ES|f", discoverCountryKey("ES", "es-ES", true))
        assertTrue(discoverCountryKey("ES", "en-US", false) != discoverCountryKey("ES", "es-ES", false))
        val now = 10L * DISCOVER_COUNTRY_KEPT_MS
        assertTrue(discoverCountryKeptFresh(now - 1000, now))
        assertFalse(discoverCountryKeptFresh(now - DISCOVER_COUNTRY_KEPT_MS, now))
        assertFalse(discoverCountryKeptFresh(now + 1000, now))
    }

    @Test
    fun `the kept file holds rows one by one for the newest few keys, old rows included`() {
        val now = 10L * DISCOVER_COUNTRY_KEPT_MS
        var kept = emptyMap<String, DiscoverCountryKept>()
        kept = kept.withKeptRow("OLD", DiscoverCountryRow.TOP, DiscoverCountryKeptRow(now - 3 * DISCOVER_COUNTRY_KEPT_MS, list(10)))
        (1..3).forEach { kept = kept.withKeptRow("K$it", DiscoverCountryRow.TOP, DiscoverCountryKeptRow(now - it * 1000L, list(10))) }
        assertEquals(4, kept.size)
        assertTrue("OLD" in kept)
        kept = kept.withKeptRow("K1", DiscoverCountryRow.CINEMA, DiscoverCountryKeptRow(now, list(12)))
        assertEquals(setOf("top", "cinema"), kept.getValue("K1").rows.keys)
        kept = kept.withKeptRow("NEW", DiscoverCountryRow.MADE, DiscoverCountryKeptRow(now, list(10)))
        assertEquals(4, kept.size)
        assertFalse("OLD" in kept)
    }

    @Test
    fun `a row kept today is used, a failed row waits fifteen minutes before TMDB is asked again`() {
        val now = 10L * DISCOVER_COUNTRY_KEPT_MS
        assertEquals(DiscoverCountryFetch.KEPT, discoverCountryFetch(now - 1000, null, now))
        assertEquals(DiscoverCountryFetch.KEPT, discoverCountryFetch(now - 1000, now - 1000, now))
        assertEquals(DiscoverCountryFetch.ASK, discoverCountryFetch(null, null, now))
        assertEquals(DiscoverCountryFetch.ASK, discoverCountryFetch(now - DISCOVER_COUNTRY_KEPT_MS, null, now))
        assertEquals(DiscoverCountryFetch.WAIT, discoverCountryFetch(now - DISCOVER_COUNTRY_KEPT_MS, now - 60_000, now))
        assertEquals(DiscoverCountryFetch.WAIT, discoverCountryFetch(null, now - 60_000, now))
        assertEquals(DiscoverCountryFetch.ASK, discoverCountryFetch(null, now - DISCOVER_COUNTRY_RETRY_MS, now))
    }

    @Test
    fun `when TMDB cannot be reached the last kept copy is used whatever its age`() {
        val old = DiscoverCountryKeptRow(0L, list(12))
        assertEquals(list(12) to true, discoverCountryAfterAsk(null, old))
        assertEquals(emptyList<DiscoverCountryCandidate>() to true, discoverCountryAfterAsk(null, null))
        assertEquals(list(11) to false, discoverCountryAfterAsk(list(11), old))
    }

    @Test
    fun `a failure that leaves nothing keeps the rows on screen, an honest empty result clears them`() {
        val title = DiscoverCountryTitle(candidate(1, 1.0).pick, rank = 1)
        val shown = mapOf(DiscoverCountryRow.TOP to listOf(title))
        assertEquals(shown, discoverCountryNextRows(shown, "ES", DiscoverCountryShelfResult(emptyMap(), failed = true), "ES"))
        assertEquals(shown, discoverCountryNextRows(shown, "ES", null, "ES"))
        assertTrue(discoverCountryNextRows(shown, "ES", DiscoverCountryShelfResult(emptyMap(), failed = false), "ES").isEmpty())
        assertTrue(discoverCountryNextRows(shown, "ES", DiscoverCountryShelfResult(emptyMap(), failed = true), "PT").isEmpty())
        val next = mapOf(DiscoverCountryRow.MADE to listOf(title))
        assertEquals(next, discoverCountryNextRows(shown, "ES", DiscoverCountryShelfResult(next, failed = true), "ES"))
    }

    @Test
    fun `the country is the box's region from the system, not Nuvio's chosen language`() {
        val appLanguage = Locale.forLanguageTag("es-419")
        assertEquals("419", appLanguage.country)
        assertEquals("ES", discoverBoxRegion(Locale.forLanguageTag("es-ES")))
        assertEquals("PT", discoverBoxRegion(Locale.forLanguageTag("pt-PT")))
        assertEquals("AU", discoverBoxRegion(Locale.forLanguageTag("en-AU")))
        assertNull(discoverBoxRegion(appLanguage))
        assertNull(discoverBoxRegion(Locale.forLanguageTag("es")))
        assertNull(discoverBoxRegion(Locale("en", "1A")))
        assertNull(discoverBoxRegion(null))
    }
}
