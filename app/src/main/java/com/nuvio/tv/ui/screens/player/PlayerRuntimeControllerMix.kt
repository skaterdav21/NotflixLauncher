package com.nuvio.tv.ui.screens.player

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val MIX_NEXT_COUNTDOWN_SECONDS = 8
private const val MIX_REWIND_TOLERANCE_MS = 1_500L
private const val MIX_COUNT_STEP_MS = 250L

internal enum class MixCardStep { KEEP, STOP_COUNTING, HIDE }

/** Leaving the window hides the card until playback is back in it; rewinding inside the window only stops the count. */
internal fun mixCardStep(inWindow: Boolean, counting: Boolean, previousPositionMs: Long, positionMs: Long): MixCardStep = when {
    !inWindow -> MixCardStep.HIDE
    counting && positionMs < previousPositionMs - MIX_REWIND_TOLERANCE_MS -> MixCardStep.STOP_COUNTING
    else -> MixCardStep.KEEP
}

/** Only playing time counts, so a pause or a rebuffer holds the number. */
internal suspend fun countMixDown(seconds: Int, running: () -> Boolean, onSecond: (Int) -> Unit) {
    for (left in seconds downTo 1) {
        onSecond(left)
        var played = 0L
        while (played < 1_000L) {
            delay(MIX_COUNT_STEP_MS)
            if (running()) played += MIX_COUNT_STEP_MS
        }
    }
}

/** Whether a Discover Mix is playing this episode, so the mix picks what plays next. */
internal fun PlayerRuntimeController.isInMix(): Boolean = episodeShufflePlayback.inMix(profileId, contentId, currentVideoId)

internal fun PlayerRuntimeController.recomputeMixNextEpisode(resetVisibility: Boolean) {
    nextEpisodeVideo = null
    val mixNext = mixNextEpisodeInfo()
    if (mixNext == null) clearNextEpisodeAndCancelPostPlay() else applyRecomputedNextEpisode(mixNext, resetVisibility)
}

/** The mix's next pick as the player's next episode. It may belong to another show. */
private fun PlayerRuntimeController.mixNextEpisodeInfo(): NextEpisodeInfo? {
    val next = episodeShufflePlayback.mixUpNext(profileId, contentId, currentVideoId) ?: return null
    return NextEpisodeInfo(
        videoId = next.videoId,
        season = next.season ?: 0,
        episode = next.episode ?: 0,
        title = next.title,
        thumbnail = next.thumbnail,
        overview = null,
        released = null,
        isOtherType = next.season == null, // a movie: its name alone
        hasAired = true,
        unairedMessage = null,
        mixName = next.mixName,
        showName = next.showName
    )
}

/** Inside a mix the card hands the next pick back to the mix page, which plays it. */
internal fun PlayerRuntimeController.evaluateMixNextCard(positionMs: Long, durationMs: Long) {
    if (_uiState.value.nextEpisode == null) {
        val mixNext = mixNextEpisodeInfo() ?: return
        applyRecomputedNextEpisode(mixNext, resetVisibility = false)
    }
    val state = _uiState.value
    val next = state.nextEpisode ?: return
    val shouldShow = PlayerNextEpisodeRules.shouldShowNextEpisodeCard(
        positionMs = positionMs,
        durationMs = durationMs,
        skipIntervals = skipIntervals,
        thresholdMode = nextEpisodeThresholdModeSetting,
        thresholdPercent = nextEpisodeThresholdPercentSetting,
        thresholdMinutesBeforeEnd = nextEpisodeThresholdMinutesBeforeEndSetting
    )
    val mode = state.postPlayMode
    if (mode is PostPlayMode.AutoPlay) {
        val step = mixCardStep(
            inWindow = shouldShow,
            counting = mode.countdownSec != null,
            previousPositionMs = mixCardPositionMs,
            positionMs = positionMs
        )
        mixCardPositionMs = positionMs
        if (step != MixCardStep.KEEP) {
            nextEpisodeAutoPlayJob?.cancel()
            nextEpisodeAutoPlayJob = null
            val stays = if (step == MixCardStep.STOP_COUNTING) mode.copy(countdownSec = null) else null
            _uiState.update { it.copy(postPlayMode = stays) }
        }
        return
    }
    if (mode != null || state.postPlayDismissedForCurrentEpisode || state.playbackEnded || !shouldShow) return
    mixCardPositionMs = positionMs
    val startsByItself = episodeShufflePlayback.mixUpNext(profileId, contentId, currentVideoId)?.startsByItself == true
    if (!startsByItself) {
        _uiState.update { it.copy(postPlayMode = PostPlayMode.AutoPlay(nextEpisode = next)) }
        return
    }
    nextEpisodeAutoPlayJob?.cancel()
    nextEpisodeAutoPlayJob = scope.launch {
        countMixDown(
            seconds = MIX_NEXT_COUNTDOWN_SECONDS,
            running = { _uiState.value.run { isPlaying || playbackEnded } },
            onSecond = { left ->
                _uiState.update { it.copy(postPlayMode = PostPlayMode.AutoPlay(nextEpisode = next, countdownSec = left)) }
            }
        )
        playMixNext()
    }
}

internal fun PlayerRuntimeController.playMixNext(pressed: Boolean = false) {
    if (pressed) episodeShufflePlayback.pressedMixNext(profileId, contentId, currentVideoId)
    nextEpisodeAutoPlayJob?.cancel()
    nextEpisodeAutoPlayJob = null
    _uiState.update {
        it.copy(postPlayMode = null, postPlayDismissedForCurrentEpisode = true, pendingExitReason = PlayerExitReason.DiscoverMixNext)
    }
}
