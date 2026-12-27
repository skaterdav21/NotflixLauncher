package com.nuvio.tv.livetv.sports

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Nuvio One's colours and players files go by ESPN's leagues, whose team ids repeat from sport to sport. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class)
class SportsSharedFilesTest {
    private fun team(league: String, id: String, name: String) =
        TeamInfo(id = id, leagueId = league, name = name, fullName = name, location = null, abbr = name.take(3), logo = null, color = null, altColor = null)

    @Test fun coloursAreFoundByNameAndNeverByAnEspnId() {
        assertTrue(TeamColors.loadFile("""{"leagues":{"soccer/eng.1":{"teams":[{"id":"990001","name":"Shared Files United","c":"112233","c2":"445566"}]}}}"""))
        assertEquals(0xFF112233, TeamColors.paint(team("soccer/eng.2", "5", "Shared Files United")).color)
        assertNull(TeamColors.paint(team("tsdb/118", "990001", "Some Other Club")).color)
    }

    @Test fun playersOfTeamsWhoseIdTwoSportsShareAreLeftOut() {
        val index = SportsPlayers.parseIndex(
            """{"teams":[{"id":"15","n":"Miami Dolphins","a":[],"l":"football/nfl"},{"id":"15","n":"Racing Club","a":[],"l":"soccer/arg.1"},
               {"id":"900","n":"Racing Club","a":[],"l":"soccer/uru.1"},{"id":"900","n":"Racing Club","a":[],"l":"soccer/conmebol.libertadores"}]}"""
        )
        assertEquals(listOf("900", "900"), index.map { it.id })
        assertNull(SportsPlayers.find(team("football/nfl", "15", "Miami Dolphins"), index))
        assertNull(SportsPlayers.find(team("rugby/164205", "15", "Racing Club"), index))
        assertEquals("900", SportsPlayers.find(team("soccer/uru.1", "900", "Racing Club"), index)?.id)
    }

    @Test fun onlyTheSportsDbPhotosHaveASmallCopy() {
        fun photo(url: String) = Player("1", "A B", null, null, null, null, null, null, null, url, null).smallPhoto()
        assertEquals("https://a.espncdn.com/1.png", photo("https://a.espncdn.com/1.png"))
        assertEquals("https://r2.thesportsdb.com/1.png/small", photo("https://r2.thesportsdb.com/1.png"))
    }
}
