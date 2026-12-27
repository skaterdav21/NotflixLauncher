package com.nuvio.tv.livetv.sports

import org.json.JSONObject
import java.util.Calendar
import com.nuvio.tv.R

/** The schedule file's league keys -> our leagues. */
internal fun SportsFeeds.Companion.wrestlingLeague(key: String?): String = when (key) {
    "wwe" -> "guide/wwe"
    "aew" -> "guide/aew"
    "boxing" -> "guide/boxing"
    else -> "guide/wrestling"
}
/**
 * The wrestling schedule, by league id. League logos in it (addresses only, on
 * TheSportsDB's image server) go to [leagueLogos]. Shows already over are marked ended;
 * ones on now count as live until about two hours after their start.
 */
internal fun SportsFeeds.Companion.parseWrestling(raw: String, now: Long = System.currentTimeMillis()): Map<String, List<SportsEvent>> {
    val root = JSONObject(raw)
    root.optJSONArray("leagues")?.let { arr ->
        for (i in 0 until arr.length()) {
            val l = arr.optJSONObject(i) ?: continue
            val lid = wrestlingLeague(l.str("key"))
            l.optJSONArray("brands")?.let { b ->
                for (j in 0 until b.length()) {
                    val br = b.optJSONObject(j) ?: continue
                    val word = br.str("word")?.let { SportsCatalog.norm(it).trim() }?.takeIf { it.isNotEmpty() } ?: continue
                    val url = br.str("badge")?.takeIf { it.startsWith("https://") } ?: continue
                    brandLogos["$lid|$word"] = url
                }
            }
            val badge = l.str("badge")?.takeIf { it.startsWith("https://") } ?: continue
            leagueLogos[lid] = badge
        }
    }
    val out = HashMap<String, MutableList<SportsEvent>>()
    val arr = root.optJSONArray("events") ?: return out
    for (i in 0 until arr.length()) {
        val e = arr.optJSONObject(i) ?: continue
        // "NXT - October 20th 2026" -> "NXT" (the card shows the date).
        val name = e.str("name")?.let { withoutAirDate(it) } ?: continue
        val leagueId = wrestlingLeague(e.str("league"))
        val league = SportsCatalog.league(leagueId)
        val hasTime = e.optBoolean("hasTime", true)
        // A date only: that day on the TV's own calendar (not midnight in London).
        val start = if (hasTime) parseIso(e.str("start")) ?: continue else {
            val p = e.str("start")?.take(10)?.split('-')?.mapNotNull { it.toIntOrNull() }.orEmpty()
            if (p.size != 3) continue
            Calendar.getInstance().apply { clear(); set(p[0], p[1] - 1, p[2], 0, 0, 0) }.timeInMillis
        }
        val end = start + (league?.minutes ?: 120) * 60_000L
        out.getOrPut(leagueId) { ArrayList() } += SportsEvent(
            id = "tsdb:" + (e.str("id") ?: "$leagueId:$name:$start"),
            leagueId = leagueId,
            startMs = start,
            hasTime = hasTime,
            state = when {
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
            about = e.str("about")
        )
    }
    return out
}
