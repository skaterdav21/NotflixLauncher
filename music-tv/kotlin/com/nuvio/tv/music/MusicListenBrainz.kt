package com.nuvio.tv.music

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.music.bitchord.data.model.Song
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/** The linked ListenBrainz account, or one on a server that speaks its language (Maloja, Koito). */
data class ListenBrainzConfig(val server: String = "", val username: String = "", val token: String = "", val enabled: Boolean = false) {
    val configured: Boolean get() = token.isNotBlank()
    val sends: Boolean get() = configured && enabled
}

/** Sends what you play to ListenBrainz. When a song counts is [MusicScrobblerStore]'s to say, as for Last.fm. */
class MusicListenBrainzStore internal constructor(private val library: MusicRuntime) {
    private val _config = MutableStateFlow(ListenBrainzConfig())
    val config: StateFlow<ListenBrainzConfig> = _config.asStateFlow()

    private var prefs: SharedPreferences? = null
    private val client = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val store = library.musicSecurePreferences.open(context.applicationContext, PREFS)
        prefs = store
        _config.value = ListenBrainzConfig(
            server = store.getString(KEY_SERVER, null) ?: LISTENBRAINZ_SERVER,
            username = store.getString(KEY_USERNAME, "").orEmpty(),
            token = store.getString(KEY_TOKEN, "").orEmpty(),
            enabled = store.getBoolean(KEY_ENABLED, false)
        )
    }

    /** Checks [token] with [server] (ListenBrainz itself when blank) and starts sending. Returns the account's name. */
    suspend fun link(context: Context, server: String, token: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            init(context)
            val key = token.trim()
            require(key.isNotEmpty()) { "Enter your ListenBrainz user token." }
            val root = listenBrainzServer(server) ?: throw IllegalArgumentException("That server address isn't valid.")
            val answer = JSONObject(call(Request.Builder().url("$root/1/validate-token"), key))
            if (!answer.optBoolean("valid", false)) throw IOException("ListenBrainz didn't accept that token.")
            val linked = ListenBrainzConfig(root, answer.optString("user_name"), key, enabled = true)
            save(linked)
            linked.username
        }
    }

    fun setEnabled(enabled: Boolean) = save(_config.value.copy(enabled = enabled))

    fun unlink() = save(ListenBrainzConfig(server = LISTENBRAINZ_SERVER))

    private fun save(config: ListenBrainzConfig) {
        _config.value = config
        prefs?.edit()
            ?.putString(KEY_SERVER, config.server)
            ?.putString(KEY_USERNAME, config.username)
            ?.putString(KEY_TOKEN, config.token)
            ?.putBoolean(KEY_ENABLED, config.enabled)
            ?.apply()
    }

    internal fun nowPlaying(song: Song) = send(listenBrainzBody(song, startedAtSec = null, durationMs = 0L))

    internal fun listened(song: Song, startedAtSec: Long, durationMs: Long) = send(listenBrainzBody(song, startedAtSec, durationMs))

    private fun send(body: JSONObject) {
        val config = _config.value
        if (!config.sends) return
        runCatching {
            call(Request.Builder().url("${config.server}/1/submit-listens").post(body.toString().toRequestBody(JSON)), config.token)
        }.onFailure { Log.w(TAG, "ListenBrainz: ${it.message}") }
    }

    private fun call(request: Request.Builder, token: String): String =
        client.newCall(request.header("Authorization", "Token $token").build()).execute().use { response ->
            if (response.code == 401) throw IOException("ListenBrainz didn't accept that token.")
            if (!response.isSuccessful) throw IOException("The server answered with an error (HTTP ${response.code}).")
            response.body?.string().orEmpty()
        }

    private companion object {
        const val TAG = "MusicListenBrainz"
        const val PREFS = "nuvio_music_listenbrainz_secure"
        const val KEY_SERVER = "server"
        const val KEY_USERNAME = "username"
        const val KEY_TOKEN = "token"
        const val KEY_ENABLED = "enabled"
        val JSON = "application/json; charset=utf-8".toMediaType()
    }
}

internal const val LISTENBRAINZ_SERVER = "https://api.listenbrainz.org"

/** A typed server address as the start of its web addresses, or null when it isn't one. Blank is ListenBrainz itself. */
internal fun listenBrainzServer(typed: String): String? {
    val text = typed.trim().trimEnd('/').removeSuffix("/1")
    if (text.isEmpty()) return LISTENBRAINZ_SERVER
    return (if ("://" in text) text else "https://$text").toHttpUrlOrNull()?.toString()?.trimEnd('/')
}

/** What ListenBrainz is told about [song]: playing now, or heard from [startedAtSec]. */
internal fun listenBrainzBody(song: Song, startedAtSec: Long?, durationMs: Long): JSONObject {
    val about = JSONObject().put("media_player", "Nuvio Launcher")
    if (durationMs > 0L) about.put("duration_ms", durationMs)
    val track = JSONObject().put("artist_name", song.artist).put("track_name", song.title).put("additional_info", about)
    song.albumName?.takeIf { it.isNotBlank() }?.let { track.put("release_name", it) }
    val listen = JSONObject().put("track_metadata", track)
    if (startedAtSec != null) listen.put("listened_at", startedAtSec)
    return JSONObject().put("listen_type", if (startedAtSec == null) "playing_now" else "single").put("payload", JSONArray().put(listen))
}
