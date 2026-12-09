package com.nuvio.tv.data.wetrakr

import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.tracking.TrackingCapability
import com.nuvio.tv.core.tracking.TrackingProvider
import com.nuvio.tv.core.tracking.TrackingProviderDescriptor
import com.nuvio.tv.core.tracking.TrackingProviderId
import com.nuvio.tv.core.tracking.TrackingRefreshIntent
import com.nuvio.tv.core.tracking.TrackingScrobbler
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Connects, polls and disconnects the WeTrakr account of the active profile. */
@Singleton
class WeTrakrAccount @Inject internal constructor(
    internal val store: WeTrakrAuthStore,
    internal val api: WeTrakrApiClient,
    internal val sync: WeTrakrSyncRepository
) {
    private val coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pollLock = Any()
    private var pollJob: Job? = null

    val state: StateFlow<WeTrakrAuthState> = store.state

    suspend fun connect() {
        store.refreshExpiry()
        val scope = store.scope()
        if (store.state.value.isAuthenticated) return
        if (store.pendingAuthorization() != null) {
            startPolling()
            return
        }
        store.setBusy(true, scope)
        try {
            val pending = api.requestDeviceCode()
            if (store.beginAuthorization(pending, scope)) startPolling()
        } catch (error: CancellationException) {
            throw error
        } catch (error: WeTrakrAuthException) {
            store.setError(error.error, scope)
        } catch (_: Exception) {
            store.setError(WeTrakrAuthError.REQUEST_FAILED, scope)
        } finally {
            store.setBusy(false, scope)
        }
    }

    fun resumePolling() {
        store.refreshExpiry()
        if (!store.state.value.isAuthenticated && store.pendingAuthorization() != null) startPolling()
    }

    fun cancelAuthorization() {
        stopPolling()
        store.cancelAuthorization(store.scope())
    }

    fun disconnect() {
        stopPolling()
        val accessToken = store.accessToken()
        val refreshToken = store.refreshToken()
        store.clearAuth(store.scope())
        coroutineScope.launch {
            try {
                api.logout(accessToken, refreshToken)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
            }
        }
    }

    fun syncNow() {
        sync.refreshAsync(TrackingRefreshIntent.USER_INITIATED)
    }

    private fun startPolling() {
        synchronized(pollLock) {
            if (pollJob?.isActive == true) return
            val scope = store.scope()
            pollJob = coroutineScope.launch {
                var intervalSeconds = store.pendingAuthorization()?.intervalSeconds ?: return@launch
                while (true) {
                    delay(intervalSeconds * 1_000L)
                    if (!store.isCurrent(scope)) return@launch
                    val pending = store.pendingAuthorization()
                    if (pending == null) {
                        store.refreshExpiry()
                        return@launch
                    }
                    val result = try {
                        api.pollDeviceToken(pending.deviceCode)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        WeTrakrDevicePoll.Pending
                    }
                    when (result) {
                        WeTrakrDevicePoll.Pending -> Unit
                        WeTrakrDevicePoll.SlowDown -> intervalSeconds = (intervalSeconds + 5L).coerceAtMost(60L)
                        is WeTrakrDevicePoll.Finished -> {
                            store.cancelAuthorization(scope, result.error)
                            return@launch
                        }
                        is WeTrakrDevicePoll.Approved -> {
                            if (store.authorize(result.tokens, scope)) onAuthorized()
                            return@launch
                        }
                    }
                }
            }
        }
    }

    private fun stopPolling() {
        synchronized(pollLock) {
            pollJob?.cancel()
            pollJob = null
        }
    }

    private suspend fun onAuthorized() {
        val scope = store.scope()
        store.setBusy(true, scope)
        try {
            val user = api.account(scope)
            store.saveUser(user, scope)
            sync.refresh(TrackingRefreshIntent.INVALIDATED)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
        } finally {
            store.setBusy(false, store.scope())
        }
    }
}

@Singleton
class WeTrakrTrackingProvider @Inject internal constructor(
    account: WeTrakrAccount,
    profiles: ProfileManager,
    override val scrobbler: WeTrakrScrobbler
) : TrackingProvider {
    private val auth = account.store
    override val descriptor = TrackingProviderDescriptor(
        TrackingProviderId.WETRAKR,
        "WeTrakr",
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

