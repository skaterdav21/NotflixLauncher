package com.nuvio.tv.youtube

import android.util.Log
import com.nuvio.tv.R
import androidx.lifecycle.viewModelScope
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.nuvio.tv.youtube.YouTubeViewModel.Companion.BROKEN_CLIENTS
import com.nuvio.tv.youtube.YouTubeViewModel.Companion.MAX_HISTORY
import com.nuvio.tv.youtube.YouTubeViewModel.Companion.PREFETCH_DELAY_MS
import com.nuvio.tv.youtube.YouTubeViewModel.Companion.TAG

suspend fun YouTubeViewModel.previewVideo(item: YtItem): YtPlayable? = lookup(item).await().getOrNull()
/**
 * Starts resolving the first unfinished Continue Watching video in the background, so its first click
 * doesn't wait for the cold start (the WebView and the stream lookup). Only the first one, and only when
 * the row is on Home.
 */
fun YouTubeViewModel.prefetchFirstContinueWatching() {
    if (!YouTubeSettings.continueWatchingOnHome(context)) return
    val first = YouTubeProgress.continueWatching(context, fillFromHistory = true, withAccountHistory = false)
        .firstOrNull { !it.isFinished } ?: return
    lookupById(first.videoId, first.title, first.posterOrStill)
}
/**
 * Starts resolving the first video on a loaded feed, so the first click on OneTube doesn't wait for the
 * cold start. Same warm-up as Continue Watching, but without the hover delay. Only on the feed itself
 * (not a channel, playlist or search page).
 */
fun YouTubeViewModel.prefetchFirstFeedVideo() {
    val current = _state.value
    if (current.loading || current.subTitle != null || backStack.isNotEmpty()) return
    val first = (current.rows.asSequence().flatMap { it.items.asSequence() } + current.grid.asSequence())
        .firstOrNull { it.kind == YtKind.VIDEO && !it.isLive && it.videoId != null } ?: return
    val id = first.videoId ?: return
    if (resolved[id]?.isFresh == true) return
    lookupById(id, first.title, first.thumbnail)
}
/**
 * Plays a video from its id alone, for Continue Watching on Home. Uses the same lookup as the nuTube page and opens
 * the player at once while it runs ([NuTubeStart]); saves the watch position the way the page does, so the player
 * resumes where it was left. A video that can't play shows its reason in the player.
 */
fun YouTubeViewModel.playById(
    videoId: String,
    title: String,
    thumbnail: String?,
    positionMs: Long,
    durationMs: Long,
    startFromBeginning: Boolean,
    onOpen: () -> Unit
) {
    val contentId = YouTubeProgress.ID_PREFIX + videoId
    // A video is already loading: this click is the same request, so ignore it.
    if (!YouTubePlayGate.begin(contentId)) return
    if (durationMs > 0 && !startFromBeginning && positionMs > 0) {
        com.nuvio.tv.livetv.record.RecordingResume.save(context, contentId, positionMs, durationMs)
    } else if (startFromBeginning && durationMs > 0) {
        com.nuvio.tv.livetv.record.RecordingResume.save(context, contentId, 0L, durationMs)
    }
    val lookup = lookupById(videoId, title, thumbnail)
    NuTubeStart.hand(videoId, lookup)
    viewModelScope.launch { if (lookup.await().isSuccess) lastPlayedVideoId = videoId }
    try {
        onOpen()
    } finally {
        YouTubePlayGate.end()
    }
}
/**
 * Starts looking up [item]'s stream while its card is highlighted, so pressing OK is instant.
 * Waits a moment first so scrolling past cards doesn't fire a request for each one, and drops
 * the previous card's lookup so a few quick moves can't queue up behind each other.
 */
fun YouTubeViewModel.prefetch(item: YtItem) {
    val id = item.videoId ?: return
    if (item.kind != YtKind.VIDEO || resolved[id]?.isFresh == true) return
    cancelPrefetchLookup()
    prefetchJob?.cancel()
    prefetchJob = viewModelScope.launch {
        delay(PREFETCH_DELAY_MS)
        val lookup = lookup(item)
        prefetchLookup = lookup
        prefetchLookupId = id
        lookup.await()
    }
}
/** Stops the lookup started for a card that is no longer highlighted, unless it was opened. */
internal fun YouTubeViewModel.cancelPrefetchLookup() {
    val lookup = prefetchLookup ?: return
    val id = prefetchLookupId
    prefetchLookup = null
    prefetchLookupId = null
    if (id == null || _resolving.value != id) lookup.cancel()
}
/** A preview left the screen before its stream was found: stop waiting on it. */
fun YouTubeViewModel.cancelPreview(item: YtItem) {
    val id = item.videoId ?: return
    if (item.kind != YtKind.VIDEO) return
    if (_resolving.value == id || prefetchLookupId == id || resolved[id]?.isFresh == true) return
    inflight.remove(id)?.cancel()
}
/**
 * Picks what plays after [currentVideoId] ahead of time, and starts looking up its stream, so the
 * card can show it and the switch is instant when the video ends.
 */
