package com.nuvio.tv.ui.components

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
import com.nuvio.tv.ui.screens.discover.DiscoverAddToMixLine
import com.nuvio.tv.ui.screens.discover.discoverMixPreview

/** A Continue Watching card's long-hold menu (both layouts), in the launcher's menu look ([NuvioMenuDialog]). */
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

    NuvioMenuDialog(title = title, onDismiss = onDismiss) {
        if (showDetails) {
            NuvioMenuRow(stringResource(R.string.cw_action_go_to_details), onClick = onDetails, modifier = Modifier.focusRequester(first))
        }
        download?.let { action ->
            val label = if (isSeriesLikeType(item.contentType())) R.string.home_action_download_episode else R.string.home_action_download_movie
            NuvioMenuRow(stringResource(label), onClick = { onDismiss(); action() })
        }
        // A Calendar "new episode" card can be put off until tomorrow.
        if (item is ContinueWatchingItem.NextUp && item.info.fromCalendar && item.info.isReleaseAlert) {
            NuvioMenuRow(
                stringResource(R.string.cw_dialog_not_today), description = stringResource(R.string.cw_dialog_not_today_desc),
                onClick = {
                    com.nuvio.tv.livetv.calendar.CalendarHomeFeed.snooze(item.info.contentId, item.info.season, item.info.episode)
                    onDismiss()
                }
            )
        }
        if (showPlayManually && isPlayEnabled) {
            NuvioMenuRow(stringResource(R.string.play_manually), onClick = onPlayManually)
        }
        if (startVisible) {
            NuvioMenuRow(
                stringResource(R.string.cw_action_start_from_beginning), onClick = onStartFromBeginning,
                modifier = if (!showDetails) Modifier.focusRequester(first) else Modifier
            )
        }
        if (item.canMarkWatched()) {
            NuvioMenuRow(stringResource(R.string.hero_mark_watched), onClick = onMarkWatched)
        }
        NuvioMenuRow(
            stringResource(R.string.cw_action_remove), onClick = onRemove,
            modifier = if (!showDetails && !startVisible) Modifier.focusRequester(first) else Modifier
        )
        if (showDetails) remember(item) { discoverMixPreview(item) }?.let { DiscoverAddToMixLine(it, onDone = onDismiss) }
    }
}
