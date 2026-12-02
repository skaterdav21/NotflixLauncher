package com.notflix.mobile.settings

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.notflix.mobile.ReviewProfileFixture
import com.notflix.mobile.shell.NotflixFullScreenHost
import com.notflix.mobile.shell.NotflixFullScreens
import com.notflix.mobile.shell.NotflixOpenScreens
import com.nuvio.app.features.settings.*
import com.nuvio.app.features.player.PlayerSettingsUiState
import kotlinx.coroutines.flow.emptyFlow
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en")
class NotflixSettingsWorkspaceUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @After fun tearDown() { NotflixOpenScreens.closeAll(); NotflixFullScreens.open.clear() }

    private fun open(label: String) {
        compose.onNodeWithTag("settings-content").performScrollToNode(hasText(label))
        compose.onNodeWithText(label).performClick()
    }

    @Composable private fun Workspace(initial: SettingsPage = SettingsPage.Root, selected: Boolean = true, downloads: () -> Unit = {}) {
        MaterialTheme {
            NotflixSettingsWorkspace(initial, emptyFlow(), null, null, {}, null, null, downloads, false, selected) { page, _ ->
                item { Text("existing:${page.name}") }
            }
            NotflixFullScreenHost()
        }
    }

    @Test fun settings_reopens_at_root_after_switching_tabs() {
        var selected by mutableStateOf(true)
        compose.setContent { Workspace(selected = selected) }
        open("Playback")
        open("Advanced options")
        compose.runOnIdle { selected = false }
        compose.waitForIdle()
        compose.runOnIdle { selected = true }
        compose.onNodeWithText("Profile & account").assertExists()
        compose.onNodeWithText("existing:PlaybackAudio").assertDoesNotExist()
    }

    @Test fun section_navigation_back_and_recreation_keep_the_same_destination() {
        val restore = StateRestorationTester(compose)
        restore.setContent { Workspace() }
        open("Playback")
        open("Advanced options")
        compose.onNodeWithTag("settings-content").performScrollToNode(hasTestTag("setting.navigate.PlaybackAudio"))
        compose.onNodeWithTag("setting.navigate.PlaybackAudio").performSemanticsAction(SemanticsActions.RequestFocus)
        compose.onNodeWithTag("setting.navigate.PlaybackAudio").assertIsFocused().performClick()
        compose.onNodeWithText("existing:PlaybackAudio").assertExists()
        restore.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("existing:PlaybackAudio").assertExists()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Audio").assertExists()
        compose.onNodeWithTag("setting.navigate.PlaybackAudio").assertIsFocused()
        compose.onNodeWithText("existing:PlaybackAudio").assertDoesNotExist()
    }

    @Test fun changing_width_keeps_the_shared_route_and_uses_two_panels_only_on_tablet() {
        var tablet by mutableStateOf(false)
        compose.setContent {
            Column(Modifier.requiredSize(if (tablet) 900.dp else 400.dp, 650.dp)) { Workspace(SettingsPage.PlaybackAudio) }
        }
        compose.onNodeWithText("existing:PlaybackAudio").assertExists()
        compose.onNodeWithTag("settings-sidebar").assertDoesNotExist()
        compose.runOnIdle { tablet = true }
        compose.onNodeWithTag("settings-sidebar").assertExists()
        compose.onNodeWithText("existing:PlaybackAudio").assertExists()
    }

    @Test fun downloads_uses_the_supplied_existing_route() {
        var opens = 0
        compose.setContent { Workspace(SettingsPage.About) { opens++ } }
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        open("Downloads")
        compose.runOnIdle { assertEquals(1, opens) }
    }

    @Test fun an_old_owners_navigation_is_not_inherited_by_the_next_profile() {
        val profiles = ReviewProfileFixture().also { it.select(1) }
        try {
            compose.setContent { Workspace() }
            open("Playback")
            open("Advanced options")
            open("Audio")
            compose.runOnIdle { profiles.select(2) }
            compose.onNodeWithText("existing:PlaybackAudio").assertDoesNotExist()
            compose.onNodeWithText("Profile & account").assertExists()
        } finally { profiles.close() }
    }

    @Test fun choices_are_full_screens_and_selecting_keeps_the_existing_callback() {
        var open by mutableStateOf(false)
        var selected = "a"
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalNotflixSettingsFrame provides rememberNotflixSettingsFrame()) {
                    SettingsNavigationRow(title = "Open choice", description = null, settingId = "test-choice",
                        isTablet = false, onClick = { open = true })
                    if (open) SettingsChoiceDialog("Choice", listOf("a", "b"), selected, { it },
                        onSelect = { selected = it; open = false }, onDismiss = { open = false })
                }
                NotflixFullScreenHost()
            }
        }
        compose.onNodeWithTag("setting.test-choice").performClick()
        compose.onNodeWithTag("notflix-full-screen").assertExists()
        compose.onNodeWithText("a").assertIsFocused().performKeyInput { pressKey(Key.DirectionUp) }
        compose.onNodeWithContentDescription("Back").assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithText("a").assertIsFocused().performKeyInput { pressKey(Key.DirectionUp); pressKey(Key.DirectionUp) }
        compose.onNodeWithTag("setting.test-choice").assertIsNotFocused()
        compose.onNodeWithContentDescription("Back").assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithText("a").performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithText("b").assertIsFocused().performKeyInput { pressKey(Key.Enter) }
        compose.onNodeWithTag("notflix-full-screen").assertDoesNotExist()
        compose.onNodeWithTag("setting.test-choice").assertIsFocused()
        compose.runOnIdle { assertEquals("b", selected) }
    }

    @Test fun nuvio_keeps_its_original_dialog_and_ignores_notflix_row_filters() {
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalNotflixSettingsRows provides NotflixSettingsPart(SettingsPage.PlaybackAudio, emptySet())) {
                    SettingsNavigationRow(title = "Nuvio field", description = "value", settingId = "unchanged", isTablet = false, onClick = {})
                    SettingsChoiceDialog("Nuvio choice", listOf("a"), "a", { it }, onSelect = {}, onDismiss = {})
                }
                NotflixFullScreenHost()
            }
        }
        compose.onNodeWithText("Nuvio field").assertExists()
        compose.onNodeWithTag("notflix-full-screen").assertDoesNotExist()
        compose.onNode(isDialog()).assertExists()
    }

    @Test fun cancelling_reset_invokes_no_setter() {
        var writes = 0
        var dismissed = false
        compose.setContent {
            MaterialTheme {
                NotflixSettingsResetConfirmation(NotflixSettingsSection.SYSTEM, { dismissed = true },
                    listOf(NotflixSettingsResetAction("test", NotflixSettingsSection.SYSTEM.title) { writes++ }))
            }
        }
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertEquals(0, writes); assertEquals(true, dismissed) }
    }

    @Test fun relocated_audio_fields_keep_the_external_player_restriction() {
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalNotflixSettingsFrame provides rememberNotflixSettingsFrame(),
                    LocalNotflixSettingsRows provides NotflixSettingsPart(SettingsPage.PlaybackAudio, NotflixSettingsCatalog.audio)) {
                    PlaybackAudioSettings(false, PlayerSettingsUiState(externalPlayerEnabled = true))
                }
            }
        }
        compose.onNodeWithTag("setting.PlaybackAudioSettings.settings_playback_preferred_audio_language").assertIsNotEnabled()
        compose.onNodeWithTag("setting.PlaybackAudioSettings.settings_playback_secondary_audio_language").assertIsNotEnabled()
        compose.onNodeWithText("Remember Audio Delay per Device").assertDoesNotExist()
    }

    @Test fun basic_playback_keeps_thresholds_in_advanced_options() {
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalNotflixSettingsFrame provides rememberNotflixSettingsFrame(),
                    LocalNotflixSettingsRows provides NotflixSettingsPart(SettingsPage.PlaybackUpNext, NotflixSettingsCatalog.next)) {
                    PlaybackUpNextSettings(false, PlayerSettingsUiState())
                }
            }
        }
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)).assertCountEquals(0)
        compose.onAllNodes(hasClickAction()).assertCountEquals(1)
        compose.onNodeWithText("Auto-play next episode", substring = true, ignoreCase = true).assertExists()
    }

    @Test fun nuvio_keeps_its_original_threshold_slider() {
        compose.setContent { MaterialTheme { PlaybackUpNextSettings(false, PlayerSettingsUiState()) } }
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)).assertCountEquals(1)
    }

    @Test fun internal_headers_keep_their_back_action_with_a_native_navigation_parent() {
        compose.setContent {
            CompositionLocalProvider(com.nuvio.app.navigation.LocalUseNativeNavigation provides true) {
                Workspace(SettingsPage.PlaybackAudio)
            }
        }
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("existing:PlaybackAudio").assertDoesNotExist()
        compose.onNodeWithText("Audio").assertExists()
    }

    @Test fun an_inactive_settings_entry_cannot_cover_another_screen_or_restore_focus_into_it() {
        var active by mutableStateOf(true)
        var open by mutableStateOf(false)
        compose.setContent {
            MaterialTheme {
                Column {
                    CompositionLocalProvider(com.nuvio.app.core.ui.LocalScreenActive provides active) {
                        CompositionLocalProvider(LocalNotflixSettingsFrame provides rememberNotflixSettingsFrame()) {
                            SettingsNavigationRow(title = "Origin", description = null, settingId = "origin", isTablet = false, onClick = { open = true })
                            if (open) SettingsChoiceDialog("Choice", listOf("a"), "a", { it }, onSelect = {}, onDismiss = { open = false })
                        }
                    }
                    if (!active) Button(onClick = {}) { Text("Next screen") }
                }
                NotflixFullScreenHost()
            }
        }
        compose.onNodeWithText("Origin").performClick()
        compose.onNodeWithTag("notflix-full-screen").assertExists()
        compose.runOnIdle { active = false }
        compose.onNodeWithTag("notflix-full-screen").assertDoesNotExist()
        compose.onNodeWithText("Next screen").performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
        compose.runOnIdle { open = false }
        compose.onNodeWithText("Next screen").assertIsFocused()
        compose.runOnIdle { active = true }
        compose.onNodeWithTag("setting.origin").assertIsFocused()
    }
}
