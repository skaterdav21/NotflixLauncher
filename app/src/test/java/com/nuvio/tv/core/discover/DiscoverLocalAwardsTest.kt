package com.nuvio.tv.core.discover

import java.io.File
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscoverLocalAwardsTest {
    private val lists = mapOf(
        "aacta_best_film" to DiscoverAwardLists(wonMovies = listOf(1, 2), nominatedMovies = listOf(3)),
        "blue_dragon_best_film" to DiscoverAwardLists(wonMovies = listOf(10, 11)),
        "baeksang_best_film" to DiscoverAwardLists(wonMovies = listOf(11, 12), wonSeries = listOf(20))
    )

    @Test
    fun `the box's country and the profile's own languages decide which awards count`() {
        assertEquals(listOf("award_aacta"), discoverRelevantAwards("au", mapOf("en" to 0.9)).map { it.sliceId })
        assertEquals(listOf("award_aacta", "award_korea"), discoverRelevantAwards("AU", mapOf("en" to 0.6, "ko" to 0.3)).map { it.sliceId })
        assertTrue(discoverRelevantAwards("US", mapOf("en" to 0.95, "ko" to 0.05)).isEmpty())
        assertEquals(listOf("award_india"), discoverRelevantAwards("GB", mapOf("ta" to 0.5)).map { it.sliceId })
    }

    @Test
    fun `award keys cover winners and nominees of the chosen awards only`() {
        val keys = discoverAwardKeys(discoverRelevantAwards("AU", emptyMap()), lists)
        assertEquals(setOf("movie:1", "movie:2", "movie:3"), keys)
    }

    @Test
    fun `winners come from each list in turn and only once`() {
        val korea = discoverRelevantAwards("KR", emptyMap())
        assertEquals(listOf(10 to false, 11 to false, 12 to false, 20 to true), discoverAwardWinners(korea, lists))
    }

    @Test
    fun `the viewer's own awards lead the acclaim page`() {
        val slices = listOf("award_oscar_winners", "award_cesar", "award_aacta").map { DiscoverSlice(it, DiscoverSliceGroup.ACCLAIM) }
        assertEquals(listOf("award_aacta", "award_oscar_winners", "award_cesar"), discoverAcclaimOrder(slices, "AU").map { it.id })
        assertEquals(slices, discoverAcclaimOrder(slices, "US"))
    }

    @Test
    fun `every local award tile exists in the slice list`() {
        DISCOVER_LOCAL_AWARDS.forEach { award -> assertTrue(award.sliceId, DiscoverSlices.byId(award.sliceId) != null) }
    }

    @Test
    fun `the award file is read with both sides`() {
        val parsed = DiscoverAwardFile.parse("""{"awards":{"x":{"won":{"movie":[1],"tv":[2]},"nominated":{"movie":[3]}}}}""")
        assertEquals(DiscoverAwardLists(listOf(1), listOf(2), listOf(3), emptyList()), parsed["x"])
    }

    @Test
    fun `the newer national awards count in their own country and language`() {
        assertEquals(listOf("award_grande_otelo"), discoverRelevantAwards("BR", emptyMap()).map { it.sliceId })
        assertEquals(listOf("award_canada"), discoverRelevantAwards("ca", mapOf("en" to 1.0)).map { it.sliceId })
        assertEquals(listOf("award_golden_horse", "award_hong_kong"), discoverRelevantAwards("GB", mapOf("cn" to 0.4)).map { it.sliceId })
        assertEquals(listOf("award_golden_horse", "award_golden_rooster"), discoverRelevantAwards("GB", mapOf("zh" to 0.4)).map { it.sliceId })
    }

    @Test
    fun `lunar new year films show from three weeks before to the lantern festival`() {
        assertTrue(discoverSliceInSeason(DISCOVER_LUNAR_NEW_YEAR, LocalDate.of(2027, 1, 16)))
        assertTrue(discoverSliceInSeason(DISCOVER_LUNAR_NEW_YEAR, LocalDate.of(2027, 2, 21)))
        assertFalse(discoverSliceInSeason(DISCOVER_LUNAR_NEW_YEAR, LocalDate.of(2027, 1, 15)))
        assertFalse(discoverSliceInSeason(DISCOVER_LUNAR_NEW_YEAR, LocalDate.of(2027, 2, 22)))
        assertTrue(discoverSliceInSeason(DISCOVER_LUNAR_NEW_YEAR, LocalDate.of(2028, 1, 5)))
        assertFalse(discoverSliceInSeason(DISCOVER_LUNAR_NEW_YEAR, LocalDate.of(2027, 7, 1)))
        assertFalse(discoverSliceInSeason(DISCOVER_LUNAR_NEW_YEAR, LocalDate.of(2040, 2, 1)))
        assertTrue(discoverSliceInSeason("award_cesar", LocalDate.of(2027, 7, 1)))
    }

    @Test
    fun `the lunar new year table covers the next two years`() {
        val next = LocalDate.now().year + 2
        assertTrue("Add the Lunar New Year date for $next to LUNAR_NEW_YEAR", discoverLunarNewYear(next) != null)
    }

    @Test
    fun `every new tile has enough titles in the bundled file`() {
        val file = listOf(File("src/main/assets/discover_awards.json"), File("app/src/main/assets/discover_awards.json")).first { it.isFile }
        val lists = DiscoverAwardFile.parse(file.readText())
        listOf("award_canada", "award_hong_kong", "award_golden_rooster", "award_silver_condor", "award_grande_otelo", "award_festivals",
            "award_european", "award_spirit", "award_japan_academy", "award_german", DISCOVER_LUNAR_NEW_YEAR).forEach { id ->
            val choice = DiscoverSlices.byId(id)?.award
            assertTrue(id, choice != null && discoverAwardTitles(choice, lists).count >= DISCOVER_AWARD_MIN_TITLES)
        }
    }
}
