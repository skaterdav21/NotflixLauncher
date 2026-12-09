package com.notflix.mobile

import com.notflix.mobile.detail.NotflixDetailRules
import com.notflix.mobile.detail.NotflixDetailTab
import com.notflix.mobile.home.NotflixHomeRules
import com.notflix.mobile.home.NotflixProgressLabel
import com.notflix.mobile.home.NotflixTypeFilter
import com.notflix.mobile.home.chooseNotflixPoster
import com.notflix.mobile.home.cleanExplorePosterUrl
import com.notflix.mobile.home.nearbyPosters
import com.notflix.mobile.home.notflixPosterRating
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaPerson
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NotflixScreenRulesTest {

    private fun preview(id: String, type: String, vararg genres: String) =
        MetaPreview(id = id, type = type, name = id, genres = genres.toList(), poster = "https://example.invalid/$id.jpg")

    private fun section(key: String, vararg items: MetaPreview) = HomeCatalogSection(
        key = key,
        title = key,
        subtitle = "",
        addonName = "addon",
        target = CatalogTarget.Addon(manifestUrl = "https://example.invalid/manifest.json", contentType = "movie", catalogId = key),
        items = items.toList(),
    )

    private fun resume(id: String, type: String, season: Int? = null, episode: Int? = null, position: Long = 0, duration: Long = 0) =
        ContinueWatchingItem(
            parentMetaId = id, parentMetaType = type, videoId = id, title = id, subtitle = "", imageUrl = null,
            seasonNumber = season, episodeNumber = episode,
            resumePositionMs = position, durationMs = duration, progressFraction = 0.5f,
        )

    private val film = preview("film", "movie", "Drama")
    private val show = preview("show", "series", "Drama", "Mystery")
    private val anime = preview("anime", "anime", "Action")
    private val rows = listOf(section("mixed", film, show), section("films", film), section("shows", show, anime))

    @Test
    fun waits_for_localized_artwork_before_showing_one_poster() {
        val catalog = "https://example.invalid/catalog.jpg"
        val localized = "https://example.invalid/spanish.jpg"
        val other = "https://example.invalid/english.jpg"
        assertNull(chooseNotflixPoster(catalog, null, null, pending = true))
        assertEquals(localized, chooseNotflixPoster(catalog, localized, other, pending = false))
        assertEquals(catalog, chooseNotflixPoster(catalog, null, other, pending = false))
        assertEquals(other, chooseNotflixPoster(null, null, other, pending = false))
    }

    @Test
    fun prefetch_only_looks_two_cards_ahead_and_stops_at_the_end() {
        assertEquals(listOf(4, 5), nearbyPosters(lastVisible = 3, itemCount = 20).toList())
        assertEquals(listOf(4), nearbyPosters(lastVisible = 3, itemCount = 5).toList())
        assertTrue(nearbyPosters(lastVisible = 4, itemCount = 5).isEmpty())
    }

    @Test
    fun explore_skips_rating_poster_services_and_keeps_the_original_image() {
        val decorated = film.copy(
            poster = "https://api.ratingposterdb.com/example/poster.jpg",
            rawPosterUrl = film.poster,
        )
        assertEquals(film.poster, cleanExplorePosterUrl(decorated))
        assertNull(cleanExplorePosterUrl(decorated.copy(rawPosterUrl = "https://img.aioratings.com/poster.jpg")))
        assertEquals(film.poster, cleanExplorePosterUrl(film))
    }

    @Test
    fun home_and_explore_only_use_catalog_ratings_on_the_ten_point_scale() {
        assertEquals(8.42, film.copy(imdbRating = "8.42").notflixPosterRating())
        assertNull(film.copy(imdbRating = "0").notflixPosterRating())
        assertNull(film.copy(imdbRating = "88").notflixPosterRating())
        assertNull(film.notflixPosterRating())
    }

    @Test
    fun without_filters_every_row_with_titles_is_kept_in_order() {
        val result = NotflixHomeRules.filterSections(rows + section("empty"), NotflixTypeFilter.ALL, null)
        assertEquals(listOf("mixed", "films", "shows"), result.map { it.key })
    }

    @Test
    fun the_series_chip_keeps_everything_that_is_not_a_film() {
        val result = NotflixHomeRules.filterSections(rows, NotflixTypeFilter.SERIES, null)
        assertEquals(listOf("mixed", "shows"), result.map { it.key })
        assertEquals(listOf("show"), result.first().items.map { it.id })
        assertEquals(listOf("show", "anime"), result.last().items.map { it.id })
    }

    @Test
    fun the_films_chip_keeps_only_films_and_drops_empty_rows() {
        val result = NotflixHomeRules.filterSections(rows, NotflixTypeFilter.MOVIES, null)
        assertEquals(listOf("mixed", "films"), result.map { it.key })
        assertTrue(result.all { row -> row.items.all { it.type == "movie" } })
    }

    @Test
    fun a_category_narrows_the_rows_and_ignores_case() {
        val result = NotflixHomeRules.filterSections(rows, NotflixTypeFilter.ALL, "mystery")
        assertEquals(listOf("mixed", "shows"), result.map { it.key })
        assertTrue(result.all { row -> row.items.all { it.id == "show" } })
    }

    @Test
    fun categories_come_from_the_loaded_titles_sorted_and_without_repeats() {
        assertEquals(listOf("Action", "Drama", "Mystery"), NotflixHomeRules.genres(rows, NotflixTypeFilter.ALL))
        assertEquals(listOf("Drama"), NotflixHomeRules.genres(rows, NotflixTypeFilter.MOVIES))
    }

    @Test
    fun the_featured_title_follows_the_filters() {
        assertEquals("film", NotflixHomeRules.pickHero(listOf(film, show), rows, NotflixTypeFilter.ALL, null)?.id)
        assertEquals("show", NotflixHomeRules.pickHero(listOf(film, show), rows, NotflixTypeFilter.SERIES, null)?.id)
        assertEquals("anime", NotflixHomeRules.pickHero(listOf(film), rows, NotflixTypeFilter.ALL, "Action")?.id)
        assertNull(NotflixHomeRules.pickHero(listOf(film), rows, NotflixTypeFilter.MOVIES, "Action"))
    }

    @Test
    fun continue_watching_follows_the_type_chip() {
        val items = listOf(resume("a", "movie"), resume("b", "series"))
        assertEquals(listOf("b"), NotflixHomeRules.filterContinueWatching(items, NotflixTypeFilter.SERIES).map { it.parentMetaId })
        assertEquals(listOf("a"), NotflixHomeRules.filterContinueWatching(items, NotflixTypeFilter.MOVIES).map { it.parentMetaId })
        assertEquals(2, NotflixHomeRules.filterContinueWatching(items, NotflixTypeFilter.ALL).size)
    }

    @Test
    fun the_continue_card_shows_the_episode_or_the_minutes_left() {
        assertEquals(NotflixProgressLabel.Episode(1, 4), NotflixHomeRules.progressLabel(resume("b", "series", 1, 4)))
        assertEquals(
            NotflixProgressLabel.MinutesLeft(48),
            NotflixHomeRules.progressLabel(resume("a", "movie", position = 60 * 60_000L, duration = 108 * 60_000L - 30_000L)),
        )
        assertEquals(NotflixProgressLabel.None, NotflixHomeRules.progressLabel(resume("a", "movie")))
    }

    @Test
    fun the_wide_home_is_used_only_when_wider_than_tall() {
        assertTrue(NotflixHomeRules.useWideHero(800f, 360f))
        assertFalse(NotflixHomeRules.useWideHero(360f, 800f))
    }

    @Test
    fun detail_tabs_only_list_what_exists() {
        assertEquals(
            listOf(NotflixDetailTab.EPISODES, NotflixDetailTab.SIMILAR, NotflixDetailTab.TRAILERS),
            NotflixDetailRules.tabs(hasEpisodes = true, hasSimilar = true, hasTrailers = true),
        )
        assertEquals(listOf(NotflixDetailTab.SIMILAR), NotflixDetailRules.tabs(false, true, false))
        assertTrue(NotflixDetailRules.tabs(false, false, false).isEmpty())
    }

    @Test
    fun a_missing_saved_tab_falls_back_to_the_first() {
        val tabs = listOf(NotflixDetailTab.SIMILAR, NotflixDetailTab.TRAILERS)
        assertEquals(NotflixDetailTab.TRAILERS, NotflixDetailRules.selectedTab("TRAILERS", tabs))
        assertEquals(NotflixDetailTab.SIMILAR, NotflixDetailRules.selectedTab("EPISODES", tabs))
        assertEquals(NotflixDetailTab.SIMILAR, NotflixDetailRules.selectedTab(null, tabs))
        assertNull(NotflixDetailRules.selectedTab(null, emptyList()))
    }

    @Test
    fun the_first_season_shown_is_the_one_in_progress_then_season_one() {
        assertEquals(2, NotflixDetailRules.initialSeason(listOf(0, 1, 2), 2))
        assertEquals(1, NotflixDetailRules.initialSeason(listOf(0, 1, 2), null))
        assertEquals(1, NotflixDetailRules.initialSeason(listOf(0, 1, 2), 7))
        assertEquals(0, NotflixDetailRules.initialSeason(listOf(0), null))
        assertNull(NotflixDetailRules.initialSeason(emptyList(), 1))
    }

    @Test
    fun specials_do_not_count_as_a_season() {
        assertEquals(2, NotflixDetailRules.seasonCount(listOf(0, 1, 2)))
        assertEquals(0, NotflixDetailRules.seasonCount(listOf(0)))
    }

    @Test
    fun detail_texts_are_built_from_the_title_data() {
        val meta = MetaDetails(
            id = "x", type = "series", name = "X", releaseInfo = "2022–",
            cast = listOf(MetaPerson("Ana"), MetaPerson(" Ana "), MetaPerson(""), MetaPerson("Luis")),
        )
        assertEquals("2022", NotflixDetailRules.year(meta))
        assertNull(NotflixDetailRules.year(meta.copy(releaseInfo = "soon")))
        assertEquals("Ana, Luis", NotflixDetailRules.castLine(meta))
        assertNull(NotflixDetailRules.castLine(meta.copy(cast = emptyList())))
        assertEquals("3. Low tide", NotflixDetailRules.episodeTitle(MetaVideo(id = "v", title = " Low tide ", episode = 3)))
        assertEquals("3", NotflixDetailRules.episodeTitle(MetaVideo(id = "v", title = "", episode = 3)))
        assertEquals("Extra", NotflixDetailRules.episodeTitle(MetaVideo(id = "v", title = "Extra")))
    }

    @Test
    fun play_on_a_series_starts_at_the_first_episode_of_season_one() {
        val special = MetaVideo(id = "s0", title = "Special", season = 0, episode = 1)
        val first = MetaVideo(id = "s1e1", title = "One", season = 1, episode = 1)
        val second = MetaVideo(id = "s1e2", title = "Two", season = 1, episode = 2)
        assertEquals("s1e1", NotflixHomeRules.firstEpisode(mapOf(0 to listOf(special), 1 to listOf(first, second)))?.id)
        assertEquals("s0", NotflixHomeRules.firstEpisode(mapOf(0 to listOf(special), 1 to emptyList()))?.id)
        assertNull(NotflixHomeRules.firstEpisode(emptyMap()))
    }

    private fun progress(id: String, type: String, at: Long) = com.nuvio.app.features.watchprogress.WatchProgressEntry(
        contentType = type, parentMetaId = id, parentMetaType = type, videoId = id, title = id,
        lastPositionMs = 1L, durationMs = 10L, lastUpdatedEpochMs = at,
    )

    @Test
    fun because_you_watched_anchors_on_the_last_watched_movie_or_series_as_the_tv() {
        val anchor = NotflixHomeRules.becauseAnchor(
            listOf(progress("old", "movie", 1), progress("new", "series", 3), progress("channel", "tv-channel", 9)),
        )
        assertEquals("new", anchor?.parentMetaId)
        assertNull(NotflixHomeRules.becauseAnchor(emptyList()))
    }

    @Test
    fun because_you_watched_leaves_out_the_anchor_watched_titles_and_repeats() {
        val similar = listOf(preview("NEW", "series"), film, show, show, preview("seen", "movie"))
        val watched: (com.nuvio.app.features.home.MetaPreview) -> Boolean = { it.id == "seen" }
        assertEquals(
            listOf("film", "show"),
            NotflixHomeRules.becauseItems(similar, setOf("new"), watched, NotflixTypeFilter.ALL, null).map { it.id },
        )
        assertEquals(
            listOf("show"),
            NotflixHomeRules.becauseItems(similar, setOf("new"), watched, NotflixTypeFilter.SERIES, null).map { it.id },
        )
        val many = (1..30).map { preview("m$it", "movie") }
        assertEquals(20, NotflixHomeRules.becauseItems(many, emptySet(), { false }, NotflixTypeFilter.ALL, null).size)
    }

    @Test
    fun the_credits_line_names_the_director_or_else_the_creator() {
        val meta = MetaDetails(id = "x", type = "movie", name = "X", director = listOf(" Ana ", "Ana", "Luis", "Eva"), writer = listOf("Pau"))
        assertEquals("Ana, Luis", NotflixDetailRules.directorLine(meta))
        assertNull(NotflixDetailRules.creatorLine(meta))
        assertEquals("Pau", NotflixDetailRules.creatorLine(meta.copy(director = emptyList())))
        assertNull(NotflixDetailRules.directorLine(meta.copy(director = listOf(" "))))
    }

    @Test
    fun sharing_sends_the_name_and_the_imdb_page_when_there_is_one() {
        val meta = MetaDetails(id = "tt0111161", type = "movie", name = "X")
        assertEquals("X — https://www.imdb.com/title/tt0111161/", NotflixDetailRules.shareText(meta))
        assertEquals("X — https://www.imdb.com/title/tt42/", NotflixDetailRules.shareText(meta.copy(id = "tmdb:5", imdbId = "tt42")))
        assertEquals("X", NotflixDetailRules.shareText(meta.copy(id = "tmdb:5")))
    }

    @Test
    fun two_panes_need_a_wide_window_and_tabs() {
        assertTrue(NotflixDetailRules.useTwoPanes(800f, 360f, 2))
        assertFalse(NotflixDetailRules.useTwoPanes(800f, 360f, 0))
        assertFalse(NotflixDetailRules.useTwoPanes(360f, 800f, 2))
    }

    @Test
    fun row_titles_read_catalog_and_add_on_as_in_the_mockup() {
        assertEquals("Popular · Cinemeta", NotflixHomeRules.rowTitle("Popular - Movies", "Cinemeta"))
        assertEquals("Trending Movies · AIOMetadata", NotflixHomeRules.rowTitle("Trending Movies - Movies", "AIOMetadata"))
        assertEquals("My row · Cinemeta", NotflixHomeRules.rowTitle("My row", "Cinemeta"))
        assertEquals("Popular", NotflixHomeRules.rowTitle("Popular - Series", ""))
        assertEquals("Cinemeta", NotflixHomeRules.rowTitle("Cinemeta - Movies", "Cinemeta"))
    }

    @Test
    fun the_billboard_keeps_up_to_six_distinct_featured_titles_that_pass_the_chips() {
        val featured = (1..8).map { preview("h$it", "movie") } + preview("h1", "movie") + preview("s1", "series")
        assertEquals((1..6).map { "h$it" }, NotflixHomeRules.heroes(featured, rows, NotflixTypeFilter.ALL, null).map { it.id }.take(6))
        assertEquals(6, NotflixHomeRules.heroes(featured, rows, NotflixTypeFilter.ALL, null).size)
        // With fewer than 6 featured titles for the chip, tops up to 6 with distinct filtered row titles.
        assertEquals(listOf("s1", "show", "anime"), NotflixHomeRules.heroes(featured, rows, NotflixTypeFilter.SERIES, null).map { it.id })
        // No featured title for the chip: falls back to up to 6 distinct matching row titles.
        assertEquals(listOf("show", "anime"), NotflixHomeRules.heroes(listOf(film), rows, NotflixTypeFilter.SERIES, null).map { it.id })
    }

    @Test
    fun the_billboard_recovers_a_file_title_from_its_own_metadata() {
        val item = MetaPreview(id = "tt1", type = "series", name = "The Mentalist (2008) Season 1 S01 (1080p)")
        val poster = "https://example.invalid/mentalist.jpg"
        val details = MetaDetails(id = item.id, type = item.type, name = "The Mentalist", poster = poster)

        val result = NotflixHomeRules.heroes(listOf(item), emptyList(), NotflixTypeFilter.ALL, null, mapOf("series:tt1" to details))

        assertEquals(listOf(item.copy(name = "The Mentalist", poster = poster)), result)
    }

    @Test
    fun the_billboard_skips_unresolved_file_titles_and_titles_without_art_even_in_its_fallback() {
        val noArt = preview("empty", "movie").copy(poster = " ")
        val file = preview("file", "movie").copy(name = "Proyecto Salvacion (2026) [4K 2160p]")
        val valid = preview("film", "movie").copy(name = "2001: A Space Odyssey", poster = null,
            rawPosterUrl = "https://example.invalid/2001.jpg")
        val catalog = section("catalog", noArt, file, valid)

        assertEquals(listOf(valid), NotflixHomeRules.heroes(listOf(file), listOf(catalog), NotflixTypeFilter.ALL, null))
        assertTrue(NotflixHomeRules.heroes(listOf(noArt, file), emptyList(), NotflixTypeFilter.ALL, null).isEmpty())
    }

    @Test
    fun the_billboard_skips_debrid_cloud_and_non_media_entries() {
        val downloadsOther = preview("rd:downloads", "other").copy(name = "Downloads")
        val downloadsSeries = preview("debrid-1", "series").copy(name = "Downloads")
        val valid = preview("tt0133093", "movie").copy(name = "The Matrix")
        val catalog = section("catalog", downloadsOther, downloadsSeries, valid)

        assertEquals(listOf(valid), NotflixHomeRules.heroes(listOf(downloadsOther, downloadsSeries), listOf(catalog), NotflixTypeFilter.ALL, null))
        assertTrue(NotflixHomeRules.heroes(listOf(downloadsOther, downloadsSeries), emptyList(), NotflixTypeFilter.SERIES, null).isEmpty())
    }

    @Test
    fun the_billboard_only_turns_with_several_titles_untouched_and_in_front() {
        assertTrue(NotflixHomeRules.billboardRotates(resumed = true, touching = false, count = 2))
        assertFalse(NotflixHomeRules.billboardRotates(resumed = true, touching = false, count = 1))
        assertFalse(NotflixHomeRules.billboardRotates(resumed = true, touching = true, count = 3))
        assertFalse(NotflixHomeRules.billboardRotates(resumed = false, touching = false, count = 3))
    }
}
