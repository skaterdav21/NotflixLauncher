package com.nuvio.tv.youtube

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The TV's Library tab and its page of related videos. */
class NuTubeTvPagesTest {
    private fun item(id: String, kind: YtKind = YtKind.VIDEO) = YtItem(
        kind = kind, videoId = id.takeIf { kind == YtKind.VIDEO }, title = id, author = null, thumbnail = null, badge = null, isLive = false,
        channelId = id.takeIf { kind == YtKind.CHANNEL }, percentWatched = 0, source = mockk<MediaItem>(relaxed = true)
    )
    private fun group(next: String?) = mockk<MediaGroup> { every { nextPageKey } returns next }
    private fun List<YtRow>.ids() = map { row -> row.items.map { it.title } }

    @Test fun `the related page has each video once and no empty rows`() {
        val rows = relatedPageRows(listOf(
            YtRow("Related", listOf(item("a"), item("c", YtKind.CHANNEL), item("b"))), YtRow("More", listOf(item("b"), item("d"))), YtRow("Channels", listOf(item("e", YtKind.CHANNEL)))
        ))
        assertEquals(listOf(listOf("a", "b"), listOf("d")), rows.ids())
    }

    @Test fun `a row's next page goes on its end, without what already shows`() {
        val first = group("1"); val next = group(null)
        val rows = listOf(YtRow("Related", listOf(item("a")), first, true), YtRow("More", listOf(item("b")), group("x"), true))
        val after = rows.withMore(first, listOf(item("b"), item("c")), next)
        assertEquals(listOf(listOf("a", "c"), listOf("b")), after.ids())
        assertFalse(after[0].canLoadMore)
        assertTrue(after[1].canLoadMore)
    }

    @Test fun `no answer ends the row where it is`() {
        val first = group("1")
        val after = listOf(YtRow("Related", listOf(item("a")), first, true)).withMore(first, emptyList(), null)
        assertEquals(listOf(listOf("a")), after.ids())
        assertFalse(after[0].canLoadMore)
    }

    @Test fun `the Library after a video has the new cards first and keeps what was loaded further on`() {
        val far = group("3")
        val old = listOf(YtRow("History", listOf(item("a"), item("b"), item("c")), far, true, YtYours.HISTORY), YtRow("Liked", listOf(item("l")), all = YtYours.LIKED))
        val fresh = listOf(YtRow("History", listOf(item("n"), item("a")), group("1"), true, YtYours.HISTORY), YtRow("Liked", listOf(item("m"), item("l")), all = YtYours.LIKED))
        val now = libraryRefreshed(old, fresh)
        assertEquals(listOf(listOf("n", "a", "b", "c"), listOf("m", "l")), now.ids())
        assertTrue(now[0].group === far)
    }

    @Test fun `only the History row's own card is taken out of the history`() {
        val watched = item("v"); val saved = item("v")
        val page = YtUiState(tab = YtTab.LIBRARY, rows = listOf(YtRow("History", listOf(watched), all = YtYours.HISTORY), YtRow("Watch Later", listOf(saved), all = YtYours.WATCH_LATER)))
        assertTrue(page.isInHistoryRow(watched))
        assertFalse(page.isInHistoryRow(saved))
        assertFalse(page.isFiltered)
    }
}
