package com.nuvio.tv.ui.screens.stream

import android.content.Context
import android.util.Log
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.R
import com.nuvio.tv.core.torrent.TorrentState
import com.nuvio.tv.core.tracking.TrackingMediaKind
import com.nuvio.tv.core.tracking.TrackingMediaReference
import com.nuvio.tv.core.tracking.buildTrackingMediaReference
import com.nuvio.tv.data.local.PlayerSettings
import com.nuvio.tv.livetv.ui.plainError
import com.nuvio.tv.ui.screens.player.StreamSidecarSubtitles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import com.nuvio.tv.core.player.launchPlayer
import com.nuvio.tv.core.player.releaseAutoNextOverlay
import com.nuvio.tv.core.player.resolveNextEpisodeSnapshot

/**
 * Get the resume position (in ms) for the given playback info.
 * Returns 0 if no progress is saved.
 */
suspend fun StreamScreenViewModel.getResumePositionMs(playbackInfo: StreamPlaybackInfo): Long {
    val contentId = playbackInfo.contentId ?: return 0L
    val progress = if (playbackInfo.season != null && playbackInfo.episode != null) {
        watchProgressRepository.getEpisodeProgress(
            contentId,
            playbackInfo.season,
            playbackInfo.episode,
            playbackInfo.profileId
        )
    } else {
        watchProgressRepository.getProgress(contentId, playbackInfo.profileId)
    }
    val wp = progress.first() ?: return 0L
    // Don't resume if completed
    if (wp.isCompleted()) return 0L
    return wp.position
}
/**
 * Launch external player via the centralized [ExternalPlaybackTracker].
 * Handles metadata, keep-alive service, Zidoo polling, and ActivityResult - all
 * independently of composable lifecycle.
 *
 * If "Forward subtitles to external player" is enabled, fetches subtitles in
 * preferred language before launching (with overlay feedback).
 */
