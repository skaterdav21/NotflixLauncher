package com.nuvio.tv.livetv.data

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.CustomGroup
import com.nuvio.tv.livetv.model.Reminder
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import com.nuvio.tv.livetv.data.LiveTvPreferences.Keys
import com.nuvio.tv.livetv.data.LiveTvPreferences.Companion.PLAYLIST_ID
import com.nuvio.tv.livetv.data.LiveTvPreferences.Companion.PROFILE_SUFFIX

suspend fun LiveTvPreferences.editHomeRows(transform: (String?) -> String) {
    store.edit { p ->
        val id = currentProfile
        p[my(Keys.homeRows, id)] = transform(profileView(p, id)[Keys.homeRows])
    }
}
suspend fun LiveTvPreferences.setPictureShape(key: String, shape: com.nuvio.tv.livetv.player.PictureShape) {
    // A stream choice, shared by every spot the channel appears in: kept on the original.
    val base = ChannelPlacement.baseKeyOf(key)
    store.edit { p ->
        val m = decodeStringMap(p[Keys.pictureShapes]).toMutableMap()
        if (shape == com.nuvio.tv.livetv.player.PictureShape.AUTO) m.remove(base) else m[base] = shape.name
        p[Keys.pictureShapes] = encodeStringMap(m)
    }
}
suspend fun LiveTvPreferences.clearEpgOverrides() {
    store.edit { it[Keys.epgOverrides] = encodeStringMap(emptyMap()) }
}

