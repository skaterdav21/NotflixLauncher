package com.nuvio.tv.youtube

import com.liskovsoft.youtubeapi.community.ChannelTab
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NuTubeChannelTabsTest {
    private val video = YtItem(kind = YtKind.VIDEO, videoId = "a", title = "A", author = null, meta = null, thumbnail = null, badge = null, isLive = false, channelId = "c", percentWatched = 0, source = mockk())
    private val home = listOf(YtRow("Videos", listOf(video), null, false))
    private val shorts = ChannelTab(ChannelTab.Kind.SHORTS, "x")
    private val page = YtUiState(loading = false, subTitle = "C", rows = home, channel = NuTubeChannel("c", "C", tabs = listOf(shorts)))

    @Test fun `a tab loads under the header and Home comes back as it was`() {
        val away = page.onChannelTab(shorts, homeWhole = true)
        assertTrue(away.loading && away.rows.isEmpty() && away.shortsOnly)
        val back = away.copy(loading = false, grid = listOf(video)).onChannelTab(null, homeWhole = true)
        assertEquals(home, back.rows)
        assertTrue(!back.loading && back.grid.isEmpty() && !back.shortsOnly)
    }

    @Test fun `Home left while it was still loading is asked again`() {
        assertTrue(page.onChannelTab(shorts, homeWhole = false).onChannelTab(null, homeWhole = true).loading)
    }

    @Test fun `Home stands first, and no tabs show before the page has answered`() {
        assertEquals(listOf(null, shorts), page.channel!!.allTabs)
        assertTrue(NuTubeChannel("c", "C").allTabs.isEmpty())
    }

    @Test fun `the wide banner is the whole picture`() {
        assertEquals(
            "https://yt3.googleusercontent.com/abc=w1920-fcrop64=1,00000000ffffffff-k-c0xffffffff-no-nd-rj",
            wideBanner("https://yt3.googleusercontent.com/abc=w2560-fcrop64=1,00005a57ffffa5a8-k-c0xffffffff-no-nd-rj")
        )
        assertEquals("https://example.com/plain.jpg", wideBanner("https://example.com/plain.jpg"))
    }

    @Test fun `only videos go in the player's row`() {
        assertEquals(listOf(video), playerRowVideos(listOf(video, video.copy(kind = YtKind.CHANNEL, videoId = null))))
        assertFalse(playerRowVideos(listOf(video)).isEmpty())
    }
}
