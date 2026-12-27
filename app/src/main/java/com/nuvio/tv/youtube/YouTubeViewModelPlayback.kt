package com.nuvio.tv.youtube

import kotlinx.coroutines.Job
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
 * Starts resolving the first video on a loaded feed, so the first click on nuTube doesn't wait for the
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
    val queued = queuedAfter(currentVideoId)?.videoId
    if (upNextFor == currentVideoId && upNextQueued == queued) return
    upNextFor = currentVideoId
    upNextQueued = queued
    _upNext.value = null
    viewModelScope.launch {
        val next = pickNext(currentVideoId)
        if (upNextFor == currentVideoId && upNextQueued == queued) _upNext.value = next
        val ready = next?.let { lookup(it).await().getOrNull() } ?: return@launch
        if (upNextFor == currentVideoId) _nextReady.value = currentVideoId to ready.copy(isShorts = next.isShorts)
    }
}
/** The queue's next video after [videoId]. A Short is followed by Shorts. */
internal fun YouTubeViewModel.queuedAfter(videoId: String): YtItem? = if (videoId in shortIds) null else NuTubeQueue.after(videoId)
/** Whether [videoId] is playing from a playlist: the player then has Previous and Next. */
fun YouTubeViewModel.playsFromPlaylist(videoId: String): Boolean = playlist.any { it.videoId == videoId }
/** The playable video [step] (1 or -1) from [videoId] in the playlist it was started from. */
private fun YouTubeViewModel.inPlaylist(videoId: String, step: Int): YtItem? {
    val at = playlist.indexOfFirst { it.videoId == videoId }
    if (at < 0) return null
    return generateSequence(at + step) { it + step }.map { playlist.getOrNull(it) }.takeWhile { it != null }.firstOrNull { it?.isLive == false }
}
/** The video after [currentVideoId]: in a playlist the next one, on the feeds YouTube's related pick, else the list's next. */
internal suspend fun YouTubeViewModel.pickNext(currentVideoId: String): YtItem? {
    played += currentVideoId
    queuedAfter(currentVideoId)?.let { return it }
    inPlaylist(currentVideoId, 1)?.let { return it }
    // After a Short comes the next one in its list, then that list's next page, then YouTube's Shorts feed.
    if (currentVideoId in shortIds) {
        (nextShortInQueue(currentVideoId) ?: moreShorts(currentVideoId))?.let { return it }
    }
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
fun YouTubeViewModel.playNext(currentVideoId: String, onReady: (YtPlayable) -> Unit, onNone: () -> Unit): Job {
    Log.i(TAG, "playNext requested after=$currentVideoId")
    return viewModelScope.launch {
        // The one the card showed, if it was picked in time.
        val queued = queuedAfter(currentVideoId)
        val next = queued ?: _upNext.value?.takeIf { upNextFor == currentVideoId && upNextQueued == null } ?: pickNext(currentVideoId)
        if (next == null) {
            onNone()
            return@launch
        }
        lookup(next).await().fold(
            onSuccess = {
                rememberPlayed(next)
                onReady(asOpened(next, it))
            },
            onFailure = {
                // A queued one that can't play makes room for the one after it.
                if (queued != null) { NuTubeQueue.remove(queued.videoId); playNext(currentVideoId, onReady, onNone) } else onNone()
            }
        )
    }
}
internal fun YouTubeViewModel.rememberPlayed(item: YtItem) {
    val id = item.videoId ?: return
    history.removeAll { it.videoId == id }
    NuTubeQueue.remove(id)
    history.addLast(item)
    while (history.size > MAX_HISTORY) history.removeFirst()
}
/**
 * Plays the video before [currentVideoId]: in its playlist, else in this session. There, going back drops the current video
 * from the history, so repeated presses keep walking back instead of bouncing between two.
 */
fun YouTubeViewModel.playPrevious(currentVideoId: String, onReady: (YtPlayable) -> Unit, onNone: () -> Unit): Job {
    val target = if (playsFromPlaylist(currentVideoId)) inPlaylist(currentVideoId, -1)
        else if (currentVideoId in shortIds) shortBefore(currentVideoId) else lastPlayedBefore(currentVideoId)
    if (target == null) {
        onNone()
        return Job().apply { complete() }
    }
    return viewModelScope.launch {
        lookup(target).await().fold(
            onSuccess = {
                rememberPlayed(target)
                onReady(asOpened(target, it))
            },
            onFailure = { onNone() }
        )
    }
}
/** Before a Short: the Short played before it, else the one before it in its list; never an ordinary video from earlier. */
private fun YouTubeViewModel.shortBefore(currentVideoId: String): YtItem? {
    history.removeAll { it.videoId == currentVideoId }
    return history.lastOrNull { it.isShorts }?.also { history.remove(it) }
        ?: queue.takeWhile { it.videoId != currentVideoId }.lastOrNull { it.kind == YtKind.VIDEO && it.isShorts && !it.isLive }
}
private fun YouTubeViewModel.lastPlayedBefore(currentVideoId: String): YtItem? {
    history.removeAll { it.videoId == currentVideoId }
    while (history.isNotEmpty()) {
        val candidate = history.removeLast()
        if (candidate.kind == YtKind.VIDEO && !candidate.isLive && candidate.videoId != null) return candidate
    }
    return null
}
/** YouTube's own "up next", or the first suggestion that hasn't played yet. */
internal fun YouTubeViewModel.upNext(currentVideoId: String): YtItem? {
    val meta = service.mediaItemService.getMetadataObserve(currentVideoId).blockingFirst()
    val candidates = listOfNotNull(meta.nextVideo) + meta.suggestions.orEmpty().flatMap { it.mediaItems.orEmpty() }
    val items = candidates.filter { allowed(it) }.mapNotNull(::toItem).filter { it.kind == YtKind.VIDEO && !it.isLive && it.videoId !in played }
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
    NuTubeQueue.remove(id)
    if (prefetchLookupId != id) cancelPrefetchLookup()
    seedResume(item)
    queueFrom(item, from)
    prefetchJob?.cancel()
    // Marked as being opened, so moving focus or a new card's lookahead doesn't cancel it.
    _resolving.value = id
    val lookup = lookup(item)
    NuTubeStart.hand(id, lookup)
    viewModelScope.launch {
        try {
            if (lookup.await().isSuccess) {
                lastPlayedVideoId = id
                noteWatched() // Fork: History and Subscriptions refresh on the way back (YouTubeAfterWatching)
                rememberPlayed(item)
            }
        } finally {
            if (_resolving.value == id) _resolving.value = null
        }
    }
    onOpen(item)
}
/** What was on screen with [item] becomes the list that plays on from it. */
private fun YouTubeViewModel.queueFrom(item: YtItem, from: List<YtItem>) {
    queue = from.filter { it.kind == YtKind.VIDEO }
    val page = _state.value
    queueGroup = page.rows.firstOrNull { r -> r.items.any { it.videoId == item.videoId } }?.group
        ?: currentGroup.takeIf { page.grid.any { it.videoId == item.videoId } }
    playlist = if (page.isPlaylist && page.grid.any { it.videoId == item.videoId }) queue else emptyList()
    queueAllShorts = queue.isNotEmpty() && queue.all { it.isShorts }
    queueUsedShortsFeed = false
    played.clear()
}
/** [found] as the card it was opened from: a Short stays one, whatever the lookup says. */
private fun YouTubeViewModel.asOpened(item: YtItem, found: YtPlayable): YtPlayable {
    if (item.isShorts) {
        if (shortIds.size >= 500) shortIds.clear()
        shortIds += found.videoId
    }
    return found.copy(isShorts = item.isShorts)
}
/** OK on a card: a Short plays in the Shorts player, any other video in Nuvio's ([onOpen]); the rest open as pages. */
fun YouTubeViewModel.openCard(item: YtItem, from: List<YtItem>, onOpen: (YtItem) -> Unit) {
    if (item.kind == YtKind.VIDEO && item.isShorts && !item.isLive) openShort(item, from) else start(item, from, onOpen)
}
/** Opens [item] in the Shorts player; [from] is the list Up and Down go through. */
fun YouTubeViewModel.openShort(item: YtItem, from: List<YtItem>) {
    val id = item.videoId ?: return
    if (_resolving.value == id) return
    _error.value = null
    if (prefetchLookupId != id) cancelPrefetchLookup()
    queueFrom(item, from)
    prefetchJob?.cancel()
    _resolving.value = id
    viewModelScope.launch {
        try {
            val result = lookup(item).await()
            if (_resolving.value != id) return@launch // another card was picked meanwhile
            result.fold(
                onSuccess = { showShort(item, it) },
                onFailure = { _error.value = it.message ?: text(R.string.nutube_play_failed) }
            )
        } finally {
            if (_resolving.value == id) _resolving.value = null
        }
    }
}
private fun YouTubeViewModel.showShort(item: YtItem, found: YtPlayable) {
    lastPlayedVideoId = found.videoId
    noteWatched()
    rememberPlayed(item)
    _short.value = asOpened(item, found)
}
/** Up or Down in the Shorts player moved to [next]. */
fun YouTubeViewModel.switchShort(next: YtPlayable) {
    lastPlayedVideoId = next.videoId
    _short.value = next
}
fun YouTubeViewModel.closeShorts() { _short.value = null }
/** New links for the Short on screen, after YouTube refused the old ones. Slow: off the main thread. */
internal fun YouTubeViewModel.refreshShort(video: YtPlayable): YtPlayable {
    resolved.remove(video.videoId)
    runCatching { service.invalidateFormatCache() }
    return resolveBlocking(video.videoId, video.title, video.poster).copy(isShorts = true).also { resolved[video.videoId] = it }
}
private fun YouTubeViewModel.nextShortInQueue(currentVideoId: String): YtItem? =
    queue.dropWhile { it.videoId != currentVideoId }.drop(1).firstOrNull { isFreshShort(it) }
private fun YouTubeViewModel.isFreshShort(item: YtItem): Boolean =
    item.kind == YtKind.VIDEO && item.isShorts && !item.isLive && item.videoId !in played
/** How many pages in a row may bring no new Short before giving up. */
private const val MAX_SHORTS_PAGES = 4

/**
 * The list a Short was opened from has no more Shorts: load its next page, and when it has none, YouTube's Shorts
 * feed. The new Shorts join the list, so Down keeps going through them.
 */
private suspend fun YouTubeViewModel.moreShorts(currentVideoId: String): YtItem? = withContext(Dispatchers.IO) {
    repeat(MAX_SHORTS_PAGES) {
        val nextPage = queueGroup?.takeIf { it.nextPageKey != null }
            ?.let { runCatching { content.continueGroupObserve(it).blockingFirst() }.getOrNull() }
        val page = if (nextPage != null) {
            queueGroup = nextPage
            toItems(nextPage, forceShorts = queueAllShorts)
        } else {
            if (queueUsedShortsFeed) return@withContext null
            queueUsedShortsFeed = true
            val feed = runCatching { content.shortsObserve.blockingFirst() }.getOrNull() ?: return@withContext null
            queueGroup = feed
            queueAllShorts = true
            toItems(feed, forceShorts = true)
        }
        val known = queue.mapNotNullTo(HashSet()) { it.videoId }
        val fresh = page.filter { isFreshShort(it) && it.videoId !in known }
        if (fresh.isNotEmpty()) {
            queue = if (queue.any { it.videoId == currentVideoId }) queue + fresh else fresh
            return@withContext fresh.first()
        }
    }
    null
}
/** Turns YouTube's reason for refusing a video into something that says what to do. */
internal fun YouTubeViewModel.friendlyReason(reason: String?): String {
    val r = reason.orEmpty().lowercase()
    val signedIn = runCatching { service.signInService.isSigned }.getOrDefault(false)
    return when {
        "age" in r || "confirm your age" in r || "inappropriate" in r ->
            if (signedIn) text(R.string.nutube_age_account)
            else text(R.string.nutube_age_signin)
        "country" in r || "region" in r || "location" in r -> text(R.string.nutube_country)
        "private" in r -> text(R.string.nutube_private)
        "member" in r || "join this channel" in r -> text(R.string.nutube_members)
        "premiere" in r || "will begin" in r || "live event" in r -> text(R.string.nutube_not_started)
        "copyright" in r -> text(R.string.nutube_copyright)
        "removed" in r || "terminated" in r || "no longer available" in r || "unavailable" in r ->
            text(R.string.nutube_unavailable)
        "sign in" in r -> text(R.string.nutube_sign_in_watch)
        reason.isNullOrBlank() -> text(R.string.nutube_cant_play)
        else -> reason
    }
}
internal fun YouTubeViewModel.playable(info: MediaItemFormatInfo): Boolean {
    if (info.isUnplayable) return false
    // Live HLS works from these clients; their URLs for finished videos usually give a 403.
    if (!info.isLive && info.clientInfo?.clientName in BROKEN_CLIENTS) return false
    // YouTube refused this client's links earlier in the session (see NuTubeStreamRefresh).
    if (!info.isLive && NuTubeStreamRefresh.isRefused(info.clientInfo?.clientName)) return false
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
