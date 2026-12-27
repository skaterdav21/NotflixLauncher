package com.nuvio.tv.mobile

import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What the guide's top panel tells about where nothing is highlighted. */
class MobileGuidePanelTest {
    private val channel = LiveChannel("a", "p", "Playlist", "News", null, null, null, "g", "Group", 1, "http://127.0.0.1/a")
    private val on = EpgProgram(100, 200, "On now")
    private val programs = mapOf("a" to listOf(EpgProgram(0, 100, "Before"), on, EpgProgram(200, 300, "After")))
    private val before = MobileMode.phoneDevice

    @After fun restore() { MobileMode.phoneDevice = before }

    @Test fun `touch shows the channel playing and what is on`() {
        MobileMode.phoneDevice = true
        assertEquals(channel to on, playingInGuide(channel, programs, 100))
        assertEquals(channel to on, playingInGuide(channel, programs, 199))
        assertEquals(channel to null, playingInGuide(channel, emptyMap(), 150))
        assertNull(playingInGuide(null, programs, 150))
    }

    @Test fun `a TV keeps to the highlight`() {
        MobileMode.phoneDevice = false
        assertNull(playingInGuide(channel, programs, 150))
    }
}
