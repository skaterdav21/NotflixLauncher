package com.nuvio.tv.ui.screens.stream

import android.util.Log
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.R
import com.nuvio.tv.core.debrid.DirectDebridResolveResult
import com.nuvio.tv.core.util.plainMessage
import com.nuvio.tv.data.mediaserver.ServerPlaybackTarget
import com.nuvio.tv.data.mediaserver.serverPlaybackMessageRes
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.livetv.ui.plainError
import com.nuvio.tv.ui.screens.player.AutoPlayResolveAttempt
import com.nuvio.tv.ui.screens.player.SourceFallbackHandoff
import com.nuvio.tv.ui.screens.player.StreamSidecarSubtitles
import com.nuvio.tv.ui.screens.player.nextSourceFallbackCandidate
import com.nuvio.tv.ui.screens.player.resolveWithSourceFallback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

suspend fun StreamScreenViewModel.resolveStreamForPlayback(
    stream: Stream,
    saveLastLink: Boolean = true,
    progressPercent: Double = 0.0
): StreamPlaybackInfo? {
    usenetPlayerLaunchJob?.cancel()
    usenetPlayerLaunchJob = null
    abandonPendingUsenetPlayback()
    com.nuvio.tv.core.player.PlaybackLinkCheck.armKeys(
        com.nuvio.tv.data.local.BadStreamLinks.identityKeys(stream),
        runtime
    )
    // The question is part of choosing a source, not of resolving it. Ask for every source
    // that will play in Nuvio, before the resolver can put a loading overlay on screen.
    if (!stream.isExternal()) {
        preparePlaybackForStream(progressPercent)
    }
    if (!stream.isUsenet()) {
        // Normal HTTP/debrid/torrent selections never enter the Usenet fallback queue.
        streamResolutionJob?.cancel()
        streamResolutionJob = null
        return resolveForPlayback(stream, saveLastLink) { failure ->
            showDirectDebridPlaybackError(failure.message, failure.refreshStreams)
        }
    }
    val selectionJob = kotlinx.coroutines.currentCoroutineContext()[Job]
    if (streamResolutionJob !== selectionJob) streamResolutionJob?.cancel()
    streamResolutionJob = selectionJob
    val session = com.nuvio.tv.core.player.StreamFallbackSession(
        stream, _uiState.value.filteredStreams.ifEmpty { _uiState.value.allStreams },
        maxAttempts = com.nuvio.tv.core.usenet.UsenetSettings.read(context).fallbackMaxAttempts,
        isEnabled = { com.nuvio.tv.core.usenet.UsenetSettings.read(context).fallbackEnabled },
        isUnplayable = { com.nuvio.tv.core.usenet.UnplayableReleases.get(context).contains(it) },
        messages = com.nuvio.tv.core.player.streamFallbackMessages(context)
    )
    var candidate: Stream? = stream
    var pendingResolutionError: String? = null
    try {
        while (candidate != null) {
            val selectedCandidate = candidate
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (session.attempts > 0) {
                updateUiStateIfChanged {
                    it.copy(
                        showDirectAutoPlayOverlay = true,
                        directAutoPlayMessage = com.nuvio.tv.core.player.nextStreamMessage(
                            context, session.attempts, session.lastFailureReason
                        ),
                        playbackErrorMessage = null
                    )
                }
            }
            val result = try {
                session.prepareCandidate(selectedCandidate) {
                    resolveForPlayback(
                        selectedCandidate, saveLastLink, session.attempts, session.lastFailureReason,
                        onUsenetFailure = { pendingResolutionError = it }
                    ) { failure -> showDirectDebridPlaybackError(failure.message, failure.refreshStreams) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                pendingResolutionError = error.message
                null
            }
            if (result != null) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                if (session.attempts > 0 && !session.enabled) break
                session.resolved(selectedCandidate.copy(url = result.url, nzbUrl = null, servers = null))
                com.nuvio.tv.core.player.StreamFallbackHandoff.put(
                    streamCacheKey, playbackProfileId, playbackUrlFor(result), session
                )
                // Auto-play keeps its cover until the player opens: the list must not flash
                // while the link is saved.
                releaseResolveOverlay()
                return result
            }
            candidate = session.next()
        }
    } finally {
        if (streamResolutionJob === selectionJob) streamResolutionJob = null
    }
    showDirectDebridPlaybackError(
        plainMessage(
            context, session.failureMessage ?: pendingResolutionError, context.getString(R.string.player_stream_fallback_exhausted)
        ),
        refreshStreams = false
    )
    return null
}
/**
 * Resolves [stream] for playback. A debrid result that cannot be played goes to [onDebridFailure]
 * instead of being shown, so the auto-play fallback can try another source before showing it.
 * A Usenet stream is opened by the engine; its failure goes to [onUsenetFailure] and is thrown.
 */
internal suspend fun StreamScreenViewModel.resolveForPlayback(
    stream: Stream,
    saveLastLink: Boolean,
    fallbackAttempt: Int = 0,
    fallbackReason: String? = null,
    onUsenetFailure: (String) -> Unit = {},
    onDebridFailure: (DebridResolveFailure) -> Unit
): StreamPlaybackInfo? {
    usenetSelectionStarted = true
    if (!stream.isUsenet()) com.nuvio.tv.core.usenet.UsenetSidecar.peek()?.cancelPrefetch(usenetPrefetchOwner)
    if (stream.isUsenet()) {
        val showLoadingStatus = playerSettingsDataStore.playerSettings.first().showPlayerLoadingStatus
        updateUiStateIfChanged {
            it.copy(
                showDirectAutoPlayOverlay = true,
                directAutoPlayMessage = when {
                    fallbackAttempt > 0 -> com.nuvio.tv.core.player.nextStreamMessage(context, fallbackAttempt, fallbackReason)
                    showLoadingStatus -> context.getString(R.string.usenet_opening)
                    else -> null
                },
                playbackErrorMessage = null
            )
        }
        return try {
            val resolved = com.nuvio.tv.core.usenet.UsenetSidecar.get(context).resolve(stream, season, episode, playbackProfileId)
            pendingUsenetPlayback.replace(requireNotNull(resolved.url))
            releaseResolveOverlay()
            // The session link ends with its session: the release itself is kept for reuse.
            getStreamForPlayback(resolved, saveLastLink = false).also { if (saveLastLink) saveUsenetLastLink(stream) }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (e: Exception) {
            usenetSelectionStarted = false
            onUsenetFailure(plainError(context, e, context.getString(R.string.usenet_failed)))
            throw e
        }
    }
    stream.serverTarget?.let { target -> return prepareServerStream(stream, target) }
    if (stream.youTubeIdToResolve() != null) {
        return resolveYouTubeStreamForPlayback(stream)
    }
    if (!directDebridResolver.shouldResolveToPlayableStream(stream)) {
        Log.d(TAG, "resolveStreamForPlayback: no debrid resolve needed, using direct URL")
        return getStreamForPlayback(stream, saveLastLink)
    }

    Log.d(TAG, "resolveStreamForPlayback: starting debrid resolve for stream=${stream.name} addon=${stream.addonName}")
    val resolveStartMs = System.currentTimeMillis()

    val showLoadingStatus = playerSettingsDataStore.playerSettings.first().showPlayerLoadingStatus
    updateUiStateIfChanged {
        it.copy(
            showDirectAutoPlayOverlay = true,
            directAutoPlayMessage = if (showLoadingStatus) {
                context.getString(R.string.debrid_resolving_stream)
            } else {
                null
            },
            playbackErrorMessage = null
        )
    }

    val basePlaybackInfo = getStreamForPlayback(stream)
    val result = directDebridResolver.resolve(stream, season, episode)
    val resolveMs = System.currentTimeMillis() - resolveStartMs
    Log.d(TAG, "resolveStreamForPlayback: debrid resolve completed in ${resolveMs}ms result=${result::class.simpleName}")

    return when (result) {
        is DirectDebridResolveResult.Success -> {
            releaseResolveOverlay()
            cancelStreamsLoad()
            val resolved = basePlaybackInfo.copy(
                url = result.url,
                isExternal = false,
                isTorrent = false,
                headers = null,
                filename = result.filename ?: basePlaybackInfo.filename,
                videoSize = result.videoSize ?: basePlaybackInfo.videoSize
            )
            StreamSidecarSubtitles.set(result.url, stream.subtitles)
            // Save resolved URL to cache for reuse last link
            if (!result.url.isNullOrBlank()) {
                pendingCacheSaveJob = viewModelScope.launch {
                    streamLinkCacheDataStore.save(
                        contentKey = streamCacheKey,
                        url = result.url,
                        streamName = resolved.streamName,
                        headers = null,
                        filename = resolved.filename,
                        videoHash = resolved.videoHash,
                        videoSize = resolved.videoSize,
                        infoHash = resolved.infoHash,
                        fileIdx = resolved.fileIdx,
                        bingeGroup = resolved.bingeGroup,
                        contentLanguage = contentLanguage,
                        year = year,
                        addonName = resolved.addonName,
                        addonLogo = resolved.addonLogo,
                        streamDescription = resolved.streamDescription
                    )
                }
            }
            resolved
        }
        DirectDebridResolveResult.MissingApiKey -> {
            onDebridFailure(DebridResolveFailure(context.getString(R.string.debrid_missing_api_key), refreshStreams = false))
            null
        }
        DirectDebridResolveResult.NotCached -> {
            onDebridFailure(DebridResolveFailure(context.getString(R.string.debrid_not_cached), refreshStreams = false))
            null
        }
        DirectDebridResolveResult.Stale -> {
            onDebridFailure(DebridResolveFailure(context.getString(R.string.debrid_stale_stream), refreshStreams = true))
            null
        }
        DirectDebridResolveResult.Error -> {
            onDebridFailure(DebridResolveFailure(context.getString(R.string.debrid_resolution_failed), refreshStreams = false))
            null
        }
    }
}
/**
 * Resolves the stream auto source selection picked, falling back past a debrid result that
 * cannot be played.
 *
 * An expired result, one no longer cached or a failed resolve used to end the auto-play here and
 * show the list. With falling back to the next matching source on, the next stream the selection
 * would pick is resolved instead, up to the configured number of further sources, the way the
 * player falls back when a source fails to start. Only the last failure is shown. The sources
 * tried here are handed to the player, so its own fallback skips them and the count covers both.
 */
suspend fun StreamScreenViewModel.resolveAutoPlayStreamForPlayback(stream: Stream, progressPercent: Double = 0.0): StreamPlaybackInfo? {
    val settings = playerSettingsDataStore.playerSettings.first()
    // Usenet keeps its own fallback to the next Usenet results.
    if (!settings.streamAutoPlayFallbackActive || stream.isUsenet()) {
        return resolveStreamForPlayback(stream, progressPercent = progressPercent)
    }
    if (!stream.isExternal()) {
        preparePlaybackForStream(progressPercent)
    }
    val run = resolveWithSourceFallback<StreamPlaybackInfo, DebridResolveFailure>(
        first = stream,
        maxSources = settings.streamAutoPlayFallbackMaxSources,
        resolve = { candidate ->
            var failure: DebridResolveFailure? = null
            // A Usenet source goes through the Usenet fallback, which shows its own failure.
            val playbackInfo = if (candidate.isUsenet()) {
                resolveStreamForPlayback(candidate, progressPercent = progressPercent)
            } else {
                resolveForPlayback(candidate, saveLastLink = true) { failure = it }
            }
            when {
                playbackInfo != null -> AutoPlayResolveAttempt.Resolved(playbackInfo)
                // A failure other than a debrid one was already shown where it happened.
                else -> failure?.let { AutoPlayResolveAttempt.Failed(it) } ?: AutoPlayResolveAttempt.Ended
            }
        },
        nextCandidate = { failed, triedKeys ->
            nextSourceFallbackCandidate(
                streams = _uiState.value.allStreams,
                settings = settings,
                installedAddonNames = autoPlayInstalledAddonNames,
                triedKeys = triedKeys,
                failedAddonName = failed.addonName,
                failedInfoHash = failed.getEffectiveInfoHash()
            )?.also { next ->
                Log.i(
                    TAG,
                    "Auto-selected source from ${failed.addonName} could not be resolved, " +
                        "falling back to ${next.name ?: next.addonName} from ${next.addonName}"
                )
            }
        }
    )
    val playbackInfo = run.resolved
    if (playbackInfo == null) {
        run.failure?.let { failure -> showDirectDebridPlaybackError(failure.message, failure.refreshStreams) }
        return null
    }
    // A source that needs no debrid resolve does not take down what a failed one showed.
    if (run.attempts > 0) releaseResolveOverlay()
    SourceFallbackHandoff.set(
        url = playbackUrlFor(playbackInfo),
        triedSources = SourceFallbackHandoff.TriedSources(keys = run.triedKeys, attempts = run.attempts)
    )
    return playbackInfo
}
internal suspend fun StreamScreenViewModel.prepareServerStream(stream: Stream, target: ServerPlaybackTarget): StreamPlaybackInfo? {
    val session = try {
        serverPlayback.prepare(target)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        updateUiStateIfChanged {
            it.copy(
                showDirectAutoPlayOverlay = false,
                directAutoPlayMessage = null,
                playbackErrorMessage = context.getString(error.serverPlaybackMessageRes())
            )
        }
        return null
    }
    val playbackInfo = getStreamForPlayback(stream).copy(
        url = session.url,
        headers = session.headers.takeIf { it.isNotEmpty() },
        isServerStream = true
    )
    StreamSidecarSubtitles.set(session.url, session.subtitles + stream.subtitles)
    return playbackInfo
}
internal suspend fun StreamScreenViewModel.resolveYouTubeStreamForPlayback(stream: Stream): StreamPlaybackInfo? {
    Log.d(TAG, "resolveStreamForPlayback: resolving YouTube stream=${stream.name} addon=${stream.addonName}")
    val showLoadingStatus = playerSettingsDataStore.playerSettings.first().showPlayerLoadingStatus
    updateUiStateIfChanged {
        it.copy(
            showDirectAutoPlayOverlay = true,
            directAutoPlayMessage = if (showLoadingStatus) {
                context.getString(R.string.youtube_resolving_stream)
            } else {
                null
            },
            playbackErrorMessage = null
        )
    }

    val resolved = youTubeStreamResolver.resolve(stream)
    if (resolved == null) {
        showDirectDebridPlaybackError(context.getString(R.string.youtube_resolution_failed), refreshStreams = false)
        return null
    }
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
    // The resolved URL stops working after a few hours, so it isn't kept for reusing the last link.
    return getStreamForPlayback(resolved, saveLastLink = false)
}
fun StreamScreenViewModel.onPlaybackErrorShown() {
    updateUiStateIfChanged { it.copy(playbackErrorMessage = null) }
}
/**
 * Lets a tracker ask its pre-play question while the source is still on screen. This is a read
 * only preparation; the player owns the actual start and the answer is kept for its stop.
 */
suspend fun StreamScreenViewModel.preparePlayback(playbackInfo: StreamPlaybackInfo, progressPercent: Double) {
    val item = buildScrobbleItem(playbackInfo) ?: return
    trackingScrobbleCoordinator.preparePlayback(item, progressPercent)
}
/**
 * Asks the pre-play question before a debrid resolve can put a resolving overlay on screen.
 * The source metadata is already in the screen's saved state; the resolved URL is irrelevant
 * to whether a rewatch should be offered, and building the item must not cancel stream loads.
 */
suspend fun StreamScreenViewModel.preparePlaybackForStream(progressPercent: Double) {
    val item = buildCurrentMediaScrobbleItem() ?: return
    trackingScrobbleCoordinator.preparePlayback(item, progressPercent)
}
