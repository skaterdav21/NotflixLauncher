package com.nuvio.tv.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class MusicSpotifyMatchKeyTest {

    @Test
    fun `official audio and brackets do not stop a local match`() {
        assertEquals(
            MusicMatchKeys.song("Nightcall", "Kavinsky"),
            MusicMatchKeys.song("Nightcall (Official Audio)", "Kavinsky")
        )
        assertEquals(
            MusicMatchKeys.song("Nightcall", "Kavinsky"),
            MusicMatchKeys.song("Nightcall [Lyrics]", "Kavinsky")
        )
    }

    @Test
    fun `remaster and feature suffixes are ignored`() {
        assertEquals(
            MusicMatchKeys.song("Dreams", "Fleetwood Mac"),
            MusicMatchKeys.song("Dreams - Remastered 2004", "Fleetwood Mac")
        )
        assertEquals(
            MusicMatchKeys.song("Stay", "The Kid LAROI"),
            MusicMatchKeys.song("Stay feat. Justin Bieber", "The Kid LAROI")
        )
    }

    @Test
    fun `artist separators keep the lead artist`() {
        assertEquals(
            MusicMatchKeys.song("Song", "Artist"),
            MusicMatchKeys.song("Song", "Artist, Guest")
        )
        assertEquals(
            MusicMatchKeys.song("Song", "Artist"),
            MusicMatchKeys.song("Song", "Artist & Guest")
        )
    }

    @Test
    fun `punctuation and case do not matter`() {
        assertEquals(
            MusicMatchKeys.song("Don't Stop Me Now", "Queen"),
            MusicMatchKeys.song("dont stop me now", "QUEEN")
        )
    }

    @Test
    fun `different songs stay different`() {
        assertNotEquals(
            MusicMatchKeys.song("Intro", "Artist A"),
            MusicMatchKeys.song("Intro", "Artist B")
        )
        assertNotEquals(
            MusicMatchKeys.song("Song One", "Artist"),
            MusicMatchKeys.song("Song Two", "Artist")
        )
    }

    @Test
    fun `live and remix versions are not collapsed into the studio track`() {
        val studio = MusicMatchKeys.song("Song", "Artist")
        assertNotEquals(studio, MusicMatchKeys.song("Song (Live)", "Artist"))
        assertNotEquals(studio, MusicMatchKeys.song("Song - Remix", "Artist"))
        assertNotEquals(
            MusicMatchKeys.song("Song (Live)", "Artist"),
            MusicMatchKeys.song("Song - Remix", "Artist")
        )
    }
}
