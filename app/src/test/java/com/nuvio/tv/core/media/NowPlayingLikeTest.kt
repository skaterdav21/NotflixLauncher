package com.nuvio.tv.core.media

import com.nuvio.tv.music.StoredSong
import com.nuvio.tv.radio.RadioSongLike
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NowPlayingLikeTest {
    private val love = StoredSong(videoId = "1", title = "Love", artist = "Artist")
    private val loveStory = StoredSong(videoId = "2", title = "Love Story", artist = "Artist")
    private val songs = listOf(loveStory, love)

    private fun info(source: NowPlayingSource, title: String, subtitle: String, videoId: String? = null) =
        NowPlayingInfo("app", "App", title, subtitle, null, true, true, true, source, videoId = videoId)

    @Test
    fun `another app's song is found by its title and artist, not by part of its title`() {
        fun liked(title: String) =
            NowPlayingLike.findAll(songs, NowPlayingLike.named(info(NowPlayingSource.EXTERNAL, title, "Artist"), null)!!)
        assertEquals(listOf(love), liked("Love"))
        assertEquals(listOf(loveStory), liked("Love Story"))
        assertEquals(emptyList<StoredSong>(), liked("Love Me"))
    }

    @Test
    fun `no heart without an artist, or for a nuTube video`() {
        assertNull(NowPlayingLike.named(info(NowPlayingSource.EXTERNAL, "Episode 4", ""), null))
        assertNull(NowPlayingLike.named(info(NowPlayingSource.NUTUBE, "Video", "Channel", "v"), null))
    }

    @Test
    fun `radio likes the song on air, once its own station says it`() {
        val station = info(NowPlayingSource.RADIO, "Station", "Artist - Love", "radio:a")
        assertNull(NowPlayingLike.named(station, null))
        assertNull(NowPlayingLike.named(station, RadioSongLike.OnAir("radio:b", "Artist - Love")))
        val named = NowPlayingLike.named(station, RadioSongLike.OnAir("radio:a", "Artist - Love"))
        assertEquals(listOf(love), NowPlayingLike.findAll(songs, named!!))
    }
}
