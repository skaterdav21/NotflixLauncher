@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)
package com.nuvio.tv.ui.screens.settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Tune
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.R
import com.nuvio.tv.livetv.sync.SyncPart
import com.nuvio.tv.livetv.ui.LiveTvSettingsViewModel
import com.nuvio.tv.settings.sharing.*
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.theme.NuvioTheme
import java.text.DateFormat
import java.util.Date

/** Sections of Settings › Account & Profiles; the names are also the search catalogue's section keys. */
internal object SharingSections {
    const val PROFILES = "profiles"
    const val SYNC = "sync"
    const val BACKUPS = "backups"
    const val CHOICES = "choices"
}

private enum class SharingView { MAIN, COPY, REVIEW }

/** Asks before something that can't simply be undone, PIN for logins, and the backup pickers. */
private sealed interface SyncDialog {
    data class Confirm(val title: String, val message: String, val label: String, val action: () -> Unit) : SyncDialog
    data class LoginPin(val then: () -> Unit) : SyncDialog
    data object BackupPhone : SyncDialog
    data object BackupsOnTv : SyncDialog
    data class RestoreBackup(val backup: com.nuvio.tv.livetv.sync.LiveTvBackupFile.Backup) : SyncDialog
}

/**
 * Settings › Account & Profiles: everything about profiles, sync to other devices and backups in one
 * place. Sections open in place like Nuvio's other settings pages, and the remote's Back leaves the
 * page (only the copy steps use Back to go back a step). One setting's choices open in a pop-up.
 */
