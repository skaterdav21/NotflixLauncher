@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Home
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.tv.material3.Icon
import com.nuvio.tv.R
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.zIndex
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Glow
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.core.apps.InstalledApp
import com.nuvio.tv.ui.theme.NuvioTheme

/**
 * One app: its banner (or icon) with the name under it. OK opens it, long-press opens the
 * system's page for it (Uninstall, Force stop).
 */
@Composable
fun InstalledAppCard(
    app: InstalledApp,
    loadImage: suspend (InstalledApp, com.nuvio.tv.core.apps.AppTileShape) -> Bitmap?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 168.dp,
    /** The Home row shows the banners alone; other screens keep the name under the tile. */
    showLabel: Boolean = true,
    /** This app is being carried to a new place (see AppMoveMode): lifted and ringed in the accent colour. */
    moving: Boolean = false,
    /**
     * The gear panel's Apps (which lists every app): an app this profile hid gets small badges in the
     * bottom-right corner, a crossed-out house (not on the Home row) and a crossed-out grid (not on the Apps page).
     */
    showHiddenBadges: Boolean = false,
    /** Another app is being carried: no focus ring or zoom here, so only the carried app is highlighted. */
    quietFocus: Boolean = false,
    /** Applied to the whole tile (e.g. Modifier.animateItem() so a reorder slides it), not just its card. */
    rootModifier: Modifier = Modifier,
    /** The same corner as the poster cards; the ring, the growth and the glow are the theme's, as theirs. */
    cornerRadius: Dp = PosterCardDefaults.Style.cornerRadius,
    /** The Apps page and gear panel: their own tile shape (Settings → Launcher), not the Home row's. */
    menu: Boolean = false,
    /** Width over height for a banner tile, when the row should be as tall as the poster cards (null: 16:9). */
    bannerAspect: Float? = null,
    /** A pill this tall, however wide (the Apps page sizes pills to the longest name); null: the pill's own shape. */
    pillHeight: Dp? = null,
    /**
     * Shown faded (the Apps page: hidden from the Home row). Only the picture and name fade: fading the whole tile
     * cut off its focus ring and zoom at the tile's edges.
     */
    dimmed: Boolean = false
) {
    val tileShape = com.nuvio.tv.core.apps.rememberAppTileShape(menu)
    val nameMode = com.nuvio.tv.core.apps.rememberAppNameMode()
    val image by produceState(com.nuvio.tv.core.apps.AppTileImages.peek(app, tileShape), app.packageName, app.iconKey, tileShape) {
        value = loadImage(app, tileShape)
    }
    var focused by remember { mutableStateOf(false) }
    val isPill = tileShape == com.nuvio.tv.core.apps.AppTileShape.PILL
    val isCircle = tileShape == com.nuvio.tv.core.apps.AppTileShape.CIRCLE
    // The tile shape setting. Banners keep the original tile; pills are a capsule as wide as a banner; the
    // other shapes are as tall as the banner.
    val cardShape: androidx.compose.ui.graphics.Shape = when (tileShape) {
        com.nuvio.tv.core.apps.AppTileShape.BANNER -> RoundedCornerShape(cornerRadius)
        com.nuvio.tv.core.apps.AppTileShape.ROUNDED_SQUARE -> RoundedCornerShape(maxOf(cornerRadius, 20.dp))
        com.nuvio.tv.core.apps.AppTileShape.CIRCLE -> CircleShape
        com.nuvio.tv.core.apps.AppTileShape.SQUARE -> androidx.compose.ui.graphics.RectangleShape
        com.nuvio.tv.core.apps.AppTileShape.PILL -> RoundedCornerShape(50)
    }
    val bannerArt = app.isTvApp && !tileShape.usesIcon
    // The name under the tile: always on other screens; on Home only for the icon shapes, as the App names setting says
    // (a banner carries its own name, a pill shows it inside). Its room is kept while hidden, so the row doesn't jump.
    val nameUnder = !isPill && (showLabel || (tileShape.usesIcon && nameMode != com.nuvio.tv.core.apps.AppNameMode.OFF))
    val nameShown = showLabel || nameMode == com.nuvio.tv.core.apps.AppNameMode.ALWAYS || focused
    Column(
        modifier = rootModifier
            // The highlighted or carried tile is drawn over its neighbours: grown, its ring went under the next tile.
            .zIndex(if (moving) 2f else if (focused) 1f else 0f)
            .width(com.nuvio.tv.core.apps.AppTileShapeStore.widthFor(width, tileShape)),
        horizontalAlignment = if (tileShape.usesIcon) Alignment.CenterHorizontally else Alignment.Start
    ) {
        Box(Modifier.fillMaxWidth()) {
        Card(
            onClick = onClick,
            onLongClick = onLongClick,
            modifier = modifier.knownToMenu()
                .onFocusChanged { focused = it.isFocused }
                .fillMaxSize()
                .then(if (isPill && pillHeight != null) Modifier.height(pillHeight) else Modifier.aspectRatio(
                    when {
                        isPill -> 2.9f
                        tileShape.usesIcon -> 1f
                        else -> bannerAspect ?: (16f / 9f)
                    }
                )),
            shape = CardDefaults.shape(cardShape),
            // The square shapes have no card colour behind the icon: it fills the shape itself. A pill is a glass capsule.
            colors = CardDefaults.colors(
                containerColor = when {
                    isPill -> Color.White.copy(alpha = 0.08f)
                    tileShape.usesIcon -> Color.Transparent
                    else -> NuvioTheme.colors.BackgroundCard
                }
            ),
            border = CardDefaults.border(
                border = when {
                    moving -> Border(BorderStroke(4.dp, NuvioTheme.colors.Secondary), shape = cardShape)
                    isPill -> Border(BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)), shape = cardShape)
                    else -> Border.None
                },
                focusedBorder = if (quietFocus) Border.None else Border(
                    BorderStroke(if (moving) 4.dp else NuvioTheme.skin.parts.tileRing, if (moving) NuvioTheme.colors.Secondary else NuvioTheme.colors.FocusRing),
                    shape = cardShape
                )
            ),
            scale = CardDefaults.scale(focusedScale = if (quietFocus) 1f else if (moving) 1.14f else nuvioTileLift(width, NuvioTheme.skin.parts.tileLift)),
            glow = CardDefaults.glow(focusedGlow = if (quietFocus) Glow.None else nuvioCardGlow())
        ) {
            Box(Modifier.fillMaxSize().alpha(if (dimmed) DIMMED_ALPHA else 1f), contentAlignment = Alignment.Center) {
                if (isPill) {
                    Row(
                        modifier = Modifier.fillMaxSize().padding(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(Modifier.fillMaxHeight().aspectRatio(1f).clip(CircleShape)) {
                            image?.let {
                                Image(bitmap = it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            }
                        }
                        WholeWordText(
                            text = app.label,
                            style = MaterialTheme.typography.titleSmall,
                            color = NuvioTheme.colors.TextPrimary,
                            maxLines = 2, // A long name wraps onto a second line (the settings panel's small pills) before it is cut
                            modifier = Modifier.weight(1f).padding(end = if (showHiddenBadges) 0.dp else 10.dp)
                        )
                        // Inside the pill, after the name: over its corner they sat on the focus ring.
                        HiddenBadges(app, showHiddenBadges, Modifier.padding(end = 10.dp))
                    }
                } else {
                    image?.let {
                        Image(
                            bitmap = it.asImageBitmap(),
                            contentDescription = app.label,
                            // A banner fills the card; a square icon is shown whole.
                            contentScale = if (bannerArt || tileShape.usesIcon) ContentScale.Crop else ContentScale.Fit,
                            modifier = if (bannerArt || tileShape.usesIcon) Modifier.fillMaxSize() else Modifier.padding(10.dp).fillMaxSize()
                        )
                    }
                }
                // Shapes with a corner: inside it. A circle has none (it trimmed one badge and hid the other).
                if (!isPill && !isCircle) HiddenBadges(app, showHiddenBadges, Modifier.align(Alignment.BottomEnd).padding(6.dp))
            }
        }
        // A circle's badges sit in the corner of its square, outside the circle, where nothing trims them; above the
        // card, which raises itself over its neighbours while highlighted and grew over the first badge.
        if (isCircle) HiddenBadges(app, showHiddenBadges, Modifier.align(Alignment.BottomEnd).zIndex(2f))
        }
        // On Home, a name shown only for the highlighted icon tile may be wider than the tile (only one shows
        // at a time), so it isn't cut down to a few letters; names always shown stay within their tile, on two lines.
        val nameOverflows = !showLabel && tileShape.usesIcon && nameMode != com.nuvio.tv.core.apps.AppNameMode.ALWAYS
        if (nameUnder) Text(
            text = app.label,
            style = MaterialTheme.typography.labelMedium,
            color = if (focused) NuvioTheme.colors.TextPrimary else NuvioTheme.colors.TextSecondary,
            maxLines = if (nameOverflows) 1 else if (!showLabel && tileShape.usesIcon) 2 else 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = if (tileShape.usesIcon) TextAlign.Center else TextAlign.Start,
            modifier = Modifier
                .then(if (image != null) Modifier.clearAndSetSemantics {} else Modifier) // The tile's picture says it; this is still here when it is not shown
                .then(if (nameOverflows) Modifier.wrapContentWidth(unbounded = true).widthIn(max = 260.dp) else Modifier)
                .padding(top = 8.dp, start = 2.dp, end = 2.dp)
                .alpha(if (nameShown) 1f else 0f)
        )
    }
}

