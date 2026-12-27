package com.nuvio.tv.music

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.music.bitchord.data.model.Song
import com.nuvio.tv.radio.RadioSongLike
import com.nuvio.tv.radio.RadioStation
import com.nuvio.tv.youtube.AccountScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** The heart in the radio player takes the song on air out of Liked Songs again. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class MusicRadioHeartTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val station = RadioStation("s1", "Station", "https://a.invalid/1", null, "Netherlands", "NL", listOf("pop")).toSong()

    @Before fun openMusic() {
        val opening = CoroutineScope(Dispatchers.Main).launch { MusicRuntime.attach(1, AccountScope.MUSIC) {} }
        repeat(100) { if (opening.isActive) { Thread.sleep(20); ShadowLooper.idleMainLooper() } }
        assertTrue(opening.isCompleted)
    }

    @After fun closeMusic() { MusicRuntime.current?.close(context) }

    @Test fun `pressing Liked takes every version of the song out and leaves the others`() {
        val other = Song("other", "Something Else", "Miss Montreal", null)
        listOf(
            Song("single", "Being Alone at Christmas", "Miss Montreal", null),
            Song("album", "Being Alone at Christmas", "Miss Montreal", null),
            other
        ).forEach(MusicLibrary::toggleLike)
        RadioSongLike.noteOnAir(station.videoId, "Miss Montreal - Being alone at Christmas")
        RadioSongLike.toggleOnAir(context, station)
        assertEquals(listOf(other.videoId), MusicLibrary.liked.value.map { it.videoId })
    }
}
