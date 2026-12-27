package com.nuvio.tv.ui.screens.player

import android.util.Log
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.core.player.StreamAutoPlaySelector
import com.nuvio.tv.core.util.plainMessage
import com.nuvio.tv.data.local.PlayerSettings
import com.nuvio.tv.data.local.StreamAutoPlayMode
import com.nuvio.tv.domain.model.AddonStreams
import com.nuvio.tv.domain.model.flattenInSearchOrder
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.Video
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal fun PlayerRuntimeController.showEpisodesPanel() {
    _uiState.update {
        it.copy(
            showEpisodesPanel = true,
            showControls = true,
            showAudioOverlay = false,
            showSubtitleOverlay = false,
            showSubtitleStylePanel = false,
            showSubtitleTimingDialog = false,
            showSpeedDialog = false, showZoomDialog = false,
            showMoreDialog = false
        )
    }

    val desiredSeason = currentSeason ?: _uiState.value.episodesSelectedSeason
    if (_uiState.value.episodesAll.isNotEmpty() && desiredSeason != null) {
        selectEpisodesSeason(desiredSeason)
    } else {
        loadEpisodesIfNeeded()
    }
}

internal fun PlayerRuntimeController.dismissEpisodesPanel() {
    episodeStreamsScope?.cancel()
    episodeStreamsScope = null
    episodeStreamsJob = null
    if (_uiState.value.isEpisodeAutoPlaySearching) {
        debridResolveJob?.cancel()
        debridResolveJob = null
    }
    streamRepository.setLocalPluginSearchPaused(true)
    _uiState.update {
        it.copy(
            showEpisodesPanel = false,
            showEpisodeStreams = false,
            isLoadingEpisodeStreams = false,
            isEpisodeAutoPlaySearching = false
        )
    }
    scheduleHideControls()
}

internal fun PlayerRuntimeController.selectEpisodesSeason(season: Int) {
    val all = _uiState.value.episodesAll
    if (all.isEmpty()) return

    val seasons = _uiState.value.episodesAvailableSeasons
    if (seasons.isNotEmpty() && season !in seasons) return

    val episodesForSeason = all
        .filter { (it.season ?: -1) == season }
        .sortedWith(compareBy<Video> { it.episode ?: Int.MAX_VALUE }.thenBy { it.title })

    _uiState.update {
        it.copy(
            episodesSelectedSeason = season,
            episodes = episodesForSeason
        )
    }
}

internal fun PlayerRuntimeController.loadEpisodesIfNeeded() {
    val type = contentType
    val id = contentId
    if (type.isNullOrBlank() || id.isNullOrBlank()) return
    if (type !in listOf("series", "tv")) return
    if (_uiState.value.episodesAll.isNotEmpty() || _uiState.value.isLoadingEpisodes) return

    scope.launch {
        _uiState.update { it.copy(isLoadingEpisodes = true, episodesError = null) }

        when (
            val result = metaRepository.getMetaFromAllAddons(type = type, id = id)
                .first { it !is NetworkResult.Loading }
        ) {
            is NetworkResult.Success -> {
                val allEpisodes = result.data.videos
                    .sortedWith(
                        compareBy<Video> { it.season ?: Int.MAX_VALUE }
                            .thenBy { it.episode ?: Int.MAX_VALUE }
                            .thenBy { it.title }
                    )

                applyMetaDetails(result.data)

                val seasons = allEpisodes
                    .mapNotNull { it.season }
                    .distinct()
                    .sorted()

                val preferredSeason = when {
                    currentSeason != null && seasons.contains(currentSeason) -> currentSeason
                    initialSeason != null && seasons.contains(initialSeason) -> initialSeason
                    else -> seasons.firstOrNull { it > 0 } ?: seasons.firstOrNull() ?: 1
                }

                val selectedSeason = preferredSeason ?: 1
                val episodesForSeason = allEpisodes
                    .filter { (it.season ?: -1) == selectedSeason }
                    .sortedWith(compareBy<Video> { it.episode ?: Int.MAX_VALUE }.thenBy { it.title })

                _uiState.update {
                    it.copy(
                        isLoadingEpisodes = false,
                        episodesAll = allEpisodes,
                        episodesAvailableSeasons = seasons,
                        episodesSelectedSeason = selectedSeason,
                        episodes = episodesForSeason,
                        episodesError = null
                    )
                }
            }

            is NetworkResult.Error -> {
                _uiState.update { it.copy(isLoadingEpisodes = false, episodesError = plainMessage(context, result.message)) }
            }

            NetworkResult.Loading -> {
            }
        }
    }
}

