package com.nuvio.tv.core.curio

import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.WatchProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Building a shelf from what Home already has.
 *
 * The rules that matter to a viewer: nothing already watched comes back as a suggestion, a
 * profile with no history gets no shelf at all, and suggestions are drawn from the catalogs
 * already on screen rather than fetched again.
 */
class CurioDeckBuilderTest {

    private fun item(
        id: String,
        name: String,
        type: ContentType = ContentType.MOVIE,
        genres: List<String> = listOf("science fiction"),
        rating: Float? = 8.0f,
    ) = MetaPreview(
        id = id,
        type = type,
        name = name,
        poster = null,
        posterShape = PosterShape.POSTER,
        background = null,
        logo = null,
        description = null,
        releaseInfo = null,
        imdbRating = rating,
        genres = genres,
    )

    private fun row(vararg items: MetaPreview, type: ContentType = ContentType.MOVIE) = CatalogRow(
        addonId = "a",
        addonName = "Addon",
        addonBaseUrl = "https://example",
        catalogId = "c",
        catalogName = "Catalog",
        type = type,
        items = items.toList(),
    )

    private fun watched(id: String, genres: List<String> = listOf("science fiction")) =
        WatchProgress(
            contentId = id,
            contentType = "movie",
            name = "Watched $id",
            poster = null,
            backdrop = null,
            logo = null,
            videoId = "$id:0:0",
            season = null,
            episode = null,
            episodeTitle = null,
            position = 9_800L,
            duration = 10_000L,
            lastWatched = 1L,
        )

    @Test
    fun `no history means no shelf`() {
        val deck = CurioDeckBuilder.build(
            catalogRows = listOf(row(item("m1", "A"), item("m2", "B"), item("m3", "C"))),
            history = emptyList(),
        )

        assertTrue(deck.isEmpty)
    }

    @Test
    fun `no catalogs means no shelf`() {
        val deck = CurioDeckBuilder.build(
            catalogRows = emptyList(),
            history = listOf(watched("w1")),
        )

        assertTrue(deck.isEmpty)
    }

    @Test
    fun `a watched title is never suggested back`() {
        // The seed is itself in the catalog, which is the realistic case: it came from there.
        val seedItem = item("w1", "Watched w1")
        val deck = CurioDeckBuilder.build(
            catalogRows = listOf(
                row(
                    seedItem,
                    item("m1", "Pick one"),
                    item("m2", "Pick two"),
                    item("m3", "Pick three"),
                )
            ),
            history = listOf(watched("w1")),
            watchedKeys = setOf("movie:w1"),
        )

        val suggested = deck.movieRows.flatMap { row -> row.picks.map { it.item.id } }
        assertTrue("w1 is already watched", "w1" !in suggested)
    }

    @Test
    fun `a shelf is built from the catalogs already loaded`() {
        val deck = CurioDeckBuilder.build(
            catalogRows = listOf(
                row(
                    item("w1", "Seed"),
                    item("m1", "Pick one"),
                    item("m2", "Pick two", genres = listOf("science fiction", "drama")),
                    item("m3", "Pick three", genres = listOf("science fiction", "action")),
                )
            ),
            history = listOf(watched("w1")),
        )

        assertTrue("three picks is the minimum for a row", deck.movieRows.isNotEmpty())
    }

    @Test
    fun `a seed with no matching catalog entry contributes nothing`() {
        // The watched title is not in any catalog, so its genres cannot be known.
        val deck = CurioDeckBuilder.build(
            catalogRows = listOf(
                row(item("m1", "A"), item("m2", "B"), item("m3", "C")),
            ),
            history = listOf(watched("not-in-catalog")),
        )

        assertTrue("a seed without genres cannot rank anything", deck.isEmpty)
    }

    @Test
    fun `the rotation seed is the same all day and changes tomorrow`() {
        val today = CurioDeckBuilder.rotationSeed(1_700_000_000_000L)
        val laterToday = CurioDeckBuilder.rotationSeed(1_700_000_000_000L + 3_600_000L)
        val tomorrow = CurioDeckBuilder.rotationSeed(1_700_000_000_000L + 86_400_000L)

        assertEquals("the shelf must not move during the day", today, laterToday)
        assertTrue("it should change the next day", tomorrow != today)
    }

    @Test
    fun `a title key matches the form the reactions use`() {
        assertEquals("movie:tt1", CurioDeckBuilder.keyOf(item("tt1", "A")))
        assertEquals("series:tt2", CurioDeckBuilder.keyOf(item("tt2", "B", type = ContentType.SERIES)))
    }

    @Test
    fun `an unsupported type has no key and is never suggested`() {
        assertEquals(null, CurioDeckBuilder.keyOf(item("c1", "Channel", type = ContentType.CHANNEL)))
    }

    @Test
    fun `the same inputs give the same shelf`() {
        val catalogs = listOf(
            row(
                item("w1", "Seed"),
                item("m1", "One"),
                item("m2", "Two", genres = listOf("science fiction", "drama")),
                item("m3", "Three", genres = listOf("science fiction", "action")),
            )
        )
        val first = CurioDeckBuilder.build(catalogs, listOf(watched("w1")), rotationSeed = 42)
        val second = CurioDeckBuilder.build(catalogs, listOf(watched("w1")), rotationSeed = 42)

        assertEquals(
            first.movieRows.flatMap { r -> r.picks.map { it.item.id } },
            second.movieRows.flatMap { r -> r.picks.map { it.item.id } },
        )
        assertNotNull(first)
    }
}
