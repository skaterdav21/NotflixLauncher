package com.nuvio.tv.youtube

import android.util.Log
import androidx.annotation.StringRes
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.R
import androidx.lifecycle.viewModelScope
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.mediaserviceinterfaces.data.SearchOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.nuvio.tv.youtube.YouTubeViewModel.ChannelPreview
import com.nuvio.tv.youtube.YouTubeViewModel.Feed
import com.nuvio.tv.youtube.YouTubeViewModel.Page
import com.nuvio.tv.youtube.YouTubeViewModel.Companion.FEED_MAX_AGE_MS
import com.nuvio.tv.youtube.YouTubeViewModel.Companion.TAG

internal fun YouTubeViewModel.text(@StringRes id: Int, vararg args: Any): String =
    context.withAppLocale().getString(id, *args)
fun YouTubeViewModel.selectTab(tab: YtTab) {
    _error.value = null
    YouTubeContentRegion.apply(context)
    // Remember the page being left, if it finished loading.
    val leaving = _state.value
    if (leaving.tab != tab && !leaving.loading && (leaving.rows.isNotEmpty() || leaving.grid.isNotEmpty())) {
        tabCache[leaving.tab] = leaving to android.os.SystemClock.elapsedRealtime()
    }
    backStack.clear()
    filtersOn = tab != YtTab.HISTORY && tab != YtTab.SHORTS
    channelBlockOn = true
    YouTubeSettings.setLastTab(context, tab)
    val cached = tabCache[tab]?.takeIf {
        android.os.SystemClock.elapsedRealtime() - it.second < FEED_MAX_AGE_MS
    }
    if (cached != null) {
        // Still fresh: show the page as it was, and skip the network.
        _state.value = cached.first.copy(signedIn = _state.value.signedIn)
        return
    }
    _state.update { YtUiState(tab = tab, signedIn = it.signedIn, loading = true) }
    val rowsSource: (() -> io.reactivex.Observable<List<MediaGroup>>)? = when (tab) {
        YtTab.HOME -> { { content.homeObserve } }
        YtTab.LIVE -> { { content.liveObserve } }
        YtTab.MUSIC -> { { content.musicObserve } }
        YtTab.GAMING -> { { content.gamingObserve } }
        YtTab.NEWS -> { { content.newsObserve } }
        YtTab.SPORTS -> { { content.sportsObserve } }
        else -> null
    }
    if (rowsSource != null) {
        loadRows(tab.title, rowsSource)
        return
    }
    load(tab.title) {
        val signed = runCatching { service.signInService.isSigned }.getOrDefault(false)
        _state.update { it.copy(signedIn = signed) }
        if (tab.needsSignIn && !signed) return@load Feed.Nothing
        withRetry {
        when (tab) {
            YtTab.HOME -> rows(content.homeObserve.blockingFirst())
            YtTab.LIVE -> rows(content.liveObserve.blockingFirst())
            YtTab.MUSIC -> rows(content.musicObserve.blockingFirst())
            YtTab.GAMING -> rows(content.gamingObserve.blockingFirst())
            YtTab.NEWS -> rows(content.newsObserve.blockingFirst())
            YtTab.SPORTS -> rows(content.sportsObserve.blockingFirst())
            YtTab.SUBSCRIPTIONS -> grid(content.subscriptionsObserve.blockingFirst())
            YtTab.SHORTS -> grid(content.shortsObserve.blockingFirst())
            YtTab.CHANNELS -> grid(content.subscribedChannelsObserve.blockingFirst())
            YtTab.HISTORY -> grid(content.historyObserve.blockingFirst())
            YtTab.PLAYLISTS -> grid(content.playlistsObserve.blockingFirst())
        }
        }
    }
}
/**
 * Reloads the current feed when it is older than [maxAgeMs]. Used when the app comes back to
 * OneTube: YouTube's recommendations change over time, but a long-lived process would otherwise
 * keep the rows it loaded days ago. Channel, playlist and search pages are left alone.
 */
fun YouTubeViewModel.refreshIfStale(maxAgeMs: Long = FEED_MAX_AGE_MS) {
    val current = _state.value
    if (current.subTitle != null || backStack.isNotEmpty() || current.loading) return
    val now = android.os.SystemClock.elapsedRealtime()
    if (lastFeedLoadedAt > 0L && now - lastFeedLoadedAt < maxAgeMs) return
    refreshNow()
}
/**
 * Reloads the feed on screen now (the header's Refresh button, and a stale feed on resume). It drops
 * this app's copy of the tab and the engine's cached responses first, so new subscription uploads
 * show without restarting the app. Channel, playlist and search pages are left alone.
 */
