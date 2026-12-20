package com.nuvio.tv.core.player

import android.util.Log
import com.nuvio.tv.core.cloud.CloudLibraryPlaybackResult
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.domain.model.Video
import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.ui.screens.player.PlayerNextEpisodeRules
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import com.nuvio.tv.core.player.ExternalPlaybackTracker.Companion.AUTO_NEXT_OVERLAY_TIMEOUT_MS
import com.nuvio.tv.core.player.ExternalPlaybackTracker.Companion.AUTO_NEXT_TAG
import com.nuvio.tv.core.player.ExternalPlaybackTracker.Companion.CONTINUATION_WINDOW_MS
import com.nuvio.tv.core.player.ExternalPlaybackTracker.Companion.META_FETCH_TIMEOUT_MS
import com.nuvio.tv.core.player.ExternalPlaybackTracker.Companion.NEXT_EPISODE_PREFETCH_ATTEMPTS
import com.nuvio.tv.core.player.ExternalPlaybackTracker.Companion.NEXT_EPISODE_PREFETCH_RETRY_DELAY_MS
import com.nuvio.tv.core.player.ExternalPlaybackTracker.Companion.NEXT_EPISODE_PREFETCH_RETURN_WAIT_MS
import com.nuvio.tv.core.player.ExternalPlaybackTracker.Companion.STALE_RETURN_WATCHDOG_MS
import com.nuvio.tv.core.player.ExternalPlaybackTracker.Companion.TAG

internal fun ExternalPlaybackTracker.startNextEpisodePrefetch(metadata: ExternalPlaybackMetadata) {
    if (!ExternalAutoNextPolicy.shouldAttemptAdvance(
            episode = metadata.episode,
            contentType = metadata.contentType,
            cancelled = false,
            chainAborted = false
        )) {
        return
    }

    nextEpisodePrefetchJob = scope.launch {
        val enabled = autoNextEnabledForPendingLaunch
            ?: playerSettingsDataStore.playerSettings.first()
                .streamAutoPlayNextEpisodeEnabled
        autoNextEnabledForPendingLaunch = enabled
        persistAutoNextState(nextEpisodeSnapshot, enabled)
        if (!enabled) return@launch

        repeat(NEXT_EPISODE_PREFETCH_ATTEMPTS) { attempt ->
            val refreshedSnapshot = resolveNextEpisodeSnapshot(metadata)
            if (refreshedSnapshot.metadataResolved) {
                // Keep a playable successor captured from the screen's complete episode list
                // if a background addon refresh returns a thinner list with no successor.
                val keepLoadedSuccessor = !refreshedSnapshot.shufflePlayback &&
                    nextEpisodeSnapshot.hasNextEpisode == true &&
                    refreshedSnapshot.hasNextEpisode == false
                if (!keepLoadedSuccessor) {
                    nextEpisodeSnapshot = refreshedSnapshot
                    persistAutoNextState(refreshedSnapshot, enabled)
                }
                if (refreshedSnapshot.hasNextEpisode == false) {
                    Log.d(
                        AUTO_NEXT_TAG,
                        if (keepLoadedSuccessor) {
                            "Prefetch returned no successor; retaining loaded episode snapshot"
                        } else {
                            "Prefetch confirmed no next episode after S${metadata.season}E${metadata.episode}"
                        }
                    )
                } else {
                    Log.d(
                        AUTO_NEXT_TAG,
                        "Prefetched next episode S${refreshedSnapshot.nextSeason}" +
                            "E${refreshedSnapshot.nextEpisode} videoId=${refreshedSnapshot.nextVideoId}"
                    )
                }
                return@launch
            }

            val attemptNumber = attempt + 1
            Log.d(
                AUTO_NEXT_TAG,
                "Next episode prefetch attempt $attemptNumber/$NEXT_EPISODE_PREFETCH_ATTEMPTS failed"
            )
            if (attemptNumber < NEXT_EPISODE_PREFETCH_ATTEMPTS) {
                delay(NEXT_EPISODE_PREFETCH_RETRY_DELAY_MS)
            }
        }
    }
}
suspend fun ExternalPlaybackTracker.resolveNextEpisodeSnapshot(
    metadata: ExternalPlaybackMetadata,
    videos: List<Video>,
    preferredVideoId: String? = null
): ExternalNextEpisodeSnapshot {
    loadedNextEpisodeMeta = metadata to videos
    return episodeShufflePlayback.externalSnapshot(metadata, videos, preferredVideoId)
}
internal suspend fun ExternalPlaybackTracker.resolveNextEpisodeSnapshot(
    metadata: ExternalPlaybackMetadata,
    preferredVideoId: String? = null
): ExternalNextEpisodeSnapshot {
    val loaded = loadedNextEpisodeMeta?.takeIf { it.first == metadata }?.second
    if (loaded != null && episodeShufflePlayback.isEnabled(metadata)) {
        return resolveNextEpisodeSnapshot(metadata, loaded, preferredVideoId)
    }
    val result = withTimeoutOrNull(META_FETCH_TIMEOUT_MS) {
        metaRepository
            .getMetaFromAllAddons(type = metadata.contentType, id = metadata.contentId)
            .first { it !is NetworkResult.Loading }
    }
    val meta = (result as? NetworkResult.Success)?.data
        ?: return ExternalNextEpisodeSnapshot.Unknown
    return resolveNextEpisodeSnapshot(metadata, meta.videos, preferredVideoId)
}
// True on a natural end (end_by != "user"), or for players without end_by once the
// position reaches COMPLETED_THRESHOLD (90%).
internal fun ExternalPlaybackTracker.isPlaybackCompleted(result: ExternalPlayerResult): Boolean {
    if (!result.endedByUser) return true
    val duration = result.durationMs ?: 0L
    return duration > 0L &&
        result.positionMs >= (WatchProgress.COMPLETED_THRESHOLD * duration).toLong()
}
/**
 * Resolves the next episode via the same rules the internal player uses
 * ([PlayerNextEpisodeRules.resolveNextEpisode]), gated by the "Auto-play next
 * episode" setting, then emits an event for MainActivity to navigate.
 * [metadata] is captured by value so it survives stopTracking() clearing it.
 */
