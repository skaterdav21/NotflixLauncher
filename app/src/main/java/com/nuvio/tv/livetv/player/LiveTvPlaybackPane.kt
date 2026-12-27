package com.nuvio.tv.livetv.player

import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.stalker.StalkerMediaPolicy

/** A pane created in the grid is already decoding. Install the single-screen observers
 * and the actual resolved source before the Guide receives its normal channel handoff. */
internal fun LiveTvPlaybackController.continueFromPane(
    p: ExoPlayer, source: LiveChannel, resolved: LiveChannel, policy: StalkerMediaPolicy?,
    mime: String?, fallback: LiveStreamFormats.HlsFallback?, buffer: AdaptiveLiveBuffer,
    response: DirectTsHandoff?,
) {
    releaseNow()
    releaseJob?.cancel()
    _player = p
    currentChannel = source.copy(headers = resolved.headers)
    currentUrl = resolved.url
    directResponse = response
    sawLive = p.isCurrentMediaItemLive
    LiveWatching.sourceId = source.sourceId
    activeStalkerRef = source.stalkerRef
    stalkerMediaPolicy = policy
    stalkerMimeType = mime.takeIf { policy != null }
    activeAddonChannel = source.takeIf { com.nuvio.tv.livetv.data.AddonChannels.isRef(it.url) }
    hlsFallback = fallback
    forcedMime = mime
    formatGuess = 0
    triedBackups.clear()
    triedBackupUrls.clear()
    recentStalls.clear()
    fallbackUrls.clear()
    decoderFallback.reset()
    neverStartedCount = 0
    audioHandled = false
    audioPrefPending = true
    captionsHandled = false
    resetFrameRate()
    LiveCaptions.reset()
    captionWatch?.cancel()
    _state.value = LivePlaybackState(
        channelKey = source.key, isPlaying = p.isPlaying, isBuffering = p.playbackState == Player.STATE_BUFFERING,
        videoWidth = p.videoSize.width, videoHeight = p.videoSize.height, pixelRatio = p.videoSize.pixelWidthHeightRatio,
    )
    adaptiveBuffer = buffer
    setPaneBudget(0)
    adaptiveBuffer.attach(p)
    p.setAudioAttributes(p.audioAttributes, true)
    p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
        .clearVideoSizeConstraints()
        .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
        .build()
    p.volume = 1f
    bindLivePlayer(p)
    installMediaSession(p)
    startStallWatch()
    // Reuse the ordinary cancellation-safe route grace period if navigation is interrupted.
    attach()
    detach()
}
