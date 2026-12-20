package com.nuvio.tv.ui.screens.collection

import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.data.trailer.matchesNotflixTrailerLanguage
import com.nuvio.tv.domain.model.RatingSource
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.core.build.AppFeaturePolicy
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.domain.model.FolderViewMode
import com.nuvio.tv.domain.model.HomeLayout
import com.nuvio.tv.domain.model.MetaPreview
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

fun FolderDetailViewModel.onItemFocused(item: MetaPreview, allowTrailerRetry: Boolean = true) {
    // Clear enriching for previous item immediately.
    if (_enrichingItemId.value != null && _enrichingItemId.value != item.id) {
        _enrichingItemId.value = null
    }
    if (item.id in enrichedItemIds) {
        // Ensure enrichedPreviews has this item for hero display.
        if (item.id !in _enrichedPreviews.value) {
            val enrichedItem = _uiState.value.tabs
                .firstNotNullOfOrNull { tab -> tab.catalogRow?.items?.firstOrNull { it.id == item.id } }
            if (enrichedItem != null) {
                publishEnrichedPreview(item.id, enrichedItem)
            }
        }
        return
    }


    enrichFocusJob?.cancel()
    enrichFocusJob = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
        kotlinx.coroutines.delay(350)

        // Background-prefetch meta from addons so detail screen opens instantly,
        // and backfill missing card metadata (synopsis, genres, rating) for non-TMDB collections.
        if (backgroundMetaPrefetchedIds.add(item.id)) {
            viewModelScope.launch {
                val result = metaRepository.getMetaFromAllAddons(
                    type = item.apiType,
                    id = item.id
                ).first { it !is com.nuvio.tv.core.network.NetworkResult.Loading }
                val meta = (result as? com.nuvio.tv.core.network.NetworkResult.Success)?.data ?: return@launch
                val base = _enrichedPreviews.value[item.id] ?: item
                val needsMetadata = base.description.isNullOrBlank() ||
                    base.genres.isEmpty() ||
                    base.imdbRating == null ||
                    base.releaseInfo.isNullOrBlank()
                if (needsMetadata) {
                    val merged = base.copy(
                        description = base.description?.takeIf { it.isNotBlank() } ?: meta.description,
                        genres = base.genres.ifEmpty { meta.genres },
                        imdbRating = base.imdbRating ?: meta.imdbRating,
                        releaseInfo = base.releaseInfo?.takeIf { it.isNotBlank() } ?: meta.releaseInfo,
                        background = base.background?.takeIf { it.isNotBlank() } ?: meta.background,
                        logo = base.logo?.takeIf { it.isNotBlank() } ?: meta.logo
                    )
                    publishEnrichedPreview(item.id, merged)
                }
            }
        }

        val tmdbSettings = tmdbSettingsDataStore.settings.first()
        val homeLayout = _uiState.value.homeLayout
        val tmdbEnabled = tmdbSettings.enabled &&
            (homeLayout != HomeLayout.MODERN || tmdbSettings.modernHomeEnabled)
        val externalMetaEnabled = layoutPreferenceDataStore.preferExternalMetaAddonDetail.first()

        // Only signal enriching if at least one source is active and we're
        // in modern follow-layout mode — prevents hero from hiding indefinitely
        // when no enrichment source can provide data.
        val viewMode = _uiState.value.viewMode
        val willEnrich = tmdbEnabled || externalMetaEnabled
        if (willEnrich && viewMode == FolderViewMode.FOLLOW_LAYOUT && homeLayout == HomeLayout.MODERN) {
            _enrichingItemId.value = item.id
        }

        if (!tmdbEnabled && !externalMetaEnabled) {
            // No enrichment source is active — mark as failed so the hero
            // shows addon data immediately instead of waiting indefinitely.
            _failedEnrichmentIds.value = _failedEnrichmentIds.value + item.id
            if (_enrichingItemId.value == item.id) _enrichingItemId.value = null
            return@launch
        }

        var enrichment: com.nuvio.tv.core.tmdb.TmdbEnrichment? = null
        if (tmdbEnabled) {
            val tmdbId = runCatching { tmdbService.ensureTmdbId(item.id, item.apiType, fallbackImdbId = item.imdbId) }.getOrNull()
            if (tmdbId != null) {
                enrichment = runCatching {
                    tmdbMetadataService.fetchEnrichment(
                        tmdbId = tmdbId,
                        contentType = item.type,
                        language = tmdbSettings.language
                    )
                }.getOrNull()
            }
        }

        if (enrichment == null && !externalMetaEnabled) {
            // Mark as failed so the UI can show addon data immediately.
            if (item.id !in _enrichedPreviews.value) {
                _failedEnrichmentIds.value = _failedEnrichmentIds.value + item.id
            }
            if (_enrichingItemId.value == item.id) _enrichingItemId.value = null
            return@launch
        }
        enrichedItemIds.add(item.id)

        // Apply TMDB enrichment if available.
        if (enrichment != null) {
            val finalEnrichment = enrichment

            updateItemInTabs(item.id) { merged ->
                var result = merged
            if (finalEnrichment != null) {
                if (tmdbSettings.useBasicInfo) {
                    val isModern = _uiState.value.homeLayout == HomeLayout.MODERN
                    result = result.copy(
                        name = if (isModern) finalEnrichment.localizedTitle ?: result.name else result.name,
                        description = finalEnrichment.description ?: result.description,
                        genres = if (finalEnrichment.genres.isNotEmpty()) finalEnrichment.genres else result.genres
                    )
                }
                if (tmdbSettings.useArtwork) {
                    result = result.copy(
                        background = finalEnrichment.backdrop ?: result.background,
                        logo = finalEnrichment.logo ?: result.logo
                    )
                }
                if (tmdbSettings.useDetails) {
                    result = result.copy(
                        runtime = finalEnrichment.runtimeMinutes?.toString() ?: result.runtime,
                        ageRating = finalEnrichment.ageRating ?: result.ageRating,
                        status = finalEnrichment.status ?: result.status
                    )
                }
                // Propagate TMDB-fetched localized trailer YT ids onto the item
                // so the trailer pipeline can use them as a fallback when the
                // direct TMDB videos lookup misses the user locale (e.g. Trakt
                // list items that didn't carry trailers from their addon).
                val enrichedYtIds = finalEnrichment.trailers.mapNotNull { it.ytId }.distinct()
                if (enrichedYtIds.isNotEmpty() && result.trailerYtIds.isEmpty()) {
                    result = result.copy(trailerYtIds = enrichedYtIds)
                }
            }
            result
        }
        }

        // If the trailer pipeline already ran for this item without a hit and
        // enrichment just brought localized YT ids, retry now using them as
        // fallback. Mirrors the behaviour in HomeViewModelPresentationPipeline.
        if (enrichment != null && allowTrailerRetry) {
            val ytFallback = enrichment.trailers.mapNotNull { it.ytId }.firstOrNull()
            if (ytFallback != null && !_trailerPreviewUrls.value.containsKey(item.id)) {
                trailerPreviewNegativeCache.remove(item.id)
                trailerPreviewLoadingIds.remove(item.id)
                if (activeTrailerPreviewItemId == item.id) trailerPreviewRequestVersion++
                val refreshedItem = _uiState.value.tabs
                    .firstNotNullOfOrNull { tab ->
                        tab.catalogRow?.items?.firstOrNull { it.id == item.id }
                    }
                if (refreshedItem != null) {
                    requestTrailerPreview(
                        itemId = refreshedItem.id,
                        title = refreshedItem.name,
                        releaseInfo = refreshedItem.releaseInfo,
                        apiType = refreshedItem.apiType,
                        fallbackYtId = ytFallback
                    )
                }
            }
        }

        // External meta addon fallback:
        // 1. When TMDB didn't enrich at all, OR
        // 2. When TMDB enriched but useArtwork is off and the item still lacks a logo.
        val artworkStillMissing = enrichment != null && !tmdbSettings.useArtwork &&
            item.logo.isNullOrBlank()
        val needsExternalAddon = enrichment == null || artworkStillMissing
        if (needsExternalAddon && externalMetaEnabled) {
            val metaResult = metaRepository.getMetaFromAllAddons(item.apiType, item.id, item.sourceAddonBaseUrl)
                .first { it is NetworkResult.Success || it is NetworkResult.Error }
            when {
                metaResult is NetworkResult.Success -> {
                    val meta = metaResult.data
                    if (artworkStillMissing) {
                        // Only apply artwork — TMDB already provided the rest.
                        updateItemInTabs(item.id) { merged ->
                            merged.copy(
                                background = meta.background?.takeIf { it.isNotBlank() } ?: merged.background,
                                logo = meta.logo?.takeIf { it.isNotBlank() } ?: merged.logo
                            )
                        }
                    } else {
                        updateItemInTabs(item.id) { merged ->
                            merged.copy(
                                name = meta.name.takeIf { it.isNotBlank() } ?: merged.name,
                                description = meta.description?.takeIf { it.isNotBlank() } ?: merged.description,
                                background = meta.background?.takeIf { it.isNotBlank() } ?: merged.background,
                                logo = meta.logo?.takeIf { it.isNotBlank() } ?: merged.logo,
                                genres = meta.genres.takeIf { it.isNotEmpty() } ?: merged.genres,
                                imdbRating = meta.imdbRating ?: merged.imdbRating,
                                ratingSource = if (meta.imdbRating != null) meta.ratingSource else merged.ratingSource,
                                releaseInfo = meta.releaseInfo?.takeIf { it.isNotBlank() } ?: merged.releaseInfo
                            )
                        }
                    }
                }
                metaResult is NetworkResult.Error && metaResult.code == NetworkResult.SOURCE_SUFFICIENT_CODE -> {
                    // Catalog already has the best available meta — no update needed.
                }
                else -> {
                    // External meta also failed — mark as failed enrichment.
                    if (item.id !in _enrichedPreviews.value) {
                        _failedEnrichmentIds.value = _failedEnrichmentIds.value + item.id
                    }
                }
            }
        }

        // Sync enriched tabs into followLayoutHomeState for FOLLOW_LAYOUT mode.
        if (_enrichingItemId.value == item.id) _enrichingItemId.value = null
        // Emit enriched preview for Modern expanded poster cards.
        val enrichedItem = _uiState.value.tabs
            .firstNotNullOfOrNull { tab ->
                tab.catalogRow?.items?.firstOrNull { it.id == item.id }
            }
        if (enrichedItem != null) {
            publishEnrichedPreview(item.id, enrichedItem)
        }
        enrichedItemIds.add(item.id)
        rebuildFollowLayoutState()
    }
}
fun FolderDetailViewModel.requestTrailerPreview(
    itemId: String,
    title: String,
    releaseInfo: String?,
    apiType: String,
    fallbackYtId: String? = null,
    newVisit: Boolean = false
) {
    if (!AppFeaturePolicy.inAppTrailerPlaybackEnabled) return
    val appLanguage = if (newVisit ||
        (activeTrailerPreviewItemId == itemId && trailerPreviewAppLanguage != null)) {
        appContext.withAppLocale().resources.configuration.locales[0].toLanguageTag()
    } else null
    if (trailerPreviewAppLanguage != appLanguage) {
        trailerPreviewJob?.cancel()
        trailerPreviewLoadingIds.clear()
        trailerPreviewNegativeCache.clear()
        _trailerPreviewUrls.value = emptyMap()
        _trailerPreviewAudioUrls.value = emptyMap()
        trailerPreviewAppLanguage = appLanguage
    }
    if (newVisit) {
        trailerPreviewJob?.cancel()
        trailerPreviewLoadingIds.remove(activeTrailerPreviewItemId)
        trailerPreviewLoadingIds.remove(itemId)
    }
    if (newVisit || activeTrailerPreviewItemId != itemId) {
        activeTrailerPreviewItemId = itemId
        trailerPreviewRequestVersion++
    }
    if (itemId in trailerPreviewNegativeCache) return
    if (_trailerPreviewUrls.value.containsKey(itemId)) return
    if (!trailerPreviewLoadingIds.add(itemId)) return

    val requestVersion = trailerPreviewRequestVersion
    // Only the focused item's lookup is kept. Scrolling through a row used to start a
    // full YouTube extraction for every poster it passed, all running at once.
    trailerPreviewJob?.cancel()
    trailerPreviewJob = viewModelScope.launch {
        try {
            // Wait for focus to settle before hitting the network, as the home screen does.
            delay(TRAILER_PREVIEW_DEBOUNCE_MS)
            if (trailerPreviewRequestVersion != requestVersion) return@launch

            val tmdbId = runCatching { tmdbService.ensureTmdbId(itemId, apiType) }.getOrNull()
            val trailerSource = trailerService.getTrailerPlaybackSource(
                title = title,
                year = extractYear(releaseInfo),
                tmdbId = tmdbId,
                type = apiType,
                appLanguage = appLanguage
            )

            val isLatestFocusedItem =
                activeTrailerPreviewItemId == itemId && trailerPreviewRequestVersion == requestVersion
            if (!isLatestFocusedItem) return@launch

            val resolvedYtId = if (appLanguage == null) fallbackYtId else {
                _uiState.value.tabs.asSequence().mapNotNull { tab ->
                    tab.catalogRow?.items?.firstOrNull { it.id == itemId }
                }.firstOrNull()?.trailers?.firstNotNullOfOrNull {
                    it.ytId?.takeIf { id -> id.isNotBlank() && matchesNotflixTrailerLanguage(it.lang, appLanguage) }
                } ?: fallbackYtId
            }
            val resolvedSource = if (trailerSource?.videoUrl.isNullOrBlank() && !resolvedYtId.isNullOrBlank()) {
                trailerService.getTrailerPlaybackSourceFromYouTubeUrl(
                    youtubeUrl = "https://www.youtube.com/watch?v=$resolvedYtId",
                    title = title,
                    year = extractYear(releaseInfo)
                )
            } else {
                trailerSource
            }
            if (trailerPreviewRequestVersion != requestVersion) return@launch

            if (resolvedSource?.videoUrl.isNullOrBlank()) {
                // While YouTube is rate limiting, a miss isn't remembered, so the
                // trailer comes back on a later focus once the pause is over.
                if (!trailerService.isRateLimited()) {
                    trailerPreviewNegativeCache.add(itemId)
                }
                _trailerPreviewUrls.update { it - itemId }
                _trailerPreviewAudioUrls.update { it - itemId }
                trailerPreviewYoutubeKeys.remove(itemId)
            } else {
                _trailerPreviewUrls.update { it + (itemId to resolvedSource.videoUrl) }
                resolvedSource.youtubeKey?.let { trailerPreviewYoutubeKeys[itemId] = it }
                    ?: trailerPreviewYoutubeKeys.remove(itemId)
                val audioUrl = resolvedSource.audioUrl
                if (audioUrl.isNullOrBlank()) {
                    _trailerPreviewAudioUrls.update { it - itemId }
                } else {
                    _trailerPreviewAudioUrls.update { it + (itemId to audioUrl) }
                }
            }
        } finally {
            if (!newVisit || trailerPreviewRequestVersion == requestVersion) {
                trailerPreviewLoadingIds.remove(itemId)
            }
        }
    }
}
fun FolderDetailViewModel.beginTrailerHandoff(itemId: String) {
    if (!continueTrailerInDetails) return
    val videoUrl = _trailerPreviewUrls.value[itemId] ?: return
    val audioUrl = _trailerPreviewAudioUrls.value[itemId]
    val youtubeKey = trailerPreviewYoutubeKeys[itemId]
    if (backgroundTrailerController.beginTransfer(itemId, videoUrl, audioUrl, youtubeKey)) return
    trailerPlayerPool.beginHandoff(
        itemId = itemId,
        videoUrl = videoUrl,
        audioUrl = audioUrl,
        youtubeKey = youtubeKey
    )
}
internal fun FolderDetailViewModel.extractYear(releaseInfo: String?): String? {
    if (releaseInfo.isNullOrBlank()) return null
    return Regex("\\b(19|20)\\d{2}\\b").find(releaseInfo)?.value
}
internal fun FolderDetailViewModel.publishEnrichedPreview(itemId: String, item: MetaPreview) {
    val withRatings = if (item.mdbListRatings == null) {
        val existingRatings = _enrichedPreviews.value[itemId]?.mdbListRatings
        val tabsRatings = if (existingRatings == null) {
            _uiState.value.tabs
                .firstNotNullOfOrNull { tab -> tab.catalogRow?.items?.firstOrNull { it.id == itemId } }
                ?.mdbListRatings
        } else null
        val ratings = existingRatings ?: tabsRatings
        if (ratings != null) {
            val order = _enrichedPreviews.value[itemId]?.mdbListRatingOrder
                ?: _uiState.value.tabs
                    .firstNotNullOfOrNull { tab -> tab.catalogRow?.items?.firstOrNull { it.id == itemId } }
                    ?.mdbListRatingOrder
                ?: currentMdbListSettings?.enabledRatingOrder()
                ?: com.nuvio.tv.domain.model.MDBListSettings.DEFAULT_RATING_ORDER
            item.copy(
                mdbListRatings = ratings,
                mdbListRatingOrder = order,
                imdbRating = ratings.imdb?.toFloat() ?: item.imdbRating,
                ratingSource = if (ratings.imdb != null) RatingSource.IMDB else item.ratingSource
            )
        } else item
    } else item
    _enrichedPreviews.update { it + (itemId to withRatings) }
}
internal fun FolderDetailViewModel.updateItemInTabs(itemId: String, transform: (MetaPreview) -> MetaPreview) {
    _uiState.update { state ->
        var changed = false
        val updatedTabs = state.tabs.map { tab ->
            val row = tab.catalogRow ?: return@map tab
            val idx = row.items.indexOfFirst { it.id == itemId }
            if (idx < 0) return@map tab
            val merged = transform(row.items[idx])
            if (merged == row.items[idx]) return@map tab
            changed = true
            val items = row.items.toMutableList()
            items[idx] = merged
            tab.copy(catalogRow = row.copy(items = items))
        }
        if (changed) state.copy(tabs = updatedTabs) else state
    }
}
fun FolderDetailViewModel.scrollToTop() {
    _scrollToTopTrigger.value++
}
/**
 * Preloads enrichment data for an adjacent item (next item in the row) so that
 * when the user navigates to it, the hero/backdrop data is already available.
 * Mirrors HomeViewModel.preloadAdjacentItem behavior.
 */
