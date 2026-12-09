@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package com.nuvio.tv.mobile

import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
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
 * consume the tap) runs the on-click action of the component under the finger. Drags and long presses are left alone.
 * Only in the mobile view.
 */
@Composable
fun Modifier.mobileSemanticTap(): Modifier {
    if (!rememberIsMobileView()) return this
    val view = LocalView.current
    var origin = Offset.Zero
    return this
        .onGloballyPositioned { origin = it.positionInRoot() }
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
                var tapped = false
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Final)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                    if (change.changedToUp()) {
                        tapped = !change.isConsumed &&
                            change.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis
                        break
                    }
                }
                if (tapped) runClickAt(view, down.position + origin)
            }
        }
}

private fun runClickAt(view: View, point: Offset) {
    val root = findRoot(view) ?: return
    val hit = clickableAt(root.semanticsOwner.rootSemanticsNode, point) ?: return
    hit.config[SemanticsActions.OnClick].action?.invoke()
}

private fun findRoot(view: View): ViewRootForTest? {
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

/** [mobileSemanticTap] under a name that reads as a hook in upstream files. */
@Composable
fun Modifier.mobileSemanticTapFork(): Modifier = mobileSemanticTap()
