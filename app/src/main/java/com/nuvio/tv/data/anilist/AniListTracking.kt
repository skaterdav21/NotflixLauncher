package com.nuvio.tv.data.anilist

import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.tracking.TrackingCapability
import com.nuvio.tv.core.tracking.TrackingHistoryItem
import com.nuvio.tv.core.tracking.TrackingHistoryWriter
import com.nuvio.tv.core.tracking.TrackingLibraryProvider
import com.nuvio.tv.core.tracking.TrackingListStatus
import com.nuvio.tv.core.tracking.TrackingMediaReference
import com.nuvio.tv.core.tracking.TrackingMembershipRemovalConfirmation
import com.nuvio.tv.core.tracking.TrackingMutationResult
import com.nuvio.tv.core.tracking.TrackingProgressProvider
import com.nuvio.tv.core.tracking.TrackingProvider
import com.nuvio.tv.core.tracking.TrackingProviderDescriptor
import com.nuvio.tv.core.tracking.TrackingProviderId
import com.nuvio.tv.core.tracking.TrackingRatingProvider
import com.nuvio.tv.core.tracking.TrackingRefreshIntent
import com.nuvio.tv.core.tracking.TrackingScrobbleAction
import com.nuvio.tv.core.tracking.TrackingScrobbleEvent
import com.nuvio.tv.core.tracking.TrackingScrobbler
import com.nuvio.tv.core.tracking.buildTrackingMediaReference
import com.nuvio.tv.data.local.LayoutPreferenceDataStore
import com.nuvio.tv.domain.model.LibraryEntryInput
import com.nuvio.tv.domain.model.ListMembershipChanges
import com.nuvio.tv.domain.model.ListMembershipSnapshot
import com.nuvio.tv.domain.model.WatchProgress
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Signs the active profile in to AniList with an access token and signs it out again. */
@Singleton
class AniListAccount @Inject internal constructor(
    internal val store: AniListAuthStore,
    internal val api: AniListApiClient,
    internal val sync: AniListSyncRepository
) {
    val state = store.state

    val isConfigured: Boolean get() = AniListConfig.isConfigured

    /** [raw] is either the token itself or the address the browser ended up on after approving. */
    suspend fun connect(raw: String): Boolean {
        store.refreshExpiry()
        val scope = store.scope()
        if (!AniListConfig.isConfigured) {
            store.setError(AniListAuthError.MISSING_CLIENT_ID, scope)
            return false
        }
        val (token, expiresInSeconds) = parseToken(raw) ?: run {
            store.setError(AniListAuthError.INVALID_TOKEN, scope)
            return false
        }
        store.setBusy(true, scope)
        try {
            val expiresAt = expiresInSeconds?.let { System.currentTimeMillis() + it * 1_000L }
            if (!store.authorize(token, expiresAt, scope)) return false
            val authorizedScope = store.scope()
            val viewer = try {
                api.viewer(authorizedScope)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                store.clearAuth(authorizedScope, AniListAuthError.INVALID_TOKEN)
                return false
            }
            store.saveViewer(viewer, authorizedScope)
            sync.refresh(TrackingRefreshIntent.INVALIDATED)
            return true
        } finally {
            store.setBusy(false, store.scope())
        }
    }

    fun disconnect() {
        store.clearAuth(store.scope())
    }

    fun syncNow() {
        sync.refreshAsync(TrackingRefreshIntent.USER_INITIATED)
    }

    private fun parseToken(raw: String): Pair<String, Long?>? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        if (!text.contains("access_token=")) {
            return text.takeIf { it.none(Char::isWhitespace) && it.length >= MIN_TOKEN_LENGTH }?.let { it to null }
        }
        val params = text.substringAfter('#', text.substringAfter('?', text)).split('&')
            .mapNotNull { pair ->
                val key = pair.substringBefore('=', "")
                if (key.isBlank()) null else key to pair.substringAfter('=', "")
            }.toMap()
        val token = params["access_token"]?.takeIf(String::isNotBlank) ?: return null
        return token to params["expires_in"]?.toLongOrNull()?.takeIf { it > 0L }
    }

    private companion object {
        const val MIN_TOKEN_LENGTH = 40
    }
}

