package com.nuvio.tv.core.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.ByteBufferDataReader
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.IOException
import java.nio.ByteBuffer

/** The parts of one video read ahead of Play ([EarlyVideo]): each a run of bytes from some place in the file. */
internal class EarlyVideoBytes(private val room: Long) {
    class Part(val start: Long) {
        internal val blocks = ArrayList<ByteArray>()
        internal var size = 0L
    }

    private val parts = ArrayList<Part>()
    private var total = 0L
    private var full = false

    /** Where the link led, the whole file's length and what the server said, from the first answer. */
    @Volatile var uri: Uri? = null
        private set
    @Volatile var length: Long = C.LENGTH_UNSET.toLong()
        private set
    @Volatile var responseHeaders: Map<String, List<String>> = emptyMap()
        private set

    @Synchronized fun size(): Long = total
    @Synchronized fun isFull(): Boolean = full

    @Synchronized
    fun begin(start: Long, uri: Uri?, remaining: Long, headers: Map<String, List<String>>): Part {
        if (this.uri == null) {
            this.uri = uri
            responseHeaders = headers
            if (remaining != C.LENGTH_UNSET.toLong()) length = start + remaining
        }
        return Part(start).also(parts::add)
    }

    /** False when there is no more room: nothing was added. */
    @Synchronized
    fun add(part: Part, from: ByteArray, offset: Int, count: Int): Boolean {
        if (total + count > room) { full = true; return false }
        var done = 0
        while (done < count) {
            val at = (part.size % BLOCK).toInt()
            if (at == 0) part.blocks.add(ByteArray(BLOCK))
            val n = minOf(count - done, BLOCK - at)
            System.arraycopy(from, offset + done, part.blocks.last(), at, n)
            part.size += n
            done += n
        }
        total += count
        return true
    }

    /** The part that goes on longest from [position], or null when it isn't here. */
    @Synchronized
    fun at(position: Long): Part? =
        parts.filter { position >= it.start && position < it.start + it.size }.maxByOrNull { it.start + it.size }

    /** Copies up to [count] bytes from [position]; 0 at the part's end. */
    @Synchronized
    fun copy(part: Part, position: Long, count: Int, put: (ByteArray, Int, Int) -> Unit): Int {
        val inside = position - part.start
        val n = minOf(count.toLong(), part.size - inside, BLOCK - inside % BLOCK).toInt()
        if (n <= 0) return 0
        put(part.blocks[(inside / BLOCK).toInt()], (inside % BLOCK).toInt(), n)
        return n
    }

    private companion object { const val BLOCK = 256 * 1024 }
}

/** Keeps a copy of everything read through it; reading ends once there is no more room. */
@OptIn(UnstableApi::class)
internal class EarlyVideoRecorder(private val network: DataSource, private val bytes: EarlyVideoBytes) : DataSource by network {
    private var part: EarlyVideoBytes.Part? = null

    override fun open(dataSpec: DataSpec): Long {
        val remaining = network.open(dataSpec)
        part = bytes.begin(dataSpec.position, network.uri, remaining, network.responseHeaders)
        return remaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val n = network.read(buffer, offset, length)
        val into = part
        if (n > 0 && into != null && !bytes.add(into, buffer, offset, n)) throw IOException("Read enough")
        return n
    }

    class Factory(private val network: DataSource.Factory, private val bytes: EarlyVideoBytes) : DataSource.Factory {
        override fun createDataSource(): DataSource = EarlyVideoRecorder(network.createDataSource(), bytes)
    }
}

/** Gives the player the early bytes where it has them, then goes on over [network] from the very next one. */
@OptIn(UnstableApi::class)
internal class EarlyVideoSource(
    private val network: DataSource,
    private val url: String,
    private val bytes: EarlyVideoBytes
) : DataSource, ByteBufferDataReader {
    private var spec: DataSpec? = null
    private var part: EarlyVideoBytes.Part? = null
    private var position = 0L
    private var left = C.LENGTH_UNSET.toLong()
    private var networkOpen = false

    override fun addTransferListener(transferListener: TransferListener) = network.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long {
        spec = dataSpec
        position = dataSpec.position
        part = if (dataSpec.uri.toString() == url) bytes.at(position) else null
        if (part == null) return openNetwork(dataSpec)
        left = when {
            dataSpec.length != C.LENGTH_UNSET.toLong() -> dataSpec.length
            bytes.length != C.LENGTH_UNSET.toLong() -> bytes.length - position
            else -> C.LENGTH_UNSET.toLong()
        }
        return left
    }

    private fun openNetwork(dataSpec: DataSpec): Long {
        networkOpen = true
        return network.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        read(length, { from, at, n -> System.arraycopy(from, at, buffer, offset, n) }) { network.read(buffer, offset, length) }

    override fun supportsByteBufferRead(): Boolean = network is ByteBufferDataReader && network.supportsByteBufferRead()

    override fun read(buffer: ByteBuffer, length: Int): Int =
        read(length, { from, at, n -> buffer.put(from, at, n) }) { (network as ByteBufferDataReader).read(buffer, length) }

    private inline fun read(length: Int, noinline put: (ByteArray, Int, Int) -> Unit, fromNetwork: () -> Int): Int {
        if (length == 0) return 0
        val early = part ?: return fromNetwork()
        if (left == 0L) return C.RESULT_END_OF_INPUT
        val known = left != C.LENGTH_UNSET.toLong()
        val n = bytes.copy(early, position, if (known) minOf(length.toLong(), left).toInt() else length, put)
        if (n > 0) {
            position += n
            if (known) left -= n
            return n
        }
        part = null
        val asked = checkNotNull(spec)
        openNetwork(asked.buildUpon().setPosition(position)
            .setLength(if (asked.length == C.LENGTH_UNSET.toLong()) asked.length else left).build())
        return fromNetwork()
    }

    override fun getUri(): Uri? = if (networkOpen) network.uri else if (part != null) bytes.uri else null

    override fun getResponseHeaders(): Map<String, List<String>> =
        if (networkOpen) network.responseHeaders else if (part != null) bytes.responseHeaders else emptyMap()

    override fun close() {
        part = null
        if (networkOpen) {
            networkOpen = false
            network.close()
        }
    }

    class Factory(private val network: DataSource.Factory, private val url: String, private val bytes: EarlyVideoBytes) : DataSource.Factory {
        override fun createDataSource(): DataSource = EarlyVideoSource(network.createDataSource(), url, bytes)
    }
}
