package com.nuvio.tv.livetv.sports

import com.nuvio.tv.ui.util.datePattern
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import com.nuvio.tv.R

internal fun SportsFeeds.Companion.parseIso(s: String?): Long? {
    if (s.isNullOrBlank()) return null
    for (f in isoFormatters.get()) {
        runCatching { return f.parse(s)?.time }
    }
    return null
}
internal fun SportsFeeds.Companion.hexColor(s: String?): Long? {
    val h = s?.trim()?.removePrefix("#") ?: return null
    if (h.length != 6) return null
    return h.toLongOrNull(16)?.let { 0xFF000000L or it }
}
internal fun SportsFeeds.Companion.team(league: League, t: JSONObject?, athlete: JSONObject? = null): TeamInfo? {
    if (t != null) {
        val logo = t.str("logo") ?: t.optJSONArray("logos")?.let { pickLogo(it) }
        return TeamInfo(
            leagueId = league.id,
            id = t.str("id") ?: return null,
            name = t.str("shortDisplayName") ?: t.str("name") ?: t.str("displayName") ?: return null,
            fullName = t.str("displayName") ?: t.str("name") ?: "",
            abbr = t.str("abbreviation") ?: "",
            location = t.str("location"),
            // No colours in the feed (college hockey, small clubs): a steady one from the name.
            color = hexColor(t.str("color")) ?: (if (hexColor(t.str("alternateColor")) == null)
                clubColor(t.str("displayName") ?: t.str("name") ?: t.str("id").orEmpty()) else null),
            altColor = hexColor(t.str("alternateColor")),
            logo = logo,
            record = t.optJSONObject("record")?.optJSONArray("items")?.optJSONObject(0)?.str("summary")
        )
    }
    if (athlete != null) {
        val name = athlete.str("displayName") ?: athlete.str("fullName") ?: return null
        return TeamInfo(
            leagueId = league.id,
            id = athlete.str("id") ?: name,
            name = athlete.str("shortName") ?: name,
            fullName = name,
            abbr = name.split(' ').lastOrNull()?.take(3)?.uppercase() ?: "",
            location = null,
            color = null,
            altColor = null,
            logo = athlete.optJSONObject("headshot")?.str("href") ?: athlete.optJSONObject("flag")?.str("href")
        )
    }
    return null
}
/** The normal logo (not the one made for dark backgrounds: ours sit on a light disc). */
internal fun SportsFeeds.Companion.pickLogo(logos: JSONArray): String? {
    var first: String? = null
    for (i in 0 until logos.length()) {
        val l = logos.optJSONObject(i) ?: continue
        val href = l.str("href") ?: continue
        if (first == null) first = href
        val rel = l.optJSONArray("rel").strings()
        if ("default" in rel && "dark" !in rel) return href
    }
    return first
}
internal fun SportsFeeds.Companion.parseTeams(league: League, raw: String): List<TeamInfo> {
    val teams = JSONObject(raw).optJSONArray("sports")?.optJSONObject(0)
        ?.optJSONArray("leagues")?.optJSONObject(0)?.optJSONArray("teams") ?: return emptyList()
    return (0 until teams.length()).mapNotNull { i -> team(league, teams.optJSONObject(i)?.optJSONObject("team")) }
        .filter { it.fullName.isNotBlank() }
}
/** The logo of the show brand [title] names, if [leagueId] has one ("NXT #860" -> NXT's). */
internal fun SportsFeeds.Companion.brandLogo(leagueId: String, title: String): String? {
    if (brandLogos.isEmpty()) return null
    val t = SportsCatalog.norm(title)
    val prefix = "$leagueId|"
    for ((k, v) in brandLogos) {
        if (k.startsWith(prefix) && SportsCatalog.hasWord(t, k.substring(prefix.length))) return v
    }
    return null
}
/**
 * A team's schedule from ESPN. Each game goes under its own competition when the feed
 * says which (a Champions League game in Arsenal's schedule), otherwise under [league].
 */
