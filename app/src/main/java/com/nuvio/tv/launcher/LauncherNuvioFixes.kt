package com.nuvio.tv.launcher

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import com.nuvio.tv.music.MusicPlayer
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
        MusicPlayer.state.map { it.isPlaying || it.isBuffering }.distinctUntilChanged()
    }
    return active.collectAsState(initial = MusicPlayer.state.value.let { it.isPlaying || it.isBuffering }).value
}

/**
 * The tucked-away Live TV row sits above the top Home row (Modern layout). It goes where `ModernHomeRowsList` draws it:
 * with Continue watching (above it, or above the first row when there's no Continue watching), else above the first row. Nuvio's check only knew "above", so with the row set below Continue watching and no
 * Continue watching showing, Up from the top row skipped it and went to the top-right buttons.
 */
fun liveTvOnTopRow(position: Boolean?, rowKeys: List<String>): Boolean {
    if (position == null) return false
    val first = rowKeys.firstOrNull() ?: return false
    val cw = com.nuvio.tv.ui.screens.home.MODERN_CONTINUE_WATCHING_ROW_KEY
    val hasCw = cw in rowKeys
    if (!position && hasCw) return false
    return when {
        hasCw -> first == cw
        else -> true
    }
}
