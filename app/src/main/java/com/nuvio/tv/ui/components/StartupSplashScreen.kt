@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.components

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.delay
import androidx.compose.foundation.background
import com.nuvio.tv.ui.appearance.NotflixWordmark
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.nuvio.tv.R
import com.nuvio.tv.ui.appearance.NotflixVisualSpec
import com.nuvio.tv.ui.screens.profile.ProfileSelectionSpacing
import com.nuvio.tv.ui.theme.NuvioPrimitives
import com.nuvio.tv.ui.theme.NuvioTheme

/**
 * The loading screen between the profile picker and Home, a fade-through as in NuvioTV: over the picker's own
 * background the profiles fade away, the logo comes up in the middle, and it all fades into Home. The spinner
 * joins only when Home takes a moment, so a quick load is just the logo passing through.
 */
@Composable
fun StartupSplashScreen(
    profileColorHex: String?,
    profileBackgroundUrl: String?,
    backgroundCacheKey: String? = null,
    skipGradient: Boolean = false,
    notflix: Boolean = false,
    modifier: Modifier = Modifier
) {
    if (notflix) {
        NotflixStartupSplash(modifier = modifier)
        return
    }

    val avatarColor = remember(profileColorHex) {
        profileColorHex?.let {
            runCatching { Color(android.graphics.Color.parseColor(it)) }.getOrNull()
        } ?: NuvioPrimitives.blue500
    }

    Box(modifier = modifier.fillMaxSize().background(Color.Black)) {
        if (!profileBackgroundUrl.isNullOrBlank()) {
            val context = LocalContext.current
            val imageRequest = remember(context, profileBackgroundUrl, backgroundCacheKey) {
                val imageData: Any = if (profileBackgroundUrl.startsWith("file:")) {
                    java.io.File(java.net.URI(profileBackgroundUrl))
                } else {
                    profileBackgroundUrl
                }
                val request = ImageRequest.Builder(context)
                    .data(imageData)
                    .crossfade(false)
                if (backgroundCacheKey != null) {
                    request.memoryCacheKey(backgroundCacheKey)
                        .diskCacheKey(backgroundCacheKey)
                        .placeholderMemoryCacheKey(backgroundCacheKey)
                }
                request.build()
            }
            AsyncImage(
                model = imageRequest,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else if (!skipGradient) {
            ProfileGlowBackground(avatarColor, Modifier.fillMaxSize())
        }

        var shown by remember { mutableStateOf(false) }
        var slow by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            shown = true
            delay(SPINNER_AFTER_MS)
            slow = true
        }
        // After the profiles have faded (StartupSplashOverlay), not on top of them.
        val logo by animateFloatAsState(
            targetValue = if (shown) 1f else 0f,
            animationSpec = tween(durationMillis = 420, delayMillis = 140, easing = LinearOutSlowInEasing),
            label = "splashLogo" // theme-check: ok: animation debug label
        )
        val spinner by animateFloatAsState(
            targetValue = if (slow) 1f else 0f,
            animationSpec = tween(300),
            label = "splashSpinner" // theme-check: ok: animation debug label
        )
        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xxl)
        ) {
            LauncherLogo(
                modifier = Modifier
                    .height(ProfileSelectionSpacing.LogoHeight)
                    .graphicsLayer {
                        alpha = logo
                        scaleX = 0.94f + 0.06f * logo
                        scaleY = scaleX
                    }
            )
            LoadingIndicator(modifier = Modifier.size(NuvioTheme.spacing.xxxl).graphicsLayer { alpha = spinner })
        }
    }
}

@Composable
private fun NotflixStartupSplash(modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxSize().background(Color.Black)) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            NotflixWordmark(height = 52.dp)
            Spacer(modifier = Modifier.height(NuvioTheme.spacing.xxl))
            // A platform spinner: its animation runs on the render thread, so it keeps turning
            // smoothly while startup keeps the main thread busy (the Compose one stuttered).
            val accent = NotflixVisualSpec.Accent.toArgb()
            androidx.compose.ui.viewinterop.AndroidView(
                factory = { context ->
                    android.widget.ProgressBar(context).apply {
                        isIndeterminate = true
                        indeterminateTintList = android.content.res.ColorStateList.valueOf(accent)
                        isFocusable = false
                    }
                },
                modifier = Modifier
                    .size(NuvioTheme.spacing.xxxl)
                    .testTag("notflix_startup_spinner")
            )
        }
    }
}

private const val SPINNER_AFTER_MS = 900L
