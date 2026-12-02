package com.notflix.mobile.companion

import com.notflix.mobile.streams.NotflixProfileStorage
import com.nuvio.app.features.addons.httpGetTextWithHeaders
import com.nuvio.app.features.addons.httpPostJsonWithHeaders
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

data class PairedTvEndpoint(
    val hostPort: String,
    val code: String,
) {
    val baseUrl: String
        get() {
            val cleaned = hostPort.trim()
                .removePrefix("http://")
                .removePrefix("https://")
                .substringBefore('?')
                .substringBefore('/')
                .trimEnd('/')
            return "http://$cleaned"
        }
}

@Serializable
private data class CastPayload(
    val itemId: String,
    val itemType: String,
    val title: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val positionMs: Long? = null,
    val autoPlay: Boolean = false,
)

@Serializable
private data class SearchPayload(val query: String)

@Serializable
private data class RemotePayload(val action: String)

/**
 * Local LAN companion client for Notflix Mobile -> Notflix TV.
 * Zero external cloud/backend dependency: talks directly to NotflixCompanionServer on LAN.
 */
object NotflixTvCompanionClient {
    private const val KEY_HOST = "tv_companion_host"
    private const val KEY_CODE = "tv_companion_code"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _paired = MutableStateFlow<PairedTvEndpoint?>(null)
    val paired: StateFlow<PairedTvEndpoint?> = _paired.asStateFlow()

    private var loadedProfileId = -1

    fun ensureLoaded(profileId: Int = ProfileRepository.activeProfileId): PairedTvEndpoint? {
        if (loadedProfileId == profileId) return _paired.value
        loadedProfileId = profileId
        val host = runCatching { NotflixProfileStorage.load(profileId, KEY_HOST) }.getOrNull()?.trim()
        val code = runCatching { NotflixProfileStorage.load(profileId, KEY_CODE) }.getOrNull()?.trim()
        val endpoint = if (!host.isNullOrBlank() && !code.isNullOrBlank()) PairedTvEndpoint(host, code) else null
        _paired.value = endpoint
        return endpoint
    }

    fun savePairing(hostPort: String, code: String, profileId: Int = ProfileRepository.activeProfileId): PairedTvEndpoint? {
        val cleanHost = hostPort.trim()
            .removePrefix("http://")
            .removePrefix("https://")
            .substringBefore('?')
            .substringBefore('/')
            .trimEnd('/')
        val cleanCode = code.trim().uppercase()
        if (cleanHost.isBlank() || cleanCode.isBlank()) return null
        val endpoint = PairedTvEndpoint(cleanHost, cleanCode)
        _paired.value = endpoint
        loadedProfileId = profileId
        runCatching {
            NotflixProfileStorage.save(profileId, KEY_HOST, cleanHost)
            NotflixProfileStorage.save(profileId, KEY_CODE, cleanCode)
        }
        return endpoint
    }

    fun clearPairing(profileId: Int = ProfileRepository.activeProfileId) {
        _paired.value = null
        loadedProfileId = profileId
        runCatching {
            NotflixProfileStorage.remove(profileId, KEY_HOST)
            NotflixProfileStorage.remove(profileId, KEY_CODE)
        }
    }

    /** Parses `notflix://companion/<ip>:<port>/<code>` or `http://<ip>:<port>/?code=<code>` from QR scans. */
    fun parsePairingDeepLink(url: String): PairedTvEndpoint? {
        val trimmed = url.trim()
        val prefix = "notflix://companion/"
        if (trimmed.startsWith(prefix, ignoreCase = true)) {
            val rest = trimmed.substring(prefix.length).trim('/')
            val slash = rest.indexOf('/')
            if (slash <= 0 || slash >= rest.lastIndex) return null
            val hostPort = rest.substring(0, slash).trim()
            val code = rest.substring(slash + 1).trim().uppercase()
            if (hostPort.isBlank() || code.isBlank()) return null
            return PairedTvEndpoint(hostPort, code)
        }
        val httpPrefix = when {
            trimmed.startsWith("http://", ignoreCase = true) -> "http://"
            trimmed.startsWith("https://", ignoreCase = true) -> "https://"
            else -> return null
        }
        val rest = trimmed.substring(httpPrefix.length)
        val qIdx = rest.indexOf('?')
        if (qIdx <= 0) return null
        val hostPort = rest.substring(0, qIdx).substringBefore('/').trim()
        val query = rest.substring(qIdx + 1)
        val code = query.split('&')
            .mapNotNull { part ->
                val eq = part.indexOf('=')
                if (eq <= 0) null else part.substring(0, eq).trim() to part.substring(eq + 1).trim()
            }
            .firstOrNull { (k, _) -> k.equals("code", ignoreCase = true) || k.equals("t", ignoreCase = true) }
            ?.second?.uppercase().orEmpty()
        if (hostPort.isBlank() || code.isBlank()) return null
        return PairedTvEndpoint(hostPort, code)
    }

    suspend fun ping(endpoint: PairedTvEndpoint? = ensureLoaded()): Boolean = withContext(Dispatchers.Default) {
        val tv = endpoint ?: return@withContext false
        runCatching {
            val response = httpGetTextWithHeaders(
                url = "${tv.baseUrl}/api/ping?code=${tv.code}",
                headers = mapOf("X-Notflix-Code" to tv.code),
            )
            response.contains("\"ok\":true")
        }.getOrDefault(false)
    }

    suspend fun cast(
        itemId: String,
        itemType: String,
        title: String? = null,
        season: Int? = null,
        episode: Int? = null,
        positionMs: Long? = null,
        autoPlay: Boolean = false,
        endpoint: PairedTvEndpoint? = ensureLoaded(),
    ): Boolean = withContext(Dispatchers.Default) {
        val tv = endpoint ?: return@withContext false
        val body = json.encodeToString(
            CastPayload(
                itemId = itemId,
                itemType = itemType,
                title = title,
                season = season,
                episode = episode,
                positionMs = positionMs,
                autoPlay = autoPlay,
            ),
        )
        runCatching {
            val response = httpPostJsonWithHeaders(
                url = "${tv.baseUrl}/api/cast?code=${tv.code}",
                body = body,
                headers = mapOf("X-Notflix-Code" to tv.code),
            )
            response.contains("\"ok\":true")
        }.getOrDefault(false)
    }

    suspend fun sendSearch(query: String, endpoint: PairedTvEndpoint? = ensureLoaded()): Boolean =
        withContext(Dispatchers.Default) {
            val tv = endpoint ?: return@withContext false
            val trimmed = query.trim()
            if (trimmed.isEmpty()) return@withContext false
            runCatching {
                val response = httpPostJsonWithHeaders(
                    url = "${tv.baseUrl}/api/search?code=${tv.code}",
                    body = json.encodeToString(SearchPayload(trimmed)),
                    headers = mapOf("X-Notflix-Code" to tv.code),
                )
                response.contains("\"ok\":true")
            }.getOrDefault(false)
        }

    suspend fun sendRemoteKey(action: String, endpoint: PairedTvEndpoint? = ensureLoaded()): Boolean =
        withContext(Dispatchers.Default) {
            val tv = endpoint ?: return@withContext false
            runCatching {
                val response = httpPostJsonWithHeaders(
                    url = "${tv.baseUrl}/api/remote?code=${tv.code}",
                    body = json.encodeToString(RemotePayload(action)),
                    headers = mapOf("X-Notflix-Code" to tv.code),
                )
                response.contains("\"ok\":true")
            }.getOrDefault(false)
        }
}
