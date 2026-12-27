package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.data.fillStalkerGuide
import com.nuvio.tv.livetv.data.warmGuideWhileWatching
import com.nuvio.tv.livetv.data.loadChannelWindow
import com.nuvio.tv.livetv.data.unassignedChannels
import com.nuvio.tv.livetv.data.menuPrograms
import com.nuvio.tv.livetv.data.CatchupUrlBuilder
import com.nuvio.tv.livetv.data.LiveTvRepository
import com.nuvio.tv.livetv.data.ensureBrowseRange
import com.nuvio.tv.livetv.data.fillPastShows
import com.nuvio.tv.livetv.data.listingsBetween
import com.nuvio.tv.livetv.data.loadChannelsNow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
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
import android.content.Context
import androidx.annotation.StringRes
import com.nuvio.tv.R
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.livetv.data.archiveCovers
import com.nuvio.tv.livetv.model.GuideListings
import androidx.collection.MutableScatterSet
import com.nuvio.tv.livetv.data.BackgroundWork
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.buffer


/**
 * A channel's past shows that catch-up can still replay, read from the stored guide for its catch-up days (the
 * guide keeps only now/next and browsed hours in memory), with the guide's time shift; newest first.
 */
internal fun LiveTvViewModel.pastShows(channel: LiveChannel) = kotlinx.coroutines.flow.flow<List<EpgProgram>> {
    val c = channel.catchup ?: return@flow emit(emptyList<EpgProgram>())
    val now = System.currentTimeMillis()
    val config = settings.value
    val shift = config.epgOffsetMinutes * 60_000L
    val hours = minOf(config.epgPastHours.coerceAtLeast(1), c.days.coerceIn(1, 14) * 24)
    val from = now - hours * 3_600_000L
    val profile = activeProfileId.value
    suspend fun read() = repository.listingsBetween(channel.key, from - shift, now - shift)
        .map { if (shift == 0L) it else it.copy(startMs = it.startMs + shift, stopMs = it.stopMs + shift) }
    fun playable(rows: List<EpgProgram>) = rows
        .filter { it.startMs >= from && it.stopMs <= now && CatchupUrlBuilder.isAvailable(channel, it, now) }
        .distinctBy { it.startMs }
        .sortedByDescending { it.startMs }

    val stored = read()
    if (activeProfileId.value != profile) return@flow
    val saved = playable(stored)
    // Check coverage before trimming the shows that cross either edge of the requested hours.
    if (archiveCovers(stored, channel, from, now)) return@flow emit(saved)
    if (saved.isNotEmpty()) emit(saved)
    repository.fillPastShows(channel)
    if (activeProfileId.value == profile) {
        val updated = playable(read())
        if (activeProfileId.value == profile) emit(updated)
    }
}.flowOn(Dispatchers.IO)
/** Guide scrolled ahead or back: load those hours from the guide database if needed. */
internal val LiveTvViewModel.guideIsPartial get() = repository.guideIsPartial
internal suspend fun LiveTvViewModel.menuPrograms(key: String, offset: Int) = repository.menuPrograms(key, offset)

internal suspend fun LiveTvViewModel.unassignedChannels(channels: List<LiveChannel>) = repository.unassignedChannels(channels)

internal suspend fun LiveTvViewModel.loadChannelWindow(keys: List<String>) {
    val playing = playback.playingChannel?.key
    repository.loadChannelWindow(if (playing == null || playing in keys) keys else keys + playing)
}

internal fun LiveTvViewModel.requestSearchChannels(keys: List<String>) = repository.loadChannelsNow(keys)
fun LiveTvViewModel.ensureGuideRange(fromMs: Long, toMs: Long, channelKeys: List<String>) {
    val shift = settings.value.epgOffsetMinutes * 60_000L
    repository.ensureRange(fromMs - shift, toMs - shift, channelKeys)
}

