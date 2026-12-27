/*
 * Copyright (C) 2026 homelessbrian
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.youtube

import com.nuvio.tv.ui.components.nuvioRowLook
import com.nuvio.tv.ui.components.NuvioSectionHeading
import com.nuvio.tv.ui.components.skinCard
import kotlin.math.roundToInt
import com.nuvio.tv.LocalSidebarExpanded
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GridView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.LoadingIndicator
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.stopHeldLeft
import com.nuvio.tv.ui.util.tryRequestFocus
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The channel list's width while the highlight is in it, and otherwise (just the pictures). */
private val LIST_WIDTH = 260.dp
private val LIST_WIDTH_SMALL = 60.dp

/** A Short's card is this much of a video card's width. */
internal const val SHORT_CARD_SHARE = 0.56f

/** The channel list's "All" line. */
private const val ALL = "all"

/** One line of the channel list: "All" ([channel] null) or a channel. */
private class SubsEntry(val key: String, val channel: YtItem?)

private fun YtItem.channelKey(): String = channelId ?: source.reloadPageKey ?: title

/** Asks for the highlight over the next few frames, until what it's for has been placed. */
private suspend fun FocusRequester.requestSoon(): Boolean {
    repeat(30) {
        withFrameNanos { }
        if (tryRequestFocus()) return true
    }
    return false
}

/**
 * Subscriptions, laid out like YouTube's: your channels down the left (All, the channels YouTube lists first, then
 * A to Z), and beside them what's picked. All shows "Most relevant", the Shorts from your channels and then everything
 * newest first; a channel shows its videos with its Shorts after the first line. The page opens on the first video,
 * with the list shrunk to the channels' pictures; it opens out while the highlight is in it (Left or Back from the
 * videos). Moving down it shows each channel's videos, and OK opens the channel's page.
 */
