package com.notflix.mobile.trakt

import com.nuvio.app.features.addons.httpRequestRaw
import com.nuvio.app.features.trakt.TraktConfig
import io.ktor.http.encodeURLPathPart
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Trakt sign-in of Notflix TV (`TraktAuthService`): the «NotFlix» Trakt app is public, it has no secret
 * and no return address, so the phone signs in with a device code, as the TV.
 */
object NotflixTraktDevice {
    private const val BASE_URL = "https://api.trakt.tv"

    /** The TV's `DEFAULT_REDIRECT_URI`, sent when the token is refreshed. */
    const val REDIRECT_URI = "http://localhost"

    private val json = Json { ignoreUnknownKeys = true }

    /** The code being approved; null when no sign-in is waiting. Kept in memory: a new one is asked after a restart. */
    val code = MutableStateFlow<Code?>(null)

    /** A build without secret (the Notflix one) signs in with the device code. */
    fun active(clientSecret: String = TraktConfig.CLIENT_SECRET): Boolean = clientSecret.isBlank()

    @Serializable
    data class Code(
        @SerialName("device_code") val deviceCode: String,
        @SerialName("user_code") val userCode: String,
        @SerialName("verification_url") val verificationUrl: String,
        @SerialName("expires_in") val expiresIn: Int,
        @SerialName("interval") val interval: Int,
    ) {
        override fun toString(): String = "Code(expiresIn=$expiresIn)"

        /** Trakt keeps the code in this address through its sign-in page. */
        fun loginUrl(): String = verificationUrl.trimEnd('/') + "/" + userCode.encodeURLPathPart()
    }

    sealed interface Poll {
        data class Approved(val tokenBody: String) : Poll
        data object Pending : Poll
        data class SlowDown(val intervalSeconds: Int) : Poll
        data object Expired : Poll
        data object AlreadyUsed : Poll
        data object Denied : Poll
        data object Invalid : Poll
        data class Failed(val status: Int) : Poll
    }

    /** The TV's answer to each status of `oauth/device/token` (`TraktAuthService.pollDeviceToken`). */
    fun pollResult(status: Int, body: String, intervalSeconds: Int): Poll = when (status) {
        in 200..299 -> Poll.Approved(body)
        400 -> Poll.Pending
        404 -> Poll.Invalid
        409 -> Poll.AlreadyUsed
        410 -> Poll.Expired
        418 -> Poll.Denied
        429 -> Poll.SlowDown((intervalSeconds + 5).coerceAtMost(60))
        else -> Poll.Failed(status)
    }

    /** Asks Trakt for a code; the HTTP status when it refuses. */
    suspend fun requestCode(): Result<Code> = runCatching {
        val response = post("oauth/device/code", buildJsonObject { put("client_id", TraktConfig.CLIENT_ID) }.toString())
        check(response.status in 200..299) { "${response.status}" }
        json.decodeFromString<Code>(response.body)
    }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }

    suspend fun poll(code: Code, intervalSeconds: Int): Poll {
        val body = buildJsonObject {
            put("code", code.deviceCode)
            put("client_id", TraktConfig.CLIENT_ID)
        }.toString()
        val response = post("oauth/device/token", body)
        return pollResult(response.status, response.body, intervalSeconds)
    }

    /** Refresh without secret, as the TV (`TraktRefreshTokenRequestDto` with a null secret). */
    fun refreshBody(refreshToken: String): String = buildJsonObject {
        put("refresh_token", refreshToken)
        put("client_id", TraktConfig.CLIENT_ID)
        put("redirect_uri", REDIRECT_URI)
        put("grant_type", "refresh_token")
    }.toString()

    fun revokeBody(token: String): String = buildJsonObject {
        put("token", token)
        put("client_id", TraktConfig.CLIENT_ID)
    }.toString()

    private suspend fun post(path: String, body: String) = httpRequestRaw(
        method = "POST",
        url = "$BASE_URL/$path",
        headers = mapOf("Accept" to "application/json", "Content-Type" to "application/json"),
        body = body,
    )
}
