package com.nuvio.tv.core.debrid

import com.nuvio.tv.data.remote.api.AllDebridApi
import javax.inject.Inject
import javax.inject.Singleton

/** AllDebrid's PIN sign-in: the PIN is typed (or scanned) on its website, and gives a lasting key. */
@Singleton
class AllDebridSignIn @Inject constructor(private val api: AllDebridApi) {
    suspend fun start(): DebridDeviceAuthorization? {
        val data = api.startPin().body()?.data ?: return null
        val pin = data.pin?.takeIf { it.isNotBlank() } ?: return null
        val check = data.check?.takeIf { it.isNotBlank() } ?: return null
        val url = data.baseUrl?.takeIf { it.isNotBlank() } ?: data.userUrl ?: return null
        return DebridDeviceAuthorization(
            providerId = DebridProviders.ALL_DEBRID_ID,
            deviceCode = "$pin:$check",
            userCode = pin,
            verificationUrl = url,
            friendlyVerificationUrl = data.userUrl?.takeIf { it.isNotBlank() } ?: url,
            intervalSeconds = 5,
            expiresAt = data.expiresIn?.takeIf { it > 0 }?.let { "${it}s" }
        )
    }

    suspend fun redeem(deviceCode: String): DebridDeviceAuthorizationTokenResult {
        val body = api.checkPin(pin = deviceCode.substringBefore(':'), check = deviceCode.substringAfter(':')).body()
            ?: return DebridDeviceAuthorizationTokenResult.Pending
        body.data?.apiKey?.takeIf { it.isNotBlank() }?.let { return DebridDeviceAuthorizationTokenResult.Authorized(it) }
        return when (body.error?.code) {
            null -> DebridDeviceAuthorizationTokenResult.Pending
            "PIN_EXPIRED", "PIN_INVALID" -> DebridDeviceAuthorizationTokenResult.Expired
            else -> DebridDeviceAuthorizationTokenResult.Failed(body.error.message)
        }
    }
}
