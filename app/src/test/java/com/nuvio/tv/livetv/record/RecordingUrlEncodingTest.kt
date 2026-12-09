package com.nuvio.tv.livetv.record

import java.net.URLDecoder
import java.net.URLEncoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * A recording's name has spaces in it, and the recordings server reads the request line by
 * splitting on spaces.
 *
 * The joined file was linked as "/rec123/24 7 The King of Queens — … 21.55.ts", so the server saw
 * the path "/rec123/24", looked for a file called "24", found nothing, and the player sat on
 * "Loading" for ever. VLC played the same file because it opens it from disk, never through this
 * server. The name has to be encoded before it goes in a URL.
 */
class RecordingUrlEncodingTest {

    /** The same encoding urlFor uses. */
    private fun encode(name: String): String = URLEncoder.encode(name, "UTF-8").replace("+", "%20")

    @Test
    fun `a name with spaces becomes one path segment`() {
        val name = "24 7 The King of Queens — Mon 9 55 PM - 2026-11-30 21.55.ts"
        val url = encode(name)

        assertFalse("a raw space would end the path", url.contains(' '))
        assertEquals(name, URLDecoder.decode(url, "UTF-8"))
    }

    @Test
    fun `the whole name survives the round trip`() {
        for (name in listOf(
            "Death in Paradise - S01E02.ts",
            "Law & Order S.V.U.ts",
            "What? A (question).ts",
            "100% Real.ts",
            "Ünïcode Shöw.ts"
        )) {
            assertEquals(name, URLDecoder.decode(encode(name), "UTF-8"))
        }
    }

    @Test
    fun `what the server does with an unencoded name`() {
        // The bug, exactly: splitting the request line on spaces keeps only the first word.
        val requestLine = "GET /rec123/24 7 The King of Queens.ts HTTP/1.1"
        val path = requestLine.split(' ').getOrNull(1)

        assertEquals("/rec123/24", path)
        assertEquals("The server looked for a file called 24", "24", path!!.substringAfterLast('/'))
    }

    @Test
    fun `what the server does with an encoded name`() {
        val requestLine = "GET /rec123/${encode("24 7 The King of Queens.ts")} HTTP/1.1"
        val path = requestLine.split(' ').getOrNull(1)!!

        assertEquals("24 7 The King of Queens.ts", URLDecoder.decode(path.substringAfterLast('/'), "UTF-8"))
    }
}
