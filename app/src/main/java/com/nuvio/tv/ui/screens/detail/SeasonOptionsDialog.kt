package com.nuvio.tv.ui.screens.detail

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.NuvioMenuDialog
import com.nuvio.tv.ui.components.NuvioMenuRow

/** A season tab's long-hold menu, in the launcher's menu look ([NuvioMenuDialog]). */
@Composable
fun SeasonOptionsDialog(
    season: Int,
    isFullyWatched: Boolean,
    hasPreviousSeasons: Boolean = false,
    onDismiss: () -> Unit,
    onMarkSeasonWatched: () -> Unit,
    onMarkSeasonUnwatched: () -> Unit,
    onMarkPreviousSeasonsWatched: () -> Unit = {}
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    NuvioMenuDialog(
        title = if (season == 0) stringResource(R.string.episodes_specials) else stringResource(R.string.episodes_season, season),
        onDismiss = onDismiss
    ) {
        NuvioMenuRow(
            stringResource(if (isFullyWatched) R.string.episodes_mark_season_unwatched else R.string.episodes_mark_season_watched),
            onClick = if (isFullyWatched) onMarkSeasonUnwatched else onMarkSeasonWatched,
            modifier = Modifier.focusRequester(first)
        )
        if (hasPreviousSeasons && season > 0) {
            NuvioMenuRow(stringResource(R.string.episodes_mark_previous_seasons_watched), onClick = onMarkPreviousSeasonsWatched)
        }
    }
}
