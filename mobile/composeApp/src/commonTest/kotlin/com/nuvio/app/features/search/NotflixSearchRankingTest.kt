package com.nuvio.app.features.search

import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.MetaPreview
import kotlin.test.Test
import kotlin.test.assertEquals

class NotflixSearchRankingTest {
    @Test
    fun seriesStartsNearTheTopForTheQueriesFromThePhone() {
        val breakingBad = MetaPreview("breaking-bad", "series", "Breaking Bad", popularity = 80.0)
        val series = section("series", MetaPreview("1", "series", "The Breaks"), breakingBad)
        val movies = section("movie", MetaPreview("2", "movie", "La saga Crepúsculo"), MetaPreview("3", "movie", "Break Free", popularity = 5.0))

        for (query in listOf("Break", "breaki", "BREAKING BAD")) {
            val ranked = rankNotflixSearchSections(listOf(movies, series), query)
            assertEquals("series", ranked.first().key)
            assertEquals(breakingBad, ranked.first().items.first())
        }
    }

    @Test
    fun aWholeTitleWinsAgainstAPopularPrefix() {
        val exact = MetaPreview("1", "movie", "Break", popularity = 1.0)
        val prefix = MetaPreview("2", "movie", "Breaking Point", popularity = 100.0)
        val results = rankNotflixSearchSections(listOf(section("movie", prefix, exact)), "break")
        assertEquals(listOf(exact, prefix), results.single().items)
    }

    private fun section(type: String, vararg items: MetaPreview) = HomeCatalogSection(
        type, type, "", "", CatalogTarget.Library(type, "search"), items.toList(),
    )
}
