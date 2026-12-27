package com.nuvio.tv.ui.util

import android.view.KeyEvent
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController

/**
 * For every text box: once the on-screen keyboard is closed, the arrows leave the box and OK opens the keyboard again.
 *
 * Compose does this by itself only for a remote that says it is one. The same keys from a remote that calls itself a
 * keyboard, a phone's remote app or the emulator's D-pad stayed in the box: no way out, and no way to type again.
 * Keys the on-screen keyboard makes itself (its own cursor arrows) are left to the box.
 *
 * Put it last on the box's modifier, so what the page does with a key comes first.
 */
fun Modifier.textBoxKeys(): Modifier = composed {
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    onPreviewKeyEvent { event ->
        val fromKeyboard = event.nativeKeyEvent.flags and KeyEvent.FLAG_SOFT_KEYBOARD != 0
        if (event.type != KeyEventType.KeyDown || fromKeyboard) return@onPreviewKeyEvent false
        when (event.key) {
            Key.DirectionUp -> focusManager.moveFocus(FocusDirection.Up)
            Key.DirectionDown -> focusManager.moveFocus(FocusDirection.Down)
            Key.DirectionLeft -> focusManager.moveFocus(FocusDirection.Left)
            Key.DirectionRight -> focusManager.moveFocus(FocusDirection.Right)
            Key.DirectionCenter -> {
                keyboard?.show()
                true
            }
            else -> false
        }
    }
}
