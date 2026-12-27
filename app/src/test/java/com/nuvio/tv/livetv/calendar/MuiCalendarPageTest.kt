package com.nuvio.tv.livetv.calendar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import com.nuvio.tv.livetv.mui.MuiPill
import com.nuvio.tv.livetv.mui.MuiScale
import com.nuvio.tv.livetv.mui.MuiTheme
import com.nuvio.tv.livetv.record.ChannelSnapshot
import com.nuvio.tv.livetv.record.RecordingActionDialog
import com.nuvio.tv.livetv.record.RecordingSchedule
import com.nuvio.tv.livetv.record.ScheduledByDay
import com.nuvio.tv.ui.testing.assertNothingCutOff
import com.nuvio.tv.ui.testing.assertTapsFit
import com.nuvio.tv.ui.theme.NuvioTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val TV = "w960dp-h540dp-land-television-xhdpi"
private const val PHONE = "w411dp-h891dp-port-xhdpi"

/** The Calendar's two lines of tabs, and Recordings' Scheduled list. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = TV, application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MuiCalendarPageTest {
    @get:Rule val compose = createComposeRule()

    private fun text(id: Int) = RuntimeEnvironment.getApplication().getString(id)
    private fun settle() { compose.mainClock.advanceTimeBy(600); compose.waitForIdle() }
    private fun press(key: Key) { compose.onRoot().performKeyInput { pressKey(key) }; settle() }

    @Composable
    private fun Page(filter: String? = "Movies", views: Boolean = true, onFilter: () -> Unit = {}) = NuvioTheme { MuiTheme { MuiScale {
        MuiCalendarChrome(
            viewsShown = views, view = "WEEK", onView = {}, filter = filter, onFilter = onFilter,
            tabs = listOf(R.string.calendar_upcoming, R.string.iptv_calendar_airing_today, R.string.iptv_calendar_following).mapIndexed { i, t -> MuiCalTabItem(text(t), i == 0, null) {} },
            clock = "Thu, Dec 24 · 10:07 PM", note = null, onSettings = {},
        ) {
            // Far to the right, where the gear is nearest.
            Row(Modifier.fillMaxWidth().padding(end = 40.dp), horizontalArrangement = Arrangement.End) { MuiPill("A show", false, onClick = {}) }
        }
    } } }

    @Test
    fun `up goes to the view you are on, then to the tab you are on`() {
        compose.setContent { Page() }
        compose.onNodeWithText("A show").requestFocus()
        settle()
        press(Key.DirectionUp)
        compose.onNodeWithText(text(R.string.iptv_calendar_view_week)).assertIsFocused()
        press(Key.DirectionUp)
        compose.onNodeWithText(text(R.string.calendar_upcoming)).assertIsFocused()
        press(Key.DirectionDown)
        compose.onNodeWithText(text(R.string.iptv_calendar_view_week)).assertIsFocused()
    }

    @Test
    fun `with no views up still reaches the filter, and then the tab`() {
        compose.setContent { Page(views = false) }
        compose.onNodeWithText("A show").requestFocus()
        settle()
        press(Key.DirectionUp)
        compose.onNodeWithText("Movies", substring = true).assertIsFocused()
        press(Key.DirectionUp)
        compose.onNodeWithText(text(R.string.calendar_upcoming)).assertIsFocused()
    }

    @Test
    fun `the filter is one button`() {
        var asked = 0
        compose.setContent { Page { asked++ } }
        compose.onNodeWithText("Movies", substring = true).requestFocus()
        settle()
        press(Key.DirectionCenter)
        assertEquals(1, asked)
    }

    @Test
    fun `nothing is cut off or covered`() {
        compose.setContent { Page() }
        compose.assertNothingCutOff { settle() }
    }

    @Test
    @Config(qualifiers = "de-$TV")
    fun `nor in a language with long names`() {
        compose.setContent { Page() }
        compose.assertNothingCutOff { settle() }
    }

    @Test
    @Config(qualifiers = PHONE)
    fun `a finger reaches everything on a phone`() {
        compose.setContent { Page() }
        settle()
        compose.assertTapsFit()
    }

    private fun schedule(id: String, day: Int) = RecordingSchedule(
        id = id, channel = ChannelSnapshot("k", "s", "FX", null, "http://x", emptyMap(), null), title = id, episode = null, description = null,
        startMs = System.currentTimeMillis() + day * 86_400_000L, stopMs = System.currentTimeMillis() + day * 86_400_000L + 1_800_000L, useCatchup = false,
    )

    @Test
    fun `left goes back a day in Scheduled, and out of the list on the first`() {
        compose.setContent { NuvioTheme { MuiTheme { Row {
            MuiPill("Menu", false, onClick = {})
            ScheduledByDay(listOf(schedule("One", 1), schedule("Two", 2)), { null }, { "FX" }, { null }, { "Series" }, false, Modifier) {}
        } } } }
        compose.onNodeWithText("Two").requestFocus()
        settle()
        press(Key.DirectionLeft)
        repeat(3) { settle() }
        assertTrue(compose.onAllNodes(hasText("One")).fetchSemanticsNodes().single().config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Focused) { false })
        press(Key.DirectionLeft)
        compose.onNodeWithText("Menu").assertIsFocused()
    }

    @Test
    fun `asking before a stop starts on Cancel`() {
        var stopped = 0
        var closed = 0
        compose.setContent { NuvioTheme { MuiTheme {
            RecordingActionDialog("Stop Recording", "The News", listOf("Cancel" to { closed++; Unit }, "Stop Recording " to { stopped++; Unit }), onDismiss = {})
        } } }
        repeat(3) { settle() }
        compose.onNodeWithText("Cancel").assertIsFocused()
        compose.onNodeWithText("Cancel").performKeyInput { pressKey(Key.DirectionCenter) }
        settle()
        assertEquals(1, closed)
        assertEquals(0, stopped)
    }
}
