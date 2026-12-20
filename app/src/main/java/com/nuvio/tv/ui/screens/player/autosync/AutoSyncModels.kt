package com.nuvio.tv.ui.screens.player.autosync

import com.nuvio.tv.ui.screens.player.SubtitleSyncCue

internal data class AutoSyncSearchDiagnostics(
    val evaluatedPairs: Int,
    val peakPairWorkers: Int,
    val peakRetainedBytes: Long,
    val peakRetainedBodies: Int,
    val familiesCreated: Int,
)

internal enum class AutoSyncAnalysisOutcome {
    SUBTITLE_UNAVAILABLE,
    NO_SUBTITLE_TRACKS,
    NO_USABLE_REFERENCE,

    /** The selected subtitle clearly fits none of the video's references: it is out of sync with it. */
    NO_FIT,

    /** No confident match, but nothing shows that the selected subtitle does not fit. */
    INCONCLUSIVE,
}

internal data class AutoSyncResolvedTimeline(
    val subtitleUrl: String,
    val subtitleHeaders: Map<String, String>,
    val subtitleBody: String?,
    val timeline: AutoSyncTimelineRetimeResult,
    /** Applied before on this stream: the viewer's own delay since then is kept, not reset. */
    val reused: Boolean = false,
    val bodyDigest: Long = 0L,
    val partial: Boolean = false,
    val sampledReference: Boolean = false,
    val spanRatio: Double = 1.0,
    val qualityScore: Double = 0.0,
)

internal data class ReferenceTrack(
    val key: String,
    val language: String?,
    val cues: List<SubtitleSyncCue>,
    val label: String? = null,
    val selectionFlags: Int = 0,
    val roleFlags: Int = 0,
    val generation: Long = 0L,
    val estimatedEndStartsMs: Set<Long> = emptySet(),
    val sampled: Boolean = false,
)
