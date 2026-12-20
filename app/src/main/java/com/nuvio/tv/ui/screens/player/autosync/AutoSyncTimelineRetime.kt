package com.nuvio.tv.ui.screens.player.autosync

import com.nuvio.tv.ui.screens.player.SubtitleSyncCue
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToLong
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Lightweight, text-independent full-timeline subtitle retiming.
 *
 * The existing AutoSync matcher supplies a coarse affine transform that puts an add-on subtitle
 * near an embedded subtitle timeline. This aligner then walks both ordered cue sequences and
 * resolves local 1:1 / 1:2 / 2:1 / 1:3 / 3:1 / 2:2 groupings plus skips. Matched add-on groups
 * are locally anchored to embedded starts while preserving the add-on cue durations; unmatched
 * add-on cues retain the coarse affine timing. For validated delay-only matches, this DP remains
 * the structural safety gate while final playback keeps the external timeline intact and applies
 * only the single validated offset.
 *
 * This file is deliberately commonMain and player-independent so the algorithm can be unit-tested
 * without Android, Media3, networking, or playback state.
 */
internal object AutoSyncTimelineRetimer {
    internal const val MIN_CUES = 4
    internal const val BAND_RADIUS_CUES = 28
    internal const val DP_MAX_GAP_BRIDGE_CUES = 250

    internal const val SKIP_REFERENCE_COST = 1.35
    internal const val SKIP_TARGET_COST = 1.85
    internal const val GROUP_COMPLEXITY_COST = 0.10

    internal const val START_END_TOLERANCE_MS = 1_250.0
    private const val MIDPOINT_TOLERANCE_MS = 1_500.0
    private const val DURATION_TOLERANCE_MS = 2_000.0
    internal const val INV_START_END_TOLERANCE_MS = 1.0 / START_END_TOLERANCE_MS
    internal const val INV_MIDPOINT_TOLERANCE_MS = 1.0 / MIDPOINT_TOLERANCE_MS
    internal const val INV_DURATION_TOLERANCE_MS = 1.0 / DURATION_TOLERANCE_MS
    internal const val MAX_GROUP_COST = 8.0

    internal const val MIN_TARGET_COVERAGE = 0.84
    internal const val MIN_MATCHED_TARGET_CUES = 20
    internal const val MAX_AVERAGE_GROUP_COST = 2.35
    internal const val MAX_LONGEST_TARGET_SKIP_RUN = 12

    // A target spanning well under the reference (e.g. a CD2 subtitle) can sit anywhere inside
    // it, so its offset search covers the whole reference instead of only ACTIVITY_MAX_OFFSET_MS.
    internal const val PARTIAL_TARGET_SPAN_RATIO = 0.75

    // Each matched group is anchored to its reference start unless its shift differs from the
    // median of its neighbours by more than LOCAL_SHIFT_MAX_DEVIATION_MS. Genuine per-line
    // corrections survive; a mis-paired group takes the local median instead of snapping a line
    // up to a full match tolerance away.
    internal const val LOCAL_SHIFT_RADIUS_GROUPS = 3
    internal const val LOCAL_SHIFT_MAX_DEVIATION_MS = 250L

    // Whole-timeline subtitle activity correlation. This is deliberately global:
    // mid-film cuts/splits are rejected rather than growing another piecewise synchronization layer.
    internal const val ACTIVITY_COARSE_BIN_MS = 500L
    internal const val ACTIVITY_FINE_BIN_MS = 100L
    internal const val ACTIVITY_MAX_OFFSET_MS = 180_000L
    internal const val ACTIVITY_WIDE_MAX_OFFSET_MS = 600_000L
    internal const val ACTIVITY_FINE_RADIUS_MS = 750L

    // Dense dialogue leaves almost no gaps, so a run of neighbouring delays can overlap equally
    // well. Scores this close count as a tie: the fine search covers the whole run (up to
    // ACTIVITY_TIE_MAX_SPREAD_MS either side of the coarse winner) and a tie goes to the delay
    // where the subtitle's lines start when the reference's lines start.
    internal const val ACTIVITY_TIE_SCORE_EPSILON = 0.002
    internal const val ACTIVITY_TIE_MAX_SPREAD_MS = 3_000L
    internal const val START_AGREEMENT_TOLERANCE_MS = 200L
    private const val ESTIMATED_END_UNIT_SCALE_MIN_START_AGREEMENT = 0.28
    private const val ESTIMATED_END_UNIT_SCALE_START_AGREEMENT_MARGIN = 0.10
    internal const val ACTIVITY_MAX_CUE_DURATION_MS = 20_000L
    internal const val ACTIVITY_MAX_TIMELINE_MS = 8L * 60L * 60L * 1_000L
    internal const val ACTIVITY_MIN_SCORE = 0.55
    internal const val ACTIVITY_MIN_MARGIN = 0.02
    internal const val ACTIVITY_DISTINCT_TRANSFORM_MS = 3_000.0
    internal const val ACTIVITY_MIN_SCALE = 0.94
    internal const val ACTIVITY_MAX_SCALE = 1.06
    internal const val ACTIVITY_SCALE_DEDUP = 0.00035

