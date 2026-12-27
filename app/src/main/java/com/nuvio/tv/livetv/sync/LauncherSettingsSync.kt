package com.nuvio.tv.livetv.sync

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.tv.core.profile.ProfileManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * The launcher's, nuTube's and Music's own settings, carried by Setup Sync as its "Launcher, nuTube and Music" part
 * (SyncPart.LAUNCHER). They live in plain preferences files that Nuvio's account sync doesn't know about. Only the
 * files and keys listed here travel: choices a person makes. Sign-ins, sources, history, pictures picked from this
 * TV's storage and anything about this TV itself (Home button set-up, volume keys) stay on each TV.
 *
 * Each setting is its own entry, so two TVs' changes combine setting by setting. Keys share TvSharedSettingsSync's
 * prefix, so the merge treats them as that family: a copy saved by an older version that lacks them never clears them.
 */
internal object LauncherSettingsSync {
    const val PREFIX = TvSharedSettingsSync.PREFIX + "launcher/"

    private class Store(
        val name: String,
        /** Kept per Nuvio profile: profile 1 in [name], others in "<name>_p<id>" (see ActiveProfile). */
        val perProfile: Boolean = false,
        /** Keys that stay on this TV. Music keeps a profile's keys as "<id>.<key>", so the part after a dot counts. */
        val local: Set<String> = emptySet()
    ) {
        fun travels(key: String) = key !in local && key.substringAfter('.') !in local
    }

    private val stores = listOf(
        Store("launcher_app_tile_shape"),
        Store("launcher_apps", perProfile = true),
        Store("launcher_apps_row", perProfile = true),
        // The picture itself is on this TV only.
        Store("launcher_apps_row_backdrop", local = setOf("wallpaper_file")),
        Store("launcher_clock"),
        Store("launcher_weather"),
        Store("launcher_now_playing"),
        Store("launcher_home_sports", local = setOf("dismissed")),
        Store("launcher_profile_idle"),
        Store("launcher_menu_names"),
        Store("launcher_menu_logo"),
        Store("launcher_home_size"),
        Store("youtube_settings", local = setOf("last_tab")),
        // These two combine item by item (NuTubeListMerge).
        Store("nutube_pinned_channels"),
        Store("nutube_hidden_rows"),
        Store("launcher_pip"),
        // Music's playback settings travel with their own switches (settings/sharing/MediaSharing).
        Store("nuvio_music_home_rows"),
        Store("nuvio_music_home_pins"),
        // What was played last is this TV's own.
        Store("nuvio_radio", local = setOf("recents", "country", "picked_countries")),
        Store("nuvio_radio_collections"),
        Store("nuvio_radio_scrobble"),
        Store("launcher_radio_pins"),
        Store("nuvio_music_gemini_settings", local = setOf("last_generated_at", "fingerprint")),
    )
    private val byName = stores.associateBy { it.name }

    fun isKey(key: String) = key.startsWith(PREFIX)

    private fun wire(file: String, key: String) = "$PREFIX$file/$key"

    /** The store a file belongs to: its own name, or a profile's copy of a per-profile one. */
    private fun storeOf(file: String): Store? = byName[file] ?: Regex("""(.+)_p(\d+)""").matchEntire(file)?.let { m ->
        byName[m.groupValues[1]]?.takeIf { it.perProfile && m.groupValues[2].toInt() in 2..ProfileManager.MAX_PROFILES }
    }

    /** The files present on this TV (a profile's copy exists once that profile changed something). */
    private fun files(context: Context): List<String> {
        val dir = File(context.applicationInfo.dataDir, "shared_prefs")
        return stores.flatMap { store ->
            if (!store.perProfile) listOf(store.name)
            else listOf(store.name) + (2..ProfileManager.MAX_PROFILES).map { "${store.name}_p$it" }
                .filter { File(dir, "$it.xml").exists() }
        }
    }

    private fun prefs(context: Context, file: String) = context.applicationContext.getSharedPreferences(file, Context.MODE_PRIVATE)

    fun exportInto(context: Context, data: JSONObject) {
        for (file in files(context)) {
            val store = storeOf(file) ?: continue
            for ((key, value) in prefs(context, file).all) {
                if (!store.travels(key)) continue
                val entry = when (value) {
                    is Boolean -> JSONObject().put("t", "b").put("v", value)
                    is Int -> JSONObject().put("t", "i").put("v", value)
                    is Long -> JSONObject().put("t", "l").put("v", value)
                    // As text: JSON numbers can't keep a float exactly.
                    is Float -> JSONObject().put("t", "f").put("v", value.toString())
                    is String -> JSONObject().put("t", "str").put("v", value)
                    is Set<*> -> JSONObject().put("t", "s").put("v", JSONArray(value.filterIsInstance<String>().sorted()))
                    else -> null
                } ?: continue
                data.put(wire(file, key), entry)
            }
        }
    }

