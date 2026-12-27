package com.nuvio.tv.livetv.sports

import org.json.JSONObject
import java.util.Calendar

internal fun SportsFeeds.Companion.parseSummary(root: JSONObject): List<ScoringPlay> {
    val out = ArrayList<ScoringPlay>()
    root.optJSONArray("scoringPlays")?.let { a ->
        for (i in 0 until a.length()) {
            val p = a.optJSONObject(i) ?: continue
            val period = p.optJSONObject("period")?.optInt("number", 0) ?: 0
            val clock = p.optJSONObject("clock")?.str("displayValue")
            val type = p.optJSONObject("scoringType")?.str("abbreviation") ?: p.optJSONObject("type")?.str("abbreviation")
            val (text, textCode) = playTextCode(listOfNotNull(type, p.str("text")).joinToString(" · "))
            out += ScoringPlay(
                clock = listOfNotNull(if (period > 0) periodLabel(period) else null, clock).joinToString(" "),
                teamAbbr = p.optJSONObject("team")?.let { it.str("abbreviation") ?: it.str("displayName") },
                text = text,
                awayScore = p.opt("awayScore")?.toString(),
                homeScore = p.opt("homeScore")?.toString(),
                assist = p.str("assist"),
                unassisted = p.optBoolean("unassisted", false),
                textCode = textCode
            )
        }
    }
    // Hockey, baseball, basketball: no scoring list, but every play, with scoring ones marked.
    if (out.isEmpty()) root.optJSONArray("plays")?.let { a ->
        val abbrs = HashMap<String, String>()
        root.optJSONObject("header")?.optJSONArray("competitions")?.optJSONObject(0)?.optJSONArray("competitors")?.let { cs ->
            for (i in 0 until cs.length()) {
                val t = cs.optJSONObject(i)?.optJSONObject("team") ?: continue
                val id = t.str("id") ?: continue
                abbrs[id] = t.str("abbreviation") ?: t.str("shortDisplayName") ?: continue
            }
        }
        for (i in 0 until a.length()) {
            val p = a.optJSONObject(i) ?: continue
            if (!p.optBoolean("scoringPlay", false)) continue
            val per = p.optJSONObject("period")
            val periodText = (per?.str("displayValue")?.replace(Regex("""\s*(Period|Quarter|Half)$""", RegexOption.IGNORE_CASE), ""))
                ?: per?.optInt("number", 0)?.takeIf { it > 0 }?.let { periodLabel(it) }
            val clock = p.optJSONObject("clock")?.str("displayValue")
            val team = p.optJSONObject("team")?.let { it.str("abbreviation") ?: it.str("id")?.let { id -> abbrs[id] } }
            val (text, textCode) = playTextCode(p.str("text") ?: p.optJSONObject("type")?.str("text") ?: "Score")
            out += ScoringPlay(
                clock = listOfNotNull(periodText, clock?.takeIf { it != "0:00" || periodText == null }).joinToString(" "),
                teamAbbr = team,
                text = text,
                awayScore = p.opt("awayScore")?.toString(),
                homeScore = p.opt("homeScore")?.toString(),
                textCode = textCode
            )
        }
    }
    if (out.isEmpty()) root.optJSONArray("keyEvents")?.let { a ->
        for (i in 0 until a.length()) {
            val p = a.optJSONObject(i) ?: continue
            // Goals, and rugby's tries, conversions, penalty and drop goals (no "scoring" flag there).
            val kind = p.optJSONObject("type")?.str("text").orEmpty()
            val goal = p.optBoolean("scoringPlay", false) ||
                (SCORE_WORDS.containsMatchIn(kind) && !NOT_SCORED.containsMatchIn(kind))
            if (!goal) continue
            val (text, textCode) = playTextCode(p.str("text") ?: p.optJSONObject("type")?.str("text") ?: "Goal")
            out += ScoringPlay(
                clock = p.optJSONObject("clock")?.str("displayValue").orEmpty(),
                teamAbbr = p.optJSONObject("team")?.let { it.str("abbreviation") ?: it.str("displayName") },
                text = text,
                awayScore = null,
                homeScore = null,
                textCode = textCode
            )
        }
    }
    // Some summaries (college sports) only list a game's moments under its header.
    if (out.isEmpty()) root.optJSONObject("header")?.optJSONArray("competitions")?.optJSONObject(0)?.optJSONArray("details")?.let { a ->
        for (i in 0 until a.length()) {
            val p = a.optJSONObject(i) ?: continue
            if (!p.optBoolean("scoringPlay", false)) continue
            val who = p.optJSONArray("athletesInvolved")?.optJSONObject(0)?.let { it.str("displayName") ?: it.str("shortName") }
            val (text, textCode) = playTextCode(listOfNotNull(p.optJSONObject("type")?.str("text"), who).joinToString(" · ").ifBlank { "Score" })
            out += ScoringPlay(
                clock = p.optJSONObject("clock")?.str("displayValue").orEmpty(),
                teamAbbr = p.optJSONObject("team")?.let { it.str("abbreviation") ?: it.str("displayName") },
                text = text,
                awayScore = null,
                homeScore = null,
                textCode = textCode
            )
        }
    }
    return out
}
internal fun SportsFeeds.Companion.periodLabel(p: Int): String = when (p) {
    1 -> "1st"; 2 -> "2nd"; 3 -> "3rd"; else -> "${p}th"
}
/** sporting-events.org: date-only (or dated and timed) events for a sport ESPN doesn't cover. */
internal fun SportsFeeds.Companion.parseFixtures(league: League, raw: String): List<SportsEvent> {
    val arr = JSONObject(raw).optJSONArray("events") ?: return emptyList()
    val out = ArrayList<SportsEvent>()
    for (i in 0 until arr.length()) {
        val e = arr.optJSONObject(i) ?: continue
        val date = e.str("date_utc") ?: continue
        val time = e.str("time_utc")
        val name = e.str("fixture") ?: continue
        val start: Long = if (time != null) {
            parseIso("${date}T${time.take(5)}Z") ?: continue
        } else {
            // A date only: that day on the TV's own calendar.
            val p = date.split('-').mapNotNull { it.toIntOrNull() }
            if (p.size != 3) continue
            Calendar.getInstance().apply { clear(); set(p[0], p[1] - 1, p[2], 0, 0, 0) }.timeInMillis
        }
        val home = e.str("home_team")
        val awayTeam = e.str("away_team")
        out += SportsEvent(
            id = "fx:${league.id}:${e.optString("match", i.toString())}:$date",
            leagueId = league.id,
            startMs = start,
            hasTime = time != null,
            state = if (e.str("status")?.contains("finish", true) == true) GameState.POST else GameState.PRE,
            title = if (home != null && awayTeam != null) "$home v $awayTeam" else name,
            subtitle = listOfNotNull(e.str("city"), e.str("country")).joinToString(", ").ifBlank { null },
            status = null,
            away = null, home = null,
            broadcasts = listOfNotNull(e.str("broadcast")),
            source = EventSource.FIXTURES,
            note = if (time == null) "Starts today" else null,
            noteCode = if (time == null) "starts_today" else null
        )
    }
    return out
}
