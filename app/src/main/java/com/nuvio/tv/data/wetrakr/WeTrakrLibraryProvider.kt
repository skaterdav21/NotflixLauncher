package com.nuvio.tv.data.wetrakr

import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.tracking.TrackingLibraryProvider
import com.nuvio.tv.core.tracking.TrackingMembershipRemovalConfirmation
import com.nuvio.tv.core.tracking.TrackingMembershipRemovalImpact
import com.nuvio.tv.core.tracking.TrackingProviderId
import com.nuvio.tv.core.tracking.TrackingRefreshIntent
import com.nuvio.tv.core.tracking.buildTrackingMediaReference
import com.nuvio.tv.domain.model.LibraryEntryInput
import com.nuvio.tv.domain.model.ListMembershipChanges
import com.nuvio.tv.domain.model.ListMembershipSnapshot
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart

@Singleton
class WeTrakrLibraryProvider @Inject internal constructor(
    private val sync: WeTrakrSyncRepository,
    private val writes: WeTrakrWrites,
    private val auth: WeTrakrAuthStore,
    profiles: ProfileManager,
    tracking: WeTrakrTrackingProvider
) : TrackingLibraryProvider {
    override val providerId = TrackingProviderId.WETRAKR
    override val isAuthenticated = tracking.isAuthenticated
    override val isRefreshing = combine(sync.state, auth.state, profiles.activeProfileId) { state, authorization, profileId ->
        state.isLoading && authorization.isAuthenticated && state.scope == authorization.scope &&
            authorization.scope.profileId == profileId
    }.distinctUntilChanged()

    private val projection: Flow<WeTrakrProjection> =
        combine(sync.projectionState, auth.state, profiles.activeProfileId) { state, authorization, profileId ->
            if (authorization.isAuthenticated && authorization.scope.profileId == profileId && state.scope == authorization.scope) {
                state.projection
            } else {
                WeTrakrProjection.Empty
            }
        }.distinctUntilChanged()

    override val items = projection.map { it.libraryEntries }
        .onStart { sync.refreshAsync(TrackingRefreshIntent.AUTOMATIC) }
        .distinctUntilChanged()
    override val tabs = combine(projection, tracking.isAuthenticated) { projection, authenticated ->
        if (authenticated) projection.tabs else emptyList()
    }.distinctUntilChanged()

    override fun recognizesListKey(key: String): Boolean = weTrakrStatusDefinition(key) != null

    override fun observeMembership(itemId: String, itemType: String): Flow<Set<String>> =
        projection.map { it.membershipKeys(itemId, itemType) }.distinctUntilChanged()

    override fun toggledDefaultMembership(currentMembership: Map<String, Boolean>): Map<String, Boolean> =
        currentMembership.mapValues { false }.toMutableMap().apply {
            if (currentMembership.values.none { it }) {
                this[weTrakrStatusDefinitions.single { it.status == WeTrakrStatus.PLANNING }.key] = true
            }
        }

    override suspend fun getMembershipSnapshot(item: LibraryEntryInput): ListMembershipSnapshot {
        sync.ensureLoaded()
        val keys = sync.currentProjection().membershipKeys(item.itemId, item.itemType)
        return ListMembershipSnapshot(weTrakrStatusDefinitions.associate { it.key to (it.key in keys) })
    }

    override suspend fun membershipRemovalConfirmation(
        item: LibraryEntryInput,
        changes: ListMembershipChanges
    ): TrackingMembershipRemovalConfirmation? {
        sync.ensureLoaded()
        val currentKeys = sync.currentProjection().membershipKeys(item.itemId, item.itemType)
        val desiredKeys = desiredKeys(changes.desiredMembership)
        if ((desiredKeys - currentKeys).isNotEmpty()) return null
        val watchedKey = weTrakrStatusDefinitions.single { it.status == WeTrakrStatus.WATCHED }.key
        if (watchedKey !in (currentKeys - desiredKeys)) return null
        return TrackingMembershipRemovalConfirmation(
            providerId = TrackingProviderId.WETRAKR,
            impacts = setOf(TrackingMembershipRemovalImpact.WATCHED_HISTORY)
        )
    }

    override suspend fun applyMembershipChanges(
        item: LibraryEntryInput,
        changes: ListMembershipChanges,
        destructiveRemovalConfirmed: Boolean
    ) {
        sync.ensureLoaded()
        val scope = sync.currentScope()
        val currentKeys = sync.currentProjection().membershipKeys(item.itemId, item.itemType)
        val desiredKeys = desiredKeys(changes.desiredMembership)
        val addedKeys = desiredKeys - currentKeys
        require(addedKeys.size <= 1) { "A WeTrakr title can be in only one list" }
        val target = target(item) ?: throw IllegalStateException("This title could not be found on WeTrakr")
        val added = addedKeys.singleOrNull()?.let(::weTrakrStatusDefinition)
        if (added != null) {
            val resolvedStatus = when {
                target.isMovie && added.status !in WeTrakrStatus.movieStatuses -> WeTrakrStatus.PLANNING
                !target.isMovie && added.status !in WeTrakrStatus.writableShowStatuses -> WeTrakrStatus.WATCHING
                else -> added.status
            }
            check(writes.setStatus(scope, target, resolvedStatus)) { "This title could not be found on WeTrakr" }
            sync.refreshAsync(TrackingRefreshIntent.INVALIDATED)
            return
        }
        val removedKeys = currentKeys - desiredKeys
        if (removedKeys.isEmpty()) return
        val removal = membershipRemovalConfirmation(item, changes)
        require(removal == null || destructiveRemovalConfirmed) {
            "Removing this title from WeTrakr Watched would also clear its watch history"
        }
        removedKeys.mapNotNull(::weTrakrStatusDefinition).forEach { definition ->
            if (definition.status == WeTrakrStatus.WAITING) return@forEach
            writes.clearStatus(scope, target, definition.status, removeAllPlays = true)
        }
        sync.refreshAsync(TrackingRefreshIntent.INVALIDATED)
    }

    override suspend fun refresh(intent: TrackingRefreshIntent) {
        sync.ensureLoaded()
        sync.refresh(intent)
    }

    private fun target(item: LibraryEntryInput): WeTrakrTarget? {
        val known = sync.currentProjection().entryFor(item.itemId, item.itemType)?.media
        if (known != null) {
            return WeTrakrTarget(isMovie = known.isMovie, ids = known.ids, title = known.title, year = known.year, media = known)
        }
        val isMovie = weTrakrTypeMatches(true, item.itemType)
        val reference = buildTrackingMediaReference(
            contentType = if (isMovie) "movie" else "series",
            parentMetaId = item.imdbId?.takeIf { it.startsWith("tt", ignoreCase = true) } ?: item.itemId,
            title = item.title,
            releaseInfo = item.releaseInfo ?: item.year?.toString()
        ).let { reference ->
            if (reference.ids.tmdb == null && item.tmdbId != null) {
                reference.copy(ids = reference.ids.copy(tmdb = item.tmdbId.toLong()))
            } else {
                reference
            }
        }
        return writes.resolve(reference)
    }

    private fun desiredKeys(desiredMembership: Map<String, Boolean>): Set<String> =
        weTrakrStatusDefinitions.filter { desiredMembership[it.key] == true }.mapTo(linkedSetOf()) { it.key }
}
