package com.nuvio.tv.livetv.record

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Find on network" rests on two pure things: which addresses to check, and whether a typed
 * address is one. Both are testable without a network; the sockets themselves need a NAS to
 * prove, and are checked on a device.
 */
class SmbDiscoveryTest {

    @Test
    fun `a home network is swept without the TV's own address`() {
        val addresses = SmbDiscovery.networkAddresses("192.168.1.7", 24)

        assertEquals(253, addresses.size)
        assertTrue(addresses.contains("192.168.1.1"))
        assertTrue(addresses.contains("192.168.1.254"))
        // Asking itself is pointless, and can look like a device.
        assertTrue(addresses.none { it == "192.168.1.7" })
    }

    @Test
    fun `a bigger network is cut to the 256 addresses around the TV`() {
        // 10.0.0.0/16 would be 65k checks; home devices are around the TV.
        val addresses = SmbDiscovery.networkAddresses("10.0.14.30", 16)

        assertEquals(253, addresses.size)
        assertTrue(addresses.toString(), addresses.all { it.startsWith("10.0.13.") || it.startsWith("10.0.14.") })
    }

    @Test
    fun `a nonsense prefix still gives a usable sweep`() {
        val addresses = SmbDiscovery.networkAddresses("192.168.5.20", 0)

        assertEquals(253, addresses.size)
        assertTrue(addresses.all { it.startsWith("192.168.5.") })
    }

    @Test
    fun `every address in the sweep is a real one`() {
        val addresses = SmbDiscovery.networkAddresses("172.16.4.9", 24)

        // No .0 or .255: those are the network and broadcast addresses.
        assertTrue(addresses.none { it.endsWith(".0") || it.endsWith(".255") })
        assertTrue(addresses.all { SmbDiscovery.ipv4ToLong(it) != null })
    }

    @Test
    fun `addresses round-trip through the number form`() {
        assertEquals(0x01020304L, SmbDiscovery.ipv4ToLong("1.2.3.4"))
        assertEquals("1.2.3.4", SmbDiscovery.longToIpv4(0x01020304L))
        assertEquals("255.255.255.255", SmbDiscovery.longToIpv4(0xFFFFFFFFL))
    }

    @Test
    fun `something that is not an address is refused rather than guessed`() {
        assertNull(SmbDiscovery.ipv4ToLong("192.168.1"))
        assertNull(SmbDiscovery.ipv4ToLong("192.168.1.300"))
        assertNull(SmbDiscovery.ipv4ToLong("BRIAN-PC"))
        assertNull(SmbDiscovery.ipv4ToLong("192.168.1.-1"))
        assertNull(SmbDiscovery.ipv4ToLong(""))
    }

    @Test
    fun `a network with no address to sweep gives nothing rather than failing`() {
        assertEquals(emptyList<String>(), SmbDiscovery.networkAddresses("not an address", 24))
        assertEquals(emptyList<String>(), SmbDiscovery.networkAddresses("", 24))
    }
}
