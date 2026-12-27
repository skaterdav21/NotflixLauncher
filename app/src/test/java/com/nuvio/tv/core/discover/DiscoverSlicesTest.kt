package com.nuvio.tv.core.discover

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscoverSlicesTest {
    @Test
    fun `ids are unique`() {
        assertEquals(DiscoverSlices.all.size, DiscoverSlices.all.map { it.id }.distinct().size)
    }

    @Test
    fun `every slice offers something`() {
        DiscoverSlices.all.forEach { assertTrue(it.id, it.movie != null || it.tv != null || it.award != null) }
    }

    @Test
    fun `award tiles sit above the acclaim tiles`() {
        val ids = DiscoverSlices.inGroup(DiscoverSliceGroup.ACCLAIM).map { it.id }
        assertEquals(38, ids.size)
        assertTrue(ids.take(34).all { it.startsWith("award_") })
    }

    @Test
    fun `nominee tiles use the same awards as their winner tiles`() {
        listOf("bafta", "globes", "emmy").forEach { name ->
            val winners = DiscoverSlices.byId("award_$name")?.award
            val nominees = DiscoverSlices.byId("award_${name}_nominees")?.award
            assertEquals(name, winners?.awards, nominees?.awards)
            assertTrue(name, winners!!.winners && !nominees!!.winners)
        }
    }

    @Test
    fun `golden globes count both best picture awards`() {
        assertEquals(listOf("golden_globe_drama", "golden_globe_comedy"), DiscoverSlices.byId("award_globes")?.award?.awards)
    }

    @Test
    fun `award tabs keep their order and leave out missing categories`() {
        val lists = mapOf(
            "pic" to DiscoverAwardLists(wonMovies = (1..10).toList()),
            "dir" to DiscoverAwardLists(wonMovies = (11..20).toList())
        )
        val choice = DiscoverAwardChoice(
            listOf("pic"),
            tabs = listOf(DiscoverAwardTab(1, listOf("pic")), DiscoverAwardTab(2, listOf("missing")), DiscoverAwardTab(3, listOf("dir")))
        )
        val tabs = discoverAwardTabs(choice, lists)
        assertEquals(listOf(1, 3), tabs.map { it.titleRes })
        assertEquals((11..20).toList(), tabs[1].ids)
    }

    @Test
    fun `nominee tabs leave out each category's winners`() {
        val lists = mapOf("dir" to DiscoverAwardLists(wonMovies = listOf(1, 2), nominatedMovies = (1..9).toList()))
        val choice = DiscoverAwardChoice(listOf("dir"), winners = false, tabs = listOf(DiscoverAwardTab(7, listOf("dir"))))
        assertEquals((3..9).toList(), discoverAwardTabs(choice, lists).single().ids)
    }

    @Test
    fun `a category of series makes a series tab`() {
        val lists = mapOf("limited" to DiscoverAwardLists(wonSeries = (1..6).toList()))
        val tab = discoverAwardTabs(DiscoverAwardChoice(listOf("limited"), tabs = listOf(DiscoverAwardTab(5, listOf("limited")))), lists).single()
        assertTrue(tab.series)
    }

    @Test
    fun `every award with categories starts with its main list`() {
        DiscoverSlices.inGroup(DiscoverSliceGroup.ACCLAIM).mapNotNull { it.award }.filter { it.tabs.isNotEmpty() }.forEach { award ->
            assertTrue(award.awards.toString(), award.tabs.flatMap { it.awards }.containsAll(award.awards))
        }
    }

    @Test
    fun `bafta names its main tab best film`() {
        assertEquals(com.nuvio.tv.R.string.discover_award_tab_best_film, DiscoverSlices.byId("award_bafta")?.award?.tabs?.first()?.titleRes)
        assertEquals(com.nuvio.tv.R.string.discover_award_tab_picture, DiscoverSlices.byId("award_oscar_winners")?.award?.tabs?.first()?.titleRes)
    }

    @Test
    fun `criterion reads its own list`() {
        assertEquals(listOf("criterion_collection"), DiscoverSlices.byId("award_criterion")?.award?.awards)
    }

    @Test
    fun `several awards take turns from the newest`() {
        val lists = mapOf(
            "a" to DiscoverAwardLists(wonSeries = listOf(1, 2, 3)),
            "b" to DiscoverAwardLists(wonSeries = listOf(9, 8, 3))
        )
        val titles = discoverAwardTitles(DiscoverAwardChoice(listOf("a", "b")), lists)
        assertEquals(listOf(1, 9, 2, 8, 3), titles.series)
        assertEquals(5, titles.count)
    }

    @Test
    fun `the festival all tab mixes every festival instead of listing the first one in full`() {
        val festivals = DiscoverSlices.byId("award_festivals")?.award
        assertNotNull(festivals)
        val lists = festivals!!.awards.mapIndexed { i, id ->
            id to DiscoverAwardLists(wonMovies = (1..10).map { year -> i * 100 + year })
        }.toMap()
        val top = discoverAwardTitles(festivals, lists).movies.take(festivals.awards.size)
        assertEquals(festivals.awards.indices.map { it * 100 + 1 }, top)
    }

    @Test
    fun `nominees from several awards take turns too`() {
        val lists = mapOf(
            "a" to DiscoverAwardLists(wonMovies = listOf(1), nominatedMovies = listOf(1, 2, 3, 4)),
            "b" to DiscoverAwardLists(nominatedMovies = listOf(7, 6, 5))
        )
        assertEquals(listOf(7, 2, 6, 3, 5, 4), discoverAwardTitles(DiscoverAwardChoice(listOf("a", "b"), winners = false), lists).movies)
    }

    @Test
    fun `nominees leave out the winners`() {
        val lists = mapOf("a" to DiscoverAwardLists(wonMovies = listOf(1, 2), nominatedMovies = listOf(1, 2, 3, 4, 5, 6, 7)))
        assertEquals(listOf(3, 4, 5, 6, 7), discoverAwardTitles(DiscoverAwardChoice(listOf("a"), winners = false), lists).movies)
    }

    @Test
    fun `a side with only a stray title is left out`() {
        val lists = mapOf("a" to DiscoverAwardLists(wonMovies = (1..30).toList(), wonSeries = listOf(99)))
        val titles = discoverAwardTitles(DiscoverAwardChoice(listOf("a")), lists)
        assertEquals(30, titles.movies.size)
        assertTrue(titles.series.isEmpty())
    }

    @Test
    fun `pinned art belongs to real tiles`() {
        assertEquals(19, DISCOVER_PINNED_ART.size)
        DISCOVER_PINNED_ART.forEach { (id, path) ->
            assertNotNull(id, DiscoverSlices.byId(id))
            assertTrue(id, path.startsWith("/") && path.endsWith(".jpg"))
        }
    }

    @Test
    fun `an unknown award has no titles`() {
        assertEquals(0, discoverAwardTitles(DiscoverAwardChoice(listOf("missing")), emptyMap()).count)
    }

    @Test
    fun `every group has slices and home tiles exist`() {
        DiscoverSliceGroup.entries.forEach { assertTrue(it.name, DiscoverSlices.inGroup(it).isNotEmpty()) }
        DiscoverSlices.homeTiles.forEach { assertNotNull(it, DiscoverSlices.byId(it)) }
    }

    @Test
    fun `news talk reality and soaps never appear in series`() {
        DiscoverSlices.all.mapNotNull { it.tv }.forEach { filters ->
            listOf("10763", "10764", "10766", "10767").forEach { genre ->
                assertTrue(filters.withoutGenres.orEmpty().split(",").contains(genre))
            }
        }
    }

    @Test
    fun `hidden gems really are little known`() {
        val gems = DiscoverSlices.byId("acclaim_gems")!!
        assertEquals(DISCOVER_GEM_MAX_VOTES, gems.movie!!.voteCountLte)
        assertEquals(DISCOVER_GEM_MAX_VOTES_TV, gems.tv!!.voteCountLte)
    }

    @Test
    fun `length slices stay to their type`() {
        assertEquals(null, DiscoverSlices.byId("length_90")!!.tv)
        assertEquals(null, DiscoverSlices.byId("length_quick_episode")!!.movie)
    }

    @Test
    fun `a film that won several categories shows once in a mixed row`() {
        val picture = listOf("anora", "oppenheimer", "eeaao")
        val director = listOf("anora", "oppenheimer", "eeaao")
        val actress = listOf("anora", "poor things", "eeaao")
        assertEquals(
            listOf("anora", "oppenheimer", "poor things", "eeaao"),
            interleavedOnce(listOf(picture, director, actress)) { it }
        )
    }

    @Test
    fun `a film and a series with the same id both stay`() {
        val films = listOf(1 to "movie", 2 to "movie")
        val series = listOf(1 to "series")
        assertEquals(listOf(1 to "movie", 1 to "series", 2 to "movie"), interleavedOnce(listOf(films, series)) { it })
    }
}
