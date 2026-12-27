package com.nuvio.tv.core.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class EarlyVideoTest {
    private val url = "https://addon.example/film.mkv"
    private val file = ByteArray(900_000) { (it * 31 + it / 251).toByte() }
    private val opened = ArrayList<Long>()

    /** The file on a server that leads somewhere else and says how long it is. */
    private inner class Server(private val says: Boolean = true) : DataSource {
        private var at = 0
        private var end = 0
        override fun open(dataSpec: DataSpec): Long {
            opened += dataSpec.position
            at = dataSpec.position.toInt()
            end = if (dataSpec.length == C.LENGTH_UNSET.toLong()) file.size else at + dataSpec.length.toInt()
            return if (says) (end - at).toLong() else C.LENGTH_UNSET.toLong()
        }
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (at >= end) return C.RESULT_END_OF_INPUT
            val n = minOf(length, end - at, 7_001)
            file.copyInto(buffer, offset, at, at + n)
            at += n
            return n
        }
        override fun addTransferListener(transferListener: TransferListener) = Unit
        override fun getUri(): Uri = Uri.parse("https://cdn.example/film")
        override fun close() = Unit
    }

    private fun spec(position: Long, length: Long = C.LENGTH_UNSET.toLong()) =
        DataSpec.Builder().setUri(url).setPosition(position).setLength(length).build()

    private fun recorded(vararg parts: Pair<Long, Int>, says: Boolean = true, room: Long = 1L shl 20): EarlyVideoBytes {
        val bytes = EarlyVideoBytes(room)
        parts.forEach { (from, count) ->
            val source = EarlyVideoRecorder(Server(says), bytes)
            source.open(spec(from))
            val buffer = ByteArray(5_000)
            var left = count
            while (left > 0) left -= source.read(buffer, 0, minOf(left, buffer.size))
        }
        opened.clear()
        return bytes
    }

    private fun DataSource.rest(): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(11_111)
        while (true) {
            val n = read(buffer, 0, buffer.size)
            if (n == C.RESULT_END_OF_INPUT) return out.toByteArray()
            out.write(buffer, 0, n)
        }
    }

    @Test
    fun earlyBytesComeFirstAndTheNetworkGoesOnFromTheNextOne() {
        val player = EarlyVideoSource(Server(), url, recorded(0L to 300_000))
        assertEquals(file.size.toLong(), player.open(spec(0)))
        assertEquals("https://cdn.example/film", player.uri.toString())
        assertTrue(opened.isEmpty())
        assertArrayEquals(file, player.rest())
        assertEquals(listOf(300_000L), opened)
    }

    @Test
    fun theIndexAndTheResumePointAreFoundWhereTheyAre() {
        val bytes = recorded(0L to 40_000, 880_000L to 20_000, 500_000L to 260_000)
        val index = EarlyVideoSource(Server(), url, bytes)
        assertEquals(20_000L, index.open(spec(880_000)))
        assertArrayEquals(file.copyOfRange(880_000, 900_000), index.rest())
        assertTrue(opened.isEmpty())
        val middle = EarlyVideoSource(Server(), url, bytes)
        middle.open(spec(510_123))
        assertArrayEquals(file.copyOfRange(510_123, 900_000), middle.rest())
        assertEquals(listOf(760_000L), opened)
    }

    @Test
    fun aPlaceThatWasNotReadComesFromTheNetwork() {
        val player = EarlyVideoSource(Server(), url, recorded(0L to 40_000))
        player.open(spec(600_000))
        assertEquals(listOf(600_000L), opened)
        assertArrayEquals(file.copyOfRange(600_000, 900_000), player.rest())
    }

    @Test
    fun aPieceWithALengthEndsThere() {
        val bytes = recorded(0L to 40_000)
        val inside = EarlyVideoSource(Server(), url, bytes)
        assertEquals(1_000L, inside.open(spec(100, 1_000)))
        assertArrayEquals(file.copyOfRange(100, 1_100), inside.rest())
        val across = EarlyVideoSource(Server(), url, bytes)
        across.open(spec(30_000, 20_000))
        assertArrayEquals(file.copyOfRange(30_000, 50_000), across.rest())
    }

    @Test
    fun aServerThatDoesNotSayTheLengthStillPlaysToTheEnd() {
        val player = EarlyVideoSource(Server(says = false), url, recorded(0L to 40_000, says = false))
        assertEquals(C.LENGTH_UNSET.toLong(), player.open(spec(0)))
        assertArrayEquals(file, player.rest())
    }

    @Test
    fun readingStopsWhenThereIsNoMoreRoom() {
        val bytes = EarlyVideoBytes(100_000)
        val source = EarlyVideoRecorder(Server(), bytes)
        source.open(spec(0))
        val buffer = ByteArray(5_000)
        val failed = runCatching { while (true) source.read(buffer, 0, buffer.size) }
        assertTrue(failed.isFailure)
        assertTrue(bytes.isFull())
        assertTrue(bytes.size() <= 100_000)
        val player = EarlyVideoSource(Server(), url, bytes)
        player.open(spec(0))
        assertArrayEquals(file, player.rest())
    }

    @Test
    fun smallDevicesReadLessAndNoneWithoutMemory() {
        val plenty = 400L shl 20
        assertEquals(EarlyVideo.FULL, EarlyVideo.amount(memoryShort = false, smallDevice = false, roomInApp = plenty))
        assertEquals(EarlyVideo.SMALL, EarlyVideo.amount(memoryShort = false, smallDevice = true, roomInApp = plenty))
        assertEquals(EarlyVideo.SMALL, EarlyVideo.amount(memoryShort = false, smallDevice = false, roomInApp = 40L shl 20))
        assertNull(EarlyVideo.amount(memoryShort = false, smallDevice = true, roomInApp = 10L shl 20))
        assertNull(EarlyVideo.amount(memoryShort = true, smallDevice = false, roomInApp = plenty))
    }

    @Test
    fun onlyPlainVideoFilesOnTheInternet() {
        assertTrue(EarlyVideo.suits(url, null))
        assertFalse(EarlyVideo.suits("https://tv.example/live/index.m3u8?x=1", null))
        assertFalse(EarlyVideo.suits(url, "disc.iso"))
        assertFalse(EarlyVideo.suits("http://127.0.0.1:8090/stream", null))
        assertFalse(EarlyVideo.suits("magnet:?xt=urn:btih:abc", null))
    }
}
