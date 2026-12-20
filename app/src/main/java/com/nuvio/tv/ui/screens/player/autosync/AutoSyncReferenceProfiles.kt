package com.nuvio.tv.ui.screens.player.autosync

import androidx.media3.common.C
import com.nuvio.tv.ui.screens.player.SubtitleSyncCue
import kotlinx.coroutines.delay
import kotlin.math.abs
import com.nuvio.tv.ui.screens.player.autosync.AutomaticSubtitleSync.ReferenceProfile
import com.nuvio.tv.ui.screens.player.autosync.AutomaticSubtitleSync.ReferenceTimingFingerprint
import com.nuvio.tv.ui.screens.player.autosync.AutomaticSubtitleSync.ReferenceTimingGroup
import com.nuvio.tv.ui.screens.player.autosync.AutomaticSubtitleSync.TimelineRetimeMatch

internal fun AutomaticSubtitleSync.distinctReferenceTracks(referenceTracks: List<ReferenceTrack>): List<ReferenceTrack> =
    groupEquivalentReferenceTimelines(referenceTracks)
        .mapNotNull { group ->
            group.members.minWithOrNull(
                compareBy<ReferenceTrack> { isSdhReferenceTrack(it) }
                    .thenBy { it.estimatedEndStartsMs.size }
                    .thenBy { it.key },
            )
        }

internal fun AutomaticSubtitleSync.groupEquivalentReferenceTimelines(
    referenceTracks: List<ReferenceTrack>,
): List<ReferenceTimingGroup> {
    val buckets = linkedMapOf<ReferenceTimingFingerprint, MutableList<ReferenceTimingGroup>>()
    referenceTracks.forEach { track ->
        val fingerprint = referenceTimingFingerprint(track.cues)
        val bucket = buckets.getOrPut(fingerprint) { mutableListOf() }
        val exactGroup = bucket.firstOrNull { group ->
            sameReferenceTiming(group.members.first().cues, track.cues)
        }
        if (exactGroup != null) exactGroup.members += track
        else bucket += ReferenceTimingGroup(mutableListOf(track))
    }
    return buckets.values.flatten()
}
internal fun AutomaticSubtitleSync.referenceTimingFingerprint(cues: List<SubtitleSyncCue>): ReferenceTimingFingerprint {
    var timingHash = 1_125_899_906_842_597L
    for (cue in cues) {
        timingHash = timingHash * 31L + cue.startTimeMs
        timingHash = timingHash * 31L + cue.endTimeMs
    }
    return ReferenceTimingFingerprint(
        cueCount = cues.size,
        firstStartMs = cues.firstOrNull()?.startTimeMs ?: -1L,
        lastStartMs = cues.lastOrNull()?.startTimeMs ?: -1L,
        timingHash = timingHash,
    )
}
internal fun AutomaticSubtitleSync.sameReferenceTiming(
    left: List<SubtitleSyncCue>,
    right: List<SubtitleSyncCue>,
): Boolean {
    if (left.size != right.size) return false
    return left.indices.all { index ->
        left[index].startTimeMs == right[index].startTimeMs &&
            left[index].endTimeMs == right[index].endTimeMs
    }
}
internal fun AutomaticSubtitleSync.buildReferenceProfile(track: ReferenceTrack): ReferenceProfile {
    val cueCount = track.cues.size
    val spanMs = referenceSpanMs(track.cues)
    val density = if (spanMs <= 0L) 0.0 else cueCount * 60_000.0 / spanMs

    var textCueCount = 0
    var dialogueCueCount = 0
    if (track.generation >= 0L) {
        for (cue in track.cues) {
            if (cue.text.isBlank()) continue
            textCueCount++
            if (isDialogueLikeReferenceCue(cue)) dialogueCueCount++
        }
    }
    val dialogueRatio =
        if (textCueCount == 0) 0.5 else dialogueCueCount.toDouble() / textCueCount

    val baseEligible =
        cueCount >= MIN_FULL_DIALOGUE_CUES &&
            spanMs >= MIN_FULL_DIALOGUE_CLASSIFICATION_SPAN_MS &&
            !isCommentaryReferenceTrack(track) &&
            !isDescriptiveReferenceTrack(track) &&
            (textCueCount < 4 || dialogueRatio >= MIN_FULL_DIALOGUE_TEXT_RATIO)
    val isForced = isForcedReferenceTrack(track)
    val fullDialogueCandidate =
        baseEligible &&
            (track.sampled || density >= MIN_FULL_DIALOGUE_DENSITY_PER_MINUTE)
    val fullDialogue =
        fullDialogueCandidate && !isForced
    val forcedCandidate =
        baseEligible && isForced
    val lowDensityDialogueCandidate =
        baseEligible &&
            !isForced &&
            !fullDialogue &&
            cueCount >= MIN_LOW_DENSITY_DIALOGUE_CUES &&
            density >= MIN_LOW_DENSITY_DENSITY_PER_MINUTE
    val unflaggedSparseCandidate =
        baseEligible &&
            !isForced &&
            !fullDialogue

    val dialogueRoleBonus =
        if ((track.roleFlags and C.ROLE_FLAG_TRANSCRIBES_DIALOG) != 0) 8.0 else 0.0
    val subtitleRoleBonus =
        if ((track.roleFlags and C.ROLE_FLAG_SUBTITLE) != 0) 4.0 else 0.0
    val sdhPenalty = if (isSdhReferenceTrack(track)) 5.0 else 0.0
    val rankingScore =
        cueCount * 2.0 +
            density.coerceAtMost(20.0) * 1.5 +
            dialogueRatio * 20.0 +
            dialogueRoleBonus +
            subtitleRoleBonus -
            sdhPenalty

    return ReferenceProfile(
        track = track,
        cueCount = cueCount,
        spanMs = spanMs,
        densityPerMinute = density,
        fullDialogueCandidate = fullDialogueCandidate,
        fullDialogue = fullDialogue,
        forcedCandidate = forcedCandidate,
        lowDensityDialogueCandidate = lowDensityDialogueCandidate,
        unflaggedSparseCandidate = unflaggedSparseCandidate,
        rankingScore = rankingScore,
    )
}
internal fun AutomaticSubtitleSync.orderReferenceProfiles(profiles: List<ReferenceProfile>): List<ReferenceProfile> =
    profiles.sortedWith(
        compareByDescending<ReferenceProfile> { it.fullDialogue }
            .thenByDescending { it.rankingScore }
            .thenBy { isSdhReferenceTrack(it.track) }
            .thenBy { it.track.key },
    )
