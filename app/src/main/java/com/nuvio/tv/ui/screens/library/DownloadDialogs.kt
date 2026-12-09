package com.nuvio.tv.ui.screens.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.downloads.VodDownloads
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.theme.NuvioTheme

/**
 * The episode list behind a show's poster.
 *
 * A series poster stands for every episode saved under it, so it cannot play on its own: pressing
 * it opens this, and the episode you pick is what plays. A film never reaches here.
 */
@Composable
internal fun DownloadEpisodesDialog(
    card: VodDownloads.State.Card,
    onDismiss: () -> Unit,
    onPlay: (VodDownloads.Item) -> Unit,
    onDelete: (VodDownloads.Item) -> Unit,
    onCancel: (VodDownloads.Item) -> Unit
) {
    val firstEpisodeFocus = remember { FocusRequester() }
    LaunchedEffect(card.key) {
        firstEpisodeFocus.requestFocus()
    }
    NuvioDialog(
        onDismiss = onDismiss,
        title = card.title,
        subtitle = stringResource(R.string.library_downloads_episode_count, card.episodeCount)
    ) {
        // No scrollContent here: that wraps the dialog's content in a vertical scroll, and a
        // LazyColumn inside a vertical scroll has unbounded height, which Compose refuses to
        // measure. The list scrolls itself; the dialog only caps its height.
        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
        ) {
            items(card.items, key = { it.id }) { episode ->
                DownloadEpisodeRow(
                    item = episode,
                    // A saved episode plays; one still saving can only be stopped. The row shows
                    // which, so pressing it never does something the label did not say.
                    onClick = {
                        if (episode.status == VodDownloads.Status.COMPLETE) onPlay(episode)
                        else onCancel(episode)
                    },
                    onLongClick = { onDelete(episode) },
                    focusModifier = if (episode == card.items.first()) {
                        Modifier.focusRequester(firstEpisodeFocus)
                    } else {
                        Modifier
                    }
                )
            }
        }
    }
}

/** One episode: its number and name, and what it is doing if it is still saving. */
@Composable
private fun DownloadEpisodeRow(
    item: VodDownloads.Item,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    focusModifier: Modifier = Modifier
) {
    val label = when (item.status) {
        VodDownloads.Status.COMPLETE -> item.episodeLine()
        VodDownloads.Status.DOWNLOADING -> stringResource(R.string.library_downloads_saving)
        VodDownloads.Status.FAILED -> item.error ?: stringResource(R.string.library_downloads_saving)
    }
    val playable = item.status == VodDownloads.Status.COMPLETE
    Button(
        onClick = onClick,
        modifier = focusModifier.fillMaxWidth(),
        colors = ButtonDefaults.colors(
            containerColor = NuvioTheme.colors.BackgroundCard,
            contentColor = NuvioTheme.colors.TextPrimary
        )
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = item.episodeNumberLabel(),
                style = MaterialTheme.typography.bodyMedium
            )
            if (label.isNotBlank()) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall,
                    color = NuvioTheme.colors.TextSecondary
                )
            }
            // Says what pressing this row does, because it differs per episode: a saved one
            // plays, one still saving can only be stopped.
            Text(
                text = stringResource(
                    if (playable) R.string.library_downloads_play_episode
                    else R.string.library_downloads_cancel_episode
                ),
                style = MaterialTheme.typography.labelSmall,
                color = NuvioTheme.colors.TextSecondary
            )
        }
    }
}

/** "S1 E2", which is what an episode is usually called in a list. */
private fun VodDownloads.Item.episodeNumberLabel(): String {
    val season = season
    val episode = episode
    return when {
        season != null && episode != null -> "S$season E$episode"
        episode != null -> "E$episode"
        else -> title
    }
}

/** "S1 E2 · The Name", for a row that has room for the episode's own title. */
private fun VodDownloads.Item.episodeLine(): String {
    val number = episodeNumberLabel()
    val name = episodeTitle?.takeIf { it.isNotBlank() } ?: return number
    return "$number · $name"
}

/**
 * Asking before stopping a download that is still running.
 *
 * A press on a saving card lands here rather than cancelling outright: stopping part-way throws
 * away everything already fetched, which is not what a stray press should do.
 */
@Composable
internal fun DownloadCancelDialog(
    card: VodDownloads.State.Card,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val confirmFocus = remember { FocusRequester() }
    LaunchedEffect(card.key) {
        confirmFocus.requestFocus()
    }
    NuvioDialog(
        onDismiss = onDismiss,
        title = card.title,
        subtitle = stringResource(R.string.library_downloads_cancel_episode)
    ) {
        Button(
            onClick = onConfirm,
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(confirmFocus),
            colors = ButtonDefaults.colors(
                containerColor = NuvioTheme.colors.FocusBackground,
                contentColor = NuvioTheme.colors.TextPrimary
            )
        ) {
            Text(stringResource(R.string.action_cancel))
        }
    }
}

/**
 * Asking before deleting every episode behind a show's poster.
 *
 * One confirmation for the whole show, because the card is what was pressed; deleting one episode
 * is offered on its row in the episode list instead.
 */
@Composable
internal fun DownloadDeleteShowDialog(
    card: VodDownloads.State.Card,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val confirmFocus = remember { FocusRequester() }
    LaunchedEffect(card.key) {
        confirmFocus.requestFocus()
    }
    NuvioDialog(
        onDismiss = onDismiss,
        title = card.title,
        subtitle = stringResource(R.string.library_downloads_delete_show)
    ) {
        Button(
            onClick = onConfirm,
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(confirmFocus),
            colors = ButtonDefaults.colors(
                containerColor = NuvioTheme.colors.FocusBackground,
                contentColor = NuvioTheme.colors.TextPrimary
            )
        ) {
            Text(stringResource(R.string.action_delete))
        }
    }
}
