package com.notflix.mobile.home

import com.notflix.mobile.age.AgeLevel
import com.nuvio.app.features.catalog.CatalogPage
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NotflixReviewHomeTest {
    @Test
    fun kidsPreviewSkipsEmptyPagesAndShowsOnlyVerifiedDistinctTitles() = runTest {
        fun series(id: String) = MetaPreview(id, "series", id)
        val requested = mutableListOf<Int>()
        var published = emptyList<MetaPreview>()
        loadKidsPreview(
            loadPage = { cursor ->
                requested += cursor
                val candidates = when (cursor) {
                    0 -> listOf(series("unknown"), series("older"))
                    2 -> listOf(series("one"), series("older"))
                    else -> listOf(series("one"), series("two"), series("unknown"))
                }
                val eligible = verifiedKidsItems(candidates) { item ->
                    when (item.id) {
                        "one", "two" -> AgeLevel.TP
                        "older" -> AgeLevel.A7
                        else -> null
                    }
                }
                CatalogPage(eligible, candidates.size, if (cursor < 3) cursor.coerceAtLeast(1) + 1 else null)
            },
            publish = { published = it },
        )
        assertEquals(listOf(0, 2, 3), requested)
        assertEquals(listOf("one", "two"), published.map { it.id })
        assertTrue(published.all { it.ageRating == "TP" })
    }

    @Test
    fun categoriesAreAvailableWhenHomeOnlyContainsTheNotflixCollection() {
        val folders = listOf(
            NotflixHomeCollection.folder("family", "Family", "movie", "top", "Family"),
            NotflixHomeCollection.folder("drama", "Drama", "series", "top", "Drama"),
            NotflixHomeCollection.folder("new", "New movies", "movie", "year", "2026"),
        )
        assertEquals(listOf("Drama", "Family"), NotflixHomeRules.genres(emptyList(), NotflixTypeFilter.ALL, folders))
        assertEquals(listOf("Drama"), NotflixHomeRules.genres(emptyList(), NotflixTypeFilter.SERIES, folders))
    }

    @Test
    fun kidsBillboardUsesDistinctMoviesAndSeriesWithArtwork() {
        val movie = MetaPreview("a", "movie", "One", poster = "poster")
        val series = MetaPreview("b", "series", "Two", banner = "banner")
        fun section(type: String, items: List<MetaPreview>) =
            HomeCatalogSection(type, type, "", "", CatalogTarget.Library(type, "test"), items)
        val rows = listOf(section("movie", listOf(movie, movie)), section("series", listOf(series)))
        val featured = NotflixHomeRules.kidsBillboardCandidates(rows)
        val slides = NotflixHomeRules.heroes(featured, rows, NotflixTypeFilter.ALL, null)
        assertEquals(listOf(movie, series), slides)
        assertTrue(NotflixHomeRules.billboardRotates(resumed = true, touching = false, count = slides.size))
    }

    @Test
    fun spanishAndEnglishHistoryUseOneCategory() {
        val item = MetaPreview("tt1", "movie", "Example", genres = listOf("History", "Historia"))
        assertEquals("History", notflixGenreKey("Historia"))
        assertEquals("Historia", notflixGenreLabel("History", "es"))
        assertEquals("History", notflixGenreLabel("Historia", "en"))
        assertTrue(NotflixHomeRules.matches(item, NotflixTypeFilter.ALL, "Historia"))
    }

    @Test
    fun recommendationsIncludeOlderMoviesAndRankAgreementAcrossSources() {
        val history = (1..11).map { id ->
            WatchProgressEntry(
                contentType = "movie", parentMetaId = "movie$id", parentMetaType = "movie", videoId = "movie$id",
                title = "Movie $id", lastPositionMs = 1L, durationMs = 2L, lastUpdatedEpochMs = id.toLong(),
            )
        }
        assertEquals(listOf("movie11", "movie9", "movie7", "movie5", "movie3", "movie1"),
            NotflixHomeRules.forYouAnchors(history).map { it.parentMetaId })
        val a = MetaPreview("a", "movie", "A")
        val b = MetaPreview("b", "movie", "B")
        val c = MetaPreview("c", "series", "C")
        assertEquals(listOf(b, a, c), NotflixHomeRules.forYouRecommendations(listOf(listOf(a, b), listOf(b, c))))
    }

    @Test
    fun oneDislikeDoesNotSinkAWholeGenre() {
        val drama = MetaPreview("d", "series", "D", genres = listOf("Drama"))
        val other = MetaPreview("o", "series", "O", genres = listOf("Comedy"))
        val related = MetaPreview("r", "series", "R", genres = listOf("Comedy"))
        val merged = NotflixHomeRules.forYouRecommendationsWeighted(
            sources = listOf(listOf(related, drama, other) to 1),
            dislikedIds = setOf("x"),
            dislikedRelatedKeys = setOf(related.stableKey()),
            dislikedGenres = mapOf("drama" to 1),
        )
        // Drama keeps its place; only the title related to the dislike goes to the end.
        assertEquals(listOf(drama, other, related), merged)
        val twice = NotflixHomeRules.forYouRecommendationsWeighted(
            sources = listOf(listOf(drama, other) to 1),
            dislikedGenres = mapOf("drama" to 2),
        )
        assertEquals(listOf(other, drama), twice)
    }
}
