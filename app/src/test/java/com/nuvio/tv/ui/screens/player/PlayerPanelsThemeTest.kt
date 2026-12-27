package com.nuvio.tv.ui.screens.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import com.nuvio.tv.data.local.SubtitleStyleSettings
import com.nuvio.tv.domain.model.AppSkin
import com.nuvio.tv.ui.testing.asTelevision
import com.nuvio.tv.ui.testing.assertNothingCutOff
import com.nuvio.tv.ui.theme.NuvioTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/** The player's panels in every theme: each button can be highlighted and is in full view then. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-mdpi", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlayerPanelsThemeTest(private val skin: AppSkin) {
    @get:Rule val compose = createComposeRule()

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun skins() = AppSkin.entries.map { arrayOf<Any>(it) }
    }

    private val remote = object : InputModeManager {
        override val inputMode = InputMode.Keyboard
        override fun requestInputMode(inputMode: InputMode) = true
    }

    private fun settle() {
        compose.mainClock.autoAdvance = false
        repeat(6) { compose.mainClock.advanceTimeBy(100); ShadowLooper.idleMainLooper() }
    }

    private fun check(buttons: Int, panel: @Composable () -> Unit) {
        asTelevision()
        compose.setContent {
            NuvioTheme(launcherSkin = skin) {
                CompositionLocalProvider(LocalInputModeManager provides remote) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { panel() }
                }
            }
        }
        settle()
        val found = compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().size
        assertTrue("$found buttons, expected at least $buttons", found >= buttons)
        compose.assertNothingCutOff { settle() }
    }

    @Test
    fun `the chapters`() = check(5) {
        val first = remember { FocusRequester() }
        ChaptersSidePanel(
            chapters = List(5) { PlayerChapter(it * 60_000L, "A chapter with quite a long name, number $it") },
            positionMs = 70_000, durationMs = 300_000, focusRequester = first, onChapterSelected = {}, onClose = {}
        )
    }

    @Test
    fun `the subtitle style panel`() = check(12) { SubtitleStyleSidePanel(SubtitleStyleSettings(), onEvent = {}) }

    @Test
    fun `the link that stopped`() = check(2) { DeadLinkOverlay(visible = true, onPlayNextBest = {}, onKeepWatching = {}) }

    @Test
    fun `the subtitle delay`() = check(2) {
        SubtitleDelayOverlay(
            subtitleDelayMs = 500, isResetButtonFocused = false, isSyncLineButtonFocused = false, isSliderFocused = false,
            onResetDelay = {}, onOpenSyncByLine = {},
            resetFocusRequester = remember { FocusRequester() }, syncLineFocusRequester = remember { FocusRequester() }
        )
    }
}
