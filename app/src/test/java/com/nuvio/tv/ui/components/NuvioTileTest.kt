package com.nuvio.tv.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Text
import com.nuvio.tv.livetv.mui.MuiFocusBox
import com.nuvio.tv.livetv.mui.MuiTopRound
import com.nuvio.tv.ui.testing.assertNothingCutOff
import com.nuvio.tv.ui.theme.NuvioTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val TV = "w960dp-h540dp-land-television-xhdpi"
private const val PHONE = "w411dp-h891dp-port-xhdpi"

/** The shared tile and page top, with the remote and by touch (docs/THEME.md, "Shared parts"). */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = TV, application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NuvioTileTest {
    @get:Rule val compose = createComposeRule()

    private fun show(content: @Composable () -> Unit) = compose.setContent { NuvioTheme { content() } }

    private fun settle() { compose.mainClock.advanceTimeBy(600); compose.waitForIdle() }

    @Test
    fun `a poster grows as Nuvio's do, and a card across the page stays on it`() {
        assertEquals(1.02f, nuvioTileLift(126.dp), 0.0001f)
        assertEquals(1.02f, nuvioTileLift(320.dp), 0.0001f)
        assertTrue(900 * (nuvioTileLift(900.dp) - 1f) <= 8.01f)
    }

    @Test
    fun `a Home poster takes its ring and growth from the theme, and has none where the page asks for none`() {
        val seen = mutableListOf<Any>()
        show {
            val shape = RoundedCornerShape(8.dp)
            seen += nuvioPosterRing(PosterCardDefaults.Style, shape) == nuvioTileRing(shape)
            seen += nuvioPosterLift(PosterCardDefaults.Style)
            seen += nuvioPosterRing(PosterCardStyle(focusedBorderWidth = 0.dp), shape) == Border.None
            seen += nuvioPosterLift(PosterCardStyle(focusedScale = 1f))
        }
        compose.runOnIdle { assertEquals(listOf<Any>(true, 1.02f, true, 1f), seen) }
    }

    @Test
    fun `the remote and a finger press a button over artwork, which is as tall as Home's bar`() {
        var pressed = 0
        show { NuvioOverlayButton({ pressed++ }, Modifier.testTag("bar")) { Text("Inputs") } }
        compose.onNodeWithTag("bar").performSemanticsAction(SemanticsActions.RequestFocus)
        compose.onNodeWithTag("bar").performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNodeWithTag("bar").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithTag("bar").assertHeightIsEqualTo(36.dp)
        compose.runOnIdle { assertEquals(2, pressed) }
    }

    @Test
    fun `the remote presses a tile`() {
        var pressed = 0
        show { NuvioTile({ pressed++ }, Modifier.size(126.dp, 189.dp)) { Text("Dune") } }
        compose.onNodeWithText("Dune").performSemanticsAction(SemanticsActions.RequestFocus)
        compose.onNodeWithText("Dune").performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertEquals(1, pressed) }
    }

    @Test
    @Config(qualifiers = PHONE)
    fun `a finger taps a tile once, and holds it for its menu`() {
        var taps = 0
        var holds = 0
        show { NuvioTile({ taps++ }, Modifier.testTag("tile").size(126.dp, 189.dp), onLongClick = { holds++ }) { Text("Dune") } }
        compose.onNodeWithTag("tile").performTouchInput { click() }
        compose.runOnIdle { assertEquals(1 to 0, taps to holds) }
        compose.onNodeWithTag("tile").performTouchInput { longClick() }
        compose.runOnIdle { assertEquals(1 to 1, taps to holds) }
    }

    @Test
    fun `a tile takes the same room with and without the highlight`() {
        show {
            Row(Modifier.padding(24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (on in listOf(true, false)) Box(Modifier.testTag("tile$on").nuvioTileLook(on, RoundedCornerShape(12.dp), NuvioTheme.colors.BackgroundCard).size(126.dp, 189.dp))
            }
        }
        fun size(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().size
        assertEquals(size("tilefalse"), size("tiletrue"))
    }

    @Test
    fun `a row on the redesigned pages takes OK and never grows`() {
        var pressed = 0
        show { MuiFocusBox(Modifier.testTag("row"), row = true, onClick = { pressed++ }) { Text("Channels") } }
        val before = compose.onNodeWithTag("row").fetchSemanticsNode().boundsInRoot
        compose.onNodeWithTag("row").performSemanticsAction(SemanticsActions.RequestFocus)
        settle()
        assertEquals(before, compose.onNodeWithTag("row").fetchSemanticsNode().boundsInRoot)
        compose.onNodeWithTag("row").performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertEquals(1, pressed) }
    }

    @Composable
    private fun Top() = Column(Modifier.fillMaxSize().padding(24.dp)) {
        NuvioPageTop(
            "Songs, Albums and Playlists on This Television",
            subtitle = "Everything the music app found on the TV and its USB drives, sorted by when it was added",
            leading = { NuvioTab("Back", false, {}) },
            beside = { NuvioSubTab("This month", true, {}, lift = false) },
            actions = { NuvioActionButton("Scan", {}); NuvioActionButton("Share", {}) }
        )
    }

    @Test
    fun `a page's top is a heading, and everything in it fits`() {
        show { Top() }
        compose.onNodeWithText("Songs, Albums", substring = true).assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        compose.onNodeWithText("Share").assertIsDisplayed()
        compose.assertNothingCutOff { settle() }
    }

    @Test
    @Config(qualifiers = PHONE)
    fun `upright, a page's buttons stand under its name`() {
        show { Top() }
        val name = compose.onNodeWithText("Songs, Albums", substring = true).fetchSemanticsNode().boundsInRoot
        val scan = compose.onNodeWithText("Scan").fetchSemanticsNode().boundsInRoot
        assertTrue("name $name, Scan $scan", scan.top >= name.bottom)
    }

    @Test
    fun `a highlighted gear stays a gear, and an icon that needs its name shows it`() {
        show {
            Row {
                MuiTopRound(Icons.Default.Settings, "Calendar settings", iconOnly = true) {}
                MuiTopRound(Icons.Default.Star, "Follow") {}
            }
        }
        compose.onNodeWithContentDescription("Calendar settings").performSemanticsAction(SemanticsActions.RequestFocus)
        settle()
        compose.onNodeWithContentDescription("Calendar settings").assertIsFocused()
        compose.onNodeWithText("Calendar settings").assertDoesNotExist()
        compose.onNodeWithContentDescription("Follow").performSemanticsAction(SemanticsActions.RequestFocus)
        settle()
        compose.onNodeWithText("Follow").assertIsDisplayed()
    }
}
