package com.nuvio.tv.ui.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import com.nuvio.tv.data.local.AutoSkipSegmentType
import com.nuvio.tv.data.local.InternalPlayerEngine
import com.nuvio.tv.data.local.PlayerPreference
import com.nuvio.tv.data.local.PlayerControlButton
import com.nuvio.tv.data.local.PlayerSettings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.theme.NuvioTheme

@Composable
internal fun PlaybackPlayerSection(
    settings: PlayerSettings,
    releaseDecoderOnBackground: Boolean,
    onUpdate: PlaybackSettingsUpdate,
    onOpenDialog: (PlaybackDialog) -> Unit
) {
    val usesExternalPlayer = settings.playerPreference == PlayerPreference.EXTERNAL

    SettingsActionRow(
        settingId = "PlaybackPlayerSettings.playback_default_player",
        title = stringResource(R.string.playback_default_player),
        subtitle = null,
        value = playerPreferenceLabel(settings.playerPreference),
        onClick = { onOpenDialog(PlaybackDialog.PLAYER_PREFERENCE) }
    )
    SettingsActionRow(
        settingId = "PlaybackPlayerSettings.playback_internal_player_engine",
        title = stringResource(R.string.playback_internal_player_engine),
        subtitle = null,
        value = internalEngineLabel(settings.internalPlayerEngine),
        enabled = !usesExternalPlayer,
        onClick = { onOpenDialog(PlaybackDialog.INTERNAL_ENGINE) }
    )
    // Excludes falling back to the next source: both react to the same failure. Only the switch
    // that is off is locked, so both stay reachable if both ended up on.
    val blockedBySourceFallback = settings.streamAutoPlayFallbackActive && !settings.autoSwitchInternalPlayerOnError
    SettingsToggleRow(
        settingId = "PlaybackPlayerSettings.playback_auto_switch_internal_player_on_error",
        title = stringResource(R.string.playback_auto_switch_internal_player_on_error),
        subtitle = stringResource(
            if (blockedBySourceFallback) {
                R.string.playback_auto_switch_internal_player_blocked_by_fallback
            } else {
                R.string.playback_auto_switch_internal_player_on_error_sub
            }
        ),
        checked = settings.autoSwitchInternalPlayerOnError,
        onToggle = { onUpdate { setAutoSwitchInternalPlayerOnError(!settings.autoSwitchInternalPlayerOnError) } },
        enabled = !usesExternalPlayer && !blockedBySourceFallback
    )
    if (!usesExternalPlayer) {
        SettingsToggleRow(
            title = stringResource(R.string.playback_release_decoder_on_background),
            subtitle = stringResource(R.string.playback_release_decoder_on_background_sub),
            checked = releaseDecoderOnBackground,
            onToggle = { onUpdate { setReleaseDecoderOnBackground(!releaseDecoderOnBackground) } }
        )
    }

    if (settings.playerPreference != PlayerPreference.INTERNAL) {
        SettingsSectionLabel(text = stringResource(R.string.playback_external_player_label))
        SettingsToggleRow(
            settingId = "PlaybackPlayerSettings.playback_external_forward_subtitles",
            title = stringResource(R.string.playback_external_forward_subtitles),
            subtitle = stringResource(R.string.playback_external_forward_subtitles_sub),
            checked = settings.externalPlayerForwardSubtitles,
            onToggle = { onUpdate { setExternalPlayerForwardSubtitles(!settings.externalPlayerForwardSubtitles) } }
        )
        SettingsToggleRow(
            settingId = "PlaybackPlayerSettings.playback_external_send_skip_segments",
            title = stringResource(R.string.playback_external_send_skip_segments),
            subtitle = stringResource(R.string.playback_external_send_skip_segments_sub),
            checked = settings.externalPlayerSendSkipSegments,
            onToggle = { onUpdate { setExternalPlayerSendSkipSegments(!settings.externalPlayerSendSkipSegments) } }
        )
    }
}

