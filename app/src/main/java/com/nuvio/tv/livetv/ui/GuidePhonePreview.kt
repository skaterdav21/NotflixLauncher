package com.nuvio.tv.livetv.ui

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import com.nuvio.tv.R
import com.nuvio.tv.livetv.player.LivePlaybackState
import com.nuvio.tv.livetv.player.LiveTvPlaybackController
import com.nuvio.tv.mobile.MobilePlayerButton
import com.nuvio.tv.mobile.rememberLivePictureInPicture
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay

/*
 * The channel that is playing, over the channel list of an upright phone. The picture itself is the guide's own
 * preview (one video view that changes size), so this only keeps its place and draws the buttons on it.
 */

/** The place of the picture at the top of the page; [onBounds] tells the guide where it is, null once it's gone. */
@Composable
internal fun GuidePhonePreviewRoom(onBounds: (Rect?) -> Unit) {
    val bounds by rememberUpdatedState(onBounds)
    DisposableEffect(Unit) { onDispose { bounds(null) } }
    Box(
        Modifier.fillMaxWidth().padding(horizontal = NuvioTheme.spacing.md).padding(top = NuvioTheme.spacing.sm)
            .aspectRatio(16f / 9f).onGloballyPositioned { bounds(it.boundsInWindow()) }
    )
}

/** A tap shows the buttons, as on every other video on a phone; they go by themselves. A drag moves the picture ([GuidePhoneDrag]). */
@Composable
internal fun BoxScope.GuidePhonePreviewButtons(state: LivePlaybackState, playback: LiveTvPlaybackController, drag: GuidePhoneDrag, onFull: () -> Unit, onStop: () -> Unit) {
    var shown by remember { mutableStateOf(false) }
    val paused = state.userPaused
    LaunchedEffect(shown, paused) { if (shown) { delay(SHOWN_MS); shown = false } }
    val controls = stringResource(R.string.pip_title)
    rememberLivePictureInPicture(!paused, onSmall = onFull) // Leaving Nuvio: the picture alone goes in Android's small window
    Box(
        Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { shown = !shown } }
            .guidePhoneDrag(drag, canShrink = state.catchupTitle == null, onStart = { shown = false }, onFull = onFull)
            .semantics { contentDescription = controls; onClick { shown = !shown; true } }
    )
    if (!shown) return
    val edge = Modifier.padding(NuvioTheme.spacing.sm)
    MobilePlayerButton(Icons.Default.Close, stringResource(R.string.pip_close), onStop, Modifier.align(Alignment.TopStart).then(edge))
    if (state.catchupTitle == null) MobilePlayerButton(Icons.Default.PictureInPictureAlt, stringResource(R.string.pip_title), LiveTvPip::start, Modifier.align(Alignment.TopEnd).then(edge))
    MobilePlayerButton(
        if (paused) Icons.Default.PlayArrow else Icons.Default.Pause, stringResource(if (paused) R.string.cd_play else R.string.cd_pause),
        { playback.togglePause() }, Modifier.align(Alignment.Center), size = NuvioTheme.spacing.xxxl
    )
    MobilePlayerButton(Icons.Default.Fullscreen, stringResource(R.string.nutube_full_screen), onFull, Modifier.align(Alignment.BottomEnd).then(edge))
}

private const val SHOWN_MS = 3_500L
