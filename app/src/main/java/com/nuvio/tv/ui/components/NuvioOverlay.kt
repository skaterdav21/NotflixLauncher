package com.nuvio.tv.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import com.nuvio.tv.ui.theme.NuvioTheme

/*
 * Buttons and cards that float over artwork: Home's top bar (docs/THEME.md, "Shared parts"). See-through at rest, in the
 * theme's highlight and ring when focused. Colours, edge and corner are the theme's overlay values (NuvioSkin).
 */

/** How tall they all are. */
val NUVIO_OVERLAY_HEIGHT = 36.dp

/** Their shape; [inside]: of a part that far inside one. */
@Composable
fun overlayShape(inside: Dp = 0.dp): Shape = NuvioTheme.skin.parts.overlayCorner.let {
    skinShape(if (it >= NuvioTheme.radii.full) it else (it - inside).coerceAtLeast(0.dp))
}

/** The line round them. */
@Composable
fun overlayEdge(): BorderStroke = BorderStroke(NuvioTheme.spacing.hairline, NuvioTheme.skin.overlayEdge)

/** One button. [bold]: a wider ring and a little growth, for one filled by a colourful picture, where a ring alone is easy to miss. */
@Composable
fun NuvioOverlayButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = overlayShape(),
    bold: Boolean = false,
    content: @Composable () -> Unit
) = Surface(
    onClick = onClick,
    modifier = modifier.height(NUVIO_OVERLAY_HEIGHT).widthIn(min = NUVIO_OVERLAY_HEIGHT),
    shape = ClickableSurfaceDefaults.shape(shape),
    colors = ClickableSurfaceDefaults.colors(
        containerColor = NuvioTheme.skin.overlayButton,
        contentColor = NuvioTheme.skin.overlayInk,
        focusedContainerColor = NuvioTheme.colors.FocusBackground,
        focusedContentColor = NuvioTheme.skin.overlayInk,
        pressedContainerColor = NuvioTheme.colors.FocusBackground,
        pressedContentColor = NuvioTheme.skin.overlayInk
    ),
    scale = ClickableSurfaceDefaults.scale(focusedScale = if (bold) 1.12f else 1f),
    border = ClickableSurfaceDefaults.border(
        border = Border(overlayEdge(), shape = shape),
        focusedBorder = Border(skinControlRing(if (bold) 3.dp else 2.dp, filled = bold), shape = shape)
    )
) {
    Box(Modifier.fillMaxHeight().widthIn(min = NUVIO_OVERLAY_HEIGHT), contentAlignment = Alignment.Center) { content() }
}
