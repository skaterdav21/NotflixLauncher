package com.nuvio.tv.youtube

import com.nuvio.tv.mobile.MobileNuTubePages
import com.nuvio.tv.mobile.rememberIsMobileView
import com.nuvio.tv.ui.theme.NuvioTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.lazy.LazyListPrefetchStrategy
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.material3.CircularProgressIndicator
import androidx.tv.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import com.nuvio.tv.ui.util.tryRequestFocus
import androidx.compose.ui.input.key.key
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.nuvio.tv.ui.components.fittedCardWidth

/**
 * Keys for the feed's rows and cards.
 *
 * Cards use [YtItem.uniqueKey], the same identity the feed de-duplicates by, so a key travels
 * with its card when a batch of rows re-sorts the feed instead of staying with the position.
 *
 * A row has no such id: YouTube's group carries only a title and params, and a title can repeat
 * between feeds. Two rows that end up with the same key are made unique by their order, which is
 * why the page is compared by title first: only the rare duplicate falls back to position.
 */
private fun itemKey(item: YtItem): String = item.uniqueKey()

/** The keys for a feed's rows, made unique where two rows share a title. */
internal fun rowKeys(rows: List<YtRow>): List<String> =
    uniqueKeys(rows.map { row -> row.group?.params?.takeIf { it.isNotBlank() } ?: row.title })

