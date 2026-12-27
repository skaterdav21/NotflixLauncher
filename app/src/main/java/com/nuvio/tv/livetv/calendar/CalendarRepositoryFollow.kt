package com.nuvio.tv.livetv.calendar

import com.nuvio.tv.livetv.calendar.CalendarRepository.Companion.idLike
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.core.calendar.isPausedOrDropped
import com.nuvio.tv.domain.model.LibraryEntry
import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.domain.model.WatchedItem
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import com.nuvio.tv.livetv.data.editCalendarFollows
import com.nuvio.tv.livetv.data.editCalendarHiddenShows
import com.nuvio.tv.livetv.calendar.CalendarRepository.Candidate
import com.nuvio.tv.livetv.calendar.CalendarRepository.Seen
import com.nuvio.tv.livetv.calendar.CalendarRepository.Companion.compare
import com.nuvio.tv.livetv.calendar.CalendarRepository.Companion.isSeries
import com.nuvio.tv.livetv.calendar.CalendarRepository.Companion.tmdbOf
import com.nuvio.tv.livetv.calendar.CalendarRepository.Companion.yearOf
import androidx.annotation.StringRes
import com.nuvio.tv.R

/** Text in the app's chosen language, for notices the Calendar shows. */
fun CalendarRepository.text(@androidx.annotation.StringRes id: Int, vararg args: Any): String = context.withAppLocale().getString(id, *args)
/** Started with the app: the first look happens once the app has settled. */
@OptIn(FlowPreview::class)
fun CalendarRepository.start() {
    if (started) return
    started = true
    scope.launch {
        // What's kept on the TV first (quick, a few seconds after Home is drawn), then a
        // fresh look once Home has settled, so neither lands while Home is still loading.
        com.nuvio.tv.livetv.startup.AppSettled.awaitDrawn(maxWaitMs = 15_000)
        delay(3_000)
        // Movie airings from Live TV, two weeks after they aired: gone.
        runCatching {
            val cutoff = System.currentTimeMillis() - 14 * CalendarSources.DAY
            if (follows.value.any { it.isAiring && it.stopMs < cutoff }) prefs.editCalendarFollows { raw ->
                CalendarFollow.encode(CalendarFollow.decode(raw).filter { !(it.isAiring && it.stopMs < cutoff) })
            }
        }
        build(fetch = false)
        while (!com.nuvio.tv.livetv.startup.AppSettled.settledFor(afterMs = 30_000, fallbackMs = 45_000)) delay(1_000)
        refresh(force = false)
        // Then every few hours while the app is open.
        while (true) {
            delay(3 * CalendarSources.HOUR)
            com.nuvio.tv.core.launcher.LauncherInFront.await()
            refresh(force = false)
        }
    }
    // Another Nuvio profile picked: the Calendar and Home's upcoming row held the last
    // profile's shows. Clear them and look again from this profile's own history, Library
    // and bells.
    scope.launch {
        profileManager.activeProfileId.drop(1).distinctUntilChanged().collect {
            mutex.withLock {
                autoShows.value = emptyList()
                baseEntries = emptyList()
                _state.value = CalendarState()
                CalendarHomeFeed.publish(context.withAppLocale(), emptyList(), emptyList())
            }
            // Let this profile's bells and hidden shows load first.
            delay(500)
            build(fetch = false)
            refresh(force = false)
        }
    }
    // A bell rung or a show hidden or shown again: update straight away.
    scope.launch {
        follows.drop(1).debounce(600).collect { refresh(force = false) }
    }
    scope.launch {
        hiddenShows.drop(1).debounce(300).collect { build(fetch = false) }
    }
    scope.launch {
        settings.map { listOf(it.calendarHideSpoilers, it.calendarCountry, it.calendarUpcomingRow, it.calendarNewEpisodeCards,
            SideMenuPages.CALENDAR in SideMenuPages.hidden(it.sideMenuHidden)) }
            .distinctUntilChanged().drop(1).collect { build(fetch = false); refresh(force = false) }
    }
    // Sports updated (new games, scores, channels found) or Calendar's games switched on/off.
    scope.launch {
        kotlinx.coroutines.flow.combine(sports.known, sports.matches, sports.follows, sports.settings, settings.map { it.calendarSports }) { _, _, _, _, _ -> Unit }
            .drop(1).debounce(5_000).collect {
                // Sports changes all day (every score in every league); the Calendar is only
                // rebuilt when something about your teams' games it shows has changed.
                val fp = runCatching { gamesFingerprint() }.getOrNull()
                if (fp == null || fp != lastGamesFingerprint) {
                    lastGamesFingerprint = fp
                    mutex.withLock { if (!isOff) _state.value = _state.value.copy(entries = withGames(baseEntries)) }
                }
            }
    }
    // Nuvio's Calendar got new episode dates from your add-ons (or from your other devices):
    // put them in (nothing is looked up again).
    scope.launch {
        nuvioCalendar.series.map { list -> list.map { it.contentId to it.fetchedAt } }
            .distinctUntilChanged().drop(1).debounce(5_000).collect { build(fetch = false) }
    }
    // A plan made or dropped: carry it out now if its episode is already in the guide.
    scope.launch {
        plans.drop(1).debounce(800).collect { applyPlans() }
    }
    // New guide listings: look for your episodes in them again.
    scope.launch {
        // Real guide changes only: the shows kept in memory (now/next, the hours on screen)
        // change all the time without anything new in the guide.
        kotlinx.coroutines.flow.combine(liveRepo.guideContentChanges, liveRepo.channels, liveRepo.guideGeneration) { content, c, g -> Triple(content, c.size, g) }
            .distinctUntilChanged()
            .drop(1).debounce(15_000).collect { matchGuide() }
    }
}
/** Looks your shows up again ([force]: even ones looked up recently). */
fun CalendarRepository.refresh(force: Boolean) {
    if (isOff) return
    buildWork.request(fetch = true, force = force)
}

