package com.nuvio.tv.alerts

import com.nuvio.tv.livetv.sports.FollowedTeam
import com.nuvio.tv.livetv.sports.GameAlertPick
import com.nuvio.tv.livetv.sports.GameState
import com.nuvio.tv.livetv.sports.Side
import com.nuvio.tv.livetv.sports.SportsEvent
import com.nuvio.tv.livetv.sports.SportsFollows
import com.nuvio.tv.livetv.sports.SportsReminder
import com.nuvio.tv.livetv.sports.TeamInfo
import com.nuvio.tv.youtube.NuTubeAlertFeed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Notifications on a phone: the saved choices, what is due when, and what counts as news. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class PhoneAlertsTest {
    private val minute = 60_000L
    private val hour = 60 * minute
    private val now = 1_800_000_000_000L
    private val on = AlertSettings(on = true, since = now - 24 * hour)

    private fun alert(id: String, at: Long, kind: AlertKind = AlertKind.REMINDERS, until: Long = at + hour) =
        PlannedAlert(id, kind, at, until, "title", "text", "nuvio://livetv")

    // ---- choices

    @Test fun offUntilTurnedOnAndScoresHaveTheirOwnSwitch() {
        assertTrue(AlertKind.entries.none { AlertSettings().wants(it) })
        assertTrue(on.wants(AlertKind.EPISODES))
        assertFalse(on.wants(AlertKind.SCORES))
        assertTrue(on.copy(kinds = on.kinds + AlertKind.SCORES).wants(AlertKind.SCORES))
    }

    @Test fun choicesAreKeptAndBadDataIsTheUsual() {
        val chosen = AlertSettings(
            on = true, since = 5, kinds = setOf(AlertKind.SCORES, AlertKind.VIDEOS), quiet = true, quietFrom = 23, quietTo = 6, channels = mapOf("UC1" to "One")
        )
        assertEquals(chosen, AlertSettings.fromJson(chosen.toJson()))
        assertEquals(AlertSettings(), AlertSettings.fromJson("not json"))
        assertEquals(AlertSettings(), AlertSettings.fromJson(null))
    }

    @Test fun quietHoursGoPastMidnight() {
        val night = on.copy(quiet = true, quietFrom = 22, quietTo = 7)
        assertEquals(listOf(22, 23, 0, 6), listOf(21, 22, 23, 0, 6, 7, 12).filter(night::isQuiet))
        assertEquals(listOf(9, 10), (0..23).filter(night.copy(quietFrom = 9, quietTo = 11)::isQuiet))
        assertTrue((0..23).none(night.copy(quietFrom = 8, quietTo = 8)::isQuiet))
        assertTrue((0..23).none(night.copy(quiet = false)::isQuiet))
    }

    @Test fun noChannelPickedMeansAll() {
        assertTrue(on.wantsChannel("UC9", "Nine"))
        val one = on.copy(channels = mapOf("UC1" to "One"))
        assertTrue(one.wantsChannel("UC1", null))
        assertTrue(one.wantsChannel(null, "one"))
        assertFalse(one.wantsChannel("UC9", "Nine"))
    }

    // ---- what is due

    @Test fun dueOnceInItsTimeAndNeverFromBeforeItWasTurnedOn() {
        val plan = AlertPlan(1, listOf(
            alert("now", now - minute), alert("later", now + minute), alert("gone", now - 3 * hour), alert("told", now - minute),
            alert("before", now - 48 * hour, until = now + hour), alert("score", now - minute, AlertKind.SCORES)
        ))
        assertEquals(listOf("now"), AlertPlanner.due(plan, setOf("told"), on, now).map { it.id })
        assertTrue(AlertPlanner.due(plan, emptySet(), on.copy(on = false), now).isEmpty())
    }

    @Test fun wakesForTheNextAlertAndOftenDuringAGame() {
        val plan = AlertPlan(1, listOf(alert("a", now + 2 * hour), alert("b", now + hour)))
        assertEquals(now + hour, AlertPlanner.nextWake(plan, emptySet(), on, now))
        assertEquals(now + 2 * hour, AlertPlanner.nextWake(plan, setOf("b"), on, now))
        assertNull(AlertPlanner.nextWake(AlertPlan(1), emptySet(), on, now))
        val scores = on.copy(kinds = on.kinds + AlertKind.SCORES)
        val live = plan.copy(games = listOf(watched(start = now - hour)))
        assertEquals(now + AlertPlanner.SCORES_EVERY_MS, AlertPlanner.nextWake(live, emptySet(), scores, now))
        assertEquals("not looked at with score alerts off", now + hour, AlertPlanner.nextWake(live, emptySet(), on, now))
        assertEquals(now + hour, AlertPlanner.nextWake(plan.copy(games = listOf(watched(start = now - hour).copy(finished = true))), emptySet(), scores, now))
    }

    @Test fun aGamePickedAndFollowedIsToldOnce() {
        val alerts = AlertPlanner.games(listOf(SportsReminder("g1", "A v B", now + hour, false)), listOf(watched("g1", now + hour), watched("g2", now + hour)), 10) { "soon" }
        assertEquals(listOf("g:g1", "g:g2"), alerts.map { it.id })
        assertEquals(now + 50 * minute, alerts.first().atMs)
    }

    @Test fun thePlanIsKept() {
        val plan = AlertPlan(3, listOf(alert("a", now)), listOf(watched().copy(seen = mapOf("1" to "2"))))
        assertEquals(plan, AlertPlan.fromJson(plan.toJson()))
        assertEquals(AlertPlan(), AlertPlan.fromJson("{oops"))
    }

    // ---- videos

    @Test fun theFirstListIsNotNews() {
        val list = listOf("a", "b").map { NuTubeAlertFeed.Video(it, it, null, null) }
        assertTrue(AlertSources.unseen(list, null).isEmpty())
        assertEquals(listOf("b"), AlertSources.unseen(list, listOf("a")).map { it.id })
    }

    @Test fun anOldVideoYouTubeLeftOutBeforeIsNotNews() {
        val list = listOf("new", "a", "b", "c", "old", "d").map { NuTubeAlertFeed.Video(it, it, null, null) }
        assertEquals(listOf("new"), AlertSources.unseen(list, listOf("a", "b", "c", "d")).map { it.id })
    }

    // ---- scores

    private val epl = "soccer/eng.1"
    private val follows = SportsFollows(teams = listOf(FollowedTeam(epl, "1", "Reds", "RED", null, null)))

    private fun watched(id: String = "g1", start: Long = now) = WatchedGame(id, epl, start, "Reds v Blues", scores = true, remind = true)
    private fun side(id: String, name: String, score: String?, home: Boolean) = Side(TeamInfo(epl, id, name, name, name, null, null, null, null), score, null, false, home)
    private fun event(state: GameState, reds: String?, blues: String?, league: String = epl) =
        SportsEvent("g1", league, now, true, state, "Reds v Blues", null, null, away = side("2", "Blues", blues, false), home = side("1", "Reds", reds, true))

    @Test fun aGoalByTheTeamFollowedIsNewsAndTheOtherSidesIsNot() {
        val before = AlertScores.after(watched(), event(GameState.LIVE, "0", "0"))
        val goal = AlertScores.news(before, event(GameState.LIVE, "1", "0"), follows)!!
        assertEquals("Reds", goal.team)
        assertEquals("Reds 1 – 0 Blues", AlertScores.line(goal.game))
        assertNull(AlertScores.news(before, event(GameState.LIVE, "0", "1"), follows))
        val picked = SportsFollows(alertGames = listOf(GameAlertPick("g1", epl, now)))
        assertEquals("Blues", AlertScores.news(before, event(GameState.LIVE, "0", "1"), picked)?.team)
    }

    @Test fun theFirstLookAtAGameAlreadyOnTellsNothing() {
        assertNull(AlertScores.news(watched(), event(GameState.LIVE, "3", "1"), follows))
    }

    @Test fun basketballTellsOnlyTheEndAndTheEndIsToldOnce() {
        val nba = "basketball/nba"
        val game = watched().copy(leagueId = nba, seen = mapOf("1" to "10", "2" to "8"))
        assertNull(AlertScores.news(game, event(GameState.LIVE, "12", "8", nba), follows))
        val end = event(GameState.POST, "101", "99", nba)
        assertNull(AlertScores.news(game, end, follows)!!.team)
        assertNull(AlertScores.news(AlertScores.after(game, end), end, follows))
    }

    @Test fun onlyGamesOfTeamsFollowedOrPickedAreWatched() {
        assertEquals(listOf("g1"), AlertScores.watched(listOf(event(GameState.PRE, null, null)), follows, emptyList()).map { it.id })
        assertTrue(AlertScores.watched(listOf(event(GameState.PRE, null, null)), SportsFollows(), emptyList()).isEmpty())
        assertTrue(AlertScores.watched(listOf(event(GameState.OFF, null, null)), follows, emptyList()).isEmpty())
    }
}
