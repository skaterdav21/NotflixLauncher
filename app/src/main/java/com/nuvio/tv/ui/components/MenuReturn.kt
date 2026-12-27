package com.nuvio.tv.ui.components

import androidx.compose.foundation.focusGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import com.nuvio.tv.LocalContentFocusRequester
import com.nuvio.tv.LocalSidebarExpanded
import com.nuvio.tv.ui.util.tryRequestFocus

/** The button, tab, tile or row the highlight is on, when it is one of the shared parts ([knownToMenu]). */
internal object PageHighlight {
    var on: FocusRequester? = null
}

/** On a shared part: [menuReturn] can send the highlight back to it. */
@Composable
internal fun Modifier.knownToMenu(): Modifier {
    val own = remember { FocusRequester() }
    return focusRequester(own).onFocusChanged {
        if (it.isFocused) PageHighlight.on = own else if (PageHighlight.on === own) PageHighlight.on = null
    }
}

private class LeftFrom {
    var spot: FocusRequester? = null
    var forMenu = false
}

/**
 * On a page's full-size container: closing the side menu puts the highlight back on what it was on when the menu
 * opened. Without it the menu has nowhere to send the highlight, and it lands on whatever is nearest.
 */
@Composable
internal fun Modifier.menuReturn(): Modifier {
    val content = LocalContentFocusRequester.current
    val menuOpen = LocalSidebarExpanded.current
    val left = remember { LeftFrom() }
    SideEffect { if (menuOpen) left.forMenu = true }
    return this
        .focusRequester(content)
        .focusProperties {
            onExit = { left.spot = PageHighlight.on }
            // Only the first time in after the menu: a page or menu closing sends the highlight where it wants.
            onEnter = {
                if (left.forMenu) left.spot?.tryRequestFocus()
                left.forMenu = false
            }
        }
        .focusGroup()
}
