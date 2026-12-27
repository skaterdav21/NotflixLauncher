package com.nuvio.tv.livetv.sports

import com.nuvio.tv.livetv.data.revision
import com.nuvio.tv.livetv.ui.filterOrSame
import android.util.Log
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvLoadReport
import com.nuvio.tv.livetv.parental.ParentalControls
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import com.nuvio.tv.R
import com.nuvio.tv.livetv.data.guideReadBusy
import com.nuvio.tv.livetv.sports.SportsRepository.GameSearch
import com.nuvio.tv.livetv.sports.SportsRepository.GamesKey
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.HOUR
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.MINUTE
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.MIN_FULL_MATCH_GAP
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.QUICK_MATCH_GAP
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.SAFETY_ROUND
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.TAG
import com.nuvio.tv.livetv.data.BackgroundWork
import com.nuvio.tv.livetv.data.isSmallLiveTvHeap
import com.nuvio.tv.ui.screens.settings.MemoryBudget

/**
 * Finding channels for the games is heavy (it reads the whole guide), so it only runs when
 * something it depends on has really changed: the games (a new game, a start time moved, a
 * network added), your channels, the guide itself being replaced, Sports settings or
 * follows, a new day, or a Fix Channel pick. Plus one round every few hours as a safety
 * net. It used to run every 15 minutes and after every automatic playlist / guide check,
 * even when nothing was new, and that work made video stutter on slower boxes.
 * Never while video is playing full screen (Live TV or Nuvio's player), unless you're on the
 * Sports page: it waits until you're back in the guide or the menus.
 */
