package com.nuvio.app.features.trakt

import com.notflix.mobile.sync.*
import com.nuvio.app.core.sync.encodeSyncInt
import com.nuvio.app.core.sync.encodeSyncString
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import co.touchlab.kermit.Logger
import com.notflix.mobile.trakt.NotflixTraktDevice
import com.nuvio.app.features.addons.httpGetTextWithHeaders
import com.nuvio.app.features.addons.httpPostJsonWithHeaders
import com.nuvio.app.features.addons.httpRequestRaw
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.tracking.TrackingAuthProvider
import com.nuvio.app.features.tracking.TrackingCapability
import com.nuvio.app.features.tracking.TrackingProviderDescriptor
import com.nuvio.app.features.tracking.TrackingProviderId
import com.nuvio.app.features.tracking.TrackingProviderRegistry
import io.ktor.http.Url
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.SupervisorJob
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
import kotlin.random.Random
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.StringResource
import kotlinx.coroutines.runBlocking

object TraktAuthRepository : TrackingAuthProvider {
    private const val BASE_URL = "https://api.trakt.tv"
    private const val AUTHORIZE_URL = "https://trakt.tv/oauth/authorize"
    private const val API_VERSION = "2"

    private val log = Logger.withTag("TraktAuth")
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val refreshMutex = Mutex()

    private val _uiState = MutableStateFlow(TraktAuthUiState())
    val uiState: StateFlow<TraktAuthUiState> = _uiState.asStateFlow()

    private val _isAuthenticated = MutableStateFlow(false)
    override val isAuthenticated: StateFlow<Boolean> = _isAuthenticated.asStateFlow()

    override val descriptor = TrackingProviderDescriptor(
        id = TrackingProviderId.TRAKT,
        displayName = "Trakt",
        capabilities = setOf(
            TrackingCapability.AUTHENTICATION,
            TrackingCapability.LIBRARY_READ,
            TrackingCapability.LIBRARY_WRITE,
            TrackingCapability.WATCHED_READ,
            TrackingCapability.WATCHED_WRITE,
            TrackingCapability.PROGRESS_READ,
            TrackingCapability.PROGRESS_WRITE,
            TrackingCapability.SCROBBLE,
            TrackingCapability.COMMENTS,
            TrackingCapability.RECOMMENDATIONS,
        ),
    )

    init {
        TrackingProviderRegistry.register(this)
    }

    private var hasLoaded = false
    private var currentProfileId: Int = 1
    private var profileGeneration: Long = 0L
    private var authState = TraktAuthState()

    override fun ensureLoaded() {
        ensureLoaded(ProfileRepository.activeProfileId)
    }

    override fun onProfileChanged() {
        onProfileChanged(ProfileRepository.activeProfileId)
    }

    fun ensureLoaded(profileId: Int) {
        if (hasLoaded && currentProfileId == profileId) return
        loadFromDisk(profileId)
    }

    fun onProfileChanged(profileId: Int) {
        loadFromDisk(profileId)
    }

    override fun clearLocalState() {
        notflixStopDeviceSignIn() // Notflix: retire requests before clearing their owner.
        TraktWatchedShowSnapshotRepository.clear()
        hasLoaded = false
        currentProfileId = 1
        profileGeneration += 1L
        authState = TraktAuthState()
        publish(isLoading = false, statusMessage = null, errorMessage = null)
    }

    override fun removeStoredProfile(profileId: Int) {
        TraktAuthStorage.removeProfile(profileId)
    }

    fun snapshot(profileId: Int = ProfileRepository.activeProfileId): TraktAuthUiState {
        ensureLoaded(profileId)
        return _uiState.value
    }

    fun hasRequiredCredentials(): Boolean =
        // Notflix: the Notflix Trakt app has no secret; it signs in with a device code, as the TV.
        TraktConfig.CLIENT_ID.isNotBlank() && (TraktConfig.CLIENT_SECRET.isNotBlank() || NotflixTraktDevice.active())

