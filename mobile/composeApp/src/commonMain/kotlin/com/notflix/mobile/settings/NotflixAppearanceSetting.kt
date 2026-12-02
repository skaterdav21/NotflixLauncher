package com.notflix.mobile.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.notflix.mobile.appearance.AppAppearance
import com.notflix.mobile.appearance.NotflixAppearanceRepository
import com.notflix.mobile.age.NotflixAgeLimitDialog
import com.notflix.mobile.age.NotflixAgeLimitRow
import com.notflix.mobile.hidden.NotflixHiddenTitlesDialog
import com.notflix.mobile.personal.NotflixPersonalSettingsRows
import com.notflix.mobile.personal.NotflixStillWatchingThresholdDialog
import com.notflix.mobile.player.NotflixPlayerButtonsDialog
import com.notflix.mobile.player.NotflixPlayerButtonsRow
import com.notflix.mobile.hidden.NotflixHiddenTitlesRow
import com.nuvio.app.features.settings.SettingsGroup
import com.nuvio.app.features.settings.SettingsGroupDivider
import com.nuvio.app.features.settings.SettingsSection
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.notflix_appearance_active
import nuvio.composeapp.generated.resources.notflix_appearance_description
import nuvio.composeapp.generated.resources.notflix_appearance_notflix
import nuvio.composeapp.generated.resources.notflix_appearance_nuvio
import nuvio.composeapp.generated.resources.notflix_appearance_section
import org.jetbrains.compose.resources.stringResource

/**
 * The Notflix/Nuvio switch. It is shown under both appearances, built from Nuvio's own settings
 * components, so it is the way back from either look.
 */
@Composable
internal fun NotflixAppearanceSetting(isTablet: Boolean) {
    val appearance by NotflixAppearanceRepository.appearance.collectAsStateWithLifecycle()
    val toNuvio = com.notflix.mobile.age.rememberGuardedAppearanceChange { NotflixAppearanceRepository.select(AppAppearance.NUVIO) }
    val labels = mapOf(
        AppAppearance.NOTFLIX to stringResource(Res.string.notflix_appearance_notflix),
        AppAppearance.NUVIO to stringResource(Res.string.notflix_appearance_nuvio),
    )
    if (LocalNotflixSettingsFrame.current != null) {
        // Notflix uses its own interface exclusively; the switch back to Nuvio appearance is hidden.
        return
    }
    SettingsSection(
        title = stringResource(Res.string.notflix_appearance_section),
        isTablet = isTablet,
    ) {
        SettingsGroup(isTablet = isTablet) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
                Text(
                    stringResource(Res.string.notflix_appearance_active, labels.getValue(appearance)),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    stringResource(Res.string.notflix_appearance_description),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(top = 10.dp),
                ) {
                    AppAppearance.entries.forEach { option ->
                        FilterChip(
                            selected = option == appearance,
                            onClick = { if (option == AppAppearance.NUVIO) toNuvio() else NotflixAppearanceRepository.select(option) },
                            label = { Text(labels.getValue(option)) },
                            modifier = Modifier.testTag("appearance-${option.storageKey}"),
                        )
                    }
                }
            }
        }
    }
    // The Notflix-only settings of the profile (hidden titles; age limit and player buttons follow).
    if (appearance == AppAppearance.NOTFLIX) {
        val open = com.notflix.mobile.shell.NotflixOpenScreens
        SettingsSection(title = labels.getValue(AppAppearance.NOTFLIX), isTablet = isTablet) {
            SettingsGroup(isTablet = isTablet) {
                NotflixAgeLimitRow(isTablet) { open.age = true }
                SettingsGroupDivider(isTablet)
                NotflixHiddenTitlesRow(isTablet) { open.hidden = true }
                SettingsGroupDivider(isTablet)
                NotflixPlayerButtonsRow(isTablet) { open.buttons = true }
                NotflixPersonalSettingsRows(isTablet) { open.threshold = true }
                if (com.notflix.mobile.detail.NotflixWikipediaHtml.available) {
                    SettingsGroupDivider(isTablet)
                    com.notflix.mobile.detail.NotflixWikipediaSettingRow(isTablet)
                }
                SettingsGroupDivider(isTablet)
                com.notflix.mobile.home.NotflixHomeCollectionRow(isTablet)
            }
        }
        if (open.hidden) NotflixHiddenTitlesDialog { open.hidden = false }
        if (open.age) NotflixAgeLimitDialog { open.age = false }
        if (open.buttons) NotflixPlayerButtonsDialog { open.buttons = false }
        if (open.threshold) NotflixStillWatchingThresholdDialog { open.threshold = false }
    }
}