    // Cheap delay-only fast path. It always APPLIES scale=1.0; the segment drift tolerance
    // merely allows near-1.0 timelines to qualify when one constant delay remains visually valid.
    internal const val DELAY_ONLY_MIN_CUES = 4
    private const val DELAY_ONLY_SCALE_TOLERANCE = 0.0015
    private const val DELAY_ONLY_MAX_DRIFT_MS = 600.0
    private const val DELAY_ONLY_CLOSE_SCORE_MAX_DRIFT_MS = 1_000.0
    private const val DELAY_ONLY_CLOSE_SCORE_EPSILON = 0.015
    internal const val DELAY_REFINEMENT_MIN_GROUPS = 8
    internal const val DELAY_REFINEMENT_MAX_DELTA_MS = 500.0
    internal const val DELAY_ONLY_MIN_SCORE = 0.78
    internal const val DELAY_ONLY_MIN_MARGIN = 0.02
    internal const val DELAY_ONLY_STABLE_OVERRIDE_MIN_MARGIN = 0.01
    internal const val DELAY_ONLY_MIN_SEGMENT_SCORE = 0.68
    internal const val DELAY_ONLY_SEGMENT_SEARCH_RADIUS_MS = 1_000L
    internal const val DELAY_ONLY_MAX_SEGMENT_OFFSET_DELTA_MS = 500L
    internal const val DELAY_ONLY_DISTINCT_OFFSET_MS = 3_000L
    private const val DELAY_ONLY_FAST_PATH_MIN_SCORE = 0.90
    private const val DELAY_ONLY_FAST_PATH_MIN_MARGIN = 0.04
    private const val DELAY_ONLY_FAST_PATH_REQUIRED_SEGMENTS = 3
    internal const val SMALL_SAMPLE_CUE_LIMIT = 8
    internal const val SMALL_SAMPLE_ACTIVITY_MIN_SCORE = 0.72
    internal const val SMALL_SAMPLE_ACTIVITY_MIN_MARGIN = 0.03
    internal const val SMALL_SAMPLE_REQUIRED_COVERAGE_SEGMENTS = 2

    // Activity correlation only finds the global corridor. The existing cue/group DP remains
    // the final authority before embedded timestamps can replace external timing.
    internal const val DISCOVERED_MIN_TARGET_COVERAGE = 0.90
    internal const val DISCOVERED_MAX_AVERAGE_GROUP_COST = 1.10
    internal const val DISCOVERED_MIN_SIMPLE_GROUP_RATIO = 0.55
    internal const val SEGMENTATION_IMBALANCE_RATIO = 1.60
    internal const val SEGMENTATION_MIN_TIMELINE_COVERAGE = 0.80
    internal const val COVERAGE_SEGMENT_MIN_COVERAGE = 0.72
    internal const val COVERAGE_SEGMENT_MAX_AVERAGE_COST = 1.35
    internal const val COVERAGE_SEGMENT_MIN_GROUPS = 4

    // Symmetric gate for targets with substantial extra cues absent from the reference (unbracketed
    // SDH, signs/lyrics, TV recaps): when nearly the entire reference aligns tightly across all
    // three thirds, lower target coverage alone does not indicate a bad lock.
    internal const val ASYMMETRIC_EXTRA_TARGET_MIN_CUES = 20
    internal const val ASYMMETRIC_EXTRA_TARGET_MIN_REF_COVERAGE = 0.90
    internal const val ASYMMETRIC_EXTRA_TARGET_MIN_TARGET_COVERAGE = 0.65
    internal const val ASYMMETRIC_EXTRA_TARGET_MAX_AVERAGE_GROUP_COST = 0.85
    internal const val REF_COVERAGE_SEGMENT_MIN_COVERAGE = 0.78
    internal const val REF_COVERAGE_SEGMENT_MAX_AVERAGE_COST = 1.15

    // Single-pass post-DP affine refinement when coarse scale discovery left notable residual.
    private const val AFFINE_REFINE_MIN_GROUPS = 30
    private const val AFFINE_REFINE_TRIGGER_RESIDUAL_MS = 250.0
    private const val AFFINE_REFINE_MIN_SCALE_DELTA = 0.00015
    private const val AFFINE_REFINE_MIN_INTERCEPT_DELTA_MS = 150.0

    // Conservative fallback for sparse external subtitles (e.g. forced tracks) aligned directly
    // against a full-dialogue embedded reference when no forced embedded reference exists.
    internal const val SPARSE_TARGET_MIN_CUES = 8
    internal const val SPARSE_TARGET_SMALL_LIMIT = 15
    internal const val SPARSE_TARGET_MIN_REF_RATIO = 3
    internal const val SPARSE_TARGET_BIN_MS = 250L
    internal const val SPARSE_TARGET_MATCH_TOLERANCE_MS = 450L
    internal const val SPARSE_TARGET_MIN_MATCH_RATIO = 0.78
    internal const val SPARSE_TARGET_SMALL_MIN_MATCH_RATIO = 0.88
    internal const val SPARSE_TARGET_MIN_ACTIVITY_COVERAGE = 0.68
    internal const val SPARSE_TARGET_SMALL_MIN_ACTIVITY_COVERAGE = 0.76
    internal const val SPARSE_TARGET_MIN_MARGIN = 0.15
    internal const val SPARSE_TARGET_SMALL_MIN_MARGIN = 0.20
    internal const val SPARSE_TARGET_DISTINCT_OFFSET_MS = 3_000L
    internal const val SPARSE_TARGET_MAX_MEDIAN_RESIDUAL_MS = 220.0
    internal const val SPARSE_TARGET_SMALL_MAX_MEDIAN_RESIDUAL_MS = 160.0
    internal const val SPARSE_TARGET_SEGMENT_MIN_MATCH_RATIO = 0.65
    internal const val SPARSE_TARGET_SEGMENT_MAX_OFFSET_DELTA_MS = 400.0

    // Conservative post-confidence repair for a supported 2:2 reply boundary. These checks are
    // intentionally output-only: they never feed back into DP scoring, confidence, or selection.
    internal const val GROUPED_REPLY_MIN_REFERENCE_GAP_MS = 500L
    internal const val GROUPED_REPLY_MIN_EARLY_START_MS = 250L
    internal const val GROUPED_REPLY_MAX_START_ADJUSTMENT_MS = 1_250L
    internal const val GROUPED_REPLY_ENDPOINT_TOLERANCE_MS = 200L
    internal const val GROUPED_REPLY_CONTEXT_SHIFT_TOLERANCE_MS = 500L
    internal const val GROUPED_REPLY_MIN_RESULT_DURATION_MS = 800L
    internal const val GROUPED_REPLY_CONTEXT_GROUP_RADIUS = 2
    internal const val GROUPED_REPLY_REFERENCE_NEIGHBOR_RADIUS = 2

