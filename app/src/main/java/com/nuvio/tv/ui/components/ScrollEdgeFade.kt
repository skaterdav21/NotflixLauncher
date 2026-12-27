package com.nuvio.tv.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import com.nuvio.tv.ui.theme.NuvioPrimitives
import kotlin.math.roundToInt

/** How long a row's fade is at most: a card to be read whole stays this far from an edge with more behind it. */
internal val ROW_FADE = 48.dp
private val LIST_TOP_FADE = 28.dp

/** As tall as a line of large text, so none is seen half. */
private val LIST_FOOT_FADE = 48.dp

/** Past the empty strip of a scroll arrow: how long the fade into it is. */
private val ARROW_FADE = 16.dp

/** Kept clear beside a highlighted card that rests at the row's start, for its ring and the size it grows by. */
private val HIGHLIGHT_ROOM = 8.dp

/** How far a row's cards may draw above and below it (a lazy row clips them at 30 dp). */
private val CROSS_ROOM = 32.dp

/**
 * A row's cards fade out where they run past its edges instead of being cut off, on each side that has more. A row that keeps
 * the highlighted card at its start gives its own [startPadding]: the fade stays inside it, off that card. Leave it out for a
 * row that scrolls the highlighted card well clear of its edges.
 * It masks, so it is right over artwork too; only the strips at the edges take a layer, and only while something is there.
 * [end] false: the page already fades that side.
 */
fun Modifier.rowEdgeFade(state: LazyListState, startPadding: Dp = ROW_FADE + HIGHLIGHT_ROOM, end: Boolean = true): Modifier = edgeFade(
    start = (startPadding - HIGHLIGHT_ROOM).coerceIn(0.dp, ROW_FADE),
    end = if (end) ROW_FADE else 0.dp,
    vertical = false,
    before = state::distanceToStart,
    after = state::distanceToEnd
)

/** A page's list fades out under the bar above it once it has scrolled, instead of being cut off there. */
fun Modifier.listTopFade(state: LazyListState): Modifier =
    edgeFade(LIST_TOP_FADE, 0.dp, vertical = true, before = state::distanceToStart, after = { 0f })

/** A short list that may just miss fitting (the side menu's pages): fades out at both ends while there is more there. */
fun Modifier.listEdgeFade(state: ScrollState): Modifier = edgeFade(
    LIST_TOP_FADE, LIST_TOP_FADE, vertical = true,
    before = { state.value.toFloat() },
    after = { (state.maxValue - state.value).toFloat() }
)

/** The same for a long text or list with nothing else at its foot (lyrics): its last line fades out instead of being cut in half. */
fun Modifier.listEdgeFade(state: LazyListState): Modifier =
    edgeFade(LIST_TOP_FADE, LIST_FOOT_FADE, vertical = true, before = state::distanceToStart, after = state::distanceToEnd)

/** The same fade for a grid. */
fun Modifier.listTopFade(state: LazyGridState): Modifier = edgeFade(
    LIST_TOP_FADE, 0.dp, vertical = true,
    before = { if (state.firstVisibleItemIndex > 0) Float.POSITIVE_INFINITY else state.firstVisibleItemScrollOffset.toFloat() },
    after = { 0f }
)

/**
 * Keeps the strip where a scroll arrow sits empty: what runs past an edge with more behind it has faded out before it gets
 * there, so the arrow never lies on text. [clear] is that strip's length, the arrow's size and margin.
 */
fun Modifier.scrollArrowRoom(state: ScrollableState, clear: Dp, vertical: Boolean = true): Modifier = edgeFade(
    clear + ARROW_FADE, clear + ARROW_FADE, vertical,
    before = { state.arrowDistance(toStart = true) },
    after = { state.arrowDistance(toStart = false) },
    clear = clear
)

private fun ScrollableState.arrowDistance(toStart: Boolean): Float = when (this) {
    is LazyListState -> if (toStart) distanceToStart() else distanceToEnd()
    is ScrollState -> (if (toStart) value else maxValue - value).toFloat()
    else -> if (if (toStart) canScrollBackward else canScrollForward) Float.POSITIVE_INFINITY else 0f
}

