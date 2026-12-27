package com.nuvio.tv.mobile

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * Which of Home's titles the hero shows on a phone or tablet, and how far a finger has turned it. The titles go round,
 * so [position] just keeps counting; [index] is the title it stands for.
 */
@Stable
internal class MobileHeroTurn {
    /** How many titles there are to go through. */
    var count by mutableIntStateOf(0)

    /** A finger is turning it: it doesn't move on by itself. */
    var held by mutableStateOf(false)
        internal set

    private val turned = Animatable(0f)
    val position: Float get() = turned.value
    val page: Int get() = position.roundToInt()
    val index: Int get() = indexOf(page)

    fun indexOf(page: Int): Int = if (count > 0) Math.floorMod(page, count) else 0

    suspend fun dragTo(position: Float) = turned.snapTo(position)

    suspend fun settleOn(page: Int) { turned.animateTo(page.toFloat(), tween(TURN_MS)) }

    suspend fun step(forward: Boolean) = settleOn(page + if (forward) 1 else -1)

    /** The page a drag that began on [from] ends on: a short or slow one goes back. */
    fun pageAfterDrag(from: Int, velocityPagesPerSecond: Float): Int {
        val moved = position - from
        val far = abs(moved) > FAR_ENOUGH
        val flung = abs(velocityPagesPerSecond) > FAST_ENOUGH && moved * velocityPagesPerSecond > 0f
        return if (far || flung) from + if (moved > 0f) 1 else -1 else from
    }

    private companion object {
        const val TURN_MS = 350
        const val FAR_ENOUGH = 0.16f
        const val FAST_ENOUGH = 0.8f
    }
}

/**
 * A finger dragging Home's hero sideways turns it to the next title as it moves. An up or down drag is left to the
 * page, and so is anything below [bottomPx], where the rows start.
 */
@Composable
internal fun Modifier.mobileHeroDrag(turn: MobileHeroTurn, enabled: Boolean, bottomPx: () -> Float): Modifier {
    if (!enabled) return this
    val bottom by rememberUpdatedState(bottomPx)
    val scope = rememberCoroutineScope()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    return pointerInput(turn, rtl) {
        awaitEachGesture {
            // Before the page and the button under the finger: they get what isn't a sideways drag.
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (turn.count < 2 || down.position.y >= bottom()) return@awaitEachGesture
            val from = turn.page
            val start = turn.position
            val along = (if (rtl) 1f else -1f) / size.width.coerceAtLeast(1)
            val speed = VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) }
            try {
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                    val moved = change.position - down.position
                    // Used already: Android took the touch for its own Back swipe.
                    if (!change.pressed || change.isConsumed) break
                    speed.addPosition(change.uptimeMillis, change.position)
                    if (!turn.held) {
                        if (moved.getDistance() < viewConfiguration.touchSlop) continue
                        if (abs(moved.x) <= abs(moved.y)) return@awaitEachGesture
                        turn.held = true
                    }
                    change.consume()
                    val to = (start + moved.x * along).coerceIn(from - 1f, from + 1f)
                    scope.launch { turn.dragTo(to) }
                }
            } finally {
                if (turn.held) {
                    turn.held = false
                    val page = speed.calculateVelocity().x * along
                    scope.launch { turn.settleOn(turn.pageAfterDrag(from, page)) }
                }
            }
        }
    }
}

