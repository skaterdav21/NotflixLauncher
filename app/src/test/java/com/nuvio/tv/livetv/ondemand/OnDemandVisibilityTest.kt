package com.nuvio.tv.livetv.ondemand

import org.junit.Assert.assertEquals
import org.junit.Test

class OnDemandVisibilityTest {

    private fun copy(id: String, playlist: String = "p1", category: String = "fr") = VodItem(
        playlistId = playlist, kind = VodKind.SERIES, id = id, name = "Show $id", icon = null,
        categoryId = category, ext = null, tmdbId = "1", year = 2020, rating = null, addedSec = 0L
    )

    private val french = copy("1", category = "fr")
    private val english = copy("2", category = "en")
    private val otherPlaylist = copy("3", playlist = "p2", category = "fr")

    private fun ids(list: List<VodItem>) = list.map { it.id }

    @Test
    fun `copies in hidden categories are left out`() {
        val out = OnDemandVisibility.allowed(
            listOf(french, english), null, setOf(OnDemandVisibility.categoryUid(english)), emptySet()
        ) { false }
        assertEquals(listOf("1"), ids(out))
    }

    @Test
    fun `copies in hidden playlists are left out`() {
        val out = OnDemandVisibility.allowed(listOf(french, otherPlaylist), null, emptySet(), setOf("p2")) { false }
        assertEquals(listOf("1"), ids(out))
    }

    @Test
    fun `locked copies are left out`() {
        val out = OnDemandVisibility.allowed(listOf(french, english), null, emptySet(), emptySet()) { it.id == "2" }
        assertEquals(listOf("1"), ids(out))
    }

    @Test
    fun `the title that was opened always stays`() {
        val out = OnDemandVisibility.allowed(
            listOf(french, english), english, setOf(OnDemandVisibility.categoryUid(english)), emptySet()
        ) { true }
        assertEquals(listOf("2"), ids(out))
    }
}
