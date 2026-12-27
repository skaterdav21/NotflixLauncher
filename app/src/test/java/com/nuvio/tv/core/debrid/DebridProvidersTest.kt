package com.nuvio.tv.core.debrid

import com.nuvio.tv.domain.model.DebridSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DebridProvidersTest {
    @Test
    fun `Real-Debrid and AllDebrid are for cloud files and never open streams`() {
        val settings = DebridSettings(enabled = true, torboxApiKey = "tb", realDebridApiKey = "rd", allDebridApiKey = "ad", preferredResolverProviderId = "realdebrid")

        assertEquals(
            listOf(DebridProviders.Torbox, DebridProviders.RealDebrid, DebridProviders.AllDebrid),
            DebridProviders.configuredServices(settings).map { it.provider }
        )
        assertEquals(listOf(DebridProviders.Torbox), DebridProviders.configuredResolverServices(settings).map { it.provider })
        assertEquals("torbox", settings.activeResolverProviderId)
    }

    @Test
    fun `only Real-Debrid connected leaves stream links off but the cloud library on`() {
        val settings = DebridSettings(enabled = true, realDebridApiKey = "rd")
        assertFalse(settings.canResolvePlayableLinks)
        assertTrue(settings.canUseCloudLibrary)
    }

    @Test
    fun `the Nuvio account is not sent a service it doesn't know`() {
        assertFalse(DebridProviders.AllDebrid in DebridProviders.accountSynced())
        assertFalse(DebridProviders.isSupported("alldebrid"))
        assertTrue(DebridProviders.isSupported("realdebrid"))
    }
}
