package com.nuvio.tv.ui.screens.stream

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.ui.screens.player.StreamSidecarSubtitles
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.nuvio.tv.core.player.dismissOverlayOnly
import com.nuvio.tv.core.player.releaseAutoNextOverlay
import com.nuvio.tv.core.player.stopTracking
import com.nuvio.tv.core.player.consumeAbortedAutoNextContinuation
import com.nuvio.tv.core.player.isAutoNextContinuationAborted

fun StreamScreenViewModel.rememberPlayedPlugin(bingeGroup: String?) {
    pluginManager.recordPluginProviderPlay(bingeGroup)
}
fun StreamScreenViewModel.onInternalPlayerLaunching(playbackInfo: StreamPlaybackInfo) {
    pendingUsenetPlayback.handoff(playbackInfo.url)
    usenetSelectionStarted = true
    com.nuvio.tv.core.usenet.UsenetSidecar.peek()?.cancelPrefetch(usenetPrefetchOwner)
    streamRepository.setLocalPluginSearchPaused(true)
    updateUiStateIfChanged {
        it.copy(showDirectAutoPlayOverlay = false, directAutoPlayMessage = null)
    }
}
/**
 * Returns true if an external player is currently active (launched but not yet returned).
 * Used to keep the overlay visible while external player is on screen.
 */
fun StreamScreenViewModel.isExternalPlayerActive(): Boolean = externalPlaybackTracker.isTracking
fun StreamScreenViewModel.isExternalPlayerAutoLaunch(): Boolean = externalPlaybackTracker.isAutoLaunch
/** True when this screen was reached by an auto-next that the user has since aborted, so its
 *  pending auto-launch should be skipped (fall back to the source list). */
fun StreamScreenViewModel.isAutoNextContinuationAborted(): Boolean = externalPlaybackTracker.isAutoNextContinuationAborted()
fun StreamScreenViewModel.consumeAbortedAutoNextContinuation() = externalPlaybackTracker.consumeAbortedAutoNextContinuation()
/** Release the MainActivity auto-next loader once this Stream screen has settled. Hides the
 *  overlay only; it must not abort the chain, or a fast settle would suppress the next advance. */
