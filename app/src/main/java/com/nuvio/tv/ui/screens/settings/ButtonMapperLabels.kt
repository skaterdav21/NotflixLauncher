package com.nuvio.tv.ui.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.core.apps.InstalledApp
import com.nuvio.tv.core.launcher.ButtonAction
import com.nuvio.tv.core.launcher.ButtonCapabilityStatus
import com.nuvio.tv.core.launcher.RemoteButtonCategory

/**
 * Formats a [ButtonAction] into a user-facing label, resolving installed app display names
 * and marking uninstalled apps clearly. (Was in ButtonMapperViewModel; now from string resources.)
 */
@Composable
internal fun formatButtonActionLabel(
    action: ButtonAction,
    installedApps: List<InstalledApp>
): String = when (action) {
    ButtonAction.None -> stringResource(R.string.button_mapper_x_not_assigned)
    ButtonAction.RestoreDefault -> stringResource(R.string.button_mapper_restore_default)
    ButtonAction.GoToTopOfHome -> stringResource(R.string.button_mapper_go_to_top_of_home)
    ButtonAction.OpenHome -> stringResource(R.string.button_mapper_open_home)
    ButtonAction.OpenSearch -> stringResource(R.string.button_mapper_search)
    ButtonAction.OpenLibrary -> stringResource(R.string.button_mapper_x_library)
    ButtonAction.OpenSettings -> stringResource(R.string.button_mapper_x_settings)
    ButtonAction.OpenProfileSwitcher -> stringResource(R.string.button_mapper_x_profile_switcher)
    ButtonAction.OpenApps -> stringResource(R.string.button_mapper_go_to_apps_row)
    ButtonAction.OpenAppDrawer -> stringResource(R.string.button_mapper_open_app_drawer)
    ButtonAction.OpenLiveTv -> stringResource(R.string.button_mapper_open_live_tv)
    ButtonAction.OpenTvGuide -> stringResource(R.string.button_mapper_open_tv_guide)
    ButtonAction.PreviousChannel -> stringResource(R.string.button_mapper_previous_channel)
    ButtonAction.MediaPlayPause -> stringResource(R.string.button_mapper_play_pause)
    ButtonAction.MediaRewind -> stringResource(R.string.button_mapper_rewind)
    ButtonAction.MediaFastForward -> stringResource(R.string.button_mapper_fast_forward)
    ButtonAction.MediaPrevious -> stringResource(R.string.button_mapper_x_previous_track)
    ButtonAction.MediaNext -> stringResource(R.string.button_mapper_x_next_track)
    ButtonAction.MediaStop -> stringResource(R.string.button_mapper_stop)
    is ButtonAction.LaunchApp -> {
        val installed = installedApps.firstOrNull { it.packageName == action.packageName }
        when {
            installed != null -> stringResource(R.string.button_mapper_x_open_app, installed.label)
            action.appLabel.isNotBlank() -> stringResource(R.string.button_mapper_x_open_app_missing, action.appLabel)
            else -> stringResource(R.string.button_mapper_x_open_app_missing, action.packageName)
        }
    }
    ButtonAction.OpenAndroidSettings -> stringResource(R.string.button_mapper_open_android_settings)
    ButtonAction.OpenDisplaySettings -> stringResource(R.string.button_mapper_open_display_settings)
    is ButtonAction.OpenPage,
    ButtonAction.OpenQuickSettings,
    ButtonAction.OpenGoogleHome,
    ButtonAction.OpenNowPlaying,
    ButtonAction.BackgroundAudioPlayPause,
    ButtonAction.OpenRecentApps -> extraButtonActionLabel(action).orEmpty()
}

@Composable
internal fun formatCapabilityBadge(status: ButtonCapabilityStatus): String = when (status) {
    ButtonCapabilityStatus.AVAILABLE_GLOBALLY -> stringResource(R.string.button_mapper_x_available_globally)
    ButtonCapabilityStatus.AVAILABLE_IN_NUVIO -> stringResource(R.string.button_mapper_x_available_in_nuvio)
    ButtonCapabilityStatus.UNKNOWN -> stringResource(R.string.button_mapper_x_unverified_remote)
    ButtonCapabilityStatus.UNAVAILABLE -> stringResource(R.string.button_mapper_x_unavailable)
    ButtonCapabilityStatus.SYSTEM_RESERVED -> stringResource(R.string.button_mapper_x_system_reserved)
}

@Composable
internal fun formatCategoryName(category: RemoteButtonCategory): String = when (category) {
    RemoteButtonCategory.NAVIGATION -> stringResource(R.string.button_mapper_x_cat_navigation)
    RemoteButtonCategory.MEDIA -> stringResource(R.string.button_mapper_x_cat_media)
    RemoteButtonCategory.APP_SHORTCUT -> stringResource(R.string.button_mapper_x_cat_app_shortcut)
    RemoteButtonCategory.TV_CONTROL -> stringResource(R.string.button_mapper_x_cat_tv_control)
    RemoteButtonCategory.COLORED -> stringResource(R.string.button_mapper_x_cat_colored)
    RemoteButtonCategory.OTHER -> stringResource(R.string.button_mapper_x_cat_other)
}