@Singleton
class AniListTrackingProvider @Inject internal constructor(
    account: AniListAccount,
    profiles: ProfileManager,
    override val scrobbler: AniListScrobbler
) : TrackingProvider {
    private val auth = account.store
    override val descriptor = TrackingProviderDescriptor(
        TrackingProviderId.ANILIST,
        "AniList",
        setOf(
            TrackingCapability.AUTHENTICATION,
            TrackingCapability.LIBRARY_READ,
            TrackingCapability.LIBRARY_WRITE,
            TrackingCapability.WATCHED_READ,
            TrackingCapability.WATCHED_WRITE,
            TrackingCapability.PROGRESS_READ,
            TrackingCapability.PROGRESS_WRITE,
            TrackingCapability.SCROBBLE,
            TrackingCapability.RATINGS
        )
    )
    override val isAuthenticated = combine(auth.state, profiles.activeProfileId) { authorization, profileId ->
        authorization.isAuthenticated && authorization.scope.profileId == profileId
    }.stateIn(
        CoroutineScope(SupervisorJob() + Dispatchers.IO),
        SharingStarted.Eagerly,
        auth.state.value.isAuthenticated && auth.scope().profileId == profiles.activeProfileId.value
    )
}

/** Writes to the AniList list: status, progress and score. */
@Singleton
class AniListWrites @Inject internal constructor(
    private val sync: AniListSyncRepository,
    private val api: AniListApiClient
) {
    private val writeLock = Mutex()

    internal suspend fun scrobble(event: TrackingScrobbleEvent) {
        if (event.progressPercent < COMPLETION_THRESHOLD_PERCENT) return
        val scope = sync.currentScope()
        val target = resolve(event.media) ?: return
        writeLock.withLock { updateProgress(scope, target.mediaId, target.episode) }
    }

    internal suspend fun addToHistory(profileId: Int, items: Collection<TrackingHistoryItem>): TrackingMutationResult {
        val scope = sync.currentScope().takeIf { it.profileId == profileId } ?: return TrackingMutationResult(0)
        val targets = mutableMapOf<Long, Int>()
        var notFound = 0
        items.forEach { item ->
            val target = resolve(item.media)
            if (target == null) {
                notFound += 1
            } else {
                targets[target.mediaId] = maxOf(targets[target.mediaId] ?: 0, target.episode)
            }
        }
        writeLock.withLock { targets.forEach { (mediaId, episode) -> updateProgress(scope, mediaId, episode) } }
        return TrackingMutationResult(attemptedCount = items.size, notFoundCount = notFound)
    }

    internal suspend fun removeFromHistory(profileId: Int, items: Collection<TrackingMediaReference>): TrackingMutationResult {
        val scope = sync.currentScope().takeIf { it.profileId == profileId } ?: return TrackingMutationResult(0)
        val targets = mutableMapOf<Long, Int>()
        var notFound = 0
        items.forEach { media ->
            val target = resolve(media)
            if (target == null) {
                notFound += 1
            } else {
                targets[target.mediaId] = minOf(targets[target.mediaId] ?: Int.MAX_VALUE, target.episode)
            }
        }
        writeLock.withLock {
            targets.forEach { (mediaId, episode) ->
                val (media, current) = currentEntry(scope, mediaId) ?: return@forEach
                current ?: return@forEach
                if (current.effectiveProgress() < episode) return@forEach
                val nextProgress = (episode - 1).coerceAtLeast(0)
                val nextStatus = when {
                    current.status == AniListListStatus.COMPLETED && nextProgress > 0 -> AniListListStatus.CURRENT
                    current.status == AniListListStatus.COMPLETED -> AniListListStatus.PLANNING
                    else -> current.status
                }
                val saved = api.saveEntry(scope, mediaId, status = nextStatus, progress = nextProgress)
                sync.applyEntry(scope, saved, media)
            }
        }
        return TrackingMutationResult(attemptedCount = items.size, notFoundCount = notFound)
    }

    internal suspend fun setStatus(scope: AniListAuthScope, mediaId: Long, status: String) {
        writeLock.withLock {
            val (media, current) = currentEntry(scope, mediaId) ?: throw AniListNotFoundException("AniList media not found")
            val total = media.totalEpisodeCount()
            val progress = if (status == AniListListStatus.COMPLETED && total > 0) total else null
            if (current?.status == status && progress == null) return
            val saved = api.saveEntry(scope, mediaId, status = status, progress = progress)
            sync.applyEntry(scope, saved, media)
        }
    }

    internal suspend fun deleteEntry(scope: AniListAuthScope, mediaId: Long) {
        writeLock.withLock {
            val (_, current) = currentEntry(scope, mediaId) ?: return
            current ?: return
            api.deleteEntry(scope, current.id)
            sync.removeEntry(scope, mediaId)
        }
    }

    internal suspend fun setScore(scope: AniListAuthScope, mediaId: Long, scoreRaw: Int) {
        writeLock.withLock {
            val (media, current) = currentEntry(scope, mediaId) ?: throw AniListNotFoundException("AniList media not found")
            if (current == null && scoreRaw <= 0) return
            val saved = api.saveEntry(
                scope,
                mediaId,
                status = if (current == null) AniListListStatus.COMPLETED else null,
                progress = if (current == null && media.totalEpisodeCount() > 0) media.totalEpisodeCount() else null,
                scoreRaw = scoreRaw
            )
            sync.applyEntry(scope, saved, media)
        }
    }

    internal suspend fun resolve(media: TrackingMediaReference): AniListTarget? = try {
        sync.resolver.resolve(media, sync.currentSnapshot())
    } catch (error: CancellationException) {
        throw error
    } catch (error: AniListAuthException) {
        throw error
    } catch (_: Exception) {
        null
    }

    private suspend fun updateProgress(scope: AniListAuthScope, mediaId: Long, episode: Int) {
        val (media, current) = currentEntry(scope, mediaId) ?: return
        if (current != null && current.progress >= episode) return
        val total = media.totalEpisodeCount()
        var status = AniListListStatus.CURRENT
        if (current?.status == AniListListStatus.REPEATING) status = AniListListStatus.REPEATING
        if (total > 0 && episode >= total) status = AniListListStatus.COMPLETED
        val progress = if (total > 0 && episode > total) total else episode
        val saved = api.saveEntry(scope, mediaId, status = status, progress = progress)
        sync.applyEntry(scope, saved, media)
    }

    private suspend fun currentEntry(scope: AniListAuthScope, mediaId: Long): Pair<AniListMedia, AniListEntry?>? {
        sync.currentSnapshot()?.entries?.firstOrNull { it.mediaId == mediaId }?.let { entry ->
            entry.media?.let { return it to entry }
        }
        return api.mediaById(scope, mediaId)
    }

    companion object {
        const val COMPLETION_THRESHOLD_PERCENT = 80.0
    }
}

