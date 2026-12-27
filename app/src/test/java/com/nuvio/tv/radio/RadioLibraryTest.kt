package com.nuvio.tv.radio

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class RadioLibraryTest {

    @After
    fun tearDown() = RadioLibrary.setStandardCountry(null)

    @Test
    fun `with a standard country another pick is only for browsing`() {
        RadioLibrary.setStandardCountry("NL")
        RadioLibrary.setCountry("DE")
        assertEquals("DE", RadioLibrary.country.value)
        assertEquals("NL", RadioLibrary.homeCountry.value)

        RadioLibrary.openStandardCountry()
        assertEquals("NL", RadioLibrary.country.value)
    }

    @Test
    fun `without a standard country home follows the one picked last`() {
        RadioLibrary.setCountry("DE")
        assertEquals("DE", RadioLibrary.country.value)
        assertEquals("DE", RadioLibrary.homeCountry.value)
    }
}
