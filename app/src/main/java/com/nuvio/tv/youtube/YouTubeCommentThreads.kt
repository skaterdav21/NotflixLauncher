package com.nuvio.tv.youtube

import android.util.Log
import androidx.lifecycle.viewModelScope
import com.liskovsoft.youtubeapi.community.YouTubeCommunity
import com.nuvio.tv.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * What a phone's comments (NuTubeCommentsSheet.kt) do beyond the TV's: replies open under their comment, several at a
 * time, comments can be disliked, and you can write one or answer one.
 */

/** The replies open under one comment. */
data class YtThread(
    val replies: List<YtComment> = emptyList(),
    val loading: Boolean = true,
    /** Opens the next replies, while there are more. */
    val nextKey: String? = null
)

/** The comment or reply that [key] belongs to, changed wherever it shows. */
internal fun YtPlayerState.changeComment(key: String, change: (YtComment) -> YtComment): YtPlayerState {
    fun List<YtComment>.changed() = map { if (it.replyKey == key) change(it) else it }
    return copy(comments = comments.changed(), replies = replies.changed(), threads = threads.mapValues { (_, t) -> t.copy(replies = t.replies.changed()) })
}

/** The comment a reply is posted under: YouTube keeps one level, so a reply to a reply goes in the same thread. */
internal fun threadId(commentId: String): String = commentId.substringBefore('.')

/** What stands in the box when you answer [comment]: a reply to a reply starts with who it is for. */
internal fun replyStart(comment: YtComment): String =
    if (comment.id?.contains('.') == true && comment.author.isNotBlank()) "@${comment.author.trim().removePrefix("@")} " else ""

/** Opens [comment]'s replies under it, or closes them. */
fun YouTubePlayerViewModel.toggleThread(comment: YtComment) {
    val key = comment.replyKey ?: return
    if (key in _state.value.threads) _state.update { it.copy(threads = it.threads - key) } else fetchThread(key, key)
}

fun YouTubePlayerViewModel.loadMoreOfThread(comment: YtComment) {
    val key = comment.replyKey ?: return
    val thread = _state.value.threads[key] ?: return
    if (!thread.loading) thread.nextKey?.let { fetchThread(key, it) }
}

private fun YouTubePlayerViewModel.fetchThread(key: String, page: String) {
    val gen = commentsGen
    _state.update { it.copy(threads = it.threads + (key to (it.threads[key] ?: YtThread()).copy(loading = true))) }
    viewModelScope.launch {
        val result = withContext(Dispatchers.IO) { runCatching { service.commentsService.getCommentsObserve(page).blockingFirst() } }
        val group = result.getOrNull()
        _state.update { s ->
            // Closed again, or another order or video since.
            val thread = s.threads[key]?.takeIf { gen == commentsGen } ?: return@update s
            if (result.isFailure) {
                val left = if (thread.replies.isEmpty()) s.threads - key else s.threads + (key to thread.copy(loading = false))
                s.copy(threads = left, message = text(R.string.nutube_replies_failed))
            } else {
                val more = group?.comments.orEmpty().filter { !it.isEmpty }.map(::toComment)
                s.copy(threads = s.threads + (key to YtThread((thread.replies + more).distinctBy { it.id ?: it }, false, group?.nextCommentsKey)))
            }
        }
    }
}

/** Dislikes a comment, or takes it back. As with a like, it shows once YouTube took it. */
fun YouTubePlayerViewModel.toggleCommentDislike(comment: YtComment) {
    val key = comment.replyKey
    if (!_state.value.signedIn || key == null) {
        _state.update { it.copy(message = text(if (key == null) R.string.nutube_comment_like_failed else R.string.nutube_sign_in_first)) }
        return
    }
    viewModelScope.launch {
        val result = withContext(Dispatchers.IO) { runCatching { YouTubeCommunity.dislike(key, on = !comment.disliked) } }
        result.onFailure { Log.w(YouTubePlayerViewModel.TAG, "comment dislike failed", it) }
        _state.update { s ->
            if (result.isFailure) s.copy(message = text(R.string.nutube_try_again))
            else s.changeComment(key) { c -> (if (c.liked) c.withLikeFlipped() else c).copy(disliked = !comment.disliked) }
        }
    }
}

/**
 * Posts [words] as your comment, or as a reply to [answering]. It shows at the top (or at the end of the thread) once
 * YouTube says it took it; then [onDone]. Otherwise the words stay in the box and a line says it didn't go through.
 */
fun YouTubePlayerViewModel.postComment(words: String, answering: YtComment?, onDone: () -> Unit) {
    val s = _state.value
    val video = s.info?.videoId ?: return
    val said = words.trim()
    if (said.isEmpty() || s.posting) return
    if (!s.signedIn) {
        _state.update { it.copy(message = text(R.string.nutube_sign_in_first)) }
        return
    }
    // The thread it goes in: the comment itself, or the one whose replies it is among.
    val parent = answering?.id?.let(::threadId)
    if (answering != null && parent == null) {
        _state.update { it.copy(message = text(R.string.nutube_comment_post_failed)) }
        return
    }
    _state.update { it.copy(posting = true, message = null) }
    viewModelScope.launch {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                if (parent == null) YouTubeCommunity.comment(video, said) else YouTubeCommunity.reply(video, parent, said)
                runCatching { service.signInService.selectedAccount }.getOrNull()
            }
        }
        result.onFailure { Log.w(YouTubePlayerViewModel.TAG, "comment not posted", it) }
        _state.update { now ->
            if (result.isFailure) return@update now.copy(posting = false, message = text(R.string.nutube_comment_post_failed))
            val account = result.getOrNull()
            val mine = YtComment(
                author = account?.name.orEmpty(), text = said, likes = null, published = null,
                replyKey = null, replyCount = null, photo = account?.avatarImageUrl
            )
            now.copy(posting = false, message = text(R.string.nutube_comment_posted)).let { if (now.info?.videoId == video) it.withMine(mine, parent) else it }
        }
        if (result.isSuccess) onDone()
    }
}

/** With your own new comment in it: on top, or at the end of [parent]'s open replies. */
internal fun YtPlayerState.withMine(mine: YtComment, parent: String?): YtPlayerState {
    if (parent == null) return copy(comments = listOf(mine) + comments)
    val key = comments.firstOrNull { it.id == parent }?.replyKey ?: return this
    val thread = threads[key] ?: YtThread(loading = false)
    return copy(threads = threads + (key to thread.copy(replies = thread.replies + mine)))
}
