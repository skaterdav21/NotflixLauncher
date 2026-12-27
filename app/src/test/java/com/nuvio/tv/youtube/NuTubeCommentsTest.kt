package com.nuvio.tv.youtube

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.nuvio.tv.ui.theme.NuvioTheme
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The comments panel over a nuTube video, driven by the remote's keys. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NuTubeCommentsTest {
    @get:Rule val compose = createComposeRule()

    private fun comment(author: String, text: String, likes: String?, replies: String? = null) = YtComment(
        author = author, text = text, published = "4 months ago", likes = likes, replyCount = replies,
        replyKey = replies?.let { "replies-$author" }, liked = false
    )

    private val state = MutableStateFlow(
        YtPlayerState(
            comments = listOf(
                comment("@first", "The first comment, long enough to run over more than one line of the panel.", "1.2K", "16"),
                comment("@second", "One reply here", "3", "1"),
                comment("@third", "No replies", null),
                comment("@worded", "Worded by YouTube", null, "5\u00A0replies")
            ),
            signedIn = true
        )
    )

    private val viewModel = mockk<YouTubePlayerViewModel>(relaxed = true) {
        every { state } returns this@NuTubeCommentsTest.state
        every { loadReplies(any()) } answers {
            this@NuTubeCommentsTest.state.value = this@NuTubeCommentsTest.state.value.copy(
                replies = listOf(comment("@reply1", "A reply", "4"), comment("@reply2", "Another reply", null))
            )
        }
    }

    /** A mock runs none of the class's own set-up, and the panel's default arguments read this. */
    @Before
    fun setUp() {
        YouTubePlayerViewModel::class.java.getDeclaredField("_state").apply { isAccessible = true }.set(viewModel, state)
    }

    private fun press(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    @Test
    fun `a comment opens its replies under it, and the sort is above`() {
        compose.setContent {
            NuvioTheme {
                Box(Modifier.fillMaxSize().background(Color.DarkGray)) {
                    YouTubePlayerPanel("v", viewModel, onClose = {}, onOpenChannel = { _, _ -> }, startInComments = true)
                }
            }
        }
        compose.onNodeWithText("@first • 4 months ago").assertIsDisplayed()
        compose.onNodeWithText("16 replies").assertIsDisplayed()
        compose.onNodeWithText("1 reply").assertIsDisplayed()
        compose.onNodeWithText("5\u00A0replies").assertExists()

        press(Key.DirectionCenter)
        verify { viewModel.loadReplies("replies-@first") }
        compose.onNodeWithText("@first • 4 months ago").assertIsDisplayed()
        compose.onNodeWithText("Another reply").assertIsDisplayed()
        compose.onNodeWithText("16 replies").assertDoesNotExist()

        press(Key.Back)
        compose.onNodeWithText("16 replies").assertIsDisplayed()
        press(Key.DirectionUp)
        press(Key.DirectionRight)
        verify { viewModel.loadComments(newest = true) }
    }

    @Test
    fun `holding OK likes a reply, a short press doesn't`() {
        compose.setContent {
            NuvioTheme {
                Box(Modifier.fillMaxSize().background(Color.DarkGray)) {
                    YouTubePlayerPanel("v", viewModel, onClose = {}, onOpenChannel = { _, _ -> }, startInComments = true)
                }
            }
        }
        press(Key.DirectionCenter)
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        verify(exactly = 0) { viewModel.toggleCommentLike(any()) }

        // Before the first key repeat would come: some remotes never send them.
        compose.onRoot().performKeyInput { keyDown(Key.DirectionCenter) }
        compose.waitForIdle()
        verify(exactly = 0) { viewModel.toggleCommentLike(any()) }
        compose.mainClock.advanceTimeBy(400)
        compose.waitForIdle()
        verify(exactly = 1) { viewModel.toggleCommentLike(match { it.author == "@reply1" }) }
        compose.onRoot().performKeyInput { keyUp(Key.DirectionCenter) }
        verify(exactly = 1) { viewModel.toggleCommentLike(any()) }
    }
}
