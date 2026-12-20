@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.components

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.layout.Arrangement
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
import com.nuvio.tv.ui.theme.NuvioTheme

/*
 * Nuvio's long-press menu (docs/THEME.md): a NuvioDialog with the item's name, then one Nuvio button per action,
 * as upstream's Profile Options draws it. Every long-press menu uses it, so they all look alike.
 */

/**
 * A long-press menu. The rows scroll (focus carries them) when there are more than fit. NuvioDialog ignores the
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
    NuvioDialog(
        onDismiss = onDismiss,
        title = title,
        subtitle = subtitle,
        width = Dp.Unspecified, // as wide as its longest row
        suppressFirstKeyUp = suppressFirstKeyUp
    ) {
        details?.invoke(this)
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                // Room for the focused button, which grows a little: the scroll clips at its edges.
                .padding(vertical = NuvioTheme.spacing.sm)
                .onPreviewKeyEvent { event ->
                    val native = event.nativeKeyEvent
                    if (onHome == null || native.keyCode != AndroidKeyEvent.KEYCODE_HOME) return@onPreviewKeyEvent false
                    if (native.action == AndroidKeyEvent.ACTION_UP) onHome()
                    true
                },
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
            content = content
        )
    }
}

/** A small heading over a group of rows. */
@Composable
fun NuvioMenuHeading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = NuvioTheme.colors.TextSecondary,
        modifier = Modifier.padding(top = NuvioTheme.spacing.sm)
    )
}

/** One action: a Nuvio button. [value] shows at its end; [description] is one short line under the label. */
@Composable
fun NuvioMenuRow(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    value: String? = null,
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    description: String? = null
) {
    Button(
        onClick = onClick,
        onLongClick = onLongClick,
        enabled = enabled,
        // TV buttons take no touch: a finger on the phone goes through mobileTap.
        modifier = modifier.fillMaxWidth()
            .then(if (enabled) Modifier.mobileTap(onClick = onClick, onLongPress = onLongClick) else Modifier),
        colors = ButtonDefaults.colors(
            containerColor = NuvioTheme.colors.BackgroundCard,
            contentColor = NuvioTheme.colors.TextPrimary
        )
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