    // Notflix: suspend, so the device code can be asked before the browser opens.
    suspend fun onConnectRequested(profileId: Int = ProfileRepository.activeProfileId): String? {
        ensureLoaded(profileId)
        if (!hasRequiredCredentials()) {
            publish(errorMessage = localizedString(Res.string.trakt_missing_credentials))
            return null
        }
        if (NotflixTraktDevice.active()) return notflixStartDeviceSignIn(profileId) // Notflix

        val oauthState = generateOauthState()
        authState = authState.copy(
            pendingAuthorizationState = oauthState,
            pendingAuthorizationStartedAtMillis = TraktPlatformClock.nowEpochMs(),
        )
        persist(profileId)
        publish(
            statusMessage = localizedString(Res.string.trakt_complete_sign_in_browser),
            errorMessage = null,
        )

        return buildAuthorizationUrl(oauthState)
    }

    fun pendingAuthorizationUrl(profileId: Int = ProfileRepository.activeProfileId): String? {
        ensureLoaded(profileId)
        if (NotflixTraktDevice.active()) return NotflixTraktDevice.code.value?.loginUrl() // Notflix
        val oauthState = authState.pendingAuthorizationState ?: return null
        return buildAuthorizationUrl(oauthState)
    }

    fun onCancelAuthorization(profileId: Int = ProfileRepository.activeProfileId) {
        ensureLoaded(profileId)
        notflixStopDeviceSignIn() // Notflix
        clearPendingAuthorization()
        persist(profileId)
        publish(statusMessage = null, errorMessage = null)
    }

    fun onCancelDeviceFlow(profileId: Int = ProfileRepository.activeProfileId) {
        onCancelAuthorization(profileId)
    }

    fun onAuthLaunchFailed(reason: String) {
        publish(errorMessage = reason)
    }

    fun onAuthCallbackReceived(callbackUrl: String) {
        val profileId = ProfileRepository.activeProfileId
        ensureLoaded(profileId)
        if (!callbackUrl.startsWith("${TraktConfig.REDIRECT_URI}?", ignoreCase = true) &&
            !callbackUrl.equals(TraktConfig.REDIRECT_URI, ignoreCase = true)
        ) {
            return
        }

        scope.launch {
            completeAuthorizationFromCallback(callbackUrl, profileId)
        }
    }

    override fun handleAuthCallback(url: String): Boolean {
        if (!isTraktAuthCallback(url)) return false
        onAuthCallbackReceived(url)
        return true
    }

    private fun isTraktAuthCallback(url: String): Boolean =
        url == TraktConfig.REDIRECT_URI || url.startsWith("${TraktConfig.REDIRECT_URI}?")

    private var unauthorizedToken: String? = null

    /**
     * Notflix (promoter 01-12): Trakt answered 401 to [accessToken]. As the TV does, renew it once and
     * pull again; a renewal Trakt rejects disconnects Trakt (refreshTokenIfNeeded), so Continue watching
     * falls back to Notflix sync and asks to reconnect instead of staying empty with a dead token.
     */
    fun onUnauthorized(accessToken: String) {
        if (accessToken.isBlank() || accessToken != authState.accessToken || accessToken == unauthorizedToken) return
        unauthorizedToken = accessToken
        val profileId = currentProfileId
        scope.launch {
            val renewed = refreshTokenIfNeeded(force = true, profileId = profileId)
            when {
                renewed -> com.nuvio.app.core.sync.SyncManager.requestForegroundPull(profileId, force = true)
                authState.accessToken == accessToken && authState.refreshToken.isNullOrBlank() -> invalidateCredentials(profileId)
                // Network or Trakt down: the next 401 tries again.
                authState.accessToken == accessToken -> unauthorizedToken = null
            }
        }
    }

    suspend fun authorizedHeaders(profileId: Int = currentProfileId): Map<String, String>? {
        ensureLoaded(profileId)
        if (!authState.isAuthenticated) return null

        val hasValidToken = refreshTokenIfNeeded(force = false, profileId = profileId)
        if (!hasValidToken) return null

        val accessToken = authState.accessToken?.trim().orEmpty()
        if (accessToken.isBlank()) return null

        return mapOf(
            "trakt-api-version" to API_VERSION,
            "trakt-api-key" to TraktConfig.CLIENT_ID,
            "Authorization" to "Bearer $accessToken",
        )
    }