    internal fun normalizeExternalTimeline(
        cues: List<SubtitleSyncCue>,
    ): List<SubtitleSyncCue> {
        if (cues.size < 2) return cues

        var alreadySorted = true
        for (i in 1 until cues.size) {
            if (cues[i].startTimeMs < cues[i - 1].startTimeMs) {
                alreadySorted = false
                break
            }
        }
        val sorted = if (alreadySorted) cues else cues.sortedBy { it.startTimeMs }
        val normalized = ArrayList<SubtitleSyncCue>(sorted.size)
        var groupStartIdx = 0
        var prevStartMs = Long.MIN_VALUE
        for (i in sorted.indices) {
            val cue = sorted[i]
            if (cue.startTimeMs != prevStartMs) {
                groupStartIdx = normalized.size
                prevStartMs = cue.startTimeMs
                normalized += cue
            } else {
                var duplicate = false
                for (j in groupStartIdx until normalized.size) {
                    val existing = normalized[j]
                    if (existing.endTimeMs == cue.endTimeMs && existing.text == cue.text) {
                        duplicate = true
                        break
                    }
                }
                if (!duplicate) normalized += cue
            }
        }
        return normalized
    }

    /**
     * SDH and over-segmented references (1.5x the target's cues or more) legitimately produce
     * ambiguous delay-only margins, so the margin gate is relaxed for them.
     */
    internal fun shouldRelaxDelayOnlyMargin(
        sdhReference: Boolean,
        referenceSize: Int,
        targetSize: Int,
    ): Boolean = sdhReference || referenceSize.toLong() * 2L >= targetSize.toLong() * 3L

    internal fun prepareUnitActivity(
        cues: List<SubtitleSyncCue>,
    ): PreparedActivity? {
        if (cues.size < MIN_CUES) return null
        val coarse = buildActivityTimeline(cues, 1.0, ACTIVITY_COARSE_BIN_MS) ?: return null
        val fine = buildActivityTimeline(cues, 1.0, ACTIVITY_FINE_BIN_MS) ?: return null
        val starts = LongArray(cues.size)
        var sorted = true
        var prev = Long.MIN_VALUE
        for (i in cues.indices) {
            val s = cues[i].startTimeMs.coerceAtLeast(0L)
            starts[i] = s
            if (s < prev) sorted = false
            prev = s
        }
        if (!sorted) starts.sort()
        return PreparedActivity(
            coarse = coarse,
            fine = fine,
            starts = starts,
        )
    }

