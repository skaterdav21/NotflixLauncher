package com.nuvio.tv.youtube

import android.util.Log
import com.nuvio.tv.R
import androidx.lifecycle.viewModelScope
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.isActive
import java.util.concurrent.TimeUnit
import com.nuvio.tv.youtube.YouTubeViewModel.Companion.LOOKUP_BUDGET_MS
import com.nuvio.tv.youtube.YouTubeViewModel.Companion.LOOKUP_TIMEOUT_MS
import com.nuvio.tv.youtube.YouTubeViewModel.Companion.MAX_CACHED
import com.nuvio.tv.youtube.YouTubeViewModel.Companion.MAX_CLIENT_SWITCHES
import com.nuvio.tv.youtube.YouTubeViewModel.Companion.TAG
import com.nuvio.tv.youtube.YouTubeViewModel.Companion.WATCHED_PERCENT

internal fun YouTubeViewModel.toItems(g: MediaGroup, forceShorts: Boolean = false): List<YtItem> = itemsOf(g.mediaItems.orEmpty(), forceShorts)
/** Cards for [items]; with [forceShorts] each is a Short, also where YouTube's answer doesn't mark it as one. */
internal fun YouTubeViewModel.itemsOf(items: List<MediaItem>, forceShorts: Boolean = false): List<YtItem> = items
    .filter { allowed(it, forceShorts) }
    .mapNotNull { i -> toItem(i)?.let { if (forceShorts && it.kind == YtKind.VIDEO) it.copy(isShorts = true) else it } }
    // The engine can list a playlist twice (for example, once from the account and once from a
    // local group); keep the first card for each id.
    .distinctBy { it.uniqueKey() }
/** Whether your filters in Settings let [i] through. Channels and playlists always do. */
internal fun YouTubeViewModel.allowed(i: MediaItem, askedForShorts: Boolean = false): Boolean {
    // Marked "Not interested" on this TV (YouTubeNotInterested.kt): off whatever the filters say.
    i.videoId?.let { if (YouTubeNotInterested.contains(context, it)) return false }
    if (!filtersOn) return true
    if (i.type == MediaItem.TYPE_CHANNEL || i.type == MediaItem.TYPE_PLAYLIST) return true
    if (i.isShorts && !askedForShorts && YouTubeSettings.hideShorts(context)) return false
    // The Sports shelves come with Shorts in them; they aren't sports fixtures.
    if (i.isShorts && !askedForShorts && _state.value.tab == YtTab.SPORTS) return false
    if (i.isUpcoming && YouTubeSettings.hideUpcoming(context)) return false
    if (hiddenWords.isNotEmpty()) {
        val text = "${i.title.orEmpty()} ${i.author.orEmpty()}".lowercase()
        if (hiddenWords.any { it in text }) return false
    }
    if (channelBlockOn && i.channelId != null && i.channelId in hiddenChannelIds) return false
    if (YouTubeSettings.hideWatched(context)) {
        val watched = maxOf(i.percentWatched, YouTubeProgress.localPercent(context, i.videoId))
        if (watched >= WATCHED_PERCENT) return false
    }
    return true
}
internal fun YouTubeViewModel.toItem(i: MediaItem): YtItem? {
    val kind = when {
        i.type == MediaItem.TYPE_CHANNEL -> YtKind.CHANNEL
        i.type == MediaItem.TYPE_PLAYLIST -> YtKind.PLAYLIST
        // A subscribed channel in the Channels list: no video, opened through its reload key.
        i.videoId == null && i.reloadPageKey != null -> YtKind.CHANNEL
        else -> YtKind.VIDEO
    }
    if (kind == YtKind.VIDEO && i.videoId == null) return null
    // Auto-generated mixes ("RD…" ids) can't be loaded by the engine, so they aren't shown at all.
    if (kind == YtKind.PLAYLIST && i.playlistId?.startsWith("RD") == true) return null
    val base = YtItem(
        kind = kind,
        videoId = i.videoId,
        title = i.title.orEmpty(),
        author = i.author,
        meta = i.secondTitle?.toString()?.takeIf { it.isNotBlank() && it != i.author },
        postTime = i.productionDate?.takeIf { it.isNotBlank() && it != i.title },
        thumbnail = i.cardImageUrl,
        badge = i.badgeText,
        isLive = i.isLive,
        isShorts = i.isShorts,
        channelId = i.channelId,
        percentWatched = i.percentWatched.coerceIn(0, 100),
        source = i
    )
    return deArrowCached(base)
}

