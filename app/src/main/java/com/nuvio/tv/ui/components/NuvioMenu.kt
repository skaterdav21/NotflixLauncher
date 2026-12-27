@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.components

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.mobile.mobileTap
import com.nuvio.tv.ui.theme.NuvioButtonColors
import com.nuvio.tv.ui.theme.NuvioTheme

/*
 * Nuvio's long-press menu (docs/THEME.md): a NuvioDialog with the item's name, then one Nuvio button per action,
 * as upstream's Profile Options draws it. Every long-press menu uses it, so they all look alike.
 */

/**
 * A menu of actions: over the page, or dropping down from the [MenuButton] that opened it. The rows scroll (focus carries them) when there are more than fit. NuvioDialog ignores the
 * select key still down from the long-press. [onHome]: Home was pressed.
 */
@Composable
fun NuvioMenuDialog(
    title: String,
    onDismiss: () -> Unit,
    /** A line under the name (what Play would do: "Resume S1E3"). */
    subtitle: String? = null,
    onHome: (() -> Unit)? = null,
    /** More under the name, before the rows (a second line, status badges). */
    details: (@Composable ColumnScope.() -> Unit)? = null,
    /** False when the menu was not opened by a held select key (nothing to swallow). */
    suppressFirstKeyUp: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    val onKey = Modifier.onPreviewKeyEvent { event ->
        val native = event.nativeKeyEvent
        if (onHome == null || native.keyCode != AndroidKeyEvent.KEYCODE_HOME) return@onPreviewKeyEvent false
        if (native.action == AndroidKeyEvent.ACTION_UP) onHome()
        true
    }
    // Opened by a button: it drops down from it.
    val from = remember { MenuButtonSpot.take() }
    if (from != null) return DropDownFrom(from, title, subtitle, onDismiss) {
        if (details != null) Column(Modifier.padding(horizontal = NuvioTheme.skin.parts.panelRoom), content = details)
        DropDownRows(onKey, content)
    }
    NuvioDialog(
        onDismiss = onDismiss,
        title = title,
        subtitle = subtitle,
        width = NuvioMenuWidth,
        suppressFirstKeyUp = suppressFirstKeyUp
    ) {
        details?.invoke(this)
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                // Room for the focused button, which grows a little: the scroll clips at its edges.
                .padding(vertical = NuvioTheme.spacing.sm)
                .then(onKey),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.skin.parts.menuGap),
            content = content
        )
    }
}

/**
 * How wide every menu and pick list is, so going from one into the next never makes the window jump. A TV draws an
 * ordinary dialog no wider than this, so a larger number would only widen those that fill the screen (Live TV's).
 */
val NuvioMenuWidth = 440.dp

/** A small heading over a group of rows. */
@Composable
fun NuvioMenuHeading(text: String) = NuvioGroupHeading(text)

/** The most a row [width] wide may grow with the highlight: its ends stay inside the room at a dialog's sides. */
internal fun menuRowLift(width: Dp): Float = if (width <= 0.dp) 1f else 1f + MENU_ROW_ROOM * 2 / width

/** How far a highlighted row may reach over each of its ends. */
private val MENU_ROW_ROOM = 14.dp

/**
 * One action: a Nuvio button. [value] shows at its end; [description] is one short line under the label;
 * [leading] is a channel's logo or a flag in front of it (never an icon).
 */
@Composable
fun NuvioMenuRow(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    value: String? = null,
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    description: String? = null,
    leading: (@Composable () -> Unit)? = null,
    /** How much it grows with the highlight: less for a row that fills a panel, which would cut off its sides. */
    focusedScale: Float = 1.1f
) {
    var width by remember { mutableStateOf(0.dp) }
    val density = LocalDensity.current
    Button(
        onClick = onClick,
        onLongClick = onLongClick,
        enabled = enabled,
        interactionSource = rememberFocusFromStart(),
        // TV buttons take no touch: a finger on the phone goes through mobileTap.
        modifier = modifier.fillMaxWidth()
            .onSizeChanged { width = with(density) { it.width.toDp() } }
            .then(if (enabled) Modifier.mobileTap(onClick = onClick, onLongPress = onLongClick) else Modifier),
        shape = ButtonDefaults.shape(skinControlShape()),
        scale = ButtonDefaults.scale(focusedScale = minOf(focusedScale, NuvioTheme.skin.parts.buttonLift, menuRowLift(width))),
        colors = ButtonDefaults.colors(
            containerColor = NuvioTheme.colors.BackgroundCard,
            contentColor = NuvioTheme.colors.TextPrimary,
            focusedContainerColor = NuvioButtonColors.focusedContainer,
            focusedContentColor = NuvioButtonColors.focusedContent,
            disabledContainerColor = NuvioTheme.colors.DisabledContainer
        )
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (leading != null) {
                Box(Modifier.padding(end = NuvioTheme.spacing.md)) { leading() }
            }
            Column(Modifier.weight(1f)) {
                Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis) // Two lines: a phone is too narrow for the longer ones
                if (description != null) {
                    Text(
                        description,
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalContentColor.current.copy(alpha = 0.7f),
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
            if (value != null) {
                Text(
                    value,
                    style = MaterialTheme.typography.labelMedium,
                    color = LocalContentColor.current.copy(alpha = 0.7f),
                    maxLines = 1,
                    modifier = Modifier.padding(start = NuvioTheme.spacing.md)
                )
            }
        }
    }
}

/** The row of top bar buttons a page's quick settings close round: its place on the screen in pixels, and the buttons again for the panel. */
internal class MenuBar(val place: Rect, val buttons: @Composable () -> Unit)

/** A drop-down round a whole row of buttons ([bar]), which stay where they were; the [title] goes under them. */
@Composable
internal fun NuvioMenuDropDown(title: String, bar: MenuBar, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) = DropDownPanel(
    title, bar.place, onDismiss, titleUnder = true,
    button = { with(LocalDensity.current) { Box(Modifier.size(bar.place.width.toDp(), bar.place.height.toDp())) { bar.buttons() } } },
) { DropDownRows(content = content) }

/** A page's quick settings, dropping down from the round picture that opens them ([anchor], its place on the screen in pixels). */
@Composable
internal fun NuvioMenuDropDown(
    title: String,
    anchor: Rect,
    onDismiss: () -> Unit,
    picture: @Composable () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) = DropDownPanel(
    title, anchor, onDismiss,
    button = { close ->
        Box(
            Modifier.size(with(LocalDensity.current) { anchor.width.toDp() }).skinCard(CircleShape, NuvioTheme.colors.BackgroundCard).clip(CircleShape)
                .pointerInput(close) { detectTapGestures { close() } },
            contentAlignment = Alignment.Center
        ) { picture() }
    },
) { DropDownRows(content = content) }
