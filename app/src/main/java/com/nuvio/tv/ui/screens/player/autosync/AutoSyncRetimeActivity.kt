package com.nuvio.tv.ui.screens.player.autosync

import com.nuvio.tv.ui.screens.player.SubtitleSyncCue
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import com.nuvio.tv.ui.screens.player.autosync.AutoSyncTimelineRetimer.ActivityAlignment
import com.nuvio.tv.ui.screens.player.autosync.AutoSyncTimelineRetimer.ActivityCandidate
import com.nuvio.tv.ui.screens.player.autosync.AutoSyncTimelineRetimer.ActivityTimeline
import com.nuvio.tv.ui.screens.player.autosync.AutoSyncTimelineRetimer.DelayOnlySearchEvidence
import com.nuvio.tv.ui.screens.player.autosync.AutoSyncTimelineRetimer.PreparedActivity

internal fun AutoSyncTimelineRetimer.targetActivityCoverageAtOffsetSegment(
    reference: ActivityTimeline,
    target: ActivityTimeline,
    offsetBins: Int,
    segment: Int,
): Double? = scoreOrCoverageActivityOffsetSegment(reference, target, offsetBins, segment, coverageOnly = true)
internal fun AutoSyncTimelineRetimer.scoreActivityOffsetSegment(
    reference: ActivityTimeline,
    target: ActivityTimeline,
    offsetBins: Int,
    segment: Int,
): Double? = scoreOrCoverageActivityOffsetSegment(reference, target, offsetBins, segment, coverageOnly = false)
internal fun AutoSyncTimelineRetimer.scoreOrCoverageActivityOffsetSegment(
    reference: ActivityTimeline,
    target: ActivityTimeline,
    offsetBins: Int,
    segment: Int,
    coverageOnly: Boolean,
): Double? {
    if (segment !in 0..2) return null
    val activeSpan = target.lastActive - target.firstActive + 1
    if (activeSpan <= 0) return null
    val segmentStart = target.firstActive + activeSpan * segment / 3
    val segmentEnd = if (segment == 2) target.lastActive else target.firstActive + activeSpan * (segment + 1) / 3 - 1
    if (segmentEnd < segmentStart) return null
    val visibleTarget = target.prefixCount(segmentEnd + 1) - target.prefixCount(segmentStart)
    if (visibleTarget <= 0) return null
    val intersection = countShiftedActivityIntersection(reference, target, offsetBins, segmentStart, segmentEnd)
    val precision = intersection.toDouble() / visibleTarget.toDouble()
    if (coverageOnly) return precision

    val refWinStart = max(0, segmentStart + offsetBins)
    val refWinEnd = min(reference.lastIndex, segmentEnd + offsetBins)
    if (refWinEnd < refWinStart) return null
    val refInWindow = reference.prefixCount(refWinEnd + 1) - reference.prefixCount(refWinStart)
    if (refInWindow <= 0) return null
    return precision * 0.72 + (intersection.toDouble() / refInWindow.toDouble()) * 0.28
}
internal fun AutoSyncTimelineRetimer.discoverActivityAlignment(
    reference: List<SubtitleSyncCue>,
    target: List<SubtitleSyncCue>,
    referenceActivity: PreparedActivity,
    targetActivity: PreparedActivity,
    precomputedUnitEvidence: DelayOnlySearchEvidence? = null,
    maxOffsetMs: Long = ACTIVITY_MAX_OFFSET_MS,
    cancellationCheck: (() -> Unit)? = null,
): ActivityAlignment? {
    if (reference.size < MIN_CUES || target.size < MIN_CUES) return null

    val referenceCoarse = referenceActivity.coarse
    val scales = activityScaleCandidates(reference, target)
    val scaleCount = scales.size
    val scoresPerScale = arrayOfNulls<DoubleArray>(scaleCount)
    val firstOffsetPerScale = IntArray(scaleCount)

    var bestScaleIndex = -1
    var bestOffsetIndex = -1
    var bestScore = Double.NEGATIVE_INFINITY
    var unitScaleIndex = -1
    var unitBestOffsetIndex = -1
    var unitBestScore = Double.NEGATIVE_INFINITY

    for (scaleIdx in 0 until scaleCount) {
        cancellationCheck?.invoke()
        val scale = scales[scaleIdx]

        if (scale == 1.0) {
            unitScaleIndex = scaleIdx
            if (precomputedUnitEvidence != null) {
                val scores = precomputedUnitEvidence.coarseScores
                scoresPerScale[scaleIdx] = scores
                firstOffsetPerScale[scaleIdx] = precomputedUnitEvidence.firstOffsetBins
                for (i in scores.indices) {
                    val score = scores[i]
                    if (score.isNaN()) continue
                    if (score > unitBestScore) {
                        unitBestScore = score
                        unitBestOffsetIndex = i
                    }
                    if (score > bestScore) {
                        bestScore = score
                        bestScaleIndex = scaleIdx
                        bestOffsetIndex = i
                    }
                }
                continue
            }
        }

        val targetCoarse = if (scale == 1.0) {
            targetActivity.coarse
        } else {
            targetActivity.scaledCoarse(scale, target) ?: continue
        }
        val offsetRange = coarseOffsetRange(referenceCoarse, targetCoarse, maxOffsetMs)
        val firstOffset = offsetRange.first
        val count = offsetRange.last - firstOffset + 1
        val scores = DoubleArray(count) { Double.NaN }
        scoresPerScale[scaleIdx] = scores
        firstOffsetPerScale[scaleIdx] = firstOffset

        val scaleBestIdx = scoreCoarseRangeInto(
            reference = referenceCoarse,
            target = targetCoarse,
            firstOffset = firstOffset,
            scores = scores,
            cancellationCheck = cancellationCheck,
        )
        if (scaleBestIdx >= 0) {
            val scaleBestScore = scores[scaleBestIdx]
            if (scale == 1.0 && scaleBestScore > unitBestScore) {
                unitBestScore = scaleBestScore
                unitBestOffsetIndex = scaleBestIdx
            }
            if (scaleBestScore > bestScore) {
                bestScore = scaleBestScore
                bestScaleIndex = scaleIdx
                bestOffsetIndex = scaleBestIdx
            }
        }
    }

    if (bestScaleIndex < 0) return null
    val bestScale = scales[bestScaleIndex]
    val bestInterceptMs =
        (firstOffsetPerScale[bestScaleIndex] + bestOffsetIndex).toLong() * ACTIVITY_COARSE_BIN_MS
    val coarseBest = ActivityCandidate(
        scale = bestScale,
        interceptMs = bestInterceptMs,
        score = bestScore,
    )

    val targetEndMs = target.maxOf { it.endTimeMs }.toDouble()
    val bestEndPos = targetEndMs * bestScale + bestInterceptMs
    var secondScore = 0.0
    var hasSecond = false
    for (scaleIdx in 0 until scaleCount) {
        val scores = scoresPerScale[scaleIdx] ?: continue
        val scale = scales[scaleIdx]
        val firstOffset = firstOffsetPerScale[scaleIdx]
        val scaledEnd = targetEndMs * scale
        for (i in scores.indices) {
            if (scaleIdx == bestScaleIndex && i == bestOffsetIndex) continue
            val score = scores[i]
            if (score.isNaN()) continue
            if (hasSecond && score <= secondScore) continue
            val interceptMs = (firstOffset + i).toLong() * ACTIVITY_COARSE_BIN_MS
            val startDiff = abs(bestInterceptMs - interceptMs).toDouble()
            val endDiff = abs(bestEndPos - (scaledEnd + interceptMs))
            if (max(startDiff, endDiff) >= ACTIVITY_DISTINCT_TRANSFORM_MS) {
                secondScore = score
                hasSecond = true
            }
        }
    }
    val margin = bestScore - if (hasSecond) secondScore else 0.0

    val referenceFine = referenceActivity.fine
    val targetFine = if (bestScale == 1.0) {
        targetActivity.fine
    } else {
        buildActivityTimeline(target, bestScale, ACTIVITY_FINE_BIN_MS)
            ?: return null
    }

    // Compute contiguous coarse tie run directly from scoresPerScale[bestScaleIndex].
    val (tieStartMs, tieEndMs) = findCoarseTieRangeMs(
        scores = scoresPerScale[bestScaleIndex]!!,
        firstOffsetBins = firstOffsetPerScale[bestScaleIndex],
        bestIndex = bestOffsetIndex,
        bestScore = bestScore,
    )

    val reusedPrecomputedFine =
        if (
            bestScale == 1.0 &&
            precomputedUnitEvidence != null &&
            precomputedUnitEvidence.seed.coarse.interceptMs == bestInterceptMs &&
            precomputedUnitEvidence.seed.tieStartMs == tieStartMs &&
            precomputedUnitEvidence.seed.tieEndMs == tieEndMs
        ) {
            precomputedUnitEvidence.seed.fine
        } else {
            null
        }

    val fineBest = reusedPrecomputedFine ?: fineActivitySearch(
        referenceFine = referenceFine,
        targetFine = targetFine,
        scale = bestScale,
        coarseInterceptMs = bestInterceptMs,
        tieStartMs = tieStartMs,
        tieEndMs = tieEndMs,
        referenceStarts = referenceActivity.starts,
        targetStarts = targetActivity.starts,
        cancellationCheck = cancellationCheck,
    )

    val best = fineBest ?: coarseBest
    val unitSeed = precomputedUnitEvidence?.seed?.let { seed ->
        if (bestScale == 1.0) {
            if (seed.fine == null && fineBest != null) seed.copy(fine = fineBest) else seed
        } else {
            seed.copy(fine = null)
        }
    } ?: if (unitScaleIndex >= 0 && unitBestOffsetIndex >= 0) {
        val uScores = scoresPerScale[unitScaleIndex]!!
        val uSeed = buildDelayOnlySearchSeedFromScores(
            scores = uScores,
            firstOffsetBins = firstOffsetPerScale[unitScaleIndex],
            bestIndex = unitBestOffsetIndex,
            bestScore = unitBestScore,
        )
        if (bestScale == 1.0) uSeed.copy(fine = fineBest) else uSeed
    } else {
        null
    }

    return ActivityAlignment(
        scale = best.scale,
        interceptMs = best.interceptMs.toDouble(),
        score = best.score,
        margin = margin,
        delayOnlySeed = unitSeed,
    )
}
/**
 * Fine search over the coarse tie run widened by [ACTIVITY_FINE_RADIUS_MS] (capped at
 * [ACTIVITY_TIE_MAX_SPREAD_MS] from [coarseInterceptMs]). The best overlap wins; delays that
 * tie on overlap are separated by how many subtitle lines start with a reference line.
 */
