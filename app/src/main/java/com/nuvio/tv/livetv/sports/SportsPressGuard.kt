package com.nuvio.tv.livetv.sports

import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type

/**
 * Swallows the rest of a press that began before this part of the screen appeared: a held OK
 * that opened a pop-up or a game page can't also press what gets the highlight there when it
 * repeats or is let go. Presses that start here go through. A new [key] starts over.
 */
internal fun Modifier.swallowPressFromBefore(key: Any? = Unit): Modifier = composed {
    val sawKeyDown = remember(key) { booleanArrayOf(false) }
    onPreviewKeyEvent { e ->
        when (e.type) {
            KeyEventType.KeyDown -> if (!sawKeyDown[0] && e.nativeKeyEvent.repeatCount > 0) true else { sawKeyDown[0] = true; false }
            KeyEventType.KeyUp -> !sawKeyDown[0]
            else -> false
        }
    }
}
