package com.nuvio.tv.livetv.sports

import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import android.util.Log
import com.nuvio.tv.livetv.model.LiveTvLoadReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import com.nuvio.tv.R
import com.nuvio.tv.livetv.sports.SportsRepository.Compact
import com.nuvio.tv.livetv.sports.SportsRepository.LeagueData
import com.nuvio.tv.livetv.sports.SportsRepository.ScoreRefreshDeferred
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.DAY
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.DAYS_AHEAD
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.DAYS_BACK
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.HOUR
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.LEAGUE_BACK_DAYS
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.MINUTE
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.RAW_SEP
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.SEASON_KEY
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.SEASON_MONTHS
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.TAG
import com.nuvio.tv.livetv.data.BackgroundWork
import com.nuvio.tv.livetv.data.isSmallLiveTvHeap
import com.nuvio.tv.ui.screens.settings.MemoryBudget

internal suspend fun SportsRepository.updateLoop() {
    var lastKick = -1
    var lastFixtures = 0L
    var lastTv = 0L
    var lastColors = 0L
    suspend fun runExtras(force: Boolean) {
            // Followed schedules and league rows come first in their lanes; the rest runs side by side,
            // rather than eight jobs one after another with yours in the middle.
            suspend fun lane(name: String, block: suspend () -> Unit) {
                awaitVideoIdleIfSmall()
                val t0 = System.currentTimeMillis()
                sportsCatching { block() }.onFailure { Log.w(TAG, "Sports $name failed", it) }
                val took = System.currentTimeMillis() - t0
                if (took > 3_000) LiveTvLoadReport.add("Sports: $name took ${took / 1000.0} s")
            }
            val mine: suspend () -> Unit = {
                lane("team schedules") { updateSchedules(System.currentTimeMillis(), force) }
                com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
                lane("non-league update") { updateTsdb(System.currentTimeMillis(), force) }
            }
            val windows: suspend () -> Unit = {
                lane("weeks further ahead") { updateAhead(System.currentTimeMillis(), force) }
                com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
                lane("past days") { updatePast(System.currentTimeMillis()) }
                com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
                lane("week ahead") { updateWeek(System.currentTimeMillis(), force) }
            }
            val extras: suspend () -> Unit = {
                if (System.currentTimeMillis() - lastTv > 4 * HOUR) {
                    com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
                lane("TV listings") { updateTv() }
                    lastTv = System.currentTimeMillis()
                }
                if (System.currentTimeMillis() - lastColors > 12 * HOUR) {
                    com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
                lane("team colours") { updateTeamColors() }
                    lastColors = System.currentTimeMillis()
                }
                if (System.currentTimeMillis() - lastFixtures > 12 * HOUR) {
                    com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
                lane("fixtures") { updateFixtures() }
                    lastFixtures = System.currentTimeMillis()
                }
            }
            if (smallMemory) { mine(); windows(); extras() }
            else kotlinx.coroutines.coroutineScope {
                launch { mine() }
                launch { windows() }
                launch { extras() }
        }
    }
    var extrasJob: kotlinx.coroutines.Job? = null
    while (true) {
        BackgroundWork.awaitRemoteStill(urgent = { viewers.value > 0 || followedGameOn() })
        val active = foreground.value && (settings.value.showInSidebar || viewers.value > 0)
        if (active) indexMaxAge = if (sportsCatching { scoresWatched(System.currentTimeMillis()) }.getOrDefault(true)) MINUTE else 5 * MINUTE
        // While video plays (Multiview, Live TV full screen, a movie) the scores are read on
        // the low-priority threads, so the players get to the processor first. With four
        // Multiview panes, score rounds at full priority every 10 s made every pane skip frames.
        val ctx = if (watching()) com.nuvio.tv.livetv.data.BackgroundWork.quiet else Dispatchers.IO
        if (active) withContext(ctx) { sportsCatching { updateOnce(System.currentTimeMillis()) } }.onFailure { Log.w(TAG, "Sports update failed", it) }
        if (active) withContext(ctx) { sportsCatching { updateRugbyLive(System.currentTimeMillis()) } }.onFailure { Log.w(TAG, "Live rugby update failed", it) }
        // Requested scoreboards and notifications keep their feeds. The catalogue that
        // only helps future browsing waits until the movie or episode closes.
        if (active && com.nuvio.tv.livetv.data.BackgroundWork.onDemandPlaying.value && requiredDuringPlayback().isNotEmpty()) {
            sportsCatching { updateTsdb(System.currentTimeMillis(), false, requiredOnly = true) }
                .onFailure { Log.w(TAG, "Required sports update failed", it) }
            sportsCatching { updateFixtures(requiredOnly = true) }
                .onFailure { Log.w(TAG, "Required sports fixtures update failed", it) }
        }
        // Week, past, and non-league requests can take minutes. Keep the live-score
        // round on its own clock even while those requests are still in progress.
        if (active && !com.nuvio.tv.livetv.data.BackgroundWork.onDemandPlaying.value && extrasJob?.isCompleted != false) extrasJob = scope.launch {
            // Cancel only speculative lanes. Their suspended continuations can
            // hold entire weeks of raw schedules; the score/alert loop is separate.
            val owner = kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]!!
            val stop = launch {
                BackgroundWork.onDemandPlaying.first { it }
                owner.cancel()
            }
            val force = forceExtras.also { forceExtras = false }
            try {
                if (viewers.value == 0) delay(2_000)
                runExtras(force)
            } finally {
                stop.cancel()
                if (force && !owner.isActive) forceExtras = true
            }
        }
        // Every 10 s with Sports on screen; every 20 s while video plays over it (Multiview,
        // full screen), which still keeps the scores on screen current.
        val wait = when {
            viewers.value > 0 && !watching() -> 10_000L
            viewers.value > 0 -> 20_000L
            else -> 30_000L
        }
        lastKick = kick.value
        withTimeoutOrNull(wait) { kick.first { it != lastKick } }
    }
}
/**
 * One scores round. [only]: just that league, right now (a league page opened before it had anything, see
 * [focusLeague]); it leaves the shared round's flags (loading, problem, forced refresh) alone.
 */
