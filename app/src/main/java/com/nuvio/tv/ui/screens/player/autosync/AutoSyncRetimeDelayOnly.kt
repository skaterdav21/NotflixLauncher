package com.nuvio.tv.ui.screens.player.autosync

import com.nuvio.tv.ui.screens.player.SubtitleSyncCue
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import com.nuvio.tv.ui.screens.player.autosync.AutoSyncTimelineRetimer.ActivityCandidate
import com.nuvio.tv.ui.screens.player.autosync.AutoSyncTimelineRetimer.ActivityTimeline
import com.nuvio.tv.ui.screens.player.autosync.AutoSyncTimelineRetimer.DelayOnlySearchEvidence
import com.nuvio.tv.ui.screens.player.autosync.AutoSyncTimelineRetimer.DelayOnlySearchSeed
import com.nuvio.tv.ui.screens.player.autosync.AutoSyncTimelineRetimer.PreparedActivity

internal fun AutoSyncTimelineRetimer.findDelayOnlyAlignment(
    reference: List<SubtitleSyncCue>,
    target: List<SubtitleSyncCue>,
    allowAmbiguousMargin: Boolean = false,
): AutoSyncDelayOnlyAlignment? {
    if (reference.size < DELAY_ONLY_MIN_CUES || target.size < DELAY_ONLY_MIN_CUES) return null
    val referenceActivity = prepareUnitActivity(reference) ?: return null
    val targetActivity = prepareUnitActivity(target) ?: return null
    return findDelayOnlyAlignmentPrepared(
        referenceActivity = referenceActivity,
        targetActivity = targetActivity,
        targetSize = target.size,
        allowAmbiguousMargin = allowAmbiguousMargin,
        seed = null,
    )
}
internal fun AutoSyncTimelineRetimer.prepareDelayOnlySearchEvidence(
    referenceActivity: PreparedActivity,
    targetActivity: PreparedActivity,
    cancellationCheck: (() -> Unit)? = null,
): DelayOnlySearchEvidence? {
    val offsetRange = coarseOffsetRange(referenceActivity.coarse, targetActivity.coarse)
    val firstOffset = offsetRange.first
    val count = offsetRange.last - firstOffset + 1
    val scores = DoubleArray(count) { Double.NaN }
    val bestIndex = scoreCoarseRangeInto(
        reference = referenceActivity.coarse,
        target = targetActivity.coarse,
        firstOffset = firstOffset,
        scores = scores,
        cancellationCheck = cancellationCheck,
    )
    if (bestIndex < 0) return null

    val seed = buildDelayOnlySearchSeedFromScores(
        scores = scores,
        firstOffsetBins = firstOffset,
        bestIndex = bestIndex,
        bestScore = scores[bestIndex],
    )
    // Fine refinement is deferred lazily until findDelayOnlyAlignmentPrepared or
    // discoverActivityAlignment actually needs it, avoiding wasted fine searches on
    // failing preflights (wrong release / FPS drift).
    return DelayOnlySearchEvidence(
        coarseScores = scores,
        firstOffsetBins = firstOffset,
        seed = seed,
    )
}
internal fun AutoSyncTimelineRetimer.scoreCoarseRangeInto(
    reference: ActivityTimeline,
    target: ActivityTimeline,
    firstOffset: Int,
    scores: DoubleArray,
    cancellationCheck: (() -> Unit)?,
): Int {
    val count = scores.size
    var bestIndex = -1
    var bestScore = Double.NEGATIVE_INFINITY
    for (i in 0 until count) {
        if ((i and 63) == 0) cancellationCheck?.invoke()
        val score = scoreActivityOffset(reference, target, firstOffset + i) ?: continue
        scores[i] = score
        if (score > bestScore) {
            bestScore = score
            bestIndex = i
        }
    }
    return bestIndex
}
internal fun AutoSyncTimelineRetimer.findCoarseTieRangeMs(
    scores: DoubleArray,
    firstOffsetBins: Int,
    bestIndex: Int,
    bestScore: Double,
): Pair<Long, Long> {
    val maxSpreadBins = (ACTIVITY_TIE_MAX_SPREAD_MS / ACTIVITY_COARSE_BIN_MS).toInt()
    val tieThreshold = bestScore - ACTIVITY_TIE_SCORE_EPSILON
    var startIdx = bestIndex
    while (startIdx > 0 && bestIndex - (startIdx - 1) <= maxSpreadBins && scores[startIdx - 1] >= tieThreshold) {
        startIdx--
    }
    var endIdx = bestIndex
    while (endIdx < scores.lastIndex && (endIdx + 1) - bestIndex <= maxSpreadBins && scores[endIdx + 1] >= tieThreshold) {
        endIdx++
    }
    return ((firstOffsetBins + startIdx).toLong() * ACTIVITY_COARSE_BIN_MS) to
        ((firstOffsetBins + endIdx).toLong() * ACTIVITY_COARSE_BIN_MS)
}
internal fun AutoSyncTimelineRetimer.buildDelayOnlySearchSeedFromScores(
    scores: DoubleArray,
    firstOffsetBins: Int,
    bestIndex: Int,
    bestScore: Double,
): DelayOnlySearchSeed {
    val bestInterceptMs = (firstOffsetBins + bestIndex).toLong() * ACTIVITY_COARSE_BIN_MS
    val distinctBins =
        ((DELAY_ONLY_DISTINCT_OFFSET_MS + ACTIVITY_COARSE_BIN_MS - 1L) / ACTIVITY_COARSE_BIN_MS).toInt()
    var secondScore = 0.0
    var hasSecond = false
    for (i in scores.indices) {
        val s = scores[i]
        if (!s.isNaN() && abs(i - bestIndex) >= distinctBins && (!hasSecond || s > secondScore)) {
            secondScore = s
            hasSecond = true
        }
    }
    val (tieStartMs, tieEndMs) = findCoarseTieRangeMs(scores, firstOffsetBins, bestIndex, bestScore)
    return DelayOnlySearchSeed(
        coarse = ActivityCandidate(scale = 1.0, interceptMs = bestInterceptMs, score = bestScore),
        margin = bestScore - if (hasSecond) secondScore else 0.0,
        fine = null,
        tieStartMs = tieStartMs,
        tieEndMs = tieEndMs,
    )
}
internal fun AutoSyncTimelineRetimer.findDelayOnlyAlignmentPrepared(
    referenceActivity: PreparedActivity,
    targetActivity: PreparedActivity,
    targetSize: Int,
    allowAmbiguousMargin: Boolean = false,
    precomputedEvidence: DelayOnlySearchEvidence? = null,
    maxAbsOffsetMs: Double = Double.POSITIVE_INFINITY,
    cancellationCheck: (() -> Unit)? = null,
): AutoSyncDelayOnlyAlignment? =
    findDelayOnlyAlignmentPrepared(
        referenceActivity = referenceActivity,
        targetActivity = targetActivity,
        targetSize = targetSize,
        allowAmbiguousMargin = allowAmbiguousMargin,
        seed = precomputedEvidence?.seed,
        maxAbsOffsetMs = maxAbsOffsetMs,
        cancellationCheck = cancellationCheck,
    )