private const val DIMMED_ALPHA = 0.45f

/** Where the app is hidden (Home row, Apps page), when the screen shows it. */
@Composable
private fun HiddenBadges(app: com.nuvio.tv.core.apps.InstalledApp, show: Boolean, modifier: Modifier) {
    if (!show || !(app.hidden || app.hiddenOnPage)) return
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (app.hidden) HiddenBadge(Icons.Default.Home, stringResource(R.string.app_badge_hidden_home))
        if (app.hiddenOnPage) HiddenBadge(Icons.Default.Apps, stringResource(R.string.app_badge_hidden_page))
    }
}

/** A small dark circle with [icon] crossed out: the app is hidden from that place. */
@Composable
private fun HiddenBadge(icon: ImageVector, description: String) {
    Box(
        modifier = Modifier
            .size(22.dp)
            .background(Color.Black.copy(alpha = 0.72f), CircleShape)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier
                .size(14.dp)
                .drawWithContent {
                    drawContent()
                    // The slash: a dark edge under a white line, so it reads on the white icon.
                    val from = Offset(size.width * 0.9f, size.height * 0.1f)
                    val to = Offset(size.width * 0.1f, size.height * 0.9f)
                    drawLine(Color.Black, from, to, strokeWidth = 3.5.dp.toPx(), cap = StrokeCap.Round)
                    drawLine(Color.White, from, to, strokeWidth = 1.5.dp.toPx(), cap = StrokeCap.Round)
                }
        )
    }
}
