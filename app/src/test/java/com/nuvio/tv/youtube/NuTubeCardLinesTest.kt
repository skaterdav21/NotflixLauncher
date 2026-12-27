package com.nuvio.tv.youtube

import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Test

/** What a video's card says under its title. */
class NuTubeCardLinesTest {
    private fun lines(author: String?, meta: String?) = cardInfoLines(
        YtItem(
            kind = YtKind.VIDEO, videoId = "v", title = "t", author = author, meta = meta, thumbnail = null, badge = null, isLive = false,
            channelId = null, percentWatched = 0, source = mockk<MediaItem>(relaxed = true)
        )
    ).let { (channel, facts) -> channel to facts.split(Regex("[^\\w. ]")).map { it.trim() }.filter { it.isNotBlank() } }

    @Test
    fun `the channel's name is not said twice when only spaces part the line`() =
        assertEquals("Paul Fey" to listOf("2.4M", "12d ago"), lines("Paul Fey", "Paul Fey \u00A0 2.4M \u00A0 12d ago"))

    @Test
    fun `a post time is not taken for the channel`() =
        assertEquals(null, lines(null, "1 day ago • 24K views").first)

    @Test
    fun `a channel with ago in its name stays one`() =
        assertEquals("Chicago Fire", lines(null, "Chicago Fire • 24K views • 1 day ago").first)
}