/** The nuTube page is showing: load the remembered tab the first time. */
fun YouTubeViewModel.ensureLoaded() {
    if (feedRequested) return
    feedRequested = true
    selectTab(_state.value.tab)
}
fun YouTubeViewModel.refreshNow() {
    val current = _state.value
    if (current.subTitle != null || backStack.isNotEmpty() || current.loading) return
    tabCache.remove(current.tab)
    lastFeedLoadedAt = 0L
    viewModelScope.launch {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { service.refreshCacheIfNeeded() }
        }
        selectTab(current.tab)
    }
}
fun YouTubeViewModel.search(query: String) {
    if (query.isBlank()) return
    filtersOn = true
    channelBlockOn = true
    pushPage()
    _state.update {
        it.copy(loading = true, error = null, rows = emptyList(), grid = emptyList(), canLoadMore = false,
            subTitle = text(R.string.onetube_results_for, query.trim()))
    }
    loadRows(query) {
        // Both searches run at once. The channel-filtered answer is always wanted: YouTube's default
        // search often returns video rows when a channel card is expected, and its channel section can be empty.
        val mixed = io.reactivex.Observable.fromCallable {
            content.getSearchObserve(query).blockingFirst()
        }.subscribeOn(io.reactivex.schedulers.Schedulers.io())
        val channels = io.reactivex.Observable.fromCallable {
            runCatching {
                content.getSearchObserve(query, SearchOptions.TYPE_CHANNEL).blockingFirst()
            }.getOrDefault(emptyList())
        }.subscribeOn(io.reactivex.schedulers.Schedulers.io())
        io.reactivex.Observable.zip(mixed, channels) { mixedGroups, channelGroups ->
            Log.i(TAG, "search channels query=$query groups=${channelGroups.size} items=${channelGroups.sumOf { it.mediaItems?.size ?: 0 }}")
            if (channelGroups.isEmpty()) mixedGroups else channelGroups + mixedGroups
        }
    }
}
/** Opens a channel or playlist on top of the current page. */
fun YouTubeViewModel.open(item: YtItem) {
    _error.value = null
    // A channel card with nothing behind it would make the engine return null ("fromNullable
    // result is null"), so say it plainly instead of trying to open it.
    if (item.kind == YtKind.CHANNEL && item.source.reloadPageKey == null && item.channelId == null) {
        _error.value = text(R.string.onetube_error_channel)
        return
    }
    // Cards from the feeds often carry only a playlist id, with no continuation key.
    // Open those by id instead.
    if (item.kind == YtKind.PLAYLIST && item.source.reloadPageKey == null) {
        val playlistId = item.source.playlistId
        if (playlistId.isNullOrBlank()) {
            _error.value = text(R.string.onetube_error_playlist)
            return
        }
        filtersOn = true
        channelBlockOn = true
        pushPage()
        openedPlaylistId = playlistId
        _state.update {
            it.copy(loading = true, error = null, rows = emptyList(), grid = emptyList(), canLoadMore = false,
                subTitle = item.title)
        }
        load(item.title) {
            val byId = runCatching { content.getPlaylist(playlistId) }.getOrNull()
            if (byId != null) {
                grid(byId)
            } else {
                // Home cards sometimes only have a reload/page key behind them, not a
                // playable playlist id. Failing over to that page beats a dead error.
                grid(content.getGroupObserve(item.source).blockingFirst())
            }
        }
        return
    }
    filtersOn = true
    channelBlockOn = item.kind != YtKind.CHANNEL
    pushPage()
    if (item.kind == YtKind.PLAYLIST) openedPlaylistId = item.source.playlistId
    _state.update {
        it.copy(loading = true, error = null, rows = emptyList(), grid = emptyList(), canLoadMore = false,
            subTitle = item.title)
    }
    load(item.title) {
        when (item.kind) {
            // A channel from the Channels list opens its uploads by its reload key; any other by its id.
            YtKind.CHANNEL ->
                if (item.channelId == null && item.source.reloadPageKey != null) grid(content.getGroupObserve(item.source).blockingFirst())
                else rows(content.getChannelObserve(item.source).blockingFirst())
            else -> grid(content.getGroupObserve(item.source).blockingFirst())
        }
    }
}
/** Opens a channel by its id, on top of the current page. Used from the player's YouTube panel. */
fun YouTubeViewModel.openChannel(channelId: String, name: String) {
    pushPage()
    filtersOn = true
    channelBlockOn = false
    _state.update {
        it.copy(loading = true, error = null, rows = emptyList(), grid = emptyList(), canLoadMore = false, subTitle = name)
    }
    loadRows(name) { content.getChannelObserve(channelId) }
}
/**
 * Opens a subscribed channel's full page (its videos, playlists and so on). The Channels list knows a channel only by
 * the key to its uploads, so its id comes from the channel itself, else from a video of its that is already on screen,
 * else from a lookup of that video. Failing all of those, the uploads list opens instead.
 */
