package com.nuvio.tv.livetv.sports

import com.nuvio.tv.livetv.model.LiveTvLoadReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import com.nuvio.tv.R
import com.nuvio.tv.livetv.sports.SportsRepository.LeagueData
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.DAY
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.HOUR
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.MINUTE
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.RAW_SEP
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.SEASON_KEY
import com.nuvio.tv.livetv.data.BackgroundWork
import com.nuvio.tv.livetv.data.isSmallLiveTvHeap
import com.nuvio.tv.ui.screens.settings.MemoryBudget

/**
 * Non-league football: the list of leagues and teams (twice a day, for Pick Your Teams),
 * and the seasons of leagues you follow a team in or have on the top bar (every few minutes
 * while one of their games is on).
 */
internal suspend fun SportsRepository.updateTsdb(now: Long, force: Boolean, requiredOnly: Boolean = false) {
    if (!requiredOnly) com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
    val viewing = viewers.value > 0
    val f = follows.value
    val indexAge = now - tsdbIndexAt
    if (!requiredOnly && ((viewing && indexAge > 12 * HOUR) || (force && indexAge > 30 * MINUTE))) {
        sportsCatching { feeds.footballIndexRaw() }.getOrNull()?.let { raw ->
            if (applyTsdbIndex(raw)) {
                tsdbIndexAt = System.currentTimeMillis()
                sportsCatching { File(dir, "tsdb_index.json").writeText(raw) }
            }
        } ?: run { tsdbIndexAt = now - 11 * HOUR }
    }
    // Every one of these (non-league football, rugby league and cricket outside the big
    // competitions...), not just your region's: they're nuvio-data's own files, already
    // fetched once a day by its shared job, so reading one more of them costs nothing extra
    // against TheSportsDB itself — the region gate here was only ever about tidiness.
    val wanted = (followedLeagueIds(f) + SportsCatalog.all.map { it.id }).distinct().filter { fromTsdb(it) }
    val required = if (requiredOnly) requiredDuringPlayback() else emptySet()
    for (id in wanted) {
        if (requiredOnly && id !in required) continue
        if (!requiredOnly) com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
        val l = SportsCatalog.league(id) ?: continue
        val cur = tsdbData.value[id]
        val busy = cur?.events?.any { it.state == GameState.LIVE || (it.state == GameState.PRE && it.startMs in (now - 20 * MINUTE)..(now + 15 * MINUTE)) } == true
        val maxAge = when {
            busy && (viewing || force) -> 4 * MINUTE
            busy -> 10 * MINUTE
            force -> 30 * MINUTE
            else -> 3 * HOUR
        }
        if (cur != null && now - cur.fetchedAt < maxAge) continue
        val tid = tsdbFileId(id)
        val raw = sportsCatching { feeds.footballLeagueRaw(tid) }.getOrNull()
        val at = System.currentTimeMillis()
        if (raw == null) {
            tsdbData.update { m -> m + (id to LeagueData(m[id]?.events.orEmpty(), at - maxAge + 5 * MINUTE, "failed")) }
            continue
        }
        val teams = tsdbTeams[id].orEmpty().associateBy { it.id }
        val list = sportsCatching { SportsFeeds.parseFootballLeague(l, raw, teams) }.getOrDefault(emptyList())
        tsdbData.update { it + (id to LeagueData(list, at, null)) }
        sportsCatching { File(dir, "tsdb_$tid.json").writeText(raw) }
    }
    // Only tidy up once the league list has loaded: without it, every league that only comes
    // from that list looks unwanted, and their games (already fetched) were thrown away.
    if (!requiredOnly && SportsCatalog.extra.isNotEmpty() && tsdbData.value.keys.any { it !in wanted }) {
        tsdbData.update { m -> m.filterKeys { it in wanted } }
    }
}
/** The non-league leagues and their teams, from the list file. False if it couldn't be read. */
internal fun SportsRepository.applyTsdbIndex(raw: String): Boolean {
    val list = sportsCatching { SportsFeeds.parseFootballIndex(raw) }.getOrNull() ?: return false
    if (list.isEmpty()) return false
    list.forEach { if (!it.alias) tsdbTeams[it.league.id] = it.teams }
    tsdbAlias = list.filter { it.alias }.associate { it.league.id to it.tsdbId }
    _listingSourceLeagues.value = SportsCatalog.all.filter(SportsEventListings::hasSourceChoice)
        .mapTo(HashSet()) { it.id }.apply { addAll(tsdbAlias.keys) }
    SportsCatalog.setExtra(list.filterNot { it.alias }.map { it.league })
    return true
}
/**
 * A league's games for the three days around today: one request for the whole range; if the
 * feed won't take that, one request per day; failing that, whatever day the feed picks.
 */