fun StreamScreenViewModel.dismissExternalAutoNextOverlay(forceRelease: Boolean = false) {
    externalPlaybackTracker.releaseAutoNextOverlay(forceRelease = forceRelease)
}
fun StreamScreenViewModel.onHostStopped() {
    usenetPlayerLaunchJob?.cancel()
    usenetPlayerLaunchJob = null
    abandonPendingUsenetPlayback()
    if (streamResolutionJob?.isActive == true) {
        streamResolutionJob?.cancel()
        streamResolutionJob = null
        updateUiStateIfChanged { it.copy(showDirectAutoPlayOverlay = false, directAutoPlayMessage = null) }
    }
    hostInForeground.value = false
    com.nuvio.tv.core.usenet.UsenetSidecar.peek()?.cancelPrefetch(usenetPrefetchOwner)
}
internal fun StreamScreenViewModel.prefetchTopUsenet(streams: List<Stream> = _uiState.value.allStreams) {
    if (downloadMode || usenetSelectionStarted || !hostInForeground.value) return
    streams.firstOrNull { it.isUsenet() }?.let {
        val sidecar = com.nuvio.tv.core.usenet.UsenetSidecar.get(context)
        sidecar.prewarmForSources()
        sidecar.prefetch(usenetPrefetchOwner, it, season, episode, playbackProfileId)
    }
}
fun StreamScreenViewModel.stopExternalPlayerTracking() {
    if (!externalPlayerLaunched) return
    // Ignore if called during subtitle fetch (MAX_VALUE) or within 500ms of
    // actual player launch — this is a spurious ON_RESUME from DisposableEffect
    // registration, not a real return from external player.
    if (externalPlayerLaunchTimeMs == Long.MAX_VALUE) return
    if (System.currentTimeMillis() - externalPlayerLaunchTimeMs < 500L) return
    externalPlayerLaunched = false
    externalPlayerLaunchTimeMs = 0L
    if (isTorrentStreamStarted) {
        torrentService.stopStream()
        isTorrentStreamStarted = false
    }
    // Like the torrent above: otherwise the engine keeps the session's memory and connections.
    pendingUsenetPlayback.externalPlayerReturned()
    if (com.nuvio.tv.core.player.ZidooPlayerMonitor.isZidooDevice()) {
        externalPlaybackTracker.dismissOverlayOnly()
    } else {
        externalPlaybackTracker.stopTracking()
    }
    streamRepository.setLocalPluginSearchPaused(false)
    updateUiStateIfChanged {
        it.copy(
            showDirectAutoPlayOverlay = false,
            directAutoPlayMessage = null,
            directAutoPlayProgress = null
        )
    }
    // Secondary cover. The primary flash fix is the tracker's auto-next loader (raised in
    // MainActivity.onStart on return); this just keeps the stream-screen loader up ~0.7s so
    // the episode list can't paint underneath during the handoff. On auto-next, navigation
    // replaces this screen first; on a plain exit the cover lingers ~0.7s then the list shows.
    externalOverlayHideJob?.cancel()
    externalOverlayHideJob = viewModelScope.launch {
        kotlinx.coroutines.delay(700L)
        updateUiStateIfChanged { it.copy(externalPlayerOverlayVisible = false) }
    }
}
/** Takes down what a debrid or Usenet resolve put on screen, keeping the direct auto-play cover itself. */
internal fun StreamScreenViewModel.releaseResolveOverlay() {
    if (!_uiState.value.isDirectAutoPlayFlow) {
        updateUiStateIfChanged {
            it.copy(
                showDirectAutoPlayOverlay = false,
                directAutoPlayMessage = null
            )
        }
    } else {
        updateUiStateIfChanged {
            it.copy(directAutoPlayMessage = null)
        }
    }
}
internal fun StreamScreenViewModel.showDirectDebridPlaybackError(message: String, refreshStreams: Boolean) {
    abandonPendingUsenetPlayback()
    directAutoPlayFlowEnabledForSession = false
    updateUiStateIfChanged {
        it.copy(
            isDirectAutoPlayFlow = false,
            showDirectAutoPlayOverlay = false,
            directAutoPlayMessage = null,
            autoPlayStream = null,
            playbackErrorMessage = message
        )
    }
    if (refreshStreams) {
        loadStreams(forceRefresh = true)
    }
}
/**
 * Gets the selected stream for playback
 */
