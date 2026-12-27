package com.nuvio.tv.cameras

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A camera on the home network. [link] is its live stream (rtsp://, or an http link), or `ha://camera.x` for one of Home Assistant's. */
@Serializable
data class Camera(val name: String, val link: String) {
    /** The camera's name in Home Assistant (`camera.front_door`), or null for a camera of its own. */
    val homeAssistantId: String? get() = link.takeIf { it.startsWith(HOME_ASSISTANT) }?.removePrefix(HOME_ASSISTANT)

    companion object {
        const val HOME_ASSISTANT = "ha://"
    }
}

/** Where Home Assistant is, and the long-lived access token made there. */
data class HomeAssistantLogin(val address: String, val token: String)

/**
 * The TV's saved cameras (quick settings → Cameras), for every profile. The links can hold a camera's password and
 * the login a Home Assistant token, so they stay in the app's own storage on this TV: never synced or backed up.
 */
object Cameras {
    private const val PREFS = "launcher_cameras"
    private const val KEY_CAMERAS = "cameras"
    private const val KEY_ADDRESS = "ha_address"
    private const val KEY_TOKEN = "ha_token"
    private val json = Json { ignoreUnknownKeys = true }

    private val _saved = MutableStateFlow<List<Camera>>(emptyList())
    val saved: StateFlow<List<Camera>> = _saved.asStateFlow()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(context: Context) {
        val text = prefs(context).getString(KEY_CAMERAS, null)
        _saved.value = text?.let { runCatching { json.decodeFromString<List<Camera>>(it) }.getOrNull() }.orEmpty()
    }

    /** Adds [cameras]; one whose link is already saved keeps the name it has. */
    @Synchronized
    fun add(context: Context, cameras: List<Camera>) = save(context, (_saved.value + cameras).distinctBy { it.link })

    @Synchronized
    fun remove(context: Context, camera: Camera) = save(context, _saved.value.filterNot { it.link == camera.link })

    @Synchronized
    fun rename(context: Context, camera: Camera, name: String) =
        save(context, _saved.value.map { if (it.link == camera.link) it.copy(name = name) else it })

    private fun save(context: Context, cameras: List<Camera>) {
        prefs(context).edit().putString(KEY_CAMERAS, json.encodeToString(cameras)).apply()
        _saved.value = cameras
    }

    fun homeAssistant(context: Context): HomeAssistantLogin? {
        val saved = prefs(context)
        return HomeAssistantLogin(
            saved.getString(KEY_ADDRESS, null) ?: return null,
            saved.getString(KEY_TOKEN, null) ?: return null
        )
    }

    fun saveHomeAssistant(context: Context, login: HomeAssistantLogin) {
        prefs(context).edit().putString(KEY_ADDRESS, login.address).putString(KEY_TOKEN, login.token).apply()
    }
}

/** A camera from what was typed, or null when [link] is no stream's address. Without a name it takes the address's. */
internal fun cameraFrom(name: String, link: String): Camera? {
    val address = link.trim()
    if (PLAYABLE.none { address.startsWith(it, ignoreCase = true) }) return null
    val host = Uri.parse(address).host?.takeIf { it.isNotBlank() } ?: return null
    return Camera(name.trim().ifEmpty { host }, address)
}

private val PLAYABLE = listOf("rtsp://", "http://", "https://")

/**
 * The camera's small second stream, where its link shows which one it is (Dahua and Amcrest `subtype=0`, Hikvision
 * channel 101): light enough to play beside a film. Other links stay as they are.
 */
internal fun lightLink(link: String): String = link
    .replace(Regex("subtype=0\\b", RegexOption.IGNORE_CASE), "subtype=1")
    .replace(Regex("(/Streaming/Channels/\\d+)01\\b", RegexOption.IGNORE_CASE)) { it.groupValues[1] + "02" }
