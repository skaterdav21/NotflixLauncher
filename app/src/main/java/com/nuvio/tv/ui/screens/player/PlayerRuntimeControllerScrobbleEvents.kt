package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.data.repository.AddonPlayerAction
import com.nuvio.tv.data.repository.AddonPlayerEventTarget
import android.util.Log
import com.nuvio.tv.core.tracking.TRACKING_COMPLETION_BAR_PERCENT
import com.nuvio.tv.core.tracking.TRACKING_SCROBBLE_DIAGNOSTIC_TAG
import com.nuvio.tv.core.tracking.TrackingMediaKind
import com.nuvio.tv.core.tracking.TrackingMediaReference
import com.nuvio.tv.core.tracking.TrackingScrobbleAction
import com.nuvio.tv.core.tracking.TrackingScrobbleEvent
import com.nuvio.tv.core.tracking.buildTrackingMediaReference
import com.nuvio.tv.core.tracking.scrobbleDiagnosticIdentity
import com.nuvio.tv.data.mediaserver.ServerItemRef
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal fun PlayerRuntimeController.refreshScrobbleItem() {
    currentScrobbleItem = buildScrobbleItem()
    hasSentScrobbleStartForCurrentItem = false
    hasRequestedScrobbleStartForCurrentItem = false
    hasSentStartAboveCompletionBarForCurrentItem = false
    scrobbleStartRequestGeneration++
    hasSentCompletionScrobbleForCurrentItem = false
    hasOpenedScrobbleSessionForCurrentItem = false
    scrobbleStartProgressPercent = null
    scrobblePlaybackId = System.nanoTime()
    logScrobbleDiagnostic("item_refreshed")
}

internal fun PlayerRuntimeController.buildScrobbleItem(): TrackingMediaReference? {
    // Recordings are never sent to Trakt or other trackers.
    if (com.nuvio.tv.livetv.record.RecordingResume.isRecording(contentType)) return null
    val rawContentId = contentId ?: return null
    val isServerItem = ServerItemRef.isServerId(rawContentId)
    val parentMetaId = if (isServerItem) serverImdbId(rawContentId) ?: return null else rawContentId
    val reference = buildTrackingMediaReference(
        contentType = contentType ?: "movie",
        parentMetaId = parentMetaId,
        videoId = currentVideoId.takeUnless { isServerItem },
        title = contentName ?: title,
        releaseInfo = year,
        seasonNumber = currentSeason,
        episodeNumber = currentEpisode,
        episodeTitle = currentEpisodeTitle
    )
    return reference.takeIf { media ->
        media.hasResolvableIdentity &&
            (media.kind == TrackingMediaKind.MOVIE ||
                media.kind == TrackingMediaKind.ANIME ||
                media.episode != null)
    }
}

internal fun PlayerRuntimeController.emitAddonPlayerEvent(
    action: AddonPlayerAction,
    resend: Boolean = false
) {
    if (isShortPlaceholderStream()) return
    val positionMs = currentPlaybackPositionMs() ?: 0L
    val durationMs = currentPlaybackDurationMs().takeIf { it > 0 } ?: lastKnownDuration
    val active = activeAddonPlayerEventTarget
    if (action == AddonPlayerAction.STOP) {
        if (active == null) return
        activeAddonPlayerEventTarget = null
        lastAddonPlayerAction = null
        addonEventDispatcher.player(active, AddonPlayerAction.STOP, positionMs, durationMs)
        return
    }
    val type = contentType ?: return
    val videoId = currentVideoId?.takeIf { it.isNotBlank() } ?: contentId ?: return
    val target = AddonPlayerEventTarget(type = type, videoId = videoId)
    if (active != null && active != target) {
        addonEventDispatcher.player(active, AddonPlayerAction.STOP, positionMs, durationMs)
        activeAddonPlayerEventTarget = null
        lastAddonPlayerAction = null
    }
    if (action == AddonPlayerAction.PAUSE && activeAddonPlayerEventTarget == null) return
    if (!resend && action == lastAddonPlayerAction && activeAddonPlayerEventTarget == target) return
    activeAddonPlayerEventTarget = target
    lastAddonPlayerAction = action
    addonEventDispatcher.player(target, action, positionMs, durationMs)
}

