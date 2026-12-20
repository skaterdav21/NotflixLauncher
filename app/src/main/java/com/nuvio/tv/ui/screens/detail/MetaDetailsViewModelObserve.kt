package com.nuvio.tv.ui.screens.detail

import android.util.Log
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.data.simkl.rewatchedCatalogueEpisodesOf
import com.nuvio.tv.domain.model.NextToWatch
import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.domain.model.isSeriesLikeType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Re-derives the play action when the account's rewatch runs change.
 *
 * A run is read from the account and can arrive after the screen has already computed the
 * button, so without this the button would keep offering the old watch position until something
 * else moved.
 */
internal fun MetaDetailsViewModel.observeRewatchRuns() {
    viewModelScope.launch {
        simklSyncRepository.state
            .map { state -> state.snapshot.rewatchRuns }
            .distinctUntilChanged()
            .collectLatest { calculateNextToWatch() }
    }
}
/**
 * The episodes the running rewatch of the item has covered, for the marker the episode list draws.
 *
 * Only a run's own episodes are collected; without a run the set is empty and the list draws its
 * marker exactly as it did before rewatches existed.
 */
internal fun MetaDetailsViewModel.refreshRewatchEpisodes() {
    val snapshot = simklSyncRepository.state.value.snapshot
    val run = rewatchRunFor(_uiState.value.meta?.id) ?: rewatchRunFor(_effectiveContentId.value)
    val episodes = run
        ?.let { active -> snapshot.rewatchSessions.rewatchedCatalogueEpisodesOf(active.contentId) }
        .orEmpty()
    _uiState.update { state ->
        if (state.rewatchEpisodes == episodes) state else state.copy(rewatchEpisodes = episodes)
    }
}
/** The rewatch run that matches a content id, if the account is in the middle of one. */
internal fun MetaDetailsViewModel.rewatchRunFor(contentId: String?): com.nuvio.tv.core.tracking.RewatchRunPosition? =
    simklSyncRepository.state.value.snapshot.rewatchRuns
        .firstOrNull { run -> run.matches(contentId) }