    suspend fun refreshUserSettings(profileId: Int = currentProfileId): String? {
        ensureLoaded(profileId)
        val generation = profileGeneration // Notflix: responses belong to this profile session.
        val headers = authorizedHeaders(profileId) ?: return null
        val response = runCatching {
            httpGetTextWithHeaders(
                url = "$BASE_URL/users/settings",
                headers = headers,
            )
        }.onFailure { error ->
            if (error is CancellationException) throw error
            log.w { "Failed to fetch Trakt user settings: ${error.message}" }
        }.getOrNull() ?: return null

        if (!notflixOwnsProfile(profileId, generation)) return null
        val parsed = runCatching {
            json.decodeFromString<TraktUserSettingsResponse>(response)
        }.getOrNull() ?: return null

        authState = authState.copy(
            username = parsed.user?.username,
            userSlug = parsed.user?.ids?.slug,
        )
        persist(profileId)
        publish()
        return authState.username
    }

    fun onDisconnectRequested(profileId: Int = currentProfileId) {
        ensureLoaded(profileId)
        notflixStopDeviceSignIn() // Notflix
        scope.launch {
            disconnect(profileId)
        }
    }

    private suspend fun completeAuthorizationFromCallback(callbackUrl: String, profileId: Int = currentProfileId) {
        publish(isLoading = true, errorMessage = null)

        val parsedUrl = runCatching { Url(callbackUrl) }
            .onFailure {
                log.w { "Invalid Trakt callback URL: ${it.message}" }
            }
            .getOrNull()

        if (parsedUrl == null) {
            clearPendingAuthorization()
            persist(profileId)
            publish(
                isLoading = false,
                errorMessage = localizedString(Res.string.trakt_invalid_callback),
            )
            return
        }

        val errorCode = parsedUrl.parameters["error"]
        if (!errorCode.isNullOrBlank()) {
            val errorDescription = parsedUrl.parameters["error_description"]
                ?: localizedString(Res.string.trakt_authorization_denied)
            clearPendingAuthorization()
            persist(profileId)
            publish(
                isLoading = false,
                errorMessage = errorDescription,
            )
            return
        }

        val code = parsedUrl.parameters["code"].orEmpty().trim()
        if (code.isBlank()) {
            clearPendingAuthorization()
            persist(profileId)
            publish(
                isLoading = false,
                errorMessage = localizedString(Res.string.trakt_missing_auth_code),
            )
            return
        }

        val expectedState = authState.pendingAuthorizationState
        val callbackState = parsedUrl.parameters["state"].orEmpty().trim()
        if (!expectedState.isNullOrBlank() && callbackState != expectedState) {
            clearPendingAuthorization()
            persist(profileId)
            publish(
                isLoading = false,
                errorMessage = localizedString(Res.string.trakt_invalid_callback_state),
            )
            return
        }

        exchangeAuthorizationCode(code, profileId)
    }

    private suspend fun exchangeAuthorizationCode(code: String, profileId: Int = currentProfileId) {
        val body = json.encodeToString(
            TraktAuthorizationCodeRequest(
                code = code,
                clientId = TraktConfig.CLIENT_ID,
                clientSecret = TraktConfig.CLIENT_SECRET,
                redirectUri = TraktConfig.REDIRECT_URI,
            ),
        )

        val response = runCatching {
            httpPostJsonWithHeaders(
                url = "$BASE_URL/oauth/token",
                body = body,
                headers = emptyMap(),
            )
        }.onFailure { error ->
            if (error is CancellationException) throw error
            log.w { "Failed to exchange Trakt auth code: ${error.message}" }
        }.getOrNull()

        if (response == null) {
            clearPendingAuthorization()
            persist(profileId)
            publish(isLoading = false, errorMessage = localizedString(Res.string.trakt_sign_in_complete_failed))
            return
        }

        val parsed = runCatching {
            json.decodeFromString<TraktTokenResponse>(response)
        }.getOrNull()

        if (parsed == null) {
            clearPendingAuthorization()
            persist(profileId)
            publish(isLoading = false, errorMessage = localizedString(Res.string.trakt_invalid_token_response))
            return
        }

        saveToken(parsed, profileId)
    }

