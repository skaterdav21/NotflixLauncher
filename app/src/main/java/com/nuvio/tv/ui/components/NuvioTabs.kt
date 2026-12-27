package com.nuvio.tv.ui.components

import com.nuvio.tv.ui.theme.NuvioButtonColors
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonColors
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import com.nuvio.tv.mobile.mobileTap
import com.nuvio.tv.ui.theme.NuvioTheme

/**
 * Nuvio's tab, the look of Library's Saved / Cloud / Servers tabs (LibraryViewModeRow): a TV button, the selected
 * tab in the focus-background colour, the others on the card colour, and the TV button's own focus (it lifts and
 * lights up). Every page's tab strip uses this, so they all look and move the same (docs/THEME.md, "Tabs").
 *
 * [modifier] carries a page's own focus wiring (focus requesters, key handling); [leading] and [trailing] hold an
 * icon, logo or count beside the name.
 */
@Composable
fun NuvioTab(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    /** An unselected tab's fill in place of the card colour (tabs sharing one bubble: clear). */
    restColor: Color? = null,
    /** False keeps a focused tab its own size (it still lights up). */
    lift: Boolean = true,
    /** Closer sides and no lift, for a strip short of room (see [NuvioTabRow]). */
    compact: Boolean = false
) {
    val padding = if (compact) PaddingValues(horizontal = NuvioTheme.spacing.sm) else null
    NuvioTabSurface(
        selected, onClick, if (compact) modifier.height(NUVIO_TAB_ROUND) else modifier, onLongClick = onLongClick, enabled = enabled,
        contentPadding = padding, restColor = restColor, lift = lift && !compact
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(NuvioTheme.spacing.sm))
        }
        Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (trailing != null) {
            Spacer(Modifier.width(NuvioTheme.spacing.sm))
            trailing()
        }
    }
}

/**
 * [NuvioTab] with its inside left to the caller: an icon-only filter, a logo, a count. [contentPadding] null keeps
 * the TV button's own padding (what [NuvioTab] uses).
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun NuvioTabSurface(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    contentPadding: PaddingValues? = null,
    restColor: Color? = null,
    lift: Boolean = true,
    content: @Composable RowScope.() -> Unit
) {
    var width by remember { mutableStateOf(0.dp) }
    val density = LocalDensity.current
    Button(
        onClick = onClick,
        onLongClick = onLongClick,
        enabled = enabled,
        modifier = modifier.selectedTabFocus(selected).knownToMenu()
            .onSizeChanged { width = with(density) { it.width.toDp() } }
            .mobileTap(onClick = onClick, onLongPress = onLongClick) // A finger tap in the mobile view
            .semantics {
                role = Role.Tab
                this.selected = selected
            },
        colors = if (restColor != null) NuvioTabDefaults.colors(selected, restColor) else NuvioTabDefaults.colors(selected),
        shape = ButtonDefaults.shape(skinControlShape()),
        border = ButtonDefaults.border(border = skinTabBorder(selected, skinControlShape())),
        contentPadding = contentPadding ?: ButtonDefaults.ContentPadding,
        scale = ButtonDefaults.scale(focusedScale = if (lift) nuvioLift(width, NuvioTheme.skin.parts.buttonLift) else 1f),
        content = content
    )
}

/**
 * A [NuvioTab] that is only drawn, for a strip whose focus is moved by its page (the Sports game panel): the same
 * colours, shape, size and lift as the TV button, with [focused] standing in for the remote being on it.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun NuvioTabLook(text: String, selected: Boolean, focused: Boolean, modifier: Modifier = Modifier) {
    val lift by androidx.compose.animation.core.animateFloatAsState(if (focused) 1f else 0f, label = "tabScale") // theme-check: ok: animation label, not shown
    val shape = skinControlShape()
    val most = NuvioTheme.skin.parts.buttonLift
    Text(
        text,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        style = androidx.tv.material3.MaterialTheme.typography.labelLarge,
        color = if (focused) NuvioButtonColors.focusedContent else if (selected) skinTabInk() else NuvioTheme.colors.TextPrimary,
        modifier = modifier
            .graphicsLayer {
                val lifted = 1f + (nuvioLift(size.width.toDp(), most) - 1f) * lift
                scaleX = lifted
                scaleY = lifted
            }
            .background(
                when {
                    focused -> NuvioButtonColors.focusedContainer
                    selected -> skinTabFill()
                    else -> NuvioTheme.colors.BackgroundCard
                },
                shape
            )
            .then(if (selected && !focused && NuvioTheme.skin.outlinedTabs) Modifier.border(NuvioTheme.spacing.hairline, NuvioTheme.colors.FocusRing, shape) else Modifier)
            .padding(ButtonDefaults.ContentPadding)
    )
}

/**
 * Room a strip of tabs leaves at its ends so a focused tab (10% bigger) isn't cut off by a scrolling row: put it in
 * the row's content padding, not outside the row.
 */
