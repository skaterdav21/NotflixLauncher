package com.nuvio.tv.youtube

import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import com.nuvio.tv.ui.components.NuvioRoundButton
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.tv.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.nuvio.tv.ui.components.distanceToEnd
import com.nuvio.tv.ui.components.distanceToStart

/** Room round a header button, for its lift. */
internal val CHIP_FOCUS_GAP = 3.dp

/** How wide the tab strip's faded edges are; a focused tab is kept clear of them. */
internal val TAB_FADE_WIDTH = 48.dp

/**
 * A header tab, drawn as Nuvio's tab (ui/components/NuvioTabs.kt) with nuTube's focus wiring on top.
 */
@Composable
internal fun TabChip(
    label: String,
    selected: Boolean,
    focusRequester: FocusRequester? = null,
    upFocusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null,
    onDownKey: (() -> Unit)? = null,
    /** Holding OK; a plain press still runs [onClick]. */
    onLongClick: (() -> Unit)? = null,
    /** Goes first, so a tab being moved (YouTubeTabMenu.kt) gets the keys before the hold-to-open handling. */
    modifier: Modifier = Modifier,
    /** False for a strip of long names (suggestions, Pinned): see [com.nuvio.tv.ui.components.NuvioTab]. */
    lift: Boolean = true,
    /** A row under the tabs (Pinned, suggestions): the smaller tab every page uses there. */
    second: Boolean = false,
    onClick: () -> Unit
) {
    // A hold is the OK key's long-press repeat; its release must not also select the tab.
    var held by remember { mutableStateOf(false) }
    var longFired by remember { mutableStateOf(false) }
    // The open tab can be past the strip's edge as the page opens (nuTube remembers it), or after a tap in a menu.
    val inView = remember { BringIntoViewRequester() }
    if (selected) LaunchedEffect(Unit) {
        withFrameNanos { }
        inView.bringIntoView()
    }
    val wired = modifier
            .bringIntoViewRequester(inView)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .focusProperties {
                if (upFocusRequester != null) up = upFocusRequester
                if (downFocusRequester != null) down = downFocusRequester
            }
            .onFocusChanged { if (!it.isFocused) { held = false; longFired = false } }
            .onPreviewKeyEvent { event ->
                val isOk = event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter
                if (onLongClick != null && isOk) {
                    when (event.type) {
                        KeyEventType.KeyDown -> when {
                            event.nativeKeyEvent.flags and android.view.KeyEvent.FLAG_LONG_PRESS != 0 -> {
                                longFired = true
                                onLongClick()
                            }
                            event.nativeKeyEvent.repeatCount == 0 -> { held = true; longFired = false }
                        }
                        KeyEventType.KeyUp -> {
                            if (held && !longFired) onClick()
                            held = false
                            longFired = false
                        }
                    }
                    return@onPreviewKeyEvent true
                }
                if (onDownKey != null && event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) {
                    onDownKey()
                    true
                } else {
                    false
                }
            }
    if (second) com.nuvio.tv.ui.components.NuvioSubTab(label, selected, onClick, wired, onLongClick = onLongClick, lift = lift)
    else com.nuvio.tv.ui.components.NuvioTab(text = label, selected = selected, onClick = onClick, onLongClick = onLongClick, modifier = wired, lift = lift)
}

/** A round, focusable icon button, for the remote's header actions. A [pictureUrl] fills the circle in place of the icon. */
@Composable
internal fun IconChip(
    icon: ImageVector,
    label: String,
    focusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null,
    onFocusChange: ((Boolean) -> Unit)? = null,
    pictureUrl: String? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    NuvioRoundButton(
        icon, label, onClick,
        modifier
            .padding(CHIP_FOCUS_GAP)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .focusProperties { if (downFocusRequester != null) down = downFocusRequester }
            .onFocusChanged { onFocusChange?.invoke(it.isFocused) },
        content = pictureUrl?.let { picture ->
            {
                // A little smaller than the button, so the highlight shows round it.
                coil3.compose.AsyncImage(
                    model = picture,
                    contentDescription = label,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.size(com.nuvio.tv.ui.components.NUVIO_TAB_ROUND - CHIP_FOCUS_GAP * 2).clip(CircleShape)
                )
            }
        },
    )
}

/** Fades the tab strip's edge on each side that has more tabs beyond it, by how far it can still scroll that way. */
internal fun Modifier.tabStripEdgeFade(state: ScrollState): Modifier =
    tabStripEdgeFade(before = { state.value.toFloat() }, after = { (state.maxValue - state.value).toFloat() })

/** The same fade for a lazy row, at full strength once the row's end padding is used up: from there on a tab is cut by the edge. */
internal fun Modifier.tabStripEdgeFade(state: LazyListState): Modifier =
    tabStripEdgeFade(before = state::distanceToStart, after = state::distanceToEnd, full = {
        state.layoutInfo.afterContentPadding.toFloat().takeIf { it > 0f } ?: TAB_FADE_WIDTH.toPx()
    })

/** [before] and [after]: how far the strip can still scroll each way, in pixels. From [full] pixels on, the edge is fully faded. */
private fun Modifier.tabStripEdgeFade(before: () -> Float, after: () -> Float, full: Density.() -> Float = { TAB_FADE_WIDTH.toPx() }): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val width = TAB_FADE_WIDTH.toPx()
            val start = (before() / full()).coerceIn(0f, 1f)
            val end = (after() / full()).coerceIn(0f, 1f)
            if (start <= 0f && end <= 0f) return@drawWithContent
            val edge = (width / size.width).coerceAtMost(0.5f)
            val opaque = NuTubeColors.Shade // theme-check: ok (a mask, not a colour on screen)
            drawRect(
                Brush.horizontalGradient(
                    0f to opaque.copy(alpha = 1f - start),
                    edge to opaque,
                    1f - edge to opaque,
                    1f to opaque.copy(alpha = 1f - end)
                ),
                blendMode = BlendMode.DstIn
            )
        }
