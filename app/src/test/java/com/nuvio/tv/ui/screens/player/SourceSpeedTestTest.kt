package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class SourceSpeedTestTest {
    private var now = 0L

    /** Gives [size] bytes at [bytesPerMs]. */
    private inner class Server(private var size: Long, private val bytesPerMs: Int) : DataSource {
        override fun open(dataSpec: DataSpec) = C.LENGTH_UNSET.toLong()
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (size <= 0) return C.RESULT_END_OF_INPUT
            val count = minOf(length.toLong(), size).toInt()
            size -= count
            now += count / bytesPerMs
            return count
        }
        override fun addTransferListener(transferListener: TransferListener) = Unit
        override fun getUri(): Uri? = null
        override fun close() = Unit
    }

    private fun test(size: Long, bytesPerMs: Int) = SourceSpeedTest.read(Server(size, bytesPerMs), "https://a/film") { now }

    @Test
    fun itMeasuresTheSpeed() {
        val result = test(1L shl 30, 2_500)
        assertTrue(result.answers)
        assertEquals(20_000_000.0, result.bitsPerSecond!!.toDouble(), 500_000.0)
        assertTrue("stops after a few seconds: $now", now <= 3_000)
    }

    @Test
    fun aSmallPlaylistSaysNothingAboutSpeed() {
        val result = test(4_000, 2_500)
        assertTrue(result.answers)
        assertNull(result.bitsPerSecond)
    }

    @Test
    fun anEmptyAnswerIsNone() = assertFalse(test(0, 2_500).answers)

    @Test
    fun headroomIsSpeedOverNeed() {
        // 9 GB in two hours needs 10 Mbit/s.
        val fast = SourceSpeedTest.Result(true, 20_000_000)
        assertEquals(2.0, SourceSpeedTest.headroom(fast, 9_000_000_000, 7_200_000)!!, 0.01)
        assertNull(SourceSpeedTest.headroom(fast, null, 7_200_000))
        assertNull(SourceSpeedTest.headroom(SourceSpeedTest.Result(true, null), 9_000_000_000, 7_200_000))
    }
}
