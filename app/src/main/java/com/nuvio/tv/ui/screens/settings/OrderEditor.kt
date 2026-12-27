package com.nuvio.tv.ui.screens.settings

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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.mobile.mobileTap
import com.nuvio.tv.mobile.touchHint
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.spokenActions
import com.nuvio.tv.youtube.YtTab
import com.nuvio.tv.ui.components.nuvioRowLook
import com.nuvio.tv.ui.components.skinControlRing

/**
 * Puts a short list (nuTube's tabs) in the order you want, in Nuvio's dialog. The list handles the
 * remote itself: Up and Down choose an item, OK picks it up, Up and Down then move it, OK puts it down, and Back
 * closes the dialog. Items [isHidden] says are switched off are dimmed and marked.
 */
@Composable
internal fun <T : Enum<T>> OrderEditor(
    title: String,
    subtitle: String,
    order: List<T>,
    label: @Composable (T) -> String,
    isHidden: (T) -> Boolean,
    onChange: (List<T>) -> Unit,
    onDone: () -> Unit
) {
    val focus = remember { FocusRequester() }
    val listState = rememberLazyListState()
    var selected by remember { mutableIntStateOf(0) }
    var grabbed by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    // The list follows the highlighted item, scrolling only when it isn't fully in view.
    LaunchedEffect(selected) {
        val info = listState.layoutInfo
        val row = info.visibleItemsInfo.firstOrNull { it.index == selected }
        if (row == null || row.offset < 0 || row.offset + row.size > info.viewportEndOffset) {
            listState.animateScrollToItem(selected)
        }
    }

    // Up and Down move a highlight that TalkBack doesn't follow, so the list says where it is after each press.
    val moving = stringResource(R.string.iptv_gx_a11y_moving)
    val current = order.getOrNull(selected)?.let { stringResource(R.string.a11y_list_position, label(it), selected + 1, order.size) }.orEmpty()
    val moveUp = stringResource(R.string.cd_move_up)
    val moveDown = stringResource(R.string.cd_move_down)
    fun move(from: Int, to: Int) {
        if (to !in order.indices) return
        onChange(order.toMutableList().also { it.add(to, it.removeAt(from)) })
        selected = to
    }

    NuvioDialog(
        onDismiss = onDone,
        title = title,
        subtitle = subtitle
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 340.dp)
                .focusRequester(focus)
                .focusable() // theme-check: ok: the list takes the keys; every row in it takes a finger
                .semantics {
                    contentDescription = if (grabbed) "$moving. $current" else current
                    liveRegion = LiveRegionMode.Polite
                }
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
            itemsIndexed(order, key = { _, item -> item.name }) { index, item ->
                val isSelected = index == selected
                val isGrabbed = isSelected && grabbed
                val shape = RoundedCornerShape(NuvioTheme.radii.lg)
                val dimmed = isHidden(item)
                val press = { // Phone: tap a tab to pick it up, then the place it goes
                    if (grabbed && index != selected) {
                        onChange(order.toMutableList().also { it.add(index, it.removeAt(selected)) })
                        grabbed = false
                    } else grabbed = index != selected || !grabbed
                    selected = index
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .mobileTap(onClick = press)
                        .semantics(mergeDescendants = true) {
                            role = Role.Button
                            if (isGrabbed) stateDescription = moving
                            onClick { press(); true }
                        }
                        .spokenActions(moveUp to { move(index, index - 1) }, moveDown to { move(index, index + 1) })
                        .nuvioRowLook(
                            focused = isSelected && !isGrabbed,
                            shape = shape,
                            rest = if (isGrabbed) NuvioTheme.colors.Secondary else NuvioTheme.colors.BackgroundCard,
                            edge = if (isGrabbed) skinControlRing(NuvioTheme.spacing.xxs, filled = true) else null // theme-check: ok: the row being moved keeps its accent
                        )
                        .padding(horizontal = NuvioTheme.spacing.md, vertical = NuvioTheme.spacing.sm),
                    horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val textColor = when {
                        isGrabbed -> NuvioTheme.colors.OnSecondary
                        dimmed -> NuvioTheme.colors.TextTertiary
                        else -> NuvioTheme.colors.TextPrimary
                    }
                    Text("${index + 1}", color = textColor, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        if (dimmed) stringResource(R.string.nutube_tab_hidden, label(item)) else label(item),
                        color = textColor,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (isGrabbed) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier.weight(1f)
                    )
                    if (isGrabbed) Text("▲ ▼", color = textColor, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.clearAndSetSemantics {})
                }
            }
        }
    }
}
