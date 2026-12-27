/*
 * Nuvio One by zoga2o3-ops and contributors. Original source and history
 * https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/music/MusicLocalScreen.kt
 * Adapted for Nuvio + IPTV on 2026-12-16. See MEDIA_CREDITS.md.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music


import com.nuvio.tv.ui.components.NuvioPageTop
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.music.bitchord.data.model.Song
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.mobile.rememberIsMobileView
import com.nuvio.tv.ui.components.listTopFade
import com.nuvio.tv.ui.util.spokenHeading

@Composable
internal fun MusicLocalScreen(
    onPlay: (List<Song>, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val tracks by LocalMusicRepository.tracks.collectAsState()
    val scanning by LocalMusicRepository.scanning.collectAsState()
    val scanned by LocalMusicRepository.scanned.collectAsState()
    val error by LocalMusicRepository.error.collectAsState()
    val playback by MusicPlayer.state.collectAsState()
    val share by MusicShareServerManager.state.collectAsState()
    val drive by MusicDriveUploader.state.collectAsState()
    LaunchedEffect(Unit) {
        MusicDriveUploader.init(context)
    }
    var permissionRevision by remember { mutableIntStateOf(0) }
    val hasPermission = remember(permissionRevision) {
        LocalMusicRepository.hasPermission(context)
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        permissionRevision++
        if (granted) LocalMusicRepository.scan(context)
    }

    LaunchedEffect(hasPermission) {
        if (hasPermission && tracks.isEmpty() && !scanning) {
            LocalMusicRepository.scan(context)
        }
    }

    val chooseFiles = rememberMusicFilePicker { songs -> onPlay(songs, 0) }
    val scanFocus = remember { FocusRequester() }

    val listState = rememberLazyListState()
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize().listTopFade(listState),
        contentPadding = PaddingValues(top = 22.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(key = "local-header") {
            NuvioPageTop(
                stringResource(R.string.music_p2_local_music),
                Modifier.padding(horizontal = 26.dp),
                stringResource(R.string.music_dl_local_subtitle),
                actions = {
                    MusicButton(
                        icon = Icons.Default.FolderOpen,
                        label = stringResource(R.string.iptv_backup_phone_choose_file),
                        onClick = chooseFiles
                    )
                    MusicButton(
                        icon = Icons.Default.Refresh,
                        label = if (scanning) stringResource(R.string.music_p2_scanning) else stringResource(R.string.music_p2_scan),
                        enabled = !scanning,
                        modifier = Modifier.focusRequester(scanFocus),
                        onClick = {
                            if (hasPermission) {
                                LocalMusicRepository.scan(context)
                            } else {
                                permissionLauncher.launch(LocalMusicRepository.requiredPermission())
                            }
                        }
                    )
                    MusicButton(
                        icon = if (share.running) Icons.Default.Close else Icons.Default.Share,
                        label = if (share.running) stringResource(R.string.music_p2_stop) else stringResource(R.string.music_p2_share),
                        enabled = share.running || (hasPermission && tracks.isNotEmpty()),
                        onClick = {
                            if (share.running) {
                                MusicShareServerManager.stop()
                            } else if (hasPermission) {
                                MusicShareServerManager.start(context)
                            } else {
                                permissionLauncher.launch(LocalMusicRepository.requiredPermission())
                            }
                        }
                    )
                    MusicButton(
                        icon = Icons.Default.CloudUpload,
                        label = when {
                            drive.busy -> stringResource(R.string.music_p2_working)
                            drive.signIn != null -> stringResource(R.string.music_p2_cancel)
                            drive.connected -> stringResource(R.string.music_p2_upload)
                            else -> stringResource(R.string.music_p2_drive)
                        },
                        enabled = !drive.busy,
                        onClick = {
                            when {
                                drive.signIn != null -> MusicDriveUploader.cancelSignIn()
                                drive.connected -> {
                                    if (tracks.isNotEmpty()) MusicDriveUploader.uploadAll(context)
                                }
                                else -> MusicDriveUploader.connect(context)
                            }
                        }
                    )
                }
            )
        }

        if (share.running || share.error != null) {
            item(key = "local-share") {
                LocalSharePanel(
                    share = share,
                    trackCount = tracks.size,
                    hasPermission = hasPermission,
                    onStart = {
                        if (hasPermission) {
                            MusicShareServerManager.start(context)
                        } else {
                            permissionLauncher.launch(LocalMusicRepository.requiredPermission())
                        }
                    },
                    onStop = { MusicShareServerManager.stop() }
                )
            }
        }

        if (drive.connected || drive.signIn != null || drive.busy || drive.message != null) {
            item(key = "local-drive") {
                LocalDrivePanel(
                    state = drive,
                    trackCount = tracks.size,
                    onConnect = { MusicDriveUploader.connect(context) },
                    onCancel = { MusicDriveUploader.cancelSignIn() },
                    onUpload = { MusicDriveUploader.uploadAll(context) },
                    onDisconnect = { MusicDriveUploader.disconnect() }
                )
            }
        }

        // Songs downloaded from Music (files in the download folder, wherever it is): first, grouped by album.
        item(key = "local-downloaded") {
            LocalDownloadedSection(onPlay = onPlay, modifier = Modifier.padding(horizontal = 26.dp))
        }
        if (!hasPermission) {
            item(key = "local-permission") {
                LocalNotice(
                    icon = Icons.Default.Usb,
                    title = stringResource(R.string.music_p2_allow_storage_access),
                    message = stringResource(R.string.music_p2_nuvio_needs_permission_to_read),
                    actionLabel = stringResource(R.string.music_p2_allow_access),
                    onClick = {
                        permissionLauncher.launch(LocalMusicRepository.requiredPermission())
                    },
                    modifier = Modifier.padding(horizontal = 26.dp)
                )
            }
        } else if (scanning || !scanned) {
            item(key = "local-scanning") {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 26.dp, vertical = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    CircularProgressIndicator(
                        color = MusicPalette.accent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(24.dp)
                    )
                    Text(
                        text = stringResource(R.string.music_p2_scanning_the_device_and_connected),
                        color = MusicPalette.textSecondary,
                        fontSize = MusicType.Body
                    )
                }
            }
        } else if (error != null) {
            item(key = "local-error") {
                MusicErrorState(
                    message = error.orEmpty(),
                    onRetry = { LocalMusicRepository.scan(context) },
                    modifier = Modifier.fillMaxWidth().height(280.dp)
                )
            }
        } else if (tracks.isEmpty()) {
            item(key = "local-empty") {
                LocalNotice(
                    icon = Icons.Default.Usb,
                    title = stringResource(R.string.music_p2_no_music_found),
                    message = stringResource(R.string.music_p2_plug_in_a_usb_drive),
                    actionLabel = stringResource(R.string.music_p2_scan_again),
                    onClick = { LocalMusicRepository.scan(context) },
                    modifier = Modifier.padding(horizontal = 26.dp)
                )
            }
        } else {
            item(key = "local-count") {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 26.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.music_section_on_this_device),
                        color = MusicPalette.text,
                        fontFamily = MusicDisplay,
                        fontSize = MusicType.Large,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.spokenHeading()
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = pluralStringResource(R.plurals.music_track_count, tracks.size, tracks.size),
                        color = MusicPalette.textMuted,
                        fontSize = MusicType.Small
                    )
                }
            }
            itemsIndexed(
                items = tracks,
                key = { index, song -> "${song.videoId}#$index" }
            ) { index, song ->
                MusicTrackRow(
                    song = song,
                    index = index,
                    isCurrent = playback.song?.videoId == song.videoId,
                    isPlaying = playback.isPlaying && playback.song?.videoId == song.videoId,
                    onClick = { onPlay(tracks, index) },
                    modifier = Modifier.padding(horizontal = 26.dp)
                )
            }
        }
    }
}

@Composable
private fun LocalSharePanel(
    share: MusicShareState,
    trackCount: Int,
    hasPermission: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit
) {
    val qrBitmap = rememberMusicQr(share.url)

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 26.dp)
            .musicPanel(14.dp)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        MusicTextAndActions(
            text = { width ->
                Column(width) {
                    Text(
                        text = stringResource(R.string.music_p2_transfer_to_a_computer),
                        color = MusicPalette.text,
                        fontSize = MusicType.Large,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.spokenHeading()
                    )
                    Text(
                        text = stringResource(R.string.music_p2_open_the_address_in_a),
                        color = MusicPalette.textSecondary,
                        fontSize = MusicType.Body
                    )
                }
            },
            actions = {
                if (share.running) {
                    MusicButton(
                        icon = Icons.Default.Close,
                        label = stringResource(R.string.music_p2_stop_sharing),
                        onClick = onStop
                    )
                } else {
                    MusicButton(
                        icon = Icons.Default.Share,
                        label = stringResource(R.string.music_p2_share_over_network),
                        enabled = hasPermission && trackCount > 0,
                        onClick = onStart
                    )
                }
            }
        )

        if (share.running) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                if (qrBitmap != null) {
                    Image(
                        bitmap = qrBitmap,
                        contentDescription = stringResource(R.string.music_p2_share_page_qr_code),
                        modifier = Modifier
                            .size(160.dp)
                            .clip(RoundedCornerShape(10.dp))
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.music_p2_on_your_computer_open),
                        color = MusicPalette.textSecondary,
                        fontSize = MusicType.Body
                    )
                    Text(
                        text = share.url ?: stringResource(R.string.music_p2_finding_the_tv_s_network),
                        color = MusicPalette.accent,
                        fontSize = MusicType.Large,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.music_p2_the_page_lists_every_local),
                        color = MusicPalette.textMuted,
                        fontSize = MusicType.Small
                    )
                }
            }
            share.error?.let { error ->
                Text(
                    text = error,
                    color = MusicPalette.error,
                    fontSize = MusicType.Body
                )
            }
        } else if (!hasPermission) {
            Text(
                text = stringResource(R.string.music_p2_allow_storage_access_above_to),
                color = MusicPalette.textMuted,
                fontSize = MusicType.Small
            )
        } else if (trackCount == 0) {
            Text(
                text = stringResource(R.string.music_p2_scan_the_device_and_any),
                color = MusicPalette.textMuted,
                fontSize = MusicType.Small
            )
        }
    }
}

@Composable
private fun LocalDrivePanel(
    state: MusicDriveState,
    trackCount: Int,
    onConnect: () -> Unit,
    onCancel: () -> Unit,
    onUpload: () -> Unit,
    onDisconnect: () -> Unit
) {
    val signInQr = rememberMusicQr(state.signIn?.qrUrl)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 26.dp)
            .musicPanel(14.dp)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        MusicTextAndActions(
            text = { width ->
                Column(width) {
                    Text(
                        text = stringResource(R.string.music_p2_copy_to_google_drive),
                        color = MusicPalette.text,
                        fontSize = MusicType.Large,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.spokenHeading()
                    )
                    Text(
                        text = stringResource(R.string.music_p2_uploads_local_tracks_to_a),
                        color = MusicPalette.textSecondary,
                        fontSize = MusicType.Body
                    )
                }
            },
            actions = {
                when {
                    state.busy -> {
                        CircularProgressIndicator(
                            color = MusicPalette.accent,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    state.connected -> {
                        MusicButton(
                            icon = Icons.Default.CloudUpload,
                            label = stringResource(R.string.music_p2_upload_local_music),
                            enabled = trackCount > 0,
                            onClick = onUpload
                        )
                    }
                    else -> {
                        MusicButton(
                            icon = Icons.Default.CloudUpload,
                            label = stringResource(R.string.music_p2_connect_google_drive),
                            onClick = onConnect
                        )
                    }
                }
            }
        )

        state.signIn?.let { prompt ->
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                if (signInQr != null && !rememberIsMobileView()) {
                    Image(
                        bitmap = signInQr,
                        contentDescription = stringResource(R.string.music_p2_google_sign_in_qr_code),
                        modifier = Modifier
                            .size(140.dp)
                            .clip(RoundedCornerShape(10.dp))
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.music_local_open_phone, prompt.url),
                        color = MusicPalette.textSecondary,
                        fontSize = MusicType.Body
                    )
                    Text(
                        text = prompt.userCode,
                        color = MusicPalette.accent,
                        fontSize = MusicType.Big,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.music_p2_waiting_for_approval),
                        color = MusicPalette.textMuted,
                        fontSize = MusicType.Small
                    )
                }
                MusicButton(
                    icon = Icons.Default.Close,
                    label = stringResource(R.string.music_p2_cancel),
                    onClick = onCancel
                )
            }
        }

        if (state.connected) {
            MusicTextAndActions(
                text = { width ->
                    Column(width) {
                        Text(
                            text = state.email?.let { stringResource(R.string.music_p2_connected_as, it) }
                                ?: stringResource(R.string.music_p2_google_drive_connected),
                            color = MusicPalette.textSecondary,
                            fontSize = MusicType.Body
                        )
                        if (state.busy) {
                            Text(
                                text = stringResource(R.string.music_local_uploading, state.uploaded, state.total),
                                color = MusicPalette.text,
                                fontSize = MusicType.Body
                            )
                        }
                        state.folderUrl?.let { url ->
                            Text(
                                text = stringResource(R.string.music_local_drive_folder, url),
                                color = MusicPalette.textMuted,
                                fontSize = MusicType.Small
                            )
                        }
                    }
                },
                actions = {
                    MusicButton(
                        icon = Icons.Default.Logout,
                        label = stringResource(R.string.music_p2_disconnect),
                        onClick = onDisconnect
                    )
                }
            )
        }

        state.message?.let { message ->
            Text(
                text = message,
                color = if (state.connected) MusicPalette.textMuted else MusicPalette.textSecondary,
                fontSize = MusicType.Small
            )
        }
    }
}



@Composable
private fun LocalNotice(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    message: String,
    actionLabel: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier
            .fillMaxWidth()
            .musicPanel(14.dp)
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = MusicPalette.textSecondary,
                modifier = Modifier.size(26.dp)
            )
            Text(
                text = title,
                color = MusicPalette.text,
                fontSize = MusicType.Large,
                fontWeight = FontWeight.Bold
            )
        }
        Text(
            text = message,
            color = MusicPalette.textSecondary,
            fontSize = MusicType.Body
        )
        MusicButton(label = actionLabel, onClick = onClick)
    }
}