internal fun AutoSyncTimelineRetimer.findDelayOnlyAlignmentPrepared(
    referenceActivity: PreparedActivity,
    targetActivity: PreparedActivity,
    targetSize: Int,
    allowAmbiguousMargin: Boolean,
    seed: DelayOnlySearchSeed?,
    allowStableSegmentMarginOverride: Boolean = false,
    maxAbsOffsetMs: Double = Double.POSITIVE_INFINITY,
    cancellationCheck: (() -> Unit)? = null,
): AutoSyncDelayOnlyAlignment? {
    val coarseSeed = seed
        ?: prepareDelayOnlySearchEvidence(
            referenceActivity = referenceActivity,
            targetActivity = targetActivity,
            cancellationCheck = cancellationCheck,
        )?.seed
        ?: return null

    val coarse = coarseSeed.coarse
    // Fine search stays within ACTIVITY_TIE_MAX_SPREAD_MS of coarse.interceptMs, so a coarse
    // peak further than maxAbsOffsetMs + ACTIVITY_TIE_MAX_SPREAD_MS can never satisfy the cap.
    if (
        maxAbsOffsetMs.isFinite() &&
        abs(coarse.interceptMs).toDouble() > maxAbsOffsetMs + ACTIVITY_TIE_MAX_SPREAD_MS
    ) {
        return null
    }

    val margin = coarseSeed.margin
    val marginAccepted =
        allowAmbiguousMargin || margin >= DELAY_ONLY_MIN_MARGIN
    val canUseStableMarginOverride =
        allowStableSegmentMarginOverride &&
            !allowAmbiguousMargin &&
            margin >= DELAY_ONLY_STABLE_OVERRIDE_MIN_MARGIN
    if (!marginAccepted && !canUseStableMarginOverride) return null

    val referenceFine = referenceActivity.fine
    val targetFine = targetActivity.fine
    val best = coarseSeed.fine
        ?: fineActivitySearch(
            referenceFine = referenceFine,
            targetFine = targetFine,
            scale = 1.0,
            coarseInterceptMs = coarse.interceptMs,
            tieStartMs = coarseSeed.tieStartMs,
            tieEndMs = coarseSeed.tieEndMs,
            referenceStarts = referenceActivity.starts,
            targetStarts = targetActivity.starts,
            cancellationCheck = cancellationCheck,
        )?.also { coarseSeed.cachedFine = it }
        ?: coarse

    if (best.score < DELAY_ONLY_MIN_SCORE) return null
    if (maxAbsOffsetMs.isFinite() && abs(best.interceptMs).toDouble() > maxAbsOffsetMs) {
        return null
    }

    val globalOffsetBins =
        (best.interceptMs.toDouble() / ACTIVITY_FINE_BIN_MS.toDouble()).roundToInt()
    val localRadiusBins =
        (DELAY_ONLY_SEGMENT_SEARCH_RADIUS_MS / ACTIVITY_FINE_BIN_MS).toInt()
    val maxDeltaBins =
        (DELAY_ONLY_MAX_SEGMENT_OFFSET_DELTA_MS / ACTIVITY_FINE_BIN_MS).toInt()

    var availableSegments = 0
    var passedSegments = 0
    for (segment in 0..2) {
        cancellationCheck?.invoke()
        if (allowAmbiguousMargin) {
            val targetCoverage = targetActivityCoverageAtOffsetSegment(
                reference = referenceFine,
                target = targetFine,
                offsetBins = globalOffsetBins,
                segment = segment,
            ) ?: continue
            availableSegments++
            if (targetCoverage >= DELAY_ONLY_MIN_SEGMENT_SCORE) passedSegments++
            continue
        }

        val segmentScores = DoubleArray(2 * localRadiusBins + 1) { Double.NaN }
        var segmentBestScore = Double.NEGATIVE_INFINITY
        for (delta in -localRadiusBins..localRadiusBins) {
            val score = scoreActivityOffsetSegment(
                reference = referenceFine,
                target = targetFine,
                offsetBins = globalOffsetBins + delta,
                segment = segment,
            ) ?: continue
            segmentScores[delta + localRadiusBins] = score
            if (score > segmentBestScore) segmentBestScore = score
        }
        if (segmentBestScore == Double.NEGATIVE_INFINITY) continue

        // Among delays that tie with this section's best, the one closest to the global
        // delay decides: a tie is agreement, not drift.
        var segmentBestOffsetBins = globalOffsetBins
        var closestDistance = Int.MAX_VALUE
        for (delta in -localRadiusBins..localRadiusBins) {
            val score = segmentScores[delta + localRadiusBins]
            if (score.isNaN() || score < segmentBestScore - ACTIVITY_TIE_SCORE_EPSILON) continue
            if (abs(delta) < closestDistance) {
                closestDistance = abs(delta)
                segmentBestOffsetBins = globalOffsetBins + delta
            }
        }
        availableSegments++
        if (
            segmentBestScore >= DELAY_ONLY_MIN_SEGMENT_SCORE &&
            abs(segmentBestOffsetBins - globalOffsetBins) <= maxDeltaBins
        ) {
            passedSegments++
        }
    }

    val requiredSegments = if (targetSize < SMALL_SAMPLE_CUE_LIMIT) 2 else 3
    if (availableSegments < requiredSegments || passedSegments < requiredSegments) return null

    return AutoSyncDelayOnlyAlignment(
        offsetMs = best.interceptMs.toDouble(),
        score = best.score,
        margin = margin,
        segmentsPassed = passedSegments,
        stableSegmentMarginOverride = !marginAccepted && canUseStableMarginOverride,
    )
}
internal fun AutoSyncTimelineRetimer.buildUniformDelayCues(
    target: List<SubtitleSyncCue>,
    offsetMs: Long,
): List<AutoSyncRetimedCue> = target.map { cue ->
    val start = (cue.startTimeMs + offsetMs).coerceAtLeast(0L)
    val end = (cue.endTimeMs + offsetMs).coerceAtLeast(start + 1L)
    AutoSyncRetimedCue(
        originalStartTimeMs = cue.startTimeMs,
        originalEndTimeMs = cue.endTimeMs,
        startTimeMs = start,
        endTimeMs = end,
    )
}
internal fun AutoSyncTimelineRetimer.medianOf(values: DoubleArray, count: Int = values.size): Double {
    values.sort(0, count)
    return if ((count and 1) == 1) values[count / 2] else (values[count / 2 - 1] + values[count / 2]) * 0.5
}
internal fun AutoSyncTimelineRetimer.medianOf(values: LongArray, count: Int = values.size): Double {
    values.sort(0, count)
    return if ((count and 1) == 1) values[count / 2].toDouble() else (values[count / 2 - 1] + values[count / 2]) * 0.5
}
/**
 * Snaps a validated delay-only offset from the 100 ms fine-activity bin grid (and any
 * estimated-end plateau bias) to the exact median matched cue-start offset.
 */
