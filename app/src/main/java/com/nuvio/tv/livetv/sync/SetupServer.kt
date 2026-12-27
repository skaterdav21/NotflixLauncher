package com.nuvio.tv.livetv.sync

import android.util.Base64
import java.io.IOException
import java.security.PrivateKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/** The server said no. [error] is its one-word reason (backend/sync/README.md). */
internal class SetupRefused(val status: Int, val error: String) : IOException("Setup Sync: $status $error")

internal fun ByteArray.url64(): String = Base64.encodeToString(this, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
internal fun String.fromUrl64(): ByteArray = Base64.decode(this, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

/** Signed requests to our Setup Sync server. */
internal class SetupServer(private val base: HttpUrl, private val http: OkHttpClient, private val appKey: String) {
    /** How far this device's clock is off, once the server has said so. */
    @Volatile private var clockOff = 0L

    /** Asks as [device] (null: not known to the server yet). [login] goes along only for the two requests that need it. */
    suspend fun ask(
        method: String, path: String, key: PrivateKey, device: String?, body: JSONObject? = null, login: String? = null
    ): JSONObject = withContext(Dispatchers.IO) {
        try {
            send(method, path, key, device, body, login)
        } catch (e: ClockOff) {
            clockOff = e.now - System.currentTimeMillis()
            send(method, path, key, device, body, login)
        }
    }

    private class ClockOff(val now: Long) : IOException("Setup Sync: this device's clock is off")

    private fun send(method: String, path: String, key: PrivateKey, device: String?, body: JSONObject?, login: String?): JSONObject {
        val url = base.newBuilder().encodedPath(path).build()
        val text = body?.toString().orEmpty()
        val time = (System.currentTimeMillis() + clockOff).toString()
        val host = if (url.port == HttpUrl.defaultPort(url.scheme)) url.host else "${url.host}:${url.port}"
        val signed = listOf(host, method, path, time, SetupLock.sha256(text.toByteArray()).url64()).joinToString("\n")
        val request = Request.Builder().url(url)
            .method(method, if (method == "GET") null else text.toRequestBody("application/json".toMediaType()))
            .header("x-time", time)
            .header("x-signature", SetupLock.sign(key, signed).url64())
        if (appKey.isNotEmpty()) request.header("x-app", appKey) // Keeps other apps off our server; nobody's setup depends on it
        device?.let { request.header("x-device", it) }
        login?.let { request.header("Authorization", "Bearer $it") }
        http.newCall(request.build()).execute().use { answer ->
            val json = runCatching { JSONObject(answer.body?.string().orEmpty()) }.getOrElse { throw IOException("Setup Sync: HTTP ${answer.code}") }
            if (answer.isSuccessful) return json
            val error = json.optString("error")
            if (error == "clock") throw ClockOff(json.getLong("now"))
            throw SetupRefused(answer.code, error)
        }
    }
}