@Composable
internal fun PlaybackSkipSegmentsSection(
    settings: PlayerSettings,
    onUpdate: PlaybackSettingsUpdate
) {
    val internalPlayer = settings.playerPreference != PlayerPreference.EXTERNAL
    val autoSkipEnabled = internalPlayer && settings.skipIntroEnabled

    SettingsToggleRow(
        settingId = "PlaybackPlayerSettings.playback_skip_intro",
        title = stringResource(R.string.playback_skip_intro),
        subtitle = stringResource(R.string.playback_skip_intro_sub),
        checked = settings.skipIntroEnabled,
        onToggle = { onUpdate { setSkipIntroEnabled(!settings.skipIntroEnabled) } },
        enabled = internalPlayer
    )

    SettingsSectionLabel(
        text = stringResource(R.string.playback_auto_skip_segments),
        description = stringResource(R.string.playback_auto_skip_segments_sub)
    )
    AutoSkipToggle(
        segment = AutoSkipSegmentType.INTRO,
        title = stringResource(R.string.auto_skip_intro),
        subtitle = stringResource(R.string.auto_skip_intro_sub),
        settings = settings,
        enabled = autoSkipEnabled,
        onUpdate = onUpdate
    )
    AutoSkipToggle(
        segment = AutoSkipSegmentType.RECAP,
        title = stringResource(R.string.auto_skip_recap),
        subtitle = stringResource(R.string.auto_skip_recap_sub),
        settings = settings,
        enabled = autoSkipEnabled,
        onUpdate = onUpdate
    )
    AutoSkipToggle(
        segment = AutoSkipSegmentType.OUTRO,
        title = stringResource(R.string.auto_skip_outro),
        subtitle = stringResource(R.string.auto_skip_outro_sub),
        settings = settings,
        enabled = autoSkipEnabled,
        onUpdate = onUpdate
    )
    AutoSkipToggle(
        segment = AutoSkipSegmentType.MOVIE_CREDITS,
        title = stringResource(R.string.auto_skip_movie_credits),
        subtitle = stringResource(R.string.auto_skip_movie_credits_sub),
        settings = settings,
        enabled = autoSkipEnabled,
        onUpdate = onUpdate
    )
}

@Composable
private fun AutoSkipToggle(
    segment: AutoSkipSegmentType,
    title: String,
    subtitle: String,
    settings: PlayerSettings,
    enabled: Boolean,
    onUpdate: PlaybackSettingsUpdate
) {
    val checked = segment in settings.autoSkipSegmentTypes
    SettingsToggleRow(
        title = title,
        subtitle = subtitle,
        checked = checked,
        onToggle = { onUpdate { setAutoSkipSegmentTypeEnabled(segment, !checked) } },
        enabled = enabled
    )
}

@Composable
internal fun PlaybackPlayerInterfaceSection(
    settings: PlayerSettings,
    onUpdate: PlaybackSettingsUpdate,
    onOpenDialog: (PlaybackDialog) -> Unit
) {
    val internalPlayer = settings.playerPreference != PlayerPreference.EXTERNAL

    SettingsToggleRow(
        settingId = "PlaybackPlayerSettings.playback_loading_overlay",
        title = stringResource(R.string.playback_loading_overlay),
        subtitle = stringResource(R.string.playback_loading_overlay_sub),
        checked = settings.loadingOverlayEnabled,
        onToggle = { onUpdate { setLoadingOverlayEnabled(!settings.loadingOverlayEnabled) } },
        enabled = internalPlayer
    )
    SettingsToggleRow(
        settingId = "PlaybackPlayerSettings.playback_seek_preview",
        title = stringResource(R.string.playback_seek_preview),
        subtitle = stringResource(R.string.playback_seek_preview_sub),
        checked = settings.seekPreviewEnabled,
        onToggle = { onUpdate { setSeekPreviewEnabled(!settings.seekPreviewEnabled) } },
        enabled = internalPlayer,
        expandSubtitleOnFocus = true
    )
    SettingsToggleRow(
        settingId = "PlaybackPlayerSettings.playback_show_loading_status",
        title = stringResource(R.string.playback_show_loading_status),
        subtitle = stringResource(R.string.playback_show_loading_status_sub),
        checked = settings.showPlayerLoadingStatus,
        onToggle = { onUpdate { setShowPlayerLoadingStatus(!settings.showPlayerLoadingStatus) } }
    )
    SettingsToggleRow(
        settingId = "PlaybackPlayerSettings.playback_info",
        title = stringResource(R.string.playback_info),
        subtitle = stringResource(R.string.playback_info_sub),
        checked = settings.showPlaybackInfo,
        onToggle = { onUpdate { setShowPlaybackInfo(!settings.showPlaybackInfo) } },
        enabled = internalPlayer
    )
    val visibleButtonCount = PlayerControlButton.entries.count { it !in settings.hiddenPlayerControls }
    SettingsActionRow(
        title = stringResource(R.string.playback_visible_buttons),
        subtitle = stringResource(R.string.playback_visible_buttons_sub),
        value = stringResource(
            R.string.playback_visible_buttons_value,
            visibleButtonCount,
            PlayerControlButton.entries.size
        ),
        onClick = { onOpenDialog(PlaybackDialog.PLAYER_BUTTONS) },
        enabled = internalPlayer
    )
    SettingsToggleRow(
        settingId = "PlaybackPlayerSettings.playback_pause_overlay",
        title = stringResource(R.string.playback_pause_overlay),
        subtitle = stringResource(R.string.playback_pause_overlay_sub),
        checked = settings.pauseOverlayEnabled,
        onToggle = { onUpdate { setPauseOverlayEnabled(!settings.pauseOverlayEnabled) } },
        enabled = internalPlayer
    )
    SettingsToggleRow(
        settingId = "PlaybackPlayerSettings.playback_osd_clock",
        title = stringResource(R.string.playback_osd_clock),
        subtitle = stringResource(R.string.playback_show_clock_sub),
        checked = settings.osdClockEnabled,
        onToggle = { onUpdate { setOsdClockEnabled(!settings.osdClockEnabled) } },
        enabled = internalPlayer
    )
    SettingsToggleRow(
        settingId = "PlaybackPlayerSettings.playback_parental_guide",
        title = stringResource(R.string.playback_parental_guide),
        subtitle = stringResource(R.string.playback_parental_guide_sub),
        checked = settings.parentalGuideEnabled,
        onToggle = { onUpdate { setParentalGuideEnabled(!settings.parentalGuideEnabled) } },
        enabled = internalPlayer
    )
    // Chapters work on both engines.
    SettingsToggleRow(
        title = stringResource(R.string.playback_exo_chapters_title),
        subtitle = stringResource(R.string.playback_exo_chapters_sub),
        checked = settings.exoChaptersEnabled,
        onToggle = { onUpdate { setExoChaptersEnabled(!settings.exoChaptersEnabled) } },
        enabled = internalPlayer
    )
    SettingsToggleRow(
        title = stringResource(R.string.playback_chapter_title_title),
        subtitle = stringResource(R.string.playback_chapter_title_sub),
        checked = settings.chapterTitleEnabled,
        onToggle = { onUpdate { setChapterTitleEnabled(!settings.chapterTitleEnabled) } },
        enabled = internalPlayer && settings.exoChaptersEnabled
    )
}

