package com.nuvio.tv.ui.screens.player.autosync

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import java.util.concurrent.TimeUnit
import com.nuvio.tv.ui.screens.player.autosync.EmbeddedSubtitleTimelineLoader.ContentRange
import com.nuvio.tv.ui.screens.player.autosync.EmbeddedSubtitleTimelineLoader.RangeResponse
import com.nuvio.tv.ui.screens.player.autosync.EmbeddedSubtitleTimelineLoader.RangeStats

/**
 * Reuse the first 512 KiB probe whenever it already contains a complete metadata element.
 * Matroska SeekHead/Info/Tracks are commonly near the beginning of the file, so this removes
 * whole network round-trips without changing parsing or range-request fallback behavior.
 */
internal fun EmbeddedSubtitleTimelineLoader.extractElementFromInitialProbe(
    initialBytes: ByteArray,
    absolutePosition: Long,
    expectedId: Long,
    maxElementBytes: Int,
): ByteArray? {
    if (absolutePosition < 0L || absolutePosition > Int.MAX_VALUE.toLong()) return null
    val start = absolutePosition.toInt()
    if (start < 0 || start >= initialBytes.size) return null

    val header = readElement(initialBytes, start, initialBytes.size) ?: return null
    if (header.id != expectedId || header.size == null) return null
    val totalSize = header.headerSize.toLong() + header.size
    if (totalSize <= 0L || totalSize > maxElementBytes.toLong()) return null

    val end = start.toLong() + totalSize
    if (end > initialBytes.size.toLong() || end > Int.MAX_VALUE.toLong()) return null
    return initialBytes.copyOfRange(start, end.toInt())
}
internal suspend fun EmbeddedSubtitleTimelineLoader.fetchElementAt(
    sourceUrl: String,
    sourceHeaders: Map<String, String>,
    absolutePosition: Long,
    expectedId: Long,
    maxElementBytes: Int,
    stats: RangeStats,
    totalLength: Long? = null,
): ByteArray? {
    if (absolutePosition < 0L) return null
    val budgetInt = stats.remainingByteBudget().coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    if (budgetInt <= 0) return null

    val remainingToEof = totalLength?.minus(absolutePosition)?.takeIf { it > 0L }
    val probeLength = when {
        expectedId == ID_CUES && remainingToEof != null &&
            remainingToEof <= MAX_CUES_DIRECT_FETCH_BYTES.toLong() ->
            minOf(remainingToEof.toInt(), maxElementBytes, budgetInt)
        expectedId == ID_CUES ->
            minOf(CUES_FALLBACK_PROBE_BYTES, maxElementBytes, budgetInt)
        remainingToEof != null && remainingToEof <= METADATA_ELEMENT_PROBE_BYTES.toLong() ->
            minOf(remainingToEof.toInt(), maxElementBytes, budgetInt)
        else ->
            minOf(METADATA_ELEMENT_PROBE_BYTES, maxElementBytes, budgetInt)
    }.coerceAtLeast(minOf(HEADER_PROBE_BYTES, budgetInt))

    val probe = fetchRange(
        sourceUrl = sourceUrl,
        sourceHeaders = sourceHeaders,
        start = absolutePosition,
        length = probeLength,
        requirePartialContent = absolutePosition > 0L,
        stats = stats,
    ) ?: return null
    val header = readElement(probe.bytes, 0, probe.bytes.size) ?: return null
    if (header.id != expectedId || header.size == null) return null
    val totalSize = header.headerSize.toLong() + header.size
    if (totalSize <= 0L || totalSize > maxElementBytes.toLong()) return null

    val totalSizeInt = totalSize.toInt()
    if (totalSizeInt <= probe.bytes.size) {
        return if (totalSizeInt == probe.bytes.size) {
            probe.bytes
        } else {
            probe.bytes.copyOf(totalSizeInt)
        }
    }

    val remaining = totalSizeInt - probe.bytes.size
    if (remaining.toLong() > stats.remainingByteBudget()) return null

    // Fetch only the unread tail so we never re-download the initial chunk. Looping handles
    // proxies/CDNs that cap individual 206 range responses; normal servers finish in 1 pass.
    val combined = ByteArray(totalSizeInt)
    probe.bytes.copyInto(combined, 0, 0, probe.bytes.size)
    var filled = probe.bytes.size
    while (filled < totalSizeInt) {
        val chunk = fetchRange(
            sourceUrl = sourceUrl,
            sourceHeaders = sourceHeaders,
            start = absolutePosition + filled.toLong(),
            length = totalSizeInt - filled,
            requirePartialContent = true,
            stats = stats,
            requireExactLength = false,
        )?.bytes ?: return null
        if (chunk.isEmpty()) return null
        val copyLen = minOf(chunk.size, totalSizeInt - filled)
        chunk.copyInto(combined, filled, 0, copyLen)
        filled += copyLen
    }
    return combined
}
internal suspend fun EmbeddedSubtitleTimelineLoader.fetchRange(
    sourceUrl: String,
    sourceHeaders: Map<String, String>,
    start: Long,
    length: Int,
    requirePartialContent: Boolean,
    stats: RangeStats,
    requireExactLength: Boolean = false,
): RangeResponse? {
    if (length <= 0 || start < 0L) return null
    if (!stats.canRequest(length)) return null
    val end = start + length - 1L
    if (end < start) return null

    val requestBuilder = Request.Builder()
        .url(sourceUrl)
        .header("Range", "bytes=$start-$end")
        .header("Accept-Encoding", "identity")

    sourceHeaders.forEach { (name, value) ->
        if (!name.equals("Range", ignoreCase = true) &&
            !name.equals("Accept-Encoding", ignoreCase = true) &&
            !name.equals("Content-Length", ignoreCase = true) &&
            !name.equals("Host", ignoreCase = true)
        ) {
            requestBuilder.header(name, value)
        }
    }

    val remainingBudgetMs = stats.remainingBudgetMs()
    if (remainingBudgetMs <= 0L) return null

    stats.requests++
    val call = com.nuvio.vpn.android.VpnHttpClient.wrap(httpClient).newCall(requestBuilder.build())
    call.timeout().timeout(
        minOf(remainingBudgetMs.coerceAtLeast(1L), 5_000L),
        TimeUnit.MILLISECONDS,
    )

    return suspendCancellableCoroutine { continuation ->
        // OkHttp's async API lets structured coroutine cancellation interrupt DNS/connect/
        // headers/body reads immediately instead of waiting for blocking execute() to return.
        continuation.invokeOnCancellation {
            call.cancel()
        }

        call.enqueue(
            object : Callback {
                override fun onFailure(call: Call, error: java.io.IOException) {
                    if (!continuation.isActive) return
                    if (call.isCanceled()) {
                        continuation.resumeWith(
                            Result.failure(
                                CancellationException(
                                    "Cancelled embedded index HTTP request",
                                ).also { it.initCause(error) },
                            ),
                        )
                    } else {
                        continuation.resumeWith(Result.failure(error))
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    if (!continuation.isActive) {
                        response.close()
                        return
                    }

                    try {
                        val result = response.use { current ->
                            if (!current.isSuccessful) return@use null
                            if (requirePartialContent && current.code != 206) return@use null
                            if (start > 0L && current.code != 206) return@use null

                            val contentRange = parseContentRange(
                                current.header("Content-Range"),
                            )
                            if (current.code == 206) {
                                val parsedRange = contentRange ?: return@use null
                                if (parsedRange.start != start) return@use null
                            }

                            val body = current.body ?: return@use null
                            val input = body.byteStream()
                            val bytes = ByteArray(length)
                            var offset = 0
                            while (offset < length) {
                                if (
                                    stats.remainingBudgetMs() <= 0L ||
                                    stats.remainingByteBudget() <= 0L
                                ) {
                                    return@use null
                                }
                                val allowedRead = minOf(
                                    length - offset,
                                    stats.remainingByteBudget()
                                        .coerceAtMost(Int.MAX_VALUE.toLong())
                                        .toInt(),
                                )
                                if (allowedRead <= 0) return@use null
                                val read = input.read(bytes, offset, allowedRead)
                                if (read < 0) break
                                if (read == 0) continue
                                offset += read
                                stats.bytesDownloaded += read.toLong()
                            }
                            if (offset == 0) return@use null
                            if (requireExactLength && offset != length) return@use null

                            val returnedBytes =
                                if (offset == length) bytes else bytes.copyOf(offset)
                            val totalLength = contentRange?.total
                                ?: if (current.code == 200) {
                                    current.header("Content-Length")?.toLongOrNull()
                                } else {
                                    null
                                }
                            RangeResponse(
                                bytes = returnedBytes,
                                totalLength = totalLength,
                            )
                        }

                        if (continuation.isActive) {
                            continuation.resumeWith(Result.success(result))
                        }
                    } catch (error: Throwable) {
                        if (!continuation.isActive) return
                        if (call.isCanceled() && error !is CancellationException) {
                            continuation.resumeWith(
                                Result.failure(
                                    CancellationException(
                                        "Cancelled embedded index HTTP request",
                                    ).also { it.initCause(error) },
                                ),
                            )
                        } else {
                            continuation.resumeWith(Result.failure(error))
                        }
                    }
                }
            },
        )
    }
}
internal fun EmbeddedSubtitleTimelineLoader.parseContentRange(value: String?): ContentRange? {
    if (value.isNullOrBlank()) return null
    val trimmed = value.trim()
    if (!trimmed.startsWith("bytes ", ignoreCase = true)) return null
    val rangeAndTotal = trimmed.substringAfter(' ').split('/', limit = 2)
    if (rangeAndTotal.size != 2) return null
    val bounds = rangeAndTotal[0].split('-', limit = 2)
    val start = bounds.getOrNull(0)?.toLongOrNull()
    val end = bounds.getOrNull(1)?.toLongOrNull()
    val total = rangeAndTotal[1].takeIf { it != "*" }?.toLongOrNull()
    if (start != null && end != null && end < start) return null
    return ContentRange(start = start, end = end, total = total)
}
