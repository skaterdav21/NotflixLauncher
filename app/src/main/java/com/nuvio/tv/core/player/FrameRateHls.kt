package com.nuvio.tv.core.player

import android.content.Context
import android.media.MediaExtractor
import android.net.Uri
import android.util.Log
import com.nuvio.tv.core.player.FrameRateUtils.FrameRateDetection
import java.util.Locale
import kotlin.math.max
import okio.ByteString.Companion.decodeBase64

// HLS frame-rate probing (NuvioTV 1.2.0-beta.7), split out of FrameRateUtils.

// ─────────────────────────────────────────────────────────────────────────
// HLS frame-rate probing
//
// m3u8 playlists expose no frame rate and the playlist bytes themselves are not media.
// Resolve master -> media playlist -> first clear segment, then measure the frame rate
// from the segment: MPEG-TS via PES PTS timestamps (works even for SAMPLE-AES, whose PES
// headers stay cleartext), fMP4 via the local NextLib/MediaExtractor probes.
// ─────────────────────────────────────────────────────────────────────────

internal data class HlsMediaSegment(
    val uri: String,
    val byteRangeStart: Long?,
    val byteRangeLength: Long?,
    val sequenceNumber: Long,
    val keyMethod: String?,
    val keyUri: String?,
    val keyIv: String?
) {
    val aes128Encrypted: Boolean get() = keyMethod == "AES-128"
}

internal data class HlsMediaPlaylist(
    val segments: List<HlsMediaSegment>,
    val initUri: String?,
    val initByteRangeStart: Long? = null,
    val initByteRangeLength: Long? = null
)

internal fun FrameRateUtils.isHlsSource(
    sourceUrl: String,
    mimeType: String? = null,
    filename: String? = null
): Boolean {
    if (!mimeType.isNullOrBlank()) {
        val normalized = mimeType.lowercase(Locale.ROOT)
        if (normalized.contains("mpegurl") || normalized.contains("m3u8")) return true
    }
    filename?.lowercase(Locale.ROOT)?.let {
        if (it.endsWith(".m3u8") || it.endsWith(".m3u")) return true
    }
    val normalized = sourceUrl.substringBefore('?').lowercase(Locale.ROOT)
    if (normalized.startsWith("data:")) {
        val meta = normalized.substringBefore(',')
        return meta.contains("mpegurl") || meta.contains(".m3u8")
    }
    return normalized.endsWith(".m3u8") || normalized.endsWith(".m3u")
}

internal fun FrameRateDetection.withFallbackVideoSize(
    width: Int?,
    height: Int?
): FrameRateDetection {
    if (FrameRateUtils.hasValidVideoSize(videoWidth, videoHeight)) return this
    val validWidth = width?.takeIf { it > 0 } ?: return this
    val validHeight = height?.takeIf { it > 0 } ?: return this
    return copy(videoWidth = validWidth, videoHeight = validHeight)
}

/**
 * Decodes an inline `data:` URI carrying an HLS playlist, e.g. addon-embedded
 * `data:application/vnd.apple.mpegurl;...;base64,<m3u8>`. Returns the playlist text only
 * when the payload actually is an #EXTM3U playlist.
 */
internal fun FrameRateUtils.decodeInlineHlsPlaylist(dataUri: String): String? {
    if (!dataUri.startsWith("data:", ignoreCase = true)) return null
    val comma = dataUri.indexOf(',')
    if (comma <= "data:".length || comma >= dataUri.lastIndex) return null
    val meta = dataUri.substring("data:".length, comma)
    val params = meta.split(';')
    val rawPayload = dataUri.substring(comma + 1)
    // base64 inflates ~4/3 over the raw playlist (and percent-encoding up to 3x); cap up front.
    if (rawPayload.length.toLong() > HLS_PLAYLIST_MAX_BYTES * 2) return null
    val text = if (params.any { it.trim().equals("base64", ignoreCase = true) }) {
        // Strip any URI fragment (never valid in base64) and percent-decode %3D/%2F/%2B
        // like ExoPlayer's Uri.getSchemeSpecificPart() does before base64 decoding.
        val payload = rawPayload.substringBefore('#')
        val normalizedPayload = if ('%' in payload) {
            percentDecodeDataUriPayload(payload)?.let { String(it, Charsets.US_ASCII) }
                ?: return null
        } else {
            payload
        }
        val bytes = normalizedPayload.decodeBase64()?.toByteArray() ?: return null
        String(bytes, Charsets.UTF_8)
    } else {
        percentDecodeDataUriPayload(rawPayload)?.let { String(it, Charsets.UTF_8) } ?: return null
    }
    val normalized = text.trimStart { it <= ' ' || it == '\uFEFF' }
    return normalized.takeIf { it.startsWith("#EXTM3U") }
}

/**
 * Minimal percent-decoder for `data:` URI payloads. Only %XX escapes are expanded;
 * '+' is left untouched (it is a literal plus in data URIs and base64, not a space).
 */
internal fun FrameRateUtils.percentDecodeDataUriPayload(payload: String): ByteArray? {
    val out = java.io.ByteArrayOutputStream(payload.length)
    var i = 0
    while (i < payload.length) {
        val c = payload[i]
        if (c == '%') {
            if (i + 2 >= payload.length) return null
            val value = payload.substring(i + 1, i + 3).toIntOrNull(16) ?: return null
            out.write(value)
            i += 3
        } else {
            if (c.code > 0x7F) return null
            out.write(c.code)
            i++
        }
    }
    return out.toByteArray()
}

internal fun FrameRateUtils.looksLikeHlsPlaylistText(text: String): Boolean {
    return text.trimStart { it <= ' ' || it == '\uFEFF' }.startsWith("#EXTM3U")
}

internal fun FrameRateUtils.fileStartsWithHlsPlaylist(file: java.io.File): Boolean {
    if (!file.exists() || file.length() < 7L) return false
    return runCatching {
        java.io.RandomAccessFile(file, "r").use { raf ->
            val bytes = ByteArray(32)
            val read = raf.read(bytes)
            if (read <= 0) return false
            looksLikeHlsPlaylistText(String(bytes, 0, read, Charsets.UTF_8))
        }
    }.getOrDefault(false)
}

