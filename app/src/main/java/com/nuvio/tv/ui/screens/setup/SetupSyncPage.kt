@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.setup

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.livetv.sync.CloudSyncQuestion
import com.nuvio.tv.livetv.sync.LiveTvCloudSync
import com.nuvio.tv.livetv.sync.SetupCodeDialog
import com.nuvio.tv.mobile.MobileSetupSync
import com.nuvio.tv.mobile.rememberIsMobileView
import com.nuvio.tv.mobile.rememberIsPhoneDevice
import com.nuvio.tv.ui.components.LoadingIndicator
import com.nuvio.tv.ui.screens.settings.DriveSignInDialog
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import kotlinx.coroutines.delay

/** Longer than Google Drive's own time limits, so this only ends a wait that nothing else would. */
private const val GIVE_UP_MS = 75_000L

/**
 * Setup Sync, inside the first-run setup: turns it on (or connects Google Drive in a build without our server), shows the saved setup being brought to this TV, asks its question
 * here when both have one, and says how it went. It moves on only when the setup is on this TV, or the person says so.
 * [onBack] null: nothing comes before it, so Back leaves it for later. A phone or tablet draws it as [MobileSetupSync].
 */
@Composable
internal fun SetupSyncPage(sync: LiveTvCloudSync, onBack: (() -> Unit)?, onDone: () -> Unit) {
    val finish = { sync.markAsked(); onDone() }
    val state by sync.state.collectAsStateWithLifecycle()
    var gaveUp by remember { mutableStateOf(false) }
    val connection by sync.connection.collectAsStateWithLifecycle()
    val connected = connection.connected
    val working = connected && (state.busy || !state.checked) && !gaveUp
    // Turned on: this TV and the account now hold the same setup.
    val synced = !working && state.enabled
    LaunchedEffect(working) {
        if (!working) return@LaunchedEffect
        delay(GIVE_UP_MS)
        gaveUp = true
    }
    // "Not Now" to the question: nothing was turned on and nothing went wrong, so carry on.
    var asked by remember { mutableStateOf(false) }
    LaunchedEffect(state) {
        if (state.prompt != null) asked = true
        else if (asked && !state.busy && !state.enabled && state.message == null) { delay(500); finish() }
    }
    BackHandler { (onBack ?: finish)() }
    CloudSyncQuestion(sync)
    connection.signIn?.let { DriveSignInDialog(it, onCancel = sync::cancelConnect) }
    val vault = sync.vault
    var showingCode by remember { mutableStateOf(false) }
    if (showingCode && vault != null) SetupCodeDialog(vault) { showingCode = false }
    val about = stringResource(if (vault != null) R.string.setup_vault_about else R.string.iptv_settings_keeps_your_live_tv_setup_the_same_on)
    val connectLabel = stringResource(if (vault != null) R.string.iptv_settings_turn_on else R.string.iptv_settings_connect_google_drive)
    val noCode = vault?.hasCode?.collectAsStateWithLifecycle()?.value == false
    val joining = vault?.join?.collectAsStateWithLifecycle()?.value != null
    val retry = { gaveUp = false; sync.turnOn() }
    if (rememberIsMobileView() || rememberIsPhoneDevice()) {
        MobileSetupSync(
            working || state.prompt != null, synced, if (connected) state.message else connection.message,
            onRetry = retry, onDone = finish, onConnect = sync::connect.takeIf { !connected }, about = about, connectLabel = connectLabel,
            onCode = { showingCode = true }.takeIf { vault != null }, noCode = noCode
        )
        return
    }

    val primary = remember { FocusRequester() }
    LaunchedEffect(working, state.prompt, connected, connection.signIn, joining, showingCode) { if (state.prompt == null && connection.signIn == null && !joining && !showingCode) primary.requestFocusAfterFrames() }

    TwoPaneLayout(
        left = {
            Text(stringResource(R.string.setup_sync_title), style = MaterialTheme.typography.displaySmall, color = NuvioTheme.colors.TextPrimary)
            Spacer(Modifier.height(20.dp))
            Text(about, style = MaterialTheme.typography.bodyLarge, color = NuvioTheme.colors.TextSecondary)
        },
        right = {
            if (!connected) {
                connection.message?.let {
                    Text(it, style = MaterialTheme.typography.bodyLarge, color = NuvioTheme.colors.Warning)
                    Spacer(Modifier.height(20.dp))
                }
                Button(onClick = sync::connect, modifier = Modifier.fillMaxWidth().focusRequester(primary)) { // theme-check: ok: the setup's own buttons
                    Text(connectLabel)
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = finish, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.setup_sync_later)) } // theme-check: ok: the setup's own buttons
            } else if (working || state.prompt != null) {
                LoadingIndicator(modifier = Modifier.size(56.dp))
                Spacer(Modifier.height(16.dp))
                Text(stringResource(R.string.setup_sync_working), style = MaterialTheme.typography.titleMedium, color = NuvioTheme.colors.TextPrimary)
                Spacer(Modifier.height(28.dp))
                OutlinedButton(onClick = finish, modifier = Modifier.fillMaxWidth().focusRequester(primary)) {
                    Text(stringResource(R.string.setup_sync_background))
                }
            } else {
                if (synced) {
                    AllSetCheck(56.dp)
                    Spacer(Modifier.height(16.dp))
                }
                Text(
                    stringResource(if (synced) R.string.setup_sync_done else R.string.setup_sync_not_done),
                    style = MaterialTheme.typography.headlineMedium,
                    color = NuvioTheme.colors.TextPrimary
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    state.message ?: stringResource(if (synced) R.string.iptv_settings_changes_also_sync_by_themselves_a_few_seconds else R.string.setup_sync_not_done_body),
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (synced) NuvioTheme.colors.TextSecondary else NuvioTheme.colors.Warning
                )
                if (synced && noCode) {
                    Spacer(Modifier.height(10.dp))
                    Text(stringResource(R.string.setup_vault_no_code), style = MaterialTheme.typography.bodyLarge, color = NuvioTheme.colors.Warning)
                }
                Spacer(Modifier.height(28.dp))
                if (!synced) {
                    Button(onClick = retry, modifier = Modifier.fillMaxWidth().focusRequester(primary)) {
                        Text(stringResource(R.string.setup_sync_retry))
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(onClick = finish, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.setup_sync_later)) }
                } else {
                    Button(onClick = finish, modifier = Modifier.fillMaxWidth().focusRequester(primary)) { Text(stringResource(R.string.setup_continue)) }
                    if (vault != null) {
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(onClick = { showingCode = true }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.setup_vault_code)) } // theme-check: ok: the setup's own buttons
                    }
                }
            }
            if (onBack != null) {
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.setup_back)) }
            }
        }
    )
}
