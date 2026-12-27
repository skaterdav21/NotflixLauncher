package com.nuvio.tv.ui.components

import android.view.KeyEvent
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.key
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.launch

/**
 * A long list in a dialog with buttons under it (Clear / Save): ▶ on any row goes straight to the buttons, and
 * ◀ (on a row, or on the leftmost button) goes back to the top of the list, so nobody has to scroll down a
 * long list to save or back up it to start over (owner, Dec 20).
 *
 * Put [item] on every row (with `first = index == 0`), [actions] on the button ▶ should land on, and
 * [leftmostAction] on the leftmost button.
 */
@Stable
class LongListJumps internal constructor(
    /** The list's state: give it to the LazyColumn (`state = jumps.state`) when it has none of its own. */
    val state: LazyListState,
    private val scope: CoroutineScope,
    /** The buttons sit above the list and take focus only once it's back at the top (Collections' Done). */
    private val actionsAtTop: Boolean
) {
    private val top = FocusRequester()
    private val toActions = FocusRequester()

    fun toTop() {
        scope.launch {
            state.scrollToItem(0)
            awaitFrame() // the first row is laid out before it takes focus
            runCatching { top.requestFocus() }
        }
    }

    private fun toButtons() {
        if (!actionsAtTop) { runCatching { toActions.requestFocus() }; return }
        scope.launch {
            state.scrollToItem(0)
            awaitFrame()
            runCatching { toActions.requestFocus() }
        }
    }

    fun item(first: Boolean): Modifier = (if (first) Modifier.focusRequester(top) else Modifier)
        .onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (e.key.nativeKeyCode) {
                KeyEvent.KEYCODE_DPAD_RIGHT -> { toButtons(); true }
                KeyEvent.KEYCODE_DPAD_LEFT -> { toTop(); true }
                else -> false
            }
        }

    fun actions(): Modifier = Modifier.focusRequester(toActions)

    fun leftmostAction(): Modifier = Modifier.onPreviewKeyEvent { e ->
        if (e.type == KeyEventType.KeyDown && e.key.nativeKeyCode == KeyEvent.KEYCODE_DPAD_LEFT) { toTop(); true } else false
    }
}

/** For a list with no state of its own yet: pass [LongListJumps.state] to its LazyColumn. */
@Composable
fun rememberLongListJumps(): LongListJumps = rememberLongListJumps(androidx.compose.foundation.lazy.rememberLazyListState())

@Composable
fun rememberLongListJumps(list: LazyListState, actionsAtTop: Boolean = false): LongListJumps {
    val scope = rememberCoroutineScope()
    return remember(list, scope, actionsAtTop) { LongListJumps(list, scope, actionsAtTop) }
}