internal fun ExternalPlaybackTracker.maybeTriggerAutoNextEpisode(metadata: ExternalPlaybackMetadata) {
    if (profileManager.activeProfileId.value != metadata.profileId) {
        _autoNextOverlay.value = null
        return
    }
    val season = metadata.season
    val episode = metadata.episode
    // Season may be null (absolute-numbered anime); only the episode and a series/tv type are
    // required. The `episode == null` here is redundant with the policy but gives the smart cast.
    val attemptAdvance = ExternalAutoNextPolicy.shouldAttemptAdvance(
        episode = episode,
        contentType = metadata.contentType,
        cancelled = autoNextCancelled,
        chainAborted = autoNextChainAborted
    )
    if (!attemptAdvance || episode == null) {
        Log.d(AUTO_NEXT_TAG, "Auto-next not attempted: season=$season episode=$episode " +
            "type=${metadata.contentType} cancelled=$autoNextCancelled chainAborted=$autoNextChainAborted")
        _autoNextOverlay.value = null
        return
    }

    // Reuse the overlay raised in onStart so ownership remains stable through navigation.
    val overlay = _autoNextOverlay.value ?: ExternalAutoNextOverlay(
        backdrop = metadata.backdrop ?: metadata.poster,
        logo = metadata.logo,
        title = metadata.contentName
    )
    fun dismissOverlayIfCurrent() {
        if (_autoNextOverlay.value === overlay) _autoNextOverlay.value = null
    }

    autoNextJob?.cancel()
    autoNextJob = scope.launch {
        // Gate exactly like the internal path does.
        val autoPlayNextEnabled = autoNextEnabledForPendingLaunch
            ?: playerSettingsDataStore.playerSettings.first()
                .streamAutoPlayNextEpisodeEnabled
        if (!autoPlayNextEnabled) {
            Log.d(AUTO_NEXT_TAG, "Auto-play next episode is OFF; skipping auto-advance")
            dismissOverlayIfCurrent()
            return@launch
        }
        if (profileManager.activeProfileId.value != metadata.profileId) {
            dismissOverlayIfCurrent()
            return@launch
        }

        // A snapshot from the already loaded episode list is immediately authoritative. If
        // that was unavailable, briefly join the background refresh before resolving here.
        if (!nextEpisodeSnapshot.metadataResolved) {
            nextEpisodePrefetchJob?.let { prefetchJob ->
                withTimeoutOrNull(NEXT_EPISODE_PREFETCH_RETURN_WAIT_MS) { prefetchJob.join() }
                if (prefetchJob.isActive) prefetchJob.cancel()
            }
        }
        if (nextEpisodeSnapshot.shufflePlayback || episodeShufflePlayback.isEnabled(metadata)) {
            val loaded = loadedNextEpisodeMeta?.takeIf { it.first == metadata }?.second
            nextEpisodeSnapshot = if (loaded != null) {
                resolveNextEpisodeSnapshot(metadata, loaded, nextEpisodeSnapshot.nextVideoId)
            } else {
                resolveNextEpisodeSnapshot(metadata, preferredVideoId = nextEpisodeSnapshot.nextVideoId)
            }
            persistAutoNextState(nextEpisodeSnapshot, autoPlayNextEnabled)
        }
        val resolvedSnapshot = nextEpisodeSnapshot.takeIf { it.metadataResolved }
            ?: resolveNextEpisodeSnapshot(metadata).also { refreshed ->
                if (refreshed.metadataResolved) {
                    nextEpisodeSnapshot = refreshed
                    persistAutoNextState(refreshed, autoPlayNextEnabled)
                }
            }
        if (!resolvedSnapshot.metadataResolved) {
            Log.d(AUTO_NEXT_TAG, "Could not load series meta for ${metadata.contentId} (timeout or error); skipping")
            dismissOverlayIfCurrent()
            return@launch
        }

        val nextVideoId = resolvedSnapshot.nextVideoId
        val nextEpisode = resolvedSnapshot.nextEpisode
        if (nextVideoId == null || nextEpisode == null) {
            Log.d(AUTO_NEXT_TAG, "No next episode after S${season}E${episode} for ${metadata.contentId}")
            dismissOverlayIfCurrent()
            return@launch
        }
        val nextSeason = resolvedSnapshot.nextSeason
        if (profileManager.activeProfileId.value != metadata.profileId) {
            dismissOverlayIfCurrent()
            return@launch
        }

        val shouldShowLoader = ExternalAutoNextPolicy.shouldRaiseLoader(
            episode = episode,
            contentType = metadata.contentType,
            cancelled = autoNextCancelled,
            chainAborted = autoNextChainAborted,
            overlaySuppressed = autoNextOverlaySuppressed,
            alreadyShowing = _autoNextOverlay.value != null,
            autoNextEnabled = true,
            hasNextEpisode = true
        )
        if (shouldShowLoader) _autoNextOverlay.value = overlay

        Log.d(
            AUTO_NEXT_TAG,
            "Next episode resolved: S${nextSeason}E${nextEpisode} videoId=$nextVideoId " +
                "(from S${season}E${episode}, content=${metadata.contentId})"
        )

        // Mark the time of this emit so the resulting launch is recognised as a chain
        // continuation (and a user abort survives it).
        lastAutoNextEmitMs = System.currentTimeMillis()
        autoNextNavigationPending = true
        autoPlayNextNavigationEvents.publish(
            ExternalAutoNextEpisode(
                contentId = metadata.contentId,
                contentType = metadata.contentType,
                contentName = metadata.contentName,
                poster = metadata.poster,
                backdrop = metadata.backdrop,
                logo = metadata.logo,
                year = metadata.year,
                nextVideoId = nextVideoId,
                nextSeason = nextSeason,
                nextEpisode = nextEpisode,
                profileId = metadata.profileId
            )
        )

        // StreamScreen explicitly releases on manual fallback. This is only a final guard
        // beyond its 60 second source-resolution timeout.
        delay(AUTO_NEXT_OVERLAY_TIMEOUT_MS)
        Log.d(AUTO_NEXT_TAG, "safety-net timeout -> clearing loader")
        autoNextNavigationPending = false
        // Clear unconditionally: the identity-guarded variant left a stale overlay stuck when a
        // re-raise had replaced the object this job captured.
        _autoNextOverlay.value = null
    }
}
internal fun ExternalPlaybackTracker.maybeTriggerCloudAutoNext(
    metadata: ExternalPlaybackMetadata,
    sessionToken: String
) {
    val playbackContext = cloudPlaybackSessionStore.load(sessionToken)
    val nextFile = playbackContext?.nextFile
    if (playbackContext == null || nextFile == null || autoNextCancelled || autoNextChainAborted) {
        _autoNextOverlay.value = null
        return
    }

    _autoNextOverlay.value = _autoNextOverlay.value?.copy(
        title = nextFile.name.takeIf { it.isNotBlank() } ?: metadata.contentName
    )

    autoNextJob?.cancel()
    autoNextJob = scope.launch {
        val enabled = autoNextEnabledForPendingLaunch
            ?: playerSettingsDataStore.playerSettings.first()
                .streamAutoPlayNextEpisodeEnabled
        if (!enabled) {
            _autoNextOverlay.value = null
            return@launch
        }

        val result = withTimeoutOrNull(AUTO_NEXT_OVERLAY_TIMEOUT_MS) {
            cloudLibraryRepository.resolvePlayback(playbackContext.item, nextFile)
        }
        if (result !is CloudLibraryPlaybackResult.Success) {
            Log.d(AUTO_NEXT_TAG, "Cloud auto-next could not resolve ${nextFile.stableKey}")
            _autoNextOverlay.value = null
            return@launch
        }

        val nextEpisode = playbackContext.episodeNumber(nextFile) ?: run {
            _autoNextOverlay.value = null
            return@launch
        }
        val nextContext = playbackContext.advanceTo(nextFile)
        val filename = result.filename ?: nextFile.name
        _autoNextOverlay.value = _autoNextOverlay.value?.copy(title = filename)
        val nextMetadata = metadata.copy(
            videoId = playbackContext.videoId(nextFile),
            season = 1,
            episode = nextEpisode,
            episodeTitle = filename
        )

        lastAutoNextEmitMs = System.currentTimeMillis()
        autoNextNavigationPending = true
        cloudPlaybackSessionStore.update(sessionToken, nextContext)
        val launched = launchPlayer(
            metadata = nextMetadata,
            url = result.url,
            title = filename,
            headers = null,
            autoLaunch = true,
            cloudSessionToken = sessionToken,
            context = appContext
        )
        if (!launched) {
            cloudPlaybackSessionStore.update(sessionToken, playbackContext)
            autoNextNavigationPending = false
            _autoNextOverlay.value = null
        }
    }
}