@OptIn(FlowPreview::class)
internal suspend fun SportsRepository.matchLoop() {
    val trigger = combine(
        // The games: only what changes the search (not scores or clocks). Numbers instead of
        // a list of ~1000 strings each time the feed updates: which games there are, and their
        // details (start times, how many networks listed). The details move often while games
        // are on (a network added, a time nudged), so on their own they only get a quick match.
        combine(events, known, settings, listingContext, reminderContext) { current, all, s, context, reminders ->
            val now = System.currentTimeMillis()
            SportsMatchingEvents.select(current, SportsEventListings.withContext(all, context + reminders, now), s, now)
        }.map { list ->
            var games = 17L
            var details = 17L
            var n = 0
            for (e in list) {
                if (e.source == EventSource.GUIDE) continue
                games = games * 31 + e.id.hashCode()
                details = details * 31 + e.startMs; details = details * 31 + e.broadcasts.size
                n++
            }
            GamesKey(n, games, details)
        }.distinctUntilChanged(),
        // Your channels (any added, removed or renamed in a playlist update).
        channelStore.allDisplayChannels.map { list ->
            var h = 17L
            for (c in list) h = h * 31 + c.key.hashCode()
            list.size to h
        }.distinctUntilChanged(),
        // Changing your channel order doesn't search again: the shown lists follow it at once
        // (see [matches]), and the next search uses it to pick which channels a game keeps.
        settings.map {
            listOf(it.networkChannels, it.eventChannels, it.teamChannels, it.leagueChannels, it.blocked,
                it.bestChannelFirst, it.hiddenLeagues, it.region, it.preferredGroups)
        }.distinctUntilChanged(),
        follows.map { Triple(it.words, it.leagues, it.excludedGuideTitles) }.distinctUntilChanged(),
        // Live TV ready, and the guide really replaced (not every update check that found nothing new).
        combine(liveRepo.status.map { it.loadedOnce }, liveRepo.guideGeneration) { a, b -> a to b }.distinctUntilChanged()
    ) { a, b, c, d, e -> listOf(a, b, c, d, e) }
    var lastRun = 0L
    scope.launch {
        // Safety net: a round every few hours, in case something changed that we didn't hear about.
        while (true) {
            delay(15 * MINUTE)
            com.nuvio.tv.core.launcher.LauncherInFront.await()
            if (System.currentTimeMillis() - lastRun > SAFETY_ROUND) kickMatch("a few hours since the last search")
        }
    }
    scope.launch {
        // A new day: "yesterday to tomorrow" moves on, so other games come into range.
        while (true) {
            delay((dayStart(1) + MINUTE - System.currentTimeMillis()).coerceAtLeast(MINUTE))
            com.nuvio.tv.core.launcher.LauncherInFront.await()
            kickMatch("a new day")
        }
    }
    scope.launch {
        // A round put off because Live TV was busy updating: run it once the update is done.
        liveRepo.status.map { it.loading }.distinctUntilChanged().collect { loading ->
            if (!loading && matchMissed) kickMatch("Live TV update done")
        }
    }
    // A playlist turned off (or its live channels switched off) or deleted: its channels leave
    // every game right now, and the full search follows without waiting its usual 10 minutes.
    // The quick search only ever adds channels, so without this they stayed until the next
    // full search.
    scope.launch {
        var known: Set<String>? = null
        prefs.playlists.collect { list ->
            val ids = list.mapTo(HashSet()) { it.id }
            val gone = list.filter { !it.liveEnabled }.mapTo(HashSet()) { it.id }
            known?.let { gone += it - ids }
            known = ids
            if (gone.isNotEmpty() && dropMatchesOf(gone)) {
                playlistOffPending = true
                pickPending = true
                kickMatch("a playlist was turned off")
            }
        }
    }
    // Last time's matches straight away (the games, the channels), so the page isn't empty
    // while the new round runs.
    scope.launch {
        val saved = withContext(Dispatchers.IO) { runCatching { File(dir, "matches.json").takeIf { it.exists() }?.readText() }.getOrNull() }
        if (saved != null) {
            val all = channelStore.allDisplayChannels.first { it.isNotEmpty() }
            if (_matches.value.isEmpty() || synchronized(gameSearches) { gameSearches.isNotEmpty() }) runCatching { restoreMatches(saved, all) }
        }
        val searchedDuringRestore = synchronized(gameSearches) { initialMatchesRead = true; gameSearches.isNotEmpty() }
        if (searchedDuringRestore) sportsCatching { saveMatches() }
        // The guide-only sports those matches belong to, from the last search of this guide.
        runCatching { restoreSavedGuideEvents() }.onFailure {
            if (it is kotlinx.coroutines.CancellationException) throw it
            Log.w(TAG, "Saved guide events unavailable", it)
        }
    }
    // Not before the saved games are read: a search with no games found nothing, then ran again.
    cacheLoaded.first { it }
    // What the last full search was run for, to tell a real change from games' details moving.
    var lastFullKey: List<Any?>? = null
    var lastFullKick = -1
    var lastFullAt = 0L
    var lastQuickAt = 0L
    // The stored guide the last full search read: a guide read back from storage at start
    // (or any reload with the same listings) isn't a new guide.
    var lastFullRev: Long? = null
    // The last full search from before the app was closed, if its results were kept: when
    // nothing it depends on has changed since, the app's opening doesn't search again.
    var startStamp = withContext(Dispatchers.IO) { readMatchStamp() }
    combine(trigger, matchKick, matchRetry) { t, k, _ -> t to k }.debounce { if (_matches.value.isEmpty()) 0L else 1_500L }.collect { (key, kick) ->
        // Put off (not lost): it runs when the app is back in front / the update is done.
        if (!foreground.value && viewers.value == 0) { matchMissed = true; return@collect }
        if (!settings.value.showInSidebar && viewers.value == 0) { matchMissed = true; return@collect }
        val status = liveRepo.status.value
        // Never the very first match against a playlist that's still importing: it would
        // both fight the import for the database (which is what made this take minutes) and
        // match against a guide that isn't fully there yet (so real channels get missed).
        if (!status.loadedOnce) { matchMissed = true; return@collect }
        if (status.loading && !status.quiet && _matches.value.isNotEmpty() && !pickPending) { matchMissed = true; return@collect }
        // Optional matching waits outside the shared heavy-work lock while a movie plays;
        // recordings and required score updates remain free to run.
        val held = BackgroundWork.onDemandPlaying.value || matchMissed
        BackgroundWork.awaitOnDemandIdle()
        if (held && viewers.value == 0) {
            delay(1_200)
            BackgroundWork.awaitOnDemandIdle()
        }
        // Cleared when the full search starts (below), so a pick made while it waits still counts.
        val picked = pickPending
        val firstSearch = _matches.value.isEmpty()
        // The first guide build can take minutes. Show simple matches for live games
        // as soon as the playlist is ready, then wait for the guide to finish.
        if (firstSearch &&
            (com.nuvio.tv.livetv.data.BackgroundWork.guideBuilding.value || liveRepo.guideReadBusy())) {
            if (!matchOrDefer(quickOnly = true)) return@collect
        }
        // The very first search (nothing shown yet) waits for the start-up guide read to finish:
        // both work on the same guide database, which made the search take many minutes, and
        // the guide isn't all there yet anyway.
        // Same while the guide is being built (a first setup, or new guide files): searching
        // before it's in found channels for only a few games.
        if (firstSearch && com.nuvio.tv.livetv.data.BackgroundWork.guideBuilding.value) {
            _matching.value = true
            val w0 = System.currentTimeMillis()
            kotlinx.coroutines.withTimeoutOrNull(10 * 60_000L) {
                com.nuvio.tv.livetv.data.BackgroundWork.guideBuilding.first { !it }
            }
            _matching.value = false
            LiveTvLoadReport.add("Sports matching waited ${(System.currentTimeMillis() - w0) / 1000} s for the guide to be built")
        }
        if (firstSearch && liveRepo.guideReadBusy()) {
            _matching.value = true
            var waited = 0
            while (liveRepo.guideReadBusy() && waited < 300_000) { delay(1_000); waited += 1_000 }
            _matching.value = false
            if (waited > 0) LiveTvLoadReport.add("Sports matching waited ${waited / 1000} s for the guide to finish loading")
        }
        // "Start in Full Screen": not while the last channel is starting / playing full screen.
        com.nuvio.tv.livetv.data.BackgroundWork.awaitLiveHold()
        // Not while video is playing full screen (unless you're on the Sports page).
        awaitNotWatching()
        matchMissed = false
        val rev = withContext(Dispatchers.IO) { runCatching { guideDb.revision() }.getOrNull() }
        // Opening the app: last time's search (shown already) still fits when the games, your
        // channels, Sports settings, follows, the stored guide and the app are all the same,
        // and it ran today, within the last few hours. Then only the quick top-up runs; any
        // real change still brings the full search, as does the usual round every few hours.
        val stamp = startStamp
        startStamp = null
        if (stamp != null && lastFullKey == null && !firstSearch && !picked && rev != null) {
            val now = System.currentTimeMillis()
            if (stamp.inputs == matchInputs(key) && stamp.guide == rev &&
                stamp.build == com.nuvio.tv.BuildConfig.VERSION_CODE.toLong() &&
                now - stamp.at in 0 until SAFETY_ROUND && stamp.at >= dayStart(0)) {
                lastFullKey = key
                lastFullKick = kick
                lastFullAt = stamp.at
                lastFullRev = rev
                lastRun = stamp.at
                lastMatchAt = stamp.at
                LiveTvLoadReport.add("Sports matching: last search (${(now - stamp.at) / MINUTE} min ago) still fits, no new search at start")
                if (now - lastQuickAt >= QUICK_MATCH_GAP) {
                    if (!matchOrDefer(quickOnly = true)) return@collect
                    lastQuickAt = System.currentTimeMillis()
                }
                return@collect
            }
        }
        // Only the details of games already listed moved (a score update brought a network or
        // a nudged start time): the quick match (no guide read), at most every 2 minutes. The
        // next full search picks the details up. A full search for every such wiggle ran one
        // after another all afternoon on busy sports days, keeping slower boxes busy.
        val games = key.firstOrNull() as? GamesKey
        val lastGames = lastFullKey?.firstOrNull() as? GamesKey
        val sameAsLastFull = lastFullKey != null && kick == lastFullKick &&
            key.subList(1, 4) == lastFullKey?.subList(1, 4) &&
            (key.getOrNull(4) == lastFullKey?.getOrNull(4) || (rev != null && rev == lastFullRev)) &&
            games?.count == lastGames?.count && games?.games == lastGames?.games
        if (!firstSearch && !picked && sameAsLastFull) {
            if (System.currentTimeMillis() - lastQuickAt >= QUICK_MATCH_GAP) {
                if (!matchOrDefer(quickOnly = true)) return@collect
                lastQuickAt = System.currentTimeMillis()
            }
            return@collect
        }
        val why = when {
            firstSearch -> "first search"
            picked -> if (playlistOffPending) "a playlist was turned off" else "a channel pick"
            lastFullKey == null -> kickReason ?: "app start"
            kick != lastFullKick -> kickReason ?: "asked again"
            games?.count != lastGames?.count || games?.games != lastGames?.games -> "games added or removed"
            key.getOrNull(1) != lastFullKey?.getOrNull(1) -> "your channels changed"
            key.getOrNull(2) != lastFullKey?.getOrNull(2) -> "Sports settings changed"
            key.getOrNull(3) != lastFullKey?.getOrNull(3) -> "follows changed"
            else -> "new guide"
        }
        // A real change soon after the last full search: quick channels now, the full search
        // once 10 minutes have passed since the last one (a channel pick doesn't wait).
        val wait = MIN_FULL_MATCH_GAP - (System.currentTimeMillis() - lastFullAt)
        if (!firstSearch && !picked && lastFullAt > 0L && wait > 0L) {
            if (System.currentTimeMillis() - lastQuickAt >= QUICK_MATCH_GAP) {
                if (!matchOrDefer(quickOnly = true)) return@collect
                lastQuickAt = System.currentTimeMillis()
            }
            val until = System.currentTimeMillis() + wait
            while (System.currentTimeMillis() < until && !pickPending) delay(1_000)
            if (!foreground.value && viewers.value == 0) { matchMissed = true; return@collect }
            awaitNotWatching()
        }
        val playlistChanged = playlistOffPending
        pickPending = false
        playlistOffPending = false
        val t0 = System.currentTimeMillis()
        if (!matchOrDefer()) {
            if (picked) pickPending = true
            if (playlistChanged) playlistOffPending = true
            return@collect
        }
        // Only a completed search should throttle retries.
        lastRun = t0
        lastFullKey = key
        lastFullKick = kick
        lastFullAt = t0
        lastQuickAt = t0
        lastFullRev = rev
        lastMatchAt = System.currentTimeMillis()
        val took = lastMatchAt - t0
        if (took > 2_000) LiveTvLoadReport.add("Sports matching took ${took / 1000.0} s (page open: ${viewers.value > 0}; for: $why)")
        runCatching { saveMatches() }
        if (rev != null) withContext(Dispatchers.IO) {
            runCatching { writeMatchStamp(MatchStamp(t0, matchInputs(key), rev, com.nuvio.tv.BuildConfig.VERSION_CODE.toLong())) }
    }
    }
}

