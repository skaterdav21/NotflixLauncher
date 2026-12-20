package com.nuvio.tv.core.player

import android.media.MediaExtractor
import java.util.Locale
import com.nuvio.tv.core.player.FrameRateUtils.FrameRateDetection

internal fun FrameRateUtils.sanitizeHeaders(headers: Map<String, String>?): Map<String, String> {
    val raw = headers ?: return emptyMap()
    if (raw.isEmpty()) return emptyMap()
    val sanitized = LinkedHashMap<String, String>(raw.size)
    raw.forEach { (key, value) ->
        val k = key.trim()
        val v = value.trim()
        if (k.isNotEmpty() && v.isNotEmpty() && !k.equals("Range", ignoreCase = true)) {
            sanitized[k] = v
        }
    }
    return sanitized
}
/**
 * Headers used for NextLib bypass decision and NextLib probe invocation.
 * Range is stripped because it is never meaningful for frame-rate probing.
 */
internal fun FrameRateUtils.streamHeadersForAfrProbe(headers: Map<String, String>): Map<String, String> {
    return headers.filterKeys { !it.equals("Range", ignoreCase = true) }
}
/**
 * Headers for MediaExtractor fallback. Adds Connection: close so the probe
 * connection is torn down promptly after sampling.
 */
internal fun FrameRateUtils.extractorProbeHeaders(headers: Map<String, String>): Map<String, String> {
    return streamHeadersForAfrProbe(headers).toMutableMap().apply {
        put("Connection", "close")
    }
}
/**
 * True when headers contain values NextLib cannot forward (auth tokens, cookies, etc.).
 * Synthetic / always-present headers (Range, User-Agent, Connection) are ignored so public
 * and debrid streams that only inject UA still get NextLib probing.
 */
internal fun FrameRateUtils.hasNextLibBlockingHeaders(headers: Map<String, String>): Boolean {
    return headers.any { (k, v) ->
        v.isNotBlank() &&
            !k.equals("Range", ignoreCase = true) &&
            !k.equals("User-Agent", ignoreCase = true) &&
            !k.equals("Connection", ignoreCase = true)
    }
}
internal fun FrameRateUtils.buildCacheKey(url: String, headers: Map<String, String>, filename: String?): String {
    val sanitized = sanitizeHeaders(headers)
    val baseKey = if (!filename.isNullOrBlank()) {
        "file://${parseUriHost(url)}/$filename"
    } else {
        url.substringBefore('?')
    }

    if (sanitized.isEmpty()) return baseKey
    return buildString {
        append(baseKey)
        // Normalize header names to lowercase so cache hits are stable across casing.
        sanitized.mapKeys { (key, _) -> key.lowercase(Locale.ROOT) }
            .toSortedMap()
            .forEach { (key, value) ->
                append('|')
                append(key)
                append('=')
                append(value)
            }
    }
}
fun FrameRateUtils.getCachedFrameRate(url: String, headers: Map<String, String>, filename: String? = null): FrameRateDetection? {
    val key = buildCacheKey(url, headers, filename)
    return synchronized(frameRateCache) {
        frameRateCache[key]
    }
}
fun FrameRateUtils.cacheFrameRate(url: String, headers: Map<String, String>, detection: FrameRateDetection, filename: String? = null) {
    val key = buildCacheKey(url, headers, filename)
    synchronized(frameRateCache) {
        frameRateCache[key] = detection
    }
}
/** Test-only: wipe the in-memory FPS cache between unit tests. */
internal fun FrameRateUtils.clearFrameRateCache() {
    synchronized(frameRateCache) {
        frameRateCache.clear()
    }
}