internal suspend fun SportsRepository.updateOnce(now: Long, only: String? = null) {
    val s = settings.value
    val f = follows.value
    val viewing = viewers.value > 0
    val required = requiredDuringPlayback()
    val force = if (only != null) false else forceAll.also { forceAll = false }
    val focus = focused
    val data = leagueData.value
    val playingKey = playback.state.value.channelKey
    val playingLeagues = if (playingKey == null) emptySet() else visiblePlaylistMatches.value
        .filter { (_, list) -> list.any { it.channel.key == playingKey && it.sure } }
        .keys.mapNotNull { id -> events.value.firstOrNull { it.id == id && it.state == GameState.LIVE }?.leagueId }.toSet()
    // A league counts as "fast" when it needs to be right-up-to-date: one you follow, one
    // whose game is on screen, or one on the Hub's default view while you're looking at it.
    // Fast leagues are asked directly, exactly as before. Every other league — including
    // every one outside your region, which used never to be fetched at all — is kept warm
    // through the shared cache in nuvio-data instead, so "every league, not just your
    // region's" costs nothing extra against ESPN itself (see fetchViaSharedCache below).
    fun fastLeague(l: League) = isMine(l, f) || l.id in playingLeagues || SportsCatalog.shown(l, s) || l.id == focus
    // Low-memory TVs while a channel or video plays (and Sports isn't open): only the leagues
    // that are needed now (yours, the one on screen, score alerts). The rest wait until it stops.
    val videoHold = smallMemory && !viewing && videoBusy()
    val due = allEspnLeagues().filter { l ->
        if (com.nuvio.tv.livetv.data.BackgroundWork.onDemandPlaying.value && l.id !in required) return@filter false
        if (!force && lastScoreFailureAt[l.id]?.let { now - it < MINUTE } == true) return@filter false
        if (only != null) return@filter l.id == only && now - lastChecked(l.id, data[l.id]) > 15_000
        if (videoHold && l.id !in required && l.id !in playingLeagues && !isMine(l, f)) return@filter false
        val d = data[l.id]
        val age = now - lastChecked(l.id, d)
        val live = d?.events?.any { it.state == GameState.LIVE || (it.state == GameState.PRE && it.startMs in (now - 15 * MINUTE)..(now + 10 * MINUTE)) } == true
        val nearNow = d?.events?.any { it.startMs in (now - 6 * HOUR)..(now + 6 * HOUR) } == true
        val mine = isMine(l, f)
        when {
            com.nuvio.tv.livetv.data.BackgroundWork.onDemandPlaying.value -> age > (if (live) 45_000L else 5 * MINUTE)
            force -> age > 15_000
            // Every league with a game around now only when the page shows every league; on My
            // Sports, the leagues you follow and the page's own (the rest on their slower round).
            viewing && (viewAll || fastLeague(l)) && (live || nearNow) -> age > (if (live) 30_000 else 5 * MINUTE)
            viewing && fastLeague(l) -> age > (if (live) 30_000 else 5 * MINUTE)
            l.id in playingLeagues && s.scoreOnInfoBar -> age > 60_000
            mine && live -> age > (if (s.scoringAlerts || l.id in alertLeagueIds(f)) 45_000 else 90_000)
            mine -> age > 30 * MINUTE
            // Nobody's watching it and it isn't yours: a slow trickle through the shared
            // cache keeps it from staying empty forever once someone does browse to it.
            d == null -> age > 6 * HOUR
            else -> age > otherLeagueEvery(d, now)
        }
    }.sortedWith(compareByDescending<League> { l ->
        val evs = data[l.id]?.events.orEmpty()
        when {
            l.id == focus -> 5
            l.id in playingLeagues || isMine(l, f) -> 4
            evs.any { it.state == GameState.LIVE } -> 3
            evs.any { it.startMs in (now - HOUR)..(now + HOUR) } -> 2
            SportsCatalog.shown(l, s) -> 1
            else -> 0
        }
    })
    if (due.isEmpty()) return
    if (only == null) _loading.value = true
    val roundStart = System.currentTimeMillis()
    val read = java.util.concurrent.atomic.AtomicInteger()
    val same = java.util.concurrent.atomic.AtomicInteger()
    val ready = java.util.concurrent.atomic.AtomicInteger()
    try {
        val (from, to) = espnRange(now)
        val days = espnDays(now)
        val gate = Semaphore(if (smallMemory) 1 else 4)
        val failed = ArrayList<String>()
        val reasons = LinkedHashSet<String>()
        val plainReasons = LinkedHashSet<String>()
        coroutineScopeFetch(due) { l ->
            gate.withPermit {
                // The same league is never asked twice at once (the shared round and a league page's own request).
                if (!fetchingNow.add(l.id)) return@withPermit
                try {
                // Playback may have started after the list of due leagues was made.
                if (com.nuvio.tv.livetv.data.BackgroundWork.onDemandPlaying.value && l.id !in required) return@withPermit
                val nearNow = data[l.id]?.events?.any { it.startMs in (now - 6 * HOUR)..(now + 6 * HOUR) } == true
                val useDirect = isMine(l, f) || l.id in playingLeagues || l.id == focus ||
                    (com.nuvio.tv.livetv.data.BackgroundWork.onDemandPlaying.value && l.id in required) ||
                    (viewing && (SportsCatalog.shown(l, s) || (viewAll && nearNow)))
                // This build has no shared score files (they're nuvio-data's, for the official app).
                // A league you don't follow and aren't looking at isn't fetched one by one in the
                // background (that was ~150 leagues, three days each, parsed at once: the app
                // froze for a moment on a fresh install). It's fetched the moment it's on screen.
                if (!useDirect && feeds.sharedDead(now)) {
                    checkedAt[l.id] = System.currentTimeMillis()
                    noteSkipped()
                    return@withPermit
                }
                // Leagues nobody is looking at wait while the guide is being built or channels
                // are being found for games, rather than all three running at once.
                // While Sports is open, defer them to the next round instead of holding
                // the live-score round behind a guide search that can take minutes.
                if (!useDirect && viewing && com.nuvio.tv.livetv.data.BackgroundWork.heavyJobs.value > 0) return@withPermit
                if (!useDirect) com.nuvio.tv.livetv.data.BackgroundWork.awaitNoHeavy()
                if (!useDirect && memoryTight()) {
                    // Memory nearly full: leagues nobody is looking at wait for a later round.
                    val old = leagueData.value[l.id]
                    leagueData.update { m -> m + (l.id to LeagueData(old?.events.orEmpty(), System.currentTimeMillis() - 30 * MINUTE, old?.error)) }
                    noteSkipped()
                    return@withPermit
                }
                // Leagues nobody is looking at: nuvio-data's ready-made file when it's fresh
                // (already read, and only downloaded when it changed); otherwise as before.
                // Leagues asked directly use it too while none of their games is on, has just
                // been on or is about to start: it's far smaller than ESPN's own reply. Games
                // that are on are always asked directly, so scores stay right up to date.
                val held = data[l.id]?.events
                val quietNow = held != null && held.none {
                    it.state == GameState.LIVE || it.startMs in (now - 6 * HOUR)..(now + 30 * MINUTE)
                }
                // Keep using each league's own provider unless this scoreboard is refused.
                val espnRefused = feeds.scoreboardRefusal(l, now) != null && !feeds.sharedDead(now)
                val compact = if (useDirect && !quietNow && !espnRefused) null else sportsCatching {
                    fromCompact(l, "d", days, now, leagueData.value[l.id] != null) { i -> if (i == 1) 20 * MINUTE else 90 * MINUTE }
                }.getOrNull()
                val r = sportsCatching<List<SportsEvent>?> {
                    scoreCheckpoint(l.id)
                    if (compact != null) compact.games
                    else {
                        // A league being asked directly while a game is on: today alone is enough
                        // most of the time (yesterday and tomorrow hardly change), a third of the requests.
                        val busy = data[l.id]?.events?.any { it.state == GameState.LIVE || (it.state == GameState.PRE && it.startMs in (now - 15 * MINUTE)..(now + 10 * MINUTE)) } == true
                        var direct = (useDirect && !espnRefused) || feeds.sharedDead(now)
                        var askDays = if (direct) SportsFetchPlan.daysToFetch(days, busy, leagueData.value[l.id] != null, fullAt[l.id] ?: 0L, now) else days
                        val raws = if (!direct) fetchViaSharedCache(l, days, now)
                        else try {
                            fetchScoreboard(l, from, to, askDays)
                        } catch (e: java.io.IOException) {
                            // ESPN wouldn't answer: the shared copy instead of nothing.
                            if (feeds.sharedDead(now)) throw e
                            direct = false
                            askDays = days
                            fetchViaSharedCache(l, days, now, directProblem = describe(e))
                        }
                        if (direct && askDays.size == days.size) fullAt[l.id] = now
                        // Same answer as last time (or the shared file hasn't changed): nothing to read or save.
                        if (raws == null || sameAsLast("sb|" + l.id, raws) && leagueData.value[l.id] != null) null
                        else withContext(if (direct) Dispatchers.IO else com.nuvio.tv.livetv.data.BackgroundWork.quiet) {
                            raws.flatMap { raw -> sportsCatching { SportsFeeds.parseScoreboard(l, raw) }.getOrElse { emptyList() } }
                                .distinctBy { it.id }
                        }?.let { fresh ->
                            if (askDays.size < days.size) SportsFetchPlan.merge(leagueData.value[l.id]?.events, fresh, askDays, SportsFetchPlan::espnDay) else fresh
                        }
                    }
                }
                r.onSuccess { parsed ->
                    lastScoreFailureAt.remove(l.id)
                    if (parsed == null) {
                        checkedAt[l.id] = System.currentTimeMillis()
                        touch(File(dir, "sb_${safe(l.id)}.json"))
                        same.incrementAndGet()
                        return@onSuccess
                    }
                    if (compact != null) { compact.hash?.let { compactSeen["d|" + l.id] = it }; ready.incrementAndGet() }
                    else compactSeen.remove("d|" + l.id)
                    compactDirty = true
                    read.incrementAndGet()
                    val before = leagueData.value[l.id]?.events
                    val at = System.currentTimeMillis()
                    checkedAt[l.id] = at
                    // Only when a game actually changed: everything built from the games
                    // (the page, rows, finding channels) is worked out again on every change.
                    if (before != parsed || leagueData.value[l.id]?.error != null) leagueData.update { it + (l.id to LeagueData(parsed, at, null)) }
                    val file = File(dir, "sb_${safe(l.id)}.json")
                    if (before != parsed || resave.remove("sb|" + l.id)) saveGames(file, at, parsed) else touch(file)
                    // With Score Delay on, alerts come from the delayed scores instead (see watchDelayedScores).
                    if (before != null && scoreDelayMs.value <= 0) noticeScoring(l, before, parsed)
                }.onFailure { e ->
                    if (e is ScoreRefreshDeferred) return@onFailure
                    lastScoreFailureAt[l.id] = System.currentTimeMillis()
                    synchronized(failed) { failed += l.name; reasons += describe(e); plainReason(e)?.let { plainReasons += it } }
                    leagueData.update { m ->
                        val old = m[l.id]
                        m + (l.id to LeagueData(old?.events.orEmpty(), old?.fetchedAt ?: (System.currentTimeMillis() - 4 * MINUTE), e.message))
                    }
                }
                } finally { fetchingNow.remove(l.id) }
            }
        }
        // A league page's own request: its games are in; the round's report and live-score cards wait for the next round.
        if (only != null) return
        val why = reasons.sorted().take(2).joinToString(", ")
        val plainWhy = plainReasons.sorted().take(2).joinToString(", ")
        val completedAt = System.currentTimeMillis()
        if (same.get() > 0 || read.get() > 0) {
            _updatedAt.value = completedAt
            _problem.value = null
        } else if (failed.isNotEmpty() && completedAt - _updatedAt.value >= 6 * MINUTE) {
            _problem.value = sportsText(R.string.sportsui_scores_unreachable, plainWhy).replace(EMPTY_BRACKETS, "")
        }
        if (failed.isNotEmpty()) {
            val line = "Sports: couldn't get scores for ${failed.take(6).joinToString(", ")}${if (failed.size > 6) " and ${failed.size - 6} more" else ""} ($why)"
            if (line != lastFailLine) { lastFailLine = line; LiveTvLoadReport.add(line) }
        } else if (lastScoreFailureAt.isEmpty()) lastFailLine = null
        saveCompactSeen()
        rebuildLiveScores()
        // How long a bigger round took and how much of it could be skipped (for the Start-Up Report).
        val took = System.currentTimeMillis() - roundStart
        if (took > 5_000 || due.size >= 10) {
            LiveTvLoadReport.add("Sports scores: ${due.size} leagues checked in ${took / 1000.0} s (${same.get()} unchanged, ${read.get()} read, ${ready.get()} of them ready-made, ${failed.size} failed)")
        }
    } finally {
        if (only == null) _loading.value = false
    }
}
private val lastScoreFailureAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