fun YouTubeViewModel.openSubscribedChannel(channel: YtItem) {
    channel.channelId?.let { openChannel(it, channel.title); return }
    val shown = _preview.value.takeIf { it.title == channel.title }?.items.orEmpty()
    shown.firstNotNullOfOrNull { it.channelId?.takeIf(String::isNotBlank) }?.let { openChannel(it, channel.title); return }
    val videoId = shown.firstNotNullOfOrNull { it.videoId }
    if (videoId == null) { open(channel); return }
    viewModelScope.launch {
        val id = withContext(Dispatchers.IO) {
            runCatching { service.mediaItemService.getMetadata(videoId)?.channelId }.getOrNull()
        }
        if (id.isNullOrBlank()) open(channel) else openChannel(id, channel.title)
    }
}
/** Opens a pinned playlist straight from its id. */
fun YouTubeViewModel.openPlaylistById(playlistId: String, title: String) {
    _error.value = null
    filtersOn = true
    channelBlockOn = true
    pushPage()
    openedPlaylistId = playlistId
    _state.update {
        it.copy(loading = true, error = null, rows = emptyList(), grid = emptyList(), canLoadMore = false, subTitle = title)
    }
    load(title) { grid(content.getPlaylist(playlistId)) }
}
internal fun YouTubeViewModel.pushPage() {
    // A new page is not a playlist until the open call says so.
    openedPlaylistId = null
    // A page that's still loading has nothing to come back to.
    if (!_state.value.loading) backStack.addLast(Page(_state.value, currentGroup, channelBlockOn))
}
/** Takes the top page off. Returns false when there's nothing to go back to. */
fun YouTubeViewModel.back(): Boolean {
    _error.value = null
    openedPlaylistId = null
    val page = backStack.removeLastOrNull() ?: return false
    loadJob?.cancel()
    currentGroup = page.group
    channelBlockOn = page.channelBlockOn
    _state.value = page.state.copy(loading = false)
    return true
}
/** Loads the next page of row [index], when you're getting near its end. */
fun YouTubeViewModel.loadMoreRow(index: Int) {
    val row = _state.value.rows.getOrNull(index) ?: return
    val group = row.group ?: return
    if (!row.canLoadMore || !rowsLoading.add(group)) return
    viewModelScope.launch {
        val next = withContext(Dispatchers.IO) {
            runCatching { content.continueGroupObserve(group).blockingFirst() }.getOrNull()
        }
        val more = next?.let(::toItems).orEmpty()
        _state.update { s ->
            s.copy(rows = s.rows.map { r ->
                if (r.group === group) r.copy(
                    items = (r.items + more).distinctBy { item -> item.uniqueKey() },
                    group = next ?: group,
                    canLoadMore = next?.nextPageKey != null && more.isNotEmpty()
                ) else r
            })
        }
        rowsLoading.remove(group)
        fetchDeArrow()
    }
}
/** Shows [channel]'s videos beside the list. Waits a moment, so scrolling past channels doesn't ask for each one. */
fun YouTubeViewModel.previewChannel(channel: YtItem) {
    previewJob?.cancel()
    previews[channel.title]?.let { _preview.value = it; return }
    _preview.value = ChannelPreview(title = channel.title, loading = true)
    previewJob = viewModelScope.launch {
        delay(250)
        val group = withContext(Dispatchers.IO) {
            runCatching { content.getGroupObserve(channel.source).blockingFirst() }.getOrNull()
        }
        val result = ChannelPreview(
            title = channel.title,
            items = group?.let(::toItems).orEmpty(),
            canLoadMore = group?.nextPageKey != null,
            group = group
        )
        if (group != null) previews[channel.title] = result
        _preview.value = result
        fetchDeArrow()
    }
}
fun YouTubeViewModel.previewMore() {
    val cur = _preview.value
    val group = cur.group ?: return
    if (cur.loading || !cur.canLoadMore) return
    _preview.value = cur.copy(loading = true)
    viewModelScope.launch {
        val next = withContext(Dispatchers.IO) {
            runCatching { content.continueGroupObserve(group).blockingFirst() }.getOrNull()
        }
        val more = next?.let(::toItems).orEmpty()
        val merged = cur.copy(
            items = (cur.items + more).distinctBy { item -> item.uniqueKey() },
            loading = false,
            canLoadMore = next?.nextPageKey != null && more.isNotEmpty(),
            group = next ?: group
        )
        previews[cur.title] = merged
        if (_preview.value.title == cur.title) _preview.value = merged
        fetchDeArrow()
    }
}
fun YouTubeViewModel.loadMore() {
    val group = currentGroup ?: return
    val s = _state.value
    if (s.loading || s.loadingMore || !s.canLoadMore) return
    _state.update { it.copy(loadingMore = true) }
    viewModelScope.launch {
        val next = withContext(Dispatchers.IO) {
            runCatching { content.continueGroupObserve(group).blockingFirst() }.getOrNull()
        }
        val more = next?.let(::toItems).orEmpty()
        currentGroup = next ?: group
        _state.update {
            it.copy(
                grid = (it.grid + more).distinctBy { item -> item.uniqueKey() },
                loadingMore = false,
                canLoadMore = next?.nextPageKey != null && more.isNotEmpty()
            )
        }
        fetchDeArrow()
    }
}
