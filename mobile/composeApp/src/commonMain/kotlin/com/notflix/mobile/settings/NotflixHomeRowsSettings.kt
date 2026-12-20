package com.notflix.mobile.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.notflix.mobile.home.NotflixHomeRowsPreference
import com.nuvio.app.features.settings.SettingsSwitchRow
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.extras_accent_blue
import nuvio.composeapp.generated.resources.extras_accent_green
import nuvio.composeapp.generated.resources.extras_accent_orange
import nuvio.composeapp.generated.resources.extras_accent_pink
import nuvio.composeapp.generated.resources.extras_accent_purple
import nuvio.composeapp.generated.resources.extras_accent_red
import nuvio.composeapp.generated.resources.extras_accent_title
import nuvio.composeapp.generated.resources.extras_show_addon_name_desc
import nuvio.composeapp.generated.resources.extras_show_addon_name_title
import nuvio.composeapp.generated.resources.extras_show_top10_desc
import nuvio.composeapp.generated.resources.extras_show_top10_title
import nuvio.composeapp.generated.resources.notflix_show_for_you_desc
import nuvio.composeapp.generated.resources.notflix_show_for_you_title
import nuvio.composeapp.generated.resources.notflix_show_my_list_desc
import nuvio.composeapp.generated.resources.notflix_show_my_list_title
import nuvio.composeapp.generated.resources.notflix_floating_nav_bar_desc
import nuvio.composeapp.generated.resources.notflix_floating_nav_bar_title
import nuvio.composeapp.generated.resources.notflix_show_trailer_feed_desc
import nuvio.composeapp.generated.resources.notflix_show_trailer_feed_title
import org.jetbrains.compose.resources.stringResource

/** Theme colour: six fixed accents, red by default (a free colour wheel allows unreadable picks). */
@Composable
internal fun NotflixAccentSettings() {
    val selected = com.notflix.mobile.appearance.NotflixAccent.selected
    com.nuvio.app.features.settings.SettingsChipRow(
        title = stringResource(Res.string.extras_accent_title),
        description = "",
        isTablet = false,
    ) {
        com.notflix.mobile.appearance.NotflixAccentColor.entries.forEach { option ->
            val label = when (option) {
                com.notflix.mobile.appearance.NotflixAccentColor.RED -> Res.string.extras_accent_red
                com.notflix.mobile.appearance.NotflixAccentColor.BLUE -> Res.string.extras_accent_blue
                com.notflix.mobile.appearance.NotflixAccentColor.GREEN -> Res.string.extras_accent_green
                com.notflix.mobile.appearance.NotflixAccentColor.PURPLE -> Res.string.extras_accent_purple
                com.notflix.mobile.appearance.NotflixAccentColor.ORANGE -> Res.string.extras_accent_orange
                com.notflix.mobile.appearance.NotflixAccentColor.PINK -> Res.string.extras_accent_pink
            }
            com.nuvio.app.core.ui.Chip(
                label = stringResource(label),
                selected = selected == option,
                onClick = { com.notflix.mobile.appearance.NotflixAccent.select(option) },
            )
        }
    }
}

/** Home → show the Top 10 rows, and the « · add-on» suffix of catalog rows (per profile). */
@Composable
internal fun NotflixHomeRowsSettings() {
    val profileState by com.nuvio.app.features.profiles.ProfileRepository.state.collectAsStateWithLifecycle()
    val profileId = remember(profileState) { com.nuvio.app.features.profiles.ProfileRepository.activeProfileId }
    val revision by NotflixHomeRowsPreference.revision.collectAsStateWithLifecycle()
    val showTop10 = remember(profileId, revision) { NotflixHomeRowsPreference.showTop10(profileId) }
    val showAddonName = remember(profileId, revision) { NotflixHomeRowsPreference.showAddonName(profileId) }
    SettingsSwitchRow(
        title = stringResource(Res.string.extras_show_top10_title),
        description = stringResource(Res.string.extras_show_top10_desc),
        checked = showTop10,
        isTablet = false,
        onCheckedChange = { NotflixHomeRowsPreference.setShowTop10(profileId, it) },
    )
    SettingsSwitchRow(
        title = stringResource(Res.string.notflix_show_my_list_title),
        description = stringResource(Res.string.notflix_show_my_list_desc),
        checked = remember(profileId, revision) { NotflixHomeRowsPreference.showMyList(profileId) },
        isTablet = false,
        onCheckedChange = { NotflixHomeRowsPreference.setShowMyList(profileId, it) },
    )
    SettingsSwitchRow(
        title = stringResource(Res.string.notflix_show_for_you_title),
        description = stringResource(Res.string.notflix_show_for_you_desc),
        checked = remember(profileId, revision) { NotflixHomeRowsPreference.showForYou(profileId) },
        isTablet = false,
        onCheckedChange = { NotflixHomeRowsPreference.setShowForYou(profileId, it) },
    )
    if (com.notflix.mobile.trailers.NotflixTrailerFeed.supported) {
        SettingsSwitchRow(
            title = stringResource(Res.string.notflix_show_trailer_feed_title),
            description = stringResource(Res.string.notflix_show_trailer_feed_desc),
            checked = remember(profileId, revision) { NotflixHomeRowsPreference.showTrailerFeed(profileId) },
            isTablet = false,
            onCheckedChange = { NotflixHomeRowsPreference.setShowTrailerFeed(profileId, it) },
        )
    }
    SettingsSwitchRow(
        title = stringResource(Res.string.notflix_floating_nav_bar_title),
        description = stringResource(Res.string.notflix_floating_nav_bar_desc),
        checked = remember(profileId, revision) { NotflixHomeRowsPreference.floatingNavBar(profileId) },
        isTablet = false,
        onCheckedChange = { NotflixHomeRowsPreference.setFloatingNavBar(profileId, it) },
    )
    SettingsSwitchRow(
        title = stringResource(Res.string.extras_show_addon_name_title),
        description = stringResource(Res.string.extras_show_addon_name_desc),
        checked = showAddonName,
        isTablet = false,
        onCheckedChange = { NotflixHomeRowsPreference.setShowAddonName(profileId, it) },
    )
}
