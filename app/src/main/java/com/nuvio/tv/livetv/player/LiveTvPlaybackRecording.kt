package com.nuvio.tv.livetv.player

import com.nuvio.tv.R
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.nuvio.tv.livetv.model.LiveChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.nuvio.tv.livetv.player.LiveTvPlaybackController.Companion.MAX_RECORDING_RELOADS
import com.nuvio.tv.livetv.player.LiveTvPlaybackController.Companion.RECORDING_STALL_MS

/**
 * Plays a recording from Recordings like a replay that's all on this box: the catch-up seek
 * bar (Up to seek, 30 s skips), starting [startAtMs] in. Nothing is asked of the provider.
 */
fun LiveTvPlaybackController.playSavedRecording(channel: LiveChannel, playlist: java.io.File, title: String, recordingId: String, startAtMs: Long) {
    play(channel, overrideUrl = android.net.Uri.fromFile(playlist).toString(), catchupTitle = title, sourceLater = true)
    val p = _player ?: return
    recordingReloads = 0
    recordingWatchFrom = -1L
    savedRecordingId = recordingId
    savedRecordingPlaylist = playlist
    replayLocal = true
    archiveStartPending = false
    leadSeekMs = 0L
    fallbackUrls.clear()
    p.setMediaSource(localRecordingSource(android.net.Uri.fromFile(playlist), 0L))
    p.prepare()
    p.playWhenReady = true
    com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Recording \"$title\": playing in the Live TV player" + if (startAtMs > 0) " from ${startAtMs / 1000} s" else "")
    shiftJob?.cancel()
    shiftJob = scope.launch {
        // Once its list is read, go to the spot asked for: one still being recorded opens at
        // its newest piece, like a live channel, even when asked for the start.
        var waited = 0
        while (waited < 8_000 && p.playbackState != Player.STATE_READY) { delay(100); waited += 100 }
        if (savedRecordingId == recordingId && kotlin.math.abs(p.currentPosition - startAtMs) > 3_000) p.seekTo(startAtMs)
    }
}
/** A commercial seek must follow the initial or recovered resume seek for this recording. */
suspend fun LiveTvPlaybackController.awaitRecordingPosition(id: String): Boolean {
    if (savedRecordingId != id) return false
    shiftJob?.join()
    return savedRecordingId == id
}
/**
 * Opens the recording playing here again at [atMs] (after an error or a freeze, a VPN change
 * or Reload): through the same source as [playSavedRecording], never as a plain file.
 */
internal fun LiveTvPlaybackController.reloadSavedRecording(atMs: Long) {
    val p = _player ?: return
    val playlist = savedRecordingPlaylist ?: return
    val id = savedRecordingId ?: return
    reconnectJob?.cancel()
    _state.value = _state.value.copy(error = null, isBuffering = true)
    recordingWatchFrom = -1L
    recordingSmoothSince = 0L
    p.stop()
    p.setMediaSource(localRecordingSource(android.net.Uri.fromFile(playlist), 0L))
    p.prepare()
    p.playWhenReady = true
    shiftJob?.cancel()
    shiftJob = scope.launch {
        var waited = 0
        while (waited < 8_000 && p.playbackState != Player.STATE_READY) { delay(100); waited += 100 }
        if (savedRecordingId == id && atMs > 0 && kotlin.math.abs(p.currentPosition - atMs) > 3_000) p.seekTo(atMs)
    }
}
/** A recording that errored or froze: open it again from the same spot, a few times, before giving up. */
internal fun LiveTvPlaybackController.recoverSavedRecording(why: String) {
    val p = _player ?: return
    val at = p.currentPosition.coerceAtLeast(0L)
    if (recordingReloads >= MAX_RECORDING_RELOADS) {
        com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Recording: $why; still not playing after $recordingReloads reloads")
        recordingWatchFrom = -1L
        p.stop()
        _state.value = _state.value.copy(error = text(R.string.iptv_player_err_recording_stopped), isBuffering = false)
        return
    }
    recordingReloads++
    com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Recording: $why; opening it again from ${at / 1000} s (try $recordingReloads)")
    _state.value = _state.value.copy(error = null, isBuffering = true)
    reconnectJob?.cancel()
    reconnectJob = scope.launch {
        delay(recordingReloads * 1_000L)
        if (savedRecordingId != null) reloadSavedRecording(at)
    }
}
/** The recording playing here: a freeze (no progress while it should play) reloads it. */
internal fun LiveTvPlaybackController.checkRecordingStall(p: ExoPlayer, now: Long) {
    if (!p.playWhenReady || pausedForBackground || _state.value.error != null ||
        p.playbackState == Player.STATE_IDLE || p.playbackState == Player.STATE_ENDED ||
        reconnectJob?.isActive == true
    ) { recordingWatchFrom = -1L; recordingSmoothSince = 0L; return }
    val pos = p.currentPosition
    if (recordingWatchFrom < 0 || pos != recordingWatchFrom) {
        recordingWatchFrom = pos
        recordingStillSince = now
        if (p.isPlaying) {
            if (recordingSmoothSince == 0L) recordingSmoothSince = now
            // A minute of smooth playing: any later trouble gets the full number of tries again.
            if (now - recordingSmoothSince > 60_000L) recordingReloads = 0
        }
        return
    }
    recordingSmoothSince = 0L
    if (now - recordingStillSince < RECORDING_STALL_MS) return
    recordingWatchFrom = -1L
    recoverSavedRecording("froze at ${pos / 1000} s")
}
/** Watching a recording that ended (or failed): carry on with the channel live. */
internal fun LiveTvPlaybackController.recordingPlaybackEnded() {
    _recordingPlayback.value = null
    val ch = currentChannel ?: return
    currentUrl = null
    play(ch)
}
/** Says (at most every 10 minutes) why pausing couldn't save the channel. */
internal fun LiveTvPlaybackController.noRoomNotice() {
    val now = System.currentTimeMillis()
    if (now - noRoomNoticeAt < 10 * 60_000L) return
    noRoomNoticeAt = now
    com.nuvio.tv.livetv.record.LiveTvNotice.show(context.getString(com.nuvio.tv.R.string.iptv_pause_buffer_no_room))
}
/**
 * Play after a plain pause on a live channel. Many channels only keep the last minute or so:
 * if the paused spot is gone, go straight back to live and say so, rather than loading a
 * spot that no longer exists until it gives up.
 */
