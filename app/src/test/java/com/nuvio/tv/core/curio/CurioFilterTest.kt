package com.nuvio.tv.core.curio

import com.nuvio.tv.domain.model.CatalogDescriptor
import com.nuvio.tv.domain.model.CatalogExtra
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import org.junit.Assert.assertEquals
import org.junit.Test

class CurioFilterTest {

    private fun candidate(id: String, genres: List<String>, language: String? = "en") = CurioCandidate(
        MetaPreview(
            id = id,
            type = ContentType.MOVIE,
            name = id,
            poster = null,
            posterShape = PosterShape.POSTER,
            background = null,
            logo = null,
            description = null,
            releaseInfo = "2020",
            imdbRating = 7f,
            genres = genres,
            runtime = "90 min",
            ageRating = null,
            language = language,
            voteCount = null,
            popularity = null,
            rawReleaseDate = "2020-01-01",
        ),
        CurioKind.Movie,
    )

    private val pool = listOf(
        candidate("doc", listOf("Documentary")),
        candidate("anime", listOf("Animation", "Sci-Fi & Fantasy"), language = "ja"),
        candidate("cartoon", listOf("Animation", "Comedy"), language = "en"),
        candidate("drama", listOf("Drama")),
    )

    @Test
    fun `no filter keeps every title`() {
        assertEquals(pool.map { it.item.id }, filterByCurioFilter(pool, null).map { it.item.id })
    }

    @Test
    fun `documentary keeps only documentaries`() {
        assertEquals(listOf("doc"), filterByCurioFilter(pool, CurioFilter.Documentary).map { it.item.id })
    }

    @Test
    fun `anime keeps japanese animation and nothing else`() {
        assertEquals(listOf("anime"), filterByCurioFilter(pool, CurioFilter.Anime).map { it.item.id })
    }

    @Test
    fun `an anime-tagged title is anime whatever its language`() {
        val english = candidate("english-anime", listOf("Animation", "Anime"), language = "en")
        assertEquals(listOf("english-anime"), filterByCurioFilter(listOf(english), CurioFilter.Anime).map { it.item.id })
    }

    @Test
    fun `a catalogue that lists the wanted genre is asked for it, and one that does not is skipped`() {
        val listed = CatalogDescriptor(
            type = ContentType.SERIES,
            id = "c",
            name = "C",
            extra = listOf(CatalogExtra("genre", options = listOf("Action", "Anime"))),
        )
        val unlisted = listed.copy(extra = listOf(CatalogExtra("genre", options = listOf("Action"))))

        assertEquals("Anime", genreOptionFor(listed, "Anime"))
        assertEquals(null, genreOptionFor(unlisted, "Anime"))
        assertEquals(null, genreOptionFor(listed.copy(extra = emptyList()), "Anime"))
    }

    @Test
    fun `a fetched title takes the genre it was asked for, once`() {
        val item = candidate("doc", listOf("Drama")).item
        val tagged = item.withGenre("Documentary").withGenre("Documentary")

        assertEquals(listOf("Drama", "Documentary"), tagged.genres)
    }
}
