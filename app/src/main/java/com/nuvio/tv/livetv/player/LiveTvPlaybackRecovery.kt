package com.nuvio.tv.livetv.player

import com.nuvio.tv.livetv.model.ChannelPlacement
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import android.util.Log
import androidx.media3.exoplayer.ExoPlayer
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.stalker.StalkerMimeProbe
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.nuvio.tv.livetv.player.LiveTvPlaybackController.Companion.C_TIME_UNSET
import com.nuvio.tv.livetv.player.LiveTvPlaybackController.Companion.MAX_RECONNECTS
import com.nuvio.tv.livetv.player.LiveTvPlaybackController.Companion.TAG

/**
 * Skips can go inside the replay now playing: one saved on this TV, an HLS replay, or the
 * live stream's rewind window. A TS replay straight from the provider can't: the player then
 * asks the provider for part of the file, which many providers don't handle (it froze).
 */
fun LiveTvPlaybackController.catchupSeekInStream(): Boolean =
    replayLocal || archiveWallMapped || stalkerMimeType == StalkerMimeProbe.HLS || stalkerMimeType == StalkerMimeProbe.DASH || currentUrl?.substringBefore('?')?.contains("m3u8", ignoreCase = true) == true
/**
 * Faster Catch-Up Skipping: how much of the replay is saved on this box so far (ms into what
 * was asked for), while it plays from there; null otherwise.
 */
fun LiveTvPlaybackController.replaySavedMs(): Long? =
    if (replayLocal && savedRecordingId == null && replayCache.session != null) replayCache.savedMs else null
/** Seek thumbnails: the replay is a streamed (HLS) link that plays straight from the provider. */
fun LiveTvPlaybackController.catchupIsHls(): Boolean =
    !replayLocal && (stalkerMimeType == StalkerMimeProbe.HLS || currentUrl?.substringBefore('?')?.contains("m3u8", ignoreCase = true) == true)
/** A TS catch-up link tried after another failed: saved while it plays (false if it can't be). */
internal fun LiveTvPlaybackController.saveFallback(ch: LiveChannel, url: String): Boolean =
    catchupCache && ch.drm == null && !url.substringBefore('?').contains("m3u8", ignoreCase = true) &&
        startReplayCache(ch, url)
