package com.nuvio.tv.youtube

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Something to open on the nuTube page from outside it: a link, a search result, a downloaded video's channel. */
object NuTubeLinks {
    sealed interface Link {
        data class Video(val id: String) : Link
        /** [play]: plays from its first video, in order. */
        data class Playlist(val id: String, val title: String = "", val play: Boolean = false) : Link
        data class Channel(val id: String, val name: String = "") : Link
        data class Search(val query: String) : Link
    }

    /** What the nuTube page opens next; it takes this back to null. Set it, then open the page. */
    val pending = MutableStateFlow<Link?>(null)

    /** The page a channel or playlist card opens, or null when the card doesn't say which it is. */
    internal fun linkTo(item: YtItem): Link? = when (item.kind) {
        YtKind.CHANNEL -> item.channelId?.let { Link.Channel(it, item.title) }
        YtKind.PLAYLIST -> item.source.playlistId?.let { Link.Playlist(it, item.title) }
        YtKind.VIDEO -> item.videoId?.let { Link.Video(it) }
    }
}

/** Opens [link]. [onPlay] opens the player for a video of the page, [onPlayId] for one known by id (id, title, picture). */
internal fun YouTubeViewModel.openLink(
    link: NuTubeLinks.Link,
    onPlay: (YtItem) -> Unit,
    onPlayId: (String, String, String?) -> Unit
) {
    // The page's own feed must not load over what the link opens.
    feedRequested = true
    closeShorts()
    when (link) {
        is NuTubeLinks.Link.Search -> search(link.query)
        is NuTubeLinks.Link.Channel -> openLinkedChannel(link)
        is NuTubeLinks.Link.Playlist -> {
            openPlaylistById(link.id, link.title)
            val opening = loadJob
            viewModelScope.launch {
                opening?.join()
                if (openedPlaylistId != link.id) return@launch // another page was opened meanwhile
                if (link.title.isEmpty()) _state.update { it.copy(subTitle = currentGroup?.title.orEmpty()) }
                if (!link.play) return@launch
                val videos = _state.value.grid
                videos.firstOrNull { it.kind == YtKind.VIDEO }?.let { start(it, videos, onPlay) }
            }
        }
        is NuTubeLinks.Link.Video -> {
            // Under the player, for Back: the page's usual feed, unless a page is already there.
            if (_state.value.isEmpty && _state.value.subTitle == null) selectTab(_state.value.tab)
            viewModelScope.launch {
                val about = withContext(Dispatchers.IO) {
                    runCatching { service.mediaItemService.getMetadata(link.id) }.getOrNull()
                }
                val title = about?.title.orEmpty()
                val picture = "https://i.ytimg.com/vi/${link.id}/hqdefault.jpg"
                playById(link.id, title, picture, 0L, 0L, startFromBeginning = false) { onPlayId(link.id, title, picture) }
            }
        }
    }
}

/** A channel known only by its id opens under its own name, read from its newest video. */
private fun YouTubeViewModel.openLinkedChannel(link: NuTubeLinks.Link.Channel) {
    openChannel(link.id, link.name)
    if (link.name.isNotEmpty()) return
    val opening = loadJob
    viewModelScope.launch {
        opening?.join()
        val name = _state.value.takeIf { it.channel?.id == link.id }?.rows.orEmpty()
            .firstNotNullOfOrNull { row -> row.items.firstNotNullOfOrNull { it.author?.takeIf(String::isNotBlank) } }
            ?: return@launch
        _state.update { s ->
            val channel = s.channel?.takeIf { it.id == link.id } ?: return@update s
            s.copy(subTitle = name, channel = channel.copy(name = name))
        }
    }
}
