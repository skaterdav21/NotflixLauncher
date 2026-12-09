package com.nuvio.tv.core.downloads

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import com.nuvio.tv.livetv.record.SmbClient
import com.nuvio.tv.livetv.record.SmbConfig
import jcifs.smb.SmbRandomAccessFile
import java.io.IOException

/**
 * Plays a downloaded file straight off the SMB share, for a download kept on a home server
 * instead of this device.
 *
 * This is streaming from the server, not offline playback: the share has to be reachable, and a
 * seek costs a round trip to it, so seeking is slower than on a local file.
 */
@OptIn(UnstableApi::class)
internal class SmbDownloadDataSource(
    private val config: SmbConfig
) : BaseDataSource(true) {

    companion object {
        /** The scheme a download on a share is played through. */
        const val SCHEME = "smb"

        /**
         * One read-ahead request's worth. Large enough to swallow an MKV's seek index in one go,
         * small enough that holding it costs nothing next to the player's own buffers.
         */
        private const val READ_AHEAD_BYTES = 512 * 1024

        /** Puts a download's path on the share into a URI the player can carry. */
        fun uriFor(relative: String): Uri = Uri.Builder()
            .scheme(SCHEME)
            .authority("download")
            .path(relative)
            .build()

        /**
         * The share-relative path in [uri], or null when it is not one of ours.
         *
         * Decoded on purpose: [Uri.path] returns the escaped form, so a saved filename containing
         * a space arrives as `%20`. jcifs then looks for a file literally named "...%20...", which
         * does not exist — the share holds a real space. Upload writes the plain name, so reading
         * has to ask for the plain name too.
         */
        fun pathOf(uri: Uri): String? {
            if (!uri.scheme.equals(SCHEME, ignoreCase = true)) return null
            return uri.path
                ?.removePrefix("/")
                ?.let { Uri.decode(it) }
                ?.takeIf { it.isNotBlank() }
        }
    }

    private var file: SmbRandomAccessFile? = null
    private var uri: Uri? = null
    /** The share-relative path this source has open, so close() can hand the handle back. */
    private var path: String? = null
    private var bytesRemaining: Long = C.LENGTH_UNSET.toLong()
    private var opened = false

    /**
     * Read-ahead buffer, and the position on the share it starts at.
     *
     * jcifs-ng's [SmbRandomAccessFile] holds no read buffer of its own — its only state is a file
     * pointer and a single byte — so every read() it is given becomes its own SMB2 request. That
     * is fine for a few large reads but ruinous for an extractor: Media3 reads EBML ids and
     * element sizes one byte at a time, and an MKV's seek index at the end of the file is parsed
     * the same way. Over a share, each of those is a round trip, so a single index read took
     * minutes and playback never started.
     *
     * Buffering here turns those into one request per [READ_AHEAD_BYTES] instead.
     */
    private var readAhead: ByteArray? = null
    private var bufferStart = 0L
    private var bufferLength = 0
    /** Where the next unconsumed byte sits inside [readAhead]. */
    private var bufferOffset = 0

    // Diagnostics: how a playback's reads were actually served. Kept at debug level so a future
    // report can show whether buffering is working instead of guessing.
    private var readCalls = 0L
    private var bytesRead = 0L
    private var networkReads = 0L
    private var openedAtMs = 0L

    /** Reads at least this big go straight to the share instead of through the buffer. */
    private val BYPASS_BUFFER_BYTES = 256 * 1024

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        val path = pathOf(dataSpec.uri)
            ?: throw IOException("Not a shared-drive download: ${dataSpec.uri}")
        // Logged because a share that cannot be opened otherwise fails silently: the player only
        // says "Starting stream" and the reason never reaches the screen.
        android.util.Log.i(
            "SMB_PLAY",
            "open share=${config.host}/${config.share} path=$path " +
                "position=${dataSpec.position} length=${dataSpec.length}"
        )
        val handle = SmbHandlePool.borrow(config, path)
        if (handle == null) {
            android.util.Log.w("SMB_PLAY", "open FAILED path=$path (share unreachable or file missing)")
            throw IOException("Could not open $path on the shared drive")
        }
        try {
            handle.seek(dataSpec.position)
        } catch (error: IOException) {
            SmbHandlePool.giveBack(config, path, handle, reusable = false)
            throw error
        }
        file = handle
        uri = dataSpec.uri
        this.path = path
        // The caller may ask for a fixed length (a byte range); otherwise read to the end.
        bytesRemaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.length
        else (handle.length() - dataSpec.position).coerceAtLeast(0L)
        // A new open means a new position, so anything buffered belongs to somewhere else.
        bufferStart = dataSpec.position
        bufferLength = 0
        bufferOffset = 0
        readCalls = 0L
        bytesRead = 0L
        networkReads = 0L
        openedAtMs = android.os.SystemClock.elapsedRealtime()
        opened = true
        transferStarted(dataSpec)
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        val handle = file ?: throw IOException("The shared drive is not open")
        readCalls++

        // A large read is a payload block. Take what the buffer already holds, then read the rest
        // straight from the share rather than copying it through the buffer as well.
        if (length >= BYPASS_BUFFER_BYTES) {
            var written = 0
            if (bufferLength > 0) {
                written = drainBuffer(buffer, offset, length)
            }
            val remainingWanted = length - written
            if (remainingWanted > 0) {
                val toRead = boundedReadLength(remainingWanted.toLong()).toInt()
                if (toRead > 0) {
                    // Anything still buffered is behind us, so the next unbuffered byte is here.
                    handle.seek(bufferStart + bufferLength)
                    val read = handle.read(buffer, offset + written, toRead)
                    if (read > 0) {
                        networkReads++
                        bytesRead += read
                        bytesRemaining -= read
                        bytesTransferred(read)
                        written += read
                    }
                }
            }
            return if (written > 0) written else C.RESULT_END_OF_INPUT
        }

        // Small read: serve it from the buffer, refilling first when it is empty.
        if (bufferLength <= 0) {
            if (!fillBuffer(handle, bufferStart + bufferLength)) return C.RESULT_END_OF_INPUT
        }
        val count = drainBuffer(buffer, offset, length)
        if (count <= 0) return C.RESULT_END_OF_INPUT
        bytesRead += count
        bytesRemaining -= count
        bytesTransferred(count)
        return count
    }

    /**
     * Copies at most [length] bytes out of the read-ahead buffer into [buffer].
     *
     * Advances an offset instead of shifting the remainder down. Shifting made each 1-byte read
     * copy the whole buffer, so an extractor that reads bytes one at a time cost O(n²) — 27,544
     * reads of an AVI took six seconds with only one network request. The offset makes it O(1).
     */
    private fun drainBuffer(buffer: ByteArray, offset: Int, length: Int): Int {
        if (bufferLength <= 0) return 0
        val source = readAhead ?: return 0
        val take = minOf(bufferLength, length)
        System.arraycopy(source, bufferOffset, buffer, offset, take)
        bufferOffset += take
        bufferLength -= take
        bufferStart += take.toLong()
        return take
    }

    /** How many bytes may be asked for without running past this source's end. */
    private fun boundedReadLength(wanted: Long): Long =
        if (bytesRemaining == C.LENGTH_UNSET.toLong()) wanted
        else minOf(wanted, bytesRemaining).coerceAtLeast(0L)

    /**
     * Refills the read-ahead buffer from [from] on the share.
     *
     * Returns false at end of input. The loop matters: jcifs caps one request at the negotiated
     * max read size (often 64 KB), so a 512 KB refill is a handful of requests, not one.
     */
    private fun fillBuffer(handle: SmbRandomAccessFile, from: Long): Boolean {
        val capacity = boundedReadLength(READ_AHEAD_BYTES.toLong()).toInt()
        if (capacity <= 0) return false
        val target = readAhead?.takeIf { it.size >= capacity } ?: ByteArray(capacity).also { readAhead = it }
        handle.seek(from)
        var filled = 0
        while (filled < capacity) {
            val read = try {
                handle.read(target, filled, capacity - filled)
            } catch (error: IOException) {
                // The share went away mid-read. ExoPlayer must see this rather than a silent
                // end-of-stream, or a dropped connection looks like a finished file.
                android.util.Log.w("SMB_PLAY", "read failed at $from+$filled: ${error.message}")
                throw error
            }
            if (read <= 0) break
            filled += read
        }
        if (filled <= 0) return false
        networkReads++
        bufferStart = from
        bufferLength = filled
        bufferOffset = 0
        return true
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        try {
            val handle = file
            val openPath = path
            if (handle != null && openPath != null) {
                // Handed back rather than closed: an MKV start opens the header, the index at the
                // end, and then the first cluster, and each fresh open costs about 1.5 s on this
                // share. The pool keeps that off the user's wait.
                SmbHandlePool.giveBack(config, openPath, handle, reusable = true)
            }
        } finally {
            file = null
            uri = null
            path = null
            readAhead = null
            bufferLength = 0
            bufferOffset = 0
            if (opened) {
                opened = false
                val elapsed = android.os.SystemClock.elapsedRealtime() - openedAtMs
                val average = if (readCalls > 0) bytesRead / readCalls else 0L
                android.util.Log.i(
                    "SMB_PLAY",
                    "stats reads=$readCalls bytes=$bytesRead avgBytes=$average " +
                        "networkReads=$networkReads ms=$elapsed"
                )
                transferEnded()
            }
        }
    }
}

