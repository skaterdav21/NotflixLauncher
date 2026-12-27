package com.nuvio.tv.mobile

import com.nuvio.tv.data.local.FrameRateMatchingMode
import com.nuvio.tv.data.local.PlayerSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** A TV's picture settings that reach a phone with the TV's setup. */
class PhonePictureTest {
    private val fromTv = PlayerSettings(tunnelingEnabled = true, frameRateMatchingMode = FrameRateMatchingMode.START_STOP, resolutionMatchingEnabled = true, useLibass = true)

    @Test fun `a phone plays without them`() {
        val phone = fromTv.withoutTvPicture(phone = true)
        assertFalse(phone.tunnelingEnabled)
        assertEquals(FrameRateMatchingMode.OFF, phone.frameRateMatchingMode)
        assertFalse(phone.resolutionMatchingEnabled)
        assertEquals("nothing else changes", fromTv, phone.copy(tunnelingEnabled = true, frameRateMatchingMode = FrameRateMatchingMode.START_STOP, resolutionMatchingEnabled = true))
    }

    @Test fun `a TV keeps them`() = assertEquals(fromTv, fromTv.withoutTvPicture(phone = false))
}
