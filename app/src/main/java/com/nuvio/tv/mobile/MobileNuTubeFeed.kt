package com.nuvio.tv.mobile

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.LoadingIndicator
import com.nuvio.tv.ui.components.NuvioSectionHeading
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.youtube.FOCUS_ROOM
import com.nuvio.tv.youtube.ItemCard
import com.nuvio.tv.youtube.NuTubeQueueTitle
import com.nuvio.tv.youtube.PhoneEntry
import com.nuvio.tv.youtube.ShowNewQueue
import com.nuvio.tv.youtube.YouTubeViewModel
import com.nuvio.tv.youtube.YtItem
import com.nuvio.tv.youtube.YtKind
import com.nuvio.tv.youtube.YtRow
import com.nuvio.tv.youtube.YtUiState
import com.nuvio.tv.youtube.loadMore
import com.nuvio.tv.youtube.loadMoreRow
import com.nuvio.tv.youtube.nuTubeTitleCase
import com.nuvio.tv.youtube.openCard
import com.nuvio.tv.youtube.openMenu
import com.nuvio.tv.youtube.openSubscribedChannel
import com.nuvio.tv.youtube.phoneFeed
import com.nuvio.tv.youtube.refocusDone
import com.nuvio.tv.youtube.rememberNuTubeCardWidth

/** Scrolls only as far as it takes to see something hidden. */
@OptIn(ExperimentalFoundationApi::class)
private object OnlyIfHidden : BringIntoViewSpec

/** This many entries from the end, the next videos are asked for. */
private const val NEAR_END = 6

/**
 * nuTube's pages on an upright phone, each remembering how far down it was: Back from a channel, a playlist or a
 * search returns to the same place, and a page opened again starts at its top.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MobileNuTubePages(
    pages: SaveableStateHolder,
    page: YtUiState,
    queue: YtRow?,
    viewModel: YouTubeViewModel,
    onPlay: (YtItem) -> Unit,
    toTopTick: Int,
    header: (@Composable () -> Unit)?,
) {
    val depth = viewModel.backStack.size
    val key = if (page.subTitle == null) page.tab.name else "$depth ${page.subTitle} ${page.search?.filter}"
    var open by rememberSaveable { mutableStateOf(listOf<String>()) }
    LaunchedEffect(key, depth) {
        // Pages Back has left: the tab's own stays, and those under this one.
        val left = open.filter { it != key && (it.substringBefore(' ').toIntOrNull() ?: -1) >= depth }
        left.forEach(pages::removeState)
        open = (open - left.toSet() + key).distinct()
    }
    // The TV's way of bringing the highlighted button to a set height opened a channel's page a little way down.
    CompositionLocalProvider(LocalBringIntoViewSpec provides OnlyIfHidden) {
        pages.SaveableStateProvider(key) { MobileNuTubeFeed(page, queue, viewModel, onPlay, toTopTick, header) }
    }
}

/**
 * One page of nuTube as the YouTube app lays it out on a phone: large videos under each other, edge to edge, each with
 * its channel's picture, name and views under it. An upright tablet has them two across. [header] scrolls with them.
 */