fun FolderDetailViewModel.preloadAdjacentItem(item: MetaPreview) {
    if (item.id in enrichedItemIds) return
    if (item.id in prefetchedTmdbIds || item.id in prefetchedExternalMetaIds) return
    if (pendingAdjacentPrefetchItemId == item.id) return

    pendingAdjacentPrefetchItemId = item.id
    adjacentItemPrefetchJob?.cancel()
    adjacentItemPrefetchJob = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
        kotlinx.coroutines.delay(600)
        if (pendingAdjacentPrefetchItemId != item.id) return@launch
        if (item.id in prefetchedTmdbIds || item.id in prefetchedExternalMetaIds) return@launch

        val tmdbSettings = tmdbSettingsDataStore.settings.first()
        val homeLayout = _uiState.value.homeLayout
        val tmdbEnabled = tmdbSettings.enabled &&
            (homeLayout != HomeLayout.MODERN || tmdbSettings.modernHomeEnabled)
        val externalMetaEnabled = layoutPreferenceDataStore.preferExternalMetaAddonDetail.first()

        if (!tmdbEnabled && !externalMetaEnabled) return@launch

        try {
            var tmdbEnriched = false
            if (tmdbEnabled) {
                val tmdbId = runCatching { tmdbService.ensureTmdbId(item.id, item.apiType, fallbackImdbId = item.imdbId) }.getOrNull()
                if (tmdbId != null) {
                    val enrichment = runCatching {
                        tmdbMetadataService.fetchEnrichment(
                            tmdbId = tmdbId,
                            contentType = item.type,
                            language = tmdbSettings.language
                        )
                    }.getOrNull()
                    if (enrichment != null) {
                        prefetchedTmdbIds.add(item.id)
                        // Only mark fully done if artwork was applied or not needed.
                        if (tmdbSettings.useArtwork || !item.logo.isNullOrBlank()) {
                            prefetchedExternalMetaIds.add(item.id)
                            enrichedItemIds.add(item.id)
                        }
                        updateItemInTabs(item.id) { merged ->
                            var result = merged
                            if (tmdbSettings.useBasicInfo) {
                                val isModern = _uiState.value.homeLayout == HomeLayout.MODERN
                                result = result.copy(
                                    name = if (isModern) enrichment.localizedTitle ?: result.name else result.name,
                                    description = enrichment.description ?: result.description,
                                    genres = if (enrichment.genres.isNotEmpty()) enrichment.genres else result.genres
                                )
                            }
                            if (tmdbSettings.useArtwork) {
                                result = result.copy(
                                    background = enrichment.backdrop ?: result.background,
                                    logo = enrichment.logo ?: result.logo
                                )
                            }
                            if (tmdbSettings.useDetails) {
                                result = result.copy(
                                    runtime = enrichment.runtimeMinutes?.toString() ?: result.runtime,
                                    ageRating = enrichment.ageRating ?: result.ageRating,
                                    status = enrichment.status ?: result.status
                                )
                            }
                            result
                        }
                        // Don't emit enrichedPreviews yet if artwork fallback is pending —
                        // avoids flashing hero without logo.
                        val artworkWillFollow = !tmdbSettings.useArtwork && item.logo.isNullOrBlank() && externalMetaEnabled
                        if (!artworkWillFollow) {
                            val enrichedItem = _uiState.value.tabs
                                .firstNotNullOfOrNull { tab ->
                                    tab.catalogRow?.items?.firstOrNull { it.id == item.id }
                                }
                            if (enrichedItem != null) {
                                publishEnrichedPreview(item.id, enrichedItem)
                            }
                            rebuildFollowLayoutState()
                        }
                        tmdbEnriched = true
                    }
                }
            }
            if (!tmdbEnriched && externalMetaEnabled && item.id !in prefetchedExternalMetaIds) {
                prefetchedExternalMetaIds.add(item.id)
                val result = metaRepository.getMetaFromAllAddons(item.apiType, item.id, item.sourceAddonBaseUrl)
                    .first { it is com.nuvio.tv.core.network.NetworkResult.Success || it is com.nuvio.tv.core.network.NetworkResult.Error }
                if (result is com.nuvio.tv.core.network.NetworkResult.Success) {
                    enrichedItemIds.add(item.id)
                    val meta = result.data
                    updateItemInTabs(item.id) { merged ->
                        merged.copy(
                            name = meta.name.takeIf { it.isNotBlank() } ?: merged.name,
                            description = meta.description?.takeIf { it.isNotBlank() } ?: merged.description,
                            background = meta.background?.takeIf { it.isNotBlank() } ?: merged.background,
                            logo = meta.logo?.takeIf { it.isNotBlank() } ?: merged.logo,
                            genres = meta.genres.takeIf { it.isNotEmpty() } ?: merged.genres,
                            imdbRating = meta.imdbRating ?: merged.imdbRating,
                            ratingSource = if (meta.imdbRating != null) meta.ratingSource else merged.ratingSource,
                            releaseInfo = meta.releaseInfo?.takeIf { it.isNotBlank() } ?: merged.releaseInfo
                        )
                    }
                    val enrichedItem = _uiState.value.tabs
                        .firstNotNullOfOrNull { tab -> tab.catalogRow?.items?.firstOrNull { it.id == item.id } }
                    if (enrichedItem != null) {
                        publishEnrichedPreview(item.id, enrichedItem)
                    }
                } else if (result is com.nuvio.tv.core.network.NetworkResult.Error && result.code == com.nuvio.tv.core.network.NetworkResult.SOURCE_SUFFICIENT_CODE) {
                    enrichedItemIds.add(item.id)
                    val enrichedItem = _uiState.value.tabs
                        .firstNotNullOfOrNull { tab -> tab.catalogRow?.items?.firstOrNull { it.id == item.id } }
                    if (enrichedItem != null) {
                        publishEnrichedPreview(item.id, enrichedItem)
                    }
                }
            }
            // Artwork-only fallback: TMDB enriched but useArtwork is off and item lacks logo.
            val adjArtworkMissing = tmdbEnriched && !tmdbSettings.useArtwork &&
                item.logo.isNullOrBlank() && item.id !in prefetchedExternalMetaIds
            if (adjArtworkMissing && externalMetaEnabled) {
                prefetchedExternalMetaIds.add(item.id)
                val result = metaRepository.getMetaFromAllAddons(item.apiType, item.id, item.sourceAddonBaseUrl)
                    .first { it is com.nuvio.tv.core.network.NetworkResult.Success || it is com.nuvio.tv.core.network.NetworkResult.Error }
                if (result is com.nuvio.tv.core.network.NetworkResult.Success) {
                    val meta = result.data
                    updateItemInTabs(item.id) { merged ->
                        merged.copy(
                            background = meta.background?.takeIf { it.isNotBlank() } ?: merged.background,
                            logo = meta.logo?.takeIf { it.isNotBlank() } ?: merged.logo
                        )
                    }
                    val enrichedItem = _uiState.value.tabs
                        .firstNotNullOfOrNull { tab ->
                            tab.catalogRow?.items?.firstOrNull { it.id == item.id }
                        }
                    if (enrichedItem != null) {
                        publishEnrichedPreview(item.id, enrichedItem)
                    }
                    enrichedItemIds.add(item.id)
                    rebuildFollowLayoutState()
                } else if (result is com.nuvio.tv.core.network.NetworkResult.Error && result.code == com.nuvio.tv.core.network.NetworkResult.SOURCE_SUFFICIENT_CODE) {
                    // Source addon matched — catalog data is sufficient, mark as enriched.
                    enrichedItemIds.add(item.id)
                } else {
                    // External addon failed — still mark as enriched to avoid infinite retries.
                    enrichedItemIds.add(item.id)
                }
            }
        } finally {
            if (pendingAdjacentPrefetchItemId == item.id) {
                pendingAdjacentPrefetchItemId = null
            }
        }
    }
}
