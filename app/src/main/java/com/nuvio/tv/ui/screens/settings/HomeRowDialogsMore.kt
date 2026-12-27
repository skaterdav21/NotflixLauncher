package com.nuvio.tv.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.R
import com.nuvio.tv.livetv.home.HomeRowsSetupViewModel
import com.nuvio.tv.livetv.ui.TextInputDialog
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.theme.NuvioTheme

/** What rows' titles say: the playlist, the add-on and the type. */
@Composable
internal fun RowNamesDialog(
    viewModel: HomeRowsSetupViewModel,
    onDismiss: () -> Unit,
    layout: LayoutSettingsViewModel = hiltViewModel()
) {
    val playlistNames by viewModel.playlistNames.collectAsStateWithLifecycle()
    val layoutState by layout.uiState.collectAsStateWithLifecycle()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocusAfterFrames() }
    NuvioDialog(
        onDismiss = onDismiss,
        title = stringResource(R.string.settings_home_row_names),
        subtitle = stringResource(R.string.settings_home_row_names_desc),
        width = 640.dp
    ) {
        SettingsToggleRow(
            title = stringResource(R.string.home_rows_playlist_names),
            subtitle = stringResource(R.string.home_rows_playlist_names_hint),
            checked = playlistNames,
            onToggle = { viewModel.setPlaylistNames(!playlistNames) },
            modifier = Modifier.focusRequester(focus)
        )
        LayoutRowNamesSection(layoutState, layout::onEvent)
    }
}

/** The Live TV row built into Home: on or off for this profile, what it shows and what OK does. */
@Composable
internal fun LiveTvHomeRowDialog(viewModel: HomeRowsSetupViewModel, onDismiss: () -> Unit) {
    val settings by viewModel.liveSettings.collectAsStateWithLifecycle()
    val shown by viewModel.liveRowShown.collectAsStateWithLifecycle()
    val customGroups by viewModel.customGroups.collectAsStateWithLifecycle()
    var picking by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }

    val sources = listOf(
        "favorites" to stringResource(R.string.iptv_settings_favorites),
        "recent" to stringResource(R.string.iptv_settings_recently_watched)
    ) + customGroups
    val orders = listOf(
        "yours" to stringResource(R.string.iptv_settings_your_order),
        "number" to stringResource(R.string.iptv_settings_channel_number),
        "ending" to stringResource(R.string.iptv_settings_ending_soonest)
    )
    // A group that was deleted falls back to Favorites, as on Home.
    val source = sources.firstOrNull { it.first == settings.homeRowSource } ?: sources.first()
    val order = orders.firstOrNull { it.first == settings.homeRowSort } ?: orders.first()

    when (picking) {
        "title" -> {
            TextInputDialog(
                title = stringResource(R.string.iptv_settings_home_row_title),
                initial = settings.homeRowTitle,
                hint = stringResource(R.string.iptv_settings_live_tv),
                confirmLabel = stringResource(R.string.action_save),
                onDismiss = { picking = null },
                onConfirm = { text -> viewModel.updateLive { it.copy(homeRowTitle = text.trim()) }; picking = null }
            )
            return
        }
        "source" -> {
            SettingsSingleChoiceDialog(
                title = stringResource(R.string.iptv_settings_channels_in_the_row_2),
                options = sources.map { (id, name) -> SettingsPickerOption(id, name) },
                selectedValue = source.first,
                onOptionSelected = { id -> viewModel.updateLive { it.copy(homeRowSource = id) }; picking = null },
                onDismiss = { picking = null }
            )
            return
        }
        "order" -> {
            SettingsSingleChoiceDialog(
                title = stringResource(R.string.iptv_settings_row_order),
                options = orders.map { (id, name) -> SettingsPickerOption(id, name) },
                selectedValue = order.first,
                onOptionSelected = { id -> viewModel.updateLive { it.copy(homeRowSort = id) }; picking = null },
                onDismiss = { picking = null }
            )
            return
        }
    }

    LaunchedEffect(Unit) { focus.requestFocusAfterFrames() }
    NuvioDialog(onDismiss = onDismiss, title = stringResource(R.string.settings_home_live_row), width = 640.dp) {
        Column(
            modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xxs)
        ) {
            SettingsToggleRow(
                title = stringResource(R.string.settings_home_live_row_show),
                subtitle = stringResource(R.string.iptv_settings_for_this_profile_tucked_above_your_top_row),
                checked = shown,
                onToggle = viewModel::toggleLiveRow,
                modifier = Modifier.focusRequester(focus)
            )
            if (shown) {
                SettingsActionRow(
                    title = stringResource(R.string.iptv_settings_channels_in_the_row),
                    subtitle = stringResource(R.string.iptv_settings_which_channels_appear_favorites_recently_watched_or_one),
                    value = source.second,
                    onClick = { picking = "source" }
                )
                SettingsActionRow(
                    title = stringResource(R.string.iptv_settings_row_title),
                    subtitle = stringResource(R.string.iptv_settings_the_name_shown_above_the_row),
                    value = settings.homeRowTitle.ifBlank { stringResource(R.string.iptv_settings_live_tv) },
                    onClick = { picking = "title" }
                )
                SettingsActionRow(
                    title = stringResource(R.string.iptv_settings_row_order),
                    subtitle = stringResource(R.string.iptv_settings_your_order_channel_number_or_the_shows_ending),
                    value = order.second,
                    onClick = { picking = "order" }
                )
                SettingsToggleRow(
                    title = stringResource(R.string.iptv_settings_hide_channels_with_no_listings),
                    subtitle = stringResource(R.string.iptv_settings_leaves_out_channels_showing_only_programming_or_no),
                    checked = settings.homeRowHidePlaceholders,
                    onToggle = { viewModel.updateLive { it.copy(homeRowHidePlaceholders = !it.homeRowHidePlaceholders) } }
                )
                SettingsToggleRow(
                    title = stringResource(R.string.iptv_settings_ok_opens_the_guide),
                    subtitle = stringResource(R.string.iptv_settings_off_ok_plays_the_channel_full_screen_on),
                    checked = settings.homeRowOpensGuide,
                    onToggle = { viewModel.updateLive { it.copy(homeRowOpensGuide = !it.homeRowOpensGuide) } }
                )
                SettingsToggleRow(
                    title = stringResource(R.string.iptv_settings_show_what_s_next),
                    subtitle = stringResource(R.string.iptv_settings_a_next_9_00_the_news_line_on),
                    checked = settings.homeRowShowNext,
                    onToggle = { viewModel.updateLive { it.copy(homeRowShowNext = !it.homeRowShowNext) } }
                )
                SettingsToggleRow(
                    title = stringResource(R.string.iptv_settings_compact_cards),
                    subtitle = stringResource(R.string.iptv_settings_just_the_logo_and_the_show_name),
                    checked = settings.homeRowCompact,
                    onToggle = { viewModel.updateLive { it.copy(homeRowCompact = !it.homeRowCompact) } }
                )
            }
        }
    }
}
