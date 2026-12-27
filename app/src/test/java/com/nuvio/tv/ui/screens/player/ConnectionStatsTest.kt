package com.nuvio.tv.ui.screens.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.okhttp.OkHttpDataSource
import io.mockk.mockk
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ConnectionStatsTest {
    private val spec = DataSpec(Uri.parse("http://localhost/video"))

    private fun ParallelConnectionMeter.start(source: DataSource) = onTransferStart(source, spec, true)
    private fun ParallelConnectionMeter.end(source: DataSource) = onTransferEnd(source, spec, true)
    private fun ParallelConnectionMeter.got(source: DataSource, bytes: Int) = onBytesTransferred(source, spec, true, bytes)

    @Test
    fun `the next range carries on in the place that came free`() {
        val meter = ParallelConnectionMeter(2)
        val (a, b, c) = List(3) { mockk<DataSource>() }
        meter.start(a); meter.start(b)
        meter.got(a, 100); meter.got(b, 10)
        meter.end(a); meter.start(c); meter.got(c, 5); meter.end(b)
        assertEquals(
            listOf(ParallelConnectionMeter.Connection(true, 105), ParallelConnectionMeter.Connection(false, 10)),
            meter.connections()
        )
    }

    @Test
    fun `each connection has its own speed and total`() {
        val meter = ParallelConnectionMeter(4)
        val stats = ConnectionStats()
        val (a, b, idle) = List(3) { mockk<DataSource>() }
        meter.start(a); meter.start(b); meter.start(idle); meter.end(idle)
        stats.sample(meter, 1_000)
        meter.got(a, 2_500_000); meter.got(b, 1_250_000)
        meter.end(b) // Finished between two samples: still one of those in use
        val lines = stats.sample(meter, 2_000)
        assertEquals("2 in use   set to 4", lines[0].value)
        assertEquals(" 1:  20.0 Mbps   2 MB    2:  10.0 Mbps   1 MB", lines[1].value)
        assertEquals(" 3:   0.0 Mbps   0 MB", lines[2].value)
        assertEquals("1 in use   set to 4", stats.sample(meter, 3_000)[0].value)
    }

    @Test
    fun `nothing is shown for a stream on one connection, and a new stream starts afresh`() {
        val stats = ConnectionStats()
        assertTrue(stats.sample(null, 1_000).isEmpty())
        val first = ParallelConnectionMeter(2)
        val source = mockk<DataSource>()
        first.start(source); first.got(source, 5_000_000)
        stats.sample(first, 2_000)
        val second = ParallelConnectionMeter(2).apply { start(source) }
        assertEquals("...", stats.sample(second, 3_000).single().value)
    }

    @Test
    fun `a video read through the parallel source is counted in full`() {
        val size = 1024 * 1024
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val (from, to) = Regex("bytes=(\\d+)-(\\d*)").find(request.getHeader("Range") ?: "bytes=0-")!!.destructured
                val start = from.toInt()
                val end = to.toIntOrNull()?.coerceAtMost(size - 1) ?: (size - 1)
                return MockResponse().setResponseCode(206)
                    .setHeader("Content-Range", "bytes $start-$end/$size")
                    .setBody(Buffer().write(ByteArray(end - start + 1)))
            }
        }
        server.start()
        ParallelRangeDataSource.allocateChunk = { null }
        try {
            val meter = ParallelConnectionMeter(2)
            val source = ParallelRangeDataSource.Factory(
                OkHttpDataSource.Factory(OkHttpClient()).setTransferListener(meter), 2, 256L * 1024
            ).createDataSource()
            source.open(DataSpec(Uri.parse(server.url("/video").toString())))
            val buffer = ByteArray(64 * 1024)
            var read = 0
            while (true) { val n = source.read(buffer, 0, buffer.size); if (n < 0) break; read += n }
            source.close()
            assertEquals(size, read)
            assertTrue(meter.connections().sumOf { it.bytes } >= size)
            assertTrue(meter.connections().none { it.open })
        } finally {
            ParallelRangeDataSource.releaseRetainedSession()
            ParallelRangeDataSource.allocateChunk = { androidx.media3.exoplayer.upstream.DefaultAllocatorNative.createAllocation(it) }
            server.shutdown()
        }
    }
}