// ===================== "Loading next episode" loader =====================
// WARNING: autoNextOverlay is the ONLY cover for the player->Nuvio transition. To hide the
// episode-list flash, raise THIS loader early (raiseAutoNextOverlayOnReturn). Do NOT add a
// second full-screen cover to mask the gap — a competing overlay caused flicker and hid this
// loader's text. Cancellation: backing out sets autoNextCancelled (reset per launch in
// startTracking) so neither the loader nor the advance re-fires for the current return.
/** Hide the loader and cancel the pending auto-next, so backing out actually stops it instead
 *  of advancing anyway. Sets the durable chain abort too, so one Back press stops a runaway
 *  auto-next loop (it won't re-fire until a fresh/manual launch). Progress stays saved. */
fun ExternalPlaybackTracker.dismissAutoNextOverlay() {
    Log.d(AUTO_NEXT_TAG, "dismissAutoNextOverlay (user back) overlayWasShowing=${_autoNextOverlay.value != null}")
    autoNextCancelled = true
    autoNextChainAborted = true
    // Backing out ends the pending handoff. Clear it so the non-windowed launch guard
    // (shouldCancelPendingAutoLaunch) can't stay armed forever: with it stuck true, every later
    // auto-launch was cancelled before startTracking could reset the abort, so a fresh re-click
    // never auto-played. Cleared here, the in-flight continuation is still blocked by the
    // windowed isAutoNextContinuationAborted check, while a later launch is treated as fresh.
    autoNextNavigationPending = false
    autoNextJob?.cancel()
    autoNextJob = null
    _autoNextOverlay.value = null
}
/** Hide the loader when Stream settles. A possible active handoff retains ownership until the
 * next external player covers Nuvio. Explicit manual fallback and launch failures force it off. */
