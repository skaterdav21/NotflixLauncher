package com.nuvio.tv.core.launcher

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Listens for this TV's Wireless debugging announcements on the local network (DNS-SD), the way Shizuku does:
 * - `_adb-tls-connect._tcp`: Wireless debugging is switched on;
 * - `_adb-tls-pairing._tcp`: the "Pair device with pairing code" popup is open, and on which port.
 * So the person only types the 6-digit code, never a port. Other TVs on the network announce the same services,
 * so only those whose address is one of this TV's own are kept.
 */
internal class AdbServiceWatcher(context: Context) {
    private val nsd = context.applicationContext.getSystemService(NsdManager::class.java)
    private val ownAddresses: Set<String> = runCatching {
        java.net.NetworkInterface.getNetworkInterfaces().toList()
            .flatMap { it.inetAddresses.toList() }
            .mapNotNull { it.hostAddress?.substringBefore('%') }
            .toSet()
    }.getOrDefault(emptySet())

    @Volatile var wirelessDebuggingSeen = false
        private set
    @Volatile var pairingPort: Int? = null
        private set

    private val listeners = mutableListOf<NsdManager.DiscoveryListener>()

    fun start() {
        if (nsd == null || listeners.isNotEmpty()) return
        listen(CONNECT_TYPE) { port -> wirelessDebuggingSeen = port != null || wirelessDebuggingSeen }
        listen(PAIRING_TYPE) { port -> pairingPort = port }
    }

    fun stop() {
        listeners.forEach { runCatching { nsd?.stopServiceDiscovery(it) } }
        listeners.clear()
    }

    /** Waits up to [timeoutMs] for the pairing popup's port. */
    suspend fun awaitPairingPort(timeoutMs: Long): Int? = withTimeoutOrNull(timeoutMs) {
        while (pairingPort == null) delay(250)
        pairingPort
    }

    /** [onPort] gets the service's port when one of this TV's appears, and null when it goes away. */
    private fun listen(type: String, onPort: (Int?) -> Unit) {
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { Log.w(TAG, "Discovery of $type failed: $errorCode") }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onServiceLost(service: NsdServiceInfo) = onPort(null)
            override fun onServiceFound(service: NsdServiceInfo) {
                @Suppress("DEPRECATION")
                runCatching {
                    nsd?.resolveService(service, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = Unit
                        override fun onServiceResolved(info: NsdServiceInfo) {
                            val host = info.host?.hostAddress?.substringBefore('%')
                            if (host == null || ownAddresses.isEmpty() || host in ownAddresses) onPort(info.port)
                        }
                    })
                }
            }
        }
        runCatching { nsd?.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener) }
            .onSuccess { listeners += listener }
    }

    private companion object {
        const val TAG = "AdbServiceWatcher"
        const val CONNECT_TYPE = "_adb-tls-connect._tcp"
        const val PAIRING_TYPE = "_adb-tls-pairing._tcp"
    }
}
