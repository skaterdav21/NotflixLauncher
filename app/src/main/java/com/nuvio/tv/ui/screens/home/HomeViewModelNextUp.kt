package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.domain.model.normalizeLanguageCode
import com.nuvio.tv.domain.model.countryToLanguageCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.util.Collections
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

internal fun HomeViewModel.shouldUseAsCompletedSeed(progress: WatchProgress): Boolean {
    if (isMalformedNextUpSeedContentId(progress.contentId)) return false
    return watchProgressRepository.shouldUseAsNextUpSeed(progress, System.currentTimeMillis())
}

internal data class CompletedEpisodeSeed(
    val season: Int,
    val episode: Int,
    val completedAt: Long
)

internal fun shouldTreatAsActiveInProgressForNextUpSuppression(
    progress: WatchProgress,
    completedSeeds: List<CompletedEpisodeSeed>,
    nextUpFromFurthestEpisode: Boolean
): Boolean {
    if (!shouldTreatAsInProgressForContinueWatching(progress)) return false
    val newerSeeds = completedSeeds.filter { seed -> seed.completedAt > progress.lastWatched }
    if (!nextUpFromFurthestEpisode) return newerSeeds.isEmpty()
    val progressSeason = progress.season ?: return true
    val progressEpisode = progress.episode ?: return true
    return newerSeeds.none { seed ->
        seed.season > progressSeason ||
            (seed.season == progressSeason && seed.episode >= progressEpisode)
    }
}

internal fun logNextUpDecision(message: String) {
    Unit
}

internal fun shouldTraceNextUpSeries(progress: WatchProgress): Boolean = false

private fun WatchProgress.toNextUpTraceString(): String {
    return buildString {
        append(name)
        append("(")
        append(contentId)
        append(") s=")
        append(season)
        append(" e=")
        append(episode)
        append(" src=")
        append(source)
        append(" last=")
        append(lastWatched)
        append(" pct=")
        append(progressPercent)
        append(" videoId=")
        append(videoId)
    }
}

private fun nextUpSeedSourceRank(progress: WatchProgress): Int {
    return when (progress.source) {
        WatchProgress.SOURCE_TRAKT_PLAYBACK -> 0
        WatchProgress.SOURCE_TRAKT_SHOW_PROGRESS -> 0
        WatchProgress.SOURCE_TRAKT_HISTORY -> 1
        WatchProgress.SOURCE_LOCAL -> 2
        else -> 4
    }
}

private fun isMalformedNextUpSeedContentId(contentId: String?): Boolean {
    val trimmed = contentId?.trim().orEmpty()
    if (trimmed.isEmpty()) return true
    return when (trimmed.lowercase(Locale.US)) {
        "tmdb", "imdb", "trakt", "tmdb:", "imdb:", "trakt:" -> true
        else -> false
    }
}

internal fun choosePreferredNextUpSeed(items: List<WatchProgress>, nextUpFromFurthestEpisode: Boolean = true): WatchProgress? {
    if (items.isEmpty()) return null
    val bestRank = items.minOf(::nextUpSeedSourceRank)
    return items
        .asSequence()
        .filter { nextUpSeedSourceRank(it) == bestRank }
        .maxWithOrNull(
            if (nextUpFromFurthestEpisode) {
                compareBy<WatchProgress>(
                    { it.season ?: -1 },
                    { it.episode ?: -1 },
                    { it.lastWatched }
                )
            } else {
                compareBy<WatchProgress>(
                    { it.lastWatched },
                    { it.season ?: -1 },
                    { it.episode ?: -1 }
                )
            }
        )
}