internal fun FrameRateUtils.readPlaylistTextIfPlaylist(file: java.io.File): String? {
    if (!file.exists() || file.length() <= 0L) return null
    return runCatching {
        val length = file.length().coerceAtMost(HLS_PLAYLIST_MAX_BYTES)
        java.io.RandomAccessFile(file, "r").use { raf ->
            val bytes = ByteArray(length.toInt())
            raf.readFully(bytes)
            String(bytes, Charsets.UTF_8).takeIf {
                looksLikeHlsPlaylistText(it)
            }
        }
    }.getOrNull()
}

/**
 * Range GET returning raw bytes (unlike [fetchHttpRangeToFile] which streams to disk).
 * A server that ignores Range (HTTP 200) is only acceptable when the requested range
 * starts at 0 — the response body is then the file prefix we wanted anyway.
 */
internal fun FrameRateUtils.fetchHttpRangeBytes(
    url: String,
    headers: Map<String, String>,
    rangeHeader: String,
    maxBytes: Long,
    isCancelled: () -> Boolean
): ByteArray? {
    if (isCancelled()) return null
    val rangeStart = rangeHeader.substringAfter("bytes=", "")
        .substringBefore('-').toLongOrNull() ?: return null
    val request = try {
        val requestBuilder = okhttp3.Request.Builder()
            .url(url)
            .header("Range", rangeHeader)
        if (headers.none { it.key.equals("User-Agent", ignoreCase = true) }) {
            requestBuilder.header("User-Agent", com.nuvio.tv.ui.screens.player.PlayerMediaSourceFactory.DEFAULT_USER_AGENT)
        }
        headers.forEach { (k, v) ->
            if (v.isNotBlank() && !k.equals("Range", ignoreCase = true)) {
                requestBuilder.header(k, v)
            }
        }
        requestBuilder.build()
    } catch (_: Exception) {
        return null
    }
    val call = probeHttpClient.newCall(request)
    return try {
        call.execute().use { response ->
            val acceptable = response.code == 206 || (response.code == 200 && rangeStart == 0L)
            if (!acceptable) return null
            val body = response.body ?: return null
            body.byteStream().use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0L
                while (total < maxBytes) {
                    if (isCancelled()) {
                        call.cancel()
                        return null
                    }
                    val read = input.read(buffer, 0, minOf(buffer.size.toLong(), maxBytes - total).toInt())
                    if (read <= 0) break
                    out.write(buffer, 0, read)
                    total += read
                }
                out.toByteArray()
            }
        }
    } catch (e: Exception) {
        call.cancel()
        null
    }
}

internal fun FrameRateUtils.fetchHttpGetBytes(
    url: String,
    headers: Map<String, String>,
    maxBytes: Long,
    isCancelled: () -> Boolean = NEVER_CANCELLED
): ByteArray? {
    if (isCancelled()) return null
    val request = try {
        val requestBuilder = okhttp3.Request.Builder().url(url)
        if (headers.none { it.key.equals("User-Agent", ignoreCase = true) }) {
            requestBuilder.header("User-Agent", com.nuvio.tv.ui.screens.player.PlayerMediaSourceFactory.DEFAULT_USER_AGENT)
        }
        headers.forEach { (k, v) ->
            if (v.isNotBlank() && !k.equals("Range", ignoreCase = true)) {
                requestBuilder.header(k, v)
            }
        }
        requestBuilder.build()
    } catch (_: Exception) {
        return null
    }
    val call = probeHttpClient.newCall(request)
    return try {
        call.execute().use { response ->
            if (!response.isSuccessful) {
                Log.w(TAG, "fetchHttpGetBytes server returned ${response.code} for host=${parseUriHost(url)}")
                return null
            }
            val body = response.body ?: return null
            body.byteStream().use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0L
                while (total < maxBytes) {
                    if (isCancelled()) {
                        call.cancel()
                        return null
                    }
                    val read = input.read(buffer, 0, minOf(buffer.size.toLong(), maxBytes - total).toInt())
                    if (read <= 0) break
                    out.write(buffer, 0, read)
                    total += read
                }
                out.toByteArray()
            }
        }
    } catch (e: Exception) {
        call.cancel()
        Log.w(TAG, "fetchHttpGetBytes failed for host=${parseUriHost(url)}: ${e.message}")
        null
    }
}

internal fun FrameRateUtils.resolvePlaylistUri(base: String, ref: String): String {
    if (ref.startsWith("http://", ignoreCase = true) ||
        ref.startsWith("https://", ignoreCase = true)
    ) {
        return ref
    }
    if (ref.startsWith("//")) {
        // Protocol-relative ref. URI.resolve against an opaque base (e.g. a data:
        // playlist) returns "//host/path" unchanged, which no fetcher can use.
        val scheme = if (base.startsWith("http://", ignoreCase = true)) "http" else "https"
        return "$scheme:$ref"
    }
    return try {
        val resolved = java.net.URI(base).resolve(ref).toString()
        if (resolved.isNotBlank()) resolved else fallbackResolvePlaylistUri(base, ref)
    } catch (_: Exception) {
        fallbackResolvePlaylistUri(base, ref)
    }
}

internal fun FrameRateUtils.fallbackResolvePlaylistUri(base: String, ref: String): String {
    return when {
        ref.startsWith("//") -> {
            val scheme = base.substringBefore("://", missingDelimiterValue = "https")
            "$scheme:$ref"
        }
        ref.startsWith('/') -> {
            val schemeEnd = base.indexOf("://")
            if (schemeEnd > 0) base.substring(0, schemeEnd + 3) +
                base.substring(schemeEnd + 3).substringBefore('/') + ref
            else ref
        }
        else -> base.substringBeforeLast('/', missingDelimiterValue = "")
            .substringBefore('?') + "/" + ref
    }
}

internal fun FrameRateUtils.isHlsMasterPlaylist(playlist: String): Boolean {
    return playlist.lineSequence().any {
        it.trimStart().startsWith("#EXT-X-STREAM-INF") ||
            it.trimStart().startsWith("#EXT-X-I-FRAME-STREAM-INF")
    }
}

internal data class HlsMasterVariant(
    val uri: String,
    val bandwidth: Long,
    val frameRate: Float?,
    val width: Int?,
    val height: Int?
)

