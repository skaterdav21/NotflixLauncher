package com.nuvio.tv.youtube

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Subscriptions took over from the Channels tab: nobody who used only Channels is left without their channels. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class NuTubeChannelsTabTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun saved() = context.getSharedPreferences("youtube_settings", Context.MODE_PRIVATE)
    private fun showing() = YouTubeSettings.visibleTabs(context)

    @Before
    fun clean() { saved().edit().clear().commit() }

    @Test
    fun `Subscriptions comes back for someone who had only Channels on`() {
        saved().edit().putStringSet("hidden_tabs", setOf("SUBSCRIPTIONS", "NEWS")).commit()
        assertTrue(YtTab.SUBSCRIPTIONS in showing())
        assertFalse(YtTab.NEWS in showing())
    }

    @Test
    fun `a new tab joins a saved order where it belongs`() {
        saved().edit().putString("tab_order", "MUSIC,SUBSCRIPTIONS,HOME").commit()
        assertEquals(listOf(YtTab.MUSIC, YtTab.SUBSCRIPTIONS, YtTab.LIBRARY), YouTubeSettings.tabOrder(context).filter { it != YtTab.LIVE && it != YtTab.GAMING && it != YtTab.NEWS && it != YtTab.SPORTS && it != YtTab.SHORTS && it != YtTab.HOME })
    }

    @Test
    fun `it stays hidden for someone who had hidden both`() {
        saved().edit().putStringSet("hidden_tabs", setOf("SUBSCRIPTIONS", "CHANNELS")).commit()
        assertFalse(YtTab.SUBSCRIPTIONS in showing())
    }

    @Test
    fun `it can be hidden and shown again`() {
        YouTubeSettings.setTabVisible(context, YtTab.SUBSCRIPTIONS, false)
        assertFalse(YtTab.SUBSCRIPTIONS in showing())
        YouTubeSettings.setTabVisible(context, YtTab.SUBSCRIPTIONS, true)
        assertTrue(YtTab.SUBSCRIPTIONS in showing())
    }

    @Test
    fun `Library takes the place of History and Playlists`() {
        saved().edit().putString("tab_order", "HOME,HISTORY,PLAYLISTS,SUBSCRIPTIONS").putString("last_tab", "PLAYLISTS").commit()
        assertEquals(listOf(YtTab.HOME, YtTab.LIBRARY, YtTab.SUBSCRIPTIONS), showing().filter { it == YtTab.HOME || it == YtTab.LIBRARY || it == YtTab.SUBSCRIPTIONS })
        assertEquals(YtTab.LIBRARY, YouTubeSettings.lastTab(context))
    }

    @Test
    fun `last on Channels opens on Subscriptions`() {
        saved().edit().putString("last_tab", "CHANNELS").commit()
        assertEquals(YtTab.SUBSCRIPTIONS, YouTubeSettings.lastTab(context))
    }
}