// ---------- parental controls, reminders, quality, On Demand ----------
suspend fun LiveTvPreferences.setGroupLocked(groupId: String, locked: Boolean) {
    store.edit { p ->
        val cur = p[Keys.lockedGroups] ?: emptySet()
        p[Keys.lockedGroups] = if (locked) cur + groupId else cur - groupId
    }
}
suspend fun LiveTvPreferences.addReminder(r: Reminder) {
    // A reminder is about the show on the stream, whichever spot it was set from.
    val base = r.copy(channelKey = ChannelPlacement.baseKeyOf(r.channelKey))
    store.edit { p ->
        val cur = decodeReminders(p[my(Keys.reminders)]).filterNot { it.channelKey == base.channelKey && it.startMs == base.startMs }
        p[my(Keys.reminders)] = encodeReminders((cur + base).sortedBy { it.startMs })
    }
}
suspend fun LiveTvPreferences.removeReminder(channelKey: String, startMs: Long) {
    val base = ChannelPlacement.baseKeyOf(channelKey)
    store.edit { p ->
        p[my(Keys.reminders)] = encodeReminders(
            decodeReminders(p[my(Keys.reminders)]).filterNot { it.channelKey == base && it.startMs == startMs }
        )
    }
}
/** Drops reminders for shows that started more than [graceMs] ago. */
suspend fun LiveTvPreferences.pruneReminders(now: Long, graceMs: Long = 30 * 60_000L) {
    store.edit { p ->
        val cur = decodeReminders(p[my(Keys.reminders)])
        val kept = cur.filter { it.startMs + graceMs > now }
        if (kept.size != cur.size) p[my(Keys.reminders)] = encodeReminders(kept)
    }
}
/** The audio track picked on a channel, used every time it plays (null forgets it). */
suspend fun LiveTvPreferences.setChannelAudio(key: String, audio: String?) {
    // A stream choice, shared by every spot the channel appears in: kept on the original.
    val base = ChannelPlacement.baseKeyOf(key)
    store.edit { p ->
        val m = decodeStringMap(p[Keys.channelAudio]).toMutableMap()
        if (audio == null) m.remove(base) else m[base] = audio
        p[Keys.channelAudio] = encodeStringMap(m)
    }
}
/** The caption choice made on a channel, used every time it plays (null forgets it). */
suspend fun LiveTvPreferences.setChannelCaptions(key: String, captions: String?) {
    val base = ChannelPlacement.baseKeyOf(key)
    store.edit { p ->
        val m = decodeStringMap(p[Keys.channelCaptions]).toMutableMap()
        if (captions == null) m.remove(base) else m[base] = captions
        p[Keys.channelCaptions] = encodeStringMap(m)
    }
}
suspend fun LiveTvPreferences.setChannelQuality(key: String, quality: String) {
    // A stream choice, shared by every spot the channel appears in: kept on the original.
    val base = ChannelPlacement.baseKeyOf(key)
    // Older versions kept these in the main settings: move them over once.
    val legacy = store.data.first()[Keys.channelQuality]
    if (legacy != null) store.edit { it.remove(Keys.channelQuality) }
    deviceStore.edit { p ->
        val m = decodeStringMap(p[Keys.channelQuality] ?: legacy).toMutableMap()
        if (m[base] == quality && p[Keys.channelQuality] != null) return@edit
        m[base] = quality
        p[Keys.channelQuality] = encodeStringMap(m)
    }
}
/** On Demand: one category's sort (null = back to the default sort). */
suspend fun LiveTvPreferences.setVodSort(uid: String, sort: String?) {
    store.edit { p ->
        val m = decodeStringMap(profileView(p, currentProfile)[Keys.vodSorts]).toMutableMap()
        if (sort == null) m.remove(uid) else m[uid] = sort
        p[my(Keys.vodSorts)] = encodeStringMap(m)
    }
}
/** On Demand: show only this playlist there (null = every playlist). */
suspend fun LiveTvPreferences.setVodPlaylist(playlistId: String?) {
    store.edit { p -> if (playlistId.isNullOrBlank()) p.remove(my(Keys.vodPlaylist)) else p[my(Keys.vodPlaylist)] = playlistId }
}
/** Home's "Remove from Home" on an On Demand card: the title stops showing on Home (it stays in On Demand). */
suspend fun LiveTvPreferences.hideVodOnHome(uid: String) {
    store.edit { p -> p[my(Keys.vodHiddenHome)] = (p[my(Keys.vodHiddenHome)] ?: emptySet()) + uid }
}
/** On Demand Tidy View: what this profile has switched off or hidden (see [Keys.vodTidyHidden]). */
suspend fun LiveTvPreferences.setVodTidyHidden(hidden: Set<String>) {
    store.edit { p -> if (hidden.isEmpty()) p.remove(my(Keys.vodTidyHidden)) else p[my(Keys.vodTidyHidden)] = hidden }
}
/** On Demand: Tidy View on or off for this profile. */
suspend fun LiveTvPreferences.setVodTidy(on: Boolean) {
    store.edit { p -> if (on) p[my(Keys.vodTidy)] = "1" else p.remove(my(Keys.vodTidy)) }
}
/** On Demand: every category's sort at once (Manage VOD Groups → Done). */
suspend fun LiveTvPreferences.setVodSorts(sorts: Map<String, String>) {
    store.edit { p -> p[my(Keys.vodSorts)] = encodeStringMap(sorts) }
}
suspend fun LiveTvPreferences.updateVodHiddenCategories(show: Set<String>, hide: Set<String>) {
    store.edit { p ->
        val cur = p[my(Keys.vodHiddenCategories)] ?: emptySet()
        p[my(Keys.vodHiddenCategories)] = (cur - show) + hide
    }
}
suspend fun LiveTvPreferences.setPlaylistAccount(playlistId: String, a: com.nuvio.tv.livetv.model.PlaylistAccount?) {
    deviceStore.edit { p ->
        val o = runCatching { JSONObject(p[Keys.playlistAccounts] ?: "{}") }.getOrDefault(JSONObject())
        if (a == null) o.remove(playlistId)
        else o.put(playlistId, JSONObject().put("exp", a.expiresAtMs).put("status", a.status)
            .put("max", a.maxConnections).put("active", a.activeConnections).put("checked", a.checkedAtMs))
        p[Keys.playlistAccounts] = o.toString()
    }
}
/** When each provider's On Demand catalog was last imported (per TV, not synced). */
suspend fun LiveTvPreferences.onDemandImportTimes(): Map<String, Long> =
    decodeStringMap(deviceStore.data.first()[Keys.onDemandImports] ?: store.data.first()[Keys.onDemandImports])
        .mapValues { it.value.toLongOrNull() ?: 0L }
