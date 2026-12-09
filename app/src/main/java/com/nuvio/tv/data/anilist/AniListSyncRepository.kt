package com.nuvio.tv.data.anilist

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.nuvio.tv.core.tracking.TrackingRefreshGate
import com.nuvio.tv.core.tracking.TrackingRefreshIntent
import com.nuvio.tv.data.local.ProfileDataStoreFactory
import com.nuvio.tv.data.simkl.SimklAnimeIdPreference
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

interface AniListSyncStorage {
    suspend fun load(profileId: Int): String?
    suspend fun save(profileId: Int, payload: String, checkScope: () -> Unit)
    suspend fun remove(profileId: Int, checkScope: () -> Unit)
}

@Singleton
class AndroidAniListSyncStorage @Inject constructor(
    private val factory: ProfileDataStoreFactory
) : AniListSyncStorage {
    override suspend fun load(profileId: Int): String? =
        factory.get(profileId, FEATURE).data.first()[SNAPSHOT]

    override suspend fun save(profileId: Int, payload: String, checkScope: () -> Unit) {
        factory.get(profileId, FEATURE).edit { preferences ->
            checkScope()
            if (factory.isProfileDeleted(profileId)) throw CancellationException("AniList profile removed")
            preferences[SNAPSHOT] = payload
        }
    }

    override suspend fun remove(profileId: Int, checkScope: () -> Unit) {
        factory.get(profileId, FEATURE).edit { preferences ->
            checkScope()
            preferences.remove(SNAPSHOT)
        }
    }

    private companion object {
        const val FEATURE = "anilist_sync"
        val SNAPSHOT = stringPreferencesKey("snapshot")
    }
}

internal data class AniListProjectionState(
    val scope: AniListAuthScope? = null,
    val projection: AniListProjection = AniListProjection.Empty
)

