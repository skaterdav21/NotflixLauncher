package com.notflix.mobile.trailers

import com.nuvio.app.features.home.MetaPreview
import kotlin.test.Test
import kotlin.test.assertEquals

class NotflixTrailerFeedTest {
    private fun preview(id: String, type: String = "movie") = MetaPreview(id = id, type = type, name = id, poster = null)

    @Test
    fun topTitlesTakeTurnsThenTrendsWithoutRepeatsHiddenOrNonTmdbTitles() {
        val order = NotflixTrailerFeed.order(
            topMovies = listOf(preview("tmdb:1"), preview("tmdb:2"), preview("tmdb:3")),
            topSeries = listOf(preview("tmdb:10", "series")),
            trending = listOf(preview("tmdb:2"), preview("tt99"), preview("tmdb:4"), preview("tmdb:5")),
            isHidden = { it.id == "tmdb:5" },
        )
        assertEquals(listOf("tmdb:1", "tmdb:10", "tmdb:2", "tmdb:3", "tmdb:4"), order.map { it.id })
    }
}