suspend fun LiveTvPreferences.setOnDemandImportTime(playlistId: String, time: Long) {
    val legacy = store.data.first()[Keys.onDemandImports]
    if (legacy != null) store.edit { it.remove(Keys.onDemandImports) }
    deviceStore.edit { p ->
        val m = decodeStringMap(p[Keys.onDemandImports] ?: legacy).toMutableMap()
        m[playlistId] = time.toString()
        p[Keys.onDemandImports] = encodeStringMap(m)
    }
}
suspend fun LiveTvPreferences.clearVodHiddenCategories() {
    store.edit { it[my(Keys.vodHiddenCategories)] = emptySet() }
}
internal fun LiveTvPreferences.decodeReminders(raw: String?): List<Reminder> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        val arr = JSONArray(raw)
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Reminder(o.optString("k"), o.optString("c"), o.optString("t"), o.optLong("s"))
        }
    }.getOrDefault(emptyList())
}
internal fun LiveTvPreferences.encodeReminders(list: List<Reminder>): String {
    val arr = JSONArray()
    list.forEach { arr.put(JSONObject().put("k", it.channelKey).put("c", it.channelName).put("t", it.title).put("s", it.startMs)) }
    return arr.toString()
}
/**
 * Takes out everything kept for channels and groups of playlists that no longer exist: hidden
 * groups and channels, favorites, recents, custom groups' channels, channel copies and orders,
 * group order, reminders, renames and per-channel choices, for every profile. Deleting a
 * playlist used to leave all of it behind (hundreds of hidden groups still listed in
 * Settings, custom groups counting channels that were gone).
 *
 * Only what clearly belongs to a deleted playlist goes: channel keys start with the
 * playlist's id ("<id>|…") and its group ids with "<id>::" when there is more than one
 * playlist. Group names without a playlist id (a single playlist's) can't be told apart and
 * are left alone. Returns how many entries were taken out.
 */
