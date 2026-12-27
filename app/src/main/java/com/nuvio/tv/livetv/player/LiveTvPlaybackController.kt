package com.nuvio.tv.livetv.player

import com.nuvio.tv.R
import com.nuvio.tv.core.util.withAppLocale
import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import android.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.stalker.StalkerStreamRef
import com.nuvio.tv.livetv.stalker.StalkerGateway
import com.nuvio.tv.livetv.stalker.StalkerMediaPolicy
import com.nuvio.tv.livetv.stalker.StalkerMimeProbe
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

data class LivePlaybackState(
    val channelKey: String? = null,
    val isBuffering: Boolean = false,
    val isPlaying: Boolean = false,
    val error: String? = null,
    val reconnectAttempt: Int = 0,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    /** The stream's pixel-shape flag (1 = square pixels). */
    val pixelRatio: Float = 1f,
    /** Non-null while an archive (catch-up) program is playing instead of the live stream. */
    val catchupTitle: String? = null,
    /**
     * You paused it (play/pause), as opposed to it just not playing yet: between channels and
     * while reconnecting it isn't playing either, and that must not count as paused.
     */
    val userPaused: Boolean = false,
    /** First-frame evidence for observers; reset with the rest of the state on channel changes. */
    val hasRenderedVideoFrame: Boolean = false
)

data class LiveTrackOption(
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val selected: Boolean,
    /** Closed captions inside the video: which kind ([LiveCaptions.CC1]…), or null for subtitles. */
    val kind: String? = null,
    /** The track's language code ("en", "es"…), if it says. */
    val language: String? = null,
    /** Audio channels (2 stereo, 6 for 5.1), 0 if unknown. */
    val channels: Int = 0
)

/**
 * One ExoPlayer shared by the guide preview window and the full-screen player, so going
 * full screen (and back) never re-buffers the stream — just like TiviMate.
 */
