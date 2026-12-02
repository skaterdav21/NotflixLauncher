package com.notflix.mobile.home

import com.nuvio.app.features.collection.Collection
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** «Airing this week» and the «Notflix Home» collection, same cases as the TV's rules. */
class NotflixHomeRowsTest {
    private val now = 1_794_916_800_000L // 2026-11-17 12:00 UTC
    private val utcDay: (Long) -> Long = { it.floorDiv(86_400_000L) }

    private fun next(id: String, released: String?) = ContinueWatchingItem(
        parentMetaId = id, parentMetaType = "series", videoId = "$id:1:2", title = id, subtitle = "", imageUrl = null,
        seasonNumber = 1, episodeNumber = 2, released = released, isNextUp = true,
        resumePositionMs = 0, durationMs = 0, progressFraction = 0f,
    )

    @Test
    fun airing_keeps_the_next_seven_local_days_soonest_first_one_per_series() {
        val upcoming = listOf(
            next("later", "2026-11-20T20:00:00Z"),
            next("today", "2026-11-17T21:00:00Z"),
            next("tomorrow", "2026-11-18T09:00:00Z"),
            next("tomorrow", "2026-11-19T09:00:00Z"),
            next("day8", "2026-11-24T10:00:00Z"),
            next("aired", "2026-11-17T08:00:00Z"),
            next("nodate", null),
            next("inprogress", "2026-11-18T09:00:00Z").copy(isNextUp = false),
        )
        val airing = airingThisWeek(upcoming, now, utcDay)
        assertEquals(listOf("today", "tomorrow", "later"), airing.map { it.item.parentMetaId })
        assertEquals(listOf(AiringDayLabel.TODAY, AiringDayLabel.TOMORROW, AiringDayLabel.WEEKDAY), airing.map { it.dayLabel })
    }

    @Test
    fun airing_stops_at_the_limit() {
        val many = (1..25).map { next("s$it", "2026-11-19T10:00:00Z") }
        assertEquals(20, airingThisWeek(many, now, utcDay).size)
    }

    private val texts = NotflixHomeCollectionTexts(
        "Notflix Home", "Popular movies", "Popular series", "Animated movies", "New movies", "New series",
        "Family movies", "Action", "Comedy", "Sci-fi", "Drama series", "Featured movies",
    )

    @Test
    fun the_preset_is_the_tvs_eleven_cinemeta_folders_pinned_as_rows() {
        val preset = NotflixHomeCollection.create(texts, 2026)
        assertEquals("notflix-inicio", preset.id)
        assertTrue(preset.pinToTop)
        assertEquals("ROWS", preset.viewMode)
        assertFalse(preset.showAllTab)
        assertEquals(11, preset.folders.size)
        val newMovies = preset.folders.single { it.id == "novedades-peliculas" }.sources.single()
        assertEquals(listOf("com.linvo.cinemeta", "movie", "year", "2026"),
            listOf(newMovies.addonId, newMovies.type, newMovies.catalogId, newMovies.genre))
        assertEquals("Sci-Fi", preset.folders.single { it.id == "ciencia-ficcion" }.sources.single().genre)
    }

    @Test
    fun an_existing_collection_with_the_same_id_or_name_is_kept() {
        val preset = NotflixHomeCollection.create(texts, 2026)
        assertTrue(NotflixHomeCollection.collides(listOf(Collection(id = "x", title = "  notflix   HOME ")), preset))
        assertTrue(NotflixHomeCollection.collides(listOf(Collection(id = "Notflix-Inicio", title = "Mine")), preset))
        assertFalse(NotflixHomeCollection.collides(listOf(Collection(id = "x", title = "Mine")), preset))
    }
}
