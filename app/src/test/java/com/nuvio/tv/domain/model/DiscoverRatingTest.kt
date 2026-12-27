package com.nuvio.tv.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class DiscoverRatingTest {
    private val title = DiscoverTitle("tt1", "movie", "Arrival", "http://p")

    @Test
    fun `rating survives saving and loading`() {
        val entry = DiscoverRatingEntry(title, DiscoverRating.LOVE, 42L)
        assertEquals(entry, decodeDiscoverRating("tt1", encodeDiscoverRating(entry)))
    }

    @Test
    fun `missing poster stays missing`() {
        val entry = DiscoverRatingEntry(title.copy(poster = null), DiscoverRating.LIKE, 1L)
        assertNull(decodeDiscoverRating("tt1", encodeDiscoverRating(entry))!!.title.poster)
    }

    @Test
    fun `imported rating keeps its tracker and old ratings read as pressed in Nuvio`() {
        val entry = DiscoverRatingEntry(title, DiscoverRating.LIKE, 3L, "simkl")
        assertEquals(entry, decodeDiscoverRating("tt1", encodeDiscoverRating(entry)))
        assertNull(decodeDiscoverRating("tt1", "LOVE1movieA")!!.source)
    }

    @Test
    fun `imported titles beyond the cap leave the seeds`() {
        val own = DiscoverRatingEntry(title, DiscoverRating.LOVE, 1L)
        val imported = (1..5).map { DiscoverRatingEntry(title.copy(id = "tt$it"), DiscoverRating.LOVE, it.toLong(), "trakt") }
        val kept = (imported + own).limitImported(2)
        assertEquals(listOf(own.title.id, "tt5", "tt4"), kept.map { it.title.id })
    }

    @Test
    fun `damaged rating is dropped`() {
        assertNull(decodeDiscoverRating("tt1", "nonsense"))
        assertNull(decodeDiscoverRating("tt1", "BAD\u001F1\u001Fmovie\u001FA\u001F"))
    }

    @Test
    fun `finished film is asked about`() {
        val target = discoverAskTargetFor(true, "tt1", "movie", "Arrival", null, null, null)
        assertEquals("tt1", target!!.askKey)
    }

    @Test
    fun `leaving before the end asks nothing`() {
        assertNull(discoverAskTargetFor(false, "tt1", "movie", "Arrival", null, null, null))
    }

    @Test
    fun `episode with another in the same season asks nothing`() {
        assertNull(discoverAskTargetFor(true, "tt2", "series", "Show", null, 2, 2))
    }

    @Test
    fun `last episode of a season asks once per season`() {
        assertEquals("tt2:2", discoverAskTargetFor(true, "tt2", "series", "Show", null, 2, 3)!!.askKey)
        assertEquals("tt2:2", discoverAskTargetFor(true, "tt2", "tv", "Show", null, 2, null)!!.askKey)
    }

    @Test
    fun `unknown type or blank id asks nothing`() {
        assertNull(discoverAskTargetFor(true, "tt1", "channel", "X", null, null, null))
        assertNull(discoverAskTargetFor(true, "", "movie", "X", null, null, null))
    }

    @Test
    fun `no question once rated asked or switched off`() {
        assertNotNull(title)
        val target = DiscoverAskTarget(title, "tt1")
        val rated = DiscoverProfile(ratings = mapOf("tt1" to DiscoverRatingEntry(title, DiscoverRating.LIKE, 1L)))
        assertEquals(false, discoverShouldAsk(rated, target))
        assertEquals(false, discoverShouldAsk(DiscoverProfile(asked = setOf("tt1")), target))
        assertEquals(false, discoverShouldAsk(DiscoverProfile(settings = DiscoverSettings(ratingsEnabled = false)), target))
        assertEquals(false, discoverShouldAsk(DiscoverProfile(settings = DiscoverSettings(askAfterFilm = false)), target))
    }
}
