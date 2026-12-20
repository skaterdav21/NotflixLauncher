package com.nuvio.tv.ui.screens.player.autosync

import com.nuvio.tv.ui.screens.player.SubtitleSyncCue
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong
import com.nuvio.tv.ui.screens.player.autosync.AutoSyncTimelineRetimer.BacktrackedGroups

internal fun AutoSyncTimelineRetimer.finalizeDiscoveredResult(
    result: AutoSyncTimelineRetimeResult,
    referenceSize: Int,
    targetSize: Int,
    candidateScale: Double,
    candidateInterceptMs: Double,
    candidateActivityScore: Double,
    candidateActivityMargin: Double,
    delayOnly: Boolean,
    allowAmbiguousDelayOnlyMargin: Boolean,
): AutoSyncTimelineRetimeResult {
    val coverageSegments = coverageSegmentsPassed(result, targetSize)
    val simpleRatio = structuralGroupRatio(
        result = result,
        referenceSize = referenceSize,
        targetSize = targetSize,
    )
    val smallSample = targetSize < SMALL_SAMPLE_CUE_LIMIT
    val requiredActivityScore =
        if (smallSample) SMALL_SAMPLE_ACTIVITY_MIN_SCORE else ACTIVITY_MIN_SCORE
    val requiredActivityMargin =
        if (smallSample) SMALL_SAMPLE_ACTIVITY_MIN_MARGIN else ACTIVITY_MIN_MARGIN
    val requiredCoverageSegments =
        if (smallSample) SMALL_SAMPLE_REQUIRED_COVERAGE_SEGMENTS else 3
    val activityMarginAccepted =
        candidateActivityMargin >= requiredActivityMargin ||
            (delayOnly && allowAmbiguousDelayOnlyMargin)

    // A long unmatched target run alone is tolerated when every other gate passes: it is
    // typically localized content the reference lacks (lyrics, credits, sign translations).
    val matchedTargetCount = targetSize - result.skippedTargetCues
    val skipRunOnlyFailure =
        !result.confident &&
            result.longestTargetSkipRun > MAX_LONGEST_TARGET_SKIP_RUN &&
            matchedTargetCount >= min(MIN_MATCHED_TARGET_CUES, targetSize) &&
            result.targetCoverage >= MIN_TARGET_COVERAGE &&
            result.averageGroupCost <= MAX_AVERAGE_GROUP_COST

    // Symmetric acceptance for targets with substantial extra cues absent from the reference
    // (unbracketed SDH, extra signs/lyrics, TV recaps): accept only when virtually the entire
    // reference matches tightly across all three reference thirds and activity gates pass.
    val needsAsymmetricExtraTargetCheck =
        result.targetCoverage < DISCOVERED_MIN_TARGET_COVERAGE ||
            coverageSegments < requiredCoverageSegments ||
            !result.confident
    val asymmetricExtraTargetAccepted =
        needsAsymmetricExtraTargetCheck &&
            referenceSize >= ASYMMETRIC_EXTRA_TARGET_MIN_CUES &&
            targetSize >= ASYMMETRIC_EXTRA_TARGET_MIN_CUES &&
            matchedTargetCount >= min(MIN_MATCHED_TARGET_CUES, targetSize) &&
            result.referenceCoverage >= ASYMMETRIC_EXTRA_TARGET_MIN_REF_COVERAGE &&
            result.targetCoverage >= ASYMMETRIC_EXTRA_TARGET_MIN_TARGET_COVERAGE &&
            result.averageGroupCost <= ASYMMETRIC_EXTRA_TARGET_MAX_AVERAGE_GROUP_COST &&
            simpleRatio >= DISCOVERED_MIN_SIMPLE_GROUP_RATIO &&
            candidateActivityScore >= requiredActivityScore &&
            activityMarginAccepted &&
            referenceCoverageSegmentsPassed(result, referenceSize) >= 3

    val rejectReasons = buildList {
        if (!skipRunOnlyFailure && !asymmetricExtraTargetAccepted) result.rejectReason?.let(::add)
        if (candidateActivityScore < requiredActivityScore) {
            add("activityScore=${round3(candidateActivityScore)}<$requiredActivityScore")
        }
        if (!activityMarginAccepted) {
            add("activityMargin=${round3(candidateActivityMargin)}<$requiredActivityMargin")
        }
        if (!asymmetricExtraTargetAccepted && coverageSegments < requiredCoverageSegments) {
            add("coverageSegments=$coverageSegments<$requiredCoverageSegments")
        }
        if (!asymmetricExtraTargetAccepted && result.targetCoverage < DISCOVERED_MIN_TARGET_COVERAGE) {
            add(
                "targetCoverage=${round3(result.targetCoverage)}" +
                    "<$DISCOVERED_MIN_TARGET_COVERAGE",
            )
        }
        if (result.averageGroupCost > DISCOVERED_MAX_AVERAGE_GROUP_COST) {
            add(
                "avgGroupCost=${round3(result.averageGroupCost)}" +
                    ">$DISCOVERED_MAX_AVERAGE_GROUP_COST",
            )
        }
        if (simpleRatio < DISCOVERED_MIN_SIMPLE_GROUP_RATIO) {
            add("simpleRatio=${round3(simpleRatio)}<$DISCOVERED_MIN_SIMPLE_GROUP_RATIO")
        }
    }.distinct()
    val confirmed = rejectReasons.isEmpty()

    return result.copy(
        confident = confirmed,
        localizedMismatchIgnored = confirmed && (skipRunOnlyFailure || asymmetricExtraTargetAccepted),
        rejectReason = rejectReasons.joinToString(",").ifEmpty { null },
        alignmentSource = if (delayOnly) "delay-only-validated" else "activity-correlation",
        alignmentScale = candidateScale,
        alignmentInterceptMs = candidateInterceptMs,
        activityScore = candidateActivityScore,
        activityMargin = candidateActivityMargin,
        coverageSegmentsPassed = if (asymmetricExtraTargetAccepted) max(coverageSegments, 3) else coverageSegments,
        simpleGroupRatio = simpleRatio,
    )
}
internal fun AutoSyncTimelineRetimer.retimeWithSeed(
    reference: List<SubtitleSyncCue>,
    target: List<SubtitleSyncCue>,
    coarseScale: Double,
    coarseInterceptMs: Double,
    referenceEstimatedEndStartsMs: Set<Long>,
    skipCueMaterialization: Boolean = false,
    cancellationCheck: (() -> Unit)? = null,
): AutoSyncTimelineRetimeResult? {
    val refSize = reference.size
    val tgtSize = target.size
    if (refSize < MIN_CUES || tgtSize < MIN_CUES) return null
    if (!coarseScale.isFinite() || coarseScale !in 0.85..1.15) return null
    if (!coarseInterceptMs.isFinite()) return null

    val hasEstimatedEnds = referenceEstimatedEndStartsMs.isNotEmpty()
    val referenceStarts = DoubleArray(refSize)
    val referenceEnds = DoubleArray(refSize)
    val estimatedEndPrefix = if (hasEstimatedEnds) IntArray(refSize + 1) else EMPTY_INT_ARRAY
    for (index in 0 until refSize) {
        if ((index and 0xFF) == 0) cancellationCheck?.invoke()
        val cue = reference[index]
        referenceStarts[index] = cue.startTimeMs.toDouble()
        referenceEnds[index] = cue.endTimeMs.toDouble()
        if (hasEstimatedEnds) {
            estimatedEndPrefix[index + 1] =
                estimatedEndPrefix[index] +
                    if (cue.startTimeMs in referenceEstimatedEndStartsMs) 1 else 0
        }
    }

    val transformedTargetStarts = DoubleArray(tgtSize)
    val transformedTargetEnds = DoubleArray(tgtSize)
    for (index in 0 until tgtSize) {
        if ((index and 0xFF) == 0) cancellationCheck?.invoke()
        val cue = target[index]
        transformedTargetStarts[index] =
            transformTimeDouble(cue.startTimeMs, coarseScale, coarseInterceptMs)
        transformedTargetEnds[index] =
            transformTimeDouble(cue.endTimeMs, coarseScale, coarseInterceptMs)
    }

    val centers = computeDpCenters(
        reference = reference,
        transformedTargetStarts = transformedTargetStarts,
        transformedTargetEnds = transformedTargetEnds,
    )
    val rowCount = tgtSize + 1
    val rowStarts = IntArray(rowCount)
    val rowEnds = IntArray(rowCount)
    val rowOffsets = IntArray(rowCount + 1)
    var totalCells = 0
    for (t in 0..tgtSize) {
        var start = if (t == 0) 0 else max(0, centers[t] - BAND_RADIUS_CUES)
        val end = min(refSize, centers[t] + BAND_RADIUS_CUES)
        // Bridge unsubtitled reference blocks (songs, credits, SDH bursts) up to
        // DP_MAX_GAP_BRIDGE_CUES cues without disconnecting the banded DP.
        if (t > 0 && centers[t] - centers[t - 1] in (BAND_RADIUS_CUES + 1)..DP_MAX_GAP_BRIDGE_CUES) {
            start = min(start, max(0, centers[t - 1] - BAND_RADIUS_CUES))
        }
        rowStarts[t] = start
        rowEnds[t] = end
        rowOffsets[t] = totalCells
        totalCells += end - start + 1
    }
    rowOffsets[rowCount] = totalCells

    val transitionCodes = ByteArray(totalCells)
    val bestFinalRef = fillBandedDp(
        refSize = refSize,
        tgtSize = tgtSize,
        referenceStarts = referenceStarts,
        referenceEnds = referenceEnds,
        estimatedEndPrefix = estimatedEndPrefix,
        hasEstimatedEnds = hasEstimatedEnds,
        transformedTargetStarts = transformedTargetStarts,
        transformedTargetEnds = transformedTargetEnds,
        rowStarts = rowStarts,
        rowEnds = rowEnds,
        rowOffsets = rowOffsets,
        transitionCodes = transitionCodes,
        cancellationCheck = cancellationCheck,
    )
    if (bestFinalRef < 0) return null

    val backtracked = backtrackDpGroups(
        bestFinalRef = bestFinalRef,
        tgtSize = tgtSize,
        referenceStarts = referenceStarts,
        referenceEnds = referenceEnds,
        estimatedEndPrefix = estimatedEndPrefix,
        hasEstimatedEnds = hasEstimatedEnds,
        transformedTargetStarts = transformedTargetStarts,
        transformedTargetEnds = transformedTargetEnds,
        rowStarts = rowStarts,
        rowEnds = rowEnds,
        rowOffsets = rowOffsets,
        transitionCodes = transitionCodes,
    ) ?: return null

    return buildRetimeResultFromGroups(
        reference = reference,
        target = target,
        referenceStarts = referenceStarts,
        transformedTargetStarts = transformedTargetStarts,
        transformedTargetEnds = transformedTargetEnds,
        backtracked = backtracked,
        skipCueMaterialization = skipCueMaterialization,
    )
}
internal fun AutoSyncTimelineRetimer.computeDpCenters(
    reference: List<SubtitleSyncCue>,
    transformedTargetStarts: DoubleArray,
    transformedTargetEnds: DoubleArray,
): IntArray {
    val refSize = reference.size
    val tgtSize = transformedTargetStarts.size
    val centers = IntArray(tgtSize + 1)
    var centerScan = 0
    for (targetIndex in 0 until tgtSize) {
        val predictedStart =
            transformedTargetStarts[targetIndex].roundToLong().coerceAtLeast(0L)
        if (centerScan > 0 && reference[centerScan - 1].startTimeMs >= predictedStart) {
            centerScan = lowerBoundReference(reference, predictedStart)
        } else {
            while (centerScan < refSize && reference[centerScan].startTimeMs < predictedStart) {
                centerScan++
            }
        }
        centers[targetIndex] = centerScan
    }
    val predictedEnd =
        transformedTargetEnds[tgtSize - 1].roundToLong().coerceAtLeast(0L)
    centers[tgtSize] = lowerBoundReference(reference, predictedEnd)
    return centers
}
internal fun AutoSyncTimelineRetimer.fillBandedDp(
    refSize: Int,
    tgtSize: Int,
    referenceStarts: DoubleArray,
    referenceEnds: DoubleArray,
    estimatedEndPrefix: IntArray,
    hasEstimatedEnds: Boolean,
    transformedTargetStarts: DoubleArray,
    transformedTargetEnds: DoubleArray,
    rowStarts: IntArray,
    rowEnds: IntArray,
    rowOffsets: IntArray,
    transitionCodes: ByteArray,
    cancellationCheck: (() -> Unit)?,
): Int {
    // Rolling 4-row cost arrays keep active DP costs inside L1 cache (~1.8 KB).
    val bandWidth = BAND_RADIUS_CUES * 2 + 1
    fun rowAllocWidth(row: Int): Int =
        if (row <= tgtSize) max(bandWidth, rowEnds[row] - rowStarts[row] + 1) else bandWidth
    var costs0 = DoubleArray(rowAllocWidth(0)) { Double.POSITIVE_INFINITY }
    var costs1 = DoubleArray(rowAllocWidth(1)) { Double.POSITIVE_INFINITY }
    var costs2 = DoubleArray(rowAllocWidth(2)) { Double.POSITIVE_INFINITY }
    var costs3 = DoubleArray(rowAllocWidth(3)) { Double.POSITIVE_INFINITY }
    var minReach0 = 0
    var minReach1 = Int.MAX_VALUE
    var minReach2 = Int.MAX_VALUE
    var minReach3 = Int.MAX_VALUE

    costs0[0] = 0.0
    transitionCodes[0] = DP_CODE_START

    for (t in 0..tgtSize) {
        if ((t and 15) == 0) cancellationCheck?.invoke()
        val curStart = rowStarts[t]
        val curEnd = rowEnds[t]
        val curOff = rowOffsets[t]
        var r = minReach0

        if (r <= curEnd) {
            val hasT1 = t < tgtSize
            val hasT2 = t + 1 < tgtSize
            val hasT3 = t + 2 < tgtSize
            val s1 = if (hasT1) rowStarts[t + 1] else 0
            val e1 = if (hasT1) rowEnds[t + 1] else -1
            val o1 = if (hasT1) rowOffsets[t + 1] else 0
            val s2 = if (hasT2) rowStarts[t + 2] else 0
            val e2 = if (hasT2) rowEnds[t + 2] else -1
            val o2 = if (hasT2) rowOffsets[t + 2] else 0
            val s3 = if (hasT3) rowStarts[t + 3] else 0
            val e3 = if (hasT3) rowEnds[t + 3] else -1
            val o3 = if (hasT3) rowOffsets[t + 3] else 0

            val tgtStart = if (hasT1) transformedTargetStarts[t] else 0.0
            val tgtEnd1 = if (hasT1) transformedTargetEnds[t] else 0.0
            val tgtDur1 = if (hasT1) max(1.0, tgtEnd1 - tgtStart) else 1.0
            val tgtMid1 = if (hasT1) (tgtStart + tgtEnd1) * 0.5 else 0.0
            val tgtEnd2 = if (hasT2) transformedTargetEnds[t + 1] else 0.0
            val tgtDur2 = if (hasT2) max(1.0, tgtEnd2 - tgtStart) else 1.0
            val tgtMid2 = if (hasT2) (tgtStart + tgtEnd2) * 0.5 else 0.0
            val tgtEnd3 = if (hasT3) transformedTargetEnds[t + 2] else 0.0
            val tgtDur3 = if (hasT3) max(1.0, tgtEnd3 - tgtStart) else 1.0
            val tgtMid3 = if (hasT3) (tgtStart + tgtEnd3) * 0.5 else 0.0

            while (r <= curEnd) {
                val cellCost = costs0[r - curStart]
                if (cellCost != Double.POSITIVE_INFINITY) {
                    if (r < curEnd) {
                        val nextIdx = r + 1 - curStart
                        val cand = cellCost + SKIP_REFERENCE_COST
                        if (cand + 1e-9 < costs0[nextIdx]) {
                            costs0[nextIdx] = cand
                            transitionCodes[curOff + nextIdx] = DP_CODE_SKIP_REF
                        }
                    }

                    if (hasT1 && r in s1..e1) {
                        val nextIdx = r - s1
                        val cand = cellCost + SKIP_TARGET_COST
                        if (cand + 1e-9 < costs1[nextIdx]) {
                            costs1[nextIdx] = cand
                            transitionCodes[o1 + nextIdx] = DP_CODE_SKIP_TGT
                            if (r < minReach1) minReach1 = r
                        }
                    }

                    if (hasT1 && r < refSize) {
                        val refStart = referenceStarts[r]
                        val startError = abs(refStart - tgtStart) * INV_START_END_TOLERANCE_MS
                        if (startError * 0.34 <= MAX_GROUP_COST) {
                            val estBase = if (hasEstimatedEnds) estimatedEndPrefix[r] else 0

                            val r1 = r + 1
                            val in11 = r1 in s1..e1
                            val in12 = hasT2 && r1 in s2..e2
                            val in13 = hasT3 && r1 in s3..e3
                            if (in11 || in12 || in13) {
                                val refEnd = referenceEnds[r]
                                val refDur = max(1.0, refEnd - refStart)
                                val refMid = (refStart + refEnd) * 0.5
                                val est = hasEstimatedEnds && estimatedEndPrefix[r1] != estBase
                                val minStart = startError * if (est) 0.58 else 0.34
                                if (in11 && relaxGroup(
                                        cellCost, minStart, 0.0, startError,
                                        refEnd, refDur, refMid, tgtEnd1, tgtDur1, tgtMid1, est,
                                        costs1, r1 - s1, transitionCodes, o1 + r1 - s1, DP_CODE_GROUP_1_1,
                                    ) && r1 < minReach1
                                ) minReach1 = r1
                                if (in12 && relaxGroup(
                                        cellCost, minStart, GROUP_COMPLEXITY_COST, startError,
                                        refEnd, refDur, refMid, tgtEnd2, tgtDur2, tgtMid2, est,
                                        costs2, r1 - s2, transitionCodes, o2 + r1 - s2, DP_CODE_GROUP_1_2,
                                    ) && r1 < minReach2
                                ) minReach2 = r1
                                if (in13 && relaxGroup(
                                        cellCost, minStart, GROUP_COMPLEXITY_COST * 2.0, startError,
                                        refEnd, refDur, refMid, tgtEnd3, tgtDur3, tgtMid3, est,
                                        costs3, r1 - s3, transitionCodes, o3 + r1 - s3, DP_CODE_GROUP_1_3,
                                    ) && r1 < minReach3
                                ) minReach3 = r1
                            }

                            val r2 = r + 2
                            if (r2 <= refSize) {
                                val in21 = r2 in s1..e1
                                val in22 = hasT2 && r2 in s2..e2
                                if (in21 || in22) {
                                    val refEnd = referenceEnds[r + 1]
                                    val refDur = max(1.0, refEnd - refStart)
                                    val refMid = (refStart + refEnd) * 0.5
                                    val est = hasEstimatedEnds && estimatedEndPrefix[r2] != estBase
                                    val minStart = startError * if (est) 0.58 else 0.34
                                    if (in21 && relaxGroup(
                                            cellCost, minStart, GROUP_COMPLEXITY_COST, startError,
                                            refEnd, refDur, refMid, tgtEnd1, tgtDur1, tgtMid1, est,
                                            costs1, r2 - s1, transitionCodes, o1 + r2 - s1, DP_CODE_GROUP_2_1,
                                        ) && r2 < minReach1
                                    ) minReach1 = r2
                                    if (in22 && relaxGroup(
                                            cellCost, minStart, GROUP_COMPLEXITY_COST * 2.0, startError,
                                            refEnd, refDur, refMid, tgtEnd2, tgtDur2, tgtMid2, est,
                                            costs2, r2 - s2, transitionCodes, o2 + r2 - s2, DP_CODE_GROUP_2_2,
                                        ) && r2 < minReach2
                                    ) minReach2 = r2
                                }
                            }

                            val r3 = r + 3
                            if (r3 <= refSize && r3 in s1..e1) {
                                val refEnd = referenceEnds[r + 2]
                                val refDur = max(1.0, refEnd - refStart)
                                val refMid = (refStart + refEnd) * 0.5
                                val est = hasEstimatedEnds && estimatedEndPrefix[r3] != estBase
                                val minStart = startError * if (est) 0.58 else 0.34
                                if (relaxGroup(
                                        cellCost, minStart, GROUP_COMPLEXITY_COST * 2.0, startError,
                                        refEnd, refDur, refMid, tgtEnd1, tgtDur1, tgtMid1, est,
                                        costs1, r3 - s1, transitionCodes, o1 + r3 - s1, DP_CODE_GROUP_3_1,
                                    ) && r3 < minReach1
                                ) minReach1 = r3
                            }
                        }
                    }
                }
                r++
            }
        }

        if (t < tgtSize) {
            val nextRowWidth = rowAllocWidth(t + 4)
            val recycled = if (costs0.size == nextRowWidth) costs0 else DoubleArray(nextRowWidth)
            recycled.fill(Double.POSITIVE_INFINITY)
            costs0 = costs1
            costs1 = costs2
            costs2 = costs3
            costs3 = recycled
            minReach0 = minReach1
            minReach1 = minReach2
            minReach2 = minReach3
            minReach3 = Int.MAX_VALUE
        }
    }

    val finalStart = rowStarts[tgtSize]
    val finalEnd = rowEnds[tgtSize]
    var bestFinalRef = -1
    var bestFinalCost = Double.POSITIVE_INFINITY
    for (refIdx in finalStart..finalEnd) {
        val cost = costs0[refIdx - finalStart]
        if (cost < bestFinalCost) {
            bestFinalCost = cost
            bestFinalRef = refIdx
        }
    }
    return bestFinalRef
}
internal fun AutoSyncTimelineRetimer.relaxGroup(
    cellCost: Double,
    minStartTerm: Double,
    complexityCost: Double,
    startError: Double,
    refEnd: Double,
    refDur: Double,
    refMid: Double,
    tgtEnd: Double,
    tgtDur: Double,
    tgtMid: Double,
    referenceEndEstimated: Boolean,
    destCosts: DoubleArray,
    destIdx: Int,
    transitionCodes: ByteArray,
    codeIdx: Int,
    code: Byte,
): Boolean {
    val currentBest = destCosts[destIdx]
    val lowerBound = cellCost + minStartTerm + complexityCost
    if (lowerBound + 1e-9 >= currentBest) return false
    val gc = computeGroupCost(
        startError, refEnd, refDur, refMid,
        tgtEnd, tgtDur, tgtMid, referenceEndEstimated,
    )
    if (gc > MAX_GROUP_COST) return false
    val cand = cellCost + gc + complexityCost
    if (cand + 1e-9 < currentBest) {
        destCosts[destIdx] = cand
        transitionCodes[codeIdx] = code
        return true
    }
    return false
}
internal fun AutoSyncTimelineRetimer.backtrackDpGroups(
    bestFinalRef: Int,
    tgtSize: Int,
    referenceStarts: DoubleArray,
    referenceEnds: DoubleArray,
    estimatedEndPrefix: IntArray,
    hasEstimatedEnds: Boolean,
    transformedTargetStarts: DoubleArray,
    transformedTargetEnds: DoubleArray,
    rowStarts: IntArray,
    rowEnds: IntArray,
    rowOffsets: IntArray,
    transitionCodes: ByteArray,
): BacktrackedGroups? {
    val groups = ArrayList<AutoSyncCueGroup>(tgtSize)
    var btRef = bestFinalRef
    var btTgt = tgtSize
    var guard = 0
    val guardLimit = (tgtSize + 1) * 8 + bestFinalRef * 2 + 32
    var oneToOne = 0
    var oneToTwo = 0
    var twoToOne = 0
    var oneToThree = 0
    var threeToOne = 0
    var twoToTwo = 0
    var groupCostSum = 0.0

    while (btRef != 0 || btTgt != 0) {
        if (++guard > guardLimit) return null
        if (btTgt !in 0..tgtSize) return null
        val rs = rowStarts[btTgt]
        val re = rowEnds[btTgt]
        if (btRef < rs || btRef > re) return null
        val code = transitionCodes[rowOffsets[btTgt] + (btRef - rs)]
        when (code) {
            DP_CODE_SKIP_REF -> btRef -= 1
            DP_CODE_SKIP_TGT -> btTgt -= 1
            DP_CODE_GROUP_1_1,
            DP_CODE_GROUP_1_2,
            DP_CODE_GROUP_2_1,
            DP_CODE_GROUP_1_3,
            DP_CODE_GROUP_3_1,
            DP_CODE_GROUP_2_2,
            -> {
                val rc: Int
                val tc: Int
                when (code) {
                    DP_CODE_GROUP_1_1 -> { rc = 1; tc = 1; oneToOne++ }
                    DP_CODE_GROUP_1_2 -> { rc = 1; tc = 2; oneToTwo++ }
                    DP_CODE_GROUP_2_1 -> { rc = 2; tc = 1; twoToOne++ }
                    DP_CODE_GROUP_1_3 -> { rc = 1; tc = 3; oneToThree++ }
                    DP_CODE_GROUP_3_1 -> { rc = 3; tc = 1; threeToOne++ }
                    else -> { rc = 2; tc = 2; twoToTwo++ }
                }
                val prevR = btRef - rc
                val prevT = btTgt - tc
                val gc = groupCost(
                    referenceStarts = referenceStarts,
                    referenceEnds = referenceEnds,
                    estimatedEndPrefix = estimatedEndPrefix,
                    hasEstimatedEnds = hasEstimatedEnds,
                    referenceIndex = prevR,
                    referenceCount = rc,
                    transformedTargetStarts = transformedTargetStarts,
                    transformedTargetEnds = transformedTargetEnds,
                    targetIndex = prevT,
                    targetCount = tc,
                )
                groupCostSum += gc
                groups += AutoSyncCueGroup(
                    referenceStartIndex = prevR,
                    referenceCount = rc,
                    targetStartIndex = prevT,
                    targetCount = tc,
                    cost = gc,
                )
                btRef = prevR
                btTgt = prevT
            }
            else -> return null
        }
    }

    if (groups.isEmpty()) return null
    groups.reverse()
    return BacktrackedGroups(
        groups = groups,
        groupCostSum = groupCostSum,
        oneToOne = oneToOne,
        oneToTwo = oneToTwo,
        twoToOne = twoToOne,
        oneToThree = oneToThree,
        threeToOne = threeToOne,
        twoToTwo = twoToTwo,
    )
}
internal fun AutoSyncTimelineRetimer.buildRetimeResultFromGroups(
    reference: List<SubtitleSyncCue>,
    target: List<SubtitleSyncCue>,
    referenceStarts: DoubleArray,
    transformedTargetStarts: DoubleArray,
    transformedTargetEnds: DoubleArray,
    backtracked: BacktrackedGroups,
    skipCueMaterialization: Boolean,
): AutoSyncTimelineRetimeResult {
    val refSize = reference.size
    val tgtSize = target.size
    val groups = backtracked.groups
    val matchedTarget = BooleanArray(tgtSize)
    val matchedReference = BooleanArray(refSize)
    var matchedTargetCount = 0
    var matchedReferenceCount = 0
    for (group in groups) {
        for (index in group.targetStartIndex until group.targetStartIndex + group.targetCount) {
            if (!matchedTarget[index]) { matchedTarget[index] = true; matchedTargetCount++ }
        }
        for (index in group.referenceStartIndex until group.referenceStartIndex + group.referenceCount) {
            if (!matchedReference[index]) { matchedReference[index] = true; matchedReferenceCount++ }
        }
    }

    val retimed: List<AutoSyncRetimedCue> = if (skipCueMaterialization) {
        emptyList()
    } else {
        val mutableRetimed = ArrayList<AutoSyncRetimedCue>(tgtSize)
        for (index in 0 until tgtSize) {
            val cue = target[index]
            val start = transformedTargetStarts[index].roundToLong().coerceAtLeast(0L)
            val end = transformedTargetEnds[index].roundToLong().coerceAtLeast(start + 1L)
            mutableRetimed += AutoSyncRetimedCue(cue.startTimeMs, cue.endTimeMs, start, end)
        }
        // Target ranges of groups are disjoint, so every shift can be read before any is applied.
        val rawShifts = LongArray(groups.size) { groupIndex ->
            val group = groups[groupIndex]
            reference[group.referenceStartIndex].startTimeMs -
                mutableRetimed[group.targetStartIndex].startTimeMs
        }
        val groupShifts = rejectLocalShiftOutliers(rawShifts)
        for (groupIndex in groups.indices) {
            transplantGroupTiming(groups[groupIndex], mutableRetimed, groupShifts[groupIndex])
        }
        // Keep output monotonic even when malformed source cues overlap backwards.
        var previousStart = Long.MIN_VALUE
        for (index in mutableRetimed.indices) {
            val cue = mutableRetimed[index]
            val start = max(cue.startTimeMs, previousStart)
            val end = max(cue.endTimeMs, start + 1L)
            if (start != cue.startTimeMs || end != cue.endTimeMs) {
                mutableRetimed[index] = cue.copy(startTimeMs = start, endTimeMs = end)
            }
            previousStart = start
        }
        // Preserve pre-existing overlaps, but never create new overlaps between sequential cues.
        for (index in 0 until mutableRetimed.lastIndex) {
            if (target[index].endTimeMs > target[index + 1].startTimeMs) continue
            val current = mutableRetimed[index]
            val next = mutableRetimed[index + 1]
            if (current.endTimeMs > next.startTimeMs && next.startTimeMs > current.startTimeMs) {
                mutableRetimed[index] = current.copy(endTimeMs = next.startTimeMs)
            }
        }
        mutableRetimed
    }

    val targetCoverage = matchedTargetCount.toDouble() / tgtSize
    val referenceCoverage = matchedReferenceCount.toDouble() / refSize
    val skippedTarget = tgtSize - matchedTargetCount
    val skippedReference = refSize - matchedReferenceCount
    val longestTargetSkipRun = longestFalseRun(matchedTarget)
    val averageGroupCost = backtracked.groupCostSum / groups.size

    // Offset each matched group still needs after the seed transform.
    val groupResiduals = DoubleArray(groups.size) { groupIndex ->
        val group = groups[groupIndex]
        abs(
            referenceStarts[group.referenceStartIndex] -
                transformedTargetStarts[group.targetStartIndex],
        )
    }
    groupResiduals.sort()

    val minMatchedTarget = min(MIN_MATCHED_TARGET_CUES, tgtSize)
    val rejectReasons = buildList {
        if (matchedTargetCount < minMatchedTarget) {
            add("matchedTarget=$matchedTargetCount<$minMatchedTarget")
        }
        if (targetCoverage < MIN_TARGET_COVERAGE) {
            add("targetCoverage=${round3(targetCoverage)}<$MIN_TARGET_COVERAGE")
        }
        if (averageGroupCost > MAX_AVERAGE_GROUP_COST) {
            add("avgGroupCost=${round3(averageGroupCost)}>$MAX_AVERAGE_GROUP_COST")
        }
        if (longestTargetSkipRun > MAX_LONGEST_TARGET_SKIP_RUN) {
            add("targetSkipRun=$longestTargetSkipRun>$MAX_LONGEST_TARGET_SKIP_RUN")
        }
    }
    val confident = rejectReasons.isEmpty()

    return AutoSyncTimelineRetimeResult(
        cues = retimed,
        groups = groups,
        targetCoverage = targetCoverage,
        referenceCoverage = referenceCoverage,
        skippedTargetCues = skippedTarget,
        skippedReferenceCues = skippedReference,
        longestTargetSkipRun = longestTargetSkipRun,
        averageGroupCost = averageGroupCost,
        oneToOneGroups = backtracked.oneToOne,
        oneToTwoGroups = backtracked.oneToTwo,
        twoToOneGroups = backtracked.twoToOne,
        oneToThreeGroups = backtracked.oneToThree,
        threeToOneGroups = backtracked.threeToOne,
        twoToTwoGroups = backtracked.twoToTwo,
        confident = confident,
        medianGroupResidualMs = groupResiduals[groupResiduals.size / 2],
        rejectReason = rejectReasons.joinToString(",").ifEmpty { null },
    )
}
internal fun AutoSyncTimelineRetimer.computeGroupCost(
    startError: Double,
    refEnd: Double,
    refDur: Double,
    refMid: Double,
    tgtEnd: Double,
    tgtDur: Double,
    tgtMid: Double,
    referenceEndEstimated: Boolean,
): Double {
    val endError = abs(refEnd - tgtEnd) * INV_START_END_TOLERANCE_MS
    val midpointError = abs(refMid - tgtMid) * INV_MIDPOINT_TOLERANCE_MS
    val durationError = abs(refDur - tgtDur) * INV_DURATION_TOLERANCE_MS
    return if (referenceEndEstimated) {
        startError * 0.58 +
            endError * 0.16 +
            midpointError * 0.16 +
            durationError * 0.10
    } else {
        startError * 0.34 +
            endError * 0.34 +
            midpointError * 0.18 +
            durationError * 0.14
    }
}
