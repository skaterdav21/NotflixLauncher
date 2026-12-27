package com.nuvio.tv.livetv.ui

import com.nuvio.tv.R
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.livetv.data.CatchupUrlBuilder
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import com.nuvio.tv.livetv.data.ensureCatchupRange
import com.nuvio.tv.livetv.data.guideShiftMs
import com.nuvio.tv.livetv.data.learnServerZone
import com.nuvio.tv.livetv.data.recheckServerZone
import com.nuvio.tv.livetv.player.archiveOffsetMs
import com.nuvio.tv.livetv.player.cancelCatchupLead
import com.nuvio.tv.livetv.player.catchupSeekInStream
import com.nuvio.tv.livetv.player.replaySavedMs
import com.nuvio.tv.livetv.player.seekArchiveTo
import com.nuvio.tv.livetv.player.setCatchupTitle
import com.nuvio.tv.livetv.ui.LiveTvViewModel.CatchupSession
import com.nuvio.tv.livetv.ui.LiveTvViewModel.RecordingEnd
import android.content.Context
import androidx.annotation.StringRes
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.livetv.data.archiveCovers
import com.nuvio.tv.livetv.model.GuideListings
import androidx.collection.MutableScatterSet
import com.nuvio.tv.livetv.data.BackgroundWork
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.buffer

