package com.nuvio.tv.youtube

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.annotation.StringRes
import androidx.lifecycle.viewModelScope
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.nuvio.tv.R
import com.nuvio.tv.youtube.YouTubeViewModel.Companion.TAG
import com.nuvio.tv.youtube.YouTubeViewModel.Feed
import io.reactivex.Observable
import io.reactivex.schedulers.Schedulers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * What is yours on YouTube, on an upright phone: your picture opens the You page (a row each of your history, your
 * playlists, Watch Later and the videos you liked, and your downloads), and the bell lists your channels' newest videos.
 * YouTube's own notifications are refused to a TV's sign-in, which nuTube has, so the bell reads Subscriptions.
 */

/** A page of your own, opened over the tabs. [playlistId]: it is one of YouTube's own playlists. */
enum class YtYours(@StringRes val titleRes: Int, val playlistId: String? = null) {
    YOU(R.string.nutube_you),
    HISTORY(R.string.nutube_tab_history),
    PLAYLISTS(R.string.nutube_tab_playlists),
    WATCH_LATER(R.string.nutube_watch_later, "WL"),
    LIKED(R.string.nutube_liked_videos, "LL"),
    BELL(R.string.nutube_new_videos)
}

/** The You page, or the Library tab, which an upright phone draws the same. */
internal val YtUiState.isYou: Boolean get() = yours == YtYours.YOU || (tab == YtTab.LIBRARY && subTitle == null)

/** The feed filters (Shorts, watched videos, hidden words) are for pages YouTube fills, not for lists of your own. */
internal val YtUiState.isFiltered: Boolean
    get() = yours == YtYours.BELL || yours == null && (subTitle != null || tab.isFiltered)

internal val YtTab.isFiltered: Boolean get() = this != YtTab.LIBRARY && this != YtTab.SHORTS

/** Opens [page] over the one on screen. */
internal fun YouTubeViewModel.openYours(page: YtYours) {
    val title = text(page.titleRes)
    if (page.playlistId != null) { openPlaylistById(page.playlistId, title); return }
    if (_state.value.yours == page) return
    _error.value = null
    pushPage()
    _state.update {
        it.copy(loading = true, error = null, rows = emptyList(), grid = emptyList(), canLoadMore = false, subTitle = title, yours = page)
    }
    filtersOn = _state.value.isFiltered
    load(title) {
        when (page) {
            YtYours.HISTORY -> grid(content.historyObserve.blockingFirst())
            YtYours.PLAYLISTS -> grid(content.playlistsObserve.blockingFirst())
            YtYours.BELL -> grid(content.subscriptionsObserve.blockingFirst()?.also(::bellSeen))
            else -> youRows()
        }
    }
}

/**
 * The rows of the You page and the TV's Library, asked for all at once. One that fails or has nothing in it is left
 * out. [whole]: the rows go on loading sideways, instead of stopping after a dozen with See All.
 */
internal fun YouTubeViewModel.youRows(whole: Boolean = false): Feed.Rows {
    val sections = listOf<Pair<YtYours, () -> MediaGroup?>>(
        YtYours.HISTORY to { content.historyObserve.blockingFirst() },
        YtYours.PLAYLISTS to { content.playlistsObserve.blockingFirst() },
        YtYours.WATCH_LATER to { content.getPlaylist("WL") },
        YtYours.LIKED to { content.getPlaylist("LL") },
    )
    val answers = sections.map { (_, ask) ->
        Observable.fromCallable { runCatching(ask) }.subscribeOn(Schedulers.io()).replay().apply { connect() }
    }.map { it.blockingFirst() }
    if (answers.all { it.isFailure }) answers.first().getOrThrow()
    return Feed.Rows(sections.zip(answers).mapNotNull { (section, answer) ->
        answer.onFailure { Log.w(TAG, "no ${section.first} on the You page", it) }
        val group = answer.getOrNull()
        val items = group?.let(::toItems).orEmpty()
        when {
            items.isEmpty() -> null
            whole -> YtRow(text(section.first.titleRes), items, group, group?.nextPageKey != null, all = section.first)
            else -> YtRow(text(section.first.titleRes), items.take(YOU_ROW), all = section.first)
        }
    })
}

/** Looks for new videos of your channels, for the dot on the bell; at most every half hour. */
internal fun YouTubeViewModel.checkBell() {
    val now = SystemClock.elapsedRealtime()
    if (bellCheckedAt > 0L && now - bellCheckedAt < BELL_EVERY_MS) return
    bellCheckedAt = now
    viewModelScope.launch {
        val ids = withContext(Dispatchers.IO) {
            runCatching { content.subscriptionsObserve.blockingFirst()?.ids() }.onFailure { Log.w(TAG, "the bell got no answer", it) }.getOrNull()
        } ?: return@launch
        val seen = bellStore(context).getStringSet(BELL_SEEN, null)
        if (seen == null) bellStore(context).edit().putStringSet(BELL_SEEN, ids.toSet()).apply()
        bellNew.value = bellHasNew(ids, seen)
    }
}

/** Something in the list that wasn't there when it was last opened. The first list ever is nothing new. */
internal fun bellHasNew(ids: List<String>, seen: Set<String>?): Boolean = seen != null && ids.any { it !in seen }

private fun YouTubeViewModel.bellSeen(list: MediaGroup) {
    bellStore(context).edit().putStringSet(BELL_SEEN, list.ids().toSet()).apply()
    bellNew.value = false
}

private fun MediaGroup.ids(): List<String> = mediaItems.orEmpty().filter { !it.isShorts && !it.isUpcoming }.mapNotNull { it.videoId }

private fun bellStore(context: Context) = context.getSharedPreferences("nutube_bell", Context.MODE_PRIVATE)
private const val BELL_SEEN = "seen"
private const val BELL_EVERY_MS = 30 * 60 * 1000L

/** The most cards in a row of the You page; See All has the rest. */
private const val YOU_ROW = 12
