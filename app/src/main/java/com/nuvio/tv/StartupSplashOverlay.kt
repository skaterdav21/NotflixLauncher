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
import com.nuvio.tv.ui.components.StartupDestination
import com.nuvio.tv.ui.components.StartupSplashScreen

/**
 * The Notflix splash over the app while it isn't ready yet, on a cold start and after the profile picker. Fades out
 * once [showSplash] turns false. The intro that plays as the app opens is drawn above it (NotflixIntroOverlay).
 */
@Composable
internal fun StartupSplashOverlay(
    showSplash: Boolean,
    startupDestination: StartupDestination,
    splashBackground: SplashBackground,
    /** Whether the splash hides the app, so the remote's keys must not reach it. */
    onCovering: (Boolean) -> Unit = {},
    onSplashHidden: () -> Unit,
    /** Runs every composition: true until the splash has fully faded. */
    onVisibleChange: (Boolean) -> Unit = {}
) {
    SideEffect { onCovering(showSplash) }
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
        if (!splashVisible && !showSplash && startupDestination != StartupDestination.ProfileSelection) onSplashHidden()
    }
    SideEffect { onVisibleChange(splashVisible) }
    if (splashVisible) {
        StartupSplashScreen(
            profileColorHex = splashBackground.profileColorHex,
            profileBackgroundUrl = splashBackground.backgroundUrl,
            backgroundCacheKey = splashBackground.backgroundCacheKey,
            skipGradient = splashBackground.skipGradient,
            // Notflix Launcher: always the Notflix splash, whatever the profile's look.
            notflix = true,
            modifier = Modifier.graphicsLayer { alpha = animatedSplashAlpha.value }
        )
    }
}
