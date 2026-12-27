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
fun YouTubeViewModel.selectTab(tab: YtTab, keepShowing: Boolean = false) {
    _error.value = null
    YouTubeContentRegion.apply(context)
    // Remember the page being left, if it finished loading.
    val leaving = _state.value
    if (leaving.tab != tab && !leaving.loading && (leaving.rows.isNotEmpty() || leaving.grid.isNotEmpty())) {
        tabCache[leaving.tab] = leaving to android.os.SystemClock.elapsedRealtime()
    }
    backStack.clear()
    filtersOn = tab.isFiltered
    channelBlockOn = true
    YouTubeSettings.setLastTab(context, tab)
    val cached = tabCache[tab]?.takeIf {
        android.os.SystemClock.elapsedRealtime() - it.second < tabCacheMaxAge(tab) // Fork: shorter for Subscriptions, History
    }
    if (cached != null) {
        // Still fresh: show the page as it was, and skip the network.
        _state.value = cached.first.copy(signedIn = _state.value.signedIn)
        return
    }
    if (!keepShowing) _state.update { YtUiState(tab = tab, signedIn = it.signedIn, loading = true) }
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
            YtTab.SUBSCRIPTIONS -> subscriptionsFeed()
            YtTab.SHORTS -> grid(content.shortsObserve.blockingFirst())
            YtTab.LIBRARY -> youRows(whole = true)
        }
        }
    }
}
/**
 * Reloads the current feed when it is older than [maxAgeMs]. Used when the app comes back to
 * nuTube: YouTube's recommendations change over time, but a long-lived process would otherwise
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
            runCatching { service.warmUpCacheIfNeeded() }
        }
        selectTab(current.tab)
    }
}
fun YouTubeViewModel.search(query: String) {
    if (query.isBlank()) return
    filtersOn = true
    channelBlockOn = true
    pushPage()
    showSearch(YtSearch(query.trim()))
}
/** A filter chip over the results: swaps them in place, so Back still leaves the search. */
fun YouTubeViewModel.setSearchFilter(filter: YtSearchFilter) {
    val search = _state.value.search ?: return
    if (search.filter != filter) showSearch(search.copy(filter = filter))
}
private fun YouTubeViewModel.showSearch(search: YtSearch) {
    val query = search.query
    _error.value = null
    _state.update {
        it.copy(loading = true, error = null, rows = emptyList(), grid = emptyList(), canLoadMore = false,
            subTitle = text(R.string.nutube_results_for, query), search = search)
    }
    // Never just the query: "Home" would order the rows as the Home tab's.
    val label = "search: $query"  // theme-check: ok: for the log only
    fun only(options: Int) = content.getSearchObserve(query, options).blockingFirst()
    when (search.filter) {
        YtSearchFilter.ALL -> load(label) { searchAll(query) }
        YtSearchFilter.VIDEOS -> load(label) { searchGrid(only(SearchOptions.TYPE_VIDEO)) }
        YtSearchFilter.CHANNELS -> load(label) { searchGrid(only(SearchOptions.TYPE_CHANNEL)) }
        YtSearchFilter.LIVE -> load(label) { searchGrid(only(SearchOptions.FEATURE_LIVE)) }
        YtSearchFilter.SHORTS -> load(label) { searchGrid(NuTubeSearch.shorts(query)) }
    }
}
/** A filtered search is one long section, shown as a grid that keeps loading. */
private fun YouTubeViewModel.searchGrid(groups: List<MediaGroup>?): Feed =
    grid(groups.orEmpty().firstOrNull { !it.mediaItems.isNullOrEmpty() })
/**
 * Everything a search finds, a row for each kind: videos, channels, live, then Shorts. Each row is its own filtered
 * search (all at once), under our own title: YouTube's unfiltered answer mixes in sections of its choosing
 * ("Over 20 minutes", a second row of channels) ahead of the videos. nuTube's own search has the Shorts row whatever
 * Hide Shorts says, as it has the Shorts filter; the app-wide search leaves it out ([withShorts]).
 */
