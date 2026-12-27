/*
 * Nuvio One by zoga2o3-ops and contributors. Original source and history
 * https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/music/MusicNowPlayingScreen.kt
 * Adapted for Nuvio + IPTV on 2026-12-16. See MEDIA_CREDITS.md.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.music.bitchord.data.model.Song
import com.nuvio.tv.R
import com.nuvio.tv.livetv.ui.spokenSeekBar
import com.nuvio.tv.radio.RadioLiveBar
import com.nuvio.tv.radio.RadioStation

/*
 * The parts of Now Playing that its TV layout (MusicNowPlayingScreen) and its upright phone one (MusicNowPlayingUpright)
 * share.
 */

/** "PLAYING FROM ..." for the song that plays, or "NOW PLAYING" without one. */
@Composable
internal fun playingFrom(state: MusicPlayerStore.State): String {
    val song = state.song ?: return stringResource(R.string.music_p2_now_playing)
    val source = state.playbackSource?.takeIf { it.isNotBlank() } ?: when {
        RadioStation.isRadio(song) -> stringResource(R.string.radio_nav_label)
        song.videoId.startsWith("webdav:") -> stringResource(R.string.music_integrations_webdav)
        song.videoId.startsWith("navidrome:") -> stringResource(R.string.music_integrations_navidrome)
        song.videoId.startsWith(MusicEmbyStore.PREFIX) -> stringResource(R.string.music_emby_name)
        song.localUri != null || song.videoId.startsWith("local:") -> stringResource(R.string.music_p2_this_device)
        else -> "YouTube"
    }
    return stringResource(R.string.music_p2_playing_from_source, source.uppercase())
}

/** The song's download button as it is now: start, cancel, retry or done. [progress]: how far it is, while there is one. */
internal class SongDownload(val icon: ImageVector, val label: String, val active: Boolean, val progress: Float?, val onClick: () -> Unit)

/** [SongDownload] for [song]; null for one that is a file already. */
@Composable
internal fun rememberSongDownload(song: Song?): SongDownload? {
    val downloads by MusicDownloads.state.collectAsState()
    if (song == null || !song.localUri.isNullOrBlank()) return null
    val entry = downloads.entry(song.videoId)
    val starting = downloads.starting.containsKey(song.videoId)
    return when {
        entry?.status == MusicDownloadStatus.COMPLETE ->
            SongDownload(Icons.Default.DownloadDone, stringResource(R.string.music_p2_downloaded), true, 1f) {}
        starting || entry?.status == MusicDownloadStatus.DOWNLOADING || entry?.status == MusicDownloadStatus.QUEUED || entry?.status == MusicDownloadStatus.PAUSED ->
            SongDownload(Icons.Default.Close, stringResource(R.string.music_p2_cancel_download), false, if (starting) 0f else entry?.progress) { MusicDownloads.cancel(song.videoId) }
        entry?.status == MusicDownloadStatus.FAILED ->
            SongDownload(Icons.Default.Refresh, stringResource(R.string.music_p2_retry_download), false, null) { MusicDownloads.retry(entry) }
        else -> SongDownload(Icons.Default.Download, stringResource(R.string.music_p2_download_this_track), false, null) { MusicDownloads.download(song) }
    }
}

@Composable
internal fun ShuffleButton(state: MusicPlayerStore.State, quiet: Boolean = false) = MusicPlayerButton(
    Icons.Default.Shuffle,
    stringResource(if (state.shuffle) R.string.music_p2_shuffle_on else R.string.music_p2_shuffle),
    onClick = { MusicPlayer.setShuffle(!state.shuffle) },
    active = state.shuffle,
    quiet = quiet
)

@Composable
internal fun RepeatButton(state: MusicPlayerStore.State, quiet: Boolean = false) = MusicPlayerButton(
    if (state.repeatMode == RepeatMode.ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
    stringResource(
        when (state.repeatMode) {
            RepeatMode.OFF -> R.string.music_p2_repeat
            RepeatMode.ALL -> R.string.music_p2_repeat_all
            RepeatMode.ONE -> R.string.music_p2_repeat_one
        }
    ),
    onClick = { MusicPlayer.cycleRepeat() },
    active = state.repeatMode != RepeatMode.OFF,
    quiet = quiet
)

/** How far the song is, to seek in, with its times under it. [live]: a radio station, which has neither. */
@Composable
internal fun NowPlayingProgress(state: MusicPlayerStore.State, live: Boolean) {
    if (live) {
        RadioLiveBar()
        Spacer(Modifier.height(4.dp))
        return
    }
    val duration = state.durationMs.coerceAtLeast(1L)
    NowSeekBar(
        progress = (state.positionMs.toFloat() / duration).coerceIn(0f, 1f),
        onSeekFraction = { fraction -> MusicPlayer.seekTo((fraction * duration).toLong()) },
        modifier = Modifier.fillMaxWidth().spokenSeekBar(state.positionMs, state.durationMs) { MusicPlayer.seekTo(it) }
    )
    Spacer(Modifier.height(4.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        listOf(state.positionMs, state.durationMs).forEach { time ->
            Text(text = formatMusicTime(time), color = MusicLook.OnImage.copy(alpha = 0.6f), fontSize = MusicType.Tiny)
        }
    }
}

@Composable
private fun NowSeekBar(
    progress: Float,
    onSeekFraction: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val seek by rememberUpdatedState(onSeekFraction)
    val accent = MusicPalette.accent
    var focused by remember { mutableStateOf(false) }
    Canvas(
        modifier
            .fillMaxWidth()
            .height(24.dp)
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionLeft -> {
                        onSeekFraction((progress - 0.015f).coerceIn(0f, 1f))
                        true
                    }
                    Key.DirectionRight -> {
                        onSeekFraction((progress + 0.015f).coerceIn(0f, 1f))
                        true
                    }
                    else -> false
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { offset -> if (size.width > 0) seek((offset.x / size.width).coerceIn(0f, 1f)) }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    if (size.width > 0) seek((change.position.x / size.width).coerceIn(0f, 1f))
                }
            }
            .focusable()
    ) {
        val centerY = size.height / 2f
        val clamped = progress.coerceIn(0f, 1f)
        val knobX = (size.width * clamped).coerceIn(7.dp.toPx(), size.width - 7.dp.toPx())
        drawLine(
            color = MusicLook.OnImage.copy(alpha = 0.16f),
            start = Offset(0f, centerY),
            end = Offset(size.width, centerY),
            strokeWidth = 4.dp.toPx(),
            cap = StrokeCap.Round
        )
        drawLine(
            color = MusicLook.OnImage.copy(alpha = if (focused) 1f else 0.92f),
            start = Offset(0f, centerY),
            end = Offset(knobX, centerY),
            strokeWidth = 4.dp.toPx(),
            cap = StrokeCap.Round
        )
        if (focused) {
            drawCircle(
                color = accent.copy(alpha = 0.28f),
                radius = 12.dp.toPx(),
                center = Offset(knobX, centerY)
            )
        }
        drawCircle(
            color = MusicLook.OnImage,
            radius = 6.dp.toPx(),
            center = Offset(knobX, centerY)
        )
    }
}