fun YouTubeViewModel.prepareNext(currentVideoId: String) {
    if (upNextFor == currentVideoId) return
    upNextFor = currentVideoId
    _upNext.value = null
    viewModelScope.launch {
        val next = pickNext(currentVideoId)
        if (upNextFor == currentVideoId) _upNext.value = next
        next?.let { lookup(it) }
    }
}
/** The video after [currentVideoId]: on the feeds YouTube's related pick, else the list's next. */
internal suspend fun YouTubeViewModel.pickNext(currentVideoId: String): YtItem? {
    played += currentVideoId
    val fromList = queue.dropWhile { it.videoId != currentVideoId }.drop(1)
        .firstOrNull { it.kind == YtKind.VIDEO && !it.isLive && it.videoId !in played }
    // On the feeds, follow YouTube's related video (SmartTube's behaviour) rather than whatever
    // card happens to be next on the page. Channel, playlist and search pages keep their order.
    if (_state.value.subTitle == null) {
        withContext(Dispatchers.IO) { runCatching { upNext(currentVideoId) }.getOrNull() }
            ?.let { return it }
    }
    return fromList ?: withContext(Dispatchers.IO) { runCatching { upNext(currentVideoId) }.getOrNull() }
}
/**
 * Plays the video after [currentVideoId], and calls [onReady] with it on the main thread, or
 * [onNone] if there isn't one. Used when a video ends and autoplay is on.
 */
fun YouTubeViewModel.playNext(currentVideoId: String, onReady: (YtPlayable) -> Unit, onNone: () -> Unit) {
    Log.i(TAG, "playNext requested after=$currentVideoId")
    viewModelScope.launch {
        // The one the card showed, if it was picked in time.
        val next = _upNext.value?.takeIf { upNextFor == currentVideoId } ?: pickNext(currentVideoId)
        if (next == null) {
            onNone()
            return@launch
        }
        lookup(next).await().fold(
            onSuccess = {
                rememberPlayed(next)
                onReady(it)
            },
            onFailure = { onNone() }
        )
    }
}
internal fun YouTubeViewModel.rememberPlayed(item: YtItem) {
    val id = item.videoId ?: return
    history.removeAll { it.videoId == id }
    history.addLast(item)
    while (history.size > MAX_HISTORY) history.removeFirst()
}
/**
 * Plays the video before [currentVideoId] in this session. Going back drops the current video
 * from the history, so repeated presses keep walking back instead of bouncing between two.
 */
fun YouTubeViewModel.playPrevious(currentVideoId: String, onReady: (YtPlayable) -> Unit, onNone: () -> Unit) {
    history.removeAll { it.videoId == currentVideoId }
    var previous: YtItem? = null
    while (history.isNotEmpty()) {
        val candidate = history.removeLast()
        if (candidate.kind == YtKind.VIDEO && !candidate.isLive && candidate.videoId != null) {
            previous = candidate
            break
        }
    }
    val target = previous
    if (target == null) {
        onNone()
        return
    }
    viewModelScope.launch {
        lookup(target).await().fold(
            onSuccess = { onReady(it) },
            onFailure = { onNone() }
        )
    }
}
/** YouTube's own "up next", or the first suggestion that hasn't played yet. */
internal fun YouTubeViewModel.upNext(currentVideoId: String): YtItem? {
    val meta = service.mediaItemService.getMetadataObserve(currentVideoId).blockingFirst()
    val candidates = listOfNotNull(meta.nextVideo) + meta.suggestions.orEmpty().flatMap { it.mediaItems.orEmpty() }
    val items = candidates.filter(::allowed).mapNotNull(::toItem).filter { it.kind == YtKind.VIDEO && !it.isLive && it.videoId !in played }
    // Whatever follows keeps playing on from this list.
    queue = listOfNotNull(toItem(candidates.firstOrNull() ?: return null)) + items
    return items.firstOrNull()
}
/**
 * If your account says you stopped part-way through, and this device hasn't played it since, start
 * from there. The player resumes from what it has saved, so put the account's position there.
 */
internal fun YouTubeViewModel.seedResume(item: YtItem) {
    val id = item.videoId ?: return
    val durationMs = item.source.durationMs
    if (item.isLive || durationMs <= 0 || item.percentWatched !in 3..94) return
    val contentId = YouTubeProgress.ID_PREFIX + id
    if (com.nuvio.tv.livetv.record.RecordingResume.load(context, contentId) != null) return
    com.nuvio.tv.livetv.record.RecordingResume.save(context, contentId, durationMs * item.percentWatched / 100, durationMs)
}
/**
 * Opens [item] in the player at once, as SmartTube does, while its stream is looked up ([NuTubeStart]). Channels and
 * playlists open as pages. [onOpen] opens the player for the video.
 */
