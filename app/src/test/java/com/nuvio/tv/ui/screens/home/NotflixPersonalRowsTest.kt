package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.LibraryEntry
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.WatchProgress
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class NotflixPersonalRowsTest {
    private fun entry(id: String, at: Long, type: String = "movie", base: String? = "https://addon.invalid/$id") =
        LibraryEntry(id = id, type = type, name = "Title $id", poster = null, background = null, logo = null, description = null,
            releaseInfo = null, imdbRating = null, genres = emptyList(), addonBaseUrl = base, listedAt = at)
    private fun progress(id: String, at: Long, type: String = "movie") = WatchProgress(contentId = id, contentType = type, name = "Seen $id",
        poster = null, backdrop = null, logo = null, videoId = id, season = null, episode = null, episodeTitle = null,
        position = 1, duration = 10, lastWatched = at)
    private fun meta(id: String, type: ContentType = ContentType.MOVIE, released: String? = null) = MetaPreview(id = id, type = type,
        name = "Rec $id", poster = null, posterShape = PosterShape.POSTER, background = null, logo = null, description = null,
        releaseInfo = null, imdbRating = null, genres = emptyList(), released = released)

    @Test fun `my list is newest first, unique, limited and keeps each title's addon`() {
        val list = notflixMyList(listOf(entry("a", 1), entry("b", 3), entry("a", 2), entry("s", 4, "series")) + (10..40).map { entry("x$it", 0) })
        assertEquals(listOf("s", "b", "a"), list.take(3).map { it.id })
        assertEquals(ContentType.SERIES, list.first().type)
        assertEquals("https://addon.invalid/s", list.first().sourceAddonBaseUrl)
        assertEquals(NOTFLIX_PERSONAL_ROW_LIMIT, list.size)
        assertTrue(notflixMyList(emptyList()).isEmpty())
    }

    @Test fun `anchor is the last watched movie or series, never another type or a blank id`() {
        assertEquals("s1", notflixAnchor(listOf(progress("m1", 10), progress("s1", 30, "series"), progress("c1", 50, "channel"),
            progress("", 60))).let { it?.contentId })
        assertNull(notflixAnchor(emptyList()))
        assertNull(notflixAnchor(listOf(progress("c1", 5, "channel"))))
    }

    @Test fun `for you uses movies across the full history and excludes episodes`() {
        val history = (1..11).map { progress("tt$it", it.toLong()) } + progress("series", 100, "series")
        assertEquals(listOf("tt11", "tt9", "tt7", "tt5", "tt3", "tt1"), notflixForYouAnchors(history).map { it.contentId })
    }

    @Test fun `my list anchors weigh less than watched and place at most two titles`() {
        val watched = listOf("w1", "w2", "w3").map { meta(it) }
        val listed = listOf("l1", "l2", "l3", "l4").map { meta(it) }
        val merged = mergeWeightedForYou(listOf(listed to FOR_YOU_WEIGHT_MY_LIST, watched to FOR_YOU_WEIGHT_WATCHED), limit = 20)
        // Watched leads over My List, My List interleaves at most 2 titles, and the rest fill the end of the row.
        assertEquals(listOf("w1", "l1", "w2", "l2", "w3", "l3", "l4"), merged.map { it.id })
        // A liked anchor alone is a strong signal; a My List anchor plus a watched one is not.
        val liked = mergeWeightedForYou(listOf(listOf(meta("a"), meta("x")) to FOR_YOU_WEIGHT_WATCHED,
            listOf(meta("x")) to FOR_YOU_WEIGHT_MY_LIST, listOf(meta("z")) to FOR_YOU_WEIGHT_LIKED), limit = 20)
        assertEquals("z", liked.first().id)
    }

    @Test fun `liked anchors interleave across tastes instead of clumping in genre blocks`() {
        val anim = listOf("a1", "a2", "a3", "a4").map { meta(it).copy(genres = listOf("Animation")) }
        val horror = listOf("h1", "h2", "h3", "h4").map { meta(it).copy(genres = listOf("Horror")) }
        val consensus = meta("both").copy(genres = listOf("Sci-Fi"))
        val merged = mergeWeightedForYou(
            sources = listOf((listOf(consensus) + anim) to FOR_YOU_WEIGHT_LIKED, (listOf(consensus) + horror) to FOR_YOU_WEIGHT_LIKED),
            limit = 20,
        )
        assertEquals("both", merged.first().id)
        // Remaining items must alternate Animation and Horror instead of dumping 4 Animation then 4 Horror.
        assertEquals(listOf("a1", "h1", "a2", "h2", "a3", "h3", "a4", "h4"), merged.drop(1).map { it.id })
    }

    @Test fun `candidates drop the anchor, watched, unreleased when hidden and duplicates`() {
        val today = LocalDate.of(2026, 11, 6)
        val candidates = listOf(meta("tt-anchor"), meta("tt-seen"), meta("tt-show", ContentType.SERIES), meta("tt-future", released = "2027-05-01"),
            meta("tt-ok"), meta("TT-OK"), meta("tt-ok2"))
        val out = notflixBecauseCandidates(candidates, setOf("tt-anchor"), setOf("tt-seen"), setOf("tt-show"), hideUnreleased = true, today = today)
        assertEquals(listOf("tt-ok", "tt-ok2"), out.map { it.id })
        val withFuture = notflixBecauseCandidates(candidates, setOf("tt-anchor"), emptySet(), emptySet(), hideUnreleased = false, today = today)
        assertTrue(withFuture.any { it.id == "tt-future" })
        assertEquals(NOTFLIX_PERSONAL_ROW_LIMIT, notflixBecauseCandidates((1..50).map { meta("tt$it") }, emptySet(), emptySet(), emptySet(), false, today).size)
    }

    @Test fun `no titles means no row, otherwise a ready row with its own key and title`() {
        assertNull(notflixPersonalRow(NOTFLIX_MY_LIST_KEY, "My list", emptyList()))
        val row = requireNotNull(notflixPersonalRow(NOTFLIX_BECAUSE_KEY, "Because you watched X", listOf(meta("tt1"))))
        assertEquals(NOTFLIX_BECAUSE_KEY, row.key); assertEquals("Because you watched X", row.title)
        assertEquals(NotflixRowPhase.READY, row.phase); assertEquals(listOf("tt1"), row.catalog?.items?.map { it.id })
        assertFalse(row.catalog!!.hasMore)
    }

    @Test fun `personal rows apply custom poster pattern and restore original when cleared`() {
        val pattern = "https://api.btttr.cc/key/imdb/poster-default/{imdb_id}.jpg"
        val items = listOf(
            meta("tmdb:1396", ContentType.SERIES).copy(
                poster = "https://image.tmdb.org/t/p/w1280/bb-bg.jpg",
                posterShape = PosterShape.LANDSCAPE,
                rawPosterUrl = "https://image.tmdb.org/t/p/w500/bb.jpg"
            ),
            meta("tt0137523", ContentType.MOVIE).copy(poster = "https://image.tmdb.org/t/p/w500/fc.jpg")
        )
        val row = requireNotNull(notflixPersonalRow(NOTFLIX_BECAUSE_KEY, "For you", items))
        val styled = row.withHomeCustomPosters(pattern)
        assertEquals(PosterShape.POSTER, styled.catalog?.items?.get(0)?.posterShape)
        assertEquals("https://api.btttr.cc/key/tmdb/poster-default/series-1396.jpg", styled.catalog?.items?.get(0)?.poster)
        assertEquals("https://image.tmdb.org/t/p/w500/bb.jpg", styled.catalog?.items?.get(0)?.rawPosterUrl)
        assertEquals("https://api.btttr.cc/key/imdb/poster-default/tt0137523.jpg", styled.catalog?.items?.get(1)?.poster)

        val restored = styled.withHomeCustomPosters("")
        assertEquals("https://image.tmdb.org/t/p/w500/bb.jpg", restored.catalog?.items?.get(0)?.poster)
        assertEquals("https://image.tmdb.org/t/p/w500/fc.jpg", restored.catalog?.items?.get(1)?.poster)
    }

    @Test fun `continue watching is vertical with remaining time by default and landscape toggle switches rows to wide`() {
        val movieCw = ContinueWatchingItem.InProgress(
            progress = WatchProgress(
                contentId = "tt1", contentType = "movie", name = "Plan perfecto",
                poster = "https://img/p1.jpg", backdrop = "https://img/b1.jpg", logo = null,
                videoId = "tt1", season = null, episode = null, episodeTitle = null,
                position = 60L * 60_000L, duration = 90L * 60_000L, lastWatched = 100L
            )
        )
        val seriesCw = ContinueWatchingItem.InProgress(
            progress = WatchProgress(
                contentId = "tt2", contentType = "series", name = "Serie",
                poster = "https://img/p2.jpg", backdrop = "https://img/b2.jpg", logo = null,
                videoId = "tt2:1:3", season = 1, episode = 3, episodeTitle = null,
                position = 20L * 60_000L, duration = 44L * 60_000L, lastWatched = 90L
            )
        )
        val myList = notflixPersonalRow(NOTFLIX_MY_LIST_KEY, "Mi lista", listOf(meta("tt3")))
        val top10 = notflixPersonalRow(NOTFLIX_TOP10_MOVIES_KEY, "Top 10", listOf(meta("tt4")))
        val state = HomeUiState(
            continueWatchingEnabled = true,
            continueWatchingItems = listOf(movieCw, seriesCw),
            notflixCwPhase = NotflixRowPhase.READY
        )

        val portraitRows = notflixRows(state, keepPendingCw = false, cwTitle = "Continuar viendo",
            episodePattern = "T%d E%d", seeAll = "Ver todo", myListRow = myList, top10MoviesRow = top10,
            landscapePosters = false)
        val cwPortrait = portraitRows.first { it.key == "cw" }
        assertFalse(cwPortrait.wide)
        assertEquals("30 min", cwPortrait.tiles[0].caption)
        assertEquals("T1 E3 · 24 min", cwPortrait.tiles[1].caption)
        assertFalse(portraitRows.first { it.key == NOTFLIX_MY_LIST_KEY }.wide)
        assertFalse(portraitRows.first { it.key == NOTFLIX_TOP10_MOVIES_KEY }.wide)

        val landscapeRows = notflixRows(state, keepPendingCw = false, cwTitle = "Continuar viendo",
            episodePattern = "T%d E%d", seeAll = "Ver todo", myListRow = myList, top10MoviesRow = top10,
            landscapePosters = true)
        assertTrue(landscapeRows.first { it.key == "cw" }.wide)
        assertTrue(landscapeRows.first { it.key == NOTFLIX_MY_LIST_KEY }.wide)
        assertFalse(landscapeRows.first { it.key == NOTFLIX_TOP10_MOVIES_KEY }.wide)

        NotflixCountryPreference.setLandscapePosters(true)
        assertTrue(NotflixCountryPreference.landscapePosters.value)
        NotflixCountryPreference.setLandscapePosters(false)
        assertFalse(NotflixCountryPreference.landscapePosters.value)
    }
}
