@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.settings

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.ui.components.OpenLinkButton
import com.nuvio.tv.R
import com.nuvio.tv.core.qr.QrCodeGenerator
import com.nuvio.tv.core.util.readAppLogoBytes
import com.nuvio.tv.core.vpn.VpnPhoneServer
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay

/**
 * Settings › VPN › Add From Your Phone: a QR code opens [VpnPhoneServer]'s page, where the
 * phone sends a WireGuard or OpenVPN profile. Laid out like the other phone dialogs (backup, add
 * playlist). [onProfile] gets the file on the main thread; the dialog closes shortly after so the
 * import result shows under the VPN import buttons.
 */
@Composable
internal fun VpnPhoneDialog(onDismiss: () -> Unit, onProfile: (ByteArray, String) -> Unit) {
    val context = LocalContext.current
    val closeFocus = remember { FocusRequester() }
    var handle by remember { mutableStateOf<VpnPhoneServer.Handle?>(null) }
    var noNetwork by remember { mutableStateOf(false) }
    var received by remember { mutableStateOf(false) }
    val accentArgb = NuvioTheme.colors.Secondary.toArgb()
    val tvName = remember(context) {
        runCatching { android.provider.Settings.Global.getString(context.contentResolver, "device_name") }
            .getOrNull()?.takeIf { it.isNotBlank() } ?: android.os.Build.MODEL
            ?: context.getString(R.string.iptv_settings_your_tv)
    }
    val phoneTexts = remember(context, tvName) { VpnPhoneServer.Texts.from(context.resources, tvName) }
    val logoBytes = remember(context) { lazy { context.applicationContext.readAppLogoBytes() } }
    val currentOnProfile by rememberUpdatedState(onProfile)
    DisposableEffect(phoneTexts, logoBytes, accentArgb) {
        val main = Handler(Looper.getMainLooper())
        val h = VpnPhoneServer.start(
            texts = phoneTexts,
            accent = String.format(java.util.Locale.US, "#%06X", accentArgb and 0xFFFFFF),
            logo = { logoBytes.value },
            onProfile = { bytes, name ->
                main.post {
                    received = true
                    currentOnProfile(bytes, name)
                }
                phoneTexts.received
            }
        )
        handle = h
        noNetwork = h == null
        onDispose { h?.stop() }
    }
    LaunchedEffect(received) {
        if (received) {
            delay(900)
            onDismiss()
        }
    }
    LaunchedEffect(Unit) {
        delay(80)
        runCatching { closeFocus.requestFocus() }
    }
    val qrBitmap = remember(handle?.url) {
        handle?.url?.let { runCatching { QrCodeGenerator.generate(it, 420, margin = 1) }.getOrNull() }
    }
    NuvioDialog(onDismiss = onDismiss, title = stringResource(R.string.vpn_phone_dialog_title), width = 620.dp) {
        if (noNetwork) {
            Text(
                text = stringResource(R.string.vpn_phone_no_network),
                style = MaterialTheme.typography.bodyMedium,
                color = NuvioTheme.colors.TextSecondary,
                modifier = Modifier.fillMaxWidth()
            )
        } else {
            Row(
                horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg),
                verticalAlignment = Alignment.CenterVertically
            ) {
                qrBitmap?.let {
                    Image(
                        bitmap = it.asImageBitmap(),
                        contentDescription = stringResource(R.string.iptv_settings_qr_code),
                        modifier = Modifier.size(196.dp),
                        contentScale = ContentScale.Fit
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
                ) {
                    Text(
                        text = stringResource(R.string.vpn_phone_steps),
                        style = MaterialTheme.typography.bodyMedium,
                        color = NuvioTheme.colors.TextSecondary
                    )
                    handle?.url?.let {
                        Text(
                            text = stringResource(R.string.iptv_settings_phone_address, it.removePrefix("http://")),
                            style = MaterialTheme.typography.bodySmall,
                            color = NuvioTheme.colors.TextPrimary
                        )
                    }
                }
            }
            Text(
                text = stringResource(if (received) R.string.vpn_phone_received_tv else R.string.vpn_phone_waiting),
                style = MaterialTheme.typography.bodySmall,
                color = if (received) NuvioTheme.colors.Secondary else NuvioTheme.colors.TextSecondary,
                modifier = Modifier.fillMaxWidth()
            )
        }
        SettingsDialogActionRow(horizontalAlignment = Alignment.CenterHorizontally) {
            handle?.url?.let { OpenLinkButton(it) }
            Box(Modifier.focusRequester(closeFocus)) {
                SettingsDialogActionButton(text = stringResource(R.string.action_close), onClick = onDismiss)
            }
        }
    }
}
