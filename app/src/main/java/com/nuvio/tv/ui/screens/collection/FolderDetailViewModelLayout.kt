package com.nuvio.tv.ui.screens.collection

import androidx.lifecycle.viewModelScope
import com.nuvio.tv.domain.model.AddonCatalogCollectionSource
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.FolderViewMode
import com.nuvio.tv.domain.model.HomeLayout
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.TmdbCollectionSource
import com.nuvio.tv.domain.model.TraktCollectionSource
import com.nuvio.tv.ui.screens.home.GridItem
import com.nuvio.tv.ui.screens.home.HomeRow
import com.nuvio.tv.ui.screens.home.HomeUiState
import com.nuvio.tv.ui.screens.home.ModernHomePresentationInput
import com.nuvio.tv.domain.model.PLACEHOLDER_IMAGE_URL
import com.nuvio.tv.ui.screens.home.buildModernHomePresentation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal fun FolderDetailViewModel.rebuildAllTab() {
    val state = _uiState.value
    if (!hasAllTab) return
    val sourceTabs = state.tabs.drop(1) // skip the All tab
    val anyLoading = sourceTabs.any { tab ->
        tab.catalogRow?.isLoading == true || tab.isLoading
    }
    // Only include real loaded rows (exclude placeholder shimmer rows)
    val loadedRows = sourceTabs.mapNotNull { tab ->
        tab.catalogRow?.takeIf { !it.isLoading }
    }

    if (loadedRows.isEmpty()) return

    val currentAllRow = state.tabs.getOrNull(0)?.catalogRow

    if (anyLoading && currentAllRow != null && currentAllRow.items.isNotEmpty()) {
        _uiState.update { s ->
            val tabs = s.tabs.toMutableList()
            tabs[0] = tabs[0].copy(
                isLoading = false,
                catalogRow = currentAllRow.copy(isLoading = true)
            )
            s.copy(tabs = tabs)
        }
        return
    }

    // All pending loads completed — compute the new batch of items via round-robin
    // and APPEND them to the existing ALL tab content (stable scroll position).
    val mergedItems = roundRobinMerge(loadedRows.map { it.items })
    val existingItems = currentAllRow?.items.orEmpty()
    val existingIds = existingItems.mapTo(mutableSetOf()) { it.id }
    val newItems = mergedItems.filter { it.id !in existingIds }
    val finalItems = existingItems + newItems

    val templateRow = loadedRows.first()
    val hasMore = sourceTabs.any { tab -> tab.catalogRow?.hasMore == true }
    val mergedRow = templateRow.copy(
        catalogName = "All",
        items = finalItems,
        hasMore = hasMore,
        isLoading = false
    )

    _uiState.update { s ->
        val tabs = s.tabs.toMutableList()
        tabs[0] = tabs[0].copy(
            catalogRow = mergedRow,
            isLoading = false
        )
        s.copy(tabs = tabs)
    }
}
internal fun FolderDetailViewModel.rebuildFollowLayoutState() {
    val state = _uiState.value
    if (state.viewMode != FolderViewMode.FOLLOW_LAYOUT) return
    val sourceTabs = state.tabs.filter { !it.isAllTab }
    val loadedRows = sourceTabs.mapNotNull { it.catalogRow }
    val useShimmer = state.homeLayout == HomeLayout.MODERN || state.homeLayout == HomeLayout.CLASSIC

    // Build rows including placeholder shimmer rows for tabs still loading (Modern/Classic)
    val allRows = if (useShimmer) {
        sourceTabs.map { tab ->
            if (tab.catalogRow != null) {
                tab.catalogRow
            } else if (tab.isLoading) {
                // Generate a placeholder CatalogRow with shimmer items
                val (phAddonId, phCatalogId, phBaseUrl) = when (val src = tab.source) {
                    is AddonCatalogCollectionSource -> Triple(src.addonId, src.catalogId, "")
                    is TmdbCollectionSource -> Triple("tmdb", buildTmdbSourceKey(src), "")
                    is TraktCollectionSource -> Triple("trakt", buildTraktSourceKey(src), "")
                    else -> Triple("placeholder", tab.label, "")
                }
                val apiType = tab.rawType.ifBlank { "movie" }
                val fakeItems = (0 until 8).map { i ->
                    MetaPreview(
                        id = "__placeholder_${phCatalogId}_$i",
                        type = com.nuvio.tv.domain.model.ContentType.fromString(apiType),
                        rawType = apiType,
                        name = " ",
                        poster = PLACEHOLDER_IMAGE_URL,
                        posterShape = com.nuvio.tv.domain.model.PosterShape.POSTER,
                        background = null,
                        logo = null,
                        description = null,
                        releaseInfo = " ",
                        imdbRating = null,
                        genres = emptyList()
                    )
                }
                CatalogRow(
                    addonId = phAddonId,
                    addonName = "",
                    addonBaseUrl = phBaseUrl,
                    catalogId = phCatalogId,
                    catalogName = tab.label,
                    type = com.nuvio.tv.domain.model.ContentType.fromString(apiType),
                    rawType = apiType,
                    items = fakeItems,
                    isLoading = true,
                    hasMore = false
                )
            } else {
                null // error state or other – skip
            }
        }.filterNotNull()
    } else {
        loadedRows
    }

    if (allRows.isEmpty()) return

    val homeRows = allRows.map { HomeRow.Catalog(it) }
    // Only include real (non-placeholder) rows in grid items
    val realRows = allRows.filter { !it.isLoading }
    val gridItems = buildList<GridItem> {
        realRows.forEach { row ->
            add(GridItem.SectionDivider(
                catalogName = row.catalogName,
                catalogId = row.catalogId,
                addonBaseUrl = row.addonBaseUrl,
                addonId = row.addonId,
                type = row.apiType
            ))
            row.items.forEach { item ->
                add(GridItem.Content(
                    item = item,
                    addonBaseUrl = row.addonBaseUrl,
                    catalogId = row.catalogId,
                    catalogName = row.catalogName
                ))
            }
            if (row.hasMore && !row.isLoading) {
                add(GridItem.SeeAll(
                    catalogId = row.catalogId,
                    addonId = row.addonId,
                    addonBaseUrl = row.addonBaseUrl,
                    type = row.apiType
                ))
            }
        }
    }

    val anyLoading = sourceTabs.any { it.isLoading }

    // Build modern presentation off the main thread to avoid jank.
    val needsModernPresentation = _uiState.value.homeLayout == HomeLayout.MODERN
    if (needsModernPresentation) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.Default) {
            val tmdbSettings = tmdbSettingsDataStore.settings.first()
            val currentHomeLayout = _uiState.value.homeLayout
            val tmdbEnabledForModern = tmdbSettings.enabled &&
                (currentHomeLayout != HomeLayout.MODERN || tmdbSettings.modernHomeEnabled)
            val externalMetaEnabled = layoutPreferenceDataStore.preferExternalMetaAddonDetail.first()
            val computedHeroEnrichmentEnabled = tmdbEnabledForModern || externalMetaEnabled
            val modernPresentation = buildModernHomePresentation(
                input = ModernHomePresentationInput(
                    homeRows = homeRows,
                    catalogRows = allRows,
                    continueWatchingItems = emptyList(),
                    upcomingItems = emptyList(),
                    useLandscapePosters = state.modernLandscapePostersEnabled && !com.nuvio.tv.mobile.MobileMode.scaffoldShown, // Vertical posters on a phone
                    showCatalogTypeSuffix = state.catalogTypeSuffixEnabled,
                    showFullReleaseDate = state.showFullReleaseDate,
                    showImdbRatings = state.homeImdbRatingsVisibility.showRatings,
                    localeTag = com.nuvio.tv.LocaleCache.localeTag
                ),
                cache = modernCarouselRowBuildCache,
                context = appContext
            )
            _uiState.update { s ->
                val homeState = HomeUiState(
                    catalogRows = allRows,
                    homeRows = homeRows,
                    gridItems = gridItems,
                    heroItems = emptyList(),
                    heroSectionEnabled = false,
                    isLoading = anyLoading,
                    homeLayout = s.homeLayout,
                    homeImdbRatingsVisibility = s.homeImdbRatingsVisibility,
                    posterLabelsEnabled = if (s.homeLayout == HomeLayout.MODERN) s.modernPosterLabelsEnabled else s.posterLabelsEnabled,
                    modernLandscapePostersEnabled = s.modernLandscapePostersEnabled,
                    modernHeroFullScreenBackdropEnabled = s.modernHeroFullScreenBackdropEnabled,
                    alwaysShowLandscapeClearlogo = s.alwaysShowLandscapeClearlogo,
                    heroDescriptionAutoScrollEnabled = s.heroDescriptionAutoScrollEnabled,
                    catalogAddonNameEnabled = s.catalogAddonNameEnabled,
                    catalogTypeSuffixEnabled = s.catalogTypeSuffixEnabled,
                    focusedPosterBackdropExpandEnabled = s.focusedPosterBackdropExpandEnabled,
                    focusedPosterBackdropExpandDelaySeconds = s.focusedPosterBackdropExpandDelaySeconds,
                    focusedPosterBackdropTrailerEnabled = s.focusedPosterBackdropTrailerEnabled,
                    focusedPosterBackdropTrailerMuted = s.focusedPosterBackdropTrailerMuted,
                    focusedPosterBackdropTrailerPlaybackTarget = s.focusedPosterBackdropTrailerPlaybackTarget,
                    posterCardWidthDp = s.posterCardWidthDp,
                    posterCardHeightDp = s.posterCardHeightDp,
                    posterCardCornerRadiusDp = s.posterCardCornerRadiusDp,
                    hideUnreleasedContent = s.hideUnreleasedContent,
                    showFullReleaseDate = s.showFullReleaseDate,
                    movieWatchedStatus = s.movieWatchedStatus,
                    heroEnrichmentEnabled = computedHeroEnrichmentEnabled,
                    classicFocusGradientEnabled = s.classicFocusGradientEnabled,
                    mdbListShowOnHero = currentMdbListSettings?.showOnHero ?: false,
                    mdbListRatingOrder = currentMdbListSettings?.enabledRatingOrder() ?: com.nuvio.tv.domain.model.MDBListSettings.DEFAULT_RATING_ORDER
                )
                s.copy(followLayoutHomeState = homeState.copy(modernHomePresentation = modernPresentation))
            }
            scheduleMdbBatchPrefetch()
        }
    } else {
        _uiState.update { s ->
            val homeState = HomeUiState(
                catalogRows = allRows,
                homeRows = homeRows,
                gridItems = gridItems,
                heroItems = emptyList(),
                heroSectionEnabled = false,
                isLoading = anyLoading,
                homeLayout = s.homeLayout,
                homeImdbRatingsVisibility = s.homeImdbRatingsVisibility,
                posterLabelsEnabled = s.posterLabelsEnabled,
                modernLandscapePostersEnabled = s.modernLandscapePostersEnabled,
                modernHeroFullScreenBackdropEnabled = s.modernHeroFullScreenBackdropEnabled,
                alwaysShowLandscapeClearlogo = s.alwaysShowLandscapeClearlogo,
                heroDescriptionAutoScrollEnabled = s.heroDescriptionAutoScrollEnabled,
                catalogAddonNameEnabled = s.catalogAddonNameEnabled,
                catalogTypeSuffixEnabled = s.catalogTypeSuffixEnabled,
                focusedPosterBackdropExpandEnabled = s.focusedPosterBackdropExpandEnabled,
                focusedPosterBackdropExpandDelaySeconds = s.focusedPosterBackdropExpandDelaySeconds,
                focusedPosterBackdropTrailerEnabled = s.focusedPosterBackdropTrailerEnabled,
                focusedPosterBackdropTrailerMuted = s.focusedPosterBackdropTrailerMuted,
                focusedPosterBackdropTrailerPlaybackTarget = s.focusedPosterBackdropTrailerPlaybackTarget,
                posterCardWidthDp = s.posterCardWidthDp,
                posterCardHeightDp = s.posterCardHeightDp,
                posterCardCornerRadiusDp = s.posterCardCornerRadiusDp,
                hideUnreleasedContent = s.hideUnreleasedContent,
                showFullReleaseDate = s.showFullReleaseDate,
                movieWatchedStatus = s.movieWatchedStatus,
                heroEnrichmentEnabled = false,
                classicFocusGradientEnabled = s.classicFocusGradientEnabled,
                mdbListShowOnHero = currentMdbListSettings?.showOnHero ?: false,
                mdbListRatingOrder = currentMdbListSettings?.enabledRatingOrder() ?: com.nuvio.tv.domain.model.MDBListSettings.DEFAULT_RATING_ORDER
            )
            s.copy(followLayoutHomeState = homeState)
        }
        scheduleMdbBatchPrefetch()
    }
}
