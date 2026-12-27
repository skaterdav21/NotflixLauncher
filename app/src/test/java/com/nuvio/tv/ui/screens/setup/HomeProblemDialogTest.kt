package com.nuvio.tv.ui.screens.setup

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import com.nuvio.tv.core.launcher.DeviceAction
import com.nuvio.tv.core.launcher.HomeKeeper
import com.nuvio.tv.core.launcher.LauncherSetup
import com.nuvio.tv.core.launcher.LocalAdbSetup
import com.nuvio.tv.core.launcher.SetupStep
import com.nuvio.tv.ui.screens.settings.LauncherDeviceTools
import com.nuvio.tv.ui.testing.assertNothingCutOff
import com.nuvio.tv.ui.theme.NuvioTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The pop-ups for a Home button that stopped opening the app, and the launcher tools' confirmations. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeProblemDialogTest {
    @get:Rule val compose = createComposeRule()

    private val ran = mutableListOf<DeviceAction>()
    private val calls = mutableListOf<String>()
    private val setup = object : LocalAdbSetup {
        override suspend fun setUp(pairingPort: Int?, pairingCode: String?, connectPort: Int?, onStep: (SetupStep) -> Unit) = Result.success(Unit)
        override suspend fun run(action: DeviceAction, connectPort: Int?): Result<String> {
            ran += action
            return Result.success("The TV's own launcher is on.")
        }
    }

    private fun show(problem: HomeKeeper.Problem) {
        compose.setContent {
            NuvioTheme { HomeProblemDialog(problem, setup, { calls += "phone" }, { calls += "tv" }, { calls += "dismiss" }) }
        }
        settle()
    }

    private fun settle() {
        compose.mainClock.advanceTimeBy(600)
        compose.waitForIdle()
    }

    private fun press(text: String) {
        compose.onNode(hasText(text) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        settle()
    }

    /** Down through the pop-up's rows with the remote, each one highlighted in turn. */
    @OptIn(ExperimentalTestApi::class)
    private fun walkDown(vararg rows: String) = rows.forEachIndexed { i, row ->
        if (i > 0) compose.onNode(hasText(rows[i - 1]) and hasClickAction()).performKeyInput { pressKey(Key.DirectionDown) }
        settle()
        compose.onNode(hasText(row) and hasClickAction()).assertIsFocused()
    }

    @Test fun `home lost in an update offers both ways to set it up`() {
        show(HomeKeeper.Problem.LOST_AFTER_UPDATE)
        walkDown("Set Up with Your Phone", "Set Up on This TV", "Not Now")
        compose.assertNothingCutOff { settle() }
        listOf("Set Up with Your Phone", "Set Up on This TV", "Not Now").forEach(::press)
        assertEquals(listOf("phone", "tv", "dismiss"), calls)
    }

    @Test fun `a setup screen on home can be turned off, or the tv's launcher turned back on`() {
        show(HomeKeeper.Problem.SETUP_SCREEN_IS_HOME)
        walkDown("Turn Off Google's Setup App", "Turn the TV's Own Launcher Back On", "Not Now")
        compose.assertNothingCutOff { settle() }
        press("Turn the TV's Own Launcher Back On")
        compose.onNodeWithText("The TV's own launcher is on.", substring = true).assertExists()
        assertEquals(listOf(DeviceAction.ENABLE_STOCK), ran)
    }

    @Test fun `turning off the setup app finishes what turning off the launcher started`() {
        show(HomeKeeper.Problem.SETUP_SCREEN_IS_HOME)
        press("Turn Off Google's Setup App")
        assertEquals(listOf(DeviceAction.FIX_HOME), ran)
    }

    @Test fun `the launcher tools fit and ask before turning anything off`() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<Context>()
        LauncherSetup.setStockTurnedOff(context, true) // a removed launcher leaves nothing else to know the TV by
        compose.setContent {
            NuvioTheme { Column(Modifier.verticalScroll(rememberScrollState())) { LauncherDeviceTools(setup) } }
        }
        settle()
        compose.assertNothingCutOff { settle() }
        press("Turn Off the TV's Own Launcher")
        walkDown("Yes, Do It", "Cancel")
        assertEquals(emptyList<DeviceAction>(), ran)
        press("Yes, Do It")
        assertEquals(listOf(DeviceAction.DISABLE_STOCK), ran)
    }
}
