package com.nuvio.tv.youtube

import android.util.Log
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.nuvio.tv.youtube.YouTubeViewModel.Companion.FEED_MAX_AGE_MS
import com.nuvio.tv.youtube.YouTubeViewModel.Companion.TAG

/*
 * Fork: pages that change when you watch something are brought up to date when you come back from the player,
 * without the spinner: Library gains the video, Subscriptions shows what YouTube now says. The cards'
 * progress bars follow on their own (YouTubeProgress.changes).
 */

/** The tabs whose page depends on what you've watched. */
private val WATCH_DEPENDENT_TABS = setOf(YtTab.SUBSCRIPTIONS, YtTab.LIBRARY)

/** How long these tabs' saved pages are shown before they're loaded again (other tabs keep theirs for an hour). */
private const val WATCH_DEPENDENT_MAX_AGE_MS = 5 * 60 * 1000L

/** How long a tab's saved page is shown again before it's loaded afresh. */
internal fun tabCacheMaxAge(tab: YtTab): Long =
    if (tab in WATCH_DEPENDENT_TABS) WATCH_DEPENDENT_MAX_AGE_MS else FEED_MAX_AGE_MS

/** A video started playing: the pages that depend on it are out of date. */
internal fun YouTubeViewModel.noteWatched() {
    watchedSinceLoad = true
    WATCH_DEPENDENT_TABS.forEach { tabCache.remove(it) }
}

/** Back on the nuTube page after the player: reload the tab on screen in place if watching changed it. */
fun YouTubeViewModel.refreshAfterWatching() {
    if (!watchedSinceLoad) return
    val shown = _state.value
    if (shown.subTitle != null || backStack.isNotEmpty() || shown.loading) return
    watchedSinceLoad = false
    val tab = shown.tab
    if (tab !in WATCH_DEPENDENT_TABS || !shown.signedIn) return
    if (tab == YtTab.LIBRARY) return refreshLibrary()
    viewModelScope.launch {
        val group = withContext(Dispatchers.IO) {
            runCatching {
                // The engine keeps its answers for a while; without this the same page comes back.
                runCatching { service.warmUpCacheIfNeeded() }
                content.subscriptionsObserve.blockingFirst()
            }.onFailure { Log.w(TAG, "couldn't refresh ${tab.title} after watching", it) }.getOrNull()
        } ?: return@launch
        val now = _state.value
        // Moved on meanwhile: leave the new page alone.
        if (now.tab != tab || now.subTitle != null || now.loading || backStack.isNotEmpty()) return@launch
        val fresh = toItems(group)
        if (fresh.isEmpty()) return@launch
        val freshKeys = fresh.mapTo(HashSet()) { it.uniqueKey() }
        // Cards loaded further down stay, after the new first page, so the card you came back to doesn't vanish.
        val rest = now.grid.filter { it.uniqueKey() !in freshKeys }
        val keepOldPages = now.grid.size > fresh.size && rest.isNotEmpty()
        if (!keepOldPages) currentGroup = group
        _state.update {
            it.copy(
                grid = fresh + rest,
                canLoadMore = if (keepOldPages) it.canLoadMore else group.nextPageKey != null
            )
        }
        lastFeedLoadedAt = android.os.SystemClock.elapsedRealtime()
        fetchDeArrow()
    }
}
