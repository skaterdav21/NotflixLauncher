package com.nuvio.tv.core.player

import com.nuvio.tv.data.repository.AddonPlayerAction
import com.nuvio.tv.data.repository.AddonPlayerEventTarget
import android.util.Log
import com.nuvio.tv.core.tracking.TRACKING_COMPLETION_BAR_PERCENT
import com.nuvio.tv.core.tracking.TrackingMediaKind
import com.nuvio.tv.core.tracking.TrackingMediaReference
import com.nuvio.tv.core.tracking.TrackingScrobbleAction
import com.nuvio.tv.core.tracking.TrackingScrobbleEvent
import com.nuvio.tv.core.tracking.buildTrackingMediaReference
import com.nuvio.tv.domain.model.WatchProgress
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.nuvio.tv.core.player.ExternalPlaybackTracker.Companion.TAG

internal fun ExternalPlaybackTracker.startZidooMonitor(
    metadata: ExternalPlaybackMetadata,
    startFromBeginning: Boolean
) {
    zidooMonitorJob?.cancel()
    zidooMonitorJob = scope.launch {
        val resumePosition = if (startFromBeginning) 0L else withContext(Dispatchers.Default) {
            getResumePosition(metadata)
        }
        pendingStartPositionMs = resumePosition
        val result = ZidooPlayerMonitor.awaitPlaybackEnd(resumePositionMs = resumePosition)
        // State changes run on Main with ActivityResult; the monitor's HTTP requests use IO.
        if (pendingMetadata !== metadata) return@launch
        zidooMonitorJob = null
        if (result == null && awaitingExternalPlayerResult) {
            Log.d(TAG, "No Zidoo playback detected; waiting for the external player's result")
            return@launch
        }
        if (result != null) {
            Log.d(TAG, "Zidoo monitor: pos=${result.positionMs}ms, dur=${result.durationMs}ms")
            saveProgress(metadata, result.positionMs, result.durationMs)
        }
        clearPersistedMetadata()
        _autoNextOverlay.value = null
        stopTracking()
    }
}
internal suspend fun ExternalPlaybackTracker.getResumePosition(metadata: ExternalPlaybackMetadata): Long {
    if (metadata.contentType.equals("cloud", ignoreCase = true)) {
        val sessionToken = pendingCloudSessionToken ?: loadPersistedCloudSessionToken()
        val playbackContext = cloudPlaybackSessionStore.load(sessionToken) ?: return 0L
        val file = playbackContext.fileForVideoId(metadata.videoId) ?: return 0L
        return cloudPlaybackProgressStore.load(playbackContext.item, file)?.resumePositionMs ?: 0L
    }
    val flow = if (metadata.season != null && metadata.episode != null) {
        watchProgressRepository.getEpisodeProgress(
            metadata.contentId,
            metadata.season,
            metadata.episode,
            metadata.profileId
        )
    } else {
        watchProgressRepository.getProgress(metadata.contentId, metadata.profileId)
    }
    val wp = flow.firstOrNull() ?: return 0L
    if (wp.isCompleted()) return 0L
    return if (wp.duration > 0L) {
        wp.resolveResumePosition(wp.duration)
    } else {
        wp.position
    }
}

