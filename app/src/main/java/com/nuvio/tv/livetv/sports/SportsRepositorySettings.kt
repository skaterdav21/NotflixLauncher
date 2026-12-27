package com.nuvio.tv.livetv.sports

import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.ui.util.datePattern
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Locale
import com.nuvio.tv.R
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.ALERT_GAME_KEEP
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.DAY
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.HOUR
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.MINUTE
import com.nuvio.tv.livetv.data.nowNext
import com.nuvio.tv.livetv.data.range
import com.nuvio.tv.livetv.data.BackgroundWork
import com.nuvio.tv.livetv.data.isSmallLiveTvHeap
import com.nuvio.tv.ui.screens.settings.MemoryBudget

fun SportsRepository.updateFollows(transform: (SportsFollows) -> SportsFollows) {
    scope.launch {
        prefs.editSportsMine { raw -> transform(SportsFollows.fromJson(raw)).toJson() }
        kick.value++
    }
}
fun SportsRepository.toggleTeam(team: TeamInfo) = updateFollows { f ->
    val had = f.followedTeam(team)
    if (had != null) f.copy(teams = f.teams - had)
    // Just the team (its league isn't followed with it: following the NFL is a separate choice).
    else f.copy(teams = f.teams + FollowedTeam(team.leagueId, team.id, team.name, team.abbr, team.color, team.logo), setUp = true)
}
/** Moves a row of My Sports up ([by] -1) or down (+1). */
fun SportsRepository.moveRow(key: String, by: Int) = updateFollows { f ->
    val keys = SportsRows.rowKeys(f).toMutableList()
    val i = keys.indexOf(key)
    val j = i + by
    if (i < 0 || j !in keys.indices) f
    else {
        keys.add(j, keys.removeAt(i))
        f.copy(order = keys)
    }
}
/** Follows (or stops following) every one of [ids] at once: a whole sport's leagues from the Follow screen. */
fun SportsRepository.setPins(ids: Collection<String>, on: Boolean) = updateFollows { f ->
    val set = ids.toSet()
    if (on) f.copy(pins = f.pins + ids.filter { it !in f.pins }, unpinned = f.unpinned - set, setUp = true)
    else f.copy(pins = f.pins.filter { it !in set }, unpinned = f.unpinned + set)
}
fun SportsRepository.toggleLeague(leagueId: String) = updateFollows { f ->
    f.copy(leagues = if (leagueId in f.leagues) f.leagues - leagueId else f.leagues + leagueId, setUp = true)
}
fun SportsRepository.addWord(word: String) {
    val w = word.trim()
    if (w.length < 3) return
    updateFollows { f -> if (f.words.any { it.equals(w, true) }) f else f.copy(words = f.words + w, setUp = true) }
}
fun SportsRepository.removeWord(word: String) = updateFollows { f -> f.copy(words = f.words.filterNot { it.equals(word, true) }) }
fun SportsRepository.markSetUp() = updateFollows { it.copy(setUp = true) }
fun SportsRepository.isReminded(ev: SportsEvent): Boolean = follows.value.reminders.any { it.eventId == ev.id }
fun SportsRepository.toggleReminder(ev: SportsEvent) = updateFollows { f ->
    if (f.reminders.any { it.eventId == ev.id }) f.copy(reminders = f.reminders.filterNot { it.eventId == ev.id })
    else f.copy(reminders = (f.reminders.filter { it.startMs > System.currentTimeMillis() - 3 * HOUR } + SportsReminder(ev.id, ev.title, ev.startMs)))
}
/** This game's reminder: switch to it by itself, or ask (sets a reminder if there wasn't one). */
fun SportsRepository.setAutoSwitch(ev: SportsEvent, on: Boolean) = updateFollows { f ->
    val has = f.reminders.any { it.eventId == ev.id }
    f.copy(reminders = if (has) f.reminders.map { if (it.eventId == ev.id) it.copy(autoSwitch = on) else it }
        else f.reminders + SportsReminder(ev.id, ev.title, ev.startMs, on))
}
fun SportsRepository.dropReminder(eventId: String) = updateFollows { f -> f.copy(reminders = f.reminders.filterNot { it.eventId == eventId }) }
/** Score alerts for just this game (its scores and the final result), without following its teams. */
fun SportsRepository.toggleGameAlerts(ev: SportsEvent) = updateFollows { f ->
    val since = System.currentTimeMillis() - ALERT_GAME_KEEP
    if (f.alertGames.any { it.eventId == ev.id }) f.copy(alertGames = f.alertGames.filterNot { it.eventId == ev.id })
    else f.copy(alertGames = f.alertGames.filter { it.startMs > since } + GameAlertPick(ev.id, ev.leagueId, ev.startMs))
}
/** Whether this game's scores come as alerts already: a team or league you follow, with Scoring Alerts on. */
fun SportsRepository.alertsFromFollows(ev: SportsEvent, f: SportsFollows = follows.value): Boolean =
    settings.value.scoringAlerts && (ev.leagueId in f.leagues || ev.sides.any { f.followsTeam(ev.leagueId, it.team.id) })