// ------------------------------------------------------------------ a league page

/** Leagues currently being asked for (see [updateOnce]): never two requests for one league at once. */
private val fetchingNow: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

/** The league whose page is open (null: none). Kept as fresh as your own leagues while it is. */
@Volatile private var focused: String? = null

/**
 * A league page is open: that league is asked for directly (like your own), first in each round, and, when nothing of
 * it has been read yet, right away on its own instead of waiting for the next round. One league, one request: the
 * usual ages still apply (nothing is asked again within 15 s), so opening the page twice costs nothing more.
 */
internal fun SportsRepository.focusLeague(leagueId: String?) {
    focused = leagueId
    val l = leagueId?.let { SportsCatalog.league(it) } ?: return
    if (l.espnPath == null || l.guideOnly) return
    if (leagueData.value[l.id] != null) { kick.value++; return }
    scope.launch {
        if (com.nuvio.tv.livetv.data.BackgroundWork.onDemandPlaying.value) return@launch
        sportsCatching { updateOnce(System.currentTimeMillis(), only = l.id) }.onFailure { Log.w(TAG, "League update failed", it) }
    }
}

/** True once [leagueId]'s games are known (see [readyLeagues]), or when it has no feed to wait for. */
internal fun SportsRepository.leagueSettled(leagueId: String, ready: Set<String> = readyLeagues.value): Boolean {
    if (leagueId in ready) return true
    val l = SportsCatalog.league(leagueId) ?: return true
    if (l.guideOnly) return true
    return l.espnPath == null && !leagueId.startsWith("tsdb/")
}
/**
 * While a rugby game is on: TheSportsDB's live rugby file (its match minute), read every minute
 * while Sports is open and every 3 minutes otherwise. Each reading moves the minute on, even
 * when the file hasn't changed. Nothing is read when no rugby is on.
 */