    fun retime(
        reference: List<SubtitleSyncCue>,
        target: List<SubtitleSyncCue>,
        coarseScale: Double,
        coarseInterceptMs: Double,
        discoverAlignment: Boolean = false,
        allowAmbiguousDelayOnlyMargin: Boolean = false,
        referenceEstimatedEndStartsMs: Set<Long> = emptySet(),
        preparedReferenceActivity: PreparedActivity? = null,
        preparedTargetActivity: PreparedActivity? = null,
        precomputedDelayOnly: AutoSyncDelayOnlyAlignment? = null,
        precomputedDelayOnlyEvidence: DelayOnlySearchEvidence? = null,
        allowPrecomputedDelayFastPath: Boolean = true,
        allowDelayOnly: Boolean = true,
        cancellationCheck: (() -> Unit)? = null,
        timingObserver: ((AutoSyncRetimePhaseTimings) -> Unit)? = null,
    ): AutoSyncTimelineRetimeResult? {
        val timingEnabled = timingObserver != null
        val totalMark = if (timingEnabled) TimeSource.Monotonic.markNow() else null
        var prepareActivityMs = 0L
        var delayValidationMs = 0L
        var activitySearchMs = 0L
        var dpMs = 0L
        var validationMs = 0L

        fun elapsedMs(mark: TimeMark?): Long =
            mark?.elapsedNow()?.inWholeMilliseconds ?: 0L

        fun reportTimings(path: String) {
            timingObserver?.invoke(
                AutoSyncRetimePhaseTimings(
                    path = path,
                    prepareActivityMs = prepareActivityMs,
                    delayValidationMs = delayValidationMs,
                    activitySearchMs = activitySearchMs,
                    dpMs = dpMs,
                    validationMs = validationMs,
                    totalMs = elapsedMs(totalMark),
                ),
            )
        }

        if (!discoverAlignment) {
            val dpMark = if (timingEnabled) TimeSource.Monotonic.markNow() else null
            val result = retimeWithSeed(
                reference = reference,
                target = target,
                coarseScale = coarseScale,
                coarseInterceptMs = coarseInterceptMs,
                referenceEstimatedEndStartsMs = referenceEstimatedEndStartsMs,
                cancellationCheck = cancellationCheck,
            ) ?: return null
            dpMs += elapsedMs(dpMark)

            val validationMark = if (timingEnabled) TimeSource.Monotonic.markNow() else null
            var finalized = result.copy(
                alignmentSource = "provided",
                alignmentScale = coarseScale,
                alignmentInterceptMs = coarseInterceptMs,
                coverageSegmentsPassed = coverageSegmentsPassed(result, target.size),
                simpleGroupRatio = structuralGroupRatio(
                    result = result,
                    referenceSize = reference.size,
                    targetSize = target.size,
                ),
            )
            if (finalized.confident) {
                finalized = refineGroupedReplyTiming(
                    reference = reference,
                    target = target,
                    result = finalized,
                    referenceEstimatedEndStartsMs = referenceEstimatedEndStartsMs,
                    cancellationCheck = cancellationCheck,
                )
            }
            validationMs += elapsedMs(validationMark)
            reportTimings("provided")
            return finalized
        }

        val prepareMark = if (timingEnabled) TimeSource.Monotonic.markNow() else null
        val referenceActivity =
            preparedReferenceActivity ?: prepareUnitActivity(reference) ?: return null
        val targetActivity =
            preparedTargetActivity ?: prepareUnitActivity(target) ?: return null
        prepareActivityMs += elapsedMs(prepareMark)

        // A precomputed delay can skip affine discovery only when the existing V2
        // delay validator already proved a strong, unambiguous, three-segment constant offset.
        // Structural DP and all final confidence checks still run unchanged. Any failure falls
        // through to the normal affine/FPS discovery path.
        val fastDelayOnly = precomputedDelayOnly?.takeIf { alignment ->
            allowDelayOnly &&
                allowPrecomputedDelayFastPath &&
                !allowAmbiguousDelayOnlyMargin &&
                alignment.score >= DELAY_ONLY_FAST_PATH_MIN_SCORE &&
                alignment.margin >= DELAY_ONLY_FAST_PATH_MIN_MARGIN &&
                alignment.segmentsPassed >= DELAY_ONLY_FAST_PATH_REQUIRED_SEGMENTS
        }
        if (fastDelayOnly != null) {
            val fastDpMark = if (timingEnabled) TimeSource.Monotonic.markNow() else null
            val fastResult = retimeWithSeed(
                reference = reference,
                target = target,
                coarseScale = 1.0,
                coarseInterceptMs = fastDelayOnly.offsetMs,
                referenceEstimatedEndStartsMs = referenceEstimatedEndStartsMs,
                skipCueMaterialization = true,
                cancellationCheck = cancellationCheck,
            )
            dpMs += elapsedMs(fastDpMark)
            if (fastResult != null) {
                val fastValidationMark =
                    if (timingEnabled) TimeSource.Monotonic.markNow() else null
                val validatedFast = finalizeDiscoveredResult(
                    result = fastResult,
                    referenceSize = reference.size,
                    targetSize = target.size,
                    candidateScale = 1.0,
                    candidateInterceptMs = fastDelayOnly.offsetMs,
                    candidateActivityScore = fastDelayOnly.score,
                    candidateActivityMargin = fastDelayOnly.margin,
                    delayOnly = true,
                    allowAmbiguousDelayOnlyMargin = false,
                )
                validationMs += elapsedMs(fastValidationMark)
                if (validatedFast.confident) {
                    val refinedOffsetMs = refineValidatedDelayOffset(
                        reference = reference,
                        target = target,
                        groups = validatedFast.groups,
                        currentOffsetMs = fastDelayOnly.offsetMs,
                    )
                    reportTimings("fast-delay")
                    return validatedFast.withValidatedDelayOnlyCues(
                        reference = reference,
                        target = target,
                        offsetMs = refinedOffsetMs,
                    )
                }
            }
        }

        // Full V2 fallback remains authoritative whenever the proven-delay fast path is absent
        // or fails structural validation.
        val targetSpanMs = (target.last().startTimeMs - target.first().startTimeMs).coerceAtLeast(0L)

        fun resolveDelayOnlyFor(
            candidateAlignment: ActivityAlignment,
            reusablePrecomputed: AutoSyncDelayOnlyAlignment?,
        ): AutoSyncDelayOnlyAlignment? {
            if (!allowDelayOnly) return null
            if (abs(candidateAlignment.scale - 1.0) > DELAY_ONLY_SCALE_TOLERANCE) return null
            val totalScaleDriftMs = abs(candidateAlignment.scale - 1.0) * targetSpanMs.toDouble()
            if (candidateAlignment.scale != 1.0 && totalScaleDriftMs > DELAY_ONLY_CLOSE_SCORE_MAX_DRIFT_MS) {
                return null
            }
            val found = reusablePrecomputed ?: findDelayOnlyAlignmentPrepared(
                referenceActivity = referenceActivity,
                targetActivity = targetActivity,
                targetSize = target.size,
                allowAmbiguousMargin = allowAmbiguousDelayOnlyMargin,
                seed = candidateAlignment.delayOnlySeed,
                allowStableSegmentMarginOverride = !allowAmbiguousDelayOnlyMargin,
                cancellationCheck = cancellationCheck,
            ) ?: return null
            if (
                candidateAlignment.scale != 1.0 &&
                totalScaleDriftMs > DELAY_ONLY_MAX_DRIFT_MS &&
                found.score < candidateAlignment.score - DELAY_ONLY_CLOSE_SCORE_EPSILON
            ) {
                return null
            }
            return found
        }

        fun trySparseFallback(activeValidationMark: TimeMark? = null): AutoSyncTimelineRetimeResult? {
            if (!canTrySparseTarget(reference, target)) return null
            val sparse = findSparseTargetAlignment(reference, target, referenceActivity, cancellationCheck)
                ?: return null
            if (activeValidationMark != null) validationMs += elapsedMs(activeValidationMark)
            reportTimings("sparse-target")
            return sparse
        }

        val activityMark = if (timingEnabled) TimeSource.Monotonic.markNow() else null
        var alignment = discoverActivityAlignment(
            reference = reference,
            target = target,
            referenceActivity = referenceActivity,
            targetActivity = targetActivity,
            precomputedUnitEvidence = precomputedDelayOnlyEvidence,
            maxOffsetMs = ACTIVITY_MAX_OFFSET_MS,
            cancellationCheck = cancellationCheck,
        )
        activitySearchMs += elapsedMs(activityMark)
        if (alignment == null) return trySparseFallback()

        val delayMark = if (timingEnabled) TimeSource.Monotonic.markNow() else null
        var delayOnly = resolveDelayOnlyFor(alignment, precomputedDelayOnly)
        delayValidationMs += elapsedMs(delayMark)

        var candidateScale = if (delayOnly != null) 1.0 else alignment.scale
        var candidateInterceptMs = delayOnly?.offsetMs ?: alignment.interceptMs
        var candidateActivityScore = delayOnly?.score ?: alignment.score
        var candidateActivityMargin = delayOnly?.margin ?: alignment.margin

        val smallSample = target.size < SMALL_SAMPLE_CUE_LIMIT
        val requiredActivityScore =
            if (smallSample) SMALL_SAMPLE_ACTIVITY_MIN_SCORE else ACTIVITY_MIN_SCORE
        val requiredActivityMargin =
            if (smallSample) SMALL_SAMPLE_ACTIVITY_MIN_MARGIN else ACTIVITY_MIN_MARGIN
        var effectiveAllowAmbiguousMargin =
            allowAmbiguousDelayOnlyMargin || (delayOnly?.stableSegmentMarginOverride == true)
        var activityMarginAccepted =
            candidateActivityMargin >= requiredActivityMargin ||
                (delayOnly != null && effectiveAllowAmbiguousMargin)

        // When MKV cue ends are estimated (no CueDuration), a dense reference activity curve can
        // saturate and let a near-1.0 stretch (e.g. 0.999 / 1.001) edge out scale 1.0 on overlap
        // without achieving a confident margin. If that stretched alignment is already rejected on
        // margin while scale 1.0 ties on fine overlap and clearly wins on cue start agreement,
        // evaluate the delay-only candidate so structural DP can decide.
        if (
            !activityMarginAccepted &&
            delayOnly == null &&
            allowDelayOnly &&
            referenceEstimatedEndStartsMs.isNotEmpty() &&
            alignment.scale != 1.0 &&
            abs(alignment.scale - 1.0) <= DELAY_ONLY_SCALE_TOLERANCE &&
            alignment.delayOnlySeed != null &&
            referenceActivity.starts.isNotEmpty() &&
            targetActivity.starts.isNotEmpty()
        ) {
            val unitDelayOnly = precomputedDelayOnly ?: findDelayOnlyAlignmentPrepared(
                referenceActivity = referenceActivity,
                targetActivity = targetActivity,
                targetSize = target.size,
                allowAmbiguousMargin = allowAmbiguousDelayOnlyMargin,
                seed = alignment.delayOnlySeed,
                allowStableSegmentMarginOverride = !allowAmbiguousDelayOnlyMargin,
                cancellationCheck = cancellationCheck,
            )
            if (unitDelayOnly != null && alignment.score - unitDelayOnly.score <= ACTIVITY_TIE_SCORE_EPSILON) {
                val unitStartAgree = startAgreement(
                    referenceActivity.starts,
                    targetActivity.starts,
                    1.0,
                    unitDelayOnly.offsetMs.roundToLong(),
                )
                val stretchedStartAgree = startAgreement(
                    referenceActivity.starts,
                    targetActivity.starts,
                    alignment.scale,
                    alignment.interceptMs.roundToLong(),
                )
                if (
                    unitStartAgree >= ESTIMATED_END_UNIT_SCALE_MIN_START_AGREEMENT &&
                    unitStartAgree >= stretchedStartAgree + ESTIMATED_END_UNIT_SCALE_START_AGREEMENT_MARGIN
                ) {
                    delayOnly = unitDelayOnly
                    candidateScale = 1.0
                    candidateInterceptMs = unitDelayOnly.offsetMs
                    candidateActivityScore = unitDelayOnly.score
                    candidateActivityMargin = unitDelayOnly.margin
                    effectiveAllowAmbiguousMargin =
                        allowAmbiguousDelayOnlyMargin || unitDelayOnly.stableSegmentMarginOverride
                    activityMarginAccepted =
                        candidateActivityMargin >= requiredActivityMargin || effectiveAllowAmbiguousMargin
                }
            }
        }

        // Two-tier wide-offset fallback (±180s -> ±600s) for long recaps or extended intros,
        // paid only when the normal ±180s corridor fails AND a cheap stride-2 outer-wing probe
        // finds a plausible peak beyond ±180s (keeping wrong-subtitle rejection fast on TV).
        if (
            (candidateActivityScore < requiredActivityScore || !activityMarginAccepted) &&
            canTryWideOffsetFallback(referenceActivity.coarse, targetActivity.coarse) &&
            hasWideOuterWingCandidate(
                referenceCoarse = referenceActivity.coarse,
                targetActivity = targetActivity,
                target = target,
                requiredScore = requiredActivityScore,
                innerBestScore = candidateActivityScore,
                cancellationCheck = cancellationCheck,
            )
        ) {
            val wideActivityMark = if (timingEnabled) TimeSource.Monotonic.markNow() else null
            val wideAlignment = discoverActivityAlignment(
                reference = reference,
                target = target,
                referenceActivity = referenceActivity,
                targetActivity = targetActivity,
                precomputedUnitEvidence = null,
                maxOffsetMs = ACTIVITY_WIDE_MAX_OFFSET_MS,
                cancellationCheck = cancellationCheck,
            )
            activitySearchMs += elapsedMs(wideActivityMark)
            if (wideAlignment != null) {
                val wideDelayMark = if (timingEnabled) TimeSource.Monotonic.markNow() else null
                val wideDelayOnly = resolveDelayOnlyFor(wideAlignment, reusablePrecomputed = null)
                delayValidationMs += elapsedMs(wideDelayMark)
                val wideScore = wideDelayOnly?.score ?: wideAlignment.score
                val wideMargin = wideDelayOnly?.margin ?: wideAlignment.margin
                val wideEffectiveAmbiguous =
                    allowAmbiguousDelayOnlyMargin || (wideDelayOnly?.stableSegmentMarginOverride == true)
                val wideMarginAccepted =
                    wideMargin >= requiredActivityMargin ||
                        (wideDelayOnly != null && wideEffectiveAmbiguous)
                val widePassesGate = wideScore >= requiredActivityScore && wideMarginAccepted
                if (widePassesGate || wideScore > candidateActivityScore) {
                    alignment = wideAlignment
                    delayOnly = wideDelayOnly
                    candidateScale = if (wideDelayOnly != null) 1.0 else wideAlignment.scale
                    candidateInterceptMs = wideDelayOnly?.offsetMs ?: wideAlignment.interceptMs
                    candidateActivityScore = wideScore
                    candidateActivityMargin = wideMargin
                    effectiveAllowAmbiguousMargin = wideEffectiveAmbiguous
                    activityMarginAccepted = wideMarginAccepted
                }
            }
        }

        // Activity score and margin are already known before DP. If they cannot possibly pass
        // finalizeDiscoveredResult, skip the expensive banded DP (and try sparse-target alignment
        // if eligible) before returning the rejected result directly.
        if (candidateActivityScore < requiredActivityScore || !activityMarginAccepted) {
            trySparseFallback()?.let { return it }
            val rejectReasons = buildList {
                if (candidateActivityScore < requiredActivityScore) {
                    add("activityScore=${round3(candidateActivityScore)}<$requiredActivityScore")
                }
                if (!activityMarginAccepted) {
                    add("activityMargin=${round3(candidateActivityMargin)}<$requiredActivityMargin")
                }
            }
            reportTimings(if (delayOnly != null) "delay-only-rejected" else "activity-rejected")
            return AutoSyncTimelineRetimeResult(
                cues = emptyList(),
                groups = emptyList(),
                targetCoverage = 0.0,
                referenceCoverage = 0.0,
                skippedTargetCues = target.size,
                skippedReferenceCues = reference.size,
                longestTargetSkipRun = target.size,
                averageGroupCost = Double.POSITIVE_INFINITY,
                oneToOneGroups = 0,
                oneToTwoGroups = 0,
                twoToOneGroups = 0,
                oneToThreeGroups = 0,
                threeToOneGroups = 0,
                twoToTwoGroups = 0,
                confident = false,
                alignmentSource = if (delayOnly != null) "delay-only-validated" else "activity-correlation",
                alignmentScale = candidateScale,
                alignmentInterceptMs = candidateInterceptMs,
                activityScore = candidateActivityScore,
                activityMargin = candidateActivityMargin,
                coverageSegmentsPassed = 0,
                simpleGroupRatio = 0.0,
                rejectReason = rejectReasons.joinToString(","),
            )
        }

        val dpMark = if (timingEnabled) TimeSource.Monotonic.markNow() else null
        val result = retimeWithSeed(
            reference = reference,
            target = target,
            coarseScale = candidateScale,
            coarseInterceptMs = candidateInterceptMs,
            referenceEstimatedEndStartsMs = referenceEstimatedEndStartsMs,
            skipCueMaterialization = delayOnly != null,
            cancellationCheck = cancellationCheck,
        )
        dpMs += elapsedMs(dpMark)
        if (result == null) return trySparseFallback()

        val validationMark = if (timingEnabled) TimeSource.Monotonic.markNow() else null
        var finalized = finalizeDiscoveredResult(
            result = result,
            referenceSize = reference.size,
            targetSize = target.size,
            candidateScale = candidateScale,
            candidateInterceptMs = candidateInterceptMs,
            candidateActivityScore = candidateActivityScore,
            candidateActivityMargin = candidateActivityMargin,
            delayOnly = delayOnly != null,
            allowAmbiguousDelayOnlyMargin = effectiveAllowAmbiguousMargin,
        )
        // Single-pass post-DP affine slope/intercept refinement when non-standard FPS drift or
        // intro/outro differences left residual error after coarse scale discovery.
        if (
            delayOnly == null &&
            (!finalized.confident || finalized.medianGroupResidualMs > AFFINE_REFINE_TRIGGER_RESIDUAL_MS) &&
            result.groups.size >= AFFINE_REFINE_MIN_GROUPS
        ) {
            val refined = estimateRefinedAffineTransform(reference, target, result.groups)
            if (
                refined != null &&
                (
                    abs(refined.first - candidateScale) >= AFFINE_REFINE_MIN_SCALE_DELTA ||
                        abs(refined.second - candidateInterceptMs) >= AFFINE_REFINE_MIN_INTERCEPT_DELTA_MS
                    )
            ) {
                val refinedDpMark = if (timingEnabled) TimeSource.Monotonic.markNow() else null
                val refinedRaw = retimeWithSeed(
                    reference = reference,
                    target = target,
                    coarseScale = refined.first,
                    coarseInterceptMs = refined.second,
                    referenceEstimatedEndStartsMs = referenceEstimatedEndStartsMs,
                    skipCueMaterialization = false,
                    cancellationCheck = cancellationCheck,
                )
                dpMs += elapsedMs(refinedDpMark)
                if (refinedRaw != null) {
                    val refinedFinalized = finalizeDiscoveredResult(
                        result = refinedRaw,
                        referenceSize = reference.size,
                        targetSize = target.size,
                        candidateScale = refined.first,
                        candidateInterceptMs = refined.second,
                        candidateActivityScore = candidateActivityScore,
                        candidateActivityMargin = candidateActivityMargin,
                        delayOnly = false,
                        allowAmbiguousDelayOnlyMargin = effectiveAllowAmbiguousMargin,
                    )
                    val upgradesConfidence = refinedFinalized.confident && !finalized.confident
                    val improvesConfidentFit =
                        refinedFinalized.confident && finalized.confident &&
                            (
                                refinedFinalized.averageGroupCost < finalized.averageGroupCost - 0.02 ||
                                    refinedFinalized.medianGroupResidualMs < finalized.medianGroupResidualMs - 20.0
                                )
                    if (upgradesConfidence || improvesConfidentFit) {
                        finalized = refinedFinalized
                    }
                }
            }
        }
        if (!finalized.confident) trySparseFallback(validationMark)?.let { return it }
        if (finalized.confident && delayOnly == null) {
            finalized = refineGroupedReplyTiming(
                reference = reference,
                target = target,
                result = finalized,
                referenceEstimatedEndStartsMs = referenceEstimatedEndStartsMs,
                cancellationCheck = cancellationCheck,
            )
        }
        validationMs += elapsedMs(validationMark)
        reportTimings(if (delayOnly != null) "delay-only" else "activity")
        return if (finalized.confident && delayOnly != null) {
            val refinedOffsetMs = refineValidatedDelayOffset(
                reference = reference,
                target = target,
                groups = finalized.groups,
                currentOffsetMs = delayOnly.offsetMs,
            )
            finalized.withValidatedDelayOnlyCues(
                reference = reference,
                target = target,
                offsetMs = refinedOffsetMs,
            )
        } else {
            finalized
        }
    }