internal fun PlayerRuntimeController.emitScrobbleStart() {
    emitAddonPlayerEvent(AddonPlayerAction.START)
    logScrobbleDiagnostic("start_evaluated")
    if (isShortPlaceholderStream()) {
        logScrobbleDiagnostic("start_skipped", "reason=short_placeholder")
        return
    }
    if (isPlayingDiscExtra()) {
        logScrobbleDiagnostic("start_skipped", "reason=disc_extra")
        return
    }
    if (hasRequestedScrobbleStartForCurrentItem) {
        logScrobbleDiagnostic("start_skipped", "reason=already_requested")
        return
    }

    /*
     * A playback that resumes above the completion bar gets its start too, so the trackers that show
     * the user as watching can report it. That start opens nothing here (see
     * `emitScrobbleStartAboveCompletionBar`), as a sessionless report only the trackers that keep a
     * watching state of their own take. A tracker that records a watch on a stop would otherwise see
     * the same viewing both start and finish.
     */
    val currentProgress = currentPlaybackProgressPercent()
    if (currentProgress.toDouble() >= TRACKING_COMPLETION_BAR_PERCENT) {
        emitScrobbleStartAboveCompletionBar(currentProgress)
        return
    }
    // Under the bar again (a fresh playback, or one seeked back): the session below owns the item,
    // and a start already sent above the bar does not stand in its way.
    hasSentStartAboveCompletionBarForCurrentItem = false
    hasOpenedScrobbleSessionForCurrentItem = true
    scrobbleStartProgressPercent = currentProgress.toDouble()
    // A new stretch of playback starts here. A completion stop sent before it does not stand for
    // this one, so the stop that ends it may be reported again.
    // A completion stop the previous stretch reported does not belong to the session this start
    // opens: a new id keeps the tracker's collapse rule from dropping the stop that ends it.
    if (hasSentCompletionScrobbleForCurrentItem) {
        scrobblePlaybackId = System.nanoTime()
    }
    hasSentCompletionScrobbleForCurrentItem = false

    hasRequestedScrobbleStartForCurrentItem = true
    val requestGeneration = ++scrobbleStartRequestGeneration
    logScrobbleDiagnostic("start_queued", "requestGeneration=$requestGeneration")
    scope.launch {
        // Wait for the episode mapping to finish (with its own timeout) so that
        // the scrobble start is sent with the correct season/episode number.
        traktMappingJob?.join()
        currentScrobbleItem = buildScrobbleItem()
        val item = currentScrobbleItem
        if (item == null) {
            logScrobbleDiagnostic("start_cancelled", "reason=no_scrobble_item requestGeneration=$requestGeneration")
            return@launch
        }
        if (requestGeneration != scrobbleStartRequestGeneration || !hasRequestedScrobbleStartForCurrentItem) {
            logScrobbleDiagnostic("start_cancelled", "reason=stale_before_dispatch requestGeneration=$requestGeneration")
            return@launch
        }
        val progressPercent = currentPlaybackProgressPercent()
        logScrobbleDiagnostic("start_dispatching", "requestGeneration=$requestGeneration progress=$progressPercent")
        val failures = trackingScrobbleCoordinator.scrobble(
            action = TrackingScrobbleAction.START,
            event = TrackingScrobbleEvent(
                item,
                progressPercent.toDouble(),
                hasPlaybackSession = true,
                playbackId = scrobblePlaybackId
            )
        )
        logScrobbleDiagnostic(
            "start_dispatched",
            "requestGeneration=$requestGeneration failures=${failures.map { it.providerId.storageId }}"
        )
        if (requestGeneration != scrobbleStartRequestGeneration || !hasRequestedScrobbleStartForCurrentItem) {
            logScrobbleDiagnostic("start_not_recorded", "reason=stale_after_dispatch requestGeneration=$requestGeneration")
            return@launch
        }
        hasSentScrobbleStartForCurrentItem = true
        logScrobbleDiagnostic("start_recorded", "requestGeneration=$requestGeneration")
    }
}

