package com.nuvio.tv.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Glow
import com.nuvio.tv.core.performance.PerformanceMode
import com.nuvio.tv.mobile.mobileTap
import com.nuvio.tv.mobile.rememberIsPhoneDevice
import com.nuvio.tv.ui.theme.NuvioComponents
import com.nuvio.tv.ui.theme.NuvioMotion
import com.nuvio.tv.ui.theme.NuvioTheme

/*
 * Every poster, picture and card of the app is highlighted the same way (docs/THEME.md, "Shared parts"): the theme's
 * ring on its edge, a small lift, and Glass's glow. The numbers are Nuvio's own posters' (ComponentTokens.kt). What a
 * tile shows, its size and its corners (PageCards.kt) are the page's. On a phone nothing is highlighted: it is touched.
 */

private val TILE_LIFT = NuvioComponents.tokens.posterCard.focusedScale

/** The most a tile grows across: a card as wide as the page would otherwise be cut off at the sides. */
private val TILE_GROWTH = 8.dp

/** How much a highlighted tile [width] wide grows; [most] is the theme's (`SkinParts.tileLift`). */
fun nuvioTileLift(width: Dp, most: Float = TILE_LIFT): Float = if (width <= 0.dp) most else minOf(most, 1f + TILE_GROWTH / width)

/** The ring round a highlighted tile, for a card that draws its own border (LightweightCard). */
@Composable
fun nuvioTileRing(shape: Shape): Border = Border(NuvioTheme.focusRing.border(NuvioTheme.skin.parts.tileRing), shape = shape)

/** A Nuvio poster's ring and growth in the theme, for a card that draws itself; none where the page's [style] has none (a phone). */
@Composable
fun nuvioPosterRing(style: PosterCardStyle, shape: Shape): Border =
    if (style.focusedBorderWidth <= 0.dp) Border.None else nuvioTileRing(shape)

@Composable
fun nuvioPosterLift(style: PosterCardStyle): Float =
    if (style.focusedScale <= 1f) 1f else nuvioTileLift(style.width, NuvioTheme.skin.parts.tileLift)

/** The colour a highlighted tile glows in, or null in a theme without the glow and on a slow box. */
@Composable
private fun nuvioTileGlow(): Color? = NuvioTheme.colors.FocusRing.takeIf { NuvioTheme.skin.glow && !PerformanceMode.active.value }

/** The theme's glow round a highlighted card that draws its own border; none in a theme without it. */
@Composable
internal fun nuvioCardGlow(): Glow = nuvioTileGlow()?.let { Glow(it.copy(alpha = 0.65f), NuvioTheme.spacing.md) } ?: Glow.None

/**
 * How a tile looks: clipped to [shape] and filled with [fill] (none for a picture), with [edge] round it at rest, and the
 * highlight while [focused]. It goes on the part that is highlighted: the whole card, or only its picture when the title
 * stands under it. The page's own setting for less movement turns [lift] off.
 */
@Composable
fun Modifier.nuvioTileLook(
    focused: Boolean,
    shape: Shape,
    fill: Color? = null,
    edge: BorderStroke? = null,
    lift: Boolean = true
): Modifier {
    val lit = focused && !rememberIsPhoneDevice()
    val grown = animateFloatAsState(if (lit && lift) 1f else 0f, NuvioMotion.focusTween(), label = "tileLift") // theme-check: ok: an animation name, not shown
    val ring = NuvioTheme.focusRing.brush()
    val glow = if (lit) nuvioTileGlow() else null
    val parts = NuvioTheme.skin.parts
    val nuvio = LocalNuvioDensity.current // The ring is as wide on a page laid out at another scale
    return this
        // Above its neighbours, so none of them is drawn over its ring.
        .zIndex(if (lit) 1f else 0f)
        .graphicsLayer {
            val by = 1f + (nuvioTileLift(size.width.toDp(), parts.tileLift) - 1f) * grown.value
            scaleX = by
            scaleY = by
        }
        .drawWithContent {
            if (glow != null) drawFocusGlow(glow) { by -> outsideOutline(shape, size, layoutDirection, this, by) }
            drawContent()
            if (lit) drawOutline(shape.createOutline(size, layoutDirection, this), ring, style = Stroke((nuvio ?: this).run { parts.tileRing.toPx() }))
        }
        .then(if (fill == null) Modifier.clip(shape) else Modifier.skinCard(shape, fill))
        .then(if (edge != null && !lit) Modifier.border(edge, shape) else Modifier)
}

