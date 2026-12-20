package com.nuvio.tv.core.launcher

import android.view.KeyEvent
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.flow.MutableSharedFlow

/**
 * After a TV wakes, Home can be on screen and resumed with nothing focused, so the remote does nothing until Home is
 * pressed again (reported on a TCL Google TV with its own launcher turned off). Android's window focus is a different
 * thing: the window has it, Compose has no focused item. [trackWakeFocus] records whether anything inside the launcher
 * has focus; [check] asks for a look shortly after a wake, a window regaining focus, or a first remote key.
 * `LauncherWakeFocusRescue` (LauncherHostCompose.kt) does the look and puts focus back on Home only when it is lost.
 */
object WakeFocusRescue {
    /** True while something inside the launcher's content holds focus. */
    @Volatile var anyFocused = true

    /** Delays (ms) to wait before looking; a newer request replaces one still waiting. */
    internal val checks = MutableSharedFlow<Long>(extraBufferCapacity = 8)

    /** Looks for lost focus [afterMs] from now. */
    fun check(afterMs: Long) {
        checks.tryEmit(afterMs)
    }

    /** A remote key reaching the launcher: the first D-pad or OK press looks too, in case the wake checks missed it. */
    fun onKey(event: KeyEvent) {
        if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount != 0) return
        when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER ->
                if (!anyFocused) check(KEY_CHECK_MS)
        }
    }

    /** [modifier] plus a note of whether anything inside it has focus. */
    fun trackWakeFocus(modifier: Modifier): Modifier = modifier.onFocusChanged { anyFocused = it.hasFocus }

    private const val KEY_CHECK_MS = 150L
    const val AFTER_SCREEN_ON_MS = 1_500L
    const val AFTER_WINDOW_FOCUS_MS = 700L
}
