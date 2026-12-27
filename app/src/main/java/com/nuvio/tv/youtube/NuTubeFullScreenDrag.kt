package com.nuvio.tv.youtube

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import com.nuvio.tv.launcher.PipWindow
import com.nuvio.tv.mobile.LocalMobileBarRoom
import com.nuvio.tv.mobile.mobilePipFraction
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** How far an upright video has been pulled down to the small window: 0 in its place, 1 where the window sits. */
object NuTubeShrink {
    var amount by mutableFloatStateOf(0f)
        internal set

    /** Back on the video, while a player that can do something with it is on screen; true when it did. */
    internal var onBack: (() -> Boolean)? = null
}

/** Black behind the video; gone while it is pulled away, so no black hole stays behind. */
fun Modifier.nuTubeBackdrop(): Modifier = drawBehind { if (NuTubeShrink.amount == 0f) drawRect(Color.Black) } // theme-check: ok: behind a video

/**
 * Phone, as in the YouTube app. On an upright nuTube video: drag up for full screen, or down to send it to the small
 * window at the bottom right ([onSmall], only when [canShrink]); it follows the finger there and springs back if it's
 * let go too soon ([onReady] as such a drag starts). On a full-screen one: drag down to leave full screen. Works with the finger resting on the video
 * first ([onDrag] ends what the resting did). Back does the same as the drag down. Goes after the player's tap handling, so a drag is seen before a hold.
 */
@Composable
fun Modifier.nuTubeFullScreenDrag(enabled: Boolean, upright: Boolean, canShrink: () -> Boolean, onDrag: () -> Unit, onReady: () -> Unit = {}, onSmall: () -> Unit): Modifier {
    DisposableEffect(Unit) { onDispose { NuTubeShrink.amount = 0f } }
    if (!enabled) return this
    val uprightNow = rememberUpdatedState(upright)
    val shrinks by rememberUpdatedState(canShrink)
    val dragged by rememberUpdatedState(onDrag)
    val small by rememberUpdatedState(onSmall)
    val readying by rememberUpdatedState(onReady)
    val scope = rememberCoroutineScope()
    val shift = remember { Animatable(0f) } // 0 at rest, 1 when letting go switches
    val density = LocalDensity.current
    val edge = with(density) { NuvioTheme.spacing.xl.toPx() }
    // The window's width is a share of the page inside its margins: the video ends exactly as wide.
    val wide = LocalWindowInfo.current.containerSize.width.toFloat().coerceAtLeast(1f)
    val fraction = mobilePipFraction(PipWindow.size.fraction) * (wide - 2 * edge) / wide
    val bar = with(density) { (LocalMobileBarRoom.current?.height ?: 0.dp).toPx() }
    // The page under the status bar, down to where the window's room ends.
    val page = LocalWindowInfo.current.containerSize.height - WindowInsets.statusBars.getTop(density) -
        maxOf(bar, WindowInsets.navigationBars.getBottom(density).toFloat()) - edge
    /** From the middle of the video in its place to the middle of the window. */
    val room by rememberUpdatedState { height: Float -> (page - fraction * height / 2 - height / 2).coerceAtLeast(1f) }
    DisposableEffect(Unit) {
        val back = {
            when {
                !uprightNow.value -> { NuTubeUpright.toggleFullScreen(false); true }
                NuTubeShrink.amount > 0f -> true // on its way there
                !shrinks() -> false
                else -> {
                    readying()
                    dragged()
                    scope.launch {
                        animate(0f, 1f) { value, _ -> NuTubeShrink.amount = value.coerceIn(0f, 1f) }
                        small()
                    }
                    true
                }
            }
        }
        NuTubeShrink.onBack = back
        // The next video's player can be there before this one goes.
        onDispose { if (NuTubeShrink.onBack === back) NuTubeShrink.onBack = null }
    }
    return this
        // Before the layer, so the finger is read on the screen and not on the moving video.
        .pointerInput(Unit) {
            val needed = NEEDED.toPx()
            val screenEdge = SCREEN_EDGE.toPx()
            var total = 0f
            var fromEdge = false
            var mayShrink = false
            var settling: Job? = null
            val speed = VelocityTracker()
            fun progress() = ((if (uprightNow.value) -total else total) / needed).coerceIn(0f, 1f)
            fun settle(to: Float, then: () -> Unit = {}) {
                settling = scope.launch {
                    animate(NuTubeShrink.amount, to) { value, _ -> NuTubeShrink.amount = value.coerceIn(0f, 1f) }
                    then()
                }
            }
            fun rest() { total = 0f; scope.launch { shift.animateTo(0f) }; if (NuTubeShrink.amount > 0f) settle(0f) }
            detectVerticalDragGestures(
                // Sideways, a drag from the top or bottom edge is Android's own (it brings back the status bar).
                onDragStart = { at ->
                    total = 0f
                    speed.resetTracking()
                    settling?.cancel()
                    fromEdge = !uprightNow.value && (at.y < screenEdge || at.y > size.height - screenEdge)
                    mayShrink = uprightNow.value && shrinks()
                    if (mayShrink) readying()
                    dragged()
                },
                onDragEnd = {
                    val down = speed.calculateVelocity().y
                    when {
                        NuTubeShrink.amount > 0f && (down > FLING.toPx() || (NuTubeShrink.amount > ENOUGH && down > -FLING.toPx())) -> {
                            total = 0f
                            settle(1f) { small() }
                        }
                        else -> {
                            if (!fromEdge && progress() >= 1f) NuTubeUpright.toggleFullScreen(uprightNow.value)
                            rest()
                        }
                    }
                },
                onDragCancel = { rest() },
                onVerticalDrag = { change, delta ->
                    if (!fromEdge) {
                        change.consume()
                        speed.addPointerInputChange(change)
                        total += delta
                        if (mayShrink) NuTubeShrink.amount = (total / room(size.height.toFloat())).coerceIn(0f, 1f)
                        scope.launch { shift.snapTo(progress()) }
                    }
                }
            )
        }
        .graphicsLayer {
            val p = NuTubeShrink.amount
            if (p > 0f) {
                scaleX = 1f - (1f - fraction) * p
                scaleY = scaleX
                translationX = p * (size.width / 2 - edge - fraction * size.width / 2)
                translationY = p * room(size.height)
            } else {
                val grow = if (uprightNow.value) SCALE_BY else -SCALE_BY
                scaleX = 1f + grow * shift.value
                scaleY = scaleX
            }
        }
}

private const val SCALE_BY = 0.08f
private val NEEDED = 72.dp
private val SCREEN_EDGE = 32.dp
/** Pulled this far, the video goes on to the window by itself; a quick flick does it from anywhere. */
private const val ENOUGH = 0.3f
private val FLING = 700.dp
