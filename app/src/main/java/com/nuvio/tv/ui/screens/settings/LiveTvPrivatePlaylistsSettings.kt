package com.nuvio.tv.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SwitchAccount
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.R
import com.nuvio.tv.livetv.ui.LiveTvSettingsViewModel
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.theme.NuvioTheme

/**
 * Settings → Live TV → Playlists & Guides → Playlists on This Profile: share the TV's playlists
 * with the other profiles, or keep this profile's own (its logins hidden from the others).
 * Shown only when there's more than one profile.
 */
@Composable
internal fun PrivatePlaylistsRow(viewModel: LiveTvSettingsViewModel) {
    val profiles by viewModel.profiles.collectAsStateWithLifecycle()
    if (profiles.size < 2) return
    val own by viewModel.keepsOwnPlaylists.collectAsStateWithLifecycle()
    var asking by remember { mutableStateOf(false) }
    SettingsActionRow(
        title = stringResource(R.string.iptv_private_playlists_title),
        subtitle = stringResource(if (own) R.string.iptv_private_playlists_own_sub else R.string.iptv_private_playlists_shared_sub),
        value = stringResource(if (own) R.string.iptv_private_playlists_own else R.string.iptv_private_playlists_shared),
        leadingIcon = Icons.Default.SwitchAccount,
        onClick = { asking = true }
    )
    if (asking) {
        PrivatePlaylistsDialog(
            own = own,
            onChoose = { keepOwn, copy ->
                asking = false
                viewModel.setKeepOwnPlaylists(keepOwn, copy)
            },
            onDismiss = { asking = false }
        )
    }
}

@Composable
private fun PrivatePlaylistsDialog(
    own: Boolean,
    onChoose: (own: Boolean, copyShared: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.requestFocusAfterFrames() }
    NuvioDialog(
        onDismiss = onDismiss,
        title = stringResource(R.string.iptv_private_playlists_title),
        subtitle = stringResource(if (own) R.string.iptv_private_playlists_to_shared_message else R.string.iptv_private_playlists_to_own_message),
        width = 600.dp
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
            if (own) {
                SettingsDialogActionButton(
                    text = stringResource(R.string.iptv_private_playlists_share),
                    onClick = { onChoose(false, false) },
                    primary = true,
                    modifier = Modifier.fillMaxWidth().focusRequester(first)
                )
            } else {
                SettingsDialogActionButton(
                    text = stringResource(R.string.iptv_private_playlists_copy),
                    onClick = { onChoose(true, true) },
                    primary = true,
                    modifier = Modifier.fillMaxWidth().focusRequester(first)
                )
                SettingsDialogActionButton(
                    text = stringResource(R.string.iptv_private_playlists_empty),
                    onClick = { onChoose(true, false) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            SettingsDialogActionButton(
                text = stringResource(R.string.iptv_private_playlists_cancel),
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