private fun YouTubeViewModel.searchAll(query: String, withShorts: Boolean = true): Feed {
    class Section(val title: Int, val shorts: Boolean = false, val find: () -> List<MediaGroup>?)
    fun filtered(options: Int) = { content.getSearchObserve(query, options).blockingFirst() }
    val sections = listOfNotNull(
        Section(YtSearchFilter.VIDEOS.labelRes, find = filtered(SearchOptions.TYPE_VIDEO)),
        Section(YtSearchFilter.CHANNELS.labelRes, find = filtered(SearchOptions.TYPE_CHANNEL)),
        Section(YtSearchFilter.LIVE.labelRes, find = filtered(SearchOptions.FEATURE_LIVE)),
        Section(YtSearchFilter.SHORTS.labelRes, shorts = true) { NuTubeSearch.shorts(query) }
            .takeIf { withShorts }
    )
    val answers = sections.map { section ->
        // Asked again when it fails, as the feeds are; a kind that still fails is left out, not the whole search.
        io.reactivex.Observable.fromCallable { runCatching { section.find().orEmpty() }.recoverCatching { section.find().orEmpty() } }
            .subscribeOn(io.reactivex.schedulers.Schedulers.io()).replay().apply { connect() }
    }.map { it.blockingFirst() }
    if (answers.all { it.isFailure }) answers.first().getOrThrow()
    return Feed.Rows(sections.zip(answers).mapNotNull { (section, answer) ->
        val group = answer.getOrNull()?.firstOrNull { !it.mediaItems.isNullOrEmpty() } ?: return@mapNotNull null
        val items = toItems(group, section.shorts).ifEmpty { return@mapNotNull null }
        YtRow(text(section.title), items, group, group.nextPageKey != null)
    })
}
/** The app-wide search's nuTube part: a row of videos for [query], or a row for every kind. Empty when YouTube doesn't answer. */
internal suspend fun YouTubeViewModel.searchRows(query: String, everyKind: Boolean): List<YtRow> = withContext(Dispatchers.IO) {
    refreshHidden()
    runCatching {
        if (everyKind) (searchAll(query, withShorts = !YouTubeSettings.hideShorts(context)) as? Feed.Rows)?.rows.orEmpty()
        else rowOf(YtSearchFilter.VIDEOS, content.getSearchObserve(query, SearchOptions.TYPE_VIDEO).blockingFirst())
    }.onFailure { Log.w(TAG, "search failed", it) }.getOrDefault(emptyList())
}
private fun YouTubeViewModel.rowOf(kind: YtSearchFilter, groups: List<MediaGroup>?): List<YtRow> {
    val group = groups.orEmpty().firstOrNull { !it.mediaItems.isNullOrEmpty() } ?: return emptyList()
    val items = toItems(group).ifEmpty { return emptyList() }
    return listOf(YtRow(text(kind.labelRes), items, group, group.nextPageKey != null))
}
/**
 * Subscriptions, laid out like YouTube's: the newest-first list from the engine, plus the "Most relevant" row, your
 * channels' Shorts and the channel list, which the engine leaves out ([SubscriptionsPage] reads them from the same
 * YouTube page). If that read fails, the channel list and Shorts come from the engine instead.
 */
