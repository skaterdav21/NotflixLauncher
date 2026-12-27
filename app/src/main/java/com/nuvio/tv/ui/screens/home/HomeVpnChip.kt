package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.components.overlayShape
import com.nuvio.tv.ui.components.NUVIO_OVERLAY_HEIGHT
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.vpn.android.VpnPlaybackProtection
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** True while a VPN network is up (this app's tunnel or any other VPN on the device). */
@Composable
internal fun rememberVpnActive(): Boolean {
    val context = LocalContext.current
    var active by remember { mutableStateOf(false) }
    DisposableEffect(context) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val vpns = mutableSetOf<Network>()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { vpns.add(network); active = true }
            override fun onLost(network: Network) { vpns.remove(network); active = vpns.isNotEmpty() }
        }
        val registered = runCatching {
            cm?.registerNetworkCallback(
                NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
                    .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                    .build(),
                callback
            )
        }.isSuccess
        onDispose { if (registered) runCatching { cm?.unregisterNetworkCallback(callback) } }
    }
    return active
}

/**
 * True while the VPN is switched on in settings (any mode). In playback-only mode there is no tunnel on
 * Home, so this is what tells you the VPN is set to protect playback. Read from disk, so off the main thread.
 */
@Composable
internal fun rememberVpnConfigured(): Boolean {
    var configured by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate)
        fun refresh() {
            scope.launch {
                configured = withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching { VpnPlaybackProtection.isOn() }.getOrDefault(false)
                }
            }
        }
        refresh()
        val observer = runCatching { VpnPlaybackProtection.observeSettings { refresh() } }.getOrNull()
        onDispose {
            runCatching { observer?.close() }
            scope.cancel()
        }
    }
    return configured
}

/**
 * A small chip at the left of the Home top bar so it is obvious the VPN is on. Green "VPN" while a
 * tunnel is connected; blue "VPN - playback" when the VPN is on in settings but only connects while something
 * plays (nothing is connected on Home). Nothing is drawn when the VPN is off. Fork file; the top bar makes one call.
 */
@Composable
fun HomeVpnChip() {
    val connected = rememberVpnActive()
    val configured = rememberVpnConfigured()
    if (!connected && !configured) return
    HomeVpnBadge(connected)
}

/** The chip itself, also shown in Settings' preview of the bar. */
@Composable
internal fun HomeVpnBadge(connected: Boolean) {
    val tint = if (connected) Color(0xFF4ADE80) else Color(0xFF60A5FA)
    val label = if (connected) "VPN" else "VPN · playback"
    Row(
        modifier = Modifier
            .height(NUVIO_OVERLAY_HEIGHT)
            .clip(overlayShape())
            .background(NuvioTheme.skin.overlayButton)
            .border(1.dp, tint.copy(alpha = 0.6f), overlayShape())
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Default.Lock,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(15.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(text = label, color = tint, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}