@Singleton
class AniListScrobbler @Inject internal constructor(
    private val writes: AniListWrites,
    private val auth: AniListAuthStore
) : TrackingScrobbler {
    override val providerId = TrackingProviderId.ANILIST

    override suspend fun scrobble(action: TrackingScrobbleAction, event: TrackingScrobbleEvent) {
        if (action != TrackingScrobbleAction.STOP || !auth.state.value.isAuthenticated) return
        writes.scrobble(event)
    }
}

@Singleton
class AniListHistoryWriter @Inject internal constructor(
    private val writes: AniListWrites
) : TrackingHistoryWriter {
    override val providerId = TrackingProviderId.ANILIST

    override suspend fun addToHistory(profileId: Int, items: Collection<TrackingHistoryItem>) =
        writes.addToHistory(profileId, items)

    override suspend fun removeFromHistory(profileId: Int, items: Collection<TrackingMediaReference>) =
        writes.removeFromHistory(profileId, items)
}

@Singleton
class AniListLibraryProvider @Inject internal constructor(
    private val sync: AniListSyncRepository,
    private val writes: AniListWrites,
    auth: AniListAuthStore,
    profiles: ProfileManager,
    tracking: AniListTrackingProvider
) : TrackingLibraryProvider {
    override val providerId = TrackingProviderId.ANILIST
    override val isAuthenticated = tracking.isAuthenticated
    override val isRefreshing = combine(sync.state, auth.state, profiles.activeProfileId) { state, authorization, profileId ->
        state.isLoading && authorization.isAuthenticated && state.scope == authorization.scope &&
            authorization.scope.profileId == profileId
    }.distinctUntilChanged()

    private val projection: Flow<AniListProjection> =
        combine(sync.projectionState, auth.state, profiles.activeProfileId) { state, authorization, profileId ->
            if (authorization.isAuthenticated && authorization.scope.profileId == profileId && state.scope == authorization.scope) {
                state.projection
            } else {
                AniListProjection.Empty
            }
        }.distinctUntilChanged()

    override val items = projection.map { it.libraryEntries }
        .onStart { sync.refreshAsync(TrackingRefreshIntent.AUTOMATIC) }
        .distinctUntilChanged()
    override val tabs = combine(projection, tracking.isAuthenticated) { projection, authenticated ->
        if (authenticated) projection.tabs else emptyList()
    }.distinctUntilChanged()

    override fun recognizesListKey(key: String): Boolean = aniListStatusDefinition(key) != null

    override fun observeMembership(itemId: String, itemType: String): Flow<Set<String>> =
        projection.map { it.membershipKeys(itemId) }.distinctUntilChanged()

    override fun toggledDefaultMembership(currentMembership: Map<String, Boolean>): Map<String, Boolean> =
        currentMembership.mapValues { false }.toMutableMap().apply {
            if (currentMembership.values.none { it }) {
                this[aniListStatusDefinitions.single { it.status == AniListListStatus.PLANNING }.key] = true
            }
        }

    override suspend fun getMembershipSnapshot(item: LibraryEntryInput): ListMembershipSnapshot {
        sync.ensureLoaded()
        val keys = sync.currentProjection().membershipKeys(item.itemId)
        return ListMembershipSnapshot(aniListStatusDefinitions.associate { it.key to (it.key in keys) })
    }

    override suspend fun membershipRemovalConfirmation(
        item: LibraryEntryInput,
        changes: ListMembershipChanges
    ): TrackingMembershipRemovalConfirmation? = null

    override suspend fun applyMembershipChanges(
        item: LibraryEntryInput,
        changes: ListMembershipChanges,
        destructiveRemovalConfirmed: Boolean
    ) {
        sync.ensureLoaded()
        val scope = sync.currentScope()
        val desired = aniListStatusDefinitions.filter { changes.desiredMembership[it.key] == true }
        require(desired.size <= 1) { "An AniList title can only be in one list" }
        val mediaId = sync.currentProjection().mediaIdFor(item.itemId) ?: writes.resolve(
            buildTrackingMediaReference(
                contentType = item.itemType,
                parentMetaId = item.itemId,
                title = item.title,
                releaseInfo = item.releaseInfo ?: item.year?.toString()
            )
        )?.mediaId ?: throw IllegalStateException("This title could not be found on AniList")
        val target = desired.singleOrNull()
        if (target == null) {
            writes.deleteEntry(scope, mediaId)
        } else {
            writes.setStatus(scope, mediaId, target.status)
        }
        sync.refreshAsync(TrackingRefreshIntent.INVALIDATED)
    }

    override suspend fun refresh(intent: TrackingRefreshIntent) {
        sync.ensureLoaded()
        sync.refresh(intent)
    }
}

