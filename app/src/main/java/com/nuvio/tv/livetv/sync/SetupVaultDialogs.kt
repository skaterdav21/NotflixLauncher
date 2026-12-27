package com.nuvio.tv.livetv.sync

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import com.nuvio.tv.livetv.ui.LiveDialog
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.livetv.ui.LiveType
import com.nuvio.tv.livetv.ui.MenuItem
import com.nuvio.tv.livetv.ui.TextInputDialog
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.spokenHeading
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One of Setup Sync's pop-ups: its name, a title, what it is about, [number] large when there is one, and the choices. */
@Composable
internal fun SyncDialog(title: String, body: String, onDismiss: () -> Unit, number: String? = null, warning: Boolean = false, choices: @Composable ColumnScope.() -> Unit) =
    LiveDialog(onDismiss = onDismiss, width = 520.dp) {
        LiveText(stringResource(R.string.iptv_setup_sync_heading), color = NuvioTheme.colors.Secondary, size = LiveType.Body, weight = FontWeight.SemiBold)
        LiveText(title, size = LiveType.Large, weight = FontWeight.Bold, maxLines = 3, modifier = Modifier.spokenHeading())
        Spacer(Modifier.height(6.dp))
        LiveText(body, color = if (warning) NuvioTheme.colors.Warning else NuvioTheme.colors.TextSecondary, size = LiveType.Body, maxLines = 8)
        if (number != null) LiveText(number, size = LiveType.Large, weight = FontWeight.Bold, maxLines = 3, modifier = Modifier.padding(top = 14.dp))
        Spacer(Modifier.height(14.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp), content = choices)
    }

/** "123456" as "123 456", easier to compare across a room. */
private fun spaced(digits: String) = digits.chunked(3).joinToString(" ")

/** Shown while this device waits to be let in: by another device (both show the same number), or with the recovery code. */
@Composable
internal fun SetupJoinDialog(vault: SetupVault) {
    val state by vault.join.collectAsState()
    val join = state ?: return
    var typing by remember { mutableStateOf(false) }
    var startingOver by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    LaunchedEffect(join.digits, join.confirmed, typing, startingOver) { delay(80); runCatching { first.requestFocus() } }
    when {
        typing -> TextInputDialog(
            title = stringResource(R.string.setup_vault_code), initial = "", hint = stringResource(R.string.setup_vault_code_hint),
            confirmLabel = stringResource(R.string.setup_continue), onDismiss = { typing = false }, onConfirm = { typing = false; vault.useCode(it) }
        )
        startingOver -> SyncDialog(stringResource(R.string.setup_vault_start_over), stringResource(R.string.setup_vault_start_over_body), onDismiss = { startingOver = false }) {
            MenuItem(stringResource(R.string.action_cancel), Modifier.focusRequester(first)) { startingOver = false }
            MenuItem(stringResource(R.string.setup_vault_start_over)) { startingOver = false; vault.startOver() }
        }
        join.digits != null -> SyncDialog(
            stringResource(R.string.setup_vault_join_title),
            stringResource(if (join.confirmed) R.string.setup_vault_confirm_there else R.string.setup_vault_compare),
            onDismiss = vault::cancelSignIn, number = spaced(join.digits)
        ) {
            if (!join.confirmed) {
                MenuItem(stringResource(R.string.setup_vault_match), Modifier.focusRequester(first)) { vault.answerDigits(true) }
                MenuItem(stringResource(R.string.setup_vault_no_match)) { vault.answerDigits(false) }
            } else MenuItem(stringResource(R.string.action_cancel), Modifier.focusRequester(first)) { vault.cancelSignIn() }
        }
        else -> SyncDialog(
            stringResource(R.string.setup_vault_join_title),
            when {
                join.busy -> stringResource(R.string.iptv_settings_syncing)
                join.wrongCode -> stringResource(R.string.setup_vault_code_wrong)
                else -> stringResource(R.string.setup_vault_join_body, stringResource(R.string.sharing_group_sync), stringResource(R.string.setup_vault_add))
            },
            onDismiss = vault::cancelSignIn, warning = join.wrongCode
        ) {
            MenuItem(stringResource(R.string.setup_vault_use_code), Modifier.focusRequester(first)) { typing = true }
            MenuItem(stringResource(R.string.setup_vault_start_over)) { startingOver = true }
            MenuItem(stringResource(R.string.setup_sync_later)) { vault.cancelSignIn() }
        }
    }
}

/** "Add a Device": waits for a new device of this account and compares numbers with it. */
@Composable
internal fun SetupApproveDialog(vault: SetupVault, onClose: () -> Unit) {
    val state by vault.approval.collectAsState()
    DisposableEffect(vault) { vault.startApproving(); onDispose { vault.stopApproving() } }
    val approval = state ?: SetupApproval()
    val first = remember { FocusRequester() }
    LaunchedEffect(approval) { delay(80); runCatching { first.requestFocus() } }
    SyncDialog(
        stringResource(R.string.setup_vault_add),
        approval.message ?: stringResource(if (approval.done) R.string.setup_vault_added else if (approval.digits != null) R.string.setup_vault_compare else R.string.setup_vault_looking),
        onDismiss = onClose, number = approval.digits?.let(::spaced), warning = approval.message != null
    ) {
        if (approval.digits != null) {
            MenuItem(stringResource(R.string.setup_vault_match), Modifier.focusRequester(first)) { vault.approveVisitor() }
            MenuItem(stringResource(R.string.setup_vault_no_match)) { onClose() }
        } else {
            if (approval.message != null) MenuItem(stringResource(R.string.setup_sync_retry)) { vault.startApproving() }
            MenuItem(stringResource(R.string.action_close), Modifier.focusRequester(first)) { onClose() }
        }
    }
}