    internal class BacktrackedGroups(
        val groups: List<AutoSyncCueGroup>,
        val groupCostSum: Double,
        val oneToOne: Int,
        val oneToTwo: Int,
        val twoToOne: Int,
        val oneToThree: Int,
        val threeToOne: Int,
        val twoToTwo: Int,
    )

    private fun AutoSyncTimelineRetimeResult.withValidatedDelayOnlyCues(
        reference: List<SubtitleSyncCue>,
        target: List<SubtitleSyncCue>,
        offsetMs: Double,
    ): AutoSyncTimelineRetimeResult {
        val refinedResidual = if (groups.isNotEmpty()) {
            val residuals = DoubleArray(groups.size) { index ->
                val group = groups[index]
                abs(
                    reference[group.referenceStartIndex].startTimeMs.toDouble() -
                        (target[group.targetStartIndex].startTimeMs.toDouble() + offsetMs),
                )
            }
            residuals.sort()
            residuals[residuals.size / 2]
        } else {
            medianGroupResidualMs
        }
        return copy(
            cues = buildUniformDelayCues(
                target = target,
                offsetMs = offsetMs.roundToLong(),
            ),
            alignmentInterceptMs = offsetMs,
            medianGroupResidualMs = refinedResidual,
        )
    }

    internal val WIDE_PROBE_SCALES = doubleArrayOf(
        1.0,
        25.0 / 23.976,
        23.976 / 25.0,
    )

