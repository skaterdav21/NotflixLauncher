package com.nuvio.tv.livetv.sports

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import com.nuvio.tv.livetv.sports.SportsRepository.GameSummary
import com.nuvio.tv.livetv.sports.SportsRepository.HeldExtras
import com.nuvio.tv.livetv.sports.SportsRepository.LeagueData
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.DAY
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.EUROPEAN_TABLES
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.HOUR
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.MINUTE
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.RACING_TABLES
import com.nuvio.tv.livetv.data.BackgroundWork
import com.nuvio.tv.livetv.data.isSmallLiveTvHeap
import com.nuvio.tv.R
import com.nuvio.tv.ui.screens.settings.MemoryBudget

/**
 * Channel key -> the live game it's showing, for the Live TV info bar, the guide, the corner
 * card and the game panel:
 *  - the game you picked to watch on that channel (from a game's page, the Games list…),
 *    with or without a guide;
 *  - else a sure match;
 *  - else a likely one when it's the only live game that channel could be showing (a network
 *    channel like ESPN with a game on);
 *  - else any match the Sports page shows when it's the only live game on that channel (a
 *    channel with no guide, matched only by its network's name), so a channel listed under
 *    a game shows that game wherever it's opened from. Two live games on one channel and
 *    nothing we're sure of: no game, rather than the wrong score.
 * Streams from your sports add-ons belong to their game, so they count as that game too.
 * A channel found through its guide or its network drops the game once its guide has had
 * something else entirely on for a while (Saturday Night Live after the game was matched).
 */
internal fun SportsRepository.rebuildLiveScores() {
    val evs = events.value.associateBy { it.id }
    val perChannel = HashMap<String, MutableList<Pair<SportsEvent, ChannelMatch>>>()
    val now = System.currentTimeMillis()
    val guideNow = now - guideShiftMs.value
    val shows = liveRepo.programs.value
    fun somethingElseOn(ev: SportsEvent, m: ChannelMatch): Boolean {
        if (m.how !is MatchReason.Guide && m.how !is MatchReason.ListedByEspn) return false
        val p = shows[m.channel.key]?.firstOrNull { guideNow >= it.startMs && guideNow < it.stopMs } ?: return false
        // A game often runs past its slot in the guide: give it a while before believing the guide.
        if (guideNow - p.startMs < OVERRUN_GRACE_MS) return false
        return !SportsMatcher.couldBeGame(ev, p)
    }
    fun collect(all: Map<String, List<ChannelMatch>>) {
        for ((id, list) in all) {
            val ev = evs[id] ?: continue
            if (ev.state != GameState.LIVE) continue
            list.forEach { m -> if (m.score > 0 && !somethingElseOn(ev, m)) perChannel.getOrPut(m.channel.key) { ArrayList() } += ev to m }
        }
    }
    collect(_matches.value)
    collect(_addonLive.value)
    val out = HashMap<String, SportsEvent>()
    val cards = HashMap<String, SportsEvent>()
    for ((key, found) in perChannel) {
        val sure = found.filter { it.second.sure }
        val likely = found.filter { it.second.score >= LIKELY_SCORE }
        val ev = when {
            sure.isNotEmpty() -> sure.maxByOrNull { it.second.score }?.first
            likely.isNotEmpty() -> likely.takeIf { l -> l.map { it.first.id }.distinct().size == 1 }?.first()?.first
            found.map { it.first.id }.distinct().size == 1 -> found.first().first
            else -> null
        } ?: continue
        cards[key] = ev
        if (ev.hasScore) out[key] = ev
    }
    // The game you picked on this channel wins: you told us what it's showing.
    SportsLive.picked.value?.let { (key, id) ->
        val ev = evs[id]?.takeIf { it.state == GameState.LIVE } ?: return@let
        cards[key] = ev
        if (ev.hasScore) out[key] = ev else out.remove(key)
    }
    SportsLive.byChannel.value = out
    SportsLive.cardByChannel.value = cards
}
/**
 * Score Delay: held-back changes show when they're due, scores elsewhere in the app follow
 * what the Sports page shows, and Scoring Alerts go off when the delayed score moves.
 */
internal fun SportsRepository.watchDelayedScores() {
    scope.launch {
        scoreDelay.nextChangeAt.collectLatest { at ->
            if (at == null) return@collectLatest
            delay((at - System.currentTimeMillis()).coerceAtLeast(0L) + 50L)
            delayTick.value++
        }
    }
    scope.launch {
        var before: Map<String, SportsEvent> = emptyMap()
        events.collect { list ->
            val now = list.associateBy { it.id }
            if (scoreDelayMs.value > 0 && before.isNotEmpty()) {
                runCatching { rebuildLiveScores() }
                list.filter { ev -> before[ev.id].let { it != null && it !== ev && (it.sides != ev.sides || it.state != ev.state) } }
                    .groupBy { it.leagueId }
                    .forEach { (leagueId, changed) ->
                        val league = SportsCatalog.league(leagueId) ?: return@forEach
                        noticeScoring(league, changed.mapNotNull { before[it.id] }, changed)
                    }
            }
            before = now
        }
    }
}
/**
 * A team you follow (or a game you asked alerts for) scored, or its game just finished:
 * tell the app (Scoring Alerts; full time comes with the final score).
 */
