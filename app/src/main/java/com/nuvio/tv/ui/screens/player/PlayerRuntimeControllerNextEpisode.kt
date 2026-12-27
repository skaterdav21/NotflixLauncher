package com.nuvio.tv.ui.screens.player

import kotlinx.coroutines.cancelAndJoin
import android.util.Log
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.core.player.StreamAutoPlaySelector
import com.nuvio.tv.data.local.PlayerSettings
import com.nuvio.tv.data.local.StreamAutoPlayMode
import com.nuvio.tv.data.local.StreamAutoPlaySource
import com.nuvio.tv.domain.model.AddonStreams
import com.nuvio.tv.domain.model.flattenInSearchOrder
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.scraperIdFromPluginBingeGroup
import com.nuvio.tv.domain.model.Video
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Hard ceiling for next-episode stream search to prevent hanging forever. */
private const val NEXT_EPISODE_HARD_TIMEOUT_MS = 120_000L
// Notflix: seconds the "Next episode" button fills before the next episode starts (Netflix-like).
private const val NEXT_EPISODE_COUNTDOWN_SECONDS = 5
private const val CLOUD_LIBRARY_AUTO_NEXT_TIMEOUT_MS = 65_000L

/**
 * Starts fetching addon streams for the next episode in the background.
 * Results are stored in [StreamSearchSessionCache] so that the subsequent
 * [playNextEpisode] call hits the cache and plays instantly.
 */
internal fun PlayerRuntimeController.preloadNextEpisodeSources() {
    if (nextEpisodePreloadTriggered) return
    val nextVideo = nextEpisodeVideo ?: return
    val type = contentType ?: return
    val nextInfo = _uiState.value.nextEpisode ?: return
    if (!nextInfo.hasAired) return

    nextEpisodePreloadTriggered = true
    nextEpisodePreloadJob?.cancel()
    nextEpisodePreloadJob = scope.launch {
        Log.d(PlayerRuntimeController.TAG, "Preloading sources for next episode: S${nextVideo.season}E${nextVideo.episode}")
        // The plugin-only modes continue a plugin series. After an addon stream they would
        // narrow the search and keep it from being reused by the episode picker.
        val continuingPlugin = scraperIdFromPluginBingeGroup(currentStreamBingeGroup) != null
        streamRepository.getStreamsFromAllAddons(
            type = type,
            videoId = nextVideo.id,
            season = nextVideo.season,
            episode = nextVideo.episode,
            priorityBingeGroup = currentStreamBingeGroup,
            preferredPluginOnly = continuingPlugin,
            continuePluginOnly = continuingPlugin,
            contentId = contentId
        ).collect { /* results cached by StreamSearchSessionCache */ }
    }
}

internal fun PlayerRuntimeController.cancelNextEpisodePreload() {
    nextEpisodePreloadJob?.cancel()
    nextEpisodePreloadJob = null
    nextEpisodePreloadTriggered = false
}