// ===================== Progress save + Trakt scrobble =====================
internal fun ExternalPlaybackTracker.saveProgress(
    metadata: ExternalPlaybackMetadata,
    positionMs: Long,
    durationMs: Long?,
    explicitPercent: Float? = null
) {
    // The synthetic sequence values are only for Cloud Library auto-next. Do not create
    // Continue Watching or tracking entries for files that did not have them before.
    if (metadata.contentType.equals("cloud", ignoreCase = true)) return
    val effectiveDuration = durationMs ?: 0L
    // A result whose duration was backfilled runs after the screen's ON_RESUME has already
    // stopped tracking, so the in-memory position can be zero by now. The persisted copy still
    // says where this playback began, including after a process recreation.
    val startPositionMs = pendingStartPositionMs.takeIf { it > 0L }
        ?: persistedPrefs.getLong("startPositionMs", 0L)
    val startedAboveCompletionBar = effectiveDuration > 0L &&
        startPositionMs > 0L &&
        startPositionMs.toDouble() / effectiveDuration.toDouble() * 100.0 >=
            TRACKING_COMPLETION_BAR_PERCENT
    val startProgressPercent = if (effectiveDuration > 0L && startPositionMs > 0L) {
        startPositionMs.toDouble() / effectiveDuration.toDouble() * 100.0
    } else {
        null
    }
    val contentEndPercent = pendingContentEndSeconds?.let { seconds ->
        if (effectiveDuration <= 0L) {
            null
        } else {
            val markerPercent = seconds * 1000.0 / effectiveDuration.toDouble() * 100.0
            val tolerancePercent = EXTERNAL_CONTENT_END_TOLERANCE_SECONDS * 1000.0 /
                effectiveDuration.toDouble() * 100.0
            (markerPercent - tolerancePercent).coerceAtLeast(0.0)
        }
    }

    scope.launch {
        val reported = WatchProgress(
            contentId = metadata.contentId,
            contentType = metadata.contentType,
            name = metadata.contentName,
            poster = metadata.poster,
            backdrop = metadata.backdrop,
            logo = metadata.logo,
            videoId = metadata.videoId,
            season = metadata.season,
            episode = metadata.episode,
            episodeTitle = metadata.episodeTitle,
            position = positionMs,
            duration = effectiveDuration,
            progressPercent = explicitPercent,
            lastWatched = System.currentTimeMillis()
        )
        // Same rule as the internal player: past the app's own bar, a progress source that counts
        // a watch only from a higher point decides whether this stop finished the item. A
        // completion the external player reported itself stays one.
        val progress = if (
            explicitPercent == null &&
            reported.progressPercentage >= WatchProgress.COMPLETED_THRESHOLD
        ) {
            reported.copy(
                completionThresholdOverride = watchProgressRepository.sourceCompletionThreshold(contentEndPercent)
            )
        } else {
            reported
        }
        Log.d(TAG, "Saving progress: pos=${positionMs}ms, dur=${effectiveDuration}ms, " +
            "content=${metadata.contentId}, video=${metadata.videoId}, " +
            "progressPct=${progress.progressPercentage}, isInProgress=${progress.isInProgress()}")
        try {
            watchProgressRepository.saveProgress(progress, metadata.profileId)
        } catch (error: IOException) {
            Log.w(TAG, "Watch progress could not be saved", error)
        }

        val progressPercent = if (effectiveDuration > 0L) {
            (positionMs.toFloat() / effectiveDuration.toFloat() * 100f).coerceIn(0f, 100f)
        } else {
            0f
        }
        val reportedCompletion = explicitPercent != null && explicitPercent >= 100f
        if (progressPercent > 0f || reportedCompletion) {
            addonEventDispatcher.player(
                target = AddonPlayerEventTarget(
                    type = metadata.contentType,
                    videoId = metadata.videoId.ifBlank { metadata.contentId }
                ),
                action = AddonPlayerAction.STOP,
                currentTimeMs = if (positionMs <= 0L && reportedCompletion) effectiveDuration else positionMs,
                durationMs = effectiveDuration
            )
        }
        if (progressPercent > 0f) {
            val scrobbleItem = buildScrobbleItem(metadata)
            if (scrobbleItem != null) {
                // The external player reports its start when it is already over, so the item's
                // resume position decides whether this playback began below the completion bar.
                // One that began above it finishes a viewing the account already has: it must
                // not open a rewatch, and the trackers that record a watch on every stop above
                // the bar must not hear it, or they count that viewing twice.
                trackingScrobbleCoordinator.scrobble(
                    TrackingScrobbleAction.START,
                    TrackingScrobbleEvent(
                        scrobbleItem,
                        0.0,
                        sessionless = startedAboveCompletionBar,
                        hasPlaybackSession = !startedAboveCompletionBar,
                        startProgressPercent = startProgressPercent
                    )
                )
                trackingScrobbleCoordinator.scrobble(
                    TrackingScrobbleAction.STOP,
                    TrackingScrobbleEvent(
                        scrobbleItem,
                        progressPercent.toDouble(),
                        contentEndPercent = contentEndPercent,
                        sessionless = startedAboveCompletionBar,
                        hasPlaybackSession = !startedAboveCompletionBar,
                        startProgressPercent = startProgressPercent
                    )
                )
            }
        }
    }
}
internal fun ExternalPlaybackTracker.saveCloudProgress(
    metadata: ExternalPlaybackMetadata,
    sessionToken: String,
    positionMs: Long,
    durationMs: Long?,
    completed: Boolean
) {
    if (!completed && positionMs < 1_000L) return
    val playbackContext = cloudPlaybackSessionStore.load(sessionToken) ?: return
    val file = playbackContext.fileForVideoId(metadata.videoId) ?: return
    cloudPlaybackProgressStore.save(
        item = playbackContext.item,
        file = file,
        positionMs = positionMs,
        durationMs = durationMs ?: 0L,
        completed = completed
    )
}
internal fun ExternalPlaybackTracker.buildScrobbleItem(metadata: ExternalPlaybackMetadata): TrackingMediaReference? =
    buildTrackingMediaReference(
        contentType = metadata.contentType,
        parentMetaId = metadata.contentId,
        videoId = metadata.videoId,
        title = metadata.contentName,
        releaseInfo = metadata.year,
        seasonNumber = metadata.season,
        episodeNumber = metadata.episode,
        episodeTitle = metadata.episodeTitle
    )
        .takeIf { media ->
            media.hasResolvableIdentity &&
                (media.kind == TrackingMediaKind.MOVIE ||
                    media.kind == TrackingMediaKind.ANIME ||
                    media.episode != null)
        }
