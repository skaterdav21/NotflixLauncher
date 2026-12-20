package com.nuvio.tv.livetv.sports

import com.nuvio.tv.ui.theme.NuvioPrimitives

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.DrawScope

/**
 * The team-colour wash a game page draws over the top of the page ([TeamColourWash]): where it is and its two
 * colours. The video window paints its rounded corners from what's behind them, and needs the wash too, or the
 * corners show the plain page colour on a game page.
 */
internal object SportsPageWash {
    var colors by mutableStateOf<Pair<Color, Color>?>(null)
    var bounds by mutableStateOf<Rect?>(null)
}

/** The wash in [size] at [topLeft]: [a] on the left, [b] on the right, fading out downwards. */
internal fun DrawScope.drawTeamWash(a: Color, b: Color, topLeft: Offset, size: Size) {
    val area = Rect(topLeft, size)
    drawContext.canvas.saveLayer(area, Paint())
    drawRect(
        Brush.horizontalGradient(
            0f to a.copy(alpha = 0.78f), 0.38f to a.copy(alpha = 0.30f),
            0.62f to b.copy(alpha = 0.30f), 1f to b.copy(alpha = 0.78f),
            startX = area.left, endX = area.right
        ),
        topLeft, size
    )
    drawRect(
        Brush.verticalGradient(
            0f to NuvioPrimitives.black, 0.45f to NuvioPrimitives.black.copy(alpha = 0.7f), 1f to Color.Transparent,
            startY = area.top, endY = area.bottom
        ),
        topLeft, size, blendMode = BlendMode.DstIn
    )
    drawContext.canvas.restore()
}
