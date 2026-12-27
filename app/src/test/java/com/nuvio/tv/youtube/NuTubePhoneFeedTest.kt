package com.nuvio.tv.youtube

import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What nuTube's pages list on an upright phone, and in what order. */
class NuTubePhoneFeedTest {
    private fun item(id: String, short: Boolean = false, kind: YtKind = YtKind.VIDEO) = YtItem(
        kind = kind, videoId = id.takeIf { kind == YtKind.VIDEO }, title = id, author = null, thumbnail = null, badge = null, isLive = false, isShorts = short,
        channelId = id.takeIf { kind == YtKind.CHANNEL }, percentWatched = 0, source = mockk<MediaItem>(relaxed = true)
    )

    private fun row(name: String, count: Int, more: Boolean = false) = YtRow(name, List(count) { item("$name$it") }, canLoadMore = more)
    private val shorts = YtRow("Shorts", List(3) { item("s$it", short = true) })
    private val channels = YtRow("Channels", List(5) { item("c$it", kind = YtKind.CHANNEL) })

    private fun feed(page: YtUiState) = phoneFeed(page, "Shorts", "Most relevant", "Latest", "More")

    private fun PhoneFeed.names() = entries.map {
        when (it) {
            is PhoneEntry.Heading -> "# ${it.title}"
            is PhoneEntry.Video -> if (it.small) "small ${it.item.title}" else it.item.title
            is PhoneEntry.Short -> "short ${it.item.title}"
            is PhoneEntry.Gap -> "gap"
            is PhoneEntry.Cards -> "cards ${it.items.size}"
            is PhoneEntry.Channel -> "channel ${it.item.title}"
            is PhoneEntry.Channels -> "channels ${it.items.size}"
        }
    }

    @Test
    fun `Home is the recommendations, with Shorts after the second video, while there are more of them`() {
        val feed = feed(YtUiState(rows = listOf(row("r", 4, more = true), row("new", 3), shorts)))
        assertEquals(listOf("r0", "r1", "# Shorts", "short s0", "short s1", "gap", "r2", "r3"), feed.names())
        assertEquals(0, feed.endless)
    }

    @Test
    fun `then come Home's other rows, each video once`() {
        val again = YtRow("again", listOf(item("r0"), item("x")))
        val feed = feed(YtUiState(rows = listOf(row("r", 3), again, row("last", 1, more = true), row("not yet", 2))))
        assertEquals(listOf("r0", "r1", "r2", "x", "last0"), feed.names())
        assertEquals(2, feed.endless)
    }

    @Test
    fun `a search has two channels, then its videos`() {
        val feed = feed(YtUiState(subTitle = "Results", search = YtSearch("a"), rows = listOf(row("v", 3, more = true), channels, shorts)))
        assertEquals(listOf("channel c0", "channel c1", "v0", "v1", "# Shorts", "short s0", "short s1", "gap", "v2"), feed.names())
    }

    @Test
    fun `other pages show the first videos of each row, then the rest as one endless list`() {
        val again = YtRow("b", listOf(item("b0"), item("a1")))
        val feed = feed(YtUiState(tab = YtTab.GAMING, rows = listOf(row("a", 6), again, shorts, row("d", 5, more = true), row("e", 5))))
        assertEquals(
            listOf(
                "# a", "a0", "a1", "a2", "a3", "# b", "b0", "a1", "# Shorts", "short s0", "short s1", "gap", "# d", "d0", "d1", "d2", "d3", "# e", "e0", "e1", "e2", "e3",
                "# More", "a4", "a5", "d4"
            ),
            feed.names()
        )
        assertEquals(3, feed.endless)
    }

    @Test
    fun `what loads comes at the end`() {
        fun page(count: Int, more: Boolean) = feed(YtUiState(tab = YtTab.NEWS, rows = listOf(row("a", count, more), row("b", 6)))).names()
        val before = page(5, true)
        assertEquals(before, page(9, true).take(before.size))
        assertEquals(before, page(9, false).take(before.size))
        assertEquals("b5", page(9, false).last())
    }

    @Test
    fun `a page with one row goes on without a button`() {
        val feed = feed(YtUiState(tab = YtTab.MUSIC, rows = listOf(row("a", 9, more = true))))
        assertEquals(10, feed.entries.size)
        assertEquals(0, feed.endless)
    }

    @Test
    fun `Subscriptions has its channels first, and History small videos`() {
        val subs = YtSubsPage(relevant = row("rel", 1).items, shorts = shorts.items, channels = channels.items)
        assertEquals(
            listOf("channels 5", "# Most relevant", "rel0", "# Shorts", "short s0", "short s1", "gap", "# Latest", "n0"),
            feed(YtUiState(tab = YtTab.SUBSCRIPTIONS, subs = subs, grid = row("n", 1).items)).names()
        )
        assertEquals(listOf("small h0"), feed(YtUiState(subTitle = "History", yours = YtYours.HISTORY, grid = row("h", 1).items)).names())
        assertEquals(listOf("short s0", "short s1", "short s2"), feed(YtUiState(tab = YtTab.SHORTS, grid = shorts.items)).names())
    }

    @Test
    fun `four Shorts show, and each goes through them all`() {
        val many = YtRow("Shorts", List(9) { item("s$it", short = true) })
        val cards = feed(YtUiState(rows = listOf(row("r", 4), many))).entries.filterIsInstance<PhoneEntry.Short>()
        assertEquals(listOf("s0", "s1", "s2", "s3"), cards.map { it.item.title })
        assertEquals(9, cards[2].from.size)
    }

    @Test
    fun `the You page is a row of cards for each list, which See All opens`() {
        val rows = listOf(row("History", 3).copy(all = YtYours.HISTORY), row("Liked", 2).copy(all = YtYours.LIKED))
        val feed = feed(YtUiState(subTitle = "You", yours = YtYours.YOU, rows = rows))
        assertEquals(listOf("# History", "cards 3", "# Liked", "cards 2"), feed.names())
        assertEquals("the Library tab is the same page", feed.names(), feed(YtUiState(tab = YtTab.LIBRARY, rows = rows)).names())
        assertEquals(listOf(YtYours.HISTORY, YtYours.LIKED), feed.entries.filterIsInstance<PhoneEntry.Heading>().map { it.all })
    }

    @Test
    fun `no two things in a page share a key`() {
        val page = YtUiState(tab = YtTab.NEWS, rows = listOf(row("a", 5), row("a", 5), channels, shorts))
        val keys = feed(page).entries.map { it.key }
        assertEquals(keys.distinct(), keys)
    }
}
