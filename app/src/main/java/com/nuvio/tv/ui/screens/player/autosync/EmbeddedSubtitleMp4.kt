package com.nuvio.tv.ui.screens.player.autosync

import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.container.Mp4Box
import androidx.media3.extractor.GaplessInfoHolder
import androidx.media3.extractor.mp4.BoxParser
import androidx.media3.extractor.mp4.TrackSampleTable
import com.nuvio.tv.ui.screens.player.SubtitleSyncCue
import kotlin.math.max
import com.nuvio.tv.ui.screens.player.autosync.EmbeddedSubtitleTimelineLoader.Mp4BoxHeader
import com.nuvio.tv.ui.screens.player.autosync.EmbeddedSubtitleTimelineLoader.Mp4BoxLocation
import com.nuvio.tv.ui.screens.player.autosync.EmbeddedSubtitleTimelineLoader.Mp4ChildRange
import com.nuvio.tv.ui.screens.player.autosync.EmbeddedSubtitleTimelineLoader.RangeResponse
import com.nuvio.tv.ui.screens.player.autosync.EmbeddedSubtitleTimelineLoader.RangeStats

/**
 * MP4/MOV equivalent of the Matroska Cues path. The complete subtitle timing lives in moov,
 * so this never scans mdat or decodes media samples.
 */