/*
 * The start of a playback that begins above the completion bar.
 *
 * The trackers that keep a "watching now" state of their own want to hear about the playback
 * whatever position it starts from, so the start goes out here instead of being dropped. It opens
 * nothing locally: it never arms the pause and stop policy, which is what keeps every other event
 * exactly as it is for a playback that was already past the bar. It is marked sessionless, so only
 * the trackers that keep a watching state of their own take it.
 *
 * One start per playback stretch: the pause that ends it clears the mark, so the resume after the
 * pause reports the watching state again, and a seek back under the bar hands the item to the path
 * above.
 */
internal fun PlayerRuntimeController.emitScrobbleStartAboveCompletionBar(progressPercent: Float) {
    if (!shouldSendStartAboveCompletionBar(hasSentStartAboveCompletionBarForCurrentItem, progressPercent)) {
        logScrobbleDiagnostic("start_skipped", "reason=above_completion_already_sent progress=$progressPercent")
        return
    }
    hasSentStartAboveCompletionBarForCurrentItem = true
    scrobbleStartProgressPercent = progressPercent.toDouble()
    // The resume opens a new stretch of the same playback, so its stop may report the finish even
    // when an idle stop below the bar already latched one.
    hasSentCompletionScrobbleForCurrentItem = false
    logScrobbleDiagnostic("start_queued", "reason=above_completion progress=$progressPercent")
    scope.launch {
        // The episode mapping decides the season and episode number a start is sent with, the same
        // as on the way below the bar.
        traktMappingJob?.join()
        currentScrobbleItem = buildScrobbleItem()
        val item = currentScrobbleItem
        if (item == null) {
            hasSentStartAboveCompletionBarForCurrentItem = false
            logScrobbleDiagnostic("start_cancelled", "reason=above_completion_no_scrobble_item")
            return@launch
        }
        val failures = trackingScrobbleCoordinator.scrobble(
            action = TrackingScrobbleAction.START,
            event = TrackingScrobbleEvent(
                item,
                currentPlaybackProgressPercent().toDouble(),
                sessionless = true,
                playbackId = scrobblePlaybackId
            )
        )
        logScrobbleDiagnostic(
            "start_dispatched",
            "reason=above_completion failures=${failures.map { failure -> failure.providerId.storageId }}"
        )
    }
}

internal fun PlayerRuntimeController.emitScrobbleStop(progressPercent: Float? = null) {
    logScrobbleDiagnostic("stop_evaluated", "providedProgress=${progressPercent ?: "none"}")
    if (isShortPlaceholderStream()) {
        logScrobbleDiagnostic("stop_skipped", "reason=short_placeholder")
        return
    }
    if (isPlayingDiscExtra()) {
        logScrobbleDiagnostic("stop_skipped", "reason=disc_extra")
        return
    }
    val item = currentScrobbleItem
    if (item == null) {
        logScrobbleDiagnostic("stop_skipped", "reason=no_scrobble_item")
        return
    }

    val percent = progressPercent ?: currentPlaybackProgressPercent()
    if (!shouldSendStopScrobble(
            hasActiveScrobble = hasRequestedScrobbleStartForCurrentItem,
            hasStartAboveCompletionBar = hasSentStartAboveCompletionBarForCurrentItem,
            progressPercent = percent
        )
    ) {
        logScrobbleDiagnostic(
            "stop_skipped",
            "reason=policy active=$hasRequestedScrobbleStartForCurrentItem " +
                "aboveBar=$hasSentStartAboveCompletionBarForCurrentItem progress=$percent"
        )
        return
    }

    // A playback that never had a session of its own finishes a viewing the trackers counted already,
    // so only the ones that take sessionless reports hear its stop (see `isSessionlessStop`).
    val sessionless = isSessionlessStop(
        hasOpenedSession = hasOpenedScrobbleSessionForCurrentItem,
        hasActiveScrobble = hasRequestedScrobbleStartForCurrentItem,
        hasStartAboveCompletionBar = hasSentStartAboveCompletionBarForCurrentItem,
        progressPercent = percent
    )

    logScrobbleDiagnostic("stop_queued", "progress=$percent sessionless=$sessionless")
    scope.launch(kotlinx.coroutines.NonCancellable) {
        logScrobbleDiagnostic("stop_dispatching", "progress=$percent sessionless=$sessionless")
        val failures = trackingScrobbleCoordinator.scrobble(
            action = TrackingScrobbleAction.STOP,
            event = TrackingScrobbleEvent(
                item,
                percent.toDouble(),
                contentEndPercent = currentContentEndPercent(),
                sessionless = sessionless,
                hasPlaybackSession = hasOpenedScrobbleSessionForCurrentItem,
                startProgressPercent = scrobbleStartProgressPercent,
                playbackId = scrobblePlaybackId
            )
        )
        logScrobbleDiagnostic("stop_dispatched", "progress=$percent failures=${failures.map { it.providerId.storageId }}")
    }
    scrobbleStartRequestGeneration++
    hasRequestedScrobbleStartForCurrentItem = false
    hasSentScrobbleStartForCurrentItem = false
    hasSentStartAboveCompletionBarForCurrentItem = false
    logScrobbleDiagnostic("stop_state_reset", "progress=$percent")
}