/**
 * "This is the right channel" for [ev]. With [forNetwork] (one of its networks), also for
 * every game that network has from now on (FOX on your FOX 4K channel, say).
 */
fun SportsRepository.pickChannel(ev: SportsEvent, channelKey: String, forNetwork: String? = null, forTeam: TeamInfo? = null, forLeague: Boolean = false) = updateSettings { s ->
    val keep = s.eventChannels.filterValues { v -> (v.substringAfterLast('|').toLongOrNull() ?: 0L) > System.currentTimeMillis() - 3 * DAY }
    s.copy(
        eventChannels = keep + (ev.id to "$channelKey|${ev.startMs}"),
        networkChannels = if (forNetwork != null) s.networkChannels + (SportsMatcher.networkKey(forNetwork) to channelKey) else s.networkChannels,
        teamChannels = if (forTeam != null) s.teamChannels + (teamChannelKey(ev.leagueId, forTeam.id) to channelKey) else s.teamChannels,
        leagueChannels = if (forLeague) s.leagueChannels + (ev.leagueId to channelKey) else s.leagueChannels,
        blocked = s.blocked - "${ev.id}|$channelKey"
    )
}.also {
    // Show it on the game straight away (the next channel search keeps it there), and
    // search again now rather than waiting for the guide to finish loading.
    channelStore.allDisplayChannels.value.firstOrNull { it.key == channelKey }?.let { ch ->
        val mine = ChannelMatch(ch, 200, MatchReason.YourPick, null, SportsMatcher.nameQuality(ch.name), false)
        synchronized(gameSearches) {
            channelEdits++
            _matches.update { prev -> prev + (ev.id to (listOf(mine) + prev[ev.id].orEmpty().filter { it.channel.key != channelKey })) }
        }
    }
    pickPending = true
    kickMatch("a channel pick")
}
/** "Not this channel" for [ev] (and it stops being used for its network). */
fun SportsRepository.blockChannel(ev: SportsEvent, channelKey: String) = updateSettings { s ->
    s.copy(
        blocked = (s.blocked + "${ev.id}|$channelKey").toList().takeLast(400).toSet(),
        eventChannels = s.eventChannels.filterNot { (id, v) -> id == ev.id && v.substringBeforeLast('|') == channelKey },
        networkChannels = s.networkChannels.filterNot { (n, key) -> key == channelKey && ev.broadcasts.any { SportsMatcher.networkKey(it) == n } },
        teamChannels = s.teamChannels.filterNot { (t, key) -> key == channelKey && ev.sides.any { teamChannelKey(ev.leagueId, it.team.id) == t } },
        leagueChannels = s.leagueChannels.filterNot { (l, key) -> key == channelKey && l == ev.leagueId }
    )
}.also {
    synchronized(gameSearches) {
        channelEdits++
        _matches.update { prev -> prev[ev.id]?.let { prev + (ev.id to it.filter { m -> m.channel.key != channelKey }) } ?: prev }
    }
    pickPending = true
    kickMatch("a channel pick")
}
/** Your channel links: forget one (games of it go back to finding their channel by themselves). */
fun SportsRepository.removeLink(link: ChannelLink) = updateSettings { s ->
    when (link.kind) {
        ChannelLink.Kind.NETWORK -> s.copy(networkChannels = s.networkChannels - link.key)
        ChannelLink.Kind.TEAM -> s.copy(teamChannels = s.teamChannels - link.key)
        ChannelLink.Kind.LEAGUE -> s.copy(leagueChannels = s.leagueChannels - link.key)
        ChannelLink.Kind.GAME -> s.copy(eventChannels = s.eventChannels - link.key)
    }
}.also {
    synchronized(gameSearches) {
        channelEdits++
        if (link.kind == ChannelLink.Kind.GAME) _matches.update { prev ->
            prev[link.key]?.let { prev + (link.key to it.filter { m -> m.score < 150 }) } ?: prev
        }
    }
    pickPending = true
    kickMatch("a channel pick")
}
/**
 * Every channel link you saved, with names to show: networks, teams, leagues and single games
 * (games already over are left out). [channelName] is null for a channel no longer in your playlists.
 */
