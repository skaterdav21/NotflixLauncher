package com.nuvio.tv.livetv.data

import androidx.datastore.preferences.core.edit
import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.CustomGroup
import kotlinx.coroutines.flow.map
import com.nuvio.tv.livetv.data.LiveTvPreferences.Keys
import com.nuvio.tv.livetv.data.LiveTvPreferences.Companion.EPG_SEP
import com.nuvio.tv.R
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.model.GuideChannelFilters
import com.nuvio.tv.livetv.model.GuideListings
import kotlinx.coroutines.flow.onEach

suspend fun LiveTvPreferences.setChannelName(key: String, name: String?) {
    store.edit { p ->
        val m = decodeStringMap(p[Keys.channelNames]).toMutableMap()
        if (name.isNullOrBlank()) m.remove(key) else m[key] = name.trim()
        p[Keys.channelNames] = encodeStringMap(m)
    }
}
fun LiveTvPreferences.catchupLinkForms(): Map<String, String> =
    runCatching { catchupLinkPrefs.all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap() }.getOrDefault(emptyMap())
fun LiveTvPreferences.setCatchupLinkForm(playlistId: String, form: String) {
    runCatching { catchupLinkPrefs.edit().putString(playlistId, form).apply() }
}
/**
 * Forgets what was learned about HLS catch-up (the "HLS failed here" time and a remembered
 * plain HLS/TS link kind) for one playlist, or every playlist when [playlistId] is null.
 * Other link kinds (php, other clock…) are kept: they're about how the provider's links look.
 */
suspend fun LiveTvPreferences.forgetLearnedCatchupHls(playlistId: String? = null) {
    runCatching {
        val e = catchupLinkPrefs.edit()
        catchupLinkPrefs.all.forEach { (k, v) ->
            val form = v as? String ?: return@forEach
            if ((playlistId == null || k == playlistId) && (form.startsWith("hls") || form.startsWith("ts"))) e.remove(k)
        }
        e.apply()
    }
    updatePlaylists { l ->
        l.map { if ((playlistId == null || it.id == playlistId) && it.catchupNoHlsSince != 0L) it.copy(catchupNoHlsSince = 0L) else it }
    }
}
/** [forgetLearnedCatchupHls] for every playlist, once on this TV (after the update that changed how it's learned). */
suspend fun LiveTvPreferences.forgetLearnedCatchupHlsOnce() {
    val key = "catchup_hls_relearn_1"
    if (runCatching { oncePrefs.getBoolean(key, false) }.getOrDefault(true)) return
    forgetLearnedCatchupHls(null)
    runCatching { oncePrefs.edit().putBoolean(key, true).apply() }
}
suspend fun LiveTvPreferences.setChannelLogo(key: String, url: String?) {
    store.edit { p ->
        val m = decodeStringMap(p[Keys.channelLogos]).toMutableMap()
        if (url.isNullOrBlank()) m.remove(key) else m[key] = url.trim()
        p[Keys.channelLogos] = encodeStringMap(m)
    }
}
suspend fun LiveTvPreferences.setChannelNumber(key: String, number: Int?) {
    store.edit { p ->
        val m = decodeStringMap(p[Keys.channelNumbers]).toMutableMap()
        if (number == null) m.remove(key) else m[key] = number.toString()
        p[Keys.channelNumbers] = encodeStringMap(m)
    }
}

