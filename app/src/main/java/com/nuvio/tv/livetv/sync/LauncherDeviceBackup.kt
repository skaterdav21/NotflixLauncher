package com.nuvio.tv.livetv.sync

import android.content.Context
import com.nuvio.tv.core.launcher.ButtonAction
import com.nuvio.tv.core.launcher.ButtonMapping
import com.nuvio.tv.core.launcher.ButtonMappingDataStore
import com.nuvio.tv.core.launcher.ButtonMappingScope
import com.nuvio.tv.core.launcher.NavigationSounds
import org.json.JSONArray
import org.json.JSONObject

/**
 * The launcher choices that belong to one device: its remote's button shortcuts and the navigation sounds. A backup
 * someone makes carries them (inside [DeviceSettingsBackup]'s snapshot); automatic sync never does, because
 * another TV has another remote. Which buttons this remote was seen to have isn't a choice, so it stays out.
 */
internal object LauncherDeviceBackup {
    private class Saved(
        val sounds: Boolean?, val master: Boolean, val home: Boolean,
        val doubleMs: Long, val longMs: Long, val mappings: List<ButtonMapping>?
    )

    suspend fun export(context: Context): JSONObject {
        val state = ButtonMappingDataStore(context).currentState()
        return JSONObject()
            .put("navigationSounds", NavigationSounds.enabled(context).value)
            .put("buttons", JSONObject()
                .put("on", state.masterEnabled)
                .put("homeOn", state.homeCustomizationEnabled)
                .put("doubleMs", state.timingConfig.doubleClickWindowMs)
                .put("longMs", state.timingConfig.longPressThresholdMs)
                .put("list", JSONArray(state.mappings.map { m ->
                    JSONObject().put("key", m.keyCode).put("name", m.displayName).put("enabled", m.enabled).put("scope", m.scope.name)
                        .put("single", m.singleAction.storageKey).put("double", m.doubleAction.storageKey).put("long", m.longAction.storageKey)
                })))
    }

    /** Throws when [data] can't be read, so a restore stops before it has changed anything. */
    fun validate(data: JSONObject) { parse(data) }

    suspend fun restore(context: Context, data: JSONObject) {
        val saved = parse(data)
        saved.sounds?.let { NavigationSounds.setEnabled(context, it) }
        val mappings = saved.mappings ?: return
        ButtonMappingDataStore(context).mutate { current ->
            current.copy(
                masterEnabled = saved.master, homeCustomizationEnabled = saved.home, mappings = mappings,
                timingConfig = current.timingConfig.copy(
                    doubleClickWindowMs = saved.doubleMs.coerceIn(200L, 1_000L), longPressThresholdMs = saved.longMs.coerceIn(300L, 2_000L)
                )
            )
        }
    }

    private fun parse(data: JSONObject): Saved {
        val sounds = if (data.has("navigationSounds")) data.getBoolean("navigationSounds") else null
        if (!data.has("buttons")) return Saved(sounds, true, true, 0, 0, null)
        val buttons = data.getJSONObject("buttons")
        val list = buttons.getJSONArray("list")
        return Saved(
            sounds, buttons.getBoolean("on"), buttons.getBoolean("homeOn"), buttons.getLong("doubleMs"), buttons.getLong("longMs"),
            (0 until list.length()).map { i ->
                val m = list.getJSONObject(i)
                ButtonMapping(
                    keyCode = m.getInt("key"), displayName = m.getString("name"), enabled = m.getBoolean("enabled"),
                    singleAction = ButtonAction.fromStorageKey(m.getString("single")),
                    doubleAction = ButtonAction.fromStorageKey(m.getString("double")),
                    longAction = ButtonAction.fromStorageKey(m.getString("long")),
                    scope = ButtonMappingScope.valueOf(m.getString("scope"))
                )
            }
        )
    }
}
