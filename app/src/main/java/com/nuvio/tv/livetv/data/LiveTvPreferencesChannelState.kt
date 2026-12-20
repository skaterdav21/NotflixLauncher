package com.nuvio.tv.livetv.data

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.nuvio.tv.livetv.model.ChannelPlacement
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import com.nuvio.tv.livetv.data.LiveTvPreferences.Keys
import com.nuvio.tv.livetv.data.LiveTvPreferences.Companion.PROFILE_SUFFIX

suspend fun LiveTvPreferences.setChannelHidden(key: String, hidden: Boolean) {
    store.edit { p ->
        val cur = p[my(Keys.hiddenChannels)] ?: emptySet()
        p[my(Keys.hiddenChannels)] = if (hidden) cur + key else cur - key
    }
}
/** Applies a batch of group show/hide changes at once (Manage visibility for groups). */
suspend fun LiveTvPreferences.updateHiddenGroups(show: Set<String>, hide: Set<String>) {
    store.edit { p ->
        val cur = p[my(Keys.hiddenGroups)] ?: emptySet()
        p[my(Keys.hiddenGroups)] = (cur - show) + hide
    }
}
/** Applies a batch of show/hide changes at once (Manage visibility). */
suspend fun LiveTvPreferences.updateHiddenChannels(show: Set<String>, hide: Set<String>) {
    store.edit { p ->
        val cur = p[my(Keys.hiddenChannels)] ?: emptySet()
        p[my(Keys.hiddenChannels)] = (cur - show) + hide
    }
}
suspend fun LiveTvPreferences.clearHiddenChannels() {
    store.edit { it[my(Keys.hiddenChannels)] = emptySet() }
}
/** Shows or hides playlist [playlistId] on profile [profileId] (profiles kept matched change together). */
suspend fun LiveTvPreferences.setPlaylistShownOn(playlistId: String, profileId: Int, shown: Boolean) {
    if (playlistId.isBlank()) return
    store.edit { p ->
        val key = my(Keys.hiddenPlaylists, profileId)
        val cur = profileView(p, profileId)[Keys.hiddenPlaylists] ?: emptySet()
        p[key] = if (shown) cur - playlistId else cur + playlistId
    }
}
suspend fun LiveTvPreferences.setGroupHidden(groupId: String, hidden: Boolean) {
    store.edit { p ->
        val cur = p[my(Keys.hiddenGroups)] ?: emptySet()
        p[my(Keys.hiddenGroups)] = if (hidden) cur + groupId else cur - groupId
    }
}
/** Stars a group (or takes the star off), for this profile. */
suspend fun LiveTvPreferences.setGroupFavorite(groupId: String, favorite: Boolean) {
    store.edit { p ->
        val cur = p[my(Keys.favoriteGroups)] ?: emptySet()
        p[my(Keys.favoriteGroups)] = if (favorite) cur + groupId else cur - groupId
    }
}
suspend fun LiveTvPreferences.clearHiddenGroups() {
    store.edit { it[my(Keys.hiddenGroups)] = emptySet() }
}
/**
 * Pick favorites (several at once): of [inList], exactly [chosen] are favorites afterwards.
 * One save; favorites outside [inList] keep their place, new ones go at the end in list order.
 */
