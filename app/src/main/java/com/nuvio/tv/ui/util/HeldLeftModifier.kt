package com.nuvio.tv.ui.util

import androidx.compose.foundation.focusGroup
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager

/**
 * Left held down stops at the first item in here instead of running on into the side menu; a fresh press goes on.
 * With [pane], it stops at this part of the page's own edge too, short of whatever is beside it (a channel list).
 */
internal fun Modifier.stopHeldLeft(pane: Boolean = false): Modifier = composed {
    val focusManager = LocalFocusManager.current
    val rtl = isRtlLayout()
    val key = if (rtl) Key.DirectionRight else Key.DirectionLeft
    val direction = if (rtl) FocusDirection.Right else FocusDirection.Left
    val moving = remember { booleanArrayOf(false) }
    val keys = Modifier.onKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown || event.key != key || event.nativeKeyEvent.repeatCount == 0) return@onKeyEvent false
        moving[0] = true
        try {
            focusManager.moveFocus(direction)
        } finally {
            moving[0] = false
        }
        true
    }
    if (pane) keys.focusProperties { onExit = { if (moving[0]) cancelFocusChange() } }.focusGroup() else keys
}