internal fun AutoSyncTimelineRetimer.refineValidatedDelayOffset(
    reference: List<SubtitleSyncCue>,
    target: List<SubtitleSyncCue>,
    groups: List<AutoSyncCueGroup>,
    currentOffsetMs: Double,
): Double {
    if (groups.size < DELAY_REFINEMENT_MIN_GROUPS) return currentOffsetMs
    val oneToOneCount = groups.count { it.referenceCount == 1 && it.targetCount == 1 }
    val useOnlyOneToOne = oneToOneCount >= DELAY_REFINEMENT_MIN_GROUPS
    val diffs = DoubleArray(if (useOnlyOneToOne) oneToOneCount else groups.size)
    var outIdx = 0
    for (g in groups) {
        if (useOnlyOneToOne && (g.referenceCount != 1 || g.targetCount != 1)) continue
        diffs[outIdx++] = (reference[g.referenceStartIndex].startTimeMs - target[g.targetStartIndex].startTimeMs).toDouble()
    }
    val median = medianOf(diffs, outIdx)
    return if (median.isFinite() && abs(median - currentOffsetMs) <= DELAY_REFINEMENT_MAX_DELTA_MS) median else currentOffsetMs
}
/**
 * Robust outer-tertile paired slope and median intercept estimator from matched DP groups.
 * Used once when coarse scale discovery leaves noticeable affine residual.
 */
