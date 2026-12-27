package com.nuvio.tv.data.repository

import com.nuvio.tv.data.local.WatchProgressSource
import com.nuvio.tv.core.auth.AuthManager
import com.nuvio.tv.core.sync.WatchProgressSyncService
import com.nuvio.tv.core.sync.WatchStateMutationStore
import com.nuvio.tv.core.sync.WatchedItemsSyncService
import android.os.SystemClock
import android.util.Log
import com.nuvio.tv.data.local.TraktSettingsDataStore
import com.nuvio.tv.data.local.WatchProgressPreferences
import com.nuvio.tv.data.local.WatchedItemsPreferences
import com.nuvio.tv.data.mediaserver.ServerWatchMark
import com.nuvio.tv.data.mediaserver.ServerWatched
import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.domain.model.WatchedItem
import com.nuvio.tv.core.tmdb.TmdbService
import com.nuvio.tv.core.tracking.TrackingHistoryItem
import com.nuvio.tv.core.tracking.TrackingHistoryWriterRegistry
import com.nuvio.tv.core.tracking.TrackingProgressProvider
import com.nuvio.tv.core.tracking.TrackingProgressProviderRegistry
import com.nuvio.tv.core.tracking.mergeProgressProjectionWithRetainedLocal
import com.nuvio.tv.core.tracking.mergeWatchedEpisodeProjection
import com.nuvio.tv.core.tracking.TrackingProviderId
import com.nuvio.tv.core.tracking.buildTrackingMediaReference
import com.nuvio.tv.core.tracking.effectiveWatchProgressSource
import com.nuvio.tv.core.tracking.localCompletionThresholdFor
import kotlinx.coroutines.CancellationException
import com.nuvio.tv.core.tracking.providerId
import com.nuvio.tv.domain.repository.MetaRepository
import com.nuvio.tv.domain.repository.WatchProgressRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.async
import javax.inject.Inject
import javax.inject.Singleton

private const val REMOTE_PROGRESS_WRITE_DEDUP_WINDOW_MS = 5_000L

private data class RemoteProgressWriteKey(
    val profileId: Int,
    val progressKey: String
)

private data class RemoteProgressWrite(
    val progress: WatchProgress,
    val sentAtMs: Long
)

internal class RemoteProgressWriteDeduplicator(
    private val windowMs: Long = REMOTE_PROGRESS_WRITE_DEDUP_WINDOW_MS
) {
    private val lock = Any()
    private val recentWrites = mutableMapOf<RemoteProgressWriteKey, RemoteProgressWrite>()

    fun shouldSend(
        profileId: Int,
        progressKey: String,
        progress: WatchProgress,
        nowMs: Long
    ): Boolean = synchronized(lock) {
        recentWrites.entries.removeAll { (_, write) ->
            val elapsedMs = nowMs - write.sentAtMs
            elapsedMs < 0L || elapsedMs >= windowMs
        }
        val key = RemoteProgressWriteKey(profileId, progressKey)
        val normalizedProgress = progress.copy(lastWatched = 0L)
        if (recentWrites[key]?.progress == normalizedProgress) {
            return@synchronized false
        }
        recentWrites[key] = RemoteProgressWrite(normalizedProgress, nowMs)
        true
    }
}

internal fun resolveProviderEpisodeProgress(
    contentId: String,
    season: Int,
    episode: Int,
    episodeProgress: Map<Pair<Int, Int>, WatchProgress>,
    allProgress: List<WatchProgress>
): WatchProgress? {
    val liveProgress = allProgress
        .asSequence()
        .filter { progress ->
            progress.contentId.equals(contentId, ignoreCase = true) &&
                progress.season == season &&
                progress.episode == episode
        }
        .maxByOrNull(WatchProgress::lastWatched)
    return listOfNotNull(episodeProgress[season to episode], liveProgress)
        .maxByOrNull(WatchProgress::lastWatched)
}

