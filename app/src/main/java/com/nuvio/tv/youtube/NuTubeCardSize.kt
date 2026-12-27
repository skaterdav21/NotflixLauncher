package com.nuvio.tv.youtube

import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.tv.domain.model.ContinueWatchingCardStyle
import com.nuvio.tv.livetv.ui.HomeCardSizeEntryPoint
import dagger.hilt.android.EntryPointAccessors

/** The card's room around its thumbnail and text, which the highlight fills. */
internal val CARD_PADDING = 8.dp

/** Space a row or grid leaves around its cards, so the highlighted one can grow without being clipped. */
internal val FOCUS_ROOM = 8.dp

/** Where the highlighted card sits from the top of the feed: leaves its row title showing above it. */
internal val ROW_TOP_INSET = 56.dp

/** Space between two cards (their padding adds to it). */
internal val CARD_GAP = 4.dp

/** Where a card's thumbnail starts inside its row: row titles and the header line up with it. */
internal val CARD_EDGE = FOCUS_ROOM + CARD_PADDING

/**
 * A nuTube thumbnail's width: the same as the thumbnails in Home's Continue Watching row, which follow the poster
 * width (Settings > Layout) and the row's card style. nuTube's own Card Size setting replaces the poster width.
 */
@Composable
private fun rememberNuTubeThumbWidth(): Dp {
    val context = LocalContext.current
    val layout = remember(context) {
        EntryPointAccessors.fromApplication(context.applicationContext, HomeCardSizeEntryPoint::class.java).layoutPreferences()
    }
    val homePoster by layout.posterCardWidthDp.collectAsState(initial = 126)
    val cwStyle by layout.continueWatchingCardStyle.collectAsState(initial = ContinueWatchingCardStyle.CARD)
    val chosen = remember(context) { YouTubeSettings.cardSizeDp(context) }
    val poster = (if (chosen > 0) chosen else homePoster).dp
    // The factors are Home's (ModernHomeContent): the Wide style is 2.1 posters across, the others 1.24 x 1.34.
    return if (cwStyle == ContinueWatchingCardStyle.WIDE) poster * 2.1f else poster * 1.24f * 1.34f
}

/** How much bigger a card is in a page's rows than in a grid, whose cards keep the size that fills the line. */
private const val ROW_CARD_SCALE = 1.08f

/**
 * A nuTube card's width, padding included: a touch bigger [inRow]. A phone fits two across the page, less [pageInsets].
 */
@Composable
internal fun rememberNuTubeCardWidth(pageInsets: Dp, inRow: Boolean = false): Dp {
    val thumb = rememberNuTubeThumbWidth() * (if (inRow) ROW_CARD_SCALE else 1f)
    val screenWidth = LocalConfiguration.current.screenWidthDp
    if (screenWidth < 600) return (screenWidth.dp - pageInsets - FOCUS_ROOM * 2 - CARD_GAP) / 2
    return thumb + CARD_PADDING * 2
}

/** How many [cardWidth] cards fit across [available]. */
internal fun nuTubeGridColumns(available: Dp, cardWidth: Dp): Int =
    ((available + CARD_GAP) / (cardWidth + CARD_GAP)).toInt().coerceAtLeast(1)

/** [count] columns of exactly [cardWidth], so grid cards match the rows' instead of stretching. */
internal fun nuTubeGridCells(count: Int, cardWidth: Dp): GridCells = object : GridCells {
    override fun Density.calculateCrossAxisCellSizes(availableSize: Int, spacing: Int): List<Int> {
        val px = cardWidth.roundToPx().coerceAtMost(availableSize)
        return List(count) { px }
    }
}
