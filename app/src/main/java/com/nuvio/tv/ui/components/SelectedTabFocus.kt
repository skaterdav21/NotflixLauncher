package com.nuvio.tv.ui.components

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import com.nuvio.tv.ui.util.tryRequestFocus

/** The tab of the [TabLine] around it that is selected attaches itself here (every shared tab does, by [selectedTabFocus]). */
internal val LocalSelectedTab = compositionLocalOf<FocusRequester?> { null }

/**
 * A page's line of tabs, with its round buttons if they stand on the same line. Up or Down into it lands on the tab
 * you are on, never on whichever button happens to be nearest. Left and Right inside it are as always.
 * [selectedTab]: a page's own handle on the selected tab, for putting the highlight there itself.
 */
@Composable
internal fun TabLine(
    modifier: Modifier = Modifier,
    selectedTab: FocusRequester = remember { FocusRequester() },
    content: @Composable () -> Unit,
) {
    Box(
        modifier
            .focusProperties {
                onEnter = {
                    if (requestedFocusDirection == FocusDirection.Up || requestedFocusDirection == FocusDirection.Down) selectedTab.tryRequestFocus()
                }
            }
            .focusGroup(),
        propagateMinConstraints = true,
    ) { CompositionLocalProvider(LocalSelectedTab provides selectedTab, content = content) }
}

/** On a shared tab: the selected one is where its [TabLine] sends the highlight. */
@Composable
internal fun Modifier.selectedTabFocus(selected: Boolean): Modifier {
    val line = LocalSelectedTab.current
    return if (selected && line != null) focusRequester(line) else this
}
