package com.nuvio.tv.ui.screens.collection

import com.nuvio.tv.domain.model.collectionExtraArgs
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.R
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.domain.model.AddonCatalogCollectionSource
import com.nuvio.tv.domain.model.TmdbCollectionSource
import com.nuvio.tv.domain.model.TraktCollectionSource
import com.nuvio.tv.core.poster.withCustomPosterUrls
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal fun FolderDetailViewModel.loadTmdbSourceForTab(tabIndex: Int, source: TmdbCollectionSource, page: Int, append: Boolean, emptyPages: Int = 0) {
    val requestProfile = activeProfileId.value
    val previousItems = if (append) _uiState.value.tabs.getOrNull(tabIndex)?.catalogRow?.items.orEmpty() else emptyList()
    if (append) {
        _uiState.update { s ->
            val tabs = s.tabs.toMutableList()
            val row = tabs.getOrNull(tabIndex)?.catalogRow
            if (row != null) tabs[tabIndex] = tabs[tabIndex].copy(catalogRow = row.copy(isLoading = true))
            s.copy(tabs = tabs)
        }
        rebuildAllTab()
        rebuildFollowLayoutState()
    }
    viewModelScope.launch {
        var chained = false
        tmdbCollectionSourceResolver.resolve(source, page).collect { result ->
            if (_uiState.value.tabs.getOrNull(tabIndex)?.source != source) return@collect
            when (result) {
                is NetworkResult.Success -> {
                    val posterPattern = layoutPreferenceDataStore.customPosterUrlPattern.first()
                    val enabledScreens = layoutPreferenceDataStore.customPosterEnabledScreens.first()
                    val released = result.data.filteredForRelease(
                            hideUnreleased = _uiState.value.hideUnreleasedContent,
                            treatMissingDateAsUnreleased = true
                        ).let { it.copy(items = discoverVisible(it.items)) }
                    var skipEmpty = false
                    publishAgeFilteredPage(released) { filteredData, complete ->
                        val current = _uiState.value.tabs.getOrNull(tabIndex)
                        if (activeProfileId.value != requestProfile || current?.source != source) return@publishAgeFilteredPage
                        val existingIds = previousItems.mapTo(hashSetOf()) { "${it.apiType}:${it.id}" }
                        val newItems = filteredData.items.filter { "${it.apiType}:${it.id}" !in existingIds }
                        if (!complete && newItems.isEmpty()) return@publishAgeFilteredPage
                        skipEmpty = complete && newItems.isEmpty() && filteredData.hasMore && emptyPages < EMPTY_PAGE_SKIPS
                        val row = filteredData.copy(
                            items = (previousItems + newItems).withCustomPosterUrls(
                                com.nuvio.tv.core.poster.patternForScreen(posterPattern, com.nuvio.tv.core.poster.CustomPosterScreen.COLLECTIONS, enabledScreens)
                            ),
                            hasMore = filteredData.hasMore && (newItems.isNotEmpty() || emptyPages < EMPTY_PAGE_SKIPS),
                            isLoading = !complete
                        )
                        _uiState.update { state ->
                            val tabs = state.tabs.toMutableList()
                            tabs[tabIndex] = current.copy(catalogRow = row, isLoading = false)
                            state.copy(tabs = tabs)
                        }
                        rebuildAllTab()
                        rebuildFollowLayoutState()
                    }
                    // A page left empty by the age/hidden filter or duplicates must not end paging.
                    if (skipEmpty && !chained) { chained = true; loadTmdbSourceForTab(tabIndex, source, page + 1, append = true, emptyPages = emptyPages + 1) }
                }
                is NetworkResult.Error -> {
                    val fallback = if (derivedKidsFolder)
                        com.nuvio.tv.ui.appearance.NotflixKidsHomePreset.fallbackSource(folderId) else null
                    if (fallback != null) {
                        _uiState.update { state ->
                            val tabs = state.tabs.toMutableList()
                            tabs.getOrNull(tabIndex)?.let { current ->
                                tabs[tabIndex] = current.copy(source = fallback, catalogRow = null,
                                    isLoading = true, error = null)
                            }
                            state.copy(tabs = tabs)
                        }
                        loadAddonCatalogForTab(tabIndex, fallback)
                        return@collect
                    }
                    _uiState.update { s ->
                        val tabs = s.tabs.toMutableList()
                        val current = tabs.getOrNull(tabIndex)
                        if (current != null) {
                            tabs[tabIndex] = current.copy(
                                isLoading = false,
                                // Titles already there stay: only a source with nothing says what went wrong.
                                error = result.message.takeIf { current.catalogRow?.afterFailure() == null },
                                catalogRow = current.catalogRow?.afterFailure()
                            )
                        }
                        s.copy(tabs = tabs)
                    }
                    rebuildAllTab()
                    rebuildFollowLayoutState()
                }
                NetworkResult.Loading -> {}
            }
        }
    }
}
internal fun FolderDetailViewModel.loadTraktSourceForTab(tabIndex: Int, source: TraktCollectionSource, page: Int, append: Boolean, emptyPages: Int = 0) {
    if (append) {
        _uiState.update { s ->
            val tabs = s.tabs.toMutableList()
            val row = tabs.getOrNull(tabIndex)?.catalogRow
            if (row != null) tabs[tabIndex] = tabs[tabIndex].copy(catalogRow = row.copy(isLoading = true))
            s.copy(tabs = tabs)
        }
        rebuildAllTab()
        rebuildFollowLayoutState()
    }
    viewModelScope.launch {
        var chained = false
        traktPublicListSourceResolver.resolve(source, page).collect { result ->
            when (result) {
                is NetworkResult.Success -> {
                    val posterPattern = layoutPreferenceDataStore.customPosterUrlPattern.first()
                    val enabledScreens = layoutPreferenceDataStore.customPosterEnabledScreens.first()
                    val filteredData = filterFolderRow(
                        result.data.filteredForRelease(
                            hideUnreleased = _uiState.value.hideUnreleasedContent,
                            treatMissingDateAsUnreleased = true
                        )
                    )
                    var skipEmpty = false
                    _uiState.update { s ->
                        val tabs = s.tabs.toMutableList()
                        val currentRow = tabs.getOrNull(tabIndex)?.catalogRow
                        val row = if (append && currentRow != null) {
                            val existingIds = currentRow.items.map { "${it.apiType}:${it.id}" }.toHashSet()
                            val newItems = filteredData.items.filter { "${it.apiType}:${it.id}" !in existingIds }
                            skipEmpty = newItems.isEmpty() && filteredData.hasMore && emptyPages < EMPTY_PAGE_SKIPS
                            filteredData.copy(
                                items = currentRow.items + newItems,
                                hasMore = filteredData.hasMore && (newItems.isNotEmpty() || emptyPages < EMPTY_PAGE_SKIPS),
                                isLoading = false
                            )
                        } else {
                            skipEmpty = filteredData.items.isEmpty() && filteredData.hasMore
                            filteredData
                        }
                        if (tabIndex < tabs.size) tabs[tabIndex] = tabs[tabIndex].copy(catalogRow = row.copy(items = row.items.withCustomPosterUrls(com.nuvio.tv.core.poster.patternForScreen(posterPattern, com.nuvio.tv.core.poster.CustomPosterScreen.COLLECTIONS, enabledScreens))), isLoading = false)
                        s.copy(tabs = tabs)
                    }
                    rebuildAllTab()
                    rebuildFollowLayoutState()
                    // A page left empty by the age/hidden filter or duplicates must not end paging.
                    if (skipEmpty && !chained) { chained = true; loadTraktSourceForTab(tabIndex, source, page + 1, append = true, emptyPages = emptyPages + 1) }
                }
                is NetworkResult.Error -> {
                    _uiState.update { s ->
                        val tabs = s.tabs.toMutableList()
                        val current = tabs.getOrNull(tabIndex)
                        if (current != null) {
                            tabs[tabIndex] = current.copy(
                                isLoading = false,
                                // Titles already there stay: only a source with nothing says what went wrong.
                                error = result.message.takeIf { current.catalogRow?.afterFailure() == null },
                                catalogRow = current.catalogRow?.afterFailure()
                            )
                        }
                        s.copy(tabs = tabs)
                    }
                    rebuildAllTab()
                    rebuildFollowLayoutState()
                }
                NetworkResult.Loading -> {}
            }
        }
    }
}
internal fun FolderDetailViewModel.buildAddonTabLabels(source: AddonCatalogCollectionSource, catalogName: String?): Pair<String, String> {
    val typeLabel = when (source.type.lowercase()) {
        "movie" -> appContext.getString(R.string.type_movies)
        "series" -> appContext.getString(R.string.type_series_plural)
        else -> source.type.replaceFirstChar { it.uppercase() }
    }
    val baseName = if (!catalogName.isNullOrBlank()) {
        catalogName.replaceFirstChar { it.uppercase() }
    } else {
        typeLabel
    }
    val effectiveGenre = source.genre?.takeIf { it.isNotBlank() && !it.equals("None", ignoreCase = true) }
    val name = effectiveGenre?.let { "$baseName · $it" } ?: baseName
    return name to typeLabel
}
internal fun FolderDetailViewModel.buildTmdbTypeLabel(source: TmdbCollectionSource): String {
    return when (source.sourceType.name) {
        "LIST" -> appContext.getString(R.string.collections_editor_tmdb_default_list)
        "COLLECTION" -> appContext.getString(R.string.collections_editor_tmdb_movie_collection)
        "COMPANY" -> appContext.getString(R.string.collections_editor_tmdb_mode_production)
        "NETWORK" -> appContext.getString(R.string.collections_editor_tmdb_mode_network)
        "PERSON" -> appContext.getString(R.string.collections_editor_tmdb_person_credits)
        "DIRECTOR" -> appContext.getString(R.string.collections_editor_tmdb_director_credits)
        else -> appContext.getString(R.string.collections_editor_tmdb_default_discover)
    }
}
internal fun FolderDetailViewModel.buildTraktTypeLabel(source: TraktCollectionSource): String {
    return when (source.mediaType) {
        com.nuvio.tv.domain.model.TmdbCollectionMediaType.MOVIE -> appContext.getString(R.string.collections_editor_trakt_movie_list)
        com.nuvio.tv.domain.model.TmdbCollectionMediaType.TV -> appContext.getString(R.string.collections_editor_trakt_series_list)
    }
}
internal fun FolderDetailViewModel.buildTmdbSourceKey(source: TmdbCollectionSource): String {
    return buildString {
        append("tmdb_")
        append(source.sourceType.name.lowercase(java.util.Locale.US))
        source.tmdbId?.let {
            append("_")
            append(it)
        }
        append("_")
        append(source.mediaType.value)
        append("_")
        append(source.sortBy.replace('.', '_'))
        if (source.sourceType == com.nuvio.tv.domain.model.TmdbCollectionSourceType.DISCOVER) {
            append("_")
            append(source.filters.hashCode().toUInt().toString(16))
        }
    }
}
internal fun FolderDetailViewModel.buildTraktSourceKey(source: TraktCollectionSource): String {
    return listOf(
        "trakt",
        "list",
        source.traktListId.toString(),
        source.mediaType.value,
        source.sortBy.lowercase(java.util.Locale.US),
        source.sortHow.lowercase(java.util.Locale.US)
    ).joinToString("_")
}
internal fun FolderDetailViewModel.buildCatalogExtraArgs(source: AddonCatalogCollectionSource): Map<String, String> {
    return source.collectionExtraArgs()
}
