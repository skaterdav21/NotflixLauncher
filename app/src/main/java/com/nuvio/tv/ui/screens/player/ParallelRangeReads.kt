package com.nuvio.tv.ui.screens.player

import android.util.Log
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import java.io.IOException
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.CompletableFuture
import android.os.SystemClock
import java.nio.ByteBuffer
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.DownloadedChunk
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.InFlightChunk
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.PooledBuffer
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.StalledChunkException
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.ChunkSession
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.HEDGE_MIN_OPEN_MS
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.HEDGE_STALL_RATE_CDN
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.HEDGE_STALL_RATE_USENET
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.HEDGE_WINDOWS_CDN
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.HEDGE_WINDOWS_USENET
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.HEDGE_WINDOW_MS
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.MAX_CONSECUTIVE_ZERO_READS
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.READ_BUFFER_SIZE
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.TAG
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.allocateChunk
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.globalBufferPool
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.obsAnnounced
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.readBufferLocal
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.releaseSessionBuffer
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.hudClampLatched
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.HEDGE_STALL_RATE_BPS
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.HEDGE_MAX_RESTARTS

internal fun ParallelRangeDataSource.readIntoChunk(
    activeSession: ChunkSession,
    chunkIndex: Long,
    ds: DataSource,
    future: CompletableFuture<*>,
    expectedBytes: Long,
    allowStallRestart: Boolean = true
): DownloadedChunk {
    val buffer = acquireBuffer()

    val inFlight = InFlightChunk(buffer)
    activeSession.inFlight[chunkIndex] = inFlight
    val tempArray = readBufferLocal.get()!!
    var totalRead = 0
    var consecutiveZeroReads = 0

    if (obsAnnounced.compareAndSet(false, true)) {
        Log.w(TAG, "OBS_ACTIVE build=hedge-3a minOpenMs=$HEDGE_MIN_OPEN_MS " +
            "windowMs=$HEDGE_WINDOW_MS stallRateBps=$HEDGE_STALL_RATE_BPS " +
            "maxRestarts=$HEDGE_MAX_RESTARTS")
    }

    val hedgeChunkT0 = SystemClock.elapsedRealtime()
    var hedgeLastCheckT0 = hedgeChunkT0
    var hedgeLastCheckBytes = 0

    val hedgeIsUsenet = activeSession.resolvedUri?.path?.contains("/usenet/") == true
    val hedgeStallRateBps = if (hedgeIsUsenet) HEDGE_STALL_RATE_USENET else HEDGE_STALL_RATE_CDN
    val hedgeWindowsRequired = if (hedgeIsUsenet) HEDGE_WINDOWS_USENET else HEDGE_WINDOWS_CDN
    var hedgeConsecutiveStalled = 0
    try {
        val byteBufferReader = if (useNativeMemory && ds is androidx.media3.common.ByteBufferDataReader && ds.supportsByteBufferRead()) {
            ds
        } else {
            null
        }

        while (!activeSession.abandoned.get()) {
            if (future.isCancelled) {
                throw IOException("Chunk download cancelled")
            }
            val maxRead = minOf(buffer.byteBuffer.capacity() - totalRead, READ_BUFFER_SIZE)
            if (maxRead <= 0) break

            val read = if (byteBufferReader != null) {
                buffer.byteBuffer.position(totalRead)
                byteBufferReader.read(buffer.byteBuffer, maxRead)
            } else {
                val r = ds.read(tempArray, 0, maxRead)
                if (r != C.RESULT_END_OF_INPUT) {
                    buffer.byteBuffer.position(totalRead)
                    buffer.byteBuffer.put(tempArray, 0, r)
                }
                r
            }

            if (read == C.RESULT_END_OF_INPUT) break

            if (read == 0) {
                if (++consecutiveZeroReads >= MAX_CONSECUTIVE_ZERO_READS) {
                    throw IOException(
                        "No read progress after $MAX_CONSECUTIVE_ZERO_READS attempts " +
                            "(read $totalRead of $expectedBytes bytes)"
                    )
                }
            } else {
                consecutiveZeroReads = 0
            }
            totalRead += read

            inFlight.watermark = totalRead

            val hedgeNowMs = SystemClock.elapsedRealtime()
            if (hedgeNowMs - hedgeChunkT0 >= HEDGE_MIN_OPEN_MS &&
                hedgeNowMs - hedgeLastCheckT0 >= HEDGE_WINDOW_MS) {
                val hedgeWindowMs = hedgeNowMs - hedgeLastCheckT0
                val hedgeWindowBytes = totalRead - hedgeLastCheckBytes
                val hedgeRateBps = if (hedgeWindowMs > 0L)
                    hedgeWindowBytes.toLong() * 1000L / hedgeWindowMs else Long.MAX_VALUE
                val hedgeStalled = hedgeRateBps < hedgeStallRateBps
                if (hedgeStalled) hedgeConsecutiveStalled++ else hedgeConsecutiveStalled = 0
                Log.w(TAG, "HEDGE_SAMPLE chunk=$chunkIndex watermark=$totalRead " +
                    "windowBytes=$hedgeWindowBytes windowMs=$hedgeWindowMs " +
                    "rateBps=$hedgeRateBps stalled=$hedgeStalled " +
                    "consec=$hedgeConsecutiveStalled/$hedgeWindowsRequired " +
                    "usenet=$hedgeIsUsenet clamp=$hudClampLatched " +
                    "restartable=$allowStallRestart")
                if (hedgeConsecutiveStalled >= hedgeWindowsRequired &&
                    allowStallRestart && !hudClampLatched) {

                    throw StalledChunkException(chunkIndex, totalRead, hedgeRateBps)
                }
                hedgeLastCheckT0 = hedgeNowMs
                hedgeLastCheckBytes = totalRead
            }
        }

        if (expectedBytes > 0L && totalRead < expectedBytes && !activeSession.abandoned.get()) {
            throw IOException("Short chunk: read $totalRead of $expectedBytes bytes")
        }
    } catch (e: Exception) {
        releaseInFlightBuffer(activeSession, chunkIndex, inFlight, buffer)
        if (activeSession.abandoned.get()) throw IOException("Session abandoned")
        throw e
    }
    if (activeSession.abandoned.get()) {
        releaseInFlightBuffer(activeSession, chunkIndex, inFlight, buffer)
        throw IOException("Session abandoned")
    }

    activeSession.inFlight.remove(chunkIndex, inFlight)
    buffer.byteBuffer.flip()
    return DownloadedChunk(buffer, totalRead)
}
internal fun ParallelRangeDataSource.parseContentRangeTotal(headers: Map<String, List<String>>): Long {
    val value = headers.entries
        .firstOrNull { it.key.equals("Content-Range", ignoreCase = true) }
        ?.value?.firstOrNull()
        ?: return C.LENGTH_UNSET.toLong()
    val totalPart = value.substringAfterLast('/', missingDelimiterValue = "").trim()
    if (totalPart.isEmpty() || totalPart == "*") return C.LENGTH_UNSET.toLong()
    return totalPart.toLongOrNull() ?: C.LENGTH_UNSET.toLong()
}
internal fun ParallelRangeDataSource.readBootstrapChunk(ds: DataSource, maxBytes: Int): DownloadedChunk {
    val buffer = ByteArray(maxBytes)
    var totalRead = 0
    try {
        while (!closed.get() && totalRead < buffer.size) {
            val maxRead = minOf(buffer.size - totalRead, READ_BUFFER_SIZE)
            if (maxRead <= 0) break
            val read = ds.read(buffer, totalRead, maxRead)
            if (read == C.RESULT_END_OF_INPUT) break
            totalRead += read
        }
    } catch (e: Exception) {
        if (closed.get()) throw IOException("DataSource closed")
        throw e
    }
    if (closed.get()) {
        throw IOException("DataSource closed")
    }
    val wrapped = ByteBuffer.wrap(buffer, 0, totalRead)
    return DownloadedChunk(PooledBuffer(null, wrapped), totalRead)
}
internal fun ParallelRangeDataSource.acquireBuffer(): PooledBuffer {
    val pool = globalBufferPool.computeIfAbsent(chunkSize) { ConcurrentLinkedDeque() }
    val idle = pool.pollLast()
    if (idle != null) {
        idle.byteBuffer.clear()
        return PooledBuffer(idle.allocation, idle.byteBuffer)
    }
    // Native memory in every engine mode. Chunks on the Java heap fill small heaps and stall
    // playback on blocking GC; Android's allocateDirect is heap memory too.
    val allocation = allocateChunk(chunkSize.toInt())
    val allocBuffer = allocation?.buffer
    return if (allocation != null && allocBuffer != null) {
        PooledBuffer(allocation, allocBuffer)
    } else {
        PooledBuffer(null, ByteBuffer.allocate(chunkSize.toInt()))
    }
}
internal fun ParallelRangeDataSource.releaseBuffer(buffer: PooledBuffer) {
    releaseSessionBuffer(buffer, chunkSize, maxPoolSize)
}
internal fun ParallelRangeDataSource.resetLocalReadState() {
    currentChunk = null
    currentChunkIndex = -1
    currentChunkReadOffset = 0
    bootstrapChunk = null
    bootstrapStartPosition = C.TIME_UNSET
    inFlightServeLogged = false
}