/** How far the list has scrolled from its start, in pixels, while its first item is in sight; without end after that. */
internal fun LazyListState.distanceToStart(): Float =
    if (firstVisibleItemIndex > 0) Float.POSITIVE_INFINITY else firstVisibleItemScrollOffset.toFloat()

/** How far the list can still scroll, in pixels, once its last item is in sight; without end before that. */
internal fun LazyListState.distanceToEnd(): Float {
    val info = layoutInfo
    val last = info.visibleItemsInfo.lastOrNull() ?: return 0f
    if (last.index < info.totalItemsCount - 1) return Float.POSITIVE_INFINITY
    return (last.offset + last.size + info.afterContentPadding - info.viewportEndOffset).toFloat()
}

/**
 * [before] and [after]: how far it can still scroll each way, in pixels. A fade grows in over its own length, or with a
 * [clear] strip at the edge over what is left of it, since an arrow shows there at once.
 */
private fun Modifier.edgeFade(
    start: Dp, end: Dp, vertical: Boolean, before: () -> Float, after: () -> Float, clear: Dp = 0.dp
): Modifier =
    drawWithContent {
        val length = if (vertical) size.height else size.width
        // Whole pixels, so the strips and the middle meet without a seam.
        fun strip(fade: Dp) = fade.toPx().coerceAtMost(length / 2f).roundToInt().toFloat()
        fun strength(distance: Float, strip: Float) = if (strip > 0f) (distance / (strip - clear.toPx()).coerceAtLeast(1f)).coerceIn(0f, 1f) else 0f
        val startStrip = strip(start)
        val endStrip = strip(end)
        val startFade = strength(before(), startStrip)
        val endFade = strength(after(), endStrip)
        if (startFade <= 0f && endFade <= 0f) {
            drawContent()
            return@drawWithContent
        }
        val flipped = !vertical && layoutDirection == LayoutDirection.Rtl
        val nearFade = if (flipped) endFade else startFade
        val farFade = if (flipped) startFade else endFade
        val near = if (nearFade > 0f) (if (flipped) endStrip else startStrip) else 0f
        val far = if (farFade > 0f) (if (flipped) startStrip else endStrip) else 0f
        val middle = area(near, length - far, vertical)
        clipRect(middle.left, middle.top, middle.right, middle.bottom) { this@drawWithContent.drawContent() }
        if (near > 0f) drawFaded(area(0f, near, vertical), vertical, 1f - nearFade, 1f, clear.toPx() / near)
        if (far > 0f) drawFaded(area(length - far, length, vertical), vertical, 1f, 1f - farFade, clear.toPx() / far)
    }

/** From [from] to [to] along the list, with room on both sides of it for what its cards draw outside. */
private fun ContentDrawScope.area(from: Float, to: Float, vertical: Boolean): Rect {
    val room = CROSS_ROOM.toPx()
    return if (vertical) Rect(-room, from, size.width + room, to) else Rect(from, -room, to, size.height + room)
}

/** Draws the content in [area] alone, going from [first] to [last] opacity across it; the outer [hold] part of it is even. */
private fun ContentDrawScope.drawFaded(area: Rect, vertical: Boolean, first: Float, last: Float, hold: Float) {
    val outerFirst = first < last
    val mask = arrayOf(
        (if (outerFirst) hold.coerceIn(0f, 1f) else 0f) to NuvioPrimitives.black.copy(alpha = first),
        (if (outerFirst) 1f else 1f - hold.coerceIn(0f, 1f)) to NuvioPrimitives.black.copy(alpha = last)
    )
    drawContext.canvas.saveLayer(area, Paint())
    clipRect(area.left, area.top, area.right, area.bottom) {
        this@drawFaded.drawContent()
        drawRect(
            if (vertical) Brush.verticalGradient(*mask, startY = area.top, endY = area.bottom)
            else Brush.horizontalGradient(*mask, startX = area.left, endX = area.right),
            topLeft = Offset(area.left, area.top),
            size = Size(area.width, area.height),
            blendMode = BlendMode.DstIn
        )
    }
    drawContext.canvas.restore()
}
