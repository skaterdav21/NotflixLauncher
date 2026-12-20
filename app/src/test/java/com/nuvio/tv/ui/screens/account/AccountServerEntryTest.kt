package com.nuvio.tv.ui.screens.account

import org.junit.Assert.assertEquals
import org.junit.Test

class AccountServerEntryTest {
    @Test
    fun `default port shows the host alone`() {
        assertEquals("nuvio.example.com", serverDisplayHost("https://nuvio.example.com"))
        assertEquals("192.168.1.20", serverDisplayHost("http://192.168.1.20/"))
    }

    @Test
    fun `other ports are shown, and an unreadable address is shown as typed`() {
        assertEquals("192.168.1.20:8000", serverDisplayHost("http://192.168.1.20:8000"))
        assertEquals("not a url", serverDisplayHost("not a url"))
    }
}