/**
 * Keeps a few open share handles so consecutive opens of the same file skip the handshake.
 *
 * Deliberately small and short-lived: at most [MAX_ENTRIES] handles, each closed after
 * [IDLE_CLOSE_MS] unused. A handle lent out is marked in use, so two opens racing for the same
 * file never share a file pointer.
 */
internal object SmbHandlePool {

    private const val MAX_ENTRIES = 2
    private const val IDLE_CLOSE_MS = 30_000L

    private class Entry(
        var handle: SmbRandomAccessFile?,
        var inUse: Boolean,
        var lastUsedAt: Long
    )

    private val entries = java.util.concurrent.ConcurrentHashMap<String, Entry>()

    fun borrow(config: SmbConfig, path: String): SmbRandomAccessFile? {
        sweep()
        val key = key(config, path)
        val existing = entries[key]
        if (existing != null && !existing.inUse && existing.handle != null) {
            existing.inUse = true
            existing.lastUsedAt = android.os.SystemClock.elapsedRealtime()
            android.util.Log.d("SMB_PLAY", "pool hit path=$path")
            return existing.handle
        }
        val opened = SmbClient.randomAccess(config, path) ?: return null
        if (existing == null && entries.size < MAX_ENTRIES) {
            entries[key] = Entry(handle = opened, inUse = true, lastUsedAt = android.os.SystemClock.elapsedRealtime())
        }
        return opened
    }