@Composable
internal fun NuTubeSubscriptions(
    state: YtUiState,
    subs: YtSubsPage,
    viewModel: YouTubeViewModel,
    onPlay: (YtItem) -> Unit,
    needsInitialFocus: Boolean,
    firstFocus: FocusRequester?,
    scrollToTopTick: Int,
    upFocus: FocusRequester?,
    /** The line of videos the highlight just moved to, counted from the top. */
    onRowFocused: (Int) -> Unit,
    onInitialFocus: () -> Unit
) {
    val preview by viewModel.preview.collectAsState()
    val refocusKey by viewModel.refocusKey.collectAsState()
    val entries = remember(subs.topChannels, subs.channels) {
        buildList {
            add(SubsEntry(ALL, null))
            subs.topChannels.forEach { add(SubsEntry("t:" + it.channelKey(), it)) }
            subs.channels.forEach { add(SubsEntry("a:" + it.channelKey(), it)) }
        }.distinctBy { it.key }
    }
    val azStart = entries.indexOfFirst { it.key.startsWith("a:") }
    // Back from a channel's page: the line that opened it.
    var pickedKey by rememberSaveable { mutableStateOf(entries.firstOrNull { it.key == refocusKey }?.key ?: ALL) }
    val pickedIndex = entries.indexOfFirst { it.key == pickedKey }.coerceAtLeast(0)
    val picked = entries[pickedIndex].channel
    var inList by remember { mutableStateOf(false) }
    var inVideos by remember { mutableStateOf(false) }
    val listWidth by animateDpAsState(if (inList) LIST_WIDTH else LIST_WIDTH_SMALL, tween(220), label = "subsList") // theme-check: ok (animation label)
    val pickedFocus = remember { FocusRequester() }
    val videosFocus = firstFocus ?: remember { FocusRequester() }
    val listState = rememberLazyListState()
    // Where the videos are scrolled to; another channel starts at its top.
    val videosState = remember(pickedKey) { LazyGridState() }
    // And how far along its first row is, when that is a row (Most relevant, Shorts).
    val firstRowState = remember(pickedKey) { LazyListState() }
    val scope = rememberCoroutineScope()

    suspend fun focusPicked() {
        if (listState.layoutInfo.visibleItemsInfo.none { it.index == pickedIndex }) listState.scrollToItem(pickedIndex)
        pickedFocus.requestSoon()
    }
    /** Onto the first video, or the list when there are none. */
    suspend fun focusFirstVideo() {
        videosState.scrollToItem(0)
        if (firstRowState.layoutInfo.totalItemsCount > 0) firstRowState.scrollToItem(0)
        if (!videosFocus.requestSoon()) focusPicked()
    }
    // Its videos, after a short pause while scrolling past (previewChannel).
    LaunchedEffect(pickedKey) {
        picked?.let { if (viewModel.preview.value.title != it.title) viewModel.previewChannel(it) }
    }
    val shown = when {
        picked == null -> subs.relevant + subs.shorts + state.grid
        preview.title == picked.title -> preview.items
        else -> emptyList()
    }
    // The video you came back from, or the card that takes over from one that was removed.
    val returnKey = refocusKey ?: viewModel.lastPlayedVideoId.takeIf { needsInitialFocus }?.let { id -> shown.firstOrNull { it.videoId == id }?.uniqueKey() }
    val returning = returnKey != null && shown.any { it.uniqueKey() == returnKey }
    LaunchedEffect(Unit) {
        if (refocusKey == pickedKey) {
            focusPicked()
            onInitialFocus()
        }
    }
    val loaded = shown.isNotEmpty() || (if (picked == null) entries.size > 1 else preview.title == picked.title && !preview.loading)
    // Opened, from the side menu or by picking the tab: onto the first video as soon as there is one.
    var opening by remember { mutableStateOf(refocusKey == null && !returning) }
    val toFirstVideo = opening && !returning && refocusKey == null && loaded && !LocalSidebarExpanded.current
    LaunchedEffect(toFirstVideo) {
        if (toFirstVideo) {
            focusFirstVideo()
            opening = false
            onInitialFocus()
        }
    }
    // Down from the tabs.
    var handledTick by remember { mutableIntStateOf(scrollToTopTick) }
    LaunchedEffect(scrollToTopTick) {
        if (scrollToTopTick > handledTick) {
            handledTick = scrollToTopTick
            focusFirstVideo()
        }
    }
    BackHandler(enabled = inVideos) { scope.launch { focusPicked() } }

    BoxWithConstraints(Modifier.fillMaxSize().padding(start = CARD_EDGE)) {
    // The videos keep the width they have beside the closed list, so nothing changes size as it opens.
    val videosWidth = maxWidth - LIST_WIDTH_SMALL - NuvioTheme.spacing.md
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
        LazyColumn(
            state = listState,
            modifier = Modifier.width(listWidth).fillMaxHeight().onFocusChanged { inList = it.hasFocus }.focusProperties {
                // Always onto the picked line: landing on another would change the videos.
                onEnter = {
                    if (listState.layoutInfo.visibleItemsInfo.any { it.index == pickedIndex }) {
                        pickedFocus.tryRequestFocus()
                    } else {
                        cancelFocusChange()
                        scope.launch { focusPicked() }
                    }
                }
            },
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs),
            contentPadding = PaddingValues(bottom = NuvioTheme.spacing.xl)
        ) {
            itemsIndexed(entries, key = { _, e -> e.key }) { i, entry ->
                Column {
                    if (i == azStart && inList) Text(
                        stringResource(R.string.nutube_subs_az),
                        color = NuvioTheme.extendedColors.textSecondary,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = NuvioTheme.spacing.md, vertical = NuvioTheme.spacing.xs)
                    )
                    SubsLine(
                        entry,
                        picked = i == pickedIndex || (entry.channel != null && entry.channel.channelKey() == picked?.channelKey()),
                        small = !inList,
                        modifier = Modifier
                            .then(if (i == pickedIndex) Modifier.focusRequester(pickedFocus) else Modifier)
                            .then(if (i == 0 && upFocus != null) Modifier.focusProperties { up = upFocus } else Modifier),
                        onFocus = { pickedKey = entry.key },
                        onPick = {
                            if (entry.channel != null) viewModel.openSubscribedChannel(entry.channel, returnKey = entry.key)
                            else scope.launch { focusFirstVideo() }
                        },
                        onHold = { entry.channel?.let { viewModel.openMenu(it) } }
                    )
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxHeight().clipToBounds().wrapContentWidth(Alignment.Start, unbounded = true).width(videosWidth).onFocusChanged { inVideos = it.hasFocus }.stopHeldLeft(pane = true)) {
            SubsVideos(videosWidth, state, subs, picked, preview, viewModel, onPlay, videosState, firstRowState, videosFocus, returnKey.takeIf { returning }, upFocus, onRowFocused, onInitialFocus)
        }
    }
    }
}

