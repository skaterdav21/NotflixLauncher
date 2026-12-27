package com.nuvio.tv.ui.screens.player

import android.net.Uri
import android.util.Log
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import java.io.IOException
import java.util.concurrent.CompletableFuture
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.DownloadedChunk
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.StalledChunkException
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.ChunkSession
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.EARNED_PREFETCH_BYTES
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.HEDGE_MAX_RESTARTS
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.RATE_LIMIT_BACKOFF_BASE_MS
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.RATE_LIMIT_BACKOFF_CYCLE_CAP_MS
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.RATE_LIMIT_BACKOFF_JITTER_MS
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.RATE_LIMIT_ESCALATION_MAX
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.RATE_LIMIT_MAX_BACKOFF_RETRIES
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.RATE_LIMIT_SLEEP_SLICE_MS
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.RATE_LIMIT_WAIT_HARD_CAP_MS
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.TAG
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.drainIdleBuffers
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.enforceSessionCap
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.obtainPendingSession
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.sharedExecutor
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.hudHedgeRestarts
import com.nuvio.tv.ui.screens.player.ParallelRangeDataSource.Companion.hudHedgeExhausted

internal fun ParallelRangeDataSource.scheduleChunks() {
    if (!shouldAllowBackgroundPrefetch()) return

    if (bytesRemaining == 0L) return
    val currentChunkIdx =
        if (continuationSource != null && continuationEndPositionExclusive != C.TIME_UNSET && position < continuationEndPositionExclusive) {
            (continuationEndPositionExclusive + chunkSize - 1L) / chunkSize
        } else {
            position / chunkSize
        }

    val earnedAhead = if (bytesServedThisOpen >= EARNED_PREFETCH_BYTES) effectivePrefetchDepth else 1

    val maxAhead = session?.currentAllowedDepth(effectivePrefetchDepth)?.coerceAtMost(earnedAhead)
        ?: earnedAhead

    for (i in 0 until maxAhead) {
        val ci = currentChunkIdx + i
        if (totalFileLength != C.LENGTH_UNSET.toLong() && ci * chunkSize >= totalFileLength) break
        ensureChunkScheduled(ci)
    }
}
internal fun ParallelRangeDataSource.ensureChunkScheduled(chunkIndex: Long) {
    val activeSession = session ?: return

    enforceSessionCap(activeSession, protectIndex = chunkIndex, poolCap = maxPoolSize)
    if (activeSession.futures.containsKey(chunkIndex)) return
    val future = CompletableFuture<DownloadedChunk>()
    activeSession.touch(chunkIndex)
    // Listed before its download starts: a session torn down in between would miss the chunk and never free it.
    if (activeSession.futures.putIfAbsent(chunkIndex, future) != null) return
    Log.d(TAG, "Scheduling chunk $chunkIndex")
    sharedExecutor.execute {
        try {
            if (!future.isCancelled && !activeSession.abandoned.get()) {
                val result = downloadChunk(activeSession, chunkIndex, future)
                if (!future.complete(result)) {
                    releaseBuffer(result.buffer)
                }
            } else if (future.isCancelled) {

            } else {
                future.completeExceptionally(IOException("Session abandoned"))
            }
        } catch (e: Exception) {
            future.completeExceptionally(e)
        } catch (e: OutOfMemoryError) {

            drainIdleBuffers(activeSession.chunkSize)
            future.completeExceptionally(
                IOException("Native chunk buffer allocation failed (out of memory)", e)
            )
        }
    }
}
internal fun ParallelRangeDataSource.downloadChunk(activeSession: ChunkSession, chunkIndex: Long, future: CompletableFuture<*>): DownloadedChunk {
    var lastException: Exception? = null
    for (attempt in 0..1) {

        if (future.isDone || future.isCancelled || activeSession.abandoned.get()) throw IOException("Cancelled")
        try {
            return downloadChunkOnce(activeSession, chunkIndex, future)
        } catch (e: Exception) {

            if (activeSession.abandoned.get() || future.isCancelled) throw IOException("Session abandoned or cancelled")
            lastException = e

            if (e is StalledChunkException) {
                return downloadChunkWithStallRestart(activeSession, chunkIndex, future, e)
            }
            val rlError = e.findRateLimitException()
            if (rlError != null) {
                return downloadChunkWithRateLimitBackoff(activeSession, chunkIndex, future, rlError)
            }
            if (attempt == 0) {
                if (e.isTransientInterruption()) {
                    Log.d(TAG, "Chunk $chunkIndex interrupted during prefetch (attempt 1), retrying")
                    try {
                        Thread.sleep(50)
                    } catch (_: InterruptedException) {
                    }
                } else {
                    Log.w(TAG, "Chunk $chunkIndex download failed (attempt 1), retrying: ${e.message}")
                }
            }
        }
    }
    throw IOException("Failed to download chunk $chunkIndex after 2 attempts", lastException)
}
internal fun ParallelRangeDataSource.downloadChunkOnce(activeSession: ChunkSession, chunkIndex: Long, future: CompletableFuture<*>, allowStallRestart: Boolean = true): DownloadedChunk {
    val sessionLength = activeSession.totalLength
    val start = chunkIndex * chunkSize
    val end = if (sessionLength > 0L) {
        minOf(start + chunkSize, sessionLength)
    } else {
        start + chunkSize
    }

    val ds = upstreamFactory.createDataSource()
    transferListeners.forEach { ds.addTransferListener(it) }
    activeSession.activeSources.add(ds)
    try {
        val uri = activeSession.resolvedUri ?: activeSession.requestUri
        val spec = DataSpec.Builder()
            .setUri(uri)
            .setPosition(start)
            .setLength(end - start)
            .build()

        if (future.isCancelled || activeSession.abandoned.get()) throw IOException("Cancelled")
        Log.d(TAG, "Starting chunk download: idx=$chunkIndex, range=$start-$end")
        ds.open(spec)

        val expectedBytes = if (sessionLength > 0L) end - start else -1L
        val chunk = readIntoChunk(activeSession, chunkIndex, ds, future, expectedBytes, allowStallRestart)
        Log.d(TAG, "Successfully downloaded chunk $chunkIndex, size=${chunk.size} bytes")
        return chunk
    } finally {
        activeSession.activeSources.remove(ds)
        try { ds.close() } catch (_: Exception) {}
    }
}
internal fun ParallelRangeDataSource.downloadChunkWithStallRestart(
    activeSession: ChunkSession,
    chunkIndex: Long,
    future: CompletableFuture<*>,
    firstStall: StalledChunkException
): DownloadedChunk {
    var lastStall = firstStall
    var attempt = 0
    while (attempt < HEDGE_MAX_RESTARTS) {
        if (future.isCancelled || activeSession.abandoned.get()) throw IOException("Cancelled")
        hudHedgeRestarts++
        Log.w(TAG, "HEDGE_RESTART chunk=$chunkIndex attempt=${attempt + 1}/$HEDGE_MAX_RESTARTS " +
            "prevRateBps=${lastStall.rateBps} atWatermark=${lastStall.watermark}")
        try {
            return downloadChunkOnce(activeSession, chunkIndex, future)
        } catch (e: Exception) {
            if (activeSession.abandoned.get() || future.isCancelled) throw IOException("Session abandoned or cancelled")
            if (e !is StalledChunkException) throw e
            lastStall = e
            attempt++
        }
    }

    hudHedgeExhausted = true
    Log.w(TAG, "HEDGE_RESTART chunk=$chunkIndex exhausted after $HEDGE_MAX_RESTARTS; " +
        "final attempt with watchdog disabled")
    return downloadChunkOnce(activeSession, chunkIndex, future, allowStallRestart = false)
}
internal fun ParallelRangeDataSource.downloadChunkWithRateLimitBackoff(
    activeSession: ChunkSession,
    chunkIndex: Long,
    future: CompletableFuture<*>,
    firstError: HttpDataSource.InvalidResponseCodeException
): DownloadedChunk {
    var rl: HttpDataSource.InvalidResponseCodeException = firstError
    var lastException: Exception = firstError
    val escalation = activeSession.beginRateLimitEpisode(effectivePrefetchDepth)
    var attempt = 0
    while (attempt < RATE_LIMIT_MAX_BACKOFF_RETRIES) {
        val waitMs = rateLimitWaitMs(attempt, escalation, rl)
        Log.w(TAG, "Chunk $chunkIndex rate-limited (HTTP ${rl.responseCode}); backing off ${waitMs}ms " +
            "(attempt ${attempt + 1}/$RATE_LIMIT_MAX_BACKOFF_RETRIES, escalation $escalation)")
        if (!sleepInterruptibly(waitMs, future, activeSession)) throw IOException("Cancelled during rate-limit backoff")
        if (future.isCancelled || activeSession.abandoned.get()) throw IOException("Cancelled")
        try {
            return downloadChunkOnce(activeSession, chunkIndex, future)
        } catch (e: Exception) {
            if (activeSession.abandoned.get() || future.isCancelled) throw IOException("Session abandoned or cancelled")
            lastException = e

            rl = e.findRateLimitException() ?: throw e
            activeSession.noteRateLimitHit()
            attempt++
        }
    }
    throw IOException("Chunk $chunkIndex still rate-limited after $RATE_LIMIT_MAX_BACKOFF_RETRIES backoffs", lastException)
}
internal fun ParallelRangeDataSource.rateLimitWaitMs(
    attempt: Int,
    escalation: Int,
    rl: HttpDataSource.InvalidResponseCodeException
): Long {
    val jitter = (Math.random() * RATE_LIMIT_BACKOFF_JITTER_MS).toLong()
    val header = rl.headerFields.entries
        .firstOrNull { it.key?.equals("Retry-After", ignoreCase = true) == true }
        ?.value?.firstOrNull()?.trim()
    val headerMs = ParallelRangeRetryAfter.parseHeaderMs(header)
    if (headerMs != null) {
        return headerMs.coerceAtMost(RATE_LIMIT_WAIT_HARD_CAP_MS) + jitter
    }
    val cycleCapMs = (RATE_LIMIT_BACKOFF_CYCLE_CAP_MS shl escalation.coerceIn(0, RATE_LIMIT_ESCALATION_MAX))
        .coerceAtMost(RATE_LIMIT_WAIT_HARD_CAP_MS)
    val base = RATE_LIMIT_BACKOFF_BASE_MS shl (attempt + escalation).coerceIn(0, 6)
    return base.coerceIn(RATE_LIMIT_BACKOFF_BASE_MS, cycleCapMs) + jitter
}
internal fun ParallelRangeDataSource.sleepInterruptibly(
    totalMs: Long,
    future: CompletableFuture<*>,
    activeSession: ChunkSession
): Boolean {
    var slept = 0L
    while (slept < totalMs) {
        if (future.isCancelled || activeSession.abandoned.get()) return false
        val slice = minOf(RATE_LIMIT_SLEEP_SLICE_MS, totalMs - slept)
        try {
            Thread.sleep(slice)
        } catch (_: InterruptedException) {
            return false
        }
        slept += slice
    }
    return !(future.isCancelled || activeSession.abandoned.get())
}
internal fun ParallelRangeDataSource.prestartChunk0(uri: Uri) {
    val pending = obtainPendingSession(
        uri, emptyMap(), chunkSize, sessionChunkCap, maxPoolSize, effectivePrefetchDepth
    ) ?: return
    session = pending
    try {
        ensureChunkScheduled(0L)
        Log.i(
            TAG,
            "PRESTART: scheduled chunk 0 ahead of player build " +
                "chunkSize=${chunkSize / 1024L}KB host=${uri.host} " +
                "pathLen=${uri.path?.length ?: -1} queryLen=${uri.query?.length ?: -1} " +
                "uriLen=${uri.toString().length}"
        )
    } finally {
        session = null
    }
}
