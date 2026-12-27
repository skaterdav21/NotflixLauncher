package com.nuvio.tv.cameras

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

/** Home Assistant's cameras, through its own API: the list, a live stream, and a still picture for a camera without one. */
internal object HomeAssistantCameras {
    /** Home Assistant refused the token. */
    class WrongToken : Exception()

    private const val STREAM_MS = 12_000L
    private val json = Json { ignoreUnknownKeys = true }
    private val client by lazy {
        OkHttpClient.Builder().connectTimeout(6, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS).build()
    }

    /** [address] as typed ("homeassistant.local:8123"), made whole; null when it is no address. */
    fun address(typed: String): String? {
        val text = typed.trim().trimEnd('/')
        if (text.isEmpty()) return null
        return (if ("://" in text) text else "http://$text").takeIf { it.toHttpUrlOrNull() != null }
    }

    /** Every camera Home Assistant has. Throws [WrongToken], or another exception when it doesn't answer. */
    suspend fun list(login: HomeAssistantLogin): List<Camera> = withContext(Dispatchers.IO) {
        client.newCall(request(login, "/api/states")).execute().use { answer ->
            if (answer.code == 401) throw WrongToken()
            check(answer.isSuccessful) { "Home Assistant answered HTTP ${answer.code}" }
            readStates(answer.body?.string().orEmpty())
        }
    }

    internal fun readStates(text: String): List<Camera> = json.parseToJsonElement(text).jsonArray.mapNotNull { entry ->
        val state = entry as? JsonObject ?: return@mapNotNull null
        val id = state["entity_id"].text()?.takeIf { it.startsWith("camera.") } ?: return@mapNotNull null
        val name = (state["attributes"] as? JsonObject)?.get("friendly_name").text()
        Camera(name?.ifBlank { null } ?: id, Camera.HOME_ASSISTANT + id)
    }.sortedBy { it.name.lowercase() }

    /** A fresh link to the live stream of [id], or null when it has none. The links stop working after a while, so it is asked every time. */
    suspend fun stream(login: HomeAssistantLogin, id: String): String? {
        val link = CompletableDeferred<String?>()
        val socket = client.newWebSocket(request(login, "/api/websocket"), object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                val message = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
                when (message["type"].text()) {
                    "auth_required" -> webSocket.send(buildJsonObject { put("type", "auth"); put("access_token", login.token) }.toString())
                    "auth_ok" -> webSocket.send(
                        buildJsonObject { put("id", 1); put("type", "camera/stream"); put("entity_id", id); put("format", "hls") }.toString()
                    )
                    "auth_invalid" -> link.complete(null)
                    "result" -> link.complete((message["result"] as? JsonObject)?.get("url").text()?.takeIf { it.isNotBlank() })
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { link.complete(null) }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { link.complete(null) }
        })
        try {
            return withTimeoutOrNull(STREAM_MS) { link.await() }?.let { if (it.startsWith("http")) it else login.address + it }
        } finally {
            socket.cancel()
        }
    }

    /** What the camera sees now, or null. */
    suspend fun picture(login: HomeAssistantLogin, id: String): Bitmap? = withContext(Dispatchers.IO) {
        try {
            client.newCall(request(login, "/api/camera_proxy/$id")).execute().use { answer ->
                if (answer.isSuccessful) answer.body?.byteStream()?.let(BitmapFactory::decodeStream) else null
            }
        } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    }

    private fun request(login: HomeAssistantLogin, path: String) =
        Request.Builder().url(login.address + path).header("Authorization", "Bearer ${login.token}").build()

    private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.contentOrNull
}