/** Makes and shows a new recovery code. It says first that the old one stops working. */
@Composable
internal fun SetupCodeDialog(vault: SetupVault, onClose: () -> Unit) {
    var code by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    LaunchedEffect(code) { delay(80); runCatching { first.requestFocus() } }
    SyncDialog(
        stringResource(R.string.setup_vault_code),
        stringResource(if (failed) R.string.iptv_status_sync_unreachable else if (code != null) R.string.setup_vault_code_body else R.string.setup_vault_code_new_body),
        onDismiss = onClose, number = code, warning = failed
    ) {
        if (code != null) MenuItem(stringResource(R.string.setup_vault_code_saved), Modifier.focusRequester(first)) { onClose() }
        else {
            MenuItem(stringResource(R.string.setup_vault_code_show), Modifier.focusRequester(first)) {
                if (!busy) {
                    busy = true
                    scope.launch { code = vault.newCode(); failed = code == null; busy = false }
                }
            }
            MenuItem(stringResource(R.string.action_cancel)) { onClose() }
        }
    }
}

/** "Your Devices": which devices sync, and taking a lost one out. That ends the recovery code, so a new one is offered. */
@Composable
internal fun SetupDevicesDialog(vault: SetupVault, onClose: () -> Unit) {
    var showingCode by remember { mutableStateOf(false) }
    if (showingCode) return SetupCodeDialog(vault, onClose)
    var devices by remember { mutableStateOf<List<SetupDevice>?>(null) }
    var chosen by remember { mutableStateOf<SetupDevice?>(null) }
    var removed by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { devices = vault.devices(); failed = devices == null; busy = false }
    LaunchedEffect(devices, chosen, removed, failed, busy) { delay(80); runCatching { first.requestFocus() } }
    val one = chosen
    val others = devices.orEmpty().filter { !it.here }
    val syncing = stringResource(R.string.iptv_settings_syncing)
    val unreachable = stringResource(R.string.iptv_status_sync_unreachable)
    when {
        one != null && removed -> SyncDialog(stringResource(R.string.setup_vault_devices), stringResource(R.string.setup_vault_remove_done, one.name), onDismiss = onClose) {
            MenuItem(stringResource(R.string.setup_vault_code), Modifier.focusRequester(first)) { showingCode = true }
            MenuItem(stringResource(R.string.action_close)) { onClose() }
        }
        one != null -> SyncDialog(
            stringResource(R.string.setup_vault_remove_title, one.name),
            if (busy) syncing else if (failed) unreachable else stringResource(R.string.setup_vault_remove_body),
            // It can't be stopped halfway, and the recovery code comes after it.
            onDismiss = { if (!busy) { chosen = null; failed = false } }, warning = failed && !busy
        ) {
            if (!busy) {
                MenuItem(stringResource(R.string.action_cancel), Modifier.focusRequester(first)) { chosen = null; failed = false }
                MenuItem(stringResource(R.string.setup_vault_remove)) {
                    busy = true
                    scope.launch { removed = vault.remove(one.id); failed = !removed; busy = false }
                }
            }
        }
        else -> SyncDialog(
            stringResource(R.string.setup_vault_devices),
            when {
                busy -> syncing
                failed -> unreachable
                others.isEmpty() -> stringResource(R.string.setup_vault_devices_alone)
                else -> stringResource(R.string.setup_vault_devices_body, devices.orEmpty().firstOrNull { it.here }?.name.orEmpty())
            },
            onDismiss = onClose, warning = failed
        ) {
            val dates = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM, LocalConfiguration.current.locales[0])
            Column(Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState()).padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                others.forEachIndexed { i, device ->
                    MenuItem(
                        stringResource(R.string.setup_vault_devices_added, device.name, dates.format(java.util.Date(device.addedMs))),
                        if (i == 0) Modifier.focusRequester(first) else Modifier
                    ) { chosen = device }
                }
            }
            MenuItem(stringResource(R.string.action_close), if (others.isEmpty()) Modifier.focusRequester(first) else Modifier) { onClose() }
        }
    }
}

/** Once, for someone who synced before: where the setup is kept now, and the recovery code. */
@Composable
internal fun SetupMovedDialog(vault: SetupVault, onAnswer: (turnOff: Boolean) -> Unit) {
    var showingCode by remember { mutableStateOf(false) }
    if (showingCode) return SetupCodeDialog(vault) { onAnswer(false) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(80); runCatching { first.requestFocus() } }
    SyncDialog(stringResource(R.string.setup_vault_moved_title), stringResource(R.string.setup_vault_moved_body), onDismiss = { onAnswer(false) }) {
        MenuItem(stringResource(R.string.setup_vault_code_show), Modifier.focusRequester(first)) { showingCode = true }
        MenuItem(stringResource(R.string.action_close)) { onAnswer(false) }
        MenuItem(stringResource(R.string.setup_vault_turn_off)) { onAnswer(true) }
    }
}