/** [keys] with a repeat made unique by its order ("key#2"), as a lazy list needs. */
internal fun uniqueKeys(keys: List<String>): List<String> {
    val seen = HashMap<String, Int>()
    return keys.map { base ->
        val n = (seen[base] ?: 0) + 1
        seen[base] = n
        if (n == 1) base else "$base#$n"
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun Content(
    page: YtUiState,
    account: YouTubeAccountState,
    viewModel: YouTubeViewModel,
    onPlay: (YtItem) -> Unit,
    onSignIn: () -> Unit,
    onCheckSignIn: () -> Unit,
    onCancelSignIn: () -> Unit,
    pageStartInset: androidx.compose.ui.unit.Dp,
    pageEndInset: androidx.compose.ui.unit.Dp,
    tabsFocus: FocusRequester? = null,
    firstCardFocus: FocusRequester? = null,
    feedScrollToTopTick: Int = 0,
    /** The row of cards the remote just moved to (in a grid, the line), so the header can hide below the first. */
    onFeedRowFocused: (Int) -> Unit = {},
    /**
     * Fork: a page header in the list, above the first row (a channel's, NuTubeChannelPage.kt): it scrolls with the
     * rows, the page opens on [tabsFocus] (its first button), and while it or the first row has the focus the list
     * stays at its top, so the whole header shows.
     */
    header: (@Composable () -> Unit)? = null,
    /** Goes up when the tab you're on is tapped: an upright phone's page scrolls to its top. */
    phoneTopTick: Int = 0
) {
    val (state, queueRow) = rememberWithQueue(page)
    val context = androidx.compose.ui.platform.LocalContext.current
    // Cards follow Home's wide cards (Settings > Layout poster size); a phone fits two.
    val usualCardWidth = rememberNuTubeCardWidth(pageStartInset + pageEndInset, inRow = state.rows.isNotEmpty())
    var needsInitialFocus by remember { mutableStateOf(true) }
    // The row whose cards last held focus. Re-running the vertical animate-scroll for every
    // horizontal focus move made the whole feed bounce while browsing a row.
    var lastFocusedRow by remember(state.tab, state.subTitle) { mutableStateOf(-1) }
    val canRequestInitialFocus = needsInitialFocus && !com.nuvio.tv.LocalSidebarExpanded.current
    // The card that takes the highlight after the one it was on is removed (YouTubeCardRefocus.kt).
    val refocusKey by viewModel.refocusKey.collectAsState()
    val restoreId = viewModel.lastPlayedVideoId
    val firstRowWithVideo = state.rows.indexOfFirst { row -> row.items.any { it.kind == YtKind.VIDEO } }
    val restoredRow = state.rows.indexOfFirst { row -> row.items.any { it.kind == YtKind.VIDEO && it.videoId == restoreId } }
    val targetRow = if (restoredRow >= 0) restoredRow else firstRowWithVideo
    // Fork: a page with a header opens on the header, unless coming back from one of its videos.
    val headerFirst = header != null && restoredRow < 0
    val headerRowFocused = remember { mutableStateOf(false) }
    val targetRowVideo = state.rows.getOrNull(targetRow)?.items?.let { items ->
        items.indexOfFirst { it.kind == YtKind.VIDEO && it.videoId == restoreId }.takeIf { it >= 0 }
            ?: items.indexOfFirst { it.kind == YtKind.VIDEO }
    } ?: -1
    val restoredGridIndex = state.grid.indexOfFirst { it.kind == YtKind.VIDEO && it.videoId == restoreId }
    val targetGridIndex = if (restoredGridIndex >= 0) restoredGridIndex else state.grid.indexOfFirst { it.kind == YtKind.VIDEO }
    // Down from the tabs always goes to the first card of the first row on the page, whatever it is.
    val firstRowIndex = state.rows.indexOfFirst { it.items.isNotEmpty() }.takeIf { it >= 0 } ?: 0
    val firstGridCardIndex = state.grid.indexOfFirst { it.kind == YtKind.VIDEO }.takeIf { it >= 0 }
        ?: if (state.grid.isNotEmpty()) 0 else -1
    val upright = rememberIsMobileView()
    val phonePages = rememberSaveableStateHolder()
    when {
        // Fork: only on a page that needs your account. Live, Music, Gaming, News, Sports, Shorts, search and channel
        // pages work signed out, and a sign-in started on Subscriptions used to cover them too.
        account.code != null && pageNeedsSignIn(state) -> SignInPanel(account, onCheckSignIn, onCancelSignIn)

        // A phone's channel page keeps its header while one of its tabs loads.
        upright && state.channel?.homeRows != null -> MobileNuTubePages(phonePages, page, queueRow, viewModel, onPlay, phoneTopTick, header)

        state.loading || com.nuvio.tv.launcher.NuTubeAutoSignInState.covering -> // Spinner until the sign-in card
            Box(Modifier.fillMaxSize(), Alignment.Center) { com.nuvio.tv.ui.components.LoadingIndicator() }

        !account.checked && !state.signedIn && state.subTitle == null && (state.tab.needsSignIn || state.tab == YtTab.HOME) ->
            Box(Modifier.fillMaxSize(), Alignment.Center) { com.nuvio.tv.ui.components.LoadingIndicator() }

        state.tab.needsSignIn && !state.signedIn && state.subTitle == null -> Message(
            stringResource(R.string.nutube_sign_in_to_see, stringResource(state.tab.titleRes)),
            account.error ?: stringResource(R.string.nutube_code_hint, account.url),
            stringResource(R.string.nutube_sign_in),
            upFocusRequester = tabsFocus,
            onAction = onSignIn
        )

        state.error != null && state.isEmpty -> Message(
            state.error,
            stringResource(R.string.nutube_check_connection),
            stringResource(R.string.nutube_try_again),
            upFocusRequester = tabsFocus
        ) {
            // Take the remote back to the content once it loads, rather than leaving it on the
            // header after the button disappears.
            needsInitialFocus = true
            viewModel.retryPage()
        }

        state.isEmpty && !state.signedIn && state.tab == YtTab.HOME && state.subTitle == null -> Message(
            stringResource(R.string.nutube_home_picked),
            stringResource(R.string.nutube_home_picked_sub),
            stringResource(R.string.nutube_sign_in),
            upFocusRequester = tabsFocus,
            onAction = onSignIn
        )

        state.isEmpty -> Message(
            stringResource(R.string.nutube_nothing_here),
            stringResource(R.string.nutube_nothing_here_sub),
            stringResource(R.string.nutube_try_again),
            upFocusRequester = tabsFocus
        ) {
            needsInitialFocus = true
            viewModel.retryPage()
        }

        upright -> MobileNuTubePages(phonePages, page, queueRow, viewModel, onPlay, phoneTopTick, header)

        state.rows.isNotEmpty() -> {
          // As Home does: the next row's first cards are composed ahead, a few frames at a time, so a row arriving
          // doesn't cost one long frame.
          val rowsState = rememberLazyListState(prefetchStrategy = remember { LazyListPrefetchStrategy(nestedPrefetchItemCount = 2) })
          // And as Home does: the focus itself brings the row you move to up under the header in one smooth scroll,
          // instead of a second scroll animation started on top of it. Rows use the usual spec sideways.
          val defaultBringIntoViewSpec = LocalBringIntoViewSpec.current
          val rowTopInsetPx = with(LocalDensity.current) { ROW_TOP_INSET.toPx() }
          val verticalBringIntoViewSpec = remember(defaultBringIntoViewSpec, rowTopInsetPx, rowsState) {
              @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
              object : BringIntoViewSpec {
                  override val scrollAnimationSpec = defaultBringIntoViewSpec.scrollAnimationSpec
                  override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                      // Fork: the header and first row show together; the effect below takes the list to its top.
                      if (headerRowFocused.value) return 0f
                      val distance = offset - rowTopInsetPx
                      if (kotlin.math.abs(distance) < 1f) return 0f
                      if (distance < 0f && !rowsState.canScrollBackward) return 0f
                      return distance
                  }
              }
          }
          val feedRowKeys = remember(state.rows) { rowKeys(state.rows) }
          // Fork (YouTubeFeedNavigation): Up and Down land on a row's first card; Back steps out as Home does.
          val nav = rememberFeedNavigation(state.tab, state.subTitle)
          val feedScope = rememberCoroutineScope()
          LaunchedEffect(state.subTitle) {
              if (state.subTitle != null && state.rows.isNotEmpty()) rowsState.scrollToItem(0)
          }
          LaunchedEffect(needsInitialFocus, targetRow) {
              if (needsInitialFocus && targetRow >= 0) rowsState.scrollToItem(targetRow)
          }
          // Fork: the page header's first button takes the focus when the page opens (see [header]).
          // Once per page (a channel opened from Home finds Home's first focus already spent), and not over the
          // focus the sidebar has.
          val sidebarOpen = com.nuvio.tv.LocalSidebarExpanded.current
          var headerFocusedFor by remember { mutableStateOf<String?>(null) }
          val pageId = state.channel?.id
          LaunchedEffect(headerFirst, pageId, state.rows.isNotEmpty(), sidebarOpen) {
              if (!headerFirst || sidebarOpen || state.rows.isEmpty() || refocusKey != null || headerFocusedFor == pageId) return@LaunchedEffect
              headerFocusedFor = pageId
              rowsState.scrollToItem(0)
              for (attempt in 0 until 20) {
                  androidx.compose.runtime.withFrameNanos { }
                  if (tabsFocus?.tryRequestFocus() == true) break
              }
              needsInitialFocus = false
          }
          KeepQueueFocus(queueRow, nav, firstCardFocus)
          // The queue's row left while it had the focus: the page scrolls to its rows again.
          LaunchedEffect(queueRow == null) { if (queueRow == null && header == null) headerRowFocused.value = false }
          LaunchedEffect(headerRowFocused.value) {
              if ((header != null || queueRow != null) && headerRowFocused.value && rowsState.canScrollBackward) rowsState.animateScrollToItem(0)
          }
          LaunchedEffect(feedScrollToTopTick) {
              if (feedScrollToTopTick > 0) {
                  rowsState.scrollToItem(0)
                  feedRowKeys.getOrNull(firstRowIndex)?.let { nav.rowState(it).scrollToItem(0) }
                  delay(80)
                  firstCardFocus?.let { runCatching { it.requestFocus() } }
              }
          }
          FeedRowsBack(nav, state, feedRowKeys, rowsState, firstCardFocus)
          // Fork: back from a channel or playlist, its card's row and place come into view so the card can take focus.
          LaunchedEffect(refocusKey, state.rows) {
              val key = refocusKey ?: return@LaunchedEffect
              val r = state.rows.indexOfFirst { row -> row.items.any { itemKey(it) == key } }
              if (r < 0) return@LaunchedEffect
              rowsState.scrollToItem(r)
              nav.rowState(feedRowKeys[r]).scrollToItem(state.rows[r].items.indexOfFirst { itemKey(it) == key }.coerceAtLeast(0))
          }
          // The next two rows' on-screen thumbnails, so moving down quickly finds them on the TV already.
          val prefetchContext = LocalContext.current
          val prefetchDensity = LocalDensity.current
          val latestRows = rememberUpdatedState(state.rows)
          LaunchedEffect(rowsState, usualCardWidth) {
              val loader = coil3.SingletonImageLoader.get(prefetchContext)
              val widthPx = with(prefetchDensity) { usualCardWidth.roundToPx() }.coerceAtLeast(1)
              val perRow = (prefetchContext.resources.displayMetrics.widthPixels / widthPx + 1).coerceIn(1, 10)
              snapshotFlow { rowsState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
                  .distinctUntilChanged()
                  .collect { last ->
                      if (last < 0) return@collect
                      for (r in last + 1..last + 2) {
                          latestRows.value.getOrNull(r)?.items?.take(perRow)?.forEach { v ->
                              val url = v.thumbnail?.takeIf { it.isNotBlank() } ?: return@forEach
                              loader.enqueue(coil3.request.ImageRequest.Builder(prefetchContext).data(url).size(widthPx, widthPx * 9 / 16).build())
                          }
                      }
                  }
          }
          CompositionLocalProvider(LocalBringIntoViewSpec provides verticalBringIntoViewSpec) {
          LazyColumn(
              Modifier.fillMaxSize().feedRowsKeys(nav, rowsState, feedRowKeys),
              state = rowsState,
              contentPadding = PaddingValues(bottom = 36.dp),
              verticalArrangement = Arrangement.spacedBy(10.dp)
          ) {
            itemsIndexed(state.rows, key = { i, _ -> feedRowKeys[i] }) { rowIndex, row ->
                val rowKey = feedRowKeys[rowIndex]
                val rowState = nav.rowState(rowKey)
                LaunchedEffect(needsInitialFocus, targetRow, targetRowVideo) {
                    if (needsInitialFocus && rowIndex == targetRow && targetRowVideo >= 0) rowState.scrollToItem(targetRowVideo)
                }
                val isQueue = row === queueRow
                val playQueueFocus = remember { FocusRequester() }
                Column(if ((header != null || isQueue) && rowIndex == 0) Modifier.onFocusChanged { headerRowFocused.value = it.hasFocus } else Modifier) {
                    if (rowIndex == 0) header?.invoke()
                    if (isQueue) NuTubeQueueTitle(playQueueFocus, tabsFocus, nav.rowStart(rowKey)) {
                        viewModel.openCard(row.items.first(), row.items, onPlay)
                    } else if (row.title.isNotBlank()) {
                        Text(
                            nuTubeTitleCase(row.title),
                            style = androidx.tv.material3.MaterialTheme.typography.titleMedium,
                            color = com.nuvio.tv.ui.theme.NuvioTheme.colors.TextPrimary,
                            modifier = Modifier.padding(start = CARD_EDGE)
                        )
                    }
                    Box(Modifier.fillMaxWidth().padding(top = 2.dp)) {
                        CompositionLocalProvider(LocalBringIntoViewSpec provides rememberNuTubeRowScroll(defaultBringIntoViewSpec, rowState, FOCUS_ROOM)) { // Home's: the card stays at the row's start
                        LazyRow(
                            // A channel's first row sits on its picture, where a fade in the page's colour shows as a dark patch.
                            modifier = (if (header != null && rowIndex == 0) Modifier.tabStripEdgeFade(rowState) else Modifier.nuTubeRowEndFade(rowState)).feedRow(nav, rowKey, feedScope),
                            state = rowState,
                            // Room for the highlighted card to grow without being clipped by the row.
                            contentPadding = PaddingValues(horizontal = FOCUS_ROOM, vertical = FOCUS_ROOM),
                            horizontalArrangement = Arrangement.spacedBy(CARD_GAP)
                        ) {
                            // A row of Shorts has upright cards, as on Subscriptions.
                            val tall = row.items.all { it.isShorts }
                            itemsIndexed(row.items, key = { _, v -> itemKey(v) }) { i, v ->
                                ItemCard(v, viewModel, Modifier.width(if (tall) usualCardWidth * SHORT_CARD_SHARE else usualCardWidth).then(if (i == 0) Modifier.focusRequester(nav.rowStart(rowKey)) else Modifier), requestInitialFocus = (canRequestInitialFocus && !headerFirst && rowIndex == targetRow && i == targetRowVideo) || itemKey(v) == refocusKey, upFocusRequester = if (isQueue) playQueueFocus else if (rowIndex == 0) tabsFocus else null, externalFocusRequester = if (rowIndex == firstRowIndex && i == 0) firstCardFocus else null, tall = tall, onInitialFocus = { needsInitialFocus = false; viewModel.refocusDone() }, stopRight = i == row.items.size - 1, onFocused = {
                                    nav.focused(rowIndex, i)
                                    viewModel.prefetch(v)
                                    // Bring the row the user just entered to the top once, not on
                                    // every horizontal focus change within it.
                                    if (lastFocusedRow != rowIndex) {
                                        lastFocusedRow = rowIndex
                                        onFeedRowFocused(rowIndex)
                                    }
                                    if (row.canLoadMore && i >= row.items.size - 4) viewModel.loadMoreRow(if (queueRow != null) rowIndex - 1 else rowIndex)
                                }, onLongClick = { viewModel.openMenu(v, rowTitle = row.title.takeIf { !isQueue && state.tab == YtTab.HOME && state.subTitle == null && it.isNotBlank() }) }) {
                                    viewModel.openCard(v, row.items, onPlay)
                                }
                            }
                        }
                        }
                    }
                }
            }
          }
          }
        }

        state.subs != null -> NuTubeSubscriptions(state, state.subs, viewModel, onPlay, canRequestInitialFocus, firstCardFocus, feedScrollToTopTick, tabsFocus, onFeedRowFocused) {
            needsInitialFocus = false
            viewModel.refocusDone()
        }

        else -> {
            val gridState = rememberLazyGridState()
            LaunchedEffect(state.subTitle) {
                if (state.subTitle != null && state.grid.isNotEmpty()) gridState.scrollToItem(0)
            }
            LaunchedEffect(needsInitialFocus, targetGridIndex) {
                if (needsInitialFocus && targetGridIndex >= 0) gridState.scrollToItem(targetGridIndex)
            }
            LaunchedEffect(feedScrollToTopTick) {
                if (feedScrollToTopTick > 0) {
                    gridState.scrollToItem(0)
                    delay(80)
                    firstCardFocus?.let { runCatching { it.requestFocus() } }
                }
            }
            // Keep loading as you near the end, like an endless feed.
            LaunchedEffect(gridState, state.canLoadMore) {
                snapshotFlow {
                    val info = gridState.layoutInfo
                    (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - 8
                }.collect { nearEnd -> if (nearEnd) viewModel.loadMore() }
            }
            // Shorts use the same 16:9 card as regular videos. As many cards as fit across; Up from the top line goes to the tabs.
            // Fork (YouTubeFeedNavigation): Back goes to the top of the grid before it opens the side menu.
            val gridNav = rememberFeedNavigation(state.tab, state.subTitle)
            FeedGridBack(gridNav, state, gridState, firstCardFocus, firstGridCardIndex)
            val gridKeys = remember(state.grid) { uniqueKeys(state.grid.map(::itemKey)) }
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
            val cardWidth = fittedCardWidth(maxWidth - FOCUS_ROOM * 2, usualCardWidth, CARD_GAP)
            val gridColumnCount = nuTubeGridColumns(maxWidth - FOCUS_ROOM * 2, cardWidth)
            LazyVerticalGrid(
                state = gridState,
                columns = nuTubeGridCells(gridColumnCount, cardWidth),
                modifier = Modifier.fillMaxSize().onFocusChanged { gridNav.hasFocus = it.hasFocus },
                contentPadding = PaddingValues(start = FOCUS_ROOM, end = FOCUS_ROOM, top = FOCUS_ROOM, bottom = 36.dp),
                horizontalArrangement = Arrangement.spacedBy(CARD_GAP),
                verticalArrangement = Arrangement.spacedBy(CARD_GAP)
            ) {
                gridItemsIndexed(state.grid, key = { i, _ -> gridKeys[i] }) { index, v ->
                    ItemCard(v, viewModel, Modifier.width(cardWidth), requestInitialFocus = (canRequestInitialFocus && index == targetGridIndex) || itemKey(v) == refocusKey, upFocusRequester = if (index < gridColumnCount) tabsFocus else null, externalFocusRequester = if (index == firstGridCardIndex) firstCardFocus else null, onInitialFocus = { needsInitialFocus = false; viewModel.refocusDone() }, stopRight = index % gridColumnCount == gridColumnCount - 1 || index == state.grid.size - 1, onFocused = { gridNav.focused(index / gridColumnCount, index); viewModel.prefetch(v); onFeedRowFocused(index / gridColumnCount) }, onLongClick = { viewModel.openMenu(v) }) { viewModel.openCard(v, state.grid, onPlay) }
                }
            }
            }
        }
    }
}
