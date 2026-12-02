package com.notflix.mobile.sync

import co.touchlab.kermit.Logger
import com.notflix.mobile.age.NotflixAgeLimit
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.core.network.ServerConfiguration
import com.nuvio.app.core.network.ServerConfigurationRepository
import com.nuvio.app.core.network.SupabaseProvider
import com.nuvio.app.core.sync.putSyncOriginClientId
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.streams.epochMs
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.rpc
import kotlin.concurrent.Volatile
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

private const val PLATFORM = "notflix_tv"
private const val PUSH_DELAY_MS = 1_500L

/** Serialized per account/profile, and cancelable before touching stores on a context change. */
internal object NotflixSettingsSync {
    private data class Owner(val account: String, val profile: Int, val profileIdentity: String, val server: ServerConfiguration)
    private data class Request(val owner: Owner, val local: Boolean)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val requests = MutableSharedFlow<Request>(extraBufferCapacity = 32)
    private val baselinesLock = SynchronizedObject()
    private val baselines = mutableMapOf<Owner, JsonObject>()
    @Volatile
    private var startJob: Job? = null
    @Volatile
    private var started: Job? = null
    @Volatile
    private var applyingRemote = false
    @Volatile
    private var enabled = false
    private val log = Logger.withTag("NotflixSettingsSync")

    fun start() {
        synchronized(baselinesLock) {
            if (startJob?.isActive == true || started?.isActive == true) return
            enabled = true
            startJob = scope.launch {
                if (!enabled || started?.isActive == true) return@launch
                started = launch {
                    combine(AuthRepository.state, ProfileRepository.state, ServerConfigurationRepository.active) { _, _, _ -> owner() }
                        .distinctUntilChanged()
                        .collectLatest { current -> if (current != null) syncOwner(current) }
                }
            }
        }
    }

    fun stop() {
        synchronized(baselinesLock) {
            enabled = false
            startJob?.cancel()
            startJob = null
            started?.cancel()
            started = null
            baselines.clear()
        }
    }

    fun localChanged(profileId: Int = ProfileRepository.activeProfileId) {
        if (!applyingRemote && enabled) requestPull(profileId, local = true)
    }

    fun requestPull(profileId: Int, local: Boolean = false) {
        val current = owner() ?: return
        if (current.profile == profileId) requests.tryEmit(Request(current, local))
    }

    private fun owner(): Owner? {
        val auth = AuthRepository.state.value as? AuthState.Authenticated ?: return null
        val profile = ProfileRepository.state.value.activeProfile ?: return null
        if (auth.isAnonymous || profile.userId != auth.userId ||
            profile.profileIndex != ProfileRepository.activeProfileId) return null
        val server = ServerConfigurationRepository.active.value
        if (!server.isSecure || server.backendUrl.isBlank() || server.publishableKey.isBlank()) return null
        return Owner(auth.userId, profile.profileIndex, profile.id, server)
    }

    @OptIn(FlowPreview::class)
    private suspend fun syncOwner(current: Owner) {
        var baseline = synchronized(baselinesLock) { baselines[current] }
        var observedServer = false
        requests.onSubscription { emit(Request(current, false)) }
            .filter { it.owner == current }
            .debounce { if (it.local) PUSH_DELAY_MS else 0L }
            .collect {
                if (!enabled || owner() != current) return@collect
                try {
                    val base = baseline ?: NotflixSettingsLocal.export(current.profile).also {
                        baseline = it
                        rememberBaseline(current, it)
                    }
                    val remote = pull(current.profile)
                    currentCoroutineContext().ensureActive()
                    if (!enabled || owner() != current) return@collect
                    val local = NotflixSettingsLocal.export(current.profile)
                    val pendingAgeLimit = NotflixAgeLimit.hasPendingSync(current.profile)
                    val next = remote?.let { reconcileSettings(it, base, local, epochMs(), pendingAgeLimit) }
                        ?: settingsEnvelope(local)
                    currentCoroutineContext().ensureActive()
                    if (!enabled || owner() != current) return@collect
                    if (next != remote) {
                        push(current.profile, next)
                        currentCoroutineContext().ensureActive()
                        if (!enabled || owner() != current) return@collect
                    }
                    if (NotflixSettingsLocal.export(current.profile) != local) return@collect
                    if (pendingAgeLimit) NotflixAgeLimit.acknowledgeSync(current.profile)
                    if (remote != null) {
                        applyingRemote = true
                        try {
                            NotflixSettingsLocal.apply(current.profile, requireNotNull(next.fields("features")))
                        } finally {
                            applyingRemote = false
                        }
                    }
                    val applied = NotflixSettingsLocal.export(current.profile)
                    baseline = applied
                    rememberBaseline(current, applied)
                    observedServer = true
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // RPC errors can contain the serialized blob. Never put them in logcat.
                    log.w { if (observedServer) "Notflix settings sync failed; will retry on the next request"
                        else "Initial Notflix settings sync failed" }
                }
            }
    }

    private fun rememberBaseline(current: Owner, state: JsonObject) {
        synchronized(baselinesLock) {
            if (!enabled) return
            baselines.keys.retainAll { it.account == current.account && it.server == current.server }
            baselines[current] = state
        }
    }

    private suspend fun pull(profile: Int): JsonObject? {
        val rows = SupabaseProvider.client.postgrest.rpc("sync_pull_profile_settings_blob", buildJsonObject {
            put("p_profile_id", profile)
            put("p_platform", PLATFORM)
        }).decodeList<Blob>()
        if (rows.isEmpty()) return null
        val row = rows.single()
        require(row.profile == profile)
        val data = requireNotNull(row.settings)
        require((data["version"] as? JsonPrimitive)?.intOrNull == 1 && data.fields("features") != null)
        return data
    }

    private suspend fun push(profile: Int, blob: JsonObject) {
        SupabaseProvider.client.postgrest.rpc("sync_push_profile_settings_blob", buildJsonObject {
            put("p_profile_id", profile)
            put("p_platform", PLATFORM)
            put("p_settings_json", blob)
            putSyncOriginClientId()
        })
    }

    @Serializable
    private data class Blob(@SerialName("profile_id") val profile: Int, @SerialName("settings_json") val settings: JsonObject?)
}
