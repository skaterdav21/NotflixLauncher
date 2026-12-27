package com.nuvio.tv.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver

/*
 * A theme's card and edge colours can be see-through already (Glass: white at 9%). `copy(alpha = 0.6f)` on one of them
 * makes it stronger, not fainter: nearly white. Use these; scripts/gen_theme_surfaces.py --check looks for the other.
 */

/** This colour at [part] of the strength it has. The same as `copy(alpha = part)` for a solid colour. */
fun Color.faded(part: Float): Color = copy(alpha = alpha * part)

/** The card colour as it looks on the page, solid: for a fade over a picture, or a card over a video. */
val solidCardColor: Color
    @Composable @ReadOnlyComposable get() = NuvioTheme.colors.BackgroundCard.compositeOver(NuvioTheme.colors.Background)
