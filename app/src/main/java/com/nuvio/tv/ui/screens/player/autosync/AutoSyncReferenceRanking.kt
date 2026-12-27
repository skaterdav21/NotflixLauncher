package com.nuvio.tv.ui.screens.player.autosync

import com.nuvio.tv.ui.screens.player.SubtitleSyncCue
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToLong
import com.nuvio.tv.ui.screens.player.autosync.AutomaticSubtitleSync.PairEvaluation
import com.nuvio.tv.ui.screens.player.autosync.AutomaticSubtitleSync.RankedReferenceCandidate
import com.nuvio.tv.ui.screens.player.autosync.AutomaticSubtitleSync.TimelineRetimeMatch

internal suspend fun AutomaticSubtitleSync.evaluatePair(
    label: String,
    url: String,
    target: List<SubtitleSyncCue>,
    rankedReference: RankedReferenceCandidate,
    referenceActivityCache: MutableMap<String, AutoSyncTimelineRetimer.PreparedActivity?>,
    preflightHint: AutoSyncDelayPreflight.Match? = null,
    preflightEvidence: AutoSyncTimelineRetimer.DelayOnlySearchEvidence? = null,
    allowPrecomputedDelayFastPath: Boolean = false,
    preparedTargetActivity: AutoSyncTimelineRetimer.PreparedActivity? = null,
): PairEvaluation = withContext(autoSyncDispatcher) {
    val evaluationContext = currentCoroutineContext()
    val targetActivity =
        preparedTargetActivity ?: AutoSyncTimelineRetimer.prepareUnitActivity(target)
    val track = rankedReference.track

    val preparedReference = if (track.sampled) {
        null
    } else {
        preparedReferenceActivity(track, referenceActivityCache)
    }

    val timeline = buildTimelineRetimeResult(
        track = track,
        target = target,
        preparedReferenceActivity = preparedReference,
        preparedTargetActivity = targetActivity,
        delayOnlyHint =
            preflightHint
                ?.takeIf { it.referenceKey == track.key }
                ?.alignment,
        delayOnlyEvidence = preflightEvidence,
        allowPrecomputedDelayFastPath = allowPrecomputedDelayFastPath,
        cancellationCheck = { evaluationContext.ensureActive() },
    )
    if (timeline == null) {
        return@withContext PairEvaluation(match = null)
    }

        fun validate(result: AutoSyncTimelineRetimeResult) =
            AutoSyncLocalAlignment.validate(track.cues, target, result, track.estimatedEndStartsMs) {
                evaluationContext.ensureActive()
            }
        var checked = if (track.sampled) timeline else validate(timeline)
        // A preflight delay can hide a small frame-rate difference (e.g. 23.976 vs 24.000)
        // or local cue-start jitter/drift. Retry the full affine + DP path without delay-only
        // shortcut whenever local starts contradict or leave a loose median residual.
        val looseDelay = checked.alignmentSource == "delay-only-validated" &&
            checked.medianGroupResidualMs > 175.0
        // An affine result vetoed by the weak-window check already ran full DP
        // and retried nearby standard scales. Disabling delay-only cannot refine it.
        val rejectedAffine = timeline.alignmentSource == "activity-correlation" &&
            checked.rejectReason == AutoSyncLocalAlignment.WEAK_CUT_REJECTION
        if ((!checked.confident || looseDelay) && timeline.confident && !track.sampled && !rejectedAffine) {
            buildTimelineRetimeResult(
                track, target, preparedReference, targetActivity,
                delayOnlyEvidence = preflightEvidence,
                allowPrecomputedDelayFastPath = false,
                allowDelayOnly = false,
                cancellationCheck = { evaluationContext.ensureActive() },
            )?.let { retry ->
                val refined = validate(retry)
                val postDpResidual = outputMedianGroupResidualMs(track.cues, refined)
                val improvedScale = refined.confident &&
                    abs(refined.alignmentScale - 1.0) > 0.0005 &&
                    refined.medianGroupResidualMs + 60.0 < checked.medianGroupResidualMs
                val improvedOutput = refined.confident &&
                    refined.targetCoverage >= checked.targetCoverage - 0.02 &&
                    postDpResidual + 80.0 < checked.medianGroupResidualMs
                if (!checked.confident || improvedScale || improvedOutput) {
                    checked = refined
                }
            }
        }
        val match = TimelineRetimeMatch(track, checked)

    PairEvaluation(match = match)
}
internal fun AutomaticSubtitleSync.constantTimelineShiftMs(
    representative: List<SubtitleSyncCue>,
    candidate: List<SubtitleSyncCue>,
): Long? {
    if (representative.size < 4 || representative.size != candidate.size) return null

    val shiftMs = candidate.first().startTimeMs - representative.first().startTimeMs
    for (index in representative.indices) {
        val left = representative[index]
        val right = candidate[index]
        if (
            right.startTimeMs - left.startTimeMs != shiftMs ||
            right.endTimeMs - left.endTimeMs != shiftMs
        ) {
            return null
        }
    }
    return shiftMs
}
internal fun AutomaticSubtitleSync.reuseShiftEquivalentMatch(
    match: TimelineRetimeMatch,
    representativeTarget: List<SubtitleSyncCue>,
    target: List<SubtitleSyncCue>,
): TimelineRetimeMatch? {
    val shiftMs = constantTimelineShiftMs(representativeTarget, target)
        ?: return null
    val timeline = match.timeline
    if (timeline.cues.size != target.size) return null

    return match.copy(
        timeline = timeline.copy(
            cues = timeline.cues.mapIndexed { index, cue ->
                val targetCue = target[index]
                cue.copy(
                    originalStartTimeMs = targetCue.startTimeMs,
                    originalEndTimeMs = targetCue.endTimeMs,
                )
            },
            edits = timeline.edits.map { it.copy(startMs = it.startMs + shiftMs) },
            alignmentInterceptMs =
                timeline.alignmentInterceptMs -
                    timeline.alignmentScale * shiftMs.toDouble(),
        ),
    )
}
internal fun AutomaticSubtitleSync.rankReferenceCandidates(
    target: List<SubtitleSyncCue>,
    referenceTracks: List<ReferenceTrack>,
    preferredReferenceKey: String? = null,
): List<RankedReferenceCandidate> =
    referenceTracks
        .map { track ->
            RankedReferenceCandidate(
                track = track,
                cheapAffinity = cheapReferenceAffinity(track.cues, target),
                suitability = referenceSuitabilityScore(track, target),
            )
        }
        .sortedWith(
            compareByDescending<RankedReferenceCandidate> {
                if (it.track.key == preferredReferenceKey) 1 else 0
            }.thenByDescending { it.cheapAffinity }
                .thenByDescending { it.suitability }
                .thenBy { isSdhReferenceTrack(it.track) }
                .thenBy { it.track.key },
        )
