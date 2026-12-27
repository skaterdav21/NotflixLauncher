package com.nuvio.tv.youtube

import android.os.SystemClock
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The page pulled down on a phone: any page of nuTube, a tab or an opened channel, playlist or search, is asked for
 * again. What it shows stays until the new videos are there, and stays for good when they don't come.
 */
internal fun YouTubeViewModel.pullRefresh() {
    val page = _state.value
    if (page.loading || refreshing.value) return
    val depth = backStack.size
    val again = reloadPage
    if (page.subTitle != null && again == null) return
    val group = currentGroup
    refreshing.value = true
    viewModelScope.launch {
        try {
            withContext(Dispatchers.IO) { runCatching { service.warmUpCacheIfNeeded() } }
            // Gone to another page meanwhile: that one is not to be replaced.
            if (!_state.value.samePage(page) || backStack.size != depth) return@launch
            if (page.subTitle == null) {
                tabCache.remove(page.tab)
                lastFeedLoadedAt = 0L
                selectTab(page.tab, keepShowing = true)
            } else again?.invoke()
            loadJob?.join()
            val now = _state.value
            if (!now.samePage(page)) return@launch
            if (now.error != null && !now.isEmpty) {
                if (currentGroup == null) currentGroup = group
                _error.value = now.error
                _state.update { it.copy(error = null) }
            } else {
                _error.value = null
                refreshedAt.value = SystemClock.elapsedRealtime()
            }
        } finally {
            refreshing.value = false
        }
    }
}

internal fun YtUiState.samePage(other: YtUiState) =
    tab == other.tab && subTitle == other.subTitle && search == other.search && channel?.id == other.channel?.id && channel?.tab == other.channel?.tab