internal fun AutoSyncTimelineRetimer.fineActivitySearch(
    referenceFine: ActivityTimeline,
    targetFine: ActivityTimeline,
    scale: Double,
    coarseInterceptMs: Long,
    tieStartMs: Long,
    tieEndMs: Long,
    referenceStarts: LongArray,
    targetStarts: LongArray,
    cancellationCheck: (() -> Unit)?,
): ActivityCandidate? {
    val fromMs = max(
        tieStartMs - ACTIVITY_FINE_RADIUS_MS,
        coarseInterceptMs - ACTIVITY_TIE_MAX_SPREAD_MS,
    )
    val toMs = min(
        tieEndMs + ACTIVITY_FINE_RADIUS_MS,
        coarseInterceptMs + ACTIVITY_TIE_MAX_SPREAD_MS,
    )
    val scored = ArrayList<ActivityCandidate>()
    var offsetMs = fromMs
    while (offsetMs <= toMs) {
        cancellationCheck?.invoke()
        val offsetBins = (offsetMs.toDouble() / ACTIVITY_FINE_BIN_MS.toDouble()).roundToInt()
        val score = scoreActivityOffset(referenceFine, targetFine, offsetBins)
        if (score != null) {
            scored += ActivityCandidate(
                scale = scale,
                interceptMs = offsetBins * ACTIVITY_FINE_BIN_MS,
                score = score,
            )
        }
        offsetMs += ACTIVITY_FINE_BIN_MS
    }
    // First highest score, as before, unless other delays tie with it.
    var best: ActivityCandidate? = null
    for (candidate in scored) {
        if (best == null || candidate.score > best.score) best = candidate
    }
    best ?: return null
    if (referenceStarts.isEmpty() || targetStarts.isEmpty()) return best
    val tied = scored.filter { it.score >= best.score - ACTIVITY_TIE_SCORE_EPSILON }
    if (tied.size < 2) return best
    var chosen = best
    var chosenAgreement = startAgreement(referenceStarts, targetStarts, scale, best.interceptMs)
    for (candidate in tied) {
        if (candidate === best) continue
        val agreement =
            startAgreement(referenceStarts, targetStarts, scale, candidate.interceptMs)
        if (agreement > chosenAgreement) {
            chosen = candidate
            chosenAgreement = agreement
        }
    }
    return chosen
}
/**
 * How well [targetStarts] land on reference starts: each start within
 * [START_AGREEMENT_TOLERANCE_MS] of one counts, closer ones more, averaged over all starts.
 */
