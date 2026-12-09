package com.nuvio.tv.youtube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * The YouTube feed's cards are keyed so that a re-order moves them rather than handing one card's
 * scroll position and focus to whatever took its place.
 *
 * The Home feed is re-sorted as each batch of rows arrives (`YouTubeViewModel.orderedHomeRows`),
 * so a key that followed the position would be worse than no key at all: the state would stay on
 * the slot while the content underneath changed.
 */
class YouTubeFeedKeyTest {

    private fun video(id: String?, title: String = "t") =
        cardKey(YtKind.VIDEO, videoId = id, channelId = null, reloadPageKey = null, title = title)

    private fun playlist(title: String) =
        cardKey(YtKind.PLAYLIST, videoId = null, channelId = null, reloadPageKey = null, title = title)

    private fun channel(id: String?, reload: String? = null, title: String = "Chan") =
        cardKey(YtKind.CHANNEL, videoId = null, channelId = id, reloadPageKey = reload, title = title)

    @Test
    fun `a video's key is its id, not its position`() {
        assertEquals("v:aaa", video("aaa"))
        assertNotEquals(video("aaa"), video("bbb"))
        // The same card keeps its key wherever it sits in the list.
        val reordered = listOf(video("bbb"), video("aaa")).map { it }
        assertEquals("v:aaa", reordered[1])
    }

    @Test
    fun `playlists are keyed by title, as the feed de-duplicates them`() {
        // The engine can list one playlist twice with different ids, so the title is the identity,
        // compared without case or surrounding space.
        assertEquals("p:mix", playlist("Mix"))
        assertEquals(playlist("Mix"), playlist("  MIX "))
    }

    @Test
    fun `a video with no id falls back to its title`() {
        assertEquals("v:Untitled", video(null, "Untitled"))
        assertEquals("v:", video(null, ""))
    }

    @Test
    fun `a channel prefers its id, then its reload key, then its title`() {
        assertEquals("c:UC123", channel("UC123", reload = "rk"))
        assertEquals("c:rk", channel(null, reload = "rk"))
        assertEquals("c:Chan", channel(null, null))
    }
}