internal fun PlayerRuntimeController.loadStreamsForEpisode(video: Video) {
    loadStreamsForEpisode(video = video, forceRefresh = false, manualSelection = false)
}

internal fun PlayerRuntimeController.buildEpisodeRequestKey(type: String, video: Video): String {
    return "$type|${video.id}|${video.season ?: -1}|${video.episode ?: -1}"
}

internal fun PlayerRuntimeController.loadStreamsForEpisode(video: Video, forceRefresh: Boolean) {
    loadStreamsForEpisode(video, forceRefresh, manualSelection = true)
}

internal fun PlayerRuntimeController.loadStreamsForEpisode(
    video: Video,
    forceRefresh: Boolean,
    manualSelection: Boolean
) {
    streamRepository.setLocalPluginSearchPaused(false)
    val type = contentType
    if (type.isNullOrBlank()) {
        _uiState.update { it.copy(episodeStreamsError = context.getString(com.nuvio.tv.R.string.player_stream_error_missing_content_type)) }
        return
    }

    val requestKey = buildEpisodeRequestKey(type = type, video = video)
    episodeStreamsScope?.cancel()
    episodeStreamsScope = null
    episodeStreamsJob = null
    if (_uiState.value.isEpisodeAutoPlaySearching) {
        debridResolveJob?.cancel()
        debridResolveJob = null
    }
    _uiState.update { it.finishEpisodeAutoPlaySearch() }
    val newScope = kotlinx.coroutines.CoroutineScope(scope.coroutineContext + kotlinx.coroutines.SupervisorJob())
    episodeStreamsScope = newScope
    episodeStreamsJob = newScope.launch {
        val playerSettings = when {
            manualSelection -> null
            hasObservedPlayerSettings -> currentPlayerSettingsForReport
            else -> playerSettingsDataStore.playerSettings.first()
        }
        val autoPlaySettings = playerSettings?.takeIf { it.streamAutoPlayMode != StreamAutoPlayMode.MANUAL }
        _uiState.update { it.copy(isEpisodeAutoPlaySearching = autoPlaySettings != null) }
        val state = _uiState.value
        val hasCachedPayload = state.episodeAllStreams.isNotEmpty() || state.episodeStreamsError != null
        if (!forceRefresh && requestKey == episodeStreamsCacheRequestKey && hasCachedPayload) {
            if (autoPlaySettings != null) {
                val selectedStream = selectEpisodeAutoPlayStream(
                    video = video,
                    settings = autoPlaySettings,
                    streams = state.episodeAllStreams
                )
                if (selectedStream != null) {
                    switchToEpisodeStream(
                        stream = selectedStream,
                        forcedTargetVideo = video,
                        isAutoPlay = true,
                        autoSelection = SourceFallbackHandoff.TriedSources.None
                    )
                    return@launch
                }
            }
            _uiState.update {
                it.copy(
                    showEpisodeStreams = true,
                    isLoadingEpisodeStreams = false,
                    isEpisodeAutoPlaySearching = false,
                    episodeStreamsForVideoId = video.id,
                    episodeStreamsSeason = video.season,
                    episodeStreamsEpisode = video.episode,
                    episodeStreamsTitle = video.title
                )
            }
            return@launch
        }

        val targetChanged = requestKey != episodeStreamsCacheRequestKey
        episodeStreamsCacheRequestKey = requestKey
        val previousAddonFilter = _uiState.value.episodeSelectedAddonFilter
        _uiState.update {
            it.copy(
                showEpisodeStreams = autoPlaySettings == null,
                isLoadingEpisodeStreams = true,
                episodeStreamsError = null,
                episodeAllStreams = if (forceRefresh || targetChanged) emptyList() else it.episodeAllStreams,
                episodeSelectedAddonFilter = if (forceRefresh || targetChanged) null else it.episodeSelectedAddonFilter,
                episodeFilteredStreams = if (forceRefresh || targetChanged) emptyList() else it.episodeFilteredStreams,
                episodeAvailableAddons = if (forceRefresh || targetChanged) emptyList() else it.episodeAvailableAddons,
                episodeSourceChips = if (forceRefresh || targetChanged) emptyList() else it.episodeSourceChips,
                episodeStreamsForVideoId = video.id,
                episodeStreamsSeason = video.season,
                episodeStreamsEpisode = video.episode,
                episodeStreamsTitle = video.title
            )
        }

        val installedAddons = streamAddonsFor(video.id)
        val installedAddonOrder = installedAddons.map { it.displayName }
        val sourceOrder = streamSourceOrder(installedAddons)
        val installedAddonNames = installedAddonOrder.toSet()
        val preferredServerNames = serverStreams.preferredSourceNames(type, video.id)
        val preferWatchedAddon = (
            if (hasObservedPlayerSettings) currentPlayerSettingsForReport
            else playerSettingsDataStore.playerSettings.first()
        ).streamAutoPlayPreferBingeGroupForNextEpisode
        val firstAddonName = currentAddonName.takeIf { preferWatchedAddon && video.id == nextEpisodeVideo?.id }
        var debridPreparationLaunched = false

        // The episode list and the fallback picker search every source. Plugin-only
        // continuation stays on automatic next-episode playback and prefetch.
        updateEpisodeSourceChipsForFetchStart(
            type,
            video.id,
            installedAddons
        )

        com.nuvio.tv.livetv.ondemand.OnDemandStreams.withOnDemand(
            // Your provider's copy (📡 On Demand) here too, for source switching
            // and the next episode.
            context = context,
            source = streamRepository.getStreamsFromAllAddons(
            type = type,
            videoId = video.id,
            season = video.season,
            episode = video.episode,
            forceRefresh = forceRefresh,
            priorityBingeGroup = currentStreamBingeGroup,
            contentId = contentId
            ),
            type = type,
            videoId = video.id,
            season = video.season,
            episode = video.episode,
            title = navigationArgs.contentName ?: navigationArgs.title,
            year = navigationArgs.year
        ).collect { result ->
            when (result) {
                is NetworkResult.Success -> {
                    val addonStreams = StreamAutoPlaySelector.orderAddonStreams(
                        result.data, sourceOrder, preferredServerNames, firstAddonName
                    )
                    val allStreams = addonStreams.flattenInSearchOrder()
                    val availableAddons = addonStreams.map { it.addonName }
                    val currentFilter = _uiState.value.episodeSelectedAddonFilter?.takeIf { it in availableAddons }
                    val filteredStreams = allStreams.filterByAddon(currentFilter)
                    _uiState.update {
                        it.copy(
                            isLoadingEpisodeStreams = false,
                            episodeAllStreams = allStreams,
                            episodeFilteredStreams = filteredStreams,
                            episodeSelectedAddonFilter = currentFilter,
                            episodeAvailableAddons = availableAddons,
                            episodeSourceChips = mergeSourceChipStatuses(
                                existing = it.episodeSourceChips,
                                succeededNames = addonStreams.map { group -> group.addonName }
                            ),
                            episodeStreamsError = null
                        )
                    }
                    launchEpisodeDebridPreparationIfNeeded(
                        launched = debridPreparationLaunched,
                        streams = allStreams,
                        season = video.season,
                        episode = video.episode,
                        installedAddonNames = installedAddonNames,
                    ) { debridPreparationLaunched = true }
                    scheduleEpisodeBadgeApplication()
                }

                is NetworkResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isLoadingEpisodeStreams = false,
                            episodeStreamsError = plainMessage(context, result.message)
                        )
                    }
                }

                NetworkResult.Loading -> {
                    _uiState.update { it.copy(isLoadingEpisodeStreams = true) }
                }
            }
        }
        markRemainingEpisodeSourceChipsAsError()
        if (autoPlaySettings != null) {
            val selectedStream = selectEpisodeAutoPlayStream(
                video = video,
                settings = autoPlaySettings,
                streams = _uiState.value.episodeAllStreams
            )
            if (selectedStream != null) {
                switchToEpisodeStream(
                    stream = selectedStream,
                    forcedTargetVideo = video,
                    isAutoPlay = true,
                    autoSelection = SourceFallbackHandoff.TriedSources.None
                )
            } else {
                _uiState.update {
                    it.finishEpisodeAutoPlaySearch(showStreamPicker = true).copy(
                        showEpisodeStreams = true,
                        isLoadingEpisodeStreams = false
                    )
                }
            }
        }
    }
}

