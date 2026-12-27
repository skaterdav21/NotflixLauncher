package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.data.repository.AddonPlayerAction
import android.net.Uri
import android.util.Log
import androidx.media3.common.Player
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.upstream.DefaultAllocator
import com.nuvio.tv.R
import com.nuvio.tv.core.player.BitrateAwareLoadControl
import com.nuvio.tv.data.local.InternalPlayerEngine
import com.nuvio.tv.data.repository.SkipInterval
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import com.nuvio.tv.data.local.resetAssSubtitleAppearance
import com.nuvio.tv.data.local.resetSubtitleAppearance
import com.nuvio.tv.data.local.setAudioAmplificationDb
import com.nuvio.tv.data.local.setCenterMixLevelDb
import com.nuvio.tv.data.local.setNightMode
import com.nuvio.tv.data.local.setPersistAudioAmplification
import com.nuvio.tv.data.local.setSubtitleBackgroundColor
import com.nuvio.tv.data.local.setSubtitleBackgroundRadius
import com.nuvio.tv.data.local.setSubtitleBold
import com.nuvio.tv.data.local.setSubtitleCustomizeAss
import com.nuvio.tv.data.local.setSubtitleFontId
import com.nuvio.tv.data.local.setSubtitleHdrBrightness
import com.nuvio.tv.data.local.setSubtitleHdrTextColor
import com.nuvio.tv.data.local.setSubtitleOutlineColor
import com.nuvio.tv.data.local.setSubtitleOutlineEnabled
import com.nuvio.tv.data.local.setSubtitleShadowEnabled
import com.nuvio.tv.data.local.setSubtitleShadowOpacity
import com.nuvio.tv.data.local.setSubtitleShadowSize
import com.nuvio.tv.data.local.setSubtitleTextColor
import com.nuvio.tv.data.local.setSubtitleVerticalOffset

internal const val WATCH_PROGRESS_SAVE_INTERVAL_MS = 90_000L

internal fun PlayerRuntimeController.skipActiveInterval(): Boolean {
    return skipInterval(_uiState.value.activeSkipInterval ?: return false)
}

internal fun PlayerRuntimeController.skipInterval(interval: SkipInterval): Boolean {
    if (interval.type == "post-credits") return false
    val duration = currentPlaybackDurationMs().takeIf { it > 0 } ?: Long.MAX_VALUE
    val postCredits = interval.followingPostCreditsScene(skipIntervals, currentPlaybackDurationMs())
    val targetTime = postCredits?.startTime ?: interval.endTime
    val seekMs = if (targetTime == Double.MAX_VALUE) {
        duration
    } else {
        (targetTime * 1000).toLong()
    }
    val seekParameters = if (postCredits != null || interval.type == "movie-credits") {
        SeekParameters.EXACT
    } else SeekParameters.NEXT_SYNC
    val requested = seekMs.coerceAtMost(duration)
    val target = if (isPartyControlLocked) ownSeekTarget(requested) ?: return false else requested
    seekPlaybackTo(target, seekParameters)
    scheduleProgressSyncAfterSeek()
    publishPartyPlayback(positionMs = target)
    _uiState.update { it.copy(activeSkipInterval = null, skipIntervalDismissed = true) }
    return true
}

internal fun PlayerRuntimeController.resetPostPlayStateAfterPlaybackEnded() {
    if (!shouldResetPostPlayStateAfterPlaybackEnded(
            state = _uiState.value,
            hasInFlightNextEpisodeAutoPlay = nextEpisodeAutoPlayJob?.isActive == true
        )
    ) {
        return
    }

    // If auto-play is enabled and the user dismissed the card earlier,
    // still auto-play the next episode when playback ends naturally.
    val state = _uiState.value
    val autoPlayEligible = streamAutoPlayNextEpisodeEnabledSetting &&
        state.nextEpisode?.hasAired == true &&
        nextEpisodeVideo != null
    if (autoPlayEligible && (state.postPlayDismissedForCurrentEpisode || state.postPlayMode == null)) {
        playNextEpisode()
        return
    }

    resetPostPlayOverlayState(clearEpisode = false)
}

internal fun shouldResetPostPlayStateAfterPlaybackEnded(
    state: PlayerUiState,
    hasInFlightNextEpisodeAutoPlay: Boolean
): Boolean {
    if (state.postPlayMode?.blocksNaturalCompletion() == true) return false
    if (hasInFlightNextEpisodeAutoPlay) return false
    return true
}

/**
 * Whether an ENDED / near-end event should count as a real episode finish.
 *
 * Debrid cache-sync placeholders and unplayable source responses (e.g. RAR-only
 * torrents, "service unavailable" error clips) often report a short duration and
 * reach STATE_ENDED. Treating those as natural completion marks the episode watched
 * and chains auto-play next through an entire season. Mirror the external-player
 * guard in [com.nuvio.tv.core.player.ExternalPlaybackTracker].
 */
internal fun shouldTreatAsNaturalPlaybackCompletion(
    hasRenderedFirstFrame: Boolean,
    hasFatalError: Boolean,
    durationMs: Long
): Boolean {
    if (hasFatalError) return false
    if (!hasRenderedFirstFrame) return false
    if (isShortPlaceholderDuration(durationMs)) return false
    return true
}

/** Streams shorter than ~2:01 are treated as error/placeholder clips, not real episodes. */
internal fun isShortPlaceholderDuration(duration: Long): Boolean = duration in 1..120_999L

/** Jumps past a SponsorBlock segment you've chosen to skip. */
internal fun PlayerRuntimeController.skipYouTubeSponsorSegment(player: androidx.media3.exoplayer.ExoPlayer, positionMs: Long) {
    val id = contentId
    if (!com.nuvio.tv.youtube.YouTubeProgress.isYouTubeId(id) || player.isCurrentMediaItemLive) return
    val session = sponsorSession ?: com.nuvio.tv.youtube.SponsorBlockSession(
        context, id!!.removePrefix(com.nuvio.tv.youtube.YouTubeProgress.ID_PREFIX)
    ).also { sponsorSession = it }
    session.onPosition(positionMs) { player.seekTo(it) }
}

private val allocatorTargetBufferSize by lazy {
    runCatching {
        DefaultAllocator::class.java.getDeclaredField("targetBufferSize").apply { isAccessible = true }
    }.getOrNull()
}

private fun PlayerRuntimeController.isOnDemandForDiagnostics(): Boolean =
    !LivePlaybackUiPolicy.isLivePlayback(
        playerReportsLive = _exoPlayer?.isCurrentMediaItemLive == true,
        contentType = contentType,
        latchedLive = _playbackTimeline.value.isLive
    ) && !com.nuvio.tv.livetv.record.RecordingResume.isRecording(contentType)

internal fun PlayerRuntimeController.captureOnDemandPlaybackMemorySnapshot(): PlaybackMemorySnapshot? =
    if (isOnDemandForDiagnostics()) capturePlaybackMemorySnapshot() else null

internal fun PlayerRuntimeController.capturePlaybackMemorySnapshot(): PlaybackMemorySnapshot {
    val runtime = Runtime.getRuntime()
    val loadControl = _loadControl.takeIf { _exoPlayer != null && !isUsingMpvEngine() }
    val allocator = loadControl?.allocator
    val targetBytes = when (loadControl) {
        is BitrateAwareLoadControl -> loadControl.activeTargetBufferBytes
        // Stock Media3 exposes allocated bytes publicly, but keeps the selected target private.
        else -> (allocator as? DefaultAllocator)?.let {
            runCatching { synchronized(it) { allocatorTargetBufferSize?.getInt(it) } }.getOrNull()
        }
    }

    return PlaybackMemorySnapshot(
        javaHeapUsedBytes = (runtime.totalMemory() - runtime.freeMemory()).coerceAtLeast(0L),
        javaHeapLimitBytes = runtime.maxMemory(),
        exoAllocatedBufferBytes = allocator?.totalBytesAllocated?.toLong()?.takeIf { it >= 0L },
        exoTargetBufferBytes = targetBytes?.toLong()?.takeIf { it > 0L }
    )
}

