package com.nuvio.tv.youtube

import android.util.Log
import com.nuvio.tv.R
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.nuvio.tv.youtube.YouTubeViewModel.Companion.TAG

/** Opens the long-press menu for [item] and starts looking up its channel and playlist state. */
fun YouTubeViewModel.openMenu(item: YtItem, rowTitle: String? = null) {
    menuRowTitle = rowTitle
    val playlistId = item.source.playlistId
    val pinned = item.kind == YtKind.PLAYLIST && playlistId != null &&
        YouTubeSettings.pinnedPlaylists(context).any { it.first == playlistId }
    val onPlaylistPage = if (item.kind == YtKind.VIDEO) openedPlaylistId else null
    _menu.value = YtItemMenu(item = item, signedIn = _state.value.signedIn, pinned = pinned, playlistId = onPlaylistPage,
        onHistory = _state.value.let { it.isHistory || it.isInHistoryRow(item) })
    // A channel card has no video id; ask the engine for its subscription state directly.
    if (item.kind == YtKind.CHANNEL) {
        val channelId = item.channelId ?: return
        viewModelScope.launch {
            val meta = withContext(Dispatchers.IO) {
                runCatching { service.mediaItemService.getMetadata(item.source) }.getOrNull()
            }
            _menu.update { menu ->
                if (menu?.item?.channelId == channelId) menu.copy(subscribed = meta?.isSubscribed) else menu
            }
        }
        return
    }
    val videoId = item.videoId ?: return
    if (item.kind != YtKind.VIDEO) return

    // Home and search cards usually carry the author name but not the channel ID. The
    // metadata call fills it in so Open channel / Subscribe / Block can appear.
    if (item.channelId == null) _menu.update { it?.copy(loadingChannel = true) }
    // Fork: started while OK was held (YouTubeMenuWarmup), so it has often finished already.
    val warm = takeMenuWarmup(videoId)
    if (_state.value.signedIn) _menu.update { it?.copy(loadingPlaylists = true) }
    viewModelScope.launch {
        val meta = warm?.metadata?.await() ?: withContext(Dispatchers.IO) {
            runCatching { service.mediaItemService.getMetadata(videoId) }.getOrNull()
        }
        Log.i(TAG, "menu video=$videoId channel=${meta?.channelId} subscribed=${meta?.isSubscribed}")
        _menu.update { menu ->
            if (menu?.item?.videoId != videoId) {
                menu
            } else {
                menu.copy(
                    item = if (menu.item.channelId == null && !meta?.channelId.isNullOrBlank()) {
                        menu.item.copy(channelId = meta?.channelId)
                    } else {
                        menu.item
                    },
                    subscribed = meta?.isSubscribed ?: menu.subscribed,
                    loadingChannel = false
                )
            }
        }
    }

    if (!_state.value.signedIn) return
    loadMenuPlaylists(videoId, warm?.playlists)
}
internal fun YouTubeViewModel.loadMenuPlaylists(
    videoId: String,
    warm: kotlinx.coroutines.Deferred<Result<List<com.liskovsoft.mediaserviceinterfaces.data.PlaylistInfo>>>? = null
) {
    if (!_state.value.signedIn) return
    _menu.update { it?.copy(loadingPlaylists = true) }
    viewModelScope.launch {
        val result = warm?.await() ?: withContext(Dispatchers.IO) {
            runCatching { service.mediaItemService.getPlaylistsInfoObserve(videoId).blockingFirst() }
        }
        _menu.update { menu ->
            if (menu?.item?.videoId != videoId) {
                menu
            } else {
                menu.copy(
                    loadingPlaylists = false,
                    playlists = result.getOrNull().orEmpty()
                        .withoutDuplicatePlaylists()
                        .map {
                            YtPlaylistRow(it.playlistId.orEmpty(), it.title.orEmpty(), it.isSelected)
                        },
                    message = if (result.isFailure) text(R.string.nutube_playlists_failed) else null
                )
            }
        }
    }
}
/** Creates a playlist named [name] and puts the open card's video in it. */
fun YouTubeViewModel.menuCreatePlaylist(name: String) {
    val menu = _menu.value ?: return
    val videoId = menu.item.videoId ?: return
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return
    _menu.update { it?.copy(busy = true) }
    viewModelScope.launch {
        val ok = withContext(Dispatchers.IO) {
            runCatching {
                service.mediaItemService.createPlaylistObserve(trimmed, videoId)
                    .ignoreElements().blockingAwait()
            }.isSuccess
        }
        _menu.update { current ->
            if (current?.item?.videoId != videoId) {
                current
            } else {
                current.copy(
                    busy = false,
                    message = if (ok) text(R.string.nutube_saved_to, trimmed) else text(R.string.nutube_playlist_create_failed)
                )
            }
        }
        if (ok) loadMenuPlaylists(videoId)
    }
}
/** Deletes a playlist card from your YouTube account. */
fun YouTubeViewModel.menuDeletePlaylist() {
    val menu = _menu.value ?: return
    if (menu.item.kind != YtKind.PLAYLIST) return
    val playlistId = menu.item.source.playlistId
    if (playlistId.isNullOrBlank()) {
        _menu.update { it?.copy(message = text(R.string.nutube_playlist_no_delete)) }
        return
    }
    if (!_state.value.signedIn) {
        _menu.update { it?.copy(message = text(R.string.nutube_sign_in_first)) }
        return
    }
    _menu.update { it?.copy(busy = true, message = null) }
    viewModelScope.launch {
        val ok = withContext(Dispatchers.IO) {
            runCatching {
                service.mediaItemService.removePlaylistObserve(playlistId)
                    .ignoreElements().blockingAwait()
            }.isSuccess
        }
        if (ok) {
            YouTubeSettings.unpinPlaylist(context, playlistId)
            _menu.value = null
            // Reload the feed so the deleted card disappears.
            selectTab(_state.value.tab)
        } else {
            _menu.update { it?.copy(busy = false, message = text(R.string.nutube_playlist_delete_failed)) }
        }
    }
}
fun YouTubeViewModel.closeMenu() {
    _menu.value = null
}
/** Subscribe to, or leave, the channel of the card whose menu is open. */
fun YouTubeViewModel.menuToggleSubscribe() {
    val menu = _menu.value ?: return
    val channelId = menu.item.channelId ?: return
    val wasSubscribed = menu.subscribed ?: return
    _menu.update { it?.copy(busy = true) }
    viewModelScope.launch {
        val ok = withContext(Dispatchers.IO) {
            runCatching {
                val call = if (wasSubscribed) {
                    service.mediaItemService.unsubscribeObserve(channelId)
                } else {
                    service.mediaItemService.subscribeObserve(channelId)
                }
                call.ignoreElements().blockingAwait()
            }.isSuccess
        }
        _menu.update { current ->
            if (current?.item?.channelId != channelId) {
                current
            } else {
                current.copy(
                    busy = false,
                    subscribed = if (ok) !wasSubscribed else current.subscribed,
                    message = if (ok) {
                        if (wasSubscribed) text(R.string.nutube_unsubscribed) else text(R.string.nutube_subscribed)
                    } else {
                        text(R.string.nutube_try_again)
                    }
                )
            }
        }
    }
}
/** Adds the open card's video to a playlist, or takes it out again. */
fun YouTubeViewModel.menuTogglePlaylist(row: YtPlaylistRow) {
    val menu = _menu.value ?: return
    val videoId = menu.item.videoId ?: return
    _menu.update { it?.copy(busy = true) }
    viewModelScope.launch {
        val ok = withContext(Dispatchers.IO) {
            runCatching {
                val call = if (row.contains) {
                    service.mediaItemService.removeFromPlaylistObserve(row.id, videoId)
                } else {
                    service.mediaItemService.addToPlaylistObserve(row.id, videoId)
                }
                call.ignoreElements().blockingAwait()
            }.isSuccess
        }
        _menu.update { current ->
            if (current?.item?.videoId != videoId) {
                current
            } else {
                current.copy(
                    busy = false,
                    playlists = if (ok) {
                        current.playlists?.map {
                            if (it.id == row.id) it.copy(contains = !row.contains) else it
                        }
                    } else {
                        current.playlists
                    },
                    message = if (ok) {
                        if (row.contains) text(R.string.nutube_removed_from, row.title) else text(R.string.nutube_saved_to, row.title)
                    } else {
                        text(R.string.nutube_try_again)
                    }
                )
            }
        }
    }
}
/** Takes the open card's video out of the playlist page it was opened from. */
fun YouTubeViewModel.menuRemoveFromThisPlaylist() {
    val menu = _menu.value ?: return
    val playlistId = menu.playlistId ?: return
    val videoId = menu.item.videoId ?: return
    _menu.update { it?.copy(busy = true, message = null) }
    viewModelScope.launch {
        val ok = withContext(Dispatchers.IO) {
            runCatching {
                service.mediaItemService.removeFromPlaylistObserve(playlistId, videoId)
                    .ignoreElements().blockingAwait()
            }.isSuccess
        }
        if (ok) {
            // Take the card off the playlist page right away, then close the menu.
            _state.update { st -> st.copy(grid = st.grid.filterNot { it.videoId == videoId }) }
            _menu.value = null
        } else {
            _menu.update { it?.copy(busy = false, message = text(R.string.nutube_try_again)) }
        }
    }
}
/** Pins a playlist card to the row at the top of the YouTube page, or takes it off. */
fun YouTubeViewModel.menuTogglePinned() {
    val menu = _menu.value ?: return
    if (menu.item.kind != YtKind.PLAYLIST) return
    val playlistId = menu.item.source.playlistId ?: return
    if (menu.pinned) {
        YouTubeSettings.unpinPlaylist(context, playlistId)
    } else {
        YouTubeSettings.pinPlaylist(context, playlistId, menu.item.title)
    }
    _menu.update { current ->
        current?.copy(
            pinned = !menu.pinned,
            message = if (menu.pinned) text(R.string.nutube_unpinned) else text(R.string.nutube_pinned)
        )
    }
}
/** Hides the open card's channel everywhere on the YouTube page. */
fun YouTubeViewModel.menuBlockChannel() {
    val item = _menu.value?.item ?: return
    val channelId = item.channelId ?: return
    val name = item.author?.takeIf { it.isNotBlank() } ?: item.title
    YouTubeSettings.hideChannel(context, channelId, name)
    refreshHidden()
    refocusAfterRemoving({ it.channelId == channelId }, item.uniqueKey())
    closeMenu()
    // Take the channel's cards off what's on screen right away.
    _state.update { st ->
        st.copy(
            rows = st.rows
                .map { row -> row.copy(items = row.items.filter { it.channelId != channelId }) }
                .filter { it.items.isNotEmpty() },
            grid = st.grid.filter { it.channelId != channelId }
        )
    }
}
/**
 * "Not interested": the card leaves the page and stays off it on this TV (YouTubeNotInterested.kt). YouTube is told
 * too when it gave the card a feedback token; it leaves that off some cards, live streams among them.
 */
fun YouTubeViewModel.menuNotInterested() {
    val menu = _menu.value ?: return
    val token = menu.item.source.feedbackToken?.takeIf { it.isNotBlank() }
    val videoId = menu.item.videoId
    if (token == null && videoId == null) {
        _menu.update { it?.copy(message = text(R.string.nutube_card_no_remove)) }
        return
    }
    videoId?.let { YouTubeNotInterested.add(context, it) }
    val key = menu.item.uniqueKey()
    refocusAfterRemoving({ it.uniqueKey() == key }, key)
    _menu.value = null
    _state.update { st ->
        st.copy(
            rows = st.rows
                .map { row -> row.copy(items = row.items.filterNot { it.uniqueKey() == key }) }
                .filter { it.items.isNotEmpty() },
            grid = st.grid.filterNot { it.uniqueKey() == key }
        )
    }
    if (token != null) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                service.mediaItemService.markAsNotInterestedObserve(token).ignoreElements().blockingAwait()
            }.onFailure { android.util.Log.w("YouTubeMenu", "Not interested wasn't sent to YouTube", it) }
        }
    }
}
