package com.nuvio.tv.ui.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.ui.appearance.NotflixBrowseStyle
import com.nuvio.tv.ui.appearance.NotflixBrowseStyle.ExpandShape
import com.nuvio.tv.ui.appearance.NotflixBrowseStyle.Glide
import com.nuvio.tv.ui.appearance.NotflixBrowseStyle.Speed
import com.nuvio.tv.ui.appearance.NotflixBrowseStyle.TrailerStart

/** Notflix Launcher: Settings > Home > Browsing, the switches for the Netflix-style Home. */
@Composable
internal fun NotflixBrowseSettingsRows() {
    val glide by NotflixBrowseStyle.glide.collectAsState()
    val speed by NotflixBrowseStyle.speed.collectAsState()
    val expandOnHover by NotflixBrowseStyle.expandOnHover.collectAsState()
    val shape by NotflixBrowseStyle.expandShape.collectAsState()
    val trailerStart by NotflixBrowseStyle.trailerStart.collectAsState()
    val dim by NotflixBrowseStyle.dimAroundExpanded.collectAsState()
    val downIntoButtons by NotflixBrowseStyle.downIntoButtons.collectAsState()
    val immersive by NotflixBrowseStyle.immersiveBackground.collectAsState()

    val glideNetflix = stringResource(R.string.notflix_browse_glide_netflix)
    val glideClassic = stringResource(R.string.notflix_browse_glide_classic)
    SettingsSingleChoiceRow(
        title = stringResource(R.string.notflix_browse_glide_title),
        subtitle = stringResource(R.string.notflix_browse_glide_help),
        value = if (glide == Glide.NETFLIX) glideNetflix else glideClassic,
        options = listOf(SettingsPickerOption(Glide.NETFLIX, glideNetflix), SettingsPickerOption(Glide.CLASSIC, glideClassic)),
        selectedValue = glide, onOptionSelected = NotflixBrowseStyle::setGlide)

    val speedLabels = mapOf(
        Speed.RELAXED to stringResource(R.string.notflix_browse_speed_relaxed),
        Speed.NORMAL to stringResource(R.string.notflix_browse_speed_normal),
        Speed.QUICK to stringResource(R.string.notflix_browse_speed_quick))
    SettingsSingleChoiceRow(
        title = stringResource(R.string.notflix_browse_speed_title),
        subtitle = stringResource(R.string.notflix_browse_speed_help),
        value = speedLabels.getValue(speed),
        options = Speed.entries.map { SettingsPickerOption(it, speedLabels.getValue(it)) },
        selectedValue = speed, onOptionSelected = NotflixBrowseStyle::setSpeed)

    SettingsToggleRow(
        title = stringResource(R.string.notflix_browse_expand_title),
        subtitle = stringResource(R.string.notflix_browse_expand_help),
        checked = expandOnHover, onToggle = { NotflixBrowseStyle.setExpandOnHover(!expandOnHover) })

    val wideLabel = stringResource(R.string.notflix_browse_shape_widescreen)
    val tallLabel = stringResource(R.string.notflix_browse_shape_tall)
    SettingsSingleChoiceRow(
        title = stringResource(R.string.notflix_browse_shape_title),
        subtitle = stringResource(R.string.notflix_browse_shape_help),
        value = if (shape == ExpandShape.WIDESCREEN) wideLabel else tallLabel,
        options = listOf(SettingsPickerOption(ExpandShape.WIDESCREEN, wideLabel), SettingsPickerOption(ExpandShape.TALL, tallLabel)),
        selectedValue = shape, onOptionSelected = NotflixBrowseStyle::setExpandShape, enabled = expandOnHover)

    val quickLabel = stringResource(R.string.notflix_browse_trailer_quick)
    val normalLabel = stringResource(R.string.notflix_browse_trailer_normal)
    SettingsSingleChoiceRow(
        title = stringResource(R.string.notflix_browse_trailer_title),
        subtitle = stringResource(R.string.notflix_browse_trailer_help),
        value = if (trailerStart == TrailerStart.QUICK) quickLabel else normalLabel,
        options = listOf(SettingsPickerOption(TrailerStart.QUICK, quickLabel), SettingsPickerOption(TrailerStart.NORMAL, normalLabel)),
        selectedValue = trailerStart, onOptionSelected = NotflixBrowseStyle::setTrailerStart, enabled = expandOnHover)

    SettingsToggleRow(
        title = stringResource(R.string.notflix_browse_buttons_title),
        subtitle = stringResource(R.string.notflix_browse_buttons_help),
        checked = downIntoButtons, onToggle = { NotflixBrowseStyle.setDownIntoButtons(!downIntoButtons) }, enabled = expandOnHover)

    SettingsToggleRow(
        title = stringResource(R.string.notflix_browse_dim_title),
        subtitle = stringResource(R.string.notflix_browse_dim_help),
        checked = dim, onToggle = { NotflixBrowseStyle.setDimAroundExpanded(!dim) }, enabled = expandOnHover)

    SettingsToggleRow(
        title = stringResource(R.string.notflix_browse_immersive_title),
        subtitle = stringResource(R.string.notflix_browse_immersive_help),
        checked = immersive, onToggle = { NotflixBrowseStyle.setImmersiveBackground(!immersive) })

    val isDefault = glide == Glide.NETFLIX && speed == Speed.NORMAL && shape == ExpandShape.WIDESCREEN &&
        expandOnHover && trailerStart == TrailerStart.QUICK && dim && immersive && !downIntoButtons
    SettingsActionRow(
        title = stringResource(R.string.notflix_browse_reset_title),
        subtitle = stringResource(if (isDefault) R.string.notflix_browse_reset_done else R.string.notflix_browse_reset_help),
        onClick = NotflixBrowseStyle::resetToDefaults) // stays focusable after a reset so focus never jumps away
}