@Singleton
class AniListProgressProvider @Inject internal constructor(
    private val sync: AniListSyncRepository,
    auth: AniListAuthStore,
    profiles: ProfileManager,
    layout: LayoutPreferenceDataStore
) : TrackingProgressProvider {
    override val providerId = TrackingProviderId.ANILIST
    override val isAuthenticated = combine(auth.state, profiles.activeProfileId) { authorization, profileId ->
        authorization.isAuthenticated && authorization.scope.profileId == profileId
    }.distinctUntilChanged()
    private val projection = combine(sync.projectionState, auth.state, profiles.activeProfileId) { state, authorization, profileId ->
        if (authorization.isAuthenticated && authorization.scope.profileId == profileId && state.scope == authorization.scope) {
            state.projection
        } else {
            AniListProjection.Empty
        }
    }.distinctUntilChanged()

    override val allProgress = projection.map { it.progress }.loadOnStart()
    override val watchedItems = projection.map { it.watchedItems }.loadOnStart()
    override val watchedMovieIds = projection.map { it.watchedMovieIds }.loadOnStart()
    override val nextUpSeeds = combine(projection, layout.nextUpFromFurthestEpisode) { projection, furthest ->
        projection.nextUp(furthest)
    }.loadOnStart()
    override val remoteProgressLoaded = combine(sync.state, auth.state, profiles.activeProfileId) { state, authorization, profileId ->
        state.hasLoaded && state.scope == authorization.scope && authorization.scope.profileId == profileId &&
            authorization.isAuthenticated
    }.distinctUntilChanged()

    override fun episodeProgress(contentId: String): Flow<Map<Pair<Int, Int>, WatchProgress>> = flowOf(emptyMap())

    override fun airedEpisodeOrder(contentId: String): Flow<List<Pair<Int, Int>>> = flowOf(emptyList())

    override fun isWatched(contentId: String, videoId: String?, season: Int?, episode: Int?): Flow<Boolean> =
        projection.map { it.isWatched(contentId, season, episode) }.loadOnStart()

    override suspend fun watchedShowEpisodes(): Map<String, Set<Pair<Int, Int>>> {
        sync.ensureLoaded()
        sync.refresh(TrackingRefreshIntent.AUTOMATIC)
        return sync.currentProjection().watchedShowEpisodes
    }

    override suspend fun showIdSiblings(): Map<String, Set<String>> {
        sync.ensureLoaded()
        return sync.currentProjection().showIdSiblings
    }

    override suspend fun refresh(intent: TrackingRefreshIntent) {
        sync.ensureLoaded()
        sync.refresh(intent)
    }

    override suspend fun removeProgress(contentId: String, season: Int?, episode: Int?) {
        sync.dismiss(sync.currentScope(), contentId)
    }

    override fun applyOptimisticProgress(progress: WatchProgress, quiet: Boolean) = Unit
    override fun applyOptimisticRemoval(contentId: String, season: Int?, episode: Int?) = Unit
    override fun clearOptimistic() = Unit
    override fun isHiddenFromProgress(contentId: String): Boolean = false

    override suspend fun prepareNextUpSeed(progress: WatchProgress): WatchProgress = progress

    private fun <T> Flow<T>.loadOnStart(): Flow<T> = onStart {
        sync.ensureLoaded()
        sync.refreshAsync(TrackingRefreshIntent.AUTOMATIC)
    }.distinctUntilChanged()
}

