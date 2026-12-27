package com.nuvio.tv.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.hasRequestFocusAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.requestFocus
import com.nuvio.tv.R
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.ui.LiveTvSettingsViewModel
import com.nuvio.tv.livetv.sync.CloudSyncState
import com.nuvio.tv.livetv.sync.DriveSyncState
import com.nuvio.tv.livetv.sync.LiveTvCloudSync
import com.nuvio.tv.livetv.sync.SetupVault
import com.nuvio.tv.settings.sharing.SharingLaunch
import com.nuvio.tv.settings.sharing.SharingRules
import com.nuvio.tv.settings.sharing.SharingViewModel
import com.nuvio.tv.ui.screens.setup.SetupSyncPage
import com.nuvio.tv.ui.testing.asTelevision
import com.nuvio.tv.ui.testing.assertNothingCutOff
import com.nuvio.tv.ui.theme.NuvioTheme
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/** Setup Sync with our own server, on a TV and in a language with long words: its rows in Settings and its page in the setup, highlighted and not. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "de-w960dp-h540dp-land-television-xhdpi", application = SettingsTestApp::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SetupSyncRowsTest {
    @get:Rule val compose = createComposeRule()

    private val remote = object : InputModeManager {
        override val inputMode = InputMode.Keyboard
        override fun requestInputMode(inputMode: InputMode) = true
    }

    private fun sync(on: Boolean) = mockk<LiveTvCloudSync>(relaxed = true) {
        val vault = mockk<SetupVault>(relaxed = true) {
            every { join } returns MutableStateFlow(null)
            every { approval } returns MutableStateFlow(null)
            every { hasCode } returns MutableStateFlow(if (on) false else null)
            every { erasedAt } returns MutableStateFlow(if (on) 1_766_000_000_000L else null)
        }
        every { this@mockk.vault } returns vault
        every { state } returns MutableStateFlow(CloudSyncState(available = true, signedIn = on, enabled = on, checked = on))
        every { enabledParts } returns MutableStateFlow(emptySet())
        every { connection } returns MutableStateFlow(DriveSyncState(connected = on))
    }

    private fun show(content: @Composable () -> Unit) {
        asTelevision()
        compose.setContent {
            NuvioTheme { CompositionLocalProvider(LocalInputModeManager provides remote) { Box(Modifier.fillMaxSize().background(NuvioTheme.colors.Background)) { content() } } }
        }
        settle()
    }

    private fun settle() {
        compose.mainClock.autoAdvance = false
        repeat(8) { compose.mainClock.advanceTimeBy(100); ShadowLooper.idleMainLooper() }
    }

    private fun settingsRows(on: Boolean) {
        val sharing = mockk<SharingViewModel>(relaxed = true) {
            every { rules } returns MutableStateFlow(SharingRules())
            every { profileList } returns MutableStateFlow(emptyList())
            every { busy } returns MutableStateFlow(false)
            every { message } returns MutableStateFlow(null)
            every { profileManager } returns mockk<ProfileManager>(relaxed = true) { every { activeProfileId } returns MutableStateFlow(1) }
        }
        val cloud = sync(on)
        val live = mockk<LiveTvSettingsViewModel>(relaxed = true) {
            every { cloudSync } returns cloud
            every { settings } returns MutableStateFlow(LiveTvSettings())
        }
        SharingLaunch.pending.value = SharingLaunch.Mode.SYNC
        show { SharingSettingsContent(onBack = {}, vm = sharing, live = live) }
    }

    private fun row(text: String) {
        compose.mainClock.autoAdvance = true // Scrolling waits for the clock
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text, substring = true))
        settle()
        compose.onNode(hasText(text, substring = true) and hasRequestFocusAction()).requestFocus()
        settle()
        compose.assertNothingCutOff { settle() }
    }

    @Test fun `the rows while it is on`() {
        settingsRows(on = true)
        row(text(R.string.setup_vault_keep))
        row(text(R.string.setup_vault_add_note))
        row(text(R.string.setup_vault_devices_note))
        row(text(R.string.setup_vault_code_note))
        compose.onNode(hasText(text(R.string.setup_vault_no_code))).assertExists()
        row(text(R.string.setup_vault_turn_off_note))
    }

    @Test fun `the rows while it is off`() {
        settingsRows(on = false)
        row(text(R.string.iptv_settings_turn_on))
    }

    @Test fun `the setup's page before it is turned on`() {
        val sync = sync(on = false)
        show { SetupSyncPage(sync, onBack = {}, onDone = {}) }
        compose.assertNothingCutOff { settle() }
    }

    @Test fun `the setup's page once it is on`() {
        val sync = sync(on = true)
        show { SetupSyncPage(sync, onBack = {}, onDone = {}) }
        compose.assertNothingCutOff { settle() }
    }

    private fun text(id: Int) = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>().getString(id)
}