internal suspend fun EmbeddedSubtitleTimelineLoader.loadMp4SampleTableIndex(
    sourceUrl: String,
    sourceHeaders: Map<String, String>,
    initial: RangeResponse,
    stats: RangeStats,
    startedAtNs: Long,
): IndexedEmbeddedTimeline? {
    val moovLocation = findMp4Moov(
        sourceUrl = sourceUrl,
        sourceHeaders = sourceHeaders,
        initial = initial,
        stats = stats,
    ) ?: return null

    if (moovLocation.size <= 0L || moovLocation.size > MAX_MP4_MOOV_BYTES.toLong()) {
        return null
    }
    if (moovLocation.size > Int.MAX_VALUE.toLong()) {
        return null
    }
    if (moovLocation.position > Long.MAX_VALUE - moovLocation.size) {
        return null
    }

    val moovEnd = moovLocation.position + moovLocation.size
    val moovSizeInt = moovLocation.size.toInt()
    val moovBytes =
        when {
            moovLocation.prefetchedBytes != null &&
                moovLocation.prefetchedBytes.size >= moovSizeInt -> {
                if (moovLocation.prefetchedBytes.size == moovSizeInt) {
                    moovLocation.prefetchedBytes
                } else {
                    moovLocation.prefetchedBytes.copyOf(moovSizeInt)
                }
            }
            moovEnd <= initial.bytes.size.toLong() -> {
                initial.bytes.copyOfRange(moovLocation.position.toInt(), moovEnd.toInt())
            }
            moovLocation.prefetchedBytes != null &&
                moovLocation.prefetchedBytes.isNotEmpty() -> {
                val already = moovLocation.prefetchedBytes
                val remainder = fetchRange(
                    sourceUrl = sourceUrl,
                    sourceHeaders = sourceHeaders,
                    start = moovLocation.position + already.size.toLong(),
                    length = moovSizeInt - already.size,
                    requirePartialContent = true,
                    stats = stats,
                    requireExactLength = true,
                )?.bytes ?: return null
                ByteArray(moovSizeInt).also { merged ->
                    already.copyInto(merged, 0, 0, already.size)
                    remainder.copyInto(merged, already.size, 0, remainder.size)
                }
            }
            else -> {
                fetchRange(
                    sourceUrl = sourceUrl,
                    sourceHeaders = sourceHeaders,
                    start = moovLocation.position,
                    length = moovSizeInt,
                    requirePartialContent = moovLocation.position > 0L,
                    stats = stats,
                    requireExactLength = true,
                )?.bytes ?: return null
            }
        }

    val moov = parseMp4MoovTextTracks(moovBytes) ?: return null
    if (moov.containerChildren.isEmpty()) {
        return IndexedEmbeddedTimeline(
            tracks = emptyList(),
            source = "mp4-no-text-tracks",
            bytesDownloaded = stats.bytesDownloaded,
            rangeRequests = stats.requests,
            loadMs = (System.nanoTime() - startedAtNs) / 1_000_000L,
            skipLiveFallbackWait = true,
            noSubtitleTracks = true,
        )
    }

    val sampleTables = try {
        BoxParser.parseTraks(
            moov,
            GaplessInfoHolder(),
            C.TIME_UNSET,
            null,
            false,
            isQuickTimeContainer(initial.bytes, sourceUrl),
        ) { track ->
            track?.takeIf {
                it.type == C.TRACK_TYPE_TEXT &&
                    isSupportedIndexedMp4SubtitleMime(it.format.sampleMimeType)
            }
        }
    } catch (error: Exception) {
        return null
    }

    val referenceTracks = sampleTables.mapNotNull(::buildMp4ReferenceTrack)
    if (referenceTracks.isEmpty()) {
        return null
    }

    return IndexedEmbeddedTimeline(
        tracks = referenceTracks,
        source = "mp4-sample-table",
        bytesDownloaded = stats.bytesDownloaded,
        rangeRequests = stats.requests,
        loadMs = (System.nanoTime() - startedAtNs) / 1_000_000L,
    )
}
/** Jump over top-level boxes by declared size; a huge mdat costs only its header. */
internal suspend fun EmbeddedSubtitleTimelineLoader.findMp4Moov(
    sourceUrl: String,
    sourceHeaders: Map<String, String>,
    initial: RangeResponse,
    stats: RangeStats,
): Mp4BoxLocation? {
    var position = 0L
    var boxCount = 0
    var firstBox = true
    var cachedTailStart = -1L
    var cachedTailBytes: ByteArray? = null

    while (boxCount++ < MAX_MP4_TOP_LEVEL_BOXES) {
        val totalLength = initial.totalLength
        if (totalLength != null && position >= totalLength) return null

        val inInitial =
            position >= 0L &&
                position <= Int.MAX_VALUE.toLong() &&
                position + MP4_BOX_HEADER_BYTES <= initial.bytes.size.toLong()

        val cachedTail = cachedTailBytes
        val cachedTailOffset = if (cachedTail != null && position >= cachedTailStart) {
            (position - cachedTailStart).takeIf { it <= Int.MAX_VALUE.toLong() }?.toInt()
        } else {
            null
        }
        val inCachedTail = cachedTail != null && cachedTailOffset != null && (
            cachedTailOffset + MP4_BOX_HEADER_BYTES <= cachedTail.size ||
                (totalLength != null && cachedTailStart + cachedTail.size >= totalLength && cachedTailOffset + 8 <= cachedTail.size)
            )

        val headerBytes: ByteArray
        val headerOffset: Int
        if (inInitial) {
            headerBytes = initial.bytes
            headerOffset = position.toInt()
        } else if (inCachedTail) {
            headerBytes = cachedTail
            headerOffset = cachedTailOffset
        } else {
            // When jumping near EOF (typical trailing moov after mdat), fetch the tail once
            // and reuse it across any preceding trailer boxes (e.g. free/skip) before moov.
            val remainingToEof = totalLength?.minus(position)?.takeIf { it > 0L }
            val requestLength = if (
                remainingToEof != null &&
                remainingToEof <= MAX_MP4_DIRECT_MOOV_BYTES.toLong() &&
                remainingToEof <= stats.remainingByteBudget()
            ) {
                remainingToEof.toInt()
            } else {
                MP4_BOX_HEADER_BYTES
            }
            headerBytes = fetchRange(
                sourceUrl = sourceUrl,
                sourceHeaders = sourceHeaders,
                start = position,
                length = requestLength,
                requirePartialContent = position > 0L,
                stats = stats,
            )?.bytes ?: return null
            headerOffset = 0
            if (headerBytes.size > MP4_BOX_HEADER_BYTES) {
                cachedTailStart = position
                cachedTailBytes = headerBytes
            }
        }

        val header = readMp4BoxHeader(
            bytes = headerBytes,
            offset = headerOffset,
            limit = headerBytes.size,
            extendsToEndSize = totalLength?.minus(position)?.takeIf { it > 0L }
                ?: Long.MAX_VALUE,
        ) ?: return null

        if (firstBox) {
            if (!isPlausibleMp4TopLevelType(header.type)) return null
            firstBox = false
        }

        if (header.type == Mp4Box.TYPE_moov) {
            val tail = cachedTailBytes
            val prefetched = if (tail != null && position >= cachedTailStart && position - cachedTailStart < tail.size.toLong()) {
                val off = (position - cachedTailStart).toInt()
                val end = minOf(tail.size.toLong(), off.toLong() + header.size.coerceAtMost(tail.size.toLong())).toInt()
                when {
                    off == 0 && end == tail.size -> tail
                    off in 0 until end -> tail.copyOfRange(off, end)
                    else -> null
                }
            } else {
                null
            }
            return Mp4BoxLocation(
                position = position,
                size = header.size,
                prefetchedBytes = prefetched,
            )
        }
        if (header.size <= 0L || position > Long.MAX_VALUE - header.size) return null
        position += header.size
    }
    return null
}
/**
 * Build only Media3's required moov tree and retain only text trak boxes. This avoids copying
 * large video/audio sample tables a second time on memory-constrained TV hardware.
 */
