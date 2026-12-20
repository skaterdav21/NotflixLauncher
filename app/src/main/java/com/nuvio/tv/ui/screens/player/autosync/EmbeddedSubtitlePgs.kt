package com.nuvio.tv.ui.screens.player.autosync

import com.nuvio.tv.ui.screens.player.SubtitleSyncCue
import com.nuvio.tv.ui.screens.player.autosync.EmbeddedSubtitleTimelineLoader.IndexedSubtitleTimeline

/**
 * PGS commonly indexes both a visible display set and a later clear display set, but real
 * Blu-ray tracks also contain back-to-back dialogue transitions (no intervening clear) and
 * rapid multi-object updates. Blind `index += 2` pairing inverts the rest of the film after a
 * single unpaired event.
 *
 * Instead, split the timestamp sequence into runs separated by silent gaps exceeding
 * [PGS_SILENCE_BOUNDARY_MS] (which are guaranteed clear -> next-display boundaries). Clean
 * even-length runs pair directly; odd-length or anomalous runs use a tiny 2-state DP
 * (OFF_SCREEN / ON_SCREEN) so back-to-back displays are handled without ever inverting phase.
 */
internal fun EmbeddedSubtitleTimelineLoader.buildPgsIndexedTimelinePrimitive(
    starts: LongArray,
    durations: LongArray,
    count: Int,
    peerDialogueCueCount: Int?,
): IndexedSubtitleTimeline {
    if (count < 2) return IndexedSubtitleTimeline(emptyList(), emptySet())

    val pairedCount = count / 2
    var plausibleExplicitCount = 0
    for (i in 0 until count) {
        if (durations[i] >= PGS_MIN_EXPLICIT_DIALOGUE_DURATION_MS) plausibleExplicitCount++
    }
    // Only treat explicit durations as pre-paired cues when most carry dialogue-length durations
    // (not 1-frame 41 ms muxer packet durations).
    val hasPlausibleExplicitDurations = plausibleExplicitCount.toLong() * 4L >= count.toLong() * 3L

    val shouldPair = if (peerDialogueCueCount != null && !hasPlausibleExplicitDurations) {
        val rawDelta = kotlin.math.abs(count - peerDialogueCueCount).toLong()
        val pairedDelta = kotlin.math.abs(pairedCount - peerDialogueCueCount).toLong()
        pairedDelta * 3L <= rawDelta * 2L
    } else {
        !hasPlausibleExplicitDurations
    }
    if (!shouldPair) return buildDefaultIndexedTimelinePrimitive(starts, durations, count)

    val cues = ArrayList<SubtitleSyncCue>(pairedCount + 16)
    val estimatedEndStartsMs = HashSet<Long>()
    var runStart = 0
    while (runStart < count) {
        var runEnd = runStart
        while (runEnd + 1 < count && starts[runEnd + 1] - starts[runEnd] <= PGS_SILENCE_BOUNDARY_MS) {
            runEnd++
        }
        emitPgsRunCues(starts, durations, runStart, runEnd, cues, estimatedEndStartsMs)
        runStart = runEnd + 1
    }
    return IndexedSubtitleTimeline(
        cues = cues,
        estimatedEndStartsMs = if (estimatedEndStartsMs.isEmpty()) emptySet() else estimatedEndStartsMs,
    )
}
internal fun EmbeddedSubtitleTimelineLoader.emitPgsRunCues(
    starts: LongArray,
    durations: LongArray,
    runStart: Int,
    runEnd: Int,
    outCues: MutableList<SubtitleSyncCue>,
    outEstimatedStarts: MutableSet<Long>,
) {
    val len = runEnd - runStart + 1
    if (len == 1) {
        val s = starts[runStart]
        val explicitDur = durations[runStart]
        val dur = if (explicitDur >= PGS_MIN_EXPLICIT_DIALOGUE_DURATION_MS) {
            explicitDur
        } else {
            outEstimatedStarts += s
            LAST_MKV_CUE_ESTIMATED_DURATION_MS
        }
        outCues += SubtitleSyncCue(s, s + dur, "")
        return
    }

    // Fast path: clean even-length run where every (2k, 2k+1) pair is a normal display->clear.
    if ((len and 1) == 0 && (0 until len step 2).all {
            starts[runStart + it + 1] - starts[runStart + it] in PGS_MIN_DISPLAY_DURATION_MS..PGS_MAX_DISPLAY_DURATION_MS
        }
    ) {
        var idx = runStart
        while (idx < runEnd) {
            val displayStart = starts[idx]
            val clearStart = starts[idx + 1]
            val explicitDur = durations[idx]
            val endTimeMs = if (explicitDur >= PGS_MIN_EXPLICIT_DIALOGUE_DURATION_MS && displayStart <= Long.MAX_VALUE - explicitDur) {
                minOf(displayStart + explicitDur, clearStart)
            } else {
                clearStart
            }
            if (endTimeMs > displayStart) outCues += SubtitleSyncCue(displayStart, endTimeMs, "")
            idx += 2
        }
        return
    }

    // General path: 2-state DP (OFF_SCREEN / ON_SCREEN) handles back-to-back displays without
    // clears and rapid stacked-object updates without inverting phase for the rest of the film.
    val costOff = DoubleArray(len) { Double.POSITIVE_INFINITY }
    val costOn = DoubleArray(len) { Double.POSITIVE_INFINITY }
    val prevOffFromOn = IntArray(len) { -1 }
    val prevOnReplace = BooleanArray(len)
    costOn[0] = 0.0

    for (k in 1 until len) {
        val dt = starts[runStart + k] - starts[runStart + k - 1]
        val durPenalty = pgsDurationPenalty(dt)
        if (costOn[k - 1].isFinite() && dt <= PGS_MAX_DISPLAY_DURATION_MS) {
            val c = costOn[k - 1] + durPenalty
            if (c < costOff[k]) { costOff[k] = c; prevOffFromOn[k] = k - 1 }
        }
        if (k >= 2 && costOn[k - 2].isFinite()) {
            val dtUpdate = starts[runStart + k - 1] - starts[runStart + k - 2]
            val dtTotal = starts[runStart + k] - starts[runStart + k - 2]
            if (dtUpdate < 300L && dtTotal in PGS_MIN_DISPLAY_DURATION_MS..PGS_MAX_DISPLAY_DURATION_MS) {
                val c = costOn[k - 2] + 0.6 + pgsDurationPenalty(dtTotal)
                if (c < costOff[k]) { costOff[k] = c; prevOffFromOn[k] = k - 2 }
            }
        }
        if (k < len - 1) {
            if (costOff[k - 1].isFinite()) {
                val c = costOff[k - 1] + if (dt < 40L) 0.4 else 0.0
                if (c < costOn[k]) { costOn[k] = c; prevOnReplace[k] = false }
            }
            if (costOn[k - 1].isFinite() && dt <= PGS_MAX_DISPLAY_DURATION_MS) {
                val c = costOn[k - 1] + 1.15 + durPenalty
                if (c < costOn[k]) { costOn[k] = c; prevOnReplace[k] = true }
            }
        }
    }

    if (!costOff[len - 1].isFinite()) {
        for (k in 0 until len - 1) {
            val s = starts[runStart + k]
            val e = minOf(starts[runStart + k + 1], s + MAX_MKV_INTER_CUE_ESTIMATED_DURATION_MS)
            if (e > s) outCues += SubtitleSyncCue(s, e, "")
        }
        return
    }

    val runCues = ArrayList<SubtitleSyncCue>(len / 2 + 2)
    var k = len - 1
    var stateOff = true
    while (k > 0) {
        if (stateOff) {
            val displayK = prevOffFromOn[k]
            if (displayK < 0) break
            val s = starts[runStart + displayK]
            val e = starts[runStart + k]
            if (e > s) runCues += SubtitleSyncCue(s, e, "")
            k = displayK
            stateOff = false
        } else if (prevOnReplace[k]) {
            val s = starts[runStart + k - 1]
            val e = starts[runStart + k]
            if (e > s) runCues += SubtitleSyncCue(s, e, "")
            k--
        } else {
            k--
            stateOff = true
        }
    }
    runCues.reverse()
    outCues.addAll(runCues)
}
internal fun EmbeddedSubtitleTimelineLoader.pgsDurationPenalty(durationMs: Long): Double = when {
    durationMs < 150L -> 2.5
    durationMs < 350L -> 0.5
    durationMs <= 6_500L -> 0.0
    durationMs <= 8_500L -> 0.35
    else -> 1.0
}
internal fun EmbeddedSubtitleTimelineLoader.buildDefaultIndexedTimelinePrimitive(
    starts: LongArray,
    durations: LongArray,
    count: Int,
): IndexedSubtitleTimeline {
    var estimatedCount = 0
    for (i in 0 until count) {
        if (durations[i] <= 0L) estimatedCount++
    }
    val estimatedEndStartsMs: Set<Long> = if (estimatedCount == 0) {
        emptySet()
    } else {
        HashSet<Long>((estimatedCount * 4) / 3 + 2)
    }
    val estimatedMutable = estimatedEndStartsMs as? HashSet<Long>
    val cues = ArrayList<SubtitleSyncCue>(count)
    for (index in 0 until count) {
        val startMs = starts[index]
        val explicit = durations[index]
        val durationMs = if (explicit > 0L) {
            explicit
        } else {
            estimatedMutable?.add(startMs)
            if (index + 1 < count && starts[index + 1] > startMs) {
                (starts[index + 1] - startMs)
                    .coerceAtMost(MAX_MKV_INTER_CUE_ESTIMATED_DURATION_MS)
                    .coerceAtLeast(1L)
            } else {
                LAST_MKV_CUE_ESTIMATED_DURATION_MS
            }
        }
        cues += SubtitleSyncCue(
            startTimeMs = startMs,
            endTimeMs = startMs + durationMs,
            text = "",
        )
    }

    return IndexedSubtitleTimeline(
        cues = cues,
        estimatedEndStartsMs = estimatedEndStartsMs,
    )
}
