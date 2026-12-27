package com.nuvio.tv.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * The purple-to-black diagonal gradient the sign-in screen uses behind the Nuvio logo, so the launcher
 * setup looks like the rest of first-run instead of a plain page.
 */
fun Modifier.brandGradientBackground(): Modifier = drawWithCache {
    val angleRadians = 122.0 * PI / 180.0
    val directionX = sin(angleRadians).toFloat()
    val directionY = (-cos(angleRadians)).toFloat()
    val halfLength = (abs(size.width * directionX) + abs(size.height * directionY)) / 2f
    val center = Offset(size.width / 2f, size.height / 2f)
    val start = Offset(center.x - directionX * halfLength, center.y - directionY * halfLength)
    val end = Offset(center.x + directionX * halfLength, center.y + directionY * halfLength)
    val brush = Brush.linearGradient(
        colorStops = arrayOf(
            // Notflix Launcher: a dark Notflix-red glow instead of the launcher's purple.
            0f to Color(0xFF3D0A0F),
            0.14f to Color(0xFF32080C),
            0.26f to Color(0xFF24060A),
            0.36f to Color(0xFF170407),
            0.48f to Color(0xFF0C0304),
            0.60f to Color(0xFF050202),
            0.70f to Color.Black,
            1f to Color.Black
        ),
        start = start,
        end = end
    )
    onDrawBehind { drawRect(brush = brush) }
}

/** The launcher's promo art behind the setup's first screen: near-black violet, lit purple top left and teal bottom right. */
fun Modifier.promoGlowBackground(): Modifier = drawWithCache {
    val purple = Brush.radialGradient(
        listOf(Color(0xFF4B2490), Color(0x804B2490), Color.Transparent), // theme-check: ok: the promo art's colours
        center = Offset(size.width * 0.12f, 0f), radius = size.width * 0.62f
    )
    val teal = Brush.radialGradient(
        listOf(Color(0xFF10303F), Color.Transparent), // theme-check: ok: the promo art's colours
        center = Offset(size.width, size.height), radius = size.width * 0.38f
    )
    onDrawBehind {
        drawRect(Color(0xFF0C0719)) // theme-check: ok: the promo art's colours
        drawRect(purple)
        drawRect(teal)
    }
}
