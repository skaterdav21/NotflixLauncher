package com.nuvio.tv.music

import com.music.bitchord.data.model.Song
import com.nuvio.tv.music.spotifyweb.SpotifyTrack
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MusicSpotifyPageTest {
    private val tracks = (0 until 60).map { SpotifyTrack("t$it", "Song $it", "Artist") }

    private class Finder(val known: Set<Int> = emptySet(), val missing: Set<Int> = emptySet()) : MusicSpotifyPage.Finder {
        val asked = ArrayList<String>()
        override val pauseMs = 200L
        private fun song(t: SpotifyTrack) = Song("yt-${t.id}", t.title, t.artist, null)
        override suspend fun remembered(tracks: List<SpotifyTrack>) = tracks.filter { it.id.drop(1).toInt() in known }.associate { it.id to song(it) }
        override suspend fun find(track: SpotifyTrack): Song? { asked += track.id; return song(track).takeIf { track.id.drop(1).toInt() !in missing } }
        override suspend fun save() = Unit
    }

    private class Queue : MusicSpotifyPage.Queue {
        override var songs = emptyList<Song>()
        var index = -1
        override fun play(songs: List<Song>, index: Int) { this.songs = songs; this.index = index }
        override fun add(songs: List<Song>) { this.songs = (this.songs + songs).distinctBy { it.videoId } }
    }

    private fun TestScope.page(finder: Finder, queue: Queue = Queue()) =
        MusicSpotifyPage(backgroundScope, finder, queue) { onPage -> onPage(tracks.take(40)); onPage(tracks); tracks }.also { it.load() }

    @Test
    fun `rows show at once and get their songs in place, missing ones marked`() = runTest {
        val finder = Finder(known = setOf(1), missing = setOf(3))
        val page = page(finder)
        runCurrent()
        assertEquals(60, page.state.value.songs.size)
        assertEquals("yt-t1", page.state.value.songs[1].videoId)
        assertTrue(page.state.value.songs[50].isUnmatchedSpotify)
        advanceTime(60_000)
        assertEquals("Song 3", page.state.value.songs[3].title)
        assertTrue(page.state.value.songs[3].isMissingSpotify)
        assertEquals(1, page.state.value.songs.count { it.isUnmatchedSpotify })
        assertFalse("t1" in finder.asked) // It was found another day.
    }

    @Test
    fun `playing a row starts there and the rest joins the queue, also after leaving`() = runTest {
        val queue = Queue()
        val page = page(Finder(), queue)
        runCurrent()
        assertTrue(page.play(30))
        assertEquals("yt-t30", queue.songs[queue.index].videoId)
        page.close()
        advanceTime(60_000)
        assertEquals(60, queue.songs.size)
        assertEquals(59, queue.songs.indexOfFirst { it.videoId == "yt-t29" }.coerceAtLeast(queue.songs.indexOfFirst { it.videoId == "yt-t59" }))
    }

    @Test
    fun `leaving without playing stops the searches, and so does another queue`() = runTest {
        val left = Finder()
        page(left).also { runCurrent(); it.close() }
        advanceTime(60_000)
        assertTrue(left.asked.size <= MusicSpotifyMatcher.AT_ONCE)

        val replaced = Finder()
        val queue = Queue()
        val page = page(replaced, queue)
        runCurrent()
        page.play(0)
        page.close()
        queue.songs = listOf(Song("other", "Other", "Artist", null))
        advanceTime(60_000)
        assertEquals(1, queue.songs.size)
        assertTrue(replaced.asked.size < 20)
    }

    @Test
    fun `play skips songs YouTube Music doesn't have, and gives up when none are`() = runTest {
        val queue = Queue()
        val page = page(Finder(missing = setOf(0, 1)), queue)
        runCurrent()
        assertTrue(page.playAll())
        assertEquals("yt-t2", queue.songs[queue.index].videoId)
        assertFalse(page(Finder(missing = (0..59).toSet())).also { runCurrent() }.playAll())
    }

    @Test
    fun `shuffle starts with a song that was found`() = runTest {
        val queue = Queue()
        val page = page(Finder(missing = setOf(5)), queue)
        runCurrent()
        assertTrue(page.shuffle())
        assertEquals(0, queue.index)
        assertFalse(queue.songs.any { it.isUnmatchedSpotify })
        advanceTime(60_000)
        assertEquals(59, queue.songs.size)
    }

    private fun TestScope.advanceTime(ms: Long) { testScheduler.advanceTimeBy(ms); runCurrent() }
}
