package com.notflix.mobile.personal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.DialogOption
import com.notflix.mobile.settings.NotflixConfigTransfer
import com.notflix.mobile.shell.NotflixFullScreen
import com.notflix.mobile.shell.notflixShareText
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import com.nuvio.app.features.settings.SettingsGroupDivider
import com.nuvio.app.features.settings.SettingsNavigationRow
import com.nuvio.app.features.settings.SettingsSwitchRow
import com.nuvio.app.features.profiles.ProfileRepository
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.notflix_config_export_sub
import nuvio.composeapp.generated.resources.notflix_config_export_title
import nuvio.composeapp.generated.resources.notflix_config_import_action
import nuvio.composeapp.generated.resources.notflix_config_import_done
import nuvio.composeapp.generated.resources.notflix_config_import_error
import nuvio.composeapp.generated.resources.notflix_config_import_hint
import nuvio.composeapp.generated.resources.notflix_config_import_sub
import nuvio.composeapp.generated.resources.notflix_config_import_title
import nuvio.composeapp.generated.resources.notflix_direct_play_sub
import nuvio.composeapp.generated.resources.notflix_direct_play_title
import nuvio.composeapp.generated.resources.notflix_tv_autoplay_post_play_recommendations
import nuvio.composeapp.generated.resources.notflix_tv_autoplay_post_play_recommendations_sub
import nuvio.composeapp.generated.resources.notflix_tv_still_watching_setting_sub
import nuvio.composeapp.generated.resources.notflix_tv_still_watching_setting_title
import nuvio.composeapp.generated.resources.notflix_tv_still_watching_threshold_sub
import nuvio.composeapp.generated.resources.notflix_tv_still_watching_threshold_title
import org.jetbrains.compose.resources.stringResource

/** The rows of Solo Play, «¿Sigues viendo?», post-play recommendations, and local JSON transfer. */
@Composable
internal fun NotflixPersonalSettingsRows(isTablet: Boolean, onOpenThreshold: () -> Unit) {
    val revision by NotflixStillWatching.revision.collectAsStateWithLifecycle()
    val directPlayRev by NotflixDirectPlay.revision.collectAsStateWithLifecycle()
    val profile by ProfileRepository.state.collectAsStateWithLifecycle()
    val directPlay = remember(directPlayRev, profile) { NotflixDirectPlay.enabled() }
    val stillWatching = remember(revision, profile) { NotflixStillWatching.enabled() }
    val threshold = remember(revision, profile) { NotflixStillWatching.threshold() }
    val recommendations = remember(revision, profile) { NotflixPostPlayRules.enabled() }
    var showImport by remember { mutableStateOf(false) }
    SettingsGroupDivider(isTablet)
    SettingsSwitchRow(
        title = stringResource(Res.string.notflix_direct_play_title),
        description = stringResource(Res.string.notflix_direct_play_sub),
        checked = directPlay,
        isTablet = isTablet,
        onCheckedChange = { NotflixDirectPlay.setEnabled(it) },
    )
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
    SettingsGroupDivider(isTablet)
    SettingsNavigationRow(
        title = stringResource(Res.string.notflix_config_export_title),
        description = stringResource(Res.string.notflix_config_export_sub),
        isTablet = isTablet,
        onClick = {
            val exported = NotflixConfigTransfer.exportCurrent()
            notflixShareText(exported.json)
        },
    )
    SettingsGroupDivider(isTablet)
    SettingsNavigationRow(
        title = stringResource(Res.string.notflix_config_import_title),
        description = stringResource(Res.string.notflix_config_import_sub),
        isTablet = isTablet,
        onClick = { showImport = true },
    )
    if (showImport) {
        NotflixConfigImportScreen(onDismiss = { showImport = false })
    }
}

@Composable
private fun NotflixConfigImportScreen(onDismiss: () -> Unit) {
    var rawJson by remember { mutableStateOf("") }
    var statusText by remember { mutableStateOf<String?>(null) }
    val doneLabel = stringResource(Res.string.notflix_config_import_done)
    val errorLabel = stringResource(Res.string.notflix_config_import_error)
    NotflixFullScreen(title = stringResource(Res.string.notflix_config_import_title), onBack = onDismiss) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(Res.string.notflix_config_import_hint),
                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = rawJson,
                onValueChange = { rawJson = it; statusText = null },
                minLines = 6,
                maxLines = 12,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = {
                    val result = NotflixConfigTransfer.importJson(rawJson)
                    statusText = if (result.error == null) {
                        "$doneLabel (${result.appliedPreferences})"
                    } else {
                        errorLabel
                    }
                },
                enabled = rawJson.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(Res.string.notflix_config_import_action))
            }
            statusText?.let { msg ->
                Text(msg, color = androidx.compose.material3.MaterialTheme.colorScheme.primary)
            }
        }
    }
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