    internal class SparsePeakCandidate(
        val scale: Double,
        val offsetMs: Double,
        val score: Double,
        val matchRatio: Double,
        val activityCoverage: Double,
        val matchedCount: Int,
        val medianAbsResidualMs: Double,
        val segmentsPassed: Int,
        val longestSkipRun: Int,
    )

    internal val SPARSE_TARGET_SCALES = doubleArrayOf(
        1.0,
        25.0 / 23.976,
        23.976 / 25.0,
        25.0 / 24.0,
        24.0 / 25.0,
        24.0 / 23.976,
        23.976 / 24.0,
    )

    internal class ActivityTimeline(
        val binCount: Int,
        val packed: LongArray,
        val wordPrefix: IntArray,
        val activeCount: Int,
        val firstActive: Int,
        val lastActive: Int,
    ) {
        val lastIndex: Int get() = binCount - 1

        fun prefixCount(exclusiveBin: Int): Int {
            val wordIndex = exclusiveBin ushr 6
            val bitIndex = exclusiveBin and 63
            val base = wordPrefix[wordIndex]
            if (bitIndex == 0) return base
            return base + (packed[wordIndex] and ((1L shl bitIndex) - 1L)).countOneBits()
        }
    }

    internal class PreparedActivity(
        val coarse: ActivityTimeline,
        val fine: ActivityTimeline,
        /** Sorted cue start times, for breaking ties between equally overlapping delays. */
        val starts: LongArray = LongArray(0),
    ) {
        private val scaledCoarseLock = Any()
        private var scaledCoarseCache: MutableMap<Double, ActivityTimeline?>? = null

        fun scaledCoarse(scale: Double, cues: List<SubtitleSyncCue>): ActivityTimeline? {
            if (scale == 1.0) return coarse
            synchronized(scaledCoarseLock) {
                val map = scaledCoarseCache
                if (map != null && map.containsKey(scale)) {
                    return map[scale]
                }
            }
            val built = buildActivityTimeline(cues, scale, ACTIVITY_COARSE_BIN_MS)
            synchronized(scaledCoarseLock) {
                val map = scaledCoarseCache ?: HashMap<Double, ActivityTimeline?>(8).also {
                    scaledCoarseCache = it
                }
                map[scale] = built
            }
            return built
        }
    }

