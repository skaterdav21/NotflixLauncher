package com.nuvio.tv.livetv.player

import com.nuvio.tv.R
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.stalker.StalkerMimeProbe
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.nuvio.tv.livetv.player.LiveTvPlaybackController.Companion.WRONG_SHOW_SLACK_MS

fun LiveTvPlaybackController.frameRateDiagnostics(): String = frameRateEstimator.diagnostics()
/** A new channel: measure its frame rate afresh. */
internal fun LiveTvPlaybackController.resetFrameRate() {
    frameRateEstimator.reset()
}
/**
 * Plays what is on now on a list channel (made from the viewer's lists): its link is resolved to a
 * stream through their addons and debrid service, joined part-way through the programme, and when
 * the programme ends the channel carries on with the next one ([listChannelEnded]).
 */
internal fun LiveTvPlaybackController.playListChannel(channel: LiveChannel) {
    listJob?.cancel()
    listChannelUrl = channel.url
    listJob = scope.launch {
        // Moving over channels in the guide plays each one for a moment: wait until one is settled on.
        delay(400)
        val playable = try {
            com.nuvio.tv.livetv.lists.ListChannels.resolve(channel)
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (error: Exception) {
            com.nuvio.tv.livetv.record.LiveTvNotice.show(
                text(R.string.live_tv_list_unavailable_reason, com.nuvio.tv.core.util.KnownText.of(context, com.nuvio.tv.livetv.lists.ListChannels.lastFailure.orEmpty()))
            )
            return@launch
        }
        if (listChannelUrl != channel.url) return@launch
        if (playable.url.startsWith("torrent://")) {
            com.nuvio.tv.livetv.record.LiveTvNotice.show(text(R.string.iptv_player_notice_torrent_only))
            return@launch
        }
        play(channel.copy(headers = playable.headers), overrideUrl = playable.url)
        com.nuvio.tv.livetv.lists.ListChannels.setWatching(channel.url)
        val p = _player ?: return@launch
        // Join the programme where the schedule has got to, once the file is ready.
        var waited = 0
        while (waited < 20_000 && p.playbackState != Player.STATE_READY && listChannelUrl == channel.url) { delay(150); waited += 150 }
        if (listChannelUrl != channel.url) return@launch
        val duration = p.duration.takeIf { it != C.TIME_UNSET && it > 0 }
        if (duration != null) com.nuvio.tv.livetv.lists.ListChannels.reconcileDuration(channel.url, duration)
        val offset = com.nuvio.tv.livetv.lists.ListChannels.startOffsetMs(channel.url)
        if (offset > 0) p.seekTo(offset)
    }
}
/**
 * Switches the list channel being watched to another source for the same programme, keeping
 * the position: [playable] is from [com.nuvio.tv.livetv.lists.ListChannels.resolveSource].
 */
fun LiveTvPlaybackController.playListSource(channel: LiveChannel, playable: LiveChannel) {
    val resume = _player?.currentPosition ?: 0L
    listJob?.cancel()
    listChannelUrl = channel.url
    listJob = scope.launch {
        play(channel.copy(headers = playable.headers), overrideUrl = playable.url)
        val p = _player ?: return@launch
        var waited = 0
        while (waited < 20_000 && p.playbackState != Player.STATE_READY && listChannelUrl == channel.url) { delay(150); waited += 150 }
        if (listChannelUrl == channel.url && resume > 0) p.seekTo(resume)
    }
}
/** The list channel's programme ended: on to the next one. */
internal fun LiveTvPlaybackController.listChannelEnded() {
    val url = listChannelUrl ?: return
    val channel = currentChannel ?: return
    com.nuvio.tv.livetv.lists.ListChannels.finishOpenedNow(url)
    playListChannel(channel)
}
internal fun LiveTvPlaybackController.stopListChannel() {
    listJob?.cancel()
    listChannelUrl?.let { com.nuvio.tv.livetv.lists.ListChannels.stopWatching(it) }
    listChannelUrl = null
}
internal fun LiveTvPlaybackController.playAddon(
    channel: LiveChannel,
    fallback: String?,
    fallbacks: List<String>,
    reconnectAttempt: Int,
    sourceLater: Boolean,
    startFullscreen: Boolean = false,
) {
    val previousChannelKey = currentChannel?.key
    stalkerResolveJob?.cancel()
    val generation = ++stalkerGeneration
    activeStalkerRef = null
    stalkerMediaPolicy?.retire()
    stalkerMediaPolicy = null
    stalkerMimeType = null
    activeAddonChannel = channel
    reconnectJob?.cancel()
    stopReplayCache()
    stopShift()
    _player?.stop()
    currentChannel = channel
    currentUrl = null
    _state.value = LivePlaybackState(channelKey = channel.key, isBuffering = true).copy(reconnectAttempt = reconnectAttempt)
    stalkerResolveJob = scope.launch {
        try {
            // Every link tried once: ask the add-on again (links from some add-ons expire).
            if (reconnectAttempt > 0 && reconnectAttempt % 3 == 0) com.nuvio.tv.livetv.data.AddonChannels.forget(channel)
            val link = com.nuvio.tv.livetv.data.AddonChannels.pick(channel, reconnectAttempt)
            if (generation != stalkerGeneration) return@launch
            playResolved(channel.copy(url = link.url, headers = link.headers), fallback = fallback, fallbacks = fallbacks,
                previousChannelKey = previousChannelKey, reconnectAttempt = reconnectAttempt,
                sourceLater = sourceLater, startFullscreen = startFullscreen)
            // playResolved keeps the channel it was given (with the real link); this one stays the add-on's.
            activeAddonChannel = channel
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (generation != stalkerGeneration) return@launch
            scheduleReconnect(com.nuvio.tv.livetv.data.AddonChannels.failureMessage(context, failure, channel))
        }
    }
}
internal fun LiveTvPlaybackController.playResolved(
    channel: LiveChannel,
    overrideUrl: String? = null,
    catchupTitle: String? = null,
    fallback: String? = null,
    fallbacks: List<String> = emptyList(),
    /** Catch-up: the real time the replay should start at (the show's start). */
    catchupStartMs: Long? = null,
    /** Catch-up: how far the replay begins before [catchupStartMs] (whole-minute links); skipped once it's in. */
    catchupLeadMs: Long = 0L,
    /** Catch-up: the link the app built first (the others are other kinds of the same request). */
    catchupPrimaryUrl: String? = null,
    /** Catch-up: the real time the link asks for, to check against the stream's own clock (null: don't check). */
    catchupExpectWallMs: Long? = null,
    previousChannelKey: String? = currentChannel?.key,
    reconnectAttempt: Int = 0,
    sourceLater: Boolean = false,
    retainUntrackedGrace: Boolean = false,
    startFullscreen: Boolean = false,
) {
    val originalUrl = overrideUrl ?: channel.url
    val nextHlsFallback = if (catchupTitle == null && !sourceLater) {
        hlsFallback?.takeIf {
            it.matches(channel.key, originalUrl) && currentUrl == it.source.url && _state.value.error == null &&
                _player?.playbackState?.let { state -> state == Player.STATE_READY || state == Player.STATE_BUFFERING } == true
        } ?: LiveStreamFormats.HlsFallback(channel.key, originalUrl, useRemembered = overrideUrl == null)
    } else null
    val requestedUrl = nextHlsFallback?.source?.url ?: originalUrl
    // Fullscreen can claim the active preview without replacing its decoder or its upstream response.
    if (rewindAlways && timeshiftEnabled && timeshift.session?.liveTs != null && currentChannel?.key == channel.key && currentUrl == requestedUrl &&
        catchupTitle == null && !sourceLater && reconnectAttempt == 0 && _state.value.error == null &&
        _player?.playbackState?.let { it != Player.STATE_IDLE && it != Player.STATE_ENDED } == true
    ) return
    val sameSource = currentChannel?.key == channel.key && currentUrl == requestedUrl
    val nextMime = when {
        nextHlsFallback?.source?.forceTs == true -> MimeTypes.VIDEO_MP2T
        sameSource -> forcedMime ?: stalkerMimeType
        else -> stalkerMimeType
    }
    val fastTs = com.nuvio.tv.BuildConfig.FAST_TS_REWIND && !sourceLater &&
        catchupTitle == null && fastTsCandidate(channel, requestedUrl, nextMime)
    val trackedHandoff = fastTs && rewindAlways && timeshiftEnabled && channel.key != bufferFailedKey && directResponse != null
    val directHandoff = retainUntrackedGrace || (!trackedHandoff && currentChannel?.sourceId == channel.sourceId &&
        _shiftStartedAt.value == null && _recordingPlayback.value == null && _player?.playbackState?.let { it != Player.STATE_IDLE } == true)
    if (trackedHandoff) {
        retireDirectResponse()
        _player?.stop()
    }
    if (timeshift.session?.liveTs != null) {
        _player?.stop()
        stopShift()
    }
    val retiring = timeshift.pendingLiveRelease()?.takeIf { it.isActive } ?: directRelease
    // A promoted pane already has its own response. Waiting for P1 to disconnect would
    // stop this player before the same-source check below, then reopen its stream.
    val continuing = sameSource && catchupTitle == null && reconnectAttempt == 0 &&
        _state.value.error == null && _player?.playbackState?.let {
            it == Player.STATE_READY || it == Player.STATE_BUFFERING
        } == true
    if (!sourceLater && !continuing && retiring?.isActive == true) {
        // An HTTP disconnect can block. The player stays responsive while its previous
        // provider socket closes. The next tune, Stop or release cancels this request.
        _state.value = LivePlaybackState(channelKey = channel.key, isBuffering = true, catchupTitle = catchupTitle)
        reconnectJob?.cancel()
        _player?.stop()
        val generation = stalkerGeneration
        pendingProviderTune = scope.launch {
            retiring.join()
            if (generation != stalkerGeneration || appInBackground) return@launch
            pendingProviderTune = null
            playResolved(channel, overrideUrl, catchupTitle, fallback, fallbacks, catchupStartMs,
                catchupLeadMs, catchupPrimaryUrl, catchupExpectWallMs, previousChannelKey,
                reconnectAttempt, sourceLater, directHandoff, startFullscreen)
        }
        return
    }
    // Something chosen to play (back from the background through a launcher row, say):
    // that wins over picking up what was on before.
    resumeAfterBackground = null
    if (previousChannelKey != channel.key) recentStalls.clear()
    shiftStartPending = false
    plainPausedLive = false
    savedRecordingId = null
    savedRecordingPlaylist = null
    _ownTimeline.value = false
    if (fastLive != null || _shiftStartedAt.value != null) stopShift()
    if (_recordingPlayback.value != null) { _recordingPlayback.value = null; shiftJob?.cancel() }
    archiveStartWallMs = if (catchupTitle != null) catchupStartMs else null
    archiveWallMapped = false
    archiveExpectWallMs = if (catchupTitle != null) catchupExpectWallMs else null
    wrongShowSkips = 0
    wallCheckedFor = null
    if (previousChannelKey != channel.key) {
        // A new channel starts on the hardware decoder again.
        decoderFallback.reset()
        neverStartedCount = 0
        sawLive = false
        audioHandled = false
        audioPrefPending = true
        captionsHandled = false
        resetFrameRate()
        LiveCaptions.reset()
        captionWatch?.cancel()
    }
    hlsFallback = nextHlsFallback
    val url = requestedUrl
    if (previousChannelKey != channel.key || currentUrl != url) {
        forcedMime = stalkerMimeType
        formatGuess = 0
        // A new stream (catch-up, another link): ask for the saved audio language again.
        audioPrefPending = true
    }
    if (nextHlsFallback?.source?.forceTs == true) forcedMime = MimeTypes.VIDEO_MP2T
    fallbackUrls.clear()
    hlsCatchupFailedOn = null
    archiveStarted = false
    fallback?.let { fallbackUrls += it }
    fallbacks.forEach { if (it !in fallbackUrls) fallbackUrls += it }
    if (catchupTitle != null) com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Catch-up \"$catchupTitle\" on ${channel.name}: ${redact(url)}")
    startStallWatch()
    val p = _player ?: attach().also { attachCount-- }
    // Captions follow the setting until you change them yourself on this channel. Without
    // this the player switched on captions a stream marks as "default" (ARD, ZDF…) a couple
    // of seconds in, even with captions off in Settings.
    // Audio picked before on this channel: ask for that language from the start (catch-up
    // and reconnects included); without one, the stream's own default as before.
    if (audioPrefPending) {
        audioPrefPending = false
        val lang = channelAudio[ChannelPlacement.baseKeyOf(channel.key)]?.split('|')?.getOrNull(0)?.ifBlank { null }
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .setPreferredAudioLanguage(lang)
            .build()
    }
    if (!captionsHandled) {
        // A choice you made on this channel (on or off) wins over the setting.
        val textOff = channelCaptions[ChannelPlacement.baseKeyOf(channel.key)]?.let { it.startsWith("off") } ?: !captionsByDefault
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, textOff)
            .build()
    }
    if (currentChannel?.key == channel.key && currentUrl == url && _state.value.error == null &&
        p.playbackState != Player.STATE_IDLE
    ) {
        if (!p.isPlaying) p.play()
        return
    }
    reconnectJob?.cancel()
    leadSeekMs = if (catchupTitle != null) catchupLeadMs.coerceAtLeast(0) else 0L
    leadSeekUntil = 0L
    catchupPrimary = if (catchupTitle != null) (catchupPrimaryUrl ?: overrideUrl) else null
    catchupAskedAt = android.os.SystemClock.elapsedRealtime()
    catchupLinkReported = false
    stopReplayCache()
    currentChannel = channel
    LiveWatching.sourceId = channel.sourceId
    currentUrl = url
    _state.value = LivePlaybackState(channelKey = channel.key, isBuffering = true, catchupTitle = catchupTitle)
        .copy(reconnectAttempt = reconnectAttempt)
    if (catchupTitle == null) markStarting(channel.key)
    if (bufferFailedKey != null && bufferFailedKey != channel.key) bufferFailedKey = null
    // Rewind anytime (full screen): play through the rolling buffer instead.
    val buffer = shouldBuffer(channel, catchupTitle, fastTs, startFullscreen)
    tuneReport.clear()
    tuneMediaId = if (fastTs) tuneReport.start(if (buffer) "shared" else "direct") else null
    if (buffer) {
        retireDirectResponse()
        p.stop()
        if (startAlwaysBuffer(channel, url, fastTs, directHandoff)) { p.playWhenReady = true; return }
    }
    // A TS catch-up replay: saved while it plays, for instant skipping.
    if (catchupTitle != null && catchupCache && channel.drm == null &&
        stalkerMimeType != StalkerMimeProbe.HLS && stalkerMimeType != StalkerMimeProbe.DASH &&
        !url.substringBefore('?').endsWith(".m3u8", ignoreCase = true) && startReplayCache(channel, url)
    ) return
    // A recording from Recordings: its own source comes next. Starting it here as a plain
    // file first could fail on a recording joined into one file (its pieces aren't there).
    if (sourceLater) return
    archiveStartPending = catchupTitle != null
    p.setMediaSource(buildMediaSource(url, channel.headers, isLive = catchupTitle == null))
    p.prepare()
    p.playWhenReady = true
}
/**
 * Some providers answer a catch-up link written in the wrong clock with a different show
 * (hours earlier or later), and nothing says so. When the stream carries its own clock and
 * it doesn't cover the time asked for, the link is dropped and the next one with a
 * different time is tried. With no other time to try, the replay carries on as before.
 */
