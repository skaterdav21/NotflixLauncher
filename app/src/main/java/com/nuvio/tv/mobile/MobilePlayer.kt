package com.nuvio.tv.mobile

import android.app.Activity
import android.app.PictureInPictureParams
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import com.nuvio.tv.R
import com.nuvio.tv.ui.theme.NuvioTheme

/**
 * The video player's picture-in-picture window on a phone: leaving the app while [playing] shrinks the video instead
 * of pausing it. True while the window is up. [playing] is always false on a TV.
 */
@Composable
fun rememberMobilePictureInPicture(activity: Activity?, playing: Boolean): Boolean {
    DisposableEffect(playing) {
        MobileMode.pipReady = playing
        if (activity != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                activity.setPictureInPictureParams(
                    PictureInPictureParams.Builder().setAspectRatio(android.util.Rational(16, 9)).setAutoEnterEnabled(playing).build()
                )
            }
        }
        onDispose {
            MobileMode.pipReady = false
            if (activity != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                runCatching { activity.setPictureInPictureParams(PictureInPictureParams.Builder().setAutoEnterEnabled(false).build()) }
            }
        }
    }
    var inPip by remember { mutableStateOf(Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && activity?.isInPictureInPictureMode == true) }
    DisposableEffect(activity) {
        val host = activity as? ComponentActivity
        val listener = Consumer<PictureInPictureModeChangedInfo> { inPip = it.isInPictureInPictureMode }
        host?.addOnPictureInPictureModeChangedListener(listener)
        onDispose { host?.removeOnPictureInPictureModeChangedListener(listener) }
    }
    return inPip
}

/**
 * The buttons over the video on a phone: Back, and full screen on or off when the video can also play upright
 * ([onFullScreen], null when it can't). [upright] is how it is playing now.
 */
@Composable
fun BoxScope.MobilePlayerButtons(onBack: () -> Unit, upright: Boolean, onFullScreen: (() -> Unit)?) {
    val edge = NuvioTheme.spacing.sm
    MobilePlayerButton(
        Icons.AutoMirrored.Filled.ArrowBack,
        stringResource(R.string.action_back),
        onBack,
        Modifier.align(Alignment.TopStart).zIndex(BUTTONS_Z).statusBarsPadding().padding(start = BACK_EDGE, top = BACK_EDGE),
    )
    if (onFullScreen != null) {
        MobilePlayerButton(
            if (upright) Icons.Default.Fullscreen else Icons.Default.FullscreenExit,
            stringResource(if (upright) R.string.nutube_full_screen else R.string.nutube_full_screen_exit),
            onFullScreen,
            // Sideways the clock has the right corner, so it sits beside Back.
            Modifier.align(if (upright) Alignment.TopEnd else Alignment.TopStart).zIndex(BUTTONS_Z).statusBarsPadding()
                .padding(start = if (upright) edge else edge * 2 + NuvioTheme.spacing.xxxl, end = edge, top = BACK_EDGE),
        )
    }
}

/** Back's arrow is where nuTube's pages have it, so it stays put when a video opens from one. */
private val BACK_EDGE = 6.dp

/** Over the controls and overlays, like the player's other corner buttons. */
private const val BUTTONS_Z = 2.8f

@Composable
internal fun MobilePlayerButton(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier, size: Dp = NuvioTheme.spacing.xxxl) {
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(NuvioTheme.colors.Background.copy(alpha = 0.45f))
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = NuvioTheme.colors.TextPrimary, modifier = Modifier.size(size / 2))
    }
}