@OptIn(UnstableApi::class)
@Singleton
class LiveTvPlaybackController @Inject constructor(
    @ApplicationContext internal val context: Context,
    internal val stalker: StalkerGateway,
) {
    /** Notice text in the app's chosen language. */
    internal fun text(id: Int, vararg args: Any): String = context.withAppLocale().getString(id, *args)
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    internal var adaptiveBuffer = newLiveBuffer()
    internal fun newLiveBuffer() = AdaptiveLiveBuffer(scope, ::isAdaptiveRemoteLiveSource) {
        currentChannel?.let { tryChannelBackup(it, "could not rebuild its live buffer") }
    }

    init { ChannelAudioSync.init(context) }

    var adaptiveLiveBufferEnabled: Boolean = false
        set(value) { field = value; adaptiveBuffer.enabled = value && adaptiveBuffer.paneBytes == 0 }

    internal var _player: ExoPlayer? = null
    val player: ExoPlayer? get() = _player

    internal val _state = MutableStateFlow(LivePlaybackState())
    val state: StateFlow<LivePlaybackState> = _state.asStateFlow()

    internal var currentChannel: LiveChannel? = null
    internal var stalkerResolveJob: Job? = null
    /** The add-on channel playing (as listed, its link a placeholder): reconnects ask the add-on again. */
    internal var activeAddonChannel: LiveChannel? = null
    internal var stalkerGeneration = 0L
    internal var activeStalkerRef: StalkerStreamRef? = null
    internal var stalkerMediaPolicy: StalkerMediaPolicy? = null
    internal var stalkerMimeType: String? = null

    // ---------------------------------------------------------------- pause and rewind

    internal val timeshift = LiveTvTimeshift(context).also {
        // Nothing is recording when the app starts: whatever's left from last time (the app
        // closed or the box switched off while paused) goes.
        it.cleanLeftovers(listOf(java.io.File(context.cacheDir, "timeshift"), it.baseDir))
    }
    /**
     * Catch-up replays (TS) saved to the device while they play, and played from there: skipping
     * back is instant, and so is skipping ahead as far as the replay has come in. Before, every
     * skip asked the provider for the replay again from the new point. HLS replays can already
     * skip within themselves and are played as before.
     */
    internal val replayCache = LiveTvTimeshift(context)
    /** Settings: save catch-up replays while they play (see [replayCache]). */
    var catchupCache: Boolean = true
    @Volatile internal var replayLocal = false
    internal var replayJob: Job? = null

    /** Starts saving the catch-up at [url] and plays it from the device once the first part is in. */
    internal fun startReplayCache(channel: LiveChannel, url: String): Boolean {
        val p = _player ?: return false
        replayCache.baseDir = timeshift.baseDir
        if (!replayCache.hasRoomFor(120)) return false
        val session = replayCache.start(url, channel.headers, keepMinutes = null, reconnect = false, label = "Catch-up save", refreshStream = bufferResolver(channel), policy = stalkerMediaPolicy, mimeType = stalkerMimeType) ?: return false // theme-check: ok (a report line)
        com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Catch-up: saving the replay while it plays, for instant skipping")
        p.stop()
        replayJob?.cancel()
        replayJob = scope.launch {
            val f = java.io.File(session.playUri.path ?: "")
            var waited = 0
            while (waited < 15_000 && !(f.exists() && f.length() > 0)) { delay(200); waited += 200 }
            if (replayCache.session != session || currentUrl != url) return@launch
            archiveStartPending = true
            if (!f.exists() || f.length() == 0L) {
                // Nothing came in to save: play it straight from the provider, as before (any
                // other links for this replay are tried from there if it fails).
                com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Catch-up: nothing came in to save; playing it directly")
                replayCache.stop()
                p.setMediaSource(buildMediaSource(url, channel.headers, isLive = false))
            } else {
                replayLocal = true
                p.setMediaSource(localRecordingSource(session.playUri), 0L)
            }
            p.prepare()
            p.playWhenReady = true
        }
        return true
    }
    var timeshiftEnabled: Boolean = true
    var timeshiftMinutes: Int = 10
    /** Rewind anytime: full-screen channels play through a rolling buffer (see [startAlwaysBuffer]). */
    var rewindAlways: Boolean = false
    @Volatile internal var bufferStorageId: String? = null

    /** The current buffer was started by Rewind Anytime (not by pausing). */
    @Volatile internal var alwaysBuffer = false
    @Volatile internal var bufferStartedAt = 0L
    /** A channel whose buffer kept failing: played directly until another channel is picked. */
    @Volatile internal var bufferFailedKey: String? = null
    internal val tuneReport = FastTuneReport()
    internal var tuneMediaId: String? = null
    /** Non-null only while the player is reading the shared TS input rather than its saved pieces. */
    internal var fastLive: LiveTvTimeshift.Session? = null
    internal var fastPausePosition: Long? = null
    internal var fastWasPaused = false
    internal var historyMonitor: Job? = null
    internal var pendingProviderTune: Job? = null
    internal var directResponse: DirectTsHandoff? = null
    internal var directRelease: Job? = null

    internal fun fastTsCandidate(channel: LiveChannel, url: String, mime: String?): Boolean =
        channel.drm == null &&
            channel.sourceId != com.nuvio.tv.livetv.sports.SportsVideos.SOURCE_ID &&
            channel.sourceId != com.nuvio.tv.livetv.sports.SportsAddonSource.SOURCE_ID &&
            (url.startsWith("http://", true) || url.startsWith("https://", true)) &&
            !LiveStreamFormats.isHls(url) &&
            !url.substringBefore('?').endsWith(".mpd", true) &&
            when (mime) {
                MimeTypes.VIDEO_MP2T -> true
                null -> url.substringBefore('?').endsWith(".ts", true) ||
                    url.substringAfter('?', "").substringBefore('#').split('&').any { it.equals("output=ts", true) }
                else -> false
            }

    internal fun shouldBuffer(channel: LiveChannel, catchupTitle: String?, fastTs: Boolean, startFullscreen: Boolean): Boolean =
        rewindAlways && timeshiftEnabled && catchupTitle == null && channel.drm == null &&
            stalkerMimeType != StalkerMimeProbe.DASH &&
            (fastTs || startFullscreen || com.nuvio.tv.livetv.ui.LiveTvFullscreen.active.value) &&
            channel.key != bufferFailedKey && (fastTs || timeshift.minutesThatFit(timeshiftMinutes) >= 1)

    /**
     * Rewind anytime: the channel is recorded from the moment it starts, and you watch from the
     * recording a few seconds behind live, so you can skip back at any time (up to the buffer
     * length) without having paused. One connection to the provider, as always.
     */
    internal fun startAlwaysBuffer(channel: LiveChannel, url: String, fastTs: Boolean, handoff: Boolean): Boolean {
        val p = _player ?: return false
        // Short on space: a shorter buffer rather than none.
        val minutes = if (fastTs) timeshiftMinutes else timeshift.minutesThatFit(timeshiftMinutes).coerceAtLeast(1)
        if (minutes < timeshiftMinutes) com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Rewind buffer: room for $minutes of $timeshiftMinutes min; using $minutes")
        val session = timeshift.start(url, channel.headers, minutes, refreshStream = bufferResolver(channel),
            policy = stalkerMediaPolicy, mimeType = forcedMime ?: stalkerMimeType, fastTs = fastTs, fastTsHandoff = handoff) ?: return false
        alwaysBuffer = true
        bufferStartedAt = System.currentTimeMillis()
        shiftPrepared = false
        _shiftStartedAt.value = session.startedAtMs
        shiftJob?.cancel()
        session.liveTs?.let { factory ->
            fastLive = session
            val id = tuneMediaId
            val item = MediaItem.Builder().setUri("rewind://live/stream.ts")
                .setMediaId(requireNotNull(id)).setMimeType(MimeTypes.VIDEO_MP2T).build()
            adaptiveBuffer.sourceChanged()
            val source = androidx.media3.exoplayer.source.ProgressiveMediaSource.Factory(
                factory, com.nuvio.tv.livetv.multiview.liveTsExtractors()
            ).createMediaSource(item).let(::withAudioSync)
            p.setMediaSource(source)
            p.prepare()
            p.playWhenReady = true
            historyMonitor = scope.launch {
                while (timeshift.session === session && timeshift.historyAvailable && timeshift.isRecording) {
                    if (hasFastHistory()) { tuneReport.historyReady(id); break }
                    delay(200)
                }
            }
            return true
        }
        shiftJob = scope.launch {
            var waited = 0
            val f = java.io.File(session.playUri.path ?: "")
            // TS publishes a short first piece before the next six-second piece is ready.
            // Start with the intended live offset already saved, rather than play that short
            // piece and run out. HLS already saves its own lead-in before publishing a playlist.
            fun ready() = f.exists() && f.length() > 0 &&
                (session.kind != LiveTvTimeshift.Kind.TS || timeshift.savedMs >= LOCAL_LIVE_OFFSET_MS)
            while (waited < 15_000 && !ready()) { delay(200); waited += 200 }
            if (timeshift.session !== session || _player !== p) return@launch
            if (!ready()) { bufferFailed(); return@launch }
            p.setMediaSource(localRecordingSource(session.playUri))
            p.prepare()
            p.playWhenReady = true
            shiftPrepared = true
        }
        return true
    }

    /**
     * Left / Right should skip in the buffer: always after a pause; with Rewind Anytime, once
     * you're more than a few seconds behind live (otherwise they keep their usual jobs).
     */
    fun shiftIsBehind(): Boolean {
        if (_ownTimeline.value) {
            val p = _player ?: return false
            if (_state.value.userPaused || !p.isCurrentMediaItemDynamic) return true
            val offset = p.currentLiveOffset
            if (offset == C.TIME_UNSET) return false
            // Past how far behind live it normally plays (so one skip back already counts).
            val target = runCatching {
                p.currentTimeline.getWindow(p.currentMediaItemIndex, androidx.media3.common.Timeline.Window()).liveConfiguration?.targetOffsetMs
            }.getOrNull()?.takeIf { it != C.TIME_UNSET } ?: 10_000L
            return offset > target + OWN_BEHIND_MS
        }
        if (_shiftStartedAt.value == null) return false
        if (!alwaysBuffer || _state.value.userPaused) return true
        val pos = shiftPositionWallMs() ?: return false
        return System.currentTimeMillis() - pos > 20_000
    }

    @Volatile internal var shiftReloads = 0

    internal val _shiftStartedAt = MutableStateFlow<Long?>(null)
    /** Non-null while playing from a pause-and-rewind recording: when the recording started. */
    val shiftStartedAt: StateFlow<Long?> = _shiftStartedAt.asStateFlow()
    internal var shiftPrepared = false
    /** Pause buffer: a start position of 0 that still has to be applied once the buffer's real timeline is in (see onTimelineChanged). */
    @Volatile internal var shiftStartPending = false
    internal var shiftJob: Job? = null

    /** Wall-clock time of what's on screen while playing a recording, or null. */
    fun shiftPositionWallMs(): Long? {
        val start = _shiftStartedAt.value ?: return null
        val p = _player ?: return start
        if (fastLive != null) return start + (fastPausePosition ?: p.currentPosition.coerceAtLeast(0L))
        return start + timeshift.trimmedMs + if (shiftPrepared) p.currentPosition.coerceAtLeast(0) else 0L
    }

    /** Seek thumbnails: the rewind buffer's list of pieces on this box, while playing from it. */
    val shiftPlaylistFile: java.io.File?
        get() {
            if (_shiftStartedAt.value == null || !shiftCanSeek()) return null
            return timeshift.session?.playUri?.path?.let { java.io.File(it) }?.takeIf { it.exists() }
        }

    /** Skipping back and forward works on every recording (TS ones are saved in pieces too now). */
    fun shiftCanSeek(): Boolean = if (fastLive != null) hasFastHistory()
        else (timeshift.session != null && shiftPrepared) || _recordingPlayback.value != null || _ownTimeline.value

    /** Analytics events carry the originating media timeline even when a newer tune uses the same player. */
    internal fun onFastSourceEnded(id: String?) {
        val session = fastLive ?: return
        if (id == null || tuneMediaId != id || fastPausePosition != null) return
        scope.launch {
            // Leave the player's callback batch before preparing a replacement source.
            kotlinx.coroutines.yield()
            if (fastLive === session && timeshift.session === session && tuneMediaId == id && fastPausePosition == null) {
                val p = _player ?: return@launch
                if (fastWasPaused && timeshift.historyAvailable) {
                    fastPausePosition = p.currentPosition.coerceAtLeast(0L)
                    resumeFastLive(session, p)
                } else bufferFailed()
            }
        }
    }

    // ---------------------------------------------------------------- a sports addon game's own timeline

    internal val _ownTimeline = MutableStateFlow(false)
    /**
     * True while a sports addon game is playing whose stream can be paused and skipped through
     * by itself (a replay, or a live stream with its own rewind window). Pause and skipping then
     * work on the stream itself, as in Nuvio's own player, instead of the pause buffer.
     */
    val ownTimeline: StateFlow<Boolean> = _ownTimeline.asStateFlow()

    /** Where the stream is, how long its timeline is, and whether it's live (still growing). */
    data class OwnTimeline(val positionMs: Long, val durationMs: Long, val live: Boolean)

    /** The stream playing now has shown itself as live at some point (a live game, not a replay). */
    @Volatile internal var sawLive = false

    internal val _videoFinished = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** A replay or highlight from Sports played to its end (full screen goes back where it was opened). */
    val videoFinished: kotlinx.coroutines.flow.SharedFlow<Unit> = _videoFinished

    /** The clip [setPictureHidden] paused, by channel key (it plays on when the picture is back). */
    @Volatile internal var pausedWhileHidden: String? = null

    internal val _recordingPlayback = MutableStateFlow<java.io.File?>(null)
    /**
     * Non-null while the channel is playing from its own recording (Record while watching): the
     * recording uses the provider connection, and you watch from it, so one connection does
     * both. Pause and skipping back work as in any recording.
     */
    val recordingPlayback: StateFlow<java.io.File?> = _recordingPlayback.asStateFlow()
    /** True from pressing Record on the channel being watched until its recording starts playing. */
    private val _recordingStarting = MutableStateFlow(false)
    val recordingStarting: StateFlow<Boolean> = _recordingStarting.asStateFlow()

    /** Lets go of the provider connection, so a recording of this channel can use it. */
    suspend fun handOverForRecording() {
        val p = _player ?: return
        pendingProviderTune?.cancel()
        if (fastLive != null || _shiftStartedAt.value != null) stopShift()
        reconnectJob?.cancel()
        retireDirectResponse()
        p.stop()
        timeshift.pendingLiveRelease()?.join()
        directRelease?.join()
    }

    /** The live link the player is using for [channel] (its own link if something else is on). */
    fun liveUrlFor(channel: LiveChannel): String =
        currentUrl?.takeIf { currentChannel?.key == channel.key && _state.value.catchupTitle == null } ?: channel.url

    /** The recording playing as a show of its own ([playSavedRecording]), or null. */
    @Volatile var savedRecordingId: String? = null
        internal set
    /** That recording's playlist of pieces on this box (for its seek thumbnails), or null. */
    @Volatile var savedRecordingPlaylist: java.io.File? = null
        internal set

    /** Reloads of the recording playing ([playSavedRecording]) since it last played smoothly. */
    internal var recordingReloads = 0
    /** Where the recording was at the last stall check, and since when it hasn't moved (-1: not watching). */
    internal var recordingWatchFrom = -1L
    internal var recordingStillSince = 0L
    internal var recordingSmoothSince = 0L

    /** Plays [playlist] (a recording that's still being made), a few seconds behind live. */
    fun playFromRecording(playlist: java.io.File, fromStart: Boolean = false) {
        val p = _player ?: return
        _recordingPlayback.value = playlist
        shiftJob?.cancel()
        if (appInBackground) {
            _recordingStarting.value = false
            resumeAfterBackground = { playFromRecording(playlist, fromStart) }
            return
        }
        _recordingStarting.value = true
        shiftJob = scope.launch {
          try {
            var waited = 0
            // Wait until about 15 s are saved: playing right behind the newest piece stalls
            // whenever a piece comes in late (the freezes while watching a channel you record).
            fun savedSec(): Double = HlsPieces.savedSec(playlist)
            while (waited < 20_000 && !(playlist.exists() && playlist.length() > 0)) { delay(250); waited += 250 }
            while (!fromStart && waited < 20_000 && savedSec() < 15.0) { delay(250); waited += 250 }
            if (_recordingPlayback.value != playlist) return@launch
            if (!playlist.exists()) {
                // Nothing came in: back to the live stream.
                _recordingPlayback.value = null
                currentUrl = null
                resumeAfterRecordingFailure()
                return@launch
            }
            if (appInBackground) {
                resumeAfterBackground = { playFromRecording(playlist, fromStart) }
                return@launch
            }
            p.setMediaSource(localRecordingSource(android.net.Uri.fromFile(playlist), 15_000))
            p.prepare()
            p.playWhenReady = true
            if (fromStart) {
                // A growing playlist opens near its newest piece: once it's ready, go back to the start.
                var ready = 0
                while (ready < 8_000 && p.playbackState != androidx.media3.common.Player.STATE_READY) { delay(100); ready += 100 }
                if (_recordingPlayback.value == playlist) p.seekTo(0L)
            }
          } finally {
            _recordingStarting.value = false
          }
        }
    }

    /** A failed commit must not restart sound after the app was backgrounded during IO. */
    fun resumeAfterRecordingFailure() {
        if (appInBackground) resumeAfterBackground = { retry() } else retry()
    }

    /**
     * Pause on a live channel without catch-up: record it from here (pause and rewind live TV),
     * so play carries on from this moment. Falls back to a plain pause if recording isn't
     * possible (turned off, not enough storage, encrypted stream).
     */
    fun pauseLive() {
        val p = _player ?: return
        if (fastLive != null) { pauseFastLive(p); return }
        if (_recordingPlayback.value != null) { com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Pause buffer: paused a saved recording"); p.pause(); return }
        val ch = currentChannel
        if (_shiftStartedAt.value != null) { com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Pause buffer: paused again inside the buffer"); p.pause(); return }
        // Short on space: a shorter buffer rather than none (0: not even a minute fits).
        val fitMinutes = if (timeshiftEnabled) timeshift.minutesThatFit(timeshiftMinutes) else 0
        if (ch == null || _state.value.catchupTitle != null || stalkerMimeType == StalkerMimeProbe.DASH || !timeshiftEnabled || fitMinutes < 1) {
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Pause buffer: plain pause, no recording (channel=${ch != null}, catchup=${_state.value.catchupTitle != null}, setting on=$timeshiftEnabled, room for ${fitMinutes} min)")
            if (ch != null && _state.value.catchupTitle == null && timeshiftEnabled && fitMinutes < 1) noRoomNotice()
            plainPausedLive = _state.value.catchupTitle == null
            p.pause(); return
        }
        if (fitMinutes < timeshiftMinutes) com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Pause buffer: room for $fitMinutes of $timeshiftMinutes min; using $fitMinutes")
        com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Pause buffer: pausing; recording started")
        val url = currentUrl ?: ch.url
        p.pause()
        // HLS: save from where you paused (how far behind live the player was), in the language
        // you're listening to if the sound comes separately.
        val behindLive = runCatching { p.currentLiveOffset }.getOrNull()?.takeIf { it != C.TIME_UNSET && it > 0 }
        val audioLanguage = runCatching {
            p.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
                ?.let { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it).language } }
        }.getOrNull()
        // HLS: saved in the quality being watched, so it keeps up as well as playing did.
        val watching = runCatching { p.videoFormat }.getOrNull()?.let { f ->
            HlsPieces.Watching(bitrate = f.bitrate.coerceAtLeast(0), height = f.height.coerceAtLeast(0))
        }?.takeIf { it.bitrate > 0 || it.height > 0 }
        p.stop() // hand the provider connection over to the recording
        val session = timeshift.start(url, ch.headers, fitMinutes, leadMs = behindLive, audioLanguage = audioLanguage, watching = watching, refreshStream = bufferResolver(ch), policy = stalkerMediaPolicy, mimeType = stalkerMimeType)
        if (session == null) {
            // Couldn't record: back to the live stream, paused.
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Pause buffer: couldn't start recording (no room, or provider refused); paused live instead")
            p.setMediaSource(buildMediaSource(url, ch.headers, isLive = true)); p.prepare(); p.playWhenReady = false
            plainPausedLive = true
            return
        }
        shiftPrepared = false
        _shiftStartedAt.value = session.startedAtMs
        reconnectJob?.cancel()
    }

    /** Live paused without the pause buffer (no room, setting off, couldn't record). */
    @Volatile internal var plainPausedLive = false
    @Volatile internal var noRoomNoticeAt = 0L

    /**
     * A local recording (a playlist of pieces) to play. Played at normal speed throughout: as a
     * growing "live" playlist the player would otherwise speed up a little to catch up with the
     * end of it, creeping towards live.
     */
    internal fun localRecordingSource(uri: android.net.Uri, offsetMs: Long = LOCAL_LIVE_OFFSET_MS): androidx.media3.exoplayer.source.MediaSource {
        adaptiveBuffer.sourceChanged()
        val playUri = com.nuvio.tv.livetv.record.NetworkFolderStore.playUriFor(uri) ?: uri
        val generatedTs = uri.scheme == "file" && playUri == uri &&
            listOfNotNull(timeshift.session, replayCache.session).any {
                it.kind == LiveTvTimeshift.Kind.TS && it.playUri == uri
            }
        val item = MediaItem.Builder()
            // A network folder recording's pieces leave this box once copied: played through the
            // recordings server, which fetches those from the network folder.
            .setUri(playUri)
            .setMimeType(MimeTypes.APPLICATION_M3U8)
            .setLiveConfiguration(
                // "Live" here means a few seconds behind the newest piece (not 3 target lengths).
                MediaItem.LiveConfiguration.Builder().setMinPlaybackSpeed(1f).setMaxPlaybackSpeed(1f)
                    .setTargetOffsetMs(offsetMs).build()
            )
            .build()
        // Closed captions are inside the recorded video too: look for them as for the live stream
        // (without this, full screen with Rewind Anytime lost the captions).
        return androidx.media3.exoplayer.hls.HlsMediaSource.Factory(androidx.media3.datasource.DefaultDataSource.Factory(context))
            .apply { if (generatedTs) setPlaylistTrackerFactory(LocalTsPlaylistTracker.FACTORY) }
            .setExtractorFactory(
                LiveCaptions.Hls(
                    androidx.media3.exoplayer.hls.DefaultHlsExtractorFactory(
                        androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES,
                        /* exposeCea608WhenMissingDeclarations = */ true
                    )
                )
            )
            .createMediaSource(item)
            .let(::withAudioSync)
    }

    /** Skip back or forward in the recording. */
    fun shiftSeekBy(deltaMs: Long) {
        val p = _player ?: return
        if (!shiftCanSeek()) return
        fastLive?.let { session ->
            val position = fastPausePosition ?: p.currentPosition
            if (deltaMs < 0 || fastPausePosition != null) {
                shiftJob?.cancel()
                playFastHistory(session, (position + deltaMs).coerceAtMost(timeshift.savedMs - HISTORY_RESUME_LEAD_MS), p.playWhenReady)
            }
            return
        }
        val max = if (p.duration > 0) p.duration - 3_000 else p.currentPosition
        p.seekTo((p.currentPosition + deltaMs).coerceIn(0L, max.coerceAtLeast(0L)))
    }

    /** Go live: drop the recording and play the channel live again. */
    fun goLive() {
        fastLive?.let { session ->
            val p = _player ?: return
            val livePosition = (timeshift.savedMs - LOCAL_LIVE_OFFSET_MS).coerceAtLeast(0L)
            if (fastWasPaused && hasFastHistory() && livePosition > (fastPausePosition ?: p.currentPosition)) {
                shiftJob?.cancel()
                playFastHistory(session, livePosition, true)
            } else if (fastPausePosition != null || p.playerError != null) resumeFastLive(session, p)
            else p.play()
            return
        }
        // A sports addon game's own rewind window: back to its newest part.
        if (_ownTimeline.value) { _player?.seekToDefaultPosition(); _player?.play(); return }
        // Rewind anytime: back to the newest part of the buffer (it keeps your rewind history).
        if (alwaysBuffer && _shiftStartedAt.value != null && shiftPrepared) {
            _player?.seekToDefaultPosition(); _player?.play(); return
        }
        // Watching from a recording of this channel: jump to its newest part (live, a few
        // seconds behind), keeping the one connection the recording uses.
        if (_recordingPlayback.value != null) { _player?.seekToDefaultPosition(); _player?.play(); return }
        val ch = currentChannel
        val url = currentUrl
        stopShift()
        if (ch != null) {
            currentUrl = null
            play(ch, overrideUrl = url.takeIf { it != ch.url })
        }
    }

    /** The channel the player is on (as it was when playback started). */
    val playingChannel: LiveChannel? get() = currentChannel
    /** Source identity before resolving any temporary link, when playing a live channel. */
    internal val sportsProbeChannel: LiveChannel?
        get() {
            if (_state.value.catchupTitle != null || savedRecordingId != null || savedRecordingPlaylist != null ||
                _recordingPlayback.value != null || replayLocal) return null
            val channel = currentChannel ?: return null
            if (channel.sourceId == com.nuvio.tv.livetv.sports.SportsVideos.SOURCE_ID) return null
            return activeAddonChannel?.takeIf { it.key == channel.key } ?: channel
        }
    internal var currentUrl: String? = null
    /** The link playing now (a backup or catch-up link when one is in use), or null. */
    val playingUrl: String? get() = currentUrl
    /** Profile and channel offered by the Guide for the next trip to Modern Home. */
    internal var guidePreview: Pair<Int, String>? = null
    /** How many screens hold the player. A second one attaching tells the small window its picture is taken over. */
    internal val attachments = MutableStateFlow(0)
    internal var attachCount: Int
        get() = attachments.value
        set(value) { attachments.value = value }
    internal var releaseJob: Job? = null
    internal var reconnectJob: Job? = null
    var autoReconnect: Boolean = true

    /**
     * Audio passthrough. Off: Dolby / DTS audio is decoded by the app and sent as plain PCM,
     * which is far more robust with Alexa Home Theater / Echo speakers on Fire TV. Changing it
     * rebuilds the player (and carries on with the same channel).
     */
    /**
     * The video's frame rate as measured from the frames themselves (for Match Frame Rate).
     * Many live streams don't state their frame rate, so the player's own value is often
     * missing and the display was never switched.
     */
    internal val frameRateEstimator = LiveFrameRateEstimator()
    val measuredFps: Float get() = frameRateEstimator.framesPerSecond
    internal val frameListener = androidx.media3.exoplayer.video.VideoFrameMetadataListener { presentationTimeUs, _, _, _ ->
        frameRateEstimator.onFrame(presentationTimeUs)
    }

    /** Live TV buffer size ("none", "small", "normal", "large", "xlarge"); changing it rebuilds the player. */
    var bufferSize: String = "normal"
        set(value) {
            if (field == value) return
            field = value
            val p = _player ?: return
            val ch = currentChannel
            val url = currentUrl
            val title = _state.value.catchupTitle
            val providerRef = activeStalkerRef
            val wasPlaying = p.playWhenReady
            release()
            if (ch != null && wasPlaying) play(ch, overrideUrl = url.takeIf { it != ch.url }, catchupTitle = title, stalkerStream = providerRef)
        }

    var audioPassthrough: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            val p = _player ?: return
            val ch = currentChannel
            val url = currentUrl
            val title = _state.value.catchupTitle
            val providerRef = activeStalkerRef
            val wasPlaying = p.playWhenReady
            release()
            if (ch != null && wasPlaying) play(ch, overrideUrl = url.takeIf { it != ch.url }, catchupTitle = title, stalkerStream = providerRef)
        }

    @Volatile private var watchingFullscreen = false

    fun attach(): ExoPlayer {
        releaseJob?.cancel()
        attachCount++
        if (!watchingFullscreen) { watchingFullscreen = true; watchFullscreen() }
        return _player ?: buildPlayer().also { _player = it; adaptiveBuffer.attach(it); installMediaSession(it) }
    }

    // Live player handoff contributed by ghbarker (2026) for Nuvio + IPTV.
    /** Only a live, unchanged provider request can be shared with a validated pane. */
    internal fun canShareLivePlayer(key: String, requested: LiveChannel? = null): Boolean {
        val ch = activeAddonChannel ?: currentChannel ?: return false
        val p = _player ?: return false
        if (ChannelPlacement.baseKeyOf(ch.key) != key || savedRecordingId != null ||
            _recordingPlayback.value != null || _state.value.catchupTitle != null || _state.value.error != null ||
            pendingProviderTune?.isActive == true || currentUrl == null || p.playerError != null ||
            (p.playbackState != Player.STATE_READY && p.playbackState != Player.STATE_BUFFERING)
        ) return false
        return requested == null || (ch.sourceId == requested.sourceId && ch.url == requested.url &&
            ch.drm == requested.drm && ch.stalkerRef == requested.stalkerRef &&
            (ch.stalkerRef != null || ch.headers == requested.headers))
    }

    /** A custom group can have its own display key. The Guide will ask for the base key. */
    internal fun resumeSharedChannel(channel: LiveChannel): Boolean {
        if (!canShareLivePlayer(channel.key, channel)) return false
        if (currentChannel?.key != channel.key) {
            currentChannel = currentChannel?.copy(key = channel.key)
            activeAddonChannel = activeAddonChannel?.copy(key = channel.key)
            _state.value = _state.value.copy(channelKey = channel.key)
        }
        setPaneBudget(0)
        return true
    }

    internal fun setPaneBudget(bytes: Int) {
        adaptiveBuffer.paneBytes = bytes
        adaptiveBuffer.enabled = bytes == 0 && adaptiveLiveBufferEnabled
    }

    internal fun paneHandoff(channel: LiveChannel, mime: String?): DirectTsHandoff? =
        if (com.nuvio.tv.BuildConfig.FAST_TS_REWIND && fastTsCandidate(channel, channel.url, mime))
            DirectTsHandoff(scope) else null

    /** Releases the player shortly after the last screen detaches (lets route changes hand it over). */
    fun detach() {
        attachCount = (attachCount - 1).coerceAtLeast(0)
        if (attachCount == 0) {
            releaseJob?.cancel()
            releaseJob = scope.launch {
                delay(600)
                if (attachCount == 0) release()
            }
        }
    }

    /** Other links to try, in turn, if the current one can't be played (catch-up variants). */
    internal val fallbackUrls = ArrayDeque<String>()
    /** The catch-up now playing has actually started (pictures moving), at least once. */
    @Volatile internal var archiveStarted = false

    // ---------------------------------------------------------------- list channels

    internal var listJob: kotlinx.coroutines.Job? = null
    /** The link of the list channel being played, or null when something else is. */
    @Volatile internal var listChannelUrl: String? = null

    fun play(
        channel: LiveChannel,
        overrideUrl: String? = null,
        catchupTitle: String? = null,
        fallback: String? = null,
        fallbacks: List<String> = emptyList(),
        catchupStartMs: Long? = null,
        catchupLeadMs: Long = 0L,
        catchupPrimaryUrl: String? = null,
        catchupExpectWallMs: Long? = null,
        stalkerStream: StalkerStreamRef? = null,
        reconnectAttempt: Int = 0,
        /** The caller sets the player's source itself right after (a recording from Recordings). */
        sourceLater: Boolean = false,
        startFullscreen: Boolean = false,
    ) {
        // A list channel's link is not a stream: find what is on now, then play that (see playListChannel).
        val isListChannel = channel.url.startsWith(com.nuvio.tv.livetv.lists.LIST_CHANNEL_SCHEME)
        if (isListChannel && overrideUrl == null) { playListChannel(channel); return }
        if (!isListChannel) stopListChannel()
        pendingProviderTune?.cancel()
        pendingProviderTune = null
        if (catchupTitle == null && !sourceLater && (currentChannel?.key != channel.key ||
                currentUrl != (overrideUrl ?: channel.url))) {
            com.nuvio.tv.livetv.data.BackgroundWork.protectLiveTune()
        }
        if (currentChannel?.key != channel.key) {
            if (!switchingToBackup) {
                triedBackups.clear()
                triedBackupUrls.clear()
            }
            adaptiveBuffer.sourceChanged(newChannel = true)
        }
        if (stalkerStream == null && overrideUrl == null && catchupTitle == null && channel.stalkerRef != null &&
            currentChannel?.key == channel.key && activeStalkerRef == channel.stalkerRef && _state.value.error == null &&
            (stalkerResolveJob?.isActive == true || _player?.playbackState?.let { it != Player.STATE_IDLE } == true)
        ) {
            if (stalkerResolveJob?.isActive != true && _player?.isPlaying == false) _player?.play()
            return
        }
        // An add-on channel: its link is asked from the add-on first (the next one on a retry).
        if (com.nuvio.tv.livetv.data.AddonChannels.isRef(channel.url) && overrideUrl == null && catchupTitle == null && stalkerStream == null) {
            if (currentChannel?.key == channel.key && activeAddonChannel?.key == channel.key && _state.value.error == null &&
                reconnectAttempt == 0 &&
                (stalkerResolveJob?.isActive == true || _player?.playbackState?.let { it != Player.STATE_IDLE } == true)
            ) {
                if (stalkerResolveJob?.isActive != true && _player?.isPlaying == false) _player?.play()
                return
            }
            playAddon(channel, fallback, fallbacks, reconnectAttempt, sourceLater, startFullscreen)
            return
        }
        activeAddonChannel = null
        val previousChannelKey = currentChannel?.key
        val ref = stalkerStream ?: when {
            catchupTitle == null && overrideUrl?.startsWith("file:") != true && overrideUrl?.contains("127.0.0.1") != true -> channel.stalkerRef
            catchupTitle != null && channel.key == currentChannel?.key && overrideUrl == currentUrl -> activeStalkerRef
            else -> null
        }
        stalkerResolveJob?.cancel()
        val generation = ++stalkerGeneration
        activeStalkerRef = ref
        stalkerMediaPolicy?.retire()
        stalkerMediaPolicy = null
        stalkerMimeType = null
        if (ref == null) {
            playResolved(channel, overrideUrl, catchupTitle, fallback, fallbacks, catchupStartMs,
                catchupLeadMs, catchupPrimaryUrl, catchupExpectWallMs, sourceLater = sourceLater,
                startFullscreen = startFullscreen)
            return
        }
        // Let go of the previous provider connection while the new temporary link is obtained.
        reconnectJob?.cancel()
        stopReplayCache()
        stopShift()
        _player?.stop()
        currentChannel = channel
        currentUrl = null
        _state.value = LivePlaybackState(channelKey = channel.key, isBuffering = true, catchupTitle = catchupTitle)
            .copy(reconnectAttempt = reconnectAttempt)
        stalkerResolveJob = scope.launch {
            try {
                val resolved = stalker.prepare(channel.sourceId, ref)
                if (generation != stalkerGeneration) { resolved.policy.retire(); return@launch }
                stalkerMediaPolicy = resolved.policy
                stalkerMimeType = resolved.mimeType
                playResolved(channel.copy(headers = resolved.headers), resolved.url, catchupTitle,
                    fallback = fallback, fallbacks = fallbacks,
                    catchupStartMs = catchupStartMs, catchupLeadMs = catchupLeadMs,
                    catchupPrimaryUrl = catchupPrimaryUrl, catchupExpectWallMs = catchupExpectWallMs,
                    previousChannelKey = previousChannelKey, reconnectAttempt = reconnectAttempt,
                    startFullscreen = startFullscreen)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (generation != stalkerGeneration) return@launch
                scheduleReconnect(StalkerGateway.failureMessageRes(failure).resolve(context))
            }
        }
    }

    /**
     * Catch-up just started: begin at the start of what we asked for. Some providers send a
     * show that's still airing as a growing "live" stream, and the player starts those at the
     * live edge (so "Watch from start" landed near now, and you had to rewind by hand).
     */
    @Volatile internal var archiveStartPending = false

    /** The real time the replay should start at, when known. */
    @Volatile internal var archiveStartWallMs: Long? = null

    /** The time the catch-up link asked for, to compare with the stream's own clock; null = no check. */
    @Volatile internal var archiveExpectWallMs: Long? = null
    internal var wrongShowSkips = 0
    internal var wallCheckedFor: String? = null

    /**
     * The provider sent its live stream with a long rewind window instead of the show itself:
     * positions are then worked out from the stream's own clock (see [archiveOffsetMs]).
     */
    @Volatile var archiveWallMapped = false
        internal set

    fun stop() {
        retireDirectResponse()
        pendingProviderTune?.cancel()
        pendingProviderTune = null
        tuneReport.clear()
        tuneMediaId = null
        adaptiveBuffer.sourceChanged(newChannel = true)
        stalkerMediaPolicy?.retire()
        stalkerMediaPolicy = null
        stalkerMimeType = null
        stalkerResolveJob?.cancel()
        stalkerGeneration++
        activeStalkerRef = null
        activeAddonChannel = null
        savedRecordingId = null
        savedRecordingPlaylist = null
        clearStarting()
        reconnectJob?.cancel()
        stopReplayCache()
        // A pause buffer lets go of its provider connection too (a recording you're watching
        // from carries on; only watching it stops).
        if (_shiftStartedAt.value != null || timeshift.session != null) stopShift()
        if (_recordingPlayback.value != null) { _recordingPlayback.value = null; shiftJob?.cancel() }
        _player?.stop()
        _player?.clearMediaItems()
        guidePreview = null
        currentChannel = null
        LiveWatching.sourceId = null
        currentUrl = null
        _ownTimeline.value = false
        sawLive = false
        _state.value = LivePlaybackState()
    }

    // ---------------------------------------------------------------- stall watchdog

    /**
     * Some streams stop sending pictures without ever reporting an error (the provider keeps
     * the connection open, or a live HLS list stops updating), leaving "Loading…" on screen
     * forever. If playback makes no progress for [STALL_MS], reload the stream, the same as
     * switching away and back.
     */
    internal var stallJob: Job? = null
    internal var lastPosition = -1L
    internal var lastProgressAt = 0L
    /** How much was loaded at the last check (to tell "slow to start" from "nothing coming in"). */
    internal var lastBuffered = -1L

    internal fun checkStall() {
        val p = _player ?: return
        if (savedRecordingId != null) {
            lastProgressAt = android.os.SystemClock.elapsedRealtime()
            checkRecordingStall(p, lastProgressAt)
            return
        }
        if (fastLive == null && timeshift.session?.liveTs != null && !timeshift.historyAvailable && p.playWhenReady) {
            bufferFailed()
            return
        }
        if (fastLive != null && !timeshift.historyAvailable) _shiftStartedAt.value = null
        if ((_shiftStartedAt.value != null && fastLive == null) || _recordingPlayback.value != null) {
            lastProgressAt = android.os.SystemClock.elapsedRealtime(); return
        }
        val now = android.os.SystemClock.elapsedRealtime()
        val ch = currentChannel
        // Paused, in the background, nothing playing, or already showing an error: not a stall.
        if (ch == null || !p.playWhenReady || pausedForBackground || _state.value.error != null ||
            p.playbackState == Player.STATE_IDLE || p.playbackState == Player.STATE_ENDED
        ) {
            lastProgressAt = now
            lastPosition = p.currentPosition
            return
        }
        val pos = p.currentPosition
        val moving = p.playbackState == Player.STATE_READY && p.isPlaying && pos != lastPosition
        lastPosition = pos
        // Still loading, with more of the stream arriving since the last check.
        val buffered = p.bufferedPosition
        val stillLoading = p.playbackState == Player.STATE_BUFFERING && lastBuffered >= 0 && buffered > lastBuffered
        lastBuffered = buffered
        if (moving) {
            lastProgressAt = now
            if (_state.value.catchupTitle != null) { archiveStarted = true; catchupRestarts = 0 }
            return
        }
        // A Dispatcharr channel that's slow to load but still coming in gets extra time before
        // it's reloaded: a reload drops the connection, and Dispatcharr can then move to the
        // channel's next, lower-quality stream. Other channels reload on time, as before.
        if (stillLoading && slowStarter() && now - lastProgressAt < STALL_MS + SLOW_START_EXTRA_MS) return
        if (now - lastProgressAt < STALL_MS || !autoReconnect) return
        lastProgressAt = now
        if (fastLive != null) { bufferFailed(); return }
        val archive = _state.value.catchupTitle != null
        // A catch-up that never started (stuck on "Loading…" with no error): some panels answer
        // a form of catch-up link they don't really support with an empty stream instead of an
        // error, so the other link forms were never tried. Move on to the next one; when none
        // are left, say so instead of loading forever.
        if (archive && !archiveStarted) {
            val fb = fallbackUrls.removeFirstOrNull()
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
                "Catch-up didn't start on ${ch.name} (nothing came in)" + (fb?.let { "; trying ${redact(it)}" } ?: "")
            )
            p.stop()
            if (fb != null) {
                val wasHls = currentUrl?.substringBefore('?')?.let { it.contains("/timeshift/") && it.endsWith(".m3u8", true) } == true
                val toTs = fb.substringBefore('?').let { it.contains("/timeshift/") && it.endsWith(".ts", true) }
                hlsCatchupFailedOn = if (wasHls && toTs) ch.sourceId else null
                currentUrl = fb
                // A TS replay: saved while it plays, like one that started as TS.
                if (saveFallback(ch, fb)) return
                archiveStartPending = true
                p.setMediaSource(buildMediaSource(fb, ch.headers, isLive = false))
                p.prepare()
                p.playWhenReady = true
            } else {
                scheduleReconnect("Catch-up didn't start: the provider sent nothing for this show")
            }
            return
        }
        // A replay played straight from the provider froze (often after a skip inside it, which
        // some providers can't do): reloading the same link just froze again every 16 s. Ask the
        // provider for the replay again from where it stopped; after 3 tries in a row, say so.
        // The saved copy of a replay counts too: it ends where the provider's replay ended (the
        // moment it was asked for), and reloading the provider link then restarted the show from
        // its start. Recordings from Recordings are not replays asked of the provider.
        if (archive && (!replayLocal || savedRecordingId == null) && onCatchupStalled != null) {
            if (catchupRestarts >= 3) {
                com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Catch-up on ${ch.name} kept freezing; stopped after 3 tries")
                catchupRestarts = 0
                p.stop()
                _state.value = _state.value.copy(error = text(R.string.iptv_player_err_catchup_stopped), isBuffering = false)
                return
            }
            catchupRestarts++
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Catch-up on ${ch.name} froze; asking the provider again from this point (try $catchupRestarts)")
            // Stopped first, so asking again for the same link (a freeze in the replay's first
            // minute) really reloads it; the position is kept.
            p.stop()
            if (onCatchupStalled?.invoke() == true) return
        }
        Log.w(TAG, "Stream stalled on ${ch.name}; reloading")
        val tuneStarted = _state.value.hasRenderedVideoFrame || videoTrackAbsent(p)
        if (!archive && !tuneStarted) neverStartedCount++
        // After two stalls, try another feed. Sports can look for the same game first.
        // Dispatcharr gets to handle post-start stalls within its own stream pool.
        if (!archive && tuneStarted) {
            recentStalls.addLast(now)
            while (recentStalls.isNotEmpty() && now - recentStalls.first() > FREEZE_WINDOW_MS) recentStalls.removeFirst()
        }
        if (!archive && ((!tuneStarted && neverStartedCount >= 2) || (tuneStarted && recentStalls.size >= 2)) &&
            tryChannelBackup(
                ch,
                if (!tuneStarted) "never started" else "kept freezing",
                allowStationBackup = !tuneStarted || (!slowStarter() && !playingClip()),
            )
        ) return
        com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
            "Channel ${ch.name} " + (if (!tuneStarted) "never started (nothing came in for ${STALL_MS / 1000}s)" else "stalled") +
                "; reloading · ${redact(currentUrl ?: ch.url)}"
        )
        val url = currentUrl ?: ch.url
        val resumeAt = if (archive) pos else ownReplayResumeAt(p)
        if (activeStalkerRef != null) {
            restartStalker(resumeAt)
            return
        }
        p.stop()
        archiveStartPending = false
        p.setMediaSource(buildMediaSource(url, ch.headers, isLive = !archive))
        p.prepare()
        if (resumeAt > 0) p.seekTo(resumeAt)
        p.playWhenReady = true
    }

    fun retry() {
        if (savedRecordingId != null) {
            recordingReloads = 0
            reloadSavedRecording(_player?.currentPosition?.coerceAtLeast(0L) ?: 0L)
            return
        }
        val ch = currentChannel ?: return
        if (activeStalkerRef != null) { restartStalker(); return }
        val addon = activeAddonChannel?.takeIf { it.key == ch.key && _state.value.catchupTitle == null }
        if (addon != null) {
            com.nuvio.tv.livetv.data.AddonChannels.forget(addon)
            playAddon(addon, fallback = null, fallbacks = emptyList(), reconnectAttempt = 0, sourceLater = false)
            return
        }
        val url = currentUrl
        currentUrl = null
        play(ch, url, _state.value.catchupTitle)
    }

    internal var pausedForBackground = false
    internal var appInBackground = false

    private var backgroundJob: Job? = null
    /** Set when the channel's connection was let go in the background: how to pick it up again. */
    internal var resumeAfterBackground: (() -> Unit)? = null

    /**
     * The app left the screen (Home button, another app): stop the sound straight away, and
     * a few seconds later let go of the provider connection (and any pause buffer), so the line
     * is free for another device. A quick overlay (a voice search, a system message) doesn't
     * drop the channel; going to the launcher does. Scheduled recordings carry on.
     */
    fun onAppBackground() {
        appInBackground = true
        adaptiveBuffer.setForeground(false)
        val p = _player ?: return
        if (p.playWhenReady) {
            pausedForBackground = true
            p.pause()
        }
        backgroundJob?.cancel()
        backgroundJob = scope.launch {
            delay(5_000)
            disconnectForBackground()
        }
    }

    /** Back in the app: carry on, jumping to the live edge for live channels. */
    fun onAppForeground() {
        appInBackground = false
        adaptiveBuffer.setForeground(true)
        backgroundJob?.cancel()
        backgroundJob = null
        resumeAfterBackground?.let { r ->
            resumeAfterBackground = null
            pausedForBackground = false
            r()
            return
        }
        if (!pausedForBackground) return
        pausedForBackground = false
        val p = _player ?: return
        if (_state.value.catchupTitle == null && p.isCurrentMediaItemLive) p.seekToDefaultPosition()
        p.play()
    }

    fun togglePause() {
        val p = _player ?: return
        fastLive?.let { session ->
            if ((p.playWhenReady && fastPausePosition == null) || shiftJob?.isActive == true) pauseFastLive(p)
            else resumeFastLive(session, p)
            return
        }
        when {
            _shiftStartedAt.value != null -> if (p.isPlaying) p.pause() else resumeShift()
            _recordingPlayback.value != null -> if (p.isPlaying) p.pause() else p.play()
            // A sports addon game: the stream itself pauses (no pause buffer needed).
            _ownTimeline.value -> p.playWhenReady = !p.playWhenReady
            p.isPlaying && _state.value.catchupTitle == null -> pauseLive()
            p.isPlaying -> p.pause()
            else -> resumePlain(p)
        }
    }

    /** Explicit remote Play/Pause follows intent even while the decoder is buffering. */
    fun setPaused(paused: Boolean) {
        val p = _player ?: return
        if (p.playWhenReady == !paused) return
        if (paused) {
            if (_shiftStartedAt.value != null || _recordingPlayback.value != null ||
                _ownTimeline.value || _state.value.catchupTitle != null) p.pause()
            else pauseLive()
        } else {
            if (_shiftStartedAt.value != null) resumeShift() else resumePlain(p)
        }
    }

    /** Settings: captions on automatically when a channel has them. */
    var captionsByDefault: Boolean = false
    /** Captions were already switched on (or you chose) for the channel now playing. */
    internal var captionsHandled = false

    /** Saved caption choices: channel key -> "off" / "on|cc" / "on|sub|label" (kept up to date by Live TV). */
    var channelCaptions: Map<String, String> = emptyMap()
    /** Called when you switch captions on or off, to remember it for that channel. */
    var onCaptionsChosen: ((channelKey: String, captions: String) -> Unit)? = null

    internal var captionWatch: Job? = null

    /** Saved audio choices: channel key -> "language|label|channels" (kept up to date by Live TV). */
    var channelAudio: Map<String, String> = emptyMap()
    /** Called when you pick an audio track, to remember it for that channel. */
    var onAudioChosen: ((channelKey: String, audio: String) -> Unit)? = null
    internal var audioHandled = false
    internal var audioPrefPending = true

    internal val decoderFallback = LiveTvDecoderFallback()

    /**
     * Moving the picture between the guide preview and full screen gives the player a new
     * screen to draw on. On some TV chips the video then freezes (sound keeps going) or never
     * starts. After each move, if no picture appears within a couple of seconds, quietly
     * restart the stream on the new screen (what "Reload stream" did by hand).
     */
    @Volatile internal var awaitingFrame = false
    private var frameJob: Job? = null

    fun onSurfaceAttached() {
        val p = _player ?: return
        awaitingFrame = true
        frameJob?.cancel()
        frameJob = scope.launch {
            // Sound playing but no picture: frozen video. A channel that's simply still loading
            // gets longer before we step in (it may just be slow to start).
            delay(FRAME_TIMEOUT_MS)
            // Dispatcharr, 4K/HDR: the picture takes longer to appear after the sound.
            if (stuck(p, requireReady = true) && slowStarter() && (p.videoFormat?.height ?: 0) > 1080) delay(BIG_PICTURE_EXTRA_MS)
            if (!stuck(p, requireReady = true)) {
                val bufferedBefore = p.bufferedPosition
                delay(LOADING_AFTER_MOVE_MS - FRAME_TIMEOUT_MS)
                if (!stuck(p, requireReady = false)) return@launch
                // Dispatcharr, still loading but the stream keeps coming in: just slow to start
                // (it buffers first), not stuck. Restarting would drop the connection, and
                // Dispatcharr may then hand over the channel's next, lower-quality stream. The
                // stall check still steps in if it never gets going. Everything else restarts
                // straight away, as before.
                if (slowStarter() && p.playbackState == Player.STATE_BUFFERING && p.bufferedPosition > bufferedBefore) return@launch
            }
            Log.w(TAG, "No picture after moving the video; restarting the stream")
            restartOnNewScreen(p)
        }
    }

    internal var motionJob: Job? = null

    internal val listener = playerListener() // In LiveTvPlaybackListener.kt

    /**
     * Catch-up from a whole-minute link: how far into the replay the point asked for is (up to
     * a minute). Skipped as soon as the replay has that much in; if it can't be (a stream with no
     * length, or one that only grows as it plays), the replay simply plays from the minute and
     * the seek bar already shows that time.
     */
    @Volatile internal var leadSeekMs = 0L
    /** When to stop waiting for room to skip [leadSeekMs] (0: the replay hasn't answered yet). */
    @Volatile internal var leadSeekUntil = 0L
    /** The first link built for the catch-up playing (see [onCatchupLinkWorked]). */
    @Volatile internal var catchupPrimary: String? = null
    @Volatile internal var catchupAskedAt = 0L
    @Volatile internal var catchupLinkReported = false
    /** Called with the playlist id and the kind of catch-up link that played there. */
    var onCatchupLinkWorked: ((String, String) -> Unit)? = null

    /** Catch-up asked again in a row after freezing (see [checkStall]); back to 0 once it plays. */
    @Volatile private var catchupRestarts = 0
    /** A replay from the provider froze: ask for it again from where it stopped (true if done). */
    var onCatchupStalled: (() -> Boolean)? = null

    /** Seek thumbnails: the list of pieces of the catch-up being saved on this box (null if none). */
    val replayPlaylistFile: java.io.File?
        get() = if (replayLocal && savedRecordingId == null) replayCache.session?.playUri?.path?.let { java.io.File(it) } else null

    /** Seek thumbnails: what the provider needs on each stream request (Stalker portals). */
    val thumbnailPolicy: StalkerMediaPolicy? get() = stalkerMediaPolicy

    /** A provider's HLS catch-up just failed and its TS link is being tried (playlist id). */
    @Volatile internal var hlsCatchupFailedOn: String? = null
    /** Called with the playlist id (and the show) when that provider's catch-up works as TS but not HLS. */
    var onCatchupHlsUnsupported: ((String, String?) -> Unit)? = null
    /** Called with the playlist id when that provider's catch-up plays as HLS. */
    var onCatchupHlsWorks: ((String) -> Unit)? = null

    /** Live channels whose HLS playlist couldn't be read: played as TS instead (shared with Multiview). */
    internal var hlsFallback: LiveStreamFormats.HlsFallback? = null
    /** Live channels whose link looks like HLS but sends plain TS: read as TS (shared with Multiview). */

    internal val startGuard by lazy { context.getSharedPreferences("livetv_start_guard", Context.MODE_PRIVATE) }

    /** The channel that was starting when the app last closed unexpectedly (read once, at start-up). */
    val crashedWhileStarting: String? by lazy {
        val key = startGuard.getString("starting", null)
        val at = startGuard.getLong("at", 0L)
        startGuard.edit().clear().apply()
        key?.takeIf { System.currentTimeMillis() - at < 6 * 60 * 60 * 1000L }
    }

    /** Format tried for a link that doesn't say what it is (after "container unsupported"). */
    @Volatile internal var forcedMime: String? = null
    @Volatile internal var formatGuess = 0

    /**
     * A live channel needs a backup. Returns true when Live TV switched to another copy.
     */
    var onLiveFailure: ((channelKey: String, canTry: (LiveChannel) -> Boolean) -> Boolean)? = null

    /** Playlist ids served by Dispatcharr (see [com.nuvio.tv.livetv.model.PlaylistSource.isDispatcharr]). */
    var dispatcharrSources: () -> Set<String> = { emptySet() }

    /**
     * Sports: the next channel showing the same live game, when [failedKey] won't play or keeps
     * freezing. The resolver skips channels that have already been tried. Null when it isn't a live game's channel,
     * when none are left, or when "Switch to a backup channel" is off. Asked before [onLiveFailure].
     */
    var gameFailover: ((failedKey: String, canTry: (LiveChannel) -> Boolean) -> LiveChannel?)? = null
    /** Called after automatic playback has accepted a different channel. */
    internal var onBackupSwitched: ((LiveChannel) -> Unit)? = null
    internal val triedBackups = HashSet<String>()
    internal val triedBackupUrls = HashSet<String>()
    private var switchingToBackup = false
    /** When the channel playing froze recently (not counting it never starting). */
    internal val recentStalls = ArrayDeque<Long>()

    internal fun tryChannelBackup(ch: LiveChannel, why: String, allowStationBackup: Boolean = true): Boolean {
        if (switchingToBackup) return false
        val failed = sportsProbeChannel?.takeIf { it.key == ch.key }
        triedBackups += ChannelPlacement.baseKeyOf(ch.key)
        directBackupUrl(ch)?.let(triedBackupUrls::add)
        // Format fallback can replace an HLS URL with a TS URL while retaining the channel key.
        if (currentChannel?.key == ch.key && ch.stalkerRef == null) currentUrl?.let(triedBackupUrls::add)
        val next = runCatching { gameFailover?.invoke(ch.key, ::canTryBackup) }.getOrNull()
        switchingToBackup = true
        try {
            val switched = if (next != null && canTryBackup(next)) {
                com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Channel ${ch.name} $why: switched to ${next.name} (${next.group}), same game")
                com.nuvio.tv.livetv.record.LiveTvNotice.show(text(R.string.iptv_player_notice_switched_same_game, ch.name, next.name))
                play(next)
                true
            } else allowStationBackup && onLiveFailure?.invoke(ch.key, ::canTryBackup) == true
            if (switched && failed != null) onBackupSwitched?.invoke(failed)
            return switched
        } finally {
            switchingToBackup = false
        }
    }

    /** Times the channel playing sat loading with nothing coming in. */
    internal var neverStartedCount = 0

    internal fun buildMediaSource(url: String, headers: Map<String, String>, isLive: Boolean): androidx.media3.exoplayer.source.MediaSource {
        adaptiveBuffer.sourceChanged()
        val trackDirect = com.nuvio.tv.BuildConfig.FAST_TS_REWIND && isLive && !replayLocal &&
            savedRecordingId == null && savedRecordingPlaylist == null && _recordingPlayback.value == null &&
            timeshift.session == null && currentChannel?.let { fastTsCandidate(it, url, forcedMime ?: stalkerMimeType) } == true
        if (!trackDirect) retireDirectResponse()
        // A YouTube highlight from Sports: its picture and sound are two files, played together
        // the way trailers are (read in pieces, as YouTube slows down whole-file downloads).
        if (currentChannel?.sourceId == com.nuvio.tv.livetv.sports.SportsVideos.SOURCE_ID) {
            com.nuvio.tv.livetv.sports.SportsVideos.soundFor(url)?.let { sound ->
                val factory = androidx.media3.exoplayer.source.DefaultMediaSourceFactory(com.nuvio.tv.data.trailer.YoutubeChunkedDataSourceFactory())
                return androidx.media3.exoplayer.source.MergingMediaSource(
                    factory.createMediaSource(MediaItem.fromUri(url)),
                    factory.createMediaSource(MediaItem.fromUri(sound))
                )
            }
        }
        return com.nuvio.tv.livetv.multiview.LiveTvMediaSourceBuilder(
            drm = currentChannel?.drm,
            mediaId = tuneMediaId,
            trackProgressiveHttp = if (trackDirect) { factory ->
                (directResponse ?: DirectTsHandoff(scope).also { directResponse = it }).wrap(factory)
            } else null,
            forcedMime = forcedMime,
            bufferSize = bufferSize,
            stalkerPolicy = stalkerMediaPolicy,
            continuousTs = isLive && !replayLocal && savedRecordingId == null && savedRecordingPlaylist == null &&
                _recordingPlayback.value == null && _shiftStartedAt.value == null && timeshift.session == null &&
                currentChannel?.let { channel ->
                    channel.sourceId != com.nuvio.tv.livetv.sports.SportsVideos.SOURCE_ID &&
                        channel.sourceId != com.nuvio.tv.livetv.sports.SportsAddonSource.SOURCE_ID
                } == true,
            mediaMetadata = nowPlayingMetadata(),
        ).build(url, headers, isLive).let(::withAudioSync)
    }

    // ---------------------------------------------------------------- now playing (MediaSession)

    /**
     * Tells Android which channel is playing (name, group, logo), like Nuvio's own player does
     * for films and series: Google TV passes it on to Google Home / Cast and other media
     * controls. Lives and dies with the player.
     */
    internal var mediaSession: androidx.media3.session.MediaSession? = null

    private fun isAdaptiveRemoteLiveSource(): Boolean {
        val p = _player ?: return false
        val channel = currentChannel ?: return false
        if (_state.value.catchupTitle != null || savedRecordingId != null || savedRecordingPlaylist != null ||
            _recordingPlayback.value != null || _shiftStartedAt.value != null || timeshift.session != null ||
            replayLocal || alwaysBuffer || p.mediaItemCount != 1 || currentWindowIsPlaceholder(p)) return false
        if (channel.sourceId == com.nuvio.tv.livetv.sports.SportsVideos.SOURCE_ID ||
            // Addons may reuse a live game's key for its replay. Remembering live playback
            // is not enough: ambiguous links and static replays keep their normal rate.
            (channel.sourceId == com.nuvio.tv.livetv.sports.SportsAddonSource.SOURCE_ID &&
                (!sawLive || !p.isCurrentMediaItemLive))) return false
        val scheme = p.currentMediaItem?.localConfiguration?.uri?.scheme
        return scheme.equals("http", true) || scheme.equals("https", true)
    }

    /**
     * Lets go of the player (and its hold on the audio output) right away. Called when Nuvio's
     * own player opens, so the two never hold the audio at the same time.
     */
    fun releaseNow() {
        // A provider tune can still be resolving before it creates an ExoPlayer.
        if (_player != null || currentChannel != null || pendingProviderTune?.isActive == true) release()
    }

    internal fun release() {
        retireDirectResponse()
        pendingProviderTune?.cancel()
        pendingProviderTune = null
        tuneReport.clear()
        tuneMediaId = null
        adaptiveBuffer.release()
        setPaneBudget(0)
        stalkerMediaPolicy?.retire()
        stalkerMediaPolicy = null
        stalkerMimeType = null
        stalkerResolveJob?.cancel()
        stalkerGeneration++
        activeStalkerRef = null
        activeAddonChannel = null
        backgroundJob?.cancel()
        backgroundJob = null
        resumeAfterBackground = null
        clearStarting()
        stopReplayCache()
        stopShift()
        reconnectJob?.cancel()
        stallJob?.cancel()
        stallJob = null
        _player?.removeListener(listener)
        releaseMediaSession()
        _player?.release()
        _player = null
        guidePreview = null
        currentChannel = null
        hlsFallback = null
        LiveWatching.sourceId = null
        currentUrl = null
        _ownTimeline.value = false
        _state.value = LivePlaybackState()
    }

    init {
        scope.launch { com.nuvio.tv.core.media.SleepTimer.fired.collect { stop() } }
        // This controller is application-scoped. Reopen active playback after a scope change
        // so a DefaultHttpDataSource opened before protection was enabled cannot keep reading.
        com.nuvio.vpn.android.VpnPlaybackProtection.observeSettings {
            scope.launch {
                val channel = currentChannel ?: return@launch
                val url = currentUrl ?: return@launch
                val active = _player ?: return@launch
                // A recording from Recordings is on this box (or the recordings server): reopen it the same way.
                if (savedRecordingId != null) {
                    val wasPlaying = active.playWhenReady
                    reloadSavedRecording(active.currentPosition.coerceAtLeast(0L))
                    active.playWhenReady = wasPlaying
                    return@launch
                }
                val resume = active.playWhenReady
                val position = active.currentPosition
                val live = _state.value.catchupTitle == null
                stopReplayCache()
                stopShift()
                retireDirectResponse()
                active.stop()
                val generation = stalkerGeneration
                timeshift.pendingLiveRelease()?.join()
                directRelease?.join()
                if (stalkerGeneration != generation || _player !== active || appInBackground) return@launch
                if (activeStalkerRef != null) { restartStalker(if (live) 0L else position); return@launch }
                active.setMediaSource(buildMediaSource(url, channel.headers, live))
                active.prepare()
                if (!live && position > 0) active.seekTo(position)
                active.playWhenReady = resume
            }
        }
    }

    companion object {
        /** Rewind Anytime starts with this much published TS media, matching its live offset. */
        internal const val LOCAL_LIVE_OFFSET_MS = 8_000L
        internal const val HISTORY_RESUME_LEAD_MS = 3_000L
        /** A sports addon stream needs at least this much timeline to pause and skip in it by itself. */
        internal const val OWN_MIN_MS = 60_000L
        /** Highlights and recaps: a short clip has a timeline too. */
        internal const val OWN_SHORT_MIN_MS = 1_000L
        /** A live sports addon stream with at least this much rewind window is paused and skipped in by itself. */
        internal const val OWN_LIVE_WINDOW_MS = 5 * 60_000L
        /** This much further behind live than it normally plays counts as "behind live" in a sports addon game. */
        private const val OWN_BEHIND_MS = 8_000L
        internal const val MAX_RECONNECTS = 8
        /** A recording from Recordings: reloads after an error or a freeze before saying it stopped. */
        internal const val MAX_RECORDING_RELOADS = 3
        /** A recording from Recordings with no progress for this long while it should play = frozen. */
        internal const val RECORDING_STALL_MS = 10_000L
        /** No progress for this long while it should be playing = stalled. */
        private const val STALL_MS = 15_000L
        /** How far a replay's own clock may be from the time asked for before it counts as a different show. */
        internal const val WRONG_SHOW_SLACK_MS = 10 * 60_000L
        /** Two freezes within this long: the live feed counts as failing. */
        private const val FREEZE_WINDOW_MS = 3 * 60_000L
        internal val FORMAT_GUESSES = LiveStreamFormats.FORMAT_GUESSES
        /** Hardware decoder failures worth one try on a software decoder (not "taken away"). */
        internal val VIDEO_DECODER_ERRORS = setOf(
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        )
        internal val TRANSIENT_VIDEO_DECODER_ERRORS = setOf(
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
        )
        /** No picture this long after the video moved to a new screen = stuck. */
        private const val FRAME_TIMEOUT_MS = 2_500L
        /** Still loading this long after the video moved to a new screen = stuck. */
        private const val LOADING_AFTER_MOVE_MS = 7_000L
        /** After the first picture on a new screen: wait this long, then check it keeps moving. */
        internal const val MOTION_SETTLE_MS = 1_500L
        internal const val MOTION_INTERVAL_MS = 1_000L
        internal const val MOTION_CHECKS = 7
        /** Still for this many checks in a row (about three seconds) = frozen. */
        internal const val MOTION_STILL_CHECKS = 3
        /** Extra wait for a first picture on Dispatcharr 4K/HDR channels after the video moved. */
        private const val BIG_PICTURE_EXTRA_MS = 3_000L
        /** Extra time to start for a Dispatcharr channel that's still coming in (on top of [STALL_MS]). */
        private const val SLOW_START_EXTRA_MS = 15_000L
        internal const val C_TIME_UNSET = Long.MIN_VALUE + 1
        internal const val TAG = "LiveTvPlayback"
    }
}
