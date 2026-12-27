package com.nuvio.tv.livetv.calendar

import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveTvLoadReport
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import com.nuvio.tv.livetv.data.addReminder
import com.nuvio.tv.livetv.data.editCalendarPlans
import com.nuvio.tv.livetv.data.removeReminder
import com.nuvio.tv.livetv.calendar.CalendarRepository.Companion.guideName
import androidx.annotation.StringRes
import com.nuvio.tv.core.util.withAppLocale

/** True when [entry] on that channel is set to record. */
fun CalendarRepository.isRecording(entry: CalendarEntry): Boolean =
    (entry.guideOptions.ifEmpty { listOfNotNull(entry.guide) }).any { isRecording(it) }
/** True when [hit] is set to record. */
fun CalendarRepository.isRecording(hit: CalendarGuideHit): Boolean =
    scheduler.schedules.value.any { it.channel.key == hit.channelKey && it.startMs == hit.startMs }
/** Sets the episode to record on [hit]'s channel (or cancels it). Returns a message to show. */
fun CalendarRepository.record(entry: CalendarEntry, hit: CalendarGuideHit): String {
    val ch = liveRepo.channels.value.firstOrNull { it.key == hit.channelKey } ?: return text(R.string.iptv_calendar_channel_no_longer)
    if (isRecording(hit)) {
        scheduler.cancel(hit.channelKey, hit.startMs)
        return text(R.string.iptv_sports_recording_cancelled)
    }
    // Moving it to another channel: the same episode isn't recorded twice.
    channelsOf(entry).filter { it.channelKey != hit.channelKey && isRecording(it) }
        .forEach { scheduler.cancel(it.channelKey, it.startMs) }
    return scheduler.add(ch, EpgProgram(startMs = hit.startMs, stopMs = hit.stopMs, title = hit.title.ifBlank { entry.title }))
}
/** The channel of [hit], to tune Live TV to. */
fun CalendarRepository.channelOf(hit: CalendarGuideHit) = liveRepo.channels.value.firstOrNull { it.key == hit.channelKey }
/** Sets the episode to record from your guide. Returns a message to show. */
fun CalendarRepository.record(entry: CalendarEntry): String {
    val g = entry.guide ?: return text(R.string.iptv_calendar_not_in_guide)
    val ch = liveRepo.channels.value.firstOrNull { it.key == g.channelKey } ?: return text(R.string.iptv_calendar_channel_no_longer)
    if (isRecording(entry)) {
        scheduler.cancel(g.channelKey, g.startMs)
        return text(R.string.iptv_sports_recording_cancelled)
    }
    return scheduler.add(ch, EpgProgram(startMs = g.startMs, stopMs = g.stopMs, title = g.title))
}
/** The channel for [entry], to tune Live TV to. */
fun CalendarRepository.channelFor(entry: CalendarEntry) = entry.guide?.let { g -> liveRepo.channels.value.firstOrNull { it.key == g.channelKey } }

// ------------------------------------------------------------------ Live TV plans
/** The episode's own key, the same on the Calendar and in Airing Today ("ep|tt…|2|5"). */
fun CalendarRepository.episodeKey(e: CalendarEntry): String =
    if (e.kind == CalendarKind.EPISODE && e.season != null && e.episode != null) "ep|${e.contentId}|${e.season}|${e.episode}" else e.key
