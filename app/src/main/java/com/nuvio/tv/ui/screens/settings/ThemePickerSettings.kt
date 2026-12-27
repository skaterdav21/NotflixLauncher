package com.nuvio.tv.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.AppSkin
import com.nuvio.tv.domain.model.ThemeChoice
import com.nuvio.tv.ui.theme.MyTheme
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.components.NuvioRowCard

/** The themes to pick from, for the launcher or for Settings, side by side in a settings card. [title] finds it in Search Settings. */
@Composable
internal fun SkinPickerRow(title: String, selected: ThemeChoice, mine: List<MyTheme>, onSelect: (ThemeChoice) -> Unit) {
    // The built-in ones first, then the profile's own under them, as wide.
    (AppSkin.entries + mine).chunked(AppSkin.entries.size).forEachIndexed { index, choices ->
        val focusRequesters = remember(choices.map { it.key }) { choices.associate { it.key to FocusRequester() } }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .padding(NuvioTheme.spacing.xs)
                .settingsSearchTarget(title, enabled = index == 0)
                .settingsOptionRow(focusRequesters[selected.key] ?: focusRequesters.values.first()),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            choices.forEach { choice ->
                SettingsOptionCard(
                    title = if (choice is MyTheme) choice.theme.name else (choice as AppSkin).localizedName(),
                    description = if (choice is MyTheme) choice.madeBy() else (choice as AppSkin).localizedDescription(),
                    isSelected = choice.key == selected.key,
                    onClick = { onSelect(choice) },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .focusRequester(focusRequesters.getValue(choice.key))
                )
            }
            repeat(AppSkin.entries.size - choices.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun AppSkin.localizedName(): String = when (this) {
    AppSkin.CLASSIC -> stringResource(R.string.theme_classic)
    AppSkin.GLASS -> stringResource(R.string.theme_glass)
    AppSkin.MATERIAL -> stringResource(R.string.theme_material)
}

@Composable
private fun AppSkin.localizedDescription(): String = when (this) {
    AppSkin.CLASSIC -> stringResource(R.string.theme_classic_desc)
    AppSkin.GLASS -> stringResource(R.string.theme_glass_desc)
    AppSkin.MATERIAL -> stringResource(R.string.theme_material_desc)
}

/** One choice out of a few, as a card with its name, a line about it, and a tick on the one in use. */
@Composable
internal fun SettingsOptionCard(
    title: String,
    description: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    val soft = NuvioTheme.skin.softRows
    val cardShape = RoundedCornerShape(SettingsSecondaryCardRadius)

    NuvioRowCard(
        onClick = onClick,
        modifier = modifier
            .onFocusChanged { state ->
                val nowFocused = state.isFocused
                if (isFocused != nowFocused) {
                    isFocused = nowFocused
                }
            }
            .semantics {
                role = Role.RadioButton
                this.selected = isSelected
            },
        shape = cardShape,
        fill = NuvioTheme.colors.Inset,
        focusFill = if (soft) settingsFocusFillColor() else NuvioTheme.colors.Inset,
        edge = if (isSelected) NuvioTheme.focusRing.border(NuvioTheme.spacing.hairline) else null // theme-check: ok: the choice in use, not the highlight
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(NuvioTheme.spacing.md)
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isFocused || isSelected) NuvioTheme.colors.TextPrimary else NuvioTheme.colors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.CenterStart).padding(end = if (isSelected) 20.dp else 0.dp)
                )
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = NuvioTheme.colors.Secondary,
                        modifier = Modifier
                            .size(16.dp)
                            .align(Alignment.CenterEnd)
                    )
                }
            }

            Spacer(modifier = Modifier.height(NuvioTheme.spacing.xxs))

            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = NuvioTheme.colors.TextTertiary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