/** Plays [program] from the archive, starting [offsetMs] into it. */
fun LiveTvViewModel.playCatchup(channel: LiveChannel, program: EpgProgram, offsetMs: Long = 0L): Boolean {
    if (program.channelNameSchedule != null) return false
    val catchup = channel.catchup ?: return false
    val now = System.currentTimeMillis()
    if (!CatchupUrlBuilder.isAvailable(catchup, program.startMs, now)) return false
    channel.stalkerRef?.let { live ->
        // Portal archive identifiers refer to whole programmes, not Xtream timestamps.
        val programmeId = program.providerProgramId?.takeIf { it.isNotBlank() } ?: return false
        if (program.providerSourceIdentity != live.sourceIdentity) return false
        val archive = live.copy(kind = com.nuvio.stalker.StalkerContentKind.ARCHIVE,
            command = "", programId = programmeId)
        playback.play(channel, catchupTitle = program.title, catchupStartMs = program.startMs,
            catchupLeadMs = offsetMs.coerceAtLeast(0L), stalkerStream = archive)
        _catchup.value = CatchupSession(channel, program, 0L)
        repository.ensureCatchupRange(channel.key, program.startMs + offsetMs - settings.value.epgOffsetMinutes * 60_000L)
        return true
    }
    // The time zone picked for this playlist, else the server's. Not known yet (M3U from an
    // Xtream server, or a login whose server didn't say): learn it first (a few seconds at
    // most), then play, so the replay starts at the right time. Once found it's saved with
    // the playlist; until then it's asked again on later replays.
    val knownZone = playlistZones.value[channel.sourceId]
    if (!knownZone.isNullOrBlank()) {
        // A zone worked out from the server's clock or guide is checked again now and then
        // in the background (clock changes); never one picked in settings.
        if (playlistPickedZones.value[channel.sourceId].isNullOrBlank()) repository.recheckServerZone(channel)
        return startCatchup(channel, catchup, program, offsetMs, knownZone)
    }
    if (Regex("""/(?:live/)?[^/]+/[^/]+/\d+(\.[a-z0-9]+)?(\?.*)?$""", RegexOption.IGNORE_CASE).containsMatchIn(channel.url)) {
        viewModelScope.launch {
            val tz = kotlinx.coroutines.withTimeoutOrNull(ZONE_WAIT_MS) { repository.learnServerZone(channel) }
            startCatchup(channel, catchup, program, offsetMs, tz ?: playlistZones.value[channel.sourceId]?.takeIf { it.isNotBlank() })
        }
        return true
    }
    return startCatchup(channel, catchup, program, offsetMs, playlistZones.value[channel.sourceId])
}
internal fun LiveTvViewModel.startCatchup(
    channel: LiveChannel,
    catchup: com.nuvio.tv.livetv.model.CatchupInfo,
    program: EpgProgram,
    offsetMs: Long,
    zone: String?
): Boolean {
    val now = System.currentTimeMillis()
    // The guide's time shift is taken back off (the archive goes by the guide's own times),
    // then the playlist's catch-up time shift added, for providers whose archive is on
    // another clock. (The old one-for-everything values are 0 once moved onto each source.)
    val shift = repository.guideShiftMs(channel, userState.value.epgOverrides) +
        settings.value.epgOffsetMinutes * 60_000L - settings.value.catchupShiftMinutes * 60_000L -
        (playlistCatchupShifts.value[channel.sourceId] ?: 0) * 60_000L
    val start = program.startMs + offsetMs.coerceAtLeast(0)
    // Ask for more than the show itself: up to 3 hours past its end (but not past what has
    // aired). Shows that run over keep playing, and the next show follows on seamlessly.
    val windowStop = maxOf(program.stopMs, minOf(now - 30_000, program.stopMs + CONTINUE_MS))
    val url = CatchupUrlBuilder.build(
        channel.url, catchup, start - shift, windowStop - shift, now,
        preferHls = catchupPrefersHls(channel.sourceId, now),
        serverTimezone = zone
    ) ?: return false
    if (zone.isNullOrBlank()) warnZoneUnknown(channel.sourceId, url)
    // Xtream links only name whole minutes, so the replay begins up to a minute before the
    // point asked for. The player skips that bit once the replay is in, and the seek bar goes
    // by where the replay really begins (before, a 30 s skip could land 20 s further back
    // while the bar said it had gone forward).
    val correctionMs = (catchup.correctionHours * 3_600_000).toLong()
    val lead = if (CatchupUrlBuilder.wholeMinutes(url)) Math.floorMod(start - shift + correctionMs, 60_000L) else 0L
    val from = start - lead
    // The kind of link that worked last time on this provider goes first, so a skip doesn't
    // wait on links the provider never answers (each one that sends nothing costs 15 s).
    val links = CatchupUrlBuilder.preferForm(
        url,
        CatchupUrlBuilder.alternatives(
            url, zone,
            showMinutes = (program.stopMs - from) / 60_000,
            airedMinutes = if (now < program.stopMs) (now - from) / 60_000 else null
        ),
        // A remembered plain TS link never goes ahead of HLS when HLS is wanted: that kept
        // providers on (often much slower) TS for good after one failed HLS replay.
        catchupForms[channel.sourceId]?.takeUnless {
            it.startsWith("ts") && url.substringBefore('?').endsWith(".m3u8", ignoreCase = true)
        }
    )
    playback.play(
        channel, overrideUrl = links.first(), catchupTitle = program.title,
        fallbacks = links.drop(1),
        catchupStartMs = start,
        catchupLeadMs = lead,
        catchupPrimaryUrl = url,
        // Only checked against the stream's own clock when no time shift is set (a shift
        // makes the stream's clock differ from the guide on purpose).
        catchupExpectWallMs = if (shift == 0L && correctionMs == 0L) from else null
    )
    _catchup.value = CatchupSession(channel, program, offsetMs.coerceAtLeast(0) - lead)
    repository.ensureCatchupRange(channel.key, start - settings.value.epgOffsetMinutes * 60_000L)
    return true
}
/**
 * The server's time zone couldn't be found, so catch-up times are written in the TV's own
 * zone and can land on a show hours away: says once per playlist (per app run) where to set it.
 */
internal fun LiveTvViewModel.warnZoneUnknown(sourceId: String?, url: String) {
    if (sourceId == null || CatchupUrlBuilder.askedStamp(url) == null) return
    if (!zoneWarned.add(sourceId)) return
    viewModelScope.launch {
        val name = prefs.currentPlaylists().firstOrNull { it.id == sourceId }?.name ?: return@launch
        com.nuvio.tv.livetv.record.LiveTvNotice.show(
            repository.text(R.string.iptv_gt_no_time_zone, name)
        )
    }
}
/**
 * Whether catch-up on this playlist asks for HLS first: its picked catch-up format, else (Automatic)
 * the "Prefer HLS" setting unless HLS failed there in the last day.
 */