/** A tile that takes the remote (OK, hold OK) and the finger (tap, press and hold) itself. Its size comes with [modifier]. */
@Composable
fun NuvioTile(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(NuvioComponents.tokens.posterCard.cornerRadius),
    onLongClick: (() -> Unit)? = null,
    fill: Color = NuvioTheme.colors.BackgroundCard,
    /** The tile's own glow (a collection's, in its cover's colour) in place of the theme's. */
    ownGlow: Glow? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    var width by remember { mutableStateOf(0.dp) }
    val density = LocalDensity.current
    val phone = rememberIsPhoneDevice()
    Card(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.knownToMenu()
            .onSizeChanged { width = with(density) { it.width.toDp() } }
            .mobileTap(onClick = onClick, onLongPress = onLongClick),
        shape = CardDefaults.shape(shape),
        colors = CardDefaults.colors(
            containerColor = fill, contentColor = NuvioTheme.colors.TextPrimary,
            focusedContainerColor = fill, focusedContentColor = NuvioTheme.colors.TextPrimary,
            pressedContainerColor = fill, pressedContentColor = NuvioTheme.colors.TextPrimary
        ),
        border = CardDefaults.border(focusedBorder = if (phone) Border.None else nuvioTileRing(shape)),
        scale = CardDefaults.scale(focusedScale = if (phone) 1f else nuvioTileLift(width, NuvioTheme.skin.parts.tileLift)),
        glow = CardDefaults.glow(
            focusedGlow = when {
                phone -> Glow.None
                else -> ownGlow ?: nuvioCardGlow()
            }
        ),
        content = content
    )
}

/**
 * A row of a list, or a card of text, drawn as a card: a line round it at rest, and the theme's highlight and ring. The
 * whole row lights up; [focusFill] is for a card whose Classic look only gains the ring. [lift]: it also grows, as a tile does.
 */
@Composable
fun NuvioRowCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = skinShape(NuvioTheme.skin.parts.rowCorner),
    fill: Color = NuvioTheme.colors.BackgroundCard,
    focusFill: Color = NuvioTheme.colors.FocusBackground,
    edge: BorderStroke? = null,
    lift: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    var width by remember { mutableStateOf(0.dp) }
    val density = LocalDensity.current
    val phone = rememberIsPhoneDevice()
    val rest = if (edge == null) skinControlBorder(shape) else Border(edge, shape = shape)
    Card(
        onClick = onClick,
        modifier = modifier
            .onSizeChanged { width = with(density) { it.width.toDp() } }
            .mobileTap(onClick = onClick),
        shape = CardDefaults.shape(shape),
        colors = CardDefaults.colors(containerColor = fill, focusedContainerColor = if (phone) fill else focusFill),
        border = CardDefaults.border(border = rest, focusedBorder = if (phone) rest else Border(skinControlRing(NuvioTheme.spacing.xxs), shape = shape)),
        scale = CardDefaults.scale(focusedScale = if (lift && !phone) nuvioTileLift(width, NuvioTheme.skin.parts.tileLift) else 1f),
        content = content
    )
}

private fun growRound(r: RoundRect, by: Float): RoundRect {
    fun g(c: CornerRadius) = CornerRadius(c.x + by, c.y + by)
    return RoundRect(r.left - by, r.top - by, r.right + by, r.bottom + by, g(r.topLeftCornerRadius), g(r.topRightCornerRadius), g(r.bottomRightCornerRadius), g(r.bottomLeftCornerRadius))
}

/** [shape]'s outline pushed outwards by [by] px, corner radii growing with it so the curves stay concentric. */
internal fun outsideOutline(shape: Shape, size: Size, dir: LayoutDirection, d: Density, by: Float): Outline =
    when (val o = shape.createOutline(size, dir, d)) {
        is Outline.Rounded -> Outline.Rounded(growRound(o.roundRect, by))
        is Outline.Rectangle -> Outline.Rounded(RoundRect(o.rect.inflate(by), CornerRadius(by)))
        else -> o
    }
