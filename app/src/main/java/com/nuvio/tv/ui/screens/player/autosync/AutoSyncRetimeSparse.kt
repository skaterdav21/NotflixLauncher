package com.nuvio.tv.ui.screens.player.autosync

import com.nuvio.tv.ui.screens.player.SubtitleSyncCue
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong
import com.nuvio.tv.ui.screens.player.autosync.AutoSyncTimelineRetimer.PreparedActivity
import com.nuvio.tv.ui.screens.player.autosync.AutoSyncTimelineRetimer.SparsePeakCandidate

internal fun AutoSyncTimelineRetimer.canTrySparseTarget(
    reference: List<SubtitleSyncCue>,
    target: List<SubtitleSyncCue>,
): Boolean =
    target.size >= SPARSE_TARGET_MIN_CUES &&
        reference.size >= target.size * SPARSE_TARGET_MIN_REF_RATIO
/**
 * Conservative fallback for sparse external subtitles (such as forced tracks) aligned
 * directly against a much denser full-dialogue embedded reference. Combines a 250 ms
 * cue-start vote histogram with exact monotonic 1:1 start matching, continuous cue-overlap
 * coverage, global multi-scale distinct-peak margin, and temporal third stability.
 */
internal fun AutoSyncTimelineRetimer.findSparseTargetAlignment(
    reference: List<SubtitleSyncCue>,
    target: List<SubtitleSyncCue>,
    referenceActivity: PreparedActivity,
    cancellationCheck: (() -> Unit)?,
): AutoSyncTimelineRetimeResult? {
    if (!canTrySparseTarget(reference, target)) return null
    searchSparseTargetAtMaxOffset(reference, target, referenceActivity.starts, ACTIVITY_MAX_OFFSET_MS, cancellationCheck)
        ?.let { return it }
    val refSpanMs = (reference.last().startTimeMs - reference.first().startTimeMs).coerceAtLeast(0L)
    if (refSpanMs < ACTIVITY_WIDE_MAX_OFFSET_MS) return null
    return searchSparseTargetAtMaxOffset(reference, target, referenceActivity.starts, ACTIVITY_WIDE_MAX_OFFSET_MS, cancellationCheck)
}
internal fun AutoSyncTimelineRetimer.searchSparseTargetAtMaxOffset(
    reference: List<SubtitleSyncCue>,
    target: List<SubtitleSyncCue>,
    refStarts: LongArray,
    maxOffsetMs: Long,
    cancellationCheck: (() -> Unit)?,
): AutoSyncTimelineRetimeResult? {
    val refSize = refStarts.size
    val tgtSize = target.size
    if (refSize < tgtSize * SPARSE_TARGET_MIN_REF_RATIO || tgtSize < SPARSE_TARGET_MIN_CUES) return null

    val binMs = SPARSE_TARGET_BIN_MS
    val halfBins = (maxOffsetMs / binMs).toInt()
    val binCount = halfBins * 2 + 1
    val distinctBins = ((SPARSE_TARGET_DISTINCT_OFFSET_MS + binMs - 1L) / binMs).toInt()
    val votes = IntArray(binCount)
    val scaledStarts = LongArray(tgtSize)
    val peakBins = IntArray(8)
    val candidates = ArrayList<SparsePeakCandidate>(SPARSE_TARGET_SCALES.size * 8)

    for (scale in SPARSE_TARGET_SCALES) {
        cancellationCheck?.invoke()
        votes.fill(0)
        for (t in 0 until tgtSize) {
            val ts = if (scale == 1.0) target[t].startTimeMs else (target[t].startTimeMs.toDouble() * scale).roundToLong()
            scaledStarts[t] = ts
            var r = lowerBoundLong(refStarts, ts - maxOffsetMs)
            var lastBin = -1
            while (r < refSize && refStarts[r] <= ts + maxOffsetMs) {
                val bin = ((refStarts[r] - ts + maxOffsetMs) / binMs).toInt().coerceIn(0, binCount - 1)
                if (bin != lastBin) { votes[bin]++; lastBin = bin }
                r++
            }
        }
        var peakCount = 0
        while (peakCount < peakBins.size) {
            var bestBin = -1
            var bestSum = 3
            for (b in 0 until binCount) {
                val sum = votes[b] + (if (b > 0) votes[b - 1] else 0) + (if (b + 1 < binCount) votes[b + 1] else 0)
                if (sum <= bestSum) continue
                if ((0 until peakCount).none { abs(b - peakBins[it]) < distinctBins }) {
                    bestSum = sum
                    bestBin = b
                }
            }
            if (bestBin < 0) break
            peakBins[peakCount++] = bestBin
        }
        for (p in 0 until peakCount) {
            evaluateSparsePeakCandidate(
                reference, target, refStarts, scaledStarts, scale,
                (peakBins[p] - halfBins).toLong() * binMs,
            )?.let { candidates += it }
        }
    }

    val best = candidates.maxByOrNull { it.score } ?: return null
    val targetEndMs = target.maxOf { it.endTimeMs }.toDouble()
    val bestEndPos = targetEndMs * best.scale + best.offsetMs
    var secondScore = 0.0
    for (other in candidates) {
        if (other === best) continue
        val diff = max(abs(best.offsetMs - other.offsetMs), abs(bestEndPos - (targetEndMs * other.scale + other.offsetMs)))
        if (diff >= SPARSE_TARGET_DISTINCT_OFFSET_MS.toDouble() && other.score > secondScore) secondScore = other.score
    }
    val margin = best.score - secondScore
    val isSmall = tgtSize < SPARSE_TARGET_SMALL_LIMIT
    val requiredSegments = if (tgtSize < 12) 2 else 3
    if (
        best.matchedCount < SPARSE_TARGET_MIN_CUES ||
        best.matchRatio < (if (isSmall) SPARSE_TARGET_SMALL_MIN_MATCH_RATIO else SPARSE_TARGET_MIN_MATCH_RATIO) ||
        best.activityCoverage < (if (isSmall) SPARSE_TARGET_SMALL_MIN_ACTIVITY_COVERAGE else SPARSE_TARGET_MIN_ACTIVITY_COVERAGE) ||
        margin < (if (isSmall) SPARSE_TARGET_SMALL_MIN_MARGIN else SPARSE_TARGET_MIN_MARGIN) ||
        best.medianAbsResidualMs > (if (isSmall) SPARSE_TARGET_SMALL_MAX_MEDIAN_RESIDUAL_MS else SPARSE_TARGET_MAX_MEDIAN_RESIDUAL_MS) ||
        best.segmentsPassed < requiredSegments
    ) {
        return null
    }

    val retimedCues = if (best.scale == 1.0) {
        buildUniformDelayCues(target, best.offsetMs.roundToLong())
    } else {
        target.map { cue ->
            val start = transformTime(cue.startTimeMs, best.scale, best.offsetMs)
            val end = transformTime(cue.endTimeMs, best.scale, best.offsetMs).coerceAtLeast(start + 1L)
            AutoSyncRetimedCue(cue.startTimeMs, cue.endTimeMs, start, end)
        }
    }
    return AutoSyncTimelineRetimeResult(
        cues = retimedCues,
        groups = emptyList(),
        targetCoverage = best.matchRatio,
        referenceCoverage = best.matchedCount.toDouble() / refSize.toDouble(),
        skippedTargetCues = tgtSize - best.matchedCount,
        skippedReferenceCues = refSize - best.matchedCount,
        longestTargetSkipRun = best.longestSkipRun,
        averageGroupCost = best.medianAbsResidualMs / START_END_TOLERANCE_MS,
        oneToOneGroups = best.matchedCount,
        oneToTwoGroups = 0,
        twoToOneGroups = 0,
        oneToThreeGroups = 0,
        threeToOneGroups = 0,
        twoToTwoGroups = 0,
        confident = true,
        alignmentSource = if (best.scale == 1.0) "sparse-target-delay" else "sparse-target-affine",
        alignmentScale = best.scale,
        alignmentInterceptMs = best.offsetMs,
        activityScore = best.score,
        activityMargin = margin,
        coverageSegmentsPassed = best.segmentsPassed,
        simpleGroupRatio = 1.0,
        medianGroupResidualMs = best.medianAbsResidualMs,
    )
}
internal fun AutoSyncTimelineRetimer.nearestRefIndex(refStarts: LongArray, expected: Long, minExclusive: Int, maxDist: Long): Int {
    val ins = lowerBoundLong(refStarts, expected)
    var bestIdx = -1
    var bestDist = maxDist + 1L
    if (ins < refStarts.size && ins > minExclusive) {
        val d = abs(refStarts[ins] - expected)
        if (d < bestDist) { bestDist = d; bestIdx = ins }
    }
    if (ins > 0 && ins - 1 > minExclusive) {
        val d = abs(refStarts[ins - 1] - expected)
        if (d < bestDist) { bestIdx = ins - 1 }
    }
    return bestIdx
}
internal fun AutoSyncTimelineRetimer.evaluateSparsePeakCandidate(
    reference: List<SubtitleSyncCue>,
    target: List<SubtitleSyncCue>,
    refStarts: LongArray,
    scaledStarts: LongArray,
    scale: Double,
    approxOffsetMs: Long,
): SparsePeakCandidate? {
    val refSize = refStarts.size
    val tgtSize = scaledStarts.size
    val coarseDiffs = LongArray(tgtSize)
    var coarseCount = 0
    for (t in 0 until tgtSize) {
        val idx = nearestRefIndex(refStarts, scaledStarts[t] + approxOffsetMs, -1, 1_000L)
        if (idx >= 0) coarseDiffs[coarseCount++] = refStarts[idx] - scaledStarts[t]
    }
    if (coarseCount < 4) return null
    val refinedOffsetMs = medianOf(coarseDiffs, coarseCount)
    val roundedOffsetMs = refinedOffsetMs.roundToLong()

    val matched = BooleanArray(tgtSize)
    val absResiduals = DoubleArray(tgtSize)
    val signedOffsets = DoubleArray(tgtSize)
    var matchedCount = 0
    var lastRefIdx = -1
    for (t in 0 until tgtSize) {
        val chosenIdx = nearestRefIndex(refStarts, scaledStarts[t] + roundedOffsetMs, lastRefIdx, SPARSE_TARGET_MATCH_TOLERANCE_MS)
        if (chosenIdx >= 0) {
            lastRefIdx = chosenIdx
            matched[t] = true
            val signedOffset = (refStarts[chosenIdx] - scaledStarts[t]).toDouble()
            signedOffsets[t] = signedOffset
            absResiduals[matchedCount++] = abs(signedOffset - refinedOffsetMs)
        }
    }
    if (matchedCount == 0) return null
    val medianAbsResidualMs = medianOf(absResiduals, matchedCount)

    var totalTargetDur = 0L
    var overlappedDur = 0L
    for (t in 0 until tgtSize) {
        val ts = scaledStarts[t] + roundedOffsetMs
        val teRaw = if (scale == 1.0) target[t].endTimeMs + roundedOffsetMs
            else (target[t].endTimeMs.toDouble() * scale).roundToLong() + roundedOffsetMs
        val te = teRaw.coerceAtLeast(ts + 1L).coerceAtMost(ts + ACTIVITY_MAX_CUE_DURATION_MS)
        totalTargetDur += te - ts
        var r = lowerBoundLong(refStarts, ts - ACTIVITY_MAX_CUE_DURATION_MS)
        var coveredUntil = ts
        while (r < refSize && refStarts[r] < te) {
            val rStart = reference[r].startTimeMs
            val rEnd = reference[r].endTimeMs.coerceAtLeast(rStart + 1L).coerceAtMost(rStart + ACTIVITY_MAX_CUE_DURATION_MS)
            if (rEnd > coveredUntil) {
                val segStart = max(coveredUntil, rStart)
                val segEnd = min(te, rEnd)
                if (segEnd > segStart) {
                    overlappedDur += segEnd - segStart
                    coveredUntil = segEnd
                    if (coveredUntil >= te) break
                }
            }
            r++
        }
    }
    val activityCoverage = if (totalTargetDur <= 0L) 0.0 else overlappedDur.toDouble() / totalTargetDur.toDouble()

    val segmentCount = if (tgtSize < 12) 2 else 3
    val segOffsets = DoubleArray(tgtSize)
    var segmentsPassed = 0
    for (seg in 0 until segmentCount) {
        val from = seg * tgtSize / segmentCount
        val to = if (seg == segmentCount - 1) tgtSize else (seg + 1) * tgtSize / segmentCount
        var segMatched = 0
        for (i in from until to) if (matched[i]) segOffsets[segMatched++] = signedOffsets[i]
        if (segMatched >= 2 && segMatched.toDouble() / (to - from).coerceAtLeast(1) >= SPARSE_TARGET_SEGMENT_MIN_MATCH_RATIO) {
            segOffsets.sort(0, segMatched)
            if (abs(segOffsets[segMatched / 2] - refinedOffsetMs) <= SPARSE_TARGET_SEGMENT_MAX_OFFSET_DELTA_MS) {
                segmentsPassed++
            }
        }
    }
    val matchRatio = matchedCount.toDouble() / tgtSize.toDouble()
    return SparsePeakCandidate(
        scale = scale,
        offsetMs = refinedOffsetMs,
        score = matchRatio * 0.65 + activityCoverage * 0.35,
        matchRatio = matchRatio,
        activityCoverage = activityCoverage,
        matchedCount = matchedCount,
        medianAbsResidualMs = medianAbsResidualMs,
        segmentsPassed = segmentsPassed,
        longestSkipRun = longestFalseRun(matched),
    )
}
internal fun AutoSyncTimelineRetimer.lowerBoundLong(values: LongArray, target: Long): Int {
    var low = 0
    var high = values.size
    while (low < high) {
        val mid = (low + high) ushr 1
        if (values[mid] < target) low = mid + 1 else high = mid
    }
    return low
}
internal fun AutoSyncTimelineRetimer.buildDelayOnlyTimeline(
    target: List<SubtitleSyncCue>,
    alignment: AutoSyncDelayOnlyAlignment,
): AutoSyncTimelineRetimeResult {
    val retimed = buildUniformDelayCues(
        target = target,
        offsetMs = alignment.offsetMs.roundToLong(),
    )

    return AutoSyncTimelineRetimeResult(
        cues = retimed,
        groups = emptyList(),
        targetCoverage = 1.0,
        referenceCoverage = 0.0,
        skippedTargetCues = 0,
        skippedReferenceCues = 0,
        longestTargetSkipRun = 0,
        averageGroupCost = 0.0,
        oneToOneGroups = 0,
        oneToTwoGroups = 0,
        twoToOneGroups = 0,
        oneToThreeGroups = 0,
        threeToOneGroups = 0,
        twoToTwoGroups = 0,
        confident = true,
        alignmentSource = "delay-only",
        alignmentScale = 1.0,
        alignmentInterceptMs = alignment.offsetMs,
        activityScore = alignment.score,
        activityMargin = alignment.margin,
        coverageSegmentsPassed = alignment.segmentsPassed,
        simpleGroupRatio = 1.0,
    )
}
