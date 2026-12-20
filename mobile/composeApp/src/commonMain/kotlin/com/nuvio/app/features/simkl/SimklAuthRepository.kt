package com.nuvio.app.features.simkl

import co.touchlab.kermit.Logger
import com.nuvio.app.features.profiles.ProfileRepository
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import com.nuvio.app.features.tracking.TrackingAuthProvider
import com.nuvio.app.features.tracking.TrackingCapability
import com.nuvio.app.features.tracking.TrackingProviderDescriptor
import com.nuvio.app.features.tracking.TrackingProviderId
import com.nuvio.app.features.tracking.TrackingProviderRegistry
import com.nuvio.app.features.tracking.TrackingRefreshIntent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

object SimklAuthRepository : TrackingAuthProvider {
    private val log = Logger.withTag("SimklAuth")
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val authorizationMutex = Mutex()

    private val _uiState = MutableStateFlow(SimklAuthUiState())
    val uiState: StateFlow<SimklAuthUiState> = _uiState.asStateFlow()

    private val _isAuthenticated = MutableStateFlow(false)
    override val isAuthenticated: StateFlow<Boolean> = _isAuthenticated.asStateFlow()

    override val descriptor = TrackingProviderDescriptor(
        id = TrackingProviderId.SIMKL,
        displayName = "Simkl",
        capabilities = setOf(
            TrackingCapability.AUTHENTICATION,
            TrackingCapability.LIBRARY_READ,
            TrackingCapability.LIBRARY_WRITE,
            TrackingCapability.WATCHED_READ,
            TrackingCapability.WATCHED_WRITE,
            TrackingCapability.PROGRESS_READ,
            TrackingCapability.PROGRESS_WRITE,
            TrackingCapability.SCROBBLE,
            TrackingCapability.RATINGS,
        ),
    )

    private var hasLoaded = false
    private var storedState = SimklStoredAuthState()
    private var accessToken: String? = null
    private var pinAttempt: Any? = null
    private var pinSession: SimklPinSession? = null
    private var pinPollingJob: Job? = null

    init {
        TrackingProviderRegistry.register(this)
    }

    override fun ensureLoaded() {
        if (hasLoaded) return
        loadFromDisk()
    }

    override fun onProfileChanged() {
        loadFromDisk()
    }

    override fun clearLocalState() {
        clearPinAuthorization()
        hasLoaded = false
        storedState = SimklStoredAuthState()
        accessToken = null
        publish()
    }

    override fun removeStoredProfile(profileId: Int) {
        SimklAuthStorage.removeProfile(profileId)
    }

    fun snapshot(): SimklAuthUiState {
        ensureLoaded()
        return uiState.value
    }

    fun hasRequiredCredentials(): Boolean = SimklConfig.CLIENT_ID.isNotBlank()

    suspend fun onConnectRequested(): String? {
        ensureLoaded()
        if (!hasRequiredCredentials()) {
            publish(error = SimklAuthError.MISSING_CLIENT_ID)
            return null
        }

        if (SimklConfig.USE_DEVICE_PIN) {
            startPinAuthorization()
            return null // Let the user read the PIN before opening the browser.
        }
        val material = generateSimklPkceMaterial()
        SimklAuthStorage.saveCodeVerifier(material.verifier)
        storedState = storedState.copy(
            pendingAuthorizationState = material.state,
            pendingAuthorizationStartedAtEpochMs = SimklPlatformClock.nowEpochMs(),
        )
        persistMetadata()
        publish(error = null)
        return authorizationUrl(material)
    }

    fun pendingAuthorizationUrl(): String? {
        ensureLoaded()
        if (SimklConfig.USE_DEVICE_PIN) return pinSession?.verificationUrl
        val state = storedState.pendingAuthorizationState?.takeIf(String::isNotBlank) ?: return null
        val verifier = SimklAuthStorage.loadCodeVerifier()?.takeIf(String::isNotBlank) ?: run {
            clearPendingAuthorization()
            persistMetadata()
            publish(error = SimklAuthError.AUTHORIZATION_EXPIRED)
            return null
        }
        if (isSimklAuthorizationExpired(
                startedAtEpochMs = storedState.pendingAuthorizationStartedAtEpochMs,
                nowEpochMs = SimklPlatformClock.nowEpochMs(),
            )
        ) {
            clearPendingAuthorization()
            persistMetadata()
            publish(error = SimklAuthError.AUTHORIZATION_EXPIRED)
            return null
        }
        return authorizationUrl(
            SimklPkceMaterial(
                verifier = verifier,
                challenge = SimklPkceCrypto.sha256(verifier.encodeToByteArray()).base64UrlWithoutPadding(),
                state = state,
            ),
        )
    }

