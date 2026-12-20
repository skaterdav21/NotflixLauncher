package com.nuvio.tv.youtube

import android.util.Log
import com.nuvio.tv.R
import androidx.lifecycle.viewModelScope
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.nuvio.tv.youtube.YouTubeViewModel.Feed
import com.nuvio.tv.youtube.YouTubeViewModel.Companion.TAG

/**
 * Runs a feed request, trying again if YouTube answers with nothing or an error. Right after a
 * clean install the first answers can be empty until the engine has set up its session, so the
 * first retry also asks it to refresh that.
 */
internal fun YouTubeViewModel.toRows(groups: List<MediaGroup>?): List<YtRow> =
    groups.orEmpty().map { YtRow(it.title.orEmpty(), toItems(it), it, it.nextPageKey != null) }.filter { it.items.isNotEmpty() }
/**
 * Home follows SmartTube's useful order; unknown rows keep their place after the known ones. YouTube's shelves of shows
 * ("Recommended shows": every card a series of episodes) are left out (owner, Dec 17).
 */
internal fun YouTubeViewModel.orderedHomeRows(rows: List<YtRow>): List<YtRow> {
    val priority = listOf("recommended", "recently uploaded", "continue watching", "trending", "live", "music")
    return rows.filterNot { row -> row.items.all { it.kind == YtKind.PLAYLIST } }.sortedBy { row ->
        val title = row.title.lowercase()
        priority.indexOfFirst { title.contains(it) }.let { if (it < 0) priority.size else it }
    }
}
/**
 * Loads a page made of rows. YouTube sends it in batches of rows, and SmartTube keeps taking batches until
 * there are none left; so the first batch shows straight away, and the rest are added underneath as they come.
 */
internal fun YouTubeViewModel.loadRows(label: String, source: () -> io.reactivex.Observable<List<MediaGroup>>) {
    refreshHidden()
    loadJob?.cancel()
    currentGroup = null
    loadJob = viewModelScope.launch {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val signed = runCatching { service.signInService.isSigned }.getOrDefault(false)
                _state.update { it.copy(signedIn = signed) }
                val tab = _state.value.tab
                if (_state.value.subTitle == null && tab.needsSignIn && !signed) return@runCatching
                var got = false
                var lastError: Throwable? = null
                for (attempt in 0 until 3) {
                    try {
                        source().blockingForEach { groups ->
                            val incoming = toRows(groups)
                            if (incoming.isEmpty()) return@blockingForEach
                            val batch = if (label == YtTab.HOME.title) orderedHomeRows(incoming) else incoming
                            val firstEver = !got
                            got = true
                            _state.update { s ->
                                val rows = if (firstEver) batch else s.rows + batch
                                s.copy(
                                    loading = false,
                                    grid = emptyList(),
                                    canLoadMore = false,
                                    rows = if (label == YtTab.HOME.title) orderedHomeRows(rows) else rows
                                )
                            }
                            if (firstEver) {
                                // The first lookup after the app starts is slow, so do it while you're still choosing.
                                batch.firstOrNull()?.items?.firstOrNull { it.kind == YtKind.VIDEO }?.let { lookup(it) }
                            }
                        }
                        lastError = null
                        break
                    } catch (e: Throwable) {
                        lastError = e
                        if (got) break // what's already shown stays
                        if (attempt == 0) runCatching { service.refreshCacheIfNeeded() }
                        if (attempt < 2) Thread.sleep(1500L * (attempt + 1))
                    }
                }
                lastError?.let { if (!got) throw it }
            }
        }
        if (result.isSuccess) lastFeedLoadedAt = android.os.SystemClock.elapsedRealtime()
        result.onFailure { e ->
            Log.e(TAG, "couldn't load $label", e)
            _state.update {
                if (e is NoSuchElementException) it.copy(loading = false)
                else it.copy(loading = false, error = friendlyLoadError(e))
            }
        }
        _state.update { it.copy(loading = false) }
        fetchDeArrow()
    }
}
/** The message for a feed that failed. The engine's "fromNullable" wording means it got nothing back, not a fault the viewer can act on. */
internal fun YouTubeViewModel.friendlyLoadError(e: Throwable): String {
    val message = e.message
    return if (message != null && message.contains("fromNullable")) {
        text(R.string.onetube_error_unavailable)
    } else {
        message ?: text(R.string.onetube_load_failed)
    }
}
internal fun <T> YouTubeViewModel.withRetry(block: () -> T): T {
    var last: Throwable? = null
    for (attempt in 0 until 3) {
        try {
            return block()
        } catch (e: Throwable) {
            last = e
            if (attempt == 0) runCatching { service.refreshCacheIfNeeded() }
            if (attempt < 2) Thread.sleep(1500L * (attempt + 1))
        }
    }
    throw last ?: IllegalStateException("No answer from nuTube")
}
internal fun YouTubeViewModel.rows(groups: List<MediaGroup>?): Feed =
    Feed.Rows(groups.orEmpty().map { YtRow(it.title.orEmpty(), toItems(it), it, it.nextPageKey != null) }.filter { it.items.isNotEmpty() })