/** You skipped yourself: forget the automatic skip into the replay. */
fun LiveTvPlaybackController.cancelCatchupLead() {
    leadSeekMs = 0L
}
internal fun LiveTvPlaybackController.tryLeadSeek(p: ExoPlayer, w: androidx.media3.common.Timeline.Window) {
    val lead = leadSeekMs
    if (lead <= 0L) return
    val now = android.os.SystemClock.elapsedRealtime()
    if (leadSeekUntil == 0L) leadSeekUntil = now + 6_000
    val dur = w.durationMs
    val room = w.isSeekable && dur != C.TIME_UNSET && (if (w.isDynamic) dur >= lead + 3_000 else dur > lead)
    if (room) {
        leadSeekMs = 0L
        p.seekTo(lead)
        com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Catch-up: the provider started on the whole minute; skipped the first ${lead / 1000} s to the point asked for")
    } else if (!w.isDynamic || now > leadSeekUntil) {
        leadSeekMs = 0L
        com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Catch-up: playing from the whole minute (${lead / 1000} s early; this replay can't skip yet)")
    }
}
/**
 * The TS version of an Xtream live link: ".../123.m3u8" -> ".../123.ts", and a link with no
 * ending at all (".../user/pass/123", which the server answers as HLS) -> ".../123.ts".
 * Null if it isn't one.
 */

// ---- start-up guard: a channel that made the app close while it was starting isn't
// started by itself again next time (it used to close the app again, over and over).
internal fun LiveTvPlaybackController.markStarting(key: String) {
    crashedWhileStarting // read the last one before it's replaced
    startGuard.edit().putString("starting", key).putLong("at", System.currentTimeMillis()).apply()
}
internal fun LiveTvPlaybackController.clearStarting() {
    if (startGuard.contains("starting")) startGuard.edit().remove("starting").remove("at").apply()
}
internal fun LiveTvPlaybackController.isUnrecognizedFormat(error: PlaybackException): Boolean = LiveStreamFormats.isUnrecognizedFormat(error)
/** A link for the start-up report, with the username and password hidden. */
internal fun LiveTvPlaybackController.redact(url: String): String =
    if (currentChannel?.stalkerRef != null || url.startsWith("stalker:")) "[Stalker stream]" else url.replace(Regex("""(/(?:timeshift|live|movie|series)/)[^/]+/[^/]+/"""), "$1***/***/")
        .replace(Regex("""(username|password)=[^&]*"""), "$1=***")
        // Xtream links without "/live": http://host:port/user/pass/123.ts
        .replace(Regex("""^(https?://[^/]+)/(?!\*\*\*)[^/]+/[^/]+/(\d+(?:\.[A-Za-z0-9]+)?(?:\?.*)?)$"""), "$1/***/***/$2")
/**
 * The channel playing comes from Dispatcharr, which buffers before sending and moves to a
 * channel's next stream when a viewer reconnects: given longer to start before a reconnect.
 */
internal fun LiveTvPlaybackController.videoTrackAbsent(p: ExoPlayer): Boolean =
    p.currentTracks.isTypeSelected(C.TRACK_TYPE_AUDIO) && !p.currentTracks.isTypeSupported(C.TRACK_TYPE_VIDEO)
internal fun LiveTvPlaybackController.slowStarter(): Boolean {
    val ch = currentChannel ?: return false
    return ch.sourceId in dispatcharrSources() ||
        com.nuvio.tv.livetv.model.PlaylistSource.isDispatcharrLink(currentUrl ?: ch.url)
}
internal fun LiveTvPlaybackController.canTryBackup(channel: LiveChannel): Boolean =
    ChannelPlacement.baseKeyOf(channel.key) !in triedBackups && directBackupUrl(channel) !in triedBackupUrls
// Stalker resolves a temporary address at tune time; multiple channels can share its placeholder.
internal fun LiveTvPlaybackController.directBackupUrl(channel: LiveChannel): String? = channel.url.takeIf {
    channel.stalkerRef == null && (it.startsWith("https://", true) || it.startsWith("http://", true))
}
internal fun LiveTvPlaybackController.scheduleReconnect(reason: String, error: PlaybackException? = null) {
    val attempt = _state.value.reconnectAttempt + 1
    // Live channels that won't play: what failed and why, for the Start-Up Report (only
    // catch-up failures were written there, so "it won't play" reports had nothing to go on).
    if (_state.value.catchupTitle == null) {
        val detail = error?.takeIf { currentChannel?.stalkerRef == null }?.let { e ->
            generateSequence(e.cause) { it.cause }.take(4)
                .map { c -> c.javaClass.simpleName + (c.message?.take(80)?.let { m -> ": $m" } ?: "") }
                .joinToString(" ← ")
        }.orEmpty()
        com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
            "Channel ${currentChannel?.name} failed (try $attempt): $reason" +
                (error?.let { " (${it.errorCodeName})" } ?: "") +
                (if (detail.isNotBlank()) " [$detail]" else "") +
                (currentUrl?.let { " · ${redact(it)}" } ?: "")
        )
    }
    _state.value = _state.value.copy(error = reason, isBuffering = false, reconnectAttempt = attempt)
    if (_state.value.catchupTitle == null && attempt == 2) {
        currentChannel?.let { if (tryChannelBackup(it, "failed")) return }
    }
    if (!autoReconnect || attempt > MAX_RECONNECTS) return
    reconnectJob?.cancel()
    reconnectJob = scope.launch {
        delay((attempt * 2_000L).coerceAtMost(10_000L))
        val ch = currentChannel ?: return@launch
        if (activeStalkerRef != null) {
            restartStalker(if (_state.value.catchupTitle != null) _player?.currentPosition ?: 0L else 0L)
            return@launch
        }
        // An add-on channel: the add-on is asked again, for its next link.
        activeAddonChannel?.takeIf { it.key == ch.key && _state.value.catchupTitle == null }?.let { original ->
            play(original, reconnectAttempt = attempt)
            return@launch
        }
        val url = currentUrl ?: return@launch
        val p = _player ?: return@launch
        val resumeAt = ownReplayResumeAt(p)
        // The previous error is useful during the backoff. Once the retry starts, its own
        // buffering must be subject to the same stall timeout as the first attempt.
        startStallWatch()
        _state.value = _state.value.copy(error = null, isBuffering = true)
        p.setMediaSource(buildMediaSource(url, ch.headers, isLive = _state.value.catchupTitle == null))
        p.prepare()
        if (resumeAt > 0) p.seekTo(resumeAt)
        p.playWhenReady = true
    }
}
internal fun LiveTvPlaybackController.nowPlayingMetadata(): androidx.media3.common.MediaMetadata? {
    val channel = currentChannel ?: return null
    val logo = channel.logo?.takeIf { it.isNotBlank() }?.let { runCatching { android.net.Uri.parse(it) }.getOrNull() }
    return androidx.media3.common.MediaMetadata.Builder()
        .setTitle(channel.name)
        .setDisplayTitle(channel.name)
        .setStation(channel.name)
        .setArtist(channel.group.takeIf { it.isNotBlank() })
        .setArtworkUri(logo)
        .setMediaType(androidx.media3.common.MediaMetadata.MEDIA_TYPE_TV_CHANNEL)
        .setIsBrowsable(false)
        .setIsPlayable(true)
        .build()
}
internal fun LiveTvPlaybackController.installMediaSession(player: ExoPlayer) {
    releaseMediaSession()
    if (!player.canAdvertiseSession()) return
    mediaSession = runCatching {
        androidx.media3.session.MediaSession.Builder(context, com.nuvio.tv.ui.screens.player.SafeMediaSessionPlayer(player))
            // Nuvio's own player has the default session; ids must differ within the app.
            .setId("nuvio-livetv")
            .build()
    }.onFailure { Log.w(TAG, "Live TV media session not created", it) }.getOrNull()
}
internal fun LiveTvPlaybackController.releaseMediaSession() {
    runCatching { mediaSession?.release() }
    mediaSession = null
}
/**
 * Where a replay with its own timeline (an addon replay, a highlight) had got to, so reloading
 * it after a freeze or an error carries on there instead of starting over. Unset otherwise.
 */
internal fun LiveTvPlaybackController.ownReplayResumeAt(p: ExoPlayer): Long =
    if (_ownTimeline.value && !p.isCurrentMediaItemDynamic) p.currentPosition.coerceAtLeast(0L) else C_TIME_UNSET
