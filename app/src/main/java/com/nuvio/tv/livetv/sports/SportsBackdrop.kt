package com.nuvio.tv.livetv.sports

import com.nuvio.tv.mobile.behindStatusBar
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import com.nuvio.tv.ui.theme.NuvioPrimitives
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * The Sports pages' background: a two-colour glow (as on Home's Apps row, but at full strength) in the highlighted
 * game's two team colours; on Tables in the highlighted team's colour; with no game, in the theme's colours.
 * Each glow is painted once, off the main thread, into a quarter-size picture (full-screen gradients every frame
 * were ~100 ms a frame on the Onn); drawing only copies it, and a change cross-fades from the old picture to the new. The video window paints its rounded corners
 * from the same pictures ([drawAt]).
 */
@Stable
internal class SportsBackdropPainter {
    private var current by mutableStateOf<Pair<Color, Color>?>(null)
    private var previous by mutableStateOf<Pair<Color, Color>?>(null)
    private val fade = Animatable(1f)
    // Only touched on the main thread; pictures are painted elsewhere and put in here when done.
    private val pictures = LinkedHashMap<Pair<Color, Color>, ImageBitmap>()
    private var pictureSize = IntSize.Zero

    /**
     * Shows the glow in [style]'s two colours (left, right), fading from what was there. Its picture is painted
     * off the main thread first, so no frame waits on it, and nothing is redrawn until it's ready.
     */
    suspend fun show(style: Pair<Color, Color>) {
        if (style == current) return
        val size = pictureSize
        if (size != IntSize.Zero && style !in pictures) {
            val bmp = withContext(Dispatchers.Default) { paint(style, size) }
            if (size == pictureSize) keep(style, bmp)
        }
        if (current == null) { current = style; return }
        previous = current
        current = style
        fade.snapTo(0f)
        fade.animateTo(1f, tween(FADE_MS))
        previous = null
    }

    /** The background over a [w] x [h] area at this scope's origin (the whole screen): only copies pictures. */
    fun DrawScope.drawAt(w: Float, h: Float) {
        val size = IntSize(w.toInt().coerceAtLeast(1), h.toInt().coerceAtLeast(1))
        if (size != pictureSize) { pictures.clear(); pictureSize = size }
        drawRect(NuvioPrimitives.black, size = Size(w, h))
        val alpha = fade.value
        previous?.takeIf { alpha < 1f }?.let { drawImage(picture(it, size), dstSize = size) }
        current?.let { drawImage(picture(it, size), dstSize = size, alpha = if (previous != null) alpha else 1f) }
    }

    // Painted here only the first time, before the screen's size is known, or after it changes.
    private fun picture(style: Pair<Color, Color>, size: IntSize): ImageBitmap =
        pictures[style] ?: paint(style, size).also { keep(style, it) }

    private fun keep(style: Pair<Color, Color>, bmp: ImageBitmap) {
        pictures.remove(style)
        while (pictures.size >= MAX_PICTURES) pictures.remove(pictures.keys.first())
        pictures[style] = bmp
    }

    private companion object {
        const val FADE_MS = 450
        // The current and last glows, and a couple more for moving back and forth along a row.
        const val MAX_PICTURES = 4
        // A quarter of the screen each way: the glow has no edges, so it looks the same scaled up.
        const val SCALE = 4

        /** A [size] picture of the glow, at 1/[SCALE] size. Safe off the main thread (a picture of its own). */
        fun paint(style: Pair<Color, Color>, size: IntSize): ImageBitmap {
            val bw = (size.width / SCALE).coerceAtLeast(1)
            val bh = (size.height / SCALE).coerceAtLeast(1)
            return ImageBitmap(bw, bh).also { bmp ->
                CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bmp), Size(bw.toFloat(), bh.toFloat())) {
                    drawSportsGlow(style.first, style.second, bw.toFloat(), bh.toFloat())
                }
            }
        }
    }
}

/**
 * The glow for [colors] (left, right), or the theme's ([theme]) when null. A change waits until the highlight has
 * rested (scrolling along a row doesn't flash every game's colours on the way).
 */
@Composable
internal fun SportsBackdrop(painter: SportsBackdropPainter, colors: Pair<Color, Color>?, theme: Pair<Color, Color>) {
    val style = colors ?: theme
    LaunchedEffect(style) {
        delay(REST_MS)
        painter.show(style)
    }
    Box(Modifier.fillMaxSize().behindStatusBar().drawBehind { with(painter) { drawAt(size.width, size.height) } })
}

/**
 * A game's glow colours: its two teams' (left, right, as the cards show them). A team with no known colour takes
 * the theme's colour on its side; a game without two teams (a race, a card of fights) has none.
 */
internal fun gameGlowColors(ev: SportsEvent, theme: Pair<Color, Color>): Pair<Color, Color>? {
    val sport = SportsCatalog.league(ev.leagueId)?.sport ?: Sport.OTHER
    val sides = ev.ordered(sport)
    if (sides.size != 2) return null
    // teamColor's plain grey means it knows no colour for that team.
    fun colourOf(side: Side, fallback: Color) = teamColor(side.team).takeIf { it != NuvioPrimitives.neutral750 } ?: fallback
    return colourOf(sides[0], theme.first) to colourOf(sides[1], theme.second)
}

/** The team the Tables page has highlighted, for the background: its colour, or null. */
internal object SportsTableGlow {
    var color by mutableStateOf<Color?>(null)
}

/**
 * [a] glowing from the top left and [b] from the bottom right, over a near-black tinted with both: the team colours
 * show strongest at the edges and the middle (where the text is) stays dark.
 */
private fun DrawScope.drawSportsGlow(a: Color, b: Color, w: Float, h: Float) {
    val big = maxOf(w, h)
    drawRect(lerp(lerp(a, b, 0.5f), NuvioPrimitives.black, 0.88f), size = Size(w, h))
    fun glow(c: Color, x: Float, y: Float, r: Float, alpha: Float) = drawRect(
        Brush.radialGradient(
            0f to c.copy(alpha = alpha), 0.5f to c.copy(alpha = alpha * 0.4f), 1f to Color.Transparent,
            center = Offset(w * x, h * y), radius = big * r
        ),
        size = Size(w, h)
    )
    glow(a, 0f, 0f, 0.75f, GLOW_ALPHA)
    glow(b, 1f, 1f, 0.75f, GLOW_ALPHA)
    // The top a touch darker, under the tabs and the clock.
    drawRect(
        Brush.verticalGradient(0f to NuvioPrimitives.black.copy(alpha = 0.25f), 0.25f to Color.Transparent, endY = h),
        size = Size(w, h)
    )
}

private const val GLOW_ALPHA = 0.7f
private const val REST_MS = 250L
