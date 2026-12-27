package com.nuvio.tv.mobile

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Turning a phone swaps the layout around the pages: the page that is open, and its place in it, stay. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [34])
class MobileSharedPagesTest {
    @Test
    fun `an open page keeps its place when the layout around it changes`() {
        var upright by mutableStateOf(true)
        lateinit var nav: NavHostController
        lateinit var pick: (Int) -> Unit
        var shown = -1
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        activity.get().setContent {
            nav = rememberNavController()
            val pages = remember { movableContentOf {
                NavHost(nav, "home") {
                    mobilePage("home") { }
                    mobilePage("sports") {
                        var tab by remember { mutableIntStateOf(0) }
                        pick = { tab = it }
                        shown = tab
                    }
                }
            } }
            // As the app does: the bottom bar's room upright, none sideways.
            if (upright) CompositionLocalProvider(LocalMobileBarRoom provides MobileBarRoom(60.dp)) { pages() }
            else Box { Box { pages() } }
        }
        settle()
        nav.navigate("sports")
        settle()
        pick(2)
        settle()
        assertEquals(2, shown)

        for (way in listOf(false, true)) {
            shown = -1
            upright = way
            settle()
            assertEquals("turned to ${if (way) "upright" else "sideways"}", 2, shown)
            assertEquals("sports", nav.currentDestination?.route)
        }
        activity.pause().stop().destroy()
    }

    @Test
    fun `every page has the bottom bar but the full-screen ones`() {
        val with = listOf("home", "discover", "discover_ask_question/{q}", "detail/{itemId}/{itemType}?x={x}", "recording_settings", "a_new_page")
        val without = listOf(null, "player/{streamUrl}/{title}?y={y}", "stream/{videoId}", "live_tv_player", "sports_multiview", "profile_selection")
        assertEquals(with, with.filter { hasBottomBar(it) })
        assertEquals(emptyList<String?>(), without.filter { hasBottomBar(it) })
    }

    @Test
    fun `a page opened from another one has a Back button`() {
        assertEquals(true, needsBackButton("discover", previous = "search", start = "home"))
        assertEquals(true, needsBackButton("discover_ask", previous = "discover", start = "home"))
        assertEquals(true, needsBackButton("about", previous = "home", start = "home"))
        assertEquals("from the menu", false, needsBackButton("discover", previous = "home", start = "home"))
        assertEquals("the first page", false, needsBackButton("youtube", previous = null, start = "home"))
        assertEquals("has its own", false, needsBackButton("detail/{itemId}/{itemType}?x={x}", previous = "home", start = "home"))
    }

    private fun settle() {
        Snapshot.sendApplyNotifications()
        repeat(4) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500)) }
    }
}
