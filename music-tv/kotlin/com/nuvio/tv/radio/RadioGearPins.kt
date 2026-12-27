package com.nuvio.tv.radio

import android.content.Context
import com.nuvio.tv.ui.screens.home.HomeGearPins

/**
 * Stations pinned to Quick Settings. The panel keeps them among its apps as "radio:<id>"; the station itself is kept
 * here, so its tile shows and plays without asking Radio Browser.
 */
internal object RadioGearPins {
    private const val PREFS = "launcher_radio_pins"

    fun idOf(station: RadioStation) = RadioStation.ID_PREFIX + station.id

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun setPinned(context: Context, station: RadioStation, pinned: Boolean) {
        val id = idOf(station)
        prefs(context).edit().apply { if (pinned) putString(id, station.toJson().toString()) else remove(id) }.apply()
        HomeGearPins.setPinned(context, id, pinned)
    }

    /** The station a panel pin stands for; null for an app. */
    fun station(context: Context, id: String): RadioStation? = if (!id.startsWith(RadioStation.ID_PREFIX)) null
    else prefs(context).getString(id, null)?.let { runCatching { RadioStation.fromJson(org.json.JSONObject(it)) }.getOrNull() }
}
