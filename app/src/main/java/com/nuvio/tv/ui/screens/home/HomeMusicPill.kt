package com.nuvio.tv.ui.screens.home

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.music.MusicLaunchRequest
import com.nuvio.tv.music.MusicPlaybackService
import com.nuvio.tv.music.MusicPlayer
import com.nuvio.tv.music.NowPlayingChip
import kotlinx.coroutines.delay

/**
 * Launcher: the Music "now playing" pill on Home, under the Notifications, Settings and time bar.
 * Shown only while a song is loaded. OK opens the Now Playing page; holding OK stops and clears the music,
 * the same as the pill on the Music page. Fork file; `LauncherHomeOverlays` makes the one call.
 *
 * On a hold, the pill stays on screen until OK is let go. If it vanished while OK was still down, the
 * highlight would jump to the Downloads button and the release would press it.
 */
@Composable
fun BoxScope.HomeMusicPill(onOpenMusic: () -> Unit) {
    val playback by MusicPlayer.state.collectAsStateWithLifecycle()
    val context: Context = LocalContext.current
    var lastShown by remember { mutableStateOf<MusicPlayer.State?>(null) }
    var releasing by remember { mutableStateOf(false) }
    if (playback.song != null) lastShown = playback
    LaunchedEffect(releasing) {
        if (releasing) {
            delay(8_000) // safety: never keep the pill for good
            releasing = false
        }
    }
    val shown = if (playback.song != null) playback else if (releasing) lastShown else null
    if (shown?.song == null) return
    // Launcher: the Now playing card in the top bar shows Music already; a OneTube video carried on as audio is never Music's.
    val nowPlayingCard by remember { com.nuvio.tv.launcher.LauncherNowPlayingSettings.cardOnHome(context) }.collectAsStateWithLifecycle()
    if (nowPlayingCard || com.nuvio.tv.youtube.OneTubeBackground.owns(shown?.song)) return
    Box(
        modifier = Modifier
            .align(Alignment.TopEnd)
            // Below the top bar (28dp from the top, ~36dp tall), same right edge.
            .padding(end = 48.dp, top = 72.dp)
            .onPreviewKeyEvent { event ->
                val ok = event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter
                if (releasing && ok && event.type == KeyEventType.KeyUp) releasing = false
                false
            }
    ) {
        NowPlayingChip(
            playback = shown,
            onClick = {
                MusicLaunchRequest.requestNowPlaying()
                onOpenMusic()
            },
            onLongClick = {
                releasing = true
                MusicPlaybackService.stopAndClear(context)
            }
        )
    }
}
