package com.nuvio.tv.livetv.sports

import com.nuvio.tv.livetv.model.LiveTvLoadReport
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.ALERT_GAME_KEEP
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.DAY
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.FIRST_ROUND_AFTER_HOME
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.FIRST_ROUND_FALLBACK
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.MINUTE
import com.nuvio.tv.livetv.sports.SportsRepository.Companion.SAFETY_ROUND

/**
 * The first scores round (network) waits, so it doesn't land while Home is loading: until
 * the Sports page opens, a followed team is playing with Scoring Alerts on, or Home has been
 * up for a while (or the app has been, when it opened straight on Live TV). The saved scores
 * show meanwhile.
 */
internal suspend fun SportsRepository.awaitFirstRound() {
    val t0 = System.currentTimeMillis()
    while (viewers.value == 0 && !followedGameOn() &&
        !com.nuvio.tv.livetv.startup.AppSettled.settledFor(FIRST_ROUND_AFTER_HOME, FIRST_ROUND_FALLBACK)
    ) {
        withTimeoutOrNull(1_000) { viewers.first { it > 0 } }
    }
    LiveTvLoadReport.add("Sports: first update ${(System.currentTimeMillis() - t0) / 1000} s after the saved scores")
}
/** A followed team's game on now (by the clock, from the saved scores), with Scoring Alerts on. */
internal fun SportsRepository.followedGameOn(): Boolean {
    val f = follows.value
    val alerts = settings.value.scoringAlerts && f.teams.isNotEmpty()
    val picked = f.alertGames.mapTo(HashSet()) { it.eventId }
    if (!alerts && picked.isEmpty()) return false
    val now = System.currentTimeMillis()
    return (leagueData.value.values + weekData.value.values).any { d ->
        d.events.any { ev ->
            ev.hasTime && ev.state != GameState.POST && now >= ev.startMs - 5 * MINUTE && now < endEstimate(ev) &&
                (ev.id in picked || (alerts && ev.sides.any { f.followsTeam(ev.leagueId, it.team.id) }))
        }
    }
}
/** What the page shows decides which leagues are kept fresh every half minute (see [updateOnce]). */
fun SportsRepository.setViewScope(all: Boolean) {
    if (viewAll == all) return
    viewAll = all
    kick.value++
}
/** The Sports page (or a game) is on screen: keep scores fresh. */
fun SportsRepository.setViewing(on: Boolean) {
    if (!on && viewers.value <= 1) viewAll = false
    viewers.update { (it + if (on) 1 else -1).coerceAtLeast(0) }
    if (on) {
        liveRepo.ensureLoaded(updateCheckDelayMs = 20_000)
        kick.value++
        // Nothing matched yet (or not for a while): do it now, don't wait for the next round.
        // (or one was put off while the app was away / video was playing, or the last one is
        // hours old).
        if (_matches.value.isEmpty() || matchMissed || System.currentTimeMillis() - lastMatchAt > SAFETY_ROUND) kickMatch("Sports page opened")
    }
}
fun SportsRepository.setForeground(on: Boolean) {
    foreground.value = on
    if (on) {
        kick.value++
        // Something changed while the app was away: find channels for it now.
        if (matchMissed) kickMatch("app back in front")
    }
}
/** Update now (the page's refresh, a day picked). */
fun SportsRepository.refreshNow() {
    forceAll = true
    forceExtras = true
    kick.value++
}
/** Every built-in league ESPN has data for, region and follows aside: the fetch scope. */
fun SportsRepository.allEspnLeagues(): List<League> = SportsCatalog.leagues.filter { it.espnPath != null }
/**
 * Leagues you follow something in: your teams' leagues and the other competitions they play
 * in (cups, European games, a country's qualifiers), whole leagues, and top-bar leagues.
 */
fun SportsRepository.followedLeagueIds(f: SportsFollows = follows.value): Set<String> {
    val out = LinkedHashSet<String>()
    f.teams.forEach { t -> out += t.leagueId; out += SportsCatalog.relatedLeagues(t.leagueId) }
    out += f.leagues
    out += f.pins
    return out
}
internal fun SportsRepository.isMine(l: League, f: SportsFollows) = l.id in followedLeagueIds(f) || l.id in alertLeagueIds(f)
/** Leagues of single games with score alerts on that haven't long finished (kept as up to date as your teams'). */
internal fun SportsRepository.alertLeagueIds(f: SportsFollows): Set<String> {
    if (f.alertGames.isEmpty()) return emptySet()
    val since = System.currentTimeMillis() - ALERT_GAME_KEEP
    return f.alertGames.filter { it.startMs > since }.mapTo(HashSet()) { it.leagueId }
}

// ------------------------------------------------------------------ updates
internal fun SportsRepository.scoresWatched(now: Long): Boolean {
    if (viewers.value > 0 || followedGameOn() || SportsLive.pins.value.isNotEmpty()) return true
    val required = requiredDuringPlayback()
    if (required.isEmpty()) return false
    for (map in listOf(leagueData.value, weekData.value)) {
        for (id in required) {
            val events = map[id]?.events ?: continue
            if (events.any { ev ->
                    ev.state == GameState.LIVE || (ev.state == GameState.PRE && ev.startMs in (now - 15 * MINUTE)..(now + 10 * MINUTE))
                }) return true
        }
    }
    return false
}
internal fun SportsRepository.dayOf(ms: Long): Long = Calendar.getInstance().apply {
    timeInMillis = ms
    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis
/** ESPN groups games by US Eastern days: yesterday to tomorrow there covers the page's three days. */
internal fun SportsRepository.espnRange(now: Long): Pair<String, String> {
    val f = SimpleDateFormat("yyyyMMdd", Locale.US).apply { timeZone = TimeZone.getTimeZone("America/New_York") }
    return f.format(java.util.Date(now - DAY)) to f.format(java.util.Date(now + DAY))
}
/** The ESPN (US Eastern) dates for yesterday, today and tomorrow. */
internal fun SportsRepository.espnDays(now: Long): List<String> {
    val f = SimpleDateFormat("yyyyMMdd", Locale.US).apply { timeZone = TimeZone.getTimeZone("America/New_York") }
    return listOf(now - DAY, now, now + DAY).map { f.format(java.util.Date(it)) }
}
internal fun SportsRepository.safe(id: String) = id.replace(Regex("[^a-zA-Z0-9]+"), "_")
