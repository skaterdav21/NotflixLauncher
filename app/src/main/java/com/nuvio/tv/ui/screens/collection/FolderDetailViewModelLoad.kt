package com.nuvio.tv.ui.screens.collection

import androidx.lifecycle.viewModelScope
import com.nuvio.tv.R
import com.nuvio.tv.core.build.AppFeaturePolicy
import com.nuvio.tv.core.performance.unlessPerformanceMode
import com.nuvio.tv.domain.model.AddonCatalogCollectionSource
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.FolderViewMode
import com.nuvio.tv.domain.model.HomeLayout
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.TmdbCollectionSource
import com.nuvio.tv.domain.model.TraktCollectionSource
import com.nuvio.tv.domain.model.enabledAddons
import com.nuvio.tv.domain.model.findCollectionCatalog
import com.nuvio.tv.domain.model.isSeriesLikeType
import com.nuvio.tv.domain.model.PLACEHOLDER_IMAGE_URL
import com.nuvio.tv.ui.screens.home.homeItemStatusKey
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal fun FolderDetailViewModel.observeWatchedStatusCombined() {
    movieWatchedJob = viewModelScope.launch {
        combine(
            watchProgressRepository.observeWatchedMovieIds(),
            watchedSeriesStateHolder.fullyWatchedSeriesIds,
            _uiState.map { state -> state.tabs.flatMap { it.catalogRow?.items.orEmpty() } }
                .distinctUntilChanged()
        ) { movieWatchedIds, seriesWatchedIds, allItems ->
            Triple(movieWatchedIds, seriesWatchedIds, allItems)
        }.collectLatest { (movieWatchedIds, seriesWatchedIds, allItems) ->
            val newStatus = mutableMapOf<String, Boolean>()
            allItems.forEach { item ->
                val key = com.nuvio.tv.ui.screens.home.homeItemStatusKey(item.id, item.apiType)
                val isWatched = when (item.apiType) {
                    "series", "tv" -> item.id in seriesWatchedIds
                    else -> !isSeriesLikeType(item.apiType) && item.id in movieWatchedIds
                }
                newStatus[key] = isWatched
            }
            _uiState.update { s ->
                if (s.movieWatchedStatus == newStatus) s else s.copy(movieWatchedStatus = newStatus)
            }
            rebuildFollowLayoutState()
        }
    }
}
internal fun FolderDetailViewModel.loadFolder() {
    viewModelScope.launch {
        val collections = collectionsDataStore.collections.first()
        val builtInKids = if (collectionId == com.nuvio.tv.ui.appearance.NotflixKidsHomePreset.ID) {
            com.nuvio.tv.ui.appearance.notflixKidsHomeCollection(
                collectionId, ageGate.currentLimitFromStore(),
                com.nuvio.tv.ui.appearance.notflixKidsHomeTexts(appContext),
                discover = integrationConfig.isTmdbEnabled()
            )
        } else null
        derivedKidsFolder = builtInKids != null
        val collection = builtInKids ?: collections.find { it.id == collectionId }
            ?: builtInCatalogs.collectionForFolders(collectionId)
        val folder = collection?.folders?.find { it.id == folderId }

        if (folder == null || folder.sources.isEmpty()) {
            _uiState.update {
                it.copy(
                    folder = folder,
                    collectionTitle = collection?.title ?: "",
                    viewMode = collection?.viewMode ?: FolderViewMode.TABBED_GRID,
                    isLoading = false
                )
            }
            return@launch
        }

        val addons = addonRepository.getInstalledAddons().first().enabledAddons()
        val homeLayout = layoutPreferenceDataStore.selectedLayout.first()
        val homeImdbRatingsVisibility = layoutPreferenceDataStore.homeImdbRatingsVisibility.first()
        val posterLabelsEnabled = layoutPreferenceDataStore.posterLabelsEnabled.first()
        val modernPosterLabelsEnabled = layoutPreferenceDataStore.modernPosterLabelsEnabled.first()
        val catalogAddonNameEnabled = layoutPreferenceDataStore.catalogAddonNameEnabled.first()
        val catalogTypeSuffixEnabled = layoutPreferenceDataStore.catalogTypeSuffixEnabled.first()
        val hideUnreleasedContent = layoutPreferenceDataStore.hideUnreleasedContent.first()
        val showFullReleaseDate = layoutPreferenceDataStore.showFullReleaseDate.first()
        val modernLandscapePosters = layoutPreferenceDataStore.modernLandscapePostersEnabled.first()
        val modernFullScreenBackdrop = layoutPreferenceDataStore.modernHeroFullScreenBackdropEnabled.first()
        val alwaysShowLandscapeClearlogo = layoutPreferenceDataStore.alwaysShowLandscapeClearlogo.first()
        val heroDescriptionAutoScrollEnabled = layoutPreferenceDataStore.heroDescriptionAutoScrollEnabled.first()
        val focusedPosterBackdropExpandEnabled = layoutPreferenceDataStore.focusedPosterBackdropExpandEnabled.unlessPerformanceMode().first()
        val focusedPosterBackdropExpandDelaySeconds = layoutPreferenceDataStore.focusedPosterBackdropExpandDelaySeconds.first()
        val focusedPosterBackdropTrailerEnabled = layoutPreferenceDataStore.focusedPosterBackdropTrailerEnabled.unlessPerformanceMode().first()
        val focusedPosterBackdropTrailerMuted = layoutPreferenceDataStore.focusedPosterBackdropTrailerMuted.first()
        val focusedPosterBackdropTrailerPlaybackTarget =
            layoutPreferenceDataStore.focusedPosterBackdropTrailerPlaybackTarget.first()
        val classicFocusGradientEnabled = layoutPreferenceDataStore.classicFocusGradientEnabled.first()
        val posterCardWidthDp = layoutPreferenceDataStore.posterCardWidthDp.first()
        val posterCardHeightDp = layoutPreferenceDataStore.posterCardHeightDp.first()
        val posterCardCornerRadiusDp = layoutPreferenceDataStore.posterCardCornerRadiusDp.first()
        val showAll = (collection?.showAllTab ?: true) && folder.sources.size >= 2

        val viewMode = collection?.viewMode ?: FolderViewMode.TABBED_GRID
        val useShimmerPlaceholders = viewMode == FolderViewMode.FOLLOW_LAYOUT &&
            (homeLayout == HomeLayout.MODERN || homeLayout == HomeLayout.CLASSIC)

        val sourceTabs = folder.sources.map { source ->
            val (name, typeLabel, rawType) = when (source) {
                is AddonCatalogCollectionSource -> {
                    val addon = addons.find { it.id == source.addonId }
                    val catalog = addon?.catalogs?.findCollectionCatalog(source.type, source.catalogId)
                        ?: addon?.catalogs?.findCollectionCatalog(source.type, source.catalogId.substringBefore(","))
                        ?: addons.firstNotNullOfOrNull { a -> a.catalogs.findCollectionCatalog(source.type, source.catalogId) }
                    val labels = buildAddonTabLabels(source, catalog?.name)
                    Triple(labels.first, labels.second, catalog?.apiType ?: source.type)
                }
                is TmdbCollectionSource -> Triple(source.title, buildTmdbTypeLabel(source), source.mediaType.value.toCollectionRawType())
                is TraktCollectionSource -> Triple(source.title, buildTraktTypeLabel(source), source.mediaType.value.toCollectionRawType())
            }
            // Generate placeholder CatalogRow with shimmer items for Modern/Classic follow-layout
            val placeholderRow = if (useShimmerPlaceholders) {
                val (placeholderAddonId, placeholderCatalogId, placeholderBaseUrl) = when (source) {
                    is AddonCatalogCollectionSource -> {
                        val baseUrl = addons.find { it.id == source.addonId }?.baseUrl ?: ""
                        Triple(source.addonId, source.catalogId, baseUrl)
                    }
                    is TmdbCollectionSource -> Triple("tmdb", buildTmdbSourceKey(source), "")
                    is TraktCollectionSource -> Triple("trakt", buildTraktSourceKey(source), "")
                }
                val apiType = rawType.ifBlank { "movie" }
                val fakeItems = (0 until 8).map { i ->
                    MetaPreview(
                        id = "__placeholder_${placeholderCatalogId}_$i",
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
                    addonId = placeholderAddonId,
                    addonName = "",
                    addonBaseUrl = placeholderBaseUrl,
                    catalogId = placeholderCatalogId,
                    catalogName = name,
                    type = com.nuvio.tv.domain.model.ContentType.fromString(apiType),
                    rawType = apiType,
                    items = fakeItems,
                    isLoading = true,
                    hasMore = false
                )
            } else null
            FolderTab(label = name, typeLabel = typeLabel, rawType = rawType, source = source, catalogRow = placeholderRow, isLoading = true)
        }

        val tabs = if (showAll) {
            listOf(
                FolderTab(
                    label = appContext.getString(com.nuvio.tv.R.string.collections_tab_all),
                    typeLabel = appContext.getString(com.nuvio.tv.R.string.collections_tab_combined),
                    isLoading = true,
                    isAllTab = true
                )
            ) + sourceTabs
        } else {
            sourceTabs
        }

        _uiState.update {
            it.copy(
                folder = folder,
                collectionTitle = collection?.title ?: "",
                viewMode = viewMode,
                homeLayout = homeLayout,
                homeImdbRatingsVisibility = homeImdbRatingsVisibility,
                posterLabelsEnabled = posterLabelsEnabled,
                modernPosterLabelsEnabled = modernPosterLabelsEnabled,
                catalogAddonNameEnabled = catalogAddonNameEnabled,
                catalogTypeSuffixEnabled = catalogTypeSuffixEnabled,
                hideUnreleasedContent = hideUnreleasedContent,
                showFullReleaseDate = showFullReleaseDate,
                modernLandscapePostersEnabled = modernLandscapePosters,
                modernHeroFullScreenBackdropEnabled = modernFullScreenBackdrop,
                alwaysShowLandscapeClearlogo = alwaysShowLandscapeClearlogo,
                heroDescriptionAutoScrollEnabled = heroDescriptionAutoScrollEnabled,
                focusedPosterBackdropExpandEnabled = focusedPosterBackdropExpandEnabled,
                focusedPosterBackdropExpandDelaySeconds = focusedPosterBackdropExpandDelaySeconds,
                focusedPosterBackdropTrailerEnabled = focusedPosterBackdropTrailerEnabled &&
                    AppFeaturePolicy.inAppTrailerPlaybackEnabled,
                focusedPosterBackdropTrailerMuted = focusedPosterBackdropTrailerMuted,
                focusedPosterBackdropTrailerPlaybackTarget = focusedPosterBackdropTrailerPlaybackTarget,
                classicFocusGradientEnabled = classicFocusGradientEnabled && homeLayout == HomeLayout.CLASSIC,
                posterCardWidthDp = posterCardWidthDp,
                posterCardHeightDp = posterCardHeightDp,
                posterCardCornerRadiusDp = posterCardCornerRadiusDp,
                tabs = tabs,
                isLoading = false
            )
        }

        // The offset for source tab indices when "All" tab is present
        val tabOffset = if (showAll) 1 else 0

        // Immediately build shimmer placeholders for FOLLOW_LAYOUT mode
        rebuildFollowLayoutState()

        folder.sources.forEachIndexed { index, source ->
            loadSourceForTab(index + tabOffset, source)
        }
    }
}
