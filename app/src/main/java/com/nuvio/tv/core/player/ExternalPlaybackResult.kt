package com.nuvio.tv.core.player

import android.util.Log
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.core.util.parseRuntimeMinutes
import com.nuvio.tv.domain.model.WatchProgress
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import com.nuvio.tv.core.player.ExternalPlaybackTracker.Companion.META_FETCH_TIMEOUT_MS
import com.nuvio.tv.core.player.ExternalPlaybackTracker.Companion.MIN_REAL_PLAYBACK_DURATION_MS
import com.nuvio.tv.core.player.ExternalPlaybackTracker.Companion.TAG

/** Entry point for the player's ActivityResult: recover metadata, backfill a missing
 *  duration if needed, save progress, and auto-advance on completion. */
fun ExternalPlaybackTracker.onActivityResult(result: ExternalPlayerResult?) {
    awaitingExternalPlayerResult = false
    // The result arrived, so this is a live session, not a dead one — stand down the watchdog
    // before it can clear the persisted copy out from under the recovery below.
    staleReturnWatchdogJob?.cancel()
    staleReturnWatchdogJob = null
    // If the player killed our process, pendingMetadata is null after recreation —
    // fall back to the persisted copy so we still save progress and auto-advance.
    val metadata = pendingMetadata ?: loadPersistedMetadata()
    if (metadata == null) {
        Log.d(TAG, "onActivityResult but no pending metadata (in-memory or persisted)")
        clearPersistedMetadata()
        stopTracking()
        return
    }
    if (pendingMetadata == null) {
        Log.d(TAG, "onActivityResult recovered metadata from disk (process was recreated)")
        nextEpisodeSnapshot = loadPersistedNextEpisodeSnapshot()
        autoNextEnabledForPendingLaunch = loadPersistedAutoNextEnabled()
        pendingCloudSessionToken = loadPersistedCloudSessionToken()
        // A resume above the completion bar is the tail of a viewing the account already has,
        // and the tracker needs its real start position to tell that from a fresh one.
        pendingStartPositionMs = persistedPrefs.getLong("startPositionMs", 0L)
    }

    if (result == null) {
        Log.d(TAG, "External player returned no progress data")
        _autoNextOverlay.value = null
        // The native Zidoo player can return before the monitor detects its final position.
        // Keep the session until that active fallback finishes, including its persisted copy.
        if (zidooMonitorJob?.isActive == true) {
            return
        }
        clearPersistedMetadata()
        stopTracking()
        return
    }

    // A real player result takes precedence over REST polling, even during duration backfill.
    zidooMonitorJob?.cancel()
    zidooMonitorJob = null

    // Covers process recreation, where onStart could not use in-memory state. At this point
    // the result is available, so only a completion may claim the transition loader.
    if (isPlaybackCompleted(result)) {
        raiseAutoNextOverlay(metadata, allowUnknownNextEpisode = true)
    }

    Log.d(TAG, "External player returned: pos=${result.positionMs}ms, dur=${result.durationMs}ms, endedByUser=${result.endedByUser}")

    // Some players (notably VLC on network streams) return a real position but no usable
    // duration, so Nuvio can't compute a % and nothing is saved as resumable/watched.
    // Backfill the duration (saved progress, else episode/movie runtime) off-thread, then
    // process. Players that DO report a duration keep the synchronous path below unchanged.
    if ((result.durationMs == null || result.durationMs <= 0L) && result.positionMs > 0L) {
        scope.launch {
            val fallback = resolveFallbackDurationMs(metadata)
            val enriched = if (fallback > 0L) {
                Log.d(TAG, "Backfilled missing duration: ${fallback}ms")
                result.copy(durationMs = fallback)
            } else {
                result
            }
            processResult(metadata, enriched)
        }
        return
    }

    processResult(metadata, result)
}
/** Completion check + save + auto-next + cleanup for a result with a resolved duration. */
internal fun ExternalPlaybackTracker.processResult(metadata: ExternalPlaybackMetadata, result: ExternalPlayerResult) {
    // Debrid cache-sync placeholders (e.g. Comet) play a few-second clip to its end and report
    // a normal completion. Ignore an implausibly short playback so it isn't marked watched and
    // doesn't chain auto-next through the season. A missing/zero duration is left to the normal
    // path (so Just Player's end-only completion still works).
    val duration = result.durationMs
    if (duration != null && duration in 1 until MIN_REAL_PLAYBACK_DURATION_MS) {
        Log.d(TAG, "Ignoring ${duration}ms playback (likely a cache-sync placeholder)")
        _autoNextOverlay.value = null
        clearPersistedMetadata()
        stopTracking()
        return
    }

    val completed = isPlaybackCompleted(result)
    val cloudSessionToken = pendingCloudSessionToken ?: loadPersistedCloudSessionToken()
    if (metadata.contentType.equals("cloud", ignoreCase = true) && cloudSessionToken != null) {
        saveCloudProgress(
            metadata = metadata,
            sessionToken = cloudSessionToken,
            positionMs = result.positionMs,
            durationMs = result.durationMs,
            completed = completed
        )
        clearPersistedMetadata()
        stopTracking()
        if (completed) {
            maybeTriggerCloudAutoNext(metadata, cloudSessionToken)
        } else {
            _autoNextOverlay.value = null
        }
        return
    }

    if (completed) {
        // Mark watched even when the player returns no position/duration (e.g. Just
        // Player sends only end_by=playback_completion). An explicit 100% forces
        // WatchProgress.isCompleted(), which makes the repository flag the item watched
        // (and sync it) regardless of the reported position/duration.
        saveProgress(metadata, result.positionMs, result.durationMs, explicitPercent = 100f)
        // Try to auto-advance to the next episode.
        maybeTriggerAutoNextEpisode(metadata)
    } else {
        saveProgress(metadata, result.positionMs, result.durationMs)
        // Not a completion — drop the optimistic auto-next loader so we fall back to the
        // stream screen instead of leaving the loader stuck.
        _autoNextOverlay.value = null
    }

    // Result consumed — safe to drop the persisted copy now.
    clearPersistedMetadata()
    stopTracking()
}

