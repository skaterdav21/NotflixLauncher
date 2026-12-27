package com.nuvio.tv.ui.screens.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import com.nuvio.tv.core.notification.LauncherNotificationItem
import com.nuvio.tv.ui.testing.asTelevision
import com.nuvio.tv.ui.testing.assertNothingCutOff
import com.nuvio.tv.ui.testing.assertTapsFit
import com.nuvio.tv.ui.theme.NuvioTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The bell's panel on Home: the quick settings panel's frame, card and Clear all. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi", application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NotificationsDrawerTest {
    @get:Rule val compose = createComposeRule()

    private val done = mutableListOf<String>()

    private fun item(n: Int) = LauncherNotificationItem(
        key = "n$n", packageName = "app$n", appName = "App $n with a long name", title = "Title $n that is long enough to be cut short at the end",
        text = "What it says, over two lines when it needs them, and no more than that however long it is.", postTime = 0L, isClearable = true
    )

    @Composable
    private fun Panel(start: List<LauncherNotificationItem>) {
        var items by remember { mutableStateOf(start) }
        Box(Modifier.fillMaxSize()) {
            HomeSidePanel {
                NotificationsDrawerContent(
                    items,
                    onNotificationClick = { done += "open ${it.key}" },
                    onDismissItem = { gone -> done += "clear ${gone.key}"; items = items - gone },
                    onClearAll = { done += "all"; items = emptyList() },
                    initialFocusRequester = remember { FocusRequester() }
                )
            }
        }
    }

    private fun show(content: @Composable () -> Unit) { compose.setContent { NuvioTheme { content() } }; settle() }

    private fun settle() { compose.mainClock.advanceTimeBy(900); compose.waitForIdle() }

    private fun card(n: Int) = compose.onNode(hasClickAction() and hasText("Title $n", substring = true) )

    private fun press(node: androidx.compose.ui.test.SemanticsNodeInteraction) { node.performSemanticsAction(SemanticsActions.OnClick); settle() }

    @Test
    fun `a notification opens, clears and hands the highlight on`() {
        asTelevision()
        show { Panel(listOf(item(1), item(2))) }
        press(card(1))
        press(compose.onAllNodes(hasClickAction() and (hasContentDescription("Dismiss") or hasAnyDescendant(hasContentDescription("Dismiss"))))[0])
        card(2).assertIsFocused()
        press(compose.onNode(hasClickAction() and hasText("Clear all")))
        compose.onNodeWithText("No notifications").assertIsDisplayed()
        assertEquals(listOf("open n1", "clear n1", "all"), done)
    }

    @Test
    fun `nothing is cut off with a full panel`() {
        asTelevision()
        show { Panel(List(8, ::item)) }
        compose.assertNothingCutOff { settle() }
    }

    @Test
    fun `nothing is cut off when it asks for access`() {
        asTelevision()
        show { NotificationAccessDialog({ done += "settings" }, {}) }
        compose.assertNothingCutOff { settle() }
        press(compose.onNode(hasClickAction() and hasText("Open Notification Settings")))
        assertEquals(listOf("settings"), done)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-port-xhdpi")
    fun `it asks for access on an upright phone too`() {
        show { NotificationAccessDialog({}, {}) }
        compose.assertTapsFit()
    }
}
