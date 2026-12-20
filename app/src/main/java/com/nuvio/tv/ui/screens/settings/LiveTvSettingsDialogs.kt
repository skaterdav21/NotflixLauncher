package com.nuvio.tv.ui.screens.settings

import android.content.Context
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.size
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.key
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.livetv.model.EpgSource
import com.nuvio.tv.livetv.model.PlaylistSource
import com.nuvio.tv.livetv.model.completePlaylistAddress
import com.nuvio.tv.livetv.model.playlistAddressPrefix
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.collection.NuvioTextField
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date

/** One switch in a playlist's Guides settings. [key]: null for the playlist's own built-in guide. */
internal data class GuideRow(val key: String?, val title: String, val subtitle: String?, val on: Boolean)

/**
 * A playlist's Guides switches: its own built-in guide, every guide added under EPG sources, and
 * the other playlists' built-in guides. Everything is on until switched off.
 */
internal fun guideRows(
    context: Context,
    source: PlaylistSource,
    playlists: List<PlaylistSource>,
    epgs: List<EpgSource>,
    withOwnGuide: Set<String>
): List<GuideRow> {
    fun host(u: String) = runCatching { java.net.URI(u.trim()).host }.getOrNull()?.removePrefix("www.")
    val rows = ArrayList<GuideRow>()
    rows += GuideRow(null, context.getString(R.string.iptv_settings_guides_own), null, source.useEmbeddedEpg)
    epgs.filter { it.enabled && it.url.isNotBlank() }.forEach { g ->
        rows += GuideRow(g.id, g.name, host(g.url), g.id !in source.guidesOff)
    }
    playlists.filter { it.id != source.id && it.liveEnabled && it.useEmbeddedEpg && it.id in withOwnGuide }.forEach { o ->
        val key = PlaylistSource.builtInGuideKey(o.id)
        rows += GuideRow(key, context.getString(R.string.iptv_settings_1_s_guide, o.name), null, key !in source.guidesOff)
    }
    return rows
}

/** "All" or "2 of 3" for the playlist's Guides entry; null when it has no TV channels. */
internal fun guidesValue(
    context: Context,
    source: PlaylistSource,
    playlists: List<PlaylistSource>,
    epgs: List<EpgSource>,
    withOwnGuide: Set<String>
): String? {
    if (!source.liveEnabled) return null
    val rows = guideRows(context, source, playlists, epgs, withOwnGuide)
    val on = rows.count { it.on }
    return if (on == rows.size) context.getString(R.string.iptv_settings_guides_all)
    else context.getString(R.string.iptv_settings_guides_count, on, rows.size)
}

@Composable
internal fun PlaylistProfilesDialog(
    source: PlaylistSource,
    profiles: List<com.nuvio.tv.domain.model.UserProfile>,
    hidden: Map<Int, Set<String>>,
    onToggle: (Int, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(80)
        runCatching { first.requestFocus() }
    }
    NuvioDialog(
        onDismiss = onDismiss,
        title = context.getString(R.string.iptv_settings_show_on_profiles),
        subtitle = context.getString(R.string.iptv_settings_show_on_profiles_description, source.name),
        width = 560.dp
    ) {
        LazyColumn(
            modifier = Modifier.heightIn(max = 360.dp),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xxs)
        ) {
            itemsIndexed(profiles, key = { _, p -> p.id }) { i, p ->
                val shown = source.id !in hidden[p.id].orEmpty()
                SettingsToggleRow(
                    title = p.name,
                    subtitle = null,
                    checked = shown,
                    onToggle = { onToggle(p.id, !shown) },
                    modifier = if (i == 0) Modifier.focusRequester(first) else Modifier
                )
            }
        }
        SettingsDialogActionRow {
            SettingsDialogActionButton(text = context.getString(R.string.iptv_settings_done), onClick = onDismiss, primary = true)
        }
    }
}

