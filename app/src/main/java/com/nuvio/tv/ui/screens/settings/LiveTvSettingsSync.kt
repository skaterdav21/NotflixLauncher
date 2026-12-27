package com.nuvio.tv.ui.screens.settings

import androidx.compose.ui.platform.LocalContext
import com.nuvio.tv.ui.components.OpenLinkButton
import com.nuvio.tv.R
import com.nuvio.tv.core.util.readAppLogoBytes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Backup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.livetv.model.PlaylistSource
import com.nuvio.tv.livetv.ui.LiveTvSettingsViewModel
import com.nuvio.tv.ui.components.AutoResizeText
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date
import androidx.compose.material.icons.filled.Download
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** A spinner and what's happening, while playlists, guides or On Demand are downloading. */
@Composable
internal fun LoadingLine(message: String) {
    androidx.compose.foundation.layout.Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        com.nuvio.tv.livetv.ui.LoadingSpinner()
        androidx.compose.foundation.layout.Spacer(Modifier.width(10.dp))
        Text(text = message, style = MaterialTheme.typography.bodySmall, color = NuvioTheme.colors.TextSecondary)
    }
}

// ==================================================================== Google Drive sync

/** Google Drive sign-in: a QR code and a code to type on the phone. */
@Composable
internal fun DriveSignInDialog(prompt: com.nuvio.tv.livetv.sync.SignInPrompt, onCancel: () -> Unit) {
    val context = LocalContext.current
    val cancelFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(80)
        runCatching { cancelFocus.requestFocus() }
    }
    // Same layout as Nuvio's other QR sign-ins (debrid, Simkl): instructions, QR code, then the code.
    val qrBitmap = remember(prompt.qrUrl) {
        runCatching { com.nuvio.tv.core.qr.QrCodeGenerator.generate(prompt.qrUrl, 420, margin = 1) }.getOrNull()
    }
    val shortUrl = prompt.url.removePrefix("https://").removePrefix("http://")
    NuvioDialog(onDismiss = onCancel, title = context.getString(R.string.iptv_settings_connect_google_drive), width = 560.dp) {
        Text(
            text = context.getString(R.string.iptv_settings_scan_the_qr_code_with_your_phone_or, shortUrl),
            style = MaterialTheme.typography.bodyMedium,
            color = NuvioTheme.colors.TextSecondary,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        if (qrBitmap != null) {
            androidx.compose.foundation.Image(
                bitmap = qrBitmap.asImageBitmap(),
                contentDescription = context.getString(R.string.iptv_settings_qr_code),
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .size(196.dp),
                contentScale = androidx.compose.ui.layout.ContentScale.Fit
            )
        }
        // One line at any width: a phone broke the code in two.
        AutoResizeText(
            text = prompt.userCode,
            style = MaterialTheme.typography.displaySmall,
            color = NuvioTheme.colors.Secondary,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = shortUrl,
            style = MaterialTheme.typography.titleMedium,
            color = NuvioTheme.colors.TextPrimary,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = context.getString(R.string.iptv_settings_waiting_for_you_to_allow_access_this_screen),
            style = MaterialTheme.typography.bodySmall,
            color = NuvioTheme.colors.TextSecondary,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        SettingsDialogActionRow(horizontalAlignment = Alignment.CenterHorizontally) {
            OpenLinkButton(prompt.qrUrl, copy = prompt.userCode)
            androidx.compose.foundation.layout.Box(Modifier.focusRequester(cancelFocus)) {
                SettingsDialogActionButton(text = context.getString(R.string.action_cancel), onClick = onCancel)
            }
        }
    }
}

// ==================================================================== dialogs

/**
 * "Back up or restore with your phone": a QR code opens a page on the home network where the
 * phone saves this TV's backup file or sends one back. A file sent back is only restored after
 * Restore is chosen on the TV.
 */
@Composable
internal fun BackupPhoneDialog(
    viewModel: LiveTvSettingsViewModel,
    onBackup: (com.nuvio.tv.livetv.sync.LiveTvBackupFile.Backup) -> Unit,
    onDismiss: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val closeFocus = remember { FocusRequester() }
    var handle by remember { mutableStateOf<com.nuvio.tv.livetv.crash.BackupPhoneServer.Handle?>(null) }
    var noNetwork by remember { mutableStateOf(false) }
    val accentArgb = NuvioTheme.colors.Secondary.toArgb()
    val tvName = remember(context) {
        runCatching { android.provider.Settings.Global.getString(context.contentResolver, "device_name") }
            .getOrNull()?.takeIf { it.isNotBlank() } ?: android.os.Build.MODEL
            ?: context.getString(R.string.iptv_settings_your_tv)
    }
    val phoneTexts = remember(context, tvName) { com.nuvio.tv.livetv.crash.BackupPhoneServer.Texts.from(context.resources, tvName) }
    val logoBytes = remember(context) { lazy { context.applicationContext.readAppLogoBytes() } }
    val checkTv = remember(context) { context.getString(R.string.iptv_backup_phone_check_tv) }
    val currentOnBackup by androidx.compose.runtime.rememberUpdatedState(onBackup)
    androidx.compose.runtime.DisposableEffect(phoneTexts, logoBytes, accentArgb, viewModel) {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        val h = com.nuvio.tv.livetv.crash.BackupPhoneServer.start(
            texts = phoneTexts,
            accent = String.format(java.util.Locale.US, "#%06X", accentArgb and 0xFFFFFF),
            logo = { logoBytes.value },
            backup = { runCatching { kotlinx.coroutines.runBlocking { viewModel.backupFile() } }.getOrNull() },
            onRestore = { b ->
                main.post { currentOnBackup(b) }
                checkTv
            }
        )
        handle = h
        noNetwork = h == null
        onDispose { h?.stop() }
    }
    LaunchedEffect(Unit) {
        delay(80)
        runCatching { closeFocus.requestFocus() }
    }
    val qrBitmap = remember(handle?.url) {
        handle?.url?.let { runCatching { com.nuvio.tv.core.qr.QrCodeGenerator.generate(it, 420, margin = 1) }.getOrNull() }
    }
    NuvioDialog(onDismiss = onDismiss, title = context.getString(R.string.iptv_backup_with_phone), width = 620.dp) {
        if (noNetwork) {
            Text(
                text = context.getString(R.string.iptv_settings_connect_this_tv_to_your_home_wi_fi),
                style = MaterialTheme.typography.bodyMedium,
                color = NuvioTheme.colors.TextSecondary,
                modifier = Modifier.fillMaxWidth()
            )
        } else {
            androidx.compose.foundation.layout.Row(
                horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg),
                verticalAlignment = Alignment.CenterVertically
            ) {
                qrBitmap?.let {
                    androidx.compose.foundation.Image(
                        bitmap = it.asImageBitmap(),
                        contentDescription = context.getString(R.string.iptv_settings_qr_code),
                        modifier = Modifier.size(196.dp),
                        contentScale = androidx.compose.ui.layout.ContentScale.Fit
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
                ) {
                    Text(
                        text = context.getString(R.string.iptv_backup_phone_steps),
                        style = MaterialTheme.typography.bodyMedium,
                        color = NuvioTheme.colors.TextSecondary
                    )
                    handle?.url?.let {
                        Text(
                            text = context.getString(R.string.iptv_settings_phone_address, it.removePrefix("http://")),
                            style = MaterialTheme.typography.bodySmall,
                            color = NuvioTheme.colors.TextPrimary
                        )
                    }
                }
            }
            Text(
                text = context.getString(R.string.iptv_backup_private_note),
                style = MaterialTheme.typography.bodySmall,
                color = NuvioTheme.colors.TextSecondary,
                modifier = Modifier.fillMaxWidth()
            )
        }
        SettingsDialogActionRow(horizontalAlignment = Alignment.CenterHorizontally) {
            handle?.url?.let { OpenLinkButton(it) }
            androidx.compose.foundation.layout.Box(Modifier.focusRequester(closeFocus)) {
                SettingsDialogActionButton(text = context.getString(R.string.action_close), onClick = onDismiss)
            }
        }
    }
}

/** The backups saved on this TV (Downloads › Nuvio Launcher), newest first: pick one to restore. */
@Composable
internal fun BackupsOnTvDialog(
    viewModel: LiveTvSettingsViewModel,
    onPick: (com.nuvio.tv.livetv.sync.LiveTvBackupFile.Backup) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val first = remember { FocusRequester() }
    var saved by remember { mutableStateOf<List<com.nuvio.tv.livetv.sync.LiveTvBackupFile.Saved>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        saved = viewModel.tvBackups()
        delay(80)
        runCatching { first.requestFocus() }
    }
    NuvioDialog(
        onDismiss = onDismiss,
        title = context.getString(R.string.iptv_backup_restore_on_tv),
        subtitle = context.getString(R.string.iptv_backup_restore_on_tv_description),
        width = 620.dp
    ) {
        val list = saved
        if (list != null && list.isEmpty()) {
            Text(
                text = com.nuvio.tv.mobile.touchDescription(context.getString(R.string.iptv_backup_none_on_tv)),
                style = MaterialTheme.typography.bodyMedium,
                color = NuvioTheme.colors.TextSecondary,
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (!list.isNullOrEmpty()) {
            LazyColumn(
                modifier = Modifier.weight(1f, fill = false).heightIn(max = 360.dp), // Close keeps its room under a full list
                verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xxs)
            ) {
                itemsIndexed(list, key = { _, s -> s.ref }) { i, s ->
                    SettingsActionRow(
                        title = s.name,
                        subtitle = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, context.settingsLocale).format(Date(s.modifiedMs)),
                        onClick = {
                            scope.launch {
                                val b = viewModel.readTvBackup(s)
                                if (b != null) onPick(b) else problem = context.getString(R.string.iptv_backup_not_a_backup)
                            }
                        },
                        modifier = if (i == 0) Modifier.focusRequester(first) else Modifier
                    )
                }
            }
        }
        problem?.let { Text(text = it, style = MaterialTheme.typography.bodySmall, color = NuvioTheme.colors.TextSecondary) }
        SettingsDialogActionRow {
            androidx.compose.foundation.layout.Box(if (list.isNullOrEmpty()) Modifier.focusRequester(first) else Modifier) {
                SettingsDialogActionButton(text = context.getString(R.string.action_close), onClick = onDismiss)
            }
        }
    }
}

/** Settings › Add channels from an add-on: the channel lists your installed add-ons offer, one to pick. */
@Composable
internal fun AddFromAddonDialog(viewModel: LiveTvSettingsViewModel, playlists: List<PlaylistSource>, onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    // The channel lists your installed add-ons offer (null while they're looked at).
    var lists by remember { mutableStateOf<List<com.nuvio.tv.livetv.data.AddonChannels.ListChoice>?>(null) }
    LaunchedEffect(Unit) { lists = viewModel.addonChannelLists() }
    val found = lists
    when {
        found == null -> ActionListDialog(
            title = context.getString(R.string.iptv_addon_pick_title),
            subtitle = context.getString(R.string.iptv_addon_pick_loading),
            actions = listOf(context.getString(R.string.action_close) to onDismiss),
            onDismiss = onDismiss
        )
        found.isEmpty() -> ActionListDialog(
            title = context.getString(R.string.iptv_addon_pick_title),
            subtitle = context.getString(R.string.iptv_addon_pick_empty),
            actions = listOf(context.getString(R.string.action_close) to onDismiss),
            onDismiss = onDismiss
        )
        else -> ActionListDialog(
            title = context.getString(R.string.iptv_addon_pick_title),
            subtitle = context.getString(R.string.iptv_addon_pick_hint),
            actions = found.map { choice ->
                val added = playlists.any {
                    it.isAddon && it.url == choice.addon.baseUrl && it.addonType == choice.catalog.apiType && it.addonCatalog == choice.catalog.id
                }
                val label = choice.listName + "  ·  " + choice.addonName + if (added) "  ·  " + context.getString(R.string.iptv_addon_pick_added) else ""
                label to {
                    if (!added) viewModel.addAddonList(choice)
                    onDismiss()
                }
            },
            onDismiss = onDismiss
        )
    }
}

/**
 * "Add from your phone": a QR code opens a page on the home network where a playlist link, an
 * Xtream login or an EPG link can be pasted on the phone. Whatever is sent is added right away
 * (the code in the address means only someone who can see this screen can use it).
 */
@Composable
internal fun AddFromPhoneDialog(viewModel: LiveTvSettingsViewModel, onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val closeFocus = remember { FocusRequester() }
    var handle by remember { mutableStateOf<com.nuvio.tv.livetv.crash.AddFromPhoneServer.Handle?>(null) }
    var noNetwork by remember { mutableStateOf(false) }
    var added by remember { mutableStateOf(listOf<String>()) }
    val accentArgb = NuvioTheme.colors.Secondary.toArgb()
    val phoneLocale = context.settingsLocale
    val tvName = remember(context) {
        runCatching { android.provider.Settings.Global.getString(context.contentResolver, "device_name") }
            .getOrNull()?.takeIf { it.isNotBlank() } ?: android.os.Build.MODEL
            ?: context.getString(R.string.iptv_settings_your_tv)
    }
    val phoneTexts = remember(context, tvName) {
        com.nuvio.tv.livetv.crash.AddFromPhoneServer.Texts.from(context.resources, tvName)
    }
    val logoBytes = remember(context) { lazy { context.applicationContext.readAppLogoBytes() } }
    // The server holds immutable text/bytes only, so no Activity survives in its callbacks.
    val receiptTemplates = remember(context) {
        listOf(
            R.string.iptv_settings_1_s_guide,
            R.string.iptv_settings_added_1_s_it_s_loading_on_your,
            R.string.iptv_settings_added_playlist_guide,
            R.string.iptv_settings_playlist,
            R.string.iptv_settings_playlist_1_s,
            R.string.iptv_settings_tv_guide_1_s,
            R.string.iptv_settings_xtream_login_1_s,
            R.string.iptv_settings_stalker_portal,
            R.string.iptv_settings_stalker_portal_1_s,
            R.string.iptv_settings_1_s_and_its_guide
        ).associateWith { context.getString(it) }
    }
    androidx.compose.runtime.DisposableEffect(phoneTexts, phoneLocale, logoBytes, accentArgb, viewModel) {
        fun receipt(id: Int, vararg args: Any): String =
            String.format(phoneLocale, receiptTemplates.getValue(id), *args)
        com.nuvio.tv.livetv.data.GuideUploads.init(context.filesDir)
        val h = com.nuvio.tv.livetv.crash.AddFromPhoneServer.start(
            texts = phoneTexts,
            accent = String.format(java.util.Locale.US, "#%06X", accentArgb and 0xFFFFFF),
            logo = { logoBytes.value }
        ) { e ->
            val line = when (e.kind) {
                "xtream" -> {
                    val name = e.name.ifBlank { "Xtream" }
                    viewModel.addXtream(name, e.server, e.username, e.password, importVod = e.includeVod, importLive = e.includeLive, epgUrl = e.epgUrl)
                    receipt(R.string.iptv_settings_xtream_login_1_s, name).let {
                        if (e.epgUrl.isNotBlank()) receipt(R.string.iptv_settings_1_s_and_its_guide, it) else it
                    }
                }
                "stalker" -> {
                    val name = e.name.ifBlank { receipt(R.string.iptv_settings_stalker_portal) }
                    val config = e.stalker ?: error("no portal")
                    viewModel.addStalker(name, config, importVod = e.includeVod, importLive = e.includeLive, epgUrl = e.epgUrl)
                    receipt(R.string.iptv_settings_stalker_portal_1_s, name).let {
                        if (e.epgUrl.isNotBlank()) receipt(R.string.iptv_settings_1_s_and_its_guide, it) else it
                    }
                }
                "epg" -> {
                    val name = e.name.ifBlank { "EPG" }
                    viewModel.addEpg(name, e.url, e.userAgent)
                    receipt(R.string.iptv_settings_tv_guide_1_s, name)
                }
                // A guide file from the phone: a newer file with the same name replaces that guide's copy.
                "epgfile" -> {
                    val name = e.name.ifBlank { "EPG" }
                    val same = viewModel.epgSources.value.firstOrNull {
                        com.nuvio.tv.livetv.data.GuideUploads.isUpload(it.url) && it.name.equals(name, ignoreCase = true)
                    }
                    if (same != null) viewModel.saveEpg(same.copy(url = e.url, lastError = null)) else viewModel.addEpg(name, e.url)
                    receipt(R.string.iptv_settings_tv_guide_1_s, name)
                }
                else -> {
                    val name = e.name.ifBlank { receipt(R.string.iptv_settings_playlist) }
                    // The guide link goes with the playlist (switched on for it only), like the TV's own form.
                    viewModel.addPlaylist(name, e.url, e.userAgent, epgUrl = e.epgUrl, importVod = e.includeVod)
                    if (e.epgUrl.isNotBlank()) receipt(R.string.iptv_settings_added_playlist_guide, name) else receipt(R.string.iptv_settings_playlist_1_s, name)
                }
            }
            added = added + line
            receipt(R.string.iptv_settings_added_1_s_it_s_loading_on_your, line)
        }
        handle = h
        noNetwork = h == null
        onDispose { h?.stop() }
    }
    LaunchedEffect(Unit) {
        delay(80)
        runCatching { closeFocus.requestFocus() }
    }
    val qrBitmap = remember(handle?.url) {
        handle?.url?.let { runCatching { com.nuvio.tv.core.qr.QrCodeGenerator.generate(it, 420, margin = 1) }.getOrNull() }
    }
    NuvioDialog(onDismiss = onDismiss, title = context.getString(R.string.iptv_settings_add_from_your_phone), width = 620.dp) {
        if (noNetwork) {
            Text(
                text = context.getString(R.string.iptv_settings_connect_this_tv_to_your_home_wi_fi),
                style = MaterialTheme.typography.bodyMedium,
                color = NuvioTheme.colors.TextSecondary,
                modifier = Modifier.fillMaxWidth()
            )
        } else {
            androidx.compose.foundation.layout.Row(
                horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg),
                verticalAlignment = Alignment.CenterVertically
            ) {
                qrBitmap?.let {
                    androidx.compose.foundation.Image(
                        bitmap = it.asImageBitmap(),
                        contentDescription = context.getString(R.string.iptv_settings_qr_code),
                        modifier = Modifier.size(196.dp),
                        contentScale = androidx.compose.ui.layout.ContentScale.Fit
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
                ) {
                    Text(
                        text = context.getString(R.string.iptv_settings_1_put_your_phone_on_the_same_wi),
                        style = MaterialTheme.typography.bodyMedium,
                        color = NuvioTheme.colors.TextSecondary
                    )
                    handle?.url?.let {
                        Text(
                            text = context.getString(R.string.iptv_settings_phone_address, it.removePrefix("http://")),
                            style = MaterialTheme.typography.bodySmall,
                            color = NuvioTheme.colors.TextPrimary
                        )
                    }
                }
            }
            Text(
                text = if (added.isEmpty()) context.getString(R.string.iptv_settings_waiting_for_your_phone_you_can_add_more)
                else context.getString(R.string.iptv_settings_added_items, added.joinToString(" · ")),
                style = MaterialTheme.typography.bodySmall,
                color = if (added.isEmpty()) NuvioTheme.colors.TextSecondary else NuvioTheme.colors.Secondary,
                modifier = Modifier.fillMaxWidth()
            )
        }
        SettingsDialogActionRow(horizontalAlignment = Alignment.CenterHorizontally) {
            handle?.url?.let { OpenLinkButton(it) }
            androidx.compose.foundation.layout.Box(Modifier.focusRequester(closeFocus)) {
                SettingsDialogActionButton(text = if (added.isEmpty()) context.getString(R.string.action_close) else context.getString(R.string.iptv_settings_done), onClick = onDismiss)
            }
        }
    }
}
