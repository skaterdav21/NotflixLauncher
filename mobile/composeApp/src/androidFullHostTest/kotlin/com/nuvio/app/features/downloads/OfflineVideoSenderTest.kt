package com.nuvio.app.features.downloads

import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.coroutines.test.runTest
import kotlinx.io.files.Path
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class OfflineVideoSenderTest {
    @get:Rule val folder = TemporaryFolder()
    private val code = "abcdefghijkmnpqr"

    @Test
    fun usesTheRealHttpClientAndRetriesAnUnacknowledgedBlockWithoutSendingDifferentBytes() = runTest {
        val bytes = ByteArray(2 * 1024 * 1024 + 19) { it.toByte() }
        val input = folder.newFile("example.mkv").apply { writeBytes(bytes) }
        val file = ByteArrayOutputStream()
        var retryFrame: ByteArray? = null
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/notflix-offline/v1") { exchange ->
            try {
                val frame = exchange.requestBody.readBytes()
                check(exchange.requestHeaders.getFirst("Content-Length").toInt() == frame.size)
                val decrypted = OfflineTransferCipher.open(key("upload"), frame.copyOfRange(0, 12), frame.copyOfRange(12, frame.size))
                val plain = ByteBuffer.wrap(decrypted)
                val offset = plain.long
                if (offset == -1L) {
                    check(plain.long == bytes.size.toLong())
                    val title = ByteArray(plain.remaining()).also(plain::get).decodeToString()
                    check(title == "example.mkv")
                } else if (offset == 0L && retryFrame == null) {
                    retryFrame = frame
                    exchange.sendResponseHeaders(503, -1)
                    return@createContext
                } else {
                    if (offset == 0L) check(frame.contentEquals(retryFrame))
                    check(offset == file.size().toLong())
                    file.write(decrypted, plain.position(), plain.remaining())
                }
                val payload = ByteBuffer.allocate(16).putLong(file.size().toLong()).putLong(bytes.size.toLong()).array()
                val nonce = ByteArray(12).also(SecureRandom()::nextBytes)
                val ack = nonce + OfflineTransferCipher.seal(key("receipt"), nonce, payload)
                exchange.sendResponseHeaders(200, ack.size.toLong())
                exchange.responseBody.write(ack)
            } finally {
                exchange.close()
            }
        }
        server.start()
        try {
            val offsets = mutableListOf<Long>()
            transferOfflineFile(url(server), code, Path(input.path), input.name, bytes.size.toLong()) { offsets.add(it) }
            assertNotNull(retryFrame)
            assertContentEquals(bytes, file.toByteArray())
            assertEquals(listOf(2L * 1024 * 1024, bytes.size.toLong()), offsets)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun reportsLackOfSpaceFromTheTv() = runTest {
        val input = folder.newFile("example.mkv").apply { writeBytes(byteArrayOf(1)) }
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/notflix-offline/v1") { exchange ->
            exchange.requestBody.readBytes()
            exchange.sendResponseHeaders(413, -1)
            exchange.close()
        }
        server.start()
        try {
            val failure = assertFailsWith<OfflineTransferException> {
                transferOfflineFile(url(server), code, Path(input.path), input.name, 1L) {}
            }
            assertEquals(OfflineTransferFailure.TvFull, failure.reason)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun acceptsLocalQrAndRejectsPublicTargets() {
        val pairing = assertNotNull(parseOfflinePairing("notflix://offline-transfer/192.168.10.5:55020/$code"))
        assertEquals("192.168.10.5:55020", pairing.address)
        assertEquals(code, pairing.code)
        assertNull(parseOfflinePairing("notflix://offline-transfer/8.8.8.8:55020/$code"))
        assertNull(parseOfflinePairing("notflix://offline-transfer/192.168.10.5:55020/123456"))
    }

    private fun url(server: HttpServer): String = "http://127.0.0.1:${server.address.port}/notflix-offline/v1"

    private fun key(purpose: String) = MessageDigest.getInstance("SHA-256")
        .digest("notflix-offline-v1:$purpose:$code".encodeToByteArray())
}
