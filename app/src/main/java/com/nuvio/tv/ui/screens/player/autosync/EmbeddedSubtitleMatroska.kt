package com.nuvio.tv.ui.screens.player.autosync

import androidx.media3.common.C
import java.util.ArrayDeque
import com.nuvio.tv.ui.screens.player.autosync.EmbeddedSubtitleTimelineLoader.InitialMetadata
import com.nuvio.tv.ui.screens.player.autosync.EmbeddedSubtitleTimelineLoader.RangeStats

internal suspend fun EmbeddedSubtitleTimelineLoader.loadMatroskaCueIndex(
    sourceUrl: String,
    sourceHeaders: Map<String, String>,
): IndexedEmbeddedTimeline? {
    val startedAtNs = System.nanoTime()
    val stats = RangeStats(
        deadlineNs = System.nanoTime() + TOTAL_TIMEOUT_MS * 1_000_000L,
        maxBytes = MAX_TOTAL_DOWNLOAD_BYTES,
        maxRequests = MAX_RANGE_REQUESTS,
    )
    val initial = fetchRange(
        sourceUrl = sourceUrl,
        sourceHeaders = sourceHeaders,
        start = 0L,
        length = INITIAL_PROBE_BYTES,
        requirePartialContent = false,
        stats = stats,
    ) ?: return null

    val segment = findSegment(initial.bytes)
    if (segment == null) {
        return loadMp4SampleTableIndex(
            sourceUrl = sourceUrl,
            sourceHeaders = sourceHeaders,
            initial = initial,
            stats = stats,
            startedAtNs = startedAtNs,
        )
    }

    val initialMetadata = InitialMetadata(
        segmentDataStart = segment.dataStart.toLong(),
        directPositions = findInitialTopLevelPositions(
            bytes = initial.bytes,
            segment = segment,
        ),
        totalLength = initial.totalLength,
        initialBytes = initial.bytes,
    )
    val segmentDataStart = initialMetadata.segmentDataStart
    val directPositions = initialMetadata.directPositions

    // Resolve SeekHead chains. SeekPosition is relative to Segment payload start.
    val resolvedPositions = mutableMapOf<Long, Long>()
    directPositions.forEach { (id, position) -> resolvedPositions.putIfAbsent(id, position) }

    val seekHeadQueue = ArrayDeque<Long>()
    directPositions[ID_SEEK_HEAD]?.let(seekHeadQueue::addLast)
    val visitedSeekHeads = mutableSetOf<Long>()
    var seekHeadHops = 0

    while (seekHeadQueue.isNotEmpty() && seekHeadHops < MAX_SEEK_HEAD_HOPS) {
        val seekHeadPosition = seekHeadQueue.removeFirst()
        if (!visitedSeekHeads.add(seekHeadPosition)) continue
        seekHeadHops++

        val seekHeadBytes = extractElementFromInitialProbe(
            initialBytes = initialMetadata.initialBytes,
            absolutePosition = seekHeadPosition,
            expectedId = ID_SEEK_HEAD,
            maxElementBytes = MAX_SEEK_HEAD_BYTES,
        ) ?: fetchElementAt(
            sourceUrl = sourceUrl,
            sourceHeaders = sourceHeaders,
            absolutePosition = seekHeadPosition,
            expectedId = ID_SEEK_HEAD,
            maxElementBytes = MAX_SEEK_HEAD_BYTES,
            stats = stats,
            totalLength = initialMetadata.totalLength,
        ) ?: continue

        parseSeekHead(seekHeadBytes).forEach { (id, relativePosition) ->
            val absolute = segmentDataStart + relativePosition
            if (resolvedPositions.putIfAbsent(id, absolute) == null && id == ID_SEEK_HEAD) {
                seekHeadQueue.addLast(absolute)
            } else if (id == ID_SEEK_HEAD && absolute !in visitedSeekHeads) {
                seekHeadQueue.addLast(absolute)
            }
        }
    }

    val infoPosition = resolvedPositions[ID_INFO] ?: directPositions[ID_INFO]
    val timestampScaleNs = infoPosition
        ?.let { position ->
            extractElementFromInitialProbe(
                initialBytes = initialMetadata.initialBytes,
                absolutePosition = position,
                expectedId = ID_INFO,
                maxElementBytes = MAX_INFO_BYTES,
            ) ?: fetchElementAt(
                sourceUrl = sourceUrl,
                sourceHeaders = sourceHeaders,
                absolutePosition = position,
                expectedId = ID_INFO,
                maxElementBytes = MAX_INFO_BYTES,
                stats = stats,
                totalLength = initialMetadata.totalLength,
            )
        }
        ?.let(::parseTimestampScaleNs)
        ?: DEFAULT_TIMESTAMP_SCALE_NS

    val tracksPosition = resolvedPositions[ID_TRACKS] ?: directPositions[ID_TRACKS]
        ?: return null
    val tracksBytes = extractElementFromInitialProbe(
        initialBytes = initialMetadata.initialBytes,
        absolutePosition = tracksPosition,
        expectedId = ID_TRACKS,
        maxElementBytes = MAX_TRACKS_BYTES,
    ) ?: fetchElementAt(
        sourceUrl = sourceUrl,
        sourceHeaders = sourceHeaders,
        absolutePosition = tracksPosition,
        expectedId = ID_TRACKS,
        maxElementBytes = MAX_TRACKS_BYTES,
        stats = stats,
        totalLength = initialMetadata.totalLength,
    ) ?: return null
    val subtitleTracks = parseSubtitleTracks(tracksBytes)
    if (subtitleTracks.isEmpty()) {
        return IndexedEmbeddedTimeline(
            tracks = emptyList(),
            source = "matroska-no-subtitle-tracks",
            bytesDownloaded = stats.bytesDownloaded,
            rangeRequests = stats.requests,
            loadMs = (System.nanoTime() - startedAtNs) / 1_000_000L,
            skipLiveFallbackWait = true,
            noSubtitleTracks = true,
        )
    }

    val cuesPosition = resolvedPositions[ID_CUES] ?: directPositions[ID_CUES]
    val parsedCues = if (cuesPosition != null) {
        (
            extractElementFromInitialProbe(
                initialBytes = initialMetadata.initialBytes,
                absolutePosition = cuesPosition,
                expectedId = ID_CUES,
                maxElementBytes = MAX_CUES_BYTES,
            ) ?: fetchElementAt(
                sourceUrl = sourceUrl,
                sourceHeaders = sourceHeaders,
                absolutePosition = cuesPosition,
                expectedId = ID_CUES,
                maxElementBytes = MAX_CUES_BYTES,
                stats = stats,
                totalLength = initialMetadata.totalLength,
            )
            )?.let { cuesBytes ->
            parseSubtitleCueTimelines(
                cuesElement = cuesBytes,
                subtitleTracks = subtitleTracks,
                timestampScaleNs = timestampScaleNs,
            )
        }
    } else {
        null
    } ?: findAndParseCuesNearFileEnd(
        sourceUrl = sourceUrl,
        sourceHeaders = sourceHeaders,
        totalLength = initialMetadata.totalLength,
        subtitleTracks = subtitleTracks,
        timestampScaleNs = timestampScaleNs,
        stats = stats,
    ) ?: return null

    if (subtitleTracks.all { track -> parsedCues[track.number]?.cues.orEmpty().isEmpty() }) {
        return IndexedEmbeddedTimeline(
            tracks = emptyList(),
            source = "matroska-cues-no-subtitle-entries",
            bytesDownloaded = stats.bytesDownloaded,
            rangeRequests = stats.requests,
            loadMs = (System.nanoTime() - startedAtNs) / 1_000_000L,
            skipLiveFallbackWait = true,
        )
    }

    val referenceTracks = subtitleTracks.mapNotNull { track ->
        val parsedTimeline = parsedCues[track.number] ?: return@mapNotNull null
        // parseSubtitleCueTimelines already returns cues sorted and deduplicated by startTimeMs.
        val indexedCues = parsedTimeline.cues
        // ASS/SSA tracks index every sign and karaoke event along with the dialogue.
        val cues = if (isMatroskaAssCodec(track.codecId)) {
            AutoSyncAssDialogueFilter.indexedDialogueCues(
                cues = indexedCues,
                estimatedEndStartsMs = parsedTimeline.estimatedEndStartsMs,
            )
        } else {
            indexedCues
        }
        if (cues.size < MIN_INDEXED_CUES) return@mapNotNull null
        val spanMs = cues.last().startTimeMs - cues.first().startTimeMs
        if (spanMs < MIN_INDEXED_SPAN_MS) return@mapNotNull null

        var selectionFlags = 0
        if (track.forced) selectionFlags = selectionFlags or C.SELECTION_FLAG_FORCED

        var roleFlags = 0
        if (track.commentary) roleFlags = roleFlags or C.ROLE_FLAG_COMMENTARY
        if (track.hearingImpaired) {
            roleFlags = roleFlags or C.ROLE_FLAG_DESCRIBES_MUSIC_AND_SOUND
        }
        if (track.visualImpaired || track.textDescriptions) {
            roleFlags = roleFlags or C.ROLE_FLAG_DESCRIBES_VIDEO
        }

        ReferenceTrack(
            key = "mkv-cues:${track.number}",
            language = track.languageIetf?.takeIf { it.isNotBlank() }
                ?: track.language?.takeIf { it.isNotBlank() },
            cues = cues,
            label = track.name?.takeIf { it.isNotBlank() }
                ?: buildFallbackTrackLabel(track),
            selectionFlags = selectionFlags,
            roleFlags = roleFlags,
            generation = -1L,
            estimatedEndStartsMs = parsedTimeline.estimatedEndStartsMs,
        )
    }

    if (referenceTracks.isEmpty()) {
        return null
    }

    return IndexedEmbeddedTimeline(
        tracks = referenceTracks,
        source = "matroska-cues",
        bytesDownloaded = stats.bytesDownloaded,
        rangeRequests = stats.requests,
        loadMs = (System.nanoTime() - startedAtNs) / 1_000_000L,
    )
}
