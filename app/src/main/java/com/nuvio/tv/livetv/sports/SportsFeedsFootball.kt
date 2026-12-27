package com.nuvio.tv.livetv.sports

import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale
import com.nuvio.tv.R
import com.nuvio.tv.livetv.sports.SportsFeeds.Companion.TsdbLeague

/** A league id as the shared ESPN cache file is named ("football/nfl" -> "football_nfl"). */
internal fun SportsFeeds.Companion.safeFileId(id: String): String = id.replace(Regex("[^a-zA-Z0-9]+"), "_")
internal fun SportsFeeds.Companion.clubColor(name: String): Long = CLUB_COLORS[Math.floorMod(name.lowercase(Locale.ROOT).hashCode(), CLUB_COLORS.size)]
internal fun SportsFeeds.Companion.clubAbbr(name: String): String {
    val words = name.split(' ', '-').filter { it.isNotBlank() && it.lowercase(Locale.ROOT) !in setOf("fc", "afc", "town", "city", "united", "the", "and", "&") }
    return when {
        words.isEmpty() -> name.take(3).uppercase(Locale.ROOT)
        words.size == 1 -> words[0].take(3).uppercase(Locale.ROOT)
        else -> words.take(3).joinToString("") { it.take(1) }.uppercase(Locale.ROOT).padEnd(3, words[0].getOrElse(1) { 'X' }.uppercaseChar())
    }
}
internal fun SportsFeeds.Companion.parseFootballIndex(raw: String): List<TsdbLeague> {
    val arr = JSONObject(raw).optJSONArray("leagues") ?: return emptyList()
    val out = ArrayList<TsdbLeague>()
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val tid = o.str("id") ?: continue
        val name = o.str("name") ?: continue
        // One that fills one of the app's own leagues ("app": "guide/wwe"): that league,
        // with its schedule, logo and show logos from here.
        val own = o.str("app")?.let { SportsCatalog.leagues.firstOrNull { l -> l.id == it } }
        val brandsFor = own?.id ?: "tsdb/$tid"
        o.optJSONArray("brands")?.let { b ->
            for (j in 0 until b.length()) {
                val br = b.optJSONObject(j) ?: continue
                val word = br.str("word")?.let { SportsCatalog.norm(it).trim() }?.takeIf { it.isNotEmpty() } ?: continue
                val url = br.str("badge")?.takeIf { it.startsWith("https://") } ?: continue
                brandLogos["$brandsFor|$word"] = url
            }
        }
        if (own != null) {
            o.str("badge")?.takeIf { it.startsWith("https://") }?.let { leagueLogos[own.id] = it }
            out += TsdbLeague(own, emptyList(), tid, alias = true)
            continue
        }
        // Any sport (rugby league, cricket, racing…): the sport, where it's watched, how
        // guides name it and how long a game runs come with the league.
        val sport = o.str("sport")?.let { s -> Sport.entries.firstOrNull { it.name == s } ?: Sport.OTHER } ?: Sport.FOOTBALL
        val words = o.optJSONArray("words")?.let { a -> (0 until a.length()).mapNotNull { a.optString(it).ifBlank { null } } }.orEmpty()
        val regions = o.optJSONArray("regions")?.let { a -> (0 until a.length()).mapNotNull { a.optString(it).ifBlank { null } }.toSet() }.orEmpty()
        val league = League(
            id = "tsdb/$tid", sport = sport, name = name, short = o.str("short") ?: name.take(6).uppercase(Locale.ROOT),
            kind = if (o.str("kind") == "event") LeagueKind.EVENT else LeagueKind.TEAMS,
            guideWords = (listOf(name) + words).distinct(), regions = regions,
            minutes = o.optInt("minutes", 115).takeIf { it > 0 } ?: 115, color = 0xFF2E3B4E
        )
        o.str("badge")?.takeIf { it.startsWith("https://") }?.let { leagueLogos[league.id] = it }
        val teams = o.optJSONArray("teams")?.let { ta ->
            (0 until ta.length()).mapNotNull { k ->
                val t = ta.optJSONObject(k) ?: return@mapNotNull null
                val id = t.str("id") ?: return@mapNotNull null
                val n = t.str("name") ?: return@mapNotNull null
                clubTeam(league.id, id, n, t.str("badge")?.takeIf { it.startsWith("https://") })
            }
        }.orEmpty()
        out += TsdbLeague(league, teams)
    }
    return out
}
internal fun SportsFeeds.Companion.clubTeam(leagueId: String, id: String, name: String, badge: String?) = TeamInfo(
    leagueId = leagueId, id = id, name = name, fullName = name, abbr = clubAbbr(name),
    location = null, color = clubColor(name), altColor = null, logo = badge
)
/** A league's games or events (races, fight cards, wrestling shows), as the Sports page shows them. */
internal fun SportsFeeds.Companion.parseFootballLeague(league: League, raw: String, teams: Map<String, TeamInfo>, now: Long = System.currentTimeMillis()): List<SportsEvent> {
    val arr = JSONObject(raw).optJSONArray("events") ?: return emptyList()
    val out = ArrayList<SportsEvent>()
    for (i in 0 until arr.length()) {
        val e = arr.optJSONObject(i) ?: continue
        val id = e.str("id") ?: continue
        val hasTime = e.optBoolean("hasTime", true)
        val start = if (hasTime) parseIso(e.str("start")) ?: continue else {
            val p = e.str("start")?.take(10)?.split('-')?.mapNotNull { it.toIntOrNull() }.orEmpty()
            if (p.size != 3) continue
            Calendar.getInstance().apply { clear(); set(p[0], p[1] - 1, p[2], 0, 0, 0) }.timeInMillis
        }
        // An event with a name instead of two teams (a race, a fight card, a wrestling show).
        if (e.str("home") == null) {
            val raw0 = e.str("name") ?: continue
            // "NXT - October 20th 2026" -> "NXT" (the card shows the date).
            val name = if (league.sport == Sport.WRESTLING) withoutAirDate(raw0) else raw0
            val end = start + league.minutes * 60_000L
            out += SportsEvent(
                id = "tsdb:${league.id}:$id",
                leagueId = league.id,
                startMs = start,
                hasTime = hasTime,
                state = when {
                    // A date only (Zuffa Boxing's cards): over once that day is.
                    !hasTime -> if (now >= start + DATE_ONLY_OVER_MS) GameState.POST else GameState.PRE
                    now >= end -> GameState.POST
                    now >= start -> GameState.LIVE
                    else -> GameState.PRE
                },
                title = name,
                subtitle = listOfNotNull(e.str("venue"), e.str("city"), e.str("country")).joinToString(", ").ifBlank { null },
                status = null,
                away = null, home = null,
                source = EventSource.FIXTURES,
                endMs = end,
                note = if (!hasTime && now < start + DATE_ONLY_OVER_MS) sportsText(R.string.sportsui_time_tbc) else listOfNotNull(e.str("venue"), e.str("city")).joinToString(" · ").ifBlank { null },
                noteCode = if (!hasTime && now < start + DATE_ONLY_OVER_MS) "tbc" else null,
                about = e.str("about"),
                // A race's finishing order (or a fight card's results), once it's in.
                standings = e.optJSONArray("results")?.let { r ->
                    (0 until r.length()).mapNotNull { r.optJSONObject(it) }.mapNotNull { x ->
                        val n = x.str("name") ?: return@mapNotNull null
                        Standing(x.optInt("pos", 0).takeIf { it > 0 }?.toString() ?: "", n, x.str("detail"))
                    }
                }.orEmpty()
            )
            continue
        }
        val state = when (e.str("state")) {
            "in" -> GameState.LIVE
            "post" -> GameState.POST
            "off" -> GameState.OFF
            else -> GameState.PRE
        }
        fun side(nameKey: String, idKey: String, scoreKey: String, home: Boolean): Side? {
            val n = e.str(nameKey) ?: return null
            val tid = e.str(idKey) ?: n
            val team = teams[tid] ?: clubTeam(league.id, tid, n, null)
            val score = if (state == GameState.LIVE || state == GameState.POST) e.opt(scoreKey)?.toString()?.takeIf { it.isNotBlank() && it != "null" } else null
            return Side(team = team, score = score, record = null, winner = false, home = home)
        }
        val h = side("home", "homeId", "hs", true) ?: continue
        val a = side("away", "awayId", "as", false) ?: continue
        val hs = h.score?.toIntOrNull()
        val aS = a.score?.toIntOrNull()
        val done = state == GameState.POST && hs != null && aS != null
        val round = e.optInt("round", 0).takeIf { it > 0 }
        out += SportsEvent(
            id = "tsdb:${league.id}:$id",
            leagueId = league.id,
            startMs = start,
            hasTime = hasTime,
            state = state,
            title = "${h.team.name} v ${a.team.name}",
            subtitle = listOfNotNull(round?.let { "Round $it" }, e.str("venue")).joinToString(" · ").ifBlank { null },
            status = when (state) {
                GameState.LIVE -> e.str("status") ?: sportsText(R.string.sportsui_live_word)
                GameState.POST -> "FT"
                GameState.OFF -> e.str("status") ?: sportsText(R.string.sportsui_postponed)
                GameState.PRE -> null
            },
            statusCode = when (state) {
                GameState.LIVE -> {
                    val feed = e.str("status")
                    when {
                        feed == null -> "live"
                        feed.trim().equals("Live", ignoreCase = true) -> "live"
                        else -> null
                    }
                }
                GameState.POST -> "ft"
                GameState.OFF -> {
                    val feed = e.str("status")
                    when {
                        feed == null -> "postponed"
                        feed.trim().equals("Postponed", ignoreCase = true) -> "postponed"
                        else -> null
                    }
                }
                GameState.PRE -> null
            },
            away = if (done) a.copy(winner = aS!! > hs!!) else a,
            home = if (done) h.copy(winner = hs!! > aS!!) else h,
            source = EventSource.FIXTURES,
            endMs = start + league.minutes * 60_000L,
            note = if (!hasTime) "Time to be confirmed" else null,
            noteCode = if (!hasTime) "tbc" else null,
            round = round
        )
    }
    return out
}
/**
 * A TheSportsDB game file (see [tsdbGameRaw]) in the shape of ESPN's game summary, so the
 * game page shows its goals, team stats and line-ups like any other game's.
 */
