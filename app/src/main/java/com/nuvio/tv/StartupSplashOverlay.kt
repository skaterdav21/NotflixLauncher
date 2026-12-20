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

/**
 * The start-up splash over the app: the launch animation on a cold start, otherwise the profile's
 * splash screen, which fades in over the profile picker once a profile is picked. Fades out once
 * [showSplash] turns false (NuvioTV 1.2.0-beta.7).
 */
@Composable
internal fun StartupSplashOverlay(
    showSplash: Boolean,
    startupDestination: StartupDestination,
    splashBackground: SplashBackground,
    intro: LaunchAnimationState? = null,
    onSplashHidden: () -> Unit,
    /** Runs every composition: true once the splash has fully faded (the Notflix intro waits for it). */
    onVisibleChange: (Boolean) -> Unit = {}
) {
    val animatedSplashAlpha = animateFloatAsState(
        targetValue = if (showSplash) 1f else 0f,
        // In over the profile picker (which looks the same under its profiles), out over Home.
        animationSpec = tween(if (showSplash) 200 else 400),
        label = "startupSplashAlpha" // theme-check: ok: animation debug label
    )
    val splashVisible by remember(showSplash) {
        derivedStateOf { showSplash || animatedSplashAlpha.value > 0f }
    }
    LaunchedEffect(splashVisible, showSplash, startupDestination) {
        if (!splashVisible && !showSplash && startupDestination != StartupDestination.ProfileSelection) {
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
            LaunchAnimation(intro, fadingOut = !showSplash, modifier = modifier)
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