// ---- playback ----
/** One lookup at a time: they all move the engine's shared "current client", and a pile of them starves scrolling. */
private val LOOKUP_LOCK = Any()

/**
 * Looks up the stream details for [videoId]; slow (several requests), so call off the main thread. A lookup that is
 * [cancelled] (the card it was warming lost focus) stops after its current request instead of running to the end.
 */
internal fun YouTubeViewModel.resolveBlocking(
    videoId: String,
    title: String,
    thumbnail: String?,
    cancelled: () -> Boolean = { false }
): YtPlayable = synchronized(LOOKUP_LOCK) {
    if (cancelled()) throw kotlinx.coroutines.CancellationException("lookup for $videoId no longer needed")
    resolveLocked(videoId, title, thumbnail, cancelled)
}

/** The qualities [target] can be downloaded in, best first. */
internal suspend fun YouTubeViewModel.downloadChoices(target: YtDownloadTarget): List<YtDownloadChoice> = downloadChoices(target.videoId)

internal suspend fun YouTubeViewModel.downloadChoices(videoId: String): List<YtDownloadChoice> =
    kotlinx.coroutines.withContext(Dispatchers.IO) {
        val info = synchronized(LOOKUP_LOCK) { formatInfo(videoId) { false } }
        if (info.isLive) error(text(R.string.nutube_dl_err_live))
        youTubeDownloadChoices(info.adaptiveFormats.orEmpty(), info.clientInfo?.userAgent.orEmpty(), videoId, info.clientInfo?.clientName.orEmpty())
            .ifEmpty { error(text(R.string.nutube_dl_err_none)) }
    }

/** The first answer with streams this app can play, asking as each of the engine's clients in turn. */
private fun YouTubeViewModel.formatInfo(videoId: String, cancelled: () -> Boolean): MediaItemFormatInfo {
    // Start from the default client every time, as nuTube did in 1.2.5. Starting from the last client that worked
    // let a resumed video land on one whose links YouTube refuses (HTTP 403). VISIONOS returns plain DASH quickly.
    runCatching { service.resetPlaybackClient() }
    val startedAt = android.os.SystemClock.elapsedRealtime()
    val deadline = startedAt + LOOKUP_BUDGET_MS
    fun since() = android.os.SystemClock.elapsedRealtime() - startedAt
    fun remainingMs() = (deadline - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L)
    // The engine's blocking call has no timeout of its own. A stuck client used to leave the
    // spinner up for minutes; give each lookup a limit and keep the whole switch loop bounded.
    fun nextInfo(): MediaItemFormatInfo {
        if (cancelled()) throw kotlinx.coroutines.CancellationException("lookup for $videoId no longer needed")
        val remaining = remainingMs()
        if (remaining <= 0L) error(text(R.string.nutube_lookup_timeout))
        return service.mediaItemService.getFormatInfoObserve(videoId)
            .timeout(minOf(LOOKUP_TIMEOUT_MS, remaining), TimeUnit.MILLISECONDS)
            .blockingFirst()
    }
    var info = try {
        nextInfo()
    } catch (e: Throwable) {
        if (!e.isLookupTimeout()) throw e
        Log.w(TAG, "first lookup $videoId timed out after ${since()}ms; switching client", e)
        if (remainingMs() <= 0L) error(text(R.string.nutube_lookup_timeout))
        service.switchNextClientNow()
        try {
            nextInfo()
        } catch (e2: Throwable) {
            if (e2.isLookupTimeout()) {
                Log.w(TAG, "lookup $videoId still timed out after ${since()}ms", e2)
                error(text(R.string.nutube_lookup_timeout))
            }
            throw e2
        }
    }
    Log.i(TAG, "first lookup $videoId client=${info.clientInfo?.clientName} at ${since()}ms")
    // YouTube answers some client types with SABR only (no plain stream URLs), which the stock
    // player can't read. Step through the engine's other clients until one returns streams we can play.
    var attempts = 0
    while (!playable(info) && attempts++ < MAX_CLIENT_SWITCHES) {
        Log.i(TAG, "client ${info.clientInfo?.clientName} gave no plain streams " +
            "(sabr=${info.containsSabrFormats()} unplayable=${info.isUnplayable}); switching")
        service.switchNextClientNow()
        info = try {
            nextInfo()
        } catch (e: Throwable) {
            if (e.isLookupTimeout()) {
                Log.w(TAG, "lookup $videoId timed out after ${since()}ms", e)
                error(text(R.string.nutube_lookup_timeout))
            }
            throw e
        }
        Log.i(TAG, "lookup with client=${info.clientInfo?.clientName} at ${since()}ms")
    }
    if (info.isUnplayable) error(friendlyReason(info.playabilityReason))
    return info
}

