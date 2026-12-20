package com.nuvio.tv.livetv.sports

import android.util.Log
import com.nuvio.tv.livetv.model.LiveChannel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import com.nuvio.tv.livetv.sports.SportsRepository.EventInputs
import com.nuvio.tv.livetv.sports.SportsRepository.LeagueData
import com.nuvio.tv.livetv.sports.SportsRepository.RankedMatches
import com.nuvio.tv.livetv.sports.SportsRepository.RestMemo
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.DAYS_AHEAD
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.DAYS_BACK
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.HOUR
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.TAG

internal fun SportsRepository.guideEvents(listings: SportsMatcher.GuideListings?, exclusions: SportsGuideTitleExclusions) =
    if (listings == null) emptyMap() else sportsCatching { listings.events(exclusions) }.getOrDefault(emptyMap())
/** Only when something in it changed: everything built from the games is worked out again on a change. */
internal fun SportsRepository.publishGuide(listings: SportsMatcher.GuideListings?) {
    val days = guideEvents(listings, SportsGuideTitleExclusions(follows.value.excludedGuideTitles))
    guideListings.value = listings
    if (days != guideData.value) guideData.value = days
}
internal fun SportsRepository.selectedListingContext(
    fixtures: Map<String, LeagueData>, tsdb: Map<String, LeagueData>,
    guide: Map<Long, List<SportsEvent>>, choices: Map<String, SportsListingSource>
): List<SportsEvent> {
    if (choices.isEmpty()) return emptyList()
    val scheduled = choices.filterValues { it == SportsListingSource.SCHEDULE }.keys
    val guideOnly = choices.filterValues { it == SportsListingSource.GUIDE }.keys
    val fixturesChosen = selectedFixtureEvents(fixtures, tsdb, scheduled)
    val guideChosen = if (guideOnly.isEmpty()) emptyList() else guide.values.asSequence().flatten()
        .filter { it.leagueId in guideOnly }.toList()
    return fixturesChosen + guideChosen
}
internal fun SportsRepository.selectedFixtureEvents(
    fixtures: Map<String, LeagueData>, tsdb: Map<String, LeagueData>, leagues: Set<String>
): List<SportsEvent> = if (leagues.isEmpty()) emptyList() else leagues.flatMap { id ->
    if (tsdb[id]?.events.isNullOrEmpty()) fixtures[id]?.events.orEmpty() else emptyList()
}
internal fun SportsRepository.reminderEvents(
    fixtures: Map<String, LeagueData>, guide: Map<Long, List<SportsEvent>>,
    reminders: List<SportsReminder>, now: Long
): List<SportsEvent> {
    val ids = reminders.asSequence().filter { it.startMs in (now - 8 * HOUR)..(now + SportsMatcher.AHEAD_MS) }
        .map { it.eventId }.toSet()
    if (ids.isEmpty()) return emptyList()
    return (fixtures.values.asSequence().flatMap { it.events.asSequence() } + guide.values.asSequence().flatten())
        .filter { it.id in ids && SportsMatchingEvents.inWindow(it, now) }.distinctBy { it.id }.toList()
}
internal fun SportsRepository.matchingInputEvents(now: Long, s: SportsSettings, requested: Set<String> = emptySet()): List<SportsEvent> {
    val f = follows.value
    val choices = f.listingSources.filterValues { it != SportsListingSource.BOTH }
    val reminders = reminderEvents(fixtureData.value, guideData.value, f.reminders, now)
    val opened = addonJobs.keys.filter { id -> events.value.none { it.id == id } && known.value.none { it.id == id } }
        .mapNotNull(::eventById).filter { SportsMatchingEvents.inWindow(it, now) }
    if (choices.isEmpty() && reminders.isEmpty() && opened.isEmpty())
        return SportsMatchingEvents.select(events.value, known.value, s, now, requested)
    val context = selectedListingContext(fixtureData.value, tsdbData.value, guideData.value, choices)
    val guideLeagues = choices.filterValues { it == SportsListingSource.SCHEDULE }.keys +
        (reminders + opened).filter { it.source != EventSource.GUIDE }.map { it.leagueId }
    fun chosenGuide(event: SportsEvent) = event.source == EventSource.GUIDE &&
        (event.leagueId in choices || event.leagueId in guideLeagues)
    val all = SportsEventListings.withContext(known.value.filterNot(::chosenGuide), context + reminders + opened, now)
    // plainEvents is debounced. Use this scan's guide hits now, not the previous published
    // copies, so a newly restored schedule card gets channels in this same matching round.
    val guide = guideData.value.values.asSequence().flatten().filter { event ->
        event.source == EventSource.GUIDE && event.leagueId in guideLeagues
    }.toList()
    return SportsMatchingEvents.select(events.value.filterNot(::chosenGuide), all + guide, s, now, requested)
}
/** A number that changes when an ESPN or TheSportsDB game is added, moved or renamed, not when its score moves. */
internal fun SportsRepository.restFingerprint(espn: List<SportsEvent>, t: Map<String, LeagueData>): Long {
    var h = espn.size.toLong()
    fun add(ev: SportsEvent) {
        val a = ev.away ?: return
        val b = ev.home ?: return
        h = h * 1_000_003L + ev.startMs
        h = h * 31L + a.team.name.hashCode()
        h = h * 31L + b.team.name.hashCode()
        h = h * 31L + ev.leagueId.hashCode()
    }
    espn.forEach(::add)
    t.values.forEach { d -> d.events.forEach(::add) }
    return h
}
/**
 * Every game and event on the page's days (yesterday to a week ahead). Worked out once things
 * settle (a short pause after the last change), not once for every one of ~150 leagues as each
 * comes in: on slower boxes that alone kept the processor busy through a whole update round.
 */
