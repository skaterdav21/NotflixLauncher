package com.nuvio.tv.ui.screens.detail

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.RemoveDone
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.LauncherMenuDialog
import com.nuvio.tv.ui.components.LauncherRow

/** A season tab's long-hold menu, in the launcher's menu look ([LauncherMenuDialog]). */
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
    LauncherMenuDialog(
        title = if (season == 0) stringResource(R.string.episodes_specials) else stringResource(R.string.episodes_season, season),
        onDismiss = onDismiss
    ) {
        LauncherRow(
            stringResource(if (isFullyWatched) R.string.episodes_mark_season_unwatched else R.string.episodes_mark_season_watched),
            icon = if (isFullyWatched) Icons.Default.RemoveDone else Icons.Default.CheckCircle,
            onClick = if (isFullyWatched) onMarkSeasonUnwatched else onMarkSeasonWatched,
            modifier = Modifier.focusRequester(first)
        )
        if (hasPreviousSeasons && season > 0) {
            LauncherRow(stringResource(R.string.episodes_mark_previous_seasons_watched), icon = Icons.Default.DoneAll, onClick = onMarkPreviousSeasonsWatched)
        }
    }
}