// --- Duration backfill: for players that report a position but no usable duration (VLC) ---
// NOTE: meta runtime is approximate, so the 90% completion check / saved % can be slightly
// off — still far better than saving 0% and losing resume + watched entirely.
/**
 * Best-effort duration (ms) for a player that returned a position but no usable duration.
 * Tries the previously-saved duration for this item, then the runtime from meta
 * (episode runtime for series, top-level runtime for movies). Returns 0 if unknown.
 */
internal suspend fun ExternalPlaybackTracker.resolveFallbackDurationMs(metadata: ExternalPlaybackMetadata): Long {
    if (metadata.contentType.equals("cloud", ignoreCase = true)) return 0L
    val existing = currentSavedProgress(metadata)
    if (existing != null && existing.duration > 0L) return existing.duration
    return fetchRuntimeMsFromMeta(metadata)
}
internal suspend fun ExternalPlaybackTracker.currentSavedProgress(metadata: ExternalPlaybackMetadata): WatchProgress? {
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
    return flow.firstOrNull()
}
internal suspend fun ExternalPlaybackTracker.fetchRuntimeMsFromMeta(metadata: ExternalPlaybackMetadata): Long {
    val fetched = withTimeoutOrNull(META_FETCH_TIMEOUT_MS) {
        metaRepository
            .getMetaFromAllAddons(type = metadata.contentType, id = metadata.contentId)
            .first { it !is NetworkResult.Loading }
    }
    val meta = (fetched as? NetworkResult.Success)?.data ?: return 0L
    val season = metadata.season
    val episode = metadata.episode
    val minutes: Int? = if (season != null && episode != null) {
        meta.videos.firstOrNull { it.season == season && it.episode == episode }?.runtime
            ?: parseRuntimeMinutes(meta.runtime)
    } else {
        parseRuntimeMinutes(meta.runtime)
    }
    return (minutes ?: 0).toLong() * 60_000L
}

// --- Disk persistence for pendingMetadata (survives process death) -------------