internal fun AutomaticSubtitleSync.isForcedReferenceTrack(track: ReferenceTrack): Boolean {
    if ((track.selectionFlags and C.SELECTION_FLAG_FORCED) != 0) return true
    val label = track.label.orEmpty().lowercase()
    return label.contains("forced") ||
        label.contains("foreign only") ||
        label.contains("signs only") ||
        label.contains("songs only")
}
internal fun AutomaticSubtitleSync.isCommentaryReferenceTrack(track: ReferenceTrack): Boolean {
    if ((track.roleFlags and C.ROLE_FLAG_COMMENTARY) != 0) return true
    return track.label.orEmpty().contains("commentary", ignoreCase = true)
}
internal fun AutomaticSubtitleSync.isDescriptiveReferenceTrack(track: ReferenceTrack): Boolean {
    if ((track.roleFlags and C.ROLE_FLAG_DESCRIBES_VIDEO) != 0) return true
    val label = track.label.orEmpty().lowercase()
    return label.contains("audio description") || label.contains("descriptive subtitle")
}
internal fun AutomaticSubtitleSync.isDialogueLikeReferenceCue(cue: SubtitleSyncCue): Boolean {
    val text = normalizedCueText(cue.text)
    if (text.isBlank()) return false
    val parentheticalOnly =
        (text.startsWith("(") && text.endsWith(")")) ||
            (text.startsWith("[") && text.endsWith("]"))
    return !parentheticalOnly && text.any { it.isLetterOrDigit() }
}
internal fun AutomaticSubtitleSync.deduplicateReferenceCues(cues: List<SubtitleSyncCue>): List<SubtitleSyncCue> {
    if (cues.size < 2) return cues
    val sorted = cues.sortedBy { it.startTimeMs }
    val out = ArrayList<SubtitleSyncCue>(sorted.size)
    for (cue in sorted) {
        val previous = out.lastOrNull()
        if (
            previous != null &&
            abs(previous.startTimeMs - cue.startTimeMs) <= 125L &&
            (
                previous.text.isBlank() ||
                    cue.text.isBlank() ||
                    normalizedCueText(previous.text) == normalizedCueText(cue.text)
                )
        ) {
            if (previous.text.isBlank() && cue.text.isNotBlank()) out[out.lastIndex] = cue
        } else {
            out += cue
        }
    }
    return out
}
internal fun AutomaticSubtitleSync.normalizedCueText(text: String): String =
    text.replace('\r', ' ')
        .replace('\n', ' ')
        .replace(Regex("\\s+"), " ")
        .trim()
        .lowercase()