internal fun PlayerRuntimeController.emitScrobblePause(progressPercent: Float? = null) {
    logScrobbleDiagnostic("pause_evaluated", "providedProgress=${progressPercent ?: "none"}")
    if (isShortPlaceholderStream()) {
        logScrobbleDiagnostic("pause_skipped", "reason=short_placeholder")
        return
    }
    if (isPlayingDiscExtra()) {
        logScrobbleDiagnostic("pause_skipped", "reason=disc_extra")
        return
    }
    val item = currentScrobbleItem
    if (item == null) {
        logScrobbleDiagnostic("pause_skipped", "reason=no_scrobble_item")
        return
    }

    val percent = progressPercent ?: currentPlaybackProgressPercent()
    if (!shouldSendPauseScrobble(
            hasActiveScrobble = hasRequestedScrobbleStartForCurrentItem,
            hasStartAboveCompletionBar = hasSentStartAboveCompletionBarForCurrentItem,
            progressPercent = percent
        )
    ) {
        logScrobbleDiagnostic(
            "pause_skipped",
            "reason=policy active=$hasRequestedScrobbleStartForCurrentItem " +
                "aboveBar=$hasSentStartAboveCompletionBarForCurrentItem progress=$percent"
        )
        return
    }
    // A pause for a playback no session owns: the tracker that took its start above the bar hears
    // where the user paused; the ones that would read the pause as a finished watch never see it.
    val sessionless = !hasRequestedScrobbleStartForCurrentItem &&
        hasSentStartAboveCompletionBarForCurrentItem
    logScrobbleDiagnostic("pause_queued", "progress=$percent sessionless=$sessionless")
    scope.launch(kotlinx.coroutines.NonCancellable) {
        logScrobbleDiagnostic("pause_dispatching", "progress=$percent sessionless=$sessionless")
        val failures = trackingScrobbleCoordinator.scrobble(
            action = TrackingScrobbleAction.PAUSE,
            event = TrackingScrobbleEvent(
                item,
                percent.toDouble(),
                contentEndPercent = currentContentEndPercent(),
                sessionless = sessionless,
                hasPlaybackSession = hasOpenedScrobbleSessionForCurrentItem,
                startProgressPercent = scrobbleStartProgressPercent,
                playbackId = scrobblePlaybackId
            )
        )
        logScrobbleDiagnostic("pause_dispatched", "progress=$percent failures=${failures.map { it.providerId.storageId }}")
    }
    scrobbleStartRequestGeneration++
    hasRequestedScrobbleStartForCurrentItem = false
    hasSentScrobbleStartForCurrentItem = false
    // The resume after this pause reports the watching state again: the start above the bar is no
    // longer standing for the playback, so the next one is sent.
    hasSentStartAboveCompletionBarForCurrentItem = false
    logScrobbleDiagnostic("pause_state_reset", "progress=$percent")
}

internal fun PlayerRuntimeController.emitCompletionScrobbleStop(progressPercent: Float) {
    if (progressPercent < TRACKING_COMPLETION_BAR_PERCENT || hasSentCompletionScrobbleForCurrentItem) return
    hasSentCompletionScrobbleForCurrentItem = true
    emitScrobbleStop(progressPercent = progressPercent)
}