internal fun AutoSyncTimelineRetimer.estimateRefinedAffineTransform(
    reference: List<SubtitleSyncCue>,
    target: List<SubtitleSyncCue>,
    groups: List<AutoSyncCueGroup>,
): Pair<Double, Double>? {
    val oneToOne = groups.filter { it.referenceCount == 1 && it.targetCount == 1 }
    val selected = if (oneToOne.size >= 24) oneToOne else groups
    val n = selected.size
    if (n < 18) return null
    val third = n / 3
    val slopes = DoubleArray(third)
    var slopeCount = 0
    for (k in 0 until third) {
        val lowGroup = selected[k]
        val highGroup = selected[n - third + k]
        val dt = (target[highGroup.targetStartIndex].startTimeMs - target[lowGroup.targetStartIndex].startTimeMs).toDouble()
        if (dt < 60_000.0) continue
        val slope = (reference[highGroup.referenceStartIndex].startTimeMs - reference[lowGroup.referenceStartIndex].startTimeMs).toDouble() / dt
        if (slope.isFinite() && slope in ACTIVITY_MIN_SCALE..ACTIVITY_MAX_SCALE) slopes[slopeCount++] = slope
    }
    if (slopeCount < 6) return null
    val refinedScale = medianOf(slopes, slopeCount)
    val intercepts = DoubleArray(n) { i ->
        val g = selected[i]
        reference[g.referenceStartIndex].startTimeMs.toDouble() - target[g.targetStartIndex].startTimeMs.toDouble() * refinedScale
    }
    val refinedIntercept = medianOf(intercepts, n)
    return if (refinedScale.isFinite() && refinedIntercept.isFinite()) refinedScale to refinedIntercept else null
}
internal fun AutoSyncTimelineRetimer.canTryWideOffsetFallback(
    referenceCoarse: ActivityTimeline,
    targetCoarse: ActivityTimeline,
): Boolean {
    val referenceSpanBins = referenceCoarse.lastActive - referenceCoarse.firstActive
    val targetSpanBins = targetCoarse.lastActive - targetCoarse.firstActive
    // Skip if already widened for a partial target (CD1/CD2).
    if (targetSpanBins < referenceSpanBins * PARTIAL_TARGET_SPAN_RATIO) return false
    val referenceSpanMs = referenceSpanBins.toLong() * ACTIVITY_COARSE_BIN_MS
    return referenceSpanMs >= ACTIVITY_WIDE_MAX_OFFSET_MS
}
/**
 * Fast stride-2 (1,000 ms) probe over only the outer ±180s..±600s wings across three
 * representative scales (1.0, PAL->NTSC, NTSC->PAL, already cached on [targetActivity]).
 * Avoids paying a full 7-scale ±600s scan on every unrelated subtitle during multi-candidate
 * searches while still triggering the exact full wide search for every genuine recap offset.
 */