internal fun SportsFeeds.Companion.parseSchedule(league: League, raw: String): List<SportsEvent> {
    val events = JSONObject(raw).optJSONArray("events") ?: return emptyList()
    val prefix = league.espnPath?.substringBefore('/') ?: return emptyList()
    val out = ArrayList<SportsEvent>()
    for (i in 0 until events.length()) {
        val ev = events.optJSONObject(i) ?: continue
        val slug = ev.optJSONObject("league")?.str("slug")
            ?: ev.optJSONArray("competitions")?.optJSONObject(0)?.optJSONObject("league")?.str("slug")
        val own = slug?.let { SportsCatalog.league("$prefix/$it") }?.takeIf { it.espnPath != null } ?: league
        runCatching { parseEvent(own, ev) }.getOrNull()?.let { out += it }
    }
    return out
}
internal fun SportsFeeds.Companion.parseScoreboard(league: League, raw: String): List<SportsEvent> {
    val root = JSONObject(raw)
    if (!leagueLogos.containsKey(league.id)) runCatching {
        val logos = root.optJSONArray("leagues")?.optJSONObject(0)?.optJSONArray("logos")
        if (logos != null && logos.length() > 0) {
            var pick: String? = null
            for (i in 0 until logos.length()) {
                val l = logos.optJSONObject(i) ?: continue
                val href = l.optString("href").takeIf { it.startsWith("http") } ?: continue
                val rel = l.optJSONArray("rel")?.toString().orEmpty()
                if (pick == null) pick = href
                if ("dark" in rel) { pick = href; break }
            }
            pick?.let { leagueLogos[league.id] = it }
        }
    }
    val events = root.optJSONArray("events") ?: return emptyList()
    val out = ArrayList<SportsEvent>()
    for (i in 0 until events.length()) {
        val ev = events.optJSONObject(i) ?: continue
        runCatching { parseEvent(league, ev) }.getOrNull()?.let { out += it }
    }
    return out
}
internal fun SportsFeeds.Companion.overallRecord(records: JSONArray?): String? {
    var untyped: String? = null
    for (i in 0 until (records?.length() ?: 0)) {
        val entry = records?.optJSONObject(i) ?: continue
        val summary = entry.str("summary") ?: continue
        val type = entry.str("type")
        val name = entry.str("name")
        if (type.equals("total", true) || type.equals("overall", true) || name.equals("overall", true)) return summary
        if (type == null && name == null && records.length() == 1) untyped = summary
    }
    return untyped
}
internal fun SportsFeeds.Companion.offensiveTeam(
    league: League, competition: JSONObject, type: JSONObject?,
    competitors: JSONArray, away: Side, home: Side
): String? {
    if (away.team.id == home.team.id) return null
    return when (league.sport) {
        Sport.AMERICAN_FOOTBALL -> {
            if (type?.str("name") != "STATUS_IN_PROGRESS" || type.str("description")?.let { !it.equals("In Progress", true) } == true) return null
            competition.optJSONObject("situation")?.str("possession")
                ?.takeIf { it == away.team.id || it == home.team.id }
        }
        Sport.BASEBALL -> {
            val phase = type?.str("description")
            if (phase != null && !phase.equals("In Progress", true) && !phase.equals("Live", true)) return null
            val description = type?.str("shortDetail") ?: type?.str("detail") ?: return null
            val half = battingInning.matchEntire(description)?.groupValues?.get(1) ?: return null
            val battingSide = if (half.equals("Top", true)) "away" else "home"
            (0 until competitors.length()).mapNotNull { competitors.optJSONObject(it) }
                .singleOrNull { it.str("homeAway") == battingSide }?.optJSONObject("team")?.str("id")
        }
        Sport.CRICKET -> {
            val phase = type?.str("description")
            if (!phase.equals("Live", true) && !phase.equals("In Progress", true)) return null
            (0 until competitors.length()).mapNotNull { competitors.optJSONObject(it) }.singleOrNull { side ->
                val innings = side.optJSONArray("linescores")
                (0 until (innings?.length() ?: 0)).any { i ->
                    val inning = innings?.optJSONObject(i) ?: return@any false
                    (inning.optInt("isCurrent", 0) == 1 || inning.optBoolean("isCurrent")) &&
                        inning.optBoolean("isBatting")
                }
            }?.optJSONObject("team")?.str("id")
        }
        else -> null
    }
}
internal fun SportsFeeds.Companion.parseEvent(league: League, ev: JSONObject): SportsEvent? {
    val espnId = ev.str("id") ?: return null
    val start = parseIso(ev.str("date")) ?: return null
    val end = parseIso(ev.str("endDate"))
    val comp = ev.optJSONArray("competitions")?.optJSONObject(0)
    // An event with several sessions (practice, qualifying, the race): the event's own status.
    val st = if (league.kind == LeagueKind.EVENT) ev.optJSONObject("status") ?: comp?.optJSONObject("status")
    else comp?.optJSONObject("status") ?: ev.optJSONObject("status")
    val type = st?.optJSONObject("type")
    val stateRaw = type?.str("state")
    val name = type?.str("name").orEmpty()
    val state = when {
        OFF_STATUS.containsMatchIn(name) -> GameState.OFF
        stateRaw == "in" -> GameState.LIVE
        stateRaw == "post" -> GameState.POST
        else -> GameState.PRE
    }
    // Cricket says where the match stands ("India need 45 runs", "Australia won by 5 wickets").
    val short = (if (league.sport == Sport.CRICKET) st?.str("summary") ?: ev.optJSONObject("status")?.str("summary") else null)
        ?: type?.str("shortDetail") ?: type?.str("detail")
    val status = when (state) {
        GameState.LIVE -> short?.let { s -> CLOCK_FIRST.matchEntire(s)?.let { "${it.groupValues[2]} · ${it.groupValues[1]}" } ?: s }
        GameState.POST -> short ?: sportsText(R.string.sportsui_final)
        GameState.OFF -> type?.str("description") ?: sportsText(R.string.sportsui_postponed)
        GameState.PRE -> null
    }
    // What [status] means, so it can be shown in the language on screen. A clock ("72'")
    // and anything else the feed words its own way ("Final/OT", "Abandoned event") keep no
    // code and show as stored.
    val statusCode = when (state) {
        GameState.LIVE -> if (short?.trim().equals("Live", ignoreCase = true)) "live" else null
        GameState.POST -> when {
            short == null -> "final"
            short.trim().equals("Final", ignoreCase = true) -> "final"
            short.trim().equals("FT", ignoreCase = true) -> "ft"
            else -> null
        }
        GameState.OFF -> {
            val description = type?.str("description")
            when {
                description == null -> "postponed"
                description.trim().equals("Postponed", ignoreCase = true) -> "postponed"
                else -> null
            }
        }
        GameState.PRE -> null
    }
    val period = st?.optInt("period", 0) ?: 0
    val clock = st?.optDouble("clock", Double.NaN) ?: Double.NaN
    val progress = if (state == GameState.LIVE) progressOf(league, period, clock, st?.str("displayClock")) else null

    // Best first, since the first one is what a game card shows: national channels, then the
    // home team's, then the away team's; team apps and websites after real TV channels.
    val ranked = ArrayList<Pair<String, Int>>()
    fun marketRank(m: String?) = when (m?.lowercase()) { "national" -> 0; "home" -> 1; "away" -> 2; else -> 3 }
    comp?.optJSONArray("broadcasts")?.let { a ->
        for (b in 0 until a.length()) {
            val o = a.optJSONObject(b) ?: continue
            val rank = marketRank(o.str("market"))
            o.optJSONArray("names").strings().forEach { ranked += it to rank }
        }
    }
    comp?.optJSONArray("geoBroadcasts")?.let { a ->
        for (b in 0 until a.length()) {
            val o = a.optJSONObject(b) ?: continue
            val rank = marketRank(o.optJSONObject("market")?.str("type"))
            o.optJSONObject("media")?.str("shortName")?.let { ranked += it to rank }
        }
    }
    fun isApp(n: String) = n.lowercase().let { it.endsWith(" app") || it.contains(".com") || it.contains("league pass") || it.endsWith("+") }
    val broadcasts = LinkedHashSet<String>()
    ranked.withIndex().sortedWith(compareBy({ it.value.second }, { if (isApp(it.value.first)) 1 else 0 }, { it.index }))
        .forEach { broadcasts += it.value.first }
    val venue = comp?.optJSONObject("venue")?.str("fullName") ?: ev.optJSONObject("circuit")?.str("fullName")
    val weekNum = ev.optJSONObject("week")?.optInt("number", 0)?.takeIf { it > 0 }
    val week = weekNum?.let { "Week $it" }
    val headline = comp?.optJSONArray("notes")?.optJSONObject(0)?.str("headline")

    // A race weekend (practice, qualifying, the race): go by its sessions, each with its own
    // time and its own state, not by the weekend as a whole.
    if (league.kind == LeagueKind.EVENT && league.sport == Sport.RACING) {
        raceWeekend(league, ev, espnId, state, broadcasts.toList(), listOfNotNull(headline, venue).joinToString(" · ").ifBlank { null })
            ?.let { return it }
    }

    if (league.kind == LeagueKind.EVENT) {
        val multiDay = end != null && end - start > 20 * 3_600_000L
        // A tournament that runs for days: the feed says "final" once a day's play is
        // done (tennis does every evening). It isn't over until its last day.
        // Likewise "not started" between a tournament's first day and its last (no match on
        // yet that day): it's under way.
        val nowMs = System.currentTimeMillis()
        // (The end date is the start of the last day, so the last day counts too.)
        val underWay = multiDay && end != null && end + 24 * 3_600_000L > nowMs && start <= nowMs
        val evState = if (underWay && (state == GameState.POST || state == GameState.PRE)) GameState.LIVE else state
        return SportsEvent(
            id = "espn:${league.id}:$espnId",
            leagueId = league.id,
            startMs = start,
            hasTime = !multiDay,
            state = evState,
            title = ev.str("name") ?: ev.str("shortName") ?: league.name,
            subtitle = listOfNotNull(headline, venue).joinToString(" · ").ifBlank { null },
            status = status,
            statusCode = statusCode,
            away = null, home = null,
            broadcasts = broadcasts.toList(),
            espnId = espnId,
            endMs = end,
            note = if (multiDay && end != null) "Until " + SimpleDateFormat(datePattern("EEEdMMM"), Locale.getDefault()).format(java.util.Date(end)) else null,
            noteCode = if (multiDay && end != null) "until" else null,
            standings = runCatching {
                when {
                    // Tennis matches, a fight card's bouts: two at a time.
                    league.sport == Sport.TENNIS || league.sport == Sport.FIGHTING -> matchesOf(ev, mainFirst = league.sport == Sport.FIGHTING)
                    state == GameState.PRE -> emptyList()
                    else -> standingsOf(ev)
                }
            }.getOrDefault(emptyList())
        )
    }

    val competitors = comp?.optJSONArray("competitors") ?: return null
    var home: Side? = null
    var away: Side? = null
    for (c in 0 until competitors.length()) {
        val co = competitors.optJSONObject(c) ?: continue
        val team = team(league, co.optJSONObject("team"), co.optJSONObject("athlete")) ?: continue
        val scoreAny = co.opt("score")
        val score = when (scoreAny) {
            is JSONObject -> scoreAny.str("displayValue")
            is String -> scoreAny.takeIf { it.isNotBlank() }
            is Number -> scoreAny.toInt().toString()
            else -> null
        }?.takeIf { state != GameState.PRE }
        val periods = co.optJSONArray("linescores")?.let { a ->
            (0 until a.length()).mapNotNull { k ->
                val l = a.optJSONObject(k) ?: return@mapNotNull null
                l.str("displayValue") ?: l.optDouble("value", Double.NaN).takeIf { !it.isNaN() }?.toInt()?.toString()
            }
        }.orEmpty()
        val side = Side(
            team = team,
            score = score,
            record = if (league.sport == Sport.AMERICAN_FOOTBALL) overallRecord(co.optJSONArray("records"))
                     else co.optJSONArray("records")?.optJSONObject(0)?.str("summary"),
            collegeRank = if (league.id == "football/college-football")
                co.optJSONObject("curatedRank")?.optInt("current", 0)?.takeIf { it in 1..25 } else null,
            winner = co.optBoolean("winner", false),
            home = co.str("homeAway") == "home",
            periods = periods
        )
        if (side.home && home == null) home = side else if (away == null) away = side else if (home == null) home = side
    }
    val h: Side = home ?: return null
    val a: Side = away ?: return null
    val offense = if (state == GameState.LIVE) offensiveTeam(league, comp, type, competitors, a, h) else null

    val situation = comp?.optJSONObject("situation")?.let { s ->
        val dd = s.str("downDistanceText") ?: s.str("shortDownDistanceText")
        val who = if (league.sport == Sport.AMERICAN_FOOTBALL)
            listOf(h, a).firstOrNull { it.team.id == offense }?.team?.let { it.abbr.ifBlank { it.name } } else null
        when {
            dd != null && who != null -> "$who ball · $dd"
            dd != null -> dd
            else -> null
        }
    }?.takeIf { state == GameState.LIVE }

    val sep = if (league.sport.homeFirst) " v " else " at "
    val title = if (league.sport.homeFirst) "${h.team.name}$sep${a.team.name}" else "${a.team.name}$sep${h.team.name}"
    return SportsEvent(
        id = "espn:${league.id}:$espnId",
        leagueId = league.id,
        startMs = start,
        hasTime = true,
        state = state,
        title = title,
        subtitle = listOfNotNull(headline, week, venue).joinToString(" · ").ifBlank { null },
        status = status,
        statusCode = statusCode,
        week = weekNum,
        away = if (offense == a.team.id) a.copy(onOffense = true) else a,
        home = if (offense == h.team.id) h.copy(onOffense = true) else h,
        broadcasts = broadcasts.toList(),
        situation = situation,
        progress = progress,
        espnId = espnId
    )
}