internal fun PlayerRuntimeController.emitStopScrobbleForCurrentProgress() {
    emitAddonPlayerEvent(AddonPlayerAction.STOP)
    val progressPercent = currentPlaybackProgressPercent()
    if (!shouldSendStopScrobble(
            hasActiveScrobble = hasRequestedScrobbleStartForCurrentItem,
            hasStartAboveCompletionBar = hasSentStartAboveCompletionBarForCurrentItem,
            progressPercent = progressPercent
        )
    ) {
        logScrobbleDiagnostic(
            "stop_current_skipped",
            "reason=policy active=$hasRequestedScrobbleStartForCurrentItem " +
                "aboveBar=$hasSentStartAboveCompletionBarForCurrentItem progress=$progressPercent"
        )
        return
    }
    if (progressPercent < TRACKING_COMPLETION_BAR_PERCENT) {
        emitScrobbleStop(progressPercent = progressPercent)
        return
    }
    emitCompletionScrobbleStop(progressPercent = progressPercent)
}

internal fun PlayerRuntimeController.emitBackgroundStopScrobble() {
    emitCompletionScrobbleStop(progressPercent = currentPlaybackProgressPercent())
}

internal fun PlayerRuntimeController.emitPauseScrobbleForCurrentProgress() {
    emitAddonPlayerEvent(AddonPlayerAction.PAUSE)
    emitScrobblePause(progressPercent = currentPlaybackProgressPercent())
}

internal fun PlayerRuntimeController.emitSeekScrobbleRestart(progressPercent: Float) {
    if (progressPercent < 1f || progressPercent >= TRACKING_COMPLETION_BAR_PERCENT) return
    if (isShortPlaceholderStream()) return
    val item = currentScrobbleItem ?: return
    if (!hasRequestedScrobbleStartForCurrentItem) return
    scope.launch {
        trackingScrobbleCoordinator.scrobbleSeek(
            action = TrackingScrobbleAction.STOP,
            event = TrackingScrobbleEvent(
                item,
                progressPercent.toDouble(),
                contentEndPercent = currentContentEndPercent(),
                hasPlaybackSession = hasOpenedScrobbleSessionForCurrentItem,
                playbackId = scrobblePlaybackId
            )
        )
        if (isPlaybackCurrentlyPlaying()) {
            trackingScrobbleCoordinator.scrobbleSeek(
                action = TrackingScrobbleAction.START,
                event = TrackingScrobbleEvent(
                    item,
                    currentPlaybackProgressPercent().toDouble(),
                    contentEndPercent = currentContentEndPercent(),
                    hasPlaybackSession = hasOpenedScrobbleSessionForCurrentItem,
                    playbackId = scrobblePlaybackId
                )
            )
        }
    }
}

internal fun PlayerRuntimeController.flushPlaybackSnapshotForSwitchOrExit() {
    logScrobbleDiagnostic("flush_switch_or_exit")
    emitStopScrobbleForCurrentProgress()
    saveWatchProgress()
}

internal fun PlayerRuntimeController.logScrobbleDiagnostic(
    stage: String,
    detail: String = ""
) {
    val item = currentScrobbleItem?.scrobbleDiagnosticIdentity() ?: "media=none"
    Log.d(
        TRACKING_SCROBBLE_DIAGNOSTIC_TAG,
        "player stage=$stage engine=$currentInternalPlayerEngine uiPlaying=${_uiState.value.isPlaying} " +
            "requested=$hasRequestedScrobbleStartForCurrentItem sent=$hasSentScrobbleStartForCurrentItem " +
            "generation=$scrobbleStartRequestGeneration $item $detail".trim()
    )
}

internal fun PlayerRuntimeController.scheduleProgressSyncAfterSeek() {
    seekProgressSyncJob?.cancel()
    seekProgressSyncJob = scope.launch {
        delay(seekProgressSyncDebounceMs)
        saveWatchProgress()
        lastAddonPlayerAction?.let { action -> emitAddonPlayerEvent(action, resend = true) }

        val progressPercent = currentPlaybackProgressPercent()
        emitSeekScrobbleRestart(progressPercent = progressPercent)
    }
}