// ------------------------------------------------------------------ bells and hiding
fun CalendarRepository.isFollowed(id: String): Boolean = follows.value.any { it.id == id || (it.imdbId != null && it.imdbId == id) }
/** Rings or un-rings the bell on a show or movie. True when it's now rung. */
suspend fun CalendarRepository.toggleFollow(follow: CalendarFollow): Boolean {
    var nowOn = false
    prefs.editCalendarFollows { raw ->
        val list = CalendarFollow.decode(raw)
        val there = list.any { it.id == follow.id }
        nowOn = !there
        CalendarFollow.encode(if (there) list.filter { it.id != follow.id } else list + follow)
    }
    // A show you rang the bell on is no longer hidden.
    if (nowOn) unhide(follow.id)
    return nowOn
}
suspend fun CalendarRepository.hide(id: String, name: String) {
    prefs.editCalendarHiddenShows { raw ->
        val list = CalendarHidden.decode(raw).filter { it.id != id }
        CalendarHidden.encode(list + CalendarHidden(id, name))
    }
}
suspend fun CalendarRepository.unhide(id: String) {
    prefs.editCalendarHiddenShows { raw -> CalendarHidden.encode(CalendarHidden.decode(raw).filter { it.id != id }) }
}

// ------------------------------------------------------------------ building the Calendar
internal fun CalendarRepository.dropped(id: String): Boolean = runCatching { progress.isDroppedShow(id) }.getOrDefault(false)
internal suspend fun CalendarRepository.candidates(): List<Candidate> {
    val out = LinkedHashMap<String, Candidate>()
    fun keyOf(id: String, imdb: String?) = imdb?.takeIf { it.startsWith("tt") } ?: id
    fun add(c0: Candidate) {
        // A show known only by its TMDB id (watch history, list sync) joins its IMDb copy once
        // TMDB has told us the IMDb id, so it isn't on the Calendar twice.
        val c = if (c0.imdb == null && c0.tmdb != null) c0.copy(imdb = sources.knownImdbForTmdb(c0.tmdb)) else c0
        val k = keyOf(c.id, c.imdb)
        val old = out[k]
        if (old == null) out[k] = c
        else {
            old.reasons += c.reasons
            old.ids += c.ids
            var merged = old
            if (old.poster == null && c.poster != null) merged = merged.copy(poster = c.poster)
            if (idLike(old.name, old.id) && !idLike(c.name, c.id)) merged = merged.copy(name = c.name)
            if (merged.tmdb == null && c.tmdb != null) merged = merged.copy(tmdb = c.tmdb)
            if (merged.lastWatched < c.lastWatched) merged = merged.copy(lastWatched = c.lastWatched)
            if (merged !== old) out[k] = merged
        }
    }
    follows.value.filter { !it.isAiring }.forEach { f ->
        add(Candidate(f.id, f.type, f.name, f.poster, f.background, f.imdbId ?: f.id.takeIf { it.startsWith("tt") }, tmdbOf(f.id),
            f.addonBaseUrl, mutableSetOf(CalendarReason.BELL), null))
    }
    val lib: List<LibraryEntry> = withTimeoutOrNull(20_000) { library.libraryItems.first() }.orEmpty()
    lib.sortedByDescending { it.listedAt }.forEach { e ->
        // Like Nuvio's Calendar: a show you've put on hold or dropped (Trakt / Simkl) isn't followed.
        if (e.isPausedOrDropped()) return@forEach
        val type = if (e.type.equals("movie", true)) "movie" else if (isSeries(e.type)) "series" else return@forEach
        add(Candidate(e.id, type, e.name, e.poster, e.background, e.imdbId ?: e.id.takeIf { it.startsWith("tt") },
            e.tmdbId ?: tmdbOf(e.id), e.addonBaseUrl, mutableSetOf(CalendarReason.LIBRARY), yearOf(e.releaseInfo)))
    }
    // Every show in your watch history, however long ago (synced from Trakt or Simkl too):
    // the ones between seasons are the ones you most want to hear about. Shows you've
    // dropped are left out; ended shows simply have nothing coming.
    val prog: List<WatchProgress> = withTimeoutOrNull(20_000) { progress.allProgress.first() }.orEmpty()
    prog.filter { isSeries(it.contentType) && !dropped(it.contentId) }
        .groupBy { it.contentId }
        .forEach { (id, items) ->
            val p = items.maxBy { it.lastWatched }
            add(Candidate(id, "series", p.name, p.poster, p.backdrop, id.takeIf { it.startsWith("tt") }, tmdbOf(id), p.addonBaseUrl,
                mutableSetOf(CalendarReason.WATCHING), null, p.lastWatched))
        }
    val history: List<WatchedItem> = withTimeoutOrNull(20_000) { progress.watchedItems.first() }.orEmpty()
    history.filter { it.season != null && !dropped(it.contentId) }
        .groupBy { it.contentId }
        .forEach { (id, items) ->
            val w = items.maxBy { it.watchedAt }
            add(Candidate(id, "series", w.title, w.poster, null, id.takeIf { it.startsWith("tt") }, tmdbOf(id), null,
                mutableSetOf(CalendarReason.WATCHING), null, w.watchedAt))
        }
    // Everything Nuvio's own Calendar follows for you (your Trakt / Simkl / MDBList lists, Continue
    // Watching, upcoming premieres of Library shows), so both agree on what's followed.
    val nuvioTargets = withTimeoutOrNull(10_000) { nuvioCalendar.targets.first() }.orEmpty()
    nuvioTargets.filter { !dropped(it.contentId) }.forEach { t ->
        add(Candidate(t.contentId, "series", t.name, t.poster, t.background, t.contentId.takeIf { it.startsWith("tt") }, tmdbOf(t.contentId),
            null, mutableSetOf(CalendarReason.LISTS), null))
    }
    val hidden = hiddenShows.value.map { it.id }.toSet()
    return out.values.filter { it.id !in hidden && (it.imdb == null || it.imdb !in hidden) && it.ids.none { id -> id in hidden } }
}
internal suspend fun CalendarRepository.seenEpisodes(): Map<String, Seen> {
    val prog: List<WatchProgress> = withTimeoutOrNull(15_000) { progress.allProgress.first() }.orEmpty()
    val watched: List<WatchedItem> = withTimeoutOrNull(15_000) { progress.watchedItems.first() }.orEmpty()
    val furthest = HashMap<String, Pair<Int, Int>>()
    val marks = HashMap<String, MutableSet<Pair<Int, Int>>>()
    fun note(id: String, s: Int?, e: Int?, done: Boolean) {
        if (s == null || e == null) return
        val p = s to e
        val f = furthest[id]
        if (f == null || compare(p, f) > 0) furthest[id] = p
        if (done) marks.getOrPut(id) { HashSet() } += p
    }
    prog.forEach { note(it.contentId, it.season, it.episode, it.isCompleted()) }
    watched.forEach { note(it.contentId, it.season, it.episode, true) }
    // Movies watched: (0, 0).
    prog.filter { it.contentType.equals("movie", true) && it.isCompleted() }.forEach { marks.getOrPut(it.contentId) { HashSet() } += (0 to 0) }
    watched.filter { it.contentType.equals("movie", true) }.forEach { marks.getOrPut(it.contentId) { HashSet() } += (0 to 0) }
    return (furthest.keys + marks.keys).associateWith { Seen(furthest[it], marks[it].orEmpty()) }
}
