package com.nuvio.tv.livetv.mui

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nuvio.tv.mobile.MobileTopLine

/*
 * The redesigned Sports page on a phone held upright: the same page, with what sits side by side on a TV put one
 * under the other. Its pages ask `rememberIsMobileView()`; the parts only an upright phone draws are here.
 */

/** The space at the left and right edge of the Sports pages on an upright phone. */
internal val UPRIGHT_EDGE = 16.dp

/** The top bar on an upright phone: the tabs, which a finger slides, and the page's buttons at the end. */
@Composable
internal fun MuiSportsUprightBar(buttons: @Composable () -> Unit, tabs: @Composable () -> Unit) =
    MobileTopLine(Modifier.height(MuiTopBarRowHeight).padding(end = UPRIGHT_EDGE), buttons = buttons, tabs = tabs)
