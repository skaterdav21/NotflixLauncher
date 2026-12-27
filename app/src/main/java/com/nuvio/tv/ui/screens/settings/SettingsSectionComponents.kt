@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.settings

import com.nuvio.tv.mobile.mobileTap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.ui.appearance.NotflixVisualSpec
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.spokenHeading

internal val SettingsRowContentInset = 18.dp

internal enum class SettingsNoteTone { Info, Warning, Danger }

@Composable
internal fun SettingsCollapsibleSection(
    title: String,
    description: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    focusRequester: FocusRequester? = null,
    onFocused: () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
    ) {
        SettingsActionRow(
            title = title,
            subtitle = description,
            value = stringResource(if (expanded) R.string.layout_open else R.string.layout_closed),
            onClick = onToggle,
            leadingIcon = icon,
            trailingIcon = if (expanded) Icons.Default.ExpandMore else Icons.AutoMirrored.Filled.KeyboardArrowRight,
            modifier = if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier,
            onFocused = onFocused
        )

        if (expanded) {
            SettingsGroupCard(modifier = Modifier.padding(start = NuvioTheme.spacing.lg)) {
                content()
            }
        }
    }
}

@Composable
internal fun SettingsSectionLabel(
    text: String,
    modifier: Modifier = Modifier,
    description: String? = null
) {
    if (LocalNotflixSettingsRows.current?.hideLabels == true) return
    if (notflixSettingsActive()) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(
                    start = NotflixSettingsStyle.RowHorizontal,
                    end = NotflixSettingsStyle.RowHorizontal,
                    top = 14.dp,
                    bottom = 4.dp
                ),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = text,
                color = NotflixVisualSpec.Secondary,
                fontFamily = NotflixVisualSpec.BodyFont,
                fontSize = NotflixSettingsStyle.GroupTitleSize,
                lineHeight = NotflixSettingsStyle.GroupTitleLineHeight,
                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold
            )
            if (!description.isNullOrBlank()) {
                Text(
                    text = description,
                    color = NotflixVisualSpec.Secondary,
                    fontFamily = NotflixVisualSpec.BodyFont,
                    fontSize = 13.sp,
                    lineHeight = 17.sp
                )
            }
        }
        return
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = SettingsRowContentInset,
                end = SettingsRowContentInset,
                top = NuvioTheme.spacing.md,
                bottom = NuvioTheme.spacing.xxs
            ),
        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xxs)
    ) {
        Text(
            text = text.uppercase(),
            style = MaterialTheme.typography.labelMedium,
            letterSpacing = 1.2.sp,
            color = NuvioTheme.colors.TextTertiary,
            modifier = Modifier.spokenHeading()
        )
        if (!description.isNullOrBlank()) {
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = NuvioTheme.colors.TextTertiary
            )
        }
    }
}

@Composable
internal fun SettingsNote(
    text: String,
    modifier: Modifier = Modifier,
    tone: SettingsNoteTone = SettingsNoteTone.Info
) {
    if (LocalNotflixSettingsRows.current?.hideLabels == true) return
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = when (tone) {
            SettingsNoteTone.Info -> NuvioTheme.colors.TextSecondary
            SettingsNoteTone.Warning -> NuvioTheme.colors.Warning
            SettingsNoteTone.Danger -> NuvioTheme.colors.Error
        },
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = SettingsRowContentInset,
                end = SettingsRowContentInset,
                top = NuvioTheme.spacing.xxs,
                bottom = NuvioTheme.spacing.xs
            )
    )
}

@Composable
internal fun SettingsRailDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = SettingsRowContentInset, end = SettingsRowContentInset, bottom = 10.dp)
            .height(NuvioTheme.spacing.hairline)
            .background(if (notflixSettingsActive()) NotflixVisualSpec.Divider else NuvioTheme.colors.Border)
    )
}

@Composable
internal fun SettingsTopBarDivider() {
    Box(
        modifier = Modifier
            .padding(end = NuvioTheme.spacing.sm)
            .width(NuvioTheme.spacing.hairline)
            .height(20.dp)
            .background(NuvioTheme.colors.Border)
    )
}

@Composable
internal fun SettingsResetButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit = {}
) {
    val flat = settingsRowsAreSoft()
    val shape = if (flat) settingsRowShape() else RoundedCornerShape(SettingsPillRadius)
    Button( // theme-check: ok: a Settings row, drawn in the chosen Settings style
        onClick = onClick,
        modifier = modifier.mobileTap(onClick = { onClick() }).onFocusChanged { if (it.isFocused) onFocused() },
        shape = ButtonDefaults.shape(shape = shape),
        colors = ButtonDefaults.colors(
            containerColor = NuvioTheme.colors.Inset,
            focusedContainerColor = if (flat) settingsFocusFillColor() else NuvioTheme.colors.Inset
        ),
        border = if (flat) {
            ButtonDefaults.border(border = Border.None, focusedBorder = settingsSoftRing(shape))
        } else {
            ButtonDefaults.border(
                focusedBorder = Border(
                    border = NuvioTheme.focusRing.border(NuvioTheme.spacing.xxs), // theme-check: ok: a Settings row, drawn in the chosen Settings style
                    shape = shape
                )
            )
        },
        scale = ButtonDefaults.scale(focusedScale = 1f, pressedScale = 1f)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Default.RestartAlt,
                contentDescription = null,
                tint = NuvioTheme.colors.TextSecondary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(NuvioTheme.spacing.sm))
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                color = NuvioTheme.colors.TextPrimary
            )
        }
    }
}
