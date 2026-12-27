package com.nuvio.tv.youtube

import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class NuTubeQueueTest {
    private fun video(id: String, live: Boolean = false, short: Boolean = false) = YtItem(
        kind = YtKind.VIDEO, videoId = id, title = id, author = null, thumbnail = null, badge = null, isLive = live, isShorts = short,
        channelId = null, percentWatched = 0, source = mockk<MediaItem>(relaxed = true)
    )

    private fun ids() = NuTubeQueue.items.value.map { it.videoId }

    @After fun empty() = NuTubeQueue.items.value.forEach { NuTubeQueue.remove(it.videoId) }

    @Test fun `play next goes first, add goes last, nothing is there twice`() {
        NuTubeQueue.add(video("a")); NuTubeQueue.add(video("b")); NuTubeQueue.add(video("a"))
        assertEquals(listOf("a", "b"), ids())
        NuTubeQueue.playNext(video("b"))
        assertEquals(listOf("b", "a"), ids())
    }

    @Test fun `the video on now is never its own next`() {
        assertNull(NuTubeQueue.after("a"))
        NuTubeQueue.add(video("a"))
        assertNull(NuTubeQueue.after("a"))
        NuTubeQueue.add(video("b"))
        assertEquals("b", NuTubeQueue.after("a")?.videoId)
    }

    @Test fun `live and Shorts stay out`() {
        assertFalse(NuTubeQueue.canHold(video("a", live = true)))
        assertFalse(NuTubeQueue.canHold(video("a", short = true)))
    }

    @Test fun `the queue is the first row of nuTube's Home, and of nothing else`() {
        val home = YtUiState(rows = listOf(YtRow("Recommended", listOf(video("x")))))
        val (page, row) = withQueue(home, listOf(video("a"), video("b")), "Queue")
        assertEquals(listOf("Queue", "Recommended"), page.rows.map { it.title })
        assertEquals(listOf("a", "b"), row?.items?.map { it.videoId })
        assertNull(withQueue(home, emptyList(), "Queue").second)
        for (other in listOf(home.copy(tab = YtTab.MUSIC), home.copy(subTitle = "A channel"), home.copy(rows = emptyList()))) {
            assertEquals(other to null, withQueue(other, listOf(video("a")), "Queue"))
        }
    }
}
