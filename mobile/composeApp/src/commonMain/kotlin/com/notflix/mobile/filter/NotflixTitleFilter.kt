package com.notflix.mobile.filter

import com.notflix.mobile.age.AgeGateSnapshot
import com.notflix.mobile.age.NotflixAgeRatings
import com.notflix.mobile.hidden.HiddenTitlesData
import com.nuvio.app.features.collection.FolderTab
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.search.DiscoverUiState
import com.nuvio.app.features.search.SearchUiState
import com.nuvio.app.features.watchprogress.ContinueWatchingItem

/**
 * What the active profile may see: not hidden by the profile and inside its age limit.
 * One place for Home, search, collections and the detail's related titles.
 */
data class NotflixTitleFilter(
    val hidden: HiddenTitlesData = HiddenTitlesData(),
    val age: AgeGateSnapshot = AgeGateSnapshot(limit = null),
) {
    val isActive: Boolean get() = hidden.keys.isNotEmpty() || age.limit != null

    fun allows(apiType: String, id: String, ownRating: String?): Boolean =
        !hidden.isHidden(apiType, id) && age.allows(apiType, id, ownRating)

    fun items(items: List<MetaPreview>): List<MetaPreview> {
        if (!isActive) return items
        NotflixAgeRatings.prefetch(items, age.limit)
        return items.filter {
            allows(it.type, it.id, it.ageRating) &&
                com.notflix.mobile.age.isGenreAllowedForAgeLimit(age.limit, it.genres, it.type)
        }
    }

    /** Rows that only held filtered titles disappear; rows that were empty already stay. */
    fun sections(sections: List<HomeCatalogSection>): List<HomeCatalogSection> {
        if (!isActive) return sections
        return sections.mapNotNull { section ->
            val kept = items(section.items)
            if (kept.isEmpty() && section.items.isNotEmpty()) null else section.copy(items = kept)
        }
    }

    fun search(state: SearchUiState): SearchUiState =
        if (!isActive) state else state.copy(sections = sections(state.sections))

    fun discover(state: DiscoverUiState): DiscoverUiState =
        if (!isActive) state else state.copy(items = items(state.items))

    fun tabs(tabs: List<FolderTab>): List<FolderTab> =
        if (!isActive) tabs else tabs.map { it.copy(items = items(it.items)) }

    /** "Seguir viendo" carries no rating of its own: it uses what is known about the title. */
    fun continueWatching(items: List<ContinueWatchingItem>): List<ContinueWatchingItem> =
        if (!isActive) items else items.filter { allows(it.parentMetaType, it.parentMetaId, null) }
}
