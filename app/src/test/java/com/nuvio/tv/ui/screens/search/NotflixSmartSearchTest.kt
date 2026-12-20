package com.nuvio.tv.ui.screens.search

import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotflixSmartSearchTest {

    private fun item(id: String, name: String, rating: Float? = null, originalTitle: String? = null) = MetaPreview(
        id = id,
        type = ContentType.SERIES,
        name = name,
        poster = null,
        posterShape = PosterShape.POSTER,
        background = null,
        logo = null,
        description = null,
        releaseInfo = null,
        imdbRating = rating,
        genres = emptyList(),
        originalTitle = originalTitle
    )

    private fun row(key: String, vararg items: MetaPreview) = CatalogRow(
        addonId = key,
        addonName = key,
        addonBaseUrl = "https://addon.invalid",
        catalogId = key,
        catalogName = key,
        type = ContentType.SERIES,
        items = items.toList()
    )

    @Test
    fun punctuationMismatchStillRanksAsExactMatch() {
        assertEquals(0, smartTitleMatchRank("Desprotegida: El crimen de Pazos", "Desprotegida, el crimen de Pazos"))
        assertEquals(0, smartTitleMatchRank("Spider-Man: No Way Home", "spider man no way home"))
    }

    @Test
    fun subtitleQueryGeneratesCleanAndSegmentFallbacks() {
        val candidates = notflixSmartQueryCandidates("Desprotegida, el crimen de Pazos")
        assertTrue(candidates.contains("Desprotegida el crimen de Pazos"))
        assertTrue(candidates.contains("el crimen de Pazos"))
        assertTrue(candidates.contains("Desprotegida"))
        assertTrue(candidates.size <= 3)
    }

    @Test
    fun voiceSearchWithoutCommasStillGeneratesHelpfulFallbacks() {
        val candidates = notflixSmartQueryCandidates("desprotegida el crimen de pazos")
        assertTrue(candidates.contains("el crimen de pazos"))
        assertTrue(candidates.contains("desprotegida"))
    }

    @Test
    fun typoToleranceMatchesSingleAndDoubleCharMistakes() {
        assertEquals(4, smartTitleMatchRank("Desprotegida", "Desprotejida"))
        assertEquals(4, smartTitleMatchRank("Breaking Bad", "Braking Bad"))
        assertEquals(4, smartTitleMatchRank("El crimen de Pazos", "El crimen de Pasos"))
    }

    @Test
    fun subtitleTitleMatchesLongerUserQueryAndLeadsResults() {
        val tmdbRow = row(
            "notflix-tmdb-search",
            item("pazos", "El crimen de Pazos", rating = 7.1f, originalTitle = "El crimen de Pazos"),
            item("other", "Desprotegidos", rating = 7.8f, originalTitle = "Desprotegidos")
        )
        val addonRow = row(
            "cinemeta",
            item("old", "El crimen de Cuenca", rating = 8.1f)
        )

        val results = notflixSearchResults(listOf(addonRow, tmdbRow), "Desprotegida, el crimen de Pazos")
        assertEquals("pazos", results.first().id)
    }

    @Test
    fun partialPrefixPrefersCloserTmdbHitOverOlderHigherRatedMovie() {
        val tmdbRow = row(
            "notflix-tmdb-search",
            item("pazos", "El crimen de Pazos", rating = 6.9f, originalTitle = "El crimen de Pazos"),
            item("cuenca", "El crimen de Cuenca", rating = 7.9f, originalTitle = "El crimen de Cuenca")
        )
        val results = notflixSearchResults(listOf(tmdbRow), "el crimen de pa")
        assertEquals("pazos", results.first().id)
    }
}