@OptIn(FlowPreview::class)
internal fun SportsRepository.plainEvents(): StateFlow<List<SportsEvent>> = combine(
    combine(leagueData, weekData, fixtureData, guideData, tsdbData) { l, w, f, g, t -> EventInputs(l, w, f, g, t) },
    rugbyLive
) { inputs, rugby -> inputs to rugby }.debounce(400).map { (inputs, rugby) ->
    val (l, w, f, g, t) = inputs
    val now = System.currentTimeMillis()
    val workStart = System.nanoTime()
    val espn = RugbyLive.fixAll(l.values.flatMap { it.events } + w.values.flatMap { it.events }, rugby, now)
    // Only a score moving (the usual change, every few seconds while games are on) leaves
    // everything that isn't an ESPN game exactly as it was: reused instead of worked out again.
    val minute = now / 60_000L
    val fp = restFingerprint(espn, t)
    val memo = restMemo
    val rest: List<SportsEvent> = if (memo != null && memo.f === f && memo.g === g && memo.t === t && memo.minute == minute && memo.fp == fp) memo.rest else run {
    val copies = java.util.IdentityHashMap<SportsEvent, SportsEvent>()
    val guide = mergeWrestlingAirings(g.values.flatten()).map { timed(it, now, copies) }
    val from = dayStart(-DAYS_BACK - 1)
    val to = dayStart(DAYS_AHEAD + 2)
    val tsdbAll = t.values.flatMap { it.events }.filter { it.startMs in from until to }.map { timed(it, now, copies) }
    // A league with TheSportsDB's schedule (WWE, MotoGP…) doesn't also take the older one.
    val tsdbLeagues = t.filterValues { it.events.isNotEmpty() }.keys
    val (tsdbNamed, tsdb) = tsdbAll.partition { it.home == null }
    // A scheduled event (sporting-events.org, TheSportsDB's races and shows) gives way to the
    // same event found in the guide: one of its league within 3 hours of its start (or, for
    // events with a date only, that day). Anything else in the guide doesn't hide it.
    val guideByLeague = guide.groupBy { it.leagueId }
    // Fights: only a listing of the same fight (both fighters named) counts as the same event;
    // the guide's general "Boxing" or another fight doesn't hide it. And when that listing has
    // already ended (a preview or early replay) while the fight is still on, the schedule's
    // entry is the one kept, so the fight shows as live with its own channels.
    val replacedGuide = HashSet<String>()
    val fixtures = (f.values.flatMap { it.events }.map { timed(it, now, copies) }.filter { it.leagueId !in tsdbLeagues } + tsdbNamed).filter { fx ->
        val same = guideByLeague[fx.leagueId].orEmpty()
        if (fx.hasTime) {
            val near = same.filter { kotlin.math.abs(it.startMs - fx.startMs) <= 3 * HOUR || sameShowShifted(it, fx) }
            val sides = if (SportsCatalog.league(fx.leagueId)?.sport == Sport.FIGHTING) SportsCatalog.fightSides(fx.title) else null
            if (sides == null) near.isEmpty()
            else {
                val sameFight = near.filter { gEv ->
                    val text = SportsCatalog.norm(gEv.title + " " + (gEv.subtitle ?: ""))
                    sides.first.any { SportsCatalog.hasWord(text, it) } && sides.second.any { SportsCatalog.hasWord(text, it) }
                }
                val ended = sameFight.filter { it.state == GameState.POST && fx.state != GameState.POST }
                if (sameFight.isNotEmpty() && ended.size == sameFight.size) { ended.forEach { replacedGuide += it.id }; true }
                else sameFight.isEmpty()
            }
        }
        else {
            // A date only: anything of its league that day stands in for it, except for a fight
            // (a Zuffa card, say), which only gives way to a listing of the same fight.
            val sides = if (SportsCatalog.league(fx.leagueId)?.sport == Sport.FIGHTING) SportsCatalog.fightSides(fx.title) else null
            same.none { gEv ->
                dayOf(gEv.startMs) == dayOf(fx.startMs) && (sides == null || SportsCatalog.norm(gEv.title + " " + (gEv.subtitle ?: "")).let { text ->
                    sides.first.any { SportsCatalog.hasWord(text, it) } && sides.second.any { SportsCatalog.hasWord(text, it) }
                })
            }
        }
    }
    // Rugby: ESPN's match minute stays at 1', so TheSportsDB's minute (or the half) instead.

    // A match ESPN lists, found again in the guide (or a schedule file) under a guide-only
    // league of the same sport, shows once: the ESPN one, with its score. "The same match":
    // within 3 hours, with one of ESPN's team names in the title. Any sport, not just rugby.
    // (TheSportsDB's leagues count too: rugby league and cricket are also in the guide.)
    // Each game's team names made searchable once (not again for every guide show compared).
    val espnBySport = (espn + tsdb).filter { it.away != null && it.home != null }
        .groupBy { SportsCatalog.league(it.leagueId)?.sport }
        .mapValues { (_, list) ->
            list.map { r -> r.startMs to listOfNotNull(r.away, r.home).map { sd -> SportsCatalog.norm(sd.team.name).trim() }.filter { it.length >= 3 } }
                .sortedBy { it.first }
        }
    fun coveredByEspn(ev: SportsEvent): Boolean {
        val league = SportsCatalog.league(ev.leagueId) ?: return false
        if (league.espnPath != null) return false
        val same = espnBySport[league.sport] ?: return false
        // Only games within 3 hours (the list is in start order).
        var i = same.binarySearchBy(ev.startMs - 3 * HOUR) { it.first }.let { if (it < 0) -it - 1 else it }
        while (i > 0 && same[i - 1].first >= ev.startMs - 3 * HOUR) i--
        var t: String? = null
        while (i < same.size && same[i].first <= ev.startMs + 3 * HOUR) {
            val text = t ?: SportsCatalog.norm(ev.title + " " + (ev.subtitle ?: "")).also { t = it }
            if (same[i].second.any { text.contains(it) }) return true
            i++
        }
        return false
    }
    timedCopies = copies
    ((fixtures + guide.filterNot { it.id in replacedGuide }).filterNot(::coveredByEspn) + tsdb).also { restMemo = RestMemo(f, g, t, minute, fp, it) }
    }
    // A game the feed last saw live that started long ago is over, whatever the saved copy says.
    SportsStale.fixAll((espn + rest).distinctBy { it.id }, now).also { out ->
        // Every change to any league works the whole list out again: how long that takes, for tuning.
        val ms = (System.nanoTime() - workStart) / 1_000_000
        if (ms >= 150) Log.i(TAG, "plainEvents: $ms ms for ${out.size} games")
    }
}.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, emptyList())
/**
 * A scheduled or guide event's state from the clock: these were worked out once, when the
 * file or guide was read (schedule files only every 12 hours), so a fight read in the morning
 * never went live, and one read mid-card could stay live too long.
 */