internal fun PlayerRuntimeController.playNextEpisode(userInitiated: Boolean = false) {
    if (!userInitiated && _uiState.value.sleepTimerEndOfEpisode) {
        cancelSleepTimer()
        if (isUsingMpvEngine()) {
            mpvView?.setPaused(true)
        } else {
            _exoPlayer?.let { p ->
                runCatching {
                    p.playWhenReady = false
                    p.pause()
                }
            }
        }
        _uiState.update { it.copy(showControls = true) }
        return
    }
    if (isPartyControlLocked) {
        if (userInitiated) partyBlocksControl()
        return
    }
    if (_uiState.value.nextEpisode?.mixName != null) {
        playMixNext(pressed = userInitiated)
        return
    }
    val nextVideo = nextEpisodeVideo ?: return
    val type = contentType ?: return
    val wasPreloaded = nextEpisodePreloadTriggered
    nextEpisodePreloadTriggered = false

    val state = _uiState.value
    val nextInfo = state.nextEpisode ?: return
    if (!nextInfo.hasAired) {
        return
    }
    val activeAutoPlay = state.postPlayMode as? PostPlayMode.AutoPlay
    if (userInitiated && activeAutoPlay != null &&
        (activeAutoPlay.searching || activeAutoPlay.countdownSec != null)
    ) {
        nextEpisodeCountdownSkipSignal?.complete(Unit)
        return
    }
    if (activeAutoPlay != null &&
        (activeAutoPlay.searching || activeAutoPlay.countdownSec != null)
    ) {
        return
    }

    if (type.equals("cloud", ignoreCase = true)) {
        playNextCloudLibraryFile(nextVideo = nextVideo, userInitiated = userInitiated)
        return
    }

    val episodeForMode = state.nextEpisode ?: nextInfo
    _uiState.update {
        it.copy(
            postPlayMode = PostPlayMode.AutoPlay(
                nextEpisode = episodeForMode,
                searching = true,
            ),
            playbackEnded = false,
        )
    }

    val skipSignal = CompletableDeferred<Unit>()
    nextEpisodeCountdownSkipSignal = skipSignal
    nextEpisodeAutoPlayJob?.cancel()
    nextEpisodeAutoPlayJob = scope.launch {
        try {
            streamRepository.setLocalPluginSearchPaused(false)
            val playerSettings = if (hasObservedPlayerSettings) {
                currentPlayerSettingsForReport
            } else {
                playerSettingsDataStore.playerSettings.first()
            }
            // An empty Priority list behaves exactly like Manual.
            val configuredMode = if (
                playerSettings.streamAutoPlayMode == StreamAutoPlayMode.PRIORITY_LIST &&
                playerSettings.streamAutoPlayPriorityList.isEmpty()
            ) {
                StreamAutoPlayMode.MANUAL
            } else {
                playerSettings.streamAutoPlayMode
            }
            val shouldAutoSelectInManualMode =
                configuredMode == StreamAutoPlayMode.MANUAL &&
                    (
                        playerSettings.streamAutoPlayNextEpisodeEnabled ||
                            playerSettings.streamAutoPlayPreferBingeGroupForNextEpisode
                        )
            val bingeGroupOnlyManualMode =
                shouldAutoSelectInManualMode &&
                    (!playerSettings.streamAutoPlayNextEpisodeEnabled ||
                        !playerSettings.streamAutoPlayNextEpisodeFallbackEnabled) &&
                    playerSettings.streamAutoPlayPreferBingeGroupForNextEpisode
            if (configuredMode == StreamAutoPlayMode.MANUAL && !shouldAutoSelectInManualMode) {
                _uiState.update {
                    it.copy(
                        postPlayMode = null,
                        postPlayDismissedForCurrentEpisode = true,
                    )
                }
                // Keep what was preloaded instead of searching the addons a second time.
                showEpisodeStreamPicker(video = nextVideo, forceRefresh = !wasPreloaded)
                return@launch
            }

            val installedAddons = streamAddonsFor(nextVideo.id)
            val installedAddonOrder = installedAddons.map { it.displayName }
            val sourceOrder = streamSourceOrder(installedAddons)
            val preferredServerNames = serverStreams.preferredSourceNames(type, nextVideo.id)
            val effectiveMode = if (shouldAutoSelectInManualMode) {
                StreamAutoPlayMode.FIRST_STREAM
            } else {
                configuredMode
            }
            val effectiveSource = if (shouldAutoSelectInManualMode) {
                StreamAutoPlaySource.ALL_SOURCES
            } else {
                playerSettings.streamAutoPlaySource
            }
            val effectiveSelectedAddons = if (shouldAutoSelectInManualMode) {
                emptySet()
            } else {
                playerSettings.streamAutoPlaySelectedAddons
            }
            val effectiveSelectedPlugins = if (shouldAutoSelectInManualMode) {
                emptySet()
            } else {
                playerSettings.streamAutoPlaySelectedPlugins
            }
            val effectiveRegex = if (shouldAutoSelectInManualMode) {
                ""
            } else {
                playerSettings.streamAutoPlayRegex
            }
            val strictPriority = effectiveMode == StreamAutoPlayMode.PRIORITY_LIST
            // The addon of the episode that is ending gets the first chance to supply the next one.
            val watchedAddonName = currentAddonName?.takeIf {
                it.isNotBlank() && playerSettings.streamAutoPlayPreferBingeGroupForNextEpisode
            }
            val watchedIsAddon = watchedAddonName in installedAddonOrder
            val watchedPassesFilters = if (watchedIsAddon) {
                effectiveSource != StreamAutoPlaySource.ENABLED_PLUGINS_ONLY &&
                    (effectiveSelectedAddons.isEmpty() || watchedAddonName in effectiveSelectedAddons)
            } else {
                effectiveSource != StreamAutoPlaySource.INSTALLED_ADDONS_ONLY &&
                    (effectiveSelectedPlugins.isEmpty() || watchedAddonName in effectiveSelectedPlugins)
            }
            // Binge group matches ignore the source filters, so they are worth waiting for too.
            var holdForWatchedAddon = !strictPriority && watchedAddonName != null &&
                watchedAddonName in sourceOrder &&
                playerSettings.streamAutoPlayTimeoutSeconds != 0 &&
                (watchedPassesFilters || currentStreamBingeGroup != null)

            fun watchedAddonOnly(data: List<AddonStreams>): List<AddonStreams> =
                if (watchedAddonName == null) {
                    emptyList()
                } else {
                    data.filter { StreamAutoPlaySelector.isFromAddon(it, watchedAddonName) }
                }

            var selectedStream: Stream? = null
            var lastSuccessData: List<AddonStreams>? = null
            var autoSelectTriggered = false
            var timeoutElapsed = false
            var lastError: NetworkResult.Error? = null
            // Completed as soon as a stream is selected or the addon search
            // finishes, so the waiting code below resumes without polling.
            val searchSettled = CompletableDeferred<Unit>()

            val priorityRules = playerSettings.streamAutoPlayPriorityList
            var checkedPriorityRules = 0

            suspend fun trySelectStream(
                data: List<AddonStreams>,
                rules: List<com.nuvio.tv.data.local.StreamAutoPlayPriorityRule> = priorityRules
            ): Stream? {
                val bingeGroup = currentStreamBingeGroup
                return withContext(Dispatchers.Default) {
                    val orderedStreams = StreamAutoPlaySelector.orderAddonStreams(
                        data.withoutAddonsWhenContinuingPlugin(bingeGroup),
                        sourceOrder,
                        preferredServerNames,
                        watchedAddonName.takeUnless { strictPriority }
                    )
                    val allStreams = orderedStreams.flattenInSearchOrder()
                    StreamAutoPlaySelector.selectAutoPlayStream(
                        streams = allStreams,
                        mode = effectiveMode,
                        regexPattern = effectiveRegex,
                        source = effectiveSource,
                        installedAddonNames = installedAddonOrder.toSet(),
                        selectedAddons = effectiveSelectedAddons,
                        selectedPlugins = effectiveSelectedPlugins,
                        preferredBingeGroup = if (!strictPriority && playerSettings.streamAutoPlayPreferBingeGroupForNextEpisode) {
                            bingeGroup
                        } else {
                            null
                        },
                        preferBingeGroupInSelection = !strictPriority && playerSettings.streamAutoPlayPreferBingeGroupForNextEpisode,
                        bingeGroupOnly = bingeGroupOnlyManualMode,
                        qualityRules = playerSettings.streamQualityRules,
                        lowQualityGroups = playerSettings.streamLowQualityGroups,
                        priorityList = rules,
                        carryPriorityAudioLanguage = true
                    )
                }
            }

            fun tryBingeGroupOnly(data: List<AddonStreams>): Stream? {
                if (strictPriority || currentStreamBingeGroup == null || !playerSettings.streamAutoPlayPreferBingeGroupForNextEpisode) return null
                val orderedStreams = StreamAutoPlaySelector.orderAddonStreams(
                    data.withoutAddonsWhenContinuingPlugin(currentStreamBingeGroup),
                    sourceOrder,
                    preferredServerNames,
                    watchedAddonName
                )
                val allStreams = orderedStreams.flattenInSearchOrder()
                // Early: binge group + filename match (most precise)
                val nextFilename = com.nuvio.tv.core.player.FilenameEpisodeMatcher.buildNextFilename(
                    filename = currentFilename.orEmpty(),
                    currentSeason = _uiState.value.currentSeason,
                    currentEpisode = _uiState.value.currentEpisode ?: 0,
                    nextSeason = nextVideo.season,
                    nextEpisode = nextVideo.episode ?: 0
                ) ?: currentFilename?.takeIf { it.isNotBlank() }
                if (nextFilename != null) {
                    val bingeAndFilename = StreamAutoPlaySelector.selectEarlyBingeGroupMatch(
                        allStreams.filter { stream ->
                            !stream.isExternal() &&
                                com.nuvio.tv.core.player.FilenameEpisodeMatcher.matches(
                                    stream.behaviorHints?.filename, nextFilename
                                )
                        },
                        currentStreamBingeGroup.orEmpty()
                    )
                    if (bingeAndFilename != null) return bingeAndFilename
                }
                // Early fallback: binge group alone
                return StreamAutoPlaySelector.selectAutoPlayStream(
                    streams = allStreams,
                    mode = effectiveMode,
                    regexPattern = effectiveRegex,
                    source = effectiveSource,
                    installedAddonNames = installedAddonOrder.toSet(),
                    selectedAddons = effectiveSelectedAddons,
                    selectedPlugins = effectiveSelectedPlugins,
                    preferredBingeGroup = currentStreamBingeGroup,
                    preferBingeGroupInSelection = true,
                    bingeGroupOnly = true,
                    priorityList = playerSettings.streamAutoPlayPriorityList,
                    qualityRules = playerSettings.streamQualityRules,
                    lowQualityGroups = playerSettings.streamLowQualityGroups
                )
            }

            fun tryFilenameOnly(data: List<AddonStreams>): Stream? {
                if (strictPriority) return null
                val nextFilename = com.nuvio.tv.core.player.FilenameEpisodeMatcher.buildNextFilename(
                    filename = currentFilename.orEmpty(),
                    currentSeason = _uiState.value.currentSeason,
                    currentEpisode = _uiState.value.currentEpisode ?: 0,
                    nextSeason = nextVideo.season,
                    nextEpisode = nextVideo.episode ?: 0
                ) ?: currentFilename?.takeIf { it.isNotBlank() }
                    ?: return null
                val orderedStreams = StreamAutoPlaySelector.orderAddonStreams(
                    data.withoutAddonsWhenContinuingPlugin(currentStreamBingeGroup),
                    sourceOrder,
                    preferredServerNames,
                    watchedAddonName
                )
                return orderedStreams.flattenInSearchOrder().firstOrNull { stream ->
                    !stream.isExternal() &&
                        com.nuvio.tv.core.player.FilenameEpisodeMatcher.matches(
                            stream.behaviorHints?.filename, nextFilename
                        )
                }
            }

            fun recordSelection(candidate: Stream) {
                if (autoSelectTriggered) return
                autoSelectTriggered = true
                selectedStream = candidate
                searchSettled.complete(Unit)
            }

            suspend fun tryWatchedAddon(data: List<AddonStreams>): Stream? {
                if (strictPriority) return null
                val watched = watchedAddonOnly(data)
                if (watched.isEmpty()) return null
                return tryFilenameOnly(watched) ?: trySelectStream(watched)
            }

            // A filename match from another addon must not beat the watched addon.
            suspend fun tryFinalSelect(data: List<AddonStreams>): Stream? =
                tryWatchedAddon(data) ?: tryFilenameOnly(data) ?: trySelectStream(data)

            suspend fun selectFromResults() {
                if (autoSelectTriggered) return
                lastSuccessData?.let { data -> tryFinalSelect(data)?.let { recordSelection(it) } }
            }

            val timeoutSeconds = playerSettings.streamAutoPlayTimeoutSeconds

            val continuingPlugin = scraperIdFromPluginBingeGroup(currentStreamBingeGroup) != null
            val innerJob = launch {
                com.nuvio.tv.livetv.ondemand.OnDemandStreams.withOnDemand(
                    // Your provider's next episode (📡 On Demand) is a candidate too.
                    context = context,
                    source = streamRepository.getStreamsFromAllAddons(
                        type = type,
                        videoId = nextVideo.id,
                        season = nextVideo.season,
                        episode = nextVideo.episode,
                        priorityBingeGroup = currentStreamBingeGroup,
                        preferredPluginOnly = continuingPlugin,
                        continuePluginOnly = continuingPlugin,
                        contentId = contentId
                    ),
                    type = type,
                    videoId = nextVideo.id,
                    season = nextVideo.season,
                    episode = nextVideo.episode,
                    title = navigationArgs.contentName ?: navigationArgs.title,
                    year = navigationArgs.year
                ).collect { result ->
                    when (result) {
                        is NetworkResult.Success -> {
                            lastSuccessData = result.data
                            if (watchedAddonOnly(result.data).isNotEmpty()) {
                                holdForWatchedAddon = false
                            }
                            if (!autoSelectTriggered && !holdForWatchedAddon) {
                                val candidate = when {
                                    timeoutElapsed -> tryWatchedAddon(result.data) ?: trySelectStream(result.data)
                                    strictPriority -> {
                                        val rules = StreamAutoPlaySelector.settledPriorityRules(
                                            priorityRules, result.completedSources, installedAddonOrder
                                        )
                                        if (rules.size > checkedPriorityRules) {
                                            checkedPriorityRules = rules.size
                                            trySelectStream(result.data, rules)
                                        } else null
                                    }
                                    playerSettings.streamAutoPlayPreferBingeGroupForNextEpisode ->
                                        tryBingeGroupOnly(result.data)
                                    else -> null
                                }
                                if (candidate != null) recordSelection(candidate)
                            }
                        }
                        is NetworkResult.Error -> lastError = result
                        NetworkResult.Loading -> Unit
                    }
                }
                // Every addon has responded: take whatever matched, then settle so
                // the waiting code below resumes even if nothing was selected.
                holdForWatchedAddon = false
                if (!autoSelectTriggered) {
                    lastSuccessData?.let { data ->
                        (tryWatchedAddon(data) ?: trySelectStream(data))?.let { recordSelection(it) }
                    }
                }
                searchSettled.complete(Unit)
            }

            val timeoutMs = timeoutSeconds * 1_000L
            if (strictPriority) {
                val wait = com.nuvio.tv.core.player.StreamAutoPlayPolicy.priorityTimeoutMs(timeoutSeconds)
                withTimeoutOrNull(wait) { searchSettled.await() }
                innerJob.cancelAndJoin()
                if (!autoSelectTriggered) {
                    lastSuccessData?.let { data -> trySelectStream(data)?.let { recordSelection(it) } }
                }
            } else if (PlayerSettings.isBoundedTimeout(timeoutSeconds)) {
                // Wait for the timeout, resuming as soon as a stream is settled.
                withTimeoutOrNull(timeoutMs) { searchSettled.await() }
                timeoutElapsed = true
                holdForWatchedAddon = false
                // Filename match before full select — same release, any binge group.
                selectFromResults()
                if (!autoSelectTriggered && lastSuccessData == null) {
                    withTimeoutOrNull(timeoutMs) { searchSettled.await() }
                    selectFromResults()
                }
                innerJob.cancel()
            } else if (timeoutSeconds == 0) {
                timeoutElapsed = true
                selectFromResults()
                if (!autoSelectTriggered) {
                    withTimeoutOrNull(NEXT_EPISODE_HARD_TIMEOUT_MS) { searchSettled.await() }
                    selectFromResults()
                }
                innerJob.cancel()
            } else {
                withTimeoutOrNull(NEXT_EPISODE_HARD_TIMEOUT_MS) { searchSettled.await() }
                selectFromResults()
                innerJob.cancel()
            }

            val resolveRun = selectedStream?.let { selected ->
                resolveNextEpisodeStream(
                    selected = selected,
                    nextVideo = nextVideo,
                    streams = StreamAutoPlaySelector.orderAddonStreams(
                        lastSuccessData.orEmpty(), sourceOrder, firstAddonName = watchedAddonName
                    ).flattenInSearchOrder()
                )
            }
            val streamToPlay = resolveRun?.resolved
            if (streamToPlay != null) {
                val sourceName = (streamToPlay.name?.takeIf { it.isNotBlank() } ?: streamToPlay.addonName).trim()
                if (!userInitiated && !skipSignal.isCompleted) {
                    for (remaining in NEXT_EPISODE_COUNTDOWN_SECONDS downTo 1) {
                        if (skipSignal.isCompleted) break
                        _uiState.update { current ->
                            val episodeForMode = current.nextEpisode ?: nextInfo
                            current.copy(
                                postPlayMode = PostPlayMode.AutoPlay(
                                    nextEpisode = episodeForMode,
                                    searching = false,
                                    sourceName = sourceName,
                                    countdownSec = remaining,
                                ),
                            )
                        }
                        val skipped = withTimeoutOrNull(1000) { skipSignal.await() }
                        if (skipped != null) break
                    }
                }
                _uiState.update {
                    it.copy(
                        postPlayMode = null,
                        postPlayDismissedForCurrentEpisode = true,
                        playbackEnded = false,
                    )
                }
                switchToEpisodeStream(
                    stream = streamToPlay,
                    forcedTargetVideo = nextVideo,
                    isAutoPlay = !userInitiated,
                    fallbackStreams = StreamAutoPlaySelector.orderAddonStreams(
                        lastSuccessData.orEmpty(), sourceOrder, firstAddonName = watchedAddonName
                    ).flattenInSearchOrder(),
                    // Auto source selection picked it whether or not the user asked for the episode.
                    autoSelection = SourceFallbackHandoff.TriedSources(
                        keys = resolveRun.triedKeys,
                        attempts = resolveRun.attempts
                    )
                )
            } else {
                _uiState.update {
                    it.copy(
                        postPlayMode = null,
                        postPlayDismissedForCurrentEpisode = true,
                    )
                }
                showEpisodeStreamPicker(
                    video = nextVideo,
                    forceRefresh = lastError != null || selectedStream != null
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _uiState.update {
                it.copy(
                    postPlayMode = null,
                    postPlayDismissedForCurrentEpisode = true,
                )
            }
            showEpisodeStreamPicker(video = nextVideo, forceRefresh = false)
        }
    }
}

/**
 * Resolves the stream auto-play picked for the next episode.
 *
 * When its debrid result cannot be played and falling back to the next matching source is on, the
 * next stream the selection would pick from [streams] is resolved instead, up to the configured
 * number of further sources, the way the stream screen falls back. Only when none resolves does the
 * episode's source list open. The run says which sources were tried, so the fallback in the player
 * goes on from them if the stream that resolved fails to start.
 */
private suspend fun PlayerRuntimeController.resolveNextEpisodeStream(
    selected: Stream,
    nextVideo: Video,
    streams: List<Stream>
): AutoPlayFallbackRun<Stream, Unit> {
    val settings = playerSettingsDataStore.playerSettings.first()
    if (!settings.streamAutoPlayFallbackActive) {
        return AutoPlayFallbackRun(
            resolved = if (selected.isUsenet()) selected
                else resolveDirectDebridStreamIfNeeded(selected, nextVideo.season, nextVideo.episode),
            failure = null,
            triedKeys = setOf(selected.sourceFallbackKey()),
            attempts = 0
        )
    }
    val installedAddonNames = streamAddonsFor(nextVideo.id).map { addon -> addon.displayName }.toSet()
    return resolveWithSourceFallback<Stream, Unit>(
        first = selected,
        maxSources = settings.streamAutoPlayFallbackMaxSources,
        resolve = { candidate ->
            // A Usenet stream is opened by the engine when it is switched to, not resolved here.
            (if (candidate.isUsenet()) candidate
                else resolveDirectDebridStreamIfNeeded(candidate, nextVideo.season, nextVideo.episode))
                ?.let { resolved -> AutoPlayResolveAttempt.Resolved(resolved) }
                ?: AutoPlayResolveAttempt.Failed(Unit)
        },
        nextCandidate = { failed, triedKeys ->
            nextSourceFallbackCandidate(
                streams = streams,
                settings = settings,
                installedAddonNames = installedAddonNames,
                triedKeys = triedKeys,
                failedAddonName = failed.addonName,
                failedInfoHash = failed.getEffectiveInfoHash()
            )?.also { next ->
                Log.i(
                    PlayerRuntimeController.TAG,
                    "Next episode source from ${failed.addonName} could not be resolved, " +
                        "falling back to ${next.name ?: next.addonName} from ${next.addonName}"
                )
            }
        }
    )
}

private fun PlayerRuntimeController.playNextCloudLibraryFile(
    nextVideo: Video,
    userInitiated: Boolean
) {
    val playbackContext = cloudPlaybackContext ?: return
    val nextFile = playbackContext.nextFile ?: return
    val nextInfo = _uiState.value.nextEpisode ?: return
    _uiState.update {
        it.copy(postPlayMode = PostPlayMode.AutoPlay(nextEpisode = nextInfo, searching = true))
    }

    val skipSignal = CompletableDeferred<Unit>()
    nextEpisodeCountdownSkipSignal = skipSignal
    nextEpisodeAutoPlayJob?.cancel()
    nextEpisodeAutoPlayJob = scope.launch {
        try {
            when (val result = withTimeoutOrNull(CLOUD_LIBRARY_AUTO_NEXT_TIMEOUT_MS) {
                cloudLibraryRepository.resolvePlayback(playbackContext.item, nextFile)
            }) {
                is com.nuvio.tv.core.cloud.CloudLibraryPlaybackResult.Success -> {
                    val filename = result.filename ?: nextFile.name
                    val stream = Stream(
                        name = playbackContext.item.providerName,
                        title = filename,
                        description = playbackContext.item.name,
                        url = result.url,
                        ytId = null,
                        infoHash = null,
                        fileIdx = null,
                        externalUrl = null,
                        behaviorHints = com.nuvio.tv.domain.model.StreamBehaviorHints(
                            notWebReady = null,
                            bingeGroup = null,
                            countryWhitelist = null,
                            proxyHeaders = null,
                            videoSize = result.videoSizeBytes ?: nextFile.sizeBytes,
                            filename = filename
                        ),
                        addonName = playbackContext.item.providerName,
                        addonLogo = null
                    )
                    val advancedContext = playbackContext.advanceTo(nextFile)
                    cloudSessionToken?.let { cloudPlaybackSessionStore.update(it, advancedContext) }
                    cloudPlaybackContext = advancedContext
                    _uiState.update { it.copy(title = filename) }
                    switchToEpisodeStream(
                        stream = stream,
                        forcedTargetVideo = nextVideo,
                        isAutoPlay = !userInitiated
                    )
                }
                else -> {
                    _uiState.update {
                        it.copy(
                            postPlayMode = null,
                            postPlayDismissedForCurrentEpisode = true,
                            error = context.getString(com.nuvio.tv.R.string.cloud_library_play_failed)
                        )
                    }
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            _uiState.update {
                it.copy(
                    postPlayMode = null,
                    postPlayDismissedForCurrentEpisode = true,
                    error = context.getString(com.nuvio.tv.R.string.cloud_library_play_failed)
                )
            }
        }
    }
}

private fun List<AddonStreams>.withoutAddonsWhenContinuingPlugin(bingeGroup: String?): List<AddonStreams> {
    if (scraperIdFromPluginBingeGroup(bingeGroup) == null) return this
    return mapNotNull { group ->
        val streams = group.streams.filter { stream ->
            scraperIdFromPluginBingeGroup(stream.behaviorHints?.bingeGroup) != null
        }
        if (streams.isEmpty()) null else group.copy(streams = streams)
    }
}