internal fun LiveTvViewModel.requestGuidePage(fromMs: Long, toMs: Long, channelKeys: List<String>): kotlinx.coroutines.Job? {
    val shift = settings.value.epgOffsetMinutes * 60_000L
    return repository.ensureBrowseRange(fromMs - shift, toMs - shift, channelKeys, rolling = true)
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
    val guideNow = nowMs - shift
    return repository.searchAirings(query, channels.map { it.key }, from, to, limit = 150) { key, p ->
        p.stopMs > guideNow || byKey[key]?.let { CatchupUrlBuilder.isAvailable(it, p, guideNow) } == true
    }.mapNotNull { (key, p) ->
        val ch = byKey[key] ?: return@mapNotNull null
        ch to if (shift == 0L) p else p.copy(startMs = p.startMs + shift, stopMs = p.stopMs + shift)
    }
}
suspend fun LiveTvViewModel.searchUpcomingGuide(query: String, channelKeys: List<String>, nowMs: Long, windowMs: Long): Map<String, EpgProgram> {
    val shift = settings.value.epgOffsetMinutes * 60_000L
    val found = repository.searchListings(query, channelKeys, nowMs - shift, nowMs + windowMs - shift)
    return if (shift == 0L) found else found.mapValues { (_, p) -> p.copy(startMs = p.startMs + shift, stopMs = p.stopMs + shift) }
}
internal suspend fun LiveTvViewModel.ensureGroupFullRange(channelKeys: List<String>) = repository.ensureFullRange(channelKeys)

internal suspend fun LiveTvViewModel.warmGuideWhileWatching(key: String) {
    val ui = uiState.value
    repository.warmGuideWhileWatching(key, ui.channels, ui.allVisibleChannels)
}
/** A channel's full schedule (overlay mode's days, catch-up). */
fun LiveTvViewModel.ensureChannelSchedule(channelKey: String) {
    repository.ensureChannelSchedule(channelKey)
    displayChannels.value.firstOrNull { it.key == ChannelPlacement.baseKeyOf(channelKey) }?.let { repository.loadXtreamArchive(listOf(it)) }
}
fun LiveTvViewModel.ensureSchedulePreview(channelKey: String) = repository.ensureSchedulePreview(channelKey)
fun LiveTvViewModel.releaseScheduleViewport() = repository.releaseScheduleViewport()
/** Past listings from the Xtream catch-up archive for these channels (browsing back). */
fun LiveTvViewModel.loadCatchupArchive(channels: List<LiveChannel>) = repository.loadXtreamArchive(channels)

internal suspend fun LiveTvViewModel.fillGuideHistory(channel: LiveChannel, from: Long, before: Long) {
    val shift = settings.value.epgOffsetMinutes * 60_000L
    repository.fillGuideHistory(channel, from - shift, before - shift)
}
/** Listings from the Xtream API for channels the guide file has nothing for. */
fun LiveTvViewModel.loadMissingListings(channels: List<LiveChannel>) = repository.loadXtreamArchive(channels, missingOnly = true)

internal suspend fun LiveTvViewModel.fillStalkerGuide(channels: List<LiveChannel>, at: Long) =
    repository.fillStalkerGuide(channels, at)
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

// ------------------------------------------------------------ Fix match (guide)

/**
 * Titles picked by hand with Fix match. One pick per show or movie name: the same pick as
 * Recordings uses, so fixing it in the guide fixes its recordings too, and the other way round.
 */
val LiveTvViewModel.matchFixes: kotlinx.coroutines.flow.StateFlow<Map<String, com.nuvio.tv.livetv.data.LiveTvPosterResolver.Hit>> get() = titleFixes.fixes

/** The pick for this program's name, if one is set. */
internal fun LiveTvViewModel.fixFor(title: String): com.nuvio.tv.livetv.data.LiveTvPosterResolver.Hit? =
    titleFixes.fixes.value[com.nuvio.tv.livetv.data.TitleMatchFixes.recordingKey(title)]

/** The poster of the title picked with Fix match for this name, if one is set. */
internal fun LiveTvViewModel.fixedPoster(title: String): String? = fixFor(title)?.meta?.let { it.rawPosterUrl ?: it.poster }

/** Shows and movies for the Fix match search. */
internal suspend fun LiveTvViewModel.searchMatches(text: String, series: Boolean?, year: Int?) = titleFixes.search(text, series, year)

/** Every listing named [title] (and its recordings) uses [picked]; null goes back to automatic. */
internal fun LiveTvViewModel.setMatch(title: String, picked: com.nuvio.tv.livetv.data.TitleMatchFixes.Candidate?) {
    viewModelScope.launch {
        val hit = picked?.let { titleFixes.toHit(it) }
        titleFixes.set(com.nuvio.tv.livetv.data.TitleMatchFixes.recordingKey(title), hit, picked?.tmdbId)
    }
}

/** Whether Fix match is offered for this program (not for games and other sports). */
internal fun LiveTvViewModel.canFixMatch(program: EpgProgram?, channel: LiveChannel?): Boolean =
    program != null && !LiveTvRepository.isPlaceholderTitle(program.title) &&
        !com.nuvio.tv.livetv.data.LiveTvPosterResolver.isSports(channel, program)