    // Notflix: split from exchangeAuthorizationCode, shared with the device code sign-in.
    private suspend fun saveToken(parsed: TraktTokenResponse, profileId: Int) {
        val generation = profileGeneration
        if (!notflixOwnsProfile(profileId, generation)) return // Notflix: includes the legacy callback caller.
        authState = authState.copy(
            accessToken = parsed.accessToken,
            refreshToken = parsed.refreshToken,
            tokenType = parsed.tokenType,
            createdAt = parsed.createdAt,
            expiresIn = parsed.expiresIn,
            tokenClientId = TraktConfig.CLIENT_ID,
            pendingAuthorizationState = null,
            pendingAuthorizationStartedAtMillis = null,
        )
        persist(profileId)
        refreshUserSettings(profileId)
        if (!notflixOwnsProfile(profileId, generation)) return // Notflix
        publish(
            isLoading = false,
            statusMessage = localizedString(Res.string.trakt_connected_status),
            errorMessage = null,
        )
    }

    // Notflix: device code sign-in of Notflix TV (TraktAuthService.startDeviceAuth / pollDeviceToken).
    private var notflixDeviceJob: Job? = null
    private var notflixDeviceGeneration = 0L

    private fun notflixOwnsProfile(profileId: Int, generation: Long): Boolean =
        hasLoaded && currentProfileId == profileId && profileGeneration == generation &&
            ProfileRepository.activeProfileId == profileId

    private suspend fun notflixStartDeviceSignIn(profileId: Int): String? {
        notflixStopDeviceSignIn()
        val generation = profileGeneration
        val attempt = notflixDeviceGeneration
        publish(isLoading = true, errorMessage = null)
        val result = NotflixTraktDevice.requestCode()
        if (!notflixOwnsProfile(profileId, generation) || attempt != notflixDeviceGeneration) return null
        val code = result.getOrElse { error ->
            if (error is CancellationException) throw error
            log.w { "Failed to start Trakt device sign-in: ${error.message}" }
            val status = error.message?.toIntOrNull()
            val message = if (status != null) getString(Res.string.notflix_tv_trakt_error_failed_start_code, status)
                else localizedString(Res.string.trakt_sign_in_complete_failed)
            if (!notflixOwnsProfile(profileId, generation) || attempt != notflixDeviceGeneration) return null
            publish(
                isLoading = false,
                errorMessage = message,
            )
            return null
        }
        NotflixTraktDevice.code.value = code
        // Not saved: after a restart the sign-in starts again with a new code.
        authState = authState.copy(
            pendingAuthorizationState = "device",
            pendingAuthorizationStartedAtMillis = TraktPlatformClock.nowEpochMs(),
        )
        publish(isLoading = false, statusMessage = null, errorMessage = null)
        notflixDeviceJob = scope.launch { notflixPollDevice(code, profileId, generation, attempt) }
        return code.loginUrl()
    }

    private fun notflixStopDeviceSignIn() {
        notflixDeviceGeneration += 1L
        notflixDeviceJob?.cancel()
        notflixDeviceJob = null
        NotflixTraktDevice.code.value = null
    }

    private suspend fun notflixPollDevice(code: NotflixTraktDevice.Code, profileId: Int, generation: Long, attempt: Long) {
        fun ownsRequest() = notflixOwnsProfile(profileId, generation) &&
            attempt == notflixDeviceGeneration && NotflixTraktDevice.code.value == code
        var interval = code.interval.coerceIn(1, 60)
        val deadline = TraktPlatformClock.nowEpochMs() + code.expiresIn * 1_000L
        while (true) {
            delay(interval * 1_000L)
            if (!ownsRequest()) return
            val poll = if (TraktPlatformClock.nowEpochMs() > deadline) NotflixTraktDevice.Poll.Expired
            else runCatching { NotflixTraktDevice.poll(code, interval) }.getOrElse { error ->
                if (error is CancellationException) throw error
                log.w { "Trakt device token poll failed, retrying: ${error.message}" }
                NotflixTraktDevice.Poll.Pending
            }
            if (!ownsRequest()) return
            val failure = when (poll) {
                NotflixTraktDevice.Poll.Pending -> null
                is NotflixTraktDevice.Poll.SlowDown -> { interval = poll.intervalSeconds; null }
                is NotflixTraktDevice.Poll.Approved -> {
                    val parsed = runCatching { json.decodeFromString<TraktTokenResponse>(poll.tokenBody) }.getOrNull()
                    if (parsed != null) {
                        NotflixTraktDevice.code.value = null
                        saveToken(parsed, profileId)
                        return
                    }
                    localizedString(Res.string.trakt_invalid_token_response)
                }
                NotflixTraktDevice.Poll.Expired -> getString(Res.string.notflix_tv_trakt_error_code_expired)
                NotflixTraktDevice.Poll.AlreadyUsed -> getString(Res.string.notflix_tv_trakt_error_code_used)
                NotflixTraktDevice.Poll.Denied -> getString(Res.string.notflix_tv_trakt_error_denied)
                NotflixTraktDevice.Poll.Invalid -> getString(Res.string.notflix_tv_trakt_error_invalid_device_code)
                is NotflixTraktDevice.Poll.Failed -> getString(Res.string.notflix_tv_trakt_error_token_polling_failed_code, poll.status)
            } ?: continue
            if (!ownsRequest()) return
            NotflixTraktDevice.code.value = null
            clearPendingAuthorization()
            publish(isLoading = false, statusMessage = null, errorMessage = failure)
            return
        }
    }

