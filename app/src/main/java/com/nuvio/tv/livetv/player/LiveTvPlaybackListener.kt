package com.nuvio.tv.livetv.player

import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.ChannelPlacement
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.nuvio.tv.livetv.player.LiveTvPlaybackController.Companion.FORMAT_GUESSES
import com.nuvio.tv.livetv.player.LiveTvPlaybackController.Companion.TAG
import com.nuvio.tv.livetv.player.LiveTvPlaybackController.Companion.TRANSIENT_VIDEO_DECODER_ERRORS
import com.nuvio.tv.livetv.player.LiveTvPlaybackController.Companion.VIDEO_DECODER_ERRORS

/** [LiveTvPlaybackController]'s player listener (its `listener`): what happens as the player changes state,
 *  hits an error or reaches the end. Moved here unchanged from the controller. */
internal fun LiveTvPlaybackController.playerListener(): Player.Listener = object : Player.Listener {
    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        _state.value = _state.value.copy(userPaused = !playWhenReady)
    }

    override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
        applySavedAudio()
        // "Captions on by default": once the channel's caption tracks are known, switch them
        // on (once per channel, and not if you've turned them off yourself).
        if (tracks.groups.none { it.type == C.TRACK_TYPE_TEXT && it.length > 0 }) return
        // What you chose on this channel last time (or earlier in this watch) comes first.
        // Checked on every track change, not once: a reconnect or the full-screen switch
        // to the rewind buffer brings new tracks and the choice would otherwise be lost.
        val saved = currentChannel?.key?.let { channelCaptions[ChannelPlacement.baseKeyOf(it)] }
        if (saved != null) { captionsHandled = true; applySavedCaptions(saved); return }
        if (!captionsByDefault) return
        captionsHandled = true
        if (!captionsOn()) subtitleTracks().firstOrNull()?.let {
            selectTrack(C.TRACK_TYPE_TEXT, it)
            if (it.kind != null) watchCaptions()
        }
    }

    override fun onRenderedFirstFrame() {
        // Just moved to a new screen: make sure the picture keeps going, not just this frame.
        if (awaitingFrame) _player?.let { checkPictureKeepsMoving(it) }
        awaitingFrame = false
        if (_state.value.channelKey != null) _state.value = _state.value.copy(hasRenderedVideoFrame = true)
        // Playing fine for a while: no longer counts as "the app closed while this was starting".
        currentChannel?.key?.let { key ->
            scope.launch {
                kotlinx.coroutines.delay(15_000)
                if (currentChannel?.key == key) clearStarting()
            }
        }
        // HLS catch-up failed and the TS link plays: remember it for this provider.
        hlsCatchupFailedOn?.let { source ->
            hlsCatchupFailedOn = null
            onCatchupHlsUnsupported?.invoke(source, _state.value.catchupTitle)
        }
        // Catch-up playing: remember which kind of link this provider answers, and say how
        // long it took (Start-Up Report), once per replay.
        if (_state.value.catchupTitle != null && !catchupLinkReported) {
            catchupLinkReported = true
            val playing = currentUrl
            val primary = catchupPrimary
            val secs = (android.os.SystemClock.elapsedRealtime() - catchupAskedAt) / 100 / 10.0
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Catch-up: picture after $secs s" + if (replayLocal) " (saved while it plays)" else "")
            val source = currentChannel?.sourceId
            if (playing != null && primary != null && source != null && com.nuvio.tv.livetv.data.CatchupUrlBuilder.wholeMinutes(primary)) {
                onCatchupLinkWorked?.invoke(source, com.nuvio.tv.livetv.data.CatchupUrlBuilder.linkForm(playing, primary))
            }
        }
        // HLS catch-up playing: this provider does offer it.
        val url = currentUrl?.substringBefore('?')
        if (_state.value.catchupTitle != null && url != null && url.contains("/timeshift/") && url.endsWith(".m3u8", true)) {
            currentChannel?.sourceId?.let { onCatchupHlsWorks?.invoke(it) }
        }
    }

    override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
        updateOwnTimeline()
        checkCatchupClock(timeline)
        if (shiftStartPending && !timeline.isEmpty) {
            val pl = _player
            if (pl != null) {
                val w = timeline.getWindow(pl.currentMediaItemIndex.coerceIn(0, timeline.windowCount - 1), androidx.media3.common.Timeline.Window())
                if (!w.isPlaceholder) {
                    shiftStartPending = false
                    pl.seekTo(0L)
                    com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Pause buffer: timeline in (buffer holds ${if (w.durationMs != C.TIME_UNSET) w.durationMs / 1000 else -1} s); started at the pause point (was at ${pl.currentPosition / 1000} s)")
                }
            }
        }
        if (!archiveStartPending && leadSeekMs > 0 && !timeline.isEmpty) {
            _player?.let { pl ->
                val w = timeline.getWindow(pl.currentMediaItemIndex.coerceIn(0, timeline.windowCount - 1), androidx.media3.common.Timeline.Window())
                if (!w.isPlaceholder) tryLeadSeek(pl, w)
            }
        }
        if (!archiveStartPending || timeline.isEmpty) return
        val p = _player ?: return
        val window = timeline.getWindow(p.currentMediaItemIndex.coerceIn(0, timeline.windowCount - 1), androidx.media3.common.Timeline.Window())
        // The first timeline is only a stand-in until the stream answers. A seek to 0 made
        // then is ignored by the player (it reads 0 as "no seek" and starts live streams at
        // the live edge), which is why "Watch from start" still began at now on some
        // providers. Wait for the real one.
        if (window.isPlaceholder) return
        archiveStartPending = false
        if (_state.value.catchupTitle == null) return
        if (!(window.isDynamic || window.isLive())) { tryLeadSeek(p, window); return }
        // A replay sent as a growing live stream: the player would start it at the live
        // edge. When the stream carries its own clock and reaches back before the show
        // (the provider sent its live stream with a long rewind window instead of just the
        // show), go to the show's start by the clock; otherwise to the start of the window.
        val startWall = archiveStartWallMs
        val windowStart = window.windowStartTimeMs
        if (startWall != null && windowStart != C.TIME_UNSET && startWall - windowStart > 120_000) {
            val length = window.durationMs.takeIf { it != C.TIME_UNSET && it > 0 } ?: Long.MAX_VALUE
            val target = (startWall - windowStart).coerceAtMost(length)
            archiveWallMapped = true
            // Positions go by the stream's clock here, which already lands on the exact time.
            leadSeekMs = 0L
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Catch-up came as the live stream with rewind; jumping back ${target / 60_000} min into it to the show's start")
            p.seekTo(target)
        } else {
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Catch-up came as a live stream; starting from the beginning")
            p.seekTo(0L)
            tryLeadSeek(p, window)
        }
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (pendingProviderTune?.isActive == true) return
        _state.value = _state.value.copy(
            isBuffering = playbackState == Player.STATE_BUFFERING,
            error = if (playbackState == Player.STATE_READY) null else _state.value.error,
            reconnectAttempt = if (playbackState == Player.STATE_READY) 0 else _state.value.reconnectAttempt
        )
        if (playbackState == Player.STATE_ENDED && fastLive != null) {
            // The analytics callback identifies the exact session that ended.
            return
        }
        if (playbackState == Player.STATE_ENDED && _shiftStartedAt.value != null && timeshift.isRecording) {
            // Caught up with the end of what's recorded while it's still recording: carry on
            // from here (the newest pieces come in), rather than dropping back to live.
            reloadShiftAt(_player?.currentPosition ?: 0L, "reached the end of the buffer")
            return
        }
        if (playbackState == Player.STATE_ENDED && _shiftStartedAt.value != null && !alwaysBuffer) {
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Pause buffer: playback ended (recording stopped); back to live")
            if (timeshift.endedByProblem) com.nuvio.tv.livetv.record.LiveTvNotice.show(context.getString(com.nuvio.tv.R.string.iptv_pause_buffer_channel_stopped))
            goLive()
            return
        }
        if (playbackState == Player.STATE_ENDED && _shiftStartedAt.value != null && alwaysBuffer) {
            // The buffer stopped coming in (the stream dropped): start over, or play directly
            // if it fails straight away.
            if (System.currentTimeMillis() - bufferStartedAt < 20_000) bufferFailed() else goLiveFresh()
            return
        }
        if (playbackState == Player.STATE_ENDED && _recordingPlayback.value != null) {
            // The recording you were watching from finished: on with the channel live.
            recordingPlaybackEnded()
            return
        }
        if (playbackState == Player.STATE_ENDED && listChannelUrl != null && currentChannel?.url == listChannelUrl) {
            listChannelEnded()
            return
        }
        if (playbackState == Player.STATE_ENDED && _state.value.catchupTitle == null) {
            // A replay or highlight from Sports that played to its end: done, not a dropout.
            if (clipFinished()) {
                finishClip()
                return
            }
            // A live stream should never end; treat it as a dropped connection.
            scheduleReconnect("Stream ended")
        }
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        _state.value = _state.value.copy(isPlaying = isPlaying)
    }

    override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
        _state.value = _state.value.copy(
            videoWidth = videoSize.width, videoHeight = videoSize.height,
            pixelRatio = videoSize.pixelWidthHeightRatio
        )
    }

    override fun onPlayerError(error: PlaybackException) {
        if (pendingProviderTune?.isActive == true) return
        if (fastLive != null) {
            // Handle this from the generation-tagged analytics callback.
            return
        }
        // A recording that failed: back to live rather than reconnecting to nowhere.
        if (_shiftStartedAt.value != null && timeshift.isRecording && shiftReloads < 5) {
            // A hiccup reading the buffer (it's still recording): pick up where it was.
            Log.w(TAG, "Buffer playback error; reloading", error)
            reloadShiftAt(_player?.currentPosition ?: 0L, error.errorCodeName)
            return
        }
        if (_shiftStartedAt.value != null && alwaysBuffer) {
            Log.w(TAG, "Buffer playback failed", error)
            if (System.currentTimeMillis() - bufferStartedAt < 20_000) bufferFailed() else goLiveFresh()
            return
        }
        if (_shiftStartedAt.value != null) {
            Log.w(TAG, "Recording playback failed", error)
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Pause buffer: playback error ${error.errorCodeName} (recording=${timeshift.isRecording}, reloads=$shiftReloads); back to live")
            goLive(); return
        }
        if (_recordingPlayback.value != null) { Log.w(TAG, "Playing from the recording failed", error); recordingPlaybackEnded(); return }
        // A recording from Recordings: there's nothing else to try, so say so.
        if (savedRecordingId != null) {
            Log.w(TAG, "Recording playback error", error)
            recoverSavedRecording("playback error ${error.errorCodeName}")
            return
        }
        // The saved catch-up couldn't be played: play the replay straight from the provider.
        if (replayLocal) {
            val ch0 = currentChannel
            val url0 = currentUrl
            stopReplayCache()
            if (ch0 != null && url0 != null) {
                com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Catch-up: the saved copy didn't play (${error.errorCodeName}); playing it directly")
                archiveStartPending = true
                _player?.let { pl ->
                    pl.setMediaSource(buildMediaSource(url0, ch0.headers, isLive = false))
                    pl.prepare()
                    pl.playWhenReady = true
                }
                return
            }
        }
        val p = _player
        // The provider doesn't offer this as HLS: switch to the TS link once.
        val ch = currentChannel
        val fb = fallbackUrls.removeFirstOrNull()
        if (fb != null && ch != null && p != null) {
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Catch-up failed (${error.errorCodeName}); trying ${redact(fb)}")
            val wasHls = currentUrl?.substringBefore('?')?.let { it.contains("/timeshift/") && it.endsWith(".m3u8", true) } == true
            val toTs = fb.substringBefore('?').let { it.contains("/timeshift/") && it.endsWith(".ts", true) }
            hlsCatchupFailedOn = if (wasHls && toTs) ch.sourceId else null
            currentUrl = fb
            if (_state.value.catchupTitle != null && saveFallback(ch, fb)) return
            archiveStartPending = _state.value.catchupTitle != null
            p.setMediaSource(buildMediaSource(fb, ch.headers, isLive = _state.value.catchupTitle == null))
            p.prepare()
            p.playWhenReady = true
            return
        }
        // "Container unsupported": the link didn't say what kind of stream it is and it was
        // read as a plain video file. Try it as HLS, then as DASH, before giving up.
        if (ch != null && p != null && isUnrecognizedFormat(error) && formatGuess < FORMAT_GUESSES.size) {
            forcedMime = FORMAT_GUESSES[formatGuess++]
            Log.w(TAG, "Unrecognized stream format for ${ch.name}; trying $forcedMime")
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
                (if (_state.value.catchupTitle != null) "Catch-up" else "Channel ${ch.name}") +
                    " failed (${error.errorCodeName}); trying it as ${forcedMime?.substringAfter('/')}"
            )
            val url = currentUrl ?: ch.url
            p.setMediaSource(buildMediaSource(url, ch.headers, isLive = _state.value.catchupTitle == null))
            p.prepare()
            p.playWhenReady = true
            return
        }
        // The provider's HLS playlist can't be read ("manifest malformed"): Xtream channels
        // also come as plain TS, which TiviMate-style players use. Switch once, and keep using
        // TS for this channel until the app restarts.
        if (ch != null && p != null && _state.value.catchupTitle == null && ch.key !in tsInstead && isMalformedManifest(error)) {
            val ts = tsLinkFor(currentUrl ?: ch.url)?.takeIf { it != (currentUrl ?: ch.url) }
            if (ts != null) {
                tsInstead += ch.key
                com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
                    "Channel ${ch.name}: its HLS playlist couldn't be read (${error.errorCodeName}); playing it as TS instead"
                )
                currentUrl = ts
                forcedMime = null
                p.setMediaSource(buildMediaSource(ts, ch.headers, isLive = true))
                p.prepare()
                p.playWhenReady = true
                return
            }
        }
        // Still "malformed" (no TS link to switch to, or the TS link said the same): the
        // provider is often sending plain TS on a link that looks like HLS. Read the same
        // link as TS once before reconnecting over and over.
        if (ch != null && p != null && _state.value.catchupTitle == null && ch.key !in plainTs && isMalformedManifest(error)) {
            plainTs += ch.key
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
                "Channel ${ch.name}: still no readable HLS playlist (${error.errorCodeName}); reading the stream as plain TS"
            )
            forcedMime = MimeTypes.VIDEO_MP2T
            val url = currentUrl ?: ch.url
            p.setMediaSource(buildMediaSource(url, ch.headers, isLive = true))
            p.prepare()
            p.playWhenReady = true
            return
        }
        // The TV's hardware video decoder failed on this channel: play it once more on
        // Android's software decoder before showing an error (a decoder taken away for a
        // moment just reconnects as usual).
        val failedMime = (error as? androidx.media3.exoplayer.ExoPlaybackException)?.rendererFormat?.sampleMimeType
            ?: p?.videoFormat?.sampleMimeType
        val transientDecoderFailure = error.errorCode in TRANSIENT_VIDEO_DECODER_ERRORS &&
            generateSequence(error.cause) { it.cause }.take(8).any {
                it is android.media.MediaCodec.CodecException && (it.isTransient || it.isRecoverable)
            }
        if (ch != null && p != null && error.errorCode in VIDEO_DECODER_ERRORS &&
            decoderFallback.fallBack(ch.key, failedMime, transientDecoderFailure)
        ) {
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Channel ${ch.name}: video decoder failed (${error.errorCodeName}); trying the software decoder")
            val url = currentUrl ?: ch.url
            p.setMediaSource(buildMediaSource(url, ch.headers, isLive = _state.value.catchupTitle == null))
            p.prepare()
            p.playWhenReady = true
            return
        }
        if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW && p != null) {
            p.seekToDefaultPosition()
            p.prepare()
            return
        }
        if (_state.value.catchupTitle != null) com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
            "Catch-up failed on ${ch?.name} (${error.errorCodeName}); no other links left to try"
        )
        if (clipFailedAtEnd()) { finishClip(); return }
        scheduleReconnect(describe(error), error)
    }
}
