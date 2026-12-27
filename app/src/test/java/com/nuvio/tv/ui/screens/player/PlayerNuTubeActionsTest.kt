package com.nuvio.tv.ui.screens.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.youtube.NuTubeRepeat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** nuTube's buttons over the video: which show at first, and what More Actions slides out. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlayerNuTubeActionsTest {
    @get:Rule val compose = createComposeRule()

    private val first = FocusRequester()
    private val remote = object : InputModeManager {
        override val inputMode = InputMode.Keyboard
        override fun requestInputMode(inputMode: InputMode) = true
    }

    private fun show(playlist: Boolean) {
        val press = {}
        compose.setContent {
            NuvioTheme {
                CompositionLocalProvider(LocalInputModeManager provides remote) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        PlayerNuTubeActions(
                            live = false, actionsFocusRequester = first, down = FocusRequester(),
                            onShowSpeedDialog = press, onShowYouTubeRecommendations = press, onShowYouTubeDescription = press,
                            youtubeSubscribed = true, onYouTubeSubscribe = press, youtubeLiked = false, youtubeDisliked = false,
                            onYouTubeLike = press, onYouTubeDislike = press, onYouTubeComments = press, onYouTubeDownload = press,
                            onYouTubeChannel = press, onYouTubeHideChannel = press, youtubeChannelHidden = false, youtubeChannelImage = null,
                            onYouTubeChat = null, youtubeChatOn = false, onYouTubeLoop = press, onYouTubeCarryOn = {},
                            youtubeRepeat = NuTubeRepeat.NEXT, onYouTubeQuality = press,
                            onYouTubePrevious = press.takeIf { playlist }, onYouTubeNext = press.takeIf { playlist }, onResetHideTimer = press,
                        )
                    }
                }
            }
        }
        compose.runOnIdle { first.requestFocus() }
    }

    private fun buttons() = compose.onAllNodes(hasClickAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.ContentDescription))
        .fetchSemanticsNodes().sortedBy { it.boundsInRoot.left }.map { it.config[SemanticsProperties.ContentDescription].first() }

    private fun focused() = compose.onNode(isFocused()).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)?.first()
    private fun press(key: Key, times: Int = 1) = repeat(times) { compose.onRoot().performKeyInput { pressKey(key) }; compose.waitForIdle() }

    private val always = listOf(
        "Channel", "Like", "Dislike", "Comments", "Subscribed", "Playback speed", "Play Audio in Background", "Picture-in-Picture"
    )

    @Test fun `a single video has no previous and next, and the rest is behind More Actions`() {
        show(playlist = false)
        assertEquals(always + "More Actions", buttons())
        press(Key.DirectionRight, times = always.size - 1)
        assertEquals("More Actions", focused())
        press(Key.DirectionCenter)
        val extra = listOf("Video Quality", "Chapters and Related", "Description", "Download", "Play the Next Video", "Hide This Channel")
        assertEquals(always + extra + "Close More Actions", buttons())
        press(Key.DirectionLeft, times = extra.size)
        assertEquals("Video Quality", focused())
        assertTrue(compose.runOnIdle { NuTubeMoreActions.close() })
        compose.waitForIdle()
        assertEquals(always + "More Actions", buttons())
        assertEquals("Back leaves the highlight on the arrow", "More Actions", focused())
        assertFalse(NuTubeMoreActions.close())
    }

    @Test fun `a playlist's video starts with previous and next`() {
        show(playlist = true)
        assertEquals(listOf("Previous Video", "Next Video") + always + "More Actions", buttons())
    }
}