internal fun EmbeddedSubtitleTimelineLoader.parseMp4MoovTextTracks(bytes: ByteArray): Mp4Box.ContainerBox? {
    val root = readMp4BoxHeader(
        bytes = bytes,
        offset = 0,
        limit = bytes.size,
        extendsToEndSize = bytes.size.toLong(),
    ) ?: return null
    if (root.type != Mp4Box.TYPE_moov || root.size != bytes.size.toLong()) {
        return null
    }

    val rootEnd = root.size.toInt()
    if (hasDirectMp4Child(bytes, root.headerSize, rootEnd, Mp4Box.TYPE_mvex)) {
        // Fragmented MP4 needs moof/trun parsing; leave it to the existing live fallback.
        return null
    }

    val moov = Mp4Box.ContainerBox(Mp4Box.TYPE_moov, rootEnd.toLong())
    var position = root.headerSize
    while (position < rootEnd) {
        val child = readMp4BoxHeader(
            bytes = bytes,
            offset = position,
            limit = rootEnd,
            extendsToEndSize = (rootEnd - position).toLong(),
        ) ?: return null
        val childEnd = mp4BoxEnd(position, child, rootEnd) ?: return null

        when (child.type) {
            Mp4Box.TYPE_mvhd -> addMp4Leaf(moov, bytes, position, childEnd, child.type)
            Mp4Box.TYPE_trak -> {
                if (isMp4TextTrack(bytes, child.dataStart(position), childEnd)) {
                    val parsed = parseMp4Container(bytes, position, childEnd, child)
                        ?: return null
                    moov.add(parsed)
                }
            }
        }
        position = childEnd
    }
    return moov
}
internal fun EmbeddedSubtitleTimelineLoader.parseMp4Container(
    bytes: ByteArray,
    boxStart: Int,
    boxEnd: Int,
    header: Mp4BoxHeader,
): Mp4Box.ContainerBox? {
    val container = Mp4Box.ContainerBox(header.type, boxEnd.toLong())
    var position = header.dataStart(boxStart)

    while (position < boxEnd) {
        val child = readMp4BoxHeader(
            bytes = bytes,
            offset = position,
            limit = boxEnd,
            extendsToEndSize = (boxEnd - position).toLong(),
        ) ?: return null
        val childEnd = mp4BoxEnd(position, child, boxEnd) ?: return null

        if (isNeededMp4ContainerType(child.type)) {
            val parsed = parseMp4Container(bytes, position, childEnd, child) ?: return null
            container.add(parsed)
        } else if (isNeededMp4LeafType(child.type)) {
            addMp4Leaf(container, bytes, position, childEnd, child.type)
        }
        position = childEnd
    }
    return container
}
internal fun EmbeddedSubtitleTimelineLoader.addMp4Leaf(
    parent: Mp4Box.ContainerBox,
    bytes: ByteArray,
    start: Int,
    end: Int,
    type: Int,
) {
    parent.add(Mp4Box.LeafBox(type, ParsableByteArray(bytes.copyOfRange(start, end))))
}
internal fun EmbeddedSubtitleTimelineLoader.isMp4TextTrack(bytes: ByteArray, trakDataStart: Int, trakEnd: Int): Boolean {
    val mdia = findDirectMp4Child(bytes, trakDataStart, trakEnd, Mp4Box.TYPE_mdia)
        ?: return false
    val hdlr = findDirectMp4Child(bytes, mdia.dataStart, mdia.end, Mp4Box.TYPE_hdlr)
        ?: return false

    // hdlr = header + version/flags + pre_defined + handler_type.
    val handlerOffset = hdlr.start + hdlr.headerSize + 8
    if (handlerOffset + 4 > hdlr.end) return false
    val handlerType = readMp4Int(bytes, handlerOffset)
    return handlerType == 0x74657874 || // text
        handlerType == 0x7362746c || // sbtl
        handlerType == 0x73756274 || // subt
        handlerType == 0x636c6370 || // clcp
        handlerType == 0x73756270 // subp
}
internal fun EmbeddedSubtitleTimelineLoader.buildMp4ReferenceTrack(table: TrackSampleTable): ReferenceTrack? {
    val format = table.track.format
    val mimeType = format.sampleMimeType ?: return null
    if (!isSupportedIndexedMp4SubtitleMime(mimeType)) return null

    val cues = ArrayList<SubtitleSyncCue>(table.sampleCount)
    for (index in 0 until table.sampleCount) {
        if (isEmptyMp4SubtitleSample(mimeType, table.sizes[index])) continue

        val startUs = table.timestampsUs[index]
        if (startUs < 0L) continue
        val nextUs = if (index + 1 < table.sampleCount) {
            table.timestampsUs[index + 1]
        } else {
            table.durationUs
        }
        val endUs = if (nextUs == C.TIME_UNSET || nextUs <= startUs) {
            startUs + DEFAULT_CUE_DURATION_MS * 1_000L
        } else {
            nextUs
        }

        val startMs = startUs / 1_000L
        cues += SubtitleSyncCue(
            startTimeMs = startMs,
            endTimeMs = max(startMs + 1L, endUs / 1_000L),
            text = "",
        )
    }

    val normalized = cues.sortedBy { it.startTimeMs }.distinctBy { it.startTimeMs }
    if (normalized.size < MIN_INDEXED_CUES) return null
    if (normalized.last().startTimeMs - normalized.first().startTimeMs < MIN_INDEXED_SPAN_MS) {
        return null
    }

    val language = format.language?.takeIf { it.isNotBlank() }
    return ReferenceTrack(
        key = "mp4-samples:" + table.track.id,
        language = language,
        cues = normalized,
        label = format.label?.takeIf { it.isNotBlank() }
            ?: ((language ?: "Subtitle") + " [Full]"),
        selectionFlags = format.selectionFlags,
        roleFlags = format.roleFlags,
        generation = -1L,
    )
}
internal fun EmbeddedSubtitleTimelineLoader.isSupportedIndexedMp4SubtitleMime(mimeType: String?): Boolean =
    mimeType == MimeTypes.APPLICATION_TX3G || mimeType == MimeTypes.APPLICATION_MP4VTT