suspend fun StreamScreenViewModel.launchExternalPlayer(
    playbackInfo: StreamPlaybackInfo,
    url: String,
    resumePositionMs: Long = 0L,
    startFromBeginning: Boolean = false,
    autoLaunch: Boolean = false,
    context: android.content.Context
) {
    val usenet = com.nuvio.tv.core.usenet.UsenetSidecar.isSessionUrl(url)
    val launchJob = kotlinx.coroutines.currentCoroutineContext()[Job]
    if (usenet) usenetPlayerLaunchJob = launchJob
    try {
        launchExternalPlayerPrepared(playbackInfo, url, resumePositionMs, startFromBeginning, autoLaunch, context)
    } finally {
        if (usenet && usenetPlayerLaunchJob === launchJob) usenetPlayerLaunchJob = null
        // After a successful launch handoff this is a no-op. Otherwise an
        // exception/cancellation during subtitle or resume preparation must
        // release the session that never reached a player.
        if (usenet) pendingUsenetPlayback.release(url)
    }
}
internal suspend fun StreamScreenViewModel.launchExternalPlayerPrepared(
    playbackInfo: StreamPlaybackInfo,
    url: String,
    resumePositionMs: Long,
    startFromBeginning: Boolean,
    autoLaunch: Boolean,
    context: android.content.Context
) {
    /*
     * The question is asked from the selected source before resolve; this path only launches
     * the player after that answer. Do not ask again here.
     */
    streamRepository.setLocalPluginSearchPaused(true)
    externalOverlayHideJob?.cancel()
    // Preserve the current message; blanking it made the card's Crossfade flash
    // empty before the subtitle/skip fetch set the next one.
    updateUiStateIfChanged {
        it.copy(
            showDirectAutoPlayOverlay = true,
            externalPlayerOverlayVisible = true
        )
    }

    // Persist only the stream that actually launches. A missing group clears stale reuse state.
    persistBingeGroupForPlayback(playbackInfo)

    var playUrl = url
    if (playbackInfo.isTorrent || url.startsWith("torrent:")) {
        val torrentSettingsData = torrentSettings.settings.first()
        val statsHidden = torrentSettingsData.hideTorrentStats

        updateUiStateIfChanged {
            it.copy(
                directAutoPlayMessage = context.getString(R.string.player_torrent_starting_engine),
                directAutoPlayProgress = null
            )
        }
        
        val fileLimit = playbackInfo.videoSize ?: Long.MAX_VALUE
        val preloadTarget = minOf(5_242_880L, fileLimit)

        val preloadCompleted = kotlinx.coroutines.CompletableDeferred<Unit>()
        val statsJob = viewModelScope.launch {
            torrentService.state.collectLatest { torrentState ->
                when (torrentState) {
                    is TorrentState.Idle -> { /* No-op */ }
                    is TorrentState.Connecting -> {
                        updateUiStateIfChanged {
                            it.copy(
                                directAutoPlayMessage = context.getString(R.string.player_torrent_connecting_peers),
                                directAutoPlayProgress = null
                            )
                        }
                    }
                    is TorrentState.Streaming -> {
                        val message = if (statsHidden) {
                            null
                        } else {
                            val speed = formatSpeed(context, torrentState.downloadSpeed)
                            val peerInfo = context.getString(R.string.player_torrent_peer_info, torrentState.seeds, torrentState.peers)
                            val mbLoaded = formatMB(context, torrentState.loadedBytes)
                            context.getString(R.string.player_torrent_loading_status, mbLoaded, peerInfo, speed)
                        }

                        val progress = (torrentState.deliveredBytes.toFloat() / preloadTarget).coerceIn(0f, 1f)

                        updateUiStateIfChanged {
                            it.copy(
                                directAutoPlayMessage = message,
                                directAutoPlayProgress = progress
                            )
                        }

                        if (torrentState.deliveredBytes >= preloadTarget) {
                            preloadCompleted.complete(Unit)
                        }
                    }
                    is TorrentState.Error -> {
                        preloadCompleted.completeExceptionally(Exception(torrentState.message))
                    }
                }
            }
        }

        var call: okhttp3.Call? = null
        var fetchJob: kotlinx.coroutines.Job? = null
        var keepStreamForPlayer = false
        try {
            val trackers = playbackInfo.sources
                ?.filter { it.startsWith("tracker:") }
                ?.map { it.removePrefix("tracker:") }
                ?: emptyList()
            val localUrl = torrentService.startStream(
                infoHash = playbackInfo.infoHash ?: "",
                fileIdx = playbackInfo.fileIdx,
                filename = playbackInfo.filename,
                trackers = trackers
            )
            playUrl = localUrl
            isTorrentStreamStarted = true

            val client = okhttp3.OkHttpClient.Builder()
                .dns(com.nuvio.tv.core.network.IPv4FirstDns())
                .socketFactory(com.nuvio.tv.core.network.NoDelaySocketFactory)
                .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(60, java.util.concurrent.TimeUnit.SECONDS)
                .build()
            val request = okhttp3.Request.Builder()
                .url(localUrl)
                .build()
            val activeCall = client.newCall(request)
            call = activeCall

            fetchJob = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                try {
                    activeCall.execute().use { response ->
                        if (response.isSuccessful) {
                            val byteStream = response.body?.byteStream()
                            val buffer = ByteArray(16384)
                            while (this@launch.isActive) {
                                val read = byteStream?.read(buffer) ?: -1
                                if (read == -1) break
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.d(TAG, "Preload background HTTP request cancelled or failed: ${e.message}")
                }
            }

            val preloaded = kotlinx.coroutines.withTimeoutOrNull(60_000L) {
                preloadCompleted.await()
                true
            } ?: false

            if (!preloaded) {
                throw Exception(context.getString(R.string.torrent_error_start_timeout, 60))
            }
            keepStreamForPlayer = true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start torrent stream for external player", e)
            updateUiStateIfChanged {
                it.copy(
                    showDirectAutoPlayOverlay = false,
                    externalPlayerOverlayVisible = false,
                    directAutoPlayMessage = null,
                    directAutoPlayProgress = null,
                    playbackErrorMessage = context.getString(
                        R.string.player_error_failed_start_torrent,
                        plainError(context, e, context.getString(R.string.error_unknown))
                    )
                )
            }
            externalPlaybackTracker.releaseAutoNextOverlay(forceRelease = true)
            streamRepository.setLocalPluginSearchPaused(false)
            return
        } finally {
            call?.cancel()
            fetchJob?.cancel()
            statsJob.cancel()
            if (!keepStreamForPlayer && isTorrentStreamStarted) {
                torrentService.stopStream()
                isTorrentStreamStarted = false
            }
        }
    }

    externalPlayerLaunched = true
    // Block stopExternalPlayerTracking during subtitle fetch and player launch.
    // Will be set to real timestamp right before the player intent is sent.
    externalPlayerLaunchTimeMs = Long.MAX_VALUE

    val contentId = playbackInfo.contentId ?: videoId.substringBefore(":")
    val metadata = com.nuvio.tv.core.player.ExternalPlaybackMetadata(
        contentId = contentId,
        contentType = playbackInfo.contentType ?: "movie",
        contentName = playbackInfo.contentName ?: playbackInfo.title,
        poster = playbackInfo.poster,
        backdrop = playbackInfo.backdrop,
        logo = playbackInfo.logo,
        videoId = playbackInfo.videoId ?: contentId,
        season = playbackInfo.season,
        episode = playbackInfo.episode,
        episodeTitle = playbackInfo.episodeTitle,
        year = playbackInfo.year,
        profileId = playbackInfo.profileId
    )

    var launched = false
    try {
        val settings = playerSettingsDataStore.playerSettings.first()
        val subtitleInputs = if (settings.externalPlayerForwardSubtitles) {
            fetchSubtitlesForExternalPlayer(metadata, playbackInfo, settings)
        } else {
            null
        }
        if (settings.externalPlayerSendSkipSegments) {
            updateUiStateIfChanged {
                it.copy(
                    directAutoPlayMessage = if (settings.showPlayerLoadingStatus) {
                        context.getString(R.string.external_player_loading_skip_segments)
                    } else {
                        null
                    },
                    directAutoPlayProgress = null
                )
            }
        }

        // Set timestamp right before actual launch so the 500ms guard
        // protects against spurious ON_RESUME after the player intent is sent.
        externalPlayerLaunchTimeMs = System.currentTimeMillis()

        launched = externalPlaybackTracker.launchPlayer(
            metadata = metadata,
            url = playUrl,
            title = metadata.buildPlayerTitle(),
            headers = playbackInfo.headers,
            resumePositionMs = resumePositionMs,
            startFromBeginning = startFromBeginning,
            subtitles = subtitleInputs,
            autoLaunch = autoLaunch,
            nextEpisodeSnapshot = playbackMetaVideos?.let { videos ->
                externalPlaybackTracker.resolveNextEpisodeSnapshot(metadata, videos)
            },
            ownsTorrentStream = isTorrentStreamStarted,
            context = context
        )
        if (launched) {
            rememberPlayedPlugin(playbackInfo.bingeGroup)
            // The external player cannot close the Usenet session; stopExternalPlayerTracking does.
            pendingUsenetPlayback.handoffExternal(playbackInfo.url)
        }
        if (launched && playbackInfo.isServerStream) com.nuvio.tv.data.mediaserver.ServerExternalPlayback.get(context).launched(playUrl) // Media-server item in an external player
    } finally {
        if (!launched) {
            pendingUsenetPlayback.release(playbackInfo.url)
            abortExternalHandoff()
        }
    }
}
internal fun StreamScreenViewModel.abortExternalHandoff() {
    if (externalPlaybackTracker.isOwningTorrentStream) return
    streamRepository.setLocalPluginSearchPaused(false)
    externalPlayerLaunched = false
    externalPlayerLaunchTimeMs = 0L
    if (isTorrentStreamStarted) {
        torrentService.stopStream()
        isTorrentStreamStarted = false
    }
    updateUiStateIfChanged {
        it.copy(
            showDirectAutoPlayOverlay = false,
            externalPlayerOverlayVisible = false,
            directAutoPlayMessage = null,
            directAutoPlayProgress = null
        )
    }
}
/**
 * Fetch subtitles in preferred language for external player.
 * Shows "Loading subtitles..." on overlay during fetch.
 * Returns null on failure (player launches without subtitles).
 */
internal suspend fun StreamScreenViewModel.fetchSubtitlesForExternalPlayer(
    metadata: com.nuvio.tv.core.player.ExternalPlaybackMetadata,
    playbackInfo: StreamPlaybackInfo,
    settings: PlayerSettings
): List<com.nuvio.tv.core.player.SubtitleInput>? {
    val preferred = settings.subtitleStyle.preferredLanguage.trim().lowercase()
    if (preferred == "none") return null

    val preferredLanguages = listOfNotNull(
        preferred,
        settings.subtitleStyle.secondaryPreferredLanguage?.trim()?.lowercase()
            ?.takeIf { it != "none" && it.isNotBlank() }
    ).distinct()

    if (preferredLanguages.isEmpty()) return null

    val showLoadingStatus = settings.showPlayerLoadingStatus
    updateUiStateIfChanged {
        it.copy(
            directAutoPlayMessage = if (showLoadingStatus) {
                context.getString(R.string.subtitle_loading_addon)
            } else {
                null
            }
        )
    }

    return try {
        val addonSubtitles = subtitleRepository.getSubtitles(
            type = metadata.contentType,
            id = metadata.contentId,
            videoId = metadata.videoId,
            videoHash = playbackInfo.videoHash,
            videoSize = playbackInfo.videoSize,
            filename = playbackInfo.filename,
            onProgress = { completed, total, addonName ->
                val msg = if (completed == 0) {
                    context.getString(R.string.player_loading_subtitles_from, total)
                } else if (addonName != null) {
                    context.getString(R.string.player_loading_subtitles_addon, addonName, completed, total)
                } else {
                    context.getString(R.string.player_loading_subtitles_progress, completed, total)
                }
                if (showLoadingStatus) {
                    updateUiStateIfChanged { it.copy(directAutoPlayMessage = msg) }
                }
            }
        )
        val allSubtitles = (
            StreamSidecarSubtitles.forUrl(playbackUrlFor(playbackInfo).orEmpty()) + addonSubtitles
        ).distinctBy { "${it.id}|${it.url}" }

        // Filter to preferred languages only
        val filtered = allSubtitles.filter { subtitle ->
            preferredLanguages.any { lang ->
                com.nuvio.tv.ui.screens.player.PlayerSubtitleUtils.matchesLanguageCode(
                    subtitle.lang, lang
                )
            }
        }

        if (filtered.isEmpty()) {
            Log.d(TAG, "No subtitles found for preferred languages: $preferredLanguages")
            null
        } else {
            Log.d(TAG, "Found ${filtered.size} subtitles for external player, downloading to cache...")
            val inputs = filtered.map { subtitle ->
                com.nuvio.tv.core.player.SubtitleInput(
                    url = subtitle.url,
                    name = "${subtitle.getDisplayLanguage()} - ${subtitle.addonName}",
                    lang = subtitle.lang
                )
            }
            // Download subtitle files to local cache and convert to content:// URIs
            subtitleFileCache.cacheSubtitles(
                inputs,
                episode?.let { com.nuvio.tv.core.player.SubtitleEpisode(season = season, episode = it) },
            )
        }
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (e: Exception) {
        Log.w(TAG, "Failed to fetch subtitles for external player", e)
        null
    }
}
internal fun StreamScreenViewModel.buildScrobbleItem(playbackInfo: StreamPlaybackInfo): TrackingMediaReference? =
    buildScrobbleItem(
        contentId = playbackInfo.contentId,
        contentType = playbackInfo.contentType,
        videoId = playbackInfo.videoId,
        title = playbackInfo.contentName ?: playbackInfo.title,
        releaseInfo = playbackInfo.year,
        seasonNumber = playbackInfo.season,
        episodeNumber = playbackInfo.episode,
        episodeTitle = playbackInfo.episodeTitle
    )
/**
 * Builds the tracking item from the screen's own metadata, without touching the stream loader.
 *
 * The selected source does not change the item: the player already resolved the same fields
 * from the saved state when it built its own scrobble. The question only needs that item, so it
 * must not call `getStreamForPlayback`, which cancels the current stream and badge loads.
 */
internal fun StreamScreenViewModel.buildCurrentMediaScrobbleItem(): TrackingMediaReference? =
    buildScrobbleItem(
        contentId = contentId ?: videoId.substringBefore(":"),
        contentType = contentType,
        videoId = videoId,
        title = contentName ?: title,
        releaseInfo = year,
        seasonNumber = season,
        episodeNumber = episode,
        episodeTitle = episodeName
    )
/**
 * The single item builder shared by the pre-play question and the player paths, so the two
 * cannot disagree about the series, episode, or external ids the grant is keyed by.
 */
internal fun StreamScreenViewModel.buildScrobbleItem(
    contentId: String?,
    contentType: String?,
    videoId: String?,
    title: String?,
    releaseInfo: String?,
    seasonNumber: Int?,
    episodeNumber: Int?,
    episodeTitle: String?
): TrackingMediaReference? {
    val rawContentId = contentId ?: return null
    val reference = buildTrackingMediaReference(
        contentType = contentType ?: "movie",
        parentMetaId = rawContentId,
        videoId = videoId,
        title = title,
        releaseInfo = releaseInfo,
        seasonNumber = seasonNumber,
        episodeNumber = episodeNumber,
        episodeTitle = episodeTitle
    )
    return reference.takeIf { media ->
        media.hasResolvableIdentity &&
            (media.kind == TrackingMediaKind.MOVIE ||
                media.kind == TrackingMediaKind.ANIME ||
                media.episode != null)
    }
}
