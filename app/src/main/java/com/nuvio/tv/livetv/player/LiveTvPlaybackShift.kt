package com.nuvio.tv.livetv.player

import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.nuvio.tv.livetv.player.LiveTvPlaybackController.OwnTimeline
import com.nuvio.tv.livetv.player.LiveTvPlaybackController.Companion.HISTORY_RESUME_LEAD_MS
import com.nuvio.tv.livetv.player.LiveTvPlaybackController.Companion.LOCAL_LIVE_OFFSET_MS
import com.nuvio.tv.livetv.player.LiveTvPlaybackController.Companion.OWN_LIVE_WINDOW_MS
import com.nuvio.tv.livetv.player.LiveTvPlaybackController.Companion.OWN_MIN_MS
import com.nuvio.tv.livetv.player.LiveTvPlaybackController.Companion.OWN_SHORT_MIN_MS

/**
 * The playing channel's audio sync (see [ChannelAudioSync]), read as the sound is played so a
 * change applies at once. Channels with none set cost nothing.
 */
internal fun LiveTvPlaybackController.withAudioSync(
    source: androidx.media3.exoplayer.source.MediaSource,
    paneKey: String? = null,
): androidx.media3.exoplayer.source.MediaSource =
    // AudioDelayMediaSource moves the sound earlier by what it's given (it makes up for a
    // Bluetooth headset's lag in movies); our value is "sound later", so it goes in negative.
    com.nuvio.tv.ui.screens.player.AudioDelayMediaSource(source) { -ChannelAudioSync.ms(paneKey ?: currentChannel?.key) * 1000L }
internal fun LiveTvPlaybackController.stopReplayCache() {
    replayJob?.cancel()
    replayJob = null
    replayLocal = false
    if (replayCache.session != null) replayCache.stop()
}
/** The buffer goes on the drive set for recordings (a USB drive has far more room). */
suspend fun LiveTvPlaybackController.setBufferStorage(id: String) {
    if (id == bufferStorageId) return
    // Finding the drive reads storage, so off the main thread.
    val dir = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        com.nuvio.tv.livetv.record.RecordingStorage.resolve(context, id).timeshiftDir
    }
    if (id == bufferStorageId) return
    val first = bufferStorageId == null
    bufferStorageId = id
    val old = timeshift.baseDir
    timeshift.baseDir = dir
    // The drive's own leftovers on first use this session (nothing is recording yet), and
    // the old place's when the setting changes.
    timeshift.cleanLeftovers(listOf(timeshift.baseDir), olderThanMs = if (first) 60_000L else 15 * 60_000L)
    if (old != timeshift.baseDir) timeshift.cleanLeftovers(listOf(old), olderThanMs = 15 * 60_000L)
}
internal fun LiveTvPlaybackController.retireDirectResponse() {
    val tracked = directResponse ?: return
    directResponse = null
    val prior = directRelease
    val latest = tracked.retire()
    directRelease = when {
        prior?.isActive != true -> latest
        latest == null -> prior
        else -> scope.launch { prior.join(); latest.join() }
    }
}
/** The buffer couldn't keep up (or the stream won't record): play this channel directly. */
internal fun LiveTvPlaybackController.bufferFailed() {
    val ch = currentChannel ?: return
    bufferFailedKey = ch.key
    com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Rewind buffer failed on ${ch.name}; playing it directly")
    goLiveFresh()
}
/** Drops the buffer and plays the channel again from now (a new buffer, if it's on). */
internal fun LiveTvPlaybackController.goLiveFresh() {
    val ch = currentChannel ?: return
    val url = currentUrl
    stopShift()
    currentUrl = null
    play(ch, overrideUrl = url.takeIf { it != ch.url })
}
/** Going full screen with Rewind Anytime on: switch the channel over to the buffer. */
internal fun LiveTvPlaybackController.watchFullscreen() {
    scope.launch {
        com.nuvio.tv.livetv.ui.LiveTvFullscreen.active.collect { full ->
            val ch = currentChannel ?: return@collect
            if (!full || !rewindAlways || fastLive != null || _shiftStartedAt.value != null || _recordingPlayback.value != null) return@collect
            // The in-flight tune will see the fullscreen intent when it opens the source.
            // Retiring the previous stream can leave its channel and URL here until then.
            if (_state.value.catchupTitle != null || _player == null || currentUrl == null ||
                pendingProviderTune?.isActive == true) return@collect
            goLiveFresh()
        }
    }
}
/** Plays the buffer again from [positionMs] (after it ran dry or a read error). */
internal fun LiveTvPlaybackController.reloadShiftAt(positionMs: Long, why: String) {
    val p = _player ?: return
    val session = timeshift.session ?: return
    val absolutePosition = timeshift.trimmedMs + positionMs
    shiftReloads++
    com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Pause buffer: $why; picking up again")
    shiftJob?.cancel()
    shiftJob = scope.launch {
        delay(1_500)
        if (timeshift.session != session) return@launch
        // Never below what's actually still in the buffer (older parts may have been
        // trimmed since): a position earlier than that would just fail the same way again.
        val startAt = if (session.liveTs != null) (absolutePosition - timeshift.trimmedMs).coerceAtLeast(0L)
            else positionMs.coerceAtLeast(timeshift.trimmedMs)
        shiftStartPending = startAt == 0L
        p.setMediaSource(localRecordingSource(session.playUri), startAt)
        p.prepare()
        p.playWhenReady = true
        shiftPrepared = true
    }
}
/** The earliest point the buffer still has (wall clock), while playing from it. */
fun LiveTvPlaybackController.shiftEarliestWallMs(): Long? = _shiftStartedAt.value?.let { it + timeshift.trimmedMs }
internal fun LiveTvPlaybackController.hasFastHistory(): Boolean =
    timeshift.historyAvailable && timeshift.savedMs - timeshift.trimmedMs >= LOCAL_LIVE_OFFSET_MS