/** What's picked in the list: everything, or one channel's videos. */
@Composable
private fun SubsVideos(
    width: Dp,
    state: YtUiState,
    subs: YtSubsPage,
    channel: YtItem?,
    preview: YouTubeViewModel.ChannelPreview,
    viewModel: YouTubeViewModel,
    onPlay: (YtItem) -> Unit,
    gridState: LazyGridState,
    firstRowState: LazyListState,
    firstCard: FocusRequester,
    returnKey: String?,
    upFocus: FocusRequester?,
    onRowFocused: (Int) -> Unit,
    onInitialFocus: () -> Unit
) {
    val items = if (channel == null) state.grid else preview.items.takeIf { preview.title == channel.title }.orEmpty()
    val shorts = remember(items, subs, channel) { if (channel == null) subs.shorts else items.filter { it.isShorts } }
    val videos = remember(items, channel) { if (channel == null) items else items.filterNot { it.isShorts } }
    val relevant = if (channel == null) subs.relevant else emptyList()
    val canLoadMore = if (channel == null) state.canLoadMore else preview.canLoadMore
    LaunchedEffect(gridState, canLoadMore, channel?.channelKey()) {
        snapshotFlow {
            val info = gridState.layoutInfo
            (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - 8
        }.collect { nearEnd -> if (nearEnd && canLoadMore) { if (channel == null) viewModel.loadMore() else viewModel.previewMore() } }
    }
    val usualWidth = rememberNuTubeCardWidth(LIST_WIDTH_SMALL)
    // As many as nearly fit, sized to fill the line. A row's cards are nuTube's usual ones, running off under its fade.
    val across = width - FOCUS_ROOM * 2
    val columns = ((across + CARD_GAP) / (usualWidth + CARD_GAP)).roundToInt().coerceAtLeast(1)
    val cardWidth = (across - CARD_GAP * (columns - 1)) / columns
    val rowCardWidth = rememberNuTubeCardWidth(LIST_WIDTH_SMALL, inRow = true)
    val shortsTitle = stringResource(R.string.nutube_tab_shorts)
    val latestTitle = stringResource(if (channel == null) R.string.nutube_subs_latest else R.string.nutube_subs_latest_videos)
    val relevantTitle = subs.relevantTitle ?: stringResource(R.string.nutube_subs_most_relevant)
    Box(Modifier.fillMaxSize()) {
        // Your channels' newest videos come after their Shorts; on a channel its Shorts follow the first line.
        val before = if (channel == null) 0 else minOf(columns, videos.size)
        val whole: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
        // Back from a video further down: its line comes into view, so its card can take the highlight.
        LaunchedEffect(returnKey, videos.size) {
            val at = videos.indexOfFirst { it.uniqueKey() == returnKey }
            if (returnKey == null || at < 0) return@LaunchedEffect
            val rowsAbove = (if (relevant.isEmpty()) 0 else 1) + 1 + if (shorts.isEmpty() || (channel != null && at < before)) 0 else 1
            gridState.scrollToItem(rowsAbove + at)
        }
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(columns),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = FOCUS_ROOM, end = FOCUS_ROOM, top = FOCUS_ROOM, bottom = NuvioTheme.spacing.xl),
            horizontalArrangement = Arrangement.spacedBy(CARD_GAP),
            verticalArrangement = Arrangement.spacedBy(CARD_GAP)
        ) {
            fun cards(from: Int, to: Int) {
                for (index in from until to) {
                    val v = videos[index]
                    item(key = "v:" + index + v.uniqueKey()) {
                        ItemCard(
                            v, viewModel, Modifier.fillMaxWidth(),
                            requestInitialFocus = v.uniqueKey() == returnKey,
                            upFocusRequester = if (relevant.isEmpty() && (shorts.isEmpty() || channel != null) && index < columns) upFocus else null,
                            externalFocusRequester = if (index == 0 && relevant.isEmpty() && (shorts.isEmpty() || channel != null)) firstCard else null,
                            onInitialFocus = onInitialFocus,
                            stopRight = index % columns == columns - 1 || index == videos.size - 1,
                            onFocused = {
                                viewModel.prefetch(v)
                                onRowFocused(if (relevant.isEmpty() && (shorts.isEmpty() || channel != null)) index / columns else 1 + index / columns)
                            },
                            onLongClick = { viewModel.openMenu(v) }
                        ) { viewModel.openCard(v, videos, onPlay) }
                    }
                }
            }
            fun row(key: String, title: String, of: List<YtItem>, tall: Boolean, first: Boolean) {
                item(key = key, span = whole) {
                    SubsRow(title, of, viewModel, onPlay, if (first) firstRowState else rememberLazyListState(), if (tall) rowCardWidth * SHORT_CARD_SHARE else rowCardWidth, tall, firstCard.takeIf { first }, returnKey, upFocus.takeIf { first }, { onRowFocused(if (first) 0 else 1) }, onInitialFocus)
                }
            }
            if (relevant.isNotEmpty()) row("relevant", relevantTitle, relevant, tall = false, first = true)
            if (channel == null && shorts.isNotEmpty()) row("shorts", shortsTitle, shorts, tall = true, first = relevant.isEmpty())
            if (videos.isNotEmpty()) item(key = "latest", span = whole) { SubsHeading(channel?.title?.let { "$it  ·  $latestTitle" } ?: latestTitle) }
            cards(0, before)
            if (channel != null && shorts.isNotEmpty()) row("shorts", shortsTitle, shorts, tall = true, first = videos.isEmpty())
            cards(before, videos.size)
        }
        if (channel != null && items.isEmpty()) {
            if (preview.loading || preview.title != channel.title) LoadingIndicator(modifier = Modifier.align(Alignment.Center))
            else Text(
                stringResource(R.string.nutube_nothing_here),
                color = NuvioTheme.extendedColors.textSecondary,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.align(Alignment.Center)
            )
        }
    }
}