/**
 * Notflix: an episode picked from the in-player episode list plays like the detail page does, with the
 * user's auto-play settings (Priority list included), once every add-on has answered. With Manual, an
 * empty Priority list or no stream that fits, the source list simply stays open as before.
 */
private suspend fun PlayerRuntimeController.autoPlayPickedEpisode(
    video: Video,
    streams: List<Stream>,
    installedAddonOrder: List<String>
) {
    if (streams.isEmpty()) return
    val settings = playerSettingsDataStore.playerSettings.first()
    val mode = settings.streamAutoPlayMode
    if (mode == StreamAutoPlayMode.MANUAL ||
        (mode == StreamAutoPlayMode.PRIORITY_LIST && settings.streamAutoPlayPriorityList.isEmpty())
    ) return
    val cachedStreams = streams.filter(StreamAutoPlaySelector::isCachedForPriority)
    if (cachedStreams.isEmpty()) return
    val picked = withContext(Dispatchers.Default) {
        StreamAutoPlaySelector.selectAutoPlayStream(
            streams = cachedStreams,
            mode = mode,
            regexPattern = settings.streamAutoPlayRegex,
            source = settings.streamAutoPlaySource,
            installedAddonNames = installedAddonOrder.toSet(),
            selectedAddons = settings.streamAutoPlaySelectedAddons,
            selectedPlugins = settings.streamAutoPlaySelectedPlugins,
            priorityList = settings.streamAutoPlayPriorityList,
            carryPriorityAudioLanguage = true
        )
    } ?: return
    // The user may have picked another episode or a stream by hand meanwhile.
    val state = _uiState.value
    if (!state.showEpisodeStreams || state.episodeStreamsForVideoId != video.id) return
    switchToEpisodeStream(stream = picked, forcedTargetVideo = video)
}