    fun onCancelAuthorization() {
        ensureLoaded()
        clearPendingAuthorization()
        persistMetadata()
        publish(isLoading = false, error = null)
    }

    private suspend fun startPinAuthorization() {
        if (pinAttempt != null) return
        val attempt = Any()
        val profileId = ProfileRepository.activeProfileId
        pinAttempt = attempt
        publish(isLoading = true, error = null)
        try {
            val session = requestPin("/oauth/pin").toSession(SimklPlatformClock.nowEpochMs())
            if (pinAttempt !== attempt || ProfileRepository.activeProfileId != profileId) return
            if (session == null) {
                clearPinAuthorization()
                publish(isLoading = false, error = SimklAuthError.INVALID_TOKEN_RESPONSE)
                return
            }
            pinSession = session
            publish(isLoading = false, error = null)
            pinPollingJob = scope.launch(Dispatchers.Main) { pollPin(session, attempt, profileId) }
        } catch (error: CancellationException) {
            if (pinAttempt === attempt) {
                clearPinAuthorization()
                publish(isLoading = false)
            }
            throw error
        } catch (_: Exception) {
            if (pinAttempt === attempt && ProfileRepository.activeProfileId == profileId) {
                clearPinAuthorization()
                publish(isLoading = false, error = SimklAuthError.TOKEN_EXCHANGE_FAILED)
            }
        }
    }

    private suspend fun pollPin(session: SimklPinSession, attempt: Any, profileId: Int) {
        fun isCurrent() = pinAttempt === attempt && ProfileRepository.activeProfileId == profileId
        try {
            while (isCurrent()) {
                val remaining = session.expiresAt - SimklPlatformClock.nowEpochMs()
                if (remaining <= 0L) break
                delay(minOf(session.pollIntervalMillis, remaining))
                if (!isCurrent() || SimklPlatformClock.nowEpochMs() >= session.expiresAt) break
                val response = try {
                    requestPin("/oauth/pin/${session.code}")
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    null
                }
                if (!isCurrent()) return
                when (val step = simklPinPollStep(response)) {
                    SimklPinPollStep.Wait -> Unit
                    is SimklPinPollStep.Authorized -> {
                        pinPollingJob = null
                        completeToken(step.token, expiresIn = null)
                        return
                    }
                    SimklPinPollStep.Failed -> {
                        finishPin(SimklAuthError.TOKEN_EXCHANGE_FAILED)
                        return
                    }
                }
            }
            if (isCurrent()) finishPin(SimklAuthError.AUTHORIZATION_EXPIRED)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            if (isCurrent()) finishPin(SimklAuthError.TOKEN_EXCHANGE_FAILED)
        }
    }

    private fun finishPin(error: SimklAuthError) {
        pinPollingJob = null
        clearPinAuthorization()
        publish(isLoading = false, error = error)
    }

    private suspend fun requestPin(path: String): SimklPinResponse {
        val response = SimklApi.client.execute(SimklApiRequest(
            method = SimklHttpMethod.GET,
            path = path,
            requiresAuthentication = false,
            retryPolicy = SimklRetryPolicy.NEVER,
        ))
        return json.decodeFromString(response.body)
    }

    override fun handleAuthCallback(url: String): Boolean {
        ensureLoaded()
        val callback = parseSimklAuthCallback(url, SimklConfig.REDIRECT_URI)
        if (SimklConfig.USE_DEVICE_PIN) return callback != SimklAuthCallback.NotSimkl
        return when (callback) {
            SimklAuthCallback.NotSimkl -> false
            SimklAuthCallback.Invalid -> {
                clearPendingAuthorization()
                persistMetadata()
                publish(error = SimklAuthError.INVALID_CALLBACK)
                true
            }
            is SimklAuthCallback.AuthorizationCode -> {
                scope.launch { completeAuthorization(callback) }
                true
            }
        }
    }

