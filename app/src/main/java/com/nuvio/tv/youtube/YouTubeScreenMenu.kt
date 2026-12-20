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
import com.nuvio.tv.ui.components.NuvioMenuHeading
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
    onBlockChannel: () -> Unit,
    onRemoveFromPlaylist: () -> Unit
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
        title = if (creatingPlaylist) stringResource(R.string.onetube_new_playlist) else menu.item.title,
        subtitle = when {
            creatingPlaylist -> stringResource(R.string.onetube_video_added)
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
                    placeholder = stringResource(R.string.onetube_playlist_name),
                    modifier = Modifier.fillMaxWidth()
                )
                NuvioMenuRow(
                    stringResource(R.string.onetube_save_to_new_playlist),
                    onClick = { create() },
                    enabled = newPlaylistName.isNotBlank() && !menu.busy
                )
                NuvioMenuRow(stringResource(R.string.action_cancel), onClick = { closeNewPlaylist() })
            }
            confirmingDelete -> {
                Text(
                    stringResource(R.string.onetube_delete_video_confirm, menu.item.title),
                    style = MaterialTheme.typography.bodyMedium,
                    color = NuvioTheme.colors.TextPrimary
                )
                NuvioMenuRow(stringResource(R.string.onetube_delete_playlist), onClick = onDeletePlaylist, enabled = !menu.busy)
                NuvioMenuRow(stringResource(R.string.action_cancel), onClick = { confirmingDelete = false })
            }
            else -> {
                if (isVideo && !hasChannel && menu.loadingChannel) {
                    NuvioMenuHeading(stringResource(R.string.onetube_looking_up_channel))
                }
                if (isVideo && hasChannel) NuvioMenuRow(stringResource(R.string.onetube_open_channel), onClick = onOpenChannel)
                if (isChannel) NuvioMenuRow(stringResource(R.string.onetube_open_channel), onClick = onOpenItem)
                if (menu.item.kind == YtKind.PLAYLIST) {
                    NuvioMenuRow(stringResource(R.string.onetube_open_playlist), onClick = onOpenItem)
                    NuvioMenuRow(
                        stringResource(if (menu.pinned) R.string.onetube_unpin else R.string.onetube_pin),
                        onClick = onTogglePinned,
                        enabled = !menu.busy
                    )
                    NuvioMenuRow(stringResource(R.string.onetube_delete_playlist), onClick = { confirmingDelete = true }, enabled = !menu.busy)
                }
                if ((isVideo || isChannel) && hasChannel && menu.subscribed != null) {
                    NuvioMenuRow(
                        stringResource(if (menu.subscribed == true) R.string.onetube_unsubscribe else R.string.onetube_subscribe),
                        onClick = onToggleSubscribe,
                        enabled = !menu.busy
                    )
                }
                if (isVideo) {
                    when {
                        menu.loadingPlaylists -> NuvioMenuHeading(stringResource(R.string.onetube_loading_playlists))
                        menu.playlists != null -> {
                            NuvioMenuRow(
                                stringResource(if (showPlaylists) R.string.onetube_hide_playlists else R.string.onetube_add_to_playlist),
                                onClick = { showPlaylists = !showPlaylists },
                                enabled = !menu.busy
                            )
                            if (showPlaylists) {
                                menu.playlists.forEach { row ->
                                    NuvioMenuRow(
                                        row.title,
                                        onClick = { onTogglePlaylist(row) },
                                        value = if (row.contains) "✓" else null,
                                        enabled = !menu.busy
                                    )
                                }
                            }
                            NuvioMenuRow(stringResource(R.string.onetube_new_playlist), onClick = { creatingPlaylist = true }, enabled = !menu.busy)
                        }
                    }
                }
                if ((isVideo || isChannel) && hasChannel) {
                    NuvioMenuRow(stringResource(R.string.onetube_block_channel), onClick = onBlockChannel, enabled = !menu.busy)
                }
                if (isVideo && menu.playlistId != null && menu.signedIn) {
                    NuvioMenuRow(stringResource(R.string.onetube_remove_from_this_playlist), onClick = onRemoveFromPlaylist, enabled = !menu.busy)
                }
                if (isVideo) {
                    NuvioMenuRow(stringResource(R.string.onetube_not_interested), onClick = onNotInterested, enabled = !menu.busy)
                }
            }
        }
    }
}
