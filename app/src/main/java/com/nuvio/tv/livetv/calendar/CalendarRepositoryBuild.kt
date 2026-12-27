package com.nuvio.tv.livetv.calendar

import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.R
import com.nuvio.tv.livetv.data.BackgroundWork
import com.nuvio.tv.livetv.model.LiveTvLoadReport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import com.nuvio.tv.livetv.calendar.CalendarRepository.CalendarBuildDeferred
import com.nuvio.tv.livetv.calendar.CalendarRepository.Candidate
import com.nuvio.tv.livetv.calendar.CalendarRepository.Companion.MAX_MOVIES
import com.nuvio.tv.livetv.calendar.CalendarRepository.Companion.MAX_SHOWS
import com.nuvio.tv.livetv.calendar.CalendarRepository.Companion.tvmazeOf
import androidx.annotation.StringRes

/** Shows looked up recently are left alone unless [force]. */
internal suspend fun CalendarRepository.build(fetch: Boolean, force: Boolean = false): Unit = mutex.withLock {
    try {
        buildLocked(fetch, force)
    } catch (deferred: CalendarBuildDeferred) {
        // Unwind the build and release its mutex before the queued pass waits for playback.
        // Successful lookups are cached, so the next pass can reuse them.
        _state.value = _state.value.copy(loading = false, progress = null)
        buildWork.request(fetch = fetch, force = force)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        _state.value = _state.value.copy(loading = false, progress = null, problem = error.message ?: error.javaClass.simpleName)
    }
}
internal suspend fun CalendarRepository.buildCheckpoint(force: Boolean) {
    currentCoroutineContext().ensureActive()
    if (!force && BackgroundWork.onDemandPlaying.value && plans.value.isEmpty()) throw CalendarBuildDeferred()
}
internal suspend fun CalendarRepository.buildLocked(fetch: Boolean, force: Boolean) {
    buildCheckpoint(force)
    val s = settings.value
    if (isOff) {
        autoShows.value = emptyList()
        baseEntries = emptyList()
        _state.value = CalendarState()
        CalendarHomeFeed.publish(context.withAppLocale(), emptyList(), emptyList())
        return
    }
    var all = candidates()
    buildCheckpoint(force)
    // Shows known only by their TMDB id: ask TMDB for the IMDb id (once, kept), then gather
    // again so they join their IMDb copy.
    if (fetch) {
        val due = all.filter { it.type == "series" && it.imdb == null && it.tmdb != null && sources.imdbForTmdbDue(it.tmdb) }
            .mapNotNull { it.tmdb }.distinct().take(40)
        if (due.isNotEmpty()) {
            var found = false
            for (id in due) {
                buildCheckpoint(force)
                try { if (sources.imdbForTmdb(id) != null) found = true } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { }
            }
            sources.saveImdbForTmdb()
            if (found) all = candidates()
        }
    }
    // Bells first, then what you're watching, then your Library (newest first). A Library of
    // hundreds of titles doesn't mean hundreds of look-ups every time.
    val shows = all.filter { it.type == "series" }
        .sortedWith(compareByDescending<Candidate> { CalendarReason.BELL in it.reasons }
            .thenByDescending { CalendarReason.WATCHING in it.reasons }
            .thenByDescending { it.lastWatched })
        .take(MAX_SHOWS)
    autoShows.value = shows.filter { CalendarReason.BELL !in it.reasons }.map { c ->
        CalendarFollowing(
            CalendarFollow(id = c.imdb ?: c.id, type = "series", name = c.name, poster = c.poster, background = c.background,
                imdbId = c.imdb, addonBaseUrl = c.addonBaseUrl),
            c.reasons.toSet()
        )
    }
    val thisYear = LocalDate.now().year
    val movies = all.filter { it.type == "movie" && (CalendarReason.BELL in it.reasons || it.year == null || it.year >= thisYear - 1) }
        .take(MAX_MOVIES)
    if (fetch) _state.value = _state.value.copy(loading = true, progress = 0 to (shows.size + movies.size), problem = null)
    val seen = seenEpisodes()
    val today = LocalDate.now()
    val from = today.minusDays(30)
    val to = today.plusDays(120)
    val entries = ArrayList<CalendarEntry>()
    var done = 0
    var looked = 0
    // The same show can come in twice under different ids (your Library by its IMDb id, what
    // you're watching by another): each show is only taken once.
    val usedShows = HashSet<Int>()
    // Shows TVmaze had dates for (the rest get Nuvio's dates from your add-ons, below).
    val covered = HashSet<String>()
    for (c in shows) {
        buildCheckpoint(force)
        val tvmId = tvmazeOf(c.id) ?: if (fetch) sources.tvmazeId(c.imdb, c.tmdb) else cachedTvmazeId(c)
        if (tvmId != null && !usedShows.add(tvmId)) { done++; continue }
        var data = tvmId?.let { sources.cachedShow(it) }
        if (fetch && tvmId != null && (force || data == null || stale(data))) {
            data = sources.fetchShow(tvmId) ?: data
            looked++
        }
        done++
        if (fetch && done % 5 == 0) _state.value = _state.value.copy(progress = done to (shows.size + movies.size))
        if (data == null) continue
        covered += c.id
        c.imdb?.let { covered += it }
        entries += episodesOf(c, data, seenOf(c, seen), s, from, to)
    }
    // Shows TVmaze doesn't know (anime, many shows from outside the US, add-on-only ids): the
    // episode dates Nuvio's Calendar got from your add-ons (synced with your Nuvio account).
    val uncovered = shows.filter { it.id !in covered && (it.imdb == null || it.imdb !in covered) }
    if (uncovered.isNotEmpty()) {
        val nuvioSeries = withTimeoutOrNull(5_000) { nuvioCalendar.series.first() }.orEmpty().associateBy { it.contentId }
        val asked = HashSet<String>()
        for (c in uncovered) {
            val series = nuvioSeries[c.id] ?: c.imdb?.let { nuvioSeries[it] }
            if (series == null) { asked += c.id; continue }
            entries += nuvioEpisodesOf(c, series, seenOf(c, seen), s, from, to)
        }
        // Nuvio looks those up itself (only ones due again; it keeps its own schedule).
        if (fetch && asked.isNotEmpty()) nuvioCalendar.refresh(asked)
    }
    // Shows with no wide picture (TVmaze only had a poster): TMDB's, looked up once and kept.
    if (fetch) {
        val missing = entries.filter { it.kind == CalendarKind.EPISODE && it.background == null && it.contentId.startsWith("tt") }
            .map { it.contentId }.distinct().filter { !sources.backdropLooked(it) }.take(150)
        for (id in missing) {
            buildCheckpoint(force)
            try { sources.showBackdrop(id) } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { }
        }
        if (missing.isNotEmpty()) {
            sources.saveBackdrops()
            for (i in entries.indices) {
                val e = entries[i]
                if (e.background == null) sources.knownBackdrop(e.contentId)?.let { entries[i] = e.copy(background = it) }
            }
        }
    }
    for (m in movies) {
        buildCheckpoint(force)
        val dates = try {
            sources.movieDates(m.imdb, m.tmdb, s.calendarCountry.ifBlank { "US" }, cachedOnly = !fetch)
        } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { null }
        done++
        if (dates == null) continue
        entries += moviesOf(m, dates, seenOf(m, seen), from, to)
    }
    buildCheckpoint(force)
    sources.saveMovies()
    // Movies from your Live TV guide whose bell was rung: that airing, on that channel.
    val nowMs = System.currentTimeMillis()
    follows.value.filter { it.isAiring && it.channelKey != null && it.stopMs > nowMs - 14 * CalendarSources.DAY }.forEach { f ->
        val ch = liveRepo.channels.value.firstOrNull { it.key == f.channelKey }
        val day = Instant.ofEpochMilli(f.startMs).atZone(ZoneId.systemDefault()).toLocalDate()
        entries += CalendarEntry(
            key = f.id,
            kind = CalendarKind.MOVIE,
            contentId = f.imdbId ?: f.id,
            type = "movie",
            title = f.name,
            poster = f.poster,
            background = f.background,
            airMs = f.startMs,
            day = day,
            network = ch?.name ?: f.channelName,
            tags = listOf(CalendarTag.ON_TV),
            reasons = setOf(CalendarReason.BELL),
            runtimeMin = ((f.stopMs - f.startMs) / 60_000L).toInt().takeIf { it > 0 },
            guide = CalendarGuideHit(f.channelKey!!, ch?.name ?: f.channelName ?: "", ch?.logo, f.startMs, f.stopMs, f.name)
        )
    }
    // Never the same entry twice (its reasons are put together).
    val merged = entries.groupBy { it.key }.map { (_, same) ->
        if (same.size == 1) same[0] else same[0].copy(reasons = same.flatMap { it.reasons }.toSet())
    }
    val sorted = merged.sortedWith(compareBy<CalendarEntry> { it.day }.thenBy { it.airMs ?: Long.MAX_VALUE }.thenBy { it.title })
    buildCheckpoint(force)
    baseEntries = byTime(withGuide(sorted, s))
    _state.value = CalendarState(
        entries = withGames(baseEntries),
        loading = false,
        progress = null,
        updatedAt = if (fetch) System.currentTimeMillis() else _state.value.updatedAt.takeIf { it > 0 } ?: System.currentTimeMillis(),
        showCount = shows.size + movies.size,
        // Nothing found because TVmaze couldn't be reached: the page says that (with Retry), not "nothing coming up".
        problem = when {
            sorted.isNotEmpty() -> null
            fetch -> if (shows.isNotEmpty() && sources.unreachable) "unreachable" else null
            else -> _state.value.problem
        }
    )
    if (fetch) LiveTvLoadReport.add("Calendar: ${shows.size} shows and ${movies.size} movies, $looked looked up again, ${sorted.size} dates")
    publishHome()
    scope.launch { applyPlans() }
}
/** Everything [gameEntries] shows, boiled down to one number: same number, same games on the Calendar. */
internal fun CalendarRepository.gamesFingerprint(): Int {
    val s = settings.value
    val ss = sports.settings.value
    if (!s.calendarSports || !ss.showInSidebar) return 0
    val f = sports.follows.value
    val eventLeagues = followedEventLeagues(f)
    if (f.teams.isEmpty() && eventLeagues.isEmpty()) return 0
    val matches = sports.matches.value
    var h = 31 * LocalDate.now().toEpochDay().toInt() + (if (ss.hideScores) 1 else 2)
    for (ev in sports.known.value) {
        val mine = ev.sides.firstOrNull { f.followsTeam(ev.leagueId, it.team.id) }
        if (mine == null && ev.leagueId !in eventLeagues) continue
        h = 31 * h + java.util.Objects.hash(
            ev.id, ev.startMs, ev.endMs, ev.hasTime, ev.state, ev.status, ev.title, ev.broadcasts.firstOrNull(), mine?.team?.logo, ev.sessions,
            ev.sides.map { listOf(it.team.name, it.team.logo, it.team.color, it.team.altColor, it.score) },
            matches[ev.id]?.firstOrNull()?.channel?.let { listOf(it.key, it.name, it.logo) }
        )
    }
    return h
}
/**
 * Followed leagues whose events have no two sides (golf, racing, tennis, fights...): their
 * events go on the Calendar too, since there is no team to follow in them. A league with
 * teams (NFL, MLS...) stays out: only your teams' games show.
 */
