package com.nuvio.tv.ui.components

import androidx.tv.material3.MaterialTheme
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonColors
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.nuvio.tv.mobile.mobileTap
import com.nuvio.tv.ui.theme.NuvioButtonColors
import com.nuvio.tv.ui.theme.NuvioTheme

/*
 * The app's button, once (docs/THEME.md, "Buttons"). Size, colours, edge and highlight come from the theme, and the
 * remote, a finger tap and a long press are handled here. A page passes what the button says and does, nothing else.
 * Tabs are NuvioTab, menu rows NuvioMenuRow.
 */

/**
 * A button with a name. [selected]: it is on, or the choice in use (a tab's look). [primary]: the main action of a
 * pop-up, in the accent colour. [danger]: it deletes something, in dark red. [lift] false keeps a focused button its own size, where growing would cover or cut something.
 */
@Composable
fun NuvioActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    selected: Boolean = false,
    primary: Boolean = false,
    enabled: Boolean = true,
    lift: Boolean = true,
    /** Less room at the sides, for a long row of them. */
    compact: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    /** For the name only (a progress line under it). */
    textModifier: Modifier = Modifier,
    danger: Boolean = false,
    /** 2 where two buttons share a narrow pop-up, so a long translation wraps instead of being cut. */
    maxLines: Int = 1
) = NuvioButtonSurface(
    onClick, modifier, selected, primary, enabled, lift, onLongClick, danger = danger,
    contentPadding = when {
        compact -> PaddingValues(horizontal = NuvioTheme.spacing.md)
        icon != null -> ButtonDefaults.ButtonWithIconContentPadding
        else -> ButtonDefaults.ContentPadding
    }
) {
    if (icon != null) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
        Spacer(Modifier.width(NuvioTheme.spacing.sm))
    }
    if (leading != null) {
        leading()
        Spacer(Modifier.width(NuvioTheme.spacing.sm))
    }
    Text(
        text, textModifier, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
        textAlign = if (maxLines > 1) TextAlign.Center else null
    )
    if (trailing != null) {
        Spacer(Modifier.width(NuvioTheme.spacing.sm))
        trailing()
    }
}

/**
 * A round button with only an icon, as tall as a page's tabs. [label] is what a screen reader says; [named] also shows it
 * beside the icon while the button is highlighted. [content] takes the icon's place (a picture).
 */
@Composable
fun NuvioRoundButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    named: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    content: (@Composable () -> Unit)? = null
) {
    var focused by remember { mutableStateOf(false) }
    val wide = named && (focused || LocalShowsName.current)
    NuvioButtonSurface(
        onClick,
        modifier
            .onFocusChanged { focused = it.isFocused }
            .then(if (wide) Modifier.height(NUVIO_TAB_ROUND) else Modifier.size(NUVIO_TAB_ROUND)),
        selected, primary = false, enabled = enabled, lift = true, onLongClick = onLongClick,
        contentPadding = PaddingValues(horizontal = if (wide) NuvioTheme.spacing.lg else NuvioTheme.spacing.none)
    ) {
        if (wide) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(NUVIO_ROUND_ICON))
            Spacer(Modifier.width(NuvioTheme.spacing.sm))
            Text(label, maxLines = 1)
        } else Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            if (content != null) content() else Icon(icon, contentDescription = label, modifier = Modifier.size(NUVIO_ROUND_ICON))
        }
    }
}

/** The icon in a round button. */
val NUVIO_ROUND_ICON = 20.dp

/** What both buttons are drawn on. For a button whose inside is its own (a cover and two lines); otherwise use the ones above. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun NuvioButtonSurface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    primary: Boolean = false,
    enabled: Boolean = true,
    lift: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    danger: Boolean = false,
    content: @Composable RowScope.() -> Unit
) {
    var width by remember { mutableStateOf(0.dp) }
    val density = LocalDensity.current
    Button(
        onClick = onClick,
        onLongClick = onLongClick,
        enabled = enabled,
        modifier = modifier.knownToMenu()
            .onSizeChanged { width = with(density) { it.width.toDp() } }
            .then(if (enabled) Modifier.mobileTap(onClick = onClick, onLongPress = onLongClick) else Modifier)
            .semantics {
                role = Role.Button
                if (selected) this.selected = true
            },
        colors = nuvioButtonColors(selected, primary, danger),
        shape = ButtonDefaults.shape(skinControlShape()),
        border = ButtonDefaults.border(border = if (primary) Border.None else skinTabBorder(selected, skinControlShape())),
        scale = ButtonDefaults.scale(focusedScale = if (lift) nuvioLift(width, NuvioTheme.skin.parts.buttonLift) else 1f),
        contentPadding = contentPadding,
        content = content
    )
}

/** A resting button's fill where the usual one is too close to what is behind it (a Sports pop-up); null: the usual one. */
internal val LocalButtonRest = androidx.compose.runtime.compositionLocalOf<androidx.compose.ui.graphics.Color?> { null }