internal fun SportsRepository.noticeScoring(league: League, before: List<SportsEvent>, after: List<SportsEvent>) {
    val f = follows.value
    val alerts = settings.value.scoringAlerts
    val picked = f.alertGames.mapTo(HashSet()) { it.eventId }
    if (!alerts && picked.isEmpty()) return
    val old = before.associateBy { it.id }
    for (ev in after) {
        val prev = old[ev.id] ?: continue
        val chosen = ev.id in picked
        fun mine(teamId: String) = alerts && (f.followsTeam(league.id, teamId) || league.id in f.leagues)
        // Full time: once, as the game goes from live to finished.
        if (ev.state == GameState.POST && prev.state == GameState.LIVE) {
            if (ev.hasScore && (chosen || ev.sides.any { mine(it.team.id) })) {
                val side = ev.sides.firstOrNull { mine(it.team.id) } ?: ev.sides.firstOrNull() ?: continue
                SportsLive.alert(SportsAlert(ev, side.team, league, final = true))
            }
            continue
        }
        if (ev.state != GameState.LIVE || !ev.hasScore) continue
        if (!prev.hasScore) continue
        for (side in ev.sides) {
            if (!chosen && !mine(side.team.id)) continue
            val was = prev.sides.firstOrNull { it.team.id == side.team.id }?.score?.toDoubleOrNull() ?: continue
            val nowScore = side.score?.toDoubleOrNull() ?: continue
            if (nowScore > was) SportsLive.alert(SportsAlert(RugbyLive.fix(ev, rugbyLive.value, System.currentTimeMillis()), side.team, league))
        }
    }
}

// ------------------------------------------------------------------ teams, details
/** Whether [league] might have a table (it's asked once; one without is left out after that). */
fun SportsRepository.mayHaveTable(league: League): Boolean {
    if (noTable.containsKey(league.id) && System.currentTimeMillis() - (noTable[league.id] ?: 0L) < 12 * HOUR) return false
    if (tableSupport(league.id) == false) return false
    if (league.guideOnly) return false
    if (league.id.startsWith("tsdb/")) return league.kind != LeagueKind.EVENT
    if (league.espnPath == null) return false
    // International cricket: tours, not a league with a table.
    if (league.espnPath == "cricket/panel") return false
    if (league.kind == LeagueKind.EVENT) return league.sport == Sport.RACING && league.id in RACING_TABLES
    return league.sport !in setOf(Sport.GOLF, Sport.TENNIS, Sport.FIGHTING, Sport.WRESTLING, Sport.DARTS, Sport.SNOOKER)
}
/**
 * Leagues for the Tables page, in My Sports' order: your teams' leagues (and the European
 * club competitions they play in), the leagues you follow and the ones on your top bar.
 */
fun SportsRepository.tableLeagues(f: SportsFollows = follows.value): List<League> {
    val ids = LinkedHashSet<String>()
    for (key in SportsRows.rowKeys(f)) {
        when {
            key.startsWith("t:") -> f.teams.firstOrNull { "t:${it.key}" == key }?.let { t ->
                ids += t.leagueId
                SportsCatalog.relatedLeagues(t.leagueId).filter { it in EUROPEAN_TABLES }.forEach { ids += it }
            }
            key.startsWith("l:") -> ids += key.removePrefix("l:")
        }
    }
    return ids.mapNotNull { SportsCatalog.league(it) }.filter { mayHaveTable(it) }
}
internal fun SportsRepository.parseTable(league: League, raw: String, at: Long): Standings? = runCatching {
    if (league.id.startsWith("tsdb/")) Standings.parseTsdb(league, raw, at, context) else Standings.parseEspn(league, raw, at, context)
}.getOrNull()?.takeIf { s -> s.groups.any { it.rows.isNotEmpty() } }
/** The tables My Sports' row headers need ("2nd in Premier League"): your teams' own leagues. */
suspend fun SportsRepository.loadTeamTables() {
    val ids = follows.value.teams.map { it.leagueId }.distinct()
    for (id in ids) {
        val l = SportsCatalog.league(id) ?: continue
        if (!mayHaveTable(l)) continue
        runCatching { standings(id) }
    }
}
/**
 * A team as the app knows it (colours and logo from its league's team list), for a row of a
 * table: so following it from the table is the same as following it anywhere else.
 */