fun ExternalPlaybackTracker.releaseAutoNextOverlay(forceRelease: Boolean = false) {
    if (!forceRelease && ExternalAutoNextPolicy.shouldIgnoreLoaderRelease(isTracking)) {
        Log.d(AUTO_NEXT_TAG, "releaseAutoNextOverlay ignored while external player is active")
        return
    }
    val overlayShowing = _autoNextOverlay.value != null
    val holdLoader = ExternalAutoNextPolicy.shouldHoldLoaderOnSettle(
        overlayShowing = overlayShowing,
        handoffActive = autoNextJob?.isActive == true,
        mayHaveNextEpisode = nextEpisodeSnapshot.hasNextEpisode != false,
        forceRelease = forceRelease
    )
    Log.d(
        AUTO_NEXT_TAG,
        "releaseAutoNextOverlay (settle) overlayWasShowing=$overlayShowing " +
            "holdLoader=$holdLoader forceRelease=$forceRelease"
    )
    if (holdLoader) return
    if (forceRelease || !autoNextCancelled) {
        autoNextNavigationPending = false
    }
    autoNextOverlaySuppressed = true
    _autoNextOverlay.value = null
}
/** Forward StreamScreen's detailed launch stage into the continuous root overlay. Null
 * messages retain the previous stage so intermediate state cleanup cannot flash generic text. */
