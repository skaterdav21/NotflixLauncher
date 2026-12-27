package com.nuvio.tv.livetv.ui

import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.nuvio.tv.launcher.PipWindow
import com.nuvio.tv.mobile.LocalMobileBarRoom
import com.nuvio.tv.mobile.mobilePipFraction
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * The channel over the list of an upright phone goes where the finger pulls it, as a nuTube video or a film does
 * (NuTubeFullScreenDrag.kt): up for full screen, down to the small window at the bottom right.
 */
@Stable
internal class GuidePhoneDrag {
    /** 0 in its place, 1 where the small window sits. */
    var down by mutableFloatStateOf(0f)
    /** 0 at rest, 1 when letting go fills the screen. */
    var up by mutableFloatStateOf(0f)
    /** Where the small window sits, in the app's window. */
    var window: Rect = Rect.Zero
    val moving: Boolean get() = down > 0f

    /** Where the picture is now, from its own place. */
    fun place(own: Rect?): Rect? = when {
        own == null || (down == 0f && up == 0f) -> own
        down > 0f -> Rect(lerp(own.left, window.left, down), lerp(own.top, window.top, down), lerp(own.right, window.right, down), lerp(own.bottom, window.bottom, down))
        else -> Rect(own.left - own.width * GROW * up / 2, own.top - own.height * GROW * up / 2, own.right + own.width * GROW * up / 2, own.bottom + own.height * GROW * up / 2)
    }

    /** Let go with this speed (pixels a second, down is more than 0), it goes on to the window. */
    fun goesToWindow(speed: Float, fling: Float): Boolean = down > 0f && (speed > fling || (down > ENOUGH && speed > -fling))
}

@Composable
internal fun rememberGuidePhoneDrag(): GuidePhoneDrag {
    val drag = remember { GuidePhoneDrag() }
    if (!com.nuvio.tv.mobile.rememberIsPhoneDevice()) return drag
    val density = LocalDensity.current
    val screen = LocalWindowInfo.current.containerSize
    val edge = with(density) { NuvioTheme.spacing.xl.toPx() }
    val bar = with(density) { (LocalMobileBarRoom.current?.height ?: 0.dp).toPx() }
    val width = mobilePipFraction(PipWindow.size.fraction) * (screen.width - 2 * edge)
    val right = screen.width - edge
    val bottom = screen.height - maxOf(bar, WindowInsets.navigationBars.getBottom(density).toFloat()) - edge
    drag.window = Rect(right - width, bottom - width * 9f / 16f, right, bottom)
    return drag
}

/** On the picture's own place, which stays while the picture moves. [canShrink]: this can go on in the small window. */
@Composable
internal fun Modifier.guidePhoneDrag(drag: GuidePhoneDrag, canShrink: Boolean, onStart: () -> Unit, onFull: () -> Unit): Modifier {
    val shrinks by rememberUpdatedState(canShrink)
    val start by rememberUpdatedState(onStart)
    val full by rememberUpdatedState(onFull)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return pointerInput(drag) {
        val speed = VelocityTracker()
        var total = 0f
        var settling: Job? = null
        fun settle(to: Float, then: () -> Unit = {}) {
            drag.up = 0f
            settling = scope.launch {
                animate(drag.down, to) { value, _ -> drag.down = value.coerceIn(0f, 1f) }
                then()
            }
        }
        detectVerticalDragGestures(
            onDragStart = { total = 0f; speed.resetTracking(); settling?.cancel(); start() },
            onDragCancel = { settle(0f) },
            onDragEnd = {
                when {
                    drag.goesToWindow(speed.calculateVelocity().y, FLING.toPx()) -> settle(1f) { PipWindow.toCorner(context); LiveTvPip.start() }
                    drag.up >= 1f -> { settle(0f); full() }
                    else -> settle(0f)
                }
            },
            onVerticalDrag = { change, delta ->
                change.consume()
                speed.addPointerInputChange(change)
                total += delta
                drag.up = (-total / NEEDED.toPx()).coerceIn(0f, 1f)
                // From the middle of its place to the middle of the window.
                val room = (drag.window.center.y - size.height / 2f).coerceAtLeast(1f)
                drag.down = if (shrinks) (total / room).coerceIn(0f, 1f) else 0f
            },
        )
    }
}

private const val GROW = 0.08f
private const val ENOUGH = 0.3f
private val NEEDED = 72.dp
private val FLING = 700.dp
