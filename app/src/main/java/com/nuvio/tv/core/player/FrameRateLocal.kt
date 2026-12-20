package com.nuvio.tv.core.player

import android.content.Context
import android.media.MediaExtractor
import android.net.Uri
import android.util.Log
import androidx.media3.common.MimeTypes
import io.github.anilbeesetti.nextlib.mediainfo.MediaInfo
import io.github.anilbeesetti.nextlib.mediainfo.MediaInfoBuilder
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import com.nuvio.tv.core.player.FrameRateUtils.FrameRateDetection

internal fun FrameRateUtils.allowMkvLocalTimestampSampling(file: java.io.File): Boolean {
    val layout = MatroskaAfrProbe.analyzeHead(file) ?: return false
    return layout.clusterInPrefix
}
internal fun FrameRateUtils.detectFrameRateFromLocalFile(
    context: Context,
    file: java.io.File,
    allowTimestampSampling: Boolean = true,
    isCancelled: () -> Boolean = NEVER_CANCELLED
): FrameRateDetection? {
    if (isCancelled()) return null
    detectFrameRateWithNextLibFromLocalFile(context, file)?.let { return it }

    return detectFrameRateWithExtractor(
        context = context,
        sourceUrl = file.absolutePath,
        headers = emptyMap(),
        allowTimestampSampling = allowTimestampSampling,
        isCancelled = isCancelled
    )
}
internal fun FrameRateUtils.detectFrameRateWithNextLibFromLocalFile(
    context: Context,
    file: java.io.File
): FrameRateDetection? {
    try {
        val uri = Uri.fromFile(file)
        val mediaInfo = MediaInfoBuilder().from(context = context, uri = uri).build()
        if (mediaInfo != null) {
            try {
                val video = mediaInfo.videoStream
                if (video != null) {
                    val measured = video.frameRate.toFloat()
                    if (isValidVideoFrameRate(measured)) {
                        return FrameRateDetection(
                            raw = measured,
                            snapped = snapToStandardRate(measured),
                            videoWidth = video.frameWidth.takeIf { it > 0 },
                            videoHeight = video.frameHeight.takeIf { it > 0 }
                        )
                    }
                }
            } finally {
                runCatching { mediaInfo.release() }
            }
        }
    } catch (e: Throwable) {
        Log.d(TAG, "Local NextLib probe failed: ${e.message}")
    }
    return null
}
internal fun FrameRateUtils.detectFrameRateWithNextLib(
    context: Context,
    sourceUrl: String,
    headers: Map<String, String>,
    mimeType: String? = null,
    filename: String? = null
): FrameRateDetection? {
    if (!shouldUseNextLibProbe(sourceUrl, headers, mimeType, filename)) return null

    val embeddedResolveUrl = extractEmbeddedResolveUrl(sourceUrl)
    val shouldPreferEmbedded = isResolveProxyUrl(sourceUrl)
    val candidates = buildList {
        if (shouldPreferEmbedded && !embeddedResolveUrl.isNullOrBlank() && embeddedResolveUrl != sourceUrl) {
            add(embeddedResolveUrl)
            add(sourceUrl)
            return@buildList
        }

        add(sourceUrl)
        if (!embeddedResolveUrl.isNullOrBlank() && embeddedResolveUrl != sourceUrl) {
            add(embeddedResolveUrl)
        }
    }

    candidates.forEach { candidateUrl ->
        var mediaInfo: MediaInfo? = null
        try {
            val uri = Uri.parse(candidateUrl)
            val builder = MediaInfoBuilder().from(context = context, uri = uri)
            mediaInfo = builder.build() ?: return@forEach

            val video = mediaInfo.videoStream ?: return@forEach
            val measured = video.frameRate.toFloat()
            if (!isValidVideoFrameRate(measured)) return@forEach

            return FrameRateDetection(
                raw = measured,
                snapped = snapToStandardRate(measured),
                videoWidth = video.frameWidth.takeIf { it > 0 },
                videoHeight = video.frameHeight.takeIf { it > 0 }
            )
        } catch (e: Throwable) {
            Log.w(TAG, "NextLib frame rate probe failed: ${e.message}")
        } finally {
            runCatching { mediaInfo?.release() }
        }
    }
    return null
}
internal fun FrameRateUtils.detectFrameRateWithExtractor(
    context: Context,
    sourceUrl: String,
    headers: Map<String, String>,
    allowTimestampSampling: Boolean = true,
    isCancelled: () -> Boolean = NEVER_CANCELLED
): FrameRateDetection? {
    val safeHeaders = headers
    val extractor = MediaExtractor()
    return try {
        val uri = Uri.parse(sourceUrl)
        when (uri.scheme?.lowercase()) {
            "http", "https" -> extractor.setDataSource(sourceUrl, safeHeaders)
            else -> extractor.setDataSource(context, uri, safeHeaders)
        }

        var videoTrackIndex = -1
        var videoFormat: android.media.MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(android.media.MediaFormat.KEY_MIME)
            if (mime?.startsWith("video/") == true) {
                videoTrackIndex = i
                videoFormat = format
                break
            }
        }
        if (videoTrackIndex < 0) return null

        val detectedVideoWidth = videoFormat
            ?.takeIf { it.containsKey(android.media.MediaFormat.KEY_WIDTH) }
            ?.runCatching { getInteger(android.media.MediaFormat.KEY_WIDTH) }
            ?.getOrNull()
            ?.takeIf { it > 0 }
        val detectedVideoHeight = videoFormat
            ?.takeIf { it.containsKey(android.media.MediaFormat.KEY_HEIGHT) }
            ?.runCatching { getInteger(android.media.MediaFormat.KEY_HEIGHT) }
            ?.getOrNull()
            ?.takeIf { it > 0 }

        val declaredFrameRate = videoFormat
            ?.takeIf { it.containsKey(android.media.MediaFormat.KEY_FRAME_RATE) }
            ?.runCatching { getFloat(android.media.MediaFormat.KEY_FRAME_RATE) }
            ?.getOrNull()
        if (declaredFrameRate != null && isValidVideoFrameRate(declaredFrameRate)) {
            return FrameRateDetection(
                raw = declaredFrameRate,
                snapped = snapToStandardRate(declaredFrameRate),
                videoWidth = detectedVideoWidth,
                videoHeight = detectedVideoHeight
            )
        }

        // Truncated OkHttp head probes must not enter the sample loop — it can block for seconds
        // on incomplete MKV/MP4 containers and exhaust the AFR preflight budget.
        if (!allowTimestampSampling) return null

        extractor.selectTrack(videoTrackIndex)
        val timestamps = ArrayList<Long>(400)
        val ignoreSamples = 3
        val targetSamples = 350 + ignoreSamples

        while (timestamps.size < targetSamples) {
            if (isCancelled()) return null
            val ts = extractor.sampleTime
            if (ts < 0) break
            timestamps.add(ts)
            if (!extractor.advance()) break
        }

        val averageFrameDurationUs =
            averageSampleDurationUs(timestamps, ignoreSamples, TIMESTAMP_REORDER_MARGIN) ?: return null

        val measured = 1_000_000f / averageFrameDurationUs
        if (!isValidVideoFrameRate(measured)) return null

        FrameRateDetection(
            raw = measured,
            snapped = snapProbeRateByFrameDuration(measured, averageFrameDurationUs),
            videoWidth = detectedVideoWidth,
            videoHeight = detectedVideoHeight
        )
    } catch (e: Exception) {
        Log.w(TAG, "Frame rate probe failed: ${e.message}")
        null
    } finally {
        try {
            extractor.release()
        } catch (_: Exception) {
        }
    }
}
/**
 * Whether NextLib MediaInfo probe should run for this source.
 * Exposed as internal for regression tests (0.7.10 parity + header bypass).
 */
