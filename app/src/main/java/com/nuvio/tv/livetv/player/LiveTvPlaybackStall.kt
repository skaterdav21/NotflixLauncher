package com.nuvio.tv.livetv.player

import androidx.media3.common.Player
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.stalker.StalkerPlayback
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

fun LiveTvPlaybackController.setSleepTimer(minutes: Int?) {
    sleepJob?.cancel()
    if (minutes == null) { _sleepAtMs.value = null; return }
    val at = System.currentTimeMillis() + minutes * 60_000L
    _sleepAtMs.value = at
    sleepJob = scope.launch {
        delay(at - System.currentTimeMillis())
        _sleepAtMs.value = null
        stop()
        _sleepFired.value++
    }
}
internal fun LiveTvPlaybackController.startStallWatch() {
    lastProgressAt = android.os.SystemClock.elapsedRealtime()
    lastPosition = -1L
    lastBuffered = -1L
    if (stallJob?.isActive == true) return
    stallJob = scope.launch {
        while (true) {
            delay(2_000)
            checkStall()
        }
    }
}
/** Catch-up moved on to the next show: update the title shown. */
fun LiveTvPlaybackController.setCatchupTitle(title: String) {
    if (_state.value.catchupTitle != null) _state.value = _state.value.copy(catchupTitle = title)
}
internal fun LiveTvPlaybackController.restartStalker(positionMs: Long = 0L) {
    val channel = currentChannel ?: return
    val ref = activeStalkerRef ?: return
    play(channel, catchupTitle = _state.value.catchupTitle, catchupStartMs = archiveStartWallMs,
        catchupLeadMs = positionMs.coerceAtLeast(0L), stalkerStream = ref,
        reconnectAttempt = _state.value.reconnectAttempt)
}
internal fun LiveTvPlaybackController.bufferResolver(channel: LiveChannel): (suspend () -> StalkerPlayback)? =
    (activeStalkerRef ?: channel.stalkerRef)?.let { ref -> { stalker.prepare(channel.sourceId, ref) } }
internal fun LiveTvPlaybackController.disconnectForBackground() {
    val p = _player ?: return
    val ch = currentChannel ?: return
    // A recording on this device: nothing to let go of.
    if (_recordingPlayback.value != null) return
    if (resumeAfterBackground != null) return
    val wasPlaying = pausedForBackground
    val url = currentUrl
    val title = _state.value.catchupTitle
    val start = archiveStartWallMs
    val pos = p.currentPosition
    val clip = playingClip()
    val stoppedVideoMime = p.videoFormat?.sampleMimeType
    resumeAfterBackground = {
        if (decoderFallback.retryAfterBackgroundStop(ch.key, stoppedVideoMime)) {
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Resuming after background stop: retrying the recovered video decoder")
        }
        if (title != null) {
            // Catch-up: the same replay, back where you were.
            play(ch, url, title, catchupStartMs = start)
            scope.launch {
                var waited = 0
                while (waited < 15_000 && _player?.playbackState != Player.STATE_READY) { delay(200); waited += 200 }
                _player?.let { pl -> if (pos > 0) pl.seekTo(pos); if (!wasPlaying) pl.pause() }
            }
        } else {
            currentUrl = null
            play(ch, overrideUrl = url.takeIf { it != ch.url })
            // A replay or highlight: back where it was, and still paused if it was.
            if (clip) {
                if (!wasPlaying) _player?.playWhenReady = false
                scope.launch {
                    var waited = 0
                    while (waited < 15_000 && _player?.playbackState != Player.STATE_READY) { delay(200); waited += 200 }
                    _player?.let { pl -> if (pos > 0) pl.seekTo(pos); if (!wasPlaying) pl.pause() }
                }
            }
        }
    }
    stopShift()
    stopReplayCache()
    reconnectJob?.cancel()
    stallJob?.cancel()
    stallJob = null
    p.stop()
    com.nuvio.tv.livetv.model.LiveTvLoadReport.add("App in the background: ${ch.name} stopped, so the line is free for another device")
}
