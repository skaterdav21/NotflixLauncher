package com.nuvio.tv.ui.screens.settings

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.core.launcher.ButtonAction
import com.nuvio.tv.core.launcher.MappablePage

/** A side menu page's name, as Button Mapper shows it. */
@Composable
internal fun mappablePageName(page: MappablePage): String = stringResource(
    when (page) {
        MappablePage.DISCOVER -> R.string.button_mapper_page_discover
        MappablePage.NUTUBE -> R.string.button_mapper_page_nutube
        MappablePage.MUSIC -> R.string.button_mapper_page_music
        MappablePage.APPS -> R.string.button_mapper_page_apps
        MappablePage.CALENDAR -> R.string.button_mapper_page_calendar
        MappablePage.SPORTS -> R.string.button_mapper_page_sports
        MappablePage.ON_DEMAND -> R.string.button_mapper_page_on_demand
        MappablePage.RECORDINGS -> R.string.button_mapper_page_recordings
        MappablePage.DOWNLOADS -> R.string.button_mapper_page_downloads
        MappablePage.COLLECTIONS -> R.string.button_mapper_page_collections
    }
)

/** Labels for the actions in ButtonMapperExtraActions.kt; null for every other action. */
@Composable
internal fun extraButtonActionLabel(action: ButtonAction): String? = when (action) {
    is ButtonAction.OpenPage -> stringResource(R.string.button_mapper_open_page, mappablePageName(action.page))
    ButtonAction.OpenQuickSettings -> stringResource(R.string.button_mapper_open_quick_settings)
    ButtonAction.OpenGoogleHome -> stringResource(R.string.button_mapper_open_google_home)
    ButtonAction.OpenNowPlaying -> stringResource(R.string.button_mapper_open_now_playing)
    ButtonAction.BackgroundAudioPlayPause -> stringResource(R.string.button_mapper_background_audio_play_pause)
    ButtonAction.OpenRecentApps -> stringResource(R.string.button_mapper_open_recent_apps)
    else -> null
}

/** Button Mapper's "Pages" section: every side menu page without an action of its own. */
internal fun LazyListScope.pageActionOptions(
    currentAction: ButtonAction,
    onSelectAction: (ButtonAction) -> Unit,
) {
    item(key = "cat_pages") {
        CategorySectionLabel(stringResource(R.string.button_mapper_x_sec_pages))
    }
    MappablePage.entries.forEach { page ->
        item(key = "act_page_${page.id}") {
            val name = mappablePageName(page)
            val action = ButtonAction.OpenPage(page)
            DialogOptionCard(
                title = stringResource(R.string.button_mapper_open_page, name),
                subtitle = stringResource(R.string.button_mapper_open_page_subtitle, name),
                selected = currentAction == action,
                onClick = { onSelectAction(action) }
            )
        }
    }
}

/** The gear menu's actions, for the Launcher section. */
internal fun LazyListScope.gearMenuActionOptions(
    currentAction: ButtonAction,
    onSelectAction: (ButtonAction) -> Unit,
) {
    item(key = "act_quick_settings") {
        DialogOptionCard(
            title = stringResource(R.string.button_mapper_open_quick_settings),
            subtitle = stringResource(R.string.button_mapper_open_quick_settings_subtitle),
            selected = currentAction == ButtonAction.OpenQuickSettings,
            onClick = { onSelectAction(ButtonAction.OpenQuickSettings) }
        )
    }
    item(key = "act_google_home") {
        DialogOptionCard(
            title = stringResource(R.string.button_mapper_open_google_home),
            subtitle = stringResource(R.string.button_mapper_open_google_home_subtitle),
            selected = currentAction == ButtonAction.OpenGoogleHome,
            onClick = { onSelectAction(ButtonAction.OpenGoogleHome) }
        )
    }
}

/** Android's recent apps screen, for the Android section. */
internal fun LazyListScope.recentAppsActionOption(
    currentAction: ButtonAction,
    onSelectAction: (ButtonAction) -> Unit,
) {
    item(key = "act_recent_apps") {
        DialogOptionCard(
            title = stringResource(R.string.button_mapper_open_recent_apps),
            subtitle = stringResource(R.string.button_mapper_open_recent_apps_subtitle),
            selected = currentAction == ButtonAction.OpenRecentApps,
            onClick = { onSelectAction(ButtonAction.OpenRecentApps) }
        )
    }
}

/** Now playing actions, for the Media section. */
internal fun LazyListScope.nowPlayingActionOptions(
    currentAction: ButtonAction,
    onSelectAction: (ButtonAction) -> Unit,
) {
    item(key = "act_now_playing") {
        DialogOptionCard(
            title = stringResource(R.string.button_mapper_open_now_playing),
            subtitle = stringResource(R.string.button_mapper_open_now_playing_subtitle),
            selected = currentAction == ButtonAction.OpenNowPlaying,
            onClick = { onSelectAction(ButtonAction.OpenNowPlaying) }
        )
    }
    item(key = "act_background_audio") {
        DialogOptionCard(
            title = stringResource(R.string.button_mapper_background_audio_play_pause),
            subtitle = stringResource(R.string.button_mapper_background_audio_play_pause_subtitle),
            selected = currentAction == ButtonAction.BackgroundAudioPlayPause,
            onClick = { onSelectAction(ButtonAction.BackgroundAudioPlayPause) }
        )
    }
}
