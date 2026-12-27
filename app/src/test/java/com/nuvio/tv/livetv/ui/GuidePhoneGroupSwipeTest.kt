package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.model.ChannelGroup
import org.junit.Assert.assertEquals
import org.junit.Test

class GuidePhoneGroupSwipeTest {

    @Test
    fun `a swipe follows the buttons, without search and locked groups`() {
        val groups = listOf(
            ChannelGroup(ChannelGroup.SEARCH, "Search", 0, special = true),
            ChannelGroup(ChannelGroup.FAVORITES, "Favorites", 4, special = true),
            ChannelGroup(ChannelGroup.ALL, "All channels", 90, special = true),
            ChannelGroup("adult", "Adult", 9, locked = true),
            ChannelGroup("news", "News", 12),
        )
        assertEquals(listOf(ChannelGroup.FAVORITES, ChannelGroup.ALL, "news"), swipeGroups(groups).map { it.id })
    }
}