/**
 * Notflix: some debrid add-ons answer a blocked or missing file with a short clip that plays fine
 * ("Removed by your debrid", "Enlace inválido / no reproducible"). Once the duration is known, a movie
 * or episode shorter than two minutes counts as a failed source and the next stream the user's
 * auto-play settings would pick (the clips already found left out) is played instead. With Manual or
 * no other match the clip keeps playing, as before.
 */
internal fun PlayerRuntimeController.checkShortPlaceholderSource(durationMs: Long) {
    if (durationMs <= 0L) return
    val url = currentStreamUrl
    if (url.isBlank() || placeholderCheckedStreamUrl == url || placeholderFallbackJob?.isActive == true) return
    placeholderCheckedStreamUrl = url
    if (!isShortPlaceholderDuration(durationMs)) return
    if (placeholderFallbackAttempts >= MAX_PLACEHOLDER_FALLBACK_ATTEMPTS) return
    val request = currentSourceStreamsRequest() ?: return
    if (request.type.lowercase() !in listOf("movie", "series", "tv", "anime")) return
    val failedAddon = currentAddonName
    val failedKeys = placeholderKeysFor(
        addonName = failedAddon,
        filename = currentFilename,
        urlFilename = streamFilenameFromUrl(url),
        description = currentStreamDescription,
        infoHash = _uiState.value.currentStreamInfoHash
    )

    placeholderFallbackJob = scope.launch {
        val settings = playerSettingsDataStore.playerSettings.first()
        val mode = settings.streamAutoPlayMode
        if (mode == StreamAutoPlayMode.MANUAL ||
            (mode == StreamAutoPlayMode.PRIORITY_LIST && settings.streamAutoPlayPriorityList.isEmpty())
        ) return@launch
        placeholderStreamKeys += failedKeys
        val installedAddonOrder = streamAddonsFor(request.videoId).map { it.displayName }
        val preferredServerNames = serverStreams.preferredSourceNames(request.type, request.videoId)
        suspend fun pick(data: List<AddonStreams>): Stream? {
            val candidates = StreamAutoPlaySelector.orderAddonStreams(data, installedAddonOrder, preferredServerNames)
                .flatMap { it.streams }
                .filterNot { stream ->
                    val candidateUrl = stream.getStreamUrl()
                    !StreamAutoPlaySelector.isCachedForPriority(stream) ||
                        candidateUrl == url || placeholderKeysFor(
                        addonName = stream.addonName,
                        filename = stream.behaviorHints?.filename,
                        urlFilename = candidateUrl?.let(::streamFilenameFromUrl),
                        description = stream.description,
                        infoHash = stream.infoHash ?: stream.clientResolve?.infoHash
                    ).any { it in placeholderStreamKeys }
                }
            return withContext(Dispatchers.Default) {
                StreamAutoPlaySelector.selectAutoPlayStream(
                    streams = candidates,
                    mode = mode,
                    regexPattern = settings.streamAutoPlayRegex,
                    source = settings.streamAutoPlaySource,
                    installedAddonNames = installedAddonOrder.toSet(),
                    selectedAddons = settings.streamAutoPlaySelectedAddons,
                    selectedPlugins = settings.streamAutoPlaySelectedPlugins,
                    priorityList = settings.streamAutoPlayPriorityList,
                    carryPriorityAudioLanguage = true
                )
            }
        }
        // Results arrive add-on by add-on: switch as soon as one fits, like the phone, instead of
        // waiting for the slowest add-on (promoter, 28-11: the TV took much longer to skip a trap clip).
        val picked = streamRepository.getStreamsFromAllAddons(
            type = request.type,
            videoId = request.videoId,
            season = request.season,
            episode = request.episode
        ).mapNotNull { result -> (result as? NetworkResult.Success)?.data?.let { pick(it) } }
            .firstOrNull() ?: return@launch
        // The user may have changed source or episode meanwhile.
        if (currentStreamUrl != url) return@launch
        placeholderFallbackAttempts++
        Log.i(PlayerRuntimeController.TAG, "Short error clip from $failedAddon, playing ${picked.addonName} instead")
        switchToSourceStream(picked)
    }
}