internal suspend fun SportsRepository.fetchScoreboard(l: League, @Suppress("UNUSED_PARAMETER") from: String, @Suppress("UNUSED_PARAMETER") to: String, days: List<String>): List<String> {
    // ESPN turns down a range of days ("20261019-20261021": HTTP 400, in every league), so
    // a day at a time (the ESPN check in nuvio-data showed it). The days are independent
    // requests, so they go out together: the wait is one round trip, not three.
    val firstError = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
    val singles = if (smallMemory || days.size < 2) days.mapNotNull { d ->
        scoreCheckpoint(l.id)
        sportsCatching { feeds.scoreboardDayRaw(l, d) }.onFailure { firstError.compareAndSet(null, it) }.getOrNull()
    } else kotlinx.coroutines.coroutineScope {
        days.map { d ->
            async(Dispatchers.IO) {
                scoreCheckpoint(l.id)
                sportsCatching { feeds.scoreboardDayRaw(l, d) }.onFailure { firstError.compareAndSet(null, it) }.getOrNull()
            }
        }.awaitAll().filterNotNull()
    }
    if (singles.isNotEmpty()) return singles
    scoreCheckpoint(l.id)
    sportsCatching { feeds.scoreboardDefaultRaw(l) }.getOrNull()?.let { return listOf(it) }
    throw firstError.get() ?: java.io.IOException("no answer")
}
/**
 * [l]'s scoreboard for [days], from the shared cache nuvio-data's own job keeps (one GitHub
 * file, read by every TV, instead of every TV asking ESPN itself): yesterday, today and
 * tomorrow for every built-in league that isn't being followed, played, or shown right now.
 * Falls back to asking ESPN directly only for a day the cache hasn't reached yet, and only
 * once this league's own data has gone properly stale — so a brand-new league, or the shared
 * job being a few minutes behind, doesn't turn into a direct ESPN call for every one of the
 * ~150 leagues this covers, every few minutes.
 */
internal fun SportsRepository.fetchViaSharedCache(l: League, days: List<String>, now: Long, directProblem: String? = null): List<String>? {
    scoreCheckpoint(l.id)
    // days = [yesterday, today, tomorrow]; today can go a little longer between shared
    // refreshes than the app would ask for it itself, edge days much longer still.
    // The file is read once for all three days, and not at all when it hasn't changed.
    val read = feeds.espnSharedRead(l.id, "day", days, now) { i -> if (i == 1) 20 * MINUTE else 90 * MINUTE }
    if (read?.unchanged == true) {
        if (leagueData.value[l.id] != null) return null
        feeds.forgetShared(l.id, "day")
        return fetchViaSharedCache(l, days, now, directProblem)
    }
    val found = read?.raws.orEmpty()
    val byDay = days.map { d -> d to found[d] }
    val have = byDay.mapNotNull { it.second }
    val missing = byDay.filter { it.second == null }.map { it.first }
    if (missing.isEmpty()) return have
    val longStale = now - lastChecked(l.id, leagueData.value[l.id]) > 90 * MINUTE
    // ESPN asked only when it hasn't just turned this TV away (or was asked a moment ago).
    var directWhy = directProblem
    val direct = if (directProblem == null && feeds.scoreboardRefusal(l, now) == null && (longStale || have.isEmpty())) missing.mapNotNull { d ->
        scoreCheckpoint(l.id)
        sportsCatching { feeds.scoreboardDayRaw(l, d) }.onFailure { if (directWhy == null) directWhy = describe(it) }.getOrNull()
    } else emptyList()
    val all = (have + direct).ifEmpty { feeds.spare.scoreboards(l.id, days, now, feeds::get) }
    if (all.isEmpty()) {
        val provider = SportsScoreProvider.forPath(l.espnPath).label
        val reason = directWhy ?: feeds.scoreboardRefusal(l, now)?.let { "HTTP $it" }
            ?: context.getString(R.string.iptv_sports_no_answer)
        throw java.io.IOException("$provider: $reason; ${read?.problem ?: context.getString(R.string.iptv_sports_shared_copy_not_yet)}")
    }
    return all
}
/**
 * The same idea as [fetchViaSharedCache], for the day-after-tomorrow-to-a-week-ahead window:
 * the shared cache's own week-ahead days are allowed to go longer between refreshes (they're
 * a schedule, not a live score), falling back to a direct day-at-a-time ESPN call only for a
 * day the cache hasn't reached yet, once this league's own week data has gone stale.
 */
