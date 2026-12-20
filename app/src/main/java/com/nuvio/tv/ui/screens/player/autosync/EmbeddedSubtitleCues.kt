package com.nuvio.tv.ui.screens.player.autosync

import java.util.LinkedHashMap
import kotlin.math.max
import com.nuvio.tv.ui.screens.player.autosync.EmbeddedSubtitleTimelineLoader.EbmlElement
import com.nuvio.tv.ui.screens.player.autosync.EmbeddedSubtitleTimelineLoader.IndexedSubtitleTimeline
import com.nuvio.tv.ui.screens.player.autosync.EmbeddedSubtitleTimelineLoader.MatroskaSubtitleTrack
import com.nuvio.tv.ui.screens.player.autosync.EmbeddedSubtitleTimelineLoader.PrimitiveTrackCueBuffer
import com.nuvio.tv.ui.screens.player.autosync.EmbeddedSubtitleTimelineLoader.RangeStats

internal suspend fun EmbeddedSubtitleTimelineLoader.findAndParseCuesNearFileEnd(
    sourceUrl: String,
    sourceHeaders: Map<String, String>,
    totalLength: Long?,
    subtitleTracks: List<MatroskaSubtitleTrack>,
    timestampScaleNs: Long,
    stats: RangeStats,
): Map<Int, IndexedSubtitleTimeline>? {
    val fileLength = totalLength?.takeIf { it > INITIAL_PROBE_BYTES.toLong() } ?: return null
    val start = max(INITIAL_PROBE_BYTES.toLong(), fileLength - TAIL_PROBE_BYTES)
    val tailLength = (fileLength - start).coerceAtMost(TAIL_PROBE_BYTES.toLong()).toInt()
    val tail = fetchRange(
        sourceUrl = sourceUrl,
        sourceHeaders = sourceHeaders,
        start = start,
        length = tailLength,
        requirePartialContent = true,
        stats = stats,
    ) ?: return null
    val candidates = findElementIdOffsets(tail.bytes, ID_CUES).asReversed()
    for (relativeOffset in candidates) {
        val absolute = start + relativeOffset
        val cuesBytes = extractElementFromInitialProbe(
            initialBytes = tail.bytes,
            absolutePosition = relativeOffset.toLong(),
            expectedId = ID_CUES,
            maxElementBytes = MAX_CUES_BYTES,
        ) ?: fetchElementAt(
            sourceUrl = sourceUrl,
            sourceHeaders = sourceHeaders,
            absolutePosition = absolute,
            expectedId = ID_CUES,
            maxElementBytes = MAX_CUES_BYTES,
            stats = stats,
            totalLength = fileLength,
        ) ?: continue
        val parsed = parseSubtitleCueTimelines(
            cuesElement = cuesBytes,
            subtitleTracks = subtitleTracks,
            timestampScaleNs = timestampScaleNs,
        )
        if (parsed.values.any { timeline -> timeline.cues.size >= MIN_INDEXED_CUES }) return parsed
    }
    return null
}
internal fun EmbeddedSubtitleTimelineLoader.findSegment(bytes: ByteArray): EbmlElement? {
    var position = 0
    var elementCount = 0
    while (position < bytes.size && elementCount++ < 32) {
        val element = readElement(bytes, position, bytes.size) ?: return null
        if (element.id == ID_SEGMENT) return element
        if (element.id == ID_EBML) {
            val end = element.endWithin(bytes.size) ?: return null
            position = end
            continue
        }
        val end = element.endWithin(bytes.size) ?: return null
        position = end
    }
    return null
}
internal fun EmbeddedSubtitleTimelineLoader.findInitialTopLevelPositions(
    bytes: ByteArray,
    segment: EbmlElement,
): Map<Long, Long> {
    val result = mutableMapOf<Long, Long>()
    var position = segment.dataStart
    var elementCount = 0
    while (position < bytes.size && elementCount++ < 128) {
        val element = readElement(bytes, position, bytes.size) ?: break
        when (element.id) {
            ID_SEEK_HEAD, ID_INFO, ID_TRACKS, ID_CUES ->
                result.putIfAbsent(element.id, position.toLong())
            ID_CLUSTER -> break
        }
        val end = element.endWithin(bytes.size) ?: break
        position = end
    }
    return result
}
internal fun EmbeddedSubtitleTimelineLoader.parseSeekHead(seekHeadElement: ByteArray): Map<Long, Long> {
    val root = readElement(seekHeadElement, 0, seekHeadElement.size) ?: return emptyMap()
    if (root.id != ID_SEEK_HEAD) return emptyMap()
    val rootEnd = root.endWithin(seekHeadElement.size) ?: return emptyMap()
    val result = mutableMapOf<Long, Long>()

    forEachChild(seekHeadElement, root.dataStart, rootEnd) { seek ->
        if (seek.id != ID_SEEK) return@forEachChild
        val seekEnd = seek.endWithin(rootEnd) ?: return@forEachChild
        var targetId: Long? = null
        var position: Long? = null
        forEachChild(seekHeadElement, seek.dataStart, seekEnd) { child ->
            when (child.id) {
                ID_SEEK_ID -> targetId = readBinaryId(seekHeadElement, child)
                ID_SEEK_POSITION -> position = readUnsigned(seekHeadElement, child)
            }
        }
        val id = targetId
        val relativePosition = position
        if (id != null && relativePosition != null) {
            result.putIfAbsent(id, relativePosition)
        }
    }
    return result
}
internal fun EmbeddedSubtitleTimelineLoader.parseTimestampScaleNs(infoElement: ByteArray): Long {
    val root = readElement(infoElement, 0, infoElement.size) ?: return DEFAULT_TIMESTAMP_SCALE_NS
    if (root.id != ID_INFO) return DEFAULT_TIMESTAMP_SCALE_NS
    val rootEnd = root.endWithin(infoElement.size) ?: return DEFAULT_TIMESTAMP_SCALE_NS
    var scale = DEFAULT_TIMESTAMP_SCALE_NS
    forEachChild(infoElement, root.dataStart, rootEnd) { child ->
        if (child.id == ID_TIMESTAMP_SCALE) {
            readUnsigned(infoElement, child)?.takeIf { it > 0L }?.let { scale = it }
        }
    }
    return scale
}
internal fun EmbeddedSubtitleTimelineLoader.parseSubtitleTracks(tracksElement: ByteArray): List<MatroskaSubtitleTrack> {
    val root = readElement(tracksElement, 0, tracksElement.size) ?: return emptyList()
    if (root.id != ID_TRACKS) return emptyList()
    val rootEnd = root.endWithin(tracksElement.size) ?: return emptyList()
    val result = mutableListOf<MatroskaSubtitleTrack>()

    forEachChild(tracksElement, root.dataStart, rootEnd) { entry ->
        if (entry.id != ID_TRACK_ENTRY) return@forEachChild
        val entryEnd = entry.endWithin(rootEnd) ?: return@forEachChild

        var number: Int? = null
        var type: Long? = null
        var name: String? = null
        var language: String? = null
        var languageIetf: String? = null
        var codecId: String? = null
        var isDefault = true
        var forced = false
        var hearingImpaired = false
        var visualImpaired = false
        var textDescriptions = false
        var commentary = false

        forEachChild(tracksElement, entry.dataStart, entryEnd) { child ->
            when (child.id) {
                ID_TRACK_NUMBER -> number = readUnsigned(tracksElement, child)?.toInt()
                ID_TRACK_TYPE -> type = readUnsigned(tracksElement, child)
                ID_NAME -> name = readUtf8(tracksElement, child)
                ID_LANGUAGE -> language = readUtf8(tracksElement, child)
                ID_LANGUAGE_IETF -> languageIetf = readUtf8(tracksElement, child)
                ID_CODEC_ID -> codecId = readUtf8(tracksElement, child)
                ID_FLAG_DEFAULT -> isDefault = readUnsigned(tracksElement, child) != 0L
                ID_FLAG_FORCED -> forced = readUnsigned(tracksElement, child) == 1L
                ID_FLAG_HEARING_IMPAIRED -> hearingImpaired = readUnsigned(tracksElement, child) == 1L
                ID_FLAG_VISUAL_IMPAIRED -> visualImpaired = readUnsigned(tracksElement, child) == 1L
                ID_FLAG_TEXT_DESCRIPTIONS -> textDescriptions = readUnsigned(tracksElement, child) == 1L
                ID_FLAG_COMMENTARY -> commentary = readUnsigned(tracksElement, child) == 1L
            }
        }

        val trackNumber = number
        if (trackNumber != null && type == TRACK_TYPE_SUBTITLE) {
            result += MatroskaSubtitleTrack(
                number = trackNumber,
                name = name,
                language = language,
                languageIetf = languageIetf,
                codecId = codecId,
                isDefault = isDefault,
                forced = forced,
                hearingImpaired = hearingImpaired,
                visualImpaired = visualImpaired,
                textDescriptions = textDescriptions,
                commentary = commentary,
            )
        }
    }
    return result
}
internal fun EmbeddedSubtitleTimelineLoader.parseSubtitleCueTimelines(
    cuesElement: ByteArray,
    subtitleTracks: List<MatroskaSubtitleTrack>,
    timestampScaleNs: Long,
): Map<Int, IndexedSubtitleTimeline> {
    val root = readElement(cuesElement, 0, cuesElement.size) ?: return emptyMap()
    if (root.id != ID_CUES) return emptyMap()
    val rootEnd = root.endWithin(cuesElement.size) ?: return emptyMap()

    var maxTrackNum = 0
    for (i in subtitleTracks.indices) {
        val n = subtitleTracks[i].number
        if (n > maxTrackNum) maxTrackNum = n
    }
    val useDirectTable = maxTrackNum in 0..256
    val directBuffers = if (useDirectTable) arrayOfNulls<PrimitiveTrackCueBuffer>(maxTrackNum + 1) else null
    val mapBuffers = LinkedHashMap<Int, PrimitiveTrackCueBuffer>(subtitleTracks.size * 2)
    for (i in subtitleTracks.indices) {
        val n = subtitleTracks[i].number
        val buf = mapBuffers.getOrPut(n) { PrimitiveTrackCueBuffer() }
        if (directBuffers != null && n in directBuffers.indices) {
            directBuffers[n] = buf
        }
    }

    fun bufferForTrack(trackNumber: Int): PrimitiveTrackCueBuffer? =
        if (directBuffers != null) {
            if (trackNumber in directBuffers.indices) directBuffers[trackNumber] else null
        } else {
            mapBuffers[trackNumber]
        }

    // Reusable scratch for CueTrackPositions encountered before CueTime (rare in Matroska).
    var deferredTracks = IntArray(8)
    var deferredDurations = LongArray(8)
    var deferredCount = 0

    // Zero-allocation inline EBML scanner for Cues -> CuePoint -> CueTime / CueTrackPositions.
    forEachEbmlChild(cuesElement, root.dataStart, rootEnd, maxCount = 1_000_000) { cpId, cpDataStart, cpEnd ->
        if (cpId != ID_CUE_POINT) return@forEachEbmlChild
        var cueTimeMs = -1L
        var hasCueTime = false
        deferredCount = 0

        forEachEbmlChild(cuesElement, cpDataStart, cpEnd) { cId, cDataStart, cEnd ->
            if (cId == ID_CUE_TIME) {
                val ticks = readUnsignedInline(cuesElement, cDataStart, cEnd - cDataStart)
                val ms = if (ticks >= 0L) ticksToMs(ticks, timestampScaleNs) else null
                if (ms != null) {
                    cueTimeMs = ms
                    hasCueTime = true
                }
            } else if (cId == ID_CUE_TRACK_POSITIONS) {
                var trackNumber = -1
                var durationTicks = -1L
                forEachEbmlChild(cuesElement, cDataStart, cEnd) { tpId, tpDataStart, tpEnd ->
                    val v = readUnsignedInline(cuesElement, tpDataStart, tpEnd - tpDataStart)
                    if (v >= 0L) {
                        if (tpId == ID_CUE_TRACK) trackNumber = v.toInt()
                        else if (tpId == ID_CUE_DURATION) durationTicks = v
                    }
                }
                val targetBuf = if (trackNumber >= 0) bufferForTrack(trackNumber) else null
                if (targetBuf != null) {
                    val durMs = if (durationTicks > 0L) {
                        ticksToMs(durationTicks, timestampScaleNs)?.takeIf { it > 0L } ?: 0L
                    } else {
                        0L
                    }
                    if (hasCueTime) {
                        targetBuf.add(cueTimeMs, durMs)
                    } else {
                        if (deferredCount == deferredTracks.size) {
                            deferredTracks = deferredTracks.copyOf(deferredTracks.size * 2)
                            deferredDurations = deferredDurations.copyOf(deferredDurations.size * 2)
                        }
                        deferredTracks[deferredCount] = trackNumber
                        deferredDurations[deferredCount++] = durMs
                    }
                }
            }
        }

        if (hasCueTime && deferredCount > 0) {
            for (i in 0 until deferredCount) {
                bufferForTrack(deferredTracks[i])?.add(cueTimeMs, deferredDurations[i])
            }
        }
    }

    val tracksByNumber = subtitleTracks.associateBy { it.number }
    val peerDialogueCueCounts = subtitleTracks
        .asSequence()
        .filter { track ->
            !track.codecId.equals(MATROSKA_PGS_CODEC_ID, ignoreCase = true) &&
                !track.forced &&
                !track.commentary
        }
        .mapNotNull { track ->
            mapBuffers[track.number]
                ?.size
                ?.takeIf { it >= MIN_INDEXED_CUES }
        }
        .sorted()
        .toList()
    val peerDialogueCueCount = peerDialogueCueCounts
        .takeIf { it.isNotEmpty() }
        ?.let { counts -> counts[counts.size / 2] }

    val out = LinkedHashMap<Int, IndexedSubtitleTimeline>(mapBuffers.size * 2)
    for ((trackNumber, buf) in mapBuffers) {
        val uniqueSize = sortAndDeduplicateInPlace(buf)
        val trackMeta = tracksByNumber[trackNumber]
        if (trackMeta?.codecId.equals(MATROSKA_PGS_CODEC_ID, ignoreCase = true)) {
            out[trackNumber] = buildPgsIndexedTimelinePrimitive(
                starts = buf.starts,
                durations = buf.durations,
                count = uniqueSize,
                peerDialogueCueCount = if (trackMeta?.forced == true) null else peerDialogueCueCount,
            )
        } else {
            out[trackNumber] = buildDefaultIndexedTimelinePrimitive(
                starts = buf.starts,
                durations = buf.durations,
                count = uniqueSize,
            )
        }
    }
    return out
}
internal fun EmbeddedSubtitleTimelineLoader.sortAndDeduplicateInPlace(buf: PrimitiveTrackCueBuffer): Int {
    val n = buf.size
    if (n <= 1) return n
    val starts = buf.starts
    val durations = buf.durations

    var sorted = true
    var strictlyAscending = true
    for (i in 1 until n) {
        val prev = starts[i - 1]
        val cur = starts[i]
        if (cur < prev) {
            sorted = false
            strictlyAscending = false
            break
        } else if (cur == prev) {
            strictlyAscending = false
        }
    }
    if (strictlyAscending) return n

    if (!sorted) {
        // Stable sort by startTimeMs via index permutation so first duplicate matches sortedBy.
        val indices = Array(n) { it }
        indices.sortWith(compareBy<Int> { starts[it] }.thenBy { it })
        val newStarts = LongArray(n)
        val newDurations = LongArray(n)
        var outIdx = 0
        var lastStart = Long.MIN_VALUE
        for (k in 0 until n) {
            val src = indices[k]
            val s = starts[src]
            if (outIdx == 0 || s != lastStart) {
                newStarts[outIdx] = s
                newDurations[outIdx] = durations[src]
                lastStart = s
                outIdx++
            }
        }
        buf.starts = newStarts
        buf.durations = newDurations
        buf.size = outIdx
        return outIdx
    }

    // Already sorted, just compact consecutive duplicate startTimeMs in-place.
    var outIdx = 1
    var lastStart = starts[0]
    for (i in 1 until n) {
        val s = starts[i]
        if (s != lastStart) {
            if (outIdx != i) {
                starts[outIdx] = s
                durations[outIdx] = durations[i]
            }
            lastStart = s
            outIdx++
        }
    }
    buf.size = outIdx
    return outIdx
}
