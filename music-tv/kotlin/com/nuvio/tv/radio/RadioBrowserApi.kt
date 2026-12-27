package com.nuvio.tv.radio

import android.net.Uri
import android.util.Log
import com.nuvio.tv.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.util.concurrent.TimeUnit

/** A genre (Radio Browser "tag") or a country, with how many stations it has. */
data class RadioCategory(val key: String, val name: String, val stationCount: Int)

/**
 * Radio Browser's free, open API (https://api.radio-browser.info). It needs no account or key.
 * Its servers are mirrors: the list comes from all.api.radio-browser.info, and a server that fails is
 * skipped for the next one. The API asks clients to name themselves in the User-Agent.
 */
object RadioBrowserApi {
    private const val TAG = "RadioBrowserApi"
    private const val PAGE = 60
    private val FALLBACK_SERVERS = listOf(
        "https://de1.api.radio-browser.info",
        "https://fi1.api.radio-browser.info",
        "https://de2.api.radio-browser.info"
    )

    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()
    private val userAgent = "NuvioTVLauncher/${BuildConfig.VERSION_NAME}"

    @Volatile
    private var servers: List<String>? = null

    /** The most played stations, in one country when [countryCode] is given. */
    suspend fun popular(countryCode: String? = null): List<RadioStation> =
        stations("/json/stations/search", buildMap {
            put("order", "clickcount")
            countryCode?.takeIf { it.isNotBlank() }?.let { put("countrycode", it) }
        })

    /** Many of a country's stations, the most liked first (the Radio tab's genres and A to Z list). */
    suspend fun allInCountry(countryCode: String): List<RadioStation> =
        stations("/json/stations/search", mapOf("countrycode" to countryCode, "order" to "votes"), limit = 300)

    /** Stations whose name matches [query]. */
    suspend fun search(query: String): List<RadioStation> =
        if (query.isBlank()) emptyList()
        else stations("/json/stations/search", mapOf("name" to query.trim(), "order" to "clickcount"))

    /** The most played stations with the genre [tag], in one country when [countryCode] is given. */
    suspend fun byTag(tag: String, countryCode: String? = null): List<RadioStation> =
        stations("/json/stations/search", buildMap {
            put("tag", tag)
            put("tagExact", "true")
            put("order", "clickcount")
            countryCode?.takeIf { it.isNotBlank() }?.let { put("countrycode", it) }
        })

    /** The countries with the most stations. */
    suspend fun topCountries(limit: Int = 60): List<RadioCategory> =
        categories("/json/countries", limit) { it.optString("iso_3166_1") }

    /** Tells Radio Browser a station was played, which its popularity lists are built from. Fire and forget. */
    suspend fun countClick(stationId: String) {
        runCatching { get("/json/url/" + Uri.encode(stationId), emptyMap()) }
    }

    private suspend fun stations(path: String, params: Map<String, String>, limit: Int = PAGE): List<RadioStation> {
        val text = get(path, params + mapOf("hidebroken" to "true", "reverse" to "true", "limit" to limit.toString()))
        return RadioStation.listFromJson(text)
    }

    private suspend fun categories(
        path: String,
        limit: Int,
        key: (org.json.JSONObject) -> String
    ): List<RadioCategory> {
        val text = get(path, mapOf("order" to "stationcount", "reverse" to "true", "hidebroken" to "true", "limit" to limit.toString()))
        val array = runCatching { JSONArray(text) }.getOrNull() ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val item = array.optJSONObject(i) ?: return@mapNotNull null
            val name = item.optString("name").trim()
            val k = key(item).trim()
            if (name.isBlank() || k.isBlank()) null
            else RadioCategory(key = k, name = name.replaceFirstChar { it.uppercase() }, stationCount = item.optInt("stationcount"))
        }
    }

    /** GETs [path] from the first server that answers. Throws when none does. */
    private suspend fun get(path: String, params: Map<String, String>): String = withContext(Dispatchers.IO) {
        var last: Exception? = null
        for (server in serverList()) {
            val url = Uri.parse(server + path).buildUpon().apply {
                params.forEach { (k, v) -> appendQueryParameter(k, v) }
            }.build().toString()
            try {
                http.newCall(Request.Builder().url(url).header("User-Agent", userAgent).build()).execute().use { response ->
                    if (response.isSuccessful) return@withContext response.body?.string().orEmpty()
                    last = IllegalStateException("HTTP ${response.code} from $server")
                }
            } catch (e: Exception) {
                last = e
            }
            Log.w(TAG, "$server failed for $path", last)
        }
        throw last ?: IllegalStateException("No Radio Browser server answered")
    }

    private fun serverList(): List<String> {
        servers?.let { return it }
        val found = runCatching {
            http.newCall(
                Request.Builder().url("https://all.api.radio-browser.info/json/servers").header("User-Agent", userAgent).build()
            ).execute().use { response ->
                val array = JSONArray(response.body?.string().orEmpty())
                (0 until array.length()).mapNotNull { array.optJSONObject(it)?.optString("name")?.takeIf(String::isNotBlank) }
                    .distinct()
                    .map { "https://$it" }
            }
        }.getOrDefault(emptyList())
        val list = found.shuffled().ifEmpty { FALLBACK_SERVERS }
        servers = list
        return list
    }
}
