package com.nuvio.tv.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.platform.testTag
import com.nuvio.tv.ui.theme.NuvioTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The shared button by remote and by touch (docs/THEME.md, "Buttons"). */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NuvioButtonsTest {
    @get:Rule val compose = createComposeRule()

    private var pressed = 0
    private var held = 0

    private fun show(enabled: Boolean = true) {
        val first = FocusRequester()
        compose.setContent {
            NuvioTheme {
                Column {
                    NuvioActionButton("Play", { pressed++ }, Modifier.focusRequester(first), enabled = enabled, onLongClick = { held++ })
                    NuvioRoundButton(Icons.Default.Settings, "Settings", { pressed++ }, Modifier.testTag("round"))
                }
            }
        }
        if (enabled) compose.runOnIdle { first.requestFocus() }
    }

    @Test
    fun `OK on the remote presses it once`() {
        show()
        compose.onNodeWithText("Play").performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertEquals(1, pressed); assertEquals(0, held) }
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp-port-xhdpi")
    fun `a finger tap presses it once, and a hold is a long press`() {
        show()
        compose.onNodeWithText("Play").performTouchInput { down(center); up() }
        compose.mainClock.advanceTimeBy(1_000)
        compose.runOnIdle { assertEquals(1, pressed) }
        compose.onNodeWithText("Play").performTouchInput { longClick() }
        compose.runOnIdle { assertEquals(1, held); assertEquals(1, pressed) }
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp-port-xhdpi")
    fun `a button that is off ignores a tap`() {
        show(enabled = false)
        compose.onNodeWithText("Play").performTouchInput { down(center); up() }
        compose.mainClock.advanceTimeBy(1_000)
        compose.runOnIdle { assertEquals(0, pressed) }
    }

    @Test
    fun `the round button is as tall and wide as a tab, and says its name`() {
        show()
        compose.onNodeWithTag("round").assertWidthIsEqualTo(NUVIO_TAB_ROUND).assertHeightIsEqualTo(NUVIO_TAB_ROUND)
        compose.onNodeWithContentDescription("Settings", useUnmergedTree = true).assertExists()
    }
}
