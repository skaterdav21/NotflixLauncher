package com.nuvio.tv.core.debrid

import com.nuvio.tv.data.local.DebridSettingsDataStore
import com.nuvio.tv.data.remote.api.RealDebridSignInApi
import com.nuvio.tv.data.remote.api.RealDebridTokenDto
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The service no longer accepts the saved sign-in: the account has to be connected again. */
class DebridSignInEndedException : Exception()

/**
 * Real-Debrid's sign-in. Its keys last about an hour, so what is saved is what makes a new one:
 * "oauth|client id|client secret|refresh token". A plain key (from another app, or its website) is used as it is.
 */
@Singleton
class RealDebridSignIn @Inject constructor(
    private val api: RealDebridSignInApi,
    private val dataStore: DebridSettingsDataStore
) {
    private class Key(val credential: String, val value: String, val until: Long)

    private val mutex = Mutex()
    private var key: Key? = null

    suspend fun start(): DebridDeviceAuthorization? {
        val data = api.start(OPEN_SOURCE_CLIENT_ID).body() ?: return null
        val deviceCode = data.deviceCode?.takeIf { it.isNotBlank() } ?: return null
        val userCode = data.userCode?.takeIf { it.isNotBlank() } ?: return null
        val url = data.verificationUrl?.takeIf { it.isNotBlank() } ?: return null
        return DebridDeviceAuthorization(
            providerId = DebridProviders.REAL_DEBRID_ID,
            deviceCode = deviceCode,
            userCode = userCode,
            verificationUrl = url,
            // The direct address is too long to read or type; the short one asks for the code shown above it.
            friendlyVerificationUrl = url,
            intervalSeconds = data.interval?.coerceAtLeast(1) ?: 5,
            expiresAt = data.expiresIn?.takeIf { it > 0 }?.let { "${it}s" }
        )
    }

    suspend fun redeem(deviceCode: String): DebridDeviceAuthorizationTokenResult {
        val answer = api.credentials(OPEN_SOURCE_CLIENT_ID, deviceCode)
        if (answer.code() == 403) return DebridDeviceAuthorizationTokenResult.Pending
        if (answer.code() in 400..499) return DebridDeviceAuthorizationTokenResult.Expired
        val clientId = answer.body()?.clientId?.takeIf { it.isNotBlank() }
        val secret = answer.body()?.clientSecret?.takeIf { it.isNotBlank() }
        if (clientId == null || secret == null) return DebridDeviceAuthorizationTokenResult.Pending
        val token = api.token(clientId, secret, deviceCode).body()
        val refresh = token?.refreshToken?.takeIf { it.isNotBlank() } ?: return DebridDeviceAuthorizationTokenResult.Failed(null)
        val credential = credential(clientId, secret, refresh)
        mutex.withLock { keep(credential, token) }
        return DebridDeviceAuthorizationTokenResult.Authorized(credential)
    }

    /** The key to use now for the saved [credential]; [renew] after the service refused the last one. */
    suspend fun key(credential: String, renew: Boolean = false): String {
        val parts = credential.split('|')
        if (parts.size != 4 || parts[0] != PREFIX) {
            if (renew) throw DebridSignInEndedException()
            return credential
        }
        return mutex.withLock {
            key?.takeIf { !renew && it.credential == credential && System.currentTimeMillis() < it.until }?.let { return@withLock it.value }
            val (_, clientId, secret, refresh) = parts
            val answer = api.token(clientId, secret, refresh)
            if (answer.code() == 429 || answer.code() >= 500) throw IOException("Real-Debrid answered ${answer.code()}")
            val token = answer.body() ?: throw DebridSignInEndedException()
            val next = token.refreshToken?.takeIf { it.isNotBlank() } ?: refresh
            val saved = if (next == refresh) credential else credential(clientId, secret, next)
            val value = keep(saved, token) ?: throw DebridSignInEndedException()
            if (saved != credential) dataStore.setProviderApiKey(DebridProviders.REAL_DEBRID_ID, saved)
            value
        }
    }

    private fun keep(credential: String, token: RealDebridTokenDto): String? {
        val value = token.accessToken?.takeIf { it.isNotBlank() } ?: return null
        val lasts = ((token.expiresIn ?: 0L) - RENEW_EARLY_S).coerceAtLeast(0L)
        key = Key(credential, value, System.currentTimeMillis() + lasts * 1000L)
        return value
    }

    private fun credential(clientId: String, secret: String, refresh: String) = listOf(PREFIX, clientId, secret, refresh).joinToString("|")

    private companion object {
        /** Real-Debrid's own public id for open source apps. */
        const val OPEN_SOURCE_CLIENT_ID = "X245A4XAIBGVM"
        const val PREFIX = "oauth"
        const val RENEW_EARLY_S = 120L
    }
}