    private suspend fun disconnect(profileId: Int = currentProfileId) {
        val generation = profileGeneration // Notflix
        publish(isLoading = true, errorMessage = null)

        val token = authState.accessToken?.takeIf { it.isNotBlank() }
        if (!token.isNullOrBlank() && hasRequiredCredentials()) {
            // Notflix: without secret, as the TV.
            val body = if (NotflixTraktDevice.active()) NotflixTraktDevice.revokeBody(token) else json.encodeToString(
                TraktRevokeRequest(
                    token = token,
                    clientId = TraktConfig.CLIENT_ID,
                    clientSecret = TraktConfig.CLIENT_SECRET,
                ),
            )
            runCatching {
                httpPostJsonWithHeaders(
                    url = "$BASE_URL/oauth/revoke",
                    body = body,
                    headers = emptyMap(),
                )
            }.onFailure { error ->
                if (error is CancellationException) throw error
                log.w { "Failed to revoke Trakt token: ${error.message}" }
            }
        }

        if (!notflixOwnsProfile(profileId, generation)) return // Notflix
        authState = TraktAuthState()
        persist(profileId)
        publish(
            isLoading = false,
            statusMessage = localizedString(Res.string.trakt_disconnected_status),
            errorMessage = null,
        )
    }

    private suspend fun refreshTokenIfNeeded(force: Boolean, profileId: Int = currentProfileId): Boolean = refreshMutex.withLock {
        if (!hasRequiredCredentials()) return@withLock false
        val refreshToken = authState.refreshToken?.takeIf { it.isNotBlank() }
            ?: return@withLock false

        if (!force && !isTokenExpiredOrExpiring(authState)) {
            return@withLock true
        }

        // Notflix: without secret, as the TV.
        val body = if (NotflixTraktDevice.active()) NotflixTraktDevice.refreshBody(refreshToken) else json.encodeToString(
            TraktRefreshTokenRequest(
                refreshToken = refreshToken,
                clientId = TraktConfig.CLIENT_ID,
                clientSecret = TraktConfig.CLIENT_SECRET,
                redirectUri = TraktConfig.REDIRECT_URI,
            ),
        )

        val response = runCatching {
            httpRequestRaw(
                method = "POST",
                url = "$BASE_URL/oauth/token",
                body = body,
                headers = mapOf(
                    "Accept" to "application/json",
                    "Content-Type" to "application/json",
                ),
            )
        }.onFailure { error ->
            if (error is CancellationException) throw error
            log.w { "Trakt token refresh transport failure: ${error.message}" }
        }.getOrNull() ?: return@withLock false

        if (ProfileRepository.activeProfileId != profileId || authState.refreshToken != refreshToken) {
            return@withLock false
        }

        when (traktTokenRefreshResponseAction(response.status)) {
            TraktTokenRefreshResponseAction.INVALIDATE -> {
                log.w { "Trakt rejected the refresh token with HTTP 400; clearing local credentials" }
                invalidateCredentials(profileId)
                return@withLock false
            }

            TraktTokenRefreshResponseAction.TRANSIENT_FAILURE -> {
                log.w { "Trakt token refresh failed with HTTP ${response.status}" }
                return@withLock false
            }

            TraktTokenRefreshResponseAction.ACCEPT -> Unit
        }

        val parsed = runCatching {
            json.decodeFromString<TraktTokenResponse>(response.body)
        }.getOrNull() ?: return@withLock false

        authState = authState.copy(
            accessToken = parsed.accessToken,
            refreshToken = parsed.refreshToken,
            tokenType = parsed.tokenType,
            createdAt = parsed.createdAt,
            expiresIn = parsed.expiresIn,
        )
        persist(profileId)
        publish()
        true
    }

