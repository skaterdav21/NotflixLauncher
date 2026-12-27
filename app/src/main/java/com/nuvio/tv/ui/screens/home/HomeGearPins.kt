package com.nuvio.tv.ui.screens.home

import android.content.Context
import com.nuvio.tv.core.apps.AppOrder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Apps and radio stations pinned to the gear panel, in their order in the row over its tiles (hold OK on an app). They are the panel's own:
 * the side menu has its pins. Stored with [HomeQuickTiles] so Settings Sync carries them to the other TVs.
 */
internal object HomeGearPins {
    private const val PREFS = "launcher_clock"
    private const val KEY = "panel_pins"
    private val _pins = MutableStateFlow<List<String>?>(null)

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun get(context: Context): List<String> =
        _pins.value ?: AppOrder.decode(prefs(context).getString(KEY, null)).also { _pins.value = it }

    fun flow(context: Context): StateFlow<List<String>?> { get(context); return _pins.asStateFlow() }

    fun setPinned(context: Context, id: String, pinned: Boolean) {
        val now = get(context)
        if (pinned != (id in now)) save(context, if (pinned) now + id else now - id)
    }

    /** Moves [id] by [step] places among the pins on screen ([visible]), stepping over ones that aren't installed. */
    fun move(context: Context, id: String, step: Int, visible: List<String>) {
        val target = visible.getOrNull(visible.indexOf(id) + step) ?: return
        if (target == id) return
        val rest = get(context) - id
        val at = rest.indexOf(target) + if (step > 0) 1 else 0
        save(context, rest.take(at) + id + rest.drop(at))
    }

    private fun save(context: Context, pins: List<String>) {
        prefs(context).edit().putString(KEY, AppOrder.encode(pins)).apply()
        _pins.value = pins
    }

    /** Settings Sync wrote this from another TV: read it again. */
    fun reload(context: Context) { _pins.value = null; get(context) }
}
