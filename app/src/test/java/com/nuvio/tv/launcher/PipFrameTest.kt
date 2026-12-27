package com.nuvio.tv.launcher

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.nuvio.tv.ui.theme.NuvioTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The picture-in-picture window as drawn: its buttons, and the slide between spots. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television", application = android.app.Application::class)
class PipFrameTest {
    @get:Rule val compose = createComposeRule()

    private var room by mutableStateOf(0.dp)

    @Before fun show() {
        PipWindow.onShowing(true)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            NuvioTheme {
                Box(Modifier.fillMaxSize()) { PipFrame(playing = true, startRoom = room) { Box(Modifier.fillMaxSize().testTag("picture")) } }
            }
        }
        settle()
    }

    @After fun hide() = PipWindow.onShowing(false)

    private fun settle(ms: Long = 1_000) {
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(ms)
        compose.waitForIdle()
    }

    private fun left() = compose.onNodeWithTag("picture").getUnclippedBoundsInRoot().left.value

    @Test fun `the buttons are up only while the window has the highlight, pause first`() {
        compose.onNodeWithContentDescription("Pause").assertDoesNotExist()
        PipWindow.focus()
        settle()
        compose.onNodeWithContentDescription("Pause").assertIsDisplayed().assertIsSelected()
        PipWindow.press(PipControl.MOVE)
        settle()
        compose.onNodeWithContentDescription("Pause").assertDoesNotExist()
    }

    @Test fun `it says how to get to it for ten seconds`() {
        compose.onNodeWithText(HINT).assertIsDisplayed()
        settle(8_000)
        compose.onNodeWithText(HINT).assertIsDisplayed()
        settle(4_000) // the ten seconds, then its fade
        compose.onNodeWithText(HINT).assertDoesNotExist()
    }

    @Test fun `the hint is over once the window has been reached`() {
        PipWindow.focus()
        settle()
        compose.onNodeWithText(HINT).assertDoesNotExist()
        PipWindow.leave()
        settle()
        compose.onNodeWithText(HINT).assertDoesNotExist()
    }

    @Test fun `on the left it stays clear of the classic side menu`() {
        repeat(2) { PipWindow.move(-1, 0) }
        settle()
        val alone = left()
        room = 72.dp
        settle()
        assertEquals(alone + 72f, left(), 1f)
        assertTrue("${left()}", left() > 72f)
    }

    @Test fun `a move slides across quickly instead of jumping`() {
        val start = left()
        val dx = if (PipWindow.spot.column == 0) 1 else -1
        PipWindow.focus()
        PipWindow.move(dx, 0)
        settle(80)
        val midway = left()
        settle(400)
        val end = left()
        settle()
        assertTrue("$start $midway $end", (midway - start) * dx > 1f && (end - midway) * dx > 1f)
        assertEquals("still sliding after half a second", left(), end, 1f)
    }

    private companion object {
        const val HINT = "Hold Back for Controls"
    }
}
