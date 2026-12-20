package com.nuvio.tv.ui.screens.player

import android.util.Log
import androidx.media3.datasource.DataSpec
import java.util.concurrent.CompletableFuture
import android.os.SystemClock
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.InFlightChunk
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.PooledBuffer
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.ChunkSession
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.ESCALATE_AFTER_MS
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.ESCALATE_POLL_EXTENSION_MS
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.IN_FLIGHT_POLL_MS
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.IN_FLIGHT_WAIT_CAP_MS
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.TAG
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.drainIdleBuffers
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.sharedExecutor
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.hudClampLatched

internal fun ParallelRangeDataSource.materialisePendingContinuation() {
    pendingContinuationOpen = false
    if (bytesRemaining <= 0L) return
    val activeSession = session ?: return
    val boundary = ((position / chunkSize) + 1L) * chunkSize
    val end = minOf(boundary, position + bytesRemaining)
    val length = end - position
    if (length <= 0L) return
    val source = upstreamFactory.createDataSource()
    transferListeners.forEach { source.addTransferListener(it) }
    try {
        source.open(
            DataSpec.Builder()
                .setUri(activeSession.resolvedUri ?: activeSession.requestUri)
                .setPosition(position)
                .setLength(length)
                .build()
        )
    } catch (e: Exception) {
        try { source.close() } catch (_: Exception) {}
        Log.w(TAG, "Continuation open failed at $position; using chunk path: ${e.message}")
        return
    }
    continuationSource = source
    continuationEndPositionExclusive = end

    activeSession.noteRead(position / chunkSize)
    Log.d(TAG, "Continuation open at $position, $length bytes to boundary $end")
}
internal fun ParallelRangeDataSource.releaseInFlightBuffer(
    activeSession: ChunkSession,
    chunkIndex: Long,
    inFlight: InFlightChunk,
    buffer: PooledBuffer
) {
    inFlight.buffer = null
    activeSession.inFlight.remove(chunkIndex, inFlight)
    releaseBuffer(buffer)
}
internal fun ParallelRangeDataSource.escalateReaderBlockedChunk(
    activeSession: ChunkSession,
    chunkIndex: Long,
    future: CompletableFuture<*>,
    waitedMs: Long,
    watermark: Int
) {
    if (future.isDone || future.isCancelled || activeSession.abandoned.get()) {
        Log.i(TAG, "RS_ESCALATE skip chunk=$chunkIndex reason=done")
        return
    }
    if (hudClampLatched) {
        Log.i(TAG, "RS_ESCALATE skip chunk=$chunkIndex reason=clamp")
        return
    }
    val typed = activeSession.futures[chunkIndex]
    if (typed == null || typed !== future) {
        Log.i(TAG, "RS_ESCALATE skip chunk=$chunkIndex reason=stale")
        return
    }
    if (!activeSession.escalatedChunks.add(chunkIndex)) {
        Log.i(TAG, "RS_ESCALATE skip chunk=$chunkIndex reason=already")
        return
    }
    Log.w(TAG, "RS_ESCALATE fired chunk=$chunkIndex waitMs=$waitedMs watermark=$watermark")
    val t0 = SystemClock.elapsedRealtime()
    sharedExecutor.execute {
        try {
            if (typed.isDone || typed.isCancelled || activeSession.abandoned.get()) return@execute
            val result = downloadChunkOnce(activeSession, chunkIndex, typed, allowStallRestart = false)
            if (typed.complete(result)) {
                Log.w(TAG, "RS_ESCALATE won chunk=$chunkIndex ms=${SystemClock.elapsedRealtime() - t0}")
            } else {
                releaseBuffer(result.buffer)
                Log.i(TAG, "RS_ESCALATE lost chunk=$chunkIndex")
            }
        } catch (e: Exception) {

            Log.w(TAG, "RS_ESCALATE failed chunk=$chunkIndex: ${e.message}")
        } catch (e: OutOfMemoryError) {
            drainIdleBuffers(activeSession.chunkSize)
            Log.w(TAG, "RS_ESCALATE failed chunk=$chunkIndex: chunk buffer OOM (contained)")
        }
    }
}
internal fun ParallelRangeDataSource.awaitServeFromInFlight(
    activeSession: ChunkSession,
    chunkIndex: Long,
    future: CompletableFuture<*>,
    target: ByteArray,
    targetOffset: Int,
    maxLength: Int
): Int {
    val offsetInChunk = (position % chunkSize).toInt()
    val waitT0 = SystemClock.elapsedRealtime()

    var escalatedThisWait = false
    var baselineWatermark = Int.MIN_VALUE
    while (true) {

        if (closed.get() || future.isDone) return 0

        val inFlight = activeSession.inFlight[chunkIndex]
        if (inFlight != null) {
            val available = inFlight.watermark - offsetInChunk
            if (available > 0) {
                val toCopy = minOf(maxLength, available)
                val buf = inFlight.buffer ?: return 0
                buf.leased { bytes ->
                    val view = bytes.duplicate()
                    view.position(offsetInChunk)
                    view.get(target, targetOffset, toCopy)
                } ?: return 0
                val waitedMs = SystemClock.elapsedRealtime() - waitT0
                if (!inFlightServeLogged) {
                    inFlightServeLogged = true
                    Log.i(
                        TAG,
                        "RS_INFLIGHT pos=$position chunk=$chunkIndex " +
                            "watermark=${inFlight.watermark} served=$toCopy waitMs=$waitedMs"
                    )
                }
                position += toCopy
                bytesRemaining -= toCopy
                bytesServedThisOpen += toCopy
                return toCopy
            }
        }

        val wmNow = inFlight?.watermark ?: -1
        if (baselineWatermark == Int.MIN_VALUE) baselineWatermark = wmNow
        if (!escalatedThisWait &&
            wmNow == baselineWatermark &&
            SystemClock.elapsedRealtime() - waitT0 >=
                minOf(ESCALATE_AFTER_MS, IN_FLIGHT_WAIT_CAP_MS.toLong())
        ) {
            escalateReaderBlockedChunk(
                activeSession, chunkIndex, future,
                SystemClock.elapsedRealtime() - waitT0, wmNow
            )
            escalatedThisWait = true
        }
        if (SystemClock.elapsedRealtime() - waitT0 >=
            IN_FLIGHT_WAIT_CAP_MS.toLong() +
                (if (escalatedThisWait) ESCALATE_POLL_EXTENSION_MS else 0L)
        ) {
            Log.i(
                TAG,
                "RS_INFLIGHT_GIVEUP pos=$position chunk=$chunkIndex " +
                    "waitMs=${SystemClock.elapsedRealtime() - waitT0}"
            )
            return 0
        }
        try {
            Thread.sleep(IN_FLIGHT_POLL_MS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return 0
        }
    }
}