suspend fun LiveTvPreferences.setFavoritesIn(inList: List<String>, chosen: Set<String>) {
    store.edit { p ->
        val cur = decodeStringList(p[my(Keys.favorites)])
        val inSet = inList.toHashSet()
        val kept = cur.filter { it !in inSet || it in chosen }
        val keptSet = kept.toHashSet()
        p[my(Keys.favorites)] = encodeStringList(kept + inList.filter { it in chosen && it !in keptSet }.distinct())
    }
}
/** Moves a favorite one spot. Returns 1 if it moved, 0 if already at that end, -1 if not in the list. */
suspend fun LiveTvPreferences.moveFavorite(key: String, delta: Int): Int {
    var result = -1
    store.edit { p ->
        val cur = decodeStringList(p[my(Keys.favorites)]).toMutableList()
        val idx = cur.indexOf(key)
        if (idx < 0) return@edit
        val target = (idx + delta).coerceIn(0, cur.lastIndex)
        if (target == idx) { result = 0; return@edit }
        cur.removeAt(idx)
        cur.add(target, key)
        p[my(Keys.favorites)] = encodeStringList(cur)
        result = 1
    }
    return result
}
/** Favorites (or one of your own groups) now keeps your hand-made order even with Name / Number sort. */
suspend fun LiveTvPreferences.markOwnOrder(listId: String) {
    store.edit { p ->
        val cur = p[my(Keys.ownOrderLists)] ?: emptySet()
        if (listId !in cur) p[my(Keys.ownOrderLists)] = cur + listId
    }
}
/** Picking a channel sort again: Favorites and your own groups follow it again. */
suspend fun LiveTvPreferences.clearOwnOrder() {
    store.edit { p -> if (!p[my(Keys.ownOrderLists)].isNullOrEmpty()) p[my(Keys.ownOrderLists)] = emptySet() }
}
suspend fun LiveTvPreferences.setRenamedChannelsChecked() {
    deviceStore.edit { it[Keys.renamedChannelsChecked] = true }
}
/**
 * Moves everything saved for each old key ([moves]: old → new) to the new key, in every
 * profile, in one save. Where the new key already has its own value, that one is kept.
 */
suspend fun LiveTvPreferences.moveChannelKeys(moves: Map<String, String>) {
    if (moves.isEmpty()) return
    // A copy's tag moves with its original: same spot, new original tag.
    fun m(k: String): String {
        val group = ChannelPlacement.groupOf(k)
        return if (group != null) moves[ChannelPlacement.baseKeyOf(k)]?.let { ChannelPlacement.keyFor(it, group) } ?: k
            else moves[k] ?: k
    }
    fun movedKey(k: String): Boolean = m(k) != k
    fun <V> moveMap(map: Map<String, V>): Map<String, V> {
        val out = LinkedHashMap<String, V>()
        map.forEach { (k, v) -> if (!movedKey(k)) out[k] = v }
        map.forEach { (k, v) -> if (movedKey(k)) { val nk = m(k); if (nk !in out) out[nk] = v } }
        return out
    }
    fun moveIn(p: MutablePreferences) {
        p.asMap().toList().forEach { (k, v) ->
            val base = k.name.replace(PROFILE_SUFFIX, "")
            if (v is Set<*>) {
                if (base != "hidden_channels") return@forEach
                val set = v.filterIsInstance<String>()
                if (set.none { movedKey(it) }) return@forEach
                p[stringSetPreferencesKey(k.name)] = set.mapTo(LinkedHashSet(), ::m)
                return@forEach
            }
            val raw = v as? String ?: return@forEach
            // Only saved again when one of the moved keys is really in it.
            val moved: String? = when (base) {
                in keyLists -> decodeStringList(raw).takeIf { l -> l.any { movedKey(it) } }
                    ?.let { l -> encodeStringList(l.map(::m).distinct()) }
                in keySingles -> raw.takeIf { movedKey(it) }?.let { m(it) }
                "custom_groups" -> decodeCustomGroups(raw).takeIf { l -> l.any { g -> g.channelKeys.any { movedKey(it) } } }
                    ?.let { l -> encodeCustomGroups(l.map { g -> g.copy(channelKeys = g.channelKeys.map(::m).distinct()) }) }
                in keyListMaps -> decodeListMap(raw).takeIf { mp -> mp.values.any { l -> l.any { movedKey(it) } } }
                    ?.let { mp -> encodeListMap(mp.mapValues { (_, l) -> l.map(::m).distinct() }) }
                "reminders" -> decodeReminders(raw).takeIf { l -> l.any { movedKey(it.channelKey) } }
                    ?.let { l -> encodeReminders(l.map { it.copy(channelKey = m(it.channelKey)) }) }
                in keyMaps -> decodeStringMap(raw).takeIf { mp -> mp.keys.any { movedKey(it) } }
                    ?.let { mp -> encodeStringMap(moveMap(mp)) }
                else -> null
            }
            if (moved != null) p[stringPreferencesKey(k.name)] = moved
        }
    }
    store.edit { moveIn(it) }
    deviceStore.edit { moveIn(it) }
}
/**
 * Copies made before they had tags of their own (saved as the original channel's tag)
 * are given their spot tags (see ChannelPlacement), in every profile: copies into
 * playlist groups, channels in groups of your own, and the saved order of a group a
 * copy sits in. A channel that was hidden stays hidden in every spot it was hidden
 * from (its new copy spots are hidden too, only for copies converted here, so nothing
 * reappears and a spot shown again by hand stays shown). Favorites, renames, numbers,
 * logos and guide choices stay on the original, which copies fall back to. Safe to run
 * again: spots already converted are left as they are. Returns how many spots changed.
 */
