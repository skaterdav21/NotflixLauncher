package com.nuvio.tv.youtube

import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.R
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.youtube.YouTubeViewModel.Companion.TAG
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * The TV's Library tab: a row each for your history, playlists, Watch Later and liked videos (youRows in
 * NuTubeYours.kt), and over them a line that opens each one whole, plus your downloads.
 */

/** The lists the line opens, in the order of the page's rows. */
internal val LIBRARY_LISTS = listOf(YtYours.HISTORY, YtYours.PLAYLISTS, YtYours.WATCH_LATER, YtYours.LIKED)

@Composable
internal fun NuTubeLibraryLine(first: FocusRequester, up: FocusRequester, down: FocusRequester?, onDownloads: () -> Unit, onOpen: (YtYours) -> Unit) {
    LazyRow(
        Modifier.padding(bottom = HEADER_GAP),
        contentPadding = PaddingValues(horizontal = CARD_EDGE),
        horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
    ) {
        items(LIBRARY_LISTS) { list ->
            TabChip(
                stringResource(list.titleRes), selected = false, focusRequester = first.takeIf { list == LIBRARY_LISTS.first() },
                upFocusRequester = up, downFocusRequester = down, lift = false, second = true
            ) { onOpen(list) }
        }
        item {
            TabChip(
                stringResource(R.string.nutube_dl_downloads), selected = false,
                upFocusRequester = up, downFocusRequester = down, lift = false, second = true, onClick = onDownloads
            )
        }
    }
}

/** Back from a video: the Library's rows as YouTube now has them, without the spinner; what was loaded further on stays. */
internal fun YouTubeViewModel.refreshLibrary() {
    viewModelScope.launch {
        val fresh = withContext(Dispatchers.IO) {
            runCatching {
                runCatching { service.warmUpCacheIfNeeded() }
                youRows(whole = true).rows
            }.onFailure { Log.w(TAG, "couldn't refresh the Library after watching", it) }.getOrNull()
        } ?: return@launch
        val now = _state.value
        if (fresh.isEmpty() || now.tab != YtTab.LIBRARY || now.subTitle != null || now.loading || backStack.isNotEmpty()) return@launch
        _state.update { it.copy(rows = libraryRefreshed(it.rows, fresh)) }
        lastFeedLoadedAt = SystemClock.elapsedRealtime()
        fetchDeArrow()
    }
}

/** [fresh], each row followed by the cards [old] had loaded beyond its first page. */
internal fun libraryRefreshed(old: List<YtRow>, fresh: List<YtRow>): List<YtRow> = fresh.map { row ->
    val before = old.firstOrNull { it.all == row.all }
    if (before == null || before.items.size <= row.items.size) row
    else row.copy(items = (row.items + before.items).distinctBy { it.uniqueKey() }, group = before.group, canLoadMore = before.canLoadMore)
}
