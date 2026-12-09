package com.nuvio.tv.livetv.record

import java.net.InetSocketAddress
import java.net.Socket

/**
 * The parts of "Find on network" that don't need Android: checking an address for file sharing,
 * and working out which addresses the TV's home network holds.
 *
 * Everything here blocks, so call it off the main thread.
 */
internal object SmbDiscovery {

    /** File sharing (SMB) answers on this port. */
    private const val SMB_PORT = 445

    /**
     * True when [ip] takes file sharing connections within [timeoutMs]. [bind] can tie the socket
     * to the home network first, so the check doesn't go out through a VPN.
     */
    fun hasFileSharing(ip: String, timeoutMs: Int = 600, bind: (Socket) -> Unit = {}): Boolean = try {
        Socket().use { socket ->
            runCatching { bind(socket) }
            socket.connect(InetSocketAddress(ip, SMB_PORT), timeoutMs)
            true
        }
    } catch (_: Exception) {
        false
    }

    /**
     * The addresses on the home network the TV is on, as [ip] with [prefix] (192.168.1.7/24),
     * leaving out the TV's own. Networks bigger than about a thousand addresses are cut down to
     * the 256 around the TV, which is where home devices are.
     */
    fun networkAddresses(ip: String, prefix: Int): List<String> {
        val own = ipv4ToLong(ip) ?: return emptyList()
        val p = if (prefix in 22..30) prefix else 24
        val size = 1L shl (32 - p)
        val base = own and (0xFFFFFFFFL shl (32 - p) and 0xFFFFFFFFL)
        return (1 until size - 1).map { base + it }.filter { it != own }.map(::longToIpv4)
    }

    fun ipv4ToLong(ip: String): Long? {
        val parts = ip.trim().split('.')
        if (parts.size != 4) return null
        var n = 0L
        for (part in parts) {
            // A leading space or '+' would parse but isn't an address anyone typed.
            if (part.isEmpty() || part.any { !it.isDigit() }) return null
            val v = part.toIntOrNull() ?: return null
            if (v !in 0..255) return null
            n = (n shl 8) or v.toLong()
        }
        return n
    }

    fun longToIpv4(n: Long): String =
        "${(n shr 24) and 255}.${(n shr 16) and 255}.${(n shr 8) and 255}.${n and 255}"
}
