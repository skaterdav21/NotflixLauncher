package com.nuvio.tv.radio

import android.content.Context
import com.nuvio.tv.music.MusicProfilePrefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** A list of stations you named yourself, next to Favorites ("Morning", "Dutch pop"). */
data class RadioCollection(val id: String, val name: String, val stations: List<RadioStation>)

/**
 * Your own radio collections, for each profile. Each shows as a row in the Radio tab and can be a
 * row on Home. Stations go in and out from the station's hold OK menu.
 */
object RadioCollections {
    private const val PREFS_NAME = "nuvio_radio_collections"
    private const val KEY_ALL = "all"

    private val _all = MutableStateFlow<List<RadioCollection>>(emptyList())
    val all: StateFlow<List<RadioCollection>> = _all.asStateFlow()

    private val prefs = MusicProfilePrefs(PREFS_NAME) { store -> _all.value = read(store.string(KEY_ALL)) }

    fun init(context: Context) = prefs.init(context)

    fun reload() = prefs.reload()

    fun removeProfile(context: Context, id: Int) = prefs.removeProfile(context, id)

    private fun read(saved: String?): List<RadioCollection> = runCatching {
        val array = JSONArray(saved ?: "[]")
        (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            RadioCollection(
                id = o.optString("id").ifBlank { return@mapNotNull null },
                name = o.optString("name"),
                stations = RadioStation.listFromJson(o.optJSONArray("stations")?.toString() ?: "[]")
            )
        }
    }.getOrDefault(emptyList())

    fun find(id: String): RadioCollection? = _all.value.firstOrNull { it.id == id }

    /** A new collection named [name], with [first] in it. */
    fun create(name: String, first: RadioStation?): RadioCollection {
        val made = RadioCollection(UUID.randomUUID().toString(), name.trim(), listOfNotNull(first))
        save(_all.value + made)
        return made
    }

    fun rename(id: String, name: String) = save(_all.value.map { if (it.id == id) it.copy(name = name.trim()) else it })

    fun delete(id: String) = save(_all.value.filterNot { it.id == id })

    /** Puts [station] in collection [id], or takes it out when it's there. */
    fun toggle(id: String, station: RadioStation) = save(_all.value.map { c ->
        if (c.id != id) c
        else if (c.stations.any { it.id == station.id }) c.copy(stations = c.stations.filterNot { it.id == station.id })
        else c.copy(stations = c.stations + station)
    })

    private fun save(list: List<RadioCollection>) {
        _all.value = list
        val array = JSONArray()
        list.forEach { c ->
            array.put(JSONObject().apply {
                put("id", c.id)
                put("name", c.name)
                put("stations", JSONArray().apply { c.stations.forEach { put(it.toJson()) } })
            })
        }
        prefs.put(KEY_ALL, array.toString())
    }
}
