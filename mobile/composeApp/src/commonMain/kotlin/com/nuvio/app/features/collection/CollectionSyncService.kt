package com.nuvio.app.features.collection

import co.touchlab.kermit.Logger
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.core.network.SupabaseProvider
import com.nuvio.app.core.sync.putSyncOriginClientId
import com.nuvio.app.features.profiles.ProfileRepository
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.rpc
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

object CollectionSyncService {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val log = Logger.withTag("CollectionSyncService")
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private const val PUSH_DEBOUNCE_MS = 1500L

    @Volatile
    var isSyncingFromRemote: Boolean = false

    private var pushJob: Job? = null
    private var observeJob: Job? = null

    fun startObserving() {
        if (observeJob?.isActive == true) return
        observeLocalChangesAndPush()
    }

    // Notflix: a creator must not upload a partial local list after a failed pull.
    suspend fun pullFromServer(profileId: Int): Boolean {
        val owner = ProfileRepository.state.value
        val account = AuthRepository.state.value
        fun current() = ProfileRepository.activeProfileId == profileId &&
            ProfileRepository.state.value === owner && AuthRepository.state.value == account
        if (!current()) return false
        return try {
            val params = buildJsonObject {
                put("p_profile_id", profileId)
            }
            val result = SupabaseProvider.client.postgrest.rpc("sync_pull_collections", params)
            if (!current()) return false
            val blobs = result.decodeList<SupabaseCollectionBlob>()
            val blob = blobs.firstOrNull()

            if (blob == null) {
                log.i { "pullFromServer — no remote collections found" }
                return true
            }

            val remoteCollectionsJson = if (blob.collectionsJson == JsonNull) {
                JsonArray(emptyList())
            } else {
                blob.collectionsJson
            }
            val remoteJson = remoteCollectionsJson.toString()
            val localJson = CollectionRepository.exportToJson()
            if (!current()) return false

            if (remoteJson == localJson) {
                log.d { "pullFromServer — remote matches local, no update needed" }
                return true
            }

            val remoteCollections = runCatching {
                json.decodeFromString<List<Collection>>(remoteJson)
            }.getOrNull()

            if (remoteCollections != null) {
                if (!current()) return false
                isSyncingFromRemote = true
                try {
                    CollectionRepository.applyFromRemote(remoteCollections, remoteCollectionsJson)
                } finally {
                    isSyncingFromRemote = false
                }
                log.i { "pullFromServer — applied ${remoteCollections.size} collections from remote" }
                true
            } else {
                log.w { "pullFromServer — failed to parse remote collections JSON" }
                false
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            log.e(e) { "pullFromServer — FAILED" }
            false
        }
    }

    fun triggerPush() {
        pushJob?.cancel()
        pushJob = scope.launch {
            val profileId = ProfileRepository.activeProfileId
            delay(500)
            if (ProfileRepository.activeProfileId != profileId) return@launch
            if (isSyncingFromRemote) return@launch
            val authState = AuthRepository.state.value
            if (authState !is AuthState.Authenticated || authState.isAnonymous) return@launch
            pushToRemote(profileId)
        }
    }

    // Notflix: the «Notflix Home» collection waits for the upload and undoes itself when it fails, as the TV.
    internal suspend fun pushNow(profileId: Int): Boolean = pushToRemote(profileId)

    // Notflix: returns whether the upload went through (callers before ignored the result).
    private suspend fun pushToRemote(profileId: Int): Boolean =
        runCatching {
            if (ProfileRepository.activeProfileId != profileId) return@runCatching false
            val collectionsJson = CollectionRepository.exportToJson()
            if (ProfileRepository.activeProfileId != profileId) return@runCatching false
            val jsonElement = runCatching {
                json.parseToJsonElement(collectionsJson)
            }.getOrDefault(JsonArray(emptyList()))

            val params = buildJsonObject {
                put("p_profile_id", profileId)
                put("p_collections_json", jsonElement)
                putSyncOriginClientId()
            }
            SupabaseProvider.client.postgrest.rpc("sync_push_collections", params)
            log.d { "pushToRemote — success" }
            true
        }.onFailure { e ->
            if (e is CancellationException) throw e // Notflix: preserve the caller's lifetime.
            log.e(e) { "pushToRemote — FAILED" }
        }.getOrDefault(false)

    @OptIn(FlowPreview::class)
    private fun observeLocalChangesAndPush() {
        observeJob = scope.launch {
            CollectionRepository.localChangeEvents
                .debounce(PUSH_DEBOUNCE_MS)
                .collect {
                    val profileId = ProfileRepository.activeProfileId
                    if (isSyncingFromRemote) return@collect
                    val authState = AuthRepository.state.value
                    if (authState !is AuthState.Authenticated || authState.isAnonymous) return@collect
                    pushToRemote(profileId)
                }
        }
    }
}