/** Switch only in response to seeking or resuming a pause the forward reader can no longer serve. */
internal fun LiveTvPlaybackController.playFastHistory(session: LiveTvTimeshift.Session, positionMs: Long, play: Boolean) {
    val p = _player ?: return
    if (fastLive !== session || timeshift.session !== session) return
    val trimmed = timeshift.trimmedMs
    val position = positionMs.coerceIn(trimmed, timeshift.savedMs.coerceAtLeast(trimmed)) - trimmed
    timeshift.setLivePaused(true)
    fastLive = null
    fastPausePosition = null
    shiftStartPending = position == 0L
    shiftPrepared = true
    p.setMediaSource(localRecordingSource(session.playUri), position)
    p.prepare()
    p.playWhenReady = play
}
internal fun LiveTvPlaybackController.pauseFastLive(p: ExoPlayer) {
    shiftJob?.cancel()
    fastWasPaused = true
    if (fastPausePosition == null) fastPausePosition = p.currentPosition.coerceAtLeast(0L)
    p.pause()
    _state.value = _state.value.copy(userPaused = true, isBuffering = false)
    timeshift.setLivePaused(true)
}
internal fun LiveTvPlaybackController.resumeFastLive(session: LiveTvTimeshift.Session, p: ExoPlayer) {
    val position = fastPausePosition ?: p.currentPosition.coerceAtLeast(0L)
    if (timeshift.liveReaderViable && p.playerError == null && p.playbackState != Player.STATE_ENDED) {
        timeshift.setLivePaused(false)
        fastPausePosition = null
        p.play()
        return
    }
    shiftJob?.cancel()
    shiftJob = scope.launch {
        _state.value = _state.value.copy(isBuffering = true)
        var waited = 0
        fun canResume() = hasFastHistory() && timeshift.savedMs >= position + HISTORY_RESUME_LEAD_MS
        while (timeshift.historyAvailable && timeshift.isRecording && !canResume() && waited < 15_000) {
            delay(200); waited += 200
        }
        if (_player !== p || timeshift.session !== session || fastLive !== session) return@launch
        if (canResume()) playFastHistory(session, position, true)
        else bufferFailed()
    }
}
fun LiveTvPlaybackController.ownTimelineNow(): OwnTimeline? {
    if (!_ownTimeline.value) return null
    val p = _player ?: return null
    val d = p.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: return null
    return OwnTimeline(p.currentPosition.coerceIn(0L, d), d, p.isCurrentMediaItemDynamic)
}
/**
 * True when what just ended is a sports addon replay or an official highlight that played
 * through: a fixed length, and never live. A live game that drops (even one whose provider
 * closes its list) keeps retrying as before.
 */
