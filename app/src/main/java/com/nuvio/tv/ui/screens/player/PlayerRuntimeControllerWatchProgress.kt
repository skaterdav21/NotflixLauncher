package com.nuvio.tv.ui.screens.player

import android.util.Log
import androidx.media3.common.Player
import com.nuvio.tv.domain.model.WatchProgress
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal fun PlayerRuntimeController.startWatchProgressSaving() {
    watchProgressSaveJob?.cancel()
    watchProgressSaveJob = scope.launch {
        while (isActive) {
            delay(WATCH_PROGRESS_SAVE_INTERVAL_MS)
            saveWatchProgressIfNeeded()
        }
    }
}

internal fun PlayerRuntimeController.stopWatchProgressSaving() {
    watchProgressSaveJob?.cancel()
    watchProgressSaveJob = null
}

internal fun PlayerRuntimeController.saveWatchProgressIfNeeded() {
    if (!hasRenderedFirstFrame) return
    // A live stream's position is no point to come back to: resuming there seeks past what the
    // stream holds and nothing plays
    if (_playbackTimeline.value.isLive) return
    val currentPosition = currentPlaybackPositionMs() ?: return
    val duration = getEffectiveDuration(currentPosition)
    checkShortPlaceholderSource(duration)
    // Don't save progress for very short streams (< 2:01) — these are
    // typically error/warning messages or "stream not ready" placeholders that
    // would incorrectly mark content as watched when the user exits.
    if (isShortPlaceholderDuration(duration)) return

    if (kotlin.math.abs(currentPosition - lastSavedPosition) >= saveThresholdMs) {
        lastSavedPosition = currentPosition
        saveWatchProgressInternal(currentPosition, duration, syncRemote = false)
    }
}

internal fun PlayerRuntimeController.saveWatchProgress(naturalEnd: Boolean = false) {
    if (!hasRenderedFirstFrame) return
    if (_playbackTimeline.value.isLive) return
    val currentPosition = currentPlaybackPositionMs() ?: return
    val duration = getEffectiveDuration(currentPosition)
    if (isShortPlaceholderDuration(duration)) return
    saveWatchProgressInternal(currentPosition, duration, naturalEnd = naturalEnd)
}

internal fun PlayerRuntimeController.getEffectiveDuration(position: Long): Long {
    val playerDuration = currentPlaybackDurationMs()
    val effectiveDuration = maxOf(playerDuration, lastKnownDuration)
    if (effectiveDuration <= 0L) return 0L

    val isEnded = if (isUsingMpvEngine()) {
        position >= (effectiveDuration - 500L)
    } else {
        _exoPlayer?.playbackState == Player.STATE_ENDED || exoEndOverrunHandled
    }
    if (!isEnded && effectiveDuration < position) return 0L

    return effectiveDuration
}

internal fun PlayerRuntimeController.isShortPlaceholderStream(): Boolean {
    val position = currentPlaybackPositionMs() ?: return false
    return isShortPlaceholderDuration(getEffectiveDuration(position))
}

internal fun PlayerRuntimeController.currentWatchProgress(
    parentContentId: String,
    parentContentType: String,
    position: Long,
    duration: Long,
    lastWatched: Long
) = WatchProgress(
    contentId = parentContentId,
    contentType = parentContentType,
    name = contentName ?: title,
    poster = poster,
    backdrop = backdrop,
    logo = logo,
    videoId = currentVideoId ?: parentContentId,
    season = currentSeason,
    episode = currentEpisode,
    episodeTitle = currentEpisodeTitle,
    position = position,
    duration = duration,
    lastWatched = lastWatched
)

/** Adds the time played since the last save to the viewing log kept for a future year summary. */
private fun PlayerRuntimeController.recordNotflixWatchTime() {
    val played = notflixPlayingClock.take()
    val id = contentId?.takeIf { it.isNotBlank() } ?: return
    if (played < 1_000L) return
    val entry = com.nuvio.tv.data.local.NotflixWatchLogEntry(
        epochHour = System.currentTimeMillis() / 3_600_000L,
        type = contentType.orEmpty(),
        contentId = id,
        season = currentSeason,
        episode = currentEpisode,
        playedMs = played,
        name = contentName ?: title
    )
    scope.launch(kotlinx.coroutines.Dispatchers.IO) {
        runCatching { com.nuvio.tv.data.local.NotflixWatchLog.record(profileId, entry) }
    }
}

/**
 * @param naturalEnd the playback reached its end, which finishes it whatever bar the progress source
 * counts from: the trackers are told 100 there too.
 */
