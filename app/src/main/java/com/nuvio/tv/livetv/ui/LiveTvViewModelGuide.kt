package com.nuvio.tv.livetv.ui

import androidx.lifecycle.viewModelScope
import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import com.nuvio.tv.livetv.data.applyEpgChanges
import com.nuvio.tv.livetv.data.ensureChannelSchedule
import com.nuvio.tv.livetv.data.ensureEpgDetails
import com.nuvio.tv.livetv.data.ensureFullRange
import com.nuvio.tv.livetv.data.ensureRange
import com.nuvio.tv.livetv.data.ensureSchedulePreview
import com.nuvio.tv.livetv.data.loadXtreamArchive
import com.nuvio.tv.livetv.data.releaseScheduleViewport
import com.nuvio.tv.livetv.data.rematchEpg
import com.nuvio.tv.livetv.data.searchAirings
import com.nuvio.tv.livetv.data.searchListings
import com.nuvio.tv.livetv.data.setEpgOverride

/** Guide scrolled ahead or back: load those hours from the guide database if needed. */
fun LiveTvViewModel.ensureGuideRange(fromMs: Long, toMs: Long, channelKeys: List<String>) {
    val shift = settings.value.epgOffsetMinutes * 60_000L
    repository.ensureRange(fromMs - shift, toMs - shift, channelKeys)
}
/**
 * Every airing of a show in the guide: from as far back as catch-up or the past kept goes, to
 * the guide's last day. (channel, show) pairs, soonest first, with the guide's time shift.
 */
suspend fun LiveTvViewModel.searchGuideAirings(query: String, channels: List<LiveChannel>, nowMs: Long): List<Pair<LiveChannel, EpgProgram>> {
    val s = settings.value
    val shift = s.epgOffsetMinutes * 60_000L
    val byKey = channels.associateBy { it.key }
    val from = nowMs - s.epgPastHours.coerceAtLeast(1) * 3_600_000L - shift
    val to = nowMs + s.epgFutureDays.coerceAtLeast(1) * 24 * 3_600_000L - shift
    return repository.searchAirings(query, channels.map { it.key }, from, to, limit = 150).mapNotNull { (key, p) ->
        val ch = byKey[key] ?: return@mapNotNull null
        ch to if (shift == 0L) p else p.copy(startMs = p.startMs + shift, stopMs = p.stopMs + shift)
    }
}
suspend fun LiveTvViewModel.searchUpcomingGuide(query: String, channelKeys: List<String>, nowMs: Long, windowMs: Long): Map<String, EpgProgram> {
    val shift = settings.value.epgOffsetMinutes * 60_000L
    val found = repository.searchListings(query, channelKeys, nowMs - shift, nowMs + windowMs - shift)
    return if (shift == 0L) found else found.mapValues { (_, p) -> p.copy(startMs = p.startMs + shift, stopMs = p.stopMs + shift) }
}
/** The group on screen: its listings for every day the guide keeps (see the repository). */
fun LiveTvViewModel.ensureGroupFullRange(channelKeys: List<String>) = repository.ensureFullRange(channelKeys)
/** A channel's full schedule (overlay mode's days, catch-up). */
fun LiveTvViewModel.ensureChannelSchedule(channelKey: String) {
    repository.ensureChannelSchedule(channelKey)
    displayChannels.value.firstOrNull { it.key == ChannelPlacement.baseKeyOf(channelKey) }?.let { repository.loadXtreamArchive(listOf(it)) }
}
fun LiveTvViewModel.ensureSchedulePreview(channelKey: String) = repository.ensureSchedulePreview(channelKey)
fun LiveTvViewModel.releaseScheduleViewport() = repository.releaseScheduleViewport()
/** Past listings from the Xtream catch-up archive for these channels (browsing back). */
fun LiveTvViewModel.loadCatchupArchive(channels: List<LiveChannel>) = repository.loadXtreamArchive(channels)
/** Listings from the Xtream API for channels the guide file has nothing for. */
fun LiveTvViewModel.loadMissingListings(channels: List<LiveChannel>) = repository.loadXtreamArchive(channels, missingOnly = true)
/** Assign EPG: make sure the full guide-channel lists are loaded (the saved guide skips them). */
fun LiveTvViewModel.ensureEpgDetails() = repository.ensureEpgDetails()
internal fun LiveTvViewModel.notePendingEpg(key: String, a: com.nuvio.tv.livetv.model.EpgAssignment?) {
    synchronized(pendingEpg) { pendingEpg[key] = a }
    epgChangesPending = true
    scheduleEpgCommit()
}
fun LiveTvViewModel.setChannelEpg(channel: LiveChannel, sourceId: String, xmltvId: String) = viewModelScope.launch {
    val a = com.nuvio.tv.livetv.model.EpgAssignment(sourceId, xmltvId)
    prefs.setEpgOverride(channel.key, a)
    notePendingEpg(channel.key, a)
}
/**
 * Applies Assign EPG changes a moment after the last one, so the guide shows them while the
 * panel is still open (they used to wait for the panel to close, which looked like nothing
 * happened). Several quick changes in a row still mean one rebuild.
 */
internal fun LiveTvViewModel.scheduleEpgCommit() {
    epgCommitJob?.cancel()
    epgCommitJob = viewModelScope.launch {
        delay(1_500)
        commitEpgChanges()
    }
}
/**
 * Applies the Assign EPG changes in one go. Rebuilding the guide after every single change
 * made assigning many channels slow; now it happens once, when you close the panel.
 */
fun LiveTvViewModel.commitEpgChanges() {
    if (!epgChangesPending) return
    epgChangesPending = false
    val changes = synchronized(pendingEpg) { HashMap(pendingEpg).also { pendingEpg.clear() } }
    // Only the changed channels are updated (see applyEpgChanges); full re-match otherwise.
    if (changes.isEmpty()) repository.rematchEpg() else repository.applyEpgChanges(changes)
}
/** Re-downloads every guide and rebuilds the assignable channel lists. */
fun LiveTvViewModel.fullEpgScan() = repository.refreshEpgOnly()
fun LiveTvViewModel.resetChannelEpg(channel: LiveChannel) = viewModelScope.launch {
    prefs.setEpgOverride(channel.key, null)
    notePendingEpg(channel.key, null)
}
/**
 * "Unassign" in Assign EPG: the channel shows no guide at all (it used to only undo a
 * hand-picked guide, so automatically matched channels didn't change). Pressed again on an
 * unassigned channel, it goes back to automatic matching.
 */
fun LiveTvViewModel.unassignChannelEpg(channel: LiveChannel) = viewModelScope.launch {
    val cur = prefs.userState.first().epgOverrides[channel.key]
    val next = if (cur?.isNone == true) null else com.nuvio.tv.livetv.model.EpgAssignment.None
    prefs.setEpgOverride(channel.key, next)
    notePendingEpg(channel.key, next)
}