/** A sports addon replay or official highlight (a fixed-length video, never live) is playing. */
internal fun LiveTvPlaybackController.playingClip(): Boolean {
    val p = _player ?: return false
    val ch = currentChannel ?: return false
    if (ch.sourceId != com.nuvio.tv.livetv.sports.SportsVideos.SOURCE_ID &&
        ch.sourceId != com.nuvio.tv.livetv.sports.SportsAddonSource.SOURCE_ID) return false
    if (ch.sourceId == com.nuvio.tv.livetv.sports.SportsVideos.SOURCE_ID) return true
    return !sawLive && !p.isCurrentMediaItemDynamic
}
/**
 * The Sports page's video window has nowhere to go (Follow Teams & Leagues and the like): a
 * replay or highlight waits paused until it's back, rather than playing on unseen (some boxes
 * lost their picture altogether doing that). A live channel keeps playing; only its picture stops.
 */
fun LiveTvPlaybackController.setPictureHidden(hidden: Boolean) {
    val p = _player ?: return
    if (hidden) {
        if (playingClip() && p.playWhenReady) {
            pausedWhileHidden = currentChannel?.key
            p.playWhenReady = false
        }
    } else {
        val key = pausedWhileHidden ?: return
        pausedWhileHidden = null
        if (currentChannel?.key == key) p.playWhenReady = true
    }
}
internal fun LiveTvPlaybackController.clipFinished(): Boolean {
    val p = _player ?: return false
    val ch = currentChannel ?: return false
    // Official highlights and condensed games (ESPN, NHL, MLB, YouTube) are never live.
    if (ch.sourceId == com.nuvio.tv.livetv.sports.SportsVideos.SOURCE_ID) return true
    if (ch.sourceId != com.nuvio.tv.livetv.sports.SportsAddonSource.SOURCE_ID) return false
    if (sawLive || p.isCurrentMediaItemDynamic) return false
    val d = p.duration
    return d != C.TIME_UNSET && d > 0
}
/** An official highlight failed in its last few seconds: it has finished, not dropped. */
internal fun LiveTvPlaybackController.clipFailedAtEnd(): Boolean {
    val p = _player ?: return false
    if (currentChannel?.sourceId != com.nuvio.tv.livetv.sports.SportsVideos.SOURCE_ID) return false
    val d = p.duration
    return d != C.TIME_UNSET && d > 0 && p.currentPosition >= d - 3_000L
}
internal fun LiveTvPlaybackController.finishClip() {
    com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Video ${currentChannel?.name} finished")
    _videoFinished.tryEmit(Unit)
    stop()
}
internal fun LiveTvPlaybackController.updateOwnTimeline() {
    val p = _player
    val ch = currentChannel
    // The stand-in timeline the player shows before the stream answers always says "live";
    // only the real one counts (it made every replay and highlight look live, so they
    // reconnected at the end instead of finishing).
    if (p != null && p.isCurrentMediaItemDynamic && !currentWindowIsPlaceholder(p)) sawLive = true
    _ownTimeline.value = p != null &&
        (ch?.sourceId == com.nuvio.tv.livetv.sports.SportsAddonSource.SOURCE_ID ||
            ch?.sourceId == com.nuvio.tv.livetv.sports.SportsVideos.SOURCE_ID) &&
        _state.value.catchupTitle == null && _shiftStartedAt.value == null && _recordingPlayback.value == null &&
        p.isCurrentMediaItemSeekable && p.duration != C.TIME_UNSET &&
        // Live: only with a real rewind window (a short one would run out while paused, so
        // those keep the pause buffer). A replay: a minute or more. Modern Interface: a highlight of any
        // real length, so a Short (under a minute) gets its own timeline too, with a working scrubber and pause.
        p.duration >= (if (p.isCurrentMediaItemDynamic) OWN_LIVE_WINDOW_MS
            else if (com.nuvio.tv.livetv.ui.ModernLook.on) OWN_SHORT_MIN_MS else OWN_MIN_MS)
}
internal fun LiveTvPlaybackController.currentWindowIsPlaceholder(p: ExoPlayer): Boolean {
    val t = p.currentTimeline
    if (t.isEmpty) return true
    val i = p.currentMediaItemIndex.coerceIn(0, t.windowCount - 1)
    return t.getWindow(i, androidx.media3.common.Timeline.Window()).isPlaceholder
}

// ---------------------------------------------------------------- watching while recording
