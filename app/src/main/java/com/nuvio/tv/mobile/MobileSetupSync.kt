package com.nuvio.tv.mobile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.LoadingIndicator
import com.nuvio.tv.ui.screens.setup.AllSetCheck
import com.nuvio.tv.ui.screens.setup.promoCard
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.spokenHeading

/** Setup Sync's page on a phone or tablet, in [MobileWelcome]'s look; SetupSyncPage decides what it shows. */
@Composable
internal fun MobileSetupSync(
    working: Boolean, synced: Boolean, message: String?, onRetry: () -> Unit, onDone: () -> Unit,
    /** Set while nothing is connected yet. */
    onConnect: (() -> Unit)? = null,
    about: String = stringResource(R.string.iptv_settings_keeps_your_live_tv_setup_the_same_on),
    connectLabel: String = stringResource(R.string.iptv_settings_connect_google_drive),
    /** Shows a recovery code, once synced with our own server. */
    onCode: (() -> Unit)? = null,
    /** Synced, but nothing opens the saved setup once every device is lost. */
    noCode: Boolean = false
) = MobilePromoPage {
    Column(Modifier.promoCard(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (working) LoadingIndicator(Modifier.size(56.dp)) else if (synced) AllSetCheck(56.dp)
        Text(
            stringResource(if (working || onConnect != null) R.string.setup_sync_title else if (synced) R.string.setup_sync_done else R.string.setup_sync_not_done),
            style = MaterialTheme.typography.headlineMedium, color = NuvioTheme.colors.TextPrimary, textAlign = TextAlign.Center,
            modifier = Modifier.spokenHeading()
        )
        Text(
            when {
                working -> stringResource(R.string.iptv_settings_syncing)
                synced -> stringResource(R.string.iptv_settings_changes_also_sync_by_themselves_a_few_seconds)
                onConnect != null -> message ?: about
                else -> message ?: stringResource(R.string.iptv_status_sync_unreachable)
            },
            style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
            color = if (working || synced || (onConnect != null && message == null)) NuvioTheme.colors.TextSecondary else NuvioTheme.colors.Warning
        )
        if (synced) WideTouchButton(stringResource(R.string.setup_continue), primary = true, onClick = onDone)
        else if (onConnect != null) WideTouchButton(connectLabel, primary = true, onClick = onConnect)
        else if (!working) WideTouchButton(stringResource(R.string.setup_sync_retry), primary = true, onClick = onRetry)
    }
    if (synced && noCode) Text(
        stringResource(R.string.setup_vault_no_code), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, color = NuvioTheme.colors.Warning
    )
    if (synced && onCode != null) WideTouchButton(stringResource(R.string.setup_vault_code), onClick = onCode)
    if (!synced) WideTouchButton(stringResource(if (working) R.string.setup_sync_background else R.string.setup_sync_later), onClick = onDone)
}
