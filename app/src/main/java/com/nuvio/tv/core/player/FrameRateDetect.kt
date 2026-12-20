package com.nuvio.tv.core.player

import android.content.Context
import android.util.Log
import kotlin.math.abs
import kotlin.math.min
import com.nuvio.tv.core.player.FrameRateUtils.FrameRateDetection

fun FrameRateUtils.snapToStandardRate(formatFrameRate: Float): Float {
    if (formatFrameRate <= 0f) return formatFrameRate
    return when {
        formatFrameRate in 23.90f..23.988f -> NTSC_FILM_FPS
        formatFrameRate in 23.988f..24.1f -> CINEMA_24_FPS
        formatFrameRate in 24.9f..25.1f -> 25f
        formatFrameRate in 29.90f..29.985f -> 30000f / 1001f
        formatFrameRate in 29.985f..30.1f -> 30f
        formatFrameRate in 49.9f..50.1f -> 50f
        formatFrameRate in 59.9f..59.97f -> 60000f / 1001f
        formatFrameRate in 59.97f..60.1f -> 60f
        else -> formatFrameRate
    }
}
// Samples come in decode order. With B-frames that is not presentation order, and the newest samples
// of any read can be ahead of frames that were never read, so sort and leave those out.
// skipFirst drops the lowest timestamps after sorting, not the first samples decoded.
internal fun FrameRateUtils.averageSampleDurationUs(timestampsUs: List<Long>, skipFirst: Int, skipLast: Int): Float? {
    val sorted = timestampsUs.sorted()
    val last = sorted.size - 1 - skipLast
    val intervals = last - skipFirst
    if (intervals < 30) return null
    val average = (sorted[last] - sorted[skipFirst]).toFloat() / intervals
    return average.takeIf { it > 0f }
}
internal fun FrameRateUtils.snapProbeRateByFrameDuration(measuredFps: Float, averageFrameDurationUs: Float): Float {
    if (measuredFps in 23.5f..24.5f) {
        val frameUs23976 = 1_000_000f / NTSC_FILM_FPS
        val frameUs24 = 1_000_000f / CINEMA_24_FPS
        val diff23976 = abs(averageFrameDurationUs - frameUs23976)
        val diff24 = abs(averageFrameDurationUs - frameUs24)
        val nearestCinema = if (diff23976 <= diff24) NTSC_FILM_FPS else CINEMA_24_FPS
        val nearestDiff = min(diff23976, diff24)

        // If probe timing is reasonably close to cinema cadence, trust frame-duration matching.
        if (nearestDiff <= 120f) {
            return nearestCinema
        }
    }
    return snapToStandardRate(measuredFps)
}
internal fun FrameRateUtils.isValidVideoFrameRate(frameRate: Float): Boolean {
    return frameRate.isFinite() && frameRate in MIN_VALID_VIDEO_FPS..MAX_VALID_VIDEO_FPS
}
/**
 * Issues a small `bytes=0-(N-1)` GET so TLS + debrid origin spin-up happen on a cheap
 * request. The following 4 MB head / moov tail then reuse the warmed connection pool.
 * Failures are ignored — warmup is best-effort.
 */
internal fun FrameRateUtils.warmHttpOriginForAfrProbe(
    url: String,
    headers: Map<String, String>,
    isCancelled: () -> Boolean = NEVER_CANCELLED
): Boolean {
    val scheme = parseUriScheme(url)
    if (scheme != "http" && scheme != "https") return false
    if (isCancelled()) return false

    val requestBuilder = okhttp3.Request.Builder()
        .url(url)
        .header("Range", "bytes=0-${AFR_CDN_WARMUP_MAX_BYTES - 1}")

    if (headers.none { it.key.equals("User-Agent", ignoreCase = true) }) {
        requestBuilder.header(
            "User-Agent",
            com.nuvio.tv.ui.screens.player.PlayerMediaSourceFactory.DEFAULT_USER_AGENT
        )
    }
    headers.forEach { (k, v) ->
        if (v.isNotBlank() && !k.equals("Range", ignoreCase = true)) {
            requestBuilder.header(k, v)
        }
    }

    val call = probeHttpClient.newCall(requestBuilder.build())
    return try {
        call.execute().use { response ->
            if (response.code != 206 && response.code != 200) {
                Log.d(TAG, "AFR CDN warmup skipped (HTTP ${response.code})")
                return false
            }
            val body = response.body ?: return false
            body.byteStream().use { input ->
                val buffer = ByteArray(8192)
                var total = 0L
                while (total < AFR_CDN_WARMUP_MAX_BYTES) {
                    if (isCancelled()) {
                        call.cancel()
                        return false
                    }
                    val read = input.read(
                        buffer,
                        0,
                        minOf(buffer.size.toLong(), AFR_CDN_WARMUP_MAX_BYTES - total).toInt()
                    )
                    if (read <= 0) break
                    total += read
                }
                val warmed = total > 0L
                if (warmed) {
                    Log.d(TAG, "AFR CDN warmup drained ${total}B (rangeSatisfied=${response.code == 206})")
                }
                warmed
            }
        }
    } catch (e: Exception) {
        call.cancel()
        Log.d(TAG, "AFR CDN warmup failed: ${e.message}")
        false
    }
}
fun FrameRateUtils.detectFrameRateFromSource(
    context: Context,
    sourceUrl: String,
    headers: Map<String, String> = emptyMap(),
    mimeType: String? = null,
    filename: String? = null
): FrameRateDetection? {
    detectFrameRateWithOkHttpProbe(context, sourceUrl, headers, mimeType, filename)?.let { return it }
    detectFrameRateFromNextLib(context, sourceUrl, headers, mimeType, filename)?.let { return it }
    return detectFrameRateFromExtractor(context, sourceUrl, headers)
}
fun FrameRateUtils.detectFrameRateFromNextLib(
    context: Context,
    sourceUrl: String,
    headers: Map<String, String> = emptyMap(),
    mimeType: String? = null,
    filename: String? = null
): FrameRateDetection? {
    return detectFrameRateWithNextLib(context, sourceUrl, headers, mimeType, filename)
}
fun FrameRateUtils.detectFrameRateFromExtractor(
    context: Context,
    sourceUrl: String,
    headers: Map<String, String> = emptyMap(),
    isCancelled: () -> Boolean = NEVER_CANCELLED
): FrameRateDetection? {
    if (isResolveProxyUrl(sourceUrl)) {
        val embeddedResolveUrl = extractEmbeddedResolveUrl(sourceUrl)
        if (!embeddedResolveUrl.isNullOrBlank()) {
            detectFrameRateWithExtractor(context, embeddedResolveUrl, headers, isCancelled = isCancelled)
                ?.let { return it }
        }
    }
    return detectFrameRateWithExtractor(context, sourceUrl, headers, isCancelled = isCancelled)
}
