package com.nuvio.tv.ui.screens.settings

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import com.nuvio.tv.domain.model.ExperienceMode
import com.nuvio.tv.domain.model.SettingsUiStyle
import androidx.test.core.app.ApplicationProvider
import com.nuvio.tv.launcher.SettingsCategoryLaunch
import com.nuvio.tv.livetv.thumbs.SeekThumbSettings
import com.nuvio.tv.ui.testing.assertNothingCutOff
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Settings with the remote: the search box in the rail, and where focus lands on each page. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi", application = SettingsTestApp::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsScreenTest {
    @get:Rule val compose = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    @After fun reset() {
        SettingsCategoryLaunch.pending.value = null
        SettingsCategoryLaunch.pendingSection = null
    }

    private fun open(at: SettingsCategory, harness: SettingsScreenHarness = SettingsScreenHarness(), section: PlaybackSection? = null) {
        SettingsCategoryLaunch.pendingSection = section
        SettingsCategoryLaunch.pending.value = at
        compose.setContent { harness.Content() }
        compose.waitForIdle()
    }

    private fun press(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private val box = hasContentDescription("Search Settings")

    /** Settings with the remote on the rail's search box. */
    private fun openOnSearch(harness: SettingsScreenHarness = SettingsScreenHarness(), pressesToRail: Int = 4) {
        open(SettingsCategory.APPEARANCE, harness)
        press(Key.DirectionUp) // any key: the page Settings was opened at no longer holds focus
        repeat(pressesToRail) { press(Key.DirectionLeft) } // past the swatches into the rail, which lands on the open section
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        compose.onNode(box).performSemanticsAction(SemanticsActions.RequestFocus)
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        compose.onNode(box).assertIsFocused()
    }

    @Test fun `search is typed in the rail and the page fills with results`() {
        openOnSearch()
        press(Key.DirectionRight) // nothing there yet
        compose.onNode(box).assertIsFocused()
        press(Key.DirectionCenter)
        compose.onNode(hasSetTextAction()).assertIsFocused().performTextInput("accen")
        compose.waitForIdle()
        compose.onNode(hasText("No settings found.")).assertDoesNotExist()
        compose.onNode(hasSetTextAction()).assertIsFocused() // still typing
        compose.onNode(hasText("Accent Color")).assertExists()
        compose.onNode(hasSetTextAction()).performImeAction()
        compose.waitForIdle()
        compose.onNode(isFocused()).assert(hasText("Accent Color"))
        back()
        compose.onNode(box).assertIsFocused()
    }

    @Test fun `Back leaves the search box on its button`() {
        openOnSearch()
        press(Key.DirectionCenter)
        compose.onNode(hasSetTextAction()).assertIsFocused()
        back()
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        compose.onNode(box).assertIsFocused()
    }

    @Test fun `search works among the tabs of the top bar style`() {
        openOnSearch(SettingsScreenHarness(SettingsUiStyle.HORIZON), pressesToRail = 0)
        press(Key.DirectionCenter)
        compose.onNode(hasSetTextAction()).performTextInput("accen")
        compose.waitForIdle()
        press(Key.DirectionDown)
        compose.onNode(isFocused()).assert(hasText("Accent Color"))
    }

    @Test fun `Appearance opens on its first setting`() {
        open(SettingsCategory.APPEARANCE)
        compose.onNode(isFocused()).assert(hasContentDescription("Ocean"))
    }

    @Test fun `Integrations opens on tracking and comes back to the service that was opened`() {
        open(SettingsCategory.INTEGRATION)
        compose.onNode(isFocused()).assert(hasText("Trakt"))
        repeat(30) { press(Key.DirectionDown) }
        compose.onNode(isFocused()).assert(hasText("Playback Webhooks", ignoreCase = true))
        press(Key.DirectionCenter)
        compose.onNode(hasText("Trakt")).assertDoesNotExist()
        back()
        compose.onNode(isFocused()).assert(hasText("Playback Webhooks", ignoreCase = true))
    }

    @Test fun `the Downloads page's All Settings lands on Downloads, opened`() {
        open(SettingsCategory.PLAYBACK, section = PlaybackSection.DOWNLOADS)
        compose.onNode(isFocused()).assert(hasText("Downloads"))
        press(Key.DirectionDown)
        compose.onNode(isFocused()).assert(hasText("Movies & TV"))
    }

    @Test fun `Essential mode has Downloads in Playback too`() {
        open(SettingsCategory.PLAYBACK, SettingsScreenHarness(mode = ExperienceMode.ESSENTIAL), PlaybackSection.DOWNLOADS)
        compose.onNode(isFocused()).assert(hasText("Downloads"))
        press(Key.DirectionDown)
        compose.onNode(isFocused()).assert(hasText("Movies & TV"))
    }

    /** Highlights everything on the page. The rail is left out: resting on a section there opens its page. */
    private fun nothingCutOff() {
        val sections = setOf(
            "Search Settings", "Account & Profiles", "Watch Party", "Appearance", "Layout", "Sidebar", "Launcher", "Content & Addons",
            "Integrations", "Playback", "Discover", "Live TV", "Sports", "nuTube", "Music", "On Demand", "Calendar",
            "Remotes & Buttons", "VPN", "Advanced", "About", "Debug"
        )
        compose.assertNothingCutOff(skip = { it in sections }) {
            compose.mainClock.advanceTimeBy(1_000)
            compose.waitForIdle()
        }
    }

    @Test fun `nothing on Appearance is cut off`() {
        open(SettingsCategory.APPEARANCE)
        nothingCutOff()
    }

    @Test fun `nothing on Integrations is cut off`() {
        open(SettingsCategory.INTEGRATION)
        nothingCutOff()
    }

    @Test fun `nothing in Downloads is cut off`() {
        open(SettingsCategory.PLAYBACK, section = PlaybackSection.DOWNLOADS)
        nothingCutOff()
    }

    @Test fun `nothing in Seek Thumbnails is cut off, nor in its Seekr key box`() {
        SeekThumbSettings.update(ApplicationProvider.getApplicationContext()) { it.copy(enabled = true) }
        open(SettingsCategory.PLAYBACK, section = PlaybackSection.SEEK_THUMBNAILS)
        nothingCutOff()
        compose.onNode(hasText("Seekr API Key") and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        compose.onNode(hasSetTextAction()).performTextInput("a-key") // The hint in the empty box lies under it on purpose
        nothingCutOff()
        compose.onNode(hasText("Cancel") and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onNode(hasText("Seekr API Key") and hasClickAction()).assert(hasText("Not set"))
    }
}
