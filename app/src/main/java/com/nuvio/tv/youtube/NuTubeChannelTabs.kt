package com.nuvio.tv.youtube

import android.util.Log
import androidx.lifecycle.viewModelScope
import com.liskovsoft.youtubeapi.community.ChannelTab
import com.liskovsoft.youtubeapi.community.YouTubeCommunity
import com.nuvio.tv.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * The tabs of a channel's page on a phone (mobile/MobileNuTubeChannel.kt): Home is the page as it opened, the others are
 * asked from YouTube when they are picked.
 */

/** What a channel's tab is called here. */
internal fun ChannelTab?.nameRes(): Int = when (this?.kind) {
    null -> R.string.nutube_tab_home
    ChannelTab.Kind.VIDEOS -> R.string.nutube_search_videos
    ChannelTab.Kind.SHORTS -> R.string.nutube_tab_shorts
    ChannelTab.Kind.LIVE -> R.string.nutube_tab_live
    ChannelTab.Kind.PLAYLISTS -> R.string.nutube_tab_playlists
    ChannelTab.Kind.POSTS -> R.string.nutube_tab_posts
}

/** Home and the tabs the channel has; empty until its page has answered. */
internal val NuTubeChannel.allTabs: List<ChannelTab?> get() = if (tabs.isEmpty()) emptyList() else listOf<ChannelTab?>(null) + tabs

/** The page as it is while [tab] loads, or with Home's rows back; [homeWhole] false: Home was still loading, so it is asked again. */
internal fun YtUiState.onChannelTab(tab: ChannelTab?, homeWhole: Boolean): YtUiState {
    val channel = channel ?: return this
    val home = channel.homeRows ?: if (homeWhole) rows else emptyList()
    return copy(
        loading = tab != null || home.isEmpty(), loadingMore = false, error = null, grid = emptyList(), canLoadMore = false,
        rows = if (tab == null) home else emptyList(),
        channel = channel.copy(tab = tab, homeRows = home, posts = emptyList())
    )
}

/** Opens a channel's tab; null: Home. */
internal fun YouTubeViewModel.selectChannelTab(tab: ChannelTab?) {
    val page = _state.value
    val channel = page.channel ?: return
    if (channel.tab == tab) return
    val whole = loadJob?.isActive != true
    loadJob?.cancel()
    currentGroup = null
    val next = page.onChannelTab(tab, whole)
    _state.value = next
    when {
        tab == null -> if (next.loading) loadRows(channel.name) { content.getChannelObserve(channel.id) }
            else reloadPage = { loadRows(channel.name) { content.getChannelObserve(channel.id) } }
        tab.kind == ChannelTab.Kind.POSTS -> loadPosts(channel.id, tab)
        else -> load(channel.name) { grid(content.getChannelTab(channel.id, tab.params)) }
    }
}

private fun YouTubeViewModel.loadPosts(channelId: String, tab: ChannelTab) {
    reloadPage = { loadPosts(channelId, tab) }
    loadJob = viewModelScope.launch {
        val result = withContext(Dispatchers.IO) { runCatching { YouTubeCommunity.posts(channelId, tab.params) } }
        result.onFailure { Log.w("NuTubeChannel", "no posts", it) }
        _state.update { s ->
            val channel = s.channel?.takeIf { it.id == channelId && it.tab == tab } ?: return@update s
            s.copy(
                loading = false, channel = channel.copy(posts = result.getOrNull().orEmpty()),
                error = if (result.isFailure) context.getString(R.string.nutube_error_channel) else null
            )
        }
    }
}
