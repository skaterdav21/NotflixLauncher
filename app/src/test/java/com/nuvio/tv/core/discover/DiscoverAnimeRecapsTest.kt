package com.nuvio.tv.core.discover

import com.nuvio.tv.domain.model.DiscoverExclusions
import com.nuvio.tv.domain.model.DiscoverPick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscoverAnimeRecapsTest {
    private fun anime(id: Int, name: String, language: String = "ja", genres: List<Int> = listOf(16, 28)) =
        DiscoverPick(tmdbId = id, tv = false, name = name, genres = genres, language = language, votes = 300)

    @Test
    fun `a film tmdb tags as a re-cut is left out`() {
        val siblingsBond = anime(820232, "Demon Slayer: Kimetsu no Yaiba - Sibling's Bond")
        assertTrue(discoverIsAnimeRecap(siblingsBond, setOf("movie:820232")))
        assertTrue(DiscoverExclusions(recaps = setOf("movie:820232")).blocks(siblingsBond))
    }

    @Test
    fun `real anime films stay`() {
        val tagged = setOf("movie:820232")
        assertFalse(discoverIsAnimeRecap(anime(635302, "Demon Slayer -Kimetsu no Yaiba- The Movie: Mugen Train"), tagged))
        assertFalse(discoverIsAnimeRecap(anime(1218925, "Chainsaw Man - The Movie: Reze Nuvio"), tagged))
        assertFalse(DiscoverExclusions().blocks(anime(810693, "Jujutsu Kaisen 0")))
    }

    @Test
    fun `a new re-cut with no tags yet is caught by its name`() {
        assertTrue(discoverIsAnimeRecap(anime(1544707, "Chainsaw Man - The Compilation Part 2"), emptySet()))
        assertTrue(discoverIsAnimeRecap(anime(1519438, "Demon Slayer: Kimetsu no Yaiba Special Edition Swordsmith Village Nuvio Part 1"), emptySet()))
        assertTrue(discoverIsAnimeRecap(anime(1810957, "Sword Art Online - Extra Edition"), emptySet()))
    }

    @Test
    fun `the name check only applies to japanese animated films`() {
        assertFalse(discoverIsAnimeRecap(anime(1, "The Compilation", language = "en"), emptySet()))
        assertFalse(discoverIsAnimeRecap(anime(2, "Recap", genres = listOf(18)), emptySet()))
        assertFalse(discoverIsAnimeRecap(anime(3, "Compilation").copy(tv = true), setOf("tv:3")))
    }

    @Test
    fun `the gundam films are kept`() {
        val gundam = anime(39228, "Mobile Suit Gundam I")
        assertFalse(discoverIsAnimeRecap(gundam, setOf("movie:39228", "movie:39229", "movie:39230")))
        assertEquals(setOf("movie:39228", "movie:39229", "movie:39230"), DISCOVER_RECAP_KEEP)
    }

    @Test
    fun `the japanese films tile asks tmdb to leave the tagged films out`() {
        val japanese = DiscoverSlices.all.firstOrNull { it.id == "language_ja" }
        assertEquals(DISCOVER_RECAP_KEYWORDS, japanese?.movie?.withoutKeywords)
    }
}