internal fun FrameRateUtils.parseHlsMasterVariant(playlist: String): HlsMasterVariant? {
    var bestBandwidth = -1L
    var best: HlsMasterVariant? = null
    var pendingBandwidth = -1L
    var pendingFrameRate: Float? = null
    var pendingWidth: Int? = null
    var pendingHeight: Int? = null
    var hasPendingVariant = false
    for (rawLine in playlist.lineSequence()) {
        val line = rawLine.trim()
        if (line.isEmpty()) continue
        if (line.startsWith("#EXT-X-STREAM-INF")) {
            pendingBandwidth = Regex("(?<![A-Z-])BANDWIDTH=(\\d+)")
                .find(line)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: -1L
            pendingFrameRate = Regex("(?<![A-Z-])FRAME-RATE=([0-9]+(?:\\.[0-9]+)?)")
                .find(line)?.groupValues?.getOrNull(1)?.toFloatOrNull()
            val resolution = Regex("(?<![A-Z-])RESOLUTION=(\\d+)x(\\d+)")
                .find(line)?.groupValues
            pendingWidth = resolution?.getOrNull(1)?.toIntOrNull()
            pendingHeight = resolution?.getOrNull(2)?.toIntOrNull()
            hasPendingVariant = true
        } else if (line.startsWith("#")) {
            continue
        } else if (hasPendingVariant) {
            val candidate = HlsMasterVariant(
                uri = line,
                bandwidth = pendingBandwidth,
                frameRate = pendingFrameRate,
                width = pendingWidth,
                height = pendingHeight
            )
            if (pendingBandwidth > bestBandwidth || best == null) {
                bestBandwidth = pendingBandwidth
                best = candidate
            }
            hasPendingVariant = false
            pendingBandwidth = -1L
            pendingFrameRate = null
            pendingWidth = null
            pendingHeight = null
        }
    }
    return best
}

internal fun FrameRateUtils.parseHlsMasterVariantUri(playlist: String): String? {
    return parseHlsMasterVariant(playlist)?.uri
}

internal fun FrameRateUtils.parseHlsMediaPlaylist(playlist: String): HlsMediaPlaylist? {
    if (!playlist.trimStart().startsWith("#EXTM3U")) return null
    var initUri: String? = null
    var initByteRangeStart: Long? = null
    var initByteRangeLength: Long? = null
    var mediaSequence = 0L
    var segmentIndex = 0L
    var keyMethod: String? = null
    var keyUri: String? = null
    var keyIv: String? = null
    var pendingByteRangeLength: Long? = null
    var pendingByteRangeOffset: Long? = null
    val byteRangeEndByUri = HashMap<String, Long>()
    val segments = ArrayList<HlsMediaSegment>()
    val uriAttribute = Regex("URI=\"([^\"]+)\"")
    val ivAttribute = Regex("IV=0x([0-9a-fA-F]+)")
    val byteRangePattern = Regex("(\\d+)(?:@(\\d+))?")
    val keyMethodPattern = Regex("METHOD=([A-Za-z0-9-]+)")
    val mediaSequencePattern = Regex("MEDIA-SEQUENCE:(\\d+)")

    for (rawLine in playlist.lineSequence()) {
        val line = rawLine.trim()
        if (line.isEmpty()) continue
        when {
            line.startsWith("#EXT-X-I-FRAMES-ONLY") -> return null
            line.startsWith("#EXT-X-MEDIA-SEQUENCE") -> {
                mediaSequence = mediaSequencePattern.find(line)
                    ?.groupValues?.getOrNull(1)?.toLongOrNull() ?: mediaSequence
            }
            line.startsWith("#EXT-X-MAP") -> {
                if (initUri == null) {
                    initUri = uriAttribute.find(line)?.groupValues?.getOrNull(1)
                    val mapRange = Regex("BYTERANGE=\"(\\d+)(?:@(\\d+))?\"").find(line)
                    if (mapRange != null) {
                        initByteRangeLength = mapRange.groupValues[1].toLongOrNull()
                        initByteRangeStart = mapRange.groupValues.getOrNull(2)?.toLongOrNull()
                    }
                }
            }
            line.startsWith("#EXT-X-KEY") -> {
                val method = keyMethodPattern.find(line)
                    ?.groupValues?.getOrNull(1)?.uppercase(Locale.ROOT)
                if (method == null) continue
                keyMethod = method
                if (method == "NONE") {
                    keyUri = null
                    keyIv = null
                } else {
                    keyUri = uriAttribute.find(line)?.groupValues?.getOrNull(1)
                    keyIv = ivAttribute.find(line)?.groupValues?.getOrNull(1)
                }
            }
            line.startsWith("#EXT-X-BYTERANGE") -> {
                val spec = line.substringAfter(':').trim()
                val match = byteRangePattern.find(spec)
                pendingByteRangeLength = match?.groupValues?.getOrNull(1)
                    ?.toLongOrNull()?.takeIf { it > 0 }
                pendingByteRangeOffset = match?.groupValues?.getOrNull(2)?.toLongOrNull()
            }
            line.startsWith("#") -> Unit
            else -> {
                val rangeLength = pendingByteRangeLength
                val explicitOffset = pendingByteRangeOffset
                pendingByteRangeLength = null
                pendingByteRangeOffset = null
                var rangeStart: Long? = null
                if (rangeLength != null) {
                    // RFC 8216: a BYTERANGE without @offset continues where the previous
                    // byte-range segment of the same URI ended.
                    val start = explicitOffset ?: byteRangeEndByUri[line]
                    if (start == null) {
                        segmentIndex++
                        continue
                    }
                    rangeStart = start
                    byteRangeEndByUri[line] = start + rangeLength
                }
                segments += HlsMediaSegment(
                    uri = line,
                    byteRangeStart = rangeStart,
                    byteRangeLength = rangeLength,
                    sequenceNumber = mediaSequence + segmentIndex,
                    keyMethod = keyMethod,
                    keyUri = keyUri,
                    keyIv = keyIv
                )
                segmentIndex++
            }
        }
    }
    if (segments.isEmpty()) return null
    return HlsMediaPlaylist(
        segments = segments,
        initUri = initUri,
        initByteRangeStart = initByteRangeStart,
        initByteRangeLength = initByteRangeLength
    )
}

