package com.nuvio.tv.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntSize
import com.nuvio.tv.livetv.ui.drawGuideBackdrop

/** How much the glow is darkened toward black: the guide's own glow is brighter than Nuvio's black pages. */
private const val GLOW_DIM = 0.5f

/**
 * Home's Apps-row glow: a dim version of the Live TV guide's glow in colours [a] and [b]. Painted once into a
 * half-size picture (as the guide does), then only copied: drawn straight from its full-screen gradients every
 * frame, it took about 100 ms a frame on the Onn (gfxinfo).
 */
@Composable
fun Modifier.dimGlow(a: Color, b: Color): Modifier = then(
    remember(a, b) {
        val style = glowStyle(a, b)
        Modifier.drawWithCache {
            val w = size.width.toInt().coerceAtLeast(1)
            val h = size.height.toInt().coerceAtLeast(1)
            val bw = (w / 2).coerceAtLeast(1)
            val bh = (h / 2).coerceAtLeast(1)
            val glow = ImageBitmap(bw, bh)
            CanvasDrawScope().draw(this, layoutDirection, Canvas(glow), Size(bw.toFloat(), bh.toFloat())) {
                drawGuideBackdrop(style, bw.toFloat(), bh.toFloat())
                drawRect(Color.Black.copy(alpha = GLOW_DIM)) // theme-check: ok: dims the glow toward black, as Home does
            }
            onDrawBehind { drawImage(glow, dstSize = IntSize(w, h)) }
        }
    }
)

/** The profile picker's background: the Apps-row glow in [color] (a profile's colour), fading between colours. */
@Composable
fun ProfileGlowBackground(color: Color, modifier: Modifier = Modifier) {
    Crossfade(targetState = color, animationSpec = tween(520), modifier = modifier, label = "profileGlow") { c -> // theme-check: ok: animation debug label
        Box(Modifier.fillMaxSize().dimGlow(c, lerp(c, Color.Black, 0.4f))) // theme-check: ok: darker shade of the profile colour
    }
}

/** The guide's "auto" backdrop key for these colours (as in 1.2.5 beta 8). */
private fun glowStyle(a: Color, b: Color): String {
    fun key(c: Color) = lerp(c, Color.Black, 0.25f).toArgb().toLong() and 0xFFFFFFFFL // theme-check: ok: the guide glow key, as Home does
    return "auto:${key(a)}:${key(b)}"
}
