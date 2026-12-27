package com.nuvio.tv.livetv.sync

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performSemanticsAction
import com.nuvio.tv.ui.testing.asTelevision
import com.nuvio.tv.ui.testing.assertNothingCutOff
import com.nuvio.tv.ui.theme.NuvioTheme
import io.mockk.coEvery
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

/** Setup Sync's pop-ups for its own server, with the remote: every step fits, highlighted and not, in a language with long words. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "de-w960dp-h540dp-land-television-xhdpi", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SetupVaultDialogsTest {
    @get:Rule val compose = createComposeRule()

    private val remote = object : InputModeManager {
        override val inputMode = InputMode.Keyboard
        override fun requestInputMode(inputMode: InputMode) = true
    }

    private fun vault(join: SetupJoin? = null, approval: SetupApproval? = null, others: Int = 2, removes: Boolean = true) = mockk<SetupVault>(relaxed = true) {
        every { this@mockk.join } returns MutableStateFlow(join)
        every { this@mockk.approval } returns MutableStateFlow(approval)
        coEvery { devices() } returns listOf(SetupDevice("a", "Fernseher im Wohnzimmer", 0, here = true)) +
            List(others) { SetupDevice("b$it", "Fernseher im Schlafzimmer oben links $it", 1_766_000_000_000L) }
        coEvery { remove(any()) } returns removes
        coEvery { newCode() } returns "ABCDE-FGHJK-MNPQR-STVWX-YZ012-3"
    }

    private fun fits(content: @Composable () -> Unit) {
        asTelevision()
        compose.setContent { NuvioTheme { CompositionLocalProvider(LocalInputModeManager provides remote, content = content) } }
        settle()
        compose.assertNothingCutOff { settle() }
    }

    private fun settle() {
        compose.mainClock.autoAdvance = false
        repeat(8) { compose.mainClock.advanceTimeBy(100); ShadowLooper.idleMainLooper() }
    }

    @Test fun `waiting to be let in`() = fits { SetupJoinDialog(vault(SetupJoin())) }
    @Test fun `a wrong recovery code`() = fits { SetupJoinDialog(vault(SetupJoin(wrongCode = true))) }
    @Test fun `comparing numbers`() = fits { SetupJoinDialog(vault(SetupJoin(digits = "123456"))) }
    @Test fun `confirmed here`() = fits { SetupJoinDialog(vault(SetupJoin(digits = "123456", confirmed = true))) }
    @Test fun `letting a device in`() = fits { SetupApproveDialog(vault(approval = SetupApproval())) {} }
    @Test fun `letting a device in compares numbers`() = fits { SetupApproveDialog(vault(approval = SetupApproval(digits = "123456"))) {} }
    @Test fun `letting a device in failed`() = fits { SetupApproveDialog(vault(approval = SetupApproval(message = "Nicht erreichbar"))) {} }
    @Test fun `the note after moving`() = fits { SetupMovedDialog(vault()) {} }
    @Test fun `a recovery code, before and after it is made`() {
        fits { SetupCodeDialog(vault()) {} }
        compose.onNode(hasText("Neuen Code anzeigen") and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        settle()
        compose.onNode(hasText("ABCDE-FGHJK-MNPQR-STVWX-YZ012-3")).assertExists()
        compose.assertNothingCutOff { settle() }
    }

    private fun choose(text: String) {
        compose.onNode(hasText(text, substring = true) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        settle()
        compose.assertNothingCutOff { settle() }
    }

    @Test fun `no other device yet`() = fits { SetupDevicesDialog(vault(others = 0)) {} }

    @Test fun `removing a lost device, then a new recovery code`() {
        fits { SetupDevicesDialog(vault()) {} }
        choose("oben links 1")
        choose("Ger\u00e4t entfernen")
        choose("Wiederherstellungscode")
        choose("Neuen Code anzeigen")
        compose.onNode(hasText("ABCDE-FGHJK-MNPQR-STVWX-YZ012-3")).assertExists()
    }

    @Test fun `a device that couldn't be removed`() {
        fits { SetupDevicesDialog(vault(removes = false)) {} }
        choose("oben links 0")
        choose("Ger\u00e4t entfernen")
        compose.onNode(hasText("Ger\u00e4t entfernen") and hasClickAction()).assertExists()
    }
}