@Composable
internal fun PlaylistGuidesDialog(
    source: PlaylistSource,
    rows: List<GuideRow>,
    onOwnGuide: (Boolean) -> Unit,
    onGuide: (String, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(80)
        runCatching { first.requestFocus() }
    }
    NuvioDialog(
        onDismiss = onDismiss,
        title = context.getString(R.string.iptv_settings_guides),
        subtitle = context.getString(R.string.iptv_settings_guides_description, source.name),
        width = 560.dp
    ) {
        LazyColumn(
            modifier = Modifier.heightIn(max = 360.dp),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xxs)
        ) {
            itemsIndexed(rows, key = { _, r -> r.key ?: "__own__" }) { i, r ->
                SettingsToggleRow(
                    title = r.title,
                    subtitle = r.subtitle,
                    checked = r.on,
                    onToggle = { if (r.key == null) onOwnGuide(!r.on) else onGuide(r.key, !r.on) },
                    modifier = if (i == 0) Modifier.focusRequester(first) else Modifier
                )
            }
        }
        if (rows.size <= 1) {
            Text(
                text = context.getString(R.string.iptv_settings_guides_none_added),
                style = MaterialTheme.typography.bodySmall,
                color = NuvioTheme.colors.TextSecondary,
                modifier = Modifier.fillMaxWidth()
            )
        }
        SettingsDialogActionRow {
            SettingsDialogActionButton(text = context.getString(R.string.iptv_settings_done), onClick = onDismiss, primary = true)
        }
    }
}

/** Provider identity is explicit; no MAC/device identifiers are generated or guessed. */
@Composable
internal fun StalkerSourceDialog(
    source: PlaylistSource? = null,
    hidePassword: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (String, com.nuvio.stalker.StalkerConfig, Boolean, Boolean, Boolean, String) -> Unit
) {
    val context = LocalContext.current
    val config = source?.stalkerConfig
    // Adding: a guide link box after the MAC address (o = 1 moves the fields after it along).
    val o = if (source == null) 1 else 0
    SourceFormDialog(
        title = if (source == null) context.getString(R.string.iptv_settings_add_stalker_ministra_portal_2) else context.getString(R.string.iptv_settings_edit_stalker_ministra_portal),
        fields = listOf(
            FormField(context.getString(R.string.iptv_settings_name), context.getString(R.string.iptv_settings_my_provider), source?.name.orEmpty()),
            FormField(context.getString(R.string.iptv_settings_portal_url), "https://…/stalker_portal/c/", config?.portalUrl.orEmpty()),
            FormField(context.getString(R.string.iptv_settings_provider_issued_mac_address), "00:00:00:00:00:00", config?.mac.orEmpty())
        ) + listOfNotNull(
            FormField(context.getString(R.string.iptv_settings_guide_link_optional), "http://…/epg.xml.gz").takeIf { source == null }
        ) + listOf(
            FormField(context.getString(R.string.iptv_settings_username_optional), "", config?.username.orEmpty()),
            FormField(context.getString(R.string.iptv_settings_password_optional), "", config?.password.orEmpty(), secret = hidePassword),
            FormField(context.getString(R.string.iptv_settings_serial_number_optional), "", config?.serialNumber.orEmpty()),
            FormField(context.getString(R.string.iptv_settings_device_id_optional), "", config?.deviceId.orEmpty()),
            FormField(context.getString(R.string.iptv_settings_device_id_2_optional), "", config?.deviceId2.orEmpty()),
            FormField(context.getString(R.string.iptv_settings_signature_optional), "", config?.signature.orEmpty()),
            FormField(context.getString(R.string.iptv_settings_provider_time_zone), "UTC", config?.timezone ?: "UTC"),
            FormField(context.getString(R.string.iptv_settings_language), "en", config?.language ?: "en")
        ),
        advancedFrom = 3 + o,
        preserveWhitespaceAt = setOf(3, 4, 5, 6, 7, 8).map { it + o }.toSet(),
        validate = { values ->
            val address = runCatching { java.net.URI(values[1]) }.getOrNull()
            when {
                address?.scheme?.lowercase() !in listOf("http", "https") || address?.host.isNullOrBlank() || address?.rawUserInfo != null -> context.getString(R.string.iptv_settings_enter_the_full_http_or_https_portal_url)
                !Regex("^[0-9a-fA-F]{2}([:-][0-9a-fA-F]{2}){5}$").matches(values[2]) -> context.getString(R.string.iptv_settings_enter_the_mac_address_supplied_by_your_provider)
                else -> null
            }
        },
        toggle = context.getString(R.string.iptv_settings_load_built_in_guide) to (source?.useEmbeddedEpg ?: true),
        toggleLive = context.getString(R.string.iptv_settings_include_tv_channels) to (source?.importLive ?: true),
        toggle2 = context.getString(R.string.iptv_settings_include_movies_series_on_demand) to (source?.importVod ?: true),
        onDismiss = onDismiss,
        onSave = { _, _ -> },
        onSaveAll = { values, guide, vod, live ->
            onSave(values[0], com.nuvio.stalker.StalkerConfig(values[1], values[2], values[3 + o], values[4 + o], values[5 + o],
                values[6 + o], values[7 + o], values[8 + o], values[9 + o].ifBlank { "UTC" }, values[10 + o].ifBlank { "en" }), guide, vod, live,
                if (o == 1) values[3] else "")
        }
    )
}