internal fun YouTubeViewModel.grid(group: MediaGroup?): Feed = if (group == null) Feed.Nothing else Feed.Grid(group)
internal fun YouTubeViewModel.load(label: String, fetch: () -> Feed) {
    refreshHidden()
    loadJob?.cancel()
    currentGroup = null
    loadJob = viewModelScope.launch {
        val result = withContext(Dispatchers.IO) { runCatching { fetch() } }
        result.fold(
            onSuccess = { feed ->
                lastFeedLoadedAt = android.os.SystemClock.elapsedRealtime()
                when (feed) {
                    Feed.Nothing -> _state.update { it.copy(loading = false) }
                    is Feed.Rows -> {
                        _state.update { it.copy(loading = false, rows = feed.rows, grid = emptyList(), canLoadMore = false) }
                        // The first lookup after the app starts is slow (YouTube's player scripts
                        // load then), so do it now, while you're still choosing.
                        feed.rows.firstOrNull()?.items?.firstOrNull { it.kind == YtKind.VIDEO }?.let { lookup(it) }
                    }
                    is Feed.Grid -> {
                        currentGroup = feed.group
                        _state.update {
                            it.copy(
                                loading = false,
                                rows = emptyList(),
                                grid = toItems(feed.group),
                                canLoadMore = feed.group.nextPageKey != null
                            )
                        }
                    }
                }
                fetchDeArrow()
            },
            onFailure = { e ->
                Log.e(TAG, "couldn't load $label", e)
                _state.update {
                    // "Nothing came back" is an empty page, not a broken connection.
                    if (e is NoSuchElementException) it.copy(loading = false)
                    else it.copy(loading = false, error = friendlyLoadError(e))
                }
            }
        )
    }
}

// ---- DeArrow: community titles and thumbnails ----
/** [item] with its DeArrow title and thumbnail, if they've been looked up and you've left them on. */
internal fun YouTubeViewModel.deArrowCached(item: YtItem): YtItem {
    val id = item.videoId ?: return item
    val (title, thumb) = deArrow[id] ?: return item
    return item.copy(
        title = title?.takeIf { it.isNotBlank() && YouTubeSettings.deArrowTitles(context) } ?: item.title,
        thumbnail = thumb?.takeIf { it.isNotBlank() && YouTubeSettings.deArrowThumbnails(context) } ?: item.thumbnail
    )
}
/** Looks up DeArrow data for what's on screen, and swaps it in as each answer arrives. */
internal fun YouTubeViewModel.fetchDeArrow() {
    if (!YouTubeSettings.deArrowTitles(context) && !YouTubeSettings.deArrowThumbnails(context)) return
    val s = _state.value
    val ids = (s.rows.flatMap { it.items } + s.grid).mapNotNull { it.videoId }.filter { deArrowAsked.add(it) }.take(60)
    if (ids.isEmpty()) return
    viewModelScope.launch(Dispatchers.IO) {
        runCatching {
            service.mediaItemService.getDeArrowDataObserve(ids).blockingForEach { d ->
                val id = d.videoId ?: return@blockingForEach
                deArrow[id] = d.title to d.thumbnailUrl
                _state.update { st ->
                    st.copy(
                        rows = st.rows.map { r -> r.copy(items = r.items.map { if (it.videoId == id) deArrowCached(it) else it }) },
                        grid = st.grid.map { if (it.videoId == id) deArrowCached(it) else it }
                    )
                }
            }
        }.onFailure { Log.w(TAG, "DeArrow lookup failed", it) }
    }
}
internal fun YouTubeViewModel.refreshHidden() {
    hiddenWords = YouTubeSettings.hiddenKeywords(context)
    hiddenChannelIds = YouTubeSettings.hiddenChannels(context).map { it.first }.toSet()
}

// ---- card menu ----
