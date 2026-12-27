package com.nuvio.tv.livetv.mui

import com.nuvio.tv.ui.components.menuReturn
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import com.nuvio.tv.LocalContentFocusRequester
import com.nuvio.tv.LocalSidebarExpanded
import com.nuvio.tv.livetv.sports.Sport
import com.nuvio.tv.ui.components.NuvioTab
import com.nuvio.tv.ui.components.TabLine
import com.nuvio.tv.ui.testing.assertNothingCutOff
import com.nuvio.tv.ui.testing.assertTapsFit
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val TV = "w960dp-h540dp-land-television-xhdpi"
private const val PHONE = "w411dp-h891dp-port-xhdpi"

/** Sports' two lines of tabs, where the highlight lands in them, and the banner changing in one go. */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = TV, application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MuiSportsBarTest {
    @get:Rule val compose = createComposeRule()

    private val app get() = RuntimeEnvironment.getApplication()
    private fun settle() { compose.mainClock.advanceTimeBy(600); compose.waitForIdle() }
    /** With the clock stopped, the page only hears of a change made outside it when told. */
    private fun pick(spot: androidx.compose.runtime.MutableState<String?>, id: String) = compose.runOnUiThread {
        spot.value = id
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
    }
    private fun press(key: Key) { compose.onRoot().performKeyInput { pressKey(key) }; settle() }

    @Composable
    private fun Page(tab: SportsTab, picked: Sport?, onTab: (SportsTab) -> Unit = {}, onSport: (Sport?) -> Unit = {}, onDay: () -> Unit = {}) = NuvioTheme { MuiTheme { MuiScale {
        Column(Modifier.fillMaxSize().padding(start = 28.dp, top = 27.dp)) {
            MuiSportsTopBar(tab, androidx.compose.runtime.remember { FocusRequester() }, false, "10:07 PM", null, onTab, {}, {}, {}, {})
            Spacer(Modifier.height(12.dp))
            if (tab == SportsTab.EVENTS) MuiSportsRow(Sport.entries, picked, true, false, androidx.compose.runtime.remember { FocusRequester() }, "Tomorrow", onDay, { onSport(null) }, { onSport(it) }, {}, {}, {}, {})
            Spacer(Modifier.height(20.dp))
            // Far to the right, where the gear is nearest.
            Row(Modifier.fillMaxWidth().padding(end = 40.dp), horizontalArrangement = Arrangement.End) { MuiPill("A game", false, onClick = {}) }
        }
    } } }

    @Test
    fun `nothing in the two lines is cut off or covered`() {
        compose.setContent { Page(SportsTab.EVENTS, Sport.BASKETBALL) }
        compose.assertNothingCutOff { settle() }
    }

    @Test
    @Config(qualifiers = "de-$TV")
    fun `nor in a language with long names`() {
        compose.setContent { Page(SportsTab.EVENTS, null) }
        compose.assertNothingCutOff { settle() }
    }

    @Test
    @Config(qualifiers = PHONE)
    fun `a finger reaches everything on a phone`() {
        compose.setContent { Page(SportsTab.EVENTS, null) }
        settle()
        compose.assertTapsFit()
    }

    @Test
    fun `the sports are only on All Events`() {
        var tab by mutableStateOf(SportsTab.MINE)
        compose.setContent { Page(tab, null, onTab = { tab = it }) }
        val basketball = app.getString(Sport.BASKETBALL.labelRes)
        assertTrue(compose.onAllNodes(hasText(basketball)).fetchSemanticsNodes().isEmpty())
        tab = SportsTab.EVENTS
        settle()
        compose.onNodeWithText(basketball).assertIsDisplayed()
    }

    @Test
    fun `up from the page goes to the sport you are on, then to the page you are on`() {
        compose.setContent { Page(SportsTab.EVENTS, Sport.HOCKEY) }
        compose.onNodeWithText("A game").requestFocus()
        settle()
        press(Key.DirectionUp)
        compose.onNodeWithText(app.getString(Sport.HOCKEY.labelRes)).assertIsFocused()
        press(Key.DirectionUp)
        compose.onNodeWithText(app.getString(SportsTab.EVENTS.label)).assertIsFocused()
        // Along the line it moves as always, and Down comes back to the sport.
        press(Key.DirectionRight)
        compose.onNodeWithText(app.getString(SportsTab.NETWORKS.label)).assertIsFocused()
        press(Key.DirectionDown)
        compose.onNodeWithText(app.getString(Sport.HOCKEY.labelRes)).assertIsFocused()
    }

    @Test
    fun `the day is on a button in front of the sports`() {
        var asked = 0
        compose.setContent { Page(SportsTab.EVENTS, null, onDay = { asked++ }) }
        compose.onNodeWithText("Tomorrow", substring = true).requestFocus()
        settle()
        press(Key.DirectionCenter)
        assertEquals(1, asked)
    }

    @Test
    fun `Nuvio's own tabs do the same`() {
        compose.setContent { NuvioTheme { Column {
            TabLine { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { NuvioTab("Saved", true, {}); NuvioTab("Downloads", false, {}) } }
            Row(Modifier.fillMaxWidth().padding(top = 40.dp), horizontalArrangement = Arrangement.End) { NuvioTab("A film", false, {}) }
        } } }
        compose.onNodeWithText("A film").requestFocus()
        settle()
        press(Key.DirectionUp)
        compose.onNodeWithText("Saved").assertIsFocused()
    }

    @Test
    fun `closing the side menu goes back to where the highlight was, once`() {
        var open by mutableStateOf(false)
        val page = FocusRequester()
        compose.setContent { NuvioTheme { MuiTheme { CompositionLocalProvider(LocalSidebarExpanded provides open, LocalContentFocusRequester provides page) {
            Column {
                MuiPill("Menu", false, onClick = {})
                Column(Modifier.menuReturn()) { MuiPill("First", false, onClick = {}); MuiPill("Second", false, onClick = {}); MuiPill("Third", false, onClick = {}) }
            }
        } } } }
        compose.onNodeWithText("Third").requestFocus()
        settle()
        open = true
        settle()
        compose.onNodeWithText("Menu").requestFocus()
        settle()
        open = false
        settle()
        compose.runOnIdle { page.requestFocus() }
        settle()
        compose.onNodeWithText("Third").assertIsFocused()
        // Not from the menu this time: the page decides.
        compose.onNodeWithText("Menu").requestFocus()
        compose.onNodeWithText("Second").requestFocus()
        settle()
        compose.onNodeWithText("Second").assertIsFocused()
    }

    @Test
    fun `it also goes back to Nuvio's own buttons, and never to one the highlight had left`() {
        var open by mutableStateOf(false)
        val page = FocusRequester()
        compose.setContent { NuvioTheme { CompositionLocalProvider(LocalSidebarExpanded provides open, LocalContentFocusRequester provides page) {
            Column {
                NuvioTab("Menu", false, {})
                Column(Modifier.menuReturn()) {
                    NuvioTab("Saved", true, {})
                    com.nuvio.tv.ui.components.NuvioTile({}, Modifier.height(60.dp)) { androidx.tv.material3.Text("A film") }
                    androidx.compose.foundation.text.BasicText("Home-made", Modifier.focusable())
                }
            }
        } } }
        fun viaMenu(from: String) {
            compose.onNodeWithText(from).requestFocus(); settle()
            open = true; settle()
            compose.onNodeWithText("Menu").requestFocus(); settle()
            open = false; settle()
            compose.runOnIdle { page.requestFocus() }; settle()
        }
        viaMenu("A film")
        compose.onNodeWithText("A film").assertIsFocused()
        compose.onNodeWithText("Home-made").requestFocus(); settle()
        compose.onNodeWithText("Home-made").assertIsFocused()
        viaMenu("Home-made")
        compose.onNodeWithText("Saved").assertIsFocused()
    }

    @Test
    fun `sports keep their order and stay out once removed`() {
        val active = listOf(Sport.BASKETBALL, Sport.HOCKEY, Sport.GOLF)
        SportsRowState(app).apply {
            assertEquals(active, shown(active))
            move(Sport.GOLF, -1, active)
            assertEquals(listOf(Sport.BASKETBALL, Sport.GOLF, Sport.HOCKEY), shown(active))
            move(Sport.BASKETBALL, -1, active) // Already first
            toggle(Sport.BASKETBALL)
            toggleUfc()
        }
        SportsRowState(app).apply {
            assertEquals(listOf(Sport.GOLF, Sport.HOCKEY), shown(active))
            assertFalse(showUfc)
        }
    }

    @Test
    fun `the banner keeps the last game until the next one is ready`() {
        val spot = mutableStateOf<String?>("one")
        val loaded = CompletableDeferred<Unit>()
        compose.mainClock.autoAdvance = false
        compose.setContent { NuvioTheme { SportsHighlight(spot, ready = { loaded.await() }) { MuiText("Game $it") } } }
        compose.mainClock.advanceTimeByFrame()
        pick(spot, "two")
        compose.mainClock.advanceTimeBy(900)
        compose.onNodeWithText("Game one").assertIsDisplayed()
        compose.runOnUiThread { loaded.complete(Unit) }
        compose.mainClock.advanceTimeBy(200)
        compose.onNodeWithText("Game two").assertIsDisplayed()
    }

    @Test
    fun `a game that never gets ready is shown anyway`() {
        val spot = mutableStateOf<String?>("one")
        compose.mainClock.autoAdvance = false
        compose.setContent { NuvioTheme { SportsHighlight(spot, ready = { kotlinx.coroutines.awaitCancellation() }) { MuiText("Game $it") } } }
        compose.mainClock.advanceTimeByFrame()
        pick(spot, "two")
        repeat(30) { compose.mainClock.advanceTimeBy(100) }
        compose.onNodeWithText("Game two").assertIsDisplayed()
    }
}