fun ExternalPlaybackTracker.updateAutoNextOverlayStatus(message: String?, progress: Float?) {
    val current = _autoNextOverlay.value ?: return
    val updated = current.copy(
        message = message?.takeIf { it.isNotBlank() } ?: current.message,
        progress = progress
    )
    if (updated == current) return
    _autoNextOverlay.value = updated
    Log.d(AUTO_NEXT_TAG, "loader status message=${updated.message} progress=${updated.progress}")
}
/** The launched external player now owns the display, so the Nuvio transition cover can end. */
fun ExternalPlaybackTracker.onExternalPlayerCoveredApp() {
    if (!isTracking) return
    Log.d(AUTO_NEXT_TAG, "external player covered app -> clearing transition loader")
    autoNextJob?.cancel()
    autoNextJob = null
    autoNextNavigationPending = false
    _autoNextOverlay.value = null
}
/** The next-episode auto-play was navigated to but the user has aborted the chain — the Stream
 *  screen calls this to skip the auto-launch and fall back to the source list. Only within the
 *  continuation window, so it can't suppress a fresh first auto-play of an unrelated title. */
fun ExternalPlaybackTracker.isAutoNextContinuationAborted(): Boolean =
    ExternalAutoNextPolicy.isAbortedContinuation(
        chainAborted = autoNextChainAborted,
        nowMs = System.currentTimeMillis(),
        lastAutoNextEmitMs = lastAutoNextEmitMs,
        continuationWindowMs = CONTINUATION_WINDOW_MS
    )
/** Called by the Stream screen when it skips an aborted continuation, so the window expires and
 *  the next launch is treated as fresh (re-enabling auto-next). */
fun ExternalPlaybackTracker.consumeAbortedAutoNextContinuation() {
    lastAutoNextEmitMs = 0L
    autoNextNavigationPending = false
}
internal fun ExternalPlaybackTracker.shouldCancelPendingAutoLaunch(autoLaunch: Boolean): Boolean =
    ExternalAutoNextPolicy.shouldCancelPendingAutoLaunch(
        autoLaunch = autoLaunch,
        autoNextNavigationPending = autoNextNavigationPending,
        cancelled = autoNextCancelled,
        chainAborted = autoNextChainAborted
    )
/** Raise the loader the instant we return (from MainActivity.onStart, before the result is
 *  parsed and the window repaints) so there's no episode-list flash. No-op for non-episodes;
 *  idempotent. Kept for a completion, dismissed by onActivityResult otherwise. */