internal fun AutoSyncTimelineRetimer.startAgreement(
    referenceStarts: LongArray,
    targetStarts: LongArray,
    scale: Double,
    interceptMs: Long,
): Double {
    var agreement = 0.0
    var low = 0
    val refSize = referenceStarts.size
    val invTolerance = 1.0 / (START_AGREEMENT_TOLERANCE_MS + 1).toDouble()
    for (i in targetStarts.indices) {
        val mapped = (targetStarts[i] * scale).roundToLong() + interceptMs
        while (low < refSize && referenceStarts[low] < mapped) {
            low++
        }
        var nearest = Long.MAX_VALUE
        if (low < refSize) {
            nearest = referenceStarts[low] - mapped
        }
        if (low > 0) {
            val leftDist = mapped - referenceStarts[low - 1]
            if (leftDist < nearest) nearest = leftDist
        }
        if (nearest <= START_AGREEMENT_TOLERANCE_MS) {
            agreement += 1.0 - nearest.toDouble() * invTolerance
        }
    }
    return agreement / targetStarts.size.toDouble()
}
internal fun AutoSyncTimelineRetimer.buildActivityTimeline(
    cues: List<SubtitleSyncCue>,
    scale: Double,
    binMs: Long,
): ActivityTimeline? {
    if (!scale.isFinite() || scale !in ACTIVITY_MIN_SCALE..ACTIVITY_MAX_SCALE) return null
    if (cues.isEmpty() || binMs <= 0L) return null

    val isUnitScale = scale == 1.0
    var maxEndMs = 0L
    for (i in cues.indices) {
        val cue = cues[i]
        val safeStart = cue.startTimeMs.coerceAtLeast(0L)
        val safeEnd = cue.endTimeMs
            .coerceAtLeast(safeStart + 1L)
            .coerceAtMost(safeStart + ACTIVITY_MAX_CUE_DURATION_MS)
        val end = if (isUnitScale) {
            safeEnd
        } else {
            val start = (safeStart * scale).roundToLong().coerceAtLeast(0L)
            (safeEnd * scale).roundToLong().coerceAtLeast(start + 1L)
        }
        if (end > ACTIVITY_MAX_TIMELINE_MS) return null
        if (end > maxEndMs) maxEndMs = end
    }

    val binCount = max(1, ((maxEndMs + binMs) / binMs).toInt())
    val wordCount = (binCount + 63) ushr 6
    val packed = LongArray(wordCount)
    val lastBin = binCount - 1

    for (i in cues.indices) {
        val cue = cues[i]
        val safeStart = cue.startTimeMs.coerceAtLeast(0L)
        val safeEnd = cue.endTimeMs
            .coerceAtLeast(safeStart + 1L)
            .coerceAtMost(safeStart + ACTIVITY_MAX_CUE_DURATION_MS)
        val start: Long
        val end: Long
        if (isUnitScale) {
            start = safeStart
            end = safeEnd
        } else {
            start = (safeStart * scale).roundToLong().coerceAtLeast(0L)
            end = (safeEnd * scale).roundToLong().coerceAtLeast(start + 1L)
        }
        val first = (start / binMs).toInt().coerceIn(0, lastBin)
        val lastExclusive = ((end + binMs - 1L) / binMs).toInt().coerceIn(first + 1, binCount)
        val lastInclusive = lastExclusive - 1
        val firstWord = first ushr 6
        val lastWord = lastInclusive ushr 6
        if (firstWord == lastWord) {
            val lower = -1L shl (first and 63)
            val upperBit = lastInclusive and 63
            val upper = if (upperBit == 63) -1L else (1L shl (upperBit + 1)) - 1L
            packed[firstWord] = packed[firstWord] or (lower and upper)
        } else {
            packed[firstWord] = packed[firstWord] or (-1L shl (first and 63))
            for (w in firstWord + 1 until lastWord) {
                packed[w] = -1L
            }
            val upperBit = lastInclusive and 63
            val upper = if (upperBit == 63) -1L else (1L shl (upperBit + 1)) - 1L
            packed[lastWord] = packed[lastWord] or upper
        }
    }

    val wordPrefix = IntArray(wordCount + 1)
    var activeCount = 0
    var firstActive = -1
    var lastActive = -1
    for (w in 0 until wordCount) {
        val word = packed[w]
        if (word != 0L) {
            if (firstActive < 0) {
                firstActive = (w shl 6) + word.countTrailingZeroBits()
            }
            lastActive = (w shl 6) + (63 - word.countLeadingZeroBits())
            activeCount += word.countOneBits()
        }
        wordPrefix[w + 1] = activeCount
    }
    if (activeCount == 0) return null

    return ActivityTimeline(
        binCount = binCount,
        packed = packed,
        wordPrefix = wordPrefix,
        activeCount = activeCount,
        firstActive = firstActive,
        lastActive = lastActive,
    )
}
internal fun AutoSyncTimelineRetimer.countShiftedActivityIntersection(
    reference: ActivityTimeline,
    target: ActivityTimeline,
    offsetBins: Int,
    sourceStart: Int,
    sourceEnd: Int,
): Int {
    val clampedStart = max(
        max(sourceStart, target.firstActive),
        reference.firstActive - offsetBins,
    )
    val clampedEnd = min(
        min(sourceEnd, target.lastActive),
        reference.lastActive - offsetBins,
    )
    if (clampedEnd < clampedStart) return 0

    val firstWord = clampedStart ushr 6
    val lastWord = clampedEnd ushr 6
    val tPacked = target.packed
    val rPacked = reference.packed
    val wordShift = offsetBins shr 6
    val bitOffset = offsetBins and 63

    if (firstWord == lastWord) {
        val aligned = packedActivityWindow(rPacked, (firstWord shl 6) + offsetBins)
        val mask = activityRangeMask(clampedStart and 63, clampedEnd and 63)
        return (tPacked[firstWord] and aligned and mask).countOneBits()
    }

    val firstMask = -1L shl (clampedStart and 63)
    val lastBit = clampedEnd and 63
    val lastMask = if (lastBit == 63) -1L else (1L shl (lastBit + 1)) - 1L

    if (bitOffset == 0) {
        var intersection =
            (tPacked[firstWord] and rPacked[firstWord + wordShift] and firstMask).countOneBits()
        var w = firstWord + 1
        var rIdx = w + wordShift
        while (w < lastWord) {
            intersection += (tPacked[w] and rPacked[rIdx]).countOneBits()
            w++
            rIdx++
        }
        intersection +=
            (tPacked[lastWord] and rPacked[lastWord + wordShift] and lastMask).countOneBits()
        return intersection
    }

    val invBitOffset = 64 - bitOffset
    var intersection = (
        tPacked[firstWord] and
            packedActivityWindow(rPacked, (firstWord shl 6) + offsetBins) and
            firstMask
        ).countOneBits()

    val interiorStart = firstWord + 1
    if (interiorStart < lastWord) {
        var rIdx = interiorStart + wordShift
        var prev = rPacked[rIdx]
        var w = interiorStart
        while (w < lastWord) {
            val next = rPacked[++rIdx]
            val aligned = (prev ushr bitOffset) or (next shl invBitOffset)
            intersection += (tPacked[w] and aligned).countOneBits()
            prev = next
            w++
        }
    }

    intersection += (
        tPacked[lastWord] and
            packedActivityWindow(rPacked, (lastWord shl 6) + offsetBins) and
            lastMask
        ).countOneBits()
    return intersection
}
internal fun AutoSyncTimelineRetimer.packedActivityWindow(
    packed: LongArray,
    startBit: Int,
): Long {
    val wordIndex = startBit shr 6
    val bitOffset = startBit and 63
    val low = if (wordIndex in packed.indices) packed[wordIndex] else 0L
    if (bitOffset == 0) return low

    val highIndex = wordIndex + 1
    val high = if (highIndex in packed.indices) packed[highIndex] else 0L
    return (low ushr bitOffset) or (high shl (64 - bitOffset))
}
internal fun AutoSyncTimelineRetimer.activityRangeMask(
    firstBit: Int,
    lastBit: Int,
): Long {
    val lower = -1L shl firstBit
    val upper = if (lastBit == 63) -1L else (1L shl (lastBit + 1)) - 1L
    return lower and upper
}
internal fun AutoSyncTimelineRetimer.scoreActivityOffset(
    reference: ActivityTimeline,
    target: ActivityTimeline,
    offsetBins: Int,
): Double? {
    val sourceStart = max(0, -offsetBins)
    val sourceEnd = min(target.lastIndex, reference.lastIndex - offsetBins)
    if (sourceEnd < sourceStart) return null
    val fullTargetVisible =
        sourceStart <= target.firstActive && sourceEnd >= target.lastActive
    val visibleTarget = if (fullTargetVisible) {
        target.activeCount
    } else {
        target.prefixCount(sourceEnd + 1) - target.prefixCount(sourceStart)
    }
    if (visibleTarget <= 0) return null

    val intersection = countShiftedActivityIntersection(
        reference = reference,
        target = target,
        offsetBins = offsetBins,
        sourceStart = sourceStart,
        sourceEnd = sourceEnd,
    )

    val referenceWindowStart = max(0, target.firstActive + offsetBins)
    val referenceWindowEnd = min(reference.lastIndex, target.lastActive + offsetBins)
    if (referenceWindowEnd < referenceWindowStart) return null
    val referenceInWindow =
        reference.prefixCount(referenceWindowEnd + 1) - reference.prefixCount(referenceWindowStart)
    if (referenceInWindow <= 0) return null

    val precision = intersection.toDouble() / visibleTarget.toDouble()
    val recall = intersection.toDouble() / referenceInWindow.toDouble()
    val baseScore = precision * 0.72 + recall * 0.28
    if (fullTargetVisible) return baseScore
    val visibility = visibleTarget.toDouble() / target.activeCount.toDouble()
    return baseScore * (0.85 + 0.15 * visibility.coerceIn(0.0, 1.0))
}
internal fun AutoSyncTimelineRetimer.activityScaleCandidates(
    reference: List<SubtitleSyncCue>,
    target: List<SubtitleSyncCue>,
): List<Double> {
    val candidates = mutableListOf(
        1.0,
        25.0 / 23.976,
        23.976 / 25.0,
        25.0 / 24.0,
        24.0 / 25.0,
        24.0 / 23.976,
        23.976 / 24.0,
    )
    val referenceSpan = reference.last().startTimeMs - reference.first().startTimeMs
    val targetSpan = target.last().startTimeMs - target.first().startTimeMs
    if (referenceSpan > 0L && targetSpan > 0L) {
        val spanRatio = referenceSpan.toDouble() / targetSpan.toDouble()
        if (spanRatio in ACTIVITY_MIN_SCALE..ACTIVITY_MAX_SCALE) candidates += spanRatio
    }
    // Trimmed p10..p90 span ratio is immune to extra intro recaps or outro credits.
    // Only add it when genuinely distinct from standard scales so a near-duplicate slope
    // cannot cannibalize margin on long 2.5–3h movies.
    if (reference.size >= 20 && target.size >= 20) {
        val refTrimSpan =
            reference[reference.size * 9 / 10].startTimeMs -
                reference[reference.size / 10].startTimeMs
        val tgtTrimSpan =
            target[target.size * 9 / 10].startTimeMs -
                target[target.size / 10].startTimeMs
        if (refTrimSpan > 0L && tgtTrimSpan > 0L) {
            val trimRatio = refTrimSpan.toDouble() / tgtTrimSpan.toDouble()
            if (
                trimRatio in ACTIVITY_MIN_SCALE..ACTIVITY_MAX_SCALE &&
                candidates.none { abs(it - trimRatio) < 0.0012 }
            ) {
                candidates += trimRatio
            }
        }
    }

    val unique = mutableListOf<Double>()
    candidates
        .filter { it.isFinite() && it in ACTIVITY_MIN_SCALE..ACTIVITY_MAX_SCALE }
        .sorted()
        .forEach { candidate ->
            if (unique.none { abs(it - candidate) < ACTIVITY_SCALE_DEDUP }) unique += candidate
        }
    return unique
}
/**
 * Coarse offsets searched for one pair: ±[ACTIVITY_MAX_OFFSET_MS] normally, widened to every
 * placement inside the reference when the target covers only part of it (CD1/CD2 subtitles).
 */
