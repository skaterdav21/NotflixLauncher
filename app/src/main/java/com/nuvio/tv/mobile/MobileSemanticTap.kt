@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package com.nuvio.tv.mobile

import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties

/**
 * Touch for the TV components (Button, Card, Surface, IconButton...) that only answer the remote.
 *
 * Put this on a window's root. A finger tap that nothing else handled (no `clickable`, no `mobileTap`; those
 * consume the tap) runs the on-click action of the component under the finger, and a press and hold runs its
 * long-click action (Hold OK on a TV). A finger that slides a little or is slow to lift is still a tap. Nothing is highlighted by touch ([noTouchHighlight]). Drags are left alone. On a phone, whichever way it is held; never on a TV.
 */
@Composable
fun Modifier.mobileSemanticTap(): Modifier {
    val phone = rememberIsPhoneDevice()
    MobileMode.phoneDevice = phone
    if (!rememberIsMobileView() && !phone) return this
    val view = LocalView.current
    val originHolder = remember { arrayOf(Offset.Zero) }
    return (if (phone) noTouchHighlight(view) else this)
        .onGloballyPositioned { originHolder[0] = it.positionInRoot() }
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
                val point = down.position + originHolder[0]
                MobileTouch.pressed(view, point)
                var moved = false
                var gone = false
                var up: Offset? = null
                suspend fun AwaitPointerEventScope.awaitRelease() {
                    while (true) {
                        val change = awaitPointerEvent(PointerEventPass.Final).changes.firstOrNull { it.id == down.id }
                        if (change == null || change.isConsumed) break // Something else has it: a scroll, or a `clickable`
                        val far = (change.position - down.position).getDistance()
                        if (far > viewConfiguration.touchSlop) moved = true
                        if (far > viewConfiguration.touchSlop * TAP_DRIFT) break
                        if (change.changedToUp()) {
                            up = change.position + originHolder[0]
                            return
                        }
                    }
                    gone = true
                }
                withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { awaitRelease() }
                val quick = up
                if (quick != null) {
                    if (!moved) runClickAt(view, point) else if (!down.isConsumed) runClickAt(view, point, quick)
                } else if (!gone && !down.isConsumed) { // Nothing else took the press (`clickable` and `mobileTap` have their own long press).
                    if (!moved && runLongClickAt(view, point)) return@awaitEachGesture
                    // Nothing to hold here: a slow press is still a tap, as on any Android button.
                    withTimeoutOrNull(SLOW_TAP_MS) { awaitRelease() }
                    up?.let { runClickAt(view, point, it) }
                }
            }
        }
}

/** How far a finger may slide and still be tapping, in touch slops (8dp each); further is a drag. */
private const val TAP_DRIFT = 3

/** How much longer than a press and hold a slow tap may take; longer is a thumb at rest. */
private const val SLOW_TAP_MS = 1_000L

/** Where the finger last went down, for a `mobileTap` that was given no long press of its own. */
internal object MobileTouch {
    private var view: java.lang.ref.WeakReference<View>? = null
    private var point = Offset.Zero

    fun pressed(view: View, point: Offset) {
        this.view = java.lang.ref.WeakReference(view)
        this.point = point
    }

    /** Clicks the TV component under the finger; false when there is none. For a page whose own tap covers them all. */
    fun tap(): Boolean = view?.get()?.let { runClickAt(it, point) } ?: false

    /** Runs the long-click action (Hold OK) of whatever TV component is under the finger; false when it has none. */
    fun longPress(): Boolean = view?.get()?.let { runLongClickAt(it, point) } ?: false
}

/** [upAt]: where a finger that slid came up, which has to be on the same component. */
private fun runClickAt(view: View, point: Offset, upAt: Offset = point): Boolean {
    val root = findRoot(view) ?: return false
    val top = root.semanticsOwner.rootSemanticsNode
    val hit = clickableAt(top, point) ?: nearestSmallAt(top, point) ?: return false
    if (upAt != point && !hit.touchBoundsInRoot.contains(upAt)) return false
    hit.config[SemanticsActions.OnClick].action?.invoke()
    return true
}

private fun runLongClickAt(view: View, point: Offset): Boolean {
    val root = findRoot(view) ?: return false
    return longClickAt(root.semanticsOwner.rootSemanticsNode, point)
}

/** The innermost component at [p] whose long-click action does something; false when there is none. */
private fun longClickAt(node: SemanticsNode, p: Offset): Boolean {
    if (!node.layoutInfo.isPlaced) return false
    for (child in node.children.asReversed()) if (longClickAt(child, p)) return true
    val config = node.config
    if (!node.boundsInRoot.contains(p) || !config.contains(SemanticsActions.OnLongClick) ||
        config.contains(SemanticsProperties.Disabled)
    ) return false
    return config[SemanticsActions.OnLongClick].action?.invoke() == true
}

internal fun findRoot(view: View): ViewRootForTest? {
    if (view is ViewRootForTest) return view
    if (view is ViewGroup) {
        for (i in 0 until view.childCount) findRoot(view.getChildAt(i))?.let { return it }
    }
    return null
}

private fun clickableAt(node: SemanticsNode, p: Offset): SemanticsNode? {
    if (!node.layoutInfo.isPlaced) return null
    for (child in node.children.asReversed()) clickableAt(child, p)?.let { return it }
    val config = node.config
    if (node.boundsInRoot.contains(p) &&
        config.contains(SemanticsActions.OnClick) &&
        !config.contains(SemanticsProperties.Disabled) &&
        config[SemanticsActions.OnClick].action != null
    ) return node
    return null
}

/**
 * A tap that just missed: the nearest component drawn smaller than a finger whose 48dp touch area has [p] in it, as
 * Compose does for its own `clickable`.
 */
private fun nearestSmallAt(top: SemanticsNode, p: Offset): SemanticsNode? {
    var best: SemanticsNode? = null
    var bestDistance = Float.MAX_VALUE
    fun look(node: SemanticsNode) {
        if (!node.layoutInfo.isPlaced) return
        node.children.forEach { look(it) }
        val config = node.config
        if (!config.contains(SemanticsActions.OnClick) || config.contains(SemanticsProperties.Disabled) ||
            config[SemanticsActions.OnClick].action == null || !node.touchBoundsInRoot.contains(p)
        ) return
        val drawn = node.boundsInRoot
        if (drawn.isEmpty) return // Scrolled out of sight
        val dx = p.x - p.x.coerceIn(drawn.left, drawn.right)
        val dy = p.y - p.y.coerceIn(drawn.top, drawn.bottom)
        val distance = dx * dx + dy * dy
        if (distance < bestDistance) {
            best = node
            bestDistance = distance
        }
    }
    look(top)
    return best
}

/** [mobileSemanticTap] under a name that reads as a hook in upstream files. */
@Composable
fun Modifier.mobileSemanticTapFork(): Modifier = mobileSemanticTap()