internal fun FrameRateUtils.detectFrameRateFromHlsPlaylist(
    context: Context,
    playlistUrl: String,
    headers: Map<String, String>,
    playlistFile: java.io.File?,
    isCancelled: () -> Boolean
): FrameRateDetection? {
    var currentUrl = playlistUrl
    val isInlineDataUri = parseUriScheme(playlistUrl) == "data"
    var playlistText: String = playlistFile?.let(::readPlaylistTextIfPlaylist)
        ?: if (isInlineDataUri) {
            decodeInlineHlsPlaylist(playlistUrl) ?: run {
                Log.d(TAG, "HLS probe: failed to decode inline data: playlist")
                return null
            }
        } else {
            fetchHttpGetBytes(currentUrl, headers, HLS_PLAYLIST_MAX_BYTES, isCancelled)
                ?.toString(Charsets.UTF_8)
                ?: run {
                    Log.d(TAG, "HLS probe: failed to fetch initial playlist")
                    return null
                }
        }
    if (!looksLikeHlsPlaylistText(playlistText)) {
        Log.d(TAG, "HLS probe: initial payload is not #EXTM3U (inline=$isInlineDataUri)")
        return null
    }

    // Master playlists can nest (master -> variant master -> media playlist); follow up
    // to two hops before giving up. Keep any RESOLUTION from the selected variant so
    // segment-based measurements (which lack dimensions on TS) still support resolution
    // matching when FRAME-RATE is absent.
    var masterHops = 0
    var resolvedWidth: Int? = null
    var resolvedHeight: Int? = null
    while (isHlsMasterPlaylist(playlistText) && masterHops < 2) {
        val variant = parseHlsMasterVariant(playlistText) ?: run {
            Log.d(TAG, "HLS probe: master playlist hop $masterHops had no selectable variant")
            return null
        }
        val variantWidth = variant.width?.takeIf { it > 0 }
        val variantHeight = variant.height?.takeIf { it > 0 }
        if (variantWidth != null && variantHeight != null) {
            resolvedWidth = variantWidth
            resolvedHeight = variantHeight
        }
        // Declared variant attributes are authoritative enough to skip the segment probe;
        // they also carry the resolution the segment measurement cannot provide.
        variant.frameRate?.takeIf(::isValidVideoFrameRate)?.let { declared ->
            Log.d(TAG, "HLS probe: master attributes fps=$declared size=${resolvedWidth}x${resolvedHeight}")
            return FrameRateDetection(
                raw = declared,
                snapped = snapToStandardRate(declared),
                videoWidth = resolvedWidth,
                videoHeight = resolvedHeight
            )
        }
        currentUrl = resolvePlaylistUri(currentUrl, variant.uri)
        val variantScheme = parseUriScheme(currentUrl)
        if (variantScheme != "http" && variantScheme != "https") {
            Log.d(TAG, "HLS probe: master variant resolved to unsupported scheme=$variantScheme")
            return null
        }
        playlistText = fetchHttpGetBytes(currentUrl, headers, HLS_PLAYLIST_MAX_BYTES, isCancelled)
            ?.toString(Charsets.UTF_8)
            ?: run {
                Log.d(TAG, "HLS probe: failed to fetch variant playlist (hop=$masterHops)")
                return null
            }
        if (!looksLikeHlsPlaylistText(playlistText)) {
            Log.d(TAG, "HLS probe: variant playlist response is not #EXTM3U (hop=$masterHops)")
            return null
        }
        masterHops++
    }
    if (isHlsMasterPlaylist(playlistText)) {
        Log.d(TAG, "HLS probe: exceeded max master playlist hops ($masterHops)")
        return null
    }

    val media = parseHlsMediaPlaylist(playlistText) ?: run {
        Log.d(TAG, "HLS probe: media playlist had no probeable segments (or I-FRAMES-ONLY)")
        return null
    }
    val initUrl = media.initUri?.let { resolvePlaylistUri(currentUrl, it) }

    var attemptedSegments = 0
    for (segment in media.segments.asSequence().take(HLS_MAX_SEGMENTS_TO_PROBE)) {
        if (isCancelled()) return null
        val segmentUrl = resolvePlaylistUri(currentUrl, segment.uri)
        val segmentScheme = parseUriScheme(segmentUrl)
        if (segmentScheme != "http" && segmentScheme != "https") {
            Log.d(TAG, "HLS probe: skipping segment with unsupported scheme=$segmentScheme")
            continue
        }
        attemptedSegments++
        detectFrameRateFromHlsSegment(
            context = context,
            segmentUrl = segmentUrl,
            headers = headers,
            byteRangeStart = segment.byteRangeStart,
            byteRangeLength = segment.byteRangeLength,
            sequenceNumber = segment.sequenceNumber,
            keyMethod = segment.keyMethod,
            keyUri = segment.keyUri?.let { resolvePlaylistUri(currentUrl, it) },
            keyIv = segment.keyIv,
            initUrl = initUrl,
            initByteRangeStart = media.initByteRangeStart,
            initByteRangeLength = media.initByteRangeLength,
            isCancelled = isCancelled
        )?.let { detection ->
            return detection.withFallbackVideoSize(resolvedWidth, resolvedHeight)
        }
    }
    Log.d(TAG, "HLS probe: exhausted $attemptedSegments segment(s) without FPS detection (hasInit=${initUrl != null})")
    return null
}