internal fun PlayerRuntimeController.startProgressUpdates() {
    progressJob?.cancel()
    progressJob = scope.launch {
        while (isActive) {
            if (isUsingMpvEngine()) {
                val view = mpvView
                if (view != null) {
                    val failure = view.consumePlaybackFailure()
                    if (failure != null && streamFallbackSession?.ownsPlayback(currentStreamUrl) == true) {
                        if (tryMpvFallbackUserAgentRetry()) {
                            delay(150L)
                            continue
                        }
                        pauseWatchStatsPlayback()
                        if (!maybeAutoSwitchInternalPlayerOnStartupError(failure, allowEngineFailover = true) &&
                            !tryNextStream(failure)
                        ) {
                            cancelNextEpisodeAutoPlayOnFatalError()
                            _uiState.update { it.copy(error = failure, isBuffering = false, showLoadingOverlay = false) }
                        }
                        return@launch
                    }
                    val pos = view.currentPositionMs().coerceAtLeast(0L)
                    val playerDuration = view.durationMs().coerceAtLeast(0L)
                    applyPendingMpvSeekIfNeeded(
                        view = view,
                        currentPositionMs = pos,
                        durationMs = playerDuration
                    )
                    val playingNow = view.isPlayingNow()
                    subtitleCueTracker.updateText(view.currentSubtitleText())
                    val pausedForCache = view.isPausedForCacheNow()
                    val cacheBuffering = pausedForCache || view.isCoreIdleNow()
                    val fromRequestedMedia = view.isPositionFromRequestedMedia()
                    var firstFrameReady = hasRenderedFirstFrame
                        if (!firstFrameReady) {
                            firstFrameReady = fromRequestedMedia &&
                                (pos > 0L || (playingNow && !cacheBuffering && playerDuration > 0L))
                            if (firstFrameReady) {
                                hasRenderedFirstFrame = true
                                if (mpvFallbackUserAgentRetried) {
                                    PlayerPlaybackNetworking.rememberFallbackUserAgentHost(currentStreamUrl)
                                }
                                markMpvChaptersStale()
                                recordPlayedRelease()
                                resetMpvStartupWatchdog()
                                scheduleMpvStableProgressReset()
                                val clickToFirstFrameMs = launchStartedAtElapsedMs
                                    ?.let { (android.os.SystemClock.elapsedRealtime() - it).coerceAtLeast(0L) }
                                    ?: -1L
                                val initToFirstFrameMs = (System.currentTimeMillis() - playerInitializationStartedAtMs)
                                    .coerceAtLeast(0L)
                                playbackAnalyticsDiagnostics.recordRawEventLine(
                                    "PLAYBACK_STARTUP: clickToFirstFrameMs=$clickToFirstFrameMs " +
                                        "initToFirstFrameMs=$initToFirstFrameMs playbackSpeed=${_uiState.value.playbackSpeed} " +
                                        "currentPositionMs=$pos durationMs=$playerDuration engine=MPV " +
                                        "host=${currentStreamUrl.safePlaybackEventsHost()}"
                                )
                                finishLoadingDiagnostics("mpv_first_frame_ready")
                                if (_uiState.value.postPlayDismissedForCurrentEpisode) {
                                    _uiState.update { it.copy(postPlayDismissedForCurrentEpisode = false) }
                                }
                            }
                        }
                    maybeRunMpvStartupWatchdog(view)
                    if (playerDuration > lastKnownDuration) {
                        lastKnownDuration = playerDuration
                    }
                    val displayPosition = pendingPreviewSeekPosition ?: pos
                    val bufferedPosition = pos + (view.demuxerCacheDurationSec() * 1000.0).toLong()
                    val playingForWatchClock = playingNow && !cacheBuffering
                    mpvDurationGrowth = LivePlaybackUiPolicy.nextDurationGrowth(
                        previous = mpvDurationGrowth,
                        mediaKey = currentStreamUrl,
                        durationMs = playerDuration,
                        fromRequestedMedia = fromRequestedMedia
                    )
                    val isLive = view.isLiveStreamNow()
                    publishPlaybackTimeline(
                        currentPosition = displayPosition,
                        duration = playerDuration,
                        bufferedPosition = bufferedPosition.coerceAtLeast(displayPosition),
                        // A recording still being made looks live to the player (and its
                        // length keeps growing), but it's a recording: skipping back and forward stay on.
                        playerReportsLive = ((view.isPositionFromRequestedMedia() && isLive) || mpvDurationGrowth.grew) &&
                            !com.nuvio.tv.livetv.record.RecordingResume.isRecording(contentType),
                        isPlaying = playingForWatchClock
                    )
                    if (fromRequestedMedia && isOnDemandForDiagnostics()) {
                        playbackAnalyticsDiagnostics.recordMpvProgressSnapshot(
                            positionMs = pos,
                            bufferedPositionMs = bufferedPosition,
                            durationMs = playerDuration,
                            speed = _uiState.value.playbackSpeed,
                            playWhenReady = playingNow,
                            isBuffering = !firstFrameReady || pausedForCache,
                            rebufferCount = rebufferCount,
                            rebufferTotalMs = rebufferTotalMs
                        )
                    }
                    // Prefer the largest known duration; MPV can report a shorter one transiently.
                    // The playerDuration check stays: lastKnownDuration can still hold the previous
                    // stream's value until it resets.
                    val effectiveDuration = maxOf(playerDuration, lastKnownDuration)
                    val nearEnd = endDetectionArmed && playerDuration > 0L &&
                        pos >= (effectiveDuration - PlayerNextEpisodeRules.NEAR_END_MS)
                    val eofNow = view.isEofReached()
                    updateWatchStatsPlayback(
                        playing = watchStatsMpvMediaRequested && firstFrameReady &&
                            fromRequestedMedia && playingForWatchClock && !eofNow,
                        live = isLive || mpvDurationGrowth.grew
                    )
                    if (firstFrameReady && fromRequestedMedia && !eofNow && !pausedForCache) {
                        updatePlaybackWebhook(playingForWatchClock, !playingNow, pos, playerDuration)
                    }
                    if (!eofNow) mpvEofSeenClear = true
                    val mpvEofReached = mpvEofSeenClear && eofNow
                    val naturalEnded = !isLive && (nearEnd || mpvEofReached) && shouldTreatAsNaturalPlaybackCompletion(
                        hasRenderedFirstFrame = firstFrameReady,
                        hasFatalError = !_uiState.value.error.isNullOrBlank(),
                        durationMs = effectiveDuration
                    )
                    // A recording that has played to its end finishes (and returns to
                    // Recordings) whatever its length; the check above skips anything under about
                    // two minutes as a placeholder clip.
                    val recordingEnded = !naturalEnded &&
                        com.nuvio.tv.livetv.record.RecordingResume.isRecording(contentType) &&
                        !isLive && mpvEofReached && firstFrameReady &&
                        _uiState.value.error.isNullOrBlank()
                    val wasEnded = _uiState.value.playbackEnded
                    _uiState.update { state ->
                        state.copy(
                            isPlaying = playingNow,
                            isBuffering = if (naturalEnded || recordingEnded) false else (!firstFrameReady || cacheBuffering),
                            showLoadingOverlay = if (state.loadingOverlayEnabled) !firstFrameReady else false,
                            // Snap the loading-logo fill to 100% once playback is
                            // ready so the logo finishes filling on dismissal.
                            loadingProgress = if (firstFrameReady && state.loadingProgress != null) 1f else state.loadingProgress,
                            playbackEnded = naturalEnded || recordingEnded
                        )
                    }
                    if (playingForWatchClock) tryShowParentalGuide()
                    // libmpv has no Media3 listener callbacks. Keep Android's active media
                    // session in sync with the state sampled by this existing progress tick.
                    refreshMpvMediaSession()
                    updateMpvTracksOnTick()
                    updateMpvChaptersOnTick()
                    recomputeChapterSkipIntervalsIfNeeded()
                    updateActiveSkipInterval(pos)
                    if (!_playbackTimeline.value.isLive) {
                        evaluatePostPlayOverlayVisibility(
                            positionMs = pos,
                            durationMs = playerDuration
                        )
                    }
                    if (naturalEnded && !wasEnded) {
                        // Short placeholders never set naturalEnded, so they cannot mark
                        // watched or auto-advance (see #2819).
                        handleNaturalPlaybackEnded()
                    }
                }
                reportServerPlayback()
                delay(500)
                continue
            }

            _exoPlayer?.let { player ->
                // Also picks up opting in while the player is already playing.
                updateExoWatchStats(player)
                val pos = player.currentPosition.coerceAtLeast(0L)
                skipYouTubeSponsorSegment(player, pos)
                val playerDuration = player.duration
                if (playerDuration > lastKnownDuration) {
                    lastKnownDuration = playerDuration
                }
                val displayPosition = pendingPreviewSeekPosition ?: pos
                publishPlaybackTimeline(
                    currentPosition = displayPosition,
                    duration = playerDuration.coerceAtLeast(0L),
                    bufferedPosition = player.bufferedPosition.coerceAtLeast(displayPosition),
                    // A recording still being made looks live to the player, but
                    // it's a recording: skipping back and forward stay on.
                    playerReportsLive = player.isCurrentMediaItemLive &&
                        !com.nuvio.tv.livetv.record.RecordingResume.isRecording(contentType),
                    isPlaying = player.isPlaying
                )
                if (hasRenderedFirstFrame && player.playbackState == Player.STATE_READY) {
                    updatePlaybackWebhook(player.isPlaying, !player.playWhenReady, pos, playerDuration)
                }
                // A recording that has played to its end finishes (and returns to
                // Recordings) whatever its length; Nuvio's own end check skips anything under
                // about two minutes as a placeholder clip.
                if (com.nuvio.tv.livetv.record.RecordingResume.isRecording(contentType) &&
                    player.playbackState == Player.STATE_ENDED &&
                    !player.isCurrentMediaItemLive &&
                    !_uiState.value.playbackEnded &&
                    _uiState.value.error.isNullOrBlank()
                ) {
                    _uiState.update { it.copy(playbackEnded = true, isBuffering = false) }
                }
                playbackAnalyticsDiagnostics.recordProgressSnapshot(
                    player = player,
                    hasRenderedFirstFrame = hasRenderedFirstFrame,
                    rebufferCount = rebufferCount,
                    rebufferTotalMs = rebufferTotalMs
                )
                // Update torrent rebuffer progress from ExoPlayer's buffer state
                if (isTorrentStream && _uiState.value.isBuffering && hasRenderedFirstFrame) {
                    val bufferedAheadMs = (player.bufferedPosition - pos).coerceAtLeast(0)
                    val bufferedSec = bufferedAheadMs / 1000f
                    val statsHidden = _uiState.value.hideTorrentStats
                    val message = if (statsHidden) {
                        null
                    } else {
                        val speed = formatTorrentSpeed(context, _uiState.value.torrentDownloadSpeed)
                        val peerInfo = context.getString(
                            R.string.player_torrent_peer_info,
                            _uiState.value.torrentSeeds,
                            _uiState.value.torrentPeers
                        )
                        val bufLabel = String.format("%.0fs", bufferedSec)
                        context.getString(
                            R.string.player_torrent_buffered_status,
                            bufLabel,
                            peerInfo,
                            speed
                        )
                    }
                    val progress = (bufferedSec / 10f).coerceIn(0f, 1f)
                    _uiState.update {
                        it.copy(
                            torrentBufferingMessage = message,
                            torrentBufferingProgress = progress
                        )
                    }
                }
                recomputeChapterSkipIntervalsIfNeeded()
                updateActiveSkipInterval(pos)
                if (!_playbackTimeline.value.isLive) {
                    evaluatePostPlayOverlayVisibility(
                        positionMs = pos,
                        durationMs = playerDuration.coerceAtLeast(0L)
                    )
                }
                checkExoPlaybackOverrun(player, pos, playerDuration)

                if (player.isPlaying) {
                    val now = System.currentTimeMillis()
                    if (now - lastBufferLogTimeMs >= 10_000) {
                        lastBufferLogTimeMs = now
                        val bufAhead = (player.bufferedPosition - player.currentPosition) / 1000
                        val loading = player.isLoading
                        val runtime = Runtime.getRuntime()
                        val usedMb = (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024)
                        val maxMb = runtime.maxMemory() / (1024 * 1024)
                        Log.d(PlayerRuntimeController.TAG, "BUFFER: ahead=${bufAhead}s, loading=$loading, heap=$usedMb/${maxMb}MB, pos=${pos / 1000}s")
                        
                        if (NuvioExoPlayerPerformanceHelper.shouldLogMemoryFootprint()) {
                            val defaultAllocator = _loadControl?.allocator as? androidx.media3.exoplayer.upstream.DefaultAllocator
                            val totalFootprintBytes = defaultAllocator?.let { allocator ->
                                runCatching { allocator.memoryFootprint.toLong() }.getOrDefault(0L)
                            } ?: 0L
                            val totalActiveBytes = defaultAllocator?.totalBytesAllocated?.toLong() ?: 0L
                            val footprintMb = totalFootprintBytes / (1024 * 1024)
                            val activeMb = totalActiveBytes / (1024 * 1024)
                            Log.d("ExoMemory", "Off-heap OS ahead: $footprintMb MB, active: $activeMb MB")
                        }
                    }
                }
            }
            reportServerPlayback()
            delay(500)
        }
    }
}