fun SportsRepository.teamFor(leagueId: String, row: StandingsRow): TeamInfo {
    val league = SportsCatalog.league(leagueId)
    val info = league?.let { l -> (synchronized(teamCache) { teamCache[l.id] } ?: cachedTeams(l)).firstOrNull { it.id == row.id } }
        ?: tsdbTeams[leagueId]?.firstOrNull { it.id == row.id }
        ?: known.value.asSequence().flatMap { it.sides.asSequence() }.map { it.team }
            .firstOrNull { it.id == row.id && SportsCatalog.teamFamily(it.leagueId) == SportsCatalog.teamFamily(leagueId) }
    return info?.copy(leagueId = leagueId, logo = info.logo ?: row.logo)
        ?: TeamInfo(leagueId, row.id, row.shortName, row.name, row.abbr, null, null, null, row.logo)
}
/**
 * A team's games for its card: results and games to come. A followed team's season is
 * already here; another team's is fetched (and kept for an hour, so its games open).
 */
suspend fun SportsRepository.teamGames(team: TeamInfo): List<SportsEvent> = withContext(Dispatchers.IO) {
    val fam = SportsCatalog.teamFamily(team.leagueId)
    fun mine(ev: SportsEvent) = ev.sides.any { it.team.id == team.id && SportsCatalog.teamFamily(it.team.leagueId) == fam }
    val now = System.currentTimeMillis()
    val league = SportsCatalog.league(team.leagueId)
    val followed = follows.value.teams.any { it.leagueId == team.leagueId && it.teamId == team.id }
    val cur = lookedUp.value[team.key]
    val path = league?.espnPath
    if (!followed && league != null && path != null && (cur == null || now - cur.fetchedAt > HOUR)) {
        val raws = ArrayList<Pair<League, String>>()
        runCatching { feeds.teamScheduleRaw(path, team.id, fixtures = false) }.getOrNull()?.let { raws += league to it }
        if (path.startsWith("soccer/") || league.national) {
            runCatching { feeds.teamScheduleRaw(path, team.id, fixtures = true) }.getOrNull()?.let { raws += league to it }
        }
        if (raws.isNotEmpty()) {
            val list = mergeSchedule(raws)
            // Only a few teams at a time (the most recent ones).
            lookedUp.update { m -> (m + (team.key to LeagueData(list, now, null))).entries.sortedByDescending { it.value.fetchedAt }.take(6).associate { it.key to it.value } }
        }
    }
    known.value.filter(::mine).distinctBy { dedupeKey(it) }.sortedBy { it.startMs }
}
suspend fun SportsRepository.teams(league: League): List<TeamInfo> = withContext(Dispatchers.IO) {
    if (league.id.startsWith("tsdb/")) {
        if (tsdbTeams[league.id] == null) runCatching { feeds.footballIndexRaw() }.getOrNull()?.let { raw ->
            if (applyTsdbIndex(raw)) {
                tsdbIndexAt = System.currentTimeMillis()
                runCatching { File(dir, "tsdb_index.json").writeText(raw) }
            }
        }
        return@withContext tsdbTeams[league.id].orEmpty()
    }
    // Countries: the same list whichever international competition you open (every country
    // ESPN lists in any of them), so England is there even between tournaments.
    if (league.national) {
        val all = LinkedHashMap<String, TeamInfo>()
        for (l in SportsCatalog.leagues.filter { it.national && it.nationalGroup == league.nationalGroup }) {
            leagueTeams(l).forEach { t -> all.putIfAbsent(t.id, if (l.id == league.id) t else t.copy(leagueId = league.id)) }
        }
        return@withContext all.values.sortedBy { it.fullName.lowercase(Locale.ROOT) }
    }
    leagueTeams(league)
}
internal fun SportsRepository.leagueTeams(league: League): List<TeamInfo> {
    synchronized(teamCache) { teamCache[league.id] }?.let { return it }
    if (league.espnPath == null) return emptyList()
    val file = File(dir, "teams_${safe(league.id)}.json")
    val fresh = file.exists() && System.currentTimeMillis() - file.lastModified() < 7 * DAY
    val raw = (if (fresh) runCatching { file.readText() }.getOrNull() else null)
        ?: runCatching { feeds.teamsRaw(league).also { runCatching { file.writeText(it) } } }.getOrNull()
        ?: runCatching { file.readText() }.getOrNull()
        ?: return emptyList()
    val list = runCatching { SportsFeeds.parseTeams(league, raw) }.getOrDefault(emptyList())
        .sortedBy { (it.location ?: it.fullName).lowercase(Locale.ROOT) }
    if (list.isNotEmpty()) synchronized(teamCache) { teamCache[league.id] = list }
    return list
}
/**
 * The game's ESPN summary, one request for the latest scoring and everything under it (team
 * stats, leaders, form, the table…). Asked again after 25 seconds while it's on (straight away
 * when the score changes), otherwise after half an hour.
 */