@Composable
internal fun SharingSettingsContent(
    onBack: () -> Unit,
    onManageProfiles: () -> Unit = {},
    /** The Nuvio account's rows under the four folders; null leaves them out. */
    accountItems: (LazyListScope.() -> Unit)? = null,
    initialFocusRequester: FocusRequester? = null,
    allowDetailAutofocus: Boolean = true,
    vm: SharingViewModel = hiltViewModel(),
    live: LiveTvSettingsViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val rules by vm.rules.collectAsState(); val profiles by vm.profileList.collectAsState()
    val active by vm.profileManager.activeProfileId.collectAsState(); val busy by vm.busy.collectAsState(); val message by vm.message.collectAsState()
    val cloud by live.cloudSync.state.collectAsStateWithLifecycle(); val parts by live.cloudSync.enabledParts.collectAsStateWithLifecycle()
    val drive by live.cloudSync.connection.collectAsStateWithLifecycle()
    val vault = live.cloudSync.vault
    val vaultErasedAt = vault?.erasedAt?.collectAsStateWithLifecycle()?.value
    val noCode = vault?.hasCode?.collectAsStateWithLifecycle()?.value == false
    var vaultPage by remember { mutableStateOf<String?>(null) }
    val liveSettings by live.settings.collectAsStateWithLifecycle()
    val primary = active == 1
    val jump = LocalSettingsSearchJump.current

    var view by remember { mutableStateOf(SharingView.MAIN) }
    var open by remember(jump) { mutableStateOf(setOfNotNull(jump?.destination?.section)) }
    var openCategories by remember { mutableStateOf(setOf<SharingCategory>()) }
    var copyCategories by remember { mutableStateOf(setOf<SharingCategory>()) }
    var field by remember { mutableStateOf<SharingField?>(null) }
    var group by remember { mutableStateOf<SharingCategory?>(null) }
    var source by remember { mutableIntStateOf(active) }
    var targets by remember { mutableStateOf(setOf<Int>()) }; var selected by remember { mutableStateOf(setOf<String>()) }
    var preview by remember { mutableStateOf<SharingCopyPreview?>(null) }; var picker by remember { mutableStateOf<String?>(null) }
    var dialog by remember { mutableStateOf<SyncDialog?>(null) }
    var backupMessage by remember { mutableStateOf<String?>(null) }
    var pinWrong by remember { mutableStateOf(false) }

    val copyRow = remember { FocusRequester() }
    val viewFirst = remember { FocusRequester() }
    val sectionRows = remember { mutableMapOf<String, FocusRequester>() }
    val phone = com.nuvio.tv.mobile.rememberIsMobileView()
    val onPhone = com.nuvio.tv.mobile.rememberIsPhoneDevice()
    fun sectionRequester(key: String) = sectionRows.getOrPut(key) { FocusRequester() }

    fun startCopy(target: Int?) {
        source = 1; targets = if (target != null && target != 1) setOf(target) else emptySet()
        selected = emptySet(); copyCategories = emptySet(); preview = null; view = SharingView.COPY
    }
    val launch by SharingLaunch.pending.collectAsState()
    LaunchedEffect(launch) {
        val mode = launch ?: return@LaunchedEffect
        SharingLaunch.pending.value = null
        field = null; preview = null
        if (mode == SharingLaunch.Mode.COPY && primary) {
            open = open + SharingSections.PROFILES
            startCopy(SharingLaunch.copyTarget)
        } else {
            view = SharingView.MAIN
            open = open + SharingSections.SYNC
        }
        SharingLaunch.copyTarget = null
    }
    // Moving between the page and the copy steps puts the highlight on the new view's first row
    // (or back on Copy settings).
    var lastView by remember { mutableStateOf(view) }
    LaunchedEffect(view) {
        if (view == lastView) return@LaunchedEffect
        val back = view == SharingView.MAIN
        lastView = view
        withFrameNanos {}; withFrameNanos {}
        runCatching { (if (back) copyRow else viewFirst).requestFocus() }
    }
    BackHandler(enabled = view != SharingView.MAIN && !busy) {
        view = if (view == SharingView.REVIEW) SharingView.COPY else SharingView.MAIN
        if (view == SharingView.COPY) preview = null
    }

    fun label(f: SharingField) = context.getString(SharingStrings.label(f))
    fun section(f: SharingField) = context.getString(SharingStrings.section(SharingOrder.section(f)))
    // A–Z by heading, then by name, in the language the app is shown in.
    fun ordered(fields: List<SharingField>): List<SharingField> {
        val collator = java.text.Collator.getInstance(context.settingsLocale)
        return fields.filter(SharingOrder::shown).map { Triple(it, section(it), label(it)) }
            .sortedWith(compareBy<Triple<SharingField, String, String>, String>(collator) { it.second }.thenBy(collator) { it.third })
            .map { it.first }
    }
    fun categoryTitle(c: SharingCategory) = context.getString(SharingStrings.category(c))
    fun partTitle(p: SyncPart) = syncPartLabels(context, p).first
    fun count(n: Int) = context.resources.getQuantityString(R.plurals.sharing_settings_count, n, n)
    fun syncValue(f: SharingField) = context.getString(if (rules.canSync(f, active)) R.string.sharing_syncs else R.string.sharing_no_sync)
    fun scopeValue(f: SharingField) = context.getString(if (!f.profiled || rules.scope(f, active) == SharingScope.ALL_PROFILES) R.string.sharing_all_profiles else R.string.sharing_this_profile)
    fun confirm(title: String, message: String, label: String, action: () -> Unit) { dialog = SyncDialog.Confirm(title, message, label, action) }
    fun withLogins(go: () -> Unit) {
        if (com.nuvio.tv.livetv.parental.ParentalControls.loginsLocked(liveSettings)) { pinWrong = false; dialog = SyncDialog.LoginPin(go) } else go()
    }
    fun toggle(key: String) { open = if (key in open) open - key else open + key }
    fun lastSynced(ms: Long) = context.getString(R.string.iptv_settings_last_synced_at, DateFormat.getTimeInstance(DateFormat.SHORT, context.settingsLocale).format(Date(ms)))
    fun mixedOr(values: Set<String>, empty: String) = when (values.size) {
        0 -> empty
        1 -> values.first()
        else -> context.getString(R.string.sharing_value_mixed)
    }
    fun groupScope(fs: List<SharingField>) = mixedOr(fs.filter { it.canCopy }.map { scopeValue(it) }.toSet(), context.getString(R.string.sharing_all_profiles))
    fun groupSyncs(fs: List<SharingField>) = fs.filter { !it.ownerManaged && it.deviceOnly == null }.map { rules.canSync(it, active) }.toSet()
    fun groupValue(fs: List<SharingField>): String {
        val syncs = groupSyncs(fs)
        val sync = mixedOr(syncs.map { context.getString(if (it) R.string.sharing_syncs else R.string.sharing_no_sync) }.toSet(), context.getString(R.string.sharing_device_only))
        return context.getString(R.string.sharing_value_pair, groupScope(fs), sync)
    }
    val syncStatus = when {
        cloud.available -> when {
            !cloud.enabled -> context.getString(R.string.playback_afr_off)
            cloud.busy -> context.getString(R.string.iptv_settings_syncing)
            cloud.lastSyncMs > 0 -> lastSynced(cloud.lastSyncMs)
            else -> context.getString(R.string.iptv_settings_on)
        }
        else -> context.getString(R.string.iptv_settings_not_available_in_this_build)
    }

    val title = when (view) {
        SharingView.MAIN -> stringResource(R.string.settings_sharing_title)
        SharingView.COPY -> stringResource(R.string.sharing_copy_title)
        SharingView.REVIEW -> stringResource(R.string.sharing_review_title)
    }
    val indent = Modifier.padding(start = NuvioTheme.spacing.lg)
    val deeper = Modifier.padding(start = NuvioTheme.spacing.lg * 2)

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
        SettingsDetailHeader(title = title, subtitle = stringResource(if (view == SharingView.MAIN) R.string.sharing_page_subtitle else R.string.sharing_copy_subtitle))
        val listState = rememberSettingsSearchListState()
        LazyColumn(Modifier.weight(1f), state = listState, contentPadding = PaddingValues(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs)) {
            message?.let { m -> item(key = "message") {
                SettingsActionRow(context.getString(SharingMessages.of(m)), context.getString(R.string.sharing_dismiss), onClick = vm::clearMessage)
            } }
            when (view) {
                SharingView.REVIEW -> preview?.let { p ->
                    item(key = "summary") {
                        SettingsActionRow(context.getString(R.string.sharing_copy_direction, p.source.name, p.targets.joinToString { it.name }),
                            count(p.fields.size) + ". " + context.getString(R.string.sharing_copy_review_note), onClick = {}, modifier = Modifier.focusRequester(viewFirst))
                    }
                    items(p.fields, key = { "review_" + it.id }) { f -> SettingsActionRow(label(f), categoryTitle(f.category), onClick = {}, modifier = indent) }
                    item(key = "apply") {
                        SettingsActionRow(context.getString(R.string.sharing_apply_copy), null,
                            onClick = { vm.run { apply(p); preview = null; selected = emptySet() }; view = SharingView.MAIN }, enabled = !busy)
                    }
                }
                SharingView.COPY -> {
                    item(key = "from") {
                        SettingsActionRow(context.getString(R.string.sharing_copy_from), null, value = profiles.firstOrNull { it.id == source }?.name ?: context.getString(R.string.sharing_main_profile),
                            onClick = { picker = "source" }, enabled = !busy, modifier = Modifier.focusRequester(viewFirst))
                    }
                    item(key = "to") {
                        SettingsActionRow(context.getString(R.string.sharing_copy_to), null, value = profiles.filter { it.id in targets }.joinToString { it.name }.ifEmpty { context.getString(R.string.sharing_choose_profiles) },
                            onClick = { picker = "targets" }, enabled = !busy)
                    }
                    item(key = "copy_label") { SettingsSectionLabel(context.getString(R.string.sharing_copy_choose_label)) }
                    SharingOrder.categories.filter { c -> SharingCatalog.fields.any { it.category == c && it.canCopy && SharingOrder.shown(it) } }.forEach { c ->
                        val isOpen = c in copyCategories
                        val chosen = SharingCatalog.fields.count { it.category == c && it.id in selected }
                        item(key = "copy_cat_" + c.name) {
                            ExpandRow(categoryTitle(c), context.getString(R.string.sharing_selected_count, chosen), isOpen, null,
                                onClick = { copyCategories = if (isOpen) copyCategories - c else copyCategories + c })
                        }
                        if (isOpen) items(ordered(SharingOrder.fields(c).filter { it.canCopy }), key = { "copy_" + it.id }) { f ->
                            SettingsToggleRow(label(f), section(f), f.id in selected, { selected = if (f.id in selected) selected - f.id else selected + f.id }, modifier = indent, enabled = !busy)
                        }
                    }
                    item(key = "review") {
                        SettingsActionRow(context.getString(R.string.sharing_review_title), count(selected.size),
                            onClick = { vm.run(mutates = false) { preview = copier.preview(source, targets, selected.mapNotNull(SharingCatalog.byId::get), SharingPolicy.current); view = SharingView.REVIEW } },
                            enabled = !busy && selected.isNotEmpty() && targets.isNotEmpty())
                    }
                }
                SharingView.MAIN -> {
                    // ------------------------------------------------ Profiles
                    sectionHeader(SharingSections.PROFILES, context.getString(R.string.sharing_section_profiles), context.getString(R.string.sharing_section_profiles_summary),
                        Icons.Default.People, open, initialFocusRequester ?: sectionRequester(SharingSections.PROFILES), ::toggle)
                    if (SharingSections.PROFILES in open) {
                        if (primary) item(key = "manage") {
                            SettingsActionRow(context.getString(R.string.profile_manage_button), context.getString(R.string.sharing_manage_profiles_summary), onClick = onManageProfiles, modifier = indent)
                        }
                        item(key = "copy") {
                            SettingsActionRow(context.getString(R.string.sharing_copy_title), context.getString(if (primary) R.string.sharing_copy_row_summary else R.string.sharing_copy_main_only),
                                onClick = { startCopy(null) }, enabled = primary && !busy, modifier = indent.focusRequester(copyRow))
                        }
                        // The phone has no picker to go back to.
                        if (!phone) {
                            item(key = "picker_after") { ProfilePickerAfterRow(indent) }
                            item(key = "picker_standby") { ProfilePickerStandbyRow(indent) }
                        }
                    }
                    // ------------------------------------------------ Sync to your other devices
                    sectionHeader(SharingSections.SYNC, context.getString(R.string.sharing_group_sync), syncStatus, Icons.Default.Sync, open, sectionRequester(SharingSections.SYNC), ::toggle)
                    if (SharingSections.SYNC in open) {
                        if (cloud.available) {
                            when {
                                !drive.connected -> {
                                    item(key = "drive_about") { SettingsNote(context.getString(if (vault != null) R.string.setup_vault_about else R.string.iptv_settings_your_playlists_guides_favorites_hidden_channels_and_live), indent) }
                                    item(key = "drive_connect") {
                                        if (vault != null) SettingsActionRow(context.getString(R.string.iptv_settings_turn_on), context.getString(R.string.iptv_settings_save_this_tv_s_setup_and_keep_every), onClick = { live.cloudSync.connect() }, enabled = !drive.busy, modifier = indent)
                                        else SettingsActionRow(context.getString(R.string.iptv_settings_connect_google_drive), context.getString(R.string.iptv_settings_keeps_your_live_tv_setup_the_same_on), onClick = { live.cloudSync.connect() }, modifier = indent)
                                    }
                                }
                                !cloud.enabled -> {
                                    item(key = "cloud_about") { SettingsNote(context.getString(R.string.iptv_settings_your_playlists_including_their_logins_guides_favorites_sports), indent) }
                                    item(key = "cloud_on") {
                                        SettingsActionRow(context.getString(R.string.iptv_settings_turn_on), context.getString(R.string.iptv_settings_save_this_tv_s_setup_and_keep_every), onClick = { live.cloudSync.turnOn() }, modifier = indent)
                                    }
                                }
                                else -> {
                                    item(key = "cloud_account") {
                                        SettingsActionRow(context.getString(R.string.iptv_settings_account_2), context.getString(if (vault != null) R.string.setup_vault_account else R.string.iptv_settings_the_google_account_your_live_tv_setup_is),
                                            cloud.email ?: context.getString(R.string.iptv_settings_connected), onClick = {}, modifier = indent)
                                    }
                                    if (vaultErasedAt != null) {
                                        item(key = "vault_replaced") {
                                            SettingsNote(context.getString(R.string.setup_vault_replaced, DateFormat.getDateInstance(DateFormat.MEDIUM, context.settingsLocale).format(Date(vaultErasedAt))), indent)
                                        }
                                        item(key = "vault_keep") { SettingsActionRow(context.getString(R.string.setup_vault_keep), null, onClick = { vault.keep() }, modifier = indent) }
                                    }
                                    if (vault != null) {
                                        item(key = "vault_add") {
                                            SettingsActionRow(context.getString(R.string.setup_vault_add), context.getString(R.string.setup_vault_add_note), onClick = { vaultPage = "add" }, modifier = indent)
                                        }
                                        item(key = "vault_devices") {
                                            SettingsActionRow(context.getString(R.string.setup_vault_devices), context.getString(R.string.setup_vault_devices_note), onClick = { vaultPage = "devices" }, modifier = indent)
                                        }
                                        if (noCode) item(key = "vault_no_code") { SettingsNote(context.getString(R.string.setup_vault_no_code), indent, SettingsNoteTone.Warning) }
                                        item(key = "vault_code") {
                                            SettingsActionRow(context.getString(R.string.setup_vault_code), context.getString(R.string.setup_vault_code_note), onClick = { vaultPage = "code" }, modifier = indent)
                                        }
                                    }
                                    item(key = "parts_label") { SettingsSectionLabel(context.getString(R.string.iptv_settings_what_to_sync), indent) }
                                    items(SyncPart.values().toList(), key = { "part_" + it.name }) { p ->
                                        val (t, d) = syncPartLabels(context, p)
                                        SettingsToggleRow(t, d, p in parts, { live.cloudSync.setPart(p, p !in parts) }, modifier = indent)
                                    }
                                    item(key = "more_label") { SettingsSectionLabel(context.getString(R.string.sharing_more), indent) }
                                    item(key = "sync_now") {
                                        SettingsActionRow(context.getString(R.string.iptv_settings_sync_now), context.getString(R.string.iptv_settings_changes_also_sync_by_themselves_a_few_seconds), onClick = { live.cloudSync.syncNow() }, modifier = indent)
                                    }
                                    item(key = "restore_prev") {
                                        SettingsActionRow(context.getString(R.string.iptv_settings_restore_earlier_copy), context.getString(R.string.iptv_settings_go_back_to_the_copy_saved_before_the), modifier = indent, onClick = {
                                            confirm(context.getString(R.string.iptv_settings_restore_the_earlier_copy), context.getString(R.string.iptv_settings_this_tv_s_setup_is_replaced_with_the), context.getString(R.string.iptv_settings_restore)) { live.cloudSync.restorePrevious() }
                                        })
                                    }
                                }
                            }
                            if (drive.connected) {
                                if (vault != null) item(key = "vault_off") {
                                    SettingsActionRow(context.getString(R.string.setup_vault_turn_off), context.getString(R.string.setup_vault_turn_off_note), onClick = { vault.disconnect() }, modifier = indent)
                                } else item(key = "drive_disconnect") { DriveDisconnectRow(indent) { confirm(context.getString(R.string.iptv_settings_disconnect_google_drive), context.getString(R.string.iptv_settings_this_tv_stops_syncing_your_backup_stays_in), context.getString(R.string.iptv_settings_disconnect)) { live.driveSync.disconnect() } } }
                                if (cloud.enabled) item(key = "cloud_delete") {
                                    SettingsActionRow(context.getString(R.string.iptv_settings_delete_saved_setup), context.getString(R.string.iptv_settings_remove_the_saved_copy_and_stop_syncing), modifier = indent, onClick = {
                                        confirm(context.getString(R.string.iptv_settings_delete_the_saved_setup), context.getString(if (vault != null) R.string.setup_vault_delete_body else R.string.iptv_settings_the_saved_copy_is_deleted_and_this_tv), context.getString(R.string.action_delete)) { live.cloudSync.deleteCloudCopy() }
                                    })
                                }
                            }
                            (cloud.message ?: drive.message)?.let { m -> item(key = "cloud_message") { SettingsNote(m, indent) } }
                        } else {
                            item(key = "sync_unavailable") { SettingsNote(context.getString(R.string.iptv_settings_google_drive_sync_needs_to_be_set_up), indent) }
                        }
                    }
                    // ------------------------------------------------ Backups
                    sectionHeader(SharingSections.BACKUPS, context.getString(R.string.sharing_section_backups), backupMessage ?: context.getString(R.string.iptv_backup_file_summary),
                        Icons.Default.Backup, open, sectionRequester(SharingSections.BACKUPS), ::toggle)
                    if (SharingSections.BACKUPS in open) {
                        item(key = "backup_about") { SettingsNote(context.getString(R.string.iptv_backup_file_description), indent) }
                        item(key = "backup_save") {
                            SettingsActionRow(context.getString(R.string.iptv_backup_save_on_tv), context.getString(R.string.iptv_backup_save_on_tv_description), modifier = indent, onClick = {
                                withLogins {
                                    backupMessage = context.getString(R.string.iptv_backup_saving)
                                    live.saveBackupOnTv { where ->
                                        backupMessage = if (where != null) context.getString(R.string.iptv_backup_saved_to, where) else com.nuvio.tv.mobile.touchDescription(context.getString(R.string.iptv_backup_save_failed))
                                    }
                                }
                            })
                        }
                        item(key = "backup_restore") {
                            SettingsActionRow(context.getString(R.string.iptv_backup_restore_on_tv), context.getString(R.string.iptv_backup_restore_on_tv_description), onClick = { dialog = SyncDialog.BackupsOnTv }, modifier = indent)
                        }
                        if (!onPhone) item(key = "backup_phone") {
                            SettingsActionRow(context.getString(R.string.iptv_backup_with_phone), context.getString(R.string.iptv_backup_with_phone_description), onClick = { withLogins { dialog = SyncDialog.BackupPhone } }, modifier = indent)
                        }
                    }
                    // ------------------------------------------------ Choices for each setting
                    sectionHeader(SharingSections.CHOICES, context.getString(R.string.sharing_section_choices), context.getString(R.string.sharing_section_choices_summary),
                        Icons.Default.Tune, open, sectionRequester(SharingSections.CHOICES), ::toggle)
                    if (SharingSections.CHOICES in open) {
                        SharingOrder.categories.forEach { c ->
                            val all = SharingOrder.fields(c)
                            if (all.isEmpty()) return@forEach
                            val isOpen = c in openCategories
                            item(key = "cat_" + c.name) {
                                ExpandRow(categoryTitle(c), count(all.count(SharingOrder::shown)), isOpen, indent,
                                    onClick = { openCategories = if (isOpen) openCategories - c else openCategories + c })
                            }
                            if (!isOpen) return@forEach
                            item(key = "all_" + c.name) {
                                SettingsActionRow(context.getString(R.string.sharing_group_all), null, value = groupValue(all), onClick = { group = c }, modifier = deeper)
                            }
                            val fields = ordered(all)
                            fields.forEachIndexed { i, f ->
                                if (i == 0 || section(fields[i - 1]) != section(f)) item(key = "sec_" + c.name + "_" + i) { SettingsSectionLabel(section(f), deeper) }
                                item(key = "f_" + f.id) {
                                    val value = when {
                                        f.ownerManaged -> context.getString(R.string.sharing_managed_separately)
                                        f.deviceOnly != null -> context.getString(R.string.sharing_device_only)
                                        else -> context.getString(R.string.sharing_value_pair, scopeValue(f), syncValue(f))
                                    }
                                    SettingsActionRow(label(f), null, value = value, onClick = { field = f }, modifier = deeper)
                                }
                            }
                        }
                    }
                    // ------------------------------------------------ The Nuvio account
                    if (accountItems != null) {
                        item(key = "account_label") { SettingsSectionLabel(context.getString(R.string.settings_account)) }
                        accountItems()
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- one setting's choices
    field?.let { f -> SettingChoicesDialog(
        title = label(f), where = categoryTitle(f.category) + " › " + section(f), field = f, active = active, rules = rules, busy = busy,
        followsPart = SharingMessages.partOf(f)?.takeIf { rules.syncChoice(f, active) == null }?.let(::partTitle),
        onScope = { picker = "scope" },
        onSync = { vm.run { setSync(f, !rules.canSync(f, active)) } },
        scopeValue = scopeValue(f),
        onDismiss = { field = null }
    ) }

    group?.let { c ->
        val all = SharingOrder.fields(c)
        val syncs = groupSyncs(all)
        GroupChoicesDialog(
            title = context.getString(R.string.sharing_group_all), where = categoryTitle(c), busy = busy,
            scopeValue = groupScope(all), canScope = all.any { it.canCopy }, onScope = { picker = "group_scope" },
            canSync = syncs.isNotEmpty(), syncOn = syncs == setOf(true),
            onSync = { vm.run { setSyncAll(all, syncs != setOf(true)) } },
            onDismiss = { group = null }
        )
    }

    when (picker) {
        "group_scope" -> group?.let { c ->
            val all = SharingOrder.fields(c).filter { it.canCopy }
            val current = all.map { rules.scope(it, active) }.toSet().singleOrNull()
            SettingsSingleChoiceDialog<SharingScope?>(context.getString(R.string.sharing_use_for),
                options = SharingScope.entries.filter { it == SharingScope.THIS_PROFILE || primary }
                    .map { SettingsPickerOption<SharingScope?>(it, context.getString(if (it == SharingScope.THIS_PROFILE) R.string.sharing_this_profile else R.string.sharing_all_profiles)) },
                selectedValue = current, onOptionSelected = { value -> picker = null; if (value != null) vm.run { setScopeAll(all, value) } }, onDismiss = { picker = null })
        }
        "scope" -> field?.let { f -> SettingsSingleChoiceDialog(context.getString(R.string.sharing_use_for),
            options = SharingScope.entries.filter { it == SharingScope.THIS_PROFILE || primary || f.id in rules.allProfiles }
                .map { SettingsPickerOption(it, context.getString(if (it == SharingScope.THIS_PROFILE) R.string.sharing_this_profile else R.string.sharing_all_profiles)) },
            selectedValue = rules.scope(f, active), onOptionSelected = { value -> picker = null; vm.run { setScope(f, value) } }, onDismiss = { picker = null }) }
        "source" -> SettingsSingleChoiceDialog(context.getString(R.string.sharing_copy_from), options = profiles.map { SettingsPickerOption(it.id, it.name) }, selectedValue = source,
            onOptionSelected = { source = it; targets = targets - it; picker = null }, onDismiss = { picker = null })
        "targets" -> SettingsMultiChoiceDialog(context.getString(R.string.sharing_copy_to), profiles.filter { it.id != source }.map { SettingsPickerOption(it.id, it.name) }, targets.toList(),
            { targets = it.toSet(); picker = null }, { picker = null })
    }

    // ---------------------------------------------------------------- sync and backup dialogs
    drive.signIn?.let { prompt -> DriveSignInDialog(prompt = prompt, onCancel = { live.driveSync.cancelSignIn() }) }
    if (vault != null) when (vaultPage) {
        "add" -> com.nuvio.tv.livetv.sync.SetupApproveDialog(vault) { vaultPage = null }
        "devices" -> com.nuvio.tv.livetv.sync.SetupDevicesDialog(vault) { vaultPage = null }
        "code" -> com.nuvio.tv.livetv.sync.SetupCodeDialog(vault) { vaultPage = null }
    }
    val close = { dialog = null }
    when (val d = dialog) {
        null -> Unit
        is SyncDialog.Confirm -> ConfirmDeleteDialog(title = d.title, message = d.message, onDismiss = close, onConfirm = { d.action(); close() }, confirmLabel = d.label)
        is SyncDialog.LoginPin -> com.nuvio.tv.livetv.ui.TextInputDialog(
            title = if (pinWrong) context.getString(R.string.iptv_settings_wrong_pin_try_again) else context.getString(R.string.iptv_settings_enter_pin_for_logins),
            initial = "", hint = "PIN", confirmLabel = context.getString(R.string.iptv_settings_next), numeric = true,
            onDismiss = close,
            onConfirm = {
                if (com.nuvio.tv.livetv.parental.ParentalControls.unlockLogins(it, liveSettings)) { pinWrong = false; close(); d.then() }
                else pinWrong = true
            }
        )
        SyncDialog.BackupPhone -> BackupPhoneDialog(viewModel = live, onBackup = { b -> dialog = SyncDialog.RestoreBackup(b) }, onDismiss = close)
        SyncDialog.BackupsOnTv -> BackupsOnTvDialog(viewModel = live, onPick = { b -> dialog = SyncDialog.RestoreBackup(b) }, onDismiss = close)
        is SyncDialog.RestoreBackup -> {
            val b = d.backup
            val whenText = if (b.createdAt > 0) DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, context.settingsLocale).format(Date(b.createdAt)) else ""
            ConfirmDeleteDialog(
                title = context.getString(R.string.iptv_backup_restore_confirm_title),
                message = context.getString(R.string.iptv_backup_restore_confirm_message, whenText, b.device.ifBlank { "?" }),
                confirmLabel = context.getString(R.string.iptv_backup_restore_confirm_button),
                onConfirm = {
                    close()
                    backupMessage = context.getString(R.string.iptv_backup_restoring)
                    live.restoreBackup(b) { ok -> backupMessage = context.getString(if (ok) R.string.iptv_backup_restored else R.string.iptv_backup_restore_failed) }
                },
                onDismiss = close
            )
        }
    }
}

/** A section heading that opens in place, like Nuvio's other settings sections. */
private fun LazyListScope.sectionHeader(
    key: String, title: String, summary: String, icon: ImageVector, open: Set<String>, requester: FocusRequester, toggle: (String) -> Unit
) = item(key = "section_$key") {
    ExpandRow(title, summary, key in open, null, icon = icon, requester = requester, onClick = { toggle(key) })
}

@Composable
private fun ExpandRow(
    title: String, summary: String?, isOpen: Boolean, modifier: Modifier?, icon: ImageVector? = null, requester: FocusRequester? = null, onClick: () -> Unit
) {
    var m = modifier ?: Modifier
    if (requester != null) m = m.focusRequester(requester)
    SettingsActionRow(
        title = title, subtitle = summary,
        value = stringResource(if (isOpen) R.string.layout_open else R.string.layout_closed),
        onClick = onClick, leadingIcon = icon,
        trailingIcon = if (isOpen) Icons.Default.ExpandMore else Icons.AutoMirrored.Filled.KeyboardArrowRight,
        modifier = m
    )
}

@Composable
private fun DriveDisconnectRow(modifier: Modifier, onClick: () -> Unit) {
    val context = LocalContext.current
    SettingsActionRow(context.getString(R.string.sharing_drive_disconnect), context.getString(R.string.iptv_settings_stop_syncing_on_this_tv_your_backup_stays), onClick = onClick, modifier = modifier)
}

/** "All settings in this group": the same two choices as one setting, applied to the whole group. */
@Composable
private fun GroupChoicesDialog(
    title: String, where: String, busy: Boolean, scopeValue: String, canScope: Boolean, onScope: () -> Unit,
    canSync: Boolean, syncOn: Boolean, onSync: () -> Unit, onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(80); runCatching { first.requestFocus() } }
    NuvioDialog(onDismiss = onDismiss, title = title, subtitle = where, width = 600.dp) {
        SettingsActionRow(context.getString(R.string.sharing_use_for),
            context.getString(if (canScope) R.string.sharing_use_for_note else R.string.sharing_use_for_device_wide),
            value = scopeValue, onClick = onScope, enabled = canScope && !busy, modifier = Modifier.focusRequester(first))
        if (canSync) SettingsToggleRow(context.getString(R.string.sharing_sync_devices), context.getString(R.string.sharing_sync_note), syncOn, onSync, enabled = !busy)
        SettingsNote(context.getString(R.string.sharing_group_all_note), Modifier)
        SettingsDialogActionRow {
            SettingsDialogActionButton(text = context.getString(R.string.action_close), onClick = onDismiss, primary = true)
        }
    }
}

/** One setting's choices: which profiles use it and whether it goes to your other devices. */
@Composable
private fun SettingChoicesDialog(
    title: String, where: String, field: SharingField, active: Int, rules: SharingRules, busy: Boolean, followsPart: String?,
    scopeValue: String, onScope: () -> Unit, onSync: () -> Unit, onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(80); runCatching { first.requestFocus() } }
    NuvioDialog(onDismiss = onDismiss, title = title, subtitle = where, width = 600.dp) {
        when {
            field.ownerManaged -> {
                SettingsActionRow(context.getString(R.string.sharing_managed_separately), field.deviceOnly?.let { SharingStrings.device(it) }?.let { context.getString(it) }, onClick = onDismiss, modifier = Modifier.focusRequester(first))
            }
            else -> {
                SettingsActionRow(context.getString(R.string.sharing_use_for),
                    context.getString(if (!field.profiled) R.string.sharing_use_for_device_wide else R.string.sharing_use_for_note),
                    value = scopeValue, onClick = onScope, enabled = field.profiled && !busy, modifier = Modifier.focusRequester(first))
                if (field.deviceOnly != null) {
                    SettingsActionRow(context.getString(R.string.sharing_kept_on_device), SharingStrings.device(field.deviceOnly!!)?.let { context.getString(it) }, onClick = {}, enabled = false)
                } else {
                    val note = when {
                        followsPart != null -> context.getString(R.string.sharing_sync_follows_part, followsPart)
                        field.performance -> context.getString(R.string.sharing_sync_performance_note)
                        else -> context.getString(R.string.sharing_sync_note)
                    }
                    SettingsToggleRow(context.getString(R.string.sharing_sync_devices), note, rules.canSync(field, active), onSync, enabled = !busy)
                }
            }
        }
        SettingsDialogActionRow {
            SettingsDialogActionButton(text = context.getString(R.string.action_close), onClick = onDismiss, primary = true)
        }
    }
}