    private fun invalidateCredentials(profileId: Int) {
        authState = TraktAuthState()
        persist(profileId)
        publish(
            isLoading = false,
            statusMessage = null,
            errorMessage = localizedString(Res.string.trakt_authorization_expired_reconnect),
        )
    }

    private fun loadFromDisk(profileId: Int) {
        notflixStopDeviceSignIn() // Notflix
        currentProfileId = profileId
        profileGeneration += 1L
        hasLoaded = true
        val payload = TraktAuthStorage.loadPayload(profileId).orEmpty().trim()
        authState = if (payload.isBlank()) {
            TraktAuthState()
        } else {
            runCatching { json.decodeFromString<TraktAuthState>(payload) }
                .getOrElse {
                    log.w { "Failed to parse Trakt auth payload: ${it.message}" }
                    TraktAuthState()
                }
        }
        publish(isLoading = false, statusMessage = null, errorMessage = null)
    }

    private fun clearPendingAuthorization() {
        authState = authState.copy(
            pendingAuthorizationState = null,
            pendingAuthorizationStartedAtMillis = null,
        )
    }

    private fun publish(
        isLoading: Boolean = _uiState.value.isLoading,
        statusMessage: String? = _uiState.value.statusMessage,
        errorMessage: String? = _uiState.value.errorMessage,
    ) {
        val tokenExpiresAtMillis = authState.createdAt
            ?.let { createdAtSeconds ->
                authState.expiresIn?.let { expiresInSeconds ->
                    (createdAtSeconds + expiresInSeconds) * 1_000L
                }
            }

        val mode = when {
            authState.isAuthenticated -> TraktConnectionMode.CONNECTED
            !authState.pendingAuthorizationState.isNullOrBlank() -> TraktConnectionMode.AWAITING_APPROVAL
            else -> TraktConnectionMode.DISCONNECTED
        }

        _isAuthenticated.value = authState.isAuthenticated
        _uiState.value = TraktAuthUiState(
            mode = mode,
            credentialsConfigured = hasRequiredCredentials(),
            isLoading = isLoading,
            username = authState.username,
            tokenExpiresAtMillis = tokenExpiresAtMillis,
            pendingAuthorizationStartedAtMillis = authState.pendingAuthorizationStartedAtMillis,
            statusMessage = statusMessage,
            errorMessage = errorMessage,
        )
    }

    private fun persist(profileId: Int = currentProfileId) {
        TraktAuthStorage.savePayload(profileId, json.encodeToString(authState))
        NotflixSettingsSync.localChanged(profileId)
    }

    internal fun exportNotflixSession(profileId: Int): kotlinx.serialization.json.JsonObject? {
        val token = readNotflixSession(profileId)
        if (!token.isAuthenticated || token.tokenClientId.isNullOrBlank() ||
            token.tokenClientId != TraktConfig.CLIENT_ID || !NotflixTraktDevice.active()) return null
        val created = token.createdAt?.takeIf { it > 0 } ?: return null
        return buildJsonObject {
            put("access_token", encodeSyncString(requireNotNull(token.accessToken)))
            put("refresh_token", encodeSyncString(requireNotNull(token.refreshToken)))
            put("token_client_id", encodeSyncString(requireNotNull(token.tokenClientId)))
            put("created_at", encodeLong(created))
            token.expiresIn?.let { put("expires_in", encodeSyncInt(it)) }
            token.tokenType?.let { put("token_type", encodeSyncString(it)) }
            token.username?.let { put("username", encodeSyncString(it)) }
            token.userSlug?.let { put("user_slug", encodeSyncString(it)) }
        }
    }

