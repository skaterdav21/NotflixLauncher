package com.nuvio.tv.ui.screens.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import com.nuvio.tv.ui.appearance.NotflixBrowseStyle
import com.nuvio.tv.ui.appearance.NotflixVisualSpec as Spec

/**
 * Notflix Launcher: while browsing rows, the focused title's backdrop fills the screen behind them,
 * dimmed and faded into the background so the rows stay easy to read (the Netflix TV look).
 * [url] is already debounced by the caller; null fades the layer out (back on the billboard).
 */
@Composable
internal fun NotflixImmersiveBackground(url: String?, scopeKey: Any?) {
    // Plain holder, not state: the last art stays while the layer fades out after focus leaves the rows.
    val last = remember(scopeKey) { arrayOfNulls<String>(1) }
    if (url != null) last[0] = url
    val shown = last[0]
    val visible = animateFloatAsState(if (url != null) 1f else 0f,
        tween(450, easing = NotflixBrowseStyle.NetflixEase), label = "notflix-immersive")
    if (shown == null && visible.value == 0f) return
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = visible.value }) {
        NotflixRetainedBackdrop(shown, scopeKey, reduced = false,
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = 0.5f },
            alignment = Alignment.TopEnd, fadeMs = 520)
        Box(Modifier.fillMaxSize().background(LeftFade))
        Box(Modifier.fillMaxSize().background(BottomFade))
    }
}

private val LeftFade get() = Brush.horizontalGradient(
    0f to Spec.Background, 0.35f to Spec.Background.copy(alpha = 0.82f), 1f to Color.Transparent)

private val BottomFade get() = Brush.verticalGradient(
    0f to Spec.Background.copy(alpha = 0.35f), 0.45f to Color.Transparent, 1f to Spec.Background.copy(alpha = 0.92f))