internal fun AutoSyncTimelineRetimer.hasWideOuterWingCandidate(
    referenceCoarse: ActivityTimeline,
    targetActivity: PreparedActivity,
    target: List<SubtitleSyncCue>,
    requiredScore: Double,
    innerBestScore: Double,
    cancellationCheck: (() -> Unit)?,
): Boolean {
    val innerBins = (ACTIVITY_MAX_OFFSET_MS / ACTIVITY_COARSE_BIN_MS).toInt()
    val outerBins = (ACTIVITY_WIDE_MAX_OFFSET_MS / ACTIVITY_COARSE_BIN_MS).toInt()
    // An outer-wing candidate can only pass margin against the already-evaluated ±180s
    // corridor if it beats both the required score (allowing slight stride-2 attenuation)
    // and the ±180s noise floor by at least ACTIVITY_MIN_MARGIN.
    val triggerScore = max(requiredScore - 0.05, innerBestScore + ACTIVITY_MIN_MARGIN)
    for (scale in WIDE_PROBE_SCALES) {
        cancellationCheck?.invoke()
        val targetCoarse = if (scale == 1.0) {
            targetActivity.coarse
        } else {
            targetActivity.scaledCoarse(scale, target) ?: continue
        }
        var offset = -outerBins
        while (offset < -innerBins) {
            val score = scoreActivityOffset(referenceCoarse, targetCoarse, offset)
            if (score != null && score >= triggerScore) return true
            offset += 2
        }
        offset = innerBins + 2
        while (offset <= outerBins) {
            val score = scoreActivityOffset(referenceCoarse, targetCoarse, offset)
            if (score != null && score >= triggerScore) return true
            offset += 2
        }
    }
    return false
}
