package com.notflix.mobile.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import com.notflix.mobile.streams.NotflixProfileContext
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.player.PlayerSettingsUiState
import com.nuvio.app.features.settings.*
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** Deliberate allowlist: no authentication, personal data, profile/PIN or source migration. */
internal data class NotflixSettingsResetAction(val id: String, val title: StringResource, val reset: () -> Unit)

internal fun notflixSettingsResetActions(section: NotflixSettingsSection): List<NotflixSettingsResetAction> {
    val defaults = PlayerSettingsUiState()
    return when (section) {
        NotflixSettingsSection.PROFILE -> emptyList() // All settings here are protected or personal data.
        NotflixSettingsSection.PLAYBACK -> listOf(
            NotflixSettingsResetAction("preferredAudioLanguage", Res.string.settings_playback_preferred_audio_language) { PlayerSettingsRepository.setPreferredAudioLanguage(defaults.preferredAudioLanguage) },
            NotflixSettingsResetAction("secondaryPreferredAudioLanguage", Res.string.settings_playback_secondary_audio_language) { PlayerSettingsRepository.setSecondaryPreferredAudioLanguage(defaults.secondaryPreferredAudioLanguage) },
            NotflixSettingsResetAction("streamAutoPlayMode", Res.string.settings_playback_stream_selection_mode) { PlayerSettingsRepository.setStreamAutoPlayMode(defaults.streamAutoPlayMode) },
            NotflixSettingsResetAction("streamAutoPlayNextEpisodeEnabled", Res.string.settings_playback_auto_play_next_episode) { PlayerSettingsRepository.setStreamAutoPlayNextEpisodeEnabled(defaults.streamAutoPlayNextEpisodeEnabled) },
            NotflixSettingsResetAction("touchGesturesEnabled", Res.string.settings_playback_touch_gestures) { PlayerSettingsRepository.setTouchGesturesEnabled(defaults.touchGesturesEnabled) },
        )
        NotflixSettingsSection.SUBTITLES -> listOf(
            NotflixSettingsResetAction("preferredSubtitleLanguage", Res.string.settings_playback_preferred_subtitle_language) { PlayerSettingsRepository.setPreferredSubtitleLanguage(defaults.preferredSubtitleLanguage) },
            NotflixSettingsResetAction("secondaryPreferredSubtitleLanguage", Res.string.settings_playback_secondary_subtitle_language) { PlayerSettingsRepository.setSecondaryPreferredSubtitleLanguage(defaults.secondaryPreferredSubtitleLanguage) },
            NotflixSettingsResetAction("subtitleStyle", Res.string.settings_playback_section_subtitle_rendering) { PlayerSettingsRepository.setSubtitleStyle(defaults.subtitleStyle) },
        )
        NotflixSettingsSection.HOME -> listOf(
            NotflixSettingsResetAction("posterStyle", Res.string.settings_poster_card_style) { com.nuvio.app.core.ui.PosterCardStyleRepository.resetToDefaults() },
            NotflixSettingsResetAction("catalogPreferences", Res.string.settings_homescreen_section_catalogs) {
                com.nuvio.app.features.home.HomeCatalogSettingsRepository.resetCatalogPreferencesToDefaults()
            },
        )
        NotflixSettingsSection.DOWNLOADS -> listOf(
            NotflixSettingsResetAction("smartDownloads", Res.string.extras_smart_downloads_title) {
                com.notflix.mobile.downloads.NotflixSmartDownloads.update {
                    com.notflix.mobile.downloads.SmartDownloadsSettings()
                }
            },
        )
        NotflixSettingsSection.ACCOUNTS -> listOf(
            NotflixSettingsResetAction("animeSkipEnabled", Res.string.settings_playback_anime_skip) { PlayerSettingsRepository.setAnimeSkipEnabled(defaults.animeSkipEnabled) },
        )
        NotflixSettingsSection.ADDONS -> emptyList()
        NotflixSettingsSection.SYSTEM -> listOf(
            NotflixSettingsResetAction("rememberLastProfile", Res.string.settings_advanced_remember_last_profile) { com.nuvio.app.features.profiles.ProfileRepository.setRememberLastProfileEnabled(false) },
        )
    }
}

internal fun applyNotflixSettingsReset(actions: List<NotflixSettingsResetAction>, isCurrent: () -> Boolean): Boolean {
    if (!isCurrent()) return false
    // Existing setters are synchronous; no suspension can move a write to another owner.
    for (action in actions) {
        if (!isCurrent()) return false
        action.reset()
    }
    return true
}

@Composable
internal fun NotflixSettingsResetConfirmation(section: NotflixSettingsSection, onDismiss: () -> Unit,
    actions: List<NotflixSettingsResetAction> = notflixSettingsResetActions(section)) {
    val owner = remember { NotflixProfileContext() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.notflix_settings_reset) + " · " + stringResource(section.title)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(stringResource(Res.string.notflix_settings_reset_scope))
            actions.forEach { Text("• " + stringResource(it.title)) }
        } },
        confirmButton = { TextButton(enabled = actions.isNotEmpty(), onClick = {
            applyNotflixSettingsReset(actions, owner::isCurrent)
            onDismiss()
        }) { Text(stringResource(Res.string.notflix_settings_reset)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) } },
    )
}

@Composable
internal fun NotflixSettingsNewsRow() {
    var open by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val items = org.jetbrains.compose.resources.stringArrayResource(Res.array.notflix_tv_whats_new_items)
    SettingsNavigationRow(title = stringResource(Res.string.notflix_tv_whats_new_title), description = null,
        isTablet = false, onClick = { open = true })
    if (open) com.notflix.mobile.updater.NotflixWhatsNewScreen(com.nuvio.app.core.build.AppVersionConfig.VERSION_NAME, items) { open = false }
}
