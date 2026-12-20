/*
 * The relay is ported from Homestead's TunnelVpnService (https://github.com/Sarg338/Homestead),
 * Copyright (C) 2026 Homestead contributors, GPL-3.0-or-later, like this app.
 */
package com.nuvio.tv.core.launcher

import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.ConcurrentHashMap

/**
 * Lets the setup reach this TV's own debugging on Fire TVs that refuse it from the TV itself (Fire OS 7.6.6.9+ and
 * 8.1.0.3+ drop any ADB connection that comes from an address the TV owns). A private /24 is routed into a local
 * VPN, and only the IP addresses of its packets are rewritten so the TV's debugging sees a peer it doesn't own; the
 * kernels still do the TCP. Nothing else is routed or read. Runs only while setup works ([stop] after), and the TV's
 * own "Allow debugging?" approval still applies.
 */
class AdbTunnelVpnService : VpnService() {

    private var tun: ParcelFileDescriptor? = null
    @Volatile private var running = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        start()
        return START_NOT_STICKY
    }

    @Synchronized
    private fun start() {
        if (running) return
        val real = realAddress()
        if (real == null || subnetInUse()) {
            Log.w(TAG, "tunnel: no network address, or $SUBNET/$PREFIX already in use")
            stopSelf()
            return
        }
        tun = runCatching {
            Builder().setSession("Notflix setup").addAddress(TUN_ADDR, PREFIX).addRoute(SUBNET, PREFIX)
                .setMtu(MTU).setBlocking(true).establish()
        }.onFailure { Log.w(TAG, "tunnel: establish failed", it) }.getOrNull()
        if (tun == null) {
            stopSelf()
            return
        }
        running = true
        instance = this
        Thread({ relay(real) }, "nuvio-adb-tunnel").start()
        active = true
    }

    /** Ports stay the same end to end, so the app's own address is remembered by its port for the way back. */
    private val appAddress = ConcurrentHashMap<Int, ByteArray>()

    private fun relay(realAddress: String) {
        val real = v4(realAddress)
        val fake = v4(FAKE_SRC)
        val virt = v4(VIRT_ADBD)
        val fd = tun?.fileDescriptor ?: return
        val input = FileInputStream(fd)
        val output = FileOutputStream(fd)
        val p = ByteArray(MTU + 80)
        try {
            while (running) {
                val n = input.read(p)
                if (n < 20 || (p[0].toInt() and 0xF0) != 0x40) continue // IPv4 only
                val ihl = (p[0].toInt() and 0x0F) * 4
                val len = ((p[2].toInt() and 0xFF) shl 8) or (p[3].toInt() and 0xFF)
                if (ihl < 20 || len < ihl || len > n || (p[9].toInt() and 0xFF) != 6 || ihl + 14 > len) continue // TCP only
                when {
                    eq(p, 16, virt) -> { // app -> TV's debugging
                        appAddress[port(p, ihl)] = p.copyOfRange(12, 16)
                        set(p, 12, fake); set(p, 16, real)
                    }
                    eq(p, 16, fake) -> { // TV's debugging -> app
                        set(p, 12, virt); set(p, 16, appAddress[port(p, ihl + 2)] ?: real)
                    }
                    else -> continue
                }
                ipChecksum(p, ihl)
                tcpChecksum(p, ihl, len)
                output.write(p, 0, len)
            }
        } catch (t: Throwable) {
            if (running) Log.w(TAG, "tunnel relay ended", t)
        }
    }

    @Synchronized
    private fun teardown() {
        if (tun == null && !running) return
        running = false
        active = false
        if (instance === this) instance = null
        runCatching { tun?.close() }
        tun = null
    }

    override fun onDestroy() {
        teardown()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "AdbTunnel"
        private const val TUN_ADDR = "10.113.77.1"
        /** What the TV's debugging sees as the caller: an address on no interface. */
        private const val FAKE_SRC = "10.113.77.7"
        /** The setup connects here. */
        const val VIRT_ADBD = "10.113.77.8"
        private const val SUBNET = "10.113.77.0"
        private const val PREFIX = 24
        private const val MTU = 1500

        @Volatile var active = false
            private set
        @Volatile private var instance: AdbTunnelVpnService? = null

        /** Starts the tunnel when the user has allowed it (else false: [AdbTunnelConsentActivity] asks). */
        fun startIfAllowed(context: Context): Boolean {
            if (active) return true
            if (otherVpnUp() || runCatching { VpnService.prepare(context) }.getOrNull() != null) return false
            awaitSubnetFree(3_000)
            runCatching { context.startService(Intent(context, AdbTunnelVpnService::class.java)) }
            return true
        }

        /** Setup runs using the tunnel (the compile can still be going when a phone-page tool starts). */
        private val users = java.util.concurrent.atomic.AtomicInteger()

        fun acquire() { users.incrementAndGet() }

        /** The last run to finish closes the tunnel: closing the interface brings it down, then the service stops. */
        fun release(context: Context) {
            if (users.decrementAndGet() > 0) return
            users.set(0)
            instance?.teardown()
            runCatching { context.stopService(Intent(context, AdbTunnelVpnService::class.java)) }
        }

        /** Another VPN is up: preparing ours would disconnect it, so the setup leaves it alone. */
        fun otherVpnUp(): Boolean = !active && interfaces().any { ni ->
            ni.name.let { it.startsWith("tun") || it.startsWith("ppp") || it.startsWith("ipsec") }
        }

        private fun interfaces(): List<NetworkInterface> =
            runCatching { NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().filter { it.isUp } }.getOrDefault(emptyList())

        /** The Wi-Fi or Ethernet address the TV's debugging listens behind: never loopback or a tunnel. */
        private fun realAddress(): String? = interfaces()
            .filter { !it.isLoopback && !it.name.startsWith("tun") }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && !it.isLoopbackAddress && !it.isLinkLocalAddress }?.hostAddress

        /** Routing our subnet over a real network that uses it would take its traffic: refuse instead. */
        private fun subnetInUse(): Boolean = interfaces().flatMap { it.inetAddresses.toList() }.any { a ->
            a is Inet4Address && a.address.let { (it[0].toInt() and 0xFF) == 10 && (it[1].toInt() and 0xFF) == 113 && (it[2].toInt() and 0xFF) == 77 }
        }

        /** Android removes a closed tunnel's interface a moment later; until then the subnet still looks taken. */
        private fun awaitSubnetFree(maxMs: Long) {
            val end = SystemClock.uptimeMillis() + maxMs
            while (subnetInUse() && SystemClock.uptimeMillis() < end) Thread.sleep(100)
        }

        private fun port(p: ByteArray, off: Int) = ((p[off].toInt() and 0xFF) shl 8) or (p[off + 1].toInt() and 0xFF)
        private fun eq(p: ByteArray, off: Int, a: ByteArray) = (0..3).all { p[off + it] == a[it] }
        private fun set(p: ByteArray, off: Int, a: ByteArray) { for (i in 0..3) p[off + i] = a[i] }
        private fun v4(s: String) = s.split('.').map { it.toInt().toByte() }.toByteArray()

        private fun ipChecksum(p: ByteArray, ihl: Int) {
            p[10] = 0; p[11] = 0
            var sum = 0
            for (i in 0 until ihl step 2) sum += ((p[i].toInt() and 0xFF) shl 8) or (p[i + 1].toInt() and 0xFF)
            while (sum ushr 16 != 0) sum = (sum and 0xFFFF) + (sum ushr 16)
            val cs = sum.inv() and 0xFFFF
            p[10] = (cs ushr 8).toByte(); p[11] = cs.toByte()
        }

        private fun tcpChecksum(p: ByteArray, ihl: Int, total: Int) {
            val len = total - ihl
            p[ihl + 16] = 0; p[ihl + 17] = 0
            var sum = 0L
            for (i in 12 until 20 step 2) sum += ((p[i].toInt() and 0xFF) shl 8) or (p[i + 1].toInt() and 0xFF)
            sum += 6 + (len and 0xFFFF)
            var i = 0
            while (i + 1 < len) { sum += ((p[ihl + i].toInt() and 0xFF) shl 8) or (p[ihl + i + 1].toInt() and 0xFF); i += 2 }
            if (len and 1 != 0) sum += (p[ihl + len - 1].toInt() and 0xFF) shl 8
            while (sum ushr 16 != 0L) sum = (sum and 0xFFFF) + (sum ushr 16)
            val cs = sum.inv().toInt() and 0xFFFF
            p[ihl + 16] = (cs ushr 8).toByte(); p[ihl + 17] = cs.toByte()
        }
    }
}
