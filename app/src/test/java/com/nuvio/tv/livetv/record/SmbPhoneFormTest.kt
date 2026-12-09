package com.nuvio.tv.livetv.record

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The page a phone posts its share details back to. Everything on the phone is url-encoded, and
 * a password may contain anything at all, so the form has to come back byte for byte.
 *
 * The socket half needs a phone on the same network; this covers the text it carries.
 */
class SmbPhoneFormTest {

    /** The same parsing the page's POST goes through. */
    private fun parse(body: String): SmbPhoneServer.Details = SmbPhoneServer.parseForm(body)

    @Test
    fun `every field the phone sends arrives`() {
        val body = "host=192.168.1.20&share=Recordings&folder=TV%2FNuvio" +
            "&username=brian&password=hunter2&port=445&domain=HOME"

        val d = parse(body)

        assertEquals("192.168.1.20", d.host)
        assertEquals("Recordings", d.share)
        assertEquals("TV/Nuvio", d.folder)
        assertEquals("brian", d.username)
        assertEquals("hunter2", d.password)
        assertEquals("445", d.port)
        assertEquals("HOME", d.domain)
    }

    @Test
    fun `a password with symbols is not mangled`() {
        // & and = and + are the three that break a naive form parser.
        val body = "host=nas&share=media&password=p%26ss%3Dw%2Brd"

        val d = parse(body)

        assertEquals("p&ss=w+rd", d.password)
    }

    @Test
    fun `a field left empty is empty, not missing`() {
        val d = parse("host=nas&share=media&folder=&username=&password=&port=&domain=")

        assertEquals("nas", d.host)
        assertEquals("media", d.share)
        assertEquals("", d.folder)
        assertEquals("", d.username)
        assertEquals("", d.domain)
    }

    @Test
    fun `a password containing an encoded ampersand keeps the fields after it apart`() {
        // The phone encodes it as %26, so the split on '&' must not cut it in half.
        val d = parse("host=nas&share=media&password=a%26b&username=me")

        assertEquals("a&b", d.password)
        assertEquals("me", d.username)
    }

    @Test
    fun `a share name with a space survives`() {
        val d = parse("host=nas&share=My+Shows")

        // '+' is a space in a form body, but that is the one case URLDecoder handles for us.
        assertTrue(d.share, d.share == "My Shows")
    }
}
