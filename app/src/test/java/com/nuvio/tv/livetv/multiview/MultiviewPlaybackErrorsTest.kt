package com.nuvio.tv.livetv.multiview

import com.nuvio.tv.R
import androidx.media3.common.PlaybackException
import org.junit.Assert.assertEquals
import org.junit.Test

class MultiviewPlaybackErrorsTest {
    @Test
    fun `decoder failure reports shared device limits without private exception details`() {
        val failure = PlaybackException(
            "private provider URL and credentials", IllegalStateException("private license key"),
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        )
        assertEquals(
            R.string.iptv_multiview_error_decode,
            MultiviewPlaybackErrors.describe(failure),
        )
    }

    @Test
    fun `DRM and network errors use fixed recovery messages`() {
        assertEquals(
            R.string.iptv_multiview_error_drm,
            MultiviewPlaybackErrors.describe(
                PlaybackException("private", null, PlaybackException.ERROR_CODE_DRM_LICENSE_ACQUISITION_FAILED),
            ),
        )
        assertEquals(
            R.string.iptv_multiview_error_unreachable,
            MultiviewPlaybackErrors.describe(
                PlaybackException("private", null, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT),
            ),
        )
    }
}
