package com.nuvio.tv

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import com.nuvio.tv.ui.components.LaunchAnimation
import com.nuvio.tv.ui.components.LaunchAnimationState
import com.nuvio.tv.ui.components.StartupDestination
import android.view.ViewTreeObserver
import com.nuvio.tv.livetv.record.LiveTvRecordingService
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Movie
import com.nuvio.tv.mediaextras.LocalMediaAccess
import com.nuvio.tv.mediaextras.rememberMediaAccess
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.colorResource
import com.nuvio.tv.ui.components.StartupSplashScreen
import androidx.core.view.doOnAttach
import androidx.lifecycle.Lifecycle
import kotlin.math.roundToInt

/**
 * The start-up splash over the app: the launch animation on a cold start and again, whole, once a profile is picked
 * in the profile picker; otherwise the profile's splash screen. Fades out once [showSplash] turns false.
 */
@Composable
internal fun StartupSplashOverlay(
    /** The app isn't ready yet. On the way to Home a replayed animation also plays to its end. */
    showSplash: Boolean,
    startupDestination: StartupDestination,
    splashBackground: SplashBackground,
    intro: LaunchAnimationState? = null,
    /** The animation to play after the profile picker; null leaves the profile's splash screen (animations are off). */
    replay: (() -> LaunchAnimationState)? = null,
    /** Whether the splash hides the app, so the remote's keys must not reach it. */
    onCovering: (Boolean) -> Unit = {},
    onSplashHidden: () -> Unit,
    /** Runs every composition: true once the splash has fully faded (the Notflix intro waits for it). */
    onVisibleChange: (Boolean) -> Unit = {}
) {
    val picked = remember { PickedProfileSplash() }
    if (startupDestination == StartupDestination.ProfileSelection) {
        picked.pickerSeen = true
    } else if (showSplash && picked.pickerSeen && picked.animation == null && intro?.playing != true) {
        picked.animation = replay?.invoke()?.also { it.windowEntered.complete(Unit) }
    }
    val covering = showSplash || ((startupDestination == StartupDestination.Loading || startupDestination == StartupDestination.Home) && picked.animation?.playing == true)
    androidx.compose.runtime.SideEffect { onCovering(covering) }
    val animatedSplashAlpha = animateFloatAsState(
        targetValue = if (covering) 1f else 0f,
        // In over the profile picker (which looks the same under its profiles), out over Home.
        animationSpec = tween(if (covering) 200 else 400),
        label = "startupSplashAlpha" // theme-check: ok: animation debug label
    )
    val splashVisible by remember(covering) {
        derivedStateOf { covering || animatedSplashAlpha.value > 0f }
    }
    LaunchedEffect(splashVisible, covering, startupDestination) {
        if (!splashVisible && !covering) picked.animation = null
        if (!splashVisible && !covering && startupDestination != StartupDestination.ProfileSelection) {
            picked.pickerSeen = false
            onSplashHidden()
        }
    }
    SideEffect { onVisibleChange(splashVisible) }
    if (splashVisible) {
        val modifier = Modifier.graphicsLayer {
            alpha = animatedSplashAlpha.value
        }
        val initialLaunch = remember { intro?.playing == true }
        if (initialLaunch && intro != null) {
            // Live TV fork: the intro stays on its last frame (with the loading spinner) until the
            // app is ready, then fades straight into it; no second "Nuvio + IPTV" splash after it.
            LaunchAnimation(intro, fadingOut = !covering, modifier = modifier)
            return
        }
        picked.animation?.let {
            LaunchAnimation(it, fadingOut = !covering, modifier = modifier)
            return
        }
        com.nuvio.tv.ui.components.StartupSplashScreen(
            profileColorHex = splashBackground.profileColorHex,
            profileBackgroundUrl = splashBackground.backgroundUrl,
            backgroundCacheKey = splashBackground.backgroundCacheKey,
            skipGradient = splashBackground.skipGradient,
            // Notflix Launcher: always the Notflix splash, whatever the profile's look.
            notflix = true,
            modifier = modifier
        )
    }
}

/** What the splash remembers between the picker and Home. */
private class PickedProfileSplash {
    var pickerSeen = false
    var animation: LaunchAnimationState? = null
}