internal fun MetaDetailsViewModel.observeHideUnreleasedContent() {
    viewModelScope.launch {
        layoutPreferenceDataStore.hideUnreleasedContent
            .distinctUntilChanged()
            .collectLatest { enabled ->
                hideUnreleasedContent = enabled
            }
    }
}
internal fun MetaDetailsViewModel.observeMetaViewSettings() {
    viewModelScope.launch {
        layoutPreferenceDataStore.detailPageTrailerButtonEnabled
            .distinctUntilChanged()
            .collectLatest { enabled ->
                _uiState.update { state ->
                    if (state.trailerButtonEnabled == enabled) {
                        state
                    } else {
                        state.copy(trailerButtonEnabled = enabled)
                    }
                }
            }
    }
}
internal fun MetaDetailsViewModel.observeTraktCommentsAvailability() {
    viewModelScope.launch {
        traktSettingsDataStore.moreLikeThisSource.collectLatest { source ->
            moreLikeThisSourcePreference = source
        }
    }
    viewModelScope.launch {
        combine(
            traktSettingsDataStore.showMetaComments,
            traktAuthDataStore.isAuthenticated
        ) { enabled, authenticated ->
            enabled to authenticated
        }
            .distinctUntilChanged()
            .collectLatest { (enabled, authenticated) ->
                traktCommentsEnabled = enabled
                traktAuthenticated = authenticated

                val meta = _uiState.value.meta
                val shouldShow = enabled && authenticated && supportsComments(meta)
                if (!shouldShow) {
                    cancelCommentsRequests()
                }

                _uiState.update { state ->
                    if (shouldShow) {
                        if (state.shouldShowCommentsSection) state else state.copy(
                            shouldShowCommentsSection = true
                        )
                    } else {
                        state.copy(
                            comments = emptyList(),
                            commentsCurrentPage = 0,
                            commentsPageCount = 0,
                            isCommentsLoading = false,
                            isCommentsLoadingMore = false,
                            commentsError = null,
                            shouldShowCommentsSection = false,
                            commentsMode = CommentsMode.TITLE,
                            commentsEpisodeTarget = null,
                            selectedComment = null
                        )
                    }
                }

                if (meta != null) {
                    loadMoreLikeThisAsync(meta)
                }

                if (shouldShow && meta != null) {
                    loadComments(meta)
                }
            }
    }
}
internal fun MetaDetailsViewModel.setTrailerPlaybackState(
    isPlaying: Boolean,
    showControls: Boolean,
    hideLogo: Boolean,
    isBackgroundPlaying: Boolean = false
) {
    _uiState.update { state ->
        if (state.isTrailerPlaying == isPlaying &&
            state.isBackgroundTrailerPlaying == isBackgroundPlaying &&
            state.showTrailerControls == showControls &&
            state.hideLogoDuringTrailer == hideLogo
        ) {
            state
        } else {
            state.copy(
                isTrailerPlaying = isPlaying,
                isBackgroundTrailerPlaying = isBackgroundPlaying,
                showTrailerControls = showControls,
                hideLogoDuringTrailer = hideLogo
            )
        }
    }
}
internal fun MetaDetailsViewModel.updateNextToWatch(nextToWatch: NextToWatch) {
    _uiState.value.meta?.let { meta ->
        metaDetailsSessionState.putNextToWatch(
            profileId = profileManager.activeProfileId.value,
            progressSource = traktSettingsDataStore.watchProgressSource.value.name,
            contentId = _effectiveContentId.value,
            contentType = meta.apiType,
            nextToWatch = nextToWatch
        )
    }
    _uiState.update { state ->
        if (state.nextToWatch == nextToWatch) return@update state
        val nextSeason = nextToWatch.nextSeason
        val meta = state.meta
        val shouldSwitchSeason = seasonSelectionMode == SeasonSelectionMode.FOLLOW_PROGRESS &&
            nextSeason != null &&
            nextSeason != state.selectedSeason &&
            meta != null &&
            state.seasons.contains(nextSeason)
        if (shouldSwitchSeason) {
            state.copy(
                nextToWatch = nextToWatch,
                selectedSeason = nextSeason,
                episodesForSeason = getEpisodesForSeason(meta, nextSeason)
            )
        } else {
            state.copy(nextToWatch = nextToWatch)
        }
    }
}
internal fun MetaDetailsViewModel.observeTrailerAutoplaySettings() {
    viewModelScope.launch {
        trailerSettingsDataStore.settings.collectLatest { settings ->
            trailerAutoplayEnabled = settings.enabled
            trailerDelayMs = settings.delaySeconds * 1000L
            trailerPlayInBackground = settings.playInBackground
            _uiState.update { state ->
                if (state.pauseBackgroundTrailerOnScroll == settings.pauseOnScroll) {
                    state
                } else {
                    state.copy(pauseBackgroundTrailerOnScroll = settings.pauseOnScroll)
                }
            }
            if (!settings.enabled) {
                idleTimerJob?.cancel()
            }
        }
    }
}
internal fun MetaDetailsViewModel.observeLibraryState() {
    viewModelScope.launch {
        libraryRepository.sourceMode
            .distinctUntilChanged()
            .collectLatest { sourceMode ->
                _uiState.update { state ->
                    if (state.librarySourceMode == sourceMode) {
                        state
                    } else {
                        state.copy(librarySourceMode = sourceMode)
                    }
                }
            }
    }

    viewModelScope.launch {
        libraryRepository.membershipListTabs
            .distinctUntilChanged()
            .collectLatest { tabs ->
            _uiState.update { state ->
                val selectedMembership = state.pickerMembership
                val filteredMembership = if (selectedMembership.isEmpty()) {
                    selectedMembership
                } else {
                    tabs.associate { tab -> tab.key to (selectedMembership[tab.key] == true) }
                }
                if (state.libraryListTabs == tabs &&
                    state.pickerMembership == filteredMembership
                ) {
                    state
                } else {
                    state.copy(
                        libraryListTabs = tabs,
                        pickerMembership = filteredMembership
                    )
                }
            }
        }
    }

    // Observe library/watchlist on the *same* (id, type) pair that
    // `toggleLibrary` writes via `meta.toLibraryEntryInput()`. Falling back
    // to navigation (itemId, itemType) until meta loads keeps the button
    // responsive but pre-meta (when toggle is unavailable anyway).
    val canonicalKey = _uiState
        .map { state ->
            val id = state.meta?.id?.takeIf { it.isNotBlank() } ?: itemId
            val type = state.meta?.apiType?.takeIf { it.isNotBlank() } ?: itemType
            id to type
        }
        .distinctUntilChanged()

    viewModelScope.launch {
        canonicalKey
            .flatMapLatest { (id, type) -> libraryRepository.isInLibrary(itemId = id, itemType = type) }
            .distinctUntilChanged()
            .collectLatest { inLibrary ->
                _uiState.update { state ->
                    if (state.isInLibrary == inLibrary) state else state.copy(isInLibrary = inLibrary)
                }
            }
    }

    viewModelScope.launch {
        canonicalKey
            .flatMapLatest { (id, type) -> libraryRepository.isInWatchlist(itemId = id, itemType = type) }
            .distinctUntilChanged()
            .collectLatest { inWatchlist ->
                _uiState.update { state ->
                    if (state.isInWatchlist == inWatchlist) state else state.copy(isInWatchlist = inWatchlist)
                }
            }
    }
}
internal fun MetaDetailsViewModel.observeWatchProgress() {
    if (itemType.lowercase() == "movie") return
    viewModelScope.launch {
        _effectiveContentId.flatMapLatest { cid ->
            if (itemType.equals("other", ignoreCase = true)) {
                // For "other" type, videos lack season/episode.
                // Build progress map by matching video IDs to their
                // position in the meta video list.
                episodeSources.resolvedProfile { _ -> watchProgressRepository.allProgress }.map { (profileId, allProgress) ->
                    val meta = _uiState.value.meta
                    val videos = meta?.videos ?: emptyList()
                    val progressByVideoId = allProgress
                        .filter { it.contentId == cid }
                        .associateBy { it.videoId }
                    val result = mutableMapOf<Pair<Int, Int>, WatchProgress>()
                    videos.forEachIndexed { index, video ->
                        val progress = progressByVideoId[video.id]
                        if (progress != null) {
                            // Use synthetic season=1, episode=index+1 as key
                            result[1 to (index + 1)] = progress
                        }
                    }
                    ProfileScoped(profileId, result as Map<Pair<Int, Int>, WatchProgress>)
                }
            } else {
                episodeSources.episodeProgress(cid)
            }
        }
            .distinctUntilChanged()
            .collectLatest { (profileId, progressMap) ->
            episodeProgressProfileId = profileId
            _uiState.update { state ->
                if (state.episodeProgressMap == progressMap) {
                    state
                } else {
                    state.copy(episodeProgressMap = progressMap)
                }
            }
            revalidateLocalWatchedEpisodesAgainstActiveProvider(profileId, progressMap)
            // Recalculate next to watch when progress changes
            reevaluateSeriesWatchedBadge()
            calculateNextToWatch()
        }
    }
}
internal fun MetaDetailsViewModel.observeMovieResumeProgress() {
    if (!itemType.equals("movie", ignoreCase = true)) return

    viewModelScope.launch {
        _effectiveContentId
            .flatMapLatest { contentId -> watchProgressRepository.getProgress(contentId) }
            .distinctUntilChanged()
            .collectLatest { calculateNextToWatch() }
    }
}
/**
 * Unmarks [profileId]'s locally watched episodes that the active provider's [providerProgressMap] does not
 * have as completed. [providerProgressMap] was read for [profileId]; nothing runs once another profile is
 * active, so one profile's episodes are never pruned by another profile's provider map.
 */