fun YouTubeViewModel.start(item: YtItem, from: List<YtItem>, onOpen: (YtItem) -> Unit) {
    if (item.kind != YtKind.VIDEO) {
        open(item)
        return
    }
    val id = item.videoId ?: return
    Log.i(TAG, "start video=$id title=${item.title}")
    if (prefetchLookupId != id) cancelPrefetchLookup()
    seedResume(item)
    queue = from.filter { it.kind == YtKind.VIDEO }
    played.clear()
    prefetchJob?.cancel()
    // Marked as being opened, so moving focus or a new card's lookahead doesn't cancel it.
    _resolving.value = id
    val lookup = lookup(item)
    NuTubeStart.hand(id, lookup)
    viewModelScope.launch {
        try {
            if (lookup.await().isSuccess) {
                lastPlayedVideoId = id
                rememberPlayed(item)
            }
        } finally {
            if (_resolving.value == id) _resolving.value = null
        }
    }
    onOpen(item)
}
/** Turns YouTube's reason for refusing a video into something that says what to do. */
internal fun YouTubeViewModel.friendlyReason(reason: String?): String {
    val r = reason.orEmpty().lowercase()
    val signedIn = runCatching { service.signInService.isSigned }.getOrDefault(false)
    return when {
        "age" in r || "confirm your age" in r || "inappropriate" in r ->
            if (signedIn) text(R.string.onetube_age_account)
            else text(R.string.onetube_age_signin)
        "country" in r || "region" in r || "location" in r -> text(R.string.onetube_country)
        "private" in r -> text(R.string.onetube_private)
        "member" in r || "join this channel" in r -> text(R.string.onetube_members)
        "premiere" in r || "will begin" in r || "live event" in r -> text(R.string.onetube_not_started)
        "copyright" in r -> text(R.string.onetube_copyright)
        "removed" in r || "terminated" in r || "no longer available" in r || "unavailable" in r ->
            text(R.string.onetube_unavailable)
        "sign in" in r -> text(R.string.onetube_sign_in_watch)
        reason.isNullOrBlank() -> text(R.string.onetube_cant_play)
        else -> reason
    }
}
internal fun YouTubeViewModel.playable(info: MediaItemFormatInfo): Boolean {
    if (info.isUnplayable) return false
    // Live HLS works from these clients; their URLs for finished videos usually give a 403.
    if (!info.isLive && info.clientInfo?.clientName in BROKEN_CLIENTS) return false
    // YouTube refused this client's links earlier in the session (see OneTubeStreamRefresh).
    if (!info.isLive && OneTubeStreamRefresh.isRefused(info.clientInfo?.clientName)) return false
    if (info.isLive) {
        // A live answer that only has adaptive DASH can be a dynamic manifest the player
        // can't use. Try the next client: another one usually has HLS or YouTube's own
        // manifest for the same stream.
        return info.containsHlsUrl() || !info.dashManifestUrl.isNullOrBlank() || info.containsUrlFormats()
    }
    return info.containsDashFormats()
}
internal fun YouTubeViewModel.dashUrl(videoId: String, info: MediaItemFormatInfo): String? {
    if (!info.containsDashFormats()) return null
    val mpd = runCatching { info.createMpdStream()?.use { it.readBytes() } }.getOrNull()
    Log.i(TAG, "mpd bytes=${mpd?.size}")
    if (mpd == null || mpd.isEmpty()) return null
    // The engine writes a live manifest as dynamic, without the availability time the player's
    // DASH engine requires, so it would fail with "Unexpected IllegalStateException". Leave those
    // to HLS or YouTube's own manifest.
    if (mpd.toString(Charsets.UTF_8).contains("type=\"dynamic\"")) {
        Log.i(TAG, "mpd is dynamic; not using it")
        return null
    }
    return YouTubeMpdServer.publish(videoId, mpd, info.visitorCookie, captionKeepLanguages.value)
}

// ---- search suggestions and recent searches ----
/** What to offer under the search box for [text]; with nothing typed, your recent searches. */
fun YouTubeViewModel.suggest(text: String) {
    suggestJob?.cancel()
    suggestJob = viewModelScope.launch {
        delay(250)
        val found = withContext(Dispatchers.IO) {
            runCatching { content.getSearchTagsObserve(text.trim()).blockingFirst() }.getOrNull().orEmpty()
        }
        _suggestions.value = found.filter { it.isNotBlank() }.take(8)
    }
}
fun YouTubeViewModel.clearSearchHistory() {
    viewModelScope.launch(Dispatchers.IO) {
        runCatching { content.clearSearchHistory() }
        _suggestions.value = emptyList()
    }
}
fun YouTubeViewModel.clearError() { _error.value = null }
