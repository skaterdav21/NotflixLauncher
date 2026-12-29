package com.nuvio.tv.ui.testing

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.Text
import com.nuvio.tv.domain.model.MetaCastMember
import com.nuvio.tv.ui.components.NUVIO_TAB_LIFT_ROOM
import com.nuvio.tv.ui.components.NuvioTab
import com.nuvio.tv.ui.components.nuvioLift
import com.nuvio.tv.ui.screens.player.PauseOverlay
import com.nuvio.tv.ui.screens.player.PauseScreenExtras
import com.nuvio.tv.ui.screens.player.PlaybackTimelineState
import kotlinx.coroutines.flow.MutableStateFlow
import com.nuvio.tv.ui.theme.NuvioTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** [assertNothingCutOff] sees what a person would, and the shared tab passes it with long names. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi", application = android.app.Application::class)
class NothingCutOffTest {
    @get:Rule val compose = createComposeRule()

    private val names = listOf("All", "Through the Year", "Create Your Own Channel With a Very Long Name")

    private fun settle() { compose.mainClock.advanceTimeBy(600); compose.waitForIdle() }

    private fun show(content: @Composable () -> Unit) {
        compose.setContent { NuvioTheme { Box(Modifier.fillMaxSize().padding(48.dp)) { content() } } }
        settle()
    }

    @Composable
    private fun Strip(room: Dp, gap: Dp, button: @Composable (String) -> Unit) =
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = room), Arrangement.spacedBy(gap)) { names.forEach { button(it) } } // clip-check: ok: too little room on purpose, for the test

    private fun failure() = assertThrows(AssertionError::class.java) { compose.assertNothingCutOff { settle() } }.message.orEmpty()

    @Test
    fun `a row without room at its ends is reported`() {
        show { Strip(room = 0.dp, gap = 40.dp) { name -> NuvioTab(name, false, {}) } }
        val message = failure()
        assertTrue(message, "\"All\" is cut off on the left" in message)
        assertTrue(message, "\"${names.last()}\" is cut off on the right" in message)
    }

    @Test
    fun `a button that grows over its neighbour is reported`() {
        show { Strip(room = 40.dp, gap = 8.dp) { name -> Button(onClick = {}) { Text(name) } } }
        val message = failure()
        assertTrue(message, "\"${names.last()}\" covers part of \"${names[1]}\"" in message)
    }

    @Test
    fun `a button over text is reported`() {
        show {
            Text("A line of words under the button")
            NuvioTab("Play", false, {})
        }
        assertTrue("lies over the text" in failure())
    }

    @Test
    fun `Nuvio's tabs keep clear of each other and of the row's ends, however long their names are`() {
        show { Strip(room = NUVIO_TAB_LIFT_ROOM, gap = 8.dp) { name -> NuvioTab(name, false, {}) } }
        compose.assertNothingCutOff { settle() }
    }

    @Test
    fun `a short button grows by a tenth and a long one by no more than 5 dp a side`() {
        assertEquals(1.1f, nuvioLift(60.dp), 0.001f)
        assertEquals(10f, 250f * (nuvioLift(250.dp) - 1f), 0.01f)
    }

    @Test
    fun `the pause screen shows the cast under the title`() {
        compose.setContent {
            NuvioTheme {
                PauseOverlay(
                    visible = true, onClose = {}, title = "A Show", logo = null, episodeTitle = "The Episode", season = 1, episode = 2,
                    year = "2020", type = "series", description = "What happens.",
                    cast = List(8) { MetaCastMember(name = "Actor $it") },
                    extras = PauseScreenExtras(), timeline = MutableStateFlow(PlaybackTimelineState(currentPosition = 60_000L, duration = 600_000L))
                )
            }
        }
        settle()
        compose.onNodeWithText("Actor 0").assertIsDisplayed()
        compose.onNodeWithText("What happens.").assertIsDisplayed()
    }
}
