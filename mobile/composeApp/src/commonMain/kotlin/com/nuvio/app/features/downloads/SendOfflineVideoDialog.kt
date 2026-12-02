package com.nuvio.app.features.downloads

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun SendOfflineVideoDialog(item: DownloadItem, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val paired by OfflinePairingState.pairing.collectAsStateWithLifecycle()
    val activePairing = paired?.takeIf(OfflinePairing::isCurrent)
    var address by remember { mutableStateOf("") }
    var pairingCode by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0f) }
    var complete by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<OfflineTransferFailure?>(null) }
    androidx.compose.runtime.LaunchedEffect(activePairing) {
        if (!sending && activePairing != null) {
            address = activePairing.address
            pairingCode = activePairing.code
            error = null
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.notflix_offline_send)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (complete) {
                    Text(stringResource(Res.string.notflix_offline_send_done))
                } else {
                    Text(stringResource(Res.string.notflix_offline_send_instructions))
                    OutlinedTextField(
                        value = address, onValueChange = { input ->
                            val scanned = parseOfflinePairing(input)
                            if (scanned != null) {
                                address = scanned.address
                                pairingCode = scanned.code
                            } else {
                                address = input.take(512)
                            }
                        },
                        label = { Text(stringResource(Res.string.notflix_offline_address)) },
                        enabled = !sending, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = pairingCode, onValueChange = { input ->
                            val scanned = parseOfflinePairing(input)
                            if (scanned != null) {
                                address = scanned.address
                                pairingCode = scanned.code
                            } else {
                                pairingCode = input.take(64)
                            }
                        },
                        label = { Text(stringResource(Res.string.notflix_offline_code)) },
                        enabled = !sending, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                    if (sending) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    error?.let { failure ->
                        Text(stringResource(when (failure) {
                            OfflineTransferFailure.LocalFile -> Res.string.notflix_offline_local_missing
                            OfflineTransferFailure.Code -> Res.string.notflix_offline_bad_code
                            OfflineTransferFailure.Expired -> Res.string.notflix_offline_expired
                            OfflineTransferFailure.TvFull -> Res.string.notflix_offline_tv_full
                            OfflineTransferFailure.Unsupported -> Res.string.notflix_offline_unsupported
                            OfflineTransferFailure.Connection -> Res.string.notflix_offline_unreachable
                            OfflineTransferFailure.Interrupted -> Res.string.notflix_offline_send_failed
                        }))
                    }
                }
            }
        },
        confirmButton = {
            if (complete) {
                TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_close)) }
            } else {
                TextButton(
                    enabled = !sending && offlineTransferEndpoint(address) != null && offlineTransferCode(pairingCode) != null,
                    onClick = {
                        sending = true
                        error = null
                        progress = 0f
                        scope.launch {
                            try {
                                OfflineVideoSender.send(item, address, pairingCode) { sent, total ->
                                    progress = (sent.toDouble() / total).toFloat()
                                }
                                activePairing?.let(OfflinePairingState::clear)
                                complete = true
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: OfflineTransferException) {
                                error = failure.reason
                                if (failure.reason == OfflineTransferFailure.Expired || failure.reason == OfflineTransferFailure.Code) {
                                    activePairing?.let(OfflinePairingState::clear)
                                }
                            } catch (_: Exception) {
                                error = OfflineTransferFailure.Interrupted
                            } finally {
                                sending = false
                            }
                        }
                    },
                ) { Text(stringResource(Res.string.notflix_offline_send)) }
            }
        },
        dismissButton = {
            if (!complete) TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) }
        },
    )
}