suspend fun LiveTvPreferences.forgetDeletedPlaylists(existingIds: Set<String>): Int {
    var removed = 0
    fun deadOwner(owner: String) = owner.isNotEmpty() && owner !in existingIds && PLAYLIST_ID.matches(owner)
    fun deadChannel(key: String) = deadOwner(key.substringBefore('|', ""))
    fun deadGroup(id: String) = deadOwner(id.substringBefore("::", ""))
    fun <T> keep(list: List<T>, dead: (T) -> Boolean): List<T> = list.filterNot(dead).also { removed += list.size - it.size }
    store.edit { p ->
        for ((key, value) in p.asMap().toList()) {
            val name = key.name
            val base = name.replace(PROFILE_SUFFIX, "")
            if (value is Set<*>) {
                val dead: ((String) -> Boolean) = when (base) {
                    "hidden_channels" -> ::deadChannel
                    "hidden_groups", "locked_groups", "favorite_groups" -> ::deadGroup
                    "collapsed_playlists", "hidden_playlists" -> ::deadOwner
                    else -> continue
                }
                val set = value.filterIsInstance<String>()
                val kept = keep(set, dead)
                if (kept.size != set.size) p[stringSetPreferencesKey(name)] = kept.toSet()
                continue
            }
            val raw = value as? String ?: continue
            val strKey = stringPreferencesKey(name)
            when (base) {
                "favorites", "recent" -> {
                    val list = decodeStringList(raw)
                    val kept = keep(list, ::deadChannel)
                    if (kept.size != list.size) p[strKey] = encodeStringList(kept)
                }
                "group_order" -> {
                    val list = decodeStringList(raw)
                    val kept = keep(list, ::deadGroup)
                    if (kept.size != list.size) p[strKey] = encodeStringList(kept)
                }
                "last_channel", "previous_channel" -> if (deadChannel(raw)) { p.remove(strKey); removed++ }
                "last_group" -> if (deadGroup(raw)) { p.remove(strKey); removed++ }
                "custom_groups" -> {
                    val groups = decodeCustomGroups(raw)
                    val before = removed
                    val kept = groups.map { g -> g.copy(channelKeys = keep(g.channelKeys, ::deadChannel)) }
                    if (removed != before) p[strKey] = encodeCustomGroups(kept)
                }
                "channel_order", "channel_copies" -> {
                    val map = decodeListMap(raw)
                    val before = removed
                    val kept = LinkedHashMap<String, List<String>>()
                    map.forEach { (groupId, keys) ->
                        if (deadGroup(groupId)) removed++ else kept[groupId] = keep(keys, ::deadChannel)
                    }
                    if (removed != before) p[strKey] = encodeListMap(kept)
                }
                "recent_groups" -> {
                    val map = decodeStringMap(raw)
                    val kept = map.filterNot { (k, v) -> deadChannel(k) || deadGroup(v) }
                    if (kept.size != map.size) { removed += map.size - kept.size; p[strKey] = encodeStringMap(kept) }
                }
                "group_names" -> {
                    val map = decodeStringMap(raw)
                    val kept = map.filterKeys { !deadGroup(it) }
                    if (kept.size != map.size) { removed += map.size - kept.size; p[strKey] = encodeStringMap(kept) }
                }
                "channel_names", "channel_logos", "channel_numbers", "epg_overrides", "picture_shapes",
                "channel_quality", "channel_audio", "channel_captions" -> {
                    val map = decodeStringMap(raw)
                    val kept = map.filterKeys { !deadChannel(it) }
                    if (kept.size != map.size) { removed += map.size - kept.size; p[strKey] = encodeStringMap(kept) }
                }
                "reminders" -> {
                    val list = decodeReminders(raw)
                    val kept = keep(list) { deadChannel(it.channelKey) }
                    if (kept.size != list.size) p[strKey] = encodeReminders(kept)
                }
            }
        }
    }
    return removed
}
/** Saves the order of a playlist group or All channels (Reorder channels). */
suspend fun LiveTvPreferences.setChannelOrder(groupId: String, keys: List<String>) {
    store.edit { p ->
        val m = decodeListMap(p[my(Keys.channelOrder)]).toMutableMap()
        m[groupId] = keys
        p[my(Keys.channelOrder)] = encodeListMap(m)
    }
}
suspend fun LiveTvPreferences.setFavoritesOrder(keys: List<String>) {
    store.edit { p ->
        val cur = decodeStringList(p[my(Keys.favorites)])
        // Keep any favorites that weren't in the list (e.g. hidden ones) at the end.
        p[my(Keys.favorites)] = encodeStringList(keys.filter { it in cur } + cur.filter { it !in keys })
    }
}
suspend fun LiveTvPreferences.setCustomGroupOrder(groupId: String, keys: List<String>) = updateCustomGroups { list ->
    list.map { g ->
        if (g.id != groupId) g
        else g.copy(channelKeys = keys.filter { it in g.channelKeys } + g.channelKeys.filter { it !in keys })
    }
}
/** Copies a channel into another playlist group (it stays in its own group too). */
suspend fun LiveTvPreferences.copyChannel(groupId: String, key: String) {
    store.edit { p ->
        val m = decodeListMap(p[my(Keys.channelCopies)]).toMutableMap()
        val cur = m[groupId].orEmpty()
        // The copy gets its own tag for its spot in this group (see ChannelPlacement).
        val spot = ChannelPlacement.keyFor(key, groupId)
        if (spot !in cur) m[groupId] = cur + spot
        p[my(Keys.channelCopies)] = encodeListMap(m)
    }
}
suspend fun LiveTvPreferences.removeChannelCopy(groupId: String, key: String) {
    store.edit { p ->
        val m = decodeListMap(p[my(Keys.channelCopies)]).toMutableMap()
        val spot = ChannelPlacement.keyFor(key, groupId)
        m[groupId] = m[groupId].orEmpty() - spot - key
        if (m[groupId].isNullOrEmpty()) m.remove(groupId)
        p[my(Keys.channelCopies)] = encodeListMap(m)
    }
}
suspend fun LiveTvPreferences.resetChannelOrder() {
    store.edit { it[my(Keys.channelOrder)] = encodeListMap(emptyMap()) }
}
suspend fun LiveTvPreferences.clearChannelCopies() {
    store.edit { it[my(Keys.channelCopies)] = encodeListMap(emptyMap()) }
}
suspend fun LiveTvPreferences.resetChannelEdits() {
    store.edit {
        it[Keys.channelNames] = encodeStringMap(emptyMap())
        it[Keys.channelNumbers] = encodeStringMap(emptyMap())
    }
}
suspend fun LiveTvPreferences.resetGroupEdits() {
    store.edit {
        it[Keys.groupNames] = encodeStringMap(emptyMap())
        it[my(Keys.groupOrder)] = encodeStringList(emptyList())
    }
}
internal suspend fun LiveTvPreferences.updateCustomGroups(transform: (List<CustomGroup>) -> List<CustomGroup>) {
    store.edit { p -> p[my(Keys.customGroups)] = encodeCustomGroups(transform(decodeCustomGroups(p[my(Keys.customGroups)]))) }
}

// ---------- per-channel state ----------