/** Every channel in your guide showing [e], best first. */
fun CalendarRepository.channelsOf(e: CalendarEntry): List<CalendarGuideHit> = e.guideOptions.ifEmpty { listOfNotNull(e.guide) }
/** The channel to use without asking: the one you picked for the network, else the best match (not a later feed). */
fun CalendarRepository.bestHit(e: CalendarEntry): CalendarGuideHit? {
    val opts = channelsOf(e)
    val picked = savedKey(e)
    return opts.firstOrNull { it.channelKey == picked } ?: opts.firstOrNull { !it.later } ?: opts.firstOrNull()
}
/** A finished recording of [e] (by its name, at about the time it aired). */
fun CalendarRepository.recordingOf(e: CalendarEntry): com.nuvio.tv.livetv.record.LiveTvRecording? {
    if (e.kind == CalendarKind.GAME) return null
    val air = e.sourceAirMs ?: return null
    val name = guideName(e.title)
    return recorder.recordings.value.firstOrNull { r ->
        r.status == com.nuvio.tv.livetv.record.RecordingStatus.DONE && r.programStartMs > 0 &&
            r.programStartMs - air in -75 * 60_000L..200 * 60_000L && guideName(r.title) == name
    }
}
fun CalendarRepository.recordingById(id: String) = recorder.recordings.value.firstOrNull { it.id == id }
/** The address to play a finished recording from. */
fun CalendarRepository.recordingUrl(rec: com.nuvio.tv.livetv.record.LiveTvRecording): String = recorder.playUrl(rec)
/** Where [e] stands with Live TV (badges, and what its menu offers). */
fun CalendarRepository.liveStatus(e: CalendarEntry): CalendarLiveStatus {
    if (e.kind == CalendarKind.GAME) {
        return CalendarLiveStatus(recording = channelsOf(e).any { isRecording(it) })
    }
    val opts = channelsOf(e)
    val list = plans.value
    val rem = reminders.value
    val key = episodeKey(e)
    return CalendarLiveStatus(
        recording = opts.any { isRecording(it) },
        series = e.kind == CalendarKind.EPISODE && (list.any { it.kind == CalendarPlan.SERIES && it.contentId == e.contentId } ||
            opts.any { scheduler.seriesFor(it.channelKey, it.title) != null }),
        reminder = opts.any { h -> rem.any { it.channelKey == h.channelKey && it.startMs == h.startMs } },
        waitRecord = list.any { it.kind == CalendarPlan.RECORD && it.id == key },
        waitRemind = list.any { it.kind == CalendarPlan.REMIND && it.id == key },
        recordedId = recordingOf(e)?.id
    )
}
/** True when [e] could still get a "when it's in my guide" plan: a TV episode, still to air, not in the guide yet. */
fun CalendarRepository.canWaitForGuide(e: CalendarEntry): Boolean =
    e.kind == CalendarKind.EPISODE && !e.streaming && e.airMs != null && e.airMs > System.currentTimeMillis() &&
        channelsOf(e).isEmpty() && liveRepo.channels.value.isNotEmpty()
/** Sets or cancels a reminder for [e] on [hit]'s channel. Returns a message to show. */
suspend fun CalendarRepository.toggleReminder(e: CalendarEntry, hit: CalendarGuideHit): String {
    val exists = reminders.value.any { it.channelKey == hit.channelKey && it.startMs == hit.startMs }
    return if (exists) {
        prefs.removeReminder(hit.channelKey, hit.startMs)
        text(R.string.iptv_sports_reminder_cancelled)
    } else {
        prefs.addReminder(com.nuvio.tv.livetv.model.Reminder(hit.channelKey, hit.channelName, hit.title.ifBlank { e.title }, hit.startMs))
        text(R.string.iptv_calendar_reminder_set, e.title, hit.channelName)
    }
}
/** Sets or cancels "record / remind me when it's in my guide" for [e]. Returns a message to show. */
suspend fun CalendarRepository.toggleWait(e: CalendarEntry, kind: String): String {
    val key = episodeKey(e)
    var on = false
    prefs.editCalendarPlans { raw ->
        val list = CalendarPlan.decode(raw)
        val existing = list.firstOrNull { it.id == key && it.kind == kind }
        on = existing == null
        CalendarPlan.encode(
            if (existing != null) list - existing
            else list + CalendarPlan(key, kind, e.contentId, e.title, e.network, e.season, e.episode, e.sourceAirMs)
        )
    }
    if (on) ensureOnCalendar(e)
    return if (on) {
        if (kind == CalendarPlan.RECORD) text(R.string.iptv_calendar_wait_record_set, e.title)
        else text(R.string.iptv_calendar_wait_remind_set, e.title)
    } else text(R.string.iptv_calendar_wait_cancelled)
}
/**
 * Records every new episode of [e]'s show as each one shows up in your guide (only new
 * episodes: not repeats), or stops it. Returns a message to show.
 */
