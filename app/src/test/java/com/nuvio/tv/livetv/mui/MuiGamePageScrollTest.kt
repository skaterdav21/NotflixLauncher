package com.nuvio.tv.livetv.mui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import com.nuvio.tv.ui.theme.NuvioTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The game page keeps its place while you go along its tabs, however long the tab's page is. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MuiGamePageScrollTest {
    @get:Rule val compose = createComposeRule()

    private fun settle() { compose.mainClock.advanceTimeBy(800); compose.waitForIdle() }

    @Test
    fun `a long tab doesn't push the page up, and coming back up shows its top again`() {
        compose.setContent { NuvioTheme { MuiTheme {
            val state = rememberLazyListState()
            val top = rememberGamePageTop(state)
            GamePageColumn(Modifier.fillMaxSize(), state, showPreview = false, preview = {}) {
                item { MuiText("The game"); Spacer(Modifier.height(200.dp)) }
                item { Row(top) { MuiSubTab("Channels", true) {}; MuiSubTab("Table", false) {} } }
                items(20) { i -> MuiPill("Team $i", false, onClick = {}) }
            }
        } } }
        fun title() = compose.onNodeWithText("The game").getUnclippedBoundsInRoot().top
        settle()
        val before = title()
        compose.onNodeWithText("Channels").requestFocus(); settle()
        compose.onNodeWithText("Table").requestFocus(); settle()
        assertEquals(before, title())
        for (i in 0..8) { compose.onNodeWithText("Team $i").requestFocus(); settle() }
        assertTrue(compose.onNodeWithText("Team 8").getUnclippedBoundsInRoot().bottom < 540.dp)
        assertTrue(compose.onAllNodes(androidx.compose.ui.test.hasText("The game")).fetchSemanticsNodes().isEmpty() || title() < before)
        for (i in 7 downTo 0) { compose.onNodeWithText("Team $i").requestFocus(); settle() }
        compose.onNodeWithText("Table").requestFocus(); settle()
        assertEquals(before, title())
    }
}