    fun giveBack(config: SmbConfig, path: String, handle: SmbRandomAccessFile, reusable: Boolean) {
        val key = key(config, path)
        val entry = entries[key]
        // A handle whose connection died must not go back in the pool: the next borrow would hand
        // out a dead socket and fail with InterruptedException on the first read.
        val alive = reusable && runCatching { handle.length() >= 0L }.getOrDefault(false)
        if (entry == null || !alive) {
            runCatching { handle.close() }
            if (entry?.handle === handle) entries.remove(key)
            return
        }
        if (entry.handle === handle) {
            entry.inUse = false
            entry.lastUsedAt = android.os.SystemClock.elapsedRealtime()
        } else {
            // Not the pooled one (a second open while the first was lent out): just close it.
            runCatching { handle.close() }
        }
    }

    /** Closes everything idle, and anything past its keep-alive. */
    fun sweep() {
        val now = android.os.SystemClock.elapsedRealtime()
        entries.entries.toList().forEach { (key, entry) ->
            if (!entry.inUse && now - entry.lastUsedAt > IDLE_CLOSE_MS) {
                runCatching { entry.handle?.close() }
                entries.remove(key)
            }
        }
        // Still too many (all in use): drop the oldest idle one regardless of age.
        if (entries.size > MAX_ENTRIES) {
            entries.entries
                .filter { !it.value.inUse }
                .minByOrNull { it.value.lastUsedAt }
                ?.let { (key, entry) ->
                    runCatching { entry.handle?.close() }
                    entries.remove(key)
                }
        }
    }

    fun closeAll() {
        entries.values.forEach { entry -> runCatching { entry.handle?.close() } }
        entries.clear()
    }

    private fun key(config: SmbConfig, path: String): String =
        "${config.host}:${config.port}/${config.share}/${config.folder}/$path|${config.username}"
}

/**
 * One factory for playback that may be a downloaded file on a share, a downloaded file on this
 * device, or an ordinary stream.
 *
 * An `smb` URI goes to the share. Everything else goes through [DefaultDataSource], which picks
 * the right source for the scheme: a `file://` download is read from disk, an `asset://` from the
 * package, and http(s) goes through [httpFactory]. Passing a bare http source here was why a
 * downloaded episode hung on "Starting stream": an HttpDataSource cannot open a local file.
 */
@OptIn(UnstableApi::class)
internal class DownloadAwareDataSourceFactory(
    private val httpFactory: () -> DataSource.Factory,
    private val context: Context,
    private val configProvider: () -> SmbConfig?
) : DataSource.Factory {
    override fun createDataSource(): DataSource =
        Router(
            localOrHttp = DefaultDataSource.Factory(context, httpFactory()).createDataSource(),
            configProvider = configProvider
        )
}

/**
 * Picks the right source per request and forwards the reads.
 *
 * Listeners are held here and handed to whichever source is chosen at open time, because the
 * choice cannot be made until the URI is known. Extending [BaseDataSource] would not do that: its
 * listeners are only ever told about transfers this class performs itself, which is none — so the
 * bandwidth meter and the diagnostics saw nothing at all through here, on any of the three paths.
 */
@OptIn(UnstableApi::class)
private class Router(
    private val localOrHttp: DataSource,
    private val configProvider: () -> SmbConfig?
) : DataSource {

    private var delegate: DataSource? = null
    private val listeners = java.util.concurrent.CopyOnWriteArrayList<TransferListener>()

    override fun addTransferListener(transferListener: TransferListener) {
        listeners += transferListener
        // The local/http source is reused across opens, so it can take the listener now.
        localOrHttp.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val chosen: DataSource = if (SmbDownloadDataSource.pathOf(dataSpec.uri) != null) {
            SmbDownloadDataSource(
                config = configProvider() ?: throw IOException("The shared drive is not set up on this device")
            ).also { smb ->
                // A fresh source per open, so it has to be told who is listening.
                listeners.forEach(smb::addTransferListener)
            }
        } else {
            localOrHttp
        }
        delegate = chosen
        return chosen.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        delegate?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT

    override fun getUri(): Uri? = delegate?.uri

    override fun getResponseHeaders(): Map<String, List<String>> =
        delegate?.responseHeaders.orEmpty()

    override fun close() {
        delegate?.close()
        delegate = null
    }
}