class AniListSyncRepository internal constructor(
    private val storage: AniListSyncStorage,
    private val auth: AniListAuthStore,
    private val api: AniListApiClient,
    internal val resolver: AniListIdResolver,
    private val activeProfileId: StateFlow<Int>,
    animeIdPreference: Flow<SimklAnimeIdPreference>,
    private val coroutineScope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis
) {
    private val mutex = Mutex()
    private val gate = TrackingRefreshGate()
    private val mutableState = MutableStateFlow(AniListSyncState())
    private val mutableProjection = MutableStateFlow(AniListProjectionState())
    private val preference = MutableStateFlow(SimklAnimeIdPreference.DEFAULT)
    private var mappingJob: Job? = null
    val state: StateFlow<AniListSyncState> = mutableState.asStateFlow()
    internal val projectionState: StateFlow<AniListProjectionState> = mutableProjection.asStateFlow()

    init {
        coroutineScope.launch {
            combine(activeProfileId, auth.state) { profileId, authorization ->
                Triple(profileId, authorization.scope, authorization.isAuthenticated)
            }.distinctUntilChanged().collectLatest {
                if (!matchesCurrent(mutableState.value.scope)) clearPublished()
                try {
                    ensureLoaded()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    if (matchesCurrent(auth.scope())) {
                        mutableState.value = AniListSyncState(scope = auth.scope(), error = error.toAniListSyncError())
                    }
                }
            }
        }
        coroutineScope.launch {
            animeIdPreference.distinctUntilChanged().collect { value ->
                preference.value = value
                val current = mutableProjection.value
                val scope = current.scope
                if (scope != null && matchesCurrent(scope)) {
                    mutableProjection.value = AniListProjectionState(scope, AniListProjection(current.projection.snapshot, value))
                }
            }
        }
    }

    fun currentScope(): AniListAuthScope = auth.scope().also { checkScope(it) }

    fun currentSnapshot(): AniListSyncSnapshot? = mutableState.value.takeIf { matchesCurrent(it.scope) }?.snapshot

    internal fun currentProjection(): AniListProjection = mutableProjection.value
        .takeIf { matchesCurrent(it.scope) && auth.state.value.isAuthenticated }
        ?.projection
        ?: AniListProjection.Empty

    suspend fun ensureLoaded() {
        withContext(Dispatchers.Default) { mutex.withLock { loadCurrent() } }
    }

    fun refreshAsync(intent: TrackingRefreshIntent) {
        coroutineScope.launch {
            try {
                refresh(intent)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
            }
        }
    }

    suspend fun refresh(intent: TrackingRefreshIntent) {
        withContext(Dispatchers.Default) {
            val scope = auth.scope()
            gate.runIfNeeded(scope.generation, shouldRun = {
                auth.state.value.isAuthenticated && matchesCurrent(scope) && shouldRefresh(intent)
            }) {
                mutex.withLock {
                    checkScope(scope)
                    val attemptedAt = now()
                    try {
                        val viewerId = ensureViewer(scope)
                        val previous = loadCurrent() ?: return@withLock
                        mutableState.value = mutableState.value.copy(isLoading = true, error = null, attemptedAtEpochMs = attemptedAt)
                        val entries = api.collection(scope, viewerId)
                        checkScope(scope)
                        val liveIds = entries.mapTo(mutableSetOf(), AniListEntry::mediaId)
                        val next = previous.copy(
                            viewerId = viewerId,
                            entries = entries,
                            dismissed = previous.dismissed.filterKeys(liveIds::contains),
                            checkedAtEpochMs = attemptedAt
                        )
                        commit(scope, next)
                        mutableState.value = mutableState.value.copy(isLoading = false, attemptedAtEpochMs = attemptedAt)
                    } catch (error: CancellationException) {
                        if (matchesCurrent(scope)) mutableState.value = mutableState.value.copy(isLoading = false)
                        throw error
                    } catch (error: Exception) {
                        if (matchesCurrent(scope)) {
                            mutableState.value = mutableState.value.copy(
                                scope = scope,
                                isLoading = false,
                                error = error.toAniListSyncError(),
                                retryAtEpochMs = (error as? AniListApiException)?.retryAtEpochMs,
                                attemptedAtEpochMs = attemptedAt
                            )
                        }
                    }
                }
            }
            if (matchesCurrent(scope)) resolveMappingsAsync(scope)
        }
    }

    internal suspend fun <T> mutate(
        scope: AniListAuthScope,
        block: suspend (AniListSyncSnapshot) -> Pair<AniListSyncSnapshot, T>
    ): T = withContext(Dispatchers.Default) {
        mutex.withLock {
            checkScope(scope)
            val previous = loadCurrent() ?: throw AniListAuthException(AniListAuthError.AUTHORIZATION_REVOKED)
            val (next, result) = block(previous)
            if (next != previous) commit(scope, next)
            result
        }
    }

    internal suspend fun applyEntry(scope: AniListAuthScope, entry: AniListEntry, media: AniListMedia?) {
        mutate(scope) { snapshot ->
            val existing = snapshot.entries.firstOrNull { it.mediaId == entry.mediaId }
            val merged = entry.copy(media = entry.media ?: media ?: existing?.media)
            val entries = if (existing == null) {
                listOf(merged) + snapshot.entries
            } else {
                snapshot.entries.map { if (it.mediaId == entry.mediaId) merged else it }
            }
            snapshot.copy(entries = entries) to Unit
        }
        resolveMappingsAsync(scope)
    }

    internal suspend fun removeEntry(scope: AniListAuthScope, mediaId: Long) {
        mutate(scope) { snapshot ->
            snapshot.copy(entries = snapshot.entries.filterNot { it.mediaId == mediaId }) to Unit
        }
    }

    internal suspend fun dismiss(scope: AniListAuthScope, contentId: String) {
        mutate(scope) { snapshot ->
            val projection = currentProjection()
            val mediaId = projection.mediaIdFor(contentId) ?: return@mutate snapshot to Unit
            val entry = projection.entryByMediaId[mediaId] ?: return@mutate snapshot to Unit
            snapshot.copy(dismissed = snapshot.dismissed + (mediaId to entry.updatedAt)) to Unit
        }
    }

    private suspend fun ensureViewer(scope: AniListAuthScope): Long {
        auth.state.value.viewer?.let { return it.id }
        val viewer = api.viewer(scope)
        auth.saveViewer(viewer, scope)
        return viewer.id
    }

    private fun resolveMappingsAsync(scope: AniListAuthScope) {
        if (mappingJob?.isActive == true) return
        mappingJob = coroutineScope.launch {
            try {
                while (matchesCurrent(scope)) {
                    val snapshot = currentSnapshot() ?: return@launch
                    val pending = snapshot.entries.filter { entry ->
                        val media = entry.media ?: return@filter false
                        val mapping = snapshot.mappings[entry.mediaId]
                        mapping == null || (!media.isMovie && !mapping.seasonResolved)
                    }
                    if (pending.isEmpty()) return@launch
                    var resolvedAny = false
                    for (entry in pending.take(MAPPING_BATCH)) {
                        val media = entry.media ?: continue
                        val updated = resolver.mapping(media, snapshot.mappings[entry.mediaId])
                            ?: snapshot.mappings[entry.mediaId]?.copy(seasonResolved = true)
                            ?: fallbackAniListMapping(media).copy(seasonResolved = true)
                        mutate(scope) { current ->
                            current.copy(mappings = current.mappings + (entry.mediaId to updated)) to Unit
                        }
                        resolvedAny = true
                    }
                    if (!resolvedAny) return@launch
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
            }
        }
    }

    private suspend fun loadCurrent(): AniListSyncSnapshot? {
        val scope = auth.scope()
        if (!matchesCurrent(scope)) throw CancellationException("AniList account changed")
        val authorization = auth.state.value
        if (!authorization.isAuthenticated) {
            clearPublished()
            storage.remove(scope.profileId) { if (!matchesCurrent(scope)) throw CancellationException("AniList account changed") }
            return null
        }
        val viewerId = authorization.viewer?.id ?: 0L
        val current = mutableState.value
        val currentSnapshot = current.snapshot
        if (current.scope == scope && currentSnapshot != null &&
            (viewerId == 0L || currentSnapshot.viewerId == 0L || currentSnapshot.viewerId == viewerId)
        ) {
            return currentSnapshot
        }
        val snapshot = storage.load(scope.profileId)
            ?.let { runCatching { aniListJson.decodeFromString(AniListSyncSnapshot.serializer(), it) }.getOrNull() }
            ?.takeIf { viewerId == 0L || it.viewerId == viewerId || it.viewerId == 0L }
            ?: AniListSyncSnapshot(viewerId)
        if (!matchesCurrent(scope)) throw CancellationException("AniList account changed")
        mutableProjection.value = AniListProjectionState(scope, AniListProjection(snapshot, preference.value))
        mutableState.value = AniListSyncState(scope = scope, snapshot = snapshot)
        return snapshot
    }

    private suspend fun commit(scope: AniListAuthScope, snapshot: AniListSyncSnapshot) {
        checkScope(scope)
        val projection = AniListProjection(snapshot, preference.value)
        storage.save(scope.profileId, aniListJson.encodeToString(AniListSyncSnapshot.serializer(), snapshot)) { checkScope(scope) }
        checkScope(scope)
        mutableProjection.value = AniListProjectionState(scope, projection)
        mutableState.value = mutableState.value.copy(scope = scope, snapshot = snapshot)
    }

    private fun shouldRefresh(intent: TrackingRefreshIntent): Boolean {
        val current = mutableState.value.takeIf { matchesCurrent(it.scope) } ?: return true
        val nowMs = now()
        if (current.retryAtEpochMs?.let { it > nowMs } == true) return false
        if (intent != TrackingRefreshIntent.AUTOMATIC) return true
        if (current.error != null) {
            return current.attemptedAtEpochMs?.let { nowMs - it !in 0 until ERROR_RETRY_MS } ?: true
        }
        return current.snapshot?.checkedAtEpochMs?.let { nowMs - it !in 0 until AUTOMATIC_INTERVAL_MS } ?: true
    }

    private fun checkScope(scope: AniListAuthScope) {
        if (!matchesCurrent(scope)) throw CancellationException("AniList account changed")
        if (!auth.state.value.isAuthenticated) throw AniListAuthException(AniListAuthError.AUTHORIZATION_REVOKED)
    }

    private fun matchesCurrent(scope: AniListAuthScope?): Boolean =
        scope != null && scope.profileId == activeProfileId.value && auth.isCurrent(scope)

    private fun clearPublished() {
        mappingJob?.cancel()
        mutableProjection.value = AniListProjectionState()
        mutableState.value = AniListSyncState()
    }

    companion object {
        const val AUTOMATIC_INTERVAL_MS = 10L * 60L * 1_000L
        const val ERROR_RETRY_MS = 60_000L
        private const val MAPPING_BATCH = 10
    }
}