fun SportsRepository.channelLinks(): List<ChannelLink> {
    val s = settings.value
    val channels = channelStore.allDisplayChannels.value.associateBy({ it.key }, { it.name })
    val games = known.value.associateBy { it.id }
    val teams = HashMap<String, String>()
    follows.value.teams.forEach { teams[teamChannelKey(it.leagueId, it.teamId)] = it.name }
    known.value.forEach { ev -> ev.sides.forEach { side -> teams.putIfAbsent(teamChannelKey(ev.leagueId, side.team.id), side.team.name) } }
    val now = System.currentTimeMillis()
    val out = ArrayList<ChannelLink>()
    s.networkChannels.forEach { (n, key) -> out += ChannelLink(ChannelLink.Kind.NETWORK, n, ChannelLink.networkLabel(n), channels[key]) }
    s.teamChannels.forEach { (t, key) -> out += ChannelLink(ChannelLink.Kind.TEAM, t, teams[t] ?: sportsText(R.string.sportsui_a_team_id, t.substringAfter('|')), channels[key]) }
    s.leagueChannels.forEach { (l, key) -> out += ChannelLink(ChannelLink.Kind.LEAGUE, l, SportsCatalog.league(l)?.name ?: l, channels[key]) }
    s.eventChannels.forEach { (id, v) ->
        val start = v.substringAfterLast('|').toLongOrNull() ?: 0L
        if (start > now - 6 * HOUR) {
            val ev = games[id]
            val day = java.text.SimpleDateFormat(datePattern("EEEdMMM"), java.util.Locale.getDefault()).format(java.util.Date(start))
            out += ChannelLink(ChannelLink.Kind.GAME, id, (ev?.title ?: sportsText(R.string.sportsui_a_game)) + ", " + day, channels[v.substringBeforeLast('|')])
        }
    }
    return out.sortedWith(compareBy<ChannelLink> { it.kind.ordinal }.thenBy { it.label.lowercase() })
}
fun SportsRepository.clearFixes() = updateSettings { it.copy(networkChannels = emptyMap(), eventChannels = emptyMap(), blocked = emptySet(), teamChannels = emptyMap(), leagueChannels = emptyMap()) }
/** The channel to tune for a reminder or "watch now": the best match, if any. */
fun SportsRepository.bestChannel(eventId: String, requireSure: Boolean = false): ChannelMatch? {
    val settings = settings.value
    if (channelOrder.value.enabled) {
        return matches.value[eventId]?.firstOrNull {
            it.channel.sourceId != SportsAddonSource.SOURCE_ID && (!requireSure || it.sure)
        }
    }
    return visiblePlaylistMatches.value[eventId]?.let { ChannelRegions.regionFirst(it, settings.channelRegion) }
        ?.firstOrNull()?.takeIf { !requireSure || it.sure }
}
internal fun SportsRepository.channelsForPicker(): List<LiveChannel> = channelStore.allDisplayChannels.value
/** League Networks: use this channel for the network (saved, and synced with the other Sports settings). */
fun SportsRepository.pickLeagueNetwork(networkId: String, channelKey: String) =
    updateSettings { it.copy(leagueNetworkChannels = it.leagueNetworkChannels + (networkId to channelKey)) }
/** League Networks: back to the automatic channel. */
fun SportsRepository.resetLeagueNetwork(networkId: String) =
    updateSettings { it.copy(leagueNetworkChannels = it.leagueNetworkChannels - networkId) }
/**
 * What's on now and what's next on each channel, from the stored guide (however far ahead,
 * so a channel that's only on some nights still says when). Times are shifted by the guide
 * offset. Only the two shows needed are read for each channel: this is asked every minute
 * on a game's page, and it used to read a whole week of listings for up to 40 channels.
 */
suspend fun SportsRepository.nowAndNext(keys: Collection<String>): Map<String, Pair<com.nuvio.tv.livetv.model.EpgProgram?, com.nuvio.tv.livetv.model.EpgProgram?>> =
    withContext(Dispatchers.IO) {
        if (keys.isEmpty()) return@withContext emptyMap()
        val shift = prefs.settings.first().epgOffsetMinutes * MINUTE
        val now = System.currentTimeMillis()
        val listings = runCatching { guideDb.nowNext(now - shift, channels = keys) }
            .recoverCatching { guideDb.range(now - shift, now - shift + 7 * DAY, channels = keys) }
            .getOrDefault(emptyMap())
        keys.associateWith { k ->
            val list = listings[k].orEmpty()
                .map { p -> if (shift == 0L) p else p.copy(startMs = p.startMs + shift, stopMs = p.stopMs + shift) }
                .sortedBy { it.startMs }
            list.firstOrNull { it.isLive(now) } to list.firstOrNull { it.startMs > now }
        }
    }

// ------------------------------------------------------------------ days
