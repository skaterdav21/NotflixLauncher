package com.nuvio.tv.youtube

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.NuvioMenuDialog
import com.nuvio.tv.ui.components.NuvioMenuRow
import com.nuvio.tv.ui.screens.settings.SettingsActionRow
import com.nuvio.tv.ui.screens.settings.SettingsMultiChoiceDialog
import com.nuvio.tv.ui.screens.settings.SettingsPickerOption
import com.nuvio.tv.ui.screens.settings.SettingsSingleChoiceDialog
import com.nuvio.tv.ui.screens.settings.SettingsToggleRow

/** SponsorBlock: which kinds of segment ask before skipping, and whether the Highlight is offered. */
@Composable
fun NuTubeSponsorChoiceRows() {
    val context = LocalContext.current
    var ask by remember { mutableStateOf(NuTubeSponsorChoices.askCategories(context)) }
    var picking by remember { mutableStateOf(false) }
    var highlight by remember { mutableStateOf(NuTubeSponsorChoices.offerHighlight(context)) }
    val all = YouTubeSettings.sponsorCategories.map { it.first }
    val count = all.count { it in ask }
    SettingsActionRow(
        title = stringResource(R.string.nutube_sb_ask_title),
        subtitle = stringResource(R.string.nutube_sb_ask_sub),
        value = when (count) {
            0 -> stringResource(R.string.nutube_sb_ask_none)
            all.size -> stringResource(R.string.nutube_sb_ask_all)
            else -> stringResource(R.string.nutube_sb_ask_some, count, all.size)
        },
        onClick = { picking = true }
    )
    SettingsToggleRow(
        title = stringResource(R.string.nutube_sb_highlight_title),
        subtitle = stringResource(R.string.nutube_sb_highlight_sub),
        checked = highlight,
        onToggle = {
            highlight = !highlight
            NuTubeSponsorChoices.setOfferHighlight(context, highlight)
        }
    )
    if (picking) {
        SettingsMultiChoiceDialog(
            title = stringResource(R.string.nutube_sb_ask_title),
            subtitle = stringResource(R.string.nutube_sb_ask_dialog_sub),
            options = all.map { SettingsPickerOption(it, stringResource(NuTubeSponsorChoices.labelRes(it))) },
            selectedValues = all.filter { it in ask },
            onValuesSelected = { keys ->
                NuTubeSponsorChoices.setAskCategories(context, keys.toSet())
                ask = keys.toSet()
                picking = false
            },
            onDismiss = { picking = false }
        )
    }
}

/** How long without a button press before autoplay asks "Are you still watching?". */
@Composable
fun NuTubeStillWatchingSettingRow() {
    val context = LocalContext.current
    var hours by remember { mutableStateOf(NuTubeStillWatching.hours(context)) }
    var picking by remember { mutableStateOf(false) }
    SettingsActionRow(
        title = stringResource(R.string.nutube_still_watching_setting),
        subtitle = stringResource(R.string.nutube_still_watching_setting_sub),
        value = NuTubeStillWatching.label(hours),
        onClick = { picking = true }
    )
    if (picking) {
        SettingsSingleChoiceDialog(
            title = stringResource(R.string.nutube_still_watching_setting),
            subtitle = stringResource(R.string.nutube_still_watching_setting_sub),
            options = NuTubeStillWatching.choices.map { SettingsPickerOption(it, NuTubeStillWatching.label(it)) },
            selectedValue = hours,
            onOptionSelected = {
                hours = it
                NuTubeStillWatching.setHours(context, it)
                picking = false
            },
            onDismiss = { picking = false }
        )
    }
}

/** Home rows hidden from a card's menu (NuTubePins.kt): how many, and a list to bring one back. */
@Composable
fun NuTubeHiddenRowsSettingRow() {
    val context = LocalContext.current
    val hidden = remember(NuTubeHiddenRows.changes) { NuTubeHiddenRows.all(context) }
    var open by remember { mutableStateOf(false) }
    SettingsActionRow(
        title = stringResource(R.string.nutube_hidden_rows_title),
        subtitle = stringResource(R.string.nutube_hidden_rows_sub),
        value = if (hidden.isEmpty()) stringResource(R.string.nutube_hidden_rows_none) else hidden.size.toString(),
        enabled = hidden.isNotEmpty(),
        onClick = { open = true }
    )
    if (open && hidden.isNotEmpty()) {
        NuvioMenuDialog(
            title = stringResource(R.string.nutube_hidden_rows_title),
            subtitle = stringResource(R.string.nutube_hidden_rows_sub),
            onDismiss = { open = false },
            suppressFirstKeyUp = false // opened by a press, not a hold
        ) {
            hidden.forEach { title ->
                NuvioMenuRow(
                    title,
                    description = stringResource(R.string.nutube_hidden_rows_show),
                    onClick = {
                        NuTubeHiddenRows.show(context, title)
                        if (hidden.size <= 1) open = false
                    }
                )
            }
        }
    }
}