internal fun LiveTvPlaybackController.resumePlain(p: ExoPlayer) {
    val wasPlain = plainPausedLive
    plainPausedLive = false
    if (wasPlain && _state.value.catchupTitle == null && runCatching { p.isCurrentMediaItemLive && p.currentPosition < 0 }.getOrDefault(false)) {
        com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Pause: the channel no longer has the paused spot (it keeps ${p.duration.takeIf { it > 0 }?.div(1000) ?: -1}s); back to live")
        com.nuvio.tv.livetv.record.LiveTvNotice.show(context.getString(com.nuvio.tv.R.string.iptv_pause_spot_gone))
        p.seekToDefaultPosition()
    }
    p.play()
}
/** Play from the recording (first time: once there's something recorded to play). */
internal fun LiveTvPlaybackController.resumeShift() {
    val p = _player ?: return
    val session = timeshift.session
    if (session == null) { com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Pause buffer: play pressed but there is no recording session"); return }
    if (shiftPrepared) { com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Pause buffer: play pressed (playing from the buffer)"); p.play(); return }
    shiftJob?.cancel()
    shiftJob = scope.launch {
        // Wait until the first part is saved (a few seconds). Never left stuck: if the
        // channel couldn't be recorded (the provider refused, the recording stopped), it goes
        // back to live and says so, instead of staying paused.
        _state.value = _state.value.copy(isBuffering = true)
        var waited = 0
        val f = java.io.File(session.playUri.path ?: "")
        // Up to 25 s: a provider that allows one connection can take a while to let go of
        // the one the player had, and the recording keeps trying meanwhile.
        while (waited < 25_000) {
            if (f.exists() && f.length() > 0) break
            if (!timeshift.isRecording && waited > 2_000) break
            delay(250); waited += 250
        }
        if (!(f.exists() && f.length() > 0)) {
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Pause buffer: nothing recorded after ${waited / 1000}s; back to live")
            com.nuvio.tv.livetv.record.LiveTvNotice.show(text(R.string.iptv_player_notice_pause_failed))
            goLive()
            return@launch
        }
        com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Pause buffer: first piece saved after ${waited / 1000.0}s; playing from the pause point")
        // Both kinds are a local playlist of pieces now (TS streams are cut up as recorded).
        val source = localRecordingSource(session.playUri)
        // Start where you paused: the recording began the instant you paused, so its very
        // start (0) is where you paused, near enough. The start position is given with the
        // source itself (a seek to 0 made after the player has already read the playlist
        // would be ignored, and a growing playlist would otherwise start near its end) —
        // and it has to be 0 exactly: an offset guessed from the provider's own look-back
        // window could land outside what the player considers the valid live window and
        // get rejected, which is what made resuming slow and land back near live instead of
        // where you paused.
        // A start of 0 given with the source is read as "no start given" and a growing
        // playlist then begins at its newest end (live). So it's set again as a real seek
        // as soon as the stream's own timeline arrives (onTimelineChanged).
        shiftStartPending = true
        p.setMediaSource(source, 0L)
        p.prepare()
        p.playWhenReady = true
        shiftPrepared = true
    }
}
internal fun LiveTvPlaybackController.stopShift() {
    historyMonitor?.cancel()
    historyMonitor = null
    fastLive = null
    fastPausePosition = null
    fastWasPaused = false
    alwaysBuffer = false
    shiftStartPending = false
    shiftReloads = 0
    shiftJob?.cancel()
    shiftJob = null
    if (_shiftStartedAt.value != null || timeshift.session != null) timeshift.stop()
    _shiftStartedAt.value = null
    shiftPrepared = false
}