internal suspend fun SportsRepository.fetchWeekViaSharedCache(l: League, singleDays: List<String>, now: Long): List<String>? {
    com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
    val read = feeds.espnSharedRead(l.id, "week", singleDays, now) { 6 * HOUR }
    if (read?.unchanged == true) {
        if (weekData.value[l.id] != null) return null
        feeds.forgetShared(l.id, "week")
        return fetchWeekViaSharedCache(l, singleDays, now)
    }
    val found = read?.raws.orEmpty()
    val byDay = singleDays.map { d -> d to found[d] }
    val have = byDay.mapNotNull { it.second }
    val missing = byDay.filter { it.second == null }.map { it.first }
    if (missing.isEmpty()) return have
    val longStale = now - lastChecked("wk|" + l.id, weekData.value[l.id]) > 8 * HOUR
    val direct = if (feeds.scoreboardRefusal(l, now) == null && (longStale || have.isEmpty())) missing.mapNotNull { d ->
        com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
        sportsCatching { feeds.scoreboardDayRaw(l, d) }.getOrNull()
    } else emptyList()
    return have + direct
}
/** [describe] for the page: only reasons a person can use (null: none, so the page gives none). */
internal fun plainReason(e: Throwable): String? = when (e) {
    is java.net.UnknownHostException -> sportsText(R.string.sportsui_err_no_internet)
    is java.net.SocketTimeoutException -> sportsText(R.string.sportsui_err_timed_out)
    else -> null
}
/** "(…)" left empty when there was no reason to give. */
internal val EMPTY_BRACKETS = Regex("""\s*[(（]\s*[)）]""")
internal fun SportsRepository.describe(e: Throwable): String = when (e) {
    is java.net.UnknownHostException -> sportsText(R.string.sportsui_err_no_internet)
    is java.net.SocketTimeoutException -> sportsText(R.string.sportsui_err_timed_out)
    is javax.net.ssl.SSLException -> sportsText(R.string.sportsui_err_ssl, e.message?.take(60) ?: "")
    else -> e.message?.take(80)?.ifBlank { null } ?: e.javaClass.simpleName
}
internal suspend fun SportsRepository.coroutineScopeFetch(list: List<League>, block: suspend (League) -> Unit) {
    kotlinx.coroutines.coroutineScope { list.map { l -> async { block(l) } }.awaitAll() }
}
/** TheSportsDB's team colours (nuvio-data's sportsdb/colors.json); the saved copy when it can't be reached. */
internal fun SportsRepository.updateTeamColors() {
    val raw = sportsCatching { feeds.teamColorsRaw() }.getOrNull() ?: return
    if (TeamColors.loadFile(raw)) sportsCatching { File(dir, "team_colors.json").writeText(raw) }
}
/** TheSportsDB's TV listings (a few hundred games' channels in many countries); the last saved copy when the file can't be reached. */
internal suspend fun SportsRepository.updateTv() {
    val file = File(dir, "tv.json")
    val raw = sportsCatching { feeds.tvListingsRaw() }.onSuccess { sportsCatching { file.writeText(it) } }.getOrNull() ?: return
    val list = sportsCatching { SportsTvListings.parse(raw) }.getOrDefault(emptyList())
    if (list.isNotEmpty()) tvData.value = list
}
/**
 * [team]'s players, or null when we have none for it. The files change weekly, so a saved copy under
 * a week old is used as it is; an older one only when the file can't be reached.
 */