internal fun FrameRateUtils.detectFrameRateFromHlsSegment(
    context: Context,
    segmentUrl: String,
    headers: Map<String, String>,
    byteRangeStart: Long?,
    byteRangeLength: Long?,
    sequenceNumber: Long,
    keyMethod: String?,
    keyUri: String?,
    keyIv: String?,
    initUrl: String?,
    initByteRangeStart: Long?,
    initByteRangeLength: Long?,
    isCancelled: () -> Boolean
): FrameRateDetection? {
    if (byteRangeLength != null && byteRangeStart == null) {
        Log.d(TAG, "HLS probe: skipping segment with unresolved byte range")
        return null
    }
    val maxBytes = if (byteRangeLength != null && byteRangeLength > 0) {
        byteRangeLength.coerceAtMost(HLS_SEGMENT_PROBE_MAX_BYTES)
    } else {
        HLS_SEGMENT_PROBE_MAX_BYTES
    }
    val rangeBase = byteRangeStart ?: 0L

    if (keyMethod == "AES-128") {
        // Full-file CBC decryption needs the ciphertext prefix anyway; keep the
        // single-shot fetch for encrypted segments.
        if (byteRangeLength != null) {
            Log.d(TAG, "HLS probe: skipping AES-128 byte-ranged segment")
            return null
        }
        return probeEncryptedHlsSegment(
            context = context,
            segmentUrl = segmentUrl,
            headers = headers,
            maxBytes = maxBytes,
            keyUri = keyUri,
            keyIv = keyIv,
            sequenceNumber = sequenceNumber,
            initUrl = initUrl,
            initByteRangeStart = initByteRangeStart,
            initByteRangeLength = initByteRangeLength,
            isCancelled = isCancelled
        )
    }

    // Peek the first chunk to classify the payload, then either stream-parse the
    // MPEG-TS PES timestamps (stops as soon as enough samples are collected) or fall
    // back to the full-size fMP4 probe.
    val firstChunkBytes = minOf(HLS_TS_CHUNK_BYTES, maxBytes)
    val firstChunk = fetchHlsSegmentPrefix(
        url = segmentUrl,
        headers = headers,
        rangeBase = rangeBase,
        length = firstChunkBytes,
        isCancelled = isCancelled
    ) ?: run {
        Log.d(TAG, "HLS probe: segment prefix fetch failed")
        return null
    }
    if (firstChunk.isEmpty()) {
        Log.d(TAG, "HLS probe: segment prefix fetch returned 0 bytes")
        return null
    }

    if (tsSyncOffset(firstChunk) != null) {
        val detection = probeHlsTsSegmentStreaming(
            segmentUrl = segmentUrl,
            headers = headers,
            rangeBase = rangeBase,
            maxBytes = maxBytes,
            firstChunk = firstChunk,
            isCancelled = isCancelled
        )
        if (detection == null) {
            Log.d(TAG, "HLS probe: TS PES streaming probe yielded no FPS")
        }
        return detection
    }

    if (looksLikeFragmentedMp4(firstChunk)) {
        val detection = probeHlsFmp4SegmentRemote(
            context = context,
            segmentUrl = segmentUrl,
            headers = headers,
            rangeBase = rangeBase,
            maxBytes = maxBytes,
            firstChunk = firstChunk,
            firstChunkBytes = firstChunkBytes,
            initUrl = initUrl,
            initByteRangeStart = initByteRangeStart,
            initByteRangeLength = initByteRangeLength,
            isCancelled = isCancelled
        )
        if (detection == null) {
            Log.d(TAG, "HLS probe: fMP4 segment probe yielded no FPS (hasInit=${initUrl != null})")
        }
        return detection
    }

    val magicHex = firstChunk.take(8).joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    Log.d(TAG, "HLS probe: unrecognized segment payload (size=${firstChunk.size}B, head=0x$magicHex)")
    return null
}

internal fun FrameRateUtils.probeHlsTsSegmentStreaming(
    segmentUrl: String,
    headers: Map<String, String>,
    rangeBase: Long,
    maxBytes: Long,
    firstChunk: ByteArray,
    isCancelled: () -> Boolean
): FrameRateDetection? {
    val sampler = HlsTsPesSampler()
    sampler.feed(firstChunk)
    var downloaded = firstChunk.size.toLong()
    while (sampler.result == null && !sampler.failed &&
        downloaded < maxBytes && !isCancelled()
    ) {
        val want = minOf(HLS_TS_CHUNK_BYTES, maxBytes - downloaded)
        val absStart = rangeBase + downloaded
        val chunk = fetchHttpRangeBytes(
            url = segmentUrl,
            headers = headers,
            rangeHeader = "bytes=$absStart-${absStart + want - 1}",
            maxBytes = want,
            isCancelled = isCancelled
        )
        if (chunk == null) {
            // Range rejected mid-stream (server ignores Range): refetch the whole
            // probe prefix with a plain GET and restart the sampler on it.
            return probeHlsTsSegmentPrefixFallback(
                segmentUrl = segmentUrl,
                headers = headers,
                rangeBase = rangeBase,
                maxBytes = maxBytes,
                isCancelled = isCancelled
            )
        }
        if (chunk.isEmpty()) break
        downloaded += chunk.size
        sampler.feed(chunk)
    }
    return sampler.finish()
}

internal fun FrameRateUtils.probeHlsTsSegmentPrefixFallback(
    segmentUrl: String,
    headers: Map<String, String>,
    rangeBase: Long,
    maxBytes: Long,
    isCancelled: () -> Boolean
): FrameRateDetection? {
    val prefix = fetchHlsSegmentPrefix(
        url = segmentUrl,
        headers = headers,
        rangeBase = rangeBase,
        length = maxBytes,
        isCancelled = isCancelled
    ) ?: return null
    val sampler = HlsTsPesSampler()
    sampler.feed(prefix)
    return sampler.finish()
}

/**
 * Fetches [length] bytes starting at [rangeBase] of an HLS segment. Tries a Range
 * request first; if the server ignores Range (or the request fails), falls back to a
 * plain GET of the file prefix and slices out the wanted window. The plain-GET path
 * is capped so a huge byte-range offset cannot trigger an unbounded download.
 */
internal fun FrameRateUtils.fetchHlsSegmentPrefix(
    url: String,
    headers: Map<String, String>,
    rangeBase: Long,
    length: Long,
    isCancelled: () -> Boolean
): ByteArray? {
    fetchHttpRangeBytes(
        url = url,
        headers = headers,
        rangeHeader = "bytes=$rangeBase-${rangeBase + length - 1}",
        maxBytes = length,
        isCancelled = isCancelled
    )?.takeIf { it.isNotEmpty() }?.let { return it }

    val needed = rangeBase + length
    if (needed > HLS_PROBE_PREFIX_FALLBACK_MAX_BYTES || needed > Int.MAX_VALUE) {
        return null
    }
    val data = fetchHttpGetBytes(url, headers, needed, isCancelled) ?: return null
    if (data.size.toLong() <= rangeBase) return null
    val end = minOf(data.size.toLong(), needed).toInt()
    return data.copyOfRange(rangeBase.toInt(), end).takeIf { it.isNotEmpty() }
}

internal fun FrameRateUtils.probeHlsFmp4SegmentRemote(
    context: Context,
    segmentUrl: String,
    headers: Map<String, String>,
    rangeBase: Long,
    maxBytes: Long,
    firstChunk: ByteArray,
    firstChunkBytes: Long,
    initUrl: String?,
    initByteRangeStart: Long?,
    initByteRangeLength: Long?,
    isCancelled: () -> Boolean
): FrameRateDetection? {
    // If the classification peek already reached EOF (returned fewer bytes than requested)
    // or already covered maxBytes, reuse it without a second HTTP request.
    val segmentData = if (firstChunk.size.toLong() < firstChunkBytes ||
        firstChunk.size.toLong() >= maxBytes
    ) {
        firstChunk
    } else {
        fetchHlsSegmentPrefix(
            url = segmentUrl,
            headers = headers,
            rangeBase = rangeBase,
            length = maxBytes,
            isCancelled = isCancelled
        ) ?: run {
            Log.d(TAG, "HLS probe: fMP4 full segment fetch failed")
            return null
        }
    }
    return probeHlsFmp4Segment(
        context = context,
        segmentData = segmentData,
        initUrl = initUrl,
        initByteRangeStart = initByteRangeStart,
        initByteRangeLength = initByteRangeLength,
        headers = headers,
        isCancelled = isCancelled
    )
}