/** Keep gap samples as timing boundaries, but don't emit them as dialogue cues. */
internal fun EmbeddedSubtitleTimelineLoader.isEmptyMp4SubtitleSample(mimeType: String, sampleSize: Int): Boolean =
    when (mimeType) {
        MimeTypes.APPLICATION_TX3G -> sampleSize <= 2
        MimeTypes.APPLICATION_MP4VTT -> sampleSize <= 8
        else -> true
    }
internal fun EmbeddedSubtitleTimelineLoader.isQuickTimeContainer(initialBytes: ByteArray, sourceUrl: String): Boolean {
    var position = 0
    while (position + 8 <= initialBytes.size && position < 4 * 1024) {
        val header = readMp4BoxHeader(
            bytes = initialBytes,
            offset = position,
            limit = initialBytes.size,
            extendsToEndSize = (initialBytes.size - position).toLong(),
        ) ?: break
        val end = mp4BoxEnd(position, header, initialBytes.size) ?: break
        if (header.type == 0x66747970) { // ftyp
            var brandOffset = header.dataStart(position)
            while (brandOffset + 4 <= end) {
                if (readMp4Int(initialBytes, brandOffset) == 0x71742020) return true // "qt  "
                brandOffset += 4
            }
            return false
        }
        position = end
    }

    val path = sourceUrl.substringBefore('?').substringBefore('#').lowercase()
    return path.endsWith(".mov") || path.contains(".mov/")
}
internal fun EmbeddedSubtitleTimelineLoader.hasDirectMp4Child(bytes: ByteArray, start: Int, end: Int, type: Int): Boolean =
    findDirectMp4Child(bytes, start, end, type) != null