    fun onDisconnectRequested() {
        ensureLoaded()
        accessToken = null
        SimklAuthStorage.saveAccessToken(null)
        clearPendingAuthorization()
        storedState = SimklStoredAuthState()
        persistMetadata()
        SimklSyncRepository.clearLocalState()
        publish(error = null)
    }

    internal fun authorizedAccessToken(): String? {
        ensureLoaded()
        val token = accessToken?.takeIf(String::isNotBlank) ?: return null
        val expiresAt = storedState.tokenExpiresAtEpochMs
        if (expiresAt != null && SimklPlatformClock.nowEpochMs() >= expiresAt - TOKEN_EXPIRY_SKEW_MS) {
            invalidateCredentials(SimklAuthError.AUTHORIZATION_EXPIRED)
            return null
        }
        return token
    }

    internal fun onUnauthorizedResponse() {
        invalidateCredentials(SimklAuthError.AUTHORIZATION_REVOKED)
    }

    suspend fun refreshUserSettings(): String? {
        authorizedAccessToken() ?: return null
        return if (fetchAndStoreUserSettings()) storedState.username else null
    }

    internal suspend fun synchronizeUserSettings(activityWatermark: String?) {
        authorizedAccessToken() ?: return
        when (simklSettingsRefreshAction(storedState, activityWatermark)) {
            SimklSettingsRefreshAction.NONE -> Unit
            SimklSettingsRefreshAction.RECORD_WATERMARK -> {
                storedState = storedState.copy(settingsActivityWatermark = activityWatermark)
                persistMetadata()
            }
            SimklSettingsRefreshAction.FETCH -> {
                fetchAndStoreUserSettings(activityWatermark)
            }
        }
    }