    internal data class ActivityCandidate(
        val scale: Double,
        val interceptMs: Long,
        val score: Double,
    )

    internal class DelayOnlySearchSeed(
        val coarse: ActivityCandidate,
        val margin: Double,
        fine: ActivityCandidate?,
        /** Ends of the run of coarse delays that tie with [coarse]. */
        val tieStartMs: Long = coarse.interceptMs,
        val tieEndMs: Long = coarse.interceptMs,
    ) {
        @Volatile
        internal var cachedFine: ActivityCandidate? = fine

        val fine: ActivityCandidate? get() = cachedFine

        fun copy(fine: ActivityCandidate? = this.cachedFine): DelayOnlySearchSeed =
            DelayOnlySearchSeed(
                coarse = coarse,
                margin = margin,
                fine = fine,
                tieStartMs = tieStartMs,
                tieEndMs = tieEndMs,
            )
    }

    internal data class DelayOnlySearchEvidence(
        /** Coarse score per offset, where index 0 is [firstOffsetBins]; NaN when unscorable. */
        val coarseScores: DoubleArray,
        val firstOffsetBins: Int,
        val seed: DelayOnlySearchSeed,
    )

    internal data class ActivityAlignment(
        val scale: Double,
        val interceptMs: Double,
        val score: Double,
        val margin: Double,
        val delayOnlySeed: DelayOnlySearchSeed?,
    )

    internal val EMPTY_INT_ARRAY = IntArray(0)

