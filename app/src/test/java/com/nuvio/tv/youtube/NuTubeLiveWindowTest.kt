package com.nuvio.tv.youtube

import androidx.media3.common.MimeTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NuTubeLiveWindowTest {
    @Test
    fun liveLinksAreToldApart() {
        assertEquals(MimeTypes.APPLICATION_M3U8, NuTubeLiveWindow.mimeOf("https://manifest.example/api/manifest/hls_variant/id/1/file/index.m3u8"))
        assertEquals(MimeTypes.APPLICATION_MPD, NuTubeLiveWindow.mimeOf("https://manifest.example/api/manifest/dash/id/1"))
        assertEquals(MimeTypes.APPLICATION_MPD, NuTubeLiveWindow.mimeOf("http://127.0.0.1:8080/abc.mpd"))
        assertNull(NuTubeLiveWindow.mimeOf("https://video.example/videoplayback?id=1"))
    }

    @Test
    fun theWindowPausesAndCloses() {
        NuTubeLiveWindow.open("abc", plays = true)
        NuTubeLiveWindow.toggle()
        assertFalse(NuTubeLiveWindow.playing)
        assertEquals("abc", NuTubeLiveWindow.videoId)
        NuTubeLiveWindow.close()
        assertNull(NuTubeLiveWindow.videoId)
    }

    @Test
    fun onlyTheHistoryPageItselfIsHistory() {
        assertTrue(YtUiState(subTitle = "History", yours = YtYours.HISTORY).isHistory)
        assertFalse(YtUiState(tab = YtTab.LIBRARY).isHistory)
        assertFalse(YtUiState(tab = YtTab.HOME).isHistory)
    }

    @Test
    fun aRefreshIsForThePageThatWasPulled() {
        val page = YtUiState(tab = YtTab.HOME)
        assertTrue(page.copy(loading = false).samePage(page))
        assertFalse(YtUiState(tab = YtTab.LIBRARY).samePage(page))
        assertFalse(page.copy(subTitle = "A channel").samePage(page))
    }
}
