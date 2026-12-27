package com.nuvio.tv.mobile

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

/** Off by this much of its size, the window closes; a throw counts for this many seconds of its speed. */
private const val CLOSES = 0.4f
private const val THROW = 0.15f
private const val CLOSE_MS = 160

/** The picture-in-picture window's width on a phone: a TV's share of an upright phone left no room for its buttons. */
@Composable
internal fun mobilePipFraction(tv: Float): Float = when {
    rememberIsMobileView() -> (tv + 0.2f).coerceAtMost(0.7f)
    rememberIsCompact() -> tv.coerceAtLeast(0.34f)
    else -> tv
}

/**
 * A finger drags the window: it follows, and goes to the nearest of its places when let go. Pulled or thrown off the
 * bottom from anywhere, or off the side it already sits at ([column] and [row] 0 to 2), it closes, as in the YouTube app.
 * [below]: how far under the window its lowest place is, in pixels. Off while not [enabled].
 */
@Composable
internal fun Modifier.mobilePipDrag(column: Int, row: Int, below: () -> Int = { 0 }, enabled: Boolean = true, close: () -> Unit, move: (dx: Int, dy: Int) -> Unit): Modifier {
    if (!rememberIsPhoneDevice() || !enabled) return this
    val lower = rememberUpdatedState(below)
    val latest = rememberUpdatedState(move)
    val closing = rememberUpdatedState(close)
    val place = rememberUpdatedState(column to row)
    val scope = rememberCoroutineScope()
    val pulled = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    // How far off the screen it is being thrown, 0 to 1.
    fun off(at: Offset, size: IntSize): Float {
        if (size.width == 0) return 0f
        val c = place.value.first
        val side = if (c == 0) -at.x else if (c == 2) at.x else 0f
        return maxOf(side / size.width, (at.y - lower.value()) / size.height).coerceIn(0f, 1f)
    }
    return pointerInput(Unit) {
        fun steps(far: Float, window: Int): Int = if (abs(far) < window * 0.2f) 0 else sign(far).toInt() * if (abs(far) > window * 0.8f) 2 else 1
        var total = Offset.Zero
        val speed = VelocityTracker()
        detectDragGestures(
            onDragStart = { total = Offset.Zero; speed.resetTracking() },
            onDragCancel = { scope.launch { pulled.animateTo(Offset.Zero) } },
            onDragEnd = {
                // Where a throw would carry it, not just where the finger let go.
                val thrown = speed.calculateVelocity().let { total + Offset(it.x, it.y) * THROW }
                if (off(total, size) > CLOSES || (off(thrown, size) > CLOSES && off(total, size) > 0f)) {
                    val down = total.y - lower.value() > 0f && total.y >= abs(total.x)
                    scope.launch {
                        // Out of sight first, the way it was going.
                        val gone = if (down) Offset(pulled.value.x, lower.value() + size.height * 1.5f) else Offset(sign(total.x) * size.width * 1.5f, pulled.value.y)
                        pulled.animateTo(gone, tween(CLOSE_MS))
                        closing.value()
                        pulled.snapTo(Offset.Zero)
                    }
                } else {
                    val dx = steps(total.x, size.width)
                    val dy = steps(total.y, size.height)
                    repeat(maxOf(abs(dx), abs(dy))) { latest.value(if (it < abs(dx)) dx.sign else 0, if (it < abs(dy)) dy.sign else 0) }
                    scope.launch { pulled.animateTo(Offset.Zero) }
                }
            },
        ) { change, amount ->
            change.consume()
            total += amount
            speed.addPosition(change.uptimeMillis, total)
            scope.launch { pulled.snapTo(total) }
        }
    }.graphicsLayer {
        translationX = pulled.value.x
        translationY = pulled.value.y
        alpha = 1f - off(pulled.value, IntSize(size.width.toInt(), size.height.toInt())) * 0.8f
    }
}