/** A titled row of cards across the videos (Most relevant, Shorts). */
@Composable
private fun SubsRow(
    title: String,
    items: List<YtItem>,
    viewModel: YouTubeViewModel,
    onPlay: (YtItem) -> Unit,
    rowState: LazyListState,
    cardWidth: Dp,
    tall: Boolean,
    firstCard: FocusRequester?,
    returnKey: String?,
    upFocus: FocusRequester?,
    onFocused: () -> Unit,
    onInitialFocus: () -> Unit
) {
    LaunchedEffect(returnKey) {
        val at = items.indexOfFirst { it.uniqueKey() == returnKey }
        if (at > 0) rowState.scrollToItem(at)
    }
    Column {
        SubsHeading(title)
        LazyRow(
            modifier = Modifier.nuTubeRowEndFade(rowState),
            state = rowState,
            contentPadding = PaddingValues(vertical = FOCUS_ROOM),
            horizontalArrangement = Arrangement.spacedBy(CARD_GAP)
        ) {
            itemsIndexed(items, key = { i, v -> "$i${v.uniqueKey()}" }) { i, v ->
                ItemCard(
                    v, viewModel, Modifier.width(cardWidth),
                    requestInitialFocus = v.uniqueKey() == returnKey,
                    upFocusRequester = upFocus,
                    externalFocusRequester = firstCard.takeIf { i == 0 },
                    onInitialFocus = onInitialFocus,
                    stopRight = i == items.size - 1,
                    tall = tall,
                    onFocused = { viewModel.prefetch(v); onFocused() },
                    onLongClick = { viewModel.openMenu(v) }
                ) { viewModel.openCard(v, items, onPlay) }
            }
        }
    }
}

@Composable
private fun SubsHeading(text: String) =
    NuvioSectionHeading(nuTubeTitleCase(text), Modifier.padding(start = CARD_PADDING), small = true)

/** One line of the channel list; holding OK opens a channel's menu. */
@Composable
private fun SubsLine(entry: SubsEntry, picked: Boolean, small: Boolean, modifier: Modifier, onFocus: () -> Unit, onPick: () -> Unit, onHold: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    var held by remember(entry.key) { mutableStateOf(false) }
    var longFired by remember(entry.key) { mutableStateOf(false) }
    LaunchedEffect(held, longFired) {
        if (held && !longFired && entry.channel != null) {
            delay(550)
            longFired = true
            onHold()
        }
    }
    val colors = NuvioTheme.colors
    val shape = RoundedCornerShape(NuvioTheme.radii.md)
    Row(
        modifier
            .fillMaxWidth()
            .nuvioRowLook(focused, shape, if (!picked) Color.Transparent else if (small) colors.BackgroundElevated else colors.FocusBackground) // closed, it must not look highlighted
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) {
                    onFocus()
                } else {
                    held = false
                    longFired = false
                }
            }
            .onPreviewKeyEvent { e ->
                if (e.key != Key.DirectionCenter && e.key != Key.Enter && e.key != Key.NumPadEnter) return@onPreviewKeyEvent false
                when (e.type) {
                    KeyEventType.KeyDown -> if (e.nativeKeyEvent.repeatCount == 0) {
                        held = true
                        longFired = false
                    }
                    KeyEventType.KeyUp -> {
                        if (held && !longFired) onPick()
                        held = false
                        longFired = false
                    }
                }
                true
            }
            .clickable(interactionSource = null, indication = null, onClick = onPick)
            .padding(NuvioTheme.spacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val channel = entry.channel
        Box {
            if (channel == null) {
                Box(Modifier.size(PICTURE).skinCard(CircleShape, colors.BackgroundCard), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.GridView, contentDescription = stringResource(R.string.nutube_subs_all), tint = colors.TextPrimary, modifier = Modifier.size(PICTURE / 2))
                }
            } else {
                AsyncImage(
                    model = channel.thumbnail,
                    contentDescription = channel.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(PICTURE).clip(CircleShape)
                )
            }
            // Videos you haven't seen yet, as YouTube marks them.
            if (channel?.hasNew == true) Box(Modifier.align(Alignment.TopEnd).size(NuvioTheme.spacing.sm).clip(CircleShape).background(colors.Secondary))
        }
        if (!small) Text(
            channel?.title ?: stringResource(R.string.nutube_subs_all),
            color = colors.TextPrimary,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = NuvioTheme.spacing.md)
        )
    }
}

private val PICTURE = 36.dp