internal fun SportsFeeds.Companion.tsdbSummary(raw: String, ev: SportsEvent): JSONObject {
    val g = JSONObject(raw)
    val out = JSONObject()
        .put(SportsMatchIncidents.SOURCE_FIELD, MatchIncidentSource.THE_SPORTS_DB.name)
        .put(SportsMatchIncidents.MOMENTS_FIELD, g.optJSONArray("moments"))
    val homeAbbr = ev.home?.team?.abbr ?: "HOME"
    val awayAbbr = ev.away?.team?.abbr ?: "AWAY"
    var hs = 0
    var aS = 0
    val plays = JSONArray()
    g.optJSONArray("moments")?.let { a ->
        for (i in 0 until a.length()) {
            val m = a.optJSONObject(i) ?: continue
            val kind = m.str("kind").orEmpty()
            val detail = m.str("detail").orEmpty()
            // Goals and tries (not cards, not misses).
            if (!Regex("(?i)goal|try|conversion|penalty").containsMatchIn(kind + " " + detail)) continue
            if (Regex("(?i)miss|disallow|saved|card").containsMatchIn(kind + " " + detail)) continue
            val home = m.optBoolean("home")
            if (home) hs++ else aS++
            val who = m.str("player") ?: kind
            val assist = m.str("assist")
            val text = who +
                (detail.takeIf { it.isNotBlank() && !it.equals("Normal Goal", true) }?.let { " · $it" } ?: "")
            val play = JSONObject()
                .put("clock", JSONObject().put("displayValue", m.str("min")?.let { "$it'" } ?: ""))
                .put("team", JSONObject().put("abbreviation", if (home) homeAbbr else awayAbbr))
                .put("text", text).put("awayScore", aS).put("homeScore", hs)
            assist?.let { play.put("assist", it) }
            plays.put(play)
        }
    }
    out.put("scoringPlays", plays)
    val homeId = ev.home?.team?.id.orEmpty()
    val awayId = ev.away?.team?.id.orEmpty()
    // The Events list (goals, cards, substitutions) in the shape of ESPN's key events.
    val keyEvents = JSONArray()
    g.optJSONArray("moments")?.let { a ->
        for (i in 0 until a.length()) {
            val m = a.optJSONObject(i) ?: continue
            val kind = m.str("kind").orEmpty()
            val detail = m.str("detail").orEmpty()
            val words = "$kind $detail".lowercase(Locale.ROOT)
            val type = when {
                words.contains("subst") -> "Substitution"
                words.contains("red") && words.contains("card") -> "Red Card"
                words.contains("card") -> "Yellow Card"
                Regex("(?i)miss|disallow|saved").containsMatchIn(words) -> continue
                words.contains("own goal") -> "Own Goal"
                words.contains("penalty") && words.contains("goal") -> "Goal - Penalty"
                words.contains("goal") || words.contains("try") -> "Goal"
                else -> continue
            }
            val home = m.optBoolean("home")
            val player = m.str("player")
            val assist = m.str("assist")
            // Who came on and who went off isn't told apart in TheSportsDB's list: both, on one line.
            val people = if (type == "Substitution") listOfNotNull(listOfNotNull(player, assist).joinToString(" / ").ifBlank { null })
                else listOfNotNull(player, assist)
            keyEvents.put(JSONObject()
                .put("type", JSONObject().put("type", type.lowercase(Locale.ROOT).replace(" ", "-")).put("text", type))
                .put("clock", JSONObject().put("displayValue", m.str("min")?.let { "$it'" } ?: ""))
                .put("team", JSONObject().put("id", if (home) homeId else awayId))
                .put("homeAway", if (home) "home" else "away")
                .put("scoringPlay", type.contains("Goal"))
                .put("participants", JSONArray(people.map { JSONObject().put("athlete", JSONObject().put("displayName", it)) })))
        }
    }
    if (keyEvents.length() > 0) out.put("keyEvents", keyEvents)
    g.optJSONArray("stats")?.let { a ->
        fun side(home: Boolean) = JSONArray((0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull { st ->
            val name = st.str("name") ?: return@mapNotNull null
            val key = name.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "")
            JSONObject().put("name", key).put("label", name).put("displayValue", st.optString(if (home) "home" else "away"))
        })
        out.put("boxscore", JSONObject().put("teams", JSONArray()
            .put(JSONObject().put("homeAway", "away").put("team", JSONObject().put("id", awayId)).put("statistics", side(false)))
            .put(JSONObject().put("homeAway", "home").put("team", JSONObject().put("id", homeId)).put("statistics", side(true)))))
    }
    g.optJSONObject("lineups")?.let { l ->
        val rosters = JSONArray()
        for ((side, id) in listOf("away" to awayId, "home" to homeId)) {
            val ps = l.optJSONArray(side) ?: continue
            rosters.put(JSONObject().put("team", JSONObject().put("id", id)).put("roster", JSONArray((0 until ps.length()).mapNotNull { ps.optJSONObject(it) }.map { p ->
                JSONObject().put("starter", !p.optBoolean("sub")).put("jersey", p.optString("num"))
                    .put("athlete", JSONObject().put("displayName", p.optString("name")))
            })))
        }
        out.put("rosters", rosters)
    }
    return out
}