internal fun CalendarRepository.followedEventLeagues(f: com.nuvio.tv.livetv.sports.SportsFollows): Set<String> =
    (f.leagues + f.pins).filterTo(HashSet()) {
        com.nuvio.tv.livetv.sports.SportsCatalog.league(it)?.kind == com.nuvio.tv.livetv.sports.LeagueKind.EVENT
    }
internal fun CalendarRepository.withGames(base: List<CalendarEntry>): List<CalendarEntry> {
    val games = runCatching { gameEntries() }.getOrDefault(emptyList())
    if (games.isEmpty()) return base
    return (base + games).sortedWith(compareBy<CalendarEntry> { it.day }.thenBy { it.airMs ?: Long.MAX_VALUE }.thenBy { it.title })
}
/**
 * Games for the teams you follow (not whole leagues: that would bury your shows), from a
 * month back to four months ahead, with the channel Sports found for each. Scores of
 * finished games follow Sports' Hide Scores.
 */
internal fun CalendarRepository.gameEntries(): List<CalendarEntry> {
    val s = settings.value
    val ss = sports.settings.value
    if (!s.calendarSports || !ss.showInSidebar) return emptyList()
    val f = sports.follows.value
    val eventLeagues = followedEventLeagues(f)
    if (f.teams.isEmpty() && eventLeagues.isEmpty()) return emptyList()
    val today = LocalDate.now()
    val from = today.minusDays(30)
    val to = today.plusDays(120)
    val zone = ZoneId.systemDefault()
    val matches = sports.matches.value
    return sports.known.value.flatMap { ev ->
        val mine = ev.sides.firstOrNull { f.followsTeam(ev.leagueId, it.team.id) }
        if (mine == null && ev.leagueId !in eventLeagues) return@flatMap emptyList()
        val day = Instant.ofEpochMilli(ev.startMs).atZone(zone).toLocalDate()
        // A tournament that runs for days (golf, tennis): on every day it's on, so it's still
        // there on its last day, not only on the day it started. (No time: Sports gives none.)
        val lastDay = ev.endMs?.takeIf { !ev.hasTime }
            ?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
            ?.takeIf { it.isAfter(day) && !it.isAfter(day.plusDays(30)) } ?: day
        if (lastDay.isBefore(from) || day.isAfter(to)) return@flatMap emptyList()
        val days = generateSequence(day) { it.plusDays(1) }.takeWhile { !it.isAfter(lastDay) }.toList()
        val league = com.nuvio.tv.livetv.sports.SportsCatalog.league(ev.leagueId)
        val sport = league?.sport
        val sides = if (sport != null) ev.ordered(sport) else ev.sides
        val title = if (sides.size == 2) {
            sides[0].team.name + (if (sport?.homeFirst == true) " v " else " at ") + sides[1].team.name
        } else ev.title
        val score = when (ev.state) {
            com.nuvio.tv.livetv.sports.GameState.POST ->
                if (ss.hideScores || !ev.hasScore) text(R.string.iptv_calendar_score_final) else text(R.string.iptv_calendar_score_final_with, sides.joinToString("–") { it.score.orEmpty() })
            com.nuvio.tv.livetv.sports.GameState.LIVE ->
                if (ss.hideScores || !ev.hasScore) text(R.string.iptv_calendar_score_live) else text(R.string.iptv_calendar_score_live_with, sides.joinToString("–") { it.score.orEmpty() }) + (com.nuvio.tv.livetv.sports.displayStatus(context.withAppLocale(), ev)?.let { " · $it" } ?: "")
            else -> null
        }
        val end = com.nuvio.tv.livetv.sports.endEstimate(ev)
        val channel = matches[ev.id]?.firstOrNull()?.channel
        // A race weekend: each session (practice, qualifying, sprint, race) on its own day, at its own time.
        if (ev.sessions.size > 1) {
            val nowMs = System.currentTimeMillis()
            return@flatMap ev.sessions.withIndex().mapNotNull { (i, s) ->
                val d = Instant.ofEpochMilli(s.startMs).atZone(zone).toLocalDate()
                if (d.isBefore(from) || d.isAfter(to)) return@mapNotNull null
                val sEnd = s.startMs + s.minutes * 60_000L
                val on = nowMs in s.startMs until sEnd
                CalendarEntry(
                    key = if (i == 0) "game|${ev.id}" else "game|${ev.id}|s$i",
                    kind = CalendarKind.GAME,
                    contentId = "game|${ev.id}",
                    type = "game",
                    title = title,
                    poster = com.nuvio.tv.livetv.sports.SportsFeeds.leagueLogos[ev.leagueId],
                    background = null,
                    airMs = s.startMs,
                    day = d,
                    note = s.label,
                    network = ev.broadcasts.firstOrNull() ?: league?.short,
                    reasons = setOf(CalendarReason.TEAM),
                    runtimeMin = s.minutes,
                    guide = channel?.let { CalendarGuideHit(it.key, it.name, it.logo, s.startMs, sEnd, title) },
                    eventId = ev.id,
                    league = league?.name,
                    score = when {
                        on -> text(R.string.iptv_calendar_score_live)
                        s.race && ev.state == com.nuvio.tv.livetv.sports.GameState.POST -> text(R.string.iptv_calendar_score_final)
                        else -> null
                    },
                    live = on
                )
            }
        }
        val multi = days.size > 1
        days.filter { !it.isBefore(from) && !it.isAfter(to) }.map { d ->
            // Each day of a tournament: "Day 2 of 4"; live / result only on today's (result also on its last day).
            val now = !multi || d == today || (d == lastDay && ev.state == com.nuvio.tv.livetv.sports.GameState.POST)
            CalendarEntry(
                key = if (d == day) "game|${ev.id}" else "game|${ev.id}|$d",
                kind = CalendarKind.GAME,
                contentId = "game|${ev.id}",
                type = "game",
                title = title,
                poster = mine?.team?.logo ?: com.nuvio.tv.livetv.sports.SportsFeeds.leagueLogos[ev.leagueId],
                background = null,
                airMs = ev.startMs.takeIf { ev.hasTime },
                day = d,
                note = if (multi) text(R.string.iptv_calendar_day_of, days.indexOf(d) + 1, days.size) else null,
                network = ev.broadcasts.firstOrNull() ?: league?.short,
                reasons = setOf(CalendarReason.TEAM),
                runtimeMin = ((end - ev.startMs) / 60_000L).toInt().takeIf { it > 0 },
                guide = channel?.let { CalendarGuideHit(it.key, it.name, it.logo, ev.startMs, end, title) },
                eventId = ev.id,
                league = league?.name,
                score = score.takeIf { now },
                live = now && ev.state == com.nuvio.tv.livetv.sports.GameState.LIVE,
                leagueId = ev.leagueId,
                teams = if (sides.size == 2) sides.map { it.team } else emptyList()
            )
        }
    }
}
