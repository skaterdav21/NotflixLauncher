package com.nuvio.tv.ui.screens.settings

import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import kotlinx.coroutines.launch

/** How much of the list one press of Down scrolls once there is nothing further down to focus. */
private const val TRAILING_SCROLL_FRACTION = 0.6f

/**
 * Down on the last row you can select still scrolls the list, so notes below it (text only, nothing
 * to focus) can be read. Without this the remote stops at that row and the end of the page stays
 * cut off. Up brings the focused row back into view as usual.
 */
internal fun Modifier.scrollPastLastFocus(state: LazyListState): Modifier = composed {
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    onPreviewKeyEvent { event ->
        if (event.key != Key.DirectionDown) return@onPreviewKeyEvent false
        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        if (focusManager.moveFocus(FocusDirection.Down)) return@onPreviewKeyEvent true
        if (!state.canScrollForward) return@onPreviewKeyEvent false
        val step = state.layoutInfo.viewportSize.height * TRAILING_SCROLL_FRACTION
        scope.launch { state.animateScrollBy(step) }
        true
    }
}