internal data class FormField(
    val label: String,
    val hint: String,
    val initial: String = "",
    val defaultHttp: Boolean = false,
    /** Shown as dots (passwords, when playlist logins are locked). */
    val secret: Boolean = false
)

@Composable
internal fun SourceFormDialog(
    title: String,
    fields: List<FormField>,
    onDismiss: () -> Unit,
    onSave: (List<String>, Boolean) -> Unit,
    toggle: Pair<String, Boolean>? = null,
    /** A second switch (Xtream: import movies & series); its value goes to [onSaveBoth]. */
    toggle2: Pair<String, Boolean>? = null,
    onSaveBoth: ((List<String>, Boolean, Boolean) -> Unit)? = null,
    /** Xtream: "Include TV channels", shown first. Its value goes to [onSaveAll]. */
    toggleLive: Pair<String, Boolean>? = null,
    onSaveAll: ((values: List<String>, guide: Boolean, vod: Boolean, live: Boolean) -> Unit)? = null,
    advancedFrom: Int? = null,
    validate: ((List<String>) -> String?)? = null,
    preserveWhitespaceAt: Set<Int> = emptySet()
) {
    val context = LocalContext.current
    val values = remember { fields.map { mutableStateOf(it.initial) } }
    var showAdvanced by remember { mutableStateOf(false) }
    var formError by remember { mutableStateOf<String?>(null) }
    var toggleValue by remember { mutableStateOf(toggle?.second ?: true) }
    var toggle2Value by remember { mutableStateOf(toggle2?.second ?: true) }
    var toggleLiveValue by remember { mutableStateOf(toggleLive?.second ?: true) }
    val firstField = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(80)
        runCatching { firstField.requestFocus() }
    }
    NuvioDialog(onDismiss = onDismiss, title = title, width = 620.dp) {
        // The fields scroll inside the dialog, so Save and Cancel always stay on screen
        // (with a user agent field and the guide switch, they used to fall off the bottom).
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 300.dp)
                .verticalScroll(androidx.compose.foundation.rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
        ) {
        fields.forEachIndexed { i, field ->
            if (advancedFrom != null && i == advancedFrom) SettingsToggleRow(
                title = context.getString(R.string.iptv_settings_advanced_provider_settings), subtitle = context.getString(R.string.iptv_settings_only_enter_values_supplied_by_your_provider),
                checked = showAdvanced, onToggle = { showAdvanced = !showAdvanced })
            if (advancedFrom == null || i < advancedFrom || showAdvanced) Column(verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs)) {
                Text(
                    text = field.label,
                    style = MaterialTheme.typography.bodySmall,
                    color = NuvioTheme.colors.TextSecondary
                )
                NuvioTextField(
                    value = values[i].value,
                    onValueChange = { values[i].value = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = field.hint,
                    prefixText = if (field.defaultHttp) playlistAddressPrefix(values[i].value) else null,
                    focusRequester = if (i == 0) firstField else null,
                    secret = field.secret
                )
            }
        }
        if (toggleLive != null) {
            SettingsToggleRow(
                title = toggleLive.first,
                subtitle = context.getString(R.string.iptv_settings_adds_the_provider_s_live_channels_to_the),
                checked = toggleLiveValue,
                onToggle = { toggleLiveValue = !toggleLiveValue }
            )
        }
        // The guide switch only matters when TV channels are included.
        if (toggle != null && (toggleLive == null || toggleLiveValue)) {
            SettingsToggleRow(
                title = toggle.first,
                subtitle = null,
                checked = toggleValue,
                onToggle = { toggleValue = !toggleValue }
            )
        }
        if (toggle2 != null) {
            SettingsToggleRow(
                title = toggle2.first,
                subtitle = context.getString(R.string.iptv_settings_adds_the_provider_s_movies_and_series_to),
                checked = toggle2Value,
                onToggle = { toggle2Value = !toggle2Value }
            )
        }
        }
        formError?.let { Text(it, color = NuvioTheme.colors.Error, style = MaterialTheme.typography.bodySmall) }
        SettingsDialogActionRow {
            SettingsDialogActionButton(text = context.getString(R.string.action_cancel), onClick = onDismiss)
            SettingsDialogActionButton(
                text = context.getString(R.string.action_save),
                onClick = {
                    val v = values.mapIndexed { i, value ->
                        when {
                            fields[i].defaultHttp -> completePlaylistAddress(value.value)
                            i in preserveWhitespaceAt -> value.value
                            else -> value.value.trim()
                        }
                    }
                    formError = validate?.invoke(v)
                    if (formError == null) when {
                        onSaveAll != null -> onSaveAll(v, toggleValue, toggle2Value, toggleLiveValue)
                        onSaveBoth != null -> onSaveBoth(v, toggleValue, toggle2Value)
                        else -> onSave(v, toggleValue)
                    }
                },
                primary = true
            )
        }
    }
}