    /** Tells [onChange] when a setting that travels changes here. */
    fun observeChanges(context: Context, onChange: () -> Unit): AutoCloseable {
        val registrations = files(context).mapNotNull { file ->
            val store = storeOf(file) ?: return@mapNotNull null
            val prefs = prefs(context, file)
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (key == null || store.travels(key)) onChange()
            }
            prefs.registerOnSharedPreferenceChangeListener(listener)
            prefs to listener
        }
        return AutoCloseable { registrations.forEach { (prefs, listener) -> prefs.unregisterOnSharedPreferenceChangeListener(listener) } }
    }

    /** The entry's file and key, when it names a store and key that travel. */
    private fun target(name: String): Pair<String, String>? {
        val rest = name.removePrefix(PREFIX)
        val file = rest.substringBefore('/')
        val key = rest.substringAfter('/', "")
        val store = storeOf(file) ?: return null
        return if (key.isNotEmpty() && store.travels(key)) file to key else null
    }

    fun validate(data: JSONObject) {
        data.keys().forEach { name ->
            if (!isKey(name) || target(name) == null) return@forEach
            val entry = data.getJSONObject(name)
            val value = entry.get("v")
            require(when (entry.getString("t")) {
                "b" -> value is Boolean
                "i" -> value is Int
                "l" -> value is Int || value is Long
                "f" -> value is String && value.toFloatOrNull() != null
                "str" -> value is String
                "s" -> value is JSONArray && (0 until value.length()).all { value.get(it) is String }
                else -> false
            }) { "Invalid launcher setting: $name" }
        }
    }

    /**
     * Writes the settings in [data] here, then has the stores that keep them in memory read them again. A setting
     * missing from [data] is left as it is: an older version's copy doesn't have them at all.
     */
    fun restoreFrom(context: Context, data: JSONObject) {
        val byFile = HashMap<String, MutableList<Pair<String, JSONObject>>>()
        data.keys().forEach { name ->
            if (!isKey(name)) return@forEach
            val (file, key) = target(name) ?: return@forEach
            byFile.getOrPut(file) { mutableListOf() } += key to data.getJSONObject(name)
        }
        var changed = false
        for ((file, entries) in byFile) {
            val prefs = prefs(context, file)
            val current = prefs.all
            val edit = prefs.edit()
            for ((key, entry) in entries) {
                val value: Any = when (entry.getString("t")) {
                    "b" -> entry.getBoolean("v")
                    "i" -> entry.getInt("v")
                    "l" -> entry.getLong("v")
                    "f" -> entry.getString("v").toFloat()
                    "s" -> entry.getJSONArray("v").let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }
                    else -> entry.getString("v")
                }
                if (current[key] == value) continue
                when (value) {
                    is Boolean -> edit.putBoolean(key, value)
                    is Int -> edit.putInt(key, value)
                    is Long -> edit.putLong(key, value)
                    is Float -> edit.putFloat(key, value)
                    is Set<*> -> edit.putStringSet(key, value.filterIsInstance<String>().toSet())
                    else -> edit.putString(key, value as String)
                }
                changed = true
            }
            edit.commit()
        }
        if (changed) reloadStores(context)
    }

    /** The stores that read their file once and keep it in memory. */
    private fun reloadStores(context: Context) {
        com.nuvio.tv.core.apps.AppTileShapeStore.reload(context)
        com.nuvio.tv.core.apps.AppsRowSize.reload(context)
        com.nuvio.tv.core.apps.AppsRowOrientation.reload(context)
        com.nuvio.tv.core.apps.AppNameModeStore.reload(context)
        com.nuvio.tv.core.apps.AppsRowBackdropStore.reload(context)
        com.nuvio.tv.core.apps.AppsRowVisibility.refresh()
        com.nuvio.tv.core.apps.InstalledAppsRepository.settingsRestored.value++
        com.nuvio.tv.ui.screens.home.LauncherClockFormat.reload(context)
        com.nuvio.tv.ui.screens.home.LauncherClockVisibility.reload(context)
        com.nuvio.tv.ui.screens.home.HomeTopBarOrder.reload(context)
        com.nuvio.tv.ui.screens.home.HomeQuickTiles.reload(context)
        com.nuvio.tv.ui.screens.home.HomeGearPins.reload(context)
        com.nuvio.tv.launcher.LauncherNowPlayingSettings.reload(context)
        com.nuvio.tv.launcher.LauncherMenuNames.reload(context)
        com.nuvio.tv.launcher.LauncherMenuLogo.reload(context)
        com.nuvio.tv.ui.screens.home.HomeSize.reload(context)
        com.nuvio.tv.ui.screens.home.HomeSportsScores.reload(context)
        com.nuvio.tv.ui.screens.profile.ProfileIdleStore.reload(context)
        com.nuvio.tv.youtube.YouTubeSettings.reload()
        com.nuvio.tv.youtube.NuTubePinnedChannels.reload()
        com.nuvio.tv.youtube.NuTubeHiddenRows.reload()
        com.nuvio.tv.music.MusicHomeRows.reload()
        com.nuvio.tv.music.MusicHomePins.reload()
        com.nuvio.tv.radio.RadioLibrary.reload()
        com.nuvio.tv.radio.RadioCollections.reload()
        com.nuvio.tv.radio.RadioScrobble.reload()
        com.nuvio.tv.music.MusicGeminiSettings.reload()
    }
}
