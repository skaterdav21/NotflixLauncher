package com.nuvio.tv.livetv.sports

import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import com.nuvio.tv.R
import com.nuvio.tv.livetv.sports.SportsFeeds.Companion.RaceSession

/** A session's name as people say it: "Practice 1", "Qualifying", "Sprint", "Race". */
internal fun SportsFeeds.Companion.sessionOf(c: JSONObject, raceMinutes: Int): RaceSession? {
    val at = parseIso(c.str("date")) ?: return null
    val t = c.optJSONObject("type")
    val abbr = t?.str("abbreviation").orEmpty()
    val words = listOfNotNull(abbr, t?.str("text"), t?.str("name")).joinToString(" ").lowercase(Locale.ROOT)
    val practice = Regex("""\bfp\s?(\d)|practice\s?(\d)?""").find(words)
    val (label, minutes) = when {
        Regex("""\b(ss|sq)\b|sprint (shootout|qual)""").containsMatchIn(words) -> "Sprint Qualifying" to 45
        Regex("""\bsprint\b""").containsMatchIn(words) -> "Sprint" to 45
        Regex("""\bqual""").containsMatchIn(words) || words.trim() == "q" -> "Qualifying" to 60
        practice != null -> {
            val n = practice.groupValues.drop(1).firstOrNull { it.isNotBlank() }
            (if (n != null) "Practice $n" else "Practice") to 60
        }
        Regex("""\brace\b""").containsMatchIn(words) || words.trim() == "r" -> "Race" to raceMinutes
        else -> (t?.str("text") ?: abbr.ifBlank { "Session" }) to 60
    }
    val state = c.optJSONObject("status")?.optJSONObject("type")?.str("state") ?: "pre"
    return RaceSession(label, at, state, minutes, label == "Race")
}
/**
 * A race weekend from its sessions: live only while one is on (and named), otherwise the
 * next session's time, and finished once the race is over. Null when the feed doesn't list
 * its sessions with times; the weekend as a whole is used then.
 */
internal fun SportsFeeds.Companion.raceWeekend(
    league: League, ev: JSONObject, espnId: String, weekendState: GameState,
    broadcasts: List<String>, subtitle: String?
): SportsEvent? {
    if (weekendState == GameState.OFF) return null
    val comps = ev.optJSONArray("competitions") ?: return null
    val sessions = (0 until comps.length()).mapNotNull { comps.optJSONObject(it)?.let { c -> sessionOf(c, league.minutes) } }
        .sortedBy { it.start }
    if (sessions.isEmpty()) return null
    val race = sessions.lastOrNull { it.race } ?: sessions.last()
    val now = System.currentTimeMillis()
    fun endOf(s: RaceSession) = s.start + s.minutes * 60_000L
    // The feed can leave a session "on" for hours after it ended: past twice its length, it's over.
    fun on(s: RaceSession) = s.state == "in" && now < s.start + s.minutes * 2 * 60_000L
    fun over(s: RaceSession) = s.state == "post" || (s.state == "in" && !on(s)) ||
        (s.state != "in" && now > s.start + s.minutes * 3 * 60_000L)
    val live = sessions.lastOrNull { on(it) }
    val raceDone = over(race)
    val next = sessions.firstOrNull { !over(it) && !on(it) && it.start + 30 * 60_000L > now }
    val dayFormat = SimpleDateFormat("EEEE", Locale.getDefault())
    val (state, at, session) = when {
        live != null -> Triple(GameState.LIVE, live.start, live)
        raceDone -> Triple(GameState.POST, race.start, race)
        next != null -> Triple(GameState.PRE, next.start, next)
        else -> Triple(GameState.PRE, race.start, race)
    }
    val note = when (state) {
        GameState.LIVE -> if (session.race) "Race · Live" else "${session.label} · Live"
        GameState.PRE -> when {
            session.race -> "Race"
            else -> "Next: ${session.label} · Race ${dayFormat.format(java.util.Date(race.start))}"
        }
        else -> null
    }
    val noteCode = when (state) {
        GameState.LIVE -> if (session.race) "race_live" else "race_session_live"
        GameState.PRE -> if (session.race) "race" else "race_next"
        else -> null
    }
    val noteArg = if ((state == GameState.LIVE || state == GameState.PRE) && !session.race) session.label else null
    return SportsEvent(
        id = "espn:${league.id}:$espnId",
        leagueId = league.id,
        startMs = at,
        hasTime = true,
        state = state,
        title = ev.str("name") ?: ev.str("shortName") ?: league.name,
        subtitle = subtitle,
        status = if (state == GameState.POST) "Final" else null,
        statusCode = if (state == GameState.POST) "final" else null,
        away = null, home = null,
        broadcasts = broadcasts,
        espnId = espnId,
        endMs = endOf(session),
        note = note,
        noteCode = noteCode,
        noteArg = noteArg,
        sessions = sessions.map { EventSession(it.label, it.start, it.minutes, it.race) },
        standings = runCatching { if (state == GameState.PRE && sessions.none { it.state != "pre" }) emptyList() else standingsOf(ev) }
            .getOrDefault(emptyList())
    )
}
/**
 * A race's finishing order (or the running order while it's on), a golf leaderboard: from
 * the race itself when the event has practice and qualifying too, otherwise the session
 * with the most drivers or players.
 */