internal fun PlayerRuntimeController.saveWatchProgressInternal(
    position: Long,
    duration: Long,
    syncRemote: Boolean = true,
    naturalEnd: Boolean = false
) {
    // Another title of the disc, an extra, is not the item's progress.
    if (isPlayingDiscExtra()) return
    // A recording keeps its own place (kept out of Continue Watching and history).
    if (com.nuvio.tv.livetv.record.RecordingResume.isRecording(contentType)) {
        if (position >= 1000) com.nuvio.tv.livetv.record.RecordingResume.save(context, contentId, position, duration)
        // Also keep the bar on the card, and tell YouTube when signed in.
        if (com.nuvio.tv.youtube.YouTubeProgress.isYouTubeId(contentId)) {
            com.nuvio.tv.youtube.YouTubeProgress.record(
                context = context,
                contentId = contentId,
                positionMs = position,
                durationMs = duration,
                title = contentName ?: title,
                poster = poster,
            )
        }
        return
    }
    recordNotflixWatchTime()
    if (contentType.equals("cloud", ignoreCase = true)) {
        saveCloudLibraryProgress(position, duration, completed = false)
        return
    }
    val parentContentId = contentId?.takeIf { it.isNotEmpty() } ?: return
    val parentContentType = contentType?.takeIf { it.isNotEmpty() } ?: return

    if (position < 1000) return
    // Which copy it plays from, for resuming your provider's directly.
    com.nuvio.tv.livetv.ondemand.OnDemandResume.played(context, parentContentId, parentContentType, currentStreamUrl, currentAddonName)

    val fallbackPercent = if (duration <= 0L) 5f else null

    val progress = currentWatchProgress(parentContentId, parentContentType, position, duration, System.currentTimeMillis())
        .copy(progressPercent = fallbackPercent)
    val inMix = isInMix()
    // Past the app's own bar, a progress source that counts a watch only from a higher point decides
    // whether this stop finished the item: below its bar the source keeps a pause, and marking the
    // item watched here would show it watched next to the position the source offers to resume.
    // The marker is read now, on the player's thread.
    val asksSourceBar = !naturalEnd && progress.progressPercentage >= WatchProgress.COMPLETED_THRESHOLD
    val contentEndPercent = if (asksSourceBar) currentContentEndPercent() else null

    scope.launch(kotlinx.coroutines.NonCancellable) {
        try {
            val effectiveContentId = watchProgressRepository.normalizeParentContentId(
                parentContentId = progress.contentId,
                videoId = progress.videoId,
                profileId = profileId
            )
            // The bar travels on the row, so the repository's own completion check and a later read
            // of the saved row agree with the decision made here.
            val normalizedProgress = progress.copy(
                contentId = effectiveContentId,
                completionThresholdOverride = if (asksSourceBar) {
                    watchProgressRepository.sourceCompletionThreshold(contentEndPercent)
                } else {
                    null
                }
            )
            runCatching { episodeShufflePlayback.noteMixPlay(profileId, normalizedProgress, inMix) }
            if (normalizedProgress.isCompleted()) {
                if (!hasMarkedCurrentEpisodeCompleted) {
                    hasMarkedCurrentEpisodeCompleted = true
                    watchProgressRepository.markAsCompleted(
                        normalizedProgress,
                        profileId = profileId,
                        broadcastTrackingHistory = false
                    )
                }
                runCatching { tvRecommendationManager.onProgressRemoved(normalizedProgress.contentId) }
            } else if (!hasMarkedCurrentEpisodeCompleted) {
                // Only save in-progress when the episode has not already been
                // marked as completed during this playback session.  After
                // natural playback completion the player can report stale
                // position/duration values (e.g. duration=0 → fallbackPercent=5)
                // which would overwrite the completed entry in the mutation
                // store and push an incorrect low-progress value to remote.
                watchProgressRepository.saveProgress(
                    normalizedProgress,
                    profileId = profileId,
                    syncRemote = syncRemote
                )
                runCatching { tvRecommendationManager.updateSingleWatchNextProgram(normalizedProgress) }
            }
        } catch (error: IOException) {
            Log.w(PlayerRuntimeController.TAG, "Watch progress could not be saved", error)
        }
    }
}

internal fun PlayerRuntimeController.saveCloudLibraryProgress(
    position: Long,
    duration: Long,
    completed: Boolean
) {
    if (!completed && position < 1_000L) return
    val playbackContext = cloudPlaybackContext ?: return
    val file = playbackContext.fileForVideoId(currentVideoId) ?: return
    cloudPlaybackProgressStore.save(
        item = playbackContext.item,
        file = file,
        positionMs = position,
        durationMs = duration,
        completed = completed
    )
}

internal fun PlayerRuntimeController.currentPlaybackProgressPercent(): Float {
    if (!hasRenderedFirstFrame) return 0f
    val position = currentPlaybackPositionMs() ?: return 0f
    val duration = currentPlaybackDurationMs().takeIf { it > 0 } ?: lastKnownDuration
    if (duration <= 0L) return 0f
    return ((position.toFloat() / duration.toFloat()) * 100f).coerceIn(0f, 100f)
}
