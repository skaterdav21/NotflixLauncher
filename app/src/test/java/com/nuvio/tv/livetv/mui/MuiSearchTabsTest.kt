package com.nuvio.tv.livetv.mui

import com.nuvio.tv.livetv.calendar.SideMenuPages
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.ui.SearchScope
import com.nuvio.tv.livetv.ui.onMenu
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MuiSearchTabsTest {
    private val everything = SearchScope(live = true, catalog = true, onDemand = true, nuTube = true, music = true)

    @Test
    fun `music is searched when it is off the side menu`() {
        val settings = LiveTvSettings(sideMenuHidden = SideMenuPages.MUSIC)
        assertTrue(MuiSearchTab.MUSIC in tabsFor(settings))
        assertEquals(everything, everything.onMenu(settings))
    }

    @Test
    fun `nuTube is left out when it is off the side menu`() {
        val settings = LiveTvSettings(sideMenuHidden = SideMenuPages.YOUTUBE)
        assertFalse(MuiSearchTab.NUTUBE in tabsFor(settings))
        assertEquals(everything.copy(nuTube = false), everything.onMenu(settings))
    }

    @Test
    fun `OK on a settings row goes to the next choice and round to the first`() {
        val looks = listOf("posters", "cards", "list")
        assertEquals("cards", looks.after("posters"))
        assertEquals("posters", looks.after("list"))
        assertEquals("posters", looks.after("gone"))
    }
}
