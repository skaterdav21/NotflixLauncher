package com.nuvio.tv.music

import com.music.bitchord.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What Music sends to ListenBrainz, and the server addresses it takes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class MusicListenBrainzTest {
    private val song = Song(videoId = "v", title = "Night Drive", artist = "The Satellites", thumbnailUrl = null, albumName = "Velvet Room")

    @Test fun `a typed address is tidied, and a blank one is ListenBrainz`() {
        assertEquals(LISTENBRAINZ_SERVER, listenBrainzServer("  "))
        assertEquals("https://music.example.com", listenBrainzServer("music.example.com/"))
        assertEquals("http://192.168.1.5:4110/apis/listenbrainz", listenBrainzServer("http://192.168.1.5:4110/apis/listenbrainz/1"))
        assertNull(listenBrainzServer("not an address"))
    }

    @Test fun `a finished song is one dated listen`() {
        val body = listenBrainzBody(song, startedAtSec = 1_700_000_000, durationMs = 200_000)
        assertEquals("single", body.getString("listen_type"))
        val listen = body.getJSONArray("payload").getJSONObject(0)
        assertEquals(1_700_000_000, listen.getLong("listened_at"))
        val track = listen.getJSONObject("track_metadata")
        assertEquals("The Satellites", track.getString("artist_name"))
        assertEquals("Night Drive", track.getString("track_name"))
        assertEquals("Velvet Room", track.getString("release_name"))
        assertEquals(200_000, track.getJSONObject("additional_info").getLong("duration_ms"))
    }

    @Test fun `the song playing now carries no date`() {
        val body = listenBrainzBody(song, startedAtSec = null, durationMs = 0)
        assertEquals("playing_now", body.getString("listen_type"))
        assertFalse(body.getJSONArray("payload").getJSONObject(0).has("listened_at"))
    }
}