internal const val EXO_END_OVERRUN_GRACE_MS = 1_000L

/** Whether at least one audio renderer is enabled and every enabled one has ended. */
private fun exoAudioRendererEnded(player: androidx.media3.exoplayer.ExoPlayer): Boolean =
    runCatching {
        val audio = (0 until player.rendererCount)
            .filter { player.getRendererType(it) == androidx.media3.common.C.TRACK_TYPE_AUDIO }
            .map { player.getRenderer(it) }
            .filter { it.state != androidx.media3.exoplayer.Renderer.STATE_DISABLED }
        audio.isNotEmpty() && audio.all { it.isEnded }
    }.getOrDefault(false)

/**
 * ExoPlayer only reaches STATE_ENDED once every enabled renderer reports isEnded().
 * Some hardware decoders never let the video renderer read the end-of-stream
 * marker, so it never ends: audio finishes, the screen goes black and the
 * standalone clock keeps ticking past the duration forever.
 * Once audio has ended past the duration, finish naturally instead.
 */
internal fun PlayerRuntimeController.checkExoPlaybackOverrun(
    player: androidx.media3.exoplayer.ExoPlayer,
    positionMs: Long,
    durationMs: Long
) {
    if (durationMs <= 0L || player.isCurrentMediaItemLive) return
    if (player.playbackState == Player.STATE_ENDED) return
    val overrunMs = positionMs - durationMs
    if (overrunMs <= 0L) {
        if (exoEndOverrunHandled) {
            // User seeked back after a forced end; allow detection again.
            exoEndOverrunHandled = false
            _uiState.update { it.copy(playbackEnded = false) }
        }
        return
    }
    if (exoEndOverrunHandled || overrunMs < EXO_END_OVERRUN_GRACE_MS) return
    if (!endDetectionArmed || !hasRenderedFirstFrame) return
    // Audio still running past duration means the duration is wrong, not the player.
    if (!exoAudioRendererEnded(player)) return

    exoEndOverrunHandled = true
    Log.i(
        PlayerRuntimeController.TAG,
        "EXO_END_OVERRUN: forcing natural end positionMs=$positionMs durationMs=$durationMs"
    )
    val naturalEnded = shouldTreatAsNaturalPlaybackCompletion(
        hasRenderedFirstFrame = hasRenderedFirstFrame,
        hasFatalError = !_uiState.value.error.isNullOrBlank(),
        durationMs = maxOf(durationMs, lastKnownDuration)
    )
    if (!naturalEnded) return
    // Stop the runaway clock. The completion scrobble below clears the active
    // scrobble, so the pause that follows does not send a Trakt pause.
    _uiState.update { it.copy(playbackEnded = true, isBuffering = false) }
    handleNaturalPlaybackEnded()
    player.pause()
}

