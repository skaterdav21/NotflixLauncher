package com.nuvio.tv.livetv.ui

import com.nuvio.tv.core.util.KnownText
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlainErrorTest {
    @Test
    fun `our own sentences are shown`() {
        assertEquals(PlainErrorKind.OWN_WORDS, plainErrorKind(IOException("Navidrome isn't connected.")))
        assertEquals(PlainErrorKind.OWN_WORDS, plainErrorKind(IllegalStateException("The addon returned HTTP 502.")))
    }

    @Test
    fun `network failures are told apart, also as a cause`() {
        assertEquals(PlainErrorKind.OFFLINE, plainErrorKind(UnknownHostException("Unable to resolve host \"a.example\"")))
        assertEquals(PlainErrorKind.TIMEOUT, plainErrorKind(SocketTimeoutException("timeout")))
        assertEquals(PlainErrorKind.REFUSED, plainErrorKind(ConnectException("Failed to connect to /10.0.0.1:80")))
        assertEquals(PlainErrorKind.OFFLINE, plainErrorKind(IOException("unexpected", UnknownHostException("a.example"))))
    }

    @Test
    fun `exception text, codes and JSON are never shown`() {
        assertEquals(PlainErrorKind.UNKNOWN, plainErrorKind(null))
        assertEquals(PlainErrorKind.UNKNOWN, plainErrorKind(NullPointerException("Attempt to invoke a virtual method")))
        assertEquals(PlainErrorKind.UNKNOWN, plainErrorKind(IllegalStateException("HTTP 403 forbidden")))
        assertEquals(PlainErrorKind.UNKNOWN, plainErrorKind(IOException("{\"error\":\"invalid_grant\"}")))
        assertFalse(isPlainSentence("java.lang.IllegalStateException: closed"))
        assertFalse(isPlainSentence("unexpected end of stream"))
        assertFalse(isPlainSentence("ERROR_CODE_IO_BAD_HTTP_STATUS"))
        assertFalse(isPlainSentence(null))
    }

    @Test
    fun `sentences in other languages are kept`() {
        assertTrue(isPlainSentence("Verbindung zu Google Drive fehlgeschlagen."))
        assertTrue(isPlainSentence("网络文件夹已满"))
    }

    /** What the app writes itself must not be taken for exception text. */
    @Test
    fun `known messages ending in a full stop pass`() {
        KnownText.messages.map { it.first.replace("%s", "7") }
            .filter { it.endsWith(".") && it.first().isUpperCase() }
            .forEach { assertTrue(it, isPlainSentence(it)) }
    }
}