/** What a full search was run for, kept so the next app start can tell if anything changed. */
internal class MatchStamp(val at: Long, val inputs: Int, val guide: Long, val build: Long)

/**
 * The search's inputs as one number that reads the same after a restart: the games (not
 * their details), your channels, Sports settings and follows. Written out as text because
 * some settings' own hash numbers change from one app start to the next.
 */
internal fun SportsRepository.matchInputs(key: List<Any?>): Int {
    val games = key.firstOrNull() as? GamesKey
    return "${games?.count}/${games?.games}|${key.subList(1, 4)}".hashCode()
}

internal fun SportsRepository.readMatchStamp(): MatchStamp? = runCatching {
    val f = File(dir, "match_stamp.json")
    if (!f.exists() || !File(dir, "matches.json").exists()) return@runCatching null
    val o = org.json.JSONObject(f.readText())
    MatchStamp(o.getLong("at"), o.getInt("in"), o.getLong("rev"), o.getLong("build"))
}.getOrNull()

internal fun SportsRepository.writeMatchStamp(stamp: MatchStamp) {
    File(dir, "match_stamp.json").writeText(org.json.JSONObject()
        .put("at", stamp.at).put("in", stamp.inputs).put("rev", stamp.guide).put("build", stamp.build).toString())
}
internal fun SportsRepository.kickMatch(reason: String) { kickReason = reason; matchKick.value++ }
internal suspend fun SportsRepository.matchOrDefer(quickOnly: Boolean = false): Boolean = try {
    matchingCheckpoint()
    if (viewers.value == 0) {
        BackgroundWork.awaitLiveTune()
        BackgroundWork.awaitRemoteIdle()
    }
    if (quickOnly) runMatch(quickOnly = true)
    else com.nuvio.tv.livetv.data.BackgroundWork.heavy { runMatch() }
    true
} catch (deferred: SportsMatchDeferred) {
    // The matcher has already closed its cursor and released the heavy lock. Keep the
    // last complete result and retry the interrupted work against the latest inputs.
    matchMissed = true
    if (!BackgroundWork.onDemandPlaying.value) matchRetry.value++
    false
} catch (cancelled: kotlinx.coroutines.CancellationException) {
    throw cancelled
} catch (failure: Exception) {
    Log.w(TAG, "Sports matching failed", failure)
    false
}
/** Live TV full screen or Nuvio's player open: someone is watching. */
internal fun SportsRepository.watching(): Boolean =
    com.nuvio.tv.livetv.data.BackgroundWork.nuvioPlaying.value || com.nuvio.tv.livetv.ui.LiveTvFullscreen.active.value