suspend fun SportsRepository.teamPlayers(team: TeamInfo): Roster? = withContext(Dispatchers.IO) {
    runCatching {
        fun cached(f: File): String? = f.takeIf { it.exists() }?.let { runCatching { it.readText() }.getOrNull() }
        fun fresh(f: File) = f.exists() && System.currentTimeMillis() - f.lastModified() < 7L * 24 * 3600 * 1000
        val iFile = File(dir, "players_index.json")
        val index = playersIndex ?: run {
            val raw = (if (fresh(iFile)) cached(iFile) else null)
                ?: runCatching { feeds.playersIndexRaw() }.onSuccess { runCatching { iFile.writeText(it) } }.getOrNull()
                ?: cached(iFile)
            SportsPlayers.parseIndex(raw ?: return@runCatching null)
        }.also { playersIndex = it }
        val entry = SportsPlayers.find(team, index) ?: return@runCatching null
        val tFile = File(dir, "pl_${entry.id}.json")
        val raw = (if (fresh(tFile)) cached(tFile) else null)
            ?: runCatching { feeds.playersRaw(entry.id) }.onSuccess { runCatching { tFile.writeText(it) } }.getOrNull()
            ?: cached(tFile) ?: return@runCatching null
        SportsPlayers.parseRoster(raw).takeIf { it.players.isNotEmpty() }
    }.getOrNull()
}
internal suspend fun SportsRepository.updateFixtures(requiredOnly: Boolean = false) {
    if (!requiredOnly) com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
    val required = if (requiredOnly) requiredDuringPlayback() else emptySet()
    val now = System.currentTimeMillis()
    // Every one of these, not just your region's: one request per slug regardless of how
    // many leagues or regions use it, so there's no traffic reason to hold any of them back.
    // (Leagues TheSportsDB's files fill, WWE or MotoGP, are read with those instead.)
    val leagues = SportsCatalog.all.filter { it.fixtureSlug != null && it.id !in tsdbAlias }
    for (l in leagues) {
        if (requiredOnly && (l.id !in required || now - (fixtureData.value[l.id]?.fetchedAt ?: 0L) < 10 * MINUTE)) continue
        if (!requiredOnly) com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
        val slug = l.fixtureSlug ?: continue
        val file = File(dir, "fx_$slug.json")
        val raw = sportsCatching { feeds.fixturesRaw(slug) }.onSuccess { sportsCatching { file.writeText(it) } }.getOrNull()
            ?: sportsCatching { file.readText() }.getOrNull() ?: continue
        val list = sportsCatching { SportsFeeds.parseFixtures(l, raw) }.getOrDefault(emptyList())
        fixtureData.update { it + (l.id to LeagueData(list, System.currentTimeMillis(), null)) }
    }
    // Wrestling's schedule (from TheSportsDB, through a file a GitHub job keeps up to date).
    // (Boxing's fight cards come in the same file.) One request total, whoever asks for it.
    val wrestling = SportsCatalog.all.filter {
        (it.sport == Sport.WRESTLING || it.id == "guide/boxing") && it.id !in tsdbAlias &&
            (!requiredOnly || (it.id in required && now - (fixtureData.value[it.id]?.fetchedAt ?: 0L) >= 10 * MINUTE))
    }.map { it.id }.toSet()
    if (wrestling.isNotEmpty()) {
        if (!requiredOnly) com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
        val file = File(dir, "fx_wrestling.json")
        val raw = sportsCatching { feeds.wrestlingRaw() }.onSuccess { sportsCatching { file.writeText(it) } }.getOrNull()
            ?: sportsCatching { file.readText() }.getOrNull()
        if (raw != null) {
            val byLeague = sportsCatching { SportsFeeds.parseWrestling(raw) }.getOrDefault(emptyMap())
            val at = System.currentTimeMillis()
            fixtureData.update { cur ->
                cur + byLeague.filterKeys { it in wrestling }.mapValues { (_, list) -> LeagueData(list, at, null) }
            }
        }
    }
}
/** Where a followed league's weeks ahead ("ah_") or season ("as_", [SEASON_KEY]) are saved. */
internal fun SportsRepository.aheadFile(key: String): File =
    if (key.startsWith(SEASON_KEY)) File(dir, "as_${safe(key.removePrefix(SEASON_KEY))}.json") else File(dir, "ah_${safe(key)}.json")