    internal fun applyNotflixSession(profileId: Int, incoming: kotlinx.serialization.json.JsonObject) {
        if (ProfileRepository.activeProfileId != profileId || !NotflixTraktDevice.active()) return
        val clientId = incoming.string("token_client_id")?.takeIf { it.isNotBlank() } ?: return
        if (clientId != TraktConfig.CLIENT_ID) return
        val access = incoming.string("access_token")?.takeIf { it.isNotBlank() } ?: return
        val refresh = incoming.string("refresh_token")?.takeIf { it.isNotBlank() } ?: return
        val created = incoming.number("created_at", "long")?.longOrNull ?: return
        val current = readNotflixSession(profileId)
        if (created <= (current.createdAt ?: 0L)) return
        val newState = current.copy(
            accessToken = access,
            refreshToken = refresh,
            tokenType = incoming.string("token_type"),
            tokenClientId = clientId,
            createdAt = created,
            expiresIn = incoming.number("expires_in", "int")?.intOrNull,
            username = incoming.string("username"),
            userSlug = incoming.string("user_slug"),
        )
        TraktAuthStorage.savePayload(profileId, json.encodeToString(newState))
        currentProfileId = profileId
        authState = newState
        hasLoaded = true
        publish()
    }

    private fun readNotflixSession(profileId: Int): TraktAuthState =
        if (hasLoaded && currentProfileId == profileId) authState else
            TraktAuthStorage.loadPayload(profileId)?.let { runCatching { json.decodeFromString<TraktAuthState>(it) }.getOrNull() }
                ?: TraktAuthState()

    private fun buildAuthorizationUrl(state: String): String {
        val responseType = "code"
        val encodedClientId = TraktConfig.CLIENT_ID.encodeURLParameter()
        val encodedRedirectUri = TraktConfig.REDIRECT_URI.encodeURLParameter()
        val encodedState = state.encodeURLParameter()
        return "$AUTHORIZE_URL?response_type=$responseType&client_id=$encodedClientId&redirect_uri=$encodedRedirectUri&state=$encodedState"
    }

    private fun generateOauthState(): String {
        val nowPart = TraktPlatformClock.nowEpochMs().toString(16)
        val randomPart = Random.nextLong().toULong().toString(16)
        return "$nowPart$randomPart"
    }

    private fun isTokenExpiredOrExpiring(state: TraktAuthState): Boolean {
        val createdAt = state.createdAt ?: return true
        val expiresIn = state.expiresIn ?: return true
        val expiresAtSeconds = createdAt + expiresIn
        val nowSeconds = TraktPlatformClock.nowEpochMs() / 1_000L
        return nowSeconds >= (expiresAtSeconds - 60)
    }

    private fun localizedString(resource: StringResource): String = runBlocking { getString(resource) }
}

internal enum class TraktTokenRefreshResponseAction {
    ACCEPT,
    INVALIDATE,
    TRANSIENT_FAILURE,
}

internal fun traktTokenRefreshResponseAction(status: Int): TraktTokenRefreshResponseAction = when {
    status == 400 -> TraktTokenRefreshResponseAction.INVALIDATE
    status in 200..299 -> TraktTokenRefreshResponseAction.ACCEPT
    else -> TraktTokenRefreshResponseAction.TRANSIENT_FAILURE
}

@Serializable
private data class TraktAuthorizationCodeRequest(
    @SerialName("code") val code: String,
    @SerialName("client_id") val clientId: String,
    @SerialName("client_secret") val clientSecret: String,
    @SerialName("redirect_uri") val redirectUri: String,
    @SerialName("grant_type") val grantType: String = "authorization_code",
)

@Serializable
private data class TraktRefreshTokenRequest(
    @SerialName("refresh_token") val refreshToken: String,
    @SerialName("client_id") val clientId: String,
    @SerialName("client_secret") val clientSecret: String,
    @SerialName("redirect_uri") val redirectUri: String,
    @SerialName("grant_type") val grantType: String = "refresh_token",
)

@Serializable
private data class TraktRevokeRequest(
    @SerialName("token") val token: String,
    @SerialName("client_id") val clientId: String,
    @SerialName("client_secret") val clientSecret: String,
)

@Serializable
private data class TraktTokenResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String,
    @SerialName("token_type") val tokenType: String,
    @SerialName("expires_in") val expiresIn: Int,
    @SerialName("created_at") val createdAt: Long,
)

@Serializable
private data class TraktUserSettingsResponse(
    val user: TraktUserDto? = null,
)

@Serializable
private data class TraktUserDto(
    val username: String? = null,
    val ids: TraktUserIdsDto? = null,
)

@Serializable
private data class TraktUserIdsDto(
    val slug: String? = null,
)
