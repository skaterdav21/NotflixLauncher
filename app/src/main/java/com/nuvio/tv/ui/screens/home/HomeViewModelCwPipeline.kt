package com.nuvio.tv.ui.screens.home

import android.os.SystemClock
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.core.player.PlayerSessionTracker
import com.nuvio.tv.domain.model.ContinueWatchingSortMode
import com.nuvio.tv.domain.model.WatchProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Holds pipeline runs while the in-app player is open. Home is covered then, and a rebuild (for
 * example when the episode crosses the watched threshold) allocates enough to stall playback
 * on low-memory TV devices. The hold also covers pause, buffering and seeks, so a held rebuild
 * cannot start mid-episode and keep running once playback resumes. The latest snapshot runs
 * once the player closes.
 */
private fun Flow<ContinueWatchingSettingsSnapshot>.holdWhilePlayerOpen(): Flow<ContinueWatchingSettingsSnapshot> =
    combine(this, PlayerSessionTracker.isSessionOpen) { snapshot, playerOpen ->
        snapshot.takeUnless { playerOpen }
    }
        .filterNotNull()
        .distinctUntilChanged { old, new -> old === new }

@OptIn(kotlinx.coroutines.FlowPreview::class)
internal fun HomeViewModel.loadContinueWatchingPipeline(
    allowZeroInitialDebounce: Boolean = false
) {
    cwPipelineJob?.cancel()
    cwPipelineJob = viewModelScope.launch {
        val useZeroInitialDebounce = allowZeroInitialDebounce &&
            cwInitialZeroDebounceConsumed.compareAndSet(false, true)
        watchProgressRepository.progressProviderResolved.first { it }
        watchedSeriesStateHolder.loadFromDisk(profileManager.activeProfileId.value)
        combine(
            combine(
                watchProgressRepository.allProgress,
                watchProgressRepository.observeNextUpSeeds(),
                watchProgressRepository.observeRemoteProgressLoaded()
            ) { items, nextUpSeeds, hasLoaded ->
                ProgressSnapshot(items, nextUpSeeds, hasLoaded)
            },
            combine(
                traktSettingsDataStore.continueWatchingDaysCap,
                traktSettingsDataStore.dismissedNextUpKeys,
                layoutPreferenceDataStore.showUnairedNextUp,
                layoutPreferenceDataStore.nextUpFromFurthestEpisode,
                layoutPreferenceDataStore.continueWatchingSortMode
            ) { daysCap, dismissedNextUp, showUnairedNextUp, nextUpFromFurthest, sortMode ->
                arrayOf(daysCap, dismissedNextUp, showUnairedNextUp, nextUpFromFurthest, sortMode)
            },
            watchProgressRepository.watchedItems.map { it.size },
            cwPipelineRefreshTrigger,
            combine(
                simklSyncRepository.state.map { state -> state.snapshot.rewatchRuns },
                cwOptimisticRewatchRuns
            ) { accountRuns, optimisticRuns ->
                mergeOptimisticRewatchRuns(accountRuns, optimisticRuns)
            }.distinctUntilChanged()
        ) { progressSnapshot, settingsSnapshot, watchedItemsSize, _, rewatchRuns ->
            val (items, nextUpSeeds, hasLoadedRemoteProgress) = progressSnapshot
            @Suppress("UNCHECKED_CAST")
            val daysCap = settingsSnapshot[0] as Int
            val dismissedNextUp = settingsSnapshot[1] as Set<String>
            val showUnairedNextUp = settingsSnapshot[2] as Boolean
            val nextUpFromFurthestEpisode = settingsSnapshot[3] as Boolean
            val continueWatchingSortMode = settingsSnapshot[4] as ContinueWatchingSortMode
            ContinueWatchingSettingsSnapshot(
                items = items,
                nextUpSeeds = nextUpSeeds,
                daysCap = daysCap,
                dismissedNextUp = dismissedNextUp,
                showUnairedNextUp = showUnairedNextUp,
                nextUpFromFurthestEpisode = nextUpFromFurthestEpisode,
                continueWatchingSortMode = continueWatchingSortMode,
                watchedItemsVersion = watchedItemsSize,
                hasLoadedRemoteProgress = hasLoadedRemoteProgress,
                rewatchRuns = rewatchRuns
            )
        }.debounce {
            if (useZeroInitialDebounce && !_initialCwResolved.value) {
                0L
            } else {
                CW_PROGRESS_DEBOUNCE_MS
            }
        }.holdWhilePlayerOpen().collectLatest { snapshot ->
            cwLastCycleStartedAtMs = System.currentTimeMillis()
            val debug = CwDebugSession()
            val pipelineProfileId = profileManager.activeProfileId.value
            try {
                debug.markPhase("filter-snapshot")
                val cycleStartMs = SystemClock.elapsedRealtime()
                val useTrackingProvider = watchProgressRepository.hasActiveTrackingProgressProvider()
                // Episodes last played in a Mix resume from the Mix page, not here.
                val mixPlayed = runCatching { episodeShuffleStore.mixPlayed(pipelineProfileId) }.getOrDefault(emptySet())
                val items = withoutMixPlays(snapshot.items, mixPlayed)
                val seedsOutsideMixes = if (mixPlayed.isEmpty()) snapshot.nextUpSeeds else withoutMixPlaySeeds(
                    snapshot.nextUpSeeds,
                    mixPlayed,
                    watchProgressRepository.watchedItems.first(),
                    snapshot.nextUpFromFurthestEpisode
                )
                // A rewatch run the user is following decides where its series sits in Next Up, so
                // a seed a run is newer than carries the run position instead of the old watch
                // position. Everything downstream reads this list, which is why the runs are
                // applied here rather than at the resolver: the resolver offers the episode after
                // the seed it is given, and with the run as the seed that is the next step of the
                // run. A run whose series has no local seed at all is added as a seed, because with
                // a provider owning the completed history there is nothing else to carry it.
                val nextUpSeeds = applyRewatchRunPositions(seedsOutsideMixes, snapshot.rewatchRuns)
                val daysCap = snapshot.daysCap
                // Closing a run used to leave a dismissal under the card's content id. A new run of
                // the same title opened on Simkl is a running run, so it outranks that dismissal.
                // Only a run whose card is on screen does: the dismissal of a canonical card that is
                // newer than the run holds.
                val dismissedNextUp = withoutLiveRewatchDismissals(
                    dismissed = snapshot.dismissedNextUp,
                    runs = runsLeadingTheirSeries(snapshot.nextUpSeeds, snapshot.rewatchRuns)
                )
                val showUnairedNextUp = snapshot.showUnairedNextUp
                val nextUpFromFurthestEpisode = snapshot.nextUpFromFurthestEpisode
                val continueWatchingSortMode = snapshot.continueWatchingSortMode
                val cutoffMs = watchProgressRepository.activeProviderContinueWatchingCutoffEpochMs(
                    daysCap = daysCap,
                    nowEpochMs = System.currentTimeMillis()
                )
                val recentItems = items
                    .asSequence()
                    .filter { progress -> cutoffMs == null || progress.lastWatched >= cutoffMs }
                    .sortedByDescending { it.lastWatched }
                    .take(CW_MAX_RECENT_PROGRESS_ITEMS)
                    .toList()

                val recentNextUpSeeds = nextUpSeeds
                    .asSequence()
                    .filter { progress -> cutoffMs == null || progress.lastWatched >= cutoffMs }
                    .sortedByDescending { it.lastWatched }
                    .take(CW_MAX_RECENT_PROGRESS_ITEMS)
                    .toList()
                val completedSeedsByContent = nextUpSeeds
                    .asSequence()
                    .filter { shouldUseAsCompletedSeed(it) }
                    .mapNotNull { seed ->
                        val season = seed.season ?: return@mapNotNull null
                        val episode = seed.episode ?: return@mapNotNull null
                        seed.contentId to CompletedEpisodeSeed(
                            season = season,
                            episode = episode,
                            completedAt = seed.lastWatched
                        )
                    }
                    .groupBy(keySelector = { it.first }, valueTransform = { it.second })
                // All series that still have at least one watched-episode seed.
                // Used to drop cached next-up items for series whose episodes
                // have been fully unmarked as watched.
                val activeSeedContentIds = nextUpSeeds
                    .mapTo(mutableSetOf()) { it.contentId }
                // Evict in-memory next-up caches for series that lost all seeds
                // (e.g. user unmarked all episodes as watched).
                // Skip eviction when seeds haven't loaded yet to avoid wiping
                // valid cached items before Trakt responds.
                if (snapshot.hasLoadedRemoteProgress) {
                    synchronized(discoveredOlderNextUpItems) {
                        discoveredOlderNextUpItems.removeAll { it.info.contentId !in activeSeedContentIds }
                    }
                    synchronized(cwEnrichedNextUpOverlay) {
                        cwEnrichedNextUpOverlay.keys.removeAll { it !in activeSeedContentIds }
                    }
                }

                debug.logStart(
                    snapshot = snapshot,
                    recentItemsCount = recentItems.size,
                    recentSeedsCount = recentNextUpSeeds.size,
                    cutoffMs = cutoffMs
                )

                // Load cached CW snapshots for instant render before Trakt responds
                val (cachedNextUp, cachedInProgress) = coroutineScope {
                    val nextUpDeferred = async(Dispatchers.IO) {
                        readOrDefault(emptyList()) { cwEnrichmentCache.getNextUpSnapshot(pipelineProfileId) }
                            .map { it.withCurrentRelease() }
                    }
                    val inProgressDeferred = async(Dispatchers.IO) {
                        readOrDefault(emptyList()) { cwEnrichmentCache.getInProgressSnapshot(pipelineProfileId) }
                    }
                    nextUpDeferred.await() to inProgressDeferred.await()
                }
                if (cwNoNextUpSeedsProfileId != pipelineProfileId) {
                    // A cancelled read ends this cycle. Swallowed, a cycle cancelled by a profile
                    // switch went on to publish its rows and claim the seeds for its profile.
                    val storedNoNextUp = readOrDefault(emptyMap()) { cwEnrichmentCache.getNoNextUpSeeds(pipelineProfileId) }
                    cwNoNextUpSeeds.clear()
                    cwNoNextUpSeeds.putAll(storedNoNextUp)
                    cwNoNextUpSeedsProfileId = pipelineProfileId
                }
                // Build enrichment lookup from cached snapshots (replaces old CwEnrichmentEntry)
                val cachedEnrichmentFromInProgress = cachedInProgress.associateBy { it.contentId }
                val cachedEnrichmentFromNextUp = cachedNextUp.associateBy { it.contentId }

                // Seed the in-memory enrichment overlay from disk cache on first cycle
                // so that fresh builds use enriched titles/thumbnails from the start.
                if (cwEnrichedNextUpOverlay.isEmpty() && cachedNextUp.isNotEmpty()) {
                    cachedNextUp.forEach { cached ->
                        cwDiskSeededNextUpOverlayIds += cached.contentId
                        cwEnrichedNextUpOverlay[cached.contentId] = NextUpInfo(
                            contentId = cached.contentId,
                            contentType = cached.contentType,
                            name = cached.name,
                            poster = cached.poster,
                            backdrop = cached.backdrop,
                            logo = cached.logo,
                            videoId = cached.videoId,
                            season = cached.season,
                            episode = cached.episode,
                            episodeTitle = cached.episodeTitle,
                            episodeDescription = cached.episodeDescription,
                            thumbnail = cached.thumbnail,
                            released = cached.released,
                            hasAired = cached.hasAired,
                            airDateLabel = cached.airDateLabel,
                            lastWatched = cached.lastWatched,
                            imdbRating = cached.imdbRating,
                            genres = cached.genres,
                            releaseInfo = cached.releaseInfo,
                            sortTimestamp = cached.sortTimestamp,
                            releaseTimestamp = cached.releaseTimestamp,
                            isReleaseAlert = cached.isReleaseAlert,
                            isNewSeasonRelease = cached.isNewSeasonRelease,
                            seedSeason = cached.seedSeason,
                            seedEpisode = cached.seedEpisode,
                            contentLanguage = cached.contentLanguage,
                            ageRating = cached.ageRating
                        )
                    }
                }
                val inProgressOnly = buildList {
                    val liveInProgress = deduplicateInProgress(
                        recentItems.filter { progress ->
                            if (!shouldTreatAsInProgressForContinueWatching(progress)) return@filter false
                            val removedAt = pendingCwExplicitRemovals[progress.contentId]
                            if (removedAt != null) {
                                if (progress.lastWatched > removedAt) {
                                    pendingCwExplicitRemovals.remove(progress.contentId)
                                } else {
                                    return@filter false
                                }
                            }
                            true
                        }
                    ).filter { progress ->
                        shouldTreatAsActiveInProgressForNextUpSuppression(
                            progress = progress,
                            completedSeeds = completedSeedsByContent[progress.contentId].orEmpty(),
                            nextUpFromFurthestEpisode = nextUpFromFurthestEpisode
                        )
                    }
                    if (liveInProgress.isNotEmpty()) {
                        liveInProgress.forEach { progress ->
                            val cached = cachedEnrichmentFromInProgress[progress.contentId]
                            // Episode details saved for another episode would show until enrichment
                            // replaces them, so they are only used for the same episode.
                            val sameEpisode = cached != null &&
                                cached.season == progress.season && cached.episode == progress.episode
                            val displayProgress = if (cached != null && (cached.backdrop != null || cached.poster != null || cached.logo != null || cached.name.isNotBlank())) {
                                progress.copy(
                                    backdrop = cached.backdrop ?: progress.backdrop,
                                    poster = cached.poster ?: progress.poster,
                                    logo = cached.logo ?: progress.logo,
                                    name = cached.name.takeIf { it.isNotBlank() } ?: progress.name,
                                    // The last shown title is the enriched one. A title from remote
                                    // progress (e.g. Trakt or Simkl) is never replaced by it, so
                                    // preferring that one swapped the title on every launch.
                                    episodeTitle = if (sameEpisode) (cached.episodeTitle ?: progress.episodeTitle) else progress.episodeTitle,
                                    videoId = if (sameEpisode) (progress.videoId.takeIf { it.isNotBlank() } ?: cached.videoId) else progress.videoId
                                )
                            } else {
                                progress
                            }
                            add(
                                ContinueWatchingItem.InProgress(
                                    progress = displayProgress,
                                    episodeThumbnail = cached?.takeIf { sameEpisode }?.episodeThumbnail,
                                    episodeDescription = cached?.takeIf { sameEpisode }?.episodeDescription,
                                    episodeImdbRating = cached?.takeIf { sameEpisode }?.episodeImdbRating,
                                    genres = cached?.genres ?: emptyList(),
                                    releaseInfo = cached?.releaseInfo,
                                    contentLanguage = cached?.contentLanguage,
                                    ageRating = cached?.ageRating
                                )
                            )
                        }
                    }
                    val activeCachedInProgress = cachedInProgress.filterNot { cached ->
                        val removedAt = pendingCwExplicitRemovals[cached.contentId]
                        removedAt != null && cached.lastWatched <= removedAt
                    }
                    if (
                        shouldRestoreCachedInProgress(
                            hasLiveInProgress = liveInProgress.isNotEmpty(),
                            hasActiveTrackingProvider = useTrackingProvider,
                            hasCachedInProgress = activeCachedInProgress.isNotEmpty(),
                            hasProviderItems = items.isNotEmpty(),
                            hasLoadedRemoteProgress = snapshot.hasLoadedRemoteProgress
                        )
                    ) {
                        activeCachedInProgress.forEach { cached ->
                            add(
                                ContinueWatchingItem.InProgress(
                                    progress = WatchProgress(
                                        contentId = cached.contentId,
                                        contentType = cached.contentType,
                                        name = cached.name,
                                        poster = cached.poster,
                                        backdrop = cached.backdrop,
                                        logo = cached.logo,
                                        videoId = cached.videoId,
                                        season = cached.season,
                                        episode = cached.episode,
                                        episodeTitle = cached.episodeTitle,
                                        position = cached.position,
                                        duration = cached.duration,
                                        lastWatched = cached.lastWatched,
                                        progressPercent = cached.progressPercent
                                    ),
                                    episodeThumbnail = cached.episodeThumbnail,
                                    episodeDescription = cached.episodeDescription,
                                    episodeImdbRating = cached.episodeImdbRating,
                                    genres = cached.genres,
                                    releaseInfo = cached.releaseInfo,
                                    ageRating = cached.ageRating
                                )
                            )
                        }
                    }
                }
                debug.recordInProgressCount(inProgressOnly.size)

                debug.markPhase("render-in-progress")
                // Render in-progress items + cached next-up immediately
                val currentSeedByContentId = nextUpSeeds
                    .filter { it.season != null && it.episode != null }
                    .associateBy({ it.contentId }, { (it.season!! to it.episode!!) })
                val cachedNextUpItems = cachedNextUp.mapNotNull { cached ->
                    // Skip if this show is already in-progress (suppression)
                    if (inProgressOnly.any { it.progress.contentId == cached.contentId }) return@mapNotNull null
                    // Skip dismissed items
                    if (nextUpDismissKey(cached.contentId, cached.seedSeason, cached.seedEpisode) in dismissedNextUp) return@mapNotNull null
                    val (freshHasAired, freshIsReleaseAlert, freshIsNewSeasonRelease) = recalculateCachedReleaseBadge(cached)
                    if (!freshHasAired && !showUnairedNextUp) return@mapNotNull null
                    // Drop if the series no longer has any watched-episode seeds
                    // (e.g. user unmarked all episodes as watched).
                    if (snapshot.hasLoadedRemoteProgress && cached.contentId !in activeSeedContentIds) return@mapNotNull null
                    // Skip fully-watched shows unless:
                    // - the cached item is an unaired upcoming episode (new season in 7-day window)
                    // - the series has an active seed (user is rewatching)
                    if (cached.contentId in fullyWatchedSeriesIds.fullyWatchedSeriesIds.value) {
                        if (freshHasAired && cached.contentId !in activeSeedContentIds) return@mapNotNull null
                    }
                    val currentSeed = currentSeedByContentId[cached.contentId]
                    if (currentSeed != null && cached.seedSeason != null && cached.seedEpisode != null) {
                        val (curSeason, curEpisode) = currentSeed
                        val seedAdvanced = curSeason > cached.seedSeason ||
                            (curSeason == cached.seedSeason && curEpisode > cached.seedEpisode)
                        if (seedAdvanced) return@mapNotNull null
                    }
                    ContinueWatchingItem.NextUp(
                        info = NextUpInfo(
                            contentId = cached.contentId,
                            contentType = cached.contentType,
                            name = cached.name,
                            poster = cached.poster,
                            backdrop = cached.backdrop,
                            logo = cached.logo,
                            videoId = cached.videoId,
                            season = cached.season,
                            episode = cached.episode,
                            episodeTitle = cached.episodeTitle,
                            episodeDescription = cached.episodeDescription,
                            thumbnail = cached.thumbnail,
                            released = cached.released,
                            hasAired = freshHasAired,
                            airDateLabel = cached.airDateLabel,
                            lastWatched = cached.lastWatched,
                            imdbRating = cached.imdbRating,
                            genres = cached.genres,
                            releaseInfo = cached.releaseInfo,
                            sortTimestamp = if (freshIsReleaseAlert && cached.releaseTimestamp != null) cached.releaseTimestamp else cached.lastWatched,
                            releaseTimestamp = cached.releaseTimestamp,
                            isReleaseAlert = freshIsReleaseAlert,
                            isNewSeasonRelease = freshIsNewSeasonRelease,
                            seedSeason = cached.seedSeason,
                            seedEpisode = cached.seedEpisode,
                            contentLanguage = cached.contentLanguage,
                            ageRating = cached.ageRating
                        )
                    )
                }
                // Keep the card of a series whose episode was just finished until its fresh
                // next-up replaces it. Dropping it here and adding it back below moved focus
                // to the neighbouring card.
                val awaitingNextUpItems = continueWatchingCardsAwaitingNextUp(
                    shownItems = _uiState.value.continueWatchingItems,
                    placedContentIds = inProgressOnly.mapTo(mutableSetOf()) { it.progress.contentId } +
                        cachedNextUpItems.map { it.info.contentId },
                    seededContentIds = activeSeedContentIds,
                    dismissedNextUpKeys = dismissedNextUp
                )
                if (inProgressOnly.isNotEmpty() || cachedNextUpItems.isNotEmpty()) {
                    val initialItems = applyContinueWatchingEnrichmentOverlay(
                        mergeContinueWatchingItems(
                            inProgressItems = inProgressOnly +
                                awaitingNextUpItems.filterIsInstance<ContinueWatchingItem.InProgress>(),
                            nextUpItems = cachedNextUpItems +
                                awaitingNextUpItems.filterIsInstance<ContinueWatchingItem.NextUp>(),
                            mode = continueWatchingSortMode,
                            nextUpFromFurthestEpisode = nextUpFromFurthestEpisode
                        )
                    )
                    val (mainItems, upcomingOnly) = splitUpcomingItems(
                        filterContinueWatchingForAge(initialItems),
                        continueWatchingSortMode
                    )

                    _uiState.update { state ->
                        val holdForRewatchClose = shouldHoldContinueWatchingDuringRewatchClose(
                            currentMain = state.continueWatchingItems,
                            currentUpcoming = state.upcomingItems,
                            incomingMain = mainItems,
                            incomingUpcoming = upcomingOnly,
                            rewatchClosePending = cwPendingRewatchCloseContentIds.isNotEmpty()
                        )
                        if (holdForRewatchClose) {
                            state
                        } else if (mainItems.isEmpty() && upcomingOnly.isEmpty() && state.continueWatchingItems.isNotEmpty()) {
                            state
                        } else if (state.continueWatchingItems == mainItems && state.upcomingItems == upcomingOnly) {
                            state
                        } else if (!snapshot.hasLoadedRemoteProgress && state.continueWatchingItems.isNotEmpty() && mainItems.size < state.continueWatchingItems.size) {
                            state
                        } else {
                            state.copy(continueWatchingItems = mainItems, upcomingItems = upcomingOnly)
                        }
                    }
                    _initialCwResolved.value = true
                    debug.recordInitialRendered(
                        count = initialItems.size,
                        elapsedMs = SystemClock.elapsedRealtime() - cycleStartMs
                    )
                    // Persist in-progress snapshot early so force-close doesn't lose items.
                    if (inProgressOnly.isNotEmpty() && snapshot.hasLoadedRemoteProgress) {
                        viewModelScope.launch(Dispatchers.IO) {
                            val brokenUrls = com.nuvio.tv.ui.components.brokenImageUrls
                            val ipSnap = inProgressOnly.map { item ->
                                com.nuvio.tv.data.local.CachedInProgressItem(
                                    contentId = item.progress.contentId, contentType = item.progress.contentType,
                                    name = item.progress.name, poster = item.progress.poster,
                                    backdrop = item.progress.backdrop, logo = item.progress.logo,
                                    videoId = item.progress.videoId, season = item.progress.season,
                                    episode = item.progress.episode, episodeTitle = item.progress.episodeTitle,
                                    position = item.progress.position, duration = item.progress.duration,
                                    lastWatched = item.progress.lastWatched, progressPercent = item.progress.progressPercent,
                                    episodeThumbnail = item.episodeThumbnail?.takeIf { it !in brokenUrls },
                                    episodeDescription = item.episodeDescription,
                                    episodeImdbRating = item.episodeImdbRating,
                                    genres = item.genres, releaseInfo = item.releaseInfo,
                                    contentLanguage = item.contentLanguage,
                                    ageRating = item.ageRating
                                )
                            }
                            runCatching {
                                if (profileManager.activeProfileId.value == pipelineProfileId) {
                                    cwEnrichmentCache.saveInProgressSnapshot(ipSnap, profileId = pipelineProfileId)
                                }
                            }
                        }
                    }
                }

                debug.markPhase("build-next-up")
                val nextUpStartMs = SystemClock.elapsedRealtime()
                val publishedPartialNextUpCount = AtomicInteger(0)
                val partialPublishMutex = Mutex()
                val nextUpItems = buildLightweightNextUpItems(
                    pipelineProfileId = pipelineProfileId,
                    allProgress = recentItems,
                    nextUpSeeds = recentNextUpSeeds,
                    inProgressItems = inProgressOnly,
                    dismissedNextUp = dismissedNextUp,
                    showUnairedNextUp = showUnairedNextUp,
                    nextUpFromFurthestEpisode = nextUpFromFurthestEpisode,
                    debug = debug,
                    onPartialUpdate = { partialNextUpItems ->
                        partialPublishMutex.withLock {
                            val partialCount = partialNextUpItems.size
                            if (partialCount > publishedPartialNextUpCount.get()) {
                                publishedPartialNextUpCount.set(partialCount)
                                val freshIds = partialNextUpItems.map { it.info.contentId }.toSet()
                                val cachedPartialNextUp = partialNextUpItems.map { nextUp ->
                                    val cached = cachedEnrichmentFromNextUp[nextUp.info.contentId]
                                    if (cached != null && cached.season == nextUp.info.season && cached.episode == nextUp.info.episode) {
                                        nextUp.copy(info = nextUp.info.copy(
                                            thumbnail = nextUp.info.thumbnail ?: cached.thumbnail,
                                            backdrop = cached.backdrop ?: nextUp.info.backdrop,
                                            poster = cached.poster ?: nextUp.info.poster,
                                            logo = cached.logo ?: nextUp.info.logo,
                                            name = cached.name.takeIf { it.isNotBlank() } ?: nextUp.info.name,
                                            contentLanguage = nextUp.info.contentLanguage ?: cached.contentLanguage
                                        ))
                                    } else nextUp
                                }
                                // Keep cached next-up items for series not yet processed
                                // by the fresh pipeline so they don't disappear mid-build.
                                val retainedCached = cachedNextUpItems.filter {
                                    it.info.contentId !in freshIds
                                }
                                val retainedAwaiting = awaitingNextUpItems.filter {
                                    it.contentId() !in freshIds
                                }
                                val partialItems = applyContinueWatchingEnrichmentOverlay(
                                    mergeContinueWatchingItems(
                                        inProgressItems = inProgressOnly +
                                            retainedAwaiting.filterIsInstance<ContinueWatchingItem.InProgress>(),
                                        nextUpItems = cachedPartialNextUp + retainedCached +
                                            retainedAwaiting.filterIsInstance<ContinueWatchingItem.NextUp>(),
                                        mode = continueWatchingSortMode,
                                        nextUpFromFurthestEpisode = nextUpFromFurthestEpisode
                                    )
                                )
                                val (partialMain, partialUpcoming) = splitUpcomingItems(
                                    filterContinueWatchingForAge(partialItems),
                                    continueWatchingSortMode
                                )
                                _uiState.update { state ->
                                    val holdForRewatchClose = shouldHoldContinueWatchingDuringRewatchClose(
                                        currentMain = state.continueWatchingItems,
                                        currentUpcoming = state.upcomingItems,
                                        incomingMain = partialMain,
                                        incomingUpcoming = partialUpcoming,
                                        rewatchClosePending = cwPendingRewatchCloseContentIds.isNotEmpty()
                                    )
                                    if (holdForRewatchClose) {
                                        state
                                    } else if (state.continueWatchingItems == partialMain && state.upcomingItems == partialUpcoming) {
                                        state
                                    } else if (!snapshot.hasLoadedRemoteProgress && state.continueWatchingItems.isNotEmpty()) {
                                        // Don't overwrite with partial data until remote progress
                                        // has loaded. Partial next-up resolution should not replace
                                        // cached items that include Trakt in-progress entries.
                                        state
                                    } else {
                                        state.copy(continueWatchingItems = partialMain, upcomingItems = partialUpcoming)
                                    }
                                }
                                debug.recordPartialRendered(
                                    count = partialItems.size,
                                    elapsedMs = SystemClock.elapsedRealtime() - cycleStartMs
                                )
                            }
                        }
                    }
                )
                debug.recordNextUpBuildComplete(
                    count = nextUpItems.size,
                    elapsedMs = SystemClock.elapsedRealtime() - nextUpStartMs
                )

                // Badge evaluation is handled exclusively by publishBadgeUpdate below,
                // which uses getWatchedShowEpisodes() as the single source of truth.
                // No seed-based heuristics here.
                val allWatchedItems = watchProgressRepository.watchedItems.first()
                // --- Async badge evaluation ---
                // Resolve meta for all series with watched episodes and evaluate badges.
                // Uses getWatchedShowEpisodes() as the single source of truth.
                launch(Dispatchers.IO) {
                    val allWatchedEpisodes = watchProgressRepository.getWatchedShowEpisodes()

                    // Skip badge evaluation if watched episodes haven't changed since
                    // last cycle (e.g. position save triggered pipeline restart).
                    val currentKeys = allWatchedEpisodes.keys
                    if (currentKeys == cwLastBadgeEpisodeKeys) {
                        // Keys unchanged — just re-run publishBadgeUpdate with cached data
                        // in case in-memory badge episode cache was populated by a prior cycle.
                        publishBadgeUpdate(allWatchedEpisodes, pipelineProfileId)
                        return@launch
                    }
                    cwLastBadgeEpisodeKeys = currentKeys.toSet()

                    val showIdSiblings = watchProgressRepository.getShowIdSiblings()
                    cwLastShowIdSiblings = showIdSiblings

                    // Deduplicate IDs using Trakt's sibling mapping (IMDB ↔ TMDB from
                    // the same show). Resolve meta once per show, then cross-cache the
                    // result under all sibling IDs. When multiple TMDB shows share the
                    // same IMDB (e.g. Trakt season splits), they have separate Trakt
                    // entries with distinct sibling sets, so they won't collide.
                    val resolvableIds = allWatchedEpisodes.keys.filter { contentId ->
                        if (contentId.startsWith("trakt:")) return@filter false
                        val cacheKey = "series:$contentId"
                        synchronized(cwBadgeEpisodeCache) {
                            !cwBadgeEpisodeCache.containsKey(cacheKey) &&
                                !cwBadgeEpisodeCache.containsKey("tv:$contentId")
                        }
                    }
                    // Build groups from sibling map: cluster IDs that belong to the same show.
                    val visited = mutableSetOf<String>()
                    // IDs with ambiguous siblings (shared IMDB across multiple shows)
                    // must not be pulled into other groups via cross-caching.
                    val ambiguousIds = showIdSiblings.entries
                        .filter { "__ambiguous__" in it.value }
                        .map { it.key }
                        .toSet()
                    val idGroups = mutableListOf<List<String>>()
                    for (id in resolvableIds) {
                        if (id in visited) continue
                        val siblings = showIdSiblings[id]
                        val group = if (siblings != null && "__ambiguous__" !in siblings) {
                            val cluster = (siblings + id)
                                .filter { it in resolvableIds && !it.startsWith("trakt:") && it !in ambiguousIds }
                            if (cluster.isEmpty()) listOf(id)
                            else cluster.sortedBy { if (it.startsWith("tt")) 0 else 1 }
                        } else {
                            listOf(id)
                        }
                        visited.addAll(group)
                        idGroups.add(group)
                    }
                    val staleGroups = idGroups.filter { group ->
                        fullyWatchedSeriesIds.filterStaleIds(setOf(group.first())).isNotEmpty()
                    }
                    // Split into first-time (never validated) vs revalidation (expired deadline).
                    val (firstTimeGroups, revalidationGroups) = staleGroups.partition { group ->
                        !fullyWatchedSeriesIds.hasBeenValidated(group.first())
                    }

                    // First-time: resolve as fast as possible so badges appear quickly.
                    if (firstTimeGroups.isNotEmpty()) {
                        val metaSemaphore = Semaphore(2)
                        firstTimeGroups.map { group ->
                            async {
                                metaSemaphore.withPermit {
                                    resolveBadgeGroup(group)
                                }
                            }
                        }.awaitAll()
                    }

                    // Revalidation: process gently to avoid CPU/memory spikes.
                    if (revalidationGroups.isNotEmpty()) {
                        for (group in revalidationGroups) {
                            resolveBadgeGroup(group)
                            kotlinx.coroutines.yield()
                        }
                    }

                    // Single badge evaluation after all meta is resolved.
                    publishBadgeUpdate(allWatchedEpisodes, pipelineProfileId)
                }

                // --- CW next-up injection ---
                // Discover next-up items for older seeds and inject release alerts into CW.
                // Hidden (dropped) shows are already filtered out by observeWatchedShowSeeds().
                val conclusivelyProcessedOlderContentIds = ConcurrentHashMap.newKeySet<String>()
                val resolvedOlderNextUpContentIds = ConcurrentHashMap.newKeySet<String>()
                if (true) {
                    val recentSeedContentIds = recentNextUpSeeds
                        .filter { isSeriesTypeCW(it.contentType) && it.season != null && it.episode != null }
                        .map { it.contentId }
                        .toSet()
                    val allSeedContentIds = nextUpSeeds
                        .filter { isSeriesTypeCW(it.contentType) && it.season != null && it.episode != null }
                        .map { it.contentId }
                        .toSet()
                    // Include seeds that were in the recent window but didn't fit
                    // into CW_MAX_NEXT_UP_LOOKUPS — they were never processed by
                    // buildLightweightNextUpItems and need async resolution.
                    val processedContentIds = synchronized(cwLastProcessedNextUpContentIds) {
                        cwLastProcessedNextUpContentIds.toSet()
                    }
                    val olderSeedContentIds = allSeedContentIds - processedContentIds - cwProcessedOlderSeedContentIds
                    val uncachedOlderSeedIds = olderSeedContentIds.filter { contentId ->
                        // Skip series validated recently — no new episodes expected within TTL.
                        if (fullyWatchedSeriesIds.isSeriesValidationFresh(contentId)) return@filter false
                        // Allow series in disk cache to be re-resolved when their
                        // validation TTL has expired — otherwise stale badge flags
                        // (isNewSeasonRelease, isReleaseAlert) never get refreshed and
                        // new seasons won't show the correct badge until manual cache clear.
                        synchronized(cwNextUpResolutionCache) {
                            cwNextUpResolutionCache.keys.none { it.startsWith("$contentId|") }
                        }
                    }.toSet()
                    if (uncachedOlderSeedIds.isNotEmpty()) {
                        val seedsFromNextUp = nextUpSeeds
                            .filter { it.contentId in uncachedOlderSeedIds }
                            .filter { isSeriesTypeCW(it.contentType) && it.season != null && it.episode != null && it.season != 0 }
                            .filter { shouldUseAsCompletedSeed(it) }
                        val seedsFromWatchedItems = uncachedOlderSeedIds
                            .filter { contentId -> seedsFromNextUp.none { it.contentId == contentId } }
                            .mapNotNull { contentId ->
                                val latestEpisode = allWatchedItems
                                    .filter { it.contentId == contentId && it.season != null && it.episode != null }
                                    .maxWithOrNull(compareBy({ it.season }, { it.episode }))
                                    ?: return@mapNotNull null
                                WatchProgress(
                                    contentId = contentId,
                                    contentType = "series",
                                    name = latestEpisode.title,
                                    poster = null, backdrop = null, logo = null,
                                    videoId = contentId,
                                    season = latestEpisode.season,
                                    episode = latestEpisode.episode,
                                    episodeTitle = null,
                                    position = 1L, duration = 1L,
                                    lastWatched = latestEpisode.watchedAt,
                                    progressPercent = 100f
                                )
                            }
                        val uncachedSeeds = (seedsFromNextUp + seedsFromWatchedItems)
                            .groupBy { it.contentId }
                            .mapNotNull { (_, items) -> choosePreferredNextUpSeed(items, nextUpFromFurthestEpisode) }
                        if (uncachedSeeds.isNotEmpty()) {
                            launch(Dispatchers.IO) {
                                // Process sequentially with yielding to avoid CPU/GC spikes.
                                // Emit partial updates every few resolved items so user sees
                                // new CW entries appearing progressively.
                                val discoveredNextUpItems = mutableListOf<ContinueWatchingItem.NextUp>()
                                var resolvedSinceLastEmit = 0
                                for (seed in uncachedSeeds) {
                                    cwProcessedOlderSeedContentIds += seed.contentId
                                    // Re-check freshness — badge pipeline may have validated
                                    // this series while we were processing earlier seeds.
                                    if (fullyWatchedSeriesIds.isSeriesValidationFresh(seed.contentId)) {
                                        kotlinx.coroutines.yield()
                                        continue
                                    }
                                    val item = buildNextUpItem(
                                        progress = seed,
                                        showUnairedNextUp = showUnairedNextUp,
                                        pipelineProfileId = pipelineProfileId
                                    ).also { resolved ->
                                        logSimklAsyncNextUpResolution(
                                            seed = seed,
                                            resolved = resolved,
                                            watchedItems = allWatchedItems
                                        )
                                    }
                                    if (item != null) {
                                        conclusivelyProcessedOlderContentIds += seed.contentId
                                        if (
                                            cutoffMs == null ||
                                            item.info.sortTimestamp >= cutoffMs ||
                                            item.info.isReleaseAlert
                                        ) {
                                            resolvedOlderNextUpContentIds += seed.contentId
                                        }
                                        // Same mid-season case as the lightweight path.
                                        if (seed.contentId in fullyWatchedSeriesIds.fullyWatchedSeriesIds.value &&
                                            fullyWatchedNextUpAction(item.info.hasAired) ==
                                            FullyWatchedNextUpAction.KEEP_AND_CLEAR_BADGE
                                        ) {
                                            clearStaleFullyWatchedForAiredNextUp(
                                                contentId = seed.contentId,
                                                nextSeason = item.info.season,
                                                nextEpisode = item.info.episode,
                                                pipelineProfileId = pipelineProfileId
                                            )
                                        }
                                        discoveredNextUpItems.add(item)
                                        resolvedSinceLastEmit++
                                        if (resolvedSinceLastEmit >= 3) {
                                            resolvedSinceLastEmit = 0
                                            // Partial emit: inject discovered items into UI.
                                            // Items within the daysCap window are injected normally.
                                            // Items outside the window are only injected if they're release alerts.
                                            val partialToInject = if (cutoffMs != null) {
                                                discoveredNextUpItems.filter { item ->
                                                    item.info.sortTimestamp >= cutoffMs || item.info.isReleaseAlert
                                                }
                                            } else {
                                                discoveredNextUpItems.toList()
                                            }
                                            if (partialToInject.isNotEmpty()) {
                                                applyConclusiveOlderNextUpResults(
                                                    resolvedItems = partialToInject,
                                                    conclusivelyProcessedContentIds =
                                                        conclusivelyProcessedOlderContentIds.toSet(),
                                                    completedSeedsByContent = completedSeedsByContent,
                                                    nextUpFromFurthestEpisode = nextUpFromFurthestEpisode,
                                                    dismissedNextUpKeys = dismissedNextUp,
                                                    sortMode = continueWatchingSortMode,
                                                    pipelineProfileId = pipelineProfileId,
                                                    persistSnapshot = false
                                                )
                                            }
                                        }
                                    } else {
                                        val seedKey = "${seed.contentId}|${seed.season ?: 1}|${seed.episode ?: 1}"
                                        synchronized(cwNextUpResolutionCache) {
                                            cwNextUpResolutionCache[seedKey] = null
                                        }
                                        // No next-up — mark as validated with smart deadline
                                        // ONLY if meta was actually resolved (confirming no next episode).
                                        // If meta was unavailable (network error), skip marking to avoid
                                        // incorrectly removing the series from Continue Watching.
                                        val metaWasResolved = synchronized(cwMetaCache) {
                                            cwMetaCache["${seed.contentType}:${seed.contentId}"]
                                                ?: cwMetaCache["series:${seed.contentId}"]
                                                ?: cwMetaCache["tv:${seed.contentId}"]
                                        } != null
                                        if (metaWasResolved) {
                                            conclusivelyProcessedOlderContentIds += seed.contentId
                                            val resolvedItemsToRetain = if (cutoffMs != null) {
                                                discoveredNextUpItems.filter { resolvedItem ->
                                                    resolvedItem.info.sortTimestamp >= cutoffMs ||
                                                        resolvedItem.info.isReleaseAlert
                                                }
                                            } else {
                                                discoveredNextUpItems.toList()
                                            }
                                            applyConclusiveOlderNextUpResults(
                                                resolvedItems = resolvedItemsToRetain,
                                                conclusivelyProcessedContentIds =
                                                    conclusivelyProcessedOlderContentIds.toSet(),
                                                completedSeedsByContent = completedSeedsByContent,
                                                nextUpFromFurthestEpisode = nextUpFromFurthestEpisode,
                                                dismissedNextUpKeys = dismissedNextUp,
                                                sortMode = continueWatchingSortMode,
                                                pipelineProfileId = pipelineProfileId,
                                                persistSnapshot = false
                                            )
                                            val nextContentMs = cwBadgeNextSeasonMs[seed.contentId]
                                            val deadline = nextContentMs
                                                ?: (System.currentTimeMillis() + 7L * 24 * 60 * 60 * 1000)
                                            fullyWatchedSeriesIds.updateIdsWithValidation(
                                                validatedIds = setOf(seed.contentId),
                                                profileId = pipelineProfileId,
                                                revalidateAt = mapOf(seed.contentId to deadline),
                                                forceValidation = true
                                            ) { ids -> ids }
                                        }
                                    }
                                    kotlinx.coroutines.yield()
                                }

                                // Re-run badge evaluation with episode caches populated
                                // by buildNextUpItem — picks up fully-watched series
                                // discovered during async inject and persists their
                                // deadlines so they're skipped on next launch.
                                val asyncWatchedEpisodes = watchProgressRepository.getWatchedShowEpisodes()
                                publishBadgeUpdate(asyncWatchedEpisodes, pipelineProfileId)

                                if (conclusivelyProcessedOlderContentIds.isNotEmpty()) {
                                    val itemsToInject = if (cutoffMs != null) {
                                        discoveredNextUpItems.filter { item ->
                                            item.info.sortTimestamp >= cutoffMs || item.info.isReleaseAlert
                                        }
                                    } else {
                                        discoveredNextUpItems.toList()
                                    }
                                    applyConclusiveOlderNextUpResults(
                                        resolvedItems = itemsToInject,
                                        conclusivelyProcessedContentIds =
                                            conclusivelyProcessedOlderContentIds.toSet(),
                                        completedSeedsByContent = completedSeedsByContent,
                                        nextUpFromFurthestEpisode = nextUpFromFurthestEpisode,
                                        dismissedNextUpKeys = dismissedNextUp,
                                        sortMode = continueWatchingSortMode,
                                        pipelineProfileId = pipelineProfileId,
                                        persistSnapshot = true
                                    )
                                }
                            }
                        }
                    }
                }

                debug.markPhase("merge-lightweight")
                // Include previously discovered older next-up items so they survive collectLatest restarts.
                val persistedOlderItems = synchronized(discoveredOlderNextUpItems) {
                    discoveredOlderNextUpItems.toList()
                }
                // Preserve cached next-up items from disk until async inject re-verifies them.
                // Drop items whose series no longer has any watched-episode seeds (only if seeds have loaded).
                val cachedOlderNextUp = cachedNextUp
                    .filter { !snapshot.hasLoadedRemoteProgress || it.contentId in activeSeedContentIds }
                    .map { cached ->
                        val (freshHasAired, freshIsReleaseAlert, freshIsNewSeasonRelease) = recalculateCachedReleaseBadge(cached)
                        ContinueWatchingItem.NextUp(
                            info = NextUpInfo(
                                contentId = cached.contentId,
                                contentType = cached.contentType,
                                name = cached.name,
                                poster = cached.poster,
                                backdrop = cached.backdrop,
                                logo = cached.logo,
                                videoId = cached.videoId,
                                season = cached.season,
                                episode = cached.episode,
                                episodeTitle = cached.episodeTitle,
                                episodeDescription = cached.episodeDescription,
                                thumbnail = cached.thumbnail,
                                released = cached.released,
                                hasAired = freshHasAired,
                                airDateLabel = cached.airDateLabel,
                                lastWatched = cached.lastWatched,
                                imdbRating = cached.imdbRating,
                                genres = cached.genres,
                                releaseInfo = cached.releaseInfo,
                                sortTimestamp = if (freshIsReleaseAlert && cached.releaseTimestamp != null) cached.releaseTimestamp else cached.lastWatched,
                                releaseTimestamp = cached.releaseTimestamp,
                                isReleaseAlert = freshIsReleaseAlert,
                                isNewSeasonRelease = freshIsNewSeasonRelease,
                                seedSeason = cached.seedSeason,
                                seedEpisode = cached.seedEpisode,
                                contentLanguage = cached.contentLanguage,
                                ageRating = cached.ageRating
                            )
                        )
                    }
                val recentIds = nextUpItems.map { it.info.contentId }.toSet()
                val inProgressIds = inProgressOnly.map { it.progress.contentId }.toSet()
                // Exclude cached older items for series that the fresh pipeline evaluated
                // but didn't produce a next-up for (e.g. fully watched series).
                val rejectedByFreshPipeline = synchronized(cwLastProcessedNextUpContentIds) {
                    cwLastProcessedNextUpContentIds.toSet()
                } - recentIds
                val olderToInclude = (persistedOlderItems + cachedOlderNextUp)
                    .distinctBy { it.info.contentId }
                    .filter {
                        val isCachedFromDisk = cachedOlderNextUp.any { c -> c.info.contentId == it.info.contentId }
                        val pass =
                            (!snapshot.hasLoadedRemoteProgress || it.info.contentId in activeSeedContentIds || isCachedFromDisk) &&
                            it.info.contentId !in recentIds &&
                            it.info.contentId !in inProgressIds &&
                            (
                                it.info.contentId !in conclusivelyProcessedOlderContentIds ||
                                    it.info.contentId in resolvedOlderNextUpContentIds
                            ) &&
                            // Reject items the fresh pipeline evaluated but produced no
                            // next-up for (e.g. fully watched series).  Cached-from-disk
                            // items survive only until the fresh pipeline processes their
                            // seed — once rejected there, they are removed immediately.
                            it.info.contentId !in rejectedByFreshPipeline &&
                            // Respect "show unaired" setting for all items including cached.
                            (it.info.hasAired || showUnairedNextUp) &&
                            nextUpDismissKey(it.info.contentId, it.info.seedSeason, it.info.seedEpisode) !in dismissedNextUp &&
                            !watchProgressRepository.isDroppedShow(it.info.contentId)
                        pass
                    }
                val allNextUpItems = nextUpItems + olderToInclude
                val freshContentIds = allNextUpItems.map { it.info.contentId }.toSet()
                val retainedFromCache = cachedNextUpItems.filter {
                    it.info.contentId !in freshContentIds &&
                        (
                            it.info.contentId !in conclusivelyProcessedOlderContentIds ||
                                it.info.contentId in resolvedOlderNextUpContentIds
                        ) &&
                        it.info.contentId !in rejectedByFreshPipeline &&
                        nextUpDismissKey(it.info.contentId, it.info.seedSeason, it.info.seedEpisode) !in dismissedNextUp
                }
                val finalNextUpItems = allNextUpItems + retainedFromCache
                val normalItems = applyContinueWatchingEnrichmentOverlay(
                    mergeContinueWatchingItems(
                        inProgressItems = inProgressOnly,
                        nextUpItems = finalNextUpItems.map { nextUp ->
                            val cached = cachedEnrichmentFromNextUp[nextUp.info.contentId]
                            if (cached != null && cached.season == nextUp.info.season && cached.episode == nextUp.info.episode) {
                                nextUp.copy(info = nextUp.info.copy(
                                    thumbnail = nextUp.info.thumbnail ?: cached.thumbnail,
                                    backdrop = cached.backdrop ?: nextUp.info.backdrop,
                                    poster = cached.poster ?: nextUp.info.poster,
                                    logo = cached.logo ?: nextUp.info.logo,
                                    name = cached.name.takeIf { it.isNotBlank() } ?: nextUp.info.name,
                                    episodeDescription = nextUp.info.episodeDescription ?: cached.episodeDescription,
                                    imdbRating = nextUp.info.imdbRating ?: cached.imdbRating,
                                    genres = nextUp.info.genres.ifEmpty { cached.genres },
                                    releaseInfo = nextUp.info.releaseInfo ?: cached.releaseInfo,
                                    contentLanguage = nextUp.info.contentLanguage ?: cached.contentLanguage
                                ))
                            } else nextUp
                        },
                        mode = continueWatchingSortMode,
                        nextUpFromFurthestEpisode = nextUpFromFurthestEpisode
                    )
                )
                val (normalMain, normalUpcoming) = splitUpcomingItems(
                    filterContinueWatchingForAge(normalItems),
                    continueWatchingSortMode
                )

                _uiState.update { state ->
                    // Don't overwrite cached CW with empty data while sources are still loading.
                    // Once remote progress is confirmed loaded (Nuvio Sync completed or Trakt
                    // responded), trust the empty result — items may have been deleted remotely.
                    val holdForRewatchClose = shouldHoldContinueWatchingDuringRewatchClose(
                        currentMain = state.continueWatchingItems,
                        currentUpcoming = state.upcomingItems,
                        incomingMain = normalMain,
                        incomingUpcoming = normalUpcoming,
                        rewatchClosePending = cwPendingRewatchCloseContentIds.isNotEmpty()
                    )
                    val shouldProtectCache = normalMain.isEmpty() && normalUpcoming.isEmpty() &&
                        state.continueWatchingItems.isNotEmpty() &&
                        !snapshot.hasLoadedRemoteProgress
                    val shouldPreventShrink = !snapshot.hasLoadedRemoteProgress &&
                        state.continueWatchingItems.isNotEmpty() &&
                        normalMain.size < state.continueWatchingItems.size
                    val next = if (holdForRewatchClose || shouldProtectCache || shouldPreventShrink) {
                        state
                    } else if (state.continueWatchingItems == normalMain && state.upcomingItems == normalUpcoming) {
                        state
                    } else {
                        state.copy(continueWatchingItems = normalMain, upcomingItems = normalUpcoming)
                    }
                    // Do not leave the CW row stuck in "updating..." indefinitely when a remote tracker
                    // (e.g. Trakt) fails or backs off; local progress and explicit user deletions are valid.
                    val cwReady = snapshot.hasLoadedRemoteProgress ||
                        !useTrackingProvider ||
                        !shouldProtectCache ||
                        pendingCwExplicitRemovals.isNotEmpty()
                    next.copy(notflixCwPhase = if (cwReady) NotflixRowPhase.READY else NotflixRowPhase.PENDING)
                }
                val displayedForDiagnostics = _uiState.value.continueWatchingItems + _uiState.value.upcomingItems
                viewModelScope.launch(Dispatchers.Default) {
                    SimklContinueWatchingDisplayLogger.log(
                        buildSimklCwDisplayDiagnosticReport(
                            displayedItems = displayedForDiagnostics,
                            liveProgress = items,
                            nextUpSeeds = nextUpSeeds,
                            watchedItems = allWatchedItems,
                            freshNextUpItems = nextUpItems,
                            olderResolvedNextUpItems = persistedOlderItems,
                            cachedNextUpItems = cachedNextUpItems,
                            preferFurthestEpisode = nextUpFromFurthestEpisode,
                            hasLoadedRemoteProgress = snapshot.hasLoadedRemoteProgress
                        )
                    )
                }
                debug.recordLightweightRendered(
                    count = normalItems.size,
                    elapsedMs = SystemClock.elapsedRealtime() - cycleStartMs
                )
                // Signal that the first CW cycle completed (items or confirmed empty).
                if (!_initialCwResolved.value) {
                    val hasRealData = normalItems.isNotEmpty() ||
                        !useTrackingProvider ||
                        items.isNotEmpty() ||
                        snapshot.hasLoadedRemoteProgress
                    if (hasRealData) {
                        _initialCwResolved.value = true
                    }
                }

                // Save lightweight CW snapshot to disk immediately so cache stays fresh
                // even if enrichment is cancelled by collectLatest.
                if (!useTrackingProvider || snapshot.hasLoadedRemoteProgress || normalItems.isNotEmpty()) {
                    // The rows are read now, while they are this cycle's. Read inside the job, after a
                    // switch and back (A -> B -> A) they could be B's and still pass the check below.
                    val currentItems = _uiState.value.continueWatchingItems + _uiState.value.upcomingItems
                    viewModelScope.launch(Dispatchers.IO) {
                        val brokenUrls = com.nuvio.tv.ui.components.brokenImageUrls
                        val ratingVisibility = layoutPreferenceDataStore.detailImdbRatingsVisibility.first()
                        val nextUpSnap = currentItems.mapNotNull { item ->
                            val nu = item as? ContinueWatchingItem.NextUp ?: return@mapNotNull null
                            val info = nu.info
                            com.nuvio.tv.data.local.CachedNextUpItem(
                                contentId = info.contentId, contentType = info.contentType, name = info.name,
                                poster = info.poster, backdrop = info.backdrop, logo = info.logo,
                                videoId = info.videoId, season = info.season, episode = info.episode,
                                episodeTitle = info.episodeTitle, episodeDescription = info.episodeDescription,
                                thumbnail = info.thumbnail?.takeIf { it !in brokenUrls },
                                released = info.released, hasAired = info.hasAired, airDateLabel = info.airDateLabel,
                                lastWatched = info.lastWatched, imdbRating = info.imdbRating, genres = info.genres,
                                releaseInfo = info.releaseInfo, sortTimestamp = info.sortTimestamp,
                                releaseTimestamp = info.releaseTimestamp, isReleaseAlert = info.isReleaseAlert,
                                isNewSeasonRelease = info.isNewSeasonRelease, seedSeason = info.seedSeason,
                                seedEpisode = info.seedEpisode, contentLanguage = info.contentLanguage,
                                ratingVisible = ratingVisibility.showEpisodeRating(isWatched = false),
                                ageRating = info.ageRating
                            )
                        }
                        val ipSnap = currentItems.mapNotNull { item ->
                            val ip = item as? ContinueWatchingItem.InProgress ?: return@mapNotNull null
                            val p = ip.progress
                            val isSeries = p.contentType.let { it == "series" || it == "anime" || it == "tv" }
                            com.nuvio.tv.data.local.CachedInProgressItem(
                                contentId = p.contentId, contentType = p.contentType, name = p.name,
                                poster = p.poster, backdrop = p.backdrop, logo = p.logo,
                                videoId = p.videoId, season = p.season, episode = p.episode,
                                episodeTitle = p.episodeTitle, position = p.position, duration = p.duration,
                                lastWatched = p.lastWatched, progressPercent = p.progressPercent,
                                episodeThumbnail = ip.episodeThumbnail?.takeIf { it !in brokenUrls },
                                episodeDescription = ip.episodeDescription, episodeImdbRating = ip.episodeImdbRating,
                                genres = ip.genres, releaseInfo = ip.releaseInfo,
                                contentLanguage = ip.contentLanguage,
                                ratingVisible = !isSeries || ratingVisibility.showEpisodeRating(isWatched = p.isCompleted()),
                                ageRating = ip.ageRating
                            )
                        }
                        if (profileManager.activeProfileId.value == pipelineProfileId) {
                            runCatching { cwEnrichmentCache.saveNextUpSnapshot(nextUpSnap, force = true, profileId = pipelineProfileId) }
                            runCatching { cwEnrichmentCache.saveInProgressSnapshot(ipSnap, force = true, profileId = pipelineProfileId) }
                        }
                    }
                }

                // Rich metadata only runs after the final lightweight CW list is visible.
                // If TMDB enrichment is enabled for CW, skip grace period to avoid
                // visible flash of addon data being replaced by TMDB data.
                debug.markPhase("enrichment-grace")
                val tmdbEnrichCw = currentTmdbSettings.enabled && currentTmdbSettings.enrichContinueWatching
                val enrichmentDelayMs = if (tmdbEnrichCw) 0L else remainingContinueWatchingEnrichmentGraceMs()
                debug.recordEnrichmentDelay(enrichmentDelayMs)
                if (enrichmentDelayMs > 0L) {
                    delay(enrichmentDelayMs)
                }

                debug.markPhase("enrich-visible-items")
                val enrichStartMs = SystemClock.elapsedRealtime()
                val changed = enrichVisibleContinueWatchingItems(
                    finalItems = normalItems,
                    debug = debug,
                    pipelineProfileId = pipelineProfileId
                )
                debug.recordEnrichmentComplete(
                    elapsedMs = SystemClock.elapsedRealtime() - enrichStartMs,
                    changed = changed
                )
                debug.markPhase("completed")
                debug.logSummary()
            } catch (cancelled: CancellationException) {
                debug.logSummary(cancelled = true)
                throw cancelled
            }
        }
    }
}

/** [read]'s result, or [default] when it fails. Cancellation is rethrown, never turned into [default]. */
private inline fun <T> readOrDefault(default: T, read: () -> T): T = try {
    read()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    default
}