internal suspend fun HomeViewModel.buildLightweightNextUpItems(
    pipelineProfileId: Int,
    allProgress: List<WatchProgress>,
    nextUpSeeds: List<WatchProgress>,
    inProgressItems: List<ContinueWatchingItem.InProgress>,
    dismissedNextUp: Set<String>,
    showUnairedNextUp: Boolean,
    nextUpFromFurthestEpisode: Boolean = true,
    debug: CwDebugSession? = null,
    onPartialUpdate: suspend (List<ContinueWatchingItem.NextUp>) -> Unit = {}
): List<ContinueWatchingItem.NextUp> = coroutineScope {
    // Move seed filtering/grouping/sorting off the main thread.
    val noNextUpBefore = cwNoNextUpSeeds.toMap()
    val skippedNoNextUpIds = mutableSetOf<String>()
    val (latestCompletedBySeries, inProgressIds) = withContext(Dispatchers.Default) {
        val nowMs = System.currentTimeMillis()
        val completedSeedsByContent = allProgress
            .asSequence()
            .filter { isSeriesTypeCW(it.contentType) }
            .filter { it.contentId.isNotBlank() }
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

        val ipIds = inProgressItems
            .map { it.progress }
            .filter { progress ->
                shouldTreatAsActiveInProgressForNextUpSuppression(
                    progress = progress,
                    completedSeeds = completedSeedsByContent[progress.contentId].orEmpty(),
                    nextUpFromFurthestEpisode = nextUpFromFurthestEpisode
                )
            }
            .map { it.contentId }
            .toSet()

        val seeds = nextUpSeeds
            .filter { progress ->
                isSeriesTypeCW(progress.contentType) &&
                    progress.season != null &&
                    progress.episode != null &&
                    progress.season != 0 &&
                    shouldUseAsCompletedSeed(progress)
            }
            .groupBy { it.contentId }
            .mapNotNull { (_, items) ->
                if (items.any(::shouldTraceNextUpSeries)) {
                    val candidates = items
                        .sortedWith(
                            compareBy<WatchProgress> { nextUpSeedSourceRank(it) }
                                .thenByDescending { it.season ?: -1 }
                                .thenByDescending { it.episode ?: -1 }
                                .thenByDescending { it.lastWatched }
                        )
                        .joinToString(" || ") { it.toNextUpTraceString() }
                    logNextUpDecision("seed-group contentId=${items.first().contentId} candidates=$candidates")
                }
                val chosen = choosePreferredNextUpSeed(items, nextUpFromFurthestEpisode)
                if (chosen != null && shouldTraceNextUpSeries(chosen)) {
                    logNextUpDecision(
                        "seed-picked ${chosen.toNextUpTraceString()} rank=${nextUpSeedSourceRank(chosen)}"
                    )
                }
                chosen
            }
            .filter { it.contentId !in ipIds }
            .filter { progress ->
                nextUpDismissKey(progress.contentId, progress.season, progress.episode) !in dismissedNextUp
            }
            .sortedByDescending { it.lastWatched }
            // Skip seeds validated as "no next-up" ONLY if the seed hasn't changed.
            // The cache key includes season+episode, so a changed seed (user watched
            // a new episode) produces a cache miss and is always processed.
            .filter { progress ->
                val cacheKey = buildNextUpSeedCacheKey(progress, showUnairedNextUp)
                val inCache = synchronized(cwNextUpResolutionCache) {
                    cwNextUpResolutionCache.containsKey(cacheKey)
                }
                if (!inCache) {
                    // An earlier launch found no episode after this seed, so it is not looked
                    // up on every launch. The key holds the seed, so watching on is never skipped.
                    if (isNoNextUpStillConfirmed(noNextUpBefore[cacheKey], nowMs)) {
                        skippedNoNextUpIds += progress.contentId
                        return@filter false
                    }
                    return@filter true // cache miss — seed changed or first time
                }
                val cachedValue = synchronized(cwNextUpResolutionCache) {
                    cwNextUpResolutionCache[cacheKey]
                }
                if (cachedValue != null) return@filter true // positive hit — has next-up
                // Negative hit (no next-up) — skip if TTL is fresh
                !fullyWatchedSeriesIds.isSeriesValidationFresh(progress.contentId)
            }
            .take(CW_MAX_NEXT_UP_LOOKUPS)

        seeds to ipIds
    }

    logNextUpDecision(
        "seed candidates=${latestCompletedBySeries.joinToString { "${it.name}(${it.contentId}) s=${it.season} e=${it.episode}" }} " +
            "suppressedInProgress=${inProgressIds.joinToString()}"
    )

    if (latestCompletedBySeries.isEmpty()) {
        return@coroutineScope emptyList()
    }

    val lookupSemaphore = Semaphore(CW_MAX_NEXT_UP_CONCURRENCY)
    val mergeMutex = Mutex()
    val nextUpByContent = linkedMapOf<String, ContinueWatchingItem.NextUp>()
    val processedContentIds = Collections.synchronizedSet(mutableSetOf<String>())
    val resolvedSinceLastPublish = java.util.concurrent.atomic.AtomicInteger(0)
    // Batch partial updates: publish every N resolved items instead of after each one.
    val partialPublishBatchSize = (latestCompletedBySeries.size / 3).coerceIn(2, 8)

    val jobs = latestCompletedBySeries.map { progress ->
        launch(Dispatchers.IO) {
            lookupSemaphore.withPermit {
                processedContentIds.add(progress.contentId)
                // Remap seed from Trakt numbering to addon numbering (for anime).
                // Done here (after filters) so only ~5-10 seeds are remapped, not all 189.
                val remappedProgress = watchProgressRepository.prepareNextUpSeed(progress)
                val nextUp = buildNextUpItem(
                    progress = remappedProgress,
                    showUnairedNextUp = showUnairedNextUp,
                    pipelineProfileId = pipelineProfileId,
                    debug = debug
                ) ?: run {
                    // If meta was not available (network error, addon timeout),
                    // remove from processedContentIds so this series is NOT
                    // treated as "rejected". The cached CW snapshot will keep
                    // it visible until the next successful meta resolution.
                    val seedMeta = synchronized(cwMetaCache) {
                        cwMetaCache["${progress.contentType}:${progress.contentId}"]
                            ?: cwMetaCache["series:${progress.contentId}"]
                            ?: cwMetaCache["tv:${progress.contentId}"]
                    }
                    val metaResolved = seedMeta != null
                    if (!metaResolved) {
                        processedContentIds.remove(progress.contentId)
                    } else {
                        cwNoNextUpSeeds[buildNextUpSeedCacheKey(progress, showUnairedNextUp)] =
                            noNextUpRecheckAt(seedMeta?.earliestRevalidationMs(), System.currentTimeMillis())
                    }
                    logNextUpDecision("drop contentId=${progress.contentId} name=${progress.name} reason=buildNextUpItem-null metaResolved=$metaResolved")
                    return@withPermit
                }
                cwNoNextUpSeeds.remove(buildNextUpSeedCacheKey(progress, showUnairedNextUp))
                val fullyWatched = fullyWatchedSeriesIds.fullyWatchedSeriesIds.value
                if (progress.contentId in fullyWatched) {
                    // See [fullyWatchedNextUpAction] — never drop when a next episode exists.
                    when (fullyWatchedNextUpAction(nextUp.info.hasAired)) {
                        FullyWatchedNextUpAction.KEEP_AND_CLEAR_BADGE -> {
                            clearStaleFullyWatchedForAiredNextUp(
                                contentId = progress.contentId,
                                nextSeason = nextUp.info.season,
                                nextEpisode = nextUp.info.episode,
                                pipelineProfileId = pipelineProfileId
                            )
                            logNextUpDecision(
                                "keep contentId=${progress.contentId} name=${progress.name} " +
                                    "reason=aired-next-up-cleared-fully-watched-badge " +
                                    "next=${nextUp.info.season}x${nextUp.info.episode}"
                            )
                        }
                        FullyWatchedNextUpAction.KEEP_WITH_BADGE -> {
                            // Unaired countdown / new-season window: badge stays, item stays.
                        }
                    }
                }
                val shouldPublish: Boolean
                val partialItems = mergeMutex.withLock {
                    nextUpByContent[progress.contentId] = nextUp
                    val count = resolvedSinceLastPublish.incrementAndGet()
                    shouldPublish = count >= partialPublishBatchSize
                    if (shouldPublish) resolvedSinceLastPublish.set(0)
                    if (shouldPublish) nextUpByContent.values.toList() else emptyList()
                }
                if (shouldPublish) {
                    onPartialUpdate(partialItems)
                }
            }
        }
    }
    jobs.joinAll()

    // Store which contentIds were evaluated so olderToInclude can skip fully-watched series.
    // Seeds skipped as confirmed without a next episode count as evaluated, so the older series
    // scan does not look them up instead.
    synchronized(cwLastProcessedNextUpContentIds) {
        cwLastProcessedNextUpContentIds.clear()
        cwLastProcessedNextUpContentIds.addAll(processedContentIds)
        cwLastProcessedNextUpContentIds.addAll(skippedNoNextUpIds)
    }
    val persistNowMs = System.currentTimeMillis()
    cwNoNextUpSeeds.entries.removeIf { it.value <= persistNowMs }
    val noNextUpAfter = cwNoNextUpSeeds.toMap()
    if (
        noNextUpAfter != noNextUpBefore &&
        cwNoNextUpSeedsProfileId == pipelineProfileId &&
        profileManager.activeProfileId.value == pipelineProfileId
    ) {
        // The write outlives cancellation, so it names the profile the seeds were loaded for: a
        // switch while it waits for the cache must not move them into the new profile's file.
        withContext(NonCancellable) {
            runCatching { cwEnrichmentCache.saveNoNextUpSeeds(noNextUpAfter, profileId = pipelineProfileId) }
        }
    }

    nextUpByContent.values.toList()
}