internal fun SportsFeeds.Companion.standingsOf(ev: JSONObject): List<Standing> {
    val comps = ev.optJSONArray("competitions") ?: return emptyList()
    val all = (0 until comps.length()).mapNotNull { comps.optJSONObject(it) }
        .filter { (it.optJSONArray("competitors")?.length() ?: 0) >= 3 }
    if (all.isEmpty()) return emptyList()
    fun isRace(c: JSONObject): Boolean {
        val t = c.optJSONObject("type")
        val words = listOfNotNull(t?.str("abbreviation"), t?.str("text"), t?.str("name")).joinToString(" ").lowercase(Locale.ROOT)
        return Regex("""\brace\b""").containsMatchIn(words) || words.trim() == "r"
    }
    val started = all.filter { c -> c.optJSONObject("status")?.optJSONObject("type")?.str("state") in setOf("in", "post") }
    val pick = started.lastOrNull { isRace(it) } ?: all.lastOrNull { isRace(it) && it in started }
        ?: started.maxByOrNull { it.optJSONArray("competitors")?.length() ?: 0 } ?: return emptyList()
    val list = pick.optJSONArray("competitors") ?: return emptyList()
    val rows = (0 until list.length()).mapNotNull { i ->
        val co = list.optJSONObject(i) ?: return@mapNotNull null
        val name = co.optJSONObject("athlete")?.let { it.str("displayName") ?: it.str("shortName") ?: it.str("fullName") }
            ?: co.optJSONObject("team")?.let { it.str("displayName") ?: it.str("name") }
            ?: return@mapNotNull null
        val order = co.optInt("order", 0).takeIf { it > 0 } ?: (i + 1)
        val score = when (val sc = co.opt("score")) {
            is JSONObject -> sc.str("displayValue")
            is String -> sc.takeIf { it.isNotBlank() }
            else -> null
        }?.takeIf { it != "0" && it != "-" }
        order to Standing(order.toString(), name, score)
    }
    return rows.sortedBy { it.first }.map { it.second }.take(20)
}
/**
 * A tennis tournament's matches (the feed groups them by draw: men's singles, women's…):
 * the ones on now, then today's results, then the next ones. "Sinner def. Rune", "6-4 6-3".
 */
