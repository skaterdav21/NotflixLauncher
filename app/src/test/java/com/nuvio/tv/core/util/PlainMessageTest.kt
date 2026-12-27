package com.nuvio.tv.core.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlainMessageTest {
    @Test
    fun `an address or host after exception text is not taken for an add-on's name`() {
        assertEquals("Failed to connect to /10.0.0.2", explainedReason("Failed to connect to /10.0.0.2:443"))
        assertEquals(
            "Unable to resolve host \"a.example\"",
            explainedReason("Unable to resolve host \"a.example\": No address associated with hostname")
        )
    }

    @Test
    fun `an add-on's own reason keeps the add-on's name`() {
        val text = "Cinemeta: could not reach the addon server"
        assertEquals(text, explainedReason(text))
    }

    @Test
    fun `other text is left to the caller`() {
        assertNull(explainedReason("java.lang.NullPointerException"))
        assertNull(explainedReason("Not Found"))
    }
}