internal fun FrameRateUtils.probeEncryptedHlsSegment(
    context: Context,
    segmentUrl: String,
    headers: Map<String, String>,
    maxBytes: Long,
    keyUri: String?,
    keyIv: String?,
    sequenceNumber: Long,
    initUrl: String?,
    initByteRangeStart: Long?,
    initByteRangeLength: Long?,
    isCancelled: () -> Boolean
): FrameRateDetection? {
    val segmentFile = try {
        java.io.File.createTempFile("afr_hls_seg_", ".tmp", context.cacheDir)
    } catch (e: Exception) {
        return null
    }
    try {
        val result = fetchHttpRangeToFile(
            url = segmentUrl,
            headers = headers,
            rangeHeader = "bytes=0-${maxBytes - 1}",
            maxBytes = maxBytes,
            targetFile = segmentFile,
            fileOffset = 0L,
            isCancelled = isCancelled
        )
        if (!result.success || segmentFile.length() <= 0L) {
            Log.d(TAG, "HLS probe: AES-128 segment fetch failed")
            return null
        }
        val data = decryptHlsAes128Segment(
            data = segmentFile.readBytes(),
            keyUri = keyUri,
            keyIv = keyIv,
            sequenceNumber = sequenceNumber,
            headers = headers,
            isCancelled = isCancelled
        ) ?: run {
            Log.d(TAG, "HLS probe: AES-128 segment decryption failed")
            return null
        }
        return probeHlsSegmentPayload(
            context = context,
            data = data,
            initUrl = initUrl,
            initByteRangeStart = initByteRangeStart,
            initByteRangeLength = initByteRangeLength,
            headers = headers,
            isCancelled = isCancelled
        )
    } catch (e: Exception) {
        return null
    } finally {
        runCatching { segmentFile.delete() }
    }
}

internal fun FrameRateUtils.probeHlsSegmentPayload(
    context: Context,
    data: ByteArray,
    initUrl: String?,
    initByteRangeStart: Long?,
    initByteRangeLength: Long?,
    headers: Map<String, String>,
    isCancelled: () -> Boolean
): FrameRateDetection? {
    if (data.isEmpty()) return null
    if (tsSyncOffset(data) != null) {
        return measureFrameRateFromTransportStream(data)
    }
    if (looksLikeFragmentedMp4(data)) {
        return probeHlsFmp4Segment(
            context = context,
            segmentData = data,
            initUrl = initUrl,
            initByteRangeStart = initByteRangeStart,
            initByteRangeLength = initByteRangeLength,
            headers = headers,
            isCancelled = isCancelled
        )
    }
    val magicHex = data.take(8).joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    Log.d(TAG, "HLS probe: unrecognized decrypted segment payload (size=${data.size}B, head=0x$magicHex)")
    return null
}

internal fun FrameRateUtils.probeHlsFmp4Segment(
    context: Context,
    segmentData: ByteArray,
    initUrl: String?,
    initByteRangeStart: Long?,
    initByteRangeLength: Long?,
    headers: Map<String, String>,
    isCancelled: () -> Boolean
): FrameRateDetection? {
    val probeFile = try {
        java.io.File.createTempFile("afr_hls_fmp4_", ".mp4", context.cacheDir)
    } catch (e: Exception) {
        return null
    }
    try {
        if (!initUrl.isNullOrBlank() && !isCancelled()) {
            val initScheme = parseUriScheme(initUrl)
            if (initScheme != "http" && initScheme != "https") {
                Log.d(TAG, "HLS probe: fMP4 init URI has unsupported scheme=$initScheme")
                return null
            }
            val initBytes = if (initByteRangeLength != null && initByteRangeLength > 0) {
                val start = initByteRangeStart ?: 0L
                fetchHlsSegmentPrefix(
                    url = initUrl,
                    headers = headers,
                    rangeBase = start,
                    length = initByteRangeLength.coerceAtMost(HLS_INIT_SEGMENT_MAX_BYTES),
                    isCancelled = isCancelled
                )
            } else {
                fetchHttpGetBytes(
                    url = initUrl,
                    headers = headers,
                    maxBytes = HLS_INIT_SEGMENT_MAX_BYTES,
                    isCancelled = isCancelled
                )
            }
            if (initBytes == null || initBytes.isEmpty()) {
                // No usable init segment: the concatenated file would lack moov and the
                // extractor cannot parse it anyway.
                Log.d(TAG, "HLS probe: failed to fetch fMP4 init segment")
                return null
            }
            probeFile.writeBytes(initBytes)
        }
        probeFile.appendBytes(segmentData)
        return detectFrameRateFromLocalFile(
            context = context,
            file = probeFile,
            allowTimestampSampling = true,
            isCancelled = isCancelled
        )
    } finally {
        runCatching { probeFile.delete() }
    }
}

/**
 * Decrypts an AES-128 (full-file) HLS segment. The IV comes from the playlist's EXT-X-KEY
 * IV attribute, or defaults to the segment's media sequence number as a 128-bit big-endian
 * value per RFC 8216.
 */
internal fun FrameRateUtils.decryptHlsAes128Segment(
    data: ByteArray,
    keyUri: String?,
    keyIv: String?,
    sequenceNumber: Long,
    headers: Map<String, String>,
    isCancelled: () -> Boolean
): ByteArray? {
    if (keyUri.isNullOrBlank() || isCancelled()) return null
    val keyScheme = parseUriScheme(keyUri)
    if (keyScheme != "http" && keyScheme != "https") {
        Log.d(TAG, "HLS probe: AES-128 key URI has unsupported scheme=$keyScheme")
        return null
    }
    val usable = data.size - (data.size % 16)
    if (usable <= 0) return null
    val keyBytes = fetchHttpGetBytes(keyUri, headers, 64L, isCancelled)
        ?.takeIf { it.size == 16 || it.size == 24 || it.size == 32 }
        ?: return null
    val iv = hlsAes128Iv(keyIv, sequenceNumber) ?: return null
    return runCatching {
        val cipher = javax.crypto.Cipher.getInstance("AES/CBC/NoPadding")
        cipher.init(
            javax.crypto.Cipher.DECRYPT_MODE,
            javax.crypto.spec.SecretKeySpec(keyBytes, "AES"),
            javax.crypto.spec.IvParameterSpec(iv)
        )
        cipher.doFinal(data, 0, usable)
    }.getOrNull()
}