internal suspend fun SportsRepository.updateRugbyLive(now: Long) {
    val on = (leagueData.value.values.asSequence() + weekData.value.values.asSequence())
        .flatMap { it.events.asSequence() }.any(RugbyLive::applies)
    if (!on) {
        if (rugbyLive.value != null) rugbyLive.value = null
        return
    }
    val every = if (viewers.value > 0) 60_000L else 3 * MINUTE
    if (now - rugbyLiveReadAt < every) return
    rugbyLiveReadAt = now
    val raw = withContext(Dispatchers.IO) { sportsCatching { feeds.rugbyLiveRaw() }.getOrNull() }
    // Not there (yet) or unreadable: the half is shown instead, from the last reading's age.
    rugbyLive.value = raw?.let { RugbyLive.parse(it, now) } ?: rugbyLive.value?.let { RugbyLive.Snapshot(it.atMs, now, it.games) }
}
/**
 * How often a league nobody follows or is looking at is checked. Every 45 minutes for all
 * ~150 of them kept slower boxes busy for minutes at a time, mostly re-reading leagues with
 * nothing on. Now: a game on or about to start, every 45 minutes (its score shows in the
 * guide); games later today or tomorrow, every 2 hours; nothing still to come, every 4
 * hours; nothing at all (out of season), every 6. Small boxes: never more than every 3 hours.
 */