fun StreamScreenViewModel.getStreamForPlayback(stream: Stream, saveLastLink: Boolean = true): StreamPlaybackInfo {
    cancelStreamsLoad()
    val playbackInfo = StreamPlaybackInfo(
        url = stream.getStreamUrl(),
        title = _uiState.value.title,
        streamName = stream.name ?: stream.addonName,
        year = year,
        isExternal = stream.isExternal(),
        isTorrent = stream.isTorrent(),
        infoHash = stream.getEffectiveInfoHash(),
        ytId = stream.ytId,
        headers = stream.behaviorHints?.proxyHeaders?.request,
        contentId = contentId ?: videoId.substringBefore(":"),  // Use explicit contentId or extract from videoId
        contentType = contentType,
        contentName = contentName ?: title,
        poster = poster,
        backdrop = backdrop,
        logo = logo,
        videoId = videoId,
        season = season,
        episode = episode,
        episodeTitle = episodeName,
        bingeGroup = stream.behaviorHints?.bingeGroup,
        profileId = playbackProfileId,
        filename = stream.behaviorHints?.filename,
        videoHash = stream.behaviorHints?.videoHash,
        videoSize = stream.behaviorHints?.videoSize,
        addonName = stream.addonName,
        addonLogo = stream.addonLogo,
        streamDescription = stream.description,
        fileIdx = stream.getEffectiveFileIdx(),
        sources = stream.sources,
        contentLanguage = contentLanguage,
        audioDelayMs = stream.behaviorHints?.audioDelayMs,
        audioDelayLanguage = stream.behaviorHints?.audioDelayLanguage,
        clearKeys = stream.behaviorHints?.clearKeys,
        streamType = stream.declaredType,
        autoPlayAudioLanguage = stream.autoPlayAudioLanguage
    )
    StreamSidecarSubtitles.set(playbackUrlFor(playbackInfo), stream.subtitles)

    val url = playbackInfo.url
    if (saveLastLink && !url.isNullOrBlank() && !playbackInfo.isExternal) {
        pendingCacheSaveJob = viewModelScope.launch {
            streamLinkCacheDataStore.save(
                contentKey = streamCacheKey,
                url = url,
                streamName = playbackInfo.streamName,
                headers = playbackInfo.headers,
                filename = playbackInfo.filename,
                videoHash = playbackInfo.videoHash,
                videoSize = playbackInfo.videoSize,
                infoHash = playbackInfo.infoHash,
                fileIdx = playbackInfo.fileIdx,
                bingeGroup = playbackInfo.bingeGroup,
                contentLanguage = contentLanguage,
                year = year,
                audioDelayMs = playbackInfo.audioDelayMs,
                audioDelayLanguage = playbackInfo.audioDelayLanguage,
                clearKeys = playbackInfo.clearKeys,
                addonName = playbackInfo.addonName,
                addonLogo = playbackInfo.addonLogo,
                streamDescription = playbackInfo.streamDescription
            )
        }
    }
    return playbackInfo
}
/** Only built-in releases: their providers are rebuilt from today's settings when reused. */
internal fun StreamScreenViewModel.saveUsenetLastLink(stream: Stream) {
    val nzbUrl = stream.nzbUrl ?: return
    if (stream.builtInUsenetRank == null) return
    pendingCacheSaveJob = viewModelScope.launch {
        // The link cache is not encrypted: the link is kept without its indexer's API key.
        // Without the sources to find the key in it, the link is not kept at all.
        val sources = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { usenetSourceSettings.read() }.getOrNull()
        } ?: return@launch
        streamLinkCacheDataStore.save(
            contentKey = streamCacheKey,
            url = "",
            streamName = stream.name ?: stream.addonName,
            headers = null,
            videoSize = stream.behaviorHints?.videoSize,
            contentLanguage = contentLanguage,
            year = year,
            nzbUrl = com.nuvio.tv.core.usenet.BuiltInUsenetService.withoutApiKeys(nzbUrl, sources),
            releaseTitle = stream.title,
            publishedAt = stream.publishedAt,
            usenetSeason = stream.usenetSeason,
            usenetEpisode = stream.usenetEpisode
        )
    }
}
suspend fun StreamScreenViewModel.awaitStreamLinkCacheSave() {
    pendingCacheSaveJob?.join()
}
internal suspend fun StreamScreenViewModel.persistBingeGroupForPlayback(playbackInfo: StreamPlaybackInfo) {
    val cid = playbackInfo.contentId?.takeIf { it.isNotBlank() } ?: return
    bingeGroupCacheDataStore.replace(cid, playbackInfo.bingeGroup, playbackInfo.filename, playbackInfo.infoHash)
}
fun StreamScreenViewModel.persistBingeGroupForStream(stream: Stream) {
    val cid = contentId?.takeIf { it.isNotBlank() } ?: return
    val bg = stream.behaviorHints?.bingeGroup
    val fn = stream.behaviorHints?.filename
    val ih = stream.infoHash
    viewModelScope.launch {
        bingeGroupCacheDataStore.replace(cid, bg, fn, ih)
    }
}
