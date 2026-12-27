package com.nuvio.tv.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import com.nuvio.tv.mobile.mobileTap
import com.nuvio.tv.ui.theme.NuvioTheme

/*
 * What stands at the end of a row in Nuvio's lists of add-ons, catalogs, collections and folders (docs/THEME.md,
 * "Shared parts"): move, edit and delete, a choice of a few, and a switch that is highlighted on its own.
 */

/**
 * A button in a row, with the row's corners. [selected]: the choice in use. [strong]: filled with the accent (the main
 * action, or the row being moved). [focusInk]: what stands on it while highlighted (red on a delete button).
 */
@Composable
fun NuvioRowButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
    strong: Boolean = false,
    fill: Color = NuvioTheme.colors.BackgroundCard,
    ink: Color = NuvioTheme.colors.TextSecondary,
    focusInk: Color = NuvioTheme.colors.FocusContent,
    /** False: Classic draws no ring round it; the other themes do. */
    classicRing: Boolean = true,
    lift: Boolean = true,
    /** The row's corners; a button that stands on its own in a dialog takes `skinControlShape()`. */
    shape: Shape = skinShape(NuvioTheme.skin.parts.rowCorner),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit
) {
    var width by remember { mutableStateOf(0.dp) }
    val density = LocalDensity.current
    val ring = if (classicRing || NuvioTheme.skin.controlFocusRing != null) {
        Border(skinControlRing(NuvioTheme.spacing.xxs, filled = strong), shape = shape)
    } else Border.None
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .onSizeChanged { width = with(density) { it.width.toDp() } }
            .then(if (enabled) Modifier.mobileTap(onClick = onClick) else Modifier),
        colors = ButtonDefaults.colors(
            containerColor = when {
                strong -> NuvioTheme.colors.Secondary
                selected -> NuvioTheme.colors.Secondary.copy(alpha = 0.3f)
                else -> fill
            },
            contentColor = when {
                strong -> NuvioTheme.colors.OnSecondary
                selected -> NuvioTheme.colors.Secondary
                else -> ink
            },
            focusedContainerColor = if (strong) NuvioTheme.colors.SecondaryVariant else NuvioTheme.colors.FocusBackground,
            focusedContentColor = if (strong) NuvioTheme.colors.OnSecondary else focusInk
        ),
        border = ButtonDefaults.border(
            border = if (selected) Border(BorderStroke(NuvioTheme.spacing.xxs, NuvioTheme.colors.Secondary), shape = shape) else skinControlBorder(shape),
            focusedBorder = ring,
            focusedDisabledBorder = tvReorderDisabledFocusBorder(shape)
        ),
        shape = ButtonDefaults.shape(shape),
        contentPadding = contentPadding,
        scale = ButtonDefaults.scale(focusedScale = if (lift) nuvioLift(width) else 1f),
        content = content
    )
}

/** A switch that is highlighted on its own, in a row with more buttons. [label] is what a screen reader says. */
@Composable
fun NuvioSwitchButton(
    on: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    enabled: Boolean = true
) {
    val shape = skinShape(NuvioTheme.skin.parts.rowCorner)
    Surface(
        onClick = onToggle,
        modifier = modifier
            .mobileTap(onClick = onToggle)
            .semantics {
                role = Role.Switch
                if (label != null) contentDescription = label
                toggleableState = if (on) ToggleableState.On else ToggleableState.Off
            },
        colors = ClickableSurfaceDefaults.colors(containerColor = Color.Transparent, focusedContainerColor = NuvioTheme.colors.FocusBackground),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(skinControlRing(NuvioTheme.spacing.xxs), shape = shape)),
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f)
    ) {
        Box(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), contentAlignment = Alignment.Center) { NuvioSwitch(on, enabled = enabled) }
    }
}