internal fun SportsRepository.otherLeagueEvery(d: LeagueData, now: Long): Long {
    val evs = d.events
    val base = when {
        evs.any { it.state == GameState.LIVE || (it.state == GameState.PRE && it.startMs in (now - 30 * MINUTE)..(now + 2 * HOUR)) } -> 45 * MINUTE
        evs.isEmpty() -> 6 * HOUR
        evs.none { it.state == GameState.PRE || it.state == GameState.LIVE } -> 4 * HOUR
        else -> 2 * HOUR
    }
    return if (smallMemory) maxOf(base, 3 * HOUR) else base
}
internal fun SportsRepository.lastChecked(key: String, d: LeagueData?): Long = maxOf(d?.fetchedAt ?: 0L, checkedAt[key] ?: 0L)
internal fun SportsRepository.sameAsLast(key: String, raws: List<String>): Boolean {
    var h = raws.size.toLong()
    for (r in raws) h = h * 1_000_003L + r.length * 31L + r.hashCode()
    return lastAnswer.put(key, h) == h
}
/** Saves games in the app's own short form (see [SportsEventCodec]). */
internal fun SportsRepository.saveGames(file: File, at: Long, games: List<SportsEvent>) {
    sportsCatching { file.writeText("P$at\n" + SportsEventCodec.encode(games)) }
}
/** Games saved by [saveGames], or by older versions as the feed's answer (read the old way). */
internal fun SportsRepository.readGames(l: League, text: String, key: String): Pair<Long, List<SportsEvent>>? {
    val nl = text.indexOf('\n')
    if (nl <= 0) return null
    val head = text.substring(0, nl)
    return if (head.startsWith("P")) {
        val at = head.substring(1).toLongOrNull() ?: return null
        at to (SportsEventCodec.decode(text.substring(nl + 1)) ?: return null)
    } else {
        val at = head.toLongOrNull() ?: return null
        resave += key
        at to text.substring(nl + 1).split(RAW_SEP).flatMap { sportsCatching { SportsFeeds.parseScoreboard(l, it) }.getOrDefault(emptyList()) }.distinctBy { it.id }
    }
}
/** Memory more than 70% used: leave leagues nobody is looking at for a later round. */
internal fun SportsRepository.memoryTight(): Boolean {
    val rt = Runtime.getRuntime()
    val max = rt.maxMemory().takeIf { it in 1 until Long.MAX_VALUE } ?: return false
    return rt.totalMemory() - rt.freeMemory() > max * 0.70
}
internal fun SportsRepository.noteSkipped() {
    val now = System.currentTimeMillis()
    if (now - skipNotedAt < HOUR) return
    skipNotedAt = now
    val rt = Runtime.getRuntime()
    LiveTvLoadReport.add("Sports: memory nearly full (${(rt.totalMemory() - rt.freeMemory()) / 1048576} of ${rt.maxMemory() / 1048576} MB), other leagues' scores put off for now")
}

// ------------------------------------------------------------------ the week ahead, seasons
/** ESPN games from the day after tomorrow to a week ahead: a few times a day. */
internal suspend fun SportsRepository.updateWeek(now: Long, force: Boolean) {
    com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
    val s = settings.value
    val f = follows.value
    val viewing = viewers.value > 0
    // Same split as updateOnce: a league you follow, or shown on the Hub's default view
    // while you're looking, is asked directly; every other league — region or not — is kept
    // warm through the shared cache instead (see fetchWeekViaSharedCache below).
    val due = allEspnLeagues().filter { l ->
        val age = now - lastChecked("wk|" + l.id, weekData.value[l.id])
        when {
            force -> age > 30 * MINUTE
            viewing && (isMine(l, f) || SportsCatalog.shown(l, s)) -> age > 3 * HOUR
            isMine(l, f) -> age > 6 * HOUR
            // A schedule nobody follows: twice a day is plenty (it was every 5 hours, for ~150 leagues).
            else -> age > 12 * HOUR
        }
    }
    if (due.isEmpty()) return
    val fmt = SimpleDateFormat("yyyyMMdd", Locale.US).apply { timeZone = TimeZone.getTimeZone("America/New_York") }
    val singleDays = (2..DAYS_AHEAD).map { d -> fmt.format(java.util.Date(now + d * DAY)) }
    val gate = Semaphore(if (smallMemory) 1 else 3)
    coroutineScopeFetch(due) { l ->
        gate.withPermit {
            com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
            val useDirect = isMine(l, f) || (viewing && SportsCatalog.shown(l, s))
            // No shared week files in this build: not fetched in the background unless it's yours or on screen.
            if (!useDirect && feeds.sharedDead(now)) {
                checkedAt["wk|" + l.id] = System.currentTimeMillis()
                noteSkipped()
                return@withPermit
            }
            if (!useDirect) com.nuvio.tv.livetv.data.BackgroundWork.awaitNoHeavy()
            if (!useDirect && memoryTight()) {
                weekData.update { m -> m + (l.id to LeagueData(m[l.id]?.events.orEmpty(), System.currentTimeMillis() - 4 * HOUR, m[l.id]?.error)) }
                noteSkipped()
                return@withPermit
            }
            // nuvio-data's ready-made week file when it's fresh, for every league (it's a
            // schedule, not live scores); asked directly only when it can't be used.
            val compact = sportsCatching {
                fromCompact(l, "w", singleDays, now, weekData.value[l.id] != null) { 6 * HOUR }
            }.getOrNull()
            if (compact != null) {
                val at = System.currentTimeMillis()
                checkedAt["wk|" + l.id] = at
                val file = File(dir, "wk_${safe(l.id)}.json")
                val games = compact.games
                if (games == null) { touch(file); return@withPermit }
                val before = weekData.value[l.id]?.events
                if (before != games || weekData.value[l.id]?.error != null) weekData.update { it + (l.id to LeagueData(games, at, null)) }
                if (before != games || resave.remove("wk|" + l.id)) saveGames(file, at, games) else touch(file)
                compact.hash?.let { compactSeen["w|" + l.id] = it }
                compactDirty = true
                return@withPermit
            }
            // One request for the whole week; a feed that won't take a range of days: a day at a time.
            // A day at a time (ESPN turns down a range of days).
            val askDirect = feeds.sharedDead(now) || (useDirect && feeds.scoreboardRefusal(l, now) == null)
            val raws: List<String>? = if (askDirect) singleDays.mapNotNull { d ->
                com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
                sportsCatching { feeds.scoreboardDayRaw(l, d) }.getOrNull()
            }
                // ESPN wouldn't answer for any day: the shared copy instead of nothing.
                .takeIf { it.isNotEmpty() || feeds.sharedDead(now) } ?: fetchWeekViaSharedCache(l, singleDays, now)
                else fetchWeekViaSharedCache(l, singleDays, now)
            val at = System.currentTimeMillis()
            // Same as last time: nothing to read or save.
            if (raws == null || raws.isNotEmpty() && sameAsLast("wk|" + l.id, raws) && weekData.value[l.id] != null) {
                checkedAt["wk|" + l.id] = at
                touch(File(dir, "wk_${safe(l.id)}.json"))
                return@withPermit
            }
            if (raws.isEmpty()) {
                // Try again in an hour, not straight away.
                weekData.update { m -> m + (l.id to LeagueData(m[l.id]?.events.orEmpty(), at - 2 * HOUR, "failed")) }
                LiveTvLoadReport.add("Sports: couldn't get the week ahead for ${l.name}")
                return@withPermit
            }
            val parsed = withContext(com.nuvio.tv.livetv.data.BackgroundWork.quiet) {
                raws.flatMap { raw -> sportsCatching { SportsFeeds.parseScoreboard(l, raw) }.getOrDefault(emptyList()) }.distinctBy { it.id }
            }
            checkedAt["wk|" + l.id] = at
            val before = weekData.value[l.id]?.events
            if (before != parsed || weekData.value[l.id]?.error != null) weekData.update { it + (l.id to LeagueData(parsed, at, null)) }
            val file = File(dir, "wk_${safe(l.id)}.json")
            if (before != parsed || resave.remove("wk|" + l.id)) saveGames(file, at, parsed) else touch(file)
            if (compactSeen.remove("w|" + l.id) != null) compactDirty = true
        }
    }
    saveCompactSeen()
}