private suspend fun PlayerRuntimeController.selectEpisodeAutoPlayStream(
    video: Video,
    settings: PlayerSettings,
    streams: List<Stream>
): Stream? {
    val installedAddonNames = streamAddonsFor(video.id).map { it.displayName }.toSet()
    return StreamAutoPlaySelector.selectAutoPlayStream(
        streams = streams,
        mode = settings.streamAutoPlayMode,
        regexPattern = settings.streamAutoPlayRegex,
        source = settings.streamAutoPlaySource,
        installedAddonNames = installedAddonNames,
        selectedAddons = settings.streamAutoPlaySelectedAddons,
        selectedPlugins = settings.streamAutoPlaySelectedPlugins,
        qualityRules = settings.streamQualityRules,
        lowQualityGroups = settings.streamLowQualityGroups
    )
}

private const val MAX_PLACEHOLDER_FALLBACK_ATTEMPTS = 10

private fun placeholderKeysFor(
    addonName: String?,
    filename: String?,
    urlFilename: String?,
    description: String?,
    infoHash: String?
): Set<String> {
    val addon = addonName.orEmpty().trim()
    val keys = linkedSetOf<String>()
    filename?.trim()?.takeIf { it.isNotEmpty() }?.let { keys += "$addon|f:$it" }
    urlFilename?.trim()?.takeIf { it.isNotEmpty() }?.let { keys += "$addon|f:$it" }
    description?.trim()?.takeIf { it.isNotEmpty() }?.let { keys += "$addon|d:$it" }
    infoHash?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }?.let { keys += "$addon|h:$it" }
    if (keys.isEmpty()) keys += "$addon|"
    return keys
}