internal fun FrameRateUtils.hlsAes128Iv(keyIv: String?, sequenceNumber: Long): ByteArray? {
    if (!keyIv.isNullOrBlank()) {
        val hex = keyIv.removePrefix("0x").removePrefix("0X")
        if (hex.length == 32) {
            return runCatching {
                ByteArray(16) { i ->
                    hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
                }
            }.getOrNull()
        }
        return null
    }
    val iv = ByteArray(16)
    var value = sequenceNumber
    for (i in 15 downTo 8) {
        iv[i] = (value and 0xFF).toByte()
        value = value ushr 8
    }
    return iv
}

/**
 * Sniffs the leading ISO-BMFF box type of an HLS fMP4 segment. CMAF segments can open with
 * any of these top-level boxes before the first moof (styp is common but not guaranteed).
 */
internal fun FrameRateUtils.looksLikeFragmentedMp4(data: ByteArray): Boolean {
    if (data.size < 8) return false
    val type = String(data, 4, 4, Charsets.US_ASCII)
    return type == "styp" || type == "ftyp" || type == "moof" || type == "free" ||
        type == "skip" || type == "sidx" || type == "prft" || type == "emsg"
}

internal fun FrameRateUtils.tsSyncOffset(data: ByteArray): Int? {
    val limit = minOf(TS_PACKET_SIZE, data.size)
    for (candidate in 0 until limit) {
        var ok = true
        for (packet in 0 until 3) {
            val index = candidate + packet * TS_PACKET_SIZE
            if (index >= data.size || (data[index].toInt() and 0xFF) != TS_SYNC_BYTE) {
                ok = false
                break
            }
        }
        if (ok) return candidate
    }
    return null
}

/**
 * Measures the frame rate of an MPEG-TS segment from video PES PTS timestamps.
 * Encoders emit one PES per frame, so PES count over the PTS span gives the frame rate.
 * PES headers stay cleartext even under SAMPLE-AES encryption.
 */
internal fun FrameRateUtils.measureFrameRateFromTransportStream(data: ByteArray): FrameRateDetection? {
    val start = tsSyncOffset(data) ?: return null
    var pmtPid = -1
    var videoPid = -1
    val ptsList = ArrayList<Long>(HLS_MAX_PES_SAMPLES)

    var offset = start
    while (offset + TS_PACKET_SIZE <= data.size && ptsList.size < HLS_MAX_PES_SAMPLES) {
        val packetStart = offset
        offset += TS_PACKET_SIZE
        if ((data[packetStart].toInt() and 0xFF) != TS_SYNC_BYTE) break
        val pusi = (data[packetStart + 1].toInt() and 0x40) != 0
        val pid = ((data[packetStart + 1].toInt() and 0x1F) shl 8) or
            (data[packetStart + 2].toInt() and 0xFF)
        val adaptation = (data[packetStart + 3].toInt() shr 4) and 0x3
        if (adaptation == 0 || adaptation == 2) continue
        var payload = packetStart + 4
        if (adaptation == 3) {
            val adaptationLength = data[payload].toInt() and 0xFF
            payload += 1 + adaptationLength
        }
        val packetEnd = packetStart + TS_PACKET_SIZE
        if (payload >= packetEnd) continue

        when {
            pid == 0 && pusi -> {
                pmtPid = parseTsPatPmtPid(data, payload, packetEnd) ?: pmtPid
            }
            pid == pmtPid && pmtPid >= 0 && pusi -> {
                videoPid = parseTsPmtVideoPid(data, payload, packetEnd) ?: videoPid
            }
            pid == videoPid && videoPid >= 0 && pusi -> {
                parseTsPesPts(data, payload, packetEnd)?.let { ptsList.add(it) }
            }
        }
    }

    if (ptsList.size < HLS_MIN_PES_SAMPLES) return null
    val ptsTimestampsUs = ptsList.map { it * 1_000_000L / 90_000L }
    val averageFrameDurationUs =
        averageSampleDurationUs(ptsTimestampsUs, skipFirst = 2, skipLast = 4) ?: return null
    val measured = 1_000_000f / averageFrameDurationUs
    if (!isValidVideoFrameRate(measured)) return null
    return FrameRateDetection(
        raw = measured,
        snapped = snapProbeRateByFrameDuration(measured, averageFrameDurationUs)
    )
}

/**
 * Incremental MPEG-TS PES sampler for chunked HLS segment downloads. feed() accepts
 * arbitrary chunk boundaries: it buffers the trailing partial TS packet and keeps the
 * PAT/PMT/video-PID state across calls. Once [HLS_TS_PES_TARGET_SAMPLES] video PES
 * timestamps are known, [result] is populated and callers can stop downloading.
 */
internal class HlsTsPesSampler {
    private var carry = ByteArray(0)
    private var syncStart = -1
    private var pmtPid = -1
    private var videoPid = -1
    private val ptsList = ArrayList<Long>(FrameRateUtils.HLS_MAX_PES_SAMPLES)
    var result: FrameRateDetection? = null
        private set
    var failed = false
        private set
    private var completed = false

    fun feed(chunk: ByteArray) {
        if (failed || completed || chunk.isEmpty()) return
        val combined = if (carry.isEmpty()) chunk else carry + chunk
        var packetStart: Int
        if (syncStart < 0) {
            if (combined.size < FrameRateUtils.TS_PACKET_SIZE * 4) {
                carry = combined
                return
            }
            val found = FrameRateUtils.tsSyncOffset(combined)
            if (found == null || found < 0) {
                failed = true
                carry = ByteArray(0)
                return
            }
            syncStart = found
            packetStart = found
        } else {
            // carry always begins on a TS packet boundary, so in the new combined
            // buffer the next packet starts at index 0 — syncStart was an offset
            // into the previous buffer and must not be reused here.
            packetStart = 0
        }
        var consumedEnd = packetStart
        while (packetStart + FrameRateUtils.TS_PACKET_SIZE <= combined.size) {
            if (!parsePacket(combined, packetStart)) {
                failed = true
                break
            }
            packetStart += FrameRateUtils.TS_PACKET_SIZE
            consumedEnd = packetStart
            if (ptsList.size >= FrameRateUtils.HLS_TS_PES_TARGET_SAMPLES) break
        }
        carry = if (failed) {
            ByteArray(0)
        } else {
            combined.copyOfRange(consumedEnd, combined.size)
        }
        if (ptsList.size >= FrameRateUtils.HLS_TS_PES_TARGET_SAMPLES) {
            completed = true
            result = buildDetection()
        }
    }

