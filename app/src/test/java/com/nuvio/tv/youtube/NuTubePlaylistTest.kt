package com.nuvio.tv.youtube

import androidx.test.core.app.ApplicationProvider
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Previous and Next in the player: only for a video started from an opened playlist, and in its order. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class NuTubePlaylistTest {
    private lateinit var viewModel: YouTubeViewModel
    private val videos = List(3) { i ->
        YtItem(
            kind = YtKind.VIDEO, videoId = "v$i", title = "Video $i", author = null, meta = null, thumbnail = null,
            badge = null, isLive = false, channelId = null, percentWatched = 0, source = mockk<MediaItem>(relaxed = true)
        )
    }

    @Before fun setUp() {
        viewModel = YouTubeViewModel(ApplicationProvider.getApplicationContext(), mockk(relaxed = true))
    }

    private fun start(playlist: Boolean, video: Int) {
        viewModel._state.value = YtUiState(loading = false, grid = videos, subTitle = "Page", isPlaylist = playlist)
        viewModel.start(videos[video], videos) {}
    }

    @Test fun `a video from a channel or feed has neither`() {
        start(playlist = false, video = 1)
        assertFalse(viewModel.playsFromPlaylist("v1"))
    }

    @Test fun `a playlist plays in order, also after going back`() = runBlocking {
        start(playlist = true, video = 1)
        assertTrue(viewModel.playsFromPlaylist("v1"))
        assertFalse(viewModel.playsFromPlaylist("something YouTube picked"))
        assertEquals("v2", viewModel.pickNext("v1")?.videoId)
        assertEquals("v1", viewModel.pickNext("v0")?.videoId)
    }
}
