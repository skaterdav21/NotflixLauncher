package com.nuvio.tv.mobile

import android.os.SystemClock
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalHapticFeedback
import com.nuvio.tv.ui.util.spokenMore

/**
 * A finger pressed and held on a card whose menu only answered the remote's OK key: the same menu, with the phone's
 * short buzz. It looks at the touch before the card does, so letting go afterwards doesn't also open the card; a
 * swipe or a quick tap goes on to the card as before. A finger that stops a moving list, or rests between two
 * swipes, is not a hold: see [stopsAMovingList] and [HOLD_MS]. Both ways up; nothing without an [action]. TalkBack gets the
 * menu as a named action, on a TV too.
 */
@Composable
fun Modifier.mobileHold(action: (() -> Unit)?): Modifier {
    if (action == null) return this
    if (!rememberIsPhoneDevice()) return spokenMore(action)
    val latest by rememberUpdatedState(action)
    val haptics = LocalHapticFeedback.current
    val moved = remember { HoldMoved() }
    return spokenMore(action).onGloballyPositioned { moved.placed(it.positionInRoot(), SystemClock.uptimeMillis()) }.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (stopsAMovingList(moved.at, down.uptimeMillis)) return@awaitEachGesture
            val movedBefore = moved.at
            val let = withTimeoutOrNull(maxOf(viewConfiguration.longPressTimeoutMillis, HOLD_MS)) {
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed || (change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                }
            }
            if (let != null || moved.at != movedBefore) return@awaitEachGesture
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            latest()
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                event.changes.forEach { it.consume() }
            } while (event.changes.any { it.pressed })
        }
    }
}

/** When a card last moved on the screen (its list scrolling), in uptime; 0 while it hasn't. */
internal class HoldMoved {
    var at = 0L
        private set
    private var last: Offset? = null

    fun placed(position: Offset, nowMs: Long) {
        if (last != null && last != position) at = nowMs
        last = position
    }
}

/** The finger came down on a list that was still scrolling, or had only just stopped: it is there to stop or go on scrolling. */
internal fun stopsAMovingList(movedAtMs: Long, downAtMs: Long): Boolean = movedAtMs != 0L && downAtMs - movedAtMs < SETTLED_MS

/** How long a finger rests on a card before its menu opens: longer than Android's own, which is also about how long one rests between two swipes. */
internal const val HOLD_MS = 650L
private const val SETTLED_MS = 350L