internal fun EmbeddedSubtitleTimelineLoader.findDirectMp4Child(
    bytes: ByteArray,
    start: Int,
    end: Int,
    type: Int,
): Mp4ChildRange? {
    var position = start
    while (position < end) {
        val header = readMp4BoxHeader(
            bytes = bytes,
            offset = position,
            limit = end,
            extendsToEndSize = (end - position).toLong(),
        ) ?: return null
        val childEnd = mp4BoxEnd(position, header, end) ?: return null
        if (header.type == type) {
            return Mp4ChildRange(
                start = position,
                dataStart = header.dataStart(position),
                end = childEnd,
                headerSize = header.headerSize,
            )
        }
        position = childEnd
    }
    return null
}
internal fun EmbeddedSubtitleTimelineLoader.isNeededMp4ContainerType(type: Int): Boolean =
    type == Mp4Box.TYPE_mdia ||
        type == Mp4Box.TYPE_minf ||
        type == Mp4Box.TYPE_stbl ||
        type == Mp4Box.TYPE_edts
internal fun EmbeddedSubtitleTimelineLoader.isNeededMp4LeafType(type: Int): Boolean =
    type == Mp4Box.TYPE_tkhd ||
        type == Mp4Box.TYPE_mdhd ||
        type == Mp4Box.TYPE_hdlr ||
        type == Mp4Box.TYPE_stsd ||
        type == Mp4Box.TYPE_stts ||
        type == Mp4Box.TYPE_ctts ||
        type == Mp4Box.TYPE_stsc ||
        type == Mp4Box.TYPE_stsz ||
        type == Mp4Box.TYPE_stz2 ||
        type == Mp4Box.TYPE_stco ||
        type == Mp4Box.TYPE_co64 ||
        type == Mp4Box.TYPE_stss ||
        type == Mp4Box.TYPE_elst
internal fun EmbeddedSubtitleTimelineLoader.isPlausibleMp4TopLevelType(type: Int): Boolean =
    type == 0x66747970 || // ftyp
        type == Mp4Box.TYPE_moov ||
        type == 0x6d646174 || // mdat
        type == 0x66726565 || // free
        type == 0x736b6970 || // skip
        type == 0x77696465 || // wide
        type == 0x706e6f74 || // pnot (older QuickTime)
        type == 0x75756964 || // uuid
        type == 0x7064696e || // pdin
        type == 0x6d6f6f66 || // moof
        type == 0x73696478 || // sidx
        type == 0x73747970 // styp
internal fun EmbeddedSubtitleTimelineLoader.readMp4BoxHeader(
    bytes: ByteArray,
    offset: Int,
    limit: Int,
    extendsToEndSize: Long,
): Mp4BoxHeader? {
    if (offset < 0 || limit > bytes.size || offset + 8 > limit) return null

    val size32 = readMp4UnsignedInt(bytes, offset)
    val type = readMp4Int(bytes, offset + 4)
    var headerSize = 8
    val size = when (size32) {
        0L -> extendsToEndSize
        1L -> {
            if (offset + 16 > limit) return null
            headerSize = 16
            readMp4UnsignedLong(bytes, offset + 8) ?: return null
        }
        else -> size32
    }
    if (size < headerSize.toLong()) return null
    return Mp4BoxHeader(type = type, size = size, headerSize = headerSize)
}
internal fun EmbeddedSubtitleTimelineLoader.mp4BoxEnd(start: Int, header: Mp4BoxHeader, limit: Int): Int? {
    if (header.size > Int.MAX_VALUE.toLong()) return null
    val end = start.toLong() + header.size
    if (end <= start.toLong() || end > limit.toLong()) return null
    return end.toInt()
}
internal fun EmbeddedSubtitleTimelineLoader.readMp4UnsignedInt(bytes: ByteArray, offset: Int): Long =
    ((bytes[offset].toLong() and 0xFFL) shl 24) or
        ((bytes[offset + 1].toLong() and 0xFFL) shl 16) or
        ((bytes[offset + 2].toLong() and 0xFFL) shl 8) or
        (bytes[offset + 3].toLong() and 0xFFL)
internal fun EmbeddedSubtitleTimelineLoader.readMp4Int(bytes: ByteArray, offset: Int): Int =
    ((bytes[offset].toInt() and 0xFF) shl 24) or
        ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
        ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
        (bytes[offset + 3].toInt() and 0xFF)
internal fun EmbeddedSubtitleTimelineLoader.readMp4UnsignedLong(bytes: ByteArray, offset: Int): Long? {
    if ((bytes[offset].toInt() and 0x80) != 0) return null
    var value = 0L
    for (index in 0 until 8) {
        value = (value shl 8) or (bytes[offset + index].toLong() and 0xFFL)
    }
    return value
}
