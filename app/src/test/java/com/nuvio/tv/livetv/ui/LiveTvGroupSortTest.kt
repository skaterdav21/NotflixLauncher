package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.LiveUserState
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A–Z group sort with more than one playlist on screen.
 *
 * The guide's group list draws a heading per playlist, so with All playlists picked each
 * playlist's groups have to stay under their own heading. Narrowed to a single playlist there
 * is nothing to keep apart, and A–Z must read as one list rather than restarting per playlist.
 */
class LiveTvGroupSortTest {

    private fun channel(key: String, source: String, group: String) = LiveChannel(
        key = key,
        sourceId = source,
        sourceName = source,
        name = key,
        tvgId = null,
        tvgName = null,
        logo = null,
        groupId = group,
        group = group,
        number = 0,
        url = "http://example/$key"
    )

    // Two playlists, each with groups whose alphabetical order differs from the playlist order,
    // so a per-playlist sort and one big sort give visibly different results.
    private val channels = listOf(
        channel("a1", "one", "Zebra"),
        channel("a2", "one", "Alpha"),
        channel("b1", "two", "Yankee"),
        channel("b2", "two", "Bravo")
    )

    private fun titlesFor(playlist: String? = null): List<String> {
        val settings = LiveTvSettings(groupSort = "name", groupPlaylistHeadings = true, showAllChannelsGroup = false)
        // The guide narrows the list to one playlist after this call (LiveTvGuideScreen's
        // guideGroups), so the same narrowing is applied here to see the list the user gets.
        return buildUi(channels, LiveUserState(), settings, null, "", true)
            .groups
            .filter { it.sourceId != null && (playlist == null || it.sourceId == playlist) }
            .map { it.title }
    }

    @Test
    fun `all playlists sorts every group A to Z as one list`() {
        // The bug: this used to be Alpha, Zebra, Bravo, Yankee — playlist one A–Z, then
        // playlist two A–Z. All playlists must read as one big alphabetical list instead.
        assertEquals(listOf("Alpha", "Bravo", "Yankee", "Zebra"), titlesFor(null))
    }

    @Test
    fun `all playlists is alphabetical regardless of which playlist a group came from`() {
        val titles = titlesFor(null)
        assertEquals(titles.sorted(), titles)
    }

    @Test
    fun `one playlist picked sorts all of its groups A to Z`() {
        assertEquals(listOf("Alpha", "Zebra"), titlesFor("one"))
    }

    @Test
    fun `picking the other playlist sorts that one too`() {
        assertEquals(listOf("Bravo", "Yankee"), titlesFor("two"))
    }
}