suspend fun CalendarRepository.toggleSeries(e: CalendarEntry): String {
    val id = CalendarPlan.seriesId(e.contentId)
    var stopped: CalendarPlan? = null
    prefs.editCalendarPlans { raw ->
        val list = CalendarPlan.decode(raw)
        val existing = list.firstOrNull { it.id == id }
        stopped = existing
        CalendarPlan.encode(if (existing != null) list - existing else list + CalendarPlan(id, CalendarPlan.SERIES, e.contentId, e.title, e.network))
    }
    val gone = stopped
    if (gone != null) {
        // Recordings it set that haven't happened yet go too.
        val now = System.currentTimeMillis()
        gone.done.forEach { tag ->
            val ch = tag.substringBeforeLast('|')
            val start = tag.substringAfterLast('|').toLongOrNull() ?: return@forEach
            if (start > now) scheduler.cancel(ch, start)
        }
        return text(R.string.iptv_calendar_series_stopped, e.title)
    }
    ensureOnCalendar(e)
    applyPlans()
    return text(R.string.iptv_calendar_series_recording, e.title)
}
/** A plan needs the show on the Calendar (to know its episodes): its bell is rung if it isn't. */
internal suspend fun CalendarRepository.ensureOnCalendar(e: CalendarEntry) {
    if (_state.value.entries.any { it.contentId == e.contentId && it.kind == CalendarKind.EPISODE }) return
    if (isFollowed(e.contentId)) return
    toggleFollow(CalendarFollow(id = e.contentId, type = "series", name = e.title, poster = e.poster, background = e.background,
        imdbId = e.contentId.takeIf { it.startsWith("tt") }, addonBaseUrl = e.addonBaseUrl))
}
/** Carries out the plans whose episodes are now in your guide. */
internal suspend fun CalendarRepository.applyPlans() = planLock.withLock {
    val list = plans.value
    if (list.isEmpty()) return@withLock
    val now = System.currentTimeMillis()
    val entries = _state.value.entries + _airing.value.entries
    val drop = HashSet<String>()
    val added = HashMap<String, List<String>>()
    for (p in list) {
        when (p.kind) {
            CalendarPlan.RECORD, CalendarPlan.REMIND -> {
                // Long past: forget it.
                if (p.airMs != null && p.airMs < now - 6 * CalendarSources.HOUR) { drop += p.id + "#" + p.kind; continue }
                val e = entries.firstOrNull { episodeKey(it) == p.id && channelsOf(it).isNotEmpty() } ?: continue
                val hit = bestHit(e) ?: continue
                if (hit.stopMs <= now) continue
                if (p.kind == CalendarPlan.RECORD) {
                    if (channelsOf(e).none { isRecording(it) }) {
                        val ch = channelOf(hit) ?: continue
                        scheduler.add(ch, EpgProgram(startMs = hit.startMs, stopMs = hit.stopMs, title = hit.title.ifBlank { e.title }))
                    }
                } else if (reminders.value.none { it.channelKey == hit.channelKey && it.startMs == hit.startMs }) {
                    prefs.addReminder(com.nuvio.tv.livetv.model.Reminder(hit.channelKey, hit.channelName, hit.title.ifBlank { e.title }, hit.startMs))
                }
                LiveTvLoadReport.add("Calendar: ${e.title} ${e.episodeCode.orEmpty()} is in the guide: ${if (p.kind == CalendarPlan.RECORD) "set to record" else "reminder set"} on ${hit.channelName}")
                drop += p.id + "#" + p.kind
            }
            CalendarPlan.SERIES -> {
                val newTags = ArrayList<String>()
                entries.filter { it.kind == CalendarKind.EPISODE && it.contentId == p.contentId && !it.streaming }
                    .distinctBy { episodeKey(it) }
                    .forEach { e ->
                        val hit = bestHit(e) ?: return@forEach
                        if (hit.startMs <= now) return@forEach
                        val tag = "${hit.channelKey}|${hit.startMs}"
                        if (tag in p.done || channelsOf(e).any { isRecording(it) }) return@forEach
                        val ch = channelOf(hit) ?: return@forEach
                        scheduler.add(ch, EpgProgram(startMs = hit.startMs, stopMs = hit.stopMs, title = hit.title.ifBlank { e.title }))
                        newTags += tag
                        LiveTvLoadReport.add("Calendar: new episode of ${e.title} (${e.episodeCode.orEmpty()}) set to record on ${hit.channelName}")
                    }
                if (newTags.isNotEmpty()) added[p.id] = newTags
            }
        }
    }
    if (drop.isEmpty() && added.isEmpty()) return@withLock
    prefs.editCalendarPlans { raw ->
        CalendarPlan.encode(CalendarPlan.decode(raw).mapNotNull { p ->
            when {
                p.id + "#" + p.kind in drop -> null
                // Only the last hundred kept: enough to never record the same airing twice.
                added[p.id] != null -> p.copy(done = (p.done + added[p.id]!!).takeLast(100))
                else -> p
            }
        })
    }
}

// ------------------------------------------------------------------ the bell in Live TV
