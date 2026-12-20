package com.nuvio.tv.ui.screens.player.autosync

import com.nuvio.tv.ui.screens.player.SubtitleSyncCue
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

internal fun AutoSyncTimelineRetimer.refineGroupedReplyTiming(
    reference: List<SubtitleSyncCue>,
    target: List<SubtitleSyncCue>,
    result: AutoSyncTimelineRetimeResult,
    referenceEstimatedEndStartsMs: Set<Long>,
    cancellationCheck: (() -> Unit)?,
): AutoSyncTimelineRetimeResult {
    if (!result.confident || result.twoToTwoGroups == 0 || result.cues.size != target.size) {
        return result
    }

    var refinedCues: MutableList<AutoSyncRetimedCue>? = null

    for (groupIndex in result.groups.indices) {
        if ((groupIndex and 0xFF) == 0) cancellationCheck?.invoke()

        val group = result.groups[groupIndex]
        if (group.referenceCount != 2 || group.targetCount != 2) continue

        val firstReferenceIndex = group.referenceStartIndex
        val secondReferenceIndex = firstReferenceIndex + 1
        val firstTargetIndex = group.targetStartIndex
        val secondTargetIndex = firstTargetIndex + 1
        if (secondReferenceIndex !in reference.indices || secondTargetIndex !in target.indices) {
            continue
        }

        val firstReference = reference[firstReferenceIndex]
        val secondReference = reference[secondReferenceIndex]
        val firstTarget = target[firstTargetIndex]
        val secondTarget = target[secondTargetIndex]

        if (
            !isValidCueInterval(firstReference) ||
            !isValidCueInterval(secondReference) ||
            !isValidCueInterval(firstTarget) ||
            !isValidCueInterval(secondTarget)
        ) {
            continue
        }
        if (
            firstReference.startTimeMs in referenceEstimatedEndStartsMs ||
            secondReference.startTimeMs in referenceEstimatedEndStartsMs
        ) {
            continue
        }

        val referenceGapMs = secondReference.startTimeMs - firstReference.endTimeMs
        if (
            firstReference.startTimeMs >= secondReference.startTimeMs ||
            referenceGapMs < GROUPED_REPLY_MIN_REFERENCE_GAP_MS ||
            hasAmbiguousReferenceGap(
                reference = reference,
                firstReferenceIndex = firstReferenceIndex,
                secondReferenceIndex = secondReferenceIndex,
            )
        ) {
            continue
        }

        if (
            firstTarget.startTimeMs >= secondTarget.startTimeMs ||
            firstTarget.endTimeMs > secondTarget.startTimeMs ||
            (firstTargetIndex > 0 &&
                target[firstTargetIndex - 1].endTimeMs > firstTarget.startTimeMs) ||
            (secondTargetIndex < target.lastIndex &&
                secondTarget.endTimeMs > target[secondTargetIndex + 1].startTimeMs)
        ) {
            continue
        }

        val currentCues = refinedCues ?: result.cues
        val firstOutput = currentCues[firstTargetIndex]
        val secondOutput = currentCues[secondTargetIndex]
        if (
            !isValidRetimedCue(firstOutput) ||
            !isValidRetimedCue(secondOutput) ||
            firstOutput.originalStartTimeMs != firstTarget.startTimeMs ||
            firstOutput.originalEndTimeMs != firstTarget.endTimeMs ||
            secondOutput.originalStartTimeMs != secondTarget.startTimeMs ||
            secondOutput.originalEndTimeMs != secondTarget.endTimeMs ||
            firstOutput.endTimeMs > secondOutput.startTimeMs
        ) {
            continue
        }

        if (
            abs(firstOutput.startTimeMs - firstReference.startTimeMs) >
                GROUPED_REPLY_ENDPOINT_TOLERANCE_MS ||
            abs(secondOutput.endTimeMs - secondReference.endTimeMs) >
                GROUPED_REPLY_ENDPOINT_TOLERANCE_MS
        ) {
            continue
        }

        val startAdjustmentMs = secondReference.startTimeMs - secondOutput.startTimeMs
        if (
            startAdjustmentMs < GROUPED_REPLY_MIN_EARLY_START_MS ||
            startAdjustmentMs > GROUPED_REPLY_MAX_START_ADJUSTMENT_MS
        ) {
            continue
        }

        val localGroupShiftMs =
            firstReference.startTimeMs -
                transformTime(
                    firstTarget.startTimeMs,
                    result.alignmentScale,
                    result.alignmentInterceptMs,
                )
        if (
            !hasSupportingSimpleGroup(
                reference = reference,
                target = target,
                groups = result.groups,
                groupIndex = groupIndex,
                direction = -1,
                expectedShiftMs = localGroupShiftMs,
                scale = result.alignmentScale,
                interceptMs = result.alignmentInterceptMs,
            ) ||
            !hasSupportingSimpleGroup(
                reference = reference,
                target = target,
                groups = result.groups,
                groupIndex = groupIndex,
                direction = 1,
                expectedShiftMs = localGroupShiftMs,
                scale = result.alignmentScale,
                interceptMs = result.alignmentInterceptMs,
            )
        ) {
            continue
        }

        val proposedStartMs = secondReference.startTimeMs
        if (
            proposedStartMs < firstOutput.endTimeMs ||
            proposedStartMs >= secondOutput.endTimeMs ||
            (secondTargetIndex < currentCues.lastIndex &&
                proposedStartMs >= currentCues[secondTargetIndex + 1].startTimeMs)
        ) {
            continue
        }

        val currentDurationMs = secondOutput.endTimeMs - secondOutput.startTimeMs
        val proposedDurationMs = secondOutput.endTimeMs - proposedStartMs
        if (
            proposedDurationMs < GROUPED_REPLY_MIN_RESULT_DURATION_MS ||
            proposedDurationMs * 2L < currentDurationMs
        ) {
            continue
        }

        val output = refinedCues ?: result.cues.toMutableList().also { refinedCues = it }
        output[secondTargetIndex] = secondOutput.copy(startTimeMs = proposedStartMs)
    }

    val output = refinedCues ?: return result
    return result.copy(cues = output)
}
internal fun AutoSyncTimelineRetimer.hasSupportingSimpleGroup(
    reference: List<SubtitleSyncCue>,
    target: List<SubtitleSyncCue>,
    groups: List<AutoSyncCueGroup>,
    groupIndex: Int,
    direction: Int,
    expectedShiftMs: Long,
    scale: Double,
    interceptMs: Double,
): Boolean {
    for (distance in 1..GROUPED_REPLY_CONTEXT_GROUP_RADIUS) {
        val neighborIndex = groupIndex + direction * distance
        if (neighborIndex !in groups.indices) break

        val neighbor = groups[neighborIndex]
        if (neighbor.referenceCount != 1 || neighbor.targetCount != 1) continue
        val referenceIndex = neighbor.referenceStartIndex
        val targetIndex = neighbor.targetStartIndex
        if (referenceIndex !in reference.indices || targetIndex !in target.indices) continue

        val referenceCue = reference[referenceIndex]
        val targetCue = target[targetIndex]
        if (!isValidCueInterval(referenceCue) || !isValidCueInterval(targetCue)) continue

        val neighborShiftMs =
            referenceCue.startTimeMs -
                transformTime(targetCue.startTimeMs, scale, interceptMs)
        return abs(neighborShiftMs - expectedShiftMs) <=
            GROUPED_REPLY_CONTEXT_SHIFT_TOLERANCE_MS
    }
    return false
}
internal fun AutoSyncTimelineRetimer.hasAmbiguousReferenceGap(
    reference: List<SubtitleSyncCue>,
    firstReferenceIndex: Int,
    secondReferenceIndex: Int,
): Boolean {
    val first = reference[firstReferenceIndex]
    val second = reference[secondReferenceIndex]
    val gapStartMs = first.endTimeMs
    val gapEndMs = second.startTimeMs
    val startIndex = max(0, firstReferenceIndex - GROUPED_REPLY_REFERENCE_NEIGHBOR_RADIUS)
    val endIndex = min(
        reference.lastIndex,
        secondReferenceIndex + GROUPED_REPLY_REFERENCE_NEIGHBOR_RADIUS,
    )

    for (index in startIndex..endIndex) {
        if (index == firstReferenceIndex || index == secondReferenceIndex) continue
        val cue = reference[index]
        if (!isValidCueInterval(cue)) return true
        if (cue.startTimeMs < gapEndMs && cue.endTimeMs > gapStartMs) return true
        if (
            abs(cue.startTimeMs - second.startTimeMs) <=
                GROUPED_REPLY_ENDPOINT_TOLERANCE_MS
        ) {
            return true
        }
    }
    return false
}
internal fun AutoSyncTimelineRetimer.isValidCueInterval(cue: SubtitleSyncCue): Boolean =
    cue.startTimeMs >= 0L && cue.endTimeMs > cue.startTimeMs