internal fun PlayerRuntimeController.stopProgressUpdates() {
    progressJob?.cancel()
    progressJob = null
    // A recording that has played to its end finishes (and returns to Recordings)
    // whatever its length. Nuvio's own end check skips anything under about two minutes as a
    // placeholder clip, and the progress check above stops at the end, so it's caught here,
    // where the player stops it.
    val player = _exoPlayer
    if (player != null &&
        !isUsingMpvEngine() &&
        com.nuvio.tv.livetv.record.RecordingResume.isRecording(contentType) &&
        player.playbackState == Player.STATE_ENDED &&
        !player.isCurrentMediaItemLive &&
        !_uiState.value.playbackEnded &&
        _uiState.value.error.isNullOrBlank()
    ) {
        _uiState.update { it.copy(playbackEnded = true, isBuffering = false) }
    }
}

/**
 * Handles a natural end-of-playback event for ExoPlayer / MPV.
 *
 * Short debrid placeholders and fatal-error states must not mark the episode
 * watched or trigger auto-play next.
 */
internal fun PlayerRuntimeController.handleNaturalPlaybackEnded() {
    if (returnToFeatureAfterExtraEnded()) return
    val position = currentPlaybackPositionMs() ?: 0L
    val duration = getEffectiveDuration(position)
    val hasFatalError = !_uiState.value.error.isNullOrBlank()
    if (!shouldTreatAsNaturalPlaybackCompletion(
            hasRenderedFirstFrame = hasRenderedFirstFrame,
            hasFatalError = hasFatalError,
            durationMs = duration
        )
    ) {
        Log.i(
            PlayerRuntimeController.TAG,
            "Ignoring non-natural ENDED: firstFrame=$hasRenderedFirstFrame " +
                "error=$hasFatalError durationMs=$duration positionMs=$position"
        )
        // Prevent PlayerScreen from dispatching onPlaybackEnded / next-episode navigation.
        _uiState.update { it.copy(playbackEnded = false) }
        nextEpisodeAutoPlayJob?.cancel()
        nextEpisodeAutoPlayJob = null
        return
    }

    webhookSession.finish(
        nextEpisodeAutoPlayJob?.isActive == true ||
            (streamAutoPlayNextEpisodeEnabledSetting && _uiState.value.nextEpisode?.hasAired == true &&
                nextEpisodeVideo != null)
    )

    emitAddonPlayerEvent(AddonPlayerAction.STOP)
    emitCompletionScrobbleStop(progressPercent = 100f)
    if (contentType.equals("cloud", ignoreCase = true)) {
        saveCloudLibraryProgress(position, duration, completed = true)
    } else {
        saveWatchProgress(naturalEnd = true)
    }
    if (_uiState.value.sleepTimerEndOfEpisode) {
        cancelSleepTimer()
        userPausedManually = true
        if (isUsingMpvEngine()) {
            mpvView?.setPaused(true)
        } else {
            _exoPlayer?.let { p ->
                runCatching {
                    p.playWhenReady = false
                    p.pause()
                }
            }
        }
        resetPostPlayStateAfterPlaybackEnded()
        _uiState.update { it.copy(playbackEnded = false, showControls = true) }
        return
    }
    resetPostPlayStateAfterPlaybackEnded()
}

/**
 * Cancels any in-flight next-episode auto-play / still-watching prompt when a
 * fatal player error is shown. Callers should also clear [PlayerUiState.playbackEnded]
 * and [PlayerUiState.postPlayMode] in the same state update as the error message.
 */
internal fun PlayerRuntimeController.cancelNextEpisodeAutoPlayOnFatalError() {
    webhookSession.stop()
    nextEpisodeAutoPlayJob?.cancel()
    nextEpisodeAutoPlayJob = null
    stillWatchingPromptJob?.cancel()
    stillWatchingPromptJob = null
}

internal fun Player.isBufferingWithPlayIntent(): Boolean =
    playbackState == Player.STATE_BUFFERING && playWhenReady