@Composable
internal fun ActionListDialog(
    title: String,
    actions: List<Pair<String, () -> Unit>>,
    onDismiss: () -> Unit,
    /** A line of information under the title (wraps when it's long). */
    subtitle: String? = null
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(80)
        runCatching { first.requestFocus() }
    }
    NuvioDialog(onDismiss = onDismiss, title = title, subtitle = subtitle, width = 460.dp) {
        // Scrollable: on a 1080p TV not every option fits, and the last ones were unreachable.
        LazyColumn(
            modifier = Modifier.heightIn(max = 380.dp),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xxs)
        ) {
            itemsIndexed(actions) { i, (label, action) ->
                SettingsActionRow(
                    title = label,
                    subtitle = null,
                    onClick = action,
                    modifier = if (i == 0) Modifier.focusRequester(first) else Modifier
                )
            }
        }
    }
}

@Composable
internal fun ConfirmDeleteDialog(
    title: String,
    message: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    confirmLabel: String = stringResource(R.string.action_delete)
) {
    val context = LocalContext.current
    val cancelFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(80)
        runCatching { cancelFocus.requestFocus() }
    }
    NuvioDialog(onDismiss = onDismiss, title = title, subtitle = message, width = 520.dp) {
        SettingsDialogActionRow {
            // Cancel is focused first, so a stray OK press can't delete anything.
            androidx.compose.foundation.layout.Box(Modifier.focusRequester(cancelFocus)) {
                SettingsDialogActionButton(text = context.getString(R.string.action_cancel), onClick = onDismiss)
            }
            SettingsDialogActionButton(text = confirmLabel, onClick = onConfirm, primary = true)
        }
    }
}