// ------------------------------------------------------------------ ready-made score files (nuvio-data)
/**
 * [l]'s games for [days] from nuvio-data's ready-made files: already read by the same code as
 * the app's, so nothing to work through here. Null when they can't be used (not made yet, a
 * day missing, not fresh enough by [maxAgeFor], other days than wanted, or can't be reached):
 * the caller then reads the old way. [have]: there are games for this league already, so the
 * same file as last time needn't be downloaded.
 */
internal fun SportsRepository.fromCompact(l: League, window: String, days: List<String>, now: Long, have: Boolean, maxAgeFor: (Int) -> Long): Compact? {
    val index = feeds.compactIndex(now, indexMaxAge) ?: return null
    if ((if (window == "d") index.day else index.week) != days) return null
    val entry = index.leagues[l.id] ?: return null
    val hash = (if (window == "d") entry.dayHash else entry.weekHash) ?: return null
    val stamps = if (window == "d") entry.dayStamps else entry.weekStamps
    if (stamps.size != days.size || stamps.withIndex().any { (i, at) -> at <= 0L || now - at > maxAgeFor(i) }) return null
    if (have && compactSeen["$window|${l.id}"] == hash) return Compact(null, hash)
    val file = feeds.compactFile(l.id, if (window == "d") "day" else "week") ?: return null
    file.logo?.let { SportsFeeds.leagueLogos.putIfAbsent(l.id, it) }
    return Compact(file.games, file.hash)
}
internal fun SportsRepository.saveCompactSeen() {
    if (!compactDirty) return
    compactDirty = false
    sportsCatching {
        val o = org.json.JSONObject()
        compactSeen.forEach { (k, v) -> o.put(k, v) }
        File(dir, "compact_seen.json").writeText(o.toString())
    }
}
internal fun SportsRepository.loadCompactSeen() {
    sportsCatching {
        val file = File(dir, "compact_seen.json")
        if (!file.exists()) return
        val o = org.json.JSONObject(file.readText())
        o.keys().forEach { k -> o.optString(k).ifBlank { null }?.let { compactSeen[k] = it } }
    }
}
/**
 * Leagues you follow or show on My Teams: up to five weeks ahead (one request each, a few
 * times a day), so their rows aren't only this week. Not for feeds that need asking a day at a time.
 */
internal suspend fun SportsRepository.updateAhead(now: Long, force: Boolean) {
    com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
    val f = follows.value
    // Plus your teams' competitions where ESPN gives no team schedule (rugby): their games
    // further ahead come from the league's months instead.
    val noSchedule = f.teams.flatMap { listOf(it.leagueId) + SportsCatalog.relatedLeagues(it.leagueId) }
        .filter { it.startsWith("rugby/") || it.startsWith("rugby-league/") || it.startsWith("australian-football/") }
    val ids = (f.pins + f.leagues + noSchedule).toSet()
    val dropped = aheadData.value.keys.filter { it.removePrefix(SEASON_KEY) !in ids }
    if (dropped.isNotEmpty()) {
        aheadData.update { m -> m.filterKeys { it.removePrefix(SEASON_KEY) in ids } }
        dropped.forEach { k -> sportsCatching { aheadFile(k).delete() } }
    }
    val due = ids.mapNotNull { SportsCatalog.league(it) }.filter { l ->
        l.espnPath != null && now - (aheadData.value[l.id]?.fetchedAt ?: 0L) > (if (force) HOUR else 6 * HOUR)
    }
    // Nothing due here still checks the seasons (they have their own clock, and may not be saved yet).
    if (due.isEmpty()) { updateSeasonPast(now, ids); return }
    // ESPN takes a whole month ("202611") though not a range of days: the months the next
    // five weeks touch, kept from a week ahead on (the week before is in [weekData]), and the
    // months the last [LEAGUE_BACK_DAYS] days touch, for their results.
    val months = SimpleDateFormat("yyyyMM", Locale.US).apply { timeZone = TimeZone.getTimeZone("America/New_York") }
    val wanted = listOf(now - LEAGUE_BACK_DAYS * DAY, now, now + (DAYS_AHEAD + 1) * DAY, now + 35 * DAY).map { months.format(java.util.Date(it)) }.distinct()
    val keepFrom = dayStart(DAYS_AHEAD + 1)
    val keepTo = now + 36 * DAY
    val backFrom = now - LEAGUE_BACK_DAYS * DAY
    val backTo = now - DAY
    for (l in due) {
        val raws = wanted.mapNotNull { m ->
            com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
            sportsCatching { feeds.scoreboardDayRaw(l, m) }.getOrNull()
        }
        val at = System.currentTimeMillis()
        if (raws.isEmpty()) {
            aheadData.update { m -> m + (l.id to LeagueData(m[l.id]?.events.orEmpty(), at - 5 * HOUR, "failed")) }
            continue
        }
        val parsed = withContext(com.nuvio.tv.livetv.data.BackgroundWork.quiet) {
            raws.flatMap { raw -> sportsCatching { SportsFeeds.parseScoreboard(l, raw) }.getOrDefault(emptyList()) }
                .filter { it.startMs in keepFrom until keepTo || (it.startMs in backFrom until backTo && it.state != GameState.PRE) }
                .distinctBy { it.id }
                .let { list ->
                    // Of the results, only the last race or round (a few days): a busy league
                    // like the NBA would otherwise keep hundreds of games no row shows.
                    val newest = list.filter { it.startMs < backTo }.maxOfOrNull { it.startMs } ?: 0L
                    list.filter { it.startMs >= keepFrom || it.startMs >= newest - 4 * DAY }
                }
        }
        aheadData.update { it + (l.id to LeagueData(parsed, at, null)) }
        saveGames(aheadFile(l.id), at, parsed)
    }
    updateSeasonPast(now, ids)
}
/**
 * Followed leagues made of a few big events (Formula 1, NASCAR, UFC, golf and tennis tours):
 * every result of the last year, so their row goes back through the whole season (each with
 * its highlights and replays). Months that are over don't change: once a day is plenty.
 */
