package com.nuvio.tv.ui.screens.collection

import com.nuvio.tv.domain.model.RatingSource
import com.nuvio.tv.domain.model.collectionCatalogRequest
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.R
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.core.util.isUnreleased
import com.nuvio.tv.domain.model.AddonCatalogCollectionSource
import com.nuvio.tv.domain.model.CollectionSource
import com.nuvio.tv.domain.model.FolderViewMode
import com.nuvio.tv.domain.model.HomeLayout
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.TmdbCollectionSource
import com.nuvio.tv.domain.model.TraktCollectionSource
import com.nuvio.tv.domain.model.enabledAddons
import com.nuvio.tv.domain.model.findCollectionCatalog
import com.nuvio.tv.domain.model.mergeCatalogPage
import com.nuvio.tv.domain.model.nextCatalogSkip
import com.nuvio.tv.domain.model.skipStep
import com.nuvio.tv.domain.model.supportsExtra
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

fun FolderDetailViewModel.onFocusedRowChanged(rowKey: String?) {
    if (rowKey == null) return
    mdbLastFocusedRowKey = rowKey
    val state = _uiState.value
    if (state.viewMode != FolderViewMode.FOLLOW_LAYOUT || state.homeLayout != HomeLayout.MODERN) return
    val settings = currentMdbListSettings
    if (settings == null || !mdbListRepository.isAvailable(settings) || !settings.showOnHero) return

    val isFirst = !mdbBatchHasFired
    mdbBatchJob?.cancel()
    mdbBatchJob = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
        if (!isFirst) kotlinx.coroutines.delay(250)
        mdbBatchHasFired = true
        val homeState = _uiState.value.followLayoutHomeState ?: return@launch
        val allRows = homeState.modernHomePresentation.rows.list
        val focusedIdx = allRows.indexOfFirst { it.key == rowKey }
        if (focusedIdx < 0) return@launch

        val targetRowKeys = mutableListOf(rowKey)
        if (focusedIdx + 1 < allRows.size) {
            targetRowKeys.add(allRows[focusedIdx + 1].key)
        }

        val itemsToFetch = mutableListOf<MetaPreview>()
        for (rk in targetRowKeys) {
            val carouselRow = allRows.firstOrNull { it.key == rk } ?: continue
            for (carouselItem in carouselRow.items.list) {
                val meta = carouselItem.metaPreview ?: continue
                if (meta.mdbListRatings != null) continue
                if (meta.id in mdbBatchNegativeIds) continue
                if (meta.id.startsWith("__placeholder")) continue
                itemsToFetch.add(meta)
            }
        }

        if (itemsToFetch.isEmpty()) return@launch
        val ratingOrder = settings.enabledRatingOrder()
        kotlinx.coroutines.coroutineScope {
            itemsToFetch.map { item ->
                async(kotlinx.coroutines.Dispatchers.IO) {
                    try {
                        val meta = com.nuvio.tv.domain.model.Meta(
                            id = item.id, type = item.type, name = item.name,
                            poster = item.poster, posterShape = item.posterShape,
                            background = item.background, logo = item.logo,
                            description = item.description, releaseInfo = item.releaseInfo,
                            imdbRating = item.imdbRating, genres = item.genres,
                            ratingSource = item.ratingSource,
                            runtime = item.runtime, director = item.director,
                            cast = emptyList(), videos = emptyList(),
                            country = item.country, awards = null,
                            language = item.language, links = item.links
                        )
                        val result = mdbListRepository.getRatingsForMeta(
                            meta = meta, fallbackItemId = item.id, fallbackItemType = item.apiType
                        )
                        if (result != null) {
                            updateItemInTabs(item.id) { current ->
                                current.copy(
                                    mdbListRatings = result.ratings,
                                    mdbListRatingOrder = ratingOrder,
                                    imdbRating = result.ratings.imdb?.toFloat() ?: current.imdbRating,
                                    ratingSource = if (result.ratings.imdb != null) RatingSource.IMDB
                                        else current.ratingSource
                                )
                            }
                            val existing = _enrichedPreviews.value[item.id]
                            if (existing != null) {
                                val enriched = _uiState.value.tabs
                                    .firstNotNullOfOrNull { tab -> tab.catalogRow?.items?.firstOrNull { it.id == item.id } }
                                if (enriched != null) {
                                    publishEnrichedPreview(item.id, enriched)
                                }
                            }
                        } else {
                            mdbBatchNegativeIds.add(item.id)
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (_: Exception) { }
                }
            }.awaitAll()
        }
        rebuildFollowLayoutState()
    }
}
internal fun FolderDetailViewModel.scheduleMdbBatchPrefetch() {
    val state = _uiState.value
    if (state.viewMode != FolderViewMode.FOLLOW_LAYOUT || state.homeLayout != HomeLayout.MODERN) return
    val homeState = state.followLayoutHomeState ?: return
    val rowKey = mdbLastFocusedRowKey
        ?: homeState.modernHomePresentation.rows.list.firstOrNull()?.key
        ?: return
    onFocusedRowChanged(rowKey)
}
internal fun FolderDetailViewModel.roundRobinMerge(lists: List<List<MetaPreview>>): List<MetaPreview> {
    val result = mutableListOf<MetaPreview>()
    val seen = mutableSetOf<String>()
    val maxSize = lists.maxOfOrNull { it.size } ?: 0
    for (i in 0 until maxSize) {
        for (list in lists) {
            val item = list.getOrNull(i) ?: continue
            if (seen.add(item.id)) {
                result.add(item)
            }
        }
    }
    return result
}
internal fun FolderDetailViewModel.loadSourceForTab(tabIndex: Int, source: CollectionSource) {
    when (source) {
        is AddonCatalogCollectionSource -> loadAddonCatalogForTab(tabIndex, source)
        is TmdbCollectionSource -> loadTmdbSourceForTab(tabIndex, source, page = 1, append = false)
        is TraktCollectionSource -> loadTraktSourceForTab(tabIndex, source, page = 1, append = false)
    }
}
internal fun FolderDetailViewModel.loadAddonCatalogForTab(tabIndex: Int, source: AddonCatalogCollectionSource) {
    val requestProfile = activeProfileId.value
    viewModelScope.launch {
        val addons = addonRepository.getInstalledAddons().first().enabledAddons()
        val addon = addons.find { it.id == source.addonId }

        if (addon == null) {
            _uiState.update { state ->
                val tabs = state.tabs.toMutableList()
                if (tabIndex < tabs.size) {
                    tabs[tabIndex] = tabs[tabIndex].copy(
                        isLoading = false,
                        error = appContext.getString(R.string.addon_error_not_found)
                    )
                }
                state.copy(tabs = tabs)
            }
            return@launch
        }

        val resolved = requireNotNull(source.collectionCatalogRequest(addons))
        val catalog = resolved.catalog
        val effectiveAddon = resolved.addon
        val tab = _uiState.value.tabs.getOrNull(tabIndex)
        val catalogName = catalog?.name
            ?: tab?.label?.takeIf { it.isNotBlank() }
            ?: source.catalogId

        val supportsSkip = catalog?.supportsExtra("skip") ?: false
        val skipStep = catalog?.skipStep() ?: 100
        val extraArgs = buildCatalogExtraArgs(source)

        catalogRepository.getCatalog(
            addonBaseUrl = effectiveAddon.baseUrl,
            addonId = effectiveAddon.id,
            addonName = effectiveAddon.displayName,
            catalogId = source.catalogId,
            catalogName = catalogName,
            type = catalog?.apiType ?: source.type,
            skip = 0,
            skipStep = skipStep,
            extraArgs = extraArgs,
            supportsSkip = supportsSkip,
            posterScreen = com.nuvio.tv.core.poster.CustomPosterScreen.COLLECTIONS
        ).collect { result ->
            when (result) {
                is NetworkResult.Success -> {
                    val hideUnreleased = _uiState.value.hideUnreleasedContent
                    publishAgeFilteredPage(result.data.filteredForRelease(hideUnreleased)) { row, complete ->
                        val current = _uiState.value.tabs.getOrNull(tabIndex)
                        if (activeProfileId.value != requestProfile || current?.source != source) return@publishAgeFilteredPage
                        _uiState.update { state ->
                            val tabs = state.tabs.toMutableList()
                            tabs[tabIndex] = current.copy(catalogRow = row.copy(isLoading = !complete), isLoading = false)
                            state.copy(tabs = tabs)
                        }
                        rebuildAllTab()
                        rebuildFollowLayoutState()
                    }
                }
                is NetworkResult.Error -> {
                    _uiState.update { state ->
                        val tabs = state.tabs.toMutableList()
                        if (tabIndex < tabs.size) {
                            tabs[tabIndex] = tabs[tabIndex].copy(isLoading = false, error = result.message, catalogRow = tabs[tabIndex].catalogRow?.afterFailure())
                        }
                        state.copy(tabs = tabs)
                    }
                    rebuildAllTab()
                    rebuildFollowLayoutState()
                }
                NetworkResult.Loading -> {}
            }
        }
    }
}
fun FolderDetailViewModel.loadMoreItems(tabIndex: Int) {
    val state = _uiState.value
    val tab = state.tabs.getOrNull(tabIndex) ?: return

    // All tab: load more from all source tabs that still have more
    if (tab.isAllTab && hasAllTab) {
        val tabOffset = 1
        state.tabs.drop(tabOffset).forEachIndexed { index, sourceTab ->
            val sourceRow = sourceTab.catalogRow ?: return@forEachIndexed
            if (sourceRow.hasMore && !sourceRow.isLoading) {
                loadMoreItems(index + tabOffset)
            }
        }
        return
    }

    val row = tab.catalogRow ?: return
    if (!row.hasMore || row.isLoading) return

    if (tab.source is TmdbCollectionSource) {
        loadTmdbSourceForTab(tabIndex, tab.source, page = row.currentPage + 1, append = true)
        return
    }

    if (tab.source is TraktCollectionSource) {
        loadTraktSourceForTab(tabIndex, tab.source, page = row.currentPage + 1, append = true)
        return
    }

    // Mark the tab's catalogRow as loading
    _uiState.update { s ->
        val tabs = s.tabs.toMutableList()
        if (tabIndex < tabs.size) {
            tabs[tabIndex] = tabs[tabIndex].copy(
                catalogRow = row.copy(isLoading = true)
            )
        }
        s.copy(tabs = tabs)
    }
    rebuildAllTab()
    rebuildFollowLayoutState()

    viewModelScope.launch {
        val nextSkip = row.nextCatalogSkip()

        catalogRepository.getCatalog(
            addonBaseUrl = row.addonBaseUrl,
            addonId = row.addonId,
            addonName = row.addonName,
            catalogId = row.catalogId,
            catalogName = row.catalogName,
            type = row.apiType,
            skip = nextSkip,
            skipStep = row.skipStep,
            extraArgs = row.extraArgs,
            supportsSkip = row.supportsSkip,
            posterScreen = com.nuvio.tv.core.poster.CustomPosterScreen.COLLECTIONS
        ).collect { result ->
            when (result) {
                is NetworkResult.Success -> {
                    val ageFilteredItems = filterFolderItems(result.data.items)
                    _uiState.update { s ->
                        val currentTab = s.tabs.getOrNull(tabIndex)
                        val currentRow = currentTab?.catalogRow ?: return@update s
                        val incomingFiltered = if (s.hideUnreleasedContent) {
                            val today = java.time.LocalDate.now()
                            ageFilteredItems.filterNot { it.isUnreleased(today) }
                        } else {
                            ageFilteredItems
                        }
                        val mergedRow = currentRow.mergeCatalogPage(result.data, incomingFiltered)

                        val tabs = s.tabs.toMutableList()
                        tabs[tabIndex] = tabs[tabIndex].copy(
                            catalogRow = mergedRow.copy(isLoading = false)
                        )
                        s.copy(tabs = tabs)
                    }
                    rebuildAllTab()
                    rebuildFollowLayoutState()
                }
                is NetworkResult.Error -> {
                    _uiState.update { s ->
                        val currentRow = s.tabs.getOrNull(tabIndex)?.catalogRow ?: return@update s
                        val tabs = s.tabs.toMutableList()
                        tabs[tabIndex] = tabs[tabIndex].copy(
                            catalogRow = currentRow.copy(isLoading = false)
                        )
                        s.copy(tabs = tabs)
                    }
                }
                NetworkResult.Loading -> {}
            }
        }
    }
}
fun FolderDetailViewModel.loadMoreForCatalog(catalogId: String, addonId: String, type: String) {
    val state = _uiState.value
    val tabIndex = state.tabs.indexOfFirst { tab ->
        val row = tab.catalogRow ?: return@indexOfFirst false
        row.catalogId == catalogId && row.addonId == addonId && row.apiType == type
    }
    if (tabIndex >= 0) loadMoreItems(tabIndex)
}
