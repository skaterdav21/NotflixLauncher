package com.nuvio.tv.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicEmbyTest {

    @Test
    fun `Emby and Jellyfin differ only in the API root`() {
        // Jellyfin is a fork of Emby and serves the same API at the root; Emby answers under /emby.
        assertEquals("/emby", MusicEmbyStore.apiRoot(isJellyfin = false))
        assertEquals("", MusicEmbyStore.apiRoot(isJellyfin = true))
    }

    @Test
    fun `a bare host gets a scheme`() {
        // Pasted LAN addresses are usually "192.168.1.20:8096" with no scheme at all.
        assertEquals("http://192.168.1.20:8096", MusicEmbyStore.normalizeServer("192.168.1.20:8096"))
        assertEquals("https://emby.example.com", MusicEmbyStore.normalizeServer("https://emby.example.com"))
        assertEquals("http://emby.local:8096", MusicEmbyStore.normalizeServer("  emby.local:8096/  "))
    }

    @Test
    fun `Emby tracks carry their own prefix`() {
        // So they can be told apart from local files and Navidrome entries in the same queue.
        assertTrue(("emby:abc123").startsWith(MusicEmbyStore.PREFIX))
        assertFalse(("navidrome:abc123").startsWith(MusicEmbyStore.PREFIX))
    }

    @Test
    fun `an unconfigured server reports itself as such`() {
        assertFalse(EmbyMusicConfig().configured)
        assertFalse(EmbyMusicConfig(server = "http://x", userId = "", token = "t").configured)
        assertTrue(
            EmbyMusicConfig(server = "http://x", userId = "u", token = "t").configured,
        )
    }
}
