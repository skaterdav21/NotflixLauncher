package com.nuvio.tv.ui.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.data.local.AVAILABLE_SUBTITLE_LANGUAGES
import com.nuvio.tv.data.local.InternalPlayerEngine
import com.nuvio.tv.data.local.PlayerSettings
import com.nuvio.tv.data.local.SecondSubtitlePosition
import com.nuvio.tv.data.local.SecondSubtitleStyle
import com.nuvio.tv.data.local.displayName
import com.nuvio.tv.ui.screens.player.SecondSubtitleChipColors
import com.nuvio.tv.ui.screens.player.secondSubtitleColorLabel
import androidx.compose.ui.graphics.toArgb

private enum class SecondSubtitleDialog { LANGUAGE, COLOR, POSITION }

/**
 * Fork: Settings -> Subtitles -> Second Subtitle (dual subtitles, Nuvio One). The same saved size, colour and place the
 * player's subtitle menu changes, plus Show Automatically (ours). Its own dialogs, so PlaybackDialog stays as it is.
 */
@Composable
internal fun SecondSubtitleSettingsItems(settings: PlayerSettings, enabled: Boolean, onUpdate: PlaybackSettingsUpdate) {
    var dialog by remember { mutableStateOf<SecondSubtitleDialog?>(null) }
    val style = settings.secondSubtitleStyle
    val on = enabled && settings.internalPlayerEngine != InternalPlayerEngine.MVP_PLAYER
    fun change(f: (SecondSubtitleStyle) -> SecondSubtitleStyle) = onUpdate { updateSecondSubtitleStyle(f) }

    SettingsSectionLabel(text = stringResource(R.string.dual_sub_title), description = stringResource(R.string.dual_sub_settings_desc))
    SettingsActionRow(
        title = stringResource(R.string.dual_sub_auto),
        subtitle = stringResource(R.string.dual_sub_auto_desc),
        value = settings.secondSubtitleAutoLanguage
            ?.let { code -> AVAILABLE_SUBTITLE_LANGUAGES.find { it.code == code }?.displayName ?: code }
            ?: stringResource(R.string.dual_sub_off),
        enabled = on,
        onClick = { dialog = SecondSubtitleDialog.LANGUAGE }
    )
    SliderSettingsItem(
        title = stringResource(R.string.dual_sub_size),
        value = style.sizePercent,
        valueText = "${style.sizePercent}%",
        minValue = SecondSubtitleStyle.MIN_SIZE_PERCENT,
        maxValue = SecondSubtitleStyle.MAX_SIZE_PERCENT,
        step = 5,
        onValueChange = { size -> change { it.copy(sizePercent = size) } },
        enabled = on
    )
    SettingsActionRow(
        title = stringResource(R.string.dual_sub_color),
        subtitle = null,
        value = secondSubtitleColorLabel(style.textColor),
        enabled = on,
        onClick = { dialog = SecondSubtitleDialog.COLOR }
    )
    SettingsActionRow(
        title = stringResource(R.string.dual_sub_position),
        subtitle = null,
        value = stringResource(if (style.position == SecondSubtitlePosition.TOP) R.string.dual_sub_top else R.string.dual_sub_above_main),
        enabled = on,
        onClick = { dialog = SecondSubtitleDialog.POSITION }
    )

    val close = { dialog = null }
    when (dialog) {
        SecondSubtitleDialog.LANGUAGE -> LanguageSelectionDialog(
            title = stringResource(R.string.dual_sub_auto),
            selectedLanguage = settings.secondSubtitleAutoLanguage,
            showNoneOption = true,
            onLanguageSelected = { language ->
                onUpdate { setSecondSubtitleAutoLanguage(language) }
                close()
            },
            onDismiss = close
        )
        SecondSubtitleDialog.COLOR -> {
            val colors = listOf<Int?>(null) + SecondSubtitleChipColors.map { it.toArgb() }
            SettingsSingleChoiceDialog(
                title = stringResource(R.string.dual_sub_color),
                options = colors.map { SettingsPickerOption(it, secondSubtitleColorLabel(it)) },
                selectedValue = style.textColor,
                onOptionSelected = { color ->
                    change { it.copy(textColor = color) }
                    close()
                },
                onDismiss = close
            )
        }
        SecondSubtitleDialog.POSITION -> SettingsSingleChoiceDialog(
            title = stringResource(R.string.dual_sub_position),
            options = listOf(
                SettingsPickerOption(SecondSubtitlePosition.ABOVE_MAIN, stringResource(R.string.dual_sub_above_main)),
                SettingsPickerOption(SecondSubtitlePosition.TOP, stringResource(R.string.dual_sub_top))
            ),
            selectedValue = style.position,
            onOptionSelected = { position ->
                change { it.copy(position = position) }
                close()
            },
            onDismiss = close
        )
        null -> Unit
    }
}
