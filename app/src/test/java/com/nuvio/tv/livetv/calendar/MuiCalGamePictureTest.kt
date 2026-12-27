package com.nuvio.tv.livetv.calendar

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.nuvio.tv.livetv.mui.MuiScale
import com.nuvio.tv.livetv.mui.MuiTheme
import com.nuvio.tv.livetv.sports.SportsCatalog
import com.nuvio.tv.livetv.sports.TeamInfo
import com.nuvio.tv.ui.theme.NuvioTheme
import java.time.LocalDate
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A game's card on the Calendar: named and drawn as on Sports. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-port-xhdpi", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MuiCalGamePictureTest {
    @get:Rule val compose = createComposeRule()

    private fun team(league: String, name: String) = TeamInfo(league, name, name, name, name.take(3).uppercase(), null, 0xFF0033A0, null, null)

    private fun game(league: String, first: String, second: String) = CalendarEntry(
        key = "game|$league", kind = CalendarKind.GAME, contentId = "game|$league", type = "game", title = "$first, $second",
        poster = null, background = null, day = LocalDate.of(2026, 12, 28), leagueId = league, teams = listOf(team(league, first), team(league, second)),
    )

    @Test fun `a game has both full names, in the order and words Sports uses`() {
        val soccer = SportsCatalog.leagues.first { it.sport.homeFirst }.id
        compose.setContent {
            NuvioTheme { MuiTheme { MuiScale {
                Column {
                    listOf(game("football/college-football", "Kent State", "Kentucky"), game(soccer, "Arsenal", "Chelsea")).forEach { e ->
                        MuiCalCard(e, CalendarLiveStatus(), "MON 28", false, 0L, Modifier.width(188.dp), 110.dp, 14, {}, {}, {})
                        // The month's small picture: the crests alone, with nothing to run over.
                        MuiCalArt(e, Modifier.size(32.dp, 18.dp), 0.dp)
                    }
                }
            } } }
        }
        compose.onNodeWithText("Kent State at Kentucky").assertExists()
        compose.onNodeWithText("Arsenal vs Chelsea").assertExists()
    }
}
