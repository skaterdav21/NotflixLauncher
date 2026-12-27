@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package com.nuvio.tv.mobile

import android.view.View
import androidx.compose.foundation.focusGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsOwner
import kotlin.math.abs
import kotlinx.coroutines.delay

/**
 * No highlight on a phone used by touch: nothing takes the focus, so nothing is drawn highlighted. A text box still
 * does, to be typed in, and a keyboard, remote or controller brings the highlight back until the next touch. A page
 * that takes the focus as a whole keeps it: nothing is drawn for that, and it is how the player hears Back.
 *
 * Part of [mobileSemanticTap], which every window has at its root. The root hears about a new focus before the thing
 * focused does, so a refused one is never seen (no flash, no onFocusChanged).
 */
@Composable
internal fun Modifier.noTouchHighlight(view: View): Modifier {
    val focusManager = LocalFocusManager.current
    val byTouch = LocalInputModeManager.current.inputMode == InputMode.Touch
    /** A text box or a whole page has the focus. */
    var typing by remember { mutableStateOf(false) }

    fun check(hasFocus: Boolean, touch: Boolean) {
        val allowed = !touch || !hasFocus || mayKeepFocus(view)
        typing = touch && hasFocus && allowed
        if (!allowed) focusManager.clearFocus(force = true)
    }

    val inputMode = LocalInputModeManager.current
    // A touch after keys: what they highlighted lets go.
    LaunchedEffect(byTouch) { if (byTouch && focusedBounds(view) != null) check(hasFocus = true, touch = true) }
    // The root isn't told when the focus moves on from a text box, so that is looked at while there is one.
    LaunchedEffect(typing, byTouch) {
        var last = focusedBounds(view)
        while (typing && byTouch) {
            delay(TYPING_CHECK_MS)
            val now = focusedBounds(view)
            if (now != last) check(hasFocus = now != null, touch = true)
            last = now
        }
    }
    // Both: out of touch mode Android gives a window that lets go of the focus the focus straight back.
    return onFocusEvent { check(it.hasFocus, inputMode.inputMode == InputMode.Touch && view.isInTouchMode) }.focusGroup()
}

/** Where the focused thing is in the window; null when nothing has the focus. */
private fun focusedBounds(view: View): Rect? {
    if (!view.hasFocus()) return null
    val r = android.graphics.Rect()
    view.getFocusedRect(r)
    if (r.left == Int.MIN_VALUE) return null
    return Rect(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat())
}

internal fun mayKeepFocus(view: View): Boolean {
    // A web page has text boxes of its own, and is no longer most of the window once the keyboard is up.
    if (view.findFocus() is android.webkit.WebView) return true
    val focused = focusedBounds(view) ?: return false
    if (focused.width >= view.width * PAGE_SHARE && focused.height >= view.height * PAGE_SHARE) return true
    val owner = findRoot(view)?.semanticsOwner ?: return false
    return owner.anyTextBox { box ->
        val at = box.layoutInfo.coordinates.positionInRoot()
        abs(at.x - focused.left) < SAME_PLACE_PX && abs(at.y - focused.top) < SAME_PLACE_PX &&
            abs(at.x + box.size.width - focused.right) < SAME_PLACE_PX && abs(at.y + box.size.height - focused.bottom) < SAME_PLACE_PX
    }
}

private fun SemanticsOwner.anyTextBox(match: (SemanticsNode) -> Boolean): Boolean {
    fun look(node: SemanticsNode): Boolean =
        (node.config.contains(SemanticsActions.SetText) && node.layoutInfo.isAttached && match(node)) || node.children.any(::look)
    return look(unmergedRootSemanticsNode)
}

/** Something this much of the window, both ways, is a page and not a button. */
private const val PAGE_SHARE = 0.75f
private const val SAME_PLACE_PX = 2f
private const val TYPING_CHECK_MS = 120L
