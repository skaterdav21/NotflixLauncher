package com.notflix.mobile.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.Chip
import com.nuvio.app.core.ui.PosterCardStyleRepository
import com.nuvio.app.core.ui.PosterCardStyleUiState
import com.nuvio.app.features.settings.SettingsChipRow
import com.nuvio.app.features.settings.SettingsSwitchRow
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Automatic poster/card scale on tablets & iPad; stays 1.0f on phones (< 600 dp). */
internal val LocalNotflixTabletScale = compositionLocalOf { 1f }

internal fun notflixTabletScale(windowWidthDp: Int): Float = when {
    windowWidthDp >= 900 -> 1.42f
    windowWidthDp >= 600 -> 1.28f
    else -> 1f
}

internal enum class NotflixPosterSize(val storedWidth: Int, val width: Int) {
    SMALL(96, 88), MEDIUM(126, 104), LARGE(156, 132);

    companion object {
        fun fromWidth(width: Int) = entries.firstOrNull { it.storedWidth == width } ?: MEDIUM
    }
}

@Composable
internal fun rememberNotflixPosterStyle(): PosterCardStyleUiState {
    val style by remember {
        PosterCardStyleRepository.ensureLoaded()
        PosterCardStyleRepository.uiState
    }.collectAsStateWithLifecycle()
    return style
}

@Composable
internal fun NotflixPosterSettings() {
    val style = rememberNotflixPosterStyle()
    val size = NotflixPosterSize.fromWidth(style.widthDp)
    SettingsChipRow(
        title = stringResource(Res.string.settings_poster_card_width),
        description = "",
        isTablet = false,
    ) {
        NotflixPosterSize.entries.forEach { option ->
            val label = when (option) {
                NotflixPosterSize.SMALL -> Res.string.settings_poster_width_compact
                NotflixPosterSize.MEDIUM -> Res.string.settings_poster_width_standard
                NotflixPosterSize.LARGE -> Res.string.settings_poster_width_large
            }
            Chip(label = stringResource(label), selected = size == option,
                onClick = { PosterCardStyleRepository.setWidthDp(option.storedWidth) })
        }
    }
    SettingsSwitchRow(
        title = stringResource(Res.string.layout_overall_ratings),
        description = "",
        checked = style.showPosterRatings,
        isTablet = false,
        onCheckedChange = PosterCardStyleRepository::setShowPosterRatings,
    )
}