internal fun SportsRepository.timed(ev: SportsEvent, now: Long, next: java.util.IdentityHashMap<SportsEvent, SportsEvent>): SportsEvent {
    // Only events without two teams (fights, races, shows): a team game's state comes from its feed.
    if (ev.source == EventSource.ESPN || !ev.hasTime || ev.state == GameState.OFF || ev.home != null || ev.away != null) return ev
    val end = ev.endMs ?: return ev
    val state = when {
        now >= end -> GameState.POST
        now >= ev.startMs -> GameState.LIVE
        else -> GameState.PRE
    }
    if (state == ev.state) return ev
    // The same copy as last round while its state hasn't moved, not a new one every round.
    val copy = timedCopies[ev]?.takeIf { it.state == state } ?: ev.copy(state = state)
    next[ev] = copy
    return copy
}
/**
 * The same weekly wrestling show in the schedule file and in your guide, up to a day and a
 * bit apart: TheSportsDB sometimes files a US evening show under the wrong day (SmackDown,
 * Friday 8 pm Eastern, listed as Thursday 8 pm: midnight UTC put on the Friday date).
 * Your guide's airing is the real one, so the schedule's copy gives way to it.
 */
internal fun SportsRepository.sameShowShifted(guide: SportsEvent, fx: SportsEvent): Boolean {
    if (SportsCatalog.league(fx.leagueId)?.sport != Sport.WRESTLING) return false
    if (kotlin.math.abs(guide.startMs - fx.startMs) > 30 * HOUR) return false
    val a = SportsCatalog.norm(wrestlingHeadline(guide.title)).trim()
    val b = SportsCatalog.norm(wrestlingHeadline(fx.title)).trim()
    return a.length >= 3 && b.length >= 3 && (a == b || a.contains(b) || b.contains(a))
}
/**
 * One wrestling show aired at different times (USA at 8 pm, a later or overseas feed at 1 am):
 * one entry, at the earliest airing, with every channel and its time. Airings of the same show
 * within 12 hours of the first count as one; next week's episode never does.
 */
