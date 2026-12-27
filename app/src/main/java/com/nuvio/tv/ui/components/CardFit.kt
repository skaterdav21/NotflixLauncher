package com.nuvio.tv.ui.components

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.floor

/** The most a card is made smaller for one more to fit: little enough not to notice. */
private const val MOST_SMALLER = 0.08f

/**
 * [card] itself, or a touch narrower when that lets one more fit in a grid line [available] wide with [gap] between
 * the cards, instead of leaving nearly a whole card's room empty at the end of every line.
 */
fun fittedCardWidth(available: Dp, card: Dp, gap: Dp): Dp {
    val columns = floor((available + gap) / (card + gap)).toInt().coerceAtLeast(1)
    // Whole dp, so the line never comes out a pixel too wide for the last card.
    val smaller = floor(((available - gap * columns) / (columns + 1)).value).dp
    return if (smaller < card && smaller >= card * (1f - MOST_SMALLER)) smaller else card
}

/** These cards at the size that fills a grid line best ([fittedCardWidth]). A grid of [landscape] cards is as wide as the posters are tall. */
fun PosterCardStyle.fittedTo(available: Dp, gap: Dp, landscape: Boolean): PosterCardStyle {
    val usual = if (landscape) height else width
    val scale = fittedCardWidth(available, usual, gap) / usual
    return if (scale == 1f) this else copy(width = width * scale, height = height * scale)
}
