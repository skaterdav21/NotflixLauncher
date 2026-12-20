package com.nuvio.tv.core.player

import android.util.Log
import androidx.media3.common.MimeTypes
import java.nio.charset.StandardCharsets
import java.util.Locale
import com.nuvio.tv.core.player.FrameRateUtils.HttpRangeFetchResult
import com.nuvio.tv.core.player.FrameRateUtils.Mp4MdatWalkResult

internal fun FrameRateUtils.isMp4Source(
    sourceUrl: String,
    mimeType: String? = null,
    filename: String? = null
): Boolean {
    if (mimeType?.equals(MimeTypes.VIDEO_MP4, ignoreCase = true) == true ||
        mimeType?.equals("video/iso.segment", ignoreCase = true) == true) return true
    if (filename != null) {
        val lower = filename.lowercase(Locale.ROOT)
        if (lower.endsWith(".mp4") || lower.endsWith(".m4v") || lower.endsWith(".mov")) return true
    }
    val normalized = sourceUrl.substringBefore('?').lowercase(Locale.ROOT)
    return normalized.endsWith(".mp4") || normalized.endsWith(".m4v") || normalized.endsWith(".mov")
}
internal fun FrameRateUtils.parseContentRangeTotalLength(contentRangeHeader: String?): Long? {
    if (contentRangeHeader.isNullOrBlank()) return null
    val totalStr = contentRangeHeader.substringAfter('/', missingDelimiterValue = "").trim()
    if (totalStr == "*") return null
    return totalStr.toLongOrNull()?.takeIf { it > 0L }
}
internal fun FrameRateUtils.patchMdatHeaderForCompactMp4(targetFile: java.io.File, moovOffset: Long) {
    if (!targetFile.exists() || targetFile.length() < 32) return
    runCatching {
        java.io.RandomAccessFile(targetFile, "rw").use { raf ->
            var pos = 0L
            val fileLen = raf.length()
            while (pos + 8 <= fileLen && pos < moovOffset) {
                raf.seek(pos)
                val boxSize32 = raf.readInt().toLong() and 0xFFFFFFFFL
                val type = ByteArray(4)
                raf.readFully(type)
                val typeStr = String(type, Charsets.US_ASCII)

                val is64Bit = boxSize32 == 1L
                val actualBoxSize = if (is64Bit) {
                    raf.readLong()
                } else if (boxSize32 == 0L) {
                    fileLen - pos
                } else {
                    boxSize32
                }

                if (typeStr == "mdat") {
                    val newMdatSize = (moovOffset - pos).coerceAtLeast(8L)
                    raf.seek(pos)
                    if (is64Bit) {
                        raf.writeInt(1)
                        raf.write("mdat".toByteArray(Charsets.US_ASCII))
                        raf.writeLong(newMdatSize)
                    } else {
                        raf.writeInt(newMdatSize.toInt())
                    }
                    Log.d(TAG, "Patched mdat box size to $newMdatSize for compact MP4 probe at pos $pos")
                    break
                }

                if (actualBoxSize <= 0) break
                pos += actualBoxSize
            }
        }
    }
}
internal fun FrameRateUtils.hasFtypAtom(file: java.io.File): Boolean {
    if (!file.exists() || file.length() < 8) return false
    return runCatching {
        java.io.RandomAccessFile(file, "r").use { raf ->
            val bytes = ByteArray(8)
            raf.readFully(bytes)
            val size32 = ((bytes[0].toLong() and 0xFF) shl 24) or
                ((bytes[1].toLong() and 0xFF) shl 16) or
                ((bytes[2].toLong() and 0xFF) shl 8) or
                (bytes[3].toLong() and 0xFF)
            // 0 = box extends to EOF, 1 = 64-bit size follows, otherwise header-inclusive size.
            val sizePlausible = size32 == 0L || size32 == 1L || size32 >= 8L
            val type = String(bytes, 4, 4, java.nio.charset.StandardCharsets.US_ASCII)
            sizePlausible && type in MP4_LEADING_BOX_TYPES
        }
    }.getOrDefault(false)
}
/** EBML / Matroska magic at file start (`1A 45 DF A3`) — used for extensionless MKV detection. */
internal fun FrameRateUtils.hasEbmlHeader(file: java.io.File): Boolean {
    if (!file.exists() || file.length() < 4) return false
    return runCatching {
        java.io.RandomAccessFile(file, "r").use { raf ->
            val bytes = ByteArray(4)
            raf.readFully(bytes)
            bytes[0] == 0x1A.toByte() &&
                bytes[1] == 0x45.toByte() &&
                bytes[2] == 0xDF.toByte() &&
                bytes[3] == 0xA3.toByte()
        }
    }.getOrDefault(false)
}
internal fun FrameRateUtils.hasMoovAtom(file: java.io.File): Boolean {
    if (!file.exists() || file.length() < 8) return false
    val fileLength = file.length()
    return runCatching {
        java.io.RandomAccessFile(file, "r").use { raf ->
            // Check head (first 4 MB)
            val headLen = fileLength.coerceAtMost(4_194_304L).toInt()
            val headBytes = ByteArray(headLen)
            raf.seek(0L)
            raf.readFully(headBytes)
            for (i in 0 until headBytes.size - 3) {
                if (headBytes[i] == 0x6d.toByte() &&
                    headBytes[i + 1] == 0x6f.toByte() &&
                    headBytes[i + 2] == 0x6f.toByte() &&
                    headBytes[i + 3] == 0x76.toByte()
                ) {
                    return@use true
                }
            }

            // Check tail (last 32 MB) if file is larger than 4 MB
            if (fileLength > 4_194_304L) {
                val tailSize = (fileLength - 4_194_304L).coerceAtMost(33_554_432L).toInt()
                val tailBytes = ByteArray(tailSize)
                raf.seek(fileLength - tailSize)
                raf.readFully(tailBytes)
                for (i in 0 until tailBytes.size - 3) {
                    if (tailBytes[i] == 0x6d.toByte() &&
                        tailBytes[i + 1] == 0x6f.toByte() &&
                        tailBytes[i + 2] == 0x6f.toByte() &&
                        tailBytes[i + 3] == 0x76.toByte()
                    ) {
                        return@use true
                    }
                }
            }
            false
        }
    }.getOrDefault(false)
}
/**
 * Resolves the byte offset where the box after 'mdat' begins (typically 'moov').
 * Continues past non-mdat boxes whose payload is not in the local head by header-only skip,
 * peeking remote headers when needed.
 */