/**
 * Video is playing: full screen or Nuvio's player, and on low-memory TVs also a Live TV
 * channel playing or starting anywhere (the guide's preview too).
 */
internal fun SportsRepository.videoBusy(): Boolean =
    watching() || (smallMemory && playback.state.value.let { it.channelKey != null && (it.isPlaying || it.isBuffering) })
/** Waits while [videoBusy]; the Sports page being open ends the wait. */
internal suspend fun SportsRepository.awaitVideoIdle() {
    if (viewers.value > 0 || !videoBusy()) return
    combine(
        com.nuvio.tv.livetv.data.BackgroundWork.nuvioPlaying,
        com.nuvio.tv.livetv.ui.LiveTvFullscreen.active,
        playback.state,
        viewers
    ) { _, _, _, v -> v > 0 || !videoBusy() }.first { it }
}
/** Low-memory TVs: the slower Sports work (week ahead, past days, schedules) waits for video to stop. */
internal suspend fun SportsRepository.awaitVideoIdleIfSmall() {
    if (smallMemory) awaitVideoIdle()
}
/** Waits while video plays full screen; the Sports page being open ends the wait. */
internal suspend fun SportsRepository.awaitNotWatching() {
    if (viewers.value > 0 || !videoBusy()) return
    val t0 = System.currentTimeMillis()
    awaitVideoIdle()
    // Back from the video: a moment for the guide / menu to settle first.
    if (viewers.value == 0) delay(5_000)
    LiveTvLoadReport.add("Sports matching waited ${(System.currentTimeMillis() - t0) / 1000} s while video was playing")
}
/** Saves which channels were matched to which games, to show right away next time. */
internal suspend fun SportsRepository.saveMatches() = withContext(Dispatchers.IO) { matchSaveLock.withLock { writeMatches() } }
internal fun SportsRepository.writeMatches() {
    val arr = org.json.JSONArray()
    for ((id, list) in _matches.value) {
        val o = org.json.JSONObject().put("id", id)
        val items = org.json.JSONArray()
        list.forEach { m ->
            items.put(org.json.JSONObject().put("k", m.channel.key).put("s", m.score).put("h", m.how.englishText()).put("hr", m.how.encode())
                .put("q", m.quality ?: org.json.JSONObject.NULL).put("c", m.catchup)
                .put("gt", m.program?.title ?: m.cachedGuideTitle).apply {
                    val program = m.program
                    if (m.channel.stalkerRef != null && program != null && m.catchup) {
                        val shift = guideShiftMs.value
                        put("gs", program.startMs - shift)
                        put("ge", program.stopMs - shift)
                    }
                })
        }
        arr.put(o.put("m", items))
    }
    File(dir, "matches.json").writeText(arr.toString())
}
internal fun SportsRepository.restoreMatches(text: String, all: List<LiveChannel>) {
    val arr = org.json.JSONArray(text)
    // Only the channels last time's games used, not a lookup of every channel.
    val wanted = HashSet<String>()
    for (i in 0 until arr.length()) {
        val items = arr.getJSONObject(i).getJSONArray("m")
        for (j in 0 until items.length()) wanted += items.getJSONObject(j).getString("k")
    }
    val chans = HashMap<String, LiveChannel>(wanted.size * 2)
    if (wanted.isNotEmpty()) all.forEach { if (it.key in wanted) chans[it.key] = it }
    val out = HashMap<String, List<ChannelMatch>>()
    for (i in 0 until arr.length()) {
        val o = arr.getJSONObject(i)
        val items = o.getJSONArray("m")
        val list = ArrayList<ChannelMatch>()
        for (j in 0 until items.length()) {
            val it = items.getJSONObject(j)
            val ch = chans[it.getString("k")] ?: continue
            val title = it.optString("gt").takeIf(String::isNotEmpty)
            val replay = if (ch.stalkerRef != null && title != null && it.has("gs") && it.has("ge"))
                stalkerReplay(guideDb, ch, it.optLong("gs"), it.optLong("ge"), title,
                    guideShiftMs.value, System.currentTimeMillis()) else null
            list += ChannelMatch(ch, it.getInt("s"), it.optString("hr").takeIf { hr -> hr.isNotEmpty() }?.let(MatchReason::decode)
                ?: MatchReason.fromEnglish(it.optString("h")), replay, if (it.isNull("q")) null else it.getString("q"),
                if (ch.stalkerRef != null) replay != null else it.optBoolean("c"), title)
        }
        if (list.isNotEmpty()) out[o.getString("id")] = list
    }
    if (out.isNotEmpty()) synchronized(gameSearches) {
        // A manual lookup can finish during startup, including a valid empty result.
        // Restore the other games without replacing what was just searched.
        _matches.update { current ->
            if (current.keys.any { it !in gameSearches }) current else (out - gameSearches.keys) + current
        }
        LiveTvLoadReport.add("Sports: read last time's channels for ${out.size} games while matching again")
    }
}
/** Takes the channels of these playlists off every game; true when any game lost one. */
internal fun SportsRepository.dropMatchesOf(sourceIds: Set<String>): Boolean {
    var changed = false
    _matches.update { prev ->
        val next = HashMap<String, List<ChannelMatch>>(prev.size)
        for ((id, list) in prev) {
            val kept = list.filter { it.channel.sourceId !in sourceIds }
            if (kept.size != list.size) changed = true
            if (kept.isNotEmpty()) next[id] = kept
        }
        if (changed) next else prev
    }
    return changed
}
// Nobody on the Sports page: low priority, out of the way of the guide and the video.
/** The channels Sports may show: not hidden or locked (channels you picked yourself always count). */
internal fun SportsRepository.matchChannels(live: com.nuvio.tv.livetv.model.LiveTvSettings, user: com.nuvio.tv.livetv.model.LiveUserState,
                          sp: SportsSettings = settings.value): List<LiveChannel> {
    // Channels you picked yourself (Fix Channel) count even in a hidden group (also
    // after the provider renamed them).
    val all = channelStore.allDisplayChannels.value
    val picked = SportsPickedChannels.keys(SportsPickedChannels.resolve(sp, all))
    // Nothing hidden or locked: the channel list itself, not another copy of it.
    return all.filterOrSame { ch ->
        !user.hidesPlaylistOf(ch) &&
        (ch.key in picked || (ch.key !in user.hiddenChannels && (sp.includeHiddenGroups || ch.groupId !in user.hiddenGroups))) &&
            !ParentalControls.isLocked(ch.groupId, ch.group, live, user.lockedGroups) &&
            !(ParentalControls.enabled(live) && live.lockAdultContent && ParentalControls.isAdult(ch.name))
    }
}
/**
 * At start: the sports found only in the guide last time (saved for this same guide) show
 * straight away with their channels, instead of after the first search round. Never reads
 * the guide; the next round replaces them.
 */