/** The restore prompt's text: what's replaced, when the saved copy was made and where, and a warning when it's old. */
internal fun restoreMessage(context: Context, loaded: Boolean, info: com.nuvio.tv.livetv.sync.LiveTvDriveSync.BackupInfo?, localChangedAt: Long): String {
    val base = context.getString(R.string.iptv_settings_this_tv_s_live_tv_setup_playlists_guides)
    if (!loaded) return context.getString(R.string.iptv_settings_1_s_checking_when_it_was_saved, base)
    if (info == null || info.savedAtMs <= 0L) return base
    val now = System.currentTimeMillis()
    val days = ((now - info.savedAtMs) / (24 * 60 * 60_000L)).toInt()
    val ago = when {
        now - info.savedAtMs < 60 * 60_000L -> context.getString(R.string.iptv_settings_less_than_an_hour_ago)
        days < 1 -> context.getString(R.string.iptv_settings_today)
        days == 1 -> context.getString(R.string.iptv_settings_yesterday)
        days < 14 -> context.resources.getQuantityString(R.plurals.iptv_settings_days_ago, days, days)
        days < 60 -> context.resources.getQuantityString(R.plurals.iptv_settings_weeks_ago, days / 7, days / 7)
        else -> context.resources.getQuantityString(R.plurals.iptv_settings_months_ago, days / 30, days / 30)
    }
    val stamp = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, context.settingsLocale).format(java.util.Date(info.savedAtMs))
    val where = if (info.fromThisTv) context.getString(R.string.iptv_settings_this_tv) else info.device
    val saved = context.getString(R.string.iptv_settings_saved_1_s_on_2_s_3_s, stamp, where, ago)
    val warning = when {
        localChangedAt > info.savedAtMs + 60_000L ->
            context.getString(R.string.iptv_settings_this_tv_has_changes_made_after_that_copy)
        days >= 7 ->
            context.getString(R.string.iptv_settings_that_copy_is_1_s_if_your_playlists, ago)
        else -> null
    }
    return listOfNotNull(base, saved, warning).joinToString("\n\n")
}

@Composable
internal fun UnhideDialog(
    title: String,
    entries: List<Pair<String, String>>,
    onUnhide: (String) -> Unit,
    onUnhideAll: () -> Unit,
    onDismiss: () -> Unit,
    itemAction: String = stringResource(R.string.iptv_settings_show),
    allLabel: String = stringResource(R.string.iptv_settings_show_all),
    emptyText: String = stringResource(R.string.iptv_settings_nothing_is_hidden),
    hintText: String = stringResource(R.string.iptv_settings_select_an_item_to_show_it_again)
) {
    val context = LocalContext.current
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(80)
        runCatching { first.requestFocus() }
    }
    NuvioDialog(
        onDismiss = onDismiss,
        title = title,
        subtitle = if (entries.isEmpty()) emptyText else hintText,
        width = 560.dp
    ) {
        if (entries.isEmpty()) {
            SettingsDialogActionRow {
                SettingsDialogActionButton(text = context.getString(R.string.action_close), onClick = onDismiss, primary = true)
            }
        } else {
            LazyColumn(
                modifier = Modifier.heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xxs)
            ) {
                item(key = "__all__") {
                    SettingsActionRow(
                        title = allLabel,
                        subtitle = null,
                        value = "${entries.size}",
                        onClick = onUnhideAll,
                        modifier = Modifier.focusRequester(first)
                    )
                }
                items(entries, key = { it.first }) { (key, label) ->
                    SettingsActionRow(title = label, subtitle = null, value = itemAction, onClick = { onUnhide(key) })
                }
            }
        }
    }
}