internal fun FrameRateUtils.resolveMp4TailStartAfterMdat(
    targetUrl: String,
    headers: Map<String, String>,
    tempFile: java.io.File,
    contentLength: Long,
    isCancelled: () -> Boolean = NEVER_CANCELLED
): Long? {
    var startPos = 0L
    var lastPeekAt = -1L
    repeat(12) {
        if (isCancelled()) return null
        when (val walk = walkMp4BoxesForMdatEnd(tempFile, contentLength, startPos)) {
            is Mp4MdatWalkResult.Found -> {
                Log.d(TAG, "MP4 mdat end resolved at ${walk.mdatEnd}")
                return walk.mdatEnd
            }
            is Mp4MdatWalkResult.Failed -> {
                Log.w(TAG, "MP4 box walk failed to resolve mdat end")
                return null
            }
            is Mp4MdatWalkResult.NeedHeaderAt -> {
                val peekAt = walk.offset
                if (peekAt < 0L || peekAt >= contentLength) return null
                // Same offset after a successful peek means the server returned fewer bytes
                // than the box header needs; re-requesting would repeat identically.
                if (peekAt == lastPeekAt) {
                    Log.w(TAG, "MP4 header peek at $peekAt made no progress; aborting")
                    return null
                }
                lastPeekAt = peekAt
                val peekLen = 64L
                val peekEnd = minOf(peekAt + peekLen - 1L, contentLength - 1L)
                Log.d(TAG, "MP4 box walk needs header peek at $peekAt")
                val peekResult = fetchHttpRangeToFile(
                    url = targetUrl,
                    headers = headers,
                    rangeHeader = "bytes=$peekAt-$peekEnd",
                    maxBytes = peekLen,
                    targetFile = tempFile,
                    fileOffset = peekAt,
                    isCancelled = isCancelled
                )
                if (!peekResult.success || !peekResult.rangeSatisfied) {
                    Log.w(TAG, "MP4 header peek failed at $peekAt")
                    return null
                }
                startPos = peekAt
            }
        }
    }
    Log.w(TAG, "MP4 box walk exceeded peek budget without resolving mdat end")
    return null
}
/**
 * Parses top-level MP4 boxes to find the end offset of 'mdat'.
 * Non-mdat boxes may be skipped using only their header size even when the payload is not
 * present locally (e.g. multi-MB 'free' padding larger than the 4 MB head window).
 */
