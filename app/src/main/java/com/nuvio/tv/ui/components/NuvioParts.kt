package com.nuvio.tv.ui.components

import androidx.compose.ui.unit.Density
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Shape
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.ui.screens.settings.settingsRowsAreSoft
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.theme.faded
import com.nuvio.tv.ui.util.spokenHeading

/*
 * The app's small parts, each once (docs/THEME.md, "Shared parts"): the switch, the small heading, the message a page
 * shows when it has nothing, the look of a text box and of a list's row, and the heading of a page's section. The loading spinner is LoadingIndicator.
 */

/**
 * An on/off switch, drawn only: the row it stands in takes the press and says its state (Modifier.spokenSwitch).
 * [ink]: the knob's colour; in a button, which can turn white when highlighted, the colour of its text.
 */
@Composable
fun NuvioSwitch(on: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true, ink: Color = Color.White) { // theme-check: ok: the switch's knob
    val part = if (enabled) 1f else OFF_PART
    val soft = settingsRowsAreSoft()
    val accent = NuvioTheme.colors.Secondary
    val track = when {
        soft && on -> accent.copy(alpha = 0.9f * part)
        on -> accent.copy(alpha = 0.35f * part)
        else -> NuvioTheme.colors.Border.faded(part)
    }
    val knob = if (soft && on) NuvioTheme.colors.OnSecondary.copy(alpha = part) else ink.copy(alpha = part)
    Box(
        modifier
            .width(46.dp).height(NuvioTheme.spacing.xl)
            .clip(CircleShape)
            .background(track)
            // Off, the track is nearly the colour of a highlighted row: an outline keeps it visible.
            .then(if (soft && !on) Modifier.border(NuvioTheme.spacing.hairline, NuvioTheme.colors.TextTertiary.copy(alpha = part), CircleShape) else Modifier)
            .padding(NuvioTheme.spacing.xxs),
        contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart
    ) {
        Box(Modifier.size(20.dp).clip(CircleShape).background(knob))
    }
}

private const val OFF_PART = 0.35f

/** The small heading over a group of rows in a panel, a dialog or Settings. [hint] follows it after a dot. */
@Composable
fun NuvioGroupHeading(text: String, modifier: Modifier = Modifier, hint: String? = null) {
    Text(
        text = if (hint == null) text else "$text · $hint",
        style = MaterialTheme.typography.labelMedium,
        color = NuvioTheme.colors.TextTertiary,
        modifier = Modifier.spokenHeading().then(modifier).padding(top = NuvioTheme.spacing.sm, bottom = NuvioTheme.spacing.xxs)
    )
}

/**
 * What a page or a panel says when it has nothing to show or couldn't load: [title], [text] under it, and one button
 * ([action], [onAction]). The caller's [modifier] gives it its room; it stands in the middle.
 */
@Composable
fun NuvioMessage(
    title: String?,
    text: String?,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    action: String? = null,
    actionFocus: FocusRequester? = null,
    onAction: () -> Unit = {},
    /** The page's own button in the place of [action]. */
    button: (@Composable () -> Unit)? = null
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = NuvioTheme.colors.TextTertiary, modifier = Modifier.size(MESSAGE_ICON))
            Spacer(Modifier.height(NuvioTheme.spacing.lg))
        }
        if (title != null) Text(
            title, style = MaterialTheme.typography.headlineSmall, color = NuvioTheme.colors.TextPrimary,
            textAlign = TextAlign.Center, modifier = Modifier.spokenHeading()
        )
        if (text != null) {
            if (title != null) Spacer(Modifier.height(NuvioTheme.spacing.sm))
            Text(
                text, style = MaterialTheme.typography.bodyMedium, color = NuvioTheme.colors.TextSecondary,
                textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = MESSAGE_WIDTH)
            )
        }
        if (action != null || button != null) Spacer(Modifier.height(NuvioTheme.spacing.lg))
        if (button != null) button()
        else if (action != null) NuvioActionButton(action, onAction, if (actionFocus != null) Modifier.focusRequester(actionFocus) else Modifier)
    }
}

private val MESSAGE_ICON = 64.dp
private val MESSAGE_WIDTH = 560.dp

/** How a text box looks: its fill, corner and edge, and the theme's highlight while [focused]. The text's padding is the caller's. */
@Composable
fun Modifier.nuvioFieldLook(focused: Boolean): Modifier {
    val shape = skinShape(NuvioTheme.skin.parts.fieldCorner)
    val rest = NuvioTheme.colors.BackgroundElevated
    return clip(shape)
        .background(if (focused) skinFocusFill(rest) else rest)
        .border(if (focused) skinControlRing(NuvioTheme.spacing.xxs) else BorderStroke(NuvioTheme.spacing.hairline, NuvioTheme.colors.Border), shape)
}

/**
 * How a row of a list looks: [rest] behind it, and the theme's highlight and ring while [focused]. One row in a list has
 * the highlight at a time; a chosen row says so with [rest]. [edge] is a line round it at rest, for rows drawn as cards.
 * The height and the padding are the caller's. The redesigned pages' rows are `MuiFocusBox(row = true)`.
 */
@Composable
fun Modifier.nuvioRowLook(
    focused: Boolean,
    shape: Shape = skinShape(NuvioTheme.skin.parts.rowCorner),
    rest: Color = Color.Transparent,
    edge: BorderStroke? = null
): Modifier {
    // A row filled at rest is a card, with the theme's light edge (skinCard).
    val rim = NuvioTheme.skin.controlRim?.takeIf { rest != Color.Transparent }?.let { BorderStroke(NuvioTheme.spacing.hairline, it) }
    return clip(shape)
        .background(if (focused) NuvioTheme.colors.FocusBackground else rest)
        .border(if (focused) skinControlRing(NuvioTheme.spacing.xxs) else edge ?: rim ?: BorderStroke(NuvioTheme.spacing.xxs, Color.Transparent), shape)
}

/** The screen's own density, on pages that are laid out larger or smaller than Nuvio's: shared parts keep Nuvio's size there. */
val LocalNuvioDensity = compositionLocalOf<Density?> { null }

/**
 * The heading over a row or a section of a page, with an optional line under it. [small] is for pages with many short
 * rows (Sports). Panels, dialogs and Settings use [NuvioGroupHeading].
 */
@Composable
fun NuvioSectionHeading(text: String, modifier: Modifier = Modifier, subtitle: String? = null, small: Boolean = false, maxLines: Int = 1) {
    CompositionLocalProvider(LocalDensity provides (LocalNuvioDensity.current ?: LocalDensity.current)) {
        Column(modifier) {
            Text(
                text = text,
                style = if (small) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = NuvioTheme.colors.TextPrimary,
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.spokenHeading()
            )
            if (!subtitle.isNullOrBlank()) Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = NuvioTheme.colors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = NuvioTheme.spacing.xxs)
            )
        }
    }
}