internal fun LiveTvPlaybackController.checkCatchupClock(timeline: androidx.media3.common.Timeline) {
    val expect = archiveExpectWallMs ?: return
    val url = currentUrl ?: return
    if (_state.value.catchupTitle == null || wallCheckedFor == url || timeline.isEmpty) return
    val p = _player ?: return
    val w = timeline.getWindow(p.currentMediaItemIndex.coerceIn(0, timeline.windowCount - 1), androidx.media3.common.Timeline.Window())
    if (w.isPlaceholder || w.windowStartTimeMs == C.TIME_UNSET) return
    wallCheckedFor = url
    val from = w.windowStartTimeMs
    val to = if (w.durationMs != C.TIME_UNSET && w.durationMs > 0) from + w.durationMs else System.currentTimeMillis()
    if (expect >= from - WRONG_SHOW_SLACK_MS && expect <= to + WRONG_SHOW_SLACK_MS) return
    val minutesOff = (from - expect) / 60_000
    val stamp = com.nuvio.tv.livetv.data.CatchupUrlBuilder.askedStamp(url)
    val other = fallbackUrls.filter { com.nuvio.tv.livetv.data.CatchupUrlBuilder.askedStamp(it) != stamp }
    val ch = currentChannel
    if (ch == null || wrongShowSkips >= 2 || other.isEmpty()) {
        com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
            "Catch-up: the stream's clock is $minutesOff min away from the show asked for; no other time to try, playing it"
        )
        return
    }
    wrongShowSkips++
    com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
        "Catch-up: the provider sent a show $minutesOff min away from the one asked for; trying ${redact(other.first())}"
    )
    scope.launch {
        if (currentUrl != url) return@launch
        val pl = _player ?: return@launch
        fallbackUrls.clear()
        fallbackUrls.addAll(other)
        val fb = fallbackUrls.removeFirst()
        pl.stop()
        currentUrl = fb
        if (saveFallback(ch, fb)) return@launch
        archiveStartPending = true
        pl.setMediaSource(buildMediaSource(fb, ch.headers, isLive = false))
        pl.prepare()
        pl.playWhenReady = true
    }
}
/** The stream's clock time at the current position, when the stream carries one. */
internal fun LiveTvPlaybackController.streamWallMs(p: ExoPlayer): Long? {
    val tl = p.currentTimeline
    if (tl.isEmpty) return null
    val w = tl.getWindow(p.currentMediaItemIndex.coerceIn(0, tl.windowCount - 1), androidx.media3.common.Timeline.Window())
    if (w.isPlaceholder || w.windowStartTimeMs == C.TIME_UNSET) return null
    return w.windowStartTimeMs + p.currentPosition
}
/**
 * Time into the show that started at [programStartMs], for a replay that came as the live
 * stream's rewind window. Null for ordinary replays (there the position is the time).
 */
