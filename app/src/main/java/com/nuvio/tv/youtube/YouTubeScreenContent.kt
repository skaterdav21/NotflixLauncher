package com.nuvio.tv.youtube

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.tv.R
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import coil3.compose.AsyncImage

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
private fun rowKeys(rows: List<YtRow>): List<String> {
    val seen = HashMap<String, Int>()
    return rows.map { row ->
        val base = row.group?.params?.takeIf { it.isNotBlank() } ?: row.title
        val n = (seen[base] ?: 0) + 1
        seen[base] = n
        if (n == 1) base else "$base#$n"
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun Content(
    state: YtUiState,
    account: YouTubeAccountState,
    viewModel: YouTubeViewModel,
    onPlay: (YtItem) -> Unit,
    onSignIn: () -> Unit,
    onCancelSignIn: () -> Unit,
    pageStartInset: androidx.compose.ui.unit.Dp,
    pageEndInset: androidx.compose.ui.unit.Dp,
    tabsFocus: FocusRequester? = null,
    firstCardFocus: FocusRequester? = null,
    feedScrollToTopTick: Int = 0,
    /** The row of cards the remote just moved to (in a grid, the line), so the header can hide below the first. */
    onFeedRowFocused: (Int) -> Unit = {}
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    // Cards are the size of Home's wide cards (Settings > Layout poster size), rows and grids alike; a phone fits two.
    val cardWidth = rememberNuTubeCardWidth(pageStartInset + pageEndInset)
    var needsInitialFocus by remember { mutableStateOf(true) }
    // The row whose cards last held focus. Re-running the vertical animate-scroll for every
    // horizontal focus move made the whole feed bounce while browsing a row.
    var lastFocusedRow by remember(state.tab, state.subTitle) { mutableStateOf(-1) }
    val canRequestInitialFocus = needsInitialFocus && !com.nuvio.tv.LocalSidebarExpanded.current
    val restoreId = viewModel.lastPlayedVideoId
    val firstRowWithVideo = state.rows.indexOfFirst { row -> row.items.any { it.kind == YtKind.VIDEO } }
    val restoredRow = state.rows.indexOfFirst { row -> row.items.any { it.kind == YtKind.VIDEO && it.videoId == restoreId } }
    val targetRow = if (restoredRow >= 0) restoredRow else firstRowWithVideo
    val targetRowVideo = state.rows.getOrNull(targetRow)?.items?.let { items ->
        items.indexOfFirst { it.kind == YtKind.VIDEO && it.videoId == restoreId }.takeIf { it >= 0 }
            ?: items.indexOfFirst { it.kind == YtKind.VIDEO }
    } ?: -1
    val restoredGridIndex = state.grid.indexOfFirst { it.kind == YtKind.VIDEO && it.videoId == restoreId }
    val targetGridIndex = if (restoredGridIndex >= 0) restoredGridIndex else state.grid.indexOfFirst { it.kind == YtKind.VIDEO }
    // Down from the tabs always goes to the first row on the page, even when that row is not
    // made of videos (Gaming's "Top live games", for example). Use its first video if it has
    // one, otherwise its first card.
    val firstRowIndex = state.rows.indexOfFirst { it.items.isNotEmpty() }.takeIf { it >= 0 } ?: 0
    val firstRowCardIndex = state.rows.getOrNull(firstRowIndex)?.items?.let { items ->
        items.indexOfFirst { it.kind == YtKind.VIDEO }.takeIf { it >= 0 } ?: 0
    } ?: -1
    val firstGridCardIndex = state.grid.indexOfFirst { it.kind == YtKind.VIDEO }.takeIf { it >= 0 }
        ?: if (state.grid.isNotEmpty()) 0 else -1
    when {
        account.code != null -> SignInPanel(account, onCancelSignIn)

        state.loading || com.nuvio.tv.launcher.OneTubeAutoSignInState.covering -> // Spinner until the sign-in card
            Box(Modifier.fillMaxSize(), Alignment.Center) { com.nuvio.tv.ui.components.LoadingIndicator() }

        !account.checked && !state.signedIn && state.subTitle == null && (state.tab.needsSignIn || state.tab == YtTab.HOME) ->
            Box(Modifier.fillMaxSize(), Alignment.Center) { com.nuvio.tv.ui.components.LoadingIndicator() }

        state.tab.needsSignIn && !state.signedIn && state.subTitle == null -> Message(
            stringResource(R.string.onetube_sign_in_to_see, stringResource(state.tab.titleRes)),
            account.error ?: stringResource(R.string.onetube_code_hint, account.url),
            stringResource(R.string.onetube_sign_in),
            upFocusRequester = tabsFocus,
            onAction = onSignIn
        )

        state.error != null && state.isEmpty -> Message(
            state.error,
            stringResource(R.string.onetube_check_connection),
            stringResource(R.string.onetube_try_again),
            upFocusRequester = tabsFocus
        ) {
            // Take the remote back to the content once it loads, rather than leaving it on the
            // header after the button disappears.
            needsInitialFocus = true
            viewModel.selectTab(state.tab)
        }

        state.isEmpty && !state.signedIn && state.tab == YtTab.HOME && state.subTitle == null -> Message(
            stringResource(R.string.onetube_home_picked),
            stringResource(R.string.onetube_home_picked_sub),
            stringResource(R.string.onetube_sign_in),
            upFocusRequester = tabsFocus,
            onAction = onSignIn
        )

        state.isEmpty -> Message(
            stringResource(R.string.onetube_nothing_here),
            stringResource(R.string.onetube_nothing_here_sub),
            stringResource(R.string.onetube_try_again),
            upFocusRequester = tabsFocus
        ) {
            needsInitialFocus = true
            viewModel.selectTab(state.tab)
        }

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
                      val distance = offset - rowTopInsetPx
                      if (kotlin.math.abs(distance) < 1f) return 0f
                      if (distance < 0f && !rowsState.canScrollBackward) return 0f
                      return distance
                  }
              }
          }
          LaunchedEffect(state.subTitle) {
              if (state.subTitle != null && state.rows.isNotEmpty()) rowsState.scrollToItem(0)
          }
          LaunchedEffect(needsInitialFocus, targetRow) {
              if (needsInitialFocus && targetRow >= 0) rowsState.scrollToItem(targetRow)
          }
          LaunchedEffect(feedScrollToTopTick) {
              if (feedScrollToTopTick > 0) {
                  rowsState.scrollToItem(0)
                  delay(80)
                  firstCardFocus?.let { runCatching { it.requestFocus() } }
              }
          }
          val feedRowKeys = remember(state.rows) { rowKeys(state.rows) }
          // The next two rows' on-screen thumbnails, so moving down quickly finds them on the TV already.
          val prefetchContext = LocalContext.current
          val prefetchDensity = LocalDensity.current
          val latestRows = rememberUpdatedState(state.rows)
          LaunchedEffect(rowsState, cardWidth) {
              val loader = coil3.SingletonImageLoader.get(prefetchContext)
              val widthPx = with(prefetchDensity) { cardWidth.roundToPx() }.coerceAtLeast(1)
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
              Modifier.fillMaxSize(),
              state = rowsState,
              contentPadding = PaddingValues(bottom = 36.dp),
              verticalArrangement = Arrangement.spacedBy(10.dp)
          ) {
            itemsIndexed(state.rows, key = { i, _ -> feedRowKeys[i] }) { rowIndex, row ->
                val rowState = rememberLazyListState()
                LaunchedEffect(needsInitialFocus, targetRow, targetRowVideo) {
                    if (needsInitialFocus && rowIndex == targetRow && targetRowVideo >= 0) rowState.scrollToItem(targetRowVideo)
                }
                Column {
                    if (row.title.isNotBlank()) {
                        Text(
                            nuTubeTitleCase(row.title),
                            style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                            color = com.nuvio.tv.ui.theme.NuvioTheme.colors.TextPrimary,
                            modifier = Modifier.padding(start = CARD_EDGE)
                        )
                    }
                    Box(Modifier.fillMaxWidth().padding(top = 2.dp)) {
                        CompositionLocalProvider(LocalBringIntoViewSpec provides defaultBringIntoViewSpec) {
                        LazyRow(
                            state = rowState,
                            // Room for the highlighted card to grow without being clipped by the row.
                            contentPadding = PaddingValues(horizontal = FOCUS_ROOM, vertical = FOCUS_ROOM),
                            horizontalArrangement = Arrangement.spacedBy(CARD_GAP)
                        ) {
                            itemsIndexed(row.items, key = { _, v -> itemKey(v) }) { i, v ->
                                ItemCard(v, viewModel, Modifier.width(cardWidth), requestInitialFocus = canRequestInitialFocus && rowIndex == targetRow && i == targetRowVideo, upFocusRequester = if (rowIndex == 0) tabsFocus else null, externalFocusRequester = if (rowIndex == firstRowIndex && i == firstRowCardIndex) firstCardFocus else null, onInitialFocus = { needsInitialFocus = false }, onFocused = {
                                    viewModel.prefetch(v)
                                    // Bring the row the user just entered to the top once, not on
                                    // every horizontal focus change within it.
                                    if (lastFocusedRow != rowIndex) {
                                        lastFocusedRow = rowIndex
                                        onFeedRowFocused(rowIndex)
                                    }
                                    if (row.canLoadMore && i >= row.items.size - 4) viewModel.loadMoreRow(rowIndex)
                                }, onLongClick = { viewModel.openMenu(v) }) {
                                    viewModel.start(v, row.items, onPlay)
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

        state.tab == YtTab.CHANNELS && state.subTitle == null -> ChannelsSplit(state, viewModel, onPlay, canRequestInitialFocus, firstCardFocus, feedScrollToTopTick, tabsFocus) { needsInitialFocus = false }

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
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
            val gridColumnCount = nuTubeGridColumns(maxWidth - FOCUS_ROOM * 2, cardWidth)
            LazyVerticalGrid(
                state = gridState,
                columns = nuTubeGridCells(gridColumnCount, cardWidth),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = FOCUS_ROOM, end = FOCUS_ROOM, top = FOCUS_ROOM, bottom = 36.dp),
                horizontalArrangement = Arrangement.spacedBy(CARD_GAP),
                verticalArrangement = Arrangement.spacedBy(CARD_GAP)
            ) {
                gridItemsIndexed(state.grid) { index, v ->
                    ItemCard(v, viewModel, Modifier.width(cardWidth), requestInitialFocus = canRequestInitialFocus && index == targetGridIndex, upFocusRequester = if (index < gridColumnCount) tabsFocus else null, externalFocusRequester = if (index == firstGridCardIndex) firstCardFocus else null, onInitialFocus = { needsInitialFocus = false }, onFocused = { viewModel.prefetch(v); onFeedRowFocused(index / gridColumnCount) }, onLongClick = { viewModel.openMenu(v) }) { viewModel.start(v, state.grid, onPlay) }
                }
            }
            }
        }
    }
}

/**
 * Your subscribed channels as a list. The videos of the channel the list is on show beside it as you move down, Right
 * goes over to them, and OK on a channel opens its full page (videos, playlists and so on).
 */
@Composable
private fun ChannelsSplit(
    state: YtUiState,
    viewModel: YouTubeViewModel,
    onPlay: (YtItem) -> Unit,
    needsInitialFocus: Boolean,
    firstFocus: FocusRequester? = null,
    scrollToTopTick: Int = 0,
    upFocus: FocusRequester? = null,
    onInitialFocus: () -> Unit
) {
    val preview by viewModel.preview.collectAsState()
    // The channel the list is on. Coming back from a video, it is the one whose videos are still showing.
    var currentChannel by remember { mutableStateOf(state.grid.firstOrNull { it.title == preview.title }) }
    var videosHaveFocus by remember { mutableStateOf(false) }
    val currentChannelFocus = remember { FocusRequester() }
    val channelListState = rememberLazyListState()
    // Back from the videos goes back to the channel in the list.
    BackHandler(enabled = videosHaveFocus) { runCatching { currentChannelFocus.requestFocus() } }
    LaunchedEffect(scrollToTopTick) {
        if (scrollToTopTick > 0) {
            channelListState.scrollToItem(0)
            delay(80)
            firstFocus?.let { runCatching { it.requestFocus() } }
        }
    }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        LazyColumn(state = channelListState, modifier = Modifier.width(300.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(state.grid) { i, channel ->
                var focused by remember { mutableStateOf(false) }
                var held by remember(channel.channelId) { mutableStateOf(false) }
                var longFired by remember(channel.channelId) { mutableStateOf(false) }
                LaunchedEffect(held, longFired) {
                    if (held && !longFired) {
                        delay(550)
                        if (held && !longFired) {
                            longFired = true
                            viewModel.openMenu(channel)
                        }
                    }
                }
                val isCurrent = currentChannel?.let { (it.channelId ?: it.title) == (channel.channelId ?: channel.title) } == true
                Row(
                    Modifier
                        .fillMaxWidth()
                        .then(if (i == 0 && firstFocus != null) Modifier.focusRequester(firstFocus) else Modifier)
                        .then(if (i == 0 && upFocus != null) Modifier.focusProperties { up = upFocus } else Modifier)
                        .then(if (isCurrent) Modifier.focusRequester(currentChannelFocus) else Modifier)
                        .clip(RoundedCornerShape(10.dp))
                        .border(if (focused) com.nuvio.tv.ui.theme.NuvioTheme.focusRing.border(com.nuvio.tv.ui.theme.NuvioTheme.spacing.xxs) else androidx.compose.foundation.BorderStroke(2.dp, Color.Transparent), RoundedCornerShape(10.dp))
                        .onFocusChanged {
                            focused = it.isFocused
                            if (it.isFocused) {
                                // Moving onto a channel shows its videos at once (after a short pause while scrolling past).
                                currentChannel = channel
                                viewModel.previewChannel(channel)
                                if (i >= state.grid.size - 5) viewModel.loadMore()
                            } else {
                                held = false
                                longFired = false
                            }
                        }
                        // A held OK shows the channel's menu; a plain press opens its full page.
                        .onPreviewKeyEvent { e ->
                            val isOk = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                            if (!isOk) return@onPreviewKeyEvent false
                            when (e.type) {
                                KeyEventType.KeyDown -> {
                                    if (e.nativeKeyEvent.repeatCount == 0) {
                                        held = true
                                        longFired = false
                                    }
                                }
                                KeyEventType.KeyUp -> {
                                    if (held && !longFired) viewModel.openSubscribedChannel(channel)
                                    held = false
                                    longFired = false
                                }
                            }
                            true
                        }
                        .clickable { viewModel.openSubscribedChannel(channel) }
                        .background(if (isCurrent) com.nuvio.tv.ui.theme.NuvioTheme.colors.FocusBackground else CardBg)
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AsyncImage(
                        model = channel.thumbnail,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(40.dp).clip(androidx.compose.foundation.shape.CircleShape)
                    )
                    Text(
                        channel.title,
                        color = com.nuvio.tv.ui.theme.NuvioTheme.colors.TextPrimary,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 12.dp)
                    )
                }
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight().onFocusChanged { videosHaveFocus = it.hasFocus }) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
            val gridState = rememberLazyGridState()
            // Back from a video lands on it again; otherwise the remote stays on the channel list.
            val restoredIndex = preview.items.indexOfFirst { it.kind == YtKind.VIDEO && it.videoId == viewModel.lastPlayedVideoId }
            LaunchedEffect(needsInitialFocus, restoredIndex) {
                if (needsInitialFocus && restoredIndex >= 0) gridState.scrollToItem(restoredIndex)
            }
            LaunchedEffect(gridState, preview.canLoadMore, preview.title) {
                snapshotFlow {
                    val info = gridState.layoutInfo
                    (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - 6
                }.collect { nearEnd -> if (nearEnd) viewModel.previewMore() }
            }
            val previewCardWidth = rememberNuTubeCardWidth(0.dp)
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
            val previewColumns = nuTubeGridColumns(maxWidth - FOCUS_ROOM * 2, previewCardWidth)
            LazyVerticalGrid(
                state = gridState,
                columns = nuTubeGridCells(previewColumns, previewCardWidth),
                modifier = Modifier.fillMaxSize(),
                // The cards sit centred between the channel list and the right edge.
                contentPadding = PaddingValues(
                    horizontal = FOCUS_ROOM + ((maxWidth - FOCUS_ROOM * 2 - previewCardWidth * previewColumns - CARD_GAP * (previewColumns - 1)) / 2).coerceAtLeast(0.dp),
                    vertical = FOCUS_ROOM
                ),
                horizontalArrangement = Arrangement.spacedBy(CARD_GAP),
                verticalArrangement = Arrangement.spacedBy(CARD_GAP)
            ) {
                gridItemsIndexed(preview.items) { index, v ->
                    ItemCard(v, viewModel, Modifier.width(previewCardWidth), requestInitialFocus = needsInitialFocus && index == restoredIndex, upFocusRequester = if (index < previewColumns) upFocus else null, onInitialFocus = onInitialFocus, onFocused = { viewModel.prefetch(v) }, onLongClick = { viewModel.openMenu(v) }) { viewModel.start(v, preview.items, onPlay) }
                }
            }
            }
            if (preview.loading && preview.items.isEmpty()) {
                com.nuvio.tv.ui.components.LoadingIndicator(modifier = Modifier.align(Alignment.Center))
            }
            if (!preview.loading && preview.items.isEmpty()) {
                Text(
                    stringResource(R.string.onetube_choose_channel),
                    color = Color.Gray,
                    fontSize = 16.sp,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
        }
        }
    }
}
