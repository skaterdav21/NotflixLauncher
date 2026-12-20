package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import kotlinx.coroutines.flow.first
import com.nuvio.tv.livetv.player.playSavedRecording
import com.nuvio.tv.livetv.ui.LiveTvViewModel.CatchupSession
import com.nuvio.tv.livetv.ui.LiveTvViewModel.RecordingUpNext

/**
 * Plays a recording (picked in Recordings or the Calendar) full screen in this player, with
 * the catch-up seek bar; from where you left off unless [fromStart]. False if it can't
 * (gone, or nothing saved).
 */
/** A recording that's under way but hasn't saved its first piece yet (nothing to play so far). */
fun LiveTvViewModel.recordingStillStarting(recordingId: String): Boolean {
    val rec = recorder.recordings.value.firstOrNull { it.id == recordingId } ?: return false
    return rec.status == com.nuvio.tv.livetv.record.RecordingStatus.RECORDING && !recorder.playlistFile(rec).isFile
}
fun LiveTvViewModel.playRecording(recordingId: String, fromStart: Boolean, poster: String? = null): Boolean {
    val rec = recorder.recordings.value.firstOrNull { it.id == recordingId } ?: return false
    val file = recorder.playlistFile(rec)
    if (!file.isFile) return false
    val ctx = recorder.appContext
    val cid = com.nuvio.tv.livetv.record.RecordingResume.contentIdFor(rec.id)
    val resume = if (fromStart) 0L else com.nuvio.tv.livetv.record.RecordingResume.load(ctx, cid)?.first ?: 0L
    // Its own channel when it's still in a playlist (logo, name); else one made from what the
    // recording kept, which is only shown, never tuned to.
    val channel = channelByKey(rec.channelKey) ?: LiveChannel(
        key = rec.channelKey, sourceId = "", sourceName = "", name = rec.channelName, tvgId = null, tvgName = null,
        logo = rec.channelLogo, groupId = "", group = "", number = 0, url = ""
    )
    // The seek bar spans the recording itself; its times read as when it was recorded.
    val base = if (rec.fromCatchup && rec.programStartMs > 0) rec.programStartMs else rec.startedAtMs
    val lengthMs = (rec.durationSec * 1000).toLong().takeIf { it > 0 }
        ?: (rec.programStopMs - rec.programStartMs).coerceAtLeast(60_000L)
    val program = EpgProgram(
        startMs = base, stopMs = base + lengthMs, title = rec.title,
        description = rec.description, episode = rec.episode
    )
    _catchup.value = CatchupSession(channel, program, 0L, recordingId = rec.id, recordingPoster = poster)
    _recordingEnded.value = null
    recordingSavedAt = 0L
    playback.playSavedRecording(channel, file, rec.title, rec.id, resume)
    return true
}
/** Leaving a recording played here: keep where you got to (Recordings shows it, Resume uses it), then stop. */
fun LiveTvViewModel.stopRecordingPlayback() {
    val s = _catchup.value
    if (s?.recordingId != null && _recordingEnded.value == null) saveRecordingSpot(s)
    _recordingEnded.value = null
    _catchup.value = null
    playback.stop()
}
/** The episode after [recordingId] in its show's folder (Recordings' order), or null. */
internal fun LiveTvViewModel.nextInFolder(recordingId: String): RecordingUpNext? {
    val done = recorder.recordings.value.filter { !it.isRecording }
    val show = com.nuvio.tv.livetv.record.groupRecorded(done)
        .filterIsInstance<com.nuvio.tv.livetv.record.RecordedShow>()
        .firstOrNull { sh -> sh.episodes.any { it.id == recordingId } } ?: return null
    val i = show.episodes.indexOfFirst { it.id == recordingId }
    val next = show.episodes.getOrNull(i + 1) ?: return null
    if (!recorder.playlistFile(next).isFile) return null
    return RecordingUpNext(next.id, next.title, com.nuvio.tv.livetv.record.episodeLabel(repository.localeContext(), next))
}
/** Plays the episode offered at the end. False if it can't be played. */
fun LiveTvViewModel.playNextRecording(): Boolean {
    val next = _recordingEnded.value?.next ?: return false
    return playRecording(next.recordingId, fromStart = false)
}
internal fun LiveTvViewModel.saveRecordingSpot(s: CatchupSession) {
    val id = s.recordingId ?: return
    if (playback.savedRecordingId != id) return
    val p = playback.player ?: return
    val dur = p.duration.takeIf { it != androidx.media3.common.C.TIME_UNSET && it > 0 } ?: (s.program.stopMs - s.program.startMs)
    com.nuvio.tv.livetv.record.RecordingResume.save(
        recorder.appContext, com.nuvio.tv.livetv.record.RecordingResume.contentIdFor(id), p.currentPosition.coerceAtLeast(0), dur
    )
}