fun PlayerRuntimeController.onEvent(
    event: PlayerEvent,
    showPlaybackControls: Boolean = true,
) {
    if (showPlaybackControls && event != PlayerEvent.OnParentalGuideHide) {
        onUserInteraction()
    }
    when (event) {
        PlayerEvent.OnPlayPause, is PlayerEvent.OnSetPlaybackPaused -> {
            val partyControlsLocked = isPartyControlLocked
            val usingMpv = isUsingMpvEngine()
            val player = _exoPlayer
            val bufferingWithPlayIntent = player?.isBufferingWithPlayIntent() == true
            val canPause = when {
                partyControlsLocked -> hasActivePlayIntent()
                usingMpv -> isPlaybackCurrentlyPlaying()
                else -> player?.isPlaying == true || bufferingWithPlayIntent
            }
            if (event is PlayerEvent.OnSetPlaybackPaused && event.paused != canPause) return

            if (partyControlsLocked) {
                toggleOwnPlayback()
                return
            }
            if (usingMpv) {
                if (canPause) {
                    userPausedManually = true
                    setPlaybackPaused(true)
                    stopProgressUpdates()
                    stopWatchProgressSaving()
                    emitPauseScrobbleForCurrentProgress()
                    // Same as Exo's pause: a paused player left alone can be killed by the system.
                    saveWatchProgress()
                    schedulePauseOverlay()
                } else {
                    userPausedManually = false
                    cancelPauseOverlay()
                    setPlaybackPaused(false)
                    startProgressUpdates()
                    startWatchProgressSaving()
                    scheduleHideControls()
                    emitScrobbleStart()
                }
                publishPartyPlayback(paused = canPause)
            } else if (player != null) {
                if (canPause) {
                    userPausedManually = true
                    player.pause()
                    if (bufferingWithPlayIntent && hasRenderedFirstFrame) {
                        emitPauseScrobbleForCurrentProgress()
                        saveWatchProgress()
                    }
                    schedulePauseOverlay()
                } else {
                    userPausedManually = false
                    cancelPauseOverlay()
                    player.play()
                }
                publishPartyPlayback(paused = !player.playWhenReady)
            }
            if (showPlaybackControls) showControlsTemporarily()
        }
        PlayerEvent.OnSeekForward -> {
            if (_playbackTimeline.value.isLive) return
            onEvent(PlayerEvent.OnSeekBy(deltaMs = PlayerScrubRates.STEP_SHORT_MS))
        }
        PlayerEvent.OnSeekBackward -> {
            if (_playbackTimeline.value.isLive) return
            onEvent(PlayerEvent.OnSeekBy(deltaMs = -PlayerScrubRates.STEP_SHORT_MS))
        }
        is PlayerEvent.OnSeekBy -> {
            if (_playbackTimeline.value.isLive) return
            pendingPreviewSeekPosition = null
            val current = currentPlaybackPositionMs() ?: 0L
            val maxDuration = currentPlaybackDurationMs().takeIf { it >= 0 } ?: Long.MAX_VALUE
            val requested = (current + event.deltaMs)
                .coerceAtLeast(0L)
                .coerceAtMost(maxDuration)
            val target = if (isPartyControlLocked) ownSeekTarget(requested) ?: return else requested
            maybeShowSubtitlesOnRewind(fromMs = current, toMs = target)
            val seekParameters = if (event.deltaMs < 0L) {
                SeekParameters.PREVIOUS_SYNC
            } else {
                SeekParameters.NEXT_SYNC
            }
            seekPlaybackTo(target, seekParameters)
            updatePlaybackTimeline(currentPosition = target)
            scheduleProgressSyncAfterSeek()
            publishPartyPlayback(positionMs = target)
            if (_uiState.value.showControls) {
                showControlsTemporarily()
            } else {
                showSeekOverlayTemporarily()
            }
        }
        is PlayerEvent.OnPreviewSeekBy -> {
            if (_playbackTimeline.value.isLive && !isYouTubeLive) return
            // A live window can report no duration; leave the upper bound to the player, which
            // clamps to the live edge, instead of clamping every step to zero.
            val maxDuration = if (_playbackTimeline.value.isLive) {
                currentPlaybackDurationMs().takeIf { it > 0 } ?: Long.MAX_VALUE
            } else {
                currentPlaybackDurationMs().takeIf { it >= 0 } ?: Long.MAX_VALUE
            }
            val basePosition = pendingPreviewSeekPosition ?: currentPlaybackPositionMs()?.coerceAtLeast(0L) ?: 0L
            val target = (basePosition + event.deltaMs)
                .coerceAtLeast(0L)
                .coerceAtMost(maxDuration)
            pendingPreviewSeekPosition = target
            updatePlaybackTimeline(currentPosition = target)
            if (_uiState.value.showControls) {
                showControlsTemporarily()
            } else {
                showSeekOverlayTemporarily()
            }
        }
        PlayerEvent.OnCommitPreviewSeek -> {
            if (_playbackTimeline.value.isLive && !isYouTubeLive) return
            val requested = pendingPreviewSeekPosition
            if (requested != null) {
                val target = if (isPartyControlLocked) ownSeekTarget(requested) else requested
                if (target == null) {
                    pendingPreviewSeekPosition = null
                    updatePlaybackTimeline(currentPosition = currentPlaybackPositionMs() ?: 0L)
                    return
                }
                currentPlaybackPositionMs()?.let { maybeShowSubtitlesOnRewind(fromMs = it, toMs = target) }
                seekPlaybackTo(target, SeekParameters.CLOSEST_SYNC)
                updatePlaybackTimeline(currentPosition = target)
                pendingPreviewSeekPosition = null
                scheduleProgressSyncAfterSeek()
                publishPartyPlayback(positionMs = target)
                if (_uiState.value.showControls) {
                    showControlsTemporarily()
                } else {
                    showSeekOverlayTemporarily()
                }
            }
        }
        is PlayerEvent.OnSeekTo -> {
            if (_playbackTimeline.value.isLive && !isYouTubeLive) return
            pendingPreviewSeekPosition = null
            val target = if (isPartyControlLocked) ownSeekTarget(event.position) ?: return else event.position
            currentPlaybackPositionMs()?.let { maybeShowSubtitlesOnRewind(fromMs = it, toMs = target) }
            seekPlaybackTo(target, SeekParameters.CLOSEST_SYNC)
            updatePlaybackTimeline(currentPosition = target)
            scheduleProgressSyncAfterSeek()
            publishPartyPlayback(positionMs = target)
            if (showPlaybackControls) {
                if (_uiState.value.showControls) {
                    showControlsTemporarily()
                } else {
                    showSeekOverlayTemporarily()
                }
            }
        }
        is PlayerEvent.OnSkipChapter -> {
            val chapters = _uiState.value.chapters
            if (chapters.isEmpty() || _playbackTimeline.value.isLive) return
            val position = pendingPreviewSeekPosition ?: currentPlaybackPositionMs() ?: return
            val target = if (event.forward) {
                PlayerChapters.nextStartMs(chapters, position)
            } else {
                PlayerChapters.previousStartMs(chapters, position)
            } ?: return
            seekToChapter(target)
        }
        PlayerEvent.OnShowChaptersPanel -> showChaptersPanel()
        PlayerEvent.OnDismissChaptersPanel -> dismissChaptersPanel()
        is PlayerEvent.OnSelectChapter -> {
            val chapter = _uiState.value.chapters.getOrNull(event.index) ?: return
            _uiState.update { it.copy(showChaptersPanel = false) }
            seekToChapter(chapter.startMs)
        }
        is PlayerEvent.OnSelectAudioTrack -> {
            logSwitchTrace(
                stage = "event-select-audio",
                message = "index=${event.index}"
            )
            if (_uiState.value.serverAudioTracks.isNotEmpty()) {
                selectServerAudio(event.index)
            } else {
                rememberAudioSelection(event.index)
                selectAudioTrack(event.index)
            }
            _uiState.update {
                it.copy(
                    showAudioOverlay = false,
                    showSubtitleDelayOverlay = false,
                    showSubtitleTimingDialog = false
                )
            }
        }
        is PlayerEvent.OnSetAudioDelayMs -> {
            applyAudioDelay(event.delayMs)
        }
        is PlayerEvent.OnSetAudioAmplificationDb -> {
            val clampedDb = event.db.coerceIn(AUDIO_AMPLIFICATION_MIN_DB, AUDIO_AMPLIFICATION_MAX_DB)
            applyAudioAmplification(clampedDb)
            if (_uiState.value.persistAudioAmplification) {
                scope.launch {
                    playerSettingsDataStore.setAudioAmplificationDb(clampedDb)
                }
            }
        }
        is PlayerEvent.OnSetPersistAudioAmplification -> {
            val currentDb = _uiState.value.audioAmplificationDb
            val currentCenterMixDb = _uiState.value.centerMixLevelDb
            _uiState.update { it.copy(persistAudioAmplification = event.enabled) }
            scope.launch {
                playerSettingsDataStore.setPersistAudioAmplification(
                    enabled = event.enabled,
                    dbToPersist = if (event.enabled) currentDb else null,
                    centerMixDbToPersist = if (event.enabled) currentCenterMixDb else null
                )
            }
        }
        is PlayerEvent.OnSetNightMode -> {
            applyNightMode(event.mode)
            scope.launch {
                playerSettingsDataStore.setNightMode(event.mode)
            }
        }
        is PlayerEvent.OnSetCenterMixLevelDb -> {
            val clampedDb = event.db.coerceIn(CENTER_MIX_LEVEL_MIN_DB, CENTER_MIX_LEVEL_MAX_DB)
            applyCenterMixLevel(clampedDb)
            if (_uiState.value.persistAudioAmplification) {
                scope.launch {
                    playerSettingsDataStore.setCenterMixLevelDb(clampedDb)
                }
            }
        }
        is PlayerEvent.OnSelectSubtitleTrack -> {
            logSwitchTrace(
                stage = "event-select-subtitle-internal",
                message = "index=${event.index}"
            )
            forgetRewindSubtitles()
            selectInternalSubtitleByUser(event.index)
            _uiState.update {
                it.copy(
                    showSubtitleOverlay = true,
                    showSubtitleStylePanel = false,
                    showSubtitleTimingDialog = false,
                    showSubtitleDelayOverlay = false,
                    showControls = true,
                    selectedAddonSubtitle = null
                )
            }
        }
        PlayerEvent.OnDisableSubtitles -> {
            logSwitchTrace(
                stage = "event-disable-subtitles",
                message = "selectedSubtitleIndex=${_uiState.value.selectedSubtitleTrackIndex}"
            )
            forgetRewindSubtitles()
            disableSubtitlesByUser()
            stopSecondAddonSubtitle()
            _uiState.update {
                it.copy(
                    showSubtitleOverlay = true,
                    showSubtitleStylePanel = false,
                    showSubtitleTimingDialog = false,
                    showSubtitleDelayOverlay = false,
                    showControls = true,
                    selectedAddonSubtitle = null,
                    selectedSubtitleTrackIndex = -1
                )
            }
        }
        is SecondSubtitleEvent -> onSecondSubtitleEvent(event)
        is PlayerEvent.OnSelectAddonSubtitle -> {
            logSwitchTrace(
                stage = "event-select-subtitle-addon",
                message = "addonId=${event.subtitle.id} addonLang=${event.subtitle.lang} addonName=${event.subtitle.addonName}"
            )
            forgetRewindSubtitles()
            selectAddonSubtitleByUser(event.subtitle)
            _uiState.update {
                it.copy(
                    showSubtitleOverlay = true,
                    showSubtitleStylePanel = false,
                    showSubtitleTimingDialog = false,
                    showSubtitleDelayOverlay = false,
                    showControls = true
                )
            }
        }
        is PlayerEvent.OnSetPlaybackSpeed -> {
            if (partyBlocksControl()) return
            partyRateNudge = null
            if (isUsingMpvEngine()) {
                setPlaybackSpeedInternal(event.speed)
            } else {
                _exoPlayer?.let { player ->
                    player.setPlaybackSpeed(event.speed)
                    player.trackSelectionParameters = player.trackSelectionParameters
                        .buildUpon()
                        .build()
                }
            }
            _uiState.update {
                it.copy(
                    playbackSpeed = event.speed,
                    showSpeedDialog = false, showZoomDialog = false,
                    showSubtitleTimingDialog = false,
                    showSubtitleDelayOverlay = false
                )
            }
            contentId?.takeIf { it.isNotBlank() }?.let { id ->
                scope.launch { trackPreferenceDataStore.savePlaybackSpeed(id, event.speed) }
            }
            // The next YouTube video starts at the speed you last picked.
            if (com.nuvio.tv.youtube.YouTubeProgress.isYouTubeId(contentId)) {
                com.nuvio.tv.youtube.YouTubeSettings.setPlaybackSpeed(context, event.speed)
            }
            publishPartyPlayback(rate = event.speed)
        }
        PlayerEvent.OnToggleControls -> {
            if (_uiState.value.showSubtitleTimingDialog) {
                dismissSubtitleTimingDialog()
            }
            if (_uiState.value.showSubtitleDelayOverlay) {
                hideSubtitleDelayOverlay()
            }
            val shouldShowControls = !_uiState.value.showControls
            _uiState.update {
                it.copy(
                    showControls = shouldShowControls,
                    showSeekOverlay = false,
                    showMoreDialog = if (shouldShowControls) it.showMoreDialog else false
                )
            }
            if (shouldShowControls) {
                scheduleHideControls()
            }
        }
        // The video's page (actions, recommendations, comments, playlists).
        PlayerEvent.OnShowYouTubeRecommendations,
        PlayerEvent.OnShowYouTubeComments,
        PlayerEvent.OnShowYouTubeDescription,
        PlayerEvent.OnShowYouTubePlaylists -> {
            val recommendations = YouTubePageScrollUi.ENABLED &&
                event is PlayerEvent.OnShowYouTubeRecommendations
            val comments = event is PlayerEvent.OnShowYouTubeComments
            val playlists = event is PlayerEvent.OnShowYouTubePlaylists
            _uiState.update {
                it.copy(
                    showYouTubePanel = true,
                    youTubePanelStartWithRecommendations = recommendations,
                    youTubePanelStartWithComments = comments,
                    youTubePanelStartWithPlaylists = playlists,
                    youTubePanelStartWithDescription = event is PlayerEvent.OnShowYouTubeDescription,
                    youTubeScrollFraction = if (recommendations) 1f else 0f,
                    showAudioOverlay = false,
                    showSubtitleOverlay = false,
                    showSubtitleStylePanel = false,
                    showMoreDialog = false,
                    showSubtitleTimingDialog = false,
                    showSubtitleDelayOverlay = false,
                    showControls = true
                )
            }
        }
        is PlayerEvent.OnSetYouTubeScrollFraction -> {
            _uiState.update {
                it.copy(youTubeScrollFraction = if (YouTubePageScrollUi.ENABLED) event.fraction.coerceIn(0f, 1f) else 0f)
            }
        }
        PlayerEvent.OnShowAudioOverlay -> {
            _uiState.update {
                it.copy(
                    showAudioOverlay = true,
                    showSubtitleOverlay = false,
                    showSubtitleStylePanel = false,
                    showMoreDialog = false,
                    showSubtitleTimingDialog = false,
                    showSubtitleDelayOverlay = false,
                    showControls = true
                )
            }
        }
        PlayerEvent.OnToggleSubtitles -> toggleSubtitlesFromControls()
        PlayerEvent.OnOpenSubtitleSyncPanel -> openSubtitleSyncPanel()
        PlayerEvent.OnDismissSubtitleSyncPanel -> _uiState.update { it.copy(subtitleSyncPanel = null) }
        is PlayerEvent.OnApplySubtitleSyncAction -> applySubtitleSyncAction(event.action)
        PlayerEvent.OnShowSubtitleOverlay -> {
            _uiState.update {
                it.copy(
                    subtitleSyncPanel = null,
                    showSubtitleOverlay = true,
                    showAudioOverlay = false,
                    showSubtitleStylePanel = false,
                    showMoreDialog = false,
                    showSubtitleTimingDialog = false,
                    showSubtitleDelayOverlay = false,
                    showControls = true
                )
            }
        }
        PlayerEvent.OnOpenSubtitleStylePanel -> {
            _uiState.update {
                it.copy(
                    showSubtitleOverlay = false,
                    showSubtitleStylePanel = true,
                    showMoreDialog = false,
                    showSubtitleTimingDialog = false,
                    showSubtitleDelayOverlay = false,
                    showControls = true
                )
            }
        }
        PlayerEvent.OnDismissSubtitleStylePanel -> {
            _uiState.update { it.copy(showSubtitleStylePanel = false) }
            scheduleHideControls()
        }
        PlayerEvent.OnShowSubtitleTimingDialog -> {
            showSubtitleTimingDialog()
        }
        PlayerEvent.OnDismissSubtitleTimingDialog -> {
            dismissSubtitleTimingDialog()
        }
        PlayerEvent.OnCaptureSubtitleAutoSyncTime -> {
            captureSubtitleAutoSyncTime()
        }
        is PlayerEvent.OnApplySubtitleAutoSyncCue -> {
            invalidateAutomaticSubtitleSyncUserIntent() // AutoSync hook
            applySubtitleAutoSyncCue(event.cueStartTimeMs)
        }
        PlayerEvent.OnReloadSubtitleAutoSyncCues -> {
            reloadSubtitleAutoSyncCues()
        }
        PlayerEvent.OnShowSubtitleDelayOverlay -> {
            showSubtitleDelayOverlay()
        }
        PlayerEvent.OnHideSubtitleDelayOverlay -> {
            hideSubtitleDelayOverlay()
        }
        is PlayerEvent.OnAdjustSubtitleDelay -> {
            invalidateAutomaticSubtitleSyncUserIntent() // AutoSync hook
            adjustSubtitleDelay(event.deltaMs, event.showOverlay)
        }
        is PlayerEvent.OnResetSubtitleDelay -> {
            invalidateAutomaticSubtitleSyncUserIntent() // AutoSync hook
            resetSubtitleDelay(event.showOverlay)
        }
        PlayerEvent.OnShowSpeedDialog -> {
            val state = _uiState.value
            if (state.tunnelingEnabled) {
                _uiState.update {
                    it.copy(
                        showAspectRatioIndicator = true,
                        aspectRatioIndicatorText = context.getString(R.string.player_aspect_tunneling_unavailable)
                    )
                }
                hideAspectRatioIndicatorJob?.cancel()
                hideAspectRatioIndicatorJob = scope.launch {
                    delay(1500)
                    _uiState.update { it.copy(showAspectRatioIndicator = false) }
                }
                return
            }
            _uiState.update {
                it.copy(
                    showSpeedDialog = true,
                    showAudioOverlay = false,
                    showSubtitleOverlay = false,
                    showSubtitleStylePanel = false,
                    showMoreDialog = false,
                    showSubtitleTimingDialog = false,
                    showSubtitleDelayOverlay = false,
                    showControls = true
                )
            }
        }
        PlayerEvent.OnShowZoomDialog -> {
            val state = _uiState.value
            val messageRes = when {
                state.tunnelingEnabled -> R.string.player_zoom_unavailable_tunneling
                else -> null
            }
            if (messageRes != null) {
                _uiState.update {
                    it.copy(
                        showAspectRatioIndicator = true,
                        aspectRatioIndicatorText = context.getString(messageRes)
                    )
                }
                hideAspectRatioIndicatorJob?.cancel()
                hideAspectRatioIndicatorJob = scope.launch {
                    delay(1500)
                    _uiState.update { it.copy(showAspectRatioIndicator = false) }
                }
                return
            }
            _uiState.update {
                it.copy(
                    showZoomDialog = true,
                    showSpeedDialog = false,
                    showAudioOverlay = false,
                    showSubtitleOverlay = false,
                    showSubtitleStylePanel = false,
                    showMoreDialog = false,
                    showSubtitleTimingDialog = false,
                    showSubtitleDelayOverlay = false,
                    showControls = true
                )
            }
        }
        is PlayerEvent.OnAdjustVideoZoom -> {
            changeVideoZoom(VideoZoomPolicy.adjust(_uiState.value.videoZoom, event.axis, event.steps))
        }
        PlayerEvent.OnResetVideoZoom -> {
            changeVideoZoom(VideoZoom.IDENTITY)
        }
        PlayerEvent.OnShowMoreDialog -> {
            _uiState.update {
                it.copy(
                    showMoreDialog = true,
                    showAudioOverlay = false,
                    showSubtitleOverlay = false,
                    showSubtitleStylePanel = false,
                    showSubtitleTimingDialog = false,
                    showSubtitleDelayOverlay = false,
                    showSpeedDialog = false, showZoomDialog = false,
                    showControls = true
                )
            }
        }
        PlayerEvent.OnDismissMoreDialog -> {
            _uiState.update { it.copy(showMoreDialog = false) }
            scheduleHideControls()
        }
        PlayerEvent.OnShowEpisodesPanel -> {
            showEpisodesPanel()
        }
        PlayerEvent.OnDismissEpisodesPanel -> {
            dismissEpisodesPanel()
        }
        PlayerEvent.OnBackFromEpisodeStreams -> {
            _uiState.update {
                it.copy(
                    showEpisodeStreams = false,
                    isLoadingEpisodeStreams = false
                )
            }
        }
        is PlayerEvent.OnEpisodeSeasonSelected -> {
            selectEpisodesSeason(event.season)
        }
        is PlayerEvent.OnEpisodeSelected -> {
            loadStreamsForEpisode(
                video = event.video,
                forceRefresh = false,
                manualSelection = event.manualSelection
            )
        }
        PlayerEvent.OnReloadEpisodeStreams -> {
            reloadEpisodeStreams()
        }
        is PlayerEvent.OnEpisodeAddonFilterSelected -> {
            filterEpisodeStreamsByAddon(event.addonName)
        }
        is PlayerEvent.OnEpisodeStreamSelected -> {
            switchToEpisodeStream(event.stream)
        }
        PlayerEvent.OnShowSourcesPanel -> {
            showSourcesPanel()
        }
        PlayerEvent.OnDismissSourcesPanel -> {
            dismissSourcesPanel()
        }
        PlayerEvent.OnShowPartyPanel -> {
            showPartyPanel()
        }
        PlayerEvent.OnDismissPartyPanel -> {
            dismissPartyPanel()
        }
        PlayerEvent.OnReloadSourceStreams -> {
            loadSourceStreams(forceRefresh = true)
        }
        PlayerEvent.OnCurrentLinkMarkedNotWorking -> {
            // Every identity of the link the list or panel started, plus the address it plays from now.
            val playingUrlKey = currentStreamUrl.takeIf { it.isNotBlank() }?.let {
                com.nuvio.tv.data.local.BadStreamLinks.keyForUrl(currentAddonName, it)
            }
            val keys = (com.nuvio.tv.core.player.PlaybackLinkCheck.lastArmedKeys() + listOfNotNull(playingUrlKey)).distinct()
            if (keys.isNotEmpty()) {
                com.nuvio.tv.data.local.BadStreamLinks.markKeys(keys)
                _uiState.update { s ->
                    s.copy(
                        sourceAllStreams = s.sourceAllStreams.filterNot { com.nuvio.tv.data.local.BadStreamLinks.isBad(it) },
                        sourceFilteredStreams = s.sourceFilteredStreams.filterNot { com.nuvio.tv.data.local.BadStreamLinks.isBad(it) }
                    )
                }
            }
        }
        PlayerEvent.OnDeadLinkPlayNextBest -> playNextBestMatchAfterDeadLink()
        PlayerEvent.OnDeadLinkKeepWatching -> dismissDeadLinkCard()
        is PlayerEvent.OnSourceAddonFilterSelected -> {
            filterSourceStreamsByAddon(event.addonName)
        }
        is PlayerEvent.OnSourceStreamSelected -> {
            beginStreamFallbackSession(event.stream, _uiState.value.sourceFilteredStreams.ifEmpty { _uiState.value.sourceAllStreams })
            switchToSourceStream(event.stream)
        }
        PlayerEvent.OnDismissTransientOverlay -> {
            _uiState.update {
                it.copy(
                    showYouTubePanel = false,
                    showAudioOverlay = false,
                    showSubtitleOverlay = false,
                    subtitleSyncPanel = null,
                    showSubtitleStylePanel = false,
                    showSubtitleTimingDialog = false,
                    showSpeedDialog = false, showZoomDialog = false,
                    showDiscTitlesDialog = false,
                    showSleepTimerDialog = false,
                    showSubtitleDelayOverlay = false,
                    showMoreDialog = false
                )
            }
            scheduleHideControls()
        }
        PlayerEvent.OnShowDiscTitles -> {
            _uiState.update {
                it.copy(
                    showDiscTitlesDialog = true,
                    showMoreDialog = false,
                    showControls = true
                )
            }
            loadDiscTitleLanguages()
        }
        is PlayerEvent.OnSelectDiscTitle -> selectDiscTitle(event.name)
        PlayerEvent.OnRetry -> {
            cancelStreamFallback()
            hasRenderedFirstFrame = false
            endDetectionArmed = false
            mpvEofSeenClear = false
            exoEndOverrunHandled = false
            hasRetriedCurrentStreamAfter416 = false
            playbackIssueReportRequestVersion.incrementAndGet()
            resetErrorRetryState()
            lastPlaybackIssueError = null
            clearPendingEngineSwitchTrackPreference()
            resetPostPlayOverlayState(clearEpisode = false)
            _uiState.update { state ->
                state.copy(
                    error = null,
                    playbackIssueReportStatus = PlaybackIssueReportStatus.Idle,
                    playbackIssueReportId = null,
                    playbackIssueReportError = null,
                    loadingIssueReportVisible = false,
                    loadingIssueElapsedMs = 0L,
                    showLoadingOverlay = state.loadingOverlayEnabled,
                    showSubtitleTimingDialog = false,
                    showSubtitleDelayOverlay = false
                )
            }
            if (isTorrentStream && currentInfoHash != null) {
                releasePlayer()
                stopTorrentStream()
                launchTorrentSourceStream(
                    stream = com.nuvio.tv.domain.model.Stream(
                        name = _uiState.value.currentStreamName,
                        title = null,
                        description = null,
                        url = null,
                        ytId = null,
                        infoHash = currentInfoHash,
                        fileIdx = currentFileIdx,
                        externalUrl = null,
                        behaviorHints = null,
                        addonName = currentAddonName ?: "",
                        addonLogo = currentAddonLogo
                    ),
                    infoHash = currentInfoHash!!,
                    loadSavedProgress = true
                )
            } else {
                releasePlayer()
                reinitializeCurrentStream()
            }
        }
        PlayerEvent.OnReportPlaybackIssue -> {
            submitPlaybackIssueReport()
        }
        PlayerEvent.OnParentalGuideHide -> {
            _uiState.update { it.copy(showParentalGuide = false) }
        }
        PlayerEvent.OnToggleTorrentStats -> {
            _uiState.update { it.copy(showTorrentStats = !it.showTorrentStats) }
        }
        is PlayerEvent.OnShowDisplayModeInfo -> {
            _uiState.update {
                it.copy(
                    displayModeInfo = event.info,
                    showDisplayModeInfo = true
                )
            }
        }
        PlayerEvent.OnHideDisplayModeInfo -> {
            _uiState.update { it.copy(showDisplayModeInfo = false) }
        }
        PlayerEvent.OnDismissPauseOverlay -> {
            cancelPauseOverlay()
        }
        PlayerEvent.OnSkipIntro -> {
            skipActiveInterval()
        }
        PlayerEvent.OnDismissSkipIntro -> {
            _uiState.update { it.copy(skipIntervalDismissed = true) }
        }
        PlayerEvent.OnPlayNextEpisode -> {
            playNextEpisode(userInitiated = true)
        }
        PlayerEvent.OnDismissNextEpisodeCard -> {
            nextEpisodeAutoPlayJob?.cancel()
            nextEpisodeAutoPlayJob = null
            _uiState.update {
                it.copy(
                    postPlayMode = null,
                    postPlayDismissedForCurrentEpisode = true,
                )
            }
        }
        PlayerEvent.OnStillWatchingContinue -> onStillWatchingContinue()
        PlayerEvent.OnDismissStillWatchingPrompt -> onDismissStillWatchingPrompt()
        is PlayerEvent.OnSetSubtitleSize -> {
            val ass = _uiState.value.isAssSubtitleStyleActive
            scope.launch { playerSettingsDataStore.setSubtitleSize(event.size, ass = ass) }
        }
        is PlayerEvent.OnSetSubtitleHdrBrightness -> {
            scope.launch { playerSettingsDataStore.setSubtitleHdrBrightness(event.brightness) }
        }
        is PlayerEvent.OnSetSubtitleTextColor -> {
            val editingHdr = _uiState.value.isEditingHdrSubtitleStyle
            val ass = _uiState.value.isAssSubtitleStyleActive
            scope.launch {
                if (editingHdr) {
                    playerSettingsDataStore.setSubtitleHdrTextColor(event.color)
                } else {
                    playerSettingsDataStore.setSubtitleTextColor(event.color, ass = ass)
                }
            }
        }
        is PlayerEvent.OnSetSubtitleBold -> {
            val ass = _uiState.value.isAssSubtitleStyleActive
            scope.launch { playerSettingsDataStore.setSubtitleBold(event.bold, ass = ass) }
        }
        is PlayerEvent.OnSetSubtitleOutlineEnabled -> {
            val ass = _uiState.value.isAssSubtitleStyleActive
            scope.launch { playerSettingsDataStore.setSubtitleOutlineEnabled(event.enabled, ass = ass) }
        }
        is PlayerEvent.OnSetSubtitleOutlineColor -> {
            val ass = _uiState.value.isAssSubtitleStyleActive
            scope.launch { playerSettingsDataStore.setSubtitleOutlineColor(event.color, ass = ass) }
        }
        is PlayerEvent.OnSetSubtitleVerticalOffset -> {
            val ass = _uiState.value.isAssSubtitleStyleActive
            scope.launch { playerSettingsDataStore.setSubtitleVerticalOffset(event.offset, ass = ass) }
        }
        is PlayerEvent.OnSetSubtitleFont -> {
            val ass = _uiState.value.isAssSubtitleStyleActive
            scope.launch { playerSettingsDataStore.setSubtitleFontId(event.fontId, ass = ass) }
        }
        is PlayerEvent.OnSetSubtitleBackgroundColor -> {
            val ass = _uiState.value.isAssSubtitleStyleActive
            scope.launch { playerSettingsDataStore.setSubtitleBackgroundColor(event.color, ass = ass) }
        }
        is PlayerEvent.OnSetSubtitleBackgroundRadius -> {
            val ass = _uiState.value.isAssSubtitleStyleActive
            scope.launch { playerSettingsDataStore.setSubtitleBackgroundRadius(event.radius, ass = ass) }
        }
        is PlayerEvent.OnSetSubtitleShadowEnabled -> {
            val ass = _uiState.value.isAssSubtitleStyleActive
            scope.launch { playerSettingsDataStore.setSubtitleShadowEnabled(event.enabled, ass = ass) }
        }
        is PlayerEvent.OnSetSubtitleShadowOpacity -> {
            val ass = _uiState.value.isAssSubtitleStyleActive
            scope.launch { playerSettingsDataStore.setSubtitleShadowOpacity(event.opacity, ass = ass) }
        }
        is PlayerEvent.OnSetSubtitleShadowSize -> {
            val ass = _uiState.value.isAssSubtitleStyleActive
            scope.launch { playerSettingsDataStore.setSubtitleShadowSize(event.size, ass = ass) }
        }
        is PlayerEvent.OnSetSubtitleCustomizeAss -> {
            scope.launch { playerSettingsDataStore.setSubtitleCustomizeAss(event.enabled) }
        }
        PlayerEvent.OnResetSubtitleDefaults -> {
            val editingHdr = _uiState.value.isEditingHdrSubtitleStyle
            val ass = _uiState.value.isAssSubtitleStyleActive
            scope.launch {
                if (ass) {
                    playerSettingsDataStore.resetAssSubtitleAppearance()
                } else {
                    playerSettingsDataStore.resetSubtitleAppearance(resetHdrText = editingHdr)
                }
            }
        }
        PlayerEvent.OnToggleAspectRatio -> {
            val state = _uiState.value
            if (state.tunnelingEnabled) {
                val fill = !state.tunneledSurfaceFill
                val label = PlayerDisplayModeUtils.resizeModeLabel(
                    PlayerDisplayModeUtils.exoSurfaceResizeMode(
                        tunnelingEnabled = true,
                        tunneledSurfaceFill = fill
                    ),
                    context
                )
                Log.d(
                    PlayerRuntimeController.TAG,
                    "Tunneled surface resize toggled: fill=$fill ($label)"
                )
                _uiState.update {
                    it.copy(
                        tunneledSurfaceFill = fill,
                        showAspectRatioIndicator = true,
                        aspectRatioIndicatorText = label
                    )
                }
                scope.launch {
                    deviceLocalPlayerPreferences.setTunneledSurfaceFill(fill)
                }
                hideAspectRatioIndicatorJob?.cancel()
                hideAspectRatioIndicatorJob = scope.launch {
                    delay(1500)
                    _uiState.update { it.copy(showAspectRatioIndicator = false) }
                }
                return
            }
            val newMode = nextAspectMode(state.aspectMode)
            val label = aspectModeLabel(newMode, context::getString)
            Log.d(PlayerRuntimeController.TAG, "Aspect mode toggled by user: ${state.aspectMode} -> $newMode ($label)")
            _uiState.update {
                it.copy(
                    aspectMode = newMode,
                    showAspectRatioIndicator = true,
                    aspectRatioIndicatorText = label
                )
            }
            scope.launch {
                Log.d(PlayerRuntimeController.TAG, "Persisting aspect mode: $newMode")
                deviceLocalPlayerPreferences.setAspectMode(newMode)
            }
            hideAspectRatioIndicatorJob?.cancel()
            hideAspectRatioIndicatorJob = scope.launch {
                delay(1500)
                _uiState.update { it.copy(showAspectRatioIndicator = false) }
            }
        }
        PlayerEvent.OnSwitchInternalPlayerEngine -> {
            logSwitchTrace(
                stage = "event-switch-engine",
                message = "requestedByUser=true"
            )
            switchInternalPlayerEngineManually()
        }
        PlayerEvent.OnToggleNotflixSharpen -> {
            toggleNotflixSharpen()
        }
        PlayerEvent.OnToggleNightMode -> {
            toggleNightMode()
        }
        PlayerEvent.OnShowSleepTimerDialog -> {
            showSleepTimerDialog()
        }
        PlayerEvent.OnDismissSleepTimerDialog -> {
            dismissSleepTimerDialog()
        }
        is PlayerEvent.OnSetSleepTimer -> {
            setSleepTimer(event.minutes, event.endOfEpisode)
        }
        PlayerEvent.OnSwitchToMpvPlayer -> {
            logSwitchTrace(
                stage = "event-switch-to-mpv",
                message = "requestedByUser=true"
            )
            switchToInternalPlayerEngine(InternalPlayerEngine.MVP_PLAYER, reason = "user-error-dialog-switch-to-mpv")
        }
        PlayerEvent.OnPlayWithoutAudio -> {
            _uiState.update {
                it.copy(
                    canPlayWithoutAudio = false,
                    error = null,
                    isBuffering = true,
                    showLoadingOverlay = true,
                    showPauseOverlay = false
                )
            }
            pendingAudioPcmFallbackRebuild = true
            audioDisabledForcedStreamUrls.add(currentStreamUrl)
            retryCurrentStreamWithAudioDisabled(
                _exoPlayer?.currentPosition ?: _playbackTimeline.value.currentPosition
            )
        }
        PlayerEvent.OnShowStreamInfo -> {
            val info = buildStreamInfoData()
            _uiState.update {
                it.copy(
                    showStreamInfoOverlay = true,
                    streamInfoData = info,
                    showControls = true
                )
            }
        }
        PlayerEvent.OnDismissStreamInfo -> {
            _uiState.update { it.copy(showStreamInfoOverlay = false) }
        }
        PlayerEvent.OnTogglePlayerStatsHud -> {
            val currentState = _uiState.value
            if (currentState.playerStatsHudButtonAvailable) {
                val newActive = !currentState.playerStatsHudEnabled
                scope.launch {
                    deviceLocalPlayerPreferences.setPlayerStatsHudActive(newActive)
                }
            }
        }
    }
}

private fun String.safePlaybackEventsHost(): String {
    return runCatching {
        Uri.parse(this).host ?: substringBefore("://").takeIf { it.isNotBlank() } ?: "unknown"
    }.getOrDefault("unknown")
}