fun LiveTvPlaybackController.archiveOffsetMs(programStartMs: Long): Long? {
    if (!archiveWallMapped) return null
    val p = _player ?: return null
    return streamWallMs(p)?.let { it - programStartMs }
}
/** Seeks such a replay to [offsetMs] into the show; false if it can't be done in the stream. */
fun LiveTvPlaybackController.seekArchiveTo(programStartMs: Long, offsetMs: Long): Boolean {
    if (!archiveWallMapped) return false
    val p = _player ?: return false
    val wall = streamWallMs(p) ?: return false
    val target = p.currentPosition + (programStartMs + offsetMs - wall)
    if (target < 0) return false
    p.seekTo(target)
    return true
}
/** Plain words for playback errors, with the provider's HTTP status when there is one. English, for the
 *  Start-Up Report too; the screen translates them by their words (KnownText), so change both together. */
internal fun LiveTvPlaybackController.describe(error: PlaybackException): String {
    var cause: Throwable? = error
    while (cause != null) {
        if (cause is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) {
            return when (cause.responseCode) {
                401, 403 -> "Provider refused the stream (HTTP ${cause.responseCode}): account limit, expired, or blocked"
                404 -> "Stream not found (HTTP 404). Try another stream format in the playlist's settings"
                429, 456, 458, 509 -> "Too many connections on this account (HTTP ${cause.responseCode})"
                in 500..599 -> "Provider's server error (HTTP ${cause.responseCode})"
                else -> "Provider answered HTTP ${cause.responseCode}"
            }
        }
        cause = cause.cause
    }
    // Plain words on screen, saying whose end it is ("Parsing manifest malformed" made people
    // think the app was broken). The exact error still goes in the Start-Up Report.
    return when (error.errorCode) {
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ->
            "The provider isn't sending this channel properly right now"
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
            "Can't reach the provider right now"
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ->
            "The provider doesn't have this channel's stream right now"
        PlaybackException.ERROR_CODE_DRM_SYSTEM_ERROR,
        PlaybackException.ERROR_CODE_DRM_LICENSE_ACQUISITION_FAILED,
        PlaybackException.ERROR_CODE_DRM_PROVISIONING_FAILED,
        PlaybackException.ERROR_CODE_DRM_CONTENT_ERROR,
        PlaybackException.ERROR_CODE_DRM_DISALLOWED_OPERATION,
        PlaybackException.ERROR_CODE_DRM_DEVICE_REVOKED,
        PlaybackException.ERROR_CODE_DRM_LICENSE_EXPIRED ->
            "This channel is protected and couldn't be unlocked"
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED ->
            "This TV couldn't play this channel's picture or sound"
        else -> "This channel isn't playing right now"
    }
}
