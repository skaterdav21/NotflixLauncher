package com.nuvio.tv.core.downloads

import com.nuvio.tv.core.downloads.VodDownloads.State
import com.nuvio.tv.core.downloads.VodDownloads.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * How the Downloads grid gathers its cards.
 *
 * A film is one card that plays. A series is one card that holds its episodes, because the
 * poster stands for the show and there is no single episode to play from it. The grouping key is
 * the title's id, so downloading three episodes of one show must not make three posters.
 */
class VodDownloadCardsTest {

    private fun item(
        id: String,
        title: String = "Show",
        contentId: String? = "show-1",
        season: Int? = null,
        episode: Int? = null,
        status: Status = Status.COMPLETE,
        startedAtMs: Long = 0L
    ) = VodDownloads.Item(
        id = id,
        title = title,
        filename = "$id.mkv",
        destinationId = "device",
        status = status,
        startedAtMs = startedAtMs,
        contentType = if (season != null) "series" else "movie",
        contentId = contentId,
        season = season,
        episode = episode
    )

    @Test
    fun `episodes of one show share a card`() {
        val cards = State(
            items = listOf(
                item("a", season = 1, episode = 1, startedAtMs = 1),
                item("b", season = 1, episode = 2, startedAtMs = 2),
                item("c", season = 1, episode = 3, startedAtMs = 3)
            )
        ).cards

        assertEquals(1, cards.size)
        assertEquals(3, cards.single().episodeCount)
        assertTrue(cards.single().isSeries)
    }

    @Test
    fun `two shows stay apart`() {
        val cards = State(
            items = listOf(
                item("a", contentId = "show-1", season = 1, episode = 1),
                item("b", contentId = "show-2", season = 1, episode = 1)
            )
        ).cards

        assertEquals(2, cards.size)
        assertEquals(setOf("show-1", "show-2"), cards.map { it.key }.toSet())
    }

    @Test
    fun `a film is a card of its own that is not a series`() {
        val card = State(items = listOf(item("film-1", title = "Film", contentId = "film-1")))
            .cards
            .single()

        assertFalse(card.isSeries)
        assertEquals(1, card.episodeCount)
        assertEquals("film-1", card.key)
    }

    @Test
    fun `two films do not collapse together`() {
        val cards = State(
            items = listOf(
                item("film-1", title = "One", contentId = "film-1"),
                item("film-2", title = "Two", contentId = "film-2")
            )
        ).cards

        assertEquals(2, cards.size)
    }

    @Test
    fun `episodes are ordered by season then episode, not by when they started`() {
        val card = State(
            items = listOf(
                item("s2e1", season = 2, episode = 1, startedAtMs = 1),
                item("s1e2", season = 1, episode = 2, startedAtMs = 2),
                item("s1e1", season = 1, episode = 1, startedAtMs = 3)
            )
        ).cards.single()

        assertEquals(listOf("s1e1", "s1e2", "s2e1"), card.items.map { it.id })
    }

    @Test
    fun `a show card counts as downloading while any episode is saving`() {
        val card = State(
            items = listOf(
                item("a", season = 1, episode = 1, status = Status.COMPLETE),
                item("b", season = 1, episode = 2, status = Status.DOWNLOADING)
            )
        ).cards.single()

        assertTrue(card.anyDownloading)
        assertEquals(listOf("b"), card.downloading.map { it.id })
    }

    @Test
    fun `a finished show card is not downloading`() {
        val card = State(
            items = listOf(item("a", season = 1, episode = 1, status = Status.COMPLETE))
        ).cards.single()

        assertFalse(card.anyDownloading)
    }

    /**
     * A series whose episode predates the season/episode fields, or a download taken before this
     * change, has no season: it must still draw as its own card rather than vanish.
     */
    @Test
    fun `an episode with no season number is its own card`() {
        val cards = State(
            items = listOf(
                item("a", contentId = "show-1", season = 1, episode = 1),
                item("old", contentId = "show-1", season = null, episode = null)
            )
        ).cards

        assertEquals(2, cards.size)
    }

    @Test
    fun `the card takes its title from the show, without an episode suffix`() {
        val card = State(
            items = listOf(item("a", title = "The Bear · S1 E1", season = 1, episode = 1))
        ).cards.single()

        assertEquals("The Bear", card.title)
    }
}
