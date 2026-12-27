package com.nuvio.tv.mobile

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

/** What a finger does with a row of a list, from its handle ([mobileRowDrag]). */
internal class MobileRowDrag(
    /** The row whose handle lies under this point of the list, when it can move. */
    val handleAt: (Offset) -> String?,
    val onGrab: (String) -> Unit,
    /** The finger went this far down (or up, below zero). */
    val onPull: (String, Float) -> Unit,
    /** Scrolls the list; returns how far it went. */
    val scrollBy: (Float) -> Float,
    val onDrop: (String) -> Unit,
)

/** Where a row tells its list its handle is ([rowDragHandle]). */
internal val LocalRowDragHandle = compositionLocalOf<((LayoutCoordinates) -> Unit)?> { null }

/** On the lines at a row's end that pick it up: a finger drags the row by them. A tap still picks it up, as OK does on a TV. */
@Composable
internal fun Modifier.rowDragHandle(): Modifier {
    if (!rememberIsPhoneDevice()) return this
    val report = LocalRowDragHandle.current ?: return this
    return onGloballyPositioned(report)
}

/** How close to the list's top or bottom a carried row scrolls it, and how fast at the very edge, in a frame. */
private val EDGE = 88.dp
private val EDGE_SPEED = 12.dp

/**
 * On the list, over its scrolling: a finger that starts on a row's handle carries that row, whatever the list does
 * under it. Watched from here, not from the handle, because the handle moves along and is drawn anew once picked up.
 */
@Composable
internal fun Modifier.mobileRowDrag(drag: MobileRowDrag): Modifier {
    if (!rememberIsPhoneDevice()) return this
    val now by rememberUpdatedState(drag)
    val scope = rememberCoroutineScope()
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val row = now.handleAt(down.position) ?: return@awaitEachGesture
            var pulled = 0f
            var y = down.position.y
            var carrying = false
            var edge: Job? = null
            try {
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) {
                        if (carrying) change.consume() // Not also a tap on the handle, which would drop it again
                        break
                    }
                    val moved = change.positionChange().y
                    y = change.position.y
                    pulled += moved
                    if (!carrying) {
                        if (abs(pulled) < viewConfiguration.touchSlop) continue
                        carrying = true
                        now.onGrab(row)
                        edge = scope.launch {
                            while (isActive) {
                                withFrameNanos { }
                                val room = EDGE.toPx()
                                val into = if (y < room) (y - room) / room else ((y - (size.height - room)) / room).coerceAtLeast(0f)
                                if (into != 0f) now.onPull(row, now.scrollBy(into.coerceIn(-1f, 1f) * EDGE_SPEED.toPx()))
                            }
                        }
                        now.onPull(row, pulled)
                    } else {
                        now.onPull(row, moved)
                    }
                    change.consume()
                }
            } finally {
                edge?.cancel()
                if (carrying) now.onDrop(row)
            }
        }
    }
}