internal fun AutoSyncTimelineRetimer.isValidRetimedCue(cue: AutoSyncRetimedCue): Boolean =
    cue.startTimeMs >= 0L && cue.endTimeMs > cue.startTimeMs
/**
 * Replaces each group shift further than [LOCAL_SHIFT_MAX_DEVIATION_MS] from the median shift
 * of the groups within [LOCAL_SHIFT_RADIUS_GROUPS] on either side with that median.
 * O(groups) with a tiny window.
 */
internal fun AutoSyncTimelineRetimer.rejectLocalShiftOutliers(shifts: LongArray): LongArray {
    val windowSize = LOCAL_SHIFT_RADIUS_GROUPS * 2 + 1
    if (shifts.size < windowSize) return shifts

    val window = LongArray(windowSize)
    return LongArray(shifts.size) { index ->
        val from = max(0, index - LOCAL_SHIFT_RADIUS_GROUPS)
        val to = min(shifts.lastIndex, index + LOCAL_SHIFT_RADIUS_GROUPS)
        val count = to - from + 1
        shifts.copyInto(window, 0, from, to + 1)
        window.sort(0, count)
        val median = window[count / 2]
        if (abs(shifts[index] - median) <= LOCAL_SHIFT_MAX_DEVIATION_MS) shifts[index] else median
    }
}
internal fun AutoSyncTimelineRetimer.transplantGroupTiming(
    group: AutoSyncCueGroup,
    output: MutableList<AutoSyncRetimedCue>,
    groupShiftMs: Long,
) {
    val targetStartIndex = group.targetStartIndex
    val targetEndIndex = group.targetStartIndex + group.targetCount - 1

    // The affine pass already preserves each external cue's duration (including FPS scaling).
    // Move the matched group as one unit toward its embedded reference start, but never
    // inherit a foreign-language or estimated reference end time.
    for (index in targetStartIndex..targetEndIndex) {
        val cue = output[index]
        val durationMs = (cue.endTimeMs - cue.startTimeMs).coerceAtLeast(1L)
        val newStart = (cue.startTimeMs + groupShiftMs).coerceAtLeast(0L)
        output[index] = cue.copy(
            startTimeMs = newStart,
            endTimeMs = newStart + durationMs,
        )
    }
}
internal fun AutoSyncTimelineRetimer.groupCost(
    referenceStarts: DoubleArray,
    referenceEnds: DoubleArray,
    estimatedEndPrefix: IntArray,
    hasEstimatedEnds: Boolean,
    referenceIndex: Int,
    referenceCount: Int,
    transformedTargetStarts: DoubleArray,
    transformedTargetEnds: DoubleArray,
    targetIndex: Int,
    targetCount: Int,
): Double {
    val referenceStart = referenceStarts[referenceIndex]
    val referenceEnd = referenceEnds[referenceIndex + referenceCount - 1]
    val targetStart = transformedTargetStarts[targetIndex]
    val targetEnd = transformedTargetEnds[targetIndex + targetCount - 1]

    val referenceDuration = max(1.0, referenceEnd - referenceStart)
    val targetDuration = max(1.0, targetEnd - targetStart)
    val referenceMid = (referenceStart + referenceEnd) * 0.5
    val targetMid = (targetStart + targetEnd) * 0.5

    val startError = abs(referenceStart - targetStart) * INV_START_END_TOLERANCE_MS
    val referenceEndEstimated =
        hasEstimatedEnds &&
            estimatedEndPrefix[referenceIndex + referenceCount] !=
            estimatedEndPrefix[referenceIndex]
    return computeGroupCost(
        startError = startError,
        refEnd = referenceEnd,
        refDur = referenceDuration,
        refMid = referenceMid,
        tgtEnd = targetEnd,
        tgtDur = targetDuration,
        tgtMid = targetMid,
        referenceEndEstimated = referenceEndEstimated,
    )
}
internal fun AutoSyncTimelineRetimer.lowerBoundReference(reference: List<SubtitleSyncCue>, timeMs: Long): Int {
    var low = 0
    var high = reference.size
    while (low < high) {
        val mid = (low + high) ushr 1
        if (reference[mid].startTimeMs < timeMs) {
            low = mid + 1
        } else {
            high = mid
        }
    }
    return low.coerceIn(0, reference.size)
}
internal fun AutoSyncTimelineRetimer.transformTime(timeMs: Long, scale: Double, interceptMs: Double): Long =
    transformTimeDouble(timeMs, scale, interceptMs).roundToLong().coerceAtLeast(0L)
internal fun AutoSyncTimelineRetimer.transformTimeDouble(timeMs: Long, scale: Double, interceptMs: Double): Double =
    timeMs.toDouble() * scale + interceptMs
internal fun AutoSyncTimelineRetimer.round3(value: Double): Double = (value * 1_000.0).roundToLong() / 1_000.0
internal fun AutoSyncTimelineRetimer.longestFalseRun(values: BooleanArray): Int {
    var longest = 0
    var current = 0
    for (value in values) {
        if (value) {
            current = 0
        } else {
            current++
            longest = max(longest, current)
        }
    }
    return longest
}
