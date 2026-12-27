package com.nuvio.tv.youtube

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import com.nuvio.tv.ui.util.dpadVerticalFastScroll
import com.nuvio.tv.ui.util.tryRequestFocus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/*
 * Fork: moving about nuTube's pages as Home does.
 * - Up and Down always land on the new row's first card, never on whichever card sits nearest or the one the row was
 *   left on, which made fast presses jump about. Coming back from the side menu returns to the card you were on.
 * - Holding Up or Down scrolls the page smoothly and lands on the row at the top when let go (Home's fast scroll),
 *   instead of moving focus row by row while the page is still animating.
 * - Back: to the start of the row, then to the top of the page, then the side menu. A grid goes to its top first.
 */

/** Where the remote is on a page of rows or a grid, and each row's scroll place and focus handles. */
@Stable
internal class FeedNavigation {
    private val states = HashMap<String, LazyListState>()
    private val rowFocus = HashMap<String, FocusRequester>()
    private val rowStarts = HashMap<String, FocusRequester>()

    /** The page's cards hold the focus (not the header, the search, or the side menu). */
    var hasFocus by mutableStateOf(false)
    /** The row (in a grid, the line) and the card in it that last had focus. In a grid, the card's index. */
    var row by mutableIntStateOf(-1)
        private set
    var card by mutableIntStateOf(-1)
        private set

    fun rowState(key: String): LazyListState = states.getOrPut(key) { LazyListState() }
    fun rowFocus(key: String): FocusRequester = rowFocus.getOrPut(key) { FocusRequester() }
    /** On the row's first card. */
    fun rowStart(key: String): FocusRequester = rowStarts.getOrPut(key) { FocusRequester() }

    /** Takes the highlight to the first card of a row, however far along the row was left. */
    suspend fun focusRowStart(key: String) {
        rowState(key).scrollToItem(0)
        focusSoon(rowStart(key))
    }

    fun focused(row: Int, card: Int) {
        this.row = row
        this.card = card
    }
}

/** A page's navigation; a new tab, channel, playlist or search starts afresh. */
@Composable
internal fun rememberFeedNavigation(tab: YtTab, subTitle: String?): FeedNavigation =
    remember(tab, subTitle) { FeedNavigation() }

/** The page shows the sign-in card only where your account is needed: these tabs, and a Home YouTube left empty. */
internal fun pageNeedsSignIn(state: YtUiState): Boolean =
    state.subTitle == null && (state.tab.needsSignIn || (state.tab == YtTab.HOME && state.isEmpty))

/** Asks for focus over a few frames: the row may only just have been scrolled into place. */
internal suspend fun focusSoon(requester: FocusRequester?) {
    requester ?: return
    repeat(6) {
        withFrameNanos { }
        if (requester.tryRequestFocus()) return
    }
}

/** Back on a page of rows: to the start of the row, then to the top of the page. The tab's pages only. */
@Composable
internal fun FeedRowsBack(
    nav: FeedNavigation,
    state: YtUiState,
    keys: List<String>,
    rowsState: LazyListState,
    firstCardFocus: FocusRequester?
) {
    if (state.subTitle != null) return
    val scope = rememberCoroutineScope()
    val toRowStart by remember(nav) { derivedStateOf { nav.hasFocus && nav.card > 0 } }
    val toTop by remember(nav, rowsState) {
        derivedStateOf { nav.hasFocus && nav.card <= 0 && (nav.row > 0 || rowsState.canScrollBackward) }
    }
    BackHandler(enabled = toTop) {
        scope.launch {
            rowsState.scrollToItem(0)
            val firstKey = keys.firstOrNull()
            firstKey?.let { nav.rowState(it).scrollToItem(0) }
            focusSoon(firstCardFocus ?: firstKey?.let { nav.rowStart(it) })
        }
    }
    BackHandler(enabled = toRowStart) {
        val key = keys.getOrNull(nav.row) ?: return@BackHandler
        scope.launch { nav.focusRowStart(key) }
    }
}

/** Back on a grid: to its first card, then (from there) the side menu. The tab's pages only. */
@Composable
internal fun FeedGridBack(
    nav: FeedNavigation,
    state: YtUiState,
    gridState: LazyGridState,
    firstCardFocus: FocusRequester?,
    firstCardIndex: Int
) {
    if (state.subTitle != null) return
    val scope = rememberCoroutineScope()
    val first = firstCardIndex.coerceAtLeast(0)
    val toTop by remember(nav, gridState, first) {
        derivedStateOf { nav.hasFocus && (nav.card > first || gridState.canScrollBackward) }
    }
    BackHandler(enabled = toTop) {
        scope.launch {
            gridState.scrollToItem(0)
            focusSoon(firstCardFocus)
        }
    }
}

/** On the page's column of rows: notes whether the cards have focus, and Home's fast scroll for held Up and Down. */
internal fun Modifier.feedRowsKeys(nav: FeedNavigation, rowsState: LazyListState, keys: List<String>): Modifier = composed {
    val scope = rememberCoroutineScope()
    val latestKeys = rememberUpdatedState(keys)
    this
        .onFocusChanged { nav.hasFocus = it.hasFocus }
        .dpadVerticalFastScroll(
            scrollableState = rowsState,
            resolveVerticalLanding = { sign ->
                // The row now at the top (going up: the one coming into view at the top; at the very end: the last).
                val info = rowsState.layoutInfo
                val visible = info.visibleItemsInfo
                val lastIndex = info.totalItemsCount - 1
                val lastShown = visible.lastOrNull { it.index == lastIndex }
                    ?.takeIf { it.offset + it.size <= info.viewportEndOffset }
                val target = when {
                    sign > 0 && lastShown != null -> lastShown
                    sign < 0 -> visible.firstOrNull { it.offset > -it.size / 2 }
                    else -> visible.firstOrNull { it.offset >= 0 }
                } ?: visible.firstOrNull()
                val key = (target?.key as? String) ?: target?.index?.let { latestKeys.value.getOrNull(it) }
                if (key != null) scope.launch { nav.focusRowStart(key) }
                null
            }
        )
}

/** On a row: Up and Down enter it at its first card; from the side (the side menu), at the card it was on. */
internal fun Modifier.feedRow(nav: FeedNavigation, key: String, scope: CoroutineScope): Modifier =
    this.focusRequester(nav.rowFocus(key))
        .focusProperties {
            onExit = { nav.rowFocus(key).saveFocusedChild() }
            onEnter = {
                when (requestedFocusDirection) {
                    FocusDirection.Up, FocusDirection.Down ->
                        // A row left part-way along has to go back to its start before its first card can take focus.
                        if (nav.rowState(key).firstVisibleItemIndex > 0 || !nav.rowStart(key).tryRequestFocus()) {
                            cancelFocusChange()
                            scope.launch { nav.focusRowStart(key) }
                        }
                    FocusDirection.Left, FocusDirection.Right -> nav.rowFocus(key).restoreFocusedChild()
                    else -> Unit // a card asked for by name (back from a video, the top of the page)
                }
            }
        }
        .focusGroup()
