package com.nuvio.tv.ui.screens.settings

import com.nuvio.tv.ui.screens.home.LocalHomeProfile
import com.nuvio.tv.ui.screens.home.HomeProfile
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.Column
import android.content.Context
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ApplicationProvider
import com.nuvio.tv.ui.screens.home.HomeTopBarItem
import com.nuvio.tv.ui.screens.home.HomeTopBarItem.CLOCK
import com.nuvio.tv.ui.screens.home.HomeTopBarItem.NOTIFICATIONS
import com.nuvio.tv.ui.screens.home.HomeTopBarItem.SETTINGS
import com.nuvio.tv.ui.screens.home.HomeTopBarOrder
import com.nuvio.tv.ui.screens.home.LauncherClockVisibility
import com.nuvio.tv.ui.theme.NuvioTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Arrange Your Info Bar: pieces of Home's top bar are moved and hidden with the remote. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TopBarEditorTest {
    @get:Rule val compose = createComposeRule()

    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val stock = HomeTopBarItem.entries.toList()

    @Before @After fun reset() {
        context.getSharedPreferences("launcher_clock", Context.MODE_PRIVATE).edit().clear().commit()
        HomeTopBarOrder.reload(context)
        LauncherClockVisibility.reload(context)
    }

    private fun strip(name: String) = compose.onNode(hasContentDescription(name, substring = true))
    private fun press(name: String, key: Key) {
        strip(name).performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    @Test fun `OK carries a piece along the bar and drops it`() {
        HomeTopBarOrder.set(context, listOf(NOTIFICATIONS, SETTINGS, CLOCK) + (stock - setOf(NOTIFICATIONS, SETTINGS, CLOCK)))
        compose.setContent { NuvioTheme { TopBarEditor {} } }
        compose.waitForIdle()
        strip("Settings").assertIsFocused()
        press("Settings", Key.DirectionCenter)
        press("Settings", Key.DirectionRight)
        assertEquals(listOf(NOTIFICATIONS, CLOCK, SETTINGS), HomeTopBarOrder.get(context).take(3))
        press("Settings", Key.DirectionCenter)
        press("Settings", Key.DirectionLeft) // only chooses now
        strip("Clock").assertIsFocused()
        assertEquals(listOf(NOTIFICATIONS, CLOCK, SETTINGS), HomeTopBarOrder.get(context).take(3))
    }

    @Test fun `Down reaches Hide, which hides the chosen piece and brings it back`() {
        HomeTopBarOrder.set(context, listOf(CLOCK, SETTINGS) + (stock - setOf(SETTINGS, CLOCK)))
        compose.setContent { NuvioTheme { TopBarEditor {} } }
        compose.waitForIdle()
        press("Settings", Key.DirectionLeft)
        press("Clock", Key.DirectionDown)
        compose.onNode(hasText("Hide") and hasClickAction()).assertIsFocused().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(false, LauncherClockVisibility.isShown(context, LauncherClockVisibility.Spot.HOME_CLOCK))
        compose.onNode(hasText("Show") and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(true, LauncherClockVisibility.isShown(context, LauncherClockVisibility.Spot.HOME_CLOCK))
    }

    @Test fun `the profile can be split from the settings button and joined again`() {
        val profile = HomeProfile("Christopher", "#1E88E5", null) {}
        compose.setContent { NuvioTheme { CompositionLocalProvider(LocalHomeProfile provides profile) { TopBarEditor {} } } }
        compose.waitForIdle()
        strip("Profile & Settings").assertIsFocused()
        press("Profile & Settings", Key.DirectionDown)
        compose.onNode(hasText("Separate Profile") and hasClickAction()).assertIsFocused().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(false, LauncherClockVisibility.isShown(context, LauncherClockVisibility.Spot.PROFILE_AS_SETTINGS))
        val order = HomeTopBarOrder.get(context)
        assertEquals(order.indexOf(SETTINGS) - 1, order.indexOf(HomeTopBarItem.PROFILE))
        compose.onNode(hasText("Combine With Profile") and hasClickAction()).assertIsFocused().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(true, LauncherClockVisibility.isShown(context, LauncherClockVisibility.Spot.PROFILE_AS_SETTINGS))
    }

    @Test fun `Ambient Mode's one setting slides through both, clock, weather and none`() {
        compose.setContent { NuvioTheme { Column { LauncherClockWeatherSettings() } } }
        val row = hasText("Show Info in Ambient Mode") and hasClickAction()
        listOf("Show Both" to 2, "Show Clock Only" to 1, "Show Weather Only" to 1, "Hide Both" to 0, "Show Both" to 2).forEach { (label, shown) ->
            compose.onNode(row and hasText(label, substring = true)).assertExists()
            assertEquals(shown, listOf(LauncherClockVisibility.Spot.AMBIENT_CLOCK, LauncherClockVisibility.Spot.AMBIENT_WEATHER).count { LauncherClockVisibility.isShown(context, it) })
            compose.onNode(row).performSemanticsAction(SemanticsActions.RequestFocus)
            compose.onNode(row).performKeyInput { pressKey(Key.DirectionRight) }
            compose.waitForIdle()
        }
    }
}
