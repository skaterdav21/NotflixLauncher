package com.nuvio.tv.launcher

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import com.nuvio.tv.music.InAppMusic
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Small fixes for Nuvio One code the launcher depends on, each reached by a one-line hook (LAUNCHER_TOUCHPOINTS.md)
 * until Nuvio One fixes it.
 */

/**
 * Music is playing or loading. Only this answer, not the player's whole state: that changes several times a second
 * with the play position, and read where the screensaver is wired it redrew the app's frame each time.
 */
@Composable
fun rememberMusicActive(): Boolean {
    val active = remember {
        InAppMusic.state.map { it.isPlaying || it.isBuffering }.distinctUntilChanged()
    }
    return active.collectAsState(initial = InAppMusic.state.value.let { it.isPlaying || it.isBuffering }).value
}

