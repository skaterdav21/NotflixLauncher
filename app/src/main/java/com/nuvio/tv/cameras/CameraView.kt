package com.nuvio.tv.cameras

import android.view.KeyEvent
import android.view.TextureView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.viewinterop.AndroidView
import com.nuvio.tv.mobile.MobileTouchDialog as Dialog
import com.nuvio.tv.mobile.mobileSwipeAcross
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.livetv.ui.KeepScreenAwake
import com.nuvio.tv.ui.components.NuvioMenuRow
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay

/**
 * The camera being watched, full screen or in the picture-in-picture window ([com.nuvio.tv.launcher.PipWindowHost]
 * draws both, with one player, so going from one to the other doesn't connect again).
 */
object CameraView {
    var camera by mutableStateOf<Camera?>(null)
        private set
    var fullScreen by mutableStateOf(false)
        private set

    fun open(camera: Camera, fullScreen: Boolean = true) {
        this.camera = camera
        this.fullScreen = fullScreen
    }

    fun toWindow() { fullScreen = false }
    fun toFullScreen() { fullScreen = true }
    fun close() { camera = null }
}

/** The player for [CameraView]'s camera, or null when none is watched. It lets go of the camera while the app isn't on screen. */
@Composable
internal fun rememberCameraPlayer(filmPlaying: Boolean): CameraPlayer? {
    val camera = CameraView.camera ?: return null
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val light = filmPlaying && !CameraView.fullScreen
    val player = remember(camera.link, light) { CameraPlayer(context, camera, light, scope) }
    LifecycleStartEffect(player) {
        player.start()
        onStopOrDispose { player.stopPlaying() }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    return player
}

/** The camera's picture in its own shape, and what's going on while there is none. */
@Composable
internal fun BoxScope.CameraPicture(player: CameraPlayer) {
    val state by player.state.collectAsState()
    val shape by player.shape.collectAsState()
    val still by player.picture.collectAsState()
    KeepScreenAwake(state == CameraPlayer.State.LIVE)
    BoxWithConstraints(Modifier.matchParentSize().background(Color.Black), contentAlignment = Alignment.Center) { // theme-check: ok: black around the video
        val picture = Modifier.aspectRatio(shape, matchHeightConstraintsFirst = shape < maxWidth / maxHeight)
        val image = still
        if (image != null) Image(image.asImageBitmap(), contentDescription = null, modifier = picture)
        else key(player) {
            AndroidView(
                factory = { TextureView(it).also(player.player::setVideoTextureView) },
                modifier = picture,
                onRelease = { player.player.clearVideoTextureView(it) }
            )
        }
    }
    val words = when (state) {
        CameraPlayer.State.CONNECTING -> R.string.camera_connecting
        CameraPlayer.State.FAILED -> R.string.camera_cannot_reach
        else -> return
    }
    Text(
        stringResource(words),
        style = MaterialTheme.typography.bodyMedium,
        color = NuvioTheme.colors.TextPrimary,
        textAlign = TextAlign.Center,
        modifier = Modifier.align(Alignment.Center).padding(NuvioTheme.spacing.md)
    )
}

/** How long the name and buttons stay up. */
private const val CONTROLS_MS = 5_000L

/** The camera full screen, with its sound: Left and Right go to the next camera, OK brings up the buttons, Back closes it. */
@Composable
internal fun CameraFullScreen(player: CameraPlayer) {
    val camera = CameraView.camera ?: return
    val context = LocalContext.current
    val cameras by Cameras.saved.collectAsState()
    var sound by remember { mutableStateOf(true) }
    var controls by remember { mutableStateOf(true) }
    var pressed by remember { mutableIntStateOf(0) }
    val picture = remember { FocusRequester() }
    val firstButton = remember { FocusRequester() }
    LaunchedEffect(player, sound) { player.hear(sound) }
    // The window is silent.
    DisposableEffect(player) { onDispose { player.hear(false) } }
    LaunchedEffect(Unit) { Cameras.load(context) }
    LaunchedEffect(controls, pressed) {
        if (!controls) return@LaunchedEffect
        delay(CONTROLS_MS)
        controls = false
    }

    fun step(by: Int) {
        if (cameras.size < 2) return
        val at = cameras.indexOfFirst { it.link == camera.link }.coerceAtLeast(0)
        CameraView.open(cameras[(at + by).mod(cameras.size)])
    }
    com.nuvio.tv.mobile.MobileFullscreenLandscape()
    Dialog(
        onDismissRequest = { if (controls && com.nuvio.tv.mobile.keyHintsShown) controls = false else CameraView.close() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)
    ) {
        LaunchedEffect(controls) { (if (controls) firstButton else picture).requestFocusAfterFrames() }
        Box(
            Modifier
                .fillMaxSize()
                .onPreviewKeyEvent { event ->
                    val key = event.nativeKeyEvent
                    val down = key.action == KeyEvent.ACTION_DOWN
                    if (key.keyCode == KeyEvent.KEYCODE_HOME && !down) CameraView.close()
                    if (down) pressed++
                    if (controls) return@onPreviewKeyEvent false
                    val by = when (key.keyCode) {
                        KeyEvent.KEYCODE_DPAD_LEFT -> -1
                        KeyEvent.KEYCODE_DPAD_RIGHT -> 1
                        // On release: the press itself must not reach a button that has just come up.
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
                        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                            if (!down) controls = true
                            return@onPreviewKeyEvent true
                        }
                        else -> return@onPreviewKeyEvent false
                    }
                    if (down && key.repeatCount == 0) step(by)
                    true
                }
        ) {
            Box(Modifier.fillMaxSize().focusRequester(picture).clickable(remember { MutableInteractionSource() }, indication = null) { controls = if (com.nuvio.tv.mobile.keyHintsShown) true else !controls }.mobileSwipeAcross(::step)) { CameraPicture(player) }
            AnimatedVisibility(controls, Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, NuvioTheme.colors.VideoControlsScrim)))
                        .padding(NuvioTheme.spacing.xxl),
                    verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
                ) {
                    Text(camera.name, style = MaterialTheme.typography.headlineSmall, color = NuvioTheme.colors.TextPrimary)
                    if (cameras.size > 1 && com.nuvio.tv.mobile.keyHintsShown) {
                        Text(stringResource(R.string.camera_switch_hint), style = MaterialTheme.typography.bodyMedium, color = NuvioTheme.colors.TextSecondary)
                    }
                    Row(Modifier.fillMaxWidth(if (com.nuvio.tv.mobile.rememberIsPhoneDevice()) 1f else 0.6f), horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
                        NuvioMenuRow(
                            stringResource(R.string.camera_picture_in_picture),
                            onClick = { CameraView.toWindow() },
                            modifier = Modifier.weight(1f).focusRequester(firstButton)
                        )
                        NuvioMenuRow(
                            stringResource(if (sound) R.string.camera_mute else R.string.camera_sound_on),
                            onClick = { sound = !sound },
                            modifier = Modifier.weight(1f)
                        )
                        // A phone has no remote to change camera or leave with.
                        if (com.nuvio.tv.mobile.rememberIsPhoneDevice()) {
                            if (cameras.size > 1) NuvioMenuRow(stringResource(R.string.now_playing_next), onClick = { pressed++; step(1) }, modifier = Modifier.weight(1f))
                            NuvioMenuRow(stringResource(R.string.pip_close), onClick = { CameraView.close() }, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}