internal fun AutoSyncTimelineRetimer.coarseOffsetRange(
    reference: ActivityTimeline,
    target: ActivityTimeline,
    maxOffsetMs: Long = ACTIVITY_MAX_OFFSET_MS,
): IntRange {
    val baseBins = (maxOffsetMs / ACTIVITY_COARSE_BIN_MS).toInt()
    val referenceSpan = reference.lastActive - reference.firstActive
    val targetSpan = target.lastActive - target.firstActive
    if (targetSpan >= referenceSpan * PARTIAL_TARGET_SPAN_RATIO) return -baseBins..baseBins

    return min(-baseBins, reference.firstActive - target.firstActive - baseBins)..
        max(baseBins, reference.lastActive - target.lastActive + baseBins)
}
internal fun AutoSyncTimelineRetimer.referenceCoverageSegmentsPassed(
    result: AutoSyncTimelineRetimeResult,
    referenceSize: Int,
): Int = computeCoverageSegmentsPassed(
    result = result,
    size = referenceSize,
    useReference = true,
    minCoverage = REF_COVERAGE_SEGMENT_MIN_COVERAGE,
    maxAvgCost = REF_COVERAGE_SEGMENT_MAX_AVERAGE_COST,
)
internal fun AutoSyncTimelineRetimer.coverageSegmentsPassed(
    result: AutoSyncTimelineRetimeResult,
    targetSize: Int,
): Int = computeCoverageSegmentsPassed(
    result = result,
    size = targetSize,
    useReference = false,
    minCoverage = COVERAGE_SEGMENT_MIN_COVERAGE,
    maxAvgCost = COVERAGE_SEGMENT_MAX_AVERAGE_COST,
)
internal fun AutoSyncTimelineRetimer.computeCoverageSegmentsPassed(
    result: AutoSyncTimelineRetimeResult,
    size: Int,
    useReference: Boolean,
    minCoverage: Double,
    maxAvgCost: Double,
): Int {
    if (size < MIN_CUES || result.groups.isEmpty()) return 0
    val matched = BooleanArray(size)
    val costSums = DoubleArray(3)
    val costCounts = IntArray(3)
    for (group in result.groups) {
        val gStart = if (useReference) group.referenceStartIndex else group.targetStartIndex
        val gCount = if (useReference) group.referenceCount else group.targetCount
        val gEnd = (gStart + gCount).coerceAtMost(size)
        for (index in gStart until gEnd) matched[index] = true
        val segment = (((gStart + (gCount - 1) / 2).toLong() * 3L) / size.coerceAtLeast(1)).toInt().coerceIn(0, 2)
        costSums[segment] += group.cost
        costCounts[segment]++
    }
    var passed = 0
    for (segment in 0..2) {
        val start = segment * size / 3
        val end = if (segment == 2) size else (segment + 1) * size / 3
        val length = (end - start).coerceAtLeast(1)
        var matchedCount = 0
        for (index in start until end) if (matched[index]) matchedCount++
        val count = costCounts[segment]
        val avgCost = if (count == 0) Double.POSITIVE_INFINITY else costSums[segment] / count.toDouble()
        if (
            matchedCount.toDouble() / length >= minCoverage &&
            avgCost <= maxAvgCost &&
            count >= min(COVERAGE_SEGMENT_MIN_GROUPS, length)
        ) {
            passed++
        }
    }
    return passed
}
internal fun AutoSyncTimelineRetimer.structuralGroupRatio(
    result: AutoSyncTimelineRetimeResult,
    referenceSize: Int,
    targetSize: Int,
): Double {
    if (result.groups.isEmpty()) return 0.0

    var compatible =
        result.oneToOneGroups +
            result.oneToTwoGroups +
            result.twoToOneGroups +
            result.twoToTwoGroups

    val enoughTimelineCoverage =
        result.targetCoverage >= SEGMENTATION_MIN_TIMELINE_COVERAGE &&
            result.referenceCoverage >= SEGMENTATION_MIN_TIMELINE_COVERAGE

    if (enoughTimelineCoverage) {
        val referencePerTarget =
            referenceSize.toDouble() / targetSize.coerceAtLeast(1).toDouble()
        val targetPerReference =
            targetSize.toDouble() / referenceSize.coerceAtLeast(1).toDouble()

        if (referencePerTarget >= SEGMENTATION_IMBALANCE_RATIO) {
            compatible += result.threeToOneGroups
        }
        if (targetPerReference >= SEGMENTATION_IMBALANCE_RATIO) {
            compatible += result.oneToThreeGroups
        }
    }

    return compatible.toDouble() / result.groups.size
}