internal fun FrameRateUtils.walkMp4BoxesForMdatEnd(
    file: java.io.File,
    contentLength: Long,
    startPos: Long = 0L
): Mp4MdatWalkResult {
    if (!file.exists() || contentLength <= 0L) return Mp4MdatWalkResult.Failed
    return runCatching {
        java.io.RandomAccessFile(file, "r").use { raf ->
            val fileLen = raf.length()
            var pos = startPos.coerceAtLeast(0L)
            repeat(64) {
                if (pos >= contentLength) return@use Mp4MdatWalkResult.Failed
                if (pos + 8L > fileLen) return@use Mp4MdatWalkResult.NeedHeaderAt(pos)

                raf.seek(pos)
                val size32 = raf.readInt().toLong() and 0xFFFFFFFFL
                val typeBytes = ByteArray(4)
                raf.readFully(typeBytes)
                val type = String(typeBytes, java.nio.charset.StandardCharsets.US_ASCII)

                val headerSize: Int
                val boxSize: Long
                when {
                    size32 == 1L -> {
                        if (pos + 16L > fileLen) return@use Mp4MdatWalkResult.NeedHeaderAt(pos)
                        val size64 = raf.readLong()
                        headerSize = 16
                        boxSize = size64
                    }
                    size32 == 0L -> {
                        headerSize = 8
                        boxSize = contentLength - pos
                    }
                    else -> {
                        headerSize = 8
                        boxSize = size32
                    }
                }

                if (boxSize < headerSize.toLong()) return@use Mp4MdatWalkResult.Failed

                if (type == "mdat") {
                    val mdatEnd = pos + boxSize
                    return@use if (mdatEnd in (pos + headerSize.toLong())..contentLength) {
                        Mp4MdatWalkResult.Found(mdatEnd)
                    } else {
                        Mp4MdatWalkResult.Failed
                    }
                }

                // Header-only skip: payload need not be present in the local probe file.
                pos += boxSize
                if (pos < contentLength && pos + 8L > fileLen) {
                    return@use Mp4MdatWalkResult.NeedHeaderAt(pos)
                }
            }
            Mp4MdatWalkResult.Failed
        }
    }.getOrDefault(Mp4MdatWalkResult.Failed)
}
/**
 * Parses top-level MP4 boxes from a local head file to determine the end offset of the 'mdat'
 * box. This allows pinpointing the start of the next box (typically 'moov') for tail range probing.
 * Returns null when the mdat header is not present locally (use [walkMp4BoxesForMdatEnd] + peek).
 */
internal fun FrameRateUtils.findNextBoxOffsetAfterMdat(file: java.io.File, contentLength: Long): Long? {
    return when (val walk = walkMp4BoxesForMdatEnd(file, contentLength)) {
        is Mp4MdatWalkResult.Found -> walk.mdatEnd
        else -> null
    }
}
internal fun FrameRateUtils.fetchHttpRangeToFile(
    url: String,
    headers: Map<String, String>,
    rangeHeader: String,
    maxBytes: Long,
    targetFile: java.io.File,
    fileOffset: Long = 0L,
    isCancelled: () -> Boolean = NEVER_CANCELLED
): HttpRangeFetchResult {
    if (isCancelled()) return HttpRangeFetchResult(success = false)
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

    val call = probeHttpClient.newCall(requestBuilder.build())
    return try {
        call.execute().use { response ->
            if (response.code != 206 && response.code != 200) {
                Log.w(TAG, "fetchHttpRangeToFile server did not return 200/206 Content (code=${response.code})")
                return HttpRangeFetchResult(success = false)
            }
            val totalLength = parseContentRangeTotalLength(response.header("Content-Range"))
                ?: response.header("Content-Length")?.toLongOrNull()

            val body = response.body ?: return HttpRangeFetchResult(success = false)
            body.byteStream().use { input ->
                java.io.RandomAccessFile(targetFile, "rw").use { raf ->
                    if (fileOffset > 0L) {
                        raf.seek(fileOffset)
                    }
                    val buffer = ByteArray(8192)
                    var totalRead = 0L
                    while (totalRead < maxBytes) {
                        if (isCancelled()) {
                            call.cancel()
                            return HttpRangeFetchResult(success = false)
                        }
                        val toRead = minOf(buffer.size.toLong(), maxBytes - totalRead).toInt()
                        val bytesRead = input.read(buffer, 0, toRead)
                        if (bytesRead <= 0) break
                        raf.write(buffer, 0, bytesRead)
                        totalRead += bytesRead
                    }
                    HttpRangeFetchResult(
                        success = totalRead > 0,
                        totalContentLength = totalLength,
                        rangeSatisfied = response.code == 206
                    )
                }
            }
        }
    } catch (e: Exception) {
        call.cancel()
        Log.w(TAG, "fetchHttpRangeToFile failed for url=$url range=$rangeHeader: ${e.message}")
        HttpRangeFetchResult(success = false)
    }
}
internal fun FrameRateUtils.fetchContentLength(
    url: String,
    headers: Map<String, String>,
    isCancelled: () -> Boolean = NEVER_CANCELLED
): Long {
    if (isCancelled()) return -1L
    val requestBuilder = okhttp3.Request.Builder()
        .url(url)
        .head()

    if (headers.none { it.key.equals("User-Agent", ignoreCase = true) }) {
        requestBuilder.header("User-Agent", com.nuvio.tv.ui.screens.player.PlayerMediaSourceFactory.DEFAULT_USER_AGENT)
    }

    headers.forEach { (k, v) ->
        if (v.isNotBlank() && !k.equals("Range", ignoreCase = true)) {
            requestBuilder.header(k, v)
        }
    }

    val call = probeHttpClient.newCall(requestBuilder.build())
    return try {
        call.execute().use { response ->
            if (!response.isSuccessful) return -1L
            response.header("Content-Length")?.toLongOrNull() ?: -1L
        }
    } catch (_: Exception) {
        call.cancel()
        -1L
    }
}
