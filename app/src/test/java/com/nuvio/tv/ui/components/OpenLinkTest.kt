package com.nuvio.tv.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class OpenLinkTest {
    @Test
    fun `an address is shown without its scheme or the code after it`() {
        assertEquals("google.com/device", shownLink("https://www.google.com/device?user_code=ABC-DEF"))
        assertEquals("192.168.1.5:8080", shownLink("http://192.168.1.5:8080/?t=1234"))
        assertEquals("nuvio.tv/link", shownLink("nuvio.tv/link"))
    }
}