fun ExternalPlaybackTracker.raiseAutoNextOverlayOnReturn() {
    val recoveredFromDisk = pendingMetadata == null
    val metadata = pendingMetadata ?: loadPersistedMetadata() ?: return
    if (recoveredFromDisk) {
        nextEpisodeSnapshot = loadPersistedNextEpisodeSnapshot()
        autoNextEnabledForPendingLaunch = loadPersistedAutoNextEnabled()
        pendingCloudSessionToken = loadPersistedCloudSessionToken()
    }
    raiseAutoNextOverlay(metadata, allowUnknownNextEpisode = true)
    // In-process handoffs keep pendingMetadata, so onActivityResult is guaranteed to run and
    // clear the loader. A disk-recovered session has no in-memory state: if the player killed us
    // without leaving a redeliverable result, onActivityResult never fires and this loader would
    // re-raise on every launch forever. Guard that dead case with a watchdog; a live redelivered
    // result cancels it at the top of onActivityResult before it can fire.
    if (recoveredFromDisk) armStaleReturnWatchdog()
}
internal fun ExternalPlaybackTracker.armStaleReturnWatchdog() {
    staleReturnWatchdogJob?.cancel()
    staleReturnWatchdogJob = scope.launch {
        delay(STALE_RETURN_WATCHDOG_MS)
        Log.d(
            AUTO_NEXT_TAG,
            "stale-return watchdog fired: no ActivityResult after recovery -> clearing dead session"
        )
        clearPersistedMetadata()
        nextEpisodeSnapshot = ExternalNextEpisodeSnapshot.Unknown
        autoNextEnabledForPendingLaunch = null
        _autoNextOverlay.value = null
    }
}
internal fun ExternalPlaybackTracker.raiseAutoNextOverlay(
    metadata: ExternalPlaybackMetadata,
    allowUnknownNextEpisode: Boolean = false
) {
    if (metadata.contentType.equals("cloud", ignoreCase = true)) {
        val sessionToken = pendingCloudSessionToken ?: loadPersistedCloudSessionToken()
        val nextFile = cloudPlaybackSessionStore.load(sessionToken)?.nextFile
        if (!autoNextCancelled &&
            !autoNextChainAborted &&
            !autoNextOverlaySuppressed &&
            _autoNextOverlay.value == null &&
            autoNextEnabledForPendingLaunch != false &&
            nextFile != null
        ) {
            _autoNextOverlay.value = ExternalAutoNextOverlay(
                backdrop = metadata.backdrop ?: metadata.poster,
                logo = metadata.logo,
                title = nextFile.name.takeIf { it.isNotBlank() } ?: metadata.contentName
            )
        }
        return
    }
    val hasNextEpisode = nextEpisodeSnapshot.hasNextEpisode
    val shouldRaise = ExternalAutoNextPolicy.shouldRaiseLoader(
        episode = metadata.episode,
        contentType = metadata.contentType,
        cancelled = autoNextCancelled,
        chainAborted = autoNextChainAborted,
        overlaySuppressed = autoNextOverlaySuppressed,
        alreadyShowing = _autoNextOverlay.value != null,
        autoNextEnabled = autoNextEnabledForPendingLaunch,
        hasNextEpisode = hasNextEpisode,
        allowUnknownNextEpisode = allowUnknownNextEpisode
    )
    if (!shouldRaise) {
        if (hasNextEpisode == false) {
            Log.d(AUTO_NEXT_TAG, "loader skipped for known final episode ${metadata.videoId}")
        }
        return
    }
    _autoNextOverlay.value = ExternalAutoNextOverlay(
        backdrop = metadata.backdrop ?: metadata.poster,
        logo = metadata.logo,
        title = metadata.contentName
    )
    Log.d(AUTO_NEXT_TAG, "raised loader for ${metadata.videoId}")
}

// ===================== Tracking lifecycle + Zidoo =====================
/** Stop tracking and clean up resources. */
fun ExternalPlaybackTracker.stopTracking() {
    zidooMonitorJob?.cancel()
    zidooMonitorJob = null
    if (ownsTorrentStream) {
        ownsTorrentStream = false
        torrentService.stopStream()
    }
    awaitingExternalPlayerResult = false
    pendingMetadata = null
    pendingCloudSessionToken = null
    pendingStartPositionMs = 0L
    isAutoLaunch = false
    ExternalPlaybackKeepAliveService.stop(appContext)
    Log.d(TAG, "Stopped tracking")
}
/**
 * Called on Zidoo when the user returns to the app.
 * Does NOT cancel the monitor job — it needs to finish detecting playback end
 * and saving progress. Only clears the auto-launch flag so the UI can dismiss overlays.
 */
fun ExternalPlaybackTracker.dismissOverlayOnly() {
    isAutoLaunch = false
    Log.d(TAG, "Dismissed overlay only (Zidoo monitor still running)")
}