suspend fun LiveTvPreferences.convertCopiesToPlacements(channels: List<com.nuvio.tv.livetv.model.LiveChannel>): Int {
    val homeGroupOf = channels.associate { it.key to it.groupId }
    var changed = 0
    store.edit { p ->
        val byName = p.asMap().entries.associate { it.key.name to it.value }
        val suffixes = byName.keys.map { name -> PROFILE_SUFFIX.find(name)?.value ?: "" }.distinct()
        for (suffix in suffixes) {
            val copiesName = Keys.channelCopies.name + suffix
            val customName = Keys.customGroups.name + suffix
            val orderName = Keys.channelOrder.name + suffix
            val hiddenName = Keys.hiddenChannels.name + suffix
            val copies = decodeListMap(byName[copiesName] as? String)
            val custom = decodeCustomGroups(byName[customName] as? String)
            if (copies.isEmpty() && custom.isEmpty()) continue
            // Spots converted in this run: (group id, original tag).
            val convertedNow = HashSet<Pair<String, String>>()
            val newCopies = copies.mapValues { (groupId, keys) ->
                keys.map { k ->
                    if (ChannelPlacement.isPlacement(k)) k
                    else ChannelPlacement.keyFor(k, groupId).also { convertedNow += groupId to k; changed++ }
                }
            }
            val newCustom = custom.map { g ->
                g.copy(channelKeys = g.channelKeys.map { k ->
                    if (ChannelPlacement.isPlacement(k)) k
                    else ChannelPlacement.keyFor(k, g.id).also { convertedNow += g.id to k; changed++ }
                })
            }
            if (newCopies != copies) p[stringPreferencesKey(copiesName)] = encodeListMap(newCopies)
            if (newCustom != custom) p[stringPreferencesKey(customName)] = encodeCustomGroups(newCustom)
            // A hidden original hid its copies too: keep those spots hidden (converted ones only).
            val hidden = (byName[hiddenName] as? Set<*>)?.filterIsInstance<String>()?.toSet()
            if (!hidden.isNullOrEmpty() && convertedNow.isNotEmpty()) {
                val added = convertedNow.filter { it.second in hidden }
                    .map { ChannelPlacement.keyFor(it.second, it.first) }
                if (added.isNotEmpty()) p[stringSetPreferencesKey(hiddenName)] = hidden + added
            }
            // Saved group order: a copy's place in its group keeps its place under its new tag.
            val order = decodeListMap(byName[orderName] as? String)
            if (order.isNotEmpty()) {
                val newOrder = order.mapValues { (groupId, keys) ->
                    keys.map { k ->
                        if (ChannelPlacement.isPlacement(k)) k
                        else {
                            val spot = ChannelPlacement.keyFor(k, groupId)
                            if (spot in newCopies[groupId].orEmpty() && homeGroupOf[k] != groupId) spot else k
                        }
                    }
                }
                if (newOrder != order) p[stringPreferencesKey(orderName)] = encodeListMap(newOrder)
            }
        }
    }
    return changed
}
/** Takes one channel out of Recently Watched (and forgets the group it was opened from). */
suspend fun LiveTvPreferences.removeRecent(key: String) {
    store.edit { p ->
        p[my(Keys.recent)] = encodeStringList(decodeStringList(p[my(Keys.recent)]).filter { it != key })
        p[my(Keys.recentGroups)] = encodeStringMap(decodeStringMap(p[my(Keys.recentGroups)]).filterKeys { it != key })
    }
}
suspend fun LiveTvPreferences.setCollapsedPlaylists(ids: Set<String>) {
    store.edit { it[my(Keys.collapsedPlaylists)] = ids }
}

// ---------- Google Drive sync ----------
