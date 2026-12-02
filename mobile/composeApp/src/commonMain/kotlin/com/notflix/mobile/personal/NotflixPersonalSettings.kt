package com.notflix.mobile.personal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.DialogOption
import com.notflix.mobile.shell.NotflixFullScreen
import androidx.compose.foundation.layout.padding
import com.nuvio.app.features.settings.SettingsGroupDivider
import com.nuvio.app.features.settings.SettingsNavigationRow
import com.nuvio.app.features.settings.SettingsSwitchRow
import com.nuvio.app.features.profiles.ProfileRepository
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.notflix_tv_autoplay_post_play_recommendations
import nuvio.composeapp.generated.resources.notflix_tv_autoplay_post_play_recommendations_sub
import nuvio.composeapp.generated.resources.notflix_tv_still_watching_setting_sub
import nuvio.composeapp.generated.resources.notflix_tv_still_watching_setting_title
import nuvio.composeapp.generated.resources.notflix_tv_still_watching_threshold_sub
import nuvio.composeapp.generated.resources.notflix_tv_still_watching_threshold_title
import org.jetbrains.compose.resources.stringResource

/** The rows of «¿Sigues viendo?» and the recommendations at the end, inside the Notflix settings group. */
@Composable
internal fun NotflixPersonalSettingsRows(isTablet: Boolean, onOpenThreshold: () -> Unit) {
    val revision by NotflixStillWatching.revision.collectAsStateWithLifecycle()
    val profile by ProfileRepository.state.collectAsStateWithLifecycle()
    val stillWatching = remember(revision, profile) { NotflixStillWatching.enabled() }
    val threshold = remember(revision, profile) { NotflixStillWatching.threshold() }
    val recommendations = remember(revision, profile) { NotflixPostPlayRules.enabled() }
    SettingsGroupDivider(isTablet)
    SettingsSwitchRow(
        title = stringResource(Res.string.notflix_tv_still_watching_setting_title),
        description = stringResource(Res.string.notflix_tv_still_watching_setting_sub),
        checked = stillWatching,
        isTablet = isTablet,
        onCheckedChange = { NotflixStillWatching.setEnabled(it) },
    )
    if (stillWatching) {
        SettingsGroupDivider(isTablet)
        SettingsNavigationRow(
            title = stringResource(Res.string.notflix_tv_still_watching_threshold_title),
            description = threshold.toString(),
            isTablet = isTablet,
            onClick = onOpenThreshold,
        )
    }
    SettingsGroupDivider(isTablet)
    SettingsSwitchRow(
        title = stringResource(Res.string.notflix_tv_autoplay_post_play_recommendations),
        description = stringResource(Res.string.notflix_tv_autoplay_post_play_recommendations_sub),
        checked = recommendations,
        isTablet = isTablet,
        onCheckedChange = { NotflixPostPlayRules.setEnabled(it) },
    )
}

/** 2 to 6 auto-played episodes before asking. */
@Composable
internal fun NotflixStillWatchingThresholdDialog(onDismiss: () -> Unit) {
    val current = NotflixStillWatching.threshold()
    NotflixFullScreen(title = stringResource(Res.string.notflix_tv_still_watching_threshold_title), onBack = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            androidx.compose.material3.Text(
                stringResource(Res.string.notflix_tv_still_watching_threshold_sub),
                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
            )
            (NotflixStillWatchingRules.MIN_EPISODE_THRESHOLD..NotflixStillWatchingRules.MAX_EPISODE_THRESHOLD).forEach { value ->
                DialogOption(
                    text = value.toString(),
                    selected = value == current,
                    onClick = {
                        NotflixStillWatching.setThreshold(value)
                        onDismiss()
                    },
                )
            }
        }
    }
}