/**
 * Your leagues' weeks ahead and seasons as last saved, so their My Sports rows (UFC, F1,
 * golf: nothing this week) show as soon as the page opens instead of after every league's
 * week has been fetched. Kept at their saved time, so they're fetched again when due.
 */
internal fun SportsRepository.readSavedAhead(f: SportsFollows): Map<String, LeagueData> {
    val now = System.currentTimeMillis()
    val out = HashMap<String, LeagueData>()
    for (id in (f.pins + f.leagues).toSet()) {
        val l = SportsCatalog.league(id) ?: continue
        if (l.espnPath == null) continue
        for (key in listOf(id, SEASON_KEY + id)) {
            val file = aheadFile(key)
            if (!file.exists()) continue
            runCatching {
                if (now - file.lastModified() > 7 * DAY) return@runCatching
                val (savedAt, games) = readGames(l, file.readText(), "ah|$key") ?: return@runCatching
                out[key] = LeagueData(games, savedAt, null)
            }
        }
    }
    return out
}
/** A league's week ahead as last saved (left out when over 3 days old). */
internal fun SportsRepository.readSavedWeek(l: League, now: Long): LeagueData? {
    val file = File(dir, "wk_${safe(l.id)}.json")
    if (!file.exists()) return null
    return runCatching {
        if (now - file.lastModified() > 3 * DAY + HOUR) return@runCatching null
        val (savedAt, games) = readGames(l, file.readText(), "wk|" + l.id) ?: return@runCatching null
        // Checked since without a change: as fresh as that check.
        val at = maxOf(savedAt, file.lastModified())
        if (now - at > 3 * DAY) return@runCatching null
        LeagueData(games, at, null)
    }.getOrNull()
}
/** Where a followed league's last week of results (2 to 7 days back) is saved. */
internal fun SportsRepository.pastFile(leagueId: String): File = File(dir, "pa_${safe(leagueId)}.json")
/**
 * Everything you follow, as last saved, read straight away so My Sports has it when the
 * page opens: your leagues' week ahead and last week's results, and your teams' seasons
 * (these used to wait for the slow pass over every league, and last week's results
 * weren't saved at all).
 */