/** True on a page with a colour of its own (Now Playing): buttons and tabs at rest are glass that lets it through, like the Home hero's. */
internal val LocalGlassButtons = androidx.compose.runtime.compositionLocalOf { false }

/** How much white a glass button lays over the page. */
internal const val GLASS_BUTTON_ALPHA = 0.16f

/** The same for a button that is on, or the tab you are on. */
internal const val GLASS_SELECTED_ALPHA = 0.34f

/** The fill of a button or tab at rest: glass where the page asks for it ([LocalGlassButtons]), otherwise [usual]. */
@Composable
internal fun buttonRest(usual: androidx.compose.ui.graphics.Color): androidx.compose.ui.graphics.Color =
    if (LocalGlassButtons.current) NuvioTheme.colors.TextPrimary.copy(alpha = GLASS_BUTTON_ALPHA) else usual

/** A button's colours in the theme: [primary] in the accent, [selected] as the tab you are on, the highlight as everywhere. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun nuvioButtonColors(selected: Boolean = false, primary: Boolean = false, danger: Boolean = false): ButtonColors = ButtonDefaults.colors(
    containerColor = when {
        danger -> NuvioTheme.colors.DangerContainer
        primary -> NuvioTheme.colors.Secondary
        selected -> skinTabFill()
        else -> LocalButtonRest.current ?: buttonRest(NuvioButtonColors.container)
    },
    contentColor = when {
        primary -> NuvioTheme.colors.OnSecondary
        selected -> skinTabInk()
        else -> NuvioButtonColors.content
    },
    focusedContainerColor = NuvioButtonColors.focusedContainer,
    focusedContentColor = NuvioButtonColors.focusedContent,
    disabledContainerColor = NuvioTheme.colors.DisabledContainer
)

/**
 * The button drawn only, for a bar whose page moves the highlight itself (the players' bars): it takes no focus and no
 * press; the caller adds those. No [text]: round, with only the [icon], which [spoken] names. [height] is the bar's.
 */
@Composable
fun NuvioButtonLook(
    text: String?,
    focused: Boolean,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    selected: Boolean = false,
    primary: Boolean = false,
    height: Dp = NUVIO_TAB_ROUND,
    /** The icon's colour at rest and highlighted; null: the button's. */
    iconTint: Color? = null,
    spoken: String? = null,
    leading: (@Composable () -> Unit)? = null
) {
    val fill = when {
        focused -> NuvioButtonColors.focusedContainer
        primary -> NuvioTheme.colors.Secondary
        selected -> skinTabFill()
        else -> LocalButtonRest.current ?: buttonRest(NuvioButtonColors.container)
    }
    val ink = when {
        focused -> NuvioButtonColors.focusedContent
        primary -> NuvioTheme.colors.OnSecondary
        selected -> skinTabInk()
        else -> NuvioButtonColors.content
    }
    val most = NuvioTheme.skin.parts.buttonLift
    val iconSize = (height * ICON_SHARE).coerceAtMost(NUVIO_ROUND_ICON)
    Row(
        modifier
            .then(if (text == null) Modifier.size(height) else Modifier.height(height))
            .graphicsLayer {
                val lift = if (focused) nuvioLift(size.width.toDp(), most) else 1f
                scaleX = lift
                scaleY = lift
            }
            .background(fill, skinControlShape())
            .then(if (text == null) Modifier else Modifier.padding(horizontal = height * SIDE_SHARE)),
        horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        leading?.invoke()
        if (icon != null) Icon(icon, contentDescription = spoken, tint = iconTint ?: ink, modifier = Modifier.size(iconSize))
        if (text != null) Text(
            text, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = if (height < NUVIO_TAB_ROUND) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge
        )
    }
}

/** The icon, and the room at the sides, of a drawn button against its height. */
private const val ICON_SHARE = 0.5f
private const val SIDE_SHARE = 0.36f
