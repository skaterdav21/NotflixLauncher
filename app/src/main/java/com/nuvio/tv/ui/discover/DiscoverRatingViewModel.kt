package com.nuvio.tv.ui.discover

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.data.local.DiscoverStore
import com.nuvio.tv.domain.model.DiscoverAskTarget
import com.nuvio.tv.domain.model.DiscoverProfile
import com.nuvio.tv.domain.model.DiscoverRating
import com.nuvio.tv.domain.model.DiscoverSettings
import com.nuvio.tv.domain.model.DiscoverTitle
import com.nuvio.tv.domain.model.discoverShouldAsk
import dagger.hilt.android.lifecycle.HiltViewModel
import com.nuvio.tv.core.tracking.TrackingProviderRegistry
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class DiscoverRatingViewModel @Inject constructor(
    private val store: DiscoverStore,
    private val resolver: com.nuvio.tv.core.tmdb.TmdbCollectionSourceResolver,
    private val mixSession: com.nuvio.tv.core.player.DiscoverMixSession = com.nuvio.tv.core.player.DiscoverMixSession(),
    private val trackers: TrackingProviderRegistry,
    private val titleIdentity: com.nuvio.tv.ui.components.posteroptions.PosterTitleIdentity
) : ViewModel() {
    val profile: StateFlow<DiscoverProfile> = store.profile
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DiscoverProfile())

    /** Null until the stored profile has been read, for pages that must not show placeholder values. */
    val loadedProfile: StateFlow<DiscoverProfile?> = store.profile
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Whether this profile is signed in to a tracker that takes ratings. */
    val trackerSignedIn: StateFlow<Boolean> = trackers.providers()
        .map { it.isAuthenticated }
        .let { flows -> if (flows.isEmpty()) flowOf(false) else combine(flows) { states -> states.any { it } } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    val pendingAsk: StateFlow<DiscoverAskTarget?> = store.pendingAsk

    fun setRating(title: DiscoverTitle, rating: DiscoverRating?) {
        viewModelScope.launch { store.setRating(title, rating) }
    }

    /** The title a poster's thumb is saved under: the one its details page rates. */
    suspend fun savedTitle(title: DiscoverTitle, addonBaseUrl: String?): DiscoverTitle {
        val preview = com.nuvio.tv.domain.model.MetaPreview(
            id = title.id,
            type = com.nuvio.tv.domain.model.ContentType.fromString(title.type),
            rawType = title.type,
            name = title.name,
            poster = title.poster,
            posterShape = com.nuvio.tv.domain.model.PosterShape.POSTER,
            background = null,
            logo = null,
            description = null,
            releaseInfo = null,
            imdbRating = null,
            genres = emptyList()
        )
        val saved = runCatching { titleIdentity.resolve(preview, addonBaseUrl) }.getOrDefault(preview)
        return if (saved.id == title.id && saved.apiType == title.type) title else title.copy(id = saved.id, type = saved.apiType)
    }

    fun setRatingMerging(saved: DiscoverTitle, aliases: Set<String>, rating: DiscoverRating?) {
        viewModelScope.launch { store.setRating(saved, rating, aliases = aliases) }
    }

    fun updateSettings(transform: (DiscoverSettings) -> DiscoverSettings) {
        viewModelScope.launch { store.update(transform) }
    }

    fun offerAsk(target: DiscoverAskTarget?) {
        if (target != null && !mixSession.active) store.offerAsk(target)
    }

    fun answerAsk(target: DiscoverAskTarget, rating: DiscoverRating?) {
        store.clearAsk()
        viewModelScope.launch {
            store.markAsked(target.askKey)
            if (rating != null) store.setRating(target.title, rating)
        }
    }

    suspend fun shouldAsk(target: DiscoverAskTarget): Boolean = discoverShouldAsk(store.current(), target)

    fun dropAsk() = store.clearAsk()

    suspend fun genres(): Map<Int, String> = runCatching {
        resolver.genres(com.nuvio.tv.domain.model.TmdbCollectionMediaType.MOVIE) +
            resolver.genres(com.nuvio.tv.domain.model.TmdbCollectionMediaType.TV)
    }.getOrDefault(emptyMap())
}