internal fun LiveTvViewModel.catchupPrefersHls(sourceId: String?, now: Long): Boolean = when (playlistCatchupFormat.value[sourceId]) {
    "hls" -> true
    "ts" -> false
    else -> settings.value.catchupPreferHls && now - (playlistNoHls.value[sourceId] ?: 0L) > HLS_RETRY_MS
}
/**
 * Catch-up carries on into the next show: when playback passes the end of the show it
 * started on, the title, info and seek bar move to the next show; if the replay window
 * ends, a new one starts from that point.
 */
fun LiveTvViewModel.followCatchup() {
    val s = _catchup.value ?: return
    if (s.recordingId != null) {
        // A recording: no provider. Its spot is kept every few seconds; at its end it's marked
        // watched and the next episode in its folder is offered (or it closes).
        val p = playback.player
        if (_recordingEnded.value == null && playback.savedRecordingId == s.recordingId &&
            p?.playbackState == androidx.media3.common.Player.STATE_ENDED
        ) {
            com.nuvio.tv.livetv.record.RecordingResume.markWatched(recorder.appContext, s.recordingId)
            _recordingEnded.value = RecordingEnd(s.recordingId, nextInFolder(s.recordingId))
            return
        }
        // Still being recorded: the seek bar's length grows with it (it was fixed at the
        // length when opened, so you couldn't seek past that point).
        recorder.recordings.value.firstOrNull { it.id == s.recordingId }?.let { rec ->
            val known = p?.duration?.takeIf { it != androidx.media3.common.C.TIME_UNSET && it > 0 } ?: 0L
            val saved = maxOf((rec.durationSec * 1000).toLong(), known)
            if (saved > s.program.stopMs - s.program.startMs + 2_000) {
                _catchup.value = s.copy(program = s.program.copy(stopMs = s.program.startMs + saved))
            }
        }
        val now = System.currentTimeMillis()
        if (now - recordingSavedAt > 5_000) { recordingSavedAt = now; saveRecordingSpot(s) }
        return
    }
    val pos = catchupPositionMs() ?: return
    val absolute = s.program.startMs + pos
    repository.ensureCatchupRange(s.channel.key, absolute - settings.value.epgOffsetMinutes * 60_000L)
    val list = programs.value[s.channel.key].orEmpty()
    val p = playback.player
    if (p?.playbackState == androidx.media3.common.Player.STATE_ENDED) {
        // The window we asked for ran out: start a new one right where we are.
        val at = list.firstOrNull { absolute >= it.startMs && absolute < it.stopMs } ?: return
        if (absolute < System.currentTimeMillis() - 60_000) playCatchup(s.channel, at, absolute - at.startMs)
        return
    }
    if (absolute < s.program.stopMs) return
    val next = list.firstOrNull { absolute >= it.startMs && absolute < it.stopMs }
        ?: list.firstOrNull { it.startMs >= s.program.stopMs }
        ?: return
    if (next.startMs == s.program.startMs) return
    _catchup.value = CatchupSession(s.channel, next, s.program.startMs + s.baseOffsetMs - next.startMs)
    playback.setCatchupTitle(next.title)
}
internal fun LiveTvViewModel.catchupStartPossible(channel: LiveChannel): Boolean {
    val p = currentProgram(channel.key) ?: return false
    if (channel.stalkerRef != null && (p.providerProgramId.isNullOrBlank() || p.providerSourceIdentity != channel.stalkerRef.sourceIdentity)) return false
    return CatchupUrlBuilder.isAvailable(channel, p, System.currentTimeMillis())
}
/** True if the show on now can be watched from its beginning: catch-up, or a recording running on the channel. */
fun LiveTvViewModel.canWatchFromStart(channel: LiveChannel): Boolean =
    catchupStartPossible(channel) || recorder.activeFor(channel.key) != null
