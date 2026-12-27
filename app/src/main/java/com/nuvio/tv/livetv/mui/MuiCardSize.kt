package com.nuvio.tv.livetv.mui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.DpSize
import com.nuvio.tv.livetv.ui.rememberHomeWideCardSize

/**
 * Home's wide card as it looks on the TV. The redesigned pages are laid out on a wider page than Home and scaled to fit
 * ([MuiScale]), which would draw the same number of dp smaller, so it is turned into this page's dp.
 */
@Composable
internal fun rememberMuiWideCardSize(): DpSize =
    rememberHomeWideCardSize() * (LocalContext.current.resources.displayMetrics.density / LocalDensity.current.density)
