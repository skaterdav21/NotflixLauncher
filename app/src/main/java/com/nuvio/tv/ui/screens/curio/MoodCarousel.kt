package com.nuvio.tv.ui.screens.curio

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.nuvio.tv.core.curio.CurioMood
import kotlin.math.abs

/** How many moods either side of the highlighted one are drawn. The rest are off screen. */
private const val VISIBLE_SIDE = 3

/** How far apart the labels sit along the flat line. */
private val LabelSpacing = 165.dp

/** Width of one label's focus rectangle. */
private val LabelWidth = 150.dp

/** The focus rectangle: softly rounded, not a pill. */
private val FocusShape = RoundedCornerShape(8.dp)

/** Height of the mood row. Kept short so the page has room for the hero and posters. */
private val RowHeight = 34.dp

/**
 * The mood picker as a flat, endless line of labels.
 *
 * The highlighted mood sits in the middle inside a solid focus rectangle; the others are plain text on
 * the same straight line, fading as they go further out. Left and right go round in both directions
 * with no end, so the last mood leads straight back to the first. Left and right only move the
 * highlight and apply it straight away, so the shelf follows the mood as it moves. OK applies the
 * highlighted mood too. Up and down are left alone so focus still moves to the rest of the page.
 */
@Composable
fun MoodCarousel(
    selected: CurioMood,
    labels: Map<CurioMood, String>,
    onApply: (CurioMood) -> Unit,
    modifier: Modifier = Modifier,
) {
    val moods = CurioMood.entries
    val count = moods.size
    var highlight by remember { mutableStateOf(moods.indexOf(selected).coerceAtLeast(0)) }
    LaunchedEffect(selected) {
        highlight = moods.indexOf(selected).coerceAtLeast(0)
    }
    // The glow and glass box show only while focus is on this row, so the row shows where focus is.
    var rowFocused by remember { mutableStateOf(false) }

    Box(
        modifier
            .fillMaxWidth()
            .height(RowHeight)
            // onFocusChanged has to sit before focusable(), so it watches the row's own focus (as the poster cards do).
            .onFocusChanged { rowFocused = it.hasFocus }
            .focusable()
            // The glow is drawn by the row itself, behind the centre label, the same way the posters draw theirs.
            .drawBehind {
                if (rowFocused) {
                    val w = LabelWidth.toPx()
                    val h = RowHeight.toPx()
                    drawFocusHaloAround(
                        left = (size.width - w) / 2f,
                        top = (size.height - h) / 2f,
                        width = w,
                        height = h,
                    )
                }
            }
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (event.key) {
                    Key.DirectionLeft -> {
                        highlight = (highlight - 1 + count) % count
                        onApply(moods[highlight])
                        true
                    }
                    Key.DirectionRight -> {
                        highlight = (highlight + 1) % count
                        onApply(moods[highlight])
                        true
                    }
                    Key.Enter, Key.DirectionCenter -> {
                        onApply(moods[highlight])
                        true
                    }
                    else -> false
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        moods.forEachIndexed { index, mood ->
            val offset = wrappedOffset(index, highlight, count)
            if (abs(offset) <= VISIBLE_SIDE) {
                MoodLabel(
                    label = labels[mood].orEmpty(),
                    distance = offset,
                )
            }
        }
    }
}

/**
 * Where a mood sits around the ring, relative to the highlight, in the range -count/2..count/2.
 * Wrapping this is what makes the carousel endless: the mood past the last one is the first.
 */
private fun wrappedOffset(index: Int, highlight: Int, count: Int): Int {
    var d = (index - highlight) % count
    if (d > count / 2) d -= count
    if (d < -count / 2) d += count
    return d
}

@Composable
private fun BoxScope.MoodLabel(
    label: String,
    distance: Int,
) {
    val position by animateFloatAsState(
        targetValue = distance.toFloat(),
        animationSpec = tween(durationMillis = 320),
        label = "mood-position",
    )
    val side = abs(position)
    // How much of the focus rectangle is showing: full at the centre, gone once a label has moved off it.
    val focus = (1f - side).coerceIn(0f, 1f)

    Box(
        Modifier
            .align(Alignment.Center)
            .zIndex(10f - side)
            .graphicsLayer {
                // Flat: labels only slide along the line and fade. No scale, no turn, no perspective.
                translationX = position * LabelSpacing.toPx()
                alpha = (1f - 0.35f * side).coerceIn(0.3f, 1f)
            }
            .height(RowHeight)
            .width(LabelWidth)
            .clip(FocusShape)
            // Only the selected mood carries the glass rectangle. The others are plain text, with no box at rest.
            .background(Color.White.copy(alpha = 0.15f * focus), FocusShape)
            .border(1.dp, Color.White.copy(alpha = 0.7f * focus), FocusShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = Color.White,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}