internal suspend fun SportsRepository.summaryFor(ev: SportsEvent): GameSummary? {
    val key = "${ev.id}|${ev.away?.score}-${ev.home?.score}-${ev.state}"
    val job = synchronized(summaryCache) {
        summaryInFlight[key]?.takeIf { it.isActive } ?: scope.async { loadSummary(ev) }.also { d ->
            summaryInFlight[key] = d
            d.invokeOnCompletion { synchronized(summaryCache) { if (summaryInFlight[key] === d) summaryInFlight.remove(key) } }
        }
    }
    return job.await()
}
internal suspend fun SportsRepository.loadSummary(ev: SportsEvent): GameSummary? = withContext(Dispatchers.IO) {
    val league = SportsCatalog.league(ev.leagueId) ?: return@withContext null
    if (league.kind != LeagueKind.TEAMS) return@withContext null
    // TheSportsDB's games: the details the nuvio-data job keeps (finished and live games).
    val tsdbId = if (league.espnPath == null && ev.id.startsWith("tsdb:") && ev.home != null) ev.id.substringAfterLast(':') else null
    val id = ev.espnId ?: tsdbId ?: return@withContext null
    if (league.espnPath == null && tsdbId == null) return@withContext null
    val sig = "${ev.away?.score}-${ev.home?.score}-${ev.state}"
    val cached = synchronized(summaryCache) { summaryCache[ev.id] }
    if (cached != null && cached.sig == sig && System.currentTimeMillis() - cached.at < (if (ev.state == GameState.LIVE) 25_000 else 30 * MINUTE)) return@withContext cached
    if (tsdbId != null && ev.state == GameState.PRE) return@withContext null
    val root = runCatching {
        if (tsdbId != null) SportsFeeds.tsdbSummary(feeds.tsdbGameRaw(tsdbId), ev) else feeds.summaryJson(league, id)
    }.getOrNull() ?: return@withContext cached
    val plays = if (ev.state == GameState.PRE) emptyList() else runCatching { SportsFeeds.parseSummary(root) }.getOrDefault(emptyList())
    val extras = runCatching { SportsExtras.parse(root, ev, league.sport, context) }.getOrDefault(GameExtras())
    // Highlights are only looked for once a game is over (see lookForVideos): a live game's
    // details are fetched every 30 seconds while watched, so they skip reading the videos.
    val clips = if (tsdbId != null || ev.state != GameState.POST) emptyList() else runCatching { SportsVideos.espn(root) }.getOrDefault(emptyList())
    GameSummary(System.currentTimeMillis(), sig, plays, extras, clips).also { synchronized(summaryCache) { summaryCache[ev.id] = it } }
}
/** The game's scoring plays (touchdowns, goals…), when ESPN has them. */
suspend fun SportsRepository.scoringPlays(ev: SportsEvent): List<ScoringPlay> {
    if (ev.state == GameState.PRE) return emptyList()
    val plays = summaryFor(ev)?.plays.orEmpty()
    // Score Delay: a play past the score shown waits until that score shows.
    return if (scoreDelayMs.value > 0) SportsScoreDelay.playsUpTo(plays, ev) else plays
}
/** Everything else about the game ESPN has (see [GameExtras]); null when there's nothing to ask. */
suspend fun SportsRepository.gameExtras(ev: SportsEvent): GameExtras? = heldExtras(ev)?.shown
suspend fun SportsRepository.heldExtras(ev: SportsEvent): HeldExtras? {
    val summary = summaryFor(ev) ?: return null
    val delayMs = scoreDelayMs.value
    if (delayMs <= 0 || ev.state != GameState.LIVE) return HeldExtras(summary.extras, summary.extras, 0L)
    // Score Delay: live stats and win chances as they were that long ago (none until then).
    return synchronized(delayedExtras) {
        val l = delayedExtras.getOrPut(ev.id) { ArrayDeque() }
        if (l.lastOrNull()?.first != summary.at) l.addLast(summary.at to summary.extras)
        val cutoff = System.currentTimeMillis() - delayMs
        while (l.size > 1 && l[1].first <= cutoff) l.removeFirst()
        val oldest = l.first()
        if (oldest.first <= cutoff) HeldExtras(oldest.second, summary.extras, 0L)
        else HeldExtras(null, summary.extras, oldest.first - cutoff)
    }
}
