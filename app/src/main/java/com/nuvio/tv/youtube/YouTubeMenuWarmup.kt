package com.nuvio.tv.youtube

import androidx.lifecycle.viewModelScope
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata
import com.liskovsoft.mediaserviceinterfaces.data.PlaylistInfo
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async

/**
 * The long-press menu's lookups (the video's channel and subscription, and your playlists), started while OK is
 * still held, so the menu usually opens with everything in it instead of rows arriving one by one.
 */
internal class MenuWarmup(
    val startedAt: Long,
    val metadata: Deferred<MediaItemMetadata?>,
    /** Null when signed out: playlists aren't looked up then. */
    val playlists: Deferred<Result<List<PlaylistInfo>>>?
)

/** A warm-up older than this is looked up again: the subscription may have changed since. */
private const val WARMUP_MAX_AGE_MS = 30_000L

/** OK has been held on [item] for a moment: start what its menu will need. */
fun YouTubeViewModel.warmMenu(item: YtItem) {
    if (item.kind != YtKind.VIDEO) return
    val videoId = item.videoId ?: return
    val now = android.os.SystemClock.elapsedRealtime()
    val existing = menuWarmups[videoId]
    if (existing != null && now - existing.startedAt < WARMUP_MAX_AGE_MS) return
    // Presses that never became a long press leave theirs behind; keep only the latest few.
    if (menuWarmups.size > 8) menuWarmups.clear()
    val signedIn = _state.value.signedIn
    menuWarmups[videoId] = MenuWarmup(
        startedAt = now,
        metadata = viewModelScope.async(Dispatchers.IO) {
            runCatching { service.mediaItemService.getMetadata(videoId) }.getOrNull()
        },
        playlists = if (signedIn) viewModelScope.async(Dispatchers.IO) {
            runCatching { service.mediaItemService.getPlaylistsInfoObserve(videoId).blockingFirst() }
        } else null
    )
}

/** The warm-up for [videoId] if it is recent, taken out so it's used once. */
internal fun YouTubeViewModel.takeMenuWarmup(videoId: String): MenuWarmup? {
    val warm = menuWarmups.remove(videoId) ?: return null
    return warm.takeIf { android.os.SystemClock.elapsedRealtime() - it.startedAt < WARMUP_MAX_AGE_MS }
}
