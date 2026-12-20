package com.nuvio.tv.youtube

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.tv.ui.theme.NuvioTheme

/** Gap between a header chip and the ring that shows the remote is on it. */
internal val CHIP_FOCUS_GAP = 3.dp

/** How wide the tab strip's faded edges are; a focused tab is kept clear of them. */
internal val TAB_FADE_WIDTH = 48.dp

/** A focused header chip's ring: Nuvio's focus ring, in the appearance colour, a small gap outside the chip. */
@Composable
private fun Modifier.chipFocusRing(focused: Boolean, shape: androidx.compose.ui.graphics.Shape): Modifier =
    border(
        if (focused) NuvioTheme.focusRing.border(NuvioTheme.spacing.xxs) else BorderStroke(NuvioTheme.spacing.xxs, Color.Transparent),
        shape
    ).padding(CHIP_FOCUS_GAP)

/**
 * A header tab. The one you're on is always white (not the accent); the remote's place is the ring around a tab.
 * With [stopHeldLeft], Left held down stops here (the first tab) instead of carrying on into the side menu; a fresh
 * press still goes on.
 */
@Composable
internal fun TabChip(
    label: String,
    selected: Boolean,
    focusRequester: FocusRequester? = null,
    upFocusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null,
    onDownKey: (() -> Unit)? = null,
    stopHeldLeft: Boolean = false,
    /** Fill behind an unselected chip; the tab row leaves it clear, a stand-alone button sets one. */
    restColor: Color = Color.Transparent,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(50)
    Box(
        Modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .focusProperties {
                if (upFocusRequester != null) up = upFocusRequester
                if (downFocusRequester != null) down = downFocusRequester
            }
            .onPreviewKeyEvent { event ->
                if (onDownKey != null && event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) {
                    onDownKey()
                    true
                } else if (stopHeldLeft && event.type == KeyEventType.KeyDown && event.key == Key.DirectionLeft &&
                    event.nativeKeyEvent.repeatCount > 0
                ) {
                    true
                } else {
                    false
                }
            }
            .onFocusChanged { focused = it.isFocused }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .chipFocusRing(focused, shape)
            .clip(shape)
            .background(if (selected) NuvioTheme.colors.TextPrimary else restColor)
            .padding(horizontal = 14.dp, vertical = 7.dp)
    ) {
        Text(
            label,
            color = when {
                selected -> NuvioTheme.colors.Background
                focused || restColor != Color.Transparent -> NuvioTheme.colors.TextPrimary
                else -> NuvioTheme.colors.TextSecondary
            },
            style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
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
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .focusProperties { if (downFocusRequester != null) down = downFocusRequester }
            .onFocusChanged { focused = it.isFocused; onFocusChange?.invoke(it.isFocused) }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .chipFocusRing(focused, CircleShape)
            .size(44.dp)
            .clip(CircleShape)
            .background(CardBg),
        contentAlignment = Alignment.Center
    ) {
        if (pictureUrl != null) {
            coil3.compose.AsyncImage(
                model = pictureUrl,
                contentDescription = label,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(icon, contentDescription = label, tint = NuvioTheme.colors.TextPrimary, modifier = Modifier.size(22.dp))
        }
    }
}

/** Fades the tab strip's edge on each side that has more tabs beyond it; the fades come and go as you scroll. */
@Composable
internal fun Modifier.tabStripEdgeFade(state: ScrollState): Modifier {
    val moreBefore by remember(state) { derivedStateOf { state.value > 0 } }
    val moreAfter by remember(state) { derivedStateOf { state.value < state.maxValue } }
    val start by animateFloatAsState(if (moreBefore) 1f else 0f, tween(220), label = "tabFadeStart") // theme-check: ok (animation label)
    val end by animateFloatAsState(if (moreAfter) 1f else 0f, tween(220), label = "tabFadeEnd") // theme-check: ok (animation label)
    return graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            if (start <= 0f && end <= 0f) return@drawWithContent
            val edge = (TAB_FADE_WIDTH.toPx() / size.width).coerceAtMost(0.5f)
            val opaque = Color.Black // theme-check: ok (a mask, not a colour on screen)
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
}
