package com.nuvio.tv.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Icon
import com.nuvio.tv.R
import com.nuvio.tv.mobile.mobileTap
import com.nuvio.tv.ui.theme.NuvioTheme

/*
 * What the video player's panels and pop-ups are built of (docs/THEME.md, "Shared parts"). Everything here lies over a
 * film: see-through at rest, the theme's highlight and ring on the row you are on.
 */

/** What a highlighted card has round it in Classic. Every other theme draws its own ring. */
enum class PlayerCardRing { THEME, STOCK, NONE }

/**
 * A row, a card or a button in the player. [selected]: the one in use, in the accent (its text takes `OnSecondary`).
 * [focusFill] is what Classic fills the highlighted one with; the other themes use their highlight, or [themeFocusFill]
 * for one that is filled with the accent. [lift] is the most it grows; a wide one grows less, so it never covers its neighbour.
 */
@Composable
fun NuvioPlayerCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = skinShape(NuvioTheme.skin.parts.rowCorner),
    fill: Color = Color.Transparent,
    focusFill: Color = fill,
    themeFocusFill: Color = skinFocusFill(focusFill),
    selected: Boolean = false,
    /** Highlighted by the page itself, which reads the remote's keys (the subtitle delay). */
    lit: Boolean = false,
    edge: BorderStroke? = null,
    ring: PlayerCardRing = PlayerCardRing.THEME,
    lift: Float = 1f,
    onLongClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    var width by remember { mutableStateOf(0.dp) }
    val density = LocalDensity.current
    val classic = NuvioTheme.skin.controlFocusRing == null
    val rest = when {
        lit && !classic -> Border(skinControlRing(NuvioTheme.spacing.xxs, filled = selected), shape = shape)
        edge != null -> Border(edge, shape = shape)
        else -> Border.None
    }
    Card(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier
            .onSizeChanged { width = with(density) { it.width.toDp() } }
            .mobileTap(onClick = onClick, onLongPress = onLongClick),
        shape = CardDefaults.shape(shape),
        colors = CardDefaults.colors(
            containerColor = if (selected) NuvioTheme.colors.Secondary else if (lit) themeFocusFill else fill,
            focusedContainerColor = if (selected) NuvioTheme.colors.Secondary else themeFocusFill
        ),
        border = when {
            classic && ring == PlayerCardRing.STOCK -> CardDefaults.border(border = rest)
            classic && ring == PlayerCardRing.NONE -> CardDefaults.border(border = rest, focusedBorder = rest, pressedBorder = rest)
            else -> CardDefaults.border(
                border = rest,
                focusedBorder = Border(skinControlRing(NuvioTheme.spacing.xxs, filled = selected), shape = shape)
            )
        },
        scale = CardDefaults.scale(focusedScale = if (lift > 1f) nuvioLift(width, lift) else 1f, pressedScale = 1f),
        content = content
    )
}

/** A plus or a minus beside a value in the player's panels. */
@Composable
fun NuvioStepButton(
    icon: ImageVector,
    /** What a screen reader says. */
    label: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = NuvioTheme.spacing.xxl,
    iconSize: Dp = NuvioTheme.spacing.lg,
    shape: Shape = skinShape(NuvioTheme.skin.parts.overlayCorner),
    fill: Color = Color.White.copy(alpha = 0.16f), // theme-check: ok: over a film
    focusFill: Color = Color.White.copy(alpha = 0.28f), // theme-check: ok: over a film
    ring: PlayerCardRing = PlayerCardRing.THEME,
    lift: Float = 1.1f
) {
    NuvioPlayerCard(
        onClick, modifier.size(size).semantics { role = Role.Button }, shape,
        fill = skinRestFill(fill), focusFill = focusFill, ring = ring, lift = lift
    ) {
        Box(Modifier.size(size), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = label, modifier = Modifier.size(iconSize), tint = Color.White) // theme-check: ok: over a film
        }
    }
}

/** A colour to pick, as a dot of it. [content]: what stands on the picked one (a tick). */
@Composable
fun NuvioColorDot(
    color: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = NuvioTheme.spacing.xxl,
    lift: Float = 1f,
    content: @Composable () -> Unit = {}
) {
    var focused by remember { mutableStateOf(false) }
    val spoken = stringResource(R.string.cd_color_swatch, colorCode(color))
    Card(
        onClick = onClick,
        modifier = modifier
            .size(size)
            .mobileTap(onClick = onClick)
            .semantics {
                contentDescription = spoken
                role = Role.RadioButton
                this.selected = selected
            }
            .then(
                when {
                    focused -> Modifier.border(NuvioTheme.focusRing.border(NuvioTheme.spacing.xxs), CircleShape)
                    selected -> Modifier.border(NuvioTheme.spacing.xxs, Color.White, CircleShape) // theme-check: ok: over a film
                    else -> Modifier
                }
            )
            .onFocusChanged { focused = it.isFocused },
        shape = CardDefaults.shape(CircleShape),
        colors = CardDefaults.colors(containerColor = color, focusedContainerColor = color),
        border = CardDefaults.border(focusedBorder = Border.None),
        scale = CardDefaults.scale(focusedScale = lift, pressedScale = 1f)
    ) {
        Box(Modifier.size(size), contentAlignment = Alignment.Center) { content() }
    }
}

/** A colour's own value, the only name it has. */
private fun colorCode(color: Color): String =
    "#" + (color.toArgb() and 0xFFFFFF).toString(16).padStart(6, '0').uppercase()

/** Fill and ink of a highlighted button that Classic fills with the accent: a theme with a highlight of its own uses that. */
@Composable
fun skinAccentFocusFill(): Color = skinNavFill(focused = true, classic = NuvioTheme.colors.Secondary)

@Composable
fun skinAccentFocusInk(): Color = skinNavContent(focused = true, classic = NuvioTheme.colors.OnSecondary)