internal fun FrameRateUtils.shouldUseNextLibProbe(
    sourceUrl: String,
    headers: Map<String, String>,
    mimeType: String? = null,
    filename: String? = null
): Boolean {
    if (sourceUrl.isBlank()) return false
    if (isLiveStreamUrl(sourceUrl)) return false

    // Bypass NextLib when auth/custom headers are present: MediaInfoBuilder cannot forward them.
    if (hasNextLibBlockingHeaders(headers)) return false

    if (isMkvSource(sourceUrl, mimeType, filename)) return true

    val scheme = parseUriScheme(sourceUrl)
    return when (scheme) {
        in NEXTLIB_HTTP_SCHEMES -> true
        "file", "content" -> true
        null -> true
        else -> false
    }
}
internal fun FrameRateUtils.isLiveStreamUrl(sourceUrl: String): Boolean {
    val normalized = sourceUrl.substringBefore('?').lowercase(Locale.ROOT)
    return LIVE_STREAM_EXTENSIONS.any { ext -> normalized.endsWith(ext) }
}
internal fun FrameRateUtils.isMkvSource(
    sourceUrl: String,
    mimeType: String? = null,
    filename: String? = null
): Boolean {
    if (mimeType?.equals(MimeTypes.VIDEO_MATROSKA, ignoreCase = true) == true ||
        mimeType?.equals("video/mkv", ignoreCase = true) == true ||
        mimeType?.equals("video/x-matroska", ignoreCase = true) == true) return true
    if (filename?.endsWith(MKV_EXTENSION, ignoreCase = true) == true) return true
    val normalized = sourceUrl.substringBefore('?').lowercase(Locale.ROOT)
    return normalized.endsWith(MKV_EXTENSION)
}
/** Scheme extraction that tolerates missing/stub Android Uri in JVM unit tests. */
internal fun FrameRateUtils.parseUriScheme(sourceUrl: String): String? {
    val fromUri = try {
        Uri.parse(sourceUrl).scheme?.lowercase(Locale.ROOT)
    } catch (_: Throwable) {
        null
    }
    if (!fromUri.isNullOrBlank()) return fromUri
    val colon = sourceUrl.indexOf(':')
    if (colon <= 1) return null
    val candidate = sourceUrl.substring(0, colon)
    // RFC 3986 scheme = ALPHA *( ALPHA / DIGIT / "+" / "-" / "." )
    if (!candidate[0].isLetter() ||
        candidate.any { !it.isLetterOrDigit() && it != '+' && it != '-' && it != '.' }
    ) {
        return null
    }
    return candidate.lowercase(Locale.ROOT)
}
/** Host extraction that tolerates missing/stub Android Uri in JVM unit tests. */
internal fun FrameRateUtils.parseUriHost(url: String): String {
    val fromUri = try {
        Uri.parse(url).host
    } catch (_: Throwable) {
        null
    }
    if (!fromUri.isNullOrBlank()) return fromUri
    // https://host/path or https://user@host/path
    val afterScheme = url.substringAfter("://", missingDelimiterValue = "")
    if (afterScheme.isEmpty()) return ""
    val authority = afterScheme.substringBefore('/').substringBefore('?')
    return authority.substringAfter('@')
}
internal fun FrameRateUtils.isResolveProxyUrl(sourceUrl: String): Boolean {
    val normalized = sourceUrl.substringBefore('?').lowercase(Locale.ROOT)
    return "/resolve/" in normalized
}
internal fun FrameRateUtils.extractEmbeddedResolveUrl(sourceUrl: String): String? {
    val marker = "/resolve/"
    val markerIndex = sourceUrl.indexOf(marker, ignoreCase = true)
    if (markerIndex < 0) return null

    val afterResolve = sourceUrl.substring(markerIndex + marker.length)
    val nestedEncoded = afterResolve.substringAfter('/', missingDelimiterValue = "")
        .substringAfter('/', missingDelimiterValue = "")
    if (nestedEncoded.isBlank()) return null

    val decoded = runCatching {
        URLDecoder.decode(nestedEncoded, StandardCharsets.UTF_8.name())
    }.getOrNull() ?: return null

    if (decoded.startsWith("http://", ignoreCase = true) ||
        decoded.startsWith("https://", ignoreCase = true)
    ) {
        return decoded
    }
    return null
}
