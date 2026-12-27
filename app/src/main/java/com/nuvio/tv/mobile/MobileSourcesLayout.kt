package com.nuvio.tv.mobile

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The source list page: the title on the left and the sources on the right. On an upright phone, where that squeezed
 * the sources into a strip, the title goes on top and the sources get the full width.
 */
@Composable
internal fun MobileSourcesLayout(title: @Composable (Modifier) -> Unit, sources: @Composable (Modifier) -> Unit) {
    if (rememberIsMobileView()) {
        Column(Modifier.fillMaxSize()) {
            title(Modifier.fillMaxWidth().padding(top = 16.dp))
            sources(Modifier.weight(1f).fillMaxWidth())
        }
    } else {
        Row(Modifier.fillMaxSize()) {
            title(Modifier.weight(0.4f).fillMaxHeight())
            sources(Modifier.weight(0.6f).fillMaxHeight())
        }
    }
}

/** The room around the sources: [tv] on a TV, less on a phone, where the list needs it. */
@Composable
internal fun Modifier.mobileSourcesPadding(tv: Dp): Modifier = when {
    rememberIsMobileView() -> padding(start = 12.dp, top = 16.dp, end = 12.dp, bottom = 28.dp)
    rememberIsCompact() -> padding(top = 16.dp, end = 24.dp, bottom = 24.dp)
    else -> padding(top = tv, end = tv, bottom = tv)
}
