package com.nuvio.tv.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Launcher: an app's logo in the side menu (a pinned app, or the app playing). A one-colour [glyph] is tinted exactly
 * like the menu's own icons. Any other logo is shown grey, shaded with the same [tint], focused or not, so it matches
 * the pages around it.
 */
@Composable
fun SidebarAppIcon(
    bitmap: ImageBitmap?,
    glyph: Boolean,
    tint: Color,
    modifier: Modifier = Modifier
) {
    if (bitmap == null) {
        // Still loading (or the app is gone): a soft dot where the icon goes.
        Box(modifier.background(tint.copy(alpha = 0.35f), CircleShape))
        return
    }
    val filter = remember(tint, glyph) {
        if (glyph) ColorFilter.tint(tint)
        else ColorFilter.colorMatrix(
            ColorMatrix().apply {
                setToSaturation(0f)
                timesAssign(ColorMatrix().apply { setToScale(tint.red, tint.green, tint.blue, tint.alpha) })
            }
        )
    }
    Image(bitmap = bitmap, contentDescription = null, colorFilter = filter, modifier = modifier)
}

/** Launcher: how long the side menu's playing dot and playing app take to fade in or out. */
object SidebarFade {
    const val MILLIS = 450
}

/** Launcher: the small dot on whatever is playing right now; fades in and out with [visible]. */
@Composable
fun SidebarPlayingDot(visible: Boolean, color: Color, modifier: Modifier = Modifier, size: Dp = 9.dp) {
    val alpha by animateFloatAsState(if (visible) 1f else 0f, tween(SidebarFade.MILLIS), label = "playingDot")
    if (alpha == 0f) return
    Box(modifier.size(size).graphicsLayer { this.alpha = alpha }.background(color, CircleShape))
}

/**
 * Launcher: an app that is in the side menu only because it plays fades in when it arrives and out when it goes
 * ([leaving]); null for every other entry, which shows as usual.
 */
@Composable
fun sidebarAppFade(leaving: Boolean?): Modifier {
    if (leaving == null) return Modifier
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(leaving) { alpha.animateTo(if (leaving) 0f else 1f, tween(SidebarFade.MILLIS)) }
    return Modifier.graphicsLayer { this.alpha = alpha.value }
}