internal suspend fun SportsRepository.updateSeasonPast(now: Long, ids: Set<String>) {
    val due = ids.mapNotNull { SportsCatalog.league(it) }.filter { l ->
        l.kind == LeagueKind.EVENT && l.espnPath != null && now - (aheadData.value[SEASON_KEY + l.id]?.fetchedAt ?: 0L) > DAY
    }
    if (due.isEmpty()) return
    val months = SimpleDateFormat("yyyyMM", Locale.US).apply { timeZone = TimeZone.getTimeZone("America/New_York") }
    val thisMonth = months.format(java.util.Date(now))
    // The months before this one (this month's results come with the weeks ahead above).
    val wanted = (1..SEASON_MONTHS).map { months.format(java.util.Date(now - it * 30L * DAY)) }.distinct().filter { it != thisMonth }
    val from = now - SEASON_MONTHS * 31L * DAY
    for (l in due) {
        val raws = wanted.mapNotNull { m ->
            com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
            sportsCatching { feeds.scoreboardDayRaw(l, m) }.getOrNull()
        }
        val at = System.currentTimeMillis()
        if (raws.isEmpty()) {
            aheadData.update { m -> m + (SEASON_KEY + l.id to LeagueData(m[SEASON_KEY + l.id]?.events.orEmpty(), at - 20 * HOUR, "failed")) }
            continue
        }
        val parsed = withContext(com.nuvio.tv.livetv.data.BackgroundWork.quiet) {
            raws.flatMap { raw -> sportsCatching { SportsFeeds.parseScoreboard(l, raw) }.getOrDefault(emptyList()) }
                .filter { it.startMs in from until now - DAY && it.state != GameState.PRE }
                .distinctBy { it.id }
        }
        aheadData.update { it + (SEASON_KEY + l.id to LeagueData(parsed, at, null)) }
        saveGames(aheadFile(SEASON_KEY + l.id), at, parsed)
    }
}
/** A day before yesterday is on screen: get the week back (once, then every couple of hours while looked at). */
fun SportsRepository.wantPast() {
    val now = System.currentTimeMillis()
    if (now - pastWanted > 60_000L) {
        pastWanted = now
        kick.value++
    }
}
/**
 * The week before yesterday: for the page's past days when someone has looked at one, and for
 * My Sports' league rows (they keep the last week's results, so a weekly league like the NFL
 * still has last weekend's games midweek): only those leagues, every 6 hours.
 */
