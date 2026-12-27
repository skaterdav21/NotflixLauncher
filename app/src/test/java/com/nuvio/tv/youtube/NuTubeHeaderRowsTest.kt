package com.nuvio.tv.youtube

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import com.nuvio.tv.ui.theme.NuvioTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The rows above nuTube's cards while the search is open: recent searches, then Pinned. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real text sizes
class NuTubeHeaderRowsTest {
    @get:Rule val compose = createComposeRule()

    private val first = FocusRequester()
    private val long = "a long search that would grow a good way over the one beside it"

    @Before fun show() {
        compose.setContent {
            NuvioTheme {
                Column(Modifier.fillMaxSize()) {
                    // The page's header leaves this gap under itself.
                    Column(Modifier.padding(bottom = HEADER_GAP)) {
                        SuggestionRow(listOf(long, "second"), recent = true, first, null, null, {}, {})
                    }
                    NuTubePinnedLine(
                        listOf(NuTubePinnedChannels.Pin("1", "A Channel")), emptyList(), FocusRequester(), null, null, {}, {}, {}, { _, _ -> }
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private fun pill(text: String) = compose.onNode(hasText(text) and hasClickAction())

    @Test fun `a focused suggestion keeps its size, clear of the one beside it and of the page's edge`() {
        val before = pill(long).fetchSemanticsNode().boundsInRoot
        compose.runOnIdle { first.requestFocus() }
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        pill(long).assertIsFocused()
        val now = pill(long).fetchSemanticsNode().boundsInRoot
        assertEquals(before, now)
        assertTrue(now.left > 0f && now.right < pill("second").fetchSemanticsNode().boundsInRoot.left)
    }

    @Test fun `the rows are evenly spaced, and Pinned is an icon beside pills of the same height`() {
        val label = compose.onNodeWithText("Your recent searches").getUnclippedBoundsInRoot()
        val chip = pill(long).getUnclippedBoundsInRoot()
        val pin = pill("A Channel").getUnclippedBoundsInRoot()
        assertEquals(HEADER_GAP.value, (chip.top - label.bottom).value, 1f)
        assertEquals(HEADER_GAP.value, (pin.top - chip.bottom).value, 1f)
        assertEquals((chip.bottom - chip.top).value, (pin.bottom - pin.top).value, 1f)
        compose.onNodeWithContentDescription("Pinned").assertExists()
        compose.onNodeWithText("Pinned").assertDoesNotExist()
    }
}
