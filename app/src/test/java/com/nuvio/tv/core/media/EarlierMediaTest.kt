package com.nuvio.tv.core.media

import com.nuvio.tv.core.media.EarlierMedia.Pending
import com.nuvio.tv.core.media.EarlierMedia.Scene
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EarlierMediaTest {
    private var now = 0L
    private val media = EarlierMedia(canReturn = { it != NUTUBE }, clock = { now })

    private fun home(vararg playing: String) = media.update(Scene(playing.toSet(), nuvioShown = true, watching = false))
    private fun film(vararg playing: String) = media.update(Scene(playing.toSet(), nuvioShown = true, watching = true))
    private fun title(vararg playing: String) =
        media.update(Scene(playing.toSet(), nuvioShown = true, watching = false, choosing = true))
    private fun otherApp(vararg playing: String) = media.update(Scene(playing.toSet(), nuvioShown = false, watching = false))

    @Test
    fun `a film in Nuvio - the song resumes once, after leaving it`() {
        home(SPOTIFY)
        film(SPOTIFY)
        film()
        now += HOUR
        assertEquals(Pending.NONE, media.pending)
        home()
        assertEquals(Pending.RESUME, media.pending)
        assertEquals(SPOTIFY, media.settle())
        assertNull(media.settle())
        home(SPOTIFY)
        assertNull(media.earlier)
    }

    @Test
    fun `a video in another app - waits for Nuvio, and for that app to stop`() {
        home(SPOTIFY)
        otherApp(SPOTIFY)
        otherApp()
        now += 3_000
        otherApp(YOUTUBE)
        now += HOUR
        otherApp() // paused there: not over yet
        assertEquals(Pending.NONE, media.pending)
        otherApp(YOUTUBE)
        home(YOUTUBE)
        assertEquals(Pending.REPLACE, media.pending)
        home()
        assertEquals(SPOTIFY, media.settle())
    }

    @Test
    fun `new music that keeps playing on Home replaces the old`() {
        home(SPOTIFY)
        otherApp(PLEXAMP)
        home(PLEXAMP)
        assertNull(media.settle())
        assertNull(media.earlier)
        assertEquals(PLEXAMP, media.background)
        film()
        assertEquals(PLEXAMP, media.earlier)
    }

    @Test
    fun `a song paused before the video is remembered but does not resume`() {
        home(SPOTIFY)
        home()
        now += 60_000
        film()
        home()
        assertEquals(SPOTIFY, media.earlier)
        assertEquals(Pending.NONE, media.pending)
    }

    @Test
    fun `paused by hand right before the video does not resume`() {
        home(SPOTIFY)
        media.pausedByHand()
        home()
        film()
        home()
        assertEquals(SPOTIFY, media.earlier)
        assertEquals(Pending.NONE, media.pending)
        // The next time it plays counts as usual.
        home(SPOTIFY)
        film()
        home()
        assertEquals(Pending.RESUME, media.pending)
    }

    @Test
    fun `a trailer stopped the song on the way to the film`() {
        home(SPOTIFY)
        title(SPOTIFY)
        title()
        now += 60_000
        film()
        title()
        assertEquals(Pending.RESUME, media.pending)
    }

    @Test
    fun `standby or the sleep timer during the film - remembered, never by itself`() {
        home(SPOTIFY)
        film()
        media.dropResume()
        home()
        assertEquals(SPOTIFY, media.earlier)
        assertEquals(Pending.NONE, media.pending)
    }

    @Test
    fun `the sleep timer during the wait after a film`() {
        home(SPOTIFY)
        film()
        home()
        media.dropResume()
        assertNull(media.settle())
    }

    @Test
    fun `a song that played on through the video needs nothing`() {
        home(SPOTIFY)
        film(SPOTIFY)
        home(SPOTIFY)
        assertNull(media.earlier)
        assertEquals(Pending.NONE, media.pending)
    }

    @Test
    fun `the next film before the wait is over still resumes afterwards`() {
        home(SPOTIFY)
        film()
        home()
        film()
        assertEquals(Pending.NONE, media.pending)
        home()
        assertEquals(SPOTIFY, media.settle())
    }

    @Test
    fun `a nuTube video carried on as audio is not something to return to`() {
        home(NUTUBE)
        film()
        assertNull(media.earlier)
    }

    private companion object {
        const val SPOTIFY = "EXTERNAL/spotify"
        const val YOUTUBE = "EXTERNAL/youtube"
        const val PLEXAMP = "EXTERNAL/plexamp"
        const val NUTUBE = "NUTUBE/nuvio"
        const val HOUR = 3_600_000L
    }
}
