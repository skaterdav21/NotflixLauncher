package com.nuvio.tv.alerts

import com.nuvio.tv.livetv.sports.GameState
import com.nuvio.tv.livetv.sports.LeagueKind
import com.nuvio.tv.livetv.sports.SportsCatalog
import com.nuvio.tv.livetv.sports.SportsEvent
import com.nuvio.tv.livetv.sports.SportsFollows
import org.json.JSONObject

/** A game notifications follow while Nuvio is closed, with its score when last looked at. */
data class WatchedGame(
    val id: String,
    val leagueId: String,
    val startMs: Long,
    val title: String,
    /** Score alerts are for it: a team followed plays, or the game itself was picked. */
    val scores: Boolean,
    /** A team followed plays (or it's an event of a series followed): a reminder before it starts. */
    val remind: Boolean,
    /** Each team's id and score when last looked at; empty before the first look. */
    val seen: Map<String, String> = emptyMap(),
    val finished: Boolean = false
) {
    /** Finished, or so long after the start that it must be (postponed, or its feed stopped). */
    fun over(now: Long): Boolean =
        finished || now > startMs + (SportsCatalog.league(leagueId)?.minutes ?: 120) * 2 * 60_000L + 60 * 60_000L

    fun toJson(): JSONObject = JSONObject().put("id", id).put("league", leagueId).put("start", startMs).put("title", title)
        .put("scores", scores).put("remind", remind).put("finished", finished)
        .put("seen", JSONObject().apply { seen.forEach { (team, score) -> put(team, score) } })

    companion object {
        fun fromJson(o: JSONObject): WatchedGame {
            val seen = o.optJSONObject("seen")
            return WatchedGame(
                o.getString("id"), o.optString("league"), o.getLong("start"), o.optString("title"), o.optBoolean("scores"), o.optBoolean("remind"),
                seen?.keys()?.asSequence()?.associateWith { seen.optString(it) }.orEmpty(), o.optBoolean("finished")
            )
        }
    }
}

/** Something to tell about a game: who scored, or null for the final score. */
data class ScoreNews(val game: SportsEvent, val team: String?)

internal object AlertScores {
    /** The games among [events] to follow: of the teams in [follows], single events of a series followed, and games picked for score alerts. */
    fun watched(events: List<SportsEvent>, follows: SportsFollows, old: List<WatchedGame>): List<WatchedGame> {
        val picked = follows.alertGames.mapTo(HashSet()) { it.eventId }
        val before = old.associateBy { it.id }
        return events.filter { it.hasTime && it.state != GameState.OFF }.mapNotNull { ev ->
            val team = ev.sides.any { follows.followsTeam(ev.leagueId, it.team.id) }
            val event = (ev.leagueId in follows.leagues || ev.leagueId in follows.pins) && SportsCatalog.league(ev.leagueId)?.kind == LeagueKind.EVENT
            if (!team && !event && ev.id !in picked) return@mapNotNull null
            val last = before[ev.id]
            WatchedGame(
                ev.id, ev.leagueId, ev.startMs, ev.title, scores = team || ev.id in picked, remind = team || event,
                seen = last?.seen.orEmpty(), finished = last?.finished ?: (ev.state == GameState.POST)
            )
        }.distinctBy { it.id }
    }

    /** [game] as [ev] now has it. */
    fun after(game: WatchedGame, ev: SportsEvent): WatchedGame = when {
        ev.state == GameState.OFF -> game.copy(finished = true)
        // About to start: nil-nil, so a goal before the next look still counts.
        ev.state == GameState.PRE -> game.copy(seen = ev.sides.associate { it.team.id to "0" }, startMs = ev.startMs)
        ev.hasScore -> game.copy(seen = ev.sides.associate { it.team.id to it.score.orEmpty() }, finished = ev.state == GameState.POST)
        else -> game.copy(finished = ev.state == GameState.POST)
    }

    /**
     * What happened in [ev] since [game] was last looked at. Goals and scores are told only where they are rare; a sport
     * that scores all the time (basketball) tells just how it ended. The first look at a game already on tells nothing.
     */
    fun news(game: WatchedGame, ev: SportsEvent, follows: SportsFollows): ScoreNews? {
        if (!game.scores || game.finished || !ev.hasScore) return null
        if (ev.state == GameState.POST) return ScoreNews(ev, null)
        if (ev.state != GameState.LIVE || SportsCatalog.league(ev.leagueId)?.sport?.fewScores != true) return null
        val picked = follows.alertGames.any { it.eventId == ev.id }
        val scorer = ev.sides.firstOrNull { side ->
            val was = game.seen[side.team.id]?.toDoubleOrNull()
            val now = side.score?.toDoubleOrNull()
            was != null && now != null && now > was && (picked || follows.followsTeam(ev.leagueId, side.team.id))
        }
        return scorer?.let { ScoreNews(ev, it.team.name) }
    }

    /** "Lions 14 – 7 Bears", in the order the sport writes its teams. */
    fun line(ev: SportsEvent): String {
        val homeFirst = SportsCatalog.league(ev.leagueId)?.sport?.homeFirst == true
        val (a, b) = if (homeFirst) ev.home to ev.away else ev.away to ev.home
        if (a == null || b == null) return ev.title
        return "${a.team.name} ${a.score} – ${b.score} ${b.team.name}"
    }
}
