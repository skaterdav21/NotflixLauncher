package com.nuvio.tv.mobile

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import com.nuvio.tv.ui.components.NuvioTab
import com.nuvio.tv.ui.screens.library.CloudRefreshButton
import com.nuvio.tv.ui.screens.library.LibraryViewMode
import com.nuvio.tv.ui.screens.library.LibraryViewModeRow
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.youtube.TabChip
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Rows of buttons on an upright phone: every name fits, and the open tab is on screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-port", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real text sizes
class PhoneRowsFitTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `Cloud Library's Refresh leaves Downloads its whole name`() {
        compose.setContent {
            NuvioTheme {
                LibraryViewModeRow(
                    listOf(LibraryViewMode.Saved, LibraryViewMode.Cloud), LibraryViewMode.Cloud, FocusRequester(), {},
                    trailing = {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            CloudRefreshButton(refreshing = false) {}
                            NuvioTab("Downloads", selected = false, onClick = {})
                        }
                    },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                )
            }
        }
        compose.onNodeWithContentDescription("Refresh cloud library").assertExists()
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("Downloads", useUnmergedTree = true).fetchSemanticsNode().config
            .getOrNull(SemanticsActions.GetTextLayoutResult)!!.action!!(layouts)
        assertFalse(layouts.single().isLineEllipsized(0))
        assertTrue(compose.onNodeWithText("Downloads").getUnclippedBoundsInRoot().right <= 395.dp)
    }

    @Test fun `the open tab is scrolled into view as the page opens`() {
        val names = List(9) { "A long tab $it" }
        compose.setContent {
            NuvioTheme {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    names.forEach { TabChip(it, selected = it == names.last()) {} }
                }
            }
        }
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        val open = compose.onNodeWithText(names.last()).getUnclippedBoundsInRoot()
        assertTrue("$open", open.left >= 0.dp && open.right <= 411.dp)
    }
}
