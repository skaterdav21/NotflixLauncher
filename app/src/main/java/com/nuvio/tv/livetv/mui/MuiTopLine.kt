package com.nuvio.tv.livetv.mui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.nuvio.tv.mobile.MobileTopLine
import com.nuvio.tv.mobile.mobileRowScroll
import com.nuvio.tv.mobile.rememberIsMobileView
import com.nuvio.tv.ui.components.TabLine

/** The top bar of a page inside [muiPageFrame]: [tabs] at the start and [buttons] at the end; an upright phone's own line there. */
@Composable
internal fun MuiTopLine(tabs: @Composable () -> Unit, buttons: @Composable () -> Unit) {
    TabLine { if (rememberIsMobileView()) MobileTopLine(Modifier.height(MuiTopBarRowHeight), buttons = buttons, tabs = tabs)
    else Row(
        Modifier.muiTopBarRow().mobileRowScroll(),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MuiTopBarGap),
    ) {
        tabs()
        Spacer(Modifier.weight(1f))
        buttons()
    } }
}
