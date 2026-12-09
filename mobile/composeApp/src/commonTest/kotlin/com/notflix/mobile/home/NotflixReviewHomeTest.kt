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
    fun billboardFillsUpToSixFromTheTop10WhenCatalogsOnlyHaveDebridFolders() {
        val featured = listOf(MetaPreview("tt1", "movie", "One", poster = "p"), MetaPreview("tt2", "movie", "Two", poster = "p"))
        val debrid = HomeCatalogSection(
            "rd", "Debrid", "", "", CatalogTarget.Library("other", "test"),
            listOf(MetaPreview("realdebrid:Downloads", "other", "Downloads", poster = "p")),
        )
        val top10 = (3..8).map { MetaPreview("tt$it", "movie", "T$it", poster = "p") }
        val slides = NotflixHomeRules.heroes(featured, listOf(debrid), NotflixTypeFilter.ALL, null, fallback = top10)
        assertEquals(listOf("tt1", "tt2", "tt3", "tt4", "tt5", "tt6"), slides.map { it.id })
        val sameTitleOtherId = listOf(MetaPreview("tmdb:1", "movie", "One", poster = "p")) + top10
        val noRepeat = NotflixHomeRules.heroes(featured, listOf(debrid), NotflixTypeFilter.ALL, null, fallback = sameTitleOtherId)
        assertEquals(listOf("tt1", "tt2", "tt3", "tt4", "tt5", "tt6"), noRepeat.map { it.id })
        // Same film under its English name, same TMDB logo at another size.
        val withLogo = listOf(MetaPreview("tt1", "movie", "Uno", poster = "p", logo = "https://image.tmdb.org/t/p/w500/abc123.png"))
        val englishName = listOf(MetaPreview("tmdb:9", "movie", "One (EN)", poster = "q", logo = "https://image.tmdb.org/t/p/original/abc123.png"))
        val logoRepeat = NotflixHomeRules.heroes(withLogo, emptyList(), NotflixTypeFilter.ALL, null, fallback = englishName + top10)
        assertEquals(listOf("tt1", "tt3", "tt4", "tt5", "tt6", "tt7"), logoRepeat.map { it.id })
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
    fun myListIsALighterForYouSignal() {
        val watched = listOf("w1", "w2", "w3").map { MetaPreview(it, "movie", it) }
        val listed = listOf("l1", "l2", "l3").map { MetaPreview(it, "movie", it) }
        val merged = NotflixHomeRules.forYouRecommendationsWeighted(listOf(
            watched to NotflixHomeRules.FOR_YOU_WEIGHT_WATCHED, listed to NotflixHomeRules.FOR_YOU_WEIGHT_MY_LIST,
        ))
        assertEquals(listOf("w1", "l1", "w2", "l2", "w3", "l3"), merged.map { it.id })
        // My List gives only its two newest titles as anchors, after history.
        val library = (1..5).map { MetaPreview("lib$it", "movie", "L$it") }
        val history = listOf(WatchProgressEntry(contentType = "movie", parentMetaId = "seen", parentMetaType = "movie",
            videoId = "seen", title = "S", lastPositionMs = 1L, durationMs = 2L, lastUpdatedEpochMs = 1L))
        assertEquals(listOf("seen", "lib1", "lib2"), NotflixHomeRules.forYouProfileAnchors(history, library).map { it.second })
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
