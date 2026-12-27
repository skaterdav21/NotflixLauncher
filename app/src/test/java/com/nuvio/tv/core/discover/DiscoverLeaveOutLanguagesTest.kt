package com.nuvio.tv.core.discover

import com.nuvio.tv.domain.model.DiscoverExclusions
import com.nuvio.tv.domain.model.DiscoverPick
import com.nuvio.tv.domain.model.discoverHistorySignature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscoverLeaveOutLanguagesTest {
    private fun pick(id: Int, language: String?, rating: Float = 7.5f) =
        DiscoverPick(tmdbId = id, tv = false, name = "t$id", rating = rating, votes = 500, genres = listOf(18), language = language)

    @Test
    fun `indian languages and chinese cover several original languages`() {
        val codes = discoverLeaveOutLanguageCodes(setOf(DISCOVER_LANGUAGE_INDIAN, "zh", "unknown"))
        assertTrue(codes.containsAll(listOf("hi", "ta", "te", "ml", "kn", "zh", "cn")))
        assertFalse("en" in codes)
    }

    @Test
    fun `a left-out language blocks its titles and nothing else`() {
        val exclusions = DiscoverExclusions(languages = discoverLeaveOutLanguageCodes(setOf(DISCOVER_LANGUAGE_INDIAN)))
        assertTrue(exclusions.blocks(pick(1, "te")))
        assertFalse(exclusions.blocks(pick(2, "en")))
        assertFalse(exclusions.blocks(pick(3, null)))
    }

    @Test
    fun `choosing languages rebuilds the pool, choosing none keeps the old signature`() {
        val plain = discoverHistorySignature(emptyList(), setOf(27))
        assertEquals(plain, discoverHistorySignature(emptyList(), setOf(27), emptySet()))
        assertNotEquals(plain, discoverHistorySignature(emptyList(), setOf(27), setOf("ko")))
    }

    @Test
    fun `a language marked not for me twice is avoided, once is not`() {
        val liked = (1..5).map { DiscoverTasteTitle("l$it", language = "en") to 1.0 }
        val twice = discoverTasteVector(liked + listOf(DiscoverTasteTitle("a", language = "hi") to -1.0, DiscoverTasteTitle("b", language = "hi") to -1.0))
        val once = discoverTasteVector(liked + listOf(DiscoverTasteTitle("a", language = "hi") to -1.0))
        assertEquals(setOf("hi"), twice.avoidedLanguages)
        assertTrue(once.avoidedLanguages.isEmpty())
    }

    @Test
    fun `a language the profile also loves is not avoided`() {
        val loved = (1..4).map { DiscoverTasteTitle("k$it", language = "ko") to 1.0 }
        val taste = discoverTasteVector(loved + listOf(DiscoverTasteTitle("a", language = "ko") to -1.0, DiscoverTasteTitle("b", language = "ko") to -1.0))
        assertTrue(taste.avoidedLanguages.isEmpty())
    }

    @Test
    fun `stretch picks skip an avoided language`() {
        val liked = (1..5).map { DiscoverTasteTitle("l$it", language = "en") to 1.0 }
        val taste = discoverTasteVector(liked + listOf(DiscoverTasteTitle("a", language = "hi") to -1.0, DiscoverTasteTitle("b", language = "hi") to -1.0))
        val picks = (1..20).map { pick(it, "en", rating = 6f) } + (21..60).map { pick(it, "hi") }
        val out = discoverAddStretch(picks, emptyMap(), taste)
        assertTrue(out.none { it.stretch })
        val open = discoverAddStretch(picks, emptyMap(), discoverTasteVector(liked))
        assertTrue(open.any { it.stretch && it.language == "hi" })
    }
}