@Singleton
@OptIn(ExperimentalCoroutinesApi::class)
class WatchProgressRepositoryImpl(
    internal val watchProgressPreferences: WatchProgressPreferences,
    internal val traktSettingsDataStore: TraktSettingsDataStore,
    private val layoutPreferenceDataStore: com.nuvio.tv.data.local.LayoutPreferenceDataStore,
    internal val watchProgressSyncService: WatchProgressSyncService,
    internal val watchedItemsPreferences: WatchedItemsPreferences,
    internal val watchedItemsSyncService: WatchedItemsSyncService,
    internal val authManager: AuthManager,
    internal val metaRepository: MetaRepository,
    internal val tmdbService: TmdbService,
    internal val profileManager: com.nuvio.tv.core.profile.ProfileManager,
    internal val trackingProgressProviders: TrackingProgressProviderRegistry,
    internal val trackingHistoryWriters: TrackingHistoryWriterRegistry,
    internal val mutationStore: WatchStateMutationStore,
    internal val serverWatched: ServerWatched,
    internal val addonEventDispatcher: AddonEventDispatcher,
    syncDispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO,
) : WatchProgressRepository {
    @Inject
    constructor(
        watchProgressPreferences: WatchProgressPreferences,
        traktSettingsDataStore: TraktSettingsDataStore,
        layoutPreferenceDataStore: com.nuvio.tv.data.local.LayoutPreferenceDataStore,
        watchProgressSyncService: WatchProgressSyncService,
        watchedItemsPreferences: WatchedItemsPreferences,
        watchedItemsSyncService: WatchedItemsSyncService,
        authManager: AuthManager,
        metaRepository: MetaRepository,
        tmdbService: TmdbService,
        profileManager: com.nuvio.tv.core.profile.ProfileManager,
        trackingProgressProviders: TrackingProgressProviderRegistry,
        trackingHistoryWriters: TrackingHistoryWriterRegistry,
        mutationStore: WatchStateMutationStore,
        serverWatched: ServerWatched,
        addonEventDispatcher: AddonEventDispatcher,
    ) : this(
        watchProgressPreferences = watchProgressPreferences,
        traktSettingsDataStore = traktSettingsDataStore,
        layoutPreferenceDataStore = layoutPreferenceDataStore,
        watchProgressSyncService = watchProgressSyncService,
        watchedItemsPreferences = watchedItemsPreferences,
        watchedItemsSyncService = watchedItemsSyncService,
        authManager = authManager,
        metaRepository = metaRepository,
        tmdbService = tmdbService,
        profileManager = profileManager,
        trackingProgressProviders = trackingProgressProviders,
        trackingHistoryWriters = trackingHistoryWriters,
        mutationStore = mutationStore,
        serverWatched = serverWatched,
        addonEventDispatcher = addonEventDispatcher,
        syncDispatcher = Dispatchers.IO
    )

    companion object {
        internal const val TAG = "WatchProgressRepo"
        internal const val METADATA_MAX_ATTEMPTS = 3
    }

    internal data class EpisodeMetadata(
        val title: String?,
        val thumbnail: String?,
        val runtimeMs: Long = 0L
    )

    internal data class ContentMetadata(
        val name: String?,
        val poster: String?,
        val backdrop: String?,
        val logo: String?,
        val episodes: Map<Pair<Int, Int>, EpisodeMetadata>,
        val runtimeMs: Long = 0L
    )

    internal data class ProfileContentKey(
        val profileId: Int,
        val contentId: String
    )

    internal val syncScope = CoroutineScope(SupervisorJob() + syncDispatcher)
    internal val hydratedProgressKeys = mutableSetOf<ProfileContentKey>()
    internal data class MetadataAttempt(val count: Int, val lastAttemptEpochMs: Long)
    internal val metadataAttempts = mutableMapOf<ProfileContentKey, MetadataAttempt>()
    internal var metadataRetryWindowMs = 2_000L
    internal var metadataClock: () -> Long = System::currentTimeMillis
    private var lastHydratedProfileId: Int? = null
    internal val syncJobs = mutableMapOf<Int, Job>()
    internal val syncJobsLock = Any()
    private val remoteProgressWriteDeduplicator = RemoteProgressWriteDeduplicator()
    var isSyncingFromRemote = false
    var hasCompletedInitialPull = false
    var hasCompletedInitialWatchedItemsPull = false

    internal val metadataState = MutableStateFlow<Map<String, ContentMetadata>>(emptyMap())
    internal val optimisticContinueWatchingUpdates = MutableSharedFlow<WatchProgress>(
        replay = 1,
        extraBufferCapacity = 16
    )
    // Optimistic watched-movie toggles, keyed by the profile that made them.
    private val optimisticWatchedMovieAdditions = MutableStateFlow<Map<Int, Set<String>>>(emptyMap())
    private val optimisticWatchedMovieRemovals = MutableStateFlow<Map<Int, Set<String>>>(emptyMap())
    internal val metadataMutex = Mutex()
    internal val inFlightMetadataKeys = mutableSetOf<ProfileContentKey>()
    internal val metadataHydrationLimit = 30

    @OptIn(FlowPreview::class)
    private val progressProviderConnections = combine(
        trackingProgressProviders.providers().map { provider ->
            provider.isAuthenticated.map { authenticated -> provider.providerId to authenticated }
        }
    ) { states -> states.toMap() }
    @Volatile private var activeProgressProviderId: TrackingProviderId? = null

    private val _activeProgressProviderState = MutableStateFlow<TrackingProgressProvider?>(null)
    internal val activeProgressProviderState: StateFlow<TrackingProgressProvider?> =
        _activeProgressProviderState.asStateFlow()

    private val _progressProviderResolved = MutableStateFlow(false)
    override val progressProviderResolved: StateFlow<Boolean> = _progressProviderResolved.asStateFlow()

    /**
     * The progress provider [requestedSource] resolves to: the provider it names while that provider is
     * connected, else none. Hold back a disconnect briefly so a profile whose credentials are still
     * loading after a switch doesn't resolve to local progress.
     */
    @OptIn(FlowPreview::class)
    private fun progressProviderFor(requestedSource: Flow<WatchProgressSource>): Flow<TrackingProgressProvider?> =
        combine(
            requestedSource,
            progressProviderConnections
        ) { requested, connections ->
            val provider = effectiveWatchProgressSource(requested) { providerId -> connections[providerId] == true }
                .providerId
                ?.let(trackingProgressProviders::provider)
            val shouldDebounceNull = provider == null && requested.providerId != null
            provider to shouldDebounceNull
        }.debounce { (_, shouldDebounceNull) ->
            if (shouldDebounceNull) 100L else 0L
        }.map { (provider, _) ->
            provider
        }.distinctUntilChanged()

    private val activeProgressProviderSource: Flow<TrackingProgressProvider?> =
        progressProviderFor(traktSettingsDataStore.watchProgressSource)

    // Share the profile's own resolution so each Details wait doesn't restart the disconnect debounce.
    // Clear it on a switch, even if we switch back before the next profile resolves.
    private val resolvedProfileProvider = profileManager.activeProfileId.flatMapLatest { profileId ->
        progressProviderFor(traktSettingsDataStore.observeWatchProgressSource(profileId))
            .map { profileId to it }
            .onStart<Pair<Int, TrackingProgressProvider?>?> { emit(null) }
    }.stateIn(syncScope, SharingStarted.Eagerly, null)

    init {
        syncScope.launch {
            activeProgressProviderSource.collect { provider ->
                activeProgressProviderId = provider?.providerId
                _activeProgressProviderState.value = provider
                _progressProviderResolved.value = true
            }
        }
        syncScope.launch { acknowledgeReportedProviderMarks() }
    }

    override fun observeRemoteProgressLoaded(): Flow<Boolean> {
        return activeProgressProviderFlow().flatMapLatest { provider ->
            provider?.remoteProgressLoaded ?: flowOf(true)
        }.distinctUntilChanged()
    }

    /**
     * The active provider state is [profileId]'s once it was resolved at least once and equals what
     * [profileId]'s own stored source resolves to. The state itself is resolved from the active-profile
     * source, which can still hold the previous profile's value right after a switch (or the default
     * profile's before the active profile is resolved); comparing it with [profileId]'s own resolution
     * keeps a wait for [profileId] from ending on that profile's provider.
     */
    override fun observeRemoteProgressLoaded(profileId: Int): Flow<Boolean> =
        combine(
            profileManager.activeProfileId,
            progressProviderResolved,
            activeProgressProviderState,
            resolvedProfileProvider
        ) { activeProfileId, resolved, activeProvider, profileProvider ->
            ProfileProviderMatch(
                matches = activeProfileId == profileId && resolved && profileProvider == (profileId to activeProvider),
                provider = activeProvider
            )
        }.distinctUntilChanged().flatMapLatest { match ->
            if (!match.matches) flowOf(false) else match.provider?.remoteProgressLoaded ?: flowOf(true)
        }.distinctUntilChanged()

    /** Whether the active provider state is the one a profile's settings resolve to, and that provider. */
    private data class ProfileProviderMatch(val matches: Boolean, val provider: TrackingProgressProvider?)

    override val allProgress: Flow<List<WatchProgress>>
        get() = profileManager.activeProfileId.flatMapLatest { profileId ->
            if (lastHydratedProfileId != profileId) {
                lastHydratedProfileId = profileId
                metadataState.value = emptyMap()
                synchronized(hydratedProgressKeys) {
                    hydratedProgressKeys.removeAll { it.profileId == profileId }
                }
                synchronized(metadataAttempts) {
                    metadataAttempts.keys.removeAll { it.profileId == profileId }
                }
            }
            activeProgressProviderFlow().flatMapLatest { provider ->
                if (provider != null) {
                    combine(
                        provider.allProgress,
                        watchProgressPreferences.observeAllProgress(profileId),
                        metadataState
                    ) { items, localItems, metadata ->
                        mergeProgressProjectionWithRetainedLocal(
                            providerEntries = items,
                            localEntries = localItems,
                            retainsLocalProgress = provider::retainsLocalProgress
                        ).map { progress -> enrichWithMetadata(progress, metadata) }
                            .sortedByDescending(WatchProgress::lastWatched)
                    }.onEach { items ->
                        val needsMetadata = items.filter { progress ->
                            val key = ProfileContentKey(profileId, progress.contentId)
                            (progress.poster == null || progress.backdrop == null ||
                                progress.episodeTitle == null) &&
                                synchronized(hydratedProgressKeys) { key !in hydratedProgressKeys } &&
                                canAttemptMetadata(key)
                        }
                        if (needsMetadata.isNotEmpty()) hydrateMetadata(needsMetadata, profileId)
                    }
                } else {
                    watchProgressPreferences.observeAllProgress(profileId)
                        .onEach { items ->
                            val needsArtwork = items.filter { progress ->
                                val key = ProfileContentKey(profileId, progress.contentId)
                                progress.poster == null && progress.backdrop == null &&
                                    synchronized(hydratedProgressKeys) { key !in hydratedProgressKeys } &&
                                    canAttemptMetadata(key)
                            }
                            if (needsArtwork.isNotEmpty()) {
                                syncScope.launch { hydrateProgressArtwork(needsArtwork, profileId) }
                            }
                        }
                }
            }
        }

    override val continueWatching: Flow<List<WatchProgress>>
        get() = allProgress.map { list -> list.filter { it.isInProgress() } }

    override val watchedItems: Flow<List<WatchedItem>>
        get() = activeProgressProviderFlow().flatMapLatest { provider ->
            provider?.watchedItems ?: watchedItemsPreferences.allItems
        }.distinctUntilChanged()

    override val tasteHistory: Flow<List<WatchedItem>>
        get() = activeProgressProviderFlow().flatMapLatest { provider ->
            provider?.tasteHistory ?: watchedItemsPreferences.allItems
        }.distinctUntilChanged().flowOn(Dispatchers.Default)

    override fun getProgress(contentId: String): Flow<WatchProgress?> {
        return profileManager.activeProfileId.flatMapLatest { profileId ->
            getProgress(contentId, profileId)
        }
    }

    override fun getProgress(contentId: String, profileId: Int): Flow<WatchProgress?> {
        return profileProgressProviderFlow(profileId)
            .flatMapLatest { provider ->
                if (provider != null) {
                    combine(
                        provider.allProgress.map { items ->
                            items
                                .filter { it.contentId.equals(contentId, ignoreCase = true) }
                                .maxByOrNull(WatchProgress::lastWatched)
                        },
                        watchProgressPreferences.getProgress(contentId, profileId)
                    ) { remote, local ->
                        resolveMergedItemProgress(remote, local)
                    }
                } else {
                    watchProgressPreferences.getProgress(contentId, profileId)
                }
            }
    }

    override fun getEpisodeProgress(contentId: String, season: Int, episode: Int): Flow<WatchProgress?> {
        return profileManager.activeProfileId.flatMapLatest { profileId ->
            getEpisodeProgress(contentId, season, episode, profileId)
        }
    }

    override fun getEpisodeProgress(
        contentId: String,
        season: Int,
        episode: Int,
        profileId: Int
    ): Flow<WatchProgress?> {
        return profileProgressProviderFlow(profileId)
            .flatMapLatest { provider ->
                if (provider != null) {
                    combine(
                        provider.episodeProgress(contentId),
                        provider.allProgress,
                        watchProgressPreferences.getEpisodeProgress(contentId, season, episode, profileId)
                    ) { items, allProgress, local ->
                        val remote = resolveProviderEpisodeProgress(
                            contentId = contentId,
                            season = season,
                            episode = episode,
                            episodeProgress = items,
                            allProgress = allProgress
                        )
                        resolveMergedItemProgress(remote, local)
                    }
                } else {
                    watchProgressPreferences.getEpisodeProgress(contentId, season, episode, profileId)
                }
            }
    }

    private fun resolveMergedItemProgress(remote: WatchProgress?, local: WatchProgress?): WatchProgress? =
        when {
            remote == null -> local
            local == null -> remote
            local.lastWatched >= remote.lastWatched -> local
            else -> remote
        }

    override fun getAllEpisodeProgress(contentId: String): Flow<Map<Pair<Int, Int>, WatchProgress>> {
        return profileManager.activeProfileId.flatMapLatest { profileId ->
            getAllEpisodeProgress(contentId, profileId)
        }
    }

    override fun getAllEpisodeProgress(
        contentId: String,
        profileId: Int
    ): Flow<Map<Pair<Int, Int>, WatchProgress>> {
        return profileProgressProviderFlow(profileId)
            .flatMapLatest { provider ->
                if (provider != null) {
                    combine(
                        provider.episodeProgress(contentId).onStart { emit(emptyMap()) },
                        provider.allProgress.map { items ->
                            items.filter {
                                it.contentId.equals(contentId, ignoreCase = true) &&
                                    it.season != null && it.episode != null
                            }
                        }
                    ) { remoteMap, liveEpisodes ->
                        val merged = remoteMap.toMutableMap()
                        liveEpisodes.forEach { episodeProgress ->
                            val seasonNum = episodeProgress.season ?: return@forEach
                            val episodeNum = episodeProgress.episode ?: return@forEach
                            merged[seasonNum to episodeNum] = episodeProgress
                        }
                        merged
                    }.distinctUntilChanged()
                } else {
                    watchProgressPreferences.getAllEpisodeProgress(contentId, profileId)
                }
            }
    }

    override fun getAiredEpisodeOrder(contentId: String): Flow<List<Pair<Int, Int>>> {
        return activeProgressProviderFlow()
            .flatMapLatest { provider ->
                provider?.airedEpisodeOrder(contentId) ?: flowOf(emptyList())
            }
            .distinctUntilChanged()
    }

    override fun observeNextUpSeeds(): Flow<List<WatchProgress>> {
        return activeProgressProviderFlow()
            .flatMapLatest { provider ->
                if (provider != null) {
                    provider.nextUpSeeds
                } else {
                    // Use watched items (fully synced with pagination) to build seeds
                    // instead of watch progress (limited to 1000 entries).
                    combine(
                        watchedItemsPreferences.allItems,
                        layoutPreferenceDataStore.nextUpFromFurthestEpisode
                    ) { items, useFurthest ->
                        items
                            .filter { item ->
                                (item.contentType.equals("series", ignoreCase = true) ||
                                    item.contentType.equals("tv", ignoreCase = true)) &&
                                    item.season != null &&
                                    item.episode != null &&
                                    item.season != 0 &&
                                    !isMalformedNextUpSeedContentId(item.contentId)
                            }
                            .groupBy { it.contentId }
                            .mapNotNull { (_, episodes) ->
                                val latest = episodes.maxWithOrNull(
                                    if (useFurthest) {
                                        compareBy<WatchedItem> { it.season ?: 0 }
                                            .thenBy { it.episode ?: 0 }
                                            .thenBy { it.watchedAt }
                                    } else {
                                        compareBy<WatchedItem> { it.watchedAt }
                                            .thenBy { it.season ?: 0 }
                                            .thenBy { it.episode ?: 0 }
                                    }
                                ) ?: return@mapNotNull null
                                WatchProgress(
                                    contentId = latest.contentId,
                                    contentType = latest.contentType,
                                    name = latest.title,
                                    poster = null,
                                    backdrop = null,
                                    logo = null,
                                    videoId = latest.contentId,
                                    season = latest.season,
                                    episode = latest.episode,
                                    episodeTitle = null,
                                    position = 1L,
                                    duration = 1L,
                                    lastWatched = latest.watchedAt,
                                    progressPercent = 100f
                                )
                            }
                    }.flowOn(Dispatchers.Default)
                }
            }
            .distinctUntilChanged()
    }

    override fun observeOptimisticContinueWatchingUpdates(): Flow<WatchProgress> {
        return optimisticContinueWatchingUpdates
    }

    override suspend fun prepareNextUpSeed(progress: WatchProgress): WatchProgress {
        return activeProgressProvider()?.prepareNextUpSeed(progress) ?: progress
    }

    @OptIn(FlowPreview::class)
    override fun observeWatchedMovieIds(): Flow<Set<String>> {
        val baseFlow = activeProgressProviderFlow()
            .flatMapLatest { provider ->
                if (provider != null) {
                    // Single items marked here stay watched until the provider reports them.
                    combine(
                        provider.watchedMovieIds,
                        watchedItemsPreferences.pendingProviderMarks
                    ) { providerIds, pendingMarks -> providerIds + pendingMarks }
                } else {
                    combine(
                        watchProgressPreferences.allProgress,
                        watchedItemsPreferences.allItems
                    ) { progressList, watchedItems ->
                        val completedIds = mutableSetOf<String>()
                        val replayingIds = mutableSetOf<String>()
                        for (progress in progressList) {
                            if (progress.isCompleted()) {
                                completedIds.add(progress.contentId)
                            } else if (progress.position > 0L ||
                                progress.progressPercent?.let { it > 0f } == true
                            ) {
                                replayingIds.add(progress.contentId)
                            }
                        }
                        val watchedItemIds = watchedItems
                            .filter { it.season == null && it.episode == null }
                            .map { it.contentId }
                            .toSet()
                        (completedIds + watchedItemIds) - replayingIds
                    }.debounce(500)
                }
            }
        return combine(
            baseFlow,
            profileManager.activeProfileId,
            optimisticWatchedMovieAdditions,
            optimisticWatchedMovieRemovals
        ) { base, profileId, additions, removals ->
            (base + additions[profileId].orEmpty()) - removals[profileId].orEmpty()
        }.distinctUntilChanged()
    }

    override fun applyOptimisticWatchedMovie(ids: Set<String>, add: Boolean) {
        val profileId = profileManager.activeProfileId.value
        if (add) {
            optimisticWatchedMovieAdditions.update { it.plusIds(profileId, ids) }
            optimisticWatchedMovieRemovals.update { it.minusIds(profileId, ids) }
        } else {
            optimisticWatchedMovieRemovals.update { it.plusIds(profileId, ids) }
            optimisticWatchedMovieAdditions.update { it.minusIds(profileId, ids) }
        }
    }

    override fun revertOptimisticWatchedMovie(ids: Set<String>, add: Boolean) {
        // The active profile may have changed since the toggle, so revert it wherever it is.
        val target = if (add) optimisticWatchedMovieAdditions else optimisticWatchedMovieRemovals
        target.update { byProfile -> byProfile.keys.fold(byProfile) { acc, profileId -> acc.minusIds(profileId, ids) } }
    }

    private fun Map<Int, Set<String>>.plusIds(profileId: Int, ids: Set<String>): Map<Int, Set<String>> =
        this + (profileId to (this[profileId].orEmpty() + ids))

    private fun Map<Int, Set<String>>.minusIds(profileId: Int, ids: Set<String>): Map<Int, Set<String>> {
        val remaining = this[profileId].orEmpty() - ids
        return if (remaining.isEmpty()) this - profileId else this + (profileId to remaining)
    }

    override suspend fun getWatchedShowEpisodes(): Map<String, Set<Pair<Int, Int>>> {
        val profileId = profileManager.activeProfileId.value
        val provider = activeProgressProvider()
        if (provider != null) {
            val providerEpisodes = provider.watchedShowEpisodes()
            if (profileManager.activeProfileId.value != profileId) return emptyMap()
            val localItems = watchedItemsPreferences.getAllItems(profileId)
            if (profileManager.activeProfileId.value != profileId) return emptyMap()
            return mergeWatchedEpisodeProjection(
                providerEpisodes = providerEpisodes,
                localItems = localItems,
                retainsLocalWatchedEpisode = provider::retainsLocalWatchedEpisode
            )
        }
        return watchedItemsPreferences.getAllItems(profileId)
            .filter { it.season != null && it.episode != null }
            .groupBy { it.contentId }
            .mapValues { (_, items) -> items.map { it.season!! to it.episode!! }.toSet() }
    }

    override suspend fun getShowIdSiblings(): Map<String, Set<String>> {
        return activeProgressProvider()?.showIdSiblings().orEmpty()
    }

    override fun isWatchedByVideoId(videoId: String, episode: Int): Boolean? {
        val providerId = activeProgressProviderId ?: return null
        return trackingProgressProviders.provider(providerId)?.isWatchedByVideoId(videoId, episode)
    }

    override fun isWatched(contentId: String, videoId: String?, season: Int?, episode: Int?): Flow<Boolean> {
        return activeProgressProviderFlow()
            .flatMapLatest { provider ->
                if (provider == null) {
                    val progressFlow = if (season != null && episode != null) {
                        watchProgressPreferences.getEpisodeProgress(contentId, season, episode)
                    } else {
                        watchProgressPreferences.getProgress(contentId)
                    }
                    return@flatMapLatest combine(
                        progressFlow,
                        watchedItemsPreferences.isWatched(contentId, season, episode)
                    ) { progressEntry, itemWatched ->
                        val hasStartedReplay = progressEntry?.let { entry ->
                            !entry.isCompleted() &&
                                (entry.position > 0L || entry.progressPercent?.let { it > 0f } == true)
                        } == true

                        if (hasStartedReplay) {
                            false
                        } else {
                            (progressEntry?.isCompleted() == true) || itemWatched
                        }
                    }
                }

                val providerWatched = provider.isWatched(contentId, videoId, season, episode)
                if (season != null || episode != null) return@flatMapLatest providerWatched
                combine(providerWatched, watchedItemsPreferences.pendingProviderMarks) { watched, pendingMarks ->
                    watched || contentId in pendingMarks || (videoId != null && videoId in pendingMarks)
                }
            }
    }

    override suspend fun saveProgress(progress: WatchProgress, syncRemote: Boolean) {
        val profileId = profileManager.activeProfileId.value
        saveProgress(progress, profileId, syncRemote)
    }

    override suspend fun saveProgress(
        progress: WatchProgress,
        profileId: Int,
        syncRemote: Boolean
    ) {
        if (progress.contentType.equals("series", ignoreCase = true) ||
            progress.contentType.equals("tv", ignoreCase = true)) {
            traktSettingsDataStore.removeDismissedNextUpKeysForContent(progress.contentId, profileId)
        }
        val progressKey = progressKey(progress)
        val shouldPushRemote = syncRemote &&
            authManager.isAuthenticated &&
            remoteProgressWriteDeduplicator.shouldSend(
                profileId = profileId,
                progressKey = progressKey,
                progress = progress,
                nowMs = SystemClock.elapsedRealtime()
            )
        if (syncRemote) {
            mutationStore.queueProgressUpserts(mapOf(progressKey to progress), profileId)
        }
        if (profileManager.activeProfileId.value == profileId) {
            activeProgressProvider()?.applyOptimisticProgress(progress, quiet = !syncRemote)
        }
        watchProgressPreferences.saveProgress(progress, profileId = profileId)

        if (shouldPushRemote) {
            syncScope.launch(NonCancellable) {
                watchProgressSyncService.pushSingleToRemote(progressKey, progress, profileId)
                    .onFailure { error ->
                        Log.w(TAG, "Failed single progress push; pending mutation retained", error)
                        triggerRemoteSync(profileId)
                    }
            }
        } else if (syncRemote && authManager.isAuthenticated) {
            triggerRemoteSync(profileId)
        }

        if (progress.isCompleted()) {
            val watchedItem = progress.toWatchedItem()
            watchedItemsPreferences.markAsWatched(watchedItem, profileId = profileId)
            if (syncRemote) {
                mutationStore.queueWatchedUpserts(listOf(watchedItem), profileId)
            }
            if (syncRemote && authManager.isAuthenticated) {
                triggerWatchedItemsSync(listOf(watchedItem), profileId = profileId)
            }
            if (profileManager.activeProfileId.value == profileId) {
                optimisticContinueWatchingUpdates.tryEmit(progress)
            }
        }
    }

    override suspend fun saveProgressBatch(
        progressList: List<WatchProgress>,
        syncRemote: Boolean,
        profileId: Int?
    ) {
        if (progressList.isEmpty()) return
        val targetProfileId = profileId ?: profileManager.activeProfileId.value
        if (syncRemote) {
            mutationStore.queueProgressUpserts(
                progressList.associateBy(::progressKey),
                targetProfileId
            )
        }
        if (syncRemote) {
            if (profileManager.activeProfileId.value == targetProfileId) {
                activeProgressProvider()?.let { provider ->
                    progressList.forEach { progress -> provider.applyOptimisticProgress(progress, quiet = false) }
                }
            }
        }
        watchProgressPreferences.saveProgressBatch(progressList, profileId = targetProfileId)

        if (syncRemote && authManager.isAuthenticated) {
            triggerRemoteSync(profileId = targetProfileId)
        }

        val completedWatchedItems = progressList
            .filter { it.isCompleted() }
            .map { progress -> progress.toWatchedItem() }
        if (completedWatchedItems.isNotEmpty()) {
            watchedItemsPreferences.markAsWatchedBatch(completedWatchedItems, profileId = targetProfileId)
            if (syncRemote) {
                mutationStore.queueWatchedUpserts(completedWatchedItems, targetProfileId)
            }
            if (syncRemote && authManager.isAuthenticated) {
                triggerWatchedItemsSync(completedWatchedItems, profileId = targetProfileId)
            }
        }
    }

    override suspend fun removeProgress(contentId: String, season: Int?, episode: Int?) {
        val profileId = profileManager.activeProfileId.value
        val remoteDeleteKeys = resolveRemoteDeleteKeys(contentId, season, episode, profileId = profileId)
        mutationStore.queueProgressDeletes(remoteDeleteKeys, profileId)
        supervisorScope {
            connectedProgressProviders().map { provider ->
                async {
                    provider.applyOptimisticRemoval(contentId, season, episode)
                    runCatching { provider.removeProgress(contentId, season, episode) }
                        .onFailure { error ->
                            Log.w(TAG, "Failed ${provider.providerId.storageId} progress removal", error)
                        }
                }
            }.forEach { operation -> operation.await() }
        }
        watchProgressPreferences.removeProgress(contentId, season, episode, profileId)
        if (authManager.isAuthenticated && remoteDeleteKeys.isNotEmpty()) {
            watchProgressSyncService.deleteFromRemote(remoteDeleteKeys, profileId)
                .onFailure { error ->
                    Log.w(TAG, "removeProgress remote delete failed; pending mutation retained", error)
                }
        }
        triggerRemoteSync(profileId = profileId)
    }

    override suspend fun removeFromHistory(contentId: String, videoId: String?, season: Int?, episode: Int?) {
        if (!addonEventDispatcher.hasEnabledAddonFor(ADDON_LIBRARY_RESOURCE)) {
            removeFromHistoryInternal(contentId, videoId, season, episode)
            return
        }
        val isEpisode = season != null || episode != null
        val wasWatched = runCatching { isWatched(contentId, videoId, season, episode).first() }.getOrDefault(true)
        val type = resolveAddonContentType(contentId, isEpisode)
        removeFromHistoryInternal(contentId, videoId, season, episode)
        if (!wasWatched) return
        if (!isEpisode) {
            addonEventDispatcher.library(type, contentId, AddonLibraryAction.UNWATCHED)
        } else {
            addonEventDispatcher.libraryVideos(
                type = type,
                id = contentId,
                action = AddonLibraryAction.UNWATCHED,
                videoIds = listOf(addonEpisodeVideoId(contentId, videoId, season, episode))
            )
        }
    }

    override suspend fun removeFromHistoryBatch(
        contentId: String,
        videoId: String?,
        episodes: List<Triple<Int, Int, String?>>
    ) {
        if (episodes.isEmpty()) return
        if (!addonEventDispatcher.hasEnabledAddonFor(ADDON_LIBRARY_RESOURCE)) {
            removeFromHistoryBatchInternal(contentId, videoId, episodes)
            return
        }
        val watchedEpisodes = runCatching { getWatchedShowEpisodes()[contentId] }.getOrNull()
        val type = resolveAddonContentType(contentId, isEpisode = true)
        removeFromHistoryBatchInternal(contentId, videoId, episodes)
        val changedEpisodes = episodes.filter { (season, episode, _) ->
            watchedEpisodes?.contains(season to episode) ?: true
        }
        addonEventDispatcher.libraryVideos(
            type = type,
            id = contentId,
            action = AddonLibraryAction.UNWATCHED,
            videoIds = changedEpisodes.map { (season, episode, episodeVideoId) ->
                addonEpisodeVideoId(contentId, episodeVideoId, season, episode)
            }
        )
    }

    override suspend fun markAsCompleted(progress: WatchProgress, broadcastTrackingHistory: Boolean) {
        val profileId = profileManager.activeProfileId.value
        markAsCompleted(progress, profileId, broadcastTrackingHistory)
    }

    override suspend fun markAsCompleted(
        progress: WatchProgress,
        profileId: Int,
        broadcastTrackingHistory: Boolean
    ) {
        val emitsAddonEvent = broadcastTrackingHistory &&
            addonEventDispatcher.hasEnabledAddonFor(ADDON_LIBRARY_RESOURCE)
        val wasWatched = emitsAddonEvent && runCatching {
            isWatched(progress.contentId, progress.videoId, progress.season, progress.episode).first()
        }.getOrDefault(false)
        markAsCompletedInternal(progress, profileId, broadcastTrackingHistory)
        if (emitsAddonEvent && !wasWatched) {
            emitAddonWatchedEvents(listOf(progress))
        }
    }

    override suspend fun markAsCompletedBatch(progressList: List<WatchProgress>) {
        if (progressList.isEmpty()) return
        if (!addonEventDispatcher.hasEnabledAddonFor(ADDON_LIBRARY_RESOURCE)) {
            markAsCompletedBatchInternal(progressList)
            return
        }
        val watchedEpisodes = runCatching { getWatchedShowEpisodes() }.getOrDefault(emptyMap())
        val changedProgress = progressList.filterNot { progress ->
            val season = progress.season
            val episode = progress.episode
            if (season != null && episode != null) {
                watchedEpisodes[progress.contentId]?.contains(season to episode) == true
            } else {
                runCatching { isWatched(progress.contentId, progress.videoId, null, null).first() }.getOrDefault(false)
            }
        }
        markAsCompletedBatchInternal(progressList)
        emitAddonWatchedEvents(changedProgress)
    }

    internal fun WatchProgress.toServerWatchMark() = ServerWatchMark(contentId, contentType, videoId, season, episode)

    internal fun WatchProgress.toWatchedItem(watchedAt: Long = System.currentTimeMillis()): WatchedItem =
        WatchedItem(
            contentId = contentId,
            contentType = contentType,
            title = name,
            season = season,
            episode = episode,
            watchedAt = watchedAt
        )

    internal fun WatchProgress.toTrackingHistoryItem(watchedAt: Long): TrackingHistoryItem =
        TrackingHistoryItem(
            media = buildTrackingMediaReference(
                contentType = contentType,
                parentMetaId = contentId,
                videoId = videoId,
                title = name,
                seasonNumber = season,
                episodeNumber = episode,
                episodeTitle = episodeTitle
            ),
            watchedAtEpochMs = watchedAt
        )

    override suspend fun clearAll() {
        val profileId = profileManager.activeProfileId.value
        val provider = activeProgressProvider()
        if (provider != null) {
            provider.clearOptimistic()
            watchProgressPreferences.clearAllPreservingNonTraktIds(
                profileId = profileId,
                isNonTraktId = provider::retainsLocalProgress
            )
            return
        }
        watchProgressPreferences.clearAll(profileId)
    }

    override fun isDroppedShow(contentId: String): Boolean {
        return activeProgressProviderId
            ?.let(trackingProgressProviders::provider)
            ?.isHiddenFromProgress(contentId) == true
    }

    override fun hasActiveTrackingProgressProvider(): Boolean =
        activeProgressProviderId != null

    /*
     * Only the active source has a say: with the app's own progress as the source the local bar stays
     * the one this device decides by, whatever the connected trackers count. A source that cannot
     * name its bar leaves the local one in place rather than failing the progress save.
     */
    override suspend fun sourceCompletionThreshold(contentEndPercent: Double?): Float? {
        val provider = activeProgressProvider() ?: return null
        val sourcePercent = try {
            provider.completionThresholdPercent(contentEndPercent)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            Log.w(TAG, "${provider.providerId.storageId} completion threshold unavailable", error)
            null
        }
        return localCompletionThresholdFor(sourcePercent)
    }

    override fun activeProviderOwnsCompletedHistoryProjection(): Boolean =
        activeProgressProviderId
            ?.let(trackingProgressProviders::provider)
            ?.ownsCompletedHistoryProjection == true

    override fun activeProviderContinueWatchingCutoffEpochMs(
        daysCap: Int,
        nowEpochMs: Long
    ): Long? = activeProgressProviderId
        ?.let(trackingProgressProviders::provider)
        ?.continueWatchingCutoffEpochMs(daysCap, nowEpochMs)

    override fun shouldUseAsNextUpSeed(progress: WatchProgress, nowEpochMs: Long): Boolean =
        activeProgressProviderId
            ?.let(trackingProgressProviders::provider)
            ?.shouldUseAsNextUpSeed(progress, nowEpochMs)
            ?: progress.isCompleted()

    override suspend fun normalizeParentContentId(parentContentId: String, videoId: String?): String =
        activeProgressProvider()?.normalizeParentContentId(parentContentId, videoId) ?: parentContentId

    override suspend fun normalizeParentContentId(
        parentContentId: String,
        videoId: String?,
        profileId: Int
    ): String {
        if (profileManager.activeProfileId.value != profileId) return parentContentId
        return activeProgressProvider()?.normalizeParentContentId(parentContentId, videoId)
            ?: parentContentId
    }

    internal fun progressKey(progress: WatchProgress): String {
        return if (progress.season != null && progress.episode != null) {
            "${progress.contentId}_s${progress.season}e${progress.episode}"
        } else {
            progress.contentId
        }
    }
}
