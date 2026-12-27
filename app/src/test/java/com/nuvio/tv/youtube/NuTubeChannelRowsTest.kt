package com.nuvio.tv.youtube

import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a channel's page shows of the rows YouTube sends for it. */
class NuTubeChannelRowsTest {
    private fun item(kind: YtKind, title: String, videoId: String? = null, channelId: String? = null, thumbnail: String? = "pic") = YtItem(
        kind = kind, videoId = videoId, title = title, author = null, thumbnail = thumbnail, badge = null,
        isLive = false, channelId = channelId, percentWatched = 0, source = mockk<MediaItem>()
    )

    private fun video(id: String) = item(YtKind.VIDEO, "Video $id", videoId = id, channelId = "me")

    @Test
    fun `the link to all the channel's videos is left out with its row`() {
        val videos = YtRow("Uploads", listOf(video("a")))
        assertEquals(listOf(videos), channelRows(listOf(videos, YtRow("", listOf(item(YtKind.CHANNEL, "Videos", thumbnail = null)))), "me"))
        assertEquals(listOf(videos), channelRows(listOf(videos, YtRow("", listOf(item(YtKind.CHANNEL, "Videos", channelId = "me")))), "me"))
    }

    @Test
    fun `a link at the end of a row of videos goes, the videos stay`() {
        val row = YtRow("Uploads", listOf(video("a"), item(YtKind.CHANNEL, "Videos", thumbnail = "")))
        assertEquals(listOf(video("a").videoId), channelRows(listOf(row), "me").single().items.map { it.videoId })
    }

    @Test
    fun `other channels the channel features stay`() {
        val featured = YtRow("Friends", listOf(item(YtKind.CHANNEL, "Friend", channelId = "friend")))
        assertEquals(listOf(featured), channelRows(listOf(featured), "me"))
    }

    @Test
    fun `the second copy of the same videos is dropped`() {
        val rows = channelRows(listOf(YtRow("Videos", listOf(video("a"), video("b"))), YtRow("New Uploads", listOf(video("a"), video("b")))), "me")
        assertEquals(listOf("Videos"), rows.map { it.title })
        assertTrue(channelRows(emptyList(), "me").isEmpty())
    }
}