internal fun AutomaticSubtitleSync.referenceCueRatio(
    track: ReferenceTrack,
    target: List<SubtitleSyncCue>,
): Double {
    if (track.cues.isEmpty() || target.isEmpty()) return 0.0
    val smaller = minOf(track.cues.size, target.size).toDouble()
    val larger = maxOf(track.cues.size, target.size).toDouble()
    return if (larger <= 0.0) 0.0 else smaller / larger
}
internal fun AutomaticSubtitleSync.referenceSuitabilityScore(
    track: ReferenceTrack,
    target: List<SubtitleSyncCue>,
): Double {
    if (track.cues.isEmpty() || target.isEmpty()) return 0.0
    val cueRatio = referenceCueRatio(track, target)
    val referenceSpan = referenceSpanMs(track.cues).coerceAtLeast(1L)
    val targetSpan = referenceSpanMs(target).coerceAtLeast(1L)
    val spanRatio =
        minOf(referenceSpan, targetSpan).toDouble() /
            maxOf(referenceSpan, targetSpan).toDouble()
    val nonSdhBonus = if (isSdhReferenceTrack(track)) 0.0 else 0.08
    return cueRatio * 0.60 + spanRatio * 0.32 + nonSdhBonus
}
internal fun AutomaticSubtitleSync.cheapReferenceAffinity(
    reference: List<SubtitleSyncCue>,
    target: List<SubtitleSyncCue>,
): Double {
    if (reference.size < 4 || target.size < 4) return 0.0

    val referenceSample = evenlySampleCueStarts(reference, CHEAP_REFERENCE_SAMPLE_CUES)
    val targetSample = evenlySampleCueStarts(target, CHEAP_TARGET_SAMPLE_CUES)
    if (referenceSample.isEmpty() || targetSample.isEmpty()) return 0.0

    val scales = DoubleArray(8)
    scales[0] = 1.0
    scales[1] = 25.0 / 23.976
    scales[2] = 23.976 / 25.0
    scales[3] = 25.0 / 24.0
    scales[4] = 24.0 / 25.0
    scales[5] = 24.0 / 23.976
    scales[6] = 23.976 / 24.0
    var scaleCount = 7

    val referenceSpan = reference.last().startTimeMs - reference.first().startTimeMs
    val targetSpan = target.last().startTimeMs - target.first().startTimeMs
    if (referenceSpan > 0L && targetSpan > 0L) {
        val observedScale = referenceSpan.toDouble() / targetSpan.toDouble()
        if (observedScale.isFinite() && observedScale in 0.94..1.06) {
            var distinct = true
            for (i in 0 until scaleCount) {
                if (abs(scales[i] - observedScale) < 0.00035) {
                    distinct = false
                    break
                }
            }
            if (distinct) scales[scaleCount++] = observedScale
        }
    }

    val offsets = LongArray(CHEAP_REFERENCE_OFFSET_CANDIDATES)
    val refSampleLast = referenceSample.lastIndex
    val tgtSampleLast = targetSample.lastIndex
    val tgtSampleSizeD = targetSample.size.toDouble()
    val refSize = reference.size
    var bestScore = 0.0

    for (sIdx in 0 until scaleCount) {
        val scale = scales[sIdx]
        var offsetCount = 0

        for (anchor in 0 until CHEAP_REFERENCE_OFFSET_CANDIDATES) {
            val referenceIndex =
                (anchor.toLong() * refSampleLast / (CHEAP_REFERENCE_OFFSET_CANDIDATES - 1)).toInt()
            val targetIndex =
                (anchor.toLong() * tgtSampleLast / (CHEAP_REFERENCE_OFFSET_CANDIDATES - 1)).toInt()
            val offset = referenceSample[referenceIndex] -
                (targetSample[targetIndex].toDouble() * scale).roundToLong()
            var dup = false
            for (k in 0 until offsetCount) {
                if (offsets[k] == offset) {
                    dup = true
                    break
                }
            }
            if (!dup) offsets[offsetCount++] = offset
        }

        for (oIdx in 0 until offsetCount) {
            val offsetMs = offsets[oIdx]
            var hits = 0
            var residualTotal = 0L

            for (tIdx in targetSample.indices) {
                val shiftedStart =
                    (targetSample[tIdx].toDouble() * scale).roundToLong() + offsetMs
                val insertion = lowerBoundCueStart(reference, shiftedStart)

                var nearest = Long.MAX_VALUE
                if (insertion < refSize) {
                    nearest = abs(reference[insertion].startTimeMs - shiftedStart)
                }
                if (insertion > 0) {
                    val leftDist = abs(reference[insertion - 1].startTimeMs - shiftedStart)
                    if (leftDist < nearest) nearest = leftDist
                }

                if (nearest <= CHEAP_REFERENCE_MATCH_TOLERANCE_MS) {
                    hits++
                    residualTotal += nearest
                }
            }

            if (hits == 0) continue
            val participation = hits.toDouble() / tgtSampleSizeD
            val meanResidual = residualTotal.toDouble() / hits.toDouble()
            val residualScore = exp(-meanResidual / 900.0)
            val score = participation * 0.80 + residualScore * 0.20
            if (score > bestScore) bestScore = score
        }
    }

    return bestScore.coerceIn(0.0, 1.0)
}
internal fun AutomaticSubtitleSync.evenlySampleCueStarts(
    cues: List<SubtitleSyncCue>,
    maxSamples: Int,
): LongArray {
    val count = cues.size
    if (count == 0) return LongArray(0)
    if (count <= maxSamples) {
        val out = LongArray(count)
        for (i in 0 until count) out[i] = cues[i].startTimeMs
        return out
    }
    if (maxSamples <= 1) return longArrayOf(cues[0].startTimeMs)

    val temp = LongArray(maxSamples)
    var outSize = 0
    val lastIndex = count - 1
    val denom = maxSamples - 1
    for (sampleIndex in 0 until maxSamples) {
        val start = cues[(sampleIndex.toLong() * lastIndex / denom).toInt()].startTimeMs
        if (outSize == 0 || temp[outSize - 1] != start) {
            var dup = false
            for (k in 0 until outSize) {
                if (temp[k] == start) {
                    dup = true
                    break
                }
            }
            if (!dup) temp[outSize++] = start
        }
    }
    return if (outSize == maxSamples) temp else temp.copyOf(outSize)
}
internal fun AutomaticSubtitleSync.lowerBoundCueStart(
    cues: List<SubtitleSyncCue>,
    timeMs: Long,
): Int {
    var low = 0
    var high = cues.size
    while (low < high) {
        val middle = (low + high) ushr 1
        if (cues[middle].startTimeMs < timeMs) low = middle + 1 else high = middle
    }
    return low
}
