package com.nuvio.tv.youtube

import android.util.Log
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.R
import com.nuvio.tv.youtube.YouTubeViewModel.Companion.TAG
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The page is your own watch history, where a video's menu takes it out instead of "Not interested". */
internal val YtUiState.isHistory: Boolean get() = yours == YtYours.HISTORY

/** [item] is a card of the History row on the You page or the TV's Library; the same video in another row isn't. */
internal fun YtUiState.isInHistoryRow(item: YtItem): Boolean = rows.any { row -> row.all == YtYours.HISTORY && row.items.any { it.source === item.source } }

/**
 * Remove From Watch History: YouTube takes the video out of the account's history (the token on a history card is for
 * that), then its card goes, and it leaves Continue Watching here. It isn't kept off other pages.
 */
internal fun YouTubeViewModel.menuRemoveFromHistory() {
    val item = _menu.value?.item ?: return
    val token = item.source.feedbackToken?.takeIf { it.isNotBlank() }
    if (token == null) {
        _menu.update { it?.copy(message = text(R.string.nutube_card_no_remove)) }
        return
    }
    _menu.update { it?.copy(busy = true, message = null) }
    viewModelScope.launch {
        val sent = withContext(Dispatchers.IO) {
            runCatching { service.mediaItemService.markAsNotInterestedObserve(token).ignoreElements().blockingAwait() }
        }
        val key = item.uniqueKey()
        sent.onFailure { e ->
            Log.w(TAG, "not taken out of the history", e)
            _menu.update { if (it?.item?.uniqueKey() == key) it.copy(busy = false, message = text(R.string.nutube_history_not_removed)) else it }
            return@launch
        }
        YouTubeProgress.hideFromContinueWatching(context, item.videoId)
        tabCache.remove(YtTab.LIBRARY)
        val inRow = _state.value.isInHistoryRow(item)
        if (_state.value.isHistory || inRow) refocusAfterRemoving({ it.uniqueKey() == key }, key)
        _menu.update { if (it?.item?.uniqueKey() == key) null else it }
        _state.update { st -> 
            if (st.isHistory) st.copy(grid = st.grid.filterNot { it.uniqueKey() == key })
            else if (inRow) st.copy(rows = st.rows.map { row -> if (row.all == YtYours.HISTORY) row.copy(items = row.items.filterNot { it.uniqueKey() == key }) else row }.filter { it.items.isNotEmpty() })
            else st
        }
    }
}
