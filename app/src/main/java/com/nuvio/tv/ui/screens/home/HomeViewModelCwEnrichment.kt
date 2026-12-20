package com.nuvio.tv.ui.screens.home

import android.os.SystemClock
import com.nuvio.tv.data.local.hiddenTitleKey
import com.nuvio.tv.core.util.isEpisodeReleaseAired
import com.nuvio.tv.core.util.parseEpisodeReleaseInstant
import com.nuvio.tv.core.util.selectEpisodeReleaseValue
import com.nuvio.tv.data.repository.AddonEpisodeAirDate
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.domain.model.normalizeLanguageCode
import com.nuvio.tv.domain.model.countryToLanguageCode
import com.nuvio.tv.ui.util.formatEpisodeAirDateLabel
import com.nuvio.tv.ui.util.parseEpisodeReleaseDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.time.LocalDate
import java.time.ZoneId
import com.nuvio.tv.core.tmdb.fetchEpisodeEnrichment

internal suspend fun HomeViewModel.enrichVisibleContinueWatchingItems(
    finalItems: List<ContinueWatchingItem>,
    debug: CwDebugSession? = null,
    pipelineProfileId: Int
): Boolean = coroutineScope {
    if (finalItems.isEmpty()) return@coroutineScope false

    val metaCache = cwMetaCache
    val enrichmentSemaphore = Semaphore(CW_MAX_ENRICHMENT_CONCURRENCY)
    val enrichedItems = finalItems
        .mapIndexed { index, item ->
            async(Dispatchers.IO) {
                enrichmentSemaphore.withPermit {
                    index to when (item) {
                        is ContinueWatchingItem.InProgress -> {
                            val overlay = cwEnrichedInProgressOverlay[item.progress.contentId]
                            if (overlay != null &&
                                overlay.progress.videoId == item.progress.videoId &&
                                overlay.progress.season == item.progress.season &&
                                overlay.progress.episode == item.progress.episode
                            ) {
                                overlay.copy(
                                    progress = overlay.progress.copy(
                                        position = item.progress.position,
                                        duration = item.progress.duration,
                                        lastWatched = item.progress.lastWatched,
                                        progressPercent = item.progress.progressPercent
                                    )
                                )
                            } else {
                                enrichInProgressItem(item, metaCache, debug)
                            }
                        }
                        is ContinueWatchingItem.NextUp -> {
                            val overlay = reusableNextUpOverlay(
                                overlay = cwEnrichedNextUpOverlay[item.info.contentId],
                                item = item.info,
                                seededFromDisk = item.info.contentId in cwDiskSeededNextUpOverlayIds
                            )
                            if (overlay != null) {
                                // Recalculate hasAired/isReleaseAlert from current time
                                val freshHasAired = hasEpisodeAired(overlay.released, fallback = overlay.hasAired)
                                if (freshHasAired != overlay.hasAired) {
                                    val releaseTimestamp = parseEpisodeReleaseInstant(overlay.released)?.toEpochMilli()
                                    val nowMs = System.currentTimeMillis()
                                    val sixtyDaysMs = 60L * 24 * 60 * 60 * 1000
                                    val isReleaseAlert = freshHasAired &&
                                        releaseTimestamp != null &&
                                        releaseTimestamp > overlay.lastWatched &&
                                        (nowMs - releaseTimestamp) < sixtyDaysMs
                                    val isNewSeasonRelease = isReleaseAlert &&
                                        overlay.seedSeason != null &&
                                        overlay.season != overlay.seedSeason
                                    val updatedOverlay = overlay.copy(
                                        hasAired = freshHasAired,
                                        airDateLabel = if (freshHasAired) null else overlay.airDateLabel,
                                        sortTimestamp = if (isReleaseAlert && releaseTimestamp != null) releaseTimestamp else overlay.lastWatched,
                                        releaseTimestamp = releaseTimestamp,
                                        isReleaseAlert = isReleaseAlert,
                                        isNewSeasonRelease = isNewSeasonRelease
                                    )
                                    cwEnrichedNextUpOverlay[item.info.contentId] = updatedOverlay
                                    item.copy(info = updatedOverlay)
                                } else {
                                    item.copy(info = overlay)
                                }
                            } else {
                                enrichNextUpItem(item, metaCache, debug).also { enriched ->
                                    // Once enriched in this session the overlay can be reused, like
                                    // one produced by an earlier cycle. Not when the meta is missing
                                    // (the item comes back unchanged), so it is tried again.
                                    if (enriched !== item) {
                                        cwEnrichedNextUpOverlay[enriched.info.contentId] = enriched.info
                                        cwDiskSeededNextUpOverlayIds -= enriched.info.contentId
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        .awaitAll()
        .sortedBy { it.first }
        .map { it.second }

    // Re-sort if any sortTimestamp changed during enrichment (e.g. release alert
    // detected after TMDB provided a more accurate release date).
    val sortChanged = enrichedItems.zip(finalItems).any { (enriched, original) ->
        val enrichedTs = when (enriched) {
            is ContinueWatchingItem.InProgress -> enriched.progress.lastWatched
            is ContinueWatchingItem.NextUp -> enriched.info.sortTimestamp
        }
        val originalTs = when (original) {
            is ContinueWatchingItem.InProgress -> original.progress.lastWatched
            is ContinueWatchingItem.NextUp -> original.info.sortTimestamp
        }
        enrichedTs != originalTs
    }
    val sortedEnrichedItems = if (sortChanged) {
        sortContinueWatchingItems(enrichedItems, continueWatchingSortMode)
    } else {
        enrichedItems
    }

    if (sortedEnrichedItems == finalItems) return@coroutineScope false

    // Save enriched next-up info to in-memory overlay so the next CW cycle's
    // cached/partial/normal emissions use enriched data from the start,
    // preventing title/thumbnail flickering between addon and TMDB values.
    sortedEnrichedItems.forEach { item ->
        when (item) {
            is ContinueWatchingItem.NextUp -> {
                cwEnrichedNextUpOverlay[item.info.contentId] = item.info
                cwDiskSeededNextUpOverlayIds -= item.info.contentId
            }
            is ContinueWatchingItem.InProgress -> {
                cwEnrichedInProgressOverlay[item.progress.contentId] = item
            }
        }
    }

    val mergedEnrichedItems = mergeConcurrentContinueWatchingEnrichment(
        currentItems = _uiState.value.continueWatchingItems + _uiState.value.upcomingItems,
        originalItems = finalItems,
        enrichedItems = enrichedItems
    )
    val allowedMergedItems = filterContinueWatchingForAge(
        sortContinueWatchingItems(mergedEnrichedItems, continueWatchingSortMode)
    )
    val (enrichedMain, enrichedUpcoming) = splitUpcomingItems(
        allowedMergedItems,
        continueWatchingSortMode
    )
    _uiState.update { state ->
        if (state.continueWatchingItems == enrichedMain && state.upcomingItems == enrichedUpcoming) {
            state
        } else {
            state.copy(continueWatchingItems = enrichedMain, upcomingItems = enrichedUpcoming)
        }
    }
    persistLocalContinueWatchingMetadata(
        originalItems = finalItems,
        enrichedItems = sortedEnrichedItems,
        pipelineProfileId = pipelineProfileId
    )
    true
}

private suspend fun HomeViewModel.enrichInProgressItem(
    item: ContinueWatchingItem.InProgress,
    metaCache: MutableMap<String, CwMetaSummary?>,
    debug: CwDebugSession? = null
): ContinueWatchingItem.InProgress = coroutineScope {
    val shouldEnrichTmdb = currentTmdbSettings.enabled && currentTmdbSettings.enrichContinueWatching

    // Start TMDB ID resolve early (cache hit = instant, cache miss = network)
    val tmdbIdDeferred = if (shouldEnrichTmdb) {
        async(Dispatchers.IO) {
            val cacheKey = "${item.progress.contentType}:${item.progress.contentId}"
            synchronized(cwTmdbIdCache) { cwTmdbIdCache[cacheKey] }
                ?: runCatching { tmdbService.ensureTmdbId(item.progress.contentId, item.progress.contentType) }.getOrNull()
        }
    } else null

    val meta = resolveMetaForProgress(item.progress, metaCache, debug)
    if (meta == null) {
        return@coroutineScope item
    }
    val video = resolveVideoForProgress(item.progress, meta)
    val genres = meta.genres.take(3)
    val releaseInfo = meta.releaseInfo?.takeIf { it.isNotBlank() }
    val tmdbData = if (shouldEnrichTmdb) {
        // Use early-resolved TMDB ID if available, otherwise fall back to full resolve
        val earlyTmdbId = tmdbIdDeferred?.await()
        if (earlyTmdbId != null) {
            // Cache the early result
            val cacheKey = "${item.progress.contentType}:${item.progress.contentId}"
            synchronized(cwTmdbIdCache) { cwTmdbIdCache[cacheKey] = earlyTmdbId }
        }
        resolveContinueWatchingTmdbData(
            progress = item.progress,
            meta = meta,
            season = item.progress.season ?: 1,
            episode = item.progress.episode ?: 1,
            debug = debug
        )
    } else null
    val imdbRating = tmdbData?.rating?.toFloat() ?: meta.imdbRating

    // Fetch episode rating: external wins over addon (same as detail screen).
    val episodeRating = if (isSeriesTypeCW(item.progress.contentType) &&
        item.progress.season != null && item.progress.episode != null
    ) {
        val addonRating = resolveVideoForProgress(item.progress, meta)?.rating?.toFloat()
        val externalRating = run {
            val imdbId = extractImdbIdFromContentId(item.progress.contentId)
            val tmdbIdStr = runCatching { tmdbService.ensureTmdbId(item.progress.contentId, item.progress.contentType) }.getOrNull()
            val tmdbIdInt = tmdbIdStr?.toIntOrNull()
            if (imdbId != null || tmdbIdInt != null) {
                runCatching {
                    imdbEpisodeRatingsRepository.getEpisodeRatings(imdbId, tmdbIdInt, meta.videos.map { AddonEpisodeAirDate(it.season, it.episode, it.released) })
                }.getOrNull()?.get(item.progress.season!! to item.progress.episode!!)?.toFloat()
            } else null
        }
        externalRating ?: addonRating
    } else null

    val settings = currentTmdbSettings
    item.copy(
        progress = item.progress.copy(
            videoId = if (item.progress.source != WatchProgress.SOURCE_LOCAL && video != null) {
                video.id.takeIf { it.isNotBlank() } ?: item.progress.videoId
            } else {
                item.progress.videoId
            },
            name = if (settings.useBasicInfo) tmdbData?.name ?: meta.name else meta.name,
            poster = item.progress.poster ?: meta.poster.normalizeImageUrl() ?: if (settings.useArtwork) tmdbData?.poster.normalizeImageUrl() else null,
            backdrop = if (settings.useArtwork) tmdbData?.backdrop.normalizeImageUrl() ?: meta.backdropUrl.normalizeImageUrl() ?: item.progress.backdrop else meta.backdropUrl.normalizeImageUrl() ?: item.progress.backdrop,
            logo = if (settings.useArtwork) tmdbData?.logo.normalizeImageUrl() ?: meta.logo.normalizeImageUrl() ?: item.progress.logo else meta.logo.normalizeImageUrl() ?: item.progress.logo,
            episodeTitle = if (settings.useEpisodes) tmdbData?.episodeTitle
                ?: video?.title?.takeIf { it.isNotBlank() }
                ?: item.progress.episodeTitle
            else video?.title?.takeIf { it.isNotBlank() } ?: item.progress.episodeTitle
        ),
        episodeDescription = if (settings.useEpisodes) tmdbData?.overview
            ?: video?.overview?.takeIf { it.isNotBlank() }
            ?: meta.description?.takeIf { it.isNotBlank() }
            ?: item.episodeDescription
        else video?.overview?.takeIf { it.isNotBlank() }
            ?: meta.description?.takeIf { it.isNotBlank() }
            ?: item.episodeDescription,
        episodeThumbnail = if (settings.useEpisodes) tmdbData?.thumbnail ?: video?.thumbnail.normalizeImageUrl() ?: item.episodeThumbnail else video?.thumbnail.normalizeImageUrl() ?: item.episodeThumbnail,
        episodeImdbRating = if (isSeriesTypeCW(item.progress.contentType)) episodeRating else if (settings.useBasicInfo) imdbRating else meta.imdbRating,
        genres = genres,
        releaseInfo = releaseInfo,
        contentLanguage = tmdbData?.contentLanguage
            ?: normalizeLanguageCode(meta.language)
            ?: countryToLanguageCode(meta.country)
            ?: item.contentLanguage,
        ageRating = item.ageRating ?: meta.ageRating
    )
}

internal suspend fun HomeViewModel.enrichPremiereNextUpItem(
    item: ContinueWatchingItem.NextUp,
    selectVideo: (CwMetaSummary) -> CwVideoSummary?
): ContinueWatchingItem.NextUp = enrichNextUpItem(item, cwMetaCache, selectVideo = selectVideo)

private suspend fun HomeViewModel.enrichNextUpItem(
    item: ContinueWatchingItem.NextUp,
    metaCache: MutableMap<String, CwMetaSummary?>,
    debug: CwDebugSession? = null,
    selectVideo: ((CwMetaSummary) -> CwVideoSummary?)? = null
): ContinueWatchingItem.NextUp = coroutineScope {
    val progressSeed = item.info.toProgressSeed()
    val shouldEnrichTmdb = currentTmdbSettings.enabled && currentTmdbSettings.enrichContinueWatching

    // Start TMDB ID resolve early (cache hit = instant, cache miss = network)
    val tmdbIdDeferred = if (shouldEnrichTmdb) {
        async(Dispatchers.IO) {
            val cacheKey = "${progressSeed.contentType}:${progressSeed.contentId}"
            synchronized(cwTmdbIdCache) { cwTmdbIdCache[cacheKey] }
                ?: runCatching { tmdbService.ensureTmdbId(progressSeed.contentId, progressSeed.contentType) }.getOrNull()
        }
    } else null

    val meta = resolveMetaForProgress(progressSeed, metaCache, debug) ?: return@coroutineScope item
    val video = selectVideo?.invoke(meta) ?: resolveNextUpVideoFromMeta(progressSeed, meta)

    val tmdbData = if (shouldEnrichTmdb) {
        val earlyTmdbId = tmdbIdDeferred?.await()
        if (earlyTmdbId != null) {
            val cacheKey = "${progressSeed.contentType}:${progressSeed.contentId}"
            synchronized(cwTmdbIdCache) { cwTmdbIdCache[cacheKey] = earlyTmdbId }
        }
        resolveContinueWatchingTmdbData(
            progress = progressSeed,
            meta = meta,
            season = video?.season ?: item.info.season,
            episode = video?.episode ?: item.info.episode,
            debug = debug
        )
    } else {
        null
    }
    val released = selectEpisodeReleaseValue(
        addonReleased = com.nuvio.tv.livetv.calendar.CalendarHomeFeed.releaseFor(
            item.info.contentId, video?.season ?: item.info.season, video?.episode ?: item.info.episode,
            video?.released ?: item.info.released
        ),
        tmdbAirDate = tmdbData?.airDate,
        useTmdbReleaseDates = false
    )
    val releaseDate = parseEpisodeReleaseDate(released)
    val todayLocal = LocalDate.now(ZoneId.systemDefault())
    val hasAired = hasEpisodeAired(released, fallback = item.info.hasAired)
    val releaseState = resolveNextUpReleaseState(
        seedProgress = progressSeed,
        nextSeason = video?.season ?: item.info.season,
        nextReleased = released,
        hasAired = hasAired
    )

    // Fetch episode rating: external wins over addon (same as detail screen).
    val episodeRating = run {
        val s = video?.season ?: item.info.season
        val e = video?.episode ?: item.info.episode
        val addonRating = video?.rating?.toFloat()
        val externalRating = run {
            val imdbId = extractImdbIdFromContentId(item.info.contentId)
            val tmdbIdStr = runCatching { tmdbService.ensureTmdbId(item.info.contentId, item.info.contentType) }.getOrNull()
            val tmdbIdInt = tmdbIdStr?.toIntOrNull()
            if (imdbId != null || tmdbIdInt != null) {
                runCatching {
                    imdbEpisodeRatingsRepository.getEpisodeRatings(imdbId, tmdbIdInt, meta.videos.map { AddonEpisodeAirDate(it.season, it.episode, it.released) })
                }.getOrNull()?.get(s to e)?.toFloat()
            } else null
        }
        externalRating ?: addonRating
    }

    val settings = currentTmdbSettings
    val enrichedInfo = item.info.copy(
        name = if (settings.useBasicInfo) tmdbData?.name ?: meta.name else meta.name,
        poster = item.info.poster ?: meta.poster.normalizeImageUrl() ?: if (settings.useArtwork) tmdbData?.poster else null,
        backdrop = if (settings.useArtwork) tmdbData?.backdrop ?: meta.backdropUrl.normalizeImageUrl() ?: item.info.backdrop else meta.backdropUrl.normalizeImageUrl() ?: item.info.backdrop,
        logo = if (settings.useArtwork) tmdbData?.logo ?: meta.logo.normalizeImageUrl() ?: item.info.logo else meta.logo.normalizeImageUrl() ?: item.info.logo,
        season = video?.season ?: item.info.season,
        episode = video?.episode ?: item.info.episode,
        videoId = video?.id?.takeIf { it.isNotBlank() } ?: item.info.videoId,
        episodeTitle = if (settings.useEpisodes) tmdbData?.episodeTitle
            ?: video?.title?.takeIf { it.isNotBlank() }
            ?: item.info.episodeTitle
        else video?.title?.takeIf { it.isNotBlank() } ?: item.info.episodeTitle,
        episodeDescription = if (settings.useEpisodes) tmdbData?.overview
            ?: video?.overview?.takeIf { it.isNotBlank() }
            ?: item.info.episodeDescription
        else video?.overview?.takeIf { it.isNotBlank() } ?: item.info.episodeDescription,
        thumbnail = if (settings.useEpisodes) tmdbData?.thumbnail ?: video?.thumbnail.normalizeImageUrl() ?: item.info.thumbnail else video?.thumbnail.normalizeImageUrl() ?: item.info.thumbnail,
        released = released,
        hasAired = hasAired,
        airDateLabel = if (hasAired || releaseDate == null) null else formatEpisodeAirDateLabel(releaseDate),
        genres = meta.genres.take(3).ifEmpty { item.info.genres },
        releaseInfo = meta.releaseInfo?.takeIf { it.isNotBlank() } ?: item.info.releaseInfo,
        sortTimestamp = releaseState.sortTimestamp,
        releaseTimestamp = releaseState.releaseTimestamp,
        isReleaseAlert = releaseState.isReleaseAlert,
        isNewSeasonRelease = releaseState.isNewSeasonRelease,
        contentLanguage = tmdbData?.contentLanguage
            ?: normalizeLanguageCode(meta.language)
            ?: countryToLanguageCode(meta.country)
            ?: item.info.contentLanguage,
        imdbRating = episodeRating,
        ageRating = item.info.ageRating ?: meta.ageRating
    )
    if (shouldTraceNextUpSeries(progressSeed)) {
        logNextUpDecision(
            "enrich-result contentId=${item.info.contentId} seed=${item.info.seedSeason}x${item.info.seedEpisode} " +
                "initial=${item.info.season}x${item.info.episode} final=${enrichedInfo.season}x${enrichedInfo.episode} " +
                "released=${enrichedInfo.released} hasAired=${enrichedInfo.hasAired} title=${enrichedInfo.episodeTitle}"
        )
    }
    item.copy(info = enrichedInfo)
}

/** Applies enriched overlay from the previous enrichment cycle to avoid
 *  flickering between addon meta and TMDB-enriched values during fresh builds. */
internal suspend fun HomeViewModel.applyContinueWatchingEnrichmentOverlay(
    items: List<ContinueWatchingItem>
): List<ContinueWatchingItem> {
    if (cwEnrichedNextUpOverlay.isEmpty() && cwEnrichedInProgressOverlay.isEmpty()) return items
    return withContext(Dispatchers.Default) {
        var sortChanged = false
        val mapped = items.map { item ->
            when (item) {
                is ContinueWatchingItem.NextUp -> {
                    val overlay = cwEnrichedNextUpOverlay[item.info.contentId]
                    if (overlay == null) {
                        // A card that was in progress before it moved on keeps its series fields too.
                        val inProgress = cwEnrichedInProgressOverlay[item.info.contentId] ?: return@map item
                        return@map item.copy(info = item.info.withSeriesFieldsFrom(inProgress))
                    }
                    if (overlay.season != item.info.season || overlay.episode != item.info.episode) {
                        // The card moved on to another episode. The overlay stays until that episode
                        // is enriched, so every emission until then keeps the series fields.
                        return@map item.copy(info = item.info.withSeriesFieldsFrom(overlay))
                    }
                    // Recalculate hasAired from current time so stale overlays
                    // don't keep episodes stuck in "upcoming".
                    val freshHasAired = hasEpisodeAired(overlay.released, fallback = overlay.hasAired)
                    val effectiveOverlay = if (freshHasAired != overlay.hasAired) {
                        val releaseTimestamp = parseEpisodeReleaseInstant(overlay.released)?.toEpochMilli()
                        val nowMs = System.currentTimeMillis()
                        val sixtyDaysMs = 60L * 24 * 60 * 60 * 1000
                        val isReleaseAlert = freshHasAired &&
                            releaseTimestamp != null &&
                            releaseTimestamp > overlay.lastWatched &&
                            (nowMs - releaseTimestamp) < sixtyDaysMs
                        val isNewSeasonRelease = isReleaseAlert &&
                            overlay.seedSeason != null &&
                            overlay.season != overlay.seedSeason
                        val updated = overlay.copy(
                            hasAired = freshHasAired,
                            airDateLabel = if (freshHasAired) null else overlay.airDateLabel,
                            sortTimestamp = if (isReleaseAlert && releaseTimestamp != null) releaseTimestamp else overlay.lastWatched,
                            releaseTimestamp = releaseTimestamp,
                            isReleaseAlert = isReleaseAlert,
                            isNewSeasonRelease = isNewSeasonRelease
                        )
                        cwEnrichedNextUpOverlay[item.info.contentId] = updated
                        updated
                    } else {
                        overlay
                    }
                    if (effectiveOverlay.sortTimestamp != item.info.sortTimestamp) sortChanged = true
                    item.copy(info = item.info.copy(
                        name = effectiveOverlay.name.takeIf { it.isNotBlank() } ?: item.info.name,
                        episodeTitle = effectiveOverlay.episodeTitle ?: item.info.episodeTitle,
                        episodeDescription = effectiveOverlay.episodeDescription ?: item.info.episodeDescription,
                        thumbnail = effectiveOverlay.thumbnail ?: item.info.thumbnail,
                        poster = effectiveOverlay.poster ?: item.info.poster,
                        backdrop = effectiveOverlay.backdrop ?: item.info.backdrop,
                        logo = effectiveOverlay.logo ?: item.info.logo,
                        imdbRating = effectiveOverlay.imdbRating ?: item.info.imdbRating,
                        genres = effectiveOverlay.genres.ifEmpty { item.info.genres },
                        releaseInfo = effectiveOverlay.releaseInfo ?: item.info.releaseInfo,
                        sortTimestamp = effectiveOverlay.sortTimestamp,
                        isReleaseAlert = effectiveOverlay.isReleaseAlert,
                        isNewSeasonRelease = effectiveOverlay.isNewSeasonRelease,
                        hasAired = effectiveOverlay.hasAired,
                        airDateLabel = effectiveOverlay.airDateLabel ?: item.info.airDateLabel,
                        releaseTimestamp = effectiveOverlay.releaseTimestamp ?: item.info.releaseTimestamp,
                        contentLanguage = effectiveOverlay.contentLanguage ?: item.info.contentLanguage,
                        mdbListRatings = effectiveOverlay.mdbListRatings ?: item.info.mdbListRatings
                    ))
                }
                is ContinueWatchingItem.InProgress -> {
                    val overlay = cwEnrichedInProgressOverlay[item.progress.contentId] ?: return@map item
                    if (overlay.progress.season != item.progress.season || overlay.progress.episode != item.progress.episode) return@map item
                    item.copy(
                        progress = item.progress.copy(
                            name = overlay.progress.name.takeIf { it.isNotBlank() } ?: item.progress.name,
                            poster = overlay.progress.poster ?: item.progress.poster,
                            backdrop = overlay.progress.backdrop ?: item.progress.backdrop,
                            logo = overlay.progress.logo ?: item.progress.logo,
                            episodeTitle = overlay.progress.episodeTitle ?: item.progress.episodeTitle
                        ),
                        episodeThumbnail = overlay.episodeThumbnail ?: item.episodeThumbnail,
                        episodeDescription = overlay.episodeDescription ?: item.episodeDescription,
                        episodeImdbRating = overlay.episodeImdbRating ?: item.episodeImdbRating,
                        genres = overlay.genres.ifEmpty { item.genres },
                        releaseInfo = overlay.releaseInfo ?: item.releaseInfo,
                        contentLanguage = overlay.contentLanguage ?: item.contentLanguage,
                        mdbListRatings = overlay.mdbListRatings ?: item.mdbListRatings
                    )
                }
            }
        }
        if (sortChanged) sortContinueWatchingItems(mapped, continueWatchingSortMode) else mapped
    }
}

/**
 * Clears a stale "fully watched" checkmark after Continue Watching resolves an
 * aired next episode the user has not watched yet (typical mid-season drop day).
 *
 * Also injects that episode into the badge episode cache so a later
 * [publishBadgeUpdate] pass does not re-add the badge from a stale aired list.
 */
internal fun HomeViewModel.clearStaleFullyWatchedForAiredNextUp(
    contentId: String,
    nextSeason: Int?,
    nextEpisode: Int?,
    pipelineProfileId: Int
) {
    val toRemove = buildSet {
        add(contentId)
        if (contentId.startsWith("tt")) {
            tmdbService.cachedTmdbId(contentId)?.let { tmdbId ->
                add("tmdb:$tmdbId")
            }
        }
    }
    val current = fullyWatchedSeriesIds.fullyWatchedSeriesIds.value
    if (toRemove.any { it in current }) {
        fullyWatchedSeriesIds.updateWithValidation(
            ids = current - toRemove,
            validatedIds = toRemove,
            revalidateAt = toRemove.associateWith { Long.MAX_VALUE },
            profileId = pipelineProfileId
        )
    }
    synchronized(cwBadgeEpisodeCache) {
        listOf("series:$contentId", "tv:$contentId").forEach { key ->
            val existing = cwBadgeEpisodeCache[key] ?: return@forEach
            mergeAiredNextEpisodeIntoBadgeCache(existing, nextSeason, nextEpisode)?.let {
                cwBadgeEpisodeCache[key] = it
            }
        }
        // If only the tv: key was populated, mirror onto series: for publishBadgeUpdate.
        val seriesKey = "series:$contentId"
        if (!cwBadgeEpisodeCache.containsKey(seriesKey)) {
            val fromTv = cwBadgeEpisodeCache["tv:$contentId"]
            mergeAiredNextEpisodeIntoBadgeCache(fromTv, nextSeason, nextEpisode)?.let {
                cwBadgeEpisodeCache[seriesKey] = it
            }
        }
    }
}

/**
 * Determines whether an episode has actually aired by comparing the full release
 * instant when available. Date-only metadata becomes available on its local calendar day.
 */
internal fun hasEpisodeAired(raw: String?, fallback: Boolean = true): Boolean {
    return isEpisodeReleaseAired(raw) ?: fallback
}

private suspend fun HomeViewModel.resolveContinueWatchingTmdbData(
    progress: WatchProgress,
    meta: CwMetaSummary,
    season: Int,
    episode: Int,
    debug: CwDebugSession? = null
): NextUpTmdbData? {
    if (!currentTmdbSettings.enabled) return null
    val tmdbId = resolveTmdbIdForNextUp(progress, meta, debug) ?: return null
    val language = currentTmdbSettings.language

    if (!isSeriesTypeCW(progress.contentType)) {
        val startedAtMs = SystemClock.elapsedRealtime()
        val mdbEnabled = mdbListRepository.isAvailable(currentMdbListSettings)
        val (movieMeta, mdbImdbRating) = coroutineScope {
            val movieDeferred = async {
                runCatching {
                    tmdbMetadataService.fetchEnrichment(
                        tmdbId = tmdbId,
                        contentType = ContentType.MOVIE,
                        language = language
                    )
                }.getOrNull()
            }
            val mdbDeferred = if (mdbEnabled) async {
                runCatching { mdbListRepository.getImdbRatingForItem(progress.contentId, progress.contentType) }.getOrNull()
            } else null
            movieDeferred.await() to mdbDeferred?.await()
        }
        debug?.recordTmdbCall(
            kind = "in-progress-movie-enrichment",
            elapsedMs = SystemClock.elapsedRealtime() - startedAtMs,
            success = movieMeta != null
        )
        return movieMeta?.let {
            NextUpTmdbData(
                thumbnail = null,
                backdrop = it.backdrop.normalizeImageUrl(),
                poster = it.poster.normalizeImageUrl(),
                logo = it.logo.normalizeImageUrl(),
                name = it.localizedTitle?.trim()?.takeIf { t -> t.isNotEmpty() },
                episodeTitle = null,
                airDate = null,
                overview = it.description?.trim()?.takeIf { t -> t.isNotEmpty() },
                showDescription = null,
                rating = mdbImdbRating ?: it.rating,
                contentLanguage = it.language
            )
        }
    }

    val episodeStartedAtMs = SystemClock.elapsedRealtime()

    val (episodeMeta, showMeta) = coroutineScope {
        val episodeDeferred = async {
            runCatching {
                tmdbMetadataService.fetchEpisodeEnrichment(
                    tmdbId = tmdbId,
                    seasonNumbers = listOf(season),
                    language = language
                )[season to episode]
            }.getOrNull()
        }
        val showDeferred = async {
            runCatching {
                tmdbMetadataService.fetchEnrichment(
                    tmdbId = tmdbId,
                    contentType = ContentType.SERIES,
                    language = language
                )
            }.getOrNull()
        }
        episodeDeferred.await() to showDeferred.await()
    }

    debug?.recordTmdbCall(
        kind = "next-up-episode-enrichment",
        elapsedMs = SystemClock.elapsedRealtime() - episodeStartedAtMs,
        success = episodeMeta != null
    )
    debug?.recordTmdbCall(
        kind = "next-up-show-enrichment",
        elapsedMs = SystemClock.elapsedRealtime() - episodeStartedAtMs,
        success = showMeta != null
    )
    val fallback = NextUpTmdbData(
        thumbnail = episodeMeta?.thumbnail.normalizeImageUrl(),
        backdrop = showMeta?.backdrop.normalizeImageUrl(),
        poster = showMeta?.poster.normalizeImageUrl(),
        logo = showMeta?.logo.normalizeImageUrl(),
        name = showMeta?.localizedTitle?.trim()?.takeIf { it.isNotEmpty() },
        episodeTitle = episodeMeta?.title?.trim()?.takeIf { it.isNotEmpty() },
        airDate = episodeMeta?.airDate?.trim()?.takeIf { it.isNotEmpty() },
        overview = episodeMeta?.overview?.trim()?.takeIf { it.isNotEmpty() },
        showDescription = showMeta?.description?.trim()?.takeIf { it.isNotEmpty() },
        rating = showMeta?.rating,
        contentLanguage = showMeta?.language
    )

    return if (
        fallback.thumbnail == null &&
        fallback.backdrop == null &&
        fallback.poster == null &&
        fallback.airDate == null &&
        fallback.overview == null
    ) {
        null
    } else {
        fallback
    }
}
