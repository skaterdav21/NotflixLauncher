package com.nuvio.tv.core.curio

import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The genre strip, and what choosing one does.
 *
 * Two rules worth pinning: the strip offers what this profile actually watches rather than a fixed
 * catalogue list, and choosing a genre restricts the shelf instead of merely leaning it.
 */
class CurioGenreStripTest {

    private fun seed(
        name: String,
        genres: Set<String>,
        recency: Int = 0,
        weight: Double = 1.0,
    ) = CurioSeed(
        id = name.lowercase(),
        name = name,
        kind = CurioKind.Movie,
        genres = genres,
        weight = weight,
        recency = recency,
    )

    private fun item(id: String, genres: List<String>) = MetaPreview(
        id = id,
        type = ContentType.MOVIE,
        name = "Title $id",
        poster = null,
        posterShape = PosterShape.POSTER,
        background = null,
        logo = null,
        description = null,
        releaseInfo = null,
        imdbRating = 8f,
        genres = genres,
    )

    @Test
    fun `the strip offers the genres this profile actually watches`() {
        val strip = curioGenreStrip(
            listOf(
                seed("A", setOf("horror"), recency = 0),
                seed("B", setOf("horror"), recency = 1),
                seed("C", setOf("western"), recency = 2),
            )
        )

        assertTrue("a watched genre is offered", "horror" in strip)
        assertTrue("a watched genre is offered", "western" in strip)
        assertTrue("an unwatched genre is not", "documentary" !in strip)
    }

    @Test
    fun `the most-watched genre comes first`() {
        // Two seeds carry horror; one carries western. Horror is watched more, so it leads even
        // though the western seed is more recent.
        val strip = curioGenreStrip(
            listOf(
                seed("A", setOf("western"), recency = 0, weight = 1.0),
                seed("B", setOf("horror"), recency = 0, weight = 1.0),
                seed("C", setOf("horror"), recency = 1, weight = 1.0),
            )
        )

        assertEquals("horror", strip.first())
    }

    @Test
    fun `a recent favourite counts for more than an old one`() {
        // Western is alone but recent; horror is shared between two older, weaker seeds.
        val strip = curioGenreStrip(
            listOf(
                seed("A", setOf("western"), recency = 0),
                seed("B", setOf("horror"), recency = 7),
                seed("C", setOf("horror"), recency = 8),
            )
        )

        assertEquals("a recent taste should lead", "western", strip.first())
    }

    @Test
    fun `no history offers no genres at all`() {
        assertTrue(curioGenreStrip(emptyList()).isEmpty())
    }

    @Test
    fun `the strip is capped so it stays usable with a remote`() {
        val seeds = (1..20).map { seed("S$it", setOf("genre$it"), recency = it) }

        assertEquals(CURIO_GENRE_STRIP_SIZE, curioGenreStrip(seeds).size)
    }

    @Test
    fun `choosing a genre restricts the shelf rather than reordering it`() {
        val candidates = listOf(
            CurioCandidate(item("h1", listOf("horror")), CurioKind.Movie),
            CurioCandidate(item("c1", listOf("comedy")), CurioKind.Movie),
        )

        val filtered = filterByGenre(candidates, "horror")

        assertEquals(listOf("h1"), filtered.map { it.item.id })
    }

    @Test
    fun `no genre chosen keeps everything`() {
        val candidates = listOf(
            CurioCandidate(item("h1", listOf("horror")), CurioKind.Movie),
            CurioCandidate(item("c1", listOf("comedy")), CurioKind.Movie),
        )

        assertEquals(2, filterByGenre(candidates, null).size)
    }

    @Test
    fun `a genre filter matches whatever the addon's casing`() {
        val candidates = listOf(
            CurioCandidate(item("h1", listOf("Horror")), CurioKind.Movie),
        )

        assertEquals(1, filterByGenre(candidates, "horror").size)
    }
}
