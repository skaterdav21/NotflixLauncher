package com.nuvio.tv.youtube

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.NuvioMenuDialog
import com.nuvio.tv.ui.components.NuvioMenuRow
import com.nuvio.tv.ui.screens.collection.NuvioTextField
import com.nuvio.tv.ui.theme.NuvioTheme

/** A nuTube card's long-press menu, drawn as every Nuvio menu is (docs/THEME.md section 2). */
@Composable
internal fun YouTubeItemMenuDialog(
    menu: YtItemMenu,
    onClose: () -> Unit,
    onOpenChannel: () -> Unit,
    onOpenItem: () -> Unit,
    onToggleSubscribe: () -> Unit,
    onTogglePlaylist: (YtPlaylistRow) -> Unit,
    onNewPlaylist: (String) -> Unit,
    onTogglePinned: () -> Unit,
    onDeletePlaylist: () -> Unit,
    onNotInterested: () -> Unit,
    onRemoveFromHistory: () -> Unit,
    onBlockChannel: () -> Unit,
    onRemoveFromPlaylist: () -> Unit,
    onDownload: () -> Unit,
    /** On Home: the card's row, which the menu can hide (NuTubePins.kt). */
    rowTitle: String? = null,
    onHideRow: () -> Unit = {}
) {
    val menuKey = menu.item.videoId ?: menu.item.channelId ?: menu.item.title
    var showPlaylists by remember(menuKey) { mutableStateOf(false) }
    var creatingPlaylist by remember(menuKey) { mutableStateOf(false) }
    var confirmingDelete by remember(menuKey) { mutableStateOf(false) }
    var newPlaylistName by remember(menuKey) { mutableStateOf("") }
    val keyboard = LocalSoftwareKeyboardController.current
    val isVideo = menu.item.kind == YtKind.VIDEO
    val isChannel = menu.item.kind == YtKind.CHANNEL
    val hasChannel = menu.item.channelId != null

    fun closeNewPlaylist() {
        creatingPlaylist = false
        newPlaylistName = ""
        keyboard?.hide()
    }
    fun create() {
        if (newPlaylistName.isBlank()) return
        onNewPlaylist(newPlaylistName)
        closeNewPlaylist()
    }
    BackHandler(enabled = creatingPlaylist) { closeNewPlaylist() }
    BackHandler(enabled = confirmingDelete) { confirmingDelete = false }

    NuvioMenuDialog(
        title = if (creatingPlaylist) stringResource(R.string.nutube_new_playlist) else menu.item.title,
        subtitle = when {
            creatingPlaylist -> stringResource(R.string.nutube_video_added)
            // A channel card's own title is its channel name; videos carry the author.
            isChannel -> menu.item.author?.takeIf { it.isNotBlank() } ?: menu.item.title
            else -> menu.item.author
        },
        onDismiss = onClose,
        details = if (menu.message != null) {
            { Text(menu.message, style = MaterialTheme.typography.bodySmall, color = NuvioTheme.colors.Error) }
        } else null
    ) {
        when {
            creatingPlaylist -> {
                NuvioTextField(
                    value = newPlaylistName,
                    onValueChange = { newPlaylistName = it },
                    placeholder = stringResource(R.string.nutube_playlist_name),
                    modifier = Modifier.fillMaxWidth()
                )
                NuvioMenuRow(
                    stringResource(R.string.nutube_save_to_new_playlist),
                    onClick = { create() },
                    enabled = newPlaylistName.isNotBlank() && !menu.busy
                )
                NuvioMenuRow(stringResource(R.string.action_cancel), onClick = { closeNewPlaylist() })
            }
            confirmingDelete -> {
                Text(
                    stringResource(R.string.nutube_delete_video_confirm, menu.item.title),
                    style = MaterialTheme.typography.bodyMedium,
                    color = NuvioTheme.colors.TextPrimary
                )
                NuvioMenuRow(stringResource(R.string.nutube_delete_playlist), onClick = onDeletePlaylist, enabled = !menu.busy)
                NuvioMenuRow(stringResource(R.string.action_cancel), onClick = { confirmingDelete = false })
            }
            else -> {
                // Fork: every row a video's menu will have is there from the start, waiting ("…") until its lookup
                // answers, so rows don't pop in and push the others about.
                val waiting = "…" // theme-check: ok: a symbol, not text
                if (menu.saving) {
                    SavePlaylists(menu, waiting, onTogglePlaylist) { creatingPlaylist = true }
                    return@NuvioMenuDialog
                }
                if (isVideo) NuvioMenuRow(
                    stringResource(R.string.nutube_open_channel),
                    onClick = onOpenChannel,
                    enabled = hasChannel,
                    value = if (!hasChannel && menu.loadingChannel) waiting else null
                )
                if (isChannel) NuvioMenuRow(stringResource(R.string.nutube_open_channel), onClick = onOpenItem)
                NuTubeQueueRows(menu.item, onDone = onClose)
                if (menu.item.kind == YtKind.PLAYLIST) {
                    NuvioMenuRow(stringResource(R.string.nutube_open_playlist), onClick = onOpenItem)
                    NuvioMenuRow(
                        stringResource(if (menu.pinned) R.string.nutube_unpin else R.string.nutube_pin),
                        onClick = onTogglePinned,
                        enabled = !menu.busy
                    )
                    NuvioMenuRow(stringResource(R.string.nutube_delete_playlist), onClick = { confirmingDelete = true }, enabled = !menu.busy)
                }
                // Signed in, Subscribe is always there (waiting for the answer); signed out, only once it's known.
                if ((isVideo || isChannel) && (menu.signedIn || (hasChannel && menu.subscribed != null))) {
                    val known = hasChannel && menu.subscribed != null
                    NuvioMenuRow(
                        stringResource(if (menu.subscribed == true) R.string.nutube_unsubscribe else R.string.nutube_subscribe),
                        onClick = onToggleSubscribe,
                        enabled = known && !menu.busy,
                        value = if (!known && (menu.loadingChannel || hasChannel)) waiting else null
                    )
                }
                if (isVideo && (menu.signedIn || menu.playlists != null)) {
                    val playlists = menu.playlists
                    NuvioMenuRow(
                        stringResource(if (showPlaylists) R.string.nutube_hide_playlists else R.string.nutube_add_to_playlist),
                        onClick = { showPlaylists = !showPlaylists },
                        enabled = playlists != null && !menu.loadingPlaylists && !menu.busy,
                        value = if (menu.loadingPlaylists || playlists == null) waiting else null
                    )
                    if (showPlaylists && playlists != null) {
                        playlists.forEach { row ->
                            NuvioMenuRow(
                                row.title,
                                onClick = { onTogglePlaylist(row) },
                                value = if (row.contains) "✓" else null,
                                enabled = !menu.busy
                            )
                        }
                    }
                    NuvioMenuRow(stringResource(R.string.nutube_new_playlist), onClick = { creatingPlaylist = true }, enabled = !menu.busy)
                }
                if (isVideo || (isChannel && hasChannel)) {
                    NuvioMenuRow(
                        stringResource(R.string.nutube_block_channel),
                        onClick = onBlockChannel,
                        enabled = hasChannel && !menu.busy,
                        value = if (!hasChannel && menu.loadingChannel) waiting else null
                    )
                }
                if (isVideo && !menu.item.isLive) NuvioMenuRow(stringResource(R.string.nutube_download), onClick = onDownload)
                if (isVideo && menu.playlistId != null && menu.signedIn) {
                    NuvioMenuRow(stringResource(R.string.nutube_remove_from_this_playlist), onClick = onRemoveFromPlaylist, enabled = !menu.busy)
                }
                if (isVideo && menu.onHistory) {
                    NuvioMenuRow(stringResource(R.string.nutube_remove_from_history), onClick = onRemoveFromHistory, enabled = !menu.busy)
                } else if (isVideo) {
                    NuvioMenuRow(stringResource(R.string.nutube_not_interested), onClick = onNotInterested, enabled = !menu.busy)
                }
                if (rowTitle != null) {
                    NuvioMenuRow(
                        stringResource(R.string.nutube_hide_row),
                        description = stringResource(R.string.nutube_hide_row_desc, rowTitle),
                        onClick = onHideRow
                    )
                }
            }
        }
    }
}

/** Save under a video: your playlists, ticked where it is in one, and a new one. */
@Composable
private fun SavePlaylists(menu: YtItemMenu, waiting: String, onToggle: (YtPlaylistRow) -> Unit, onNew: () -> Unit) {
    val playlists = menu.playlists
    if (playlists == null) NuvioMenuRow(stringResource(R.string.nutube_add_to_playlist), onClick = {}, enabled = false, value = waiting)
    playlists?.forEach { row ->
        NuvioMenuRow(row.title, onClick = { onToggle(row) }, value = if (row.contains) "✓" else null, enabled = !menu.busy)
    }
    NuvioMenuRow(stringResource(R.string.nutube_new_playlist), onClick = onNew, enabled = !menu.busy)
}
