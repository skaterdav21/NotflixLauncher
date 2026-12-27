package com.nuvio.tv.youtube

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import java.io.IOException
import java.net.URL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Links YouTube refuses: given up on at once, and never swapped under another player. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class NuTubeRefusedLinksTest {
    private val spec = DataSpec(Uri.parse("https://example.com/videoplayback"))

    private fun failed(error: IOException) = LoadErrorHandlingPolicy.LoadErrorInfo(
        LoadEventInfo(1L, spec, 0L), MediaLoadData(C.DATA_TYPE_MEDIA), error, 1
    )

    private fun status(code: Int) = HttpDataSource.InvalidResponseCodeException(code, null, null, emptyMap(), spec, ByteArray(0))

    @Test fun `refused links are not asked for again`() {
        val options = LoadErrorHandlingPolicy.FallbackOptions(2, 0, 4, 0)
        assertEquals(C.TIME_UNSET, RefusedLinksPolicy.getRetryDelayMsFor(failed(status(403))))
        assertNull(RefusedLinksPolicy.getFallbackSelectionFor(options, failed(status(403))))
    }

    @Test fun `a passing problem is still tried again`() {
        assertNotEquals(C.TIME_UNSET, RefusedLinksPolicy.getRetryDelayMsFor(failed(status(503))))
        assertNotEquals(C.TIME_UNSET, RefusedLinksPolicy.getRetryDelayMsFor(failed(IOException("connection lost"))))
    }

    @Test fun `links under another name leave the video's own alone`() {
        val own = YouTubeMpdServer.publish("abcdefghijk", "<MPD>nutube</MPD>".toByteArray())
        val music = YouTubeMpdServer.publish("abcdefghijk~music", "<MPD>music</MPD>".toByteArray())
        assertNotEquals(own, music)
        assertTrue(URL(own).readText().contains("nutube"))
        assertTrue(URL(music).readText().contains("music"))
    }
}
