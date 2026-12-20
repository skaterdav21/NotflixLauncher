package com.nuvio.tv.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.youtube.YtTab

/**
 * Puts the nuTube tabs in the order you want, in Nuvio's dialog. The list handles the remote itself: Up and Down
 * choose a tab, OK picks it up, Up and Down then move it, OK puts it down, and Back closes the dialog.
 */
@Composable
internal fun TabOrderEditor(
    order: List<YtTab>,
    hidden: Set<String>,
    onChange: (List<YtTab>) -> Unit,
    onDone: () -> Unit
) {
    val focus = remember { FocusRequester() }
    val listState = rememberLazyListState()
    var selected by remember { mutableIntStateOf(0) }
    var grabbed by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    // The list follows the highlighted tab, scrolling only when it isn't fully in view.
    LaunchedEffect(selected) {
        val info = listState.layoutInfo
        val row = info.visibleItemsInfo.firstOrNull { it.index == selected }
        if (row == null || row.offset < 0 || row.offset + row.size > info.viewportEndOffset) {
            listState.animateScrollToItem(selected)
        }
    }

    NuvioDialog(
        onDismiss = onDone,
        title = stringResource(R.string.onetube_settings_change_the_order),
        subtitle = stringResource(R.string.launcher_mx_tab_order_hint)
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 340.dp)
                .focusRequester(focus)
                .focusable()
                .onPreviewKeyEvent { e ->
                    val handled = when (e.key) {
                        Key.DirectionDown, Key.DirectionUp, Key.DirectionLeft, Key.DirectionRight,
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> true
                        else -> false
                    }
                    if (handled && e.type == KeyEventType.KeyDown) {
                        when (e.key) {
                            Key.DirectionDown -> if (selected < order.lastIndex) {
                                if (grabbed) onChange(order.toMutableList().also { it.add(selected + 1, it.removeAt(selected)) })
                                selected += 1
                            }
                            Key.DirectionUp -> if (selected > 0) {
                                if (grabbed) onChange(order.toMutableList().also { it.add(selected - 1, it.removeAt(selected)) })
                                selected -= 1
                            }
                            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> grabbed = !grabbed
                            else -> Unit
                        }
                    }
                    handled
                },
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs)
        ) {
            itemsIndexed(order, key = { _, tab -> tab.name }) { index, tab ->
                val isSelected = index == selected
                val isGrabbed = isSelected && grabbed
                val shape = RoundedCornerShape(NuvioTheme.radii.lg)
                val isHidden = tab.name in hidden
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(
                            when {
                                isGrabbed -> NuvioTheme.colors.Secondary
                                isSelected -> NuvioTheme.colors.FocusBackground
                                else -> NuvioTheme.colors.BackgroundCard
                            }
                        )
                        .then(
                            if (isSelected) Modifier.border(NuvioTheme.focusRing.border(NuvioTheme.spacing.xxs), shape)
                            else Modifier.border(NuvioTheme.spacing.xxs, Color.Transparent, shape)
                        )
                        .padding(horizontal = NuvioTheme.spacing.md, vertical = NuvioTheme.spacing.sm),
                    horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val textColor = when {
                        isGrabbed -> NuvioTheme.colors.OnSecondary
                        isHidden -> NuvioTheme.colors.TextTertiary
                        else -> NuvioTheme.colors.TextPrimary
                    }
                    Text("${index + 1}", color = textColor, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        if (isHidden) stringResource(R.string.onetube_tab_hidden, stringResource(tab.titleRes))
                        else stringResource(tab.titleRes),
                        color = textColor,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (isGrabbed) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier.weight(1f)
                    )
                    if (isGrabbed) Text("▲ ▼", color = textColor, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