    fun finish(): FrameRateDetection? {
        if (result != null || failed) return result
        return buildDetection()
    }

    private fun parsePacket(data: ByteArray, packetStart: Int): Boolean {
        if ((data[packetStart].toInt() and 0xFF) != FrameRateUtils.TS_SYNC_BYTE) return false
        val pusi = (data[packetStart + 1].toInt() and 0x40) != 0
        val pid = ((data[packetStart + 1].toInt() and 0x1F) shl 8) or
            (data[packetStart + 2].toInt() and 0xFF)
        val adaptation = (data[packetStart + 3].toInt() shr 4) and 0x3
        if (adaptation == 0 || adaptation == 2) return true
        var payload = packetStart + 4
        if (adaptation == 3) {
            val adaptationLength = data[payload].toInt() and 0xFF
            payload += 1 + adaptationLength
        }
        val packetEnd = packetStart + FrameRateUtils.TS_PACKET_SIZE
        if (payload >= packetEnd) return true
        when {
            pid == 0 && pusi -> {
                pmtPid = FrameRateUtils.parseTsPatPmtPid(data, payload, packetEnd) ?: pmtPid
            }
            pid == pmtPid && pmtPid >= 0 && pusi -> {
                videoPid = FrameRateUtils.parseTsPmtVideoPid(data, payload, packetEnd) ?: videoPid
            }
            pid == videoPid && videoPid >= 0 && pusi &&
                ptsList.size < FrameRateUtils.HLS_MAX_PES_SAMPLES -> {
                FrameRateUtils.parseTsPesPts(data, payload, packetEnd)?.let { ptsList.add(it) }
            }
        }
        return true
    }

    private fun buildDetection(): FrameRateDetection? {
        if (ptsList.size < FrameRateUtils.HLS_MIN_PES_SAMPLES) return null
        val ptsTimestampsUs = ptsList.map { it * 1_000_000L / 90_000L }
        val averageFrameDurationUs =
            FrameRateUtils.averageSampleDurationUs(ptsTimestampsUs, skipFirst = 2, skipLast = 4) ?: return null
        val measured = 1_000_000f / averageFrameDurationUs
        if (!FrameRateUtils.isValidVideoFrameRate(measured)) return null
        return FrameRateDetection(
            raw = measured,
            snapped = FrameRateUtils.snapProbeRateByFrameDuration(measured, averageFrameDurationUs)
        )
    }
}

internal fun FrameRateUtils.tsSectionBounds(data: ByteArray, payload: Int, end: Int): Pair<Int, Int>? {
    val section = payload + 1 + (data[payload].toInt() and 0xFF)
    if (section + 3 > end) return null
    val sectionLength = ((data[section + 1].toInt() and 0x0F) shl 8) or
        (data[section + 2].toInt() and 0xFF)
    val sectionEnd = section + 3 + sectionLength - 4
    if (sectionEnd > end) return null
    return section to sectionEnd
}

internal fun FrameRateUtils.parseTsPatPmtPid(data: ByteArray, payload: Int, end: Int): Int? {
    val (section, sectionEnd) = tsSectionBounds(data, payload, end) ?: return null
    if ((data[section].toInt() and 0xFF) != 0x00) return null
    var i = section + 8
    while (i + 4 <= sectionEnd) {
        val programNumber = ((data[i].toInt() and 0xFF) shl 8) or
            (data[i + 1].toInt() and 0xFF)
        if (programNumber != 0) {
            return ((data[i + 2].toInt() and 0x1F) shl 8) or
                (data[i + 3].toInt() and 0xFF)
        }
        i += 4
    }
    return null
}

internal fun FrameRateUtils.parseTsPmtVideoPid(data: ByteArray, payload: Int, end: Int): Int? {
    val (section, sectionEnd) = tsSectionBounds(data, payload, end) ?: return null
    if ((data[section].toInt() and 0xFF) != 0x02 || section + 12 > sectionEnd) return null
    val programInfoLength = ((data[section + 10].toInt() and 0x0F) shl 8) or
        (data[section + 11].toInt() and 0xFF)
    var i = section + 12 + programInfoLength
    while (i + 5 <= sectionEnd) {
        val streamType = data[i].toInt() and 0xFF
        val pid = ((data[i + 1].toInt() and 0x1F) shl 8) or
            (data[i + 2].toInt() and 0xFF)
        // 0xDB: H.264 under SAMPLE-AES encryption (PMT stream_type per H.222.0)
        if (streamType == 0x02 || streamType == 0x1B || streamType == 0x24 ||
            streamType == 0xEA || streamType == 0xDB
        ) {
            return pid
        }
        val esInfoLength = ((data[i + 3].toInt() and 0x0F) shl 8) or
            (data[i + 4].toInt() and 0xFF)
        i += 5 + esInfoLength
    }
    return null
}

internal fun FrameRateUtils.parseTsPesPts(data: ByteArray, payload: Int, end: Int): Long? {
    if (payload + 14 > end) return null
    if (data[payload].toInt() != 0 ||
        data[payload + 1].toInt() != 0 ||
        data[payload + 2].toInt() != 1
    ) {
        return null
    }
    val streamId = data[payload + 3].toInt() and 0xFF
    if (streamId !in 0xE0..0xEF) return null
    val ptsDtsFlags = (data[payload + 7].toInt() shr 6) and 0x3
    if (ptsDtsFlags < 2) return null
    val ptsStart = payload + 9
    if (ptsStart + 5 > end) return null
    // PTS is a 33-bit value; each term must be widened to Long before shifting or bits
    // above 31 overflow the Int sign and corrupt timestamps past 2^31.
    return (((data[ptsStart].toInt() and 0x0E).toLong()) shl 29) or
        ((data[ptsStart + 1].toInt() and 0xFF).toLong() shl 22) or
        ((data[ptsStart + 2].toInt() and 0xFE).toLong() shl 14) or
        ((data[ptsStart + 3].toInt() and 0xFF).toLong() shl 7) or
        ((data[ptsStart + 4].toInt() and 0xFE).toLong() shr 1)
}