internal fun MetaDetailsViewModel.revalidateLocalWatchedEpisodesAgainstActiveProvider(
    profileId: Int,
    providerProgressMap: Map<Pair<Int, Int>, WatchProgress>
) {
    if (itemType.equals("other", ignoreCase = true)) return
    if (itemType.equals("movie", ignoreCase = true)) return
    if (providerProgressMap.isEmpty()) return
    val hasCompletedEntries = providerProgressMap.values.any { it.isCompleted() }
    if (!hasCompletedEntries) return
    if (profileManager.activeProfileId.value != profileId) return

    viewModelScope.launch(Dispatchers.IO) {
        if (!watchProgressRepository.activeProviderOwnsCompletedHistoryProjection()) return@launch
        if (profileManager.activeProfileId.value != profileId) return@launch

        val contentId = _effectiveContentId.value
        val localWatched = watchedItemsPreferences
            .getWatchedEpisodesForContent(contentId, profileId)
            .first()
        if (profileManager.activeProfileId.value != profileId) return@launch
        if (localWatched.isEmpty()) return@launch

        val staleEpisodes = localWatched.filter { (season, episode) ->
            val providerEntry = providerProgressMap[season to episode]
            providerEntry == null || !providerEntry.isCompleted()
        }

        if (staleEpisodes.isNotEmpty()) {
            Log.d(TAG, "revalidateWatchedEpisodes: pruning ${staleEpisodes.size} stale entries for $contentId")
            watchedItemsPreferences.unmarkAsWatchedBatch(
                contentId = contentId,
                episodes = staleEpisodes.toList(),
                profileId = profileId
            )
        }
    }
}
internal fun MetaDetailsViewModel.observeWatchedEpisodes() {
    if (itemType.lowercase() == "movie") return
    viewModelScope.launch {
        _effectiveContentId.flatMapLatest { cid ->
            combine(
                episodeSources.watchedEpisodes(cid),
                _uiState.map { it.meta?.videos }.distinctUntilChanged(),
            ) { (profileId, episodes), videos ->
                val (localWatched, progressMap) = episodes
                val fromProgress = progressMap.filterValues { it.isCompleted() }.keys
                val merged = (localWatched + fromProgress).toMutableSet()
                // Remove optimistic unmarks — episodes the user just batch-unmarked
                // that may still linger in localWatched/fromProgress briefly.
                merged -= _optimisticUnmarks
                if (videos.isNullOrEmpty()) return@combine ProfileScoped(profileId, merged as Set<Pair<Int, Int>>)
                for (video in videos) {
                    val s = video.season ?: continue
                    val e = video.episode ?: continue
                    val key = s to e
                    val watchedByVideoId = watchProgressRepository.isWatchedByVideoId(video.id, e)
                    val isWatched = resolveEpisodeWatchedState(
                        currentlyWatched = key in merged,
                        completedByProgress = key in fromProgress,
                        optimisticallyMarked = key in _optimisticMarks,
                        optimisticallyUnmarked = key in _optimisticUnmarks,
                        watchedByVideoId = watchedByVideoId
                    )
                    if (isWatched) merged += key else merged -= key
                }
                ProfileScoped(profileId, merged as Set<Pair<Int, Int>>)
            }
        }
            // With the profile: a switch to a profile with the same episodes still emits.
            .distinctUntilChanged()
            .collectLatest { (profileId, watchedSet) ->
            watchedEpisodesProfileId = profileId
            _uiState.update { state ->
                if (state.watchedEpisodes == watchedSet) {
                    state
                } else {
                    state.copy(watchedEpisodes = watchedSet)
                }
            }
            reevaluateSeriesWatchedBadge()
            calculateNextToWatch()
        }
    }
    // Re-calculate next-to-watch when "furthest episode" preference changes
    viewModelScope.launch {
        layoutPreferenceDataStore.nextUpFromFurthestEpisode
            .collectLatest {
                calculateNextToWatch()
            }
    }
}
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
internal fun MetaDetailsViewModel.observeMovieWatched() {
    if (isSeriesLikeType(itemType)) return
    viewModelScope.launch {
        _effectiveContentId.flatMapLatest { cid ->
            _uiState.map { it.meta?.imdbId?.takeIf { id -> id != cid && id.isNotBlank() } }
                .distinctUntilChanged()
                .flatMapLatest { videoId ->
                    watchProgressRepository.isWatched(cid, videoId = videoId)
                }
        }
            .distinctUntilChanged()
            .collectLatest { watched ->
            _uiState.update { state ->
                if (state.isMovieWatched == watched) state else state.copy(isMovieWatched = watched)
            }
        }
    }
}
internal fun MetaDetailsViewModel.observeBlurUnwatchedEpisodes() {
    viewModelScope.launch {
        layoutPreferenceDataStore.blurUnwatchedEpisodes
            .distinctUntilChanged()
            .collectLatest { enabled ->
            _uiState.update { state ->
                if (state.blurUnwatchedEpisodes == enabled) state else state.copy(blurUnwatchedEpisodes = enabled)
            }
            }
    }
}
internal fun MetaDetailsViewModel.observeSeasonPostersEnabled() {
    viewModelScope.launch {
        layoutPreferenceDataStore.detailSeasonPostersEnabled
            .distinctUntilChanged()
            .collectLatest { enabled ->
                _uiState.update { state ->
                    if (state.seasonPostersEnabled == enabled) state else state.copy(seasonPostersEnabled = enabled)
                }
            }
    }
}
internal fun MetaDetailsViewModel.observeEpisodeOptionsOverlayStyle() {
    viewModelScope.launch {
        layoutPreferenceDataStore.episodeOptionsOverlayStyle
            .distinctUntilChanged()
            .collectLatest { style ->
                _uiState.update { state ->
                    if (state.episodeOptionsOverlayStyle == style) {
                        state
                    } else {
                        state.copy(episodeOptionsOverlayStyle = style)
                    }
                }
            }
    }
}
internal fun MetaDetailsViewModel.observeDetailImdbRatingsVisibility() {
    viewModelScope.launch {
        layoutPreferenceDataStore.detailImdbRatingsVisibility
            .distinctUntilChanged()
            .collectLatest { visibility ->
                _uiState.update { state ->
                    if (state.detailImdbRatingsVisibility == visibility) {
                        state
                    } else {
                        state.copy(detailImdbRatingsVisibility = visibility)
                    }
                }
            }
    }
}
internal fun MetaDetailsViewModel.observeOverallRatingsVisibility() {
    viewModelScope.launch {
        layoutPreferenceDataStore.homeImdbRatingsVisibility
            .distinctUntilChanged()
            .collectLatest { visibility ->
                _uiState.update { state ->
                    if (state.overallRatingsVisibility == visibility) {
                        state
                    } else {
                        state.copy(overallRatingsVisibility = visibility)
                    }
                }
            }
    }
}
internal fun MetaDetailsViewModel.observeRelatedWatchedStatus() {
    viewModelScope.launch {
        kotlinx.coroutines.flow.combine(
            watchProgressRepository.observeWatchedMovieIds(),
            watchedSeriesStateHolder.fullyWatchedSeriesIds
        ) { movieIds, seriesIds ->
            buildMap {
                movieIds.forEach { id -> put("${id}|movie", true) }
                seriesIds.forEach { id -> put("${id}|series", true) }
            }
        }.distinctUntilChanged().collect { status ->
            _uiState.update { state ->
                if (state.relatedWatchedStatus == status) state else state.copy(relatedWatchedStatus = status)
            }
        }
    }
}
internal fun MetaDetailsViewModel.observeShowFullReleaseDate() {
    viewModelScope.launch {
        layoutPreferenceDataStore.showFullReleaseDate
            .distinctUntilChanged()
            .collectLatest { enabled ->
            _uiState.update { state ->
                if (state.showFullReleaseDate == enabled) state else state.copy(showFullReleaseDate = enabled)
            }
        }
    }
}
