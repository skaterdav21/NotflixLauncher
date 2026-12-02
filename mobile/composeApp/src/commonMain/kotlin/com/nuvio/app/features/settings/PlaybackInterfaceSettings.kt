package com.nuvio.app.features.settings

// Notflix: presentation IDs and workspace hooks; Nuvio keeps the original rendering path.

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogOption
import com.nuvio.app.core.ui.DialogSurface
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.notflix.mobile.player.NotflixPlaybackGesturePrefs
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.player.formatPlaybackSpeedLabel
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import com.nuvio.app.features.player.PlayerSettingsUiState

@Composable
internal fun PlaybackInterfaceSettings(
    isTablet: Boolean,
    settings: PlayerSettingsUiState,
) {
    remember { NotflixPlaybackGesturePrefs.ensureLoaded(); true }
    val doubleTapSeekEnabled by NotflixPlaybackGesturePrefs.doubleTapSeekEnabled.collectAsStateWithLifecycle()
    val seekBackwardSeconds by NotflixPlaybackGesturePrefs.seekBackwardSeconds.collectAsStateWithLifecycle()
    val seekForwardSeconds by NotflixPlaybackGesturePrefs.seekForwardSeconds.collectAsStateWithLifecycle()
    var showHoldToSpeedValueDialog by com.notflix.mobile.settings.rememberNotflixSettingFlag()
    var showSeekBackwardDialog by com.notflix.mobile.settings.rememberNotflixSettingFlag()
    var showSeekForwardDialog by com.notflix.mobile.settings.rememberNotflixSettingFlag()
    Column(verticalArrangement = Arrangement.spacedBy(if (isTablet) 18.dp else 12.dp)) {
        SettingsSection(
            title = stringResource(Res.string.settings_playback_page_interface),
            isTablet = isTablet,
        ) {
            SettingsGroup(isTablet = isTablet) {
                SettingsSwitchRow(
                    settingId = "PlaybackInterfaceSettings.settings_playback_legacy_layout",
                    title = stringResource(Res.string.settings_playback_legacy_layout),
                    description = stringResource(Res.string.settings_playback_legacy_layout_description),
                    checked = settings.useLegacyPlayerLayout,
                    isTablet = isTablet,
                    onCheckedChange = PlayerSettingsRepository::setUseLegacyPlayerLayout,
                )
                SettingsGroupDivider(isTablet = isTablet)
                SettingsSwitchRow(
                    settingId = "PlaybackInterfaceSettings.settings_playback_show_loading_overlay",
                    title = stringResource(Res.string.settings_playback_show_loading_overlay),
                    description = stringResource(Res.string.settings_playback_show_loading_overlay_description),
                    checked = settings.showLoadingOverlay,
                    isTablet = isTablet,
                    onCheckedChange = PlayerSettingsRepository::setShowLoadingOverlay,
                )
                SettingsGroupDivider(isTablet = isTablet)
                SettingsSwitchRow(
                    settingId = "PlaybackInterfaceSettings.playback_show_loading_status",
                    title = stringResource(Res.string.playback_show_loading_status),
                    description = stringResource(Res.string.playback_show_loading_status_sub),
                    checked = settings.showPlayerLoadingStatus,
                    isTablet = isTablet,
                    onCheckedChange = PlayerSettingsRepository::setShowPlayerLoadingStatus,
                )
                SettingsGroupDivider(isTablet = isTablet)
                SettingsSwitchRow(
                    settingId = "PlaybackInterfaceSettings.settings_playback_pause_overlay",
                    title = stringResource(Res.string.settings_playback_pause_overlay),
                    description = stringResource(Res.string.settings_playback_pause_overlay_description),
                    checked = settings.pauseOverlayEnabled,
                    isTablet = isTablet,
                    onCheckedChange = PlayerSettingsRepository::setPauseOverlayEnabled,
                )
                SettingsGroupDivider(isTablet = isTablet)
                SettingsSwitchRow(
                    settingId = "PlaybackInterfaceSettings.settings_playback_parental_guide",
                    title = stringResource(Res.string.settings_playback_parental_guide),
                    description = stringResource(Res.string.settings_playback_parental_guide_description),
                    checked = settings.showParentalGuide,
                    isTablet = isTablet,
                    onCheckedChange = PlayerSettingsRepository::setShowParentalGuide,
                )
                SettingsGroupDivider(isTablet = isTablet)
                SettingsSwitchRow(
                    settingId = "PlaybackInterfaceSettings.settings_playback_touch_gestures",
                    title = stringResource(Res.string.settings_playback_touch_gestures),
                    description = stringResource(Res.string.settings_playback_touch_gestures_description),
                    checked = settings.touchGesturesEnabled,
                    enabled = !settings.externalPlayerEnabled,
                    isTablet = isTablet,
                    onCheckedChange = PlayerSettingsRepository::setTouchGesturesEnabled,
                )
                SettingsGroupDivider(isTablet = isTablet)
                SettingsSwitchRow(
                    settingId = "PlaybackInterfaceSettings.extras_double_tap_seek_title",
                    title = stringResource(Res.string.extras_double_tap_seek_title),
                    description = stringResource(Res.string.extras_double_tap_seek_desc),
                    checked = doubleTapSeekEnabled,
                    enabled = !settings.externalPlayerEnabled,
                    isTablet = isTablet,
                    onCheckedChange = NotflixPlaybackGesturePrefs::setDoubleTapSeekEnabled,
                )
                if (!settings.externalPlayerEnabled) {
                    SettingsGroupDivider(isTablet = isTablet)
                    SettingsNavigationRow(
                        settingId = "PlaybackInterfaceSettings.extras_seek_backward_title",
                        title = stringResource(Res.string.extras_seek_backward_title),
                        description = stringResource(Res.string.extras_seek_seconds, seekBackwardSeconds),
                        isTablet = isTablet,
                        onClick = { showSeekBackwardDialog = true },
                    )
                    SettingsGroupDivider(isTablet = isTablet)
                    SettingsNavigationRow(
                        settingId = "PlaybackInterfaceSettings.extras_seek_forward_title",
                        title = stringResource(Res.string.extras_seek_forward_title),
                        description = stringResource(Res.string.extras_seek_seconds, seekForwardSeconds),
                        isTablet = isTablet,
                        onClick = { showSeekForwardDialog = true },
                    )
                }
                SettingsGroupDivider(isTablet = isTablet)
                SettingsSwitchRow(
                    settingId = "PlaybackInterfaceSettings.settings_playback_hold_to_speed",
                    title = stringResource(Res.string.settings_playback_hold_to_speed),
                    description = stringResource(Res.string.settings_playback_hold_to_speed_description),
                    checked = settings.holdToSpeedEnabled,
                    enabled = !settings.externalPlayerEnabled,
                    isTablet = isTablet,
                    onCheckedChange = PlayerSettingsRepository::setHoldToSpeedEnabled,
                )
                if (settings.holdToSpeedEnabled && !settings.externalPlayerEnabled) {
                    SettingsGroupDivider(isTablet = isTablet)
                    SettingsNavigationRow(
                        settingId = "PlaybackInterfaceSettings.settings_playback_hold_speed",
                        title = stringResource(Res.string.settings_playback_hold_speed),
                        description = formatPlaybackSpeedLabel(settings.holdToSpeedValue),
                        isTablet = isTablet,
                        onClick = { showHoldToSpeedValueDialog = true },
                    )
                }
                // Chapters work on every engine: ExoPlayer and libmpv on Android, mpv on iOS.
                SettingsGroupDivider(isTablet = isTablet)
                SettingsSwitchRow(
                    settingId = "PlaybackInterfaceSettings.settings_playback_exo_chapters",
                    title = stringResource(Res.string.settings_playback_exo_chapters),
                    description = stringResource(Res.string.settings_playback_exo_chapters_description),
                    checked = settings.androidExoChaptersEnabled,
                    enabled = !settings.externalPlayerEnabled,
                    isTablet = isTablet,
                    onCheckedChange = PlayerSettingsRepository::setAndroidExoChaptersEnabled,
                )
                SettingsGroupDivider(isTablet = isTablet)
                SettingsSwitchRow(
                    settingId = "PlaybackInterfaceSettings.settings_playback_chapter_title",
                    title = stringResource(Res.string.settings_playback_chapter_title),
                    description = stringResource(Res.string.settings_playback_chapter_title_description),
                    checked = settings.chapterTitleEnabled,
                    enabled = !settings.externalPlayerEnabled && settings.androidExoChaptersEnabled,
                    isTablet = isTablet,
                    onCheckedChange = PlayerSettingsRepository::setChapterTitleEnabled,
                )
            }
        }
    }

    if (showHoldToSpeedValueDialog) {
        HoldToSpeedValueDialog(
            selectedSpeed = settings.holdToSpeedValue,
            onSpeedSelected = { speed ->
                PlayerSettingsRepository.setHoldToSpeedValue(speed)
                showHoldToSpeedValueDialog = false
            },
            onDismiss = { showHoldToSpeedValueDialog = false },
        )
    }

    if (showSeekBackwardDialog) {
        SeekIntervalValueDialog(
            title = stringResource(Res.string.extras_seek_backward_title),
            selectedSeconds = seekBackwardSeconds,
            onSecondsSelected = { seconds ->
                NotflixPlaybackGesturePrefs.setSeekBackwardSeconds(seconds)
                showSeekBackwardDialog = false
            },
            onDismiss = { showSeekBackwardDialog = false },
        )
    }

    if (showSeekForwardDialog) {
        SeekIntervalValueDialog(
            title = stringResource(Res.string.extras_seek_forward_title),
            selectedSeconds = seekForwardSeconds,
            onSecondsSelected = { seconds ->
                NotflixPlaybackGesturePrefs.setSeekForwardSeconds(seconds)
                showSeekForwardDialog = false
            },
            onDismiss = { showSeekForwardDialog = false },
        )
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun SeekIntervalValueDialog(
    title: String,
    selectedSeconds: Int,
    onSecondsSelected: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    DialogSurface(
        onDismissRequest = onDismiss,
        title = title,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            NotflixPlaybackGesturePrefs.SEEK_INTERVAL_OPTIONS.forEach { seconds ->
                DialogOption(
                    text = stringResource(Res.string.extras_seek_seconds, seconds),
                    selected = seconds == selectedSeconds,
                    onClick = { onSecondsSelected(seconds) },
                )
            }
        }

        DialogButtons {
            DialogButton(
                text = stringResource(Res.string.action_done),
                onClick = onDismiss,
            )
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun HoldToSpeedValueDialog(
    selectedSpeed: Float,
    onSpeedSelected: (Float) -> Unit,
    onDismiss: () -> Unit,
) {
    val options = listOf(1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f)

    DialogSurface(
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.settings_playback_hold_speed),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { speed ->
                val isSelected = speed == selectedSpeed
                DialogOption(
                    text = formatPlaybackSpeedLabel(speed),
                    selected = isSelected,
                    onClick = { onSpeedSelected(speed) },
                )
            }
        }

        DialogButtons {
            DialogButton(
                text = stringResource(Res.string.action_done),
                onClick = onDismiss,
            )
        }
    }
}