@Singleton
class AniListRatings @Inject internal constructor(
    private val sync: AniListSyncRepository,
    private val writes: AniListWrites
) : TrackingRatingProvider {
    override val providerId = TrackingProviderId.ANILIST
    override val changes: Flow<Any?> = sync.state

    override fun supports(media: TrackingMediaReference): Boolean =
        media.episode == null && (media.ids.anilist != null || media.ids.mal != null || media.ids.imdb != null ||
            media.catalog?.contentId != null)

    override fun rating(media: TrackingMediaReference): Double? {
        val projection = sync.currentProjection()
        val contentId = media.catalog?.contentId ?: media.ids.imdb ?: return null
        val mediaId = projection.mediaIdFor(contentId) ?: return null
        val score = projection.entryByMediaId[mediaId]?.score ?: return null
        return (score / 10.0).takeIf { it > 0.0 }
    }

    override suspend fun rate(profileId: Int, media: TrackingMediaReference, rating: Int?): TrackingMutationResult {
        val scope = sync.currentScope()
        if (scope.profileId != profileId) return TrackingMutationResult(attemptedCount = 1, notFoundCount = 1)
        val target = writes.resolve(media) ?: return TrackingMutationResult(attemptedCount = 1, notFoundCount = 1)
        writes.setScore(scope, target.mediaId, (rating ?: 0) * 10)
        return TrackingMutationResult(attemptedCount = 1)
    }

    override fun onEnabled() {
        sync.refreshAsync(TrackingRefreshIntent.INVALIDATED)
    }
}

internal fun TrackingListStatus.aniListStatus(): String = aniListStatusFor(this)
