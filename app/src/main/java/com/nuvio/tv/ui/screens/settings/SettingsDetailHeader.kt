package com.nuvio.tv.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.domain.model.SettingsUiStyle
import com.nuvio.tv.sidebarLabelInline
import com.nuvio.tv.sidebarLabelText
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.spokenHeading

/** The title and line at the top of a Settings page. */
@Composable
internal fun SettingsDetailHeader(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    if (notflixSettingsDetailHeader(title, subtitle, modifier)) return
    when (NuvioTheme.settingsUiStyle) {
        SettingsUiStyle.ZEN -> Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(start = settingsHeaderInset(), bottom = NuvioTheme.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
        ) {
            // Fork: on a phone, the back arrow sits beside the opened section's title (MobileSettingsList.kt)
            com.nuvio.tv.mobile.MobileSettingsBackTitle(title) {
                Text(
                    text = sidebarLabelText(title), // the nuTube page's "nu" as in the side menu
                    inlineContent = sidebarLabelInline(NuvioTheme.colors.TextPrimary),
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = NuvioTheme.colors.TextPrimary,
                    modifier = Modifier.spokenHeading()
                )
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = NuvioTheme.colors.TextTertiary
            )
        }
        SettingsUiStyle.HORIZON -> Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(start = settingsHeaderInset(), bottom = NuvioTheme.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs)
        ) {
            // Fork: on a phone, the back arrow sits beside the opened section's title (MobileSettingsList.kt)
            com.nuvio.tv.mobile.MobileSettingsBackTitle(title) {
                Text(
                    text = sidebarLabelText(title), // the nuTube page's "nu" as in the side menu
                    inlineContent = sidebarLabelInline(NuvioTheme.colors.TextPrimary),
                    style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = NuvioTheme.colors.TextPrimary,
                    modifier = Modifier.spokenHeading()
                )
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = NuvioTheme.colors.TextSecondary
            )
        }
        SettingsUiStyle.CLASSIC -> Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Fork: on a phone, the back arrow sits beside the opened section's title (MobileSettingsList.kt)
            com.nuvio.tv.mobile.MobileSettingsBackTitle(title) {
                Text(
                    text = sidebarLabelText(title), // the nuTube page's "nu" as in the side menu
                    inlineContent = sidebarLabelInline(NuvioTheme.colors.TextPrimary),
                    style = MaterialTheme.typography.headlineMedium,
                    color = NuvioTheme.colors.TextPrimary,
                    modifier = Modifier.spokenHeading()
                )
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = NuvioTheme.colors.TextSecondary
            )
        }
    }
}