    private suspend fun completeAuthorization(callback: SimklAuthCallback.AuthorizationCode) =
        authorizationMutex.withLock {
            publish(isLoading = true, error = null)
            val expectedState = storedState.pendingAuthorizationState
            val verifier = SimklAuthStorage.loadCodeVerifier()
            val isExpired = isSimklAuthorizationExpired(
                startedAtEpochMs = storedState.pendingAuthorizationStartedAtEpochMs,
                nowEpochMs = SimklPlatformClock.nowEpochMs(),
            )
            if (expectedState.isNullOrBlank() || verifier.isNullOrBlank() || isExpired) {
                clearPendingAuthorization()
                persistMetadata()
                publish(isLoading = false, error = SimklAuthError.AUTHORIZATION_EXPIRED)
                return@withLock
            }
            if (!constantTimeEquals(callback.state, expectedState)) {
                clearPendingAuthorization()
                persistMetadata()
                publish(isLoading = false, error = SimklAuthError.INVALID_CALLBACK_STATE)
                return@withLock
            }

            val request = SimklTokenRequest(
                code = callback.code,
                clientId = SimklConfig.CLIENT_ID,
                codeVerifier = verifier,
                redirectUri = SimklConfig.REDIRECT_URI,
            )
            val response = try {
                SimklApi.client.execute(
                    SimklApiRequest(
                        method = SimklHttpMethod.POST,
                        path = "/oauth/token",
                        body = json.encodeToString(request),
                        requiresAuthentication = false,
                        retryPolicy = SimklRetryPolicy.NEVER,
                    ),
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                log.w { "Simkl token exchange failed: ${error.message}" }
                clearPendingAuthorization()
                persistMetadata()
                publish(isLoading = false, error = SimklAuthError.TOKEN_EXCHANGE_FAILED)
                return@withLock
            }
            val token = runCatching { json.decodeFromString<SimklTokenResponse>(response.body) }
                .getOrNull()
                ?.takeIf { it.accessToken.isNotBlank() }
            if (token == null) {
                clearPendingAuthorization()
                persistMetadata()
                publish(isLoading = false, error = SimklAuthError.INVALID_TOKEN_RESPONSE)
                return@withLock
            }

            completeToken(token.accessToken, token.expiresIn)
        }

    private suspend fun completeToken(token: String, expiresIn: Long?) {
        val profileId = ProfileRepository.activeProfileId
        accessToken = token
        SimklAuthStorage.saveAccessToken(token)
        clearPendingAuthorization()
        storedState = storedState.copy(
            tokenExpiresAtEpochMs = expiresIn?.takeIf { it > 0L }
                ?.let { SimklPlatformClock.nowEpochMs() + it * 1_000L },
        )
        persistMetadata()
        publish(isLoading = false, error = null)
        fetchAndStoreUserSettings(expectedProfileId = profileId)
        if (ProfileRepository.activeProfileId == profileId && accessToken == token) {
            SimklSyncRepository.refreshAsync(
                intent = TrackingRefreshIntent.INVALIDATED,
                origin = SimklRefreshOrigin.AUTHORIZATION,
            )
        }
    }

    private suspend fun fetchAndStoreUserSettings(
        activityWatermark: String? = null,
        expectedProfileId: Int = ProfileRepository.activeProfileId,
    ): Boolean {
        val expectedToken = accessToken
        val response = try {
            SimklApi.client.execute(
                SimklApiRequest(
                    method = SimklHttpMethod.POST,
                    path = "/users/settings",
                ),
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            log.w { "Failed to fetch Simkl user settings: ${error.message}" }
            return false
        }
        if (ProfileRepository.activeProfileId != expectedProfileId || accessToken != expectedToken) return false
        val settings = runCatching { json.decodeFromString<SimklUserSettingsResponse>(response.body) }
            .getOrNull() ?: return false
        storedState = storedState.copy(
            username = settings.user?.name,
            accountId = settings.account?.id,
            hasFetchedUserSettings = true,
            settingsActivityWatermark = activityWatermark ?: storedState.settingsActivityWatermark,
        )
        persistMetadata()
        publish(error = null)
        return true
    }

    private fun loadFromDisk() {
        clearPinAuthorization()
        hasLoaded = true
        storedState = SimklAuthStorage.loadMetadataPayload()
            ?.trim()
            ?.takeIf(String::isNotEmpty)
            ?.let { payload ->
                runCatching { json.decodeFromString<SimklStoredAuthState>(payload) }
                    .onFailure { error -> log.w { "Failed to parse Simkl auth metadata: ${error.message}" } }
                    .getOrNull()
            }
            ?: SimklStoredAuthState()
        accessToken = SimklAuthStorage.loadAccessToken()?.takeIf(String::isNotBlank)
        if (accessToken != null && storedState.tokenExpiresAtEpochMs?.let { expiresAt ->
                SimklPlatformClock.nowEpochMs() >= expiresAt - TOKEN_EXPIRY_SKEW_MS
            } == true
        ) {
            accessToken = null
            SimklAuthStorage.saveAccessToken(null)
            storedState = SimklStoredAuthState()
            persistMetadata()
        }
        if (storedState.hasPendingAuthorization && isSimklAuthorizationExpired(
                startedAtEpochMs = storedState.pendingAuthorizationStartedAtEpochMs,
                nowEpochMs = SimklPlatformClock.nowEpochMs(),
            )
        ) {
            clearPendingAuthorization()
            persistMetadata()
        }
        publish(isLoading = false, error = null)
    }

    private fun invalidateCredentials(error: SimklAuthError) {
        accessToken = null
        SimklAuthStorage.saveAccessToken(null)
        clearPendingAuthorization()
        storedState = SimklStoredAuthState()
        persistMetadata()
        SimklSyncRepository.clearLocalState()
        publish(isLoading = false, error = error)
    }

    private fun clearPinAuthorization() {
        pinAttempt = null
        pinSession = null
        pinPollingJob?.cancel()
        pinPollingJob = null
    }

    private fun clearPendingAuthorization() {
        clearPinAuthorization()
        SimklAuthStorage.saveCodeVerifier(null)
        storedState = storedState.copy(
            pendingAuthorizationState = null,
            pendingAuthorizationStartedAtEpochMs = null,
        )
    }

    private fun persistMetadata() {
        SimklAuthStorage.saveMetadataPayload(json.encodeToString(storedState))
    }

    private fun publish(
        isLoading: Boolean = _uiState.value.isLoading,
        error: SimklAuthError? = _uiState.value.error,
    ) {
        val authenticated = !accessToken.isNullOrBlank()
        _isAuthenticated.value = authenticated
        _uiState.value = SimklAuthUiState(
            mode = when {
                authenticated -> SimklConnectionMode.CONNECTED
                storedState.hasPendingAuthorization || pinSession != null -> SimklConnectionMode.AWAITING_APPROVAL
                else -> SimklConnectionMode.DISCONNECTED
            },
            credentialsConfigured = hasRequiredCredentials(),
            isLoading = isLoading,
            username = storedState.username,
            accountId = storedState.accountId,
            tokenExpiresAtEpochMs = storedState.tokenExpiresAtEpochMs,
            pendingAuthorizationStartedAtEpochMs = storedState.pendingAuthorizationStartedAtEpochMs,
            error = error,
            authorizationCode = pinSession?.code,
        )
    }

    private fun authorizationUrl(material: SimklPkceMaterial): String =
        buildSimklAuthorizationUrl(
            clientId = SimklConfig.CLIENT_ID,
            redirectUri = SimklConfig.REDIRECT_URI,
            appName = SimklConfig.APP_NAME,
            appVersion = simklAppVersion,
            material = material,
        )

    private const val TOKEN_EXPIRY_SKEW_MS = 60_000L
}

internal sealed interface SimklPinPollStep {
    data object Wait : SimklPinPollStep
    data class Authorized(val token: String) : SimklPinPollStep
    data object Failed : SimklPinPollStep
}

/**
 * One poll of the PIN sign-in. A poll that got no answer (null: the app was in the background
 * with the browser open, the network changed, Simkl returned 429/5xx) keeps waiting until the
 * code expires instead of failing the sign-in the user is completing on simkl.com.
 */
internal fun simklPinPollStep(response: SimklPinResponse?): SimklPinPollStep {
    if (response == null) return SimklPinPollStep.Wait
    if (!response.deviceCode.isNullOrBlank()) return SimklPinPollStep.Failed
    val token = response.accessToken?.trim()?.takeIf { it.isNotBlank() }
    return when {
        response.result == "OK" && token != null -> SimklPinPollStep.Authorized(token)
        response.result == "KO" -> SimklPinPollStep.Wait
        else -> SimklPinPollStep.Failed
    }
}

internal data class SimklPinSession(
    val code: String,
    val verificationUrl: String,
    val expiresAt: Long,
    val pollIntervalMillis: Long,
)

@Serializable
internal data class SimklPinResponse(
    val result: String? = null,
    @SerialName("device_code") val deviceCode: String? = null,
    @SerialName("user_code") val userCode: String? = null,
    @SerialName("verification_uri") val verificationUri: String? = null,
    @SerialName("verification_url") val verificationUrl: String? = null,
    @SerialName("expires_in") val expiresIn: Long? = null,
    val interval: Int? = null,
    @SerialName("access_token") val accessToken: String? = null,
) {
    fun toSession(now: Long): SimklPinSession? {
        if (result != "OK") return null
        val code = userCode?.trim()?.takeIf { it.matches(Regex("[A-Za-z0-9]{4,12}")) } ?: return null
        val target = (verificationUri ?: verificationUrl)?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val url = runCatching { Url(target) }.getOrNull() ?: return null
        if (url.protocol != URLProtocol.HTTPS || url.host !in setOf("simkl.com", "www.simkl.com")) return null
        val lifetime = expiresIn?.takeIf { it in 1..86_400L } ?: return null
        val period = interval?.coerceAtLeast(1) ?: return null
        return SimklPinSession(code, target, now + lifetime * 1_000L, period * 1_000L)
    }
}

@Serializable
private data class SimklTokenRequest(
    val code: String,
    @SerialName("client_id") val clientId: String,
    @SerialName("code_verifier") val codeVerifier: String,
    @SerialName("redirect_uri") val redirectUri: String,
    @SerialName("grant_type") val grantType: String = "authorization_code",
)

@Serializable
private data class SimklTokenResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("token_type") val tokenType: String? = null,
    val scope: String? = null,
    @SerialName("expires_in") val expiresIn: Long? = null,
)

@Serializable
private data class SimklUserSettingsResponse(
    val user: SimklUser? = null,
    val account: SimklAccount? = null,
)

@Serializable
private data class SimklUser(
    val name: String? = null,
)

@Serializable
private data class SimklAccount(
    val id: Long? = null,
)