@Composable
private fun playerPreferenceLabel(preference: PlayerPreference): String = when (preference) {
    PlayerPreference.INTERNAL -> stringResource(R.string.playback_player_internal)
    PlayerPreference.EXTERNAL -> stringResource(R.string.playback_player_external)
    PlayerPreference.ASK_EVERY_TIME -> stringResource(R.string.playback_player_ask)
}

@Composable
private fun internalEngineLabel(engine: InternalPlayerEngine): String = when (engine) {
    InternalPlayerEngine.EXOPLAYER -> stringResource(R.string.playback_engine_exoplayer)
    InternalPlayerEngine.MVP_PLAYER -> stringResource(R.string.playback_engine_mvplayer)
    InternalPlayerEngine.VLC_PLAYER -> stringResource(R.string.playback_engine_vlc)
    InternalPlayerEngine.AUTO -> stringResource(R.string.playback_player_auto)
}

@Composable
internal fun PlayerPreferenceDialog(
    currentPreference: PlayerPreference,
    onPreferenceSelected: (PlayerPreference) -> Unit,
    onDismiss: () -> Unit
) {
    val options = listOf(
        SettingsPickerOption(PlayerPreference.INTERNAL, stringResource(R.string.playback_player_internal), stringResource(R.string.playback_player_internal_desc)),
        SettingsPickerOption(PlayerPreference.EXTERNAL, stringResource(R.string.playback_player_external), stringResource(R.string.playback_player_external_desc)),
        SettingsPickerOption(PlayerPreference.ASK_EVERY_TIME, stringResource(R.string.playback_player_ask), stringResource(R.string.playback_player_ask_desc))
    )

    SettingsSingleChoiceDialog(
        title = stringResource(R.string.playback_default_player),
        options = options,
        selectedValue = currentPreference,
        onOptionSelected = onPreferenceSelected,
        onDismiss = onDismiss,
        width = 420.dp,
        maxHeight = 320.dp
    )
}

