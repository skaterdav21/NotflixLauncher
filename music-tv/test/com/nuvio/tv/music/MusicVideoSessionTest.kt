package com.nuvio.tv.music

import com.music.bitchord.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicVideoSessionTest {
    private val online = Song("track", "Song", "Artist", null)

    private fun state(index: Int, repeat: RepeatMode = RepeatMode.OFF, size: Int = 3) =
        MusicPlayerStore.State(queue = List(size) { online.copy(videoId = "track$it") }, index = index, repeatMode = repeat)

    @Test fun yourOwnFilesHaveNoVideo() {
        assertTrue(online.hasMusicVideo())
        for (song in listOf(
            online.copy(localUri = "content://test/song"),
            online.copy(videoId = "local:1"),
            online.copy(videoId = "webdav:2"),
            online.copy(videoId = "navidrome:3")
        )) assertFalse(song.videoId, song.hasMusicVideo())
    }

    @Test fun nextAndPreviousStepThroughTheQueue() {
        assertEquals(2, musicVideoTarget(state(1), 1))
        assertEquals(0, musicVideoTarget(state(1), -1))
    }

    @Test fun theQueueEndsUnlessItRepeats() {
        assertNull(musicVideoTarget(state(2), 1))
        assertNull(musicVideoTarget(state(0), -1))
        assertEquals(0, musicVideoTarget(state(2, RepeatMode.ALL), 1))
        assertEquals(2, musicVideoTarget(state(0, RepeatMode.ALL), -1))
        assertNull(musicVideoTarget(state(0, RepeatMode.ALL, size = 1), 1))
        assertNull(musicVideoTarget(state(-1), 1))
    }

    @Test fun aVideoLeftWhileItLoadsKeepsTheSongsPlace() {
        assertEquals(70_000L, musicVideoPlace(70_000L, 0L, played = false))
        assertEquals(71_000L, musicVideoPlace(70_000L, 71_000L, played = false))
        assertEquals(0L, musicVideoPlace(70_000L, 0L, played = true)) // Wound back to its start
    }
}