internal suspend fun SportsRepository.restoreSavedGuideEvents() = withContext(Dispatchers.Default) {
    channelStore.allDisplayChannels.first { it.isNotEmpty() }
    if (guideListings.value != null) return@withContext
    val live = prefs.settings.first()
    val user = prefs.userState.first()
    val channels = matchChannels(live, user, SportsSettings.fromJson(prefs.sportsSettingsJson.first())
        .copy(showInSidebar = prefs.sportsShowInSidebarNow()))
    if (channels.isEmpty()) return@withContext
    val f = SportsFollows.fromJson(prefs.sportsMineJson.first())
    val now = System.currentTimeMillis()
    val listings = matcher.guideListingsDays((-1..1).map { dayStart(it) to dayStart(it + 1) },
        SportsCatalog.all.filter { it.guideOnly }, f.words, channels.associateBy { it.key },
        live.epgOffsetMinutes * MINUTE, now, savedOnly = true)
    if (listings != null && guideListings.compareAndSet(null, listings)) {
        val days = guideEvents(listings, SportsGuideTitleExclusions(f.excludedGuideTitles))
        // A search round that finished meanwhile has newer hits: keep those.
        if (guideListings.value === listings) guideData.value = days
        LiveTvLoadReport.add("Sports: restored guide listings from the last search")
    }
}
/** The Sports page is open and nothing is playing: searches may use the full processor. */
internal fun SportsRepository.pageOnly(): Boolean = viewers.value > 0 && !watching()
/** Read the loaded guide for one event and immediately publish its playlist channels. */
suspend fun SportsRepository.findChannelsForGame(event: SportsEvent): Int = withContext(Dispatchers.IO) {
    gameSearchLock.withLock {
        val job = coroutineContext
        val profile = prefs.currentProfile
        val edits = synchronized(gameSearches) { channelEdits }
        val live = prefs.settings.first()
        val user = prefs.userState.first()
        val saved = settings.value
        val all = channelStore.allDisplayChannels.value
        val channels = matchChannels(live, user, saved)
        val rules = SportsPickedChannels.resolve(saved, all)
        val now = System.currentTimeMillis()
        val selected = events.value.firstOrNull { it.id == event.id } ?: event
        val context = SportsMatchingEvents.select(events.value, known.value, rules, now)
        val guideVersion = guideDb.changes
        // A dedicated reader has no slot cache or optional index to reuse or evict.
        val fresh = SportsMatcher(guideDb, lowRam = MemoryBudget.isLowRamTier, checkpoint = { job.ensureActive() }).match(SportsMatcher.Input(
            events = listOf(selected) + context.filterNot { it.id == selected.id }, channels = channels,
            quality = user.channelQuality, shiftMs = live.epgOffsetMinutes * MINUTE,
            settings = rules, now = now, requestedGames = setOf(event.id), onlyGame = event.id,
            exclusions = SportsGuideTitleExclusions(follows.value.excludedGuideTitles),
            channelSort = SportsChannelSort.from(live)
        )).matches[event.id].orEmpty()
        // A profile or playlist switch must never publish channels from the old search.
        val latestLive = prefs.settings.first()
        check(live.epgOffsetMinutes == latestLive.epgOffsetMinutes &&
            channels == matchChannels(latestLive, prefs.userState.first())) {
            "The guide or channel settings changed during the search"
        }
        job.ensureActive()
        synchronized(gameSearches) {
            check(all === channelStore.allDisplayChannels.value && guideVersion == guideDb.changes &&
                saved == settings.value && edits == channelEdits && profile == prefs.currentProfile) {
                "The guide or channel settings changed during the search"
            }
            gameSearches[event.id] = GameSearch(maxOf(now, selected.endMs ?: selected.startMs) + 8 * HOUR)
            _matches.update { if (fresh.isEmpty()) it - event.id else it + (event.id to fresh) }
        }
        rebuildLiveScores()
        if (initialMatchesRead) sportsCatching { saveMatches() }.onFailure { Log.w(TAG, "Could not save game channel matches", it) }
        fresh.size
    }
}
/** [found] added to the channels already shown for each game (a channel already there keeps the higher score). */
internal fun SportsRepository.addMatches(found: Map<String, List<ChannelMatch>>, s: SportsSettings) = synchronized(gameSearches) {
    val rank = SportsMatcher.preferenceRank(s)
    _matches.update { prev ->
        val next = prev.toMutableMap()
        for ((id, list) in found) {
            // A complete on-demand result is already visible until the full round publishes.
            if (id in gameSearches) continue
            val byChannel = prev[id].orEmpty().associateByTo(LinkedHashMap()) { it.channel.key }
            for (m in list) {
                val old = byChannel[m.channel.key]
                if (old == null || m.score > old.score) byChannel[m.channel.key] = m
            }
            val ranked = SportsMatcher.sortMatches(byChannel.values.toList(), s.bestChannelFirst, rank)
            next[id] = SportsMatcher.capMatches(ranked, channelOrder.value)
        }
        next
    }
}
/**
 * A channel you fixed (or said isn't showing a game) while a search was already running:
 * that search started before your fix, so its results put the old channels back and your
 * fix looked wiped until the next search, which waits while video plays full screen.
 * Your fixes made since [before] go back on top of the results straight away.
 */
