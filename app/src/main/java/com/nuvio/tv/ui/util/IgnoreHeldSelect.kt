package com.nuvio.tv.ui.util

import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import com.nuvio.tv.ui.screens.home.isSelectKey

/** On a page opened by holding OK: the press still held down does nothing here, only a fresh one counts. */
fun Modifier.ignoreHeldSelect(): Modifier = composed {
    var pressedHere by remember { mutableStateOf(false) }
    onPreviewKeyEvent { event ->
        val native = event.nativeKeyEvent
        if (!event.key.isSelectKey()) return@onPreviewKeyEvent false
        if (native.action == KeyEvent.ACTION_DOWN && native.repeatCount == 0) pressedHere = true
        !pressedHere
    }
}