/** Several channel numbers in one write (a channel moved one place swaps numbers with the one it passes). */
internal suspend fun LiveTvPreferences.setChannelNumbers(numbers: Map<String, Int?>) {
    store.edit { p ->
        val m = decodeStringMap(p[Keys.channelNumbers]).toMutableMap()
        for ((key, n) in numbers) if (n == null) m.remove(key) else m[key] = n.toString()
        p[Keys.channelNumbers] = encodeStringMap(m)
    }
}
suspend fun LiveTvPreferences.setGroupName(groupId: String, name: String?) {
    if (groupId.startsWith(com.nuvio.tv.livetv.model.ChannelGroup.CUSTOM_PREFIX)) {
        updateCustomGroups { list -> list.map { if (it.id == groupId && !name.isNullOrBlank()) it.copy(name = name.trim()) else it } }
        return
    }
    store.edit { p ->
        val m = decodeStringMap(p[Keys.groupNames]).toMutableMap()
        if (name.isNullOrBlank()) m.remove(groupId) else m[groupId] = name.trim()
        p[Keys.groupNames] = encodeStringMap(m)
    }
}
/** Moves [groupId] within [currentOrder] (the order currently shown) and saves the result. */
suspend fun LiveTvPreferences.moveGroup(groupId: String, delta: Int, currentOrder: List<String>) {
    val order = currentOrder.toMutableList()
    val i = order.indexOf(groupId)
    if (i < 0) return
    order.removeAt(i)
    order.add((i + delta).coerceIn(0, order.size), groupId)
    store.edit { it[my(Keys.groupOrder)] = encodeStringList(order) }
}
suspend fun LiveTvPreferences.createCustomGroup(name: String): String {
    val id = com.nuvio.tv.livetv.model.ChannelGroup.CUSTOM_PREFIX + java.util.UUID.randomUUID().toString().take(8)
    updateCustomGroups { it + CustomGroup(id, name.trim().ifBlank { context.withAppLocale().getString(R.string.iptv_guide_my_group) }) }
    return id
}
suspend fun LiveTvPreferences.deleteCustomGroup(groupId: String) = updateCustomGroups { list -> list.filterNot { it.id == groupId } }
suspend fun LiveTvPreferences.addToCustomGroup(groupId: String, key: String) = updateCustomGroups { list ->
    // A channel in one of your own groups is a spot of its own, with its own tag.
    val spot = ChannelPlacement.keyFor(key, groupId)
    list.map { if (it.id == groupId && spot !in it.channelKeys) it.copy(channelKeys = it.channelKeys + spot) else it }
}
/** Adds all [keys] to one of your own groups in a single save (the ones already there are skipped). */
suspend fun LiveTvPreferences.addManyToCustomGroup(groupId: String, keys: List<String>) = updateCustomGroups { list ->
    val spots = keys.map { ChannelPlacement.keyFor(it, groupId) }
    list.map { g ->
        if (g.id != groupId) g
        else g.copy(channelKeys = g.channelKeys + spots.filter { it !in g.channelKeys }.distinct())
    }
}
/** Copies all [keys] into a playlist group in a single save (the ones already copied there are skipped). */
suspend fun LiveTvPreferences.copyChannels(groupId: String, keys: List<String>) {
    store.edit { p ->
        val m = decodeListMap(p[my(Keys.channelCopies)]).toMutableMap()
        val cur = m[groupId].orEmpty()
        // Each copy gets its own tag for its spot in this group (see ChannelPlacement).
        val add = keys.map { ChannelPlacement.keyFor(it, groupId) }.filter { it !in cur }.distinct()
        if (add.isNotEmpty()) m[groupId] = cur + add
        p[my(Keys.channelCopies)] = encodeListMap(m)
    }
}
suspend fun LiveTvPreferences.removeFromCustomGroup(groupId: String, key: String) = updateCustomGroups { list ->
    val spot = ChannelPlacement.keyFor(key, groupId)
    list.map { if (it.id == groupId) it.copy(channelKeys = it.channelKeys - spot - key) else it }
}
/** Moves a channel one spot in a custom group. Returns 1 if it moved, 0 if already at that end, -1 if not in the group. */
suspend fun LiveTvPreferences.moveInCustomGroup(groupId: String, key: String, delta: Int): Int {
    var result = -1
    updateCustomGroups { list ->
        list.map { g ->
            if (g.id != groupId) return@map g
            val keys = g.channelKeys.toMutableList()
            val spot = ChannelPlacement.keyFor(key, groupId)
            val i = keys.indexOf(spot).takeIf { it >= 0 } ?: keys.indexOf(key)
            if (i < 0) return@map g
            val target = (i + delta).coerceIn(0, keys.lastIndex)
            if (target == i) { result = 0; return@map g }
            val moved = keys.removeAt(i)
            keys.add(target, moved)
            result = 1
            g.copy(channelKeys = keys)
        }
    }
    return result
}
suspend fun LiveTvPreferences.setEpgOverride(key: String, assignment: com.nuvio.tv.livetv.model.EpgAssignment?) {
    store.edit { p ->
        val m = decodeStringMap(p[Keys.epgOverrides]).toMutableMap()
        if (assignment == null) m.remove(key) else m[key] = assignment.sourceId + EPG_SEP + assignment.xmltvId
        p[Keys.epgOverrides] = encodeStringMap(m)
    }
}
