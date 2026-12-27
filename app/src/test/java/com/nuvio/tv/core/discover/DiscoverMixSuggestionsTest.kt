package com.nuvio.tv.core.discover

import com.nuvio.tv.domain.model.DiscoverPick
import org.junit.Assert.assertEquals
import org.junit.Test

class DiscoverMixSuggestionsTest {
    private fun pick(id: Int, name: String = "Show $id", tv: Boolean = true) = DiscoverPick(id, tv, name)

    @Test
    fun `shows several seeds suggest come first, then the higher placed`() {
        val ranked = rankDiscoverMixSuggestions(
            listOf(listOf(pick(1), pick(2), pick(3)), listOf(pick(4), pick(3))),
            emptySet(),
            emptySet()
        )
        assertEquals(listOf(3, 1, 4, 2), ranked.map { it.tmdbId })
    }

    @Test
    fun `the mix's own shows and films are left out`() {
        val ranked = rankDiscoverMixSuggestions(
            listOf(listOf(pick(1), pick(2, "The Office"), pick(3, tv = false), pick(4))),
            setOf(1),
            setOf(com.nuvio.tv.domain.model.discoverNormalizedName("The Office"))
        )
        assertEquals(listOf(4), ranked.map { it.tmdbId })
    }
}