internal fun SportsRepository.keepPicksMadeMeanwhile(found: Map<String, List<ChannelMatch>>, before: SportsSettings): Map<String, List<ChannelMatch>> {
    val latest = settings.value
    if (latest.eventChannels == before.eventChannels && latest.blocked == before.blocked) return found
    val channels = channelStore.allDisplayChannels.value
    val now = SportsPickedChannels.resolve(latest, channels)
    // Only the picks that changed, not a lookup of every channel.
    val wanted = now.eventChannels.filter { (id, _) -> before.eventChannels[id] != latest.eventChannels[id] }
        .values.mapTo(HashSet()) { it.substringBeforeLast('|') }
    val byKey = HashMap<String, LiveChannel>()
    if (wanted.isNotEmpty()) channels.forEach { if (it.key in wanted) byKey[it.key] = it }
    val out = HashMap(found)
    for ((id, v) in now.eventChannels) {
        if (before.eventChannels[id] == latest.eventChannels[id]) continue
        val ch = byKey[v.substringBeforeLast('|')] ?: continue
        val mine = ChannelMatch(ch, 200, MatchReason.YourPick, null, SportsMatcher.nameQuality(ch.name), false)
        out[id] = listOf(mine) + out[id].orEmpty().filter { it.channel.key != ch.key }
    }
    val newlyBlocked = latest.blocked - before.blocked
    for (b in newlyBlocked) {
        val id = out.keys.firstOrNull { b.startsWith("$it|") } ?: continue
        val key = b.removePrefix("$id|")
        out[id] = out[id].orEmpty().filter { it.channel.key != key }
    }
    return out
}

// ------------------------------------------------------------------ scores elsewhere in the app
