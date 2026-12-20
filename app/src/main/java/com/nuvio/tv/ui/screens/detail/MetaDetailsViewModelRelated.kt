package com.nuvio.tv.ui.screens.detail

import android.util.Log
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.core.poster.withCustomPosterUrls
import com.nuvio.tv.core.tmdb.TmdbMovieCollection
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.TmdbSettings
import com.nuvio.tv.core.util.isUnreleased
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import com.nuvio.tv.core.tmdb.fetchMoreLikeThis
import com.nuvio.tv.core.tmdb.fetchMovieCollection

internal fun MetaDetailsViewModel.loadMoreLikeThisAsync(meta: Meta) {
    moreLikeThisJob?.cancel()
    moreLikeThisJob = viewModelScope.launch {
        val source = when {
            shouldLoadSimklMoreLikeThis() -> MoreLikeThisSource.SIMKL
            shouldLoadTraktMoreLikeThis(meta) -> MoreLikeThisSource.TRAKT
            else -> {
                val settings = tmdbSettingsDataStore.settings.first()
                if (!shouldLoadMoreLikeThis(settings)) {
                    _uiState.update { it.copy(moreLikeThis = emptyList(), moreLikeThisSource = null) }
                    return@launch
                }
                MoreLikeThisSource.TMDB
            }
        }

        val rawRecommendations = when (source) {
            MoreLikeThisSource.TRAKT -> {
                runCatching {
                    traktRelatedService.getRelated(
                        meta = meta,
                        fallbackItemId = itemId,
                        fallbackItemType = itemType
                    )
                }.getOrElse {
                    Log.w(TAG, "Failed to load Trakt related titles for ${meta.id}: ${it.message}")
                    emptyList()
                }
            }

            MoreLikeThisSource.SIMKL -> {
                runCatching {
                    simklRelatedService.getRelated(
                        meta = meta,
                        fallbackItemId = itemId,
                        fallbackItemType = itemType
                    )
                }.getOrElse {
                    Log.w(TAG, "Failed to load Simkl related titles for ${meta.id}: ${it.message}")
                    emptyList()
                }
            }

            MoreLikeThisSource.TMDB -> {
                val settings = tmdbSettingsDataStore.settings.first()
                val tmdbContentType = resolveTmdbContentType(meta)
                val tmdbLookupType = tmdbContentType.toApiString()
                val tmdbId = tmdbService.ensureTmdbId(meta.id, tmdbLookupType, fallbackImdbId = meta.imdbId)
                    ?: tmdbService.ensureTmdbId(itemId, itemType, fallbackImdbId = meta.imdbId)
                if (tmdbId.isNullOrBlank()) {
                    _uiState.update { it.copy(moreLikeThis = emptyList(), moreLikeThisSource = null) }
                    return@launch
                }

                runCatching {
                    tmdbMetadataService.fetchMoreLikeThis(
                        tmdbId = tmdbId,
                        contentType = tmdbContentType,
                        language = settings.language
                    )
                }.getOrElse {
                    Log.w(TAG, "Failed to load More like this for ${meta.id}: ${it.message}")
                    emptyList()
                }
            }
        }

        val pattern = layoutPreferenceDataStore.customPosterUrlPattern.first()
        val enabledScreens = layoutPreferenceDataStore.customPosterEnabledScreens.first()
        val ageFiltered = activeProfileAgeGate.filter(rawRecommendations)
        val recommendations = if (hideUnreleasedContent) {
            val today = LocalDate.now()
            ageFiltered.filterNot { it.isUnreleased(today) }
        } else {
            ageFiltered
        }.withCustomPosterUrls(
            com.nuvio.tv.core.poster.patternForScreen(pattern, com.nuvio.tv.core.poster.CustomPosterScreen.DETAILS, enabledScreens)
        )

        _uiState.update { state ->
            if (state.meta == null || state.meta.id == meta.id) {
                state.copy(
                    moreLikeThis = recommendations,
                    moreLikeThisSource = source.takeIf { recommendations.isNotEmpty() }
                )
            } else {
                state
            }
        }
    }
}
internal fun MetaDetailsViewModel.shouldLoadMoreLikeThis(settings: TmdbSettings): Boolean {
    return settings.enabled && settings.useMoreLikeThis
}
internal fun MetaDetailsViewModel.shouldLoadTraktMoreLikeThis(meta: Meta): Boolean {
    if (!traktAuthenticated) return false
    if (moreLikeThisSourcePreference != com.nuvio.tv.data.local.MoreLikeThisSourcePreference.TRAKT) return false
    return when (meta.type) {
        ContentType.MOVIE -> true
        ContentType.SERIES, ContentType.TV -> true
        else -> meta.apiType in listOf("movie", "series", "tv", "show")
    }
}
internal fun MetaDetailsViewModel.shouldLoadSimklMoreLikeThis(): Boolean {
    if (moreLikeThisSourcePreference != com.nuvio.tv.data.local.MoreLikeThisSourcePreference.SIMKL) return false
    return simklAuthRepository.state.value.isAuthenticated
}
internal fun MetaDetailsViewModel.loadCollectionAsync(collectionId: Int, collectionName: String?, settings: TmdbSettings) {
    collectionJob?.cancel()
    collectionJob = viewModelScope.launch {
        if (!settings.enabled || !settings.useCollections) {
            _uiState.update { it.copy(collection = emptyList(), collectionName = null) }
            return@launch
        }

        val collection = runCatching {
            tmdbMetadataService.fetchMovieCollection(
                collectionId = collectionId,
                language = settings.language
            )
        }.getOrElse {
            Log.w(TAG, "Failed to load collection $collectionId: ${it.message}")
            TmdbMovieCollection(name = null, items = emptyList())
        }

        val collectionPattern = layoutPreferenceDataStore.customPosterUrlPattern.first()
        val collectionEnabledScreens = layoutPreferenceDataStore.customPosterEnabledScreens.first()
        val filteredItems = if (hideUnreleasedContent) {
            val today = LocalDate.now()
            collection.items.filterNot { it.isUnreleased(today) }
        } else {
            collection.items
        }.withCustomPosterUrls(
            com.nuvio.tv.core.poster.patternForScreen(collectionPattern, com.nuvio.tv.core.poster.CustomPosterScreen.DETAILS, collectionEnabledScreens)
        )

        _uiState.update { state ->
            state.copy(
                collection = filteredItems,
                collectionName = collection.name ?: collectionName
            )
        }
    }
}
