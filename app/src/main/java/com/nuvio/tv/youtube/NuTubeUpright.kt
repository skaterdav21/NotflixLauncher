package com.nuvio.tv.youtube

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import com.nuvio.tv.mobile.MobilePlayerButton
import com.nuvio.tv.mobile.MobileThinProgress
import com.nuvio.tv.ui.screens.player.PlayerEvent
import com.nuvio.tv.ui.screens.player.PlayerUiState
import com.nuvio.tv.ui.screens.player.PlayerViewModel
import com.nuvio.tv.ui.screens.settings.SettingsToggleRow
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay

/**
 * Phone only: nuTube videos play upright, as in the YouTube app: the video at the top, its title and channel under
 * it, and full screen when the phone is turned sideways or with the button on the video (a phone whose rotation is
 * locked never turns). On unless switched off; off, they always play full screen in landscape.
 */
object NuTubeUpright {
    private const val PREFS = "nutube_upright"
    private const val KEY = "enabled"

    /** What the full-screen button chose: true sideways, false upright, null as the phone is held. */
    var sideways by mutableStateOf<Boolean?>(null)

    /** Back on a phone's nuTube video, as in the YouTube app: out of full screen, then on in the small window. True when it did that. */
    fun back(): Boolean {
        if (sideways != true) return NuTubeShrink.onBack?.invoke() == true
        sideways = null
        return true
    }

    /** The full-screen button. Leaving a full screen it opened follows the phone again. */
    fun toggleFullScreen(uprightNow: Boolean) {
        sideways = when {
            uprightNow -> true
            sideways == true -> null
            else -> false
        }
    }

    fun enabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, true)

    fun setEnabled(context: Context, on: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply()
    }
}

/** The setting, shown only on a phone. */
@Composable
fun NuTubeUprightSettingRow() {
    if (!com.nuvio.tv.mobile.rememberIsPhoneDevice()) return
    val context = LocalContext.current
    var on by remember { mutableStateOf(NuTubeUpright.enabled(context)) }
    SettingsToggleRow(
        title = stringResource(R.string.nutube_upright_title),
        subtitle = stringResource(R.string.nutube_upright_sub),
        checked = on,
        onToggle = {
            on = !on
            NuTubeUpright.setEnabled(context, on)
        }
    )
}

/** True inside the upright video: the controls leave out what the details under it already show. */
val LocalNuTubeUpright = androidx.compose.runtime.compositionLocalOf { false }

/**
 * The player: full size, or while [upright] the video at the top (16:9 inside [content]) with [details] under it.
 * While [enabled] (a phone with the setting on) [content] stays in one place in the layout: turning the phone must
 * not build the player and its video surface again.
 */
@Composable
fun NuTubeUprightFrame(enabled: Boolean, upright: Boolean, details: @Composable () -> Unit, content: @Composable () -> Unit) {
    if (!enabled) {
        content()
        return
    }
    Column(
        Modifier.fillMaxSize()
            .then(if (upright) Modifier.background(NuvioTheme.colors.Background).nuTubePageUnder() else Modifier)
            // Under the status bar: behind it, the clock was on the video and Back on the buttons.
            .then(if (upright) Modifier.statusBarsPadding() else Modifier)
    ) {
        androidx.compose.runtime.CompositionLocalProvider(LocalNuTubeUpright provides upright) { content() }
        // Fades away as the video is pulled down to the small window.
        if (upright) Box(Modifier.graphicsLayer { alpha = (1f - NuTubeShrink.amount * 1.5f).coerceAtLeast(0f) }) { details() }
    }
}

/** Over an upright video: how far it is while its buttons are away, and Play while a panel is open under it. */
@Composable
fun NuTubeUprightOver(state: PlayerUiState, player: PlayerViewModel, modifier: Modifier) {
    if (!state.showControls && !state.showLoadingOverlay && state.error == null) Box(modifier.fillMaxWidth().aspectRatio(16f / 9f), Alignment.BottomStart) {
        MobileThinProgress(player, Modifier)
    }
    NuTubePanelPlayButton(state, player::onEvent, modifier)
}

/**
 * Play and pause on an upright video while its comments or a playlist are open under it, when the player's own buttons
 * are away. A tap on the video shows it; it goes by itself.
 */
@Composable
fun NuTubePanelPlayButton(state: PlayerUiState, onEvent: (PlayerEvent) -> Unit, modifier: Modifier) {
    val visible = state.showYouTubePanel && state.showControls && !state.showLoadingOverlay && state.error == null
    val playing = state.isPlaying
    val hide by rememberUpdatedState { onEvent(PlayerEvent.OnToggleControls) }
    LaunchedEffect(visible, playing) {
        if (!visible || !playing) return@LaunchedEffect
        delay(3_000L)
        hide()
    }
    if (visible) Box(modifier.fillMaxWidth().aspectRatio(16f / 9f), Alignment.Center) {
        MobilePlayerButton(
            if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, stringResource(if (playing) R.string.cd_pause else R.string.cd_play),
            { onEvent(PlayerEvent.OnPlayPause) }, Modifier, size = 64.dp
        )
    }
}

/** The room nuTube's own overlays get: all of the player, or with [underVideo] the part under the upright video (comments, playlists). */
@Composable
fun BoxScope.NuTubeUprightPanelRoom(underVideo: Boolean, content: @Composable BoxScope.() -> Unit) {
    val videoHeight = LocalConfiguration.current.screenWidthDp.dp * 9 / 16
    Box(Modifier.matchParentSize().padding(top = if (underVideo) videoHeight else 0.dp), content = content)
}
