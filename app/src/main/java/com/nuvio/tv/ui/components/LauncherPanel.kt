@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.runtime.Composable
import androidx.compose.ui.input.key.onPreviewKeyEvent
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.nuvio.tv.ui.theme.NuvioTheme

/*
 * The panel look for the launcher's own popups (the app menu, Change icon, the phone setup). One rounded row
 * per option: an icon, a short label and, at the right, its value in small capitals; optionally one short line under
 * the label. Settings → Launcher uses Nuvio's own settings rows instead, to match the other settings pages.
 */

private val RowShape = RoundedCornerShape(14.dp)
// The glass's colour, solid. Rows are painted solid on it (only the window is see-through), in the tints they had.
private val GlassBase = Color(0xFF16191E)
private val RowFill = Color.White.copy(alpha = 0.05f).compositeOver(GlassBase)
private val RowEdge = Color.White.copy(alpha = 0.07f).compositeOver(GlassBase)
private val IconFill = Color.White.copy(alpha = 0.08f).compositeOver(RowFill)
private val ValueColor = Color(0xFFAEB7C3)
private val OverlineColor = Color(0xFF8D97A4)

/** The panel's title, with an optional small overline (APPEARANCE, APP) and something at its left (an app icon). */
@Composable
fun LauncherPanelHeader(title: String, overline: String? = null, leading: (@Composable () -> Unit)? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        leading?.invoke()
        Column {
            Text(title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (overline != null) {
                Text(overline.uppercase(), color = OverlineColor, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp)
            }
        }
    }
}

/** The gear panel's dark glass: near-black grey, slightly see-through. Long-hold menus use it too. */
val LauncherGlass = GlassBase.copy(alpha = 0.90f)

/**
 * A long-hold menu: the item's name, then one [LauncherRow] per action, scrolling (focus carries it) when there are
 * more than fit. Every long-hold menu uses it (apps, posters, Continue Watching, episodes, Live TV), so they all look
 * alike. NuvioDialog underneath ignores the select key still down from the long-press. [onHome]: Home was pressed.
 */
@Composable
fun LauncherMenuDialog(
    title: String,
    onDismiss: () -> Unit,
    /** A small line under the name (what Play would do: "Resume S1E3"). */
    subtitle: String? = null,
    onHome: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    NuvioDialog(
        onDismiss = onDismiss, title = "", width = Dp.Unspecified, // as wide as its longest row
        containerBrush = androidx.compose.ui.graphics.SolidColor(LauncherGlass),
        containerBorderColor = Color.White.copy(alpha = 0.12f)
    ) {
        LauncherPanelHeader(title = title, overline = subtitle)
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .onPreviewKeyEvent { event ->
                    val native = event.nativeKeyEvent
                    if (onHome == null || native.keyCode != AndroidKeyEvent.KEYCODE_HOME) return@onPreviewKeyEvent false
                    if (native.action == AndroidKeyEvent.ACTION_UP) onHome()
                    true
                },
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm),
            content = content
        )
    }
}

/** A small heading over a group of rows. */
@Composable
fun LauncherSectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        color = OverlineColor,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.2.sp,
        modifier = modifier.padding(start = 4.dp, top = 14.dp, bottom = 2.dp)
    )
}

/** One option. [value] shows at the right in small capitals; [chevron] marks a row that opens something. */
@Composable
fun LauncherRow(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    value: String? = null,
    chevron: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    /** One short line under the label: what the option does. */
    description: String? = null,
    valueContent: (@Composable () -> Unit)? = null
) {
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth().heightIn(min = 52.dp),
        shape = ClickableSurfaceDefaults.shape(RowShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = RowFill,
            contentColor = NuvioTheme.colors.TextPrimary,
            focusedContainerColor = NuvioTheme.colors.FocusRing.copy(alpha = 0.14f).compositeOver(GlassBase),
            focusedContentColor = Color.White,
            disabledContainerColor = GlassBase
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, RowEdge), shape = RowShape),
            focusedBorder = Border(BorderStroke(2.dp, NuvioTheme.colors.FocusRing), shape = RowShape)
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 12.dp, vertical = if (description != null) 9.dp else 0.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (icon != null) {
                Box(
                    Modifier.size(32.dp).background(IconFill, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) { Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp)) }
            } else {
                Spacer(Modifier.width(4.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    label,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (description != null) {
                    Text(description, color = ValueColor, fontSize = 12.5.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 2.dp))
                }
            }
            when {
                valueContent != null -> valueContent()
                value != null -> ValueText(value)
            }
            if (chevron) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = ValueColor, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun ValueText(text: String) {
    Text(text.uppercase(), color = ValueColor, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp, maxLines = 1)
}