/** Notice and label text, in the app's language. */
internal fun LiveTvViewModel.vmText(id: Int, vararg args: Any): String =
    repository.localeContext().let { if (args.isEmpty()) it.getString(id) else it.getString(id, *args) }
/** What "from the beginning" means here: the whole show (catch-up), or from where the recording began. */
@androidx.annotation.StringRes
fun LiveTvViewModel.restartLabel(channel: LiveChannel): Int =
    if (catchupStartPossible(channel)) R.string.iptv_gx_watch_from_beginning else R.string.iptv_vm_watch_from_rec_start
/** Restarts the show that's on now, from its beginning (catch-up), or from the start of the running recording. */
fun LiveTvViewModel.watchFromStart(channel: LiveChannel): Boolean {
    if (catchupStartPossible(channel)) {
        return currentProgram(channel.key)?.let { playCatchup(channel, it, 0L) } ?: false
    }
    val rec = recorder.activeFor(channel.key) ?: return false
    if (playback.playingChannel?.key != channel.key) preview(channel)
    playback.playFromRecording(recorder.playlistFile(rec), fromStart = true)
    return true
}
/** Where playback is, as time into the catch-up program. */
fun LiveTvViewModel.catchupPositionMs(): Long? {
    val s = _catchup.value ?: return null
    // A replay that came as the live stream's rewind window: go by the stream's clock.
    playback.archiveOffsetMs(s.program.startMs)?.let { return it.coerceAtLeast(0) }
    val pos = playback.player?.currentPosition ?: 0L
    return (s.baseOffsetMs + pos.coerceAtLeast(0)).coerceAtLeast(0)
}
/**
 * How far into the catch-up program you can seek without waiting (the seek bar's lighter
 * part): the end of what's saved on this box with Faster Catch-Up Skipping, or else what the
 * player has loaded ahead when skips stay inside the replay. Null: the whole show (recordings,
 * which are all on the box) or not known (a replay that asks the provider again on a skip).
 */
fun LiveTvViewModel.catchupReadyUntilMs(): Long? {
    val s = _catchup.value ?: return null
    if (s.recordingId != null) return null
    playback.replaySavedMs()?.let { return s.baseOffsetMs + it }
    if (!playback.catchupSeekInStream()) return null
    val p = playback.player ?: return null
    val ahead = p.bufferedPosition - p.currentPosition
    if (ahead <= 0) return null
    return (catchupPositionMs() ?: return null) + ahead
}
/**
 * Seeks the catch-up program to [offsetMs]. Seeks inside the stream when the provider allows
 * it; otherwise asks the provider for the archive again, starting at that point.
 */
fun LiveTvViewModel.seekCatchupTo(offsetMs: Long) {
    val s = _catchup.value ?: return
    val now = System.currentTimeMillis()
    val latest = (minOf(s.program.stopMs, now - 15_000) - s.program.startMs).coerceAtLeast(0)
    if (s.recordingId != null) {
        // A recording: just move within it (never asks the provider).
        val p = playback.player ?: return
        // The longer of what the player has read and what's saved so far (one still being
        // recorded grows before the player next reads its list).
        val dur = maxOf(
            p.duration.takeIf { it != androidx.media3.common.C.TIME_UNSET && it > 0 } ?: 0L,
            s.program.stopMs - s.program.startMs
        )
        p.seekTo(offsetMs.coerceIn(0, (dur - 1_000).coerceAtLeast(0)))
        return
    }
    val target = offsetMs.coerceIn(0, latest)
    playback.cancelCatchupLead()
    if (playback.seekArchiveTo(s.program.startMs, target)) return
    val p = playback.player
    val inStream = target - s.baseOffsetMs
    if (p != null && playback.catchupSeekInStream() && p.isCurrentMediaItemSeekable && p.duration != androidx.media3.common.C.TIME_UNSET &&
        inStream >= 0 && inStream <= p.duration
    ) {
        p.seekTo(inStream)
    } else {
        playCatchup(s.channel, s.program, target)
    }
}
fun LiveTvViewModel.backToLive(channel: LiveChannel) {
    _catchup.value = null
    playback.play(channel)
}