val NUVIO_TAB_LIFT_ROOM = 12.dp

/**
 * How tall a page's main tabs and round buttons are, on every page (the redesigned ones' `MuiTopBarHeight` comes from
 * it): the TV button's own height. An icon-only tab is [NuvioTabSurface] at this size, no padding: round.
 */
val NUVIO_TAB_ROUND = 40.dp

/** The TV button's lift when focused (ButtonDefaults.scale), and Classic's `SkinParts.buttonLift`. */
private const val FOCUSED_SCALE = 1.1f

/** The most a focused button grows past each side, so a long name never reaches the button beside it (they stand 8 dp apart or more). */
private val NUVIO_LIFT_MOST = 5.dp

/** How much a focused button [width] wide grows: [most] (the theme's, 10%), less for a long one ([NUVIO_LIFT_MOST]). Buttons side by side use this, never a plain 1.1. */
fun nuvioLift(width: Dp, most: Float = FOCUSED_SCALE): Float =
    if (width > 0.dp) minOf(most, 1f + NUVIO_LIFT_MOST * 2 / width) else most

/** A strip of [NuvioTab]s, spaced like Library's; [compact] sets them closer, for compact tabs. */
@Composable
fun NuvioTabRow(modifier: Modifier = Modifier, compact: Boolean = false, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(if (compact) NuvioTheme.spacing.sm else NuvioTheme.spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

/**
 * A second-row tab, under a page's tabs or search box (Calendar's All / Shows / Movies…, Sports' days, Music search's
 * Songs / Videos): [NuvioTab]'s look and focus, a size smaller. The redesigned pages' is `MuiSubTab`.
 */
@Composable
fun NuvioSubTab(
    text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, onLongClick: (() -> Unit)? = null, lift: Boolean = true,
    leading: (@Composable () -> Unit)? = null
) {
    NuvioTabSurface(selected, onClick, modifier.height(NUVIO_SUB_TAB_HEIGHT), onLongClick = onLongClick, lift = lift, contentPadding = PaddingValues(horizontal = NuvioTheme.spacing.lg)) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(NuvioTheme.spacing.sm))
        }
        Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis, style = androidx.tv.material3.MaterialTheme.typography.labelMedium)
    }
}

/** How tall a second-row tab is, on every page. */
val NUVIO_SUB_TAB_HEIGHT = 28.dp

@OptIn(ExperimentalTvMaterial3Api::class)
/** Fill of the tab you are on. */
@Composable
internal fun skinTabFill(): Color = when {
    NuvioTheme.skin.outlinedTabs -> NuvioTheme.colors.FocusRing.copy(alpha = 0.12f)
    LocalGlassButtons.current -> NuvioTheme.colors.TextPrimary.copy(alpha = GLASS_SELECTED_ALPHA)
    else -> NuvioTheme.colors.FocusBackground
}

/** Text and icon of the tab you are on. */
@Composable
internal fun skinTabInk(): Color = if (NuvioTheme.skin.outlinedTabs) NuvioTheme.colors.FocusRing else NuvioTheme.colors.TextPrimary

/** Edge of a tab at rest: the accent's round the one you are on where the theme outlines it. */
@Composable
internal fun skinTabBorder(selected: Boolean, shape: androidx.compose.ui.graphics.Shape): androidx.tv.material3.Border =
    if (selected && NuvioTheme.skin.outlinedTabs) androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(NuvioTheme.spacing.hairline, NuvioTheme.colors.FocusRing), shape = shape)
    else skinControlBorder(shape)

object NuvioTabDefaults {
    /**
     * Library's tab colours: selected on the focus background, the rest on the card colour ([rest] in place of it:
     * tabs sitting together in one bubble), text in the primary colour.
     */
    @Composable
    fun colors(selected: Boolean, rest: androidx.compose.ui.graphics.Color = buttonRest(NuvioTheme.colors.BackgroundCard)): ButtonColors =
        ButtonDefaults.colors(
            containerColor = if (selected) skinTabFill() else rest,
            contentColor = if (selected) skinTabInk() else NuvioTheme.colors.TextPrimary,
            focusedContainerColor = NuvioButtonColors.focusedContainer,
            focusedContentColor = NuvioButtonColors.focusedContent,
            disabledContainerColor = NuvioTheme.colors.DisabledContainer
        )
}
