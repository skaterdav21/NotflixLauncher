package com.nuvio.tv.mobile

import org.junit.Assert.assertEquals
import org.junit.Test

class TouchDescriptionTest {
    @Test
    fun `a phone keeps what a thing is and drops which keys to press`() {
        assertEquals("Your own collection of stations.", firstSentence("Your own collection of stations. OK plays one; hold OK for its options"))
        assertEquals("自分の放送局。", firstSentence("自分の放送局。OK で再生します。"))
        assertEquals("No full stop", firstSentence("No full stop"))
        assertEquals("Off while version 1.2 is on.", afterFirstSentence("Go back. Off while version 1.2 is on."))
        assertEquals("", afterFirstSentence("Go back."))
    }
}