internal suspend fun HomeViewModel.buildNextUpItem(
    progress: WatchProgress,
    showUnairedNextUp: Boolean,
    pipelineProfileId: Int,
    debug: CwDebugSession? = null
): ContinueWatchingItem.NextUp? {
    debug?.recordNextUpAttempt(progress)
    if (shouldTraceNextUpSeries(progress)) {
        logNextUpDecision(
            "build-start ${progress.toNextUpTraceString()} showUnaired=$showUnairedNextUp"
        )
    }
    val nextUp = findNextUpEpisodeFromMetaSeed(
        progress = progress,
        showUnairedNextUp = showUnairedNextUp,
        debug = debug
    ) ?: run {
        // Populate badge episode cache from meta that was already resolved by
        // findNextUpEpisodeFromMetaSeed — avoids duplicate meta fetch in badge pipeline.
        val cachedMeta = synchronized(cwMetaCache) {
            cwMetaCache["${progress.contentType}:${progress.contentId}"]
                ?: cwMetaCache["series:${progress.contentId}"]
                ?: cwMetaCache["tv:${progress.contentId}"]
        }
        if (cachedMeta != null) {
            val episodes = cachedMeta.watchableEpisodes()
                .mapNotNull { v -> v.season?.let { s -> v.episode?.let { e -> s to e } } }
                .toSet()
            val cacheKey = "series:${progress.contentId}"
            synchronized(cwBadgeEpisodeCache) {
                if (!cwBadgeEpisodeCache.containsKey(cacheKey)) {
                    cwBadgeEpisodeCache[cacheKey] = episodes
                }
            }
            cachedMeta.earliestRevalidationMs()?.let { ms ->
                cwBadgeNextSeasonMs[progress.contentId] = ms
            }
        }
        // Only mark as fully watched if meta was actually resolved (i.e. we
        // confirmed there is no next episode). When meta is unavailable
        // (network error, addon timeout) we must NOT treat the series as
        // fully watched — that would incorrectly remove it from Continue
        // Watching. The cached CW snapshot will keep it visible until the
        // next successful meta resolution.
        if (cachedMeta != null) {
            val nextContentMs = cwBadgeNextSeasonMs[progress.contentId]
            val deadline = nextContentMs
                ?: (System.currentTimeMillis() + 7L * 24 * 60 * 60 * 1000)
            fullyWatchedSeriesIds.updateIdsWithValidation(
                validatedIds = setOf(progress.contentId),
                profileId = pipelineProfileId,
                revalidateAt = mapOf(progress.contentId to deadline),
                forceValidation = true
            ) { ids -> ids }
        }
        return null
    }
    val seedMeta = resolveMetaForProgress(progress, cwMetaCache, debug)

    val name = progress.name.trim().takeIf { it.isNotEmpty() }
        ?: seedMeta?.name
        ?: progress.contentId
    val releaseState = resolveNextUpReleaseState(
        seedProgress = progress,
        nextSeason = nextUp.season,
        nextReleased = nextUp.released,
        hasAired = nextUp.hasAired
    )
    val nextUpVideo = seedMeta?.videos?.firstOrNull {
        it.season == nextUp.season && it.episode == nextUp.episode
    }
    val info = NextUpInfo(
        contentId = progress.contentId,
        contentType = progress.contentType,
        name = name,
        poster = progress.poster.normalizeImageUrl() ?: seedMeta?.poster.normalizeImageUrl(),
        backdrop = progress.backdrop.normalizeImageUrl() ?: seedMeta?.backdropUrl.normalizeImageUrl(),
        logo = progress.logo.normalizeImageUrl() ?: seedMeta?.logo.normalizeImageUrl(),
        videoId = nextUp.videoId,
        season = nextUp.season,
        episode = nextUp.episode,
        episodeTitle = nextUp.episodeTitle ?: nextUpVideo?.title,
        episodeDescription = nextUpVideo?.overview,
        thumbnail = nextUpVideo?.thumbnail.normalizeImageUrl(),
        released = nextUp.released,
        hasAired = nextUp.hasAired,
        airDateLabel = nextUp.airDateLabel,
        lastWatched = nextUp.lastWatched,
        imdbRating = null,
        genres = emptyList(),
        releaseInfo = null,
        sortTimestamp = releaseState.sortTimestamp,
        releaseTimestamp = releaseState.releaseTimestamp,
        isReleaseAlert = releaseState.isReleaseAlert,
        isNewSeasonRelease = releaseState.isNewSeasonRelease,
        seedSeason = progress.season,
        seedEpisode = progress.episode,
        contentLanguage = normalizeLanguageCode(seedMeta?.language) ?: countryToLanguageCode(seedMeta?.country),
        ageRating = seedMeta?.ageRating
    )
    logNextUpDecision(
        "built contentId=${progress.contentId} name=${progress.name} next=${nextUp.season}x${nextUp.episode} " +
            "videoId=${nextUp.videoId} lastWatched=${nextUp.lastWatched}"
    )
    return ContinueWatchingItem.NextUp(info)
}

internal fun buildNextUpSeedCacheKey(
    progress: WatchProgress,
    showUnairedNextUp: Boolean
): String {
    return buildString {
        append(progress.contentId.trim())
        append("|")
        append(progress.season ?: -1)
        append("|")
        append(progress.episode ?: -1)
        append("|unaired=")
        append(showUnairedNextUp)
        if (progress.excludedNextUpSeasons.isNotEmpty()) {
            append("|excluded=")
            append(progress.excludedNextUpSeasons.sorted().joinToString(","))
        }
    }
}

internal fun NextUpInfo.toProgressSeed(): WatchProgress {
    return WatchProgress(
        contentId = contentId,
        contentType = contentType,
        name = name,
        poster = poster,
        backdrop = backdrop,
        logo = logo,
        videoId = videoId,
        season = seedSeason ?: season,
        episode = seedEpisode ?: episode,
        episodeTitle = episodeTitle,
        position = 1L,
        duration = 1L,
        lastWatched = lastWatched
    )
}