@Composable
private fun MobileNuTubeFeed(
    page: YtUiState,
    queue: YtRow?,
    viewModel: YouTubeViewModel,
    onPlay: (YtItem) -> Unit,
    toTopTick: Int,
    header: (@Composable () -> Unit)?,
    grid: LazyGridState = rememberLazyGridState(),
) {
    val shortsTitle = stringResource(R.string.nutube_tab_shorts)
    val relevantTitle = stringResource(R.string.nutube_subs_most_relevant)
    val latestTitle = stringResource(R.string.nutube_subs_latest)
    val moreTitle = stringResource(R.string.nutube_related_suggestions)
    val feed = remember(page) { phoneFeed(page, shortsTitle, relevantTitle, latestTitle, moreTitle) }
    val across = if (LocalConfiguration.current.screenWidthDp >= TABLET_DP) 2 else 1
    val wide = across == 1 // Pictures reach both edges of a phone

    val picture = LocalChannelPictureScroll.current
    if (page.channel != null) SideEffect { picture?.grid = grid }
    // Nothing is highlighted here, so there is no card to give the highlight back to.
    val refocus by viewModel.refocusKey.collectAsState()
    LaunchedEffect(refocus) { if (refocus != null) viewModel.refocusDone() }
    val firstTick = remember { toTopTick }
    LaunchedEffect(toTopTick) { if (toTopTick != firstTick) grid.animateScrollToItem(0) }
    ShowNewQueue(queue != null, grid)
    val loadNext by rememberUpdatedState {
        if (page.rows.isEmpty()) viewModel.loadMore() else feed.endless?.let(viewModel::loadMoreRow)
    }
    val more = if (page.rows.isEmpty()) page.canLoadMore else feed.endless != null
    // What came may all be on the page already: the next is asked for all the same.
    LaunchedEffect(grid, page.grid, page.rows, more) {
        if (more) snapshotFlow {
            grid.layoutInfo.let { (it.visibleItemsInfo.lastOrNull()?.index ?: 0) >= it.totalItemsCount - NEAR_END }
        }.collect { near -> if (near) loadNext() }
    }

    fun play(item: YtItem, from: List<YtItem>) = viewModel.openCard(item, from, onPlay)
    fun menu(item: YtItem) = viewModel.openMenu(item)
    val previews by rememberPreviewKey(grid, feed.entries, viewModel)
    LazyVerticalGrid(
        columns = GridCells.Fixed(across * SHORTS_ACROSS),
        state = grid,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = if (wide) 0.dp else NUTUBE_EDGE, end = if (wide) 0.dp else NUTUBE_EDGE, bottom = NuvioTheme.spacing.xl),
        horizontalArrangement = Arrangement.spacedBy(if (wide) 0.dp else NUTUBE_EDGE),
    ) {
        if (header != null) item("header", { GridItemSpan(maxLineSpan) }) { header() }
        page.channel?.takeIf { it.homeRows != null }?.let { channel ->
            if (page.isEmpty && channel.posts.isEmpty()) item("note", { GridItemSpan(maxLineSpan) }) { ChannelTabNote(page, viewModel) }
            items(channel.posts, key = { "post ${it.id}" }, span = { GridItemSpan(maxLineSpan) }) { ChannelPostCard(it, channel) }
        }
        if (queue != null) item("queue", { GridItemSpan(maxLineSpan) }) { QueueRow(queue, viewModel, onPlay) }
        items(
            feed.entries, key = { it.key },
            span = {
                GridItemSpan(
                    when (it) {
                        is PhoneEntry.Short -> 1
                        is PhoneEntry.Video -> SHORTS_ACROSS
                        else -> maxLineSpan
                    }
                )
            },
            contentType = { it::class },
        ) { entry ->
            val side = Modifier.padding(horizontal = if (wide) NUTUBE_EDGE else 0.dp)
            when (entry) {
                is PhoneEntry.Heading -> if (entry.all != null) YouHeading(entry.title, entry.all, viewModel, side) else NuvioSectionHeading(nuTubeTitleCase(entry.title), side.padding(top = NuvioTheme.spacing.md, bottom = NuvioTheme.spacing.md))
                is PhoneEntry.Video ->
                    if (entry.small) SmallVideo(entry.item, side, { play(entry.item, entry.from) }, { menu(entry.item) })
                    else LargeVideo(entry.item, viewModel, wide, page.channel != null, previews == entry.key, { play(entry.item, entry.from) }, { menu(entry.item) })
                is PhoneEntry.Short -> ShortCard(
                    entry.item, Modifier.fillMaxWidth().padding(NuvioTheme.spacing.xs), { play(entry.item, entry.from) }, { menu(entry.item) }
                )
                is PhoneEntry.Gap -> Spacer(Modifier.height(NuvioTheme.spacing.xl))
                is PhoneEntry.Cards -> YouCards(entry.items, viewModel) { play(it, entry.items) }
                is PhoneEntry.Channel -> ChannelLine(entry.item, side, { play(entry.item, listOf(entry.item)) }, { menu(entry.item) })
                is PhoneEntry.Channels -> LazyRow(
                    Modifier.padding(bottom = NuvioTheme.spacing.md),
                    contentPadding = PaddingValues(horizontal = if (wide) NuvioTheme.spacing.sm else 0.dp),
                ) {
                    items(entry.items, key = { it.channelId ?: it.title }) { channel ->
                        ChannelCircle(
                            channel,
                            { if (page.subs != null) viewModel.openSubscribedChannel(channel) else play(channel, entry.items) },
                            { menu(channel) }
                        )
                    }
                }
            }
        }
        if (more) item("more", { GridItemSpan(maxLineSpan) }) {
            Box(Modifier.fillMaxWidth().padding(NuvioTheme.spacing.xl), Alignment.Center) { LoadingIndicator() }
        }
    }
}

/** What you queued, over Home's videos: a row of small cards with Play Queue. */
@Composable
private fun QueueRow(queue: YtRow, viewModel: YouTubeViewModel, onPlay: (YtItem) -> Unit) {
    val playFocus = remember { FocusRequester() }
    val cardFocus = remember { FocusRequester() }
    val width = rememberNuTubeCardWidth(0.dp)
    Column(Modifier.padding(bottom = NuvioTheme.spacing.md)) {
        NuTubeQueueTitle(playFocus, null, cardFocus) { viewModel.openCard(queue.items.first(), queue.items, onPlay) }
        LazyRow(contentPadding = PaddingValues(horizontal = FOCUS_ROOM)) {
            items(queue.items, key = { it.videoId ?: it.title }) { item ->
                ItemCard(
                    item, viewModel, Modifier.width(width), externalFocusRequester = cardFocus.takeIf { item == queue.items.first() },
                    onFocused = {}, onLongClick = { viewModel.openMenu(item) }
                ) { viewModel.openCard(item, queue.items, onPlay) }
            }
        }
    }
}

/** The room at the page's sides. */
internal val NUTUBE_EDGE = 16.dp

/** Shorts beside each other in the room of one video. */
private const val SHORTS_ACROSS = 2