@Composable
internal fun InternalPlayerEngineDialog(
    currentEngine: InternalPlayerEngine,
    onEngineSelected: (InternalPlayerEngine) -> Unit,
    onDismiss: () -> Unit
) {
    val vlcBundled = com.nuvio.tv.launcher.LauncherVlc.isBundled(androidx.compose.ui.platform.LocalContext.current) // Launcher
    val options = listOfNotNull(
        SettingsPickerOption(
            InternalPlayerEngine.EXOPLAYER,
            stringResource(R.string.playback_engine_exoplayer),
            stringResource(R.string.playback_engine_exoplayer_desc)
        ),
        SettingsPickerOption(
            InternalPlayerEngine.MVP_PLAYER,
            stringResource(R.string.playback_engine_mvplayer),
            stringResource(R.string.playback_engine_mvplayer_desc)
        ),
        if (vlcBundled) SettingsPickerOption(
            InternalPlayerEngine.VLC_PLAYER,
            stringResource(R.string.playback_engine_vlc),
            stringResource(R.string.playback_engine_vlc_desc)
        ) else null,
        SettingsPickerOption(
            InternalPlayerEngine.AUTO,
            stringResource(R.string.playback_player_auto),
            stringResource(R.string.playback_player_auto_desc)
        )
    )

    SettingsSingleChoiceDialog(
        title = stringResource(R.string.playback_internal_player_engine),
        options = options,
        selectedValue = currentEngine,
        onOptionSelected = onEngineSelected,
        onDismiss = onDismiss,
        width = 420.dp,
        maxHeight = 420.dp
    )
}

@Composable
internal fun PlayerButtonsDialog(
    settings: PlayerSettings,
    onUpdate: PlaybackSettingsUpdate,
    onDismiss: () -> Unit
) {
    val options = PlayerControlButton.entries.map { control ->
        SettingsPickerOption(control, playerControlLabel(control), playerControlDescription(control))
    }
    SettingsMultiChoiceDialog(
        title = stringResource(R.string.playback_buttons_dialog_title),
        subtitle = stringResource(R.string.playback_buttons_dialog_sub),
        options = options,
        selectedValues = PlayerControlButton.entries.filter { it !in settings.hiddenPlayerControls },
        onValuesSelected = { shown ->
            onUpdate {
                setHiddenPlayerControls(PlayerControlButton.entries.filter { it !in shown }.toSet())
            }
            onDismiss()
        },
        onDismiss = onDismiss,
        showSelectAll = true
    )
}

private fun playerControlLabel(control: PlayerControlButton): String = when (control) {
    PlayerControlButton.NEXT_EPISODE -> "Next Episode Button"
    PlayerControlButton.REPEAT -> "Repeat Button"
    PlayerControlButton.SUBTITLES -> "Subtitles Button"
    PlayerControlButton.SPEED -> "Speed Button"
    PlayerControlButton.QUALITY -> "Quality Button"
    PlayerControlButton.AUDIO -> "Audio Button"
    PlayerControlButton.CHAPTERS -> "Chapters Button"
    PlayerControlButton.SOURCES -> "Sources Button"
    PlayerControlButton.EPISODES -> "Episodes Button"
    PlayerControlButton.PARTY -> "Watch Party Button"
    PlayerControlButton.DOWNLOAD -> "Download Button"
    PlayerControlButton.STREAM_INFO -> "Info Button"
    PlayerControlButton.MORE -> "More Menu"
}

private fun playerControlDescription(control: PlayerControlButton): String = when (control) {
    PlayerControlButton.NEXT_EPISODE -> "The next-episode shortcut in the control row. Auto-play is unaffected."
    PlayerControlButton.REPEAT -> "The repeat shortcut for movies and episodes. It loops the current video until you turn it off."
    PlayerControlButton.SUBTITLES -> "The subtitles shortcut. Subtitles keep working."
    PlayerControlButton.SPEED -> "The speed shortcut. Playback speed is unchanged."
    PlayerControlButton.QUALITY -> "The quality shortcut. The current quality is unchanged."
    PlayerControlButton.AUDIO -> "The audio-track shortcut. The selected track is unchanged."
    PlayerControlButton.CHAPTERS -> "The chapter-list shortcut. Chapter titles on the seek bar remain."
    PlayerControlButton.SOURCES -> "The sources shortcut. Automatic fallback still works."
    PlayerControlButton.EPISODES -> "The episode-list shortcut. Auto-play is unaffected."
    PlayerControlButton.PARTY -> "The Watch Party shortcut. An active party is unchanged."
    PlayerControlButton.DOWNLOAD -> "Save a permitted, non-DRM direct video file to device, USB, or SMB storage."
    PlayerControlButton.STREAM_INFO -> "The stream-info shortcut in the More menu. The remote INFO key still opens it."
    PlayerControlButton.MORE -> "Aspect ratio, stream info, engine switch and reports. Turning this off hides the whole menu."
}