internal suspend fun SportsRepository.updatePast(now: Long) {
    com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
    val pageWants = now - pastWanted <= 30 * MINUTE
    val f = follows.value
    val rowLeagues = HashSet<String>().apply { addAll(f.pins); addAll(f.leagues) }
    if (!pageWants && rowLeagues.isEmpty()) return
    val pool = if (pageWants) activeLeagues() else allEspnLeagues().filter { it.id in rowLeagues }
    val due = pool.filter { l ->
        l.espnPath != null && now - (weekData.value["p|" + l.id]?.fetchedAt ?: 0L) > (if (pageWants) 2 * HOUR else 6 * HOUR)
    }
    if (due.isEmpty()) return
    val fmt = SimpleDateFormat("yyyyMMdd", Locale.US).apply { timeZone = TimeZone.getTimeZone("America/New_York") }
    val from = fmt.format(java.util.Date(now - DAYS_BACK * DAY))
    val to = fmt.format(java.util.Date(now - 2 * DAY))
    val singleDays = (2..DAYS_BACK).map { d -> fmt.format(java.util.Date(now - d * DAY)) }
    val gate = Semaphore(if (smallMemory) 1 else 3)
    coroutineScopeFetch(due) { l ->
        gate.withPermit {
            val raws: List<String> = singleDays.mapNotNull { d ->
                com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
                sportsCatching { feeds.scoreboardDayRaw(l, d) }.getOrNull()
            }
            val at = System.currentTimeMillis()
            val parsed = raws.flatMap { raw -> sportsCatching { SportsFeeds.parseScoreboard(l, raw) }.getOrDefault(emptyList()) }.distinctBy { it.id }
            weekData.update { it + ("p|" + l.id to LeagueData(parsed, if (raws.isEmpty()) at - HOUR else at, null)) }
            // A league with a My Sports row: kept for next time (see readSavedMine).
            if (raws.isNotEmpty() && l.id in rowLeagues) saveGames(pastFile(l.id), at, parsed)
        }
    }
}
/** Your teams' whole seasons (every competition), from ESPN: every 6 hours. */
internal suspend fun SportsRepository.updateSchedules(now: Long, force: Boolean) {
    com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
    val f = follows.value
    val keys = f.teams.map { it.key }.toSet()
    if (scheduleData.value.keys.any { it !in keys }) scheduleData.update { m -> m.filterKeys { it in keys } }
    // Followed teams' schedules a few at a time instead of one after another.
    val gate = Semaphore(if (smallMemory) 1 else 3)
    kotlinx.coroutines.coroutineScope {
        f.teams.map { t -> async { gate.withPermit { updateOneSchedule(t, now, force) } } }.awaitAll()
    }
}
internal suspend fun SportsRepository.updateOneSchedule(t: FollowedTeam, now: Long, force: Boolean) {
    com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
    val l = SportsCatalog.league(t.leagueId) ?: return
    val path = l.espnPath ?: return
    val cur = scheduleData.value[t.key]
    // A saved schedule that still holds a game gone stale (live for days, or never started) is fetched again now.
    if (cur != null && now - cur.fetchedAt < (if (force) HOUR else 6 * HOUR) && cur.events.none { SportsStale.isStale(it, now) }) return
    val raws = ArrayList<Pair<League, String>>()
    sportsCatching { feeds.teamScheduleRaw(path, t.teamId, fixtures = false) }.getOrNull()?.let { raws += l to it }
    if (path.startsWith("soccer/") || l.national) {
        com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
        sportsCatching { feeds.teamScheduleRaw(path, t.teamId, fixtures = true) }.getOrNull()?.let { raws += l to it }
        // The team's other competitions: results as well as games to come (ESPN gives a
        // league's results only when asked for that league, so England's Nations League
        // games and friendlies, or a club's cup games, need their own request).
        for (rid in SportsCatalog.relatedLeagues(l.id)) {
            val rl = SportsCatalog.league(rid) ?: return
            val rp = rl.espnPath ?: return
            for (fixtures in listOf(false, true)) {
                com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
                sportsCatching { feeds.teamScheduleRaw(rp, t.teamId, fixtures = fixtures) }.getOrNull()?.let { raws += rl to it }
            }
        }
    }
    val at = System.currentTimeMillis()
    // The league's team list (saved for a week): where the colours come from.
    if (raws.isNotEmpty()) sportsCatching { leagueTeams(l) }
    if (raws.isEmpty()) {
        scheduleData.update { m -> m + (t.key to LeagueData(m[t.key]?.events.orEmpty(), at - 5 * HOUR, "failed")) }
        return
    }
    val list = withContext(com.nuvio.tv.livetv.data.BackgroundWork.quiet) { mergeSchedule(raws) }
    scheduleData.update { it + (t.key to LeagueData(list, at, null)) }
    sportsCatching {
        File(dir, "ts_${safe(t.key)}.json").writeText("$at\n" + raws.joinToString(RAW_SEP) { (rl, raw) -> rl.id + "\t" + raw })
        File(dir, "ts2_${safe(t.key)}.json").writeText("P$at\n" + SportsEventCodec.encode(list))
    }
}
/** One list from a team's schedule answers: each game once, under the first competition it came with. */
internal fun SportsRepository.mergeSchedule(raws: List<Pair<League, String>>): List<SportsEvent> {
    val byId = LinkedHashMap<String, SportsEvent>()
    for ((rl, raw) in raws) {
        // First answer wins: the team's main league is asked first, and only has its own
        // games (or, when the feed says which competition a game is in, it's under that one).
        sportsCatching { SportsFeeds.parseSchedule(rl, raw) }.getOrDefault(emptyList()).forEach { ev ->
            byId.putIfAbsent(ev.espnId ?: ev.id, ev)
        }
    }
    // A team's schedule from ESPN leaves out the teams' colours (the scoreboard has them):
    // filled in from the league's team list and today's games, so every card has its colours.
    val known = HashMap<String, TeamInfo>()
    fun learn(t: TeamInfo) {
        // Only real colours: the feed's stand-in for a team it gave none for doesn't count.
        if (!TeamColors.isReal(t)) return
        TeamColors.learn(t)
        known.putIfAbsent(SportsCatalog.teamFamily(t.leagueId) + "|" + t.id, t)
    }
    raws.map { it.first }.distinctBy { it.id }.forEach { l -> cachedTeams(l).forEach(::learn) }
    (leagueData.value.values + weekData.value.values).forEach { d -> d.events.forEach { ev -> ev.sides.forEach { learn(it.team) } } }
    synchronized(teamCache) { teamCache.values.toList() }.forEach { list -> list.forEach(::learn) }
    fun fill(side: Side?): Side? {
        // The schedule has no colours, so each team got a stand-in from its name: replaced
        // with the real ones whenever the league's list or today's games have them.
        if (side == null || TeamColors.isReal(side.team)) return side
        val k = known[SportsCatalog.teamFamily(side.team.leagueId) + "|" + side.team.id] ?: return side
        return side.copy(team = side.team.copy(color = k.color, altColor = k.altColor, logo = side.team.logo ?: k.logo))
    }
    return byId.values.map { ev -> if (ev.sides.all { TeamColors.isReal(it.team) }) ev else ev.copy(away = fill(ev.away), home = fill(ev.home)) }
        .sortedBy { it.startMs }
}
/** A league's teams as already saved (no download): for colours. */
internal fun SportsRepository.cachedTeams(league: League): List<TeamInfo> {
    synchronized(teamCache) { teamCache[league.id] }?.let { return it }
    val file = File(dir, "teams_${safe(league.id)}.json")
    if (!file.exists()) return emptyList()
    // Kept once read: each followed team of a league asked for it again, reading and parsing a
    // file of hundreds of teams every time at start-up.
    val teams = sportsCatching { SportsFeeds.parseTeams(league, file.readText()) }.getOrDefault(emptyList())
    if (teams.isNotEmpty()) synchronized(teamCache) { teamCache[league.id] = teams }
    return teams
}
