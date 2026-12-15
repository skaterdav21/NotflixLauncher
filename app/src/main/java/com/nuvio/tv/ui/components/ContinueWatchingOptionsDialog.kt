package com.nuvio.tv.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material.icons.filled.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.isSeriesLikeType
import com.nuvio.tv.ui.screens.home.ContinueWatchingItem
import com.nuvio.tv.ui.screens.home.LocalHomeContinueWatchingDownload
import com.nuvio.tv.ui.screens.home.canMarkWatched
import com.nuvio.tv.ui.screens.home.contentType

/** A Continue Watching card's long-hold menu (both layouts), in the launcher's menu look ([LauncherMenuDialog]). */
@Composable
fun ContinueWatchingOptionsDialog(
    item: ContinueWatchingItem,
    onDismiss: () -> Unit,
    onRemove: () -> Unit,
    onDetails: () -> Unit,
    onStartFromBeginning: () -> Unit = {},
    showPlayManually: Boolean = false,
    onPlayManually: () -> Unit = {},
    onMarkWatched: () -> Unit = {},
    /** False for a card with no details page (a YouTube video): no "Go to Details" row. */
    showDetails: Boolean = true
) {
    val isPlayEnabled = LocalPlaybackAvailability.current.canStream(item)
    val download = LocalHomeContinueWatchingDownload.current(item)
    // The first row takes the focus: Go to Details, else Start from Beginning, else Remove.
    val startVisible = item is ContinueWatchingItem.InProgress && isPlayEnabled
    val title = when (item) {
        is ContinueWatchingItem.InProgress -> item.progress.name
        is ContinueWatchingItem.NextUp -> item.info.name
    }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }

    LauncherMenuDialog(title = title, onDismiss = onDismiss) {
        if (showDetails) {
            LauncherRow(stringResource(R.string.cw_action_go_to_details), icon = Icons.Default.Info, onClick = onDetails, modifier = Modifier.focusRequester(first))
        }
        download?.let { action ->
            val label = if (isSeriesLikeType(item.contentType())) R.string.home_action_download_episode else R.string.home_action_download_movie
            LauncherRow(stringResource(label), icon = Icons.Default.Download, onClick = { onDismiss(); action() })
        }
        // A Calendar "new episode" card can be put off until tomorrow.
        if (item is ContinueWatchingItem.NextUp && item.info.fromCalendar && item.info.isReleaseAlert) {
            LauncherRow(
                "Not Today", icon = Icons.Default.Snooze, description = "Back on Home tomorrow.",
                onClick = {
                    com.nuvio.tv.livetv.calendar.CalendarHomeFeed.snooze(item.info.contentId, item.info.season, item.info.episode)
                    onDismiss()
                }
            )
        }
        if (showPlayManually && isPlayEnabled) {
            LauncherRow(stringResource(R.string.play_manually), icon = Icons.Default.Tune, onClick = onPlayManually)
        }
        if (startVisible) {
            LauncherRow(
                stringResource(R.string.cw_action_start_from_beginning), icon = Icons.Default.Replay, onClick = onStartFromBeginning,
                modifier = if (!showDetails) Modifier.focusRequester(first) else Modifier
            )
        }
        if (item.canMarkWatched()) {
            LauncherRow(stringResource(R.string.hero_mark_watched), icon = Icons.Default.CheckCircle, onClick = onMarkWatched)
        }
        LauncherRow(
            stringResource(R.string.cw_action_remove), icon = Icons.Default.Close, onClick = onRemove,
            modifier = if (!showDetails && !startVisible) Modifier.focusRequester(first) else Modifier
        )
    }
}
