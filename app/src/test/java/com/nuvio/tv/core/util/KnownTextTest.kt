package com.nuvio.tv.core.util

import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import com.nuvio.tv.R
import com.nuvio.tv.livetv.player.LiveTvPlaybackController
import com.nuvio.tv.livetv.player.describe
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class KnownTextTest {
    @Test
    fun everyMessageMatchesItself() {
        for ((english, id) in KnownText.messages) {
            val parts = List(english.split("%s").size - 1) { "part$it" }
            var sample = english
            for (part in parts) sample = sample.replaceFirst("%s", part)
            assertEquals(english, id to parts, KnownText.match(sample))
        }
    }

    @Test
    fun aComposedRecordingProblemPeelsFromTheOutside() {
        val dropped = "The connection dropped (timeout)"
        val busy = "$dropped while this box was playing another channel from the same provider " +
            "(many accounts allow only one connection at a time)"
        val (outer, outerParts) = KnownText.match("$busy; it reconnected where it could")!!
        assertEquals(R.string.iptv_problem_reconnected, outer)
        val (middle, middleParts) = KnownText.match(outerParts.single())!!
        assertEquals(R.string.iptv_problem_other_channel, middle)
        assertEquals(R.string.iptv_problem_dropped to listOf("timeout"), KnownText.match(middleParts.single()))
    }

    @Test
    fun otherWordsAreLeftAlone() {
        assertNull(KnownText.match("Some provider's own message"))
    }

    @Test
    fun everyLiveTvPlaybackErrorIsKnown() {
        val player = mockk<LiveTvPlaybackController>(relaxed = true)
        fun http(status: Int) = PlaybackException(
            "private",
            HttpDataSource.InvalidResponseCodeException(status, null, null, emptyMap(), mockk<DataSpec>(relaxed = true), ByteArray(0)),
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
        )
        val errors = listOf(401, 404, 429, 503, 418).map { http(it) } + listOf(
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
            PlaybackException.ERROR_CODE_DRM_LICENSE_EXPIRED,
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_UNSPECIFIED
        ).map { PlaybackException("private", null, it) }
        for (error in errors) player.describe(error).let { assertNotNull(it, KnownText.match(it)) }
        assertEquals(R.string.iptv_player_err_refused to listOf("403"), KnownText.match(player.describe(http(403))))
    }
}