internal fun SportsRepository.mergeWrestlingAirings(guide: List<SportsEvent>): List<SportsEvent> {
    val (wrestling, rest) = guide.partition { SportsCatalog.league(it.leagueId)?.sport == Sport.WRESTLING }
    if (wrestling.size < 2) return guide
    val out = ArrayList<SportsEvent>(wrestling.size)
    val byShow = wrestling.groupBy { it.leagueId + "|" + SportsCatalog.norm(wrestlingHeadline(it.title)).trim() }
    for ((_, airings) in byShow) {
        var run = ArrayList<SportsEvent>()
        fun flush() {
            if (run.isEmpty()) return
            val first = run.first()
            out += if (run.size == 1) first else first.copy(
                // On now if any airing is; otherwise the first airing's state.
                state = if (run.any { it.state == GameState.LIVE }) GameState.LIVE else first.state,
                guideHits = run.flatMap { it.guideHits }.distinctBy { (key, p) -> key + "|" + p.startMs },
                endMs = run.mapNotNull { it.endMs }.maxOrNull() ?: first.endMs,
                subtitle = first.subtitle ?: run.firstNotNullOfOrNull { it.subtitle },
                word = first.word ?: run.firstNotNullOfOrNull { it.word }
            )
            run = ArrayList()
        }
        for (ev in airings.sortedBy { it.startMs }) {
            if (run.isNotEmpty() && ev.startMs - run.first().startMs > 12 * HOUR) flush()
            run += ev
        }
        flush()
    }
    return rest + out
}
internal fun SportsRepository.dedupeKey(ev: SportsEvent): String = ev.espnId?.let { "e:$it" } ?: ev.id
internal fun SportsRepository.rankGameMatches(
    visible: Map<String, List<ChannelMatch>>,
    region: String,
    sort: SportsChannelSort,
    addons: Map<String, List<ChannelMatch>>,
): Map<String, List<ChannelMatch>> {
    val order = region to sort
    val previous = lastRankedMatches?.takeIf { it.order == order }
    val heights = HashMap<Pair<String, String?>, Int>()
    val ids = visible.keys + addons.keys
    val ranked = buildMap(ids.size) {
        for (id in ids) {
            val playlistMatches = visible[id].orEmpty()
            val addonMatches = addons[id].orEmpty()
            if (playlistMatches.isEmpty() && addonMatches.isEmpty()) continue
            val saved = previous?.takeIf { it.playlists[id] == visible[id] && it.addons[id] == addons[id] }
                ?.matches?.get(id)
            val ordered = saved ?: sort.ordered(ChannelRegions.regionFirst(playlistMatches, region) + addonMatches) { match ->
                val name = match.channel.name
                heights.getOrPut(name to match.quality) { sportsMatchQuality(name, match.quality)?.height ?: 0 }
            }
            put(id, ordered)
        }
    }
    lastRankedMatches = RankedMatches(order, visible, addons, ranked)
    return ranked
}
/** Add-ons that give live game streams (Backups & Game Channels' order). */
suspend fun SportsRepository.liveStreamAddonNames(): List<String> = addonSource.liveStreamAddonNames()
/** An explicit live lookup for one game, independent of the replay cache. */
internal suspend fun SportsRepository.liveAddonsForEndedGame(ev: SportsEvent): List<LiveChannel> = withContext(Dispatchers.IO) {
    addonSource.findLive(ev).map { it.channel }
}

// ---- games from the sports addons you have installed (see SportsAddonSource)