private fun YouTubeViewModel.subscriptionsFeed(): Feed {
    val latest = content.subscriptionsObserve.blockingFirst()
    val page = runCatching { SubscriptionsPage.load() }
        .onFailure { Log.w(TAG, "subscriptions page read failed", it) }.getOrNull()
    fun channel(c: SubscriptionsPage.Channel): YtItem? = toItem(c.item)?.copy(channelId = c.channelId, hasNew = c.item.hasNewContent())
    fun key(item: YtItem) = item.channelId ?: item.title.lowercase()
    // YouTube's page lists only the first handful of channels; the engine has them all. The page's own entries win
    // where both have one: they carry the new-video dot.
    val everyone = runCatching { content.subscribedChannelsByNameObserve.blockingFirst() }
        .onFailure { Log.w(TAG, "subscribed channels read failed", it) }
        .getOrNull()?.mediaItems.orEmpty().mapNotNull { i -> toItem(i)?.copy(hasNew = i.hasNewContent()) }
    everyone.forEach { NuTubeChannelPictures.put(context, it.title, it.channelId, it.thumbnail) }
    fun merged(fromPage: List<YtItem>): List<YtItem> {
        val byKey = LinkedHashMap<String, YtItem>()
        everyone.forEach { byKey.putIfAbsent(key(it), it) }
        fromPage.forEach { byKey[key(it)] = it.copy(hasNew = it.hasNew || byKey[key(it)]?.hasNew == true) }
        return byKey.values.sortedBy { it.title.lowercase() }
    }
    val withShorts = !YouTubeSettings.hideShorts(context)
    val subs = if (page != null) YtSubsPage(
        relevantTitle = page.relevantTitle?.takeIf { it.isNotBlank() },
        relevant = itemsOf(page.relevant),
        shorts = if (withShorts) itemsOf(page.shorts, forceShorts = true) else emptyList(),
        topChannels = page.topChannels.mapNotNull(::channel).distinctBy(::key),
        channels = merged(page.allChannels.mapNotNull(::channel))
    ) else YtSubsPage(channels = merged(emptyList()))
    if (latest == null) {
        _state.update { it.copy(subs = subs) }
        return Feed.Nothing
    }
    return Feed.Grid(latest, subs)
}
/** Opens a channel or playlist on top of the current page. */
fun YouTubeViewModel.open(item: YtItem) {
    _error.value = null
    pendingReturnKey = item.uniqueKey()
    // A channel card with nothing behind it would make the engine return null ("fromNullable
    // result is null"), so say it plainly instead of trying to open it.
    if (item.kind == YtKind.CHANNEL && item.source.reloadPageKey == null && item.channelId == null) {
        _error.value = text(R.string.nutube_error_channel)
        return
    }
    // Cards from the feeds often carry only a playlist id, with no continuation key.
    // Open those by id instead.
    if (item.kind == YtKind.PLAYLIST && item.source.reloadPageKey == null) {
        val playlistId = item.source.playlistId
        if (playlistId.isNullOrBlank()) {
            _error.value = text(R.string.nutube_error_playlist)
            return
        }
        filtersOn = true
        channelBlockOn = true
        pushPage()
        openedPlaylistId = playlistId
        _state.update {
            it.copy(loading = true, error = null, rows = emptyList(), grid = emptyList(), canLoadMore = false,
                subTitle = item.title, isPlaylist = true)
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
            subTitle = item.title, isPlaylist = item.kind == YtKind.PLAYLIST)
    }
    // Fork: a channel's page gets its header (NuTubeChannelPage.kt); the card already has its picture and count.
    if (item.kind == YtKind.CHANNEL && item.channelId != null) {
        loadChannelDetails(item.channelId, item.title, avatar = item.thumbnail, subscribers = item.meta?.let(::subscriberCountOnly))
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
fun YouTubeViewModel.openChannel(channelId: String, name: String, picture: String? = null) {
    pushPage()
    filtersOn = true
    channelBlockOn = false
    _state.update {
        it.copy(loading = true, error = null, rows = emptyList(), grid = emptyList(), canLoadMore = false, subTitle = name)
    }
    loadChannelDetails(channelId, name, avatar = picture) // Fork: the page's header
    loadRows(name) { content.getChannelObserve(channelId) }
}
/** Opens a pinned playlist straight from its id. */
fun YouTubeViewModel.openPlaylistById(playlistId: String, title: String) {
    _error.value = null
    filtersOn = true
    channelBlockOn = true
    pushPage()
    openedPlaylistId = playlistId
    _state.update {
        it.copy(loading = true, error = null, rows = emptyList(), grid = emptyList(), canLoadMore = false, subTitle = title, isPlaylist = true)
    }
    load(title) { grid(content.getPlaylist(playlistId)) }
}
internal fun YouTubeViewModel.pushPage() {
    // A new page is not a playlist until the open call says so.
    openedPlaylistId = null
    // A page that's still loading has nothing to come back to.
    val returnKey = pendingReturnKey.also { pendingReturnKey = null } ?: lastPlayedCard()
    // The new page opens at its top, also when the video played last is on it (a channel opened from its video).
    lastPlayedVideoId = null
    if (!_state.value.loading) backStack.addLast(Page(_state.value, currentGroup, channelBlockOn, returnKey, reloadPage))
    // A channel's header, the Subscriptions rows and the search chips are their page's alone.
    _state.update { it.copy(channel = null, subs = null, search = null, isPlaylist = false, yours = null) }
}
/** The card on this page of the video played last: a page opened from the player goes back to it. */
private fun YouTubeViewModel.lastPlayedCard(): String? {
    val id = lastPlayedVideoId ?: return null
    val page = _state.value
    return (page.rows.flatMap { it.items } + page.grid).firstOrNull { it.kind == YtKind.VIDEO && it.videoId == id }?.uniqueKey()
}
/** Takes the top page off. Returns false when there's nothing to go back to. */
fun YouTubeViewModel.back(): Boolean {
    _error.value = null
    openedPlaylistId = null
    val page = backStack.removeLastOrNull() ?: run {
        if (_state.value.subTitle == null) return false
        // Opened while its tab was still loading, which left nothing to come back to.
        selectTab(_state.value.tab)
        return true
    }
    loadJob?.cancel()
    reloadPage = page.reload
    currentGroup = page.group
    channelBlockOn = page.channelBlockOn
    _state.value = page.state.copy(loading = false)
    filtersOn = _state.value.isFiltered
    refocusKey.value = page.returnKey // Fork: back onto the card that opened the page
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
        val more = next?.let { toItems(it, forceShorts = row.items.all(YtItem::isShorts)) }.orEmpty()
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
            items = group?.let { toItems(it) }.orEmpty(),
            canLoadMore = group?.nextPageKey != null,
            failed = group == null,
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
        val more = next?.let { toItems(it) }.orEmpty()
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
        val more = next?.let { toItems(it, s.shortsOnly) }.orEmpty()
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
