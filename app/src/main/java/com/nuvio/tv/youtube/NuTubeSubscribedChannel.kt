package com.nuvio.tv.youtube

import android.content.Context
import android.util.Log
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** So many of a channel's videos are asked who made them before giving up. */
private const val VIDEOS_ASKED = 5

/** The ids found for subscribed channels, by name, so each is looked up once. */
private object NuTubeChannelIds {
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("nutube_channel_ids", Context.MODE_PRIVATE)
    private fun key(name: String) = name.trim().lowercase()
    fun of(context: Context, name: String): String? = prefs(context).getString(key(name), null)
    fun put(context: Context, name: String, id: String) = prefs(context).edit().putString(key(name), id).apply()
}

/** Whether [author], as a video's details name it, is the channel called [name]. */
internal fun sameChannelName(author: String?, name: String): Boolean = author != null && author.trim().equals(name.trim(), ignoreCase = true)

/**
 * The first id that [ask] gives for a video made by the channel called [name]. A video two channels made together is in
 * both channels' lists but belongs to one of them, so the first video alone opened Linus Tech Tips on TechLinked's page.
 */
internal fun channelIdFromVideos(name: String, videoIds: List<String>, ask: (String) -> Pair<String?, String?>?): String? =
    videoIds.take(VIDEOS_ASKED).firstNotNullOfOrNull { video ->
        ask(video)?.takeIf { (author, _) -> sameChannelName(author, name) }?.second?.takeIf(String::isNotBlank)
    }

/**
 * Opens a subscribed channel's full page (its videos, playlists and so on, under the header with Subscribe and Pin).
 * Back returns to [returnKey]'s line. YouTube's list mostly comes without the channels' ids: the id then comes from the
 * details of the channel's own videos. Failing that, the plain list of its uploads opens instead.
 */
fun YouTubeViewModel.openSubscribedChannel(channel: YtItem, returnKey: String = channel.uniqueKey()) {
    pendingReturnKey = returnKey
    val known = channel.channelId ?: NuTubeChannelIds.of(context, channel.title)
    if (known != null) {
        openChannel(known, channel.title, channel.thumbnail)
        return
    }
    // The page opens at once and says it's loading while the id is looked up.
    pushPage()
    loadJob?.cancel()
    _state.update {
        it.copy(loading = true, error = null, rows = emptyList(), grid = emptyList(), canLoadMore = false, subTitle = channel.title)
    }
    val shown = _preview.value.takeIf { it.title == channel.title }?.items.orEmpty()
    loadJob = viewModelScope.launch {
        val id = withContext(Dispatchers.IO) {
            runCatching {
                val videos = shown.ifEmpty { content.getGroupObserve(channel.source).blockingFirst()?.let { toItems(it) }.orEmpty() }
                channelIdFromVideos(channel.title, videos.mapNotNull { it.videoId }) { video ->
                    runCatching { service.mediaItemService.getMetadata(video) }.getOrNull()?.let { it.author to it.channelId }
                }
            }.onFailure { Log.w("NuTubeChannel", "no id found for a subscribed channel", it) }.getOrNull()
        }
        if (id == null) open(channel) else {
            NuTubeChannelIds.put(context, channel.title, id)
            openChannel(id, channel.title, channel.thumbnail)
        }
    }
}
