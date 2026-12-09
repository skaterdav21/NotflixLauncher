package com.nuvio.tv.livetv.record

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Couldn't connect" for a share that records fine.
 *
 * The probe tried to create the share's root folder first. On NAS boxes the root can be
 * read-only or not listable while the recording folder underneath it is fine, so that step
 * failed and the whole test reported no connection. What recording needs is a writable
 * recording folder, so that is what the test has to check.
 */
class SmbTestPathTest {

    private fun config(folder: String = "Nuvio") = SmbConfig(
        host = "192.168.1.10",
        port = 445,
        share = "Recordings",
        folder = folder,
        domain = "",
        username = "user",
        password = "pass"
    )

    @Test
    fun `the probe is written inside the share and its folder`() {
        val url = config().baseUrl

        // baseUrl already carries the share and folder; the probe must hang off that, not the root.
        assertTrue(url, url.contains("/Recordings/"))
        assertTrue(url, url.contains("/Nuvio/"))
        assertTrue(url.endsWith("/"))
    }

    @Test
    fun `a folder with spaces and unicode is encoded, not left raw`() {
        val url = config(folder = "My Shows ♥").baseUrl

        assertFalse("an unencoded space breaks the SMB URL", url.contains(" "))
        assertTrue(url, url.contains("%20"))
    }

    @Test
    fun `dropping the folder still points at the share itself`() {
        val url = config(folder = "").baseUrl

        assertTrue(url, url.endsWith("/Recordings/"))
        assertEquals(url, url.trim())
    }
}