private fun YouTubeViewModel.resolveLocked(
    videoId: String,
    title: String,
    thumbnail: String?,
    cancelled: () -> Boolean
): YtPlayable {
    val startedAt = android.os.SystemClock.elapsedRealtime()
    fun since() = android.os.SystemClock.elapsedRealtime() - startedAt
    val info = formatInfo(videoId, cancelled)
    if (!info.isLive) runCatching { info.createStoryboard() }.getOrNull()?.let { YouTubeStoryboards.put(videoId, it) }
    Log.i(TAG, "formats video=$videoId dash=${info.containsDashFormats()} " +
        "sabr=${info.containsSabrFormats()} hls=${info.containsHlsUrl()} " +
        "adaptive=${info.adaptiveFormats?.size} urlFormats=${info.urlFormats?.size ?: 0} " +
        "live=${info.isLive} client=${info.clientInfo?.clientName}")
    Log.i(TAG, "live sources video=$videoId hls=${info.hlsManifestUrl != null} " +
        "dashManifest=${!info.dashManifestUrl.isNullOrBlank()} urlFormats=${info.urlFormats?.size ?: 0}")
    // YouTube VODs play through ExoPlayer, which can use the generated DASH manifest for
    // quality switching and seeking. Live streams use HLS.
    val url = if (info.isLive) {
        info.hlsManifestUrl
            ?: dashUrl(videoId, info)
            ?: info.dashManifestUrl
            ?: info.urlFormats?.firstOrNull()?.url
    } else {
        dashUrl(videoId, info)
            ?: info.hlsManifestUrl
            ?: info.dashManifestUrl
            ?: info.urlFormats?.firstOrNull()?.url
    } ?: error(text(R.string.nutube_no_stream))
    Log.i(TAG, "ready $videoId after ${since()}ms")
    NuTubeStreamRefresh.noteClient(videoId, info.clientInfo?.clientName)
    // Stream URLs are tied to the client that asked for them, so the player has to present
    // the same user-agent.
    val headers = info.clientInfo?.userAgent?.takeIf { it.isNotBlank() }
        ?.let { mapOf("User-Agent" to it) }.orEmpty()
    return YtPlayable(
        url,
        title,
        thumbnail,
        videoId,
        headers,
        isLive = info.isLive
    )
}
/** One lookup per video at a time: hovering a card and then pressing OK share the same request. */
internal fun YouTubeViewModel.lookup(video: YtItem): Deferred<Result<YtPlayable>> {
    val id = video.videoId ?: return CompletableDeferred(Result.failure(IllegalStateException("Not a video")))
    return lookupById(id, video.title, video.thumbnail)
}
internal fun YouTubeViewModel.lookupById(id: String, title: String, thumbnail: String?): Deferred<Result<YtPlayable>> {
    resolved[id]?.takeIf { it.isFresh }?.let { return CompletableDeferred(Result.success(it)) }
    return inflight.getOrPut(id) {
        viewModelScope.async(Dispatchers.IO) {
            runCatching { resolveBlocking(id, title, thumbnail) { !isActive } }.also { r ->
                r.getOrNull()?.let {
                    if (resolved.size >= MAX_CACHED) resolved.clear()
                    resolved[id] = it
                }
                inflight.remove(id)
            }
        }
    }
}
