package com.nuvio.tv.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ApplicationProvider
import com.nuvio.tv.DrawerItem
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.UserProfile
import com.nuvio.tv.ui.testing.TabletPill
import com.nuvio.tv.ui.theme.NuvioTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The bar at the bottom of a phone, and the list its More button slides up. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h924dp-port-xhdpi", application = android.app.Application::class)
class MobileBottomBarTest {
    @get:Rule(order = 1) val compose = createComposeRule()
    @get:Rule(order = 0) val touch = TabletPill(byFinger = true)

    @Before fun touchscreen() = touch.touch()

    private fun text(id: Int) = ApplicationProvider.getApplicationContext<android.content.Context>().getString(id)

    private fun check(name: String) {
        val bar = listOf(
            DrawerItem("home", text(R.string.nav_home), icon = Icons.Default.Home), DrawerItem("search", text(R.string.nav_search), iconRes = R.raw.sidebar_search),
            DrawerItem("library", text(R.string.nav_library), iconRes = R.raw.sidebar_library), DrawerItem("live_tv", text(R.string.iptv_settings_live_tv), icon = Icons.Default.LiveTv)
        )
        val more = listOf(
            DrawerItem("discover", text(R.string.nav_discover), icon = Icons.Default.Explore), DrawerItem("youtube", "nuTube", iconRes = R.raw.sidebar_nutube), DrawerItem("sports", "Sports", icon = Icons.Default.EmojiEvents),
            DrawerItem("music", "Music", icon = Icons.Default.LibraryMusic), DrawerItem("calendar", text(R.string.nav_calendar), icon = Icons.Default.CalendarMonth)
        )
        var chosen: String? = null
        var open by mutableStateOf(false)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            NuvioTheme { Box(Modifier.fillMaxSize().background(NuvioTheme.colors.Background)) {
                MobileBottomBar(bar, "home", moreSelected = false, onSelect = { chosen = it.route }, onMore = { open = true }, Modifier.align(Alignment.BottomCenter))
                if (open) MobileMoreSheet(more, DrawerItem("settings", text(R.string.nav_settings), iconRes = R.raw.sidebar_settings), UserProfile(1, "John", "#1E88E5"), "sports", { chosen = it.route }, { open = false })
            } }
        }
        settle()
        touch.picture(compose, "bar-$name")
        // Every name is there whole.
        (bar.map { it.label } + text(R.string.mobile_more)).forEach { label ->
            val laidOut = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(laidOut)
            assertFalse("$label is cut off", laidOut.single().hasVisualOverflow)
        }
        compose.onNodeWithText(bar[2].label).performClick()
        assertEquals("library", chosen)
        compose.onNodeWithText(text(R.string.mobile_more)).performClick()
        settle()
        touch.picture(compose, "more-$name")
        compose.onNodeWithText("Music").performClick()
        settle()
        assertEquals("music", chosen)
        assertFalse(open)
    }

    private fun settle() = repeat(14) { compose.mainClock.advanceTimeBy(100); Thread.sleep(20); compose.waitForIdle() }

    @Test fun `four pages and More, each with its name`() = check("phone")

    @Test
    @Config(qualifiers = "w360dp-h640dp-port-xhdpi")
    fun `on a small phone`() = check("small")

    @Test
    @Config(qualifiers = "de-w360dp-h640dp-port-xhdpi")
    fun `in German`() = check("german")

    @Test
    @Config(qualifiers = "ru-w360dp-h640dp-port-xhdpi")
    fun `in Russian`() = check("russian")

    @Test
    @Config(qualifiers = "sw800dp-w800dp-h1280dp-port-xhdpi")
    fun `on a tablet held upright`() = check("tablet")
}