internal fun AutomaticSubtitleSync.referenceSpanMs(cues: List<SubtitleSyncCue>): Long =
    if (cues.size < 2) 0L else cues.last().endTimeMs - cues.first().startTimeMs

internal fun AutomaticSubtitleSync.outputMedianGroupResidualMs(
    reference: List<SubtitleSyncCue>,
    result: AutoSyncTimelineRetimeResult,
): Double {
    if (result.groups.isEmpty() || result.cues.isEmpty()) return result.medianGroupResidualMs
    val residuals = DoubleArray(result.groups.size) { gi ->
        val g = result.groups[gi]
        val refStart = reference[g.referenceStartIndex].startTimeMs.toDouble()
        val outStart = result.cues[g.targetStartIndex].startTimeMs.toDouble()
        kotlin.math.abs(refStart - outStart)
    }
    residuals.sort()
    return residuals[residuals.size / 2]
}
internal fun AutomaticSubtitleSync.directTimelineQualityScore(match: TimelineRetimeMatch): Double {
    val result = match.timeline
    val costScore = 1.0 / (1.0 + result.averageGroupCost.coerceAtLeast(0.0))
    val skipPenalty = result.longestTargetSkipRun.coerceAtMost(8) * 0.002
    val sdhPenalty = if (isSdhReferenceTrack(match.track)) 0.010 else 0.0
    // Smooth residual penalty from 0 ms upward so tighter cue-start fits consistently beat
    // looser fits, and clean uncut tracks beat edited tracks of otherwise similar quality.
    val residualPenalty = result.medianGroupResidualMs.coerceIn(0.0, 600.0) / 4_000.0
    val editPenalty = result.edits.size * 0.020
    return result.targetCoverage * 0.34 +
        result.referenceCoverage * 0.20 +
        costScore * 0.28 +
        result.simpleGroupRatio * 0.18 -
        skipPenalty -
        sdhPenalty -
        residualPenalty -
        editPenalty
}
internal fun AutomaticSubtitleSync.isExceptionalMatch(match: TimelineRetimeMatch): Boolean {
    val result = match.timeline
    return result.confident &&
        !match.partial &&
        !match.track.sampled &&
        result.edits.isEmpty() &&
        result.medianGroupResidualMs <= 120.0 &&
        directTimelineQualityScore(match) >= EXCEPTIONAL_MATCH_QUALITY &&
        result.targetCoverage >= EXCEPTIONAL_MATCH_TARGET_COVERAGE &&
        result.referenceCoverage >= EXCEPTIONAL_MATCH_REFERENCE_COVERAGE &&
        result.simpleGroupRatio >= EXCEPTIONAL_MATCH_SIMPLE_RATIO
}
internal fun AutomaticSubtitleSync.isStrongCheckpointMatch(
    match: TimelineRetimeMatch,
): Boolean {
    val result = match.timeline
    return result.confident &&
        directTimelineQualityScore(match) >= STRONG_CHECKPOINT_QUALITY &&
        result.targetCoverage >= STRONG_CHECKPOINT_TARGET_COVERAGE &&
        result.referenceCoverage >= STRONG_CHECKPOINT_REFERENCE_COVERAGE
}
internal fun AutomaticSubtitleSync.isAsymmetricReferenceCheckpointMatch(
    match: TimelineRetimeMatch,
    targetCueCount: Int,
): Boolean {
    if (targetCueCount <= 0) return false
    val result = match.timeline
    val referenceRatio = match.track.cues.size.toDouble() / targetCueCount.toDouble()

    return result.confident &&
        referenceRatio >= ASYMMETRIC_CHECKPOINT_MIN_REFERENCE_RATIO &&
        directTimelineQualityScore(match) >= ASYMMETRIC_CHECKPOINT_QUALITY &&
        result.targetCoverage >= ASYMMETRIC_CHECKPOINT_TARGET_COVERAGE &&
        result.referenceCoverage >= ASYMMETRIC_CHECKPOINT_REFERENCE_COVERAGE &&
        result.averageGroupCost <= ASYMMETRIC_CHECKPOINT_MAX_GROUP_COST &&
        result.simpleGroupRatio >= ASYMMETRIC_CHECKPOINT_SIMPLE_RATIO &&
        result.longestTargetSkipRun <= ASYMMETRIC_CHECKPOINT_MAX_TARGET_SKIP_RUN
}
internal fun AutomaticSubtitleSync.buildTimelineRetimeResult(
    track: ReferenceTrack,
    target: List<SubtitleSyncCue>,
    preparedReferenceActivity: AutoSyncTimelineRetimer.PreparedActivity?,
    preparedTargetActivity: AutoSyncTimelineRetimer.PreparedActivity?,
    delayOnlyHint: AutoSyncDelayOnlyAlignment? = null,
    delayOnlyEvidence: AutoSyncTimelineRetimer.DelayOnlySearchEvidence? = null,
    allowPrecomputedDelayFastPath: Boolean = true,
    allowDelayOnly: Boolean = true,
    cancellationCheck: (() -> Unit)? = null,
): AutoSyncTimelineRetimeResult? {
    if (track.sampled) {
        val alignment = AutoSyncSampledReferenceAligner.findDelay(
            reference = track.cues,
            target = target,
        ) ?: return null
        return AutoSyncTimelineRetimer.buildDelayOnlyTimeline(target, alignment).copy(
            alignmentSource = "sampled-delay",
            referenceCoverage = alignment.score,
        )
    }

    val relaxDelayMargin = AutoSyncTimelineRetimer.shouldRelaxDelayOnlyMargin(
        sdhReference = isSdhReferenceTrack(track),
        referenceSize = track.cues.size,
        targetSize = target.size,
    )

    return AutoSyncTimelineRetimer.retime(
        reference = track.cues,
        target = target,
        coarseScale = 1.0,
        coarseInterceptMs = 0.0,
        discoverAlignment = true,
        allowAmbiguousDelayOnlyMargin = relaxDelayMargin,
        referenceEstimatedEndStartsMs = track.estimatedEndStartsMs,
        preparedReferenceActivity = preparedReferenceActivity,
        preparedTargetActivity = preparedTargetActivity,
        precomputedDelayOnly = delayOnlyHint,
        precomputedDelayOnlyEvidence = delayOnlyEvidence,
        allowPrecomputedDelayFastPath = allowPrecomputedDelayFastPath,
        allowDelayOnly = allowDelayOnly,
        cancellationCheck = cancellationCheck,
    )
}
internal fun AutomaticSubtitleSync.stableHeaderIdentity(
    headers: Map<String, String>,
): List<Pair<String, String>> =
    headers.entries
        .sortedBy { it.key.lowercase() }
        .map { (key, value) -> key.lowercase() to value }