internal fun SportsFeeds.Companion.matchesOf(ev: JSONObject, mainFirst: Boolean = false): List<Standing> {
    val comps = ArrayList<JSONObject>()
    ev.optJSONArray("groupings")?.let { g ->
        for (i in 0 until g.length()) {
            val cs = g.optJSONObject(i)?.optJSONArray("competitions") ?: continue
            for (j in 0 until cs.length()) cs.optJSONObject(j)?.let { comps += it }
        }
    }
    ev.optJSONArray("competitions")?.let { cs -> for (j in 0 until cs.length()) cs.optJSONObject(j)?.let { comps += it } }
    class M(val state: String, val at: Long, val line: Standing)
    val now = System.currentTimeMillis()
    val all = comps.mapNotNull { c ->
        val cos = c.optJSONArray("competitors") ?: return@mapNotNull null
        if (cos.length() != 2) return@mapNotNull null
        fun name(co: JSONObject?) = co?.optJSONObject("athlete")?.let { it.str("shortName") ?: it.str("displayName") }
            ?: co?.optJSONObject("team")?.str("displayName")
        val a = cos.optJSONObject(0)
        val b = cos.optJSONObject(1)
        val an = name(a) ?: return@mapNotNull null
        val bn = name(b) ?: return@mapNotNull null
        val st = c.optJSONObject("status")?.optJSONObject("type")
        val state = st?.str("state") ?: "pre"
        val at = parseIso(c.str("date") ?: c.str("startDate")) ?: 0L
        fun sets(x: JSONObject?) = x?.optJSONArray("linescores")?.let { ls ->
            (0 until ls.length()).mapNotNull { k -> ls.optJSONObject(k)?.optDouble("value", Double.NaN)?.takeIf { !it.isNaN() }?.toInt() }
        }.orEmpty()
        val aw = a?.optBoolean("winner", false) == true
        val bw = b?.optBoolean("winner", false) == true
        // The winner first: "Sinner def. Rune 6-4 6-3".
        val first = if (bw) bn else an
        val second = if (bw) an else bn
        val fs = if (bw) sets(b) else sets(a)
        val ss = if (bw) sets(a) else sets(b)
        val score = fs.zip(ss).joinToString(" ") { (x, y) -> "$x-$y" }
        val round = (c.optJSONObject("round")?.str("displayName") ?: c.optJSONObject("type")?.str("abbreviation"))?.let { r ->
            // Short, for the narrow column: "Quarterfinal" -> "QF", "Round of 16" -> "R16".
            // A fight's weight class is kept readable ("Middleweight", "W Flyweight")
            // and gets a wider column (it was cut to "Midd").
            when {
                r.contains("weight", true) -> r.replace(Regex("""(?i)^women'?s\s+"""), "W ")
                    .replace(Regex("""(?i)light heavyweight"""), "Light Heavy")
                r.contains("quarter", true) -> "QF"
                r.contains("semi", true) -> "SF"
                r.equals("final", true) || r.equals("finals", true) -> "F"
                Regex("""(\d+)""").find(r) != null && r.length > 4 -> "R" + Regex("""(\d+)""").find(r)!!.value
                else -> r.take(4)
            }
        }
        val line = when (state) {
            "post" -> Standing(round.orEmpty(), if (aw || bw) "$first def. $second" else "$first v $second", score.ifBlank { st?.str("shortDetail") })
            "in" -> Standing("LIVE", "$an v $bn", score.ifBlank { st?.str("shortDetail") })
            else -> Standing(round.orEmpty(), "$an v $bn", if (at > 0) SimpleDateFormat("EEE", Locale.getDefault()).format(java.util.Date(at)) + " " + java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(at)) else null)
        }
        M(state, at, line)
    }
    val live = all.filter { it.state == "in" }
    val done = all.filter { it.state == "post" && now - it.at < 30 * 3_600_000L }.sortedByDescending { it.at }
    // A fight card: the main event first (it's the last bout in the feed).
    if (mainFirst) return (live + all.filter { it.state != "in" }.reversed()).map { it.line }.take(14)
    val next = all.filter { it.state == "pre" && it.at >= now - 3_600_000L }.sortedBy { it.at }
    return (live + done + next).map { it.line }.take(12)
}
/** How far through the game the clock is (0..1), from the period and the clock. */
internal fun SportsFeeds.Companion.progressOf(league: League, period: Int, clockSec: Double, displayClock: String?): Float? {
    if (period <= 0) return null
    fun countdown(periods: Int, len: Double): Float? {
        if (clockSec.isNaN()) return null
        val done = (period - 1).coerceAtMost(periods) * len + (len - clockSec.coerceIn(0.0, len))
        return (done / (periods * len)).toFloat().coerceIn(0f, 1f)
    }
    return when (league.sport) {
        Sport.AMERICAN_FOOTBALL -> countdown(4, 900.0)
        Sport.BASKETBALL -> when (league.id) {
            "basketball/nba" -> countdown(4, 720.0)
            "basketball/mens-college-basketball" -> countdown(2, 1200.0)
            else -> countdown(4, 600.0)
        }
        Sport.HOCKEY -> countdown(3, 1200.0)
        Sport.BASEBALL -> ((period - 0.5f) / 9f).coerceIn(0f, 1f)
        Sport.FOOTBALL -> displayClock?.let { Regex("""^(\d+)""").find(it)?.groupValues?.get(1)?.toFloatOrNull() }
            ?.let { (it / 90f).coerceIn(0f, 1f) }
        else -> null
    }
}

/** "Goal" / "Score" as a whole play text means the feed gave no words: keep the play, show the word in the language on screen. */
internal fun SportsFeeds.Companion.playTextCode(text: String): Pair<String, String?> = when (text) {
    "Goal" -> "" to "goal"
    "Score" -> "" to "score"
    else -> text to null
}