private fun PlayerRuntimeController.launchEpisodeDebridPreparationIfNeeded(
    launched: Boolean,
    streams: List<Stream>,
    season: Int?,
    episode: Int?,
    installedAddonNames: Set<String>,
    markLaunched: () -> Unit
) {
    if (launched || streams.none { it.isReadyForDebridPreparation() }) {
        return
    }
    markLaunched()
    // Off the main thread, like the stream screen: each prepared link rewrites the stream list.
    scope.launch(kotlinx.coroutines.Dispatchers.Default) {
        val playerSettings = playerSettingsDataStore.playerSettings.first()
        directDebridStreamPreparer.prepare(
            streams = streams,
            season = season,
            episode = episode,
            playerSettings = playerSettings,
            installedAddonNames = installedAddonNames
        ) { original, prepared ->
            replacePreparedEpisodeStream(original, prepared)
        }
    }
}

private fun PlayerRuntimeController.replacePreparedEpisodeStream(
    original: Stream,
    prepared: Stream
) {
    _uiState.update { state ->
        val updatedStreams = replacePreparedFlatStreams(
            streams = state.episodeAllStreams,
            original = original,
            prepared = prepared
        )
        if (updatedStreams == state.episodeAllStreams) {
            state
        } else {
            val selectedAddon = state.episodeSelectedAddonFilter
            state.copy(
                episodeAllStreams = updatedStreams,
                episodeFilteredStreams = updatedStreams.filterByAddon(selectedAddon)
            )
        }
    }
}

internal fun PlayerRuntimeController.replacePreparedFlatStreams(
    streams: List<Stream>,
    original: Stream,
    prepared: Stream
): List<Stream> {
    if (streams.isEmpty()) return streams
    return directDebridStreamPreparer.replacePreparedStream(
        groups = listOf(
            AddonStreams(
                addonName = "",
                addonLogo = null,
                streams = streams
            )
        ),
        original = original,
        prepared = prepared
    ).firstOrNull()?.streams ?: streams
}

// Links marked dead on this TV leave the sources panel too.
internal fun List<Stream>.filterByAddon(addonName: String?): List<Stream> =
    (if (addonName == null) {
        this
    } else {
        filter { it.addonGroupName == addonName }
    }).filterNot { com.nuvio.tv.data.local.BadStreamLinks.isBad(it) }

internal fun PlayerRuntimeController.reloadEpisodeStreams() {
    val state = _uiState.value
    val targetVideoId = state.episodeStreamsForVideoId
    val targetVideo = sequenceOf(
        state.episodes.firstOrNull { it.id == targetVideoId },
        state.episodesAll.firstOrNull { it.id == targetVideoId },
        state.episodes.firstOrNull {
            it.season == state.episodeStreamsSeason && it.episode == state.episodeStreamsEpisode
        },
        state.episodesAll.firstOrNull {
            it.season == state.episodeStreamsSeason && it.episode == state.episodeStreamsEpisode
        }
    ).firstOrNull { it != null }

    if (targetVideo != null) {
        loadStreamsForEpisode(video = targetVideo, forceRefresh = true)
    }
}

internal fun PlayerRuntimeController.showEpisodeStreamPicker(video: Video, forceRefresh: Boolean = true) {
    _uiState.update {
        it.copy(
            showEpisodesPanel = true,
            showEpisodeStreams = true,
            showSourcesPanel = false,
            showControls = true,
            showAudioOverlay = false,
            showSubtitleOverlay = false,
            showSubtitleStylePanel = false,
            showSubtitleTimingDialog = false,
            showSpeedDialog = false, showZoomDialog = false,
            showMoreDialog = false,
            episodesSelectedSeason = video.season ?: it.episodesSelectedSeason
        )
    }
    loadEpisodesIfNeeded()
    loadStreamsForEpisode(video = video, forceRefresh = forceRefresh)
}