internal fun SportsRepository.readSavedMine(f: SportsFollows) {
    val now = System.currentTimeMillis()
    val leagues = followedLeagueIds(f).mapNotNull { SportsCatalog.league(it) }.filter { it.espnPath != null }
    val wk = HashMap<String, LeagueData>()
    for (l in leagues) readSavedWeek(l, now)?.let { wk[l.id] = it }
    // Last week's results, for the leagues with a row of their own.
    for (id in (f.pins + f.leagues).toSet()) {
        val l = SportsCatalog.league(id)?.takeIf { it.espnPath != null } ?: continue
        val file = pastFile(id)
        if (!file.exists()) continue
        runCatching {
            if (now - file.lastModified() > 2 * DAY) return@runCatching
            val (savedAt, games) = readGames(l, file.readText(), "pa|$id") ?: return@runCatching
            wk["p|$id"] = LeagueData(games, savedAt, null)
        }
    }
    if (wk.isNotEmpty()) weekData.update { wk + it }
    val sched = HashMap<String, LeagueData>()
    for (t in f.teams) {
        // The schedule as already worked out (short form), when it's as new as the raw answers:
        // reading and parsing ESPN's whole season answers for every followed team took seconds.
        val quick = File(dir, "ts2_${safe(t.key)}.json")
        val rawFile = File(dir, "ts_${safe(t.key)}.json")
        if (quick.exists() && (!rawFile.exists() || quick.lastModified() >= rawFile.lastModified() - 5_000L)) {
            val got = runCatching {
                val text = quick.readText()
                val nl = text.indexOf('\n')
                val at = text.substring(1, nl).toLong()
                SportsEventCodec.decode(text.substring(nl + 1))?.let { LeagueData(it, at, null) }
            }.getOrNull()
            if (got != null) { sched[t.key] = got; continue }
        }
        val file = rawFile
        if (!file.exists()) continue
        runCatching {
            val text = file.readText()
            val nl = text.indexOf('\n')
            val at = text.substring(0, nl).toLong()
            val raws = text.substring(nl + 1).split(RAW_SEP).mapNotNull { part ->
                val tab = part.indexOf('\t')
                if (tab <= 0) null else SportsCatalog.league(part.substring(0, tab))?.let { it to part.substring(tab + 1) }
            }
            if (raws.isNotEmpty()) {
                val worked = LeagueData(mergeSchedule(raws), at, null)
                sched[t.key] = worked
                sportsCatching { quick.writeText("P$at\n" + SportsEventCodec.encode(worked.events)) }
            }
        }
    }
    if (sched.isNotEmpty()) scheduleData.update { sched + it }
}
/** The saved scores of [ids] (leagues read from their files; too old ones are left out). */
internal fun SportsRepository.readSavedScores(ids: Set<String>): Map<String, LeagueData> {
    val now = System.currentTimeMillis()
    val m = HashMap<String, LeagueData>()
    for (l in SportsCatalog.leagues) {
        if (l.espnPath == null || l.id !in ids) continue
        readSavedLeague(l, now)?.let { m[l.id] = it }
    }
    return m
}
internal fun SportsRepository.readSavedLeague(l: League, now: Long): LeagueData? {
    val file = File(dir, "sb_${safe(l.id)}.json")
    if (!file.exists()) return null
    return runCatching {
        // Too old to be worth reading (saved more than 2 days ago).
        if (now - file.lastModified() > 2 * DAY + HOUR) return@runCatching null
        val (savedAt, games) = readGames(l, file.readText(), "sb|" + l.id) ?: return@runCatching null
        // Checked since without a change: as fresh as that check.
        val at = maxOf(savedAt, file.lastModified())
        if (now - at > 2 * DAY) return@runCatching null
        // Saved a while ago: counts as old, so it's checked again when wanted.
        LeagueData(games, at, null)
    }.getOrNull()
}
/** TheSportsDB's TV listings as last saved: on their own, so the rest needn't wait for them (1.4 s on a Shield). */
internal fun SportsRepository.loadSavedTv() {
    val t0 = System.currentTimeMillis()
    runCatching {
        File(dir, "tv.json").takeIf { it.exists() }?.readText()?.let { raw ->
            val list = SportsTvListings.parse(raw)
            if (list.isNotEmpty()) tvData.value = list
        }
    }
    val took = System.currentTimeMillis() - t0
    if (took >= 300) LiveTvLoadReport.add("Sports: reading saved TV listings took $took ms (in the background)")
}
/** The saved week-ahead files: league -> games (too old ones left out). */
internal fun SportsRepository.readSavedWeeks(now: Long): HashMap<String, LeagueData> {
    val wk = HashMap<String, LeagueData>()
    for (l in SportsCatalog.leagues) {
        if (l.espnPath == null || l.id in weekData.value) continue
        readSavedWeek(l, now)?.let { wk[l.id] = it }
    }
    return wk
}
/** Everything else saved last time ([skip]: leagues whose scores were already read). */
internal fun SportsRepository.loadCache(skip: Set<String> = emptySet()) {
    val now = System.currentTimeMillis()
    // Which saved files take long to read at start-up (shown in the Start-Up Report when over 0.3 s).
    var lapAt = System.currentTimeMillis()
    fun lap(what: String) {
        val t = System.currentTimeMillis()
        if (t - lapAt >= 300) LiveTvLoadReport.add("Sports: reading saved $what took ${t - lapAt} ms")
        lapAt = t
    }
    loadCompactSeen()
    // The week files are read on a second thread beside the league files (two separate sets of
    // files, nothing shared), instead of one set after the other.
    val pool = java.util.concurrent.Executors.newFixedThreadPool(3) { r -> Thread(r, "sports-saved").apply { priority = Thread.NORM_PRIORITY - 1 } }
    val wkTask = pool.submit<HashMap<String, LeagueData>> { readSavedWeeks(now) }
    // The league files in two halves, each on its own thread (separate files, nothing shared).
    val toRead = SportsCatalog.leagues.filter { it.espnPath != null && it.id !in skip }
    val halves = listOf(toRead.filterIndexed { i, _ -> i % 2 == 0 }, toRead.filterIndexed { i, _ -> i % 2 == 1 })
    val tasks = halves.map { part ->
        pool.submit<HashMap<String, LeagueData>> {
            val r = HashMap<String, LeagueData>()
            for (l in part) readSavedLeague(l, now)?.let { r[l.id] = it }
            r
        }
    }
    val m = HashMap<String, LeagueData>()
    tasks.forEach { t -> runCatching { m.putAll(t.get()) } }
    lap("league scores")
    // TheSportsDB's list first: which of the app's leagues it fills.
    runCatching { File(dir, "tsdb_index.json").takeIf { it.exists() }?.readText()?.let { applyTsdbIndex(it) } }
    lap("non-league list")
    val fx = HashMap<String, LeagueData>()
    for (l in SportsCatalog.leagues) {
        val slug = l.fixtureSlug ?: continue
        val file = File(dir, "fx_$slug.json")
        if (!file.exists()) continue
        runCatching { fx[l.id] = LeagueData(SportsFeeds.parseFixtures(l, file.readText()), 0L, null) }
    }
    runCatching {
        val file = File(dir, "fx_wrestling.json")
        if (file.exists()) SportsFeeds.parseWrestling(file.readText()).forEach { (id, list) -> fx[id] = LeagueData(list, 0L, null) }
    }
    lap("fixtures")
    // Added to the page's own leagues, read first (see start).
    // Anything fetched meanwhile is newer than its saved copy.
    leagueData.update { m + it }
    fixtureData.value = fx
    // The week ahead, team seasons and non-league football, as last saved.
    val wk = runCatching { wkTask.get() }.getOrElse { HashMap() }
    pool.shutdown()
    // Preserve followed leagues and recent results loaded first, or newer fetched data.
    weekData.update { wk + it }
    lap("week files")
    val f = follows.value
    val ts = HashMap<String, LeagueData>()
    for (id in (followedLeagueIds(f).filter { it.startsWith("tsdb/") } + tsdbAlias.keys).distinct()) {
        val l = SportsCatalog.league(id) ?: continue
        val file = File(dir, "tsdb_${tsdbFileId(id)}.json")
        if (!file.exists()) continue
        runCatching {
            ts[id] = LeagueData(SportsFeeds.parseFootballLeague(l, file.readText(), tsdbTeams[id].orEmpty().associateBy { it.id }), 0L, null)
        }
    }
    tsdbData.value = ts
    lap("non-league leagues")
    runCatching { File(dir, "team_colors.json").takeIf { it.exists() }?.readText()?.let { TeamColors.loadFile(it) } }
}

// ------------------------------------------------------------------ matching channels
