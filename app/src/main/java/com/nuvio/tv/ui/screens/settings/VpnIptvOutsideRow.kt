package com.nuvio.tv.ui.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.vpn.android.VpnIptvBypass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Fork: VPN profiles › "Live TV outside the VPN". The IPTV provider's channels, guide, catch-up and
 * On Demand connect directly; everything else keeps following the VPN (VpnIptvBypass). Per device,
 * like "Allow LAN access" above it.
 */
@Composable
internal fun VpnIptvOutsideRow(enabled: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var on by remember { mutableStateOf(VpnIptvBypass.enabled(context)) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    SettingsToggleRow(
        title = stringResource(R.string.vpn_iptv_outside),
        subtitle = stringResource(R.string.vpn_iptv_outside_detail),
        checked = on,
        onToggle = {
            if (!saving) {
                saving = true
                val wanted = !on
                scope.launch {
                    val saved = withContext(Dispatchers.IO) { VpnIptvBypass.setEnabled(context, wanted) }
                    if (saved) on = wanted
                    failed = !saved
                    saving = false
                }
            }
        },
        enabled = enabled
    )
    if (failed) SettingsNote(text = stringResource(R.string.vpn_iptv_outside_failed), tone = SettingsNoteTone.Danger)
}
