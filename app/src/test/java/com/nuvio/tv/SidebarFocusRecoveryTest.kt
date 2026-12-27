package com.nuvio.tv

import androidx.activity.ComponentActivity
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The side menu open with the highlight left on the page behind it: the remote would do nothing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi", application = android.app.Application::class)
class SidebarFocusRecoveryTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `the open menu takes the highlight back when the page pulls it away at once`() {
        var open by mutableStateOf(false)
        compose.setContent {
            val item = remember { FocusRequester() }
            val page = remember { FocusRequester() }
            var menuHasFocus by remember { mutableStateOf(false) }
            Row {
                Box(Modifier.onFocusChanged { menuHasFocus = it.hasFocus }) {
                    Box(Modifier.testTag("item").focusRequester(item).size(40.dp).focusable())
                }
                Box(Modifier.testTag("page").focusRequester(page).size(40.dp).focusable())
            }
            SidebarFocusRecoveryEffect(
                drawerItems = remember { listOf(DrawerItem("Home", "Home")) }, selectedDrawerRoute = "Home",
                drawerItemFocusRequesters = remember { mapOf("Home" to item) }, sidebarOwnsFocus = open, sidebarHasFocus = menuHasFocus
            )
            LaunchedEffect(Unit) { page.requestFocus() }
            // The page asks in the same frame, just after the menu did.
            LaunchedEffect(open) { if (open) { repeat(2) { withFrameNanos { } }; page.requestFocus() } }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("page").assertIsFocused()
        compose.runOnIdle { open = true }
        compose.waitForIdle()
        compose.onNodeWithTag("item").assertIsFocused()
    }
}
