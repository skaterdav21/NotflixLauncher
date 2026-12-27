package com.nuvio.tv.youtube

import android.util.Log
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.viewModelScope
import com.liskovsoft.youtubeapi.service.data.YouTubeMediaItem
import com.nuvio.tv.R
import com.nuvio.tv.youtube.YouTubeViewModel.Companion.TAG
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * Like, Comments and Save under a video in a phone's list, without opening it.
 */

/** The videos liked (or unliked) from a list, by their id. What was liked elsewhere isn't known here. */
internal class QuickLikes {
    private val liked = mutableStateMapOf<String, Boolean>()
    private val sending = HashSet<String>()
    private var account: String? = null

    fun of(videoId: String?): Boolean = videoId != null && liked[videoId] == true

    /** What a tap changes [videoId] to, or null while the last tap is still on its way. */
    fun flip(videoId: String): Boolean? {
        if (!sending.add(videoId)) return null
        return (liked[videoId] != true).also { liked[videoId] = it }
    }

    fun sent(videoId: String, on: Boolean, ok: Boolean) {
        sending -= videoId
        if (!ok) liked[videoId] = !on
    }

    /** Another account's likes are its own. */
    fun use(name: String?) {
        if (name == null || name == account) return
        if (account != null) liked.clear()
        account = name
    }
}

private fun YouTubeViewModel.signedInOrSay(): Boolean =
    _state.value.signedIn.also { if (!it) _error.value = text(R.string.nutube_sign_in_first) }

internal fun YouTubeViewModel.quickLike(item: YtItem) {
    val id = item.videoId ?: return
    if (!signedInOrSay()) return
    val on = likes.flip(id) ?: return
    viewModelScope.launch {
        val sent = withContext(Dispatchers.IO) {
            runCatching {
                val video = YouTubeMediaItem.fromIds(id, item.channelId)
                service.mediaItemService.let { if (on) it.setLikeObserve(video) else it.removeLikeObserve(video) }.ignoreElements().blockingAwait()
            }
        }
        likes.sent(id, on, sent.isSuccess)
        sent.onFailure {
            Log.w(TAG, "like of $id not sent", it)
            _error.value = text(R.string.nutube_try_again)
        }
    }
}

/** The video's menu with only your playlists in it. */
internal fun YouTubeViewModel.quickSave(item: YtItem) {
    if (!signedInOrSay()) return
    openMenu(item)
    _menu.update { it?.copy(saving = true) }
}

/** The comments of the video [YouTubeViewModel.commentsOf], over the list. */
@Composable
internal fun NuTubeFeedComments(feed: YouTubeViewModel, onPlay: (YtItem) -> Unit) {
    val item = feed.commentsOf.collectAsState().value ?: return
    val id = item.videoId ?: return
    val details: YouTubePlayerViewModel = hiltViewModel(key = "feed comments")
    LaunchedEffect(id) { details.load(id) }
    val state by details.state.collectAsState()
    Box(Modifier.fillMaxSize()) {
        NuTubeCommentsSheet(
            details,
            // Until they are in, not those of the video before.
            if (state.info == null || state.info?.videoId == id) state else YtPlayerState(loading = true),
            onClose = { feed.commentsOf.value = null },
            onSeekTo = { feed.commentsOf.value = null; feed.openCard(item, listOf(item), onPlay) }
        )
    }
}
