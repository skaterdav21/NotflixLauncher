package com.nuvio.tv.livetv.sports

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Leagues from feeds other than ESPN's usual scoreboard, given to the rest of the Sports page
 * in ESPN's own shape (so scores, cards, My Teams and Pick Your Teams work the same):
 *  - "cricket/<id>": a franchise league (IPL, Big Bash...). ESPN only gives these a season at
 *    a time ("?season=2026"), not a day.
 *  - "cricket/panel": international cricket (Tests, ODIs, T20s) from ESPN's daily score panel;
 *    each tour has its own short-lived league on ESPN, so they're picked from the day's list.
 *  - "hockeytech/<code>": AHL, ECHL, PWHL, OHL, WHL, QMJHL, USHL, from HockeyTech (the stats
 *    system those leagues' own sites use; the keys are the public ones in those sites).
 *  - "milb/<sportId>": Minor League Baseball, from MLB's own stats service.
 * Whole seasons are kept for a few minutes, so a page of days asks once.
 */
internal object OtherFeeds {
    private const val ESPN = "https://site.api.espn.com/apis/site/v2/sports/"
    private const val CRICKET_PANEL = "https://site.web.api.espn.com/apis/site/v2/sports/cricket/scorepanel?dates="
    private const val HOCKEYTECH = "https://lscluster.hockeytech.com/feed/index.php?feed=modulekit&fmt=json&lang=en"
    private const val MLB = "https://statsapi.mlb.com/api/v1/"
    private val CRICKET_FORMATS = setOf("Test", "ODI", "T20I")
    private val EASTERN: TimeZone = TimeZone.getTimeZone("America/New_York")

    /** HockeyTech's league codes and the public keys their own sites use. */
    private val HOCKEYTECH_KEYS = mapOf(
        "ahl" to "50c2cd9b5e18e390", "echl" to "2c2b89ea7345cae8", "pwhl" to "446521baf8c38984",
        "ohl" to "f1aa699db3d81487", "whl" to "f1aa699db3d81487", "lhjmq" to "f1aa699db3d81487",
        "ushl" to "e828f89b243dc43f"
    )

    /** These feeds have no team colours: a steady one per team, from its name. */
    private val COLOURS = listOf("B71C1C", "0D47A1", "1B5E20", "4A148C", "E65100", "006064", "880E4F", "263238", "33691E", "1A237E", "BF360C", "3E2723")
    private fun colourOf(name: String) = COLOURS[Math.floorMod(name.lowercase(Locale.ROOT).hashCode(), COLOURS.size)]

    fun handles(path: String?): Boolean = path != null &&
        (path.startsWith("cricket/") || path.startsWith("hockeytech/") || path.startsWith("milb/"))

    /** Whether a game page can be had (international cricket: ESPN has none behind its score panel). */
    fun espnExtras(path: String?): Boolean = path != null && path != "cricket/panel"

    private val kept = SportsFeedCache()

    private fun <T : Any> keep(key: String, maxAgeMs: Long, retainMs: Long = maxAgeMs, load: () -> T): T =
        kept.getOrLoad(key, maxAgeMs, retainMs, load)

    // ------------------------------------------------------------------ days asked for

    /** "20261026" (a day) or "202610" (a month) -> the first and last day, "yyyyMMdd". */
    private fun span(from: String, to: String): Pair<String, String> =
        (if (from.length == 6) from + "01" else from) to (if (to.length == 6) to + "31" else to)

    private fun dayKey(ms: Long): String = SimpleDateFormat("yyyyMMdd", Locale.US).apply { timeZone = EASTERN }.format(java.util.Date(ms))

    private fun isoMs(s: String?): Long? {
        if (s.isNullOrBlank()) return null
        return runCatching { java.time.OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrNull()
            ?: runCatching { java.time.Instant.parse(s).toEpochMilli() }.getOrNull()
            ?: runCatching { java.time.OffsetDateTime.parse(s.replace(" ", "T") + "Z").toInstant().toEpochMilli() }.getOrNull()
            ?: runCatching { java.time.Instant.parse(if (s.length == 17 && s.endsWith("Z")) s.dropLast(1) + ":00Z" else s).toEpochMilli() }.getOrNull()
    }

    private fun isoOut(ms: Long): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(java.util.Date(ms))

    private fun inSpan(ms: Long?, span: Pair<String, String>): Boolean {
        val d = dayKey(ms ?: return false)
        return d >= span.first && d <= span.second
    }

    private fun eventsJson(list: List<JSONObject>): String = JSONObject().put("events", JSONArray(list)).toString()

    /** The scoreboard for days [from]..[to] ("yyyyMMdd" or "yyyyMM"), in ESPN's shape. */
    fun scoreboard(path: String, from: String, to: String, get: (String) -> String): String {
        val span = span(from, to)
        return when {
            path == "cricket/panel" -> eventsJson(cricketPanel(span, get))
            path.startsWith("cricket/") -> eventsJson(cricketSeason(path.removePrefix("cricket/"), span, get).filter { inSpan(isoMs(it.optString("date")), span) })
            path.startsWith("hockeytech/") -> eventsJson(hockeyTech(path.removePrefix("hockeytech/"), span, get))
            else -> eventsJson(milb(path.removePrefix("milb/"), span, get))
        }
    }

    /** Today and the days either side (the feed's own pick, for ESPN). */
    fun scoreboardNow(path: String, get: (String) -> String): String {
        val now = System.currentTimeMillis()
        return scoreboard(path, dayKey(now - 86_400_000L), dayKey(now + 86_400_000L), get)
    }

    /** A league's teams, in the shape of ESPN's teams list. */
    fun teams(path: String, get: (String) -> String): String {
        val teams: List<JSONObject> = when {
            // International cricket: the countries playing in the last and next fortnight.
            path == "cricket/panel" -> panelDays(-14, 14, get)
                .flatMap { ev -> competitorsOf(ev).mapNotNull { it.optJSONObject("team") } }.distinctBy { it.optString("id") }
            path.startsWith("cricket/") -> {
                val now = System.currentTimeMillis()
                val y = dayKey(now).take(4).toInt()
                val evs = cricketSeason(path.removePrefix("cricket/"), "${y - 1}0101" to "${y}1231", get)
                evs.flatMap { ev -> competitorsOf(ev).mapNotNull { it.optJSONObject("team") } }.distinctBy { it.optString("id") }
            }
            path.startsWith("hockeytech/") -> hockeyTechTeams(path.removePrefix("hockeytech/"), get)
            else -> milbTeams(path.removePrefix("milb/"), get)
        }
        val wrapped = JSONArray(teams.map { JSONObject().put("team", it) })
        return JSONObject().put("sports", JSONArray().put(JSONObject().put("leagues", JSONArray().put(JSONObject().put("teams", wrapped))))).toString()
    }

    /** A team's games from a few weeks back to a couple of months ahead. */
    fun teamSchedule(path: String, teamId: String, get: (String) -> String): String {
        val now = System.currentTimeMillis()
        val span = dayKey(now - 21 * 86_400_000L) to dayKey(now + 75 * 86_400_000L)
        val all: List<JSONObject> = when {
            path == "cricket/panel" -> panelDays(-3, 21, get)
            path.startsWith("cricket/") -> cricketSeason(path.removePrefix("cricket/"), span, get).filter { inSpan(isoMs(it.optString("date")), span) }
            path.startsWith("hockeytech/") -> hockeyTech(path.removePrefix("hockeytech/"), span, get)
            else -> milb(path.removePrefix("milb/"), span, get, teamId)
        }
        return eventsJson(all.filter { ev -> competitorsOf(ev).any { it.optJSONObject("team")?.optString("id") == teamId } })
    }

    private fun competitorsOf(ev: JSONObject): List<JSONObject> {
        val a = ev.optJSONArray("competitions")?.optJSONObject(0)?.optJSONArray("competitors") ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
    }

    // ------------------------------------------------------------------ cricket (ESPN)

    /** Cricket's short team names are codes ("KKR", "MR"): the cards use the full name instead. */
    private fun withFullNames(ev: JSONObject): JSONObject {
        for (c in competitorsOf(ev)) {
            val t = c.optJSONObject("team") ?: continue
            val full = t.optString("displayName").ifBlank { t.optString("name") }
            val short = t.optString("shortDisplayName")
            if (full.isNotBlank() && (short.isBlank() || short.length <= 4 || short == t.optString("abbreviation"))) t.put("shortDisplayName", full)
        }
        return ev
    }

    /** A franchise league's seasons that touch [span] (ESPN labels them by the year they start or end). */
    private fun cricketSeason(id: String, span: Pair<String, String>, get: (String) -> String): List<JSONObject> {
        val default = runCatching { keep("cricket:$id", 30 * 60_000L) { JSONObject(get("${ESPN}cricket/$id/scoreboard")) } }.getOrNull()
        val years = sortedSetOf(span.first.take(4).toInt(), span.second.take(4).toInt())
        default?.optJSONArray("leagues")?.optJSONObject(0)?.let { l ->
            l.optJSONObject("season")?.optInt("year", 0)?.takeIf { it > 2000 }?.let { years += it }
            l.optJSONArray("links")?.let { links ->
                for (i in 0 until links.length()) {
                    Regex("""/season/(\d{4})(?:/|$)""").find(links.optJSONObject(i)?.optString("href").orEmpty())?.let { years += it.groupValues[1].toInt() }
                }
            }
        }
        val out = LinkedHashMap<String, JSONObject>()
        fun add(root: JSONObject?) {
            val evs = root?.optJSONArray("events") ?: return
            for (i in 0 until evs.length()) {
                val e = evs.optJSONObject(i) ?: continue
                val eid = e.optString("id")
                if (eid.isNotBlank()) out[eid] = withFullNames(e)
            }
        }
        add(default)
        for (y in years) {
            add(runCatching { keep("cricket:$id:$y", 4 * 60_000L) { JSONObject(get("${ESPN}cricket/$id/scoreboard?season=$y")) } }.getOrNull())
        }
        return out.values.toList()
    }

    /** International matches from [fromDay] to [toDay] days from today (each day one request, kept a few minutes). */
    private fun panelDays(fromDay: Int, toDay: Int, get: (String) -> String): List<JSONObject> {
        val now = System.currentTimeMillis()
        val out = LinkedHashMap<String, JSONObject>()
        for (d in fromDay..toDay) {
            val key = dayKey(now + d * 86_400_000L)
            cricketPanel(key to key, get).forEach { out[it.optString("id")] = it }
        }
        return out.values.toList()
    }

    /** International matches on the days of [span] (a week at most: the panel is one day a request). */
    private fun cricketPanel(span: Pair<String, String>, get: (String) -> String): List<JSONObject> {
        val fmt = SimpleDateFormat("yyyyMMdd", Locale.US).apply { timeZone = EASTERN }
        val first = fmt.parse(span.first)?.time ?: return emptyList()
        val last = fmt.parse(span.second)?.time ?: return emptyList()
        if (last - first > 7 * 86_400_000L) return emptyList()
        val out = LinkedHashMap<String, JSONObject>()
        var t = first
        while (t <= last) {
            val day = fmt.format(java.util.Date(t))
            t += 86_400_000L
            val root = runCatching { keep("panel:$day", 3 * 60_000L) { JSONObject(get(CRICKET_PANEL + day)) } }.getOrNull() ?: continue
            val blocks = root.optJSONArray("scores") ?: continue
            for (b in 0 until blocks.length()) {
                val evs = blocks.optJSONObject(b)?.optJSONArray("events") ?: continue
                for (i in 0 until evs.length()) {
                    val e = evs.optJSONObject(i) ?: continue
                    val card = e.optJSONArray("competitions")?.optJSONObject(0)?.optJSONObject("class")?.optString("generalClassCard")?.trim()
                    if (card !in CRICKET_FORMATS) continue
                    val eid = e.optString("id")
                    if (eid.isNotBlank()) out[eid] = withFullNames(e)
                }
            }
        }
        return out.values.toList()
    }

    // ------------------------------------------------------------------ HockeyTech

    private fun ht(code: String, view: String, extra: String, get: (String) -> String): JSONObject? {
        val key = HOCKEYTECH_KEYS[code] ?: return null
        return JSONObject(get("$HOCKEYTECH&view=$view&client_code=$code&key=$key$extra")).optJSONObject("SiteKit")
    }

    private fun JSONObject.any(vararg names: String): String? {
        for (n in names) optString(n, "").trim().takeIf { it.isNotEmpty() && it != "null" }?.let { return it }
        return null
    }

    /**
     * Each team's logo as the league's own score bar gives it ("ahl:327" -> its address). The
     * usual address (logos/<team>.png) is missing for a few teams (the Springfield Thunderbirds),
     * so the score bar's, which always works, is used for every team it has listed.
     */
    private val htLogos = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** The score bar: the games of the last and next week, live scores for today's (kept a minute). */
    private fun htBar(code: String, get: (String) -> String): JSONArray {
        val bar = runCatching {
            keep("htbar:$code", 60_000L) { ht(code, "scorebar", "&numberofdaysback=7&numberofdaysahead=7", get)?.optJSONArray("Scorebar") ?: JSONArray() }
        }.getOrNull() ?: JSONArray()
        for (i in 0 until bar.length()) {
            val g = bar.optJSONObject(i) ?: continue
            for (side in listOf("Home", "Visitor")) {
                val tid = g.any("${side}ID") ?: continue
                val logo = g.any("${side}Logo")?.takeIf { it.startsWith("http") } ?: continue
                htLogos["$code:$tid"] = logo.replace("http://", "https://")
            }
        }
        return bar
    }

    private fun htLogo(code: String, tid: String) = htLogos["$code:$tid"] ?: "https://assets.leaguestat.com/$code/logos/$tid.png"

    private fun hockeyTech(code: String, span: Pair<String, String>, get: (String) -> String): List<JSONObject> {
        // The score bar first (it says where each team's logo is), then the season (kept half an
        // hour), with the score bar's games on top for their live scores.
        val bar = htBar(code, get)
        val season = runCatching { keep("ht:$code", 30 * 60_000L) { ht(code, "schedule", "", get)?.optJSONArray("Schedule") ?: JSONArray() } }.getOrNull() ?: JSONArray()
        val games = LinkedHashMap<String, JSONObject>()
        for (i in 0 until season.length()) {
            val g = season.optJSONObject(i) ?: continue
            val ev = htEvent(code, g) ?: continue
            if (inSpan(isoMs(ev.optString("date")), span)) games[ev.optString("id")] = ev
        }
        for (i in 0 until bar.length()) {
            val ev = htEvent(code, bar.optJSONObject(i) ?: continue) ?: continue
            if (inSpan(isoMs(ev.optString("date")), span)) games[ev.optString("id")] = ev
        }
        return games.values.toList()
    }

    /** One HockeyTech game (the season list and the score bar name things differently). */
    private fun htEvent(code: String, g: JSONObject): JSONObject? {
        val id = g.any("game_id", "ID", "id") ?: return null
        val start = isoMs(g.any("GameDateISO8601")) ?: return null
        val raw = g.any("game_status", "GameStatusStringLong", "GameStatusString").orEmpty()
        val low = raw.lowercase(Locale.ROOT)
        val statusCode = g.any("GameStatus", "status")
        val state = when {
            low.startsWith("final") || statusCode == "4" -> "post"
            low == "ppd" || low.contains("postpon") || low.contains("cancel") -> "pre"
            Regex("""\b(1st|2nd|3rd|ot|so|intermission)\b|\d+:\d{2}\s*(1st|2nd|3rd|ot)""").containsMatchIn(low) && !Regex("""\d{1,2}:\d{2}\s*(am|pm)""").containsMatchIn(low) -> "in"
            statusCode == "2" || statusCode == "3" -> "in"
            else -> "pre"
        }
        val off = low == "ppd" || low.contains("postpon") || low.contains("cancel")
        fun team(side: String, alt: String): JSONObject? {
            val tid = g.any("${side}_team", "${alt}ID") ?: return null
            val city = g.any("${side}_team_city", "${alt}City").orEmpty()
            val nick = g.any("${side}_team_nickname", "${alt}Nickname").orEmpty()
            val name = listOf(city, nick).filter { it.isNotBlank() }.joinToString(" ").ifBlank { g.any("${side}_team_name", "${alt}LongName") ?: return null }
            return JSONObject().put("id", tid).put("displayName", name).put("shortDisplayName", nick.ifBlank { name })
                .put("abbreviation", g.any("${side}_team_code", "${alt}Code") ?: name.take(3).uppercase(Locale.ROOT))
                .put("location", city.ifBlank { null })
                .put("logo", htLogo(code, tid)).put("color", colourOf(name))
        }
        val home = team("home", "Home") ?: return null
        val away = team("visiting", "Visitor") ?: return null
        val hs = g.any("home_goal_count", "HomeGoals")
        val vs = g.any("visiting_goal_count", "VisitorGoals")
        val done = state == "post"
        val hN = hs?.toIntOrNull()
        val vN = vs?.toIntOrNull()
        val type = JSONObject().put("state", state)
            .put("name", if (off) "STATUS_POSTPONED" else "")
            .put("description", if (off) "Postponed" else raw)
            .put("shortDetail", if (state == "pre") "" else raw.ifBlank { if (done) "Final" else "Live" })
        val status = JSONObject().put("type", type)
        fun comp(t: JSONObject, home: Boolean, score: String?, win: Boolean) = JSONObject().put("homeAway", if (home) "home" else "away")
            .put("team", t).put("score", score ?: "").put("winner", win)
        val competition = JSONObject().put("status", status)
            .put("competitors", JSONArray().put(comp(home, true, hs, done && hN != null && vN != null && hN > vN)).put(comp(away, false, vs, done && hN != null && vN != null && vN > hN)))
        g.any("venue_name", "venue_location")?.let { competition.put("venue", JSONObject().put("fullName", it)) }
        return JSONObject().put("id", "$code-$id").put("date", isoOut(start)).put("status", status)
            .put("name", "${away.optString("displayName")} at ${home.optString("displayName")}")
            .put("competitions", JSONArray().put(competition))
    }

    private fun hockeyTechTeams(code: String, get: (String) -> String): List<JSONObject> {
        htBar(code, get)
        val list = runCatching { keep("htteams:$code", 12 * 3_600_000L) { ht(code, "teamsbyseason", "", get)?.optJSONArray("Teamsbyseason") ?: JSONArray() } }.getOrNull() ?: return emptyList()
        return (0 until list.length()).mapNotNull { i ->
            val t = list.optJSONObject(i) ?: return@mapNotNull null
            val tid = t.any("id", "team_id") ?: return@mapNotNull null
            val city = t.any("city").orEmpty()
            val nick = t.any("nickname").orEmpty()
            val name = listOf(city, nick).filter { it.isNotBlank() }.joinToString(" ").ifBlank { t.any("name") ?: return@mapNotNull null }
            JSONObject().put("id", tid).put("displayName", name).put("shortDisplayName", nick.ifBlank { name })
                .put("abbreviation", t.any("code") ?: name.take(3).uppercase(Locale.ROOT)).put("location", city.ifBlank { null })
                .put("logo", htLogo(code, tid)).put("color", colourOf(name))
        }
    }

    // ------------------------------------------------------------------ Minor League Baseball (MLB Stats API)

    private fun milb(sportId: String, span: Pair<String, String>, get: (String) -> String, teamId: String? = null): List<JSONObject> {
        fun d(k: String) = "${k.take(4)}-${k.substring(4, 6)}-${k.substring(6, 8)}"
        val today = dayKey(System.currentTimeMillis())
        val live = today >= span.first && today <= span.second
        val url = "${MLB}schedule?sportId=$sportId&startDate=${d(span.first)}&endDate=${d(span.second)}&hydrate=team,venue,linescore,broadcasts(all)" +
            (teamId?.let { "&teamId=$it" } ?: "")
        // This URL is also reused for up to 30 minutes outside the live-score window.
        val root = runCatching { keep("milb:$url", if (live) 60_000L else 30 * 60_000L, retainMs = 30 * 60_000L) { JSONObject(get(url)) } }.getOrNull() ?: return emptyList()
        val out = ArrayList<JSONObject>()
        val dates = root.optJSONArray("dates") ?: return out
        for (i in 0 until dates.length()) {
            val games = dates.optJSONObject(i)?.optJSONArray("games") ?: continue
            for (j in 0 until games.length()) milbEvent(games.optJSONObject(j) ?: continue)?.let { out += it }
        }
        return out
    }

    private fun milbTeamJson(t: JSONObject?): JSONObject? {
        t ?: return null
        val id = t.optInt("id", 0).takeIf { it > 0 }?.toString() ?: return null
        val name = t.optString("name").ifBlank { return null }
        return JSONObject().put("id", id).put("displayName", name)
            .put("shortDisplayName", t.optString("teamName").ifBlank { name })
            .put("abbreviation", t.optString("abbreviation").ifBlank { name.take(3).uppercase(Locale.ROOT) })
            .put("location", t.optString("locationName").ifBlank { null })
            .put("logo", "https://www.mlbstatic.com/team-logos/$id.svg").put("color", colourOf(name))
    }

    private fun milbEvent(g: JSONObject): JSONObject? {
        val id = g.optLong("gamePk", 0L).takeIf { it > 0 } ?: return null
        val start = isoMs(g.optString("gameDate")) ?: return null
        val st = g.optJSONObject("status")
        val abstract = st?.optString("abstractGameState").orEmpty()
        val detailed = st?.optString("detailedState").orEmpty()
        val off = Regex("Postponed|Cancelled|Canceled|Suspended", RegexOption.IGNORE_CASE).containsMatchIn(detailed)
        val state = when {
            off -> "pre"
            abstract == "Final" -> "post"
            abstract == "Live" -> "in"
            else -> "pre"
        }
        val line = g.optJSONObject("linescore")
        val inning = line?.let { l -> listOf(l.optString("inningState").ifBlank { l.optString("inningHalf") }, l.optString("currentInningOrdinal")).filter { it.isNotBlank() }.joinToString(" ") }.orEmpty()
        val type = JSONObject().put("state", state)
            .put("name", if (off) "STATUS_POSTPONED" else "")
            .put("description", detailed)
            .put("shortDetail", when (state) { "in" -> inning.ifBlank { "Live" }; "post" -> "Final"; else -> "" })
        val status = JSONObject().put("type", type)
        val teams = g.optJSONObject("teams") ?: return null
        // Runs inning by inning, for the line score.
        val innings = line?.optJSONArray("innings")
        fun comp(side: String): JSONObject? {
            val s = teams.optJSONObject(side) ?: return null
            val t = milbTeamJson(s.optJSONObject("team")) ?: return null
            val score = if (s.has("score")) s.optInt("score").toString() else ""
            val c = JSONObject().put("homeAway", side).put("team", t).put("score", score).put("winner", s.optBoolean("isWinner", false))
            if (innings != null && innings.length() > 0 && state != "pre") {
                c.put("linescores", JSONArray((0 until innings.length()).map { i ->
                    val r = innings.optJSONObject(i)?.optJSONObject(side)?.opt("runs")
                    JSONObject().put("displayValue", r?.toString() ?: "-")
                }))
            }
            return c
        }
        val home = comp("home") ?: return null
        val away = comp("away") ?: return null
        val competition = JSONObject().put("status", status).put("competitors", JSONArray().put(home).put(away))
        // TV (and streaming) it's on.
        val tv = g.objs("broadcasts").filter { it.optString("type").equals("TV", true) || it.optString("type").isBlank() }
            .map { it.optString("name") }.filter { it.isNotBlank() }.distinct()
        if (tv.isNotEmpty()) competition.put("broadcasts", JSONArray().put(JSONObject().put("names", JSONArray(tv))))
        g.optJSONObject("venue")?.optString("name")?.takeIf { it.isNotBlank() }?.let { competition.put("venue", JSONObject().put("fullName", it)) }
        return JSONObject().put("id", "milb-$id").put("date", isoOut(start)).put("status", status)
            .put("name", "${away.optJSONObject("team")?.optString("displayName")} at ${home.optJSONObject("team")?.optString("displayName")}")
            .put("competitions", JSONArray().put(competition))
    }

    private fun milbTeams(sportId: String, get: (String) -> String): List<JSONObject> {
        val root = runCatching { keep("milbteams:$sportId", 12 * 3_600_000L) { JSONObject(get("${MLB}teams?sportId=$sportId")) } }.getOrNull() ?: return emptyList()
        val a = root.optJSONArray("teams") ?: return emptyList()
        return (0 until a.length()).mapNotNull { milbTeamJson(a.optJSONObject(it)) }
    }

    // ------------------------------------------------------------------ game pages and tables

    /** A game's details in the shape of ESPN's game summary (scoring, team stats, stars, officials). */
    fun summary(path: String, eventId: String, get: (String) -> String): JSONObject = when {
        path.startsWith("hockeytech/") -> htSummary(path.removePrefix("hockeytech/"), eventId, get)
        path.startsWith("milb/") -> milbSummary(eventId, get)
        else -> JSONObject(get("${ESPN}$path/summary?event=$eventId"))
    }

    /** A league's table in the shape of ESPN's standings, or null when the league has none. */
    fun standings(path: String, get: (String) -> String): String? = when {
        path.startsWith("hockeytech/") -> htStandings(path.removePrefix("hockeytech/"), get)
        path.startsWith("milb/") -> milbStandings(path.removePrefix("milb/"), get)
        else -> null
    }

    /** "(...)" or "callback(...)" around JSON (some HockeyTech views): just the JSON. */
    private fun unwrap(raw: String): String {
        val t = raw.trim()
        if (t.startsWith("{") || t.startsWith("[")) return t
        val open = t.indexOf('(')
        val close = t.lastIndexOf(')')
        return if (open >= 0 && close > open) t.substring(open + 1, close).trim() else t
    }

    private fun stat(name: String, label: String, value: Any?): JSONObject? {
        val v = value?.toString()?.takeIf { it.isNotBlank() && it != "null" } ?: return null
        return JSONObject().put("name", name).put("label", label).put("displayName", label).put("displayValue", v)
    }

    private fun boxTeam(homeAway: String, teamId: String, stats: List<JSONObject?>) = JSONObject()
        .put("homeAway", homeAway).put("team", JSONObject().put("id", teamId))
        .put("statistics", JSONArray(stats.filterNotNull()))

    private fun leaderGroup(teamId: String, cats: List<Triple<String, String, String>>) = JSONObject()
        .put("team", JSONObject().put("id", teamId))
        .put("leaders", JSONArray(cats.map { (cat, name, line) ->
            JSONObject().put("displayName", cat).put("leaders", JSONArray().put(
                JSONObject().put("displayValue", line).put("athlete", JSONObject().put("displayName", name))
            ))
        }))

    private fun JSONObject.objs(name: String): List<JSONObject> {
        val a = optJSONArray(name) ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
    }

    // ---- HockeyTech

    private const val HT_BASE = "https://lscluster.hockeytech.com/feed/index.php?"
    /** HockeyTech's league numbers (its standings want one). */
    private val HT_LEAGUE_IDS = mapOf("ahl" to "4", "pwhl" to "1", "ohl" to "1", "whl" to "7", "lhjmq" to "6")

    /** The current regular season's number (kept half a day). */
    private fun htSeason(code: String, get: (String) -> String): String? = runCatching {
        keep("htseason:$code", 12 * 3_600_000L) {
            val list = ht(code, "seasons", "", get)?.optJSONArray("Seasons") ?: JSONArray()
            val today = java.time.LocalDate.now().toString()
            val rows = (0 until list.length()).mapNotNull { list.optJSONObject(it) }
            val regular = rows.filter { it.optString("playoff") != "1" && it.optString("career") != "0" }
            (regular.firstOrNull { it.optString("start_date") <= today } ?: regular.firstOrNull() ?: rows.firstOrNull())
                ?.optString("season_id").orEmpty()
        }.ifBlank { null }
    }.getOrNull()

    private fun htName(o: JSONObject?): String? {
        o ?: return null
        val n = listOf(o.optString("first_name"), o.optString("last_name")).filter { it.isNotBlank() && it != "null" }.joinToString(" ")
        return n.ifBlank { null }
    }

    private fun htSummary(code: String, eventId: String, get: (String) -> String): JSONObject {
        val key = HOCKEYTECH_KEYS[code] ?: throw java.io.IOException("no key")
        val gameId = eventId.removePrefix("$code-")
        val raw = get("${HT_BASE}feed=gc&tab=gamesummary&game_id=$gameId&key=$key&client_code=$code&lang_code=en&fmt=json")
        val root = JSONObject(unwrap(raw))
        val gs = root.optJSONObject("GC")?.optJSONObject("Gamesummary") ?: root.optJSONObject("GC") ?: root
        val home = gs.optJSONObject("home") ?: JSONObject()
        val vis = gs.optJSONObject("visitor") ?: JSONObject()
        val homeId = home.optString("id").ifBlank { home.optString("team_id") }
        val visId = vis.optString("id").ifBlank { vis.optString("team_id") }
        val homeCode = home.optString("code").ifBlank { home.optString("team_code") }
        val visCode = vis.optString("code").ifBlank { vis.optString("team_code") }
        val out = JSONObject().put(SportsMatchIncidents.SOURCE_FIELD, MatchIncidentSource.HOCKEYTECH.name)

        // Goals, in order, with the score after each.
        var hs = 0
        var vs = 0
        val goals = gs.objs("goals").sortedWith(compareBy({ it.optString("period_id").toIntOrNull() ?: 0 }, { g ->
            g.optString("time").split(':').let { (it.getOrNull(0)?.toIntOrNull() ?: 0) * 60 + (it.getOrNull(1)?.toIntOrNull() ?: 0) }
        }))
        val plays = JSONArray()
        for (g in goals) {
            val isHome = g.optString("home") == "1" || g.optString("team_id") == homeId
            if (isHome) hs++ else vs++
            val scorer = htName(g.optJSONObject("goal_scorer")) ?: "Goal"
            val assists = listOfNotNull(htName(g.optJSONObject("assist1_player")), htName(g.optJSONObject("assist2_player")))
            val tags = listOfNotNull(
                "PP".takeIf { g.optString("power_play") == "1" }, "SH".takeIf { g.optString("short_handed") == "1" },
                "EN".takeIf { g.optString("empty_net") == "1" }, "PS".takeIf { g.optString("penalty_shot") == "1" }
            )
            val text = scorer + (if (assists.isNotEmpty()) " (" + assists.joinToString(", ") + ")" else " (unassisted)") +
                (if (tags.isNotEmpty()) " · " + tags.joinToString(" ") else "")
            val play = JSONObject()
                .put("period", JSONObject().put("number", g.optString("period_id").toIntOrNull() ?: 0))
                .put("clock", JSONObject().put("displayValue", g.optString("time")))
                .put("team", JSONObject().put("abbreviation", g.optJSONObject("goal_scorer")?.optString("team_code")?.takeIf { it.isNotBlank() && it != "null" } ?: if (isHome) homeCode else visCode))
                .put("text", text).put("awayScore", vs).put("homeScore", hs)
            if (assists.isEmpty()) play.put("unassisted", true)
            plays.put(play)
        }
        out.put("scoringPlays", plays)

        // Team stats.
        fun side(o: String, h: Boolean): Any? = gs.optJSONObject(o)?.opt(if (h) "home" else "visitor")
        fun teamStats(h: Boolean): List<JSONObject?> {
            val fo = gs.optJSONObject("totalFaceoffs")?.optJSONObject(if (h) "home" else "visitor")
            val foPct = fo?.let { f -> val att = f.optInt("att"); if (att > 0) "${Math.round(f.optInt("won") * 100.0 / att)}%" else null }
            val ppg = side("powerPlayGoals", h)
            val ppc = side("powerPlayCount", h)
            return listOf(
                stat("shotsTotal", "Shots", side("totalShots", h)),
                stat("powerPlayGoals", "Power Play", if (ppg != null && ppc != null) "$ppg/$ppc" else ppg),
                stat("hits", "Hits", side("totalHits", h)),
                stat("faceoffPercent", "Faceoffs Won", foPct),
                stat("penaltyMinutes", "Penalty Minutes", side("pimTotal", h))
            )
        }
        if (homeId.isNotBlank() && visId.isNotBlank()) {
            out.put("boxscore", JSONObject().put("teams", JSONArray().put(boxTeam("away", visId, teamStats(false))).put(boxTeam("home", homeId, teamStats(true)))))
        }

        // The three stars, with their game.
        val lineup = HashMap<String, JSONObject>()
        for (side in listOf("home_team_lineup", "visitor_team_lineup")) {
            gs.optJSONObject(side)?.let { l -> (l.objs("players") + l.objs("goalies")).forEach { p -> lineup[p.optString("player_id")] = p } }
        }
        val stars = gs.objs("threeStars").ifEmpty { gs.objs("mvps") }
        if (stars.isNotEmpty()) {
            val labels = listOf("1ST STAR", "2ND STAR", "3RD STAR")
            val byTeam = LinkedHashMap<String, MutableList<Triple<String, String, String>>>()
            stars.take(3).forEachIndexed { i, st ->
                val name = htName(st) ?: return@forEachIndexed
                val p = lineup[st.optString("player_id")]
                val line = when {
                    p == null -> ""
                    p.has("saves") -> "${p.optInt("saves")} saves"
                    else -> listOfNotNull(p.optInt("goals").takeIf { it > 0 }?.let { "$it G" }, p.optInt("assists").takeIf { it > 0 }?.let { "$it A" }).joinToString(", ")
                }
                val team = if (st.optString("home") == "1") homeId else visId
                byTeam.getOrPut(team) { ArrayList() } += Triple(labels[i], name, line)
            }
            out.put("leaders", JSONArray(byTeam.map { (t, cats) -> leaderGroup(t, cats) }))
        }

        // Line-ups (the starters).
        val rosters = JSONArray()
        for ((side, teamId) in listOf("visitor_team_lineup" to visId, "home_team_lineup" to homeId)) {
            val l = gs.optJSONObject(side) ?: continue
            val players = (l.objs("goalies") + l.objs("players")).map { p ->
                JSONObject().put("starter", p.optString("start") == "1").put("jersey", p.optString("jersey_number"))
                    .put("athlete", JSONObject().put("displayName", htName(p) ?: ""))
            }
            rosters.put(JSONObject().put("team", JSONObject().put("id", teamId)).put("roster", JSONArray(players)))
        }
        if (rosters.length() > 0) out.put("rosters", rosters)

        // Where, how many, who refereed.
        val venueParts = gs.optString("venue").split('|').map { it.trim() }.filter { it.isNotEmpty() }
        val gi = JSONObject()
        venueParts.firstOrNull()?.let { v ->
            gi.put("venue", JSONObject().put("fullName", v).put("address", JSONObject().put("city", venueParts.getOrNull(1) ?: "")))
        }
        gs.optJSONObject("meta")?.optString("attendance")?.toIntOrNull()?.takeIf { it > 0 }?.let { gi.put("attendance", it) }
        gs.optString("referee1").takeIf { it.isNotBlank() && it != "null" }?.let { r ->
            gi.put("officials", JSONArray().put(JSONObject().put("displayName", r.replace(Regex("""\s*\(\d+\)$"""), ""))
                .put("position", JSONObject().put("name", "Referee"))))
        }
        if (gi.length() > 0) out.put("gameInfo", gi)
        return out
    }

    private fun htStandings(code: String, get: (String) -> String): String? {
        val key = HOCKEYTECH_KEYS[code] ?: return null
        val season = htSeason(code, get) ?: return null
        val raw = runCatching {
            keep("htstand:$code", 30 * 60_000L) {
                get("${HT_BASE}feed=statviewfeed&view=teams&groupTeamsBy=division&context=overall&site_id=0&season=$season&special=false" +
                    "&key=$key&client_code=$code&league_id=${HT_LEAGUE_IDS[code].orEmpty()}&division=-1&sort=points&lang=en")
            }
        }.getOrNull() ?: return null
        val text = unwrap(raw)
        val top: JSONArray = if (text.startsWith("[")) JSONArray(text) else JSONObject(text).optJSONArray("sections") ?: return null
        // Sections, sometimes inside an outer one.
        val blocks = ArrayList<JSONObject>()
        for (i in 0 until top.length()) {
            val sec = top.optJSONObject(i) ?: continue
            val inner = sec.optJSONArray("sections")
            if (inner != null && inner.length() > 0) for (j in 0 until inner.length()) inner.optJSONObject(j)?.let { blocks += it } else blocks += sec
        }
        val children = JSONArray()
        for (b in blocks) {
            val entries = JSONArray()
            for (d in b.objs("data")) {
                val row = d.optJSONObject("row") ?: continue
                val prop = d.optJSONObject("prop")
                val tid = prop?.optJSONObject("name")?.optString("teamLink")?.takeIf { it.isNotBlank() }
                    ?: prop?.optJSONObject("team_code")?.optString("teamLink")?.takeIf { it.isNotBlank() } ?: continue
                var name = row.optString("name").ifBlank { row.optString("team_name") }
                // "x - Montréal Victoire": the letter says they've clinched.
                val clinch = Regex("""^([a-z*]{1,2})\s*-\s+""").find(name)?.groupValues?.get(1)
                if (clinch != null) name = name.substringAfter("- ").trim()
                val abbr = row.optString("team_code").substringAfter("- ").trim().ifBlank { name.take(3).uppercase(Locale.ROOT) }
                fun n(k: String) = row.optString(k).toIntOrNull()
                val wins = n("wins") ?: listOfNotNull(n("regulation_wins"), n("non_reg_wins")).takeIf { it.isNotEmpty() }?.sum()
                val otl = listOfNotNull(n("ot_losses"), n("shootout_losses")).takeIf { it.isNotEmpty() }?.sum() ?: n("non_reg_losses")
                val stats = listOfNotNull(
                    n("games_played")?.let { JSONObject().put("name", "gamesPlayed").put("displayValue", "$it").put("value", it) },
                    wins?.let { JSONObject().put("name", "wins").put("displayValue", "$it").put("value", it) },
                    n("losses")?.let { JSONObject().put("name", "losses").put("displayValue", "$it").put("value", it) },
                    otl?.let { JSONObject().put("name", "otLosses").put("displayValue", "$it").put("value", it) },
                    n("points")?.let { JSONObject().put("name", "points").put("displayValue", "$it").put("value", it) },
                    row.optString("streak").takeIf { it.isNotBlank() && it != "null" }?.let { JSONObject().put("name", "streak").put("displayValue", it) },
                    (row.optString("rank").toIntOrNull() ?: row.optString("overall_rank").toIntOrNull())?.let { JSONObject().put("name", "rank").put("value", it) },
                    clinch?.let { JSONObject().put("name", "clincher").put("displayValue", it) }
                )
                entries.put(JSONObject()
                    .put("team", JSONObject().put("id", tid).put("displayName", name).put("shortDisplayName", name).put("abbreviation", abbr)
                        .put("logos", JSONArray().put(JSONObject().put("href", htLogo(code, tid)))))
                    .put("stats", JSONArray(stats)))
            }
            if (entries.length() == 0) continue
            children.put(JSONObject().put("name", b.optString("title").ifBlank { code.uppercase(Locale.ROOT) })
                .put("standings", JSONObject().put("entries", entries)))
        }
        if (children.length() == 0) return null
        return JSONObject().put("children", children).toString()
    }

    // ---- Minor League Baseball

    private fun milbSummary(eventId: String, get: (String) -> String): JSONObject {
        val pk = eventId.removePrefix("milb-")
        val box = JSONObject(get("${MLB}game/$pk/boxscore"))
        val pbp = runCatching { JSONObject(get("${MLB}game/$pk/playByPlay")) }.getOrNull()
        val out = JSONObject().put(SportsMatchIncidents.SOURCE_FIELD, MatchIncidentSource.MILB.name)
        val teams = box.optJSONObject("teams") ?: JSONObject()
        val home = teams.optJSONObject("home") ?: JSONObject()
        val away = teams.optJSONObject("away") ?: JSONObject()
        val homeId = home.optJSONObject("team")?.optInt("id")?.toString().orEmpty()
        val awayId = away.optJSONObject("team")?.optInt("id")?.toString().orEmpty()
        fun abbr(t: JSONObject) = t.optJSONObject("team")?.let { it.optString("abbreviation").ifBlank { it.optString("teamName") } }.orEmpty()

        // Scoring plays: "Top 5th · Smith doubles, Jones scores."
        val plays = JSONArray()
        if (pbp != null) {
            val all = pbp.optJSONArray("allPlays") ?: JSONArray()
            val idx = pbp.optJSONArray("scoringPlays") ?: JSONArray()
            for (i in 0 until idx.length()) {
                val p = all.optJSONObject(idx.optInt(i)) ?: continue
                val about = p.optJSONObject("about") ?: continue
                val result = p.optJSONObject("result") ?: continue
                val top = about.optString("halfInning") == "top"
                val inning = about.optInt("inning")
                val ord = when { inning % 100 in 11..13 -> "${inning}th"; inning % 10 == 1 -> "${inning}st"; inning % 10 == 2 -> "${inning}nd"; inning % 10 == 3 -> "${inning}rd"; else -> "${inning}th" }
                plays.put(JSONObject()
                    .put("clock", JSONObject().put("displayValue", (if (top) "Top " else "Bot ") + ord))
                    .put("team", JSONObject().put("abbreviation", if (top) abbr(away) else abbr(home)))
                    .put("text", result.optString("description"))
                    .put("awayScore", result.opt("awayScore")).put("homeScore", result.opt("homeScore")))
            }
        }
        out.put("scoringPlays", plays)

        // Team stats.
        fun teamStats(t: JSONObject): List<JSONObject?> {
            val ts = t.optJSONObject("teamStats") ?: return emptyList()
            val bat = ts.optJSONObject("batting") ?: JSONObject()
            val fld = ts.optJSONObject("fielding") ?: JSONObject()
            return listOf(
                stat("hits", "Hits", bat.opt("hits")), stat("runs", "Runs", bat.opt("runs")),
                stat("errors", "Errors", fld.opt("errors")), stat("homeRuns", "Home Runs", bat.opt("homeRuns")),
                stat("strikeouts", "Strikeouts", bat.opt("strikeOuts")), stat("walks", "Walks", bat.opt("baseOnBalls")),
                stat("leftOnBase", "Left on Base", bat.opt("leftOnBase"))
            )
        }
        out.put("boxscore", JSONObject().put("teams", JSONArray().put(boxTeam("away", awayId, teamStats(away))).put(boxTeam("home", homeId, teamStats(home)))))

        // Each team's best hitter and its pitcher who went longest.
        fun leaders(t: JSONObject, teamId: String): JSONObject? {
            val players = t.optJSONObject("players") ?: return null
            var bestBat: Triple<String, String, Int>? = null
            var bestPitch: Triple<String, String, Double>? = null
            for (k in players.keys()) {
                val pl = players.optJSONObject(k) ?: continue
                val name = pl.optJSONObject("person")?.optString("fullName").orEmpty()
                if (name.isBlank()) continue
                val st = pl.optJSONObject("stats") ?: continue
                st.optJSONObject("batting")?.let { b ->
                    val ab = b.optInt("atBats"); val h = b.optInt("hits"); val hr = b.optInt("homeRuns"); val rbi = b.optInt("rbi")
                    if (ab > 0 || h > 0) {
                        val score = h * 3 + hr * 4 + rbi * 2
                        val line = listOfNotNull("$h-$ab", hr.takeIf { it > 0 }?.let { if (it == 1) "HR" else "$it HR" }, rbi.takeIf { it > 0 }?.let { "$it RBI" }).joinToString(", ")
                        if (bestBat == null || score > bestBat!!.third) bestBat = Triple(name, line, score)
                    }
                }
                st.optJSONObject("pitching")?.let { pi ->
                    val ip = pi.optString("inningsPitched").toDoubleOrNull() ?: return@let
                    if (ip <= 0) return@let
                    val line = "${pi.optString("inningsPitched")} IP, ${pi.optInt("strikeOuts")} K, ${pi.optInt("earnedRuns")} ER"
                    if (bestPitch == null || ip > bestPitch!!.third) bestPitch = Triple(name, line, ip)
                }
            }
            val cats = listOfNotNull(bestBat?.let { Triple("BATTING", it.first, it.second) }, bestPitch?.let { Triple("PITCHING", it.first, it.second) })
            return if (cats.isEmpty()) null else leaderGroup(teamId, cats)
        }
        val lead = JSONArray()
        leaders(away, awayId)?.let { lead.put(it) }
        leaders(home, homeId)?.let { lead.put(it) }
        if (lead.length() > 0) out.put("leaders", lead)

        // Attendance, weather, the plate umpire.
        val gi = JSONObject()
        for (inf in box.objs("info")) {
            val label = inf.optString("label")
            val value = inf.optString("value").trim().trimEnd('.')
            when {
                label.startsWith("Att") -> value.filter { it.isDigit() }.toIntOrNull()?.let { gi.put("attendance", it) }
                label.startsWith("Weather") -> gi.put("weather", JSONObject().put("displayValue", value))
                label.startsWith("Venue") -> gi.put("venue", JSONObject().put("fullName", value))
            }
        }
        box.objs("officials").firstOrNull { it.optString("officialType").contains("Plate", true) }?.let { o ->
            o.optJSONObject("official")?.optString("fullName")?.takeIf { it.isNotBlank() }?.let { name ->
                gi.put("officials", JSONArray().put(JSONObject().put("displayName", name).put("position", JSONObject().put("name", "Referee"))))
            }
        }
        if (gi.length() > 0) out.put("gameInfo", gi)
        return out
    }

    private fun milbStandings(sportId: String, get: (String) -> String): String? {
        val now = java.time.LocalDate.now()
        val season = if (now.monthValue < 3) now.year - 1 else now.year
        val leagues = runCatching { keep("milbleagues:$sportId:$season", 12 * 3_600_000L) { JSONObject(get("${MLB}leagues?sportId=$sportId&season=$season")) } }.getOrNull()
            ?.objs("leagues").orEmpty()
        if (leagues.isEmpty()) return null
        val leagueNames = leagues.associate { it.optInt("id").toString() to it.optString("name") }
        val divisions = runCatching { keep("milbdivs:$sportId:$season", 12 * 3_600_000L) { JSONObject(get("${MLB}divisions?sportId=$sportId&season=$season")) } }.getOrNull()
            ?.objs("divisions").orEmpty().associate { it.optInt("id").toString() to it.optString("name") }
        val raw = runCatching {
            keep("milbstand:$sportId:$season", 30 * 60_000L) {
                JSONObject(get("${MLB}standings?leagueId=${leagueNames.keys.joinToString(",")}&season=$season&standingsTypes=regularSeason&hydrate=team"))
            }
        }.getOrNull() ?: return null
        val children = JSONArray()
        for (rec in raw.objs("records")) {
            val divId = rec.optJSONObject("division")?.optInt("id")?.toString()
            val lgId = rec.optJSONObject("league")?.optInt("id")?.toString()
            val name = divId?.let { divisions[it] }?.takeIf { it.isNotBlank() } ?: lgId?.let { leagueNames[it] } ?: "Standings"
            val entries = JSONArray()
            for (tr in rec.objs("teamRecords")) {
                val t = milbTeamJson(tr.optJSONObject("team")) ?: continue
                t.put("logos", JSONArray().put(JSONObject().put("href", t.optString("logo"))))
                fun s(n: String, v: Any?) = v?.toString()?.takeIf { it.isNotBlank() && it != "null" }?.let { JSONObject().put("name", n).put("displayValue", it).put("value", it.toDoubleOrNull() ?: 0.0) }
                val stats = listOfNotNull(
                    s("wins", tr.opt("wins")), s("losses", tr.opt("losses")),
                    s("winPercent", tr.optString("winningPercentage")), s("gamesBehind", tr.optString("gamesBack")),
                    s("streak", tr.optJSONObject("streak")?.optString("streakCode")),
                    s("rank", tr.optString("divisionRank").ifBlank { tr.optString("leagueRank") })
                )
                entries.put(JSONObject().put("team", t).put("stats", JSONArray(stats)))
            }
            if (entries.length() > 0) children.put(JSONObject().put("name", name).put("standings", JSONObject().put("entries", entries)))
        }
        if (children.length() == 0) return null
        return JSONObject().put("children", children).toString()
    }
}