    internal const val DP_CODE_START: Byte = 1
    internal const val DP_CODE_SKIP_REF: Byte = 2
    internal const val DP_CODE_SKIP_TGT: Byte = 3
    internal const val DP_CODE_GROUP_1_1: Byte = 4
    internal const val DP_CODE_GROUP_1_2: Byte = 5
    internal const val DP_CODE_GROUP_2_1: Byte = 6
    internal const val DP_CODE_GROUP_1_3: Byte = 7
    internal const val DP_CODE_GROUP_3_1: Byte = 8
    internal const val DP_CODE_GROUP_2_2: Byte = 9
}

internal data class AutoSyncRetimePhaseTimings(
    val path: String,
    val prepareActivityMs: Long,
    val delayValidationMs: Long,
    val activitySearchMs: Long,
    val dpMs: Long,
    val validationMs: Long,
    val totalMs: Long,
)
internal data class AutoSyncCueGroup(
    val referenceStartIndex: Int,
    val referenceCount: Int,
    val targetStartIndex: Int,
    val targetCount: Int,
    val cost: Double,
)

internal data class AutoSyncRetimedCue(
    val originalStartTimeMs: Long,
    val originalEndTimeMs: Long,
    val startTimeMs: Long,
    val endTimeMs: Long,
)

internal data class AutoSyncDelayOnlyAlignment(
    val offsetMs: Double,
    val score: Double,
    val margin: Double,
    val segmentsPassed: Int,
    val stableSegmentMarginOverride: Boolean = false,
)

/** Cumulative correction relative to the global transform, from this original time onward. */
internal data class AutoSyncTimingEdit(val startMs: Long, val shiftMs: Double)

internal data class AutoSyncTimelineRetimeResult(
    val cues: List<AutoSyncRetimedCue>,
    val groups: List<AutoSyncCueGroup>,
    val targetCoverage: Double,
    val referenceCoverage: Double,
    val skippedTargetCues: Int,
    val skippedReferenceCues: Int,
    val longestTargetSkipRun: Int,
    val averageGroupCost: Double,
    val oneToOneGroups: Int,
    val oneToTwoGroups: Int,
    val twoToOneGroups: Int,
    val oneToThreeGroups: Int,
    val threeToOneGroups: Int,
    val twoToTwoGroups: Int,
    val confident: Boolean,
    val alignmentSource: String = "provided",
    val alignmentScale: Double = 1.0,
    val alignmentInterceptMs: Double = 0.0,
    val edits: List<AutoSyncTimingEdit> = emptyList(),
    val activityScore: Double = 0.0,
    val activityMargin: Double = 0.0,
    val coverageSegmentsPassed: Int = 0,
    val simpleGroupRatio: Double = 0.0,
    val localizedMismatchIgnored: Boolean = false,
    /** Median |offset| matched groups still needed after the alignment transform. */
    val medianGroupResidualMs: Double = 0.0,
    /** Failed confidence gates; null when confident. */
    val rejectReason: String? = null,
)

/**
 * Largest correction the alignment transform applies anywhere in the subtitle's span.
 * The extremes of each linear section occur at its endpoints.
 */
internal fun AutoSyncTimelineRetimeResult.maxAlignmentShiftMs(): Double {
    if (alignmentSource == "verified-drift") {
        return cues.maxOfOrNull { abs(it.startTimeMs - it.originalStartTimeMs) }?.toDouble()
            ?: abs(alignmentInterceptMs)
    }
    fun shiftAt(timeMs: Long): Double =
        abs((alignmentScale - 1.0) * timeMs + alignmentInterceptMs)
    val first = cues.firstOrNull()?.originalStartTimeMs ?: return abs(alignmentInterceptMs)
    val last = cues.last().originalStartTimeMs
    var largest = shiftAt(first)
    var shift = 0.0
    fun corrected(time: Long) = abs((alignmentScale - 1.0) * time + alignmentInterceptMs + shift)
    for (edit in edits) {
        largest = max(largest, corrected(edit.startMs))
        shift = edit.shiftMs
        largest = max(largest, corrected(edit.startMs))
    }
    return max(largest, corrected(last))
}

private const val TRANSFORM_DISAGREEMENT_MS = 300.0

/**
 * Arbitrates two confident alignments of the same target made against different references.
 * When their transforms disagree by more than [TRANSFORM_DISAGREEMENT_MS] anywhere on the
 * target, at most one is right, and the one whose matched groups fit tighter wins. Returns null
 * when the transforms agree (or fit equally), leaving the normal quality ranking in charge.
 */
internal fun preferTighterFitOnDisagreement(
    candidate: AutoSyncTimelineRetimeResult,
    current: AutoSyncTimelineRetimeResult,
): Boolean? {
    if (!candidate.confident || !current.confident) return null
    val firstStartMs = candidate.cues.firstOrNull()?.originalStartTimeMs ?: return null
    val lastStartMs = candidate.cues.last().originalStartTimeMs

    fun gapAt(timeMs: Long): Double = abs(
        (candidate.alignmentScale - current.alignmentScale) * timeMs +
            candidate.alignmentInterceptMs - current.alignmentInterceptMs,
    )
    if (candidate.edits.isNotEmpty() || current.edits.isNotEmpty() ||
        candidate.alignmentSource == "verified-drift" || current.alignmentSource == "verified-drift"
    ) {
        if (candidate.cues.size != current.cues.size) return null
        val disagree = candidate.cues.indices.count { i ->
            abs(candidate.cues[i].startTimeMs - current.cues[i].startTimeMs) > TRANSFORM_DISAGREEMENT_MS
        }
        if (disagree < candidate.cues.size * 0.1) return null
    } else if (max(gapAt(firstStartMs), gapAt(lastStartMs)) <= TRANSFORM_DISAGREEMENT_MS) return null
    if (candidate.medianGroupResidualMs == current.medianGroupResidualMs) return null
    return candidate.medianGroupResidualMs < current.medianGroupResidualMs
}
