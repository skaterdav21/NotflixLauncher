package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.ChannelSort
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.LiveUserState
import android.content.Context
import androidx.annotation.StringRes
import com.nuvio.tv.R
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.livetv.data.archiveCovers
import com.nuvio.tv.livetv.model.GuideListings
import androidx.collection.MutableScatterSet
import com.nuvio.tv.livetv.data.BackgroundWork
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.buffer

/** The parts of the saved user state that [buildUi] reads; keep in step with it. */
internal fun sameForLiveTvLists(a: LiveUserState, b: LiveUserState): Boolean =
    a.favorites == b.favorites && a.recent == b.recent &&
        a.hiddenChannels == b.hiddenChannels && a.hiddenGroups == b.hiddenGroups &&
        a.hiddenPlaylists == b.hiddenPlaylists &&
        a.lockedGroups == b.lockedGroups && a.customGroups == b.customGroups &&
        a.channelOrder == b.channelOrder && a.groupOrder == b.groupOrder &&
        a.channelCopies == b.channelCopies && a.favoriteGroups == b.favoriteGroups &&
        a.ownOrderLists == b.ownOrderLists &&
        // A copy spot's own rename/number/logo changes only its row (the original's list is unchanged).
        a.channelNames == b.channelNames && a.channelNumbers == b.channelNumbers && a.channelLogos == b.channelLogos

/** The guide's groups and the channels of [groupIdRaw], from your saved choices (also used by Home's row). */
internal fun buildUi(
    channels: List<LiveChannel>,
    user: LiveUserState,
    s: LiveTvSettings,
    groupIdRaw: String?,
    query: String,
    hasSrc: Boolean,
    /**
     * Home row: the asked-for group or nothing. Favorites / Recently watched work even when
     * hidden from the guide's group list, and a group that's gone shows no channels instead
     * of falling back to All channels (thousands of cards on the home screen).
     */
    exactGroup: Boolean = false,
    stations: GuideStations? = null,
    /** For the special groups' names in the app's language; null keeps the English names. */
    context: Context? = null
): LiveTvUiState = prepareGuideLists(channels, user, s, stations, context).select(groupIdRaw, query, hasSrc, exactGroup, emptySet())

/** How far ahead the guide's search looks for shows with the searched name. */
internal const val GUIDE_SEARCH_SHOWS_AHEAD_MS = 24L * 60 * 60 * 1000

internal fun interface GuideLists {
    /** [showKeys]: channels kept in search results because a show on them matches the search. */
    fun select(groupId: String?, query: String, hasSources: Boolean, exactGroup: Boolean, showKeys: Set<String>): LiveTvUiState
}

/** Prepare the lineup once while the user's group or search selection moves over it. */
internal fun prepareGuideLists(
    channels: List<LiveChannel>,
    user: LiveUserState,
    s: LiveTvSettings,
    stations: GuideStations? = null,
    /** For the special groups' names in the app's language; null keeps the English names. */
    context: Context? = null,
    placementSources: List<LiveChannel> = channels,
    placementCoverage: Map<String, Boolean> = emptyMap(),
): GuideLists {
    val visibility = liveTvChannelVisibility(channels, user, s)
    val notHidden = visibility.notHidden
    val shown = visibility.shown
    val lockedIds = visibility.lockedIds
    val visible = visibility.visible
    val favoriteAndRecent = (user.favorites + user.recent).toHashSet()
    val byKey = HashMap<String, LiveChannel>()
    if (favoriteAndRecent.isNotEmpty()) {
        for (channel in visible) if (channel.key in favoriteAndRecent) byKey[channel.key] = channel
    }
    // Every channel from a playlist this profile shows, for building copy spots: a spot can
    // show even when the channel's own group (or its home spot) is hidden.
    // Index only the keys these lists can refer to, including channels in hidden groups.
    val pool by lazy(LazyThreadSafetyMode.NONE) {
        val referenced = user.favorites.mapTo(HashSet(), ChannelPlacement::baseKeyOf)
        user.customGroups.forEach { group -> group.channelKeys.mapTo(referenced, ChannelPlacement::baseKeyOf) }
        user.channelCopies.values.forEach { copies -> copies.mapTo(referenced, ChannelPlacement::baseKeyOf) }
        val found = HashMap<String, LiveChannel>()
        if (referenced.isNotEmpty()) {
            for (channel in channels) {
                if (channel.key in referenced && !user.hidesPlaylistOf(channel)) found[channel.key] = channel
            }
        }
        found
    }
    // A copy with its own guide can pass the filter even when its base feed has no listings.
    val placementPool by lazy(LazyThreadSafetyMode.NONE) {
        val eligible = placementCoverage.asSequence().filter { it.value }.map { ChannelPlacement.baseKeyOf(it.key) }.toHashSet()
        if (eligible.isEmpty()) emptyMap()
        else placementSources.asSequence().filter { channel ->
            channel.key in eligible && !user.hidesPlaylistOf(channel) &&
                !com.nuvio.tv.livetv.parental.ParentalControls.isLocked(channel.groupId, channel.group, s, user.lockedGroups)
        }.associateBy { it.key }
    }
    fun placementBase(key: String): LiveChannel? {
        val base = ChannelPlacement.baseKeyOf(key)
        return when (placementCoverage[key]) {
            true -> pool[base] ?: placementPool[base]
            false -> null
            null -> pool[base]
        }
    }
    // A favorite stays in Favorites when its group is hidden (hiding a group only hides the
    // group, like your own groups). Hidden channels and parental-locked groups still keep it out.
    val favorites = user.favorites.mapNotNull { k ->
        if (k in user.hiddenChannels) return@mapNotNull null
        if (ChannelPlacement.isPlacement(k)) {
            val base = placementBase(k) ?: return@mapNotNull null
            val g = ChannelPlacement.groupOf(k)
            if (g in lockedIds || base.groupId in lockedIds || base.key in user.hiddenChannels) null
            else com.nuvio.tv.livetv.model.placedChannel(base, k, user)
        } else byKey[k] ?: pool[k]?.takeIf { it.groupId !in lockedIds }
    }
    val recent = user.recent.mapNotNull { byKey[it] }

    fun sorted(list: List<LiveChannel>): List<LiveChannel> = sortLiveTvChannels(list, s.channelSort)
    // Needed for search/zapping in every result. All channels can share it; favorites/custom
    // lists keep their own stable tie ordering. PLAYLIST still returns visible directly.
    val sortedVisible = sorted(visible)

    /**
     * With Playlist order, your order from "Reorder channels" wins. A channel you haven't placed
     * (one that was hidden when you reordered, or a new one) goes right after the channel above
     * it in the normal order, not at the bottom of the group. Name (A–Z) and Channel number sort
     * every group, reordered ones included (the saved order comes back with Playlist order).
     */
    fun ordered(groupId: String, list: List<LiveChannel>): List<LiveChannel> {
        val order = user.channelOrder[groupId]?.takeIf { s.channelSort == ChannelSort.PLAYLIST }
            ?: return if (list === visible) sortedVisible else sorted(list)
        val byKeyHere = list.associateBy { it.key }
        val placed = order.mapNotNull { byKeyHere[it] }.distinctBy { it.key }
        val placedKeys = placed.mapTo(HashSet()) { it.key }
        if (placedKeys.size == list.size) return placed
        // Each unplaced channel waits behind the nearest placed channel above it.
        val behind = HashMap<String?, MutableList<LiveChannel>>()
        var above: String? = null
        for (c in if (list === visible) sortedVisible else sorted(list)) {
            if (c.key in placedKeys) above = c.key else behind.getOrPut(above) { ArrayList() } += c
        }
        val out = ArrayList<LiveChannel>(list.size)
        behind[null]?.let { out += it }
        for (p in placed) {
            out += p
            behind[p.key]?.let { out += it }
        }
        return out
    }

    /** A playlist group's own channels plus channels copied into it (each copy its own spot). */
    fun groupChannels(groupId: String): List<LiveChannel> {
        val own = visible.filter { it.groupId == groupId }
        val ownKeys = own.mapTo(HashSet()) { it.key }
        val copies = user.channelCopies[groupId].orEmpty().mapNotNull { spot ->
            if (spot in user.hiddenChannels) return@mapNotNull null
            val base = placementBase(spot) ?: return@mapNotNull null
            // A locked (parental) or hidden home group still keeps its channels out, copy spots
            // included, as before: hiding a group hides that group's channels everywhere.
            if (base.key in ownKeys || base.groupId in lockedIds || base.groupId in user.hiddenGroups) null else com.nuvio.tv.livetv.model.placedChannel(base, spot, user)
        }
        return own + copies
    }

    fun countRows(list: List<LiveChannel>): Int {
        if (stations == null || list.size < 2) return list.size
        val keys = MutableScatterSet<String>(list.size)
        for (channel in list) keys.add(stations.station(channel.key))
        return keys.size
    }
    // The special groups' names, in the app's language when a context was given.
    val localized = context?.withAppLocale()
    fun groupTitle(resId: Int, fallback: String): String = localized?.getString(resId) ?: fallback
    val groups = mutableListOf<ChannelGroup>()
    groups += ChannelGroup(ChannelGroup.SEARCH, com.nuvio.tv.livetv.model.SpecialGroupTitles.search(), 0, special = true)
    if (s.showFavoritesGroup) groups += ChannelGroup(ChannelGroup.FAVORITES, com.nuvio.tv.livetv.model.SpecialGroupTitles.favorites(), countRows(favorites), special = true)
    if (s.showRecentGroup) groups += ChannelGroup(ChannelGroup.RECENT, com.nuvio.tv.livetv.model.SpecialGroupTitles.recent(), countRows(recent), special = true)
    if (s.showAllChannelsGroup) groups += ChannelGroup(ChannelGroup.ALL, com.nuvio.tv.livetv.model.SpecialGroupTitles.all(), countRows(visible), special = true)

    // Your own groups first, then the playlist's groups, then the saved order on top.
    val regular = mutableListOf<ChannelGroup>()
    val custom = user.customGroups
        .filter { it.id !in user.hiddenGroups }
        .map { g -> ChannelGroup(g.id, g.name, if (stations == null) g.channelKeys.count { spot -> placementBase(spot)?.let { it.groupId !in lockedIds } == true && spot !in user.hiddenChannels } else countRows(g.channelKeys.mapNotNull { spot -> placementBase(spot)?.takeIf { it.groupId !in lockedIds }?.let { com.nuvio.tv.livetv.model.placedChannel(it, spot, user) } }.filter { it.key !in user.hiddenChannels }), locked = g.id in lockedIds) }
    regular += custom
    class PlaylistGroup(val title: String, val sourceId: String, var count: Int = 0)

    val playlistGroups = LinkedHashMap<String, PlaylistGroup>()
    val playlistIndex = HashMap<String, Int>()
    val groupStations = if (stations != null) HashMap<String, MutableScatterSet<String>>() else null
    shown.forEach { c ->
        playlistIndex.getOrPut(c.sourceId) { playlistIndex.size }
        if (stations != null && !groupStations!!.getOrPut(c.groupId) { MutableScatterSet() }.add(stations.station(c.key))) return@forEach
        playlistGroups.getOrPut(c.groupId) { PlaylistGroup(c.group, c.sourceId) }.count++
    }
    // Each playlist's groups in the provider's own order where it gave one (Xtream logins),
    // not the order their channels happen to come in. Groups it didn't name follow.
    val providerRanks = com.nuvio.tv.livetv.model.PlaylistGroupOrder.ranks
    val playlistGroupList = if (providerRanks.isEmpty()) playlistGroups.entries.toList()
    else playlistGroups.entries.sortedWith(
        compareBy({ playlistIndex[it.value.sourceId] ?: Int.MAX_VALUE }, { providerRanks[it.key] ?: Int.MAX_VALUE })
    )
    playlistGroupList.forEach { (id, group) ->
        val copied = user.channelCopies[id].orEmpty().count { spot ->
            val base = placementBase(spot)
            base != null && base.groupId != id && base.groupId !in lockedIds && base.groupId !in user.hiddenGroups && spot !in user.hiddenChannels &&
                (stations == null || groupStations!!.getValue(id).add(stations.station(base.key)))
        }
        regular += ChannelGroup(id, group.title, group.count + copied, sourceId = group.sourceId, locked = id in lockedIds)
    }
    val orderIndex = user.groupOrder.withIndex().associate { (i, id) -> id to i }
    // Playlists in their own order (your own groups first), for keeping each playlist's
    // groups together when sorting by name.
    val orderedRegular = when (s.groupSort) {
        // As the playlist lists them (your own groups first).
        "playlist" -> regular
        // A–Z, kept per playlist when playlist headings are on.
        "name" -> regular.sortedWith(
            compareBy<ChannelGroup>(
                { g -> if (g.sourceId == null) -1 else if (s.groupPlaylistHeadings) playlistIndex[g.sourceId] ?: Int.MAX_VALUE else 0 },
                { g -> g.title.lowercase() }
            )
        )
        // More automatic orders (Category options > Sort categories): Z–A, by size, by country, by type.
        "name_desc", "size", "size_asc", "region", "type" -> com.nuvio.tv.livetv.model.GroupSorting.sort(
            s.groupSort, regular,
            lead = { g -> if (g.sourceId == null) -1 else if (s.groupPlaylistHeadings) playlistIndex[g.sourceId] ?: Int.MAX_VALUE else 0 },
            regionOf = { t -> com.nuvio.tv.livetv.mui.MuiFlags.detect(t) },
        ) ?: regular
        // Your order (Reorder groups). A group you haven't placed yet (e.g. one just added in
        // the playlist) goes right after the group above it in the playlist.
        else -> if (orderIndex.isEmpty()) regular else {
            val result = regular.filter { it.id in orderIndex }.sortedBy { orderIndex[it.id] }.toMutableList()
            regular.forEachIndexed { i, g ->
                if (g.id !in orderIndex) {
                    val above = if (i > 0) result.indexOfFirst { it.id == regular[i - 1].id } else -1
                    result.add(above + 1, g)
                }
            }
            result
        }
    }
    // Favorite groups (starred from the group menu) go first, in the order above.
    val pinned = if (user.favoriteGroups.isEmpty()) orderedRegular else {
        val (fav, rest) = orderedRegular.partition { it.id in user.favoriteGroups }
        fav.map { it.copy(favorite = true) } + rest
    }
    groups += pinned

    val defaultGroupId = when {
        s.showAllChannelsGroup -> ChannelGroup.ALL
        pinned.isNotEmpty() -> pinned.first().id
        s.showFavoritesGroup -> ChannelGroup.FAVORITES
        else -> ChannelGroup.ALL
    }
    val allRows by lazy(LazyThreadSafetyMode.NONE) { stations?.rows(sortedVisible) }
    val orderableGroupIds = pinned.map { it.id }
    return GuideLists { groupIdRaw, query, hasSrc, exactGroup, showKeys ->
        val groupId = when {
            exactGroup -> groupIdRaw ?: ""
            // The shared session can outlive the guide's search text on a trip through Home.
            groupIdRaw == ChannelGroup.SEARCH && query.isBlank() -> defaultGroupId
            else -> groupIdRaw?.takeIf { id -> groups.any { it.id == id } } ?: defaultGroupId
        }
    val rawList = when {
        groupId == ChannelGroup.ALL && s.showAllChannelsGroup -> ordered(ChannelGroup.ALL, visible)
        // Favorites follow Name / Number sort, until you move a channel in them by hand:
        // from then on they keep your order (picking a sort again in Settings undoes that).
        groupId == ChannelGroup.FAVORITES -> if (groupId in user.ownOrderLists) favorites else sorted(favorites)
        groupId == ChannelGroup.RECENT -> recent
        groupId == ChannelGroup.SEARCH -> {
            val q = query.trim()
                if (q.isEmpty()) emptyList() else {
                    // Channels whose name or number matches first, then channels showing a matching show.
                    val byName = visible.filter { it.name.contains(q, ignoreCase = true) || it.number.toString() == q }
                    val named = byName.mapTo(HashSet()) { it.key }
                    sorted(byName) + sorted(visible.filter { it.key !in named && it.key in showKeys })
                }
        }
        groupId in lockedIds -> emptyList()
        groupId.startsWith(ChannelGroup.CUSTOM_PREFIX) ->
            // Your own groups work like Favorites: sorted, or your order once you've moved one.
            (user.customGroups.firstOrNull { it.id == groupId }?.channelKeys
                    ?.mapNotNull { spot -> placementBase(spot)?.takeIf { it.groupId !in lockedIds }?.let { com.nuvio.tv.livetv.model.placedChannel(it, spot, user) } }
                ?.filter { it.key !in user.hiddenChannels }.orEmpty())
                .let { if (groupId in user.ownOrderLists) it else sorted(it) }
        else -> ordered(groupId, groupChannels(groupId)).distinctBy { it.key }
    }
        val selectedRows = if (rawList === sortedVisible) allRows else stations?.rows(rawList)
    val guideList = selectedRows?.channels ?: rawList
    // TiviMate's number override: 1, 2, 3… in the order the group shows them.
    val list = if (s.sequentialNumbers && groupId != ChannelGroup.SEARCH) {
            guideList.mapIndexed { i, c -> if (c.number == i + 1) c else c.copy(number = i + 1) }
    } else guideList
        LiveTvUiState(
        groups = groups,
        selectedGroupId = groupId,
        channels = list,
        stations = stations, selectedRows = selectedRows, allRows = allRows,
        ungroupedChannels = if (stations == null) list else rawList,
        allVisibleChannels = sortedVisible,
        hasSources = hasSrc,
        searchQuery = query,
            orderableGroupIds = orderableGroupIds,
        customGroups = custom,
        defaultGroupId = defaultGroupId
    )
    }
}

internal fun LiveTvUiState.resolvePreviousChannel(key: String?, lookup: (String) -> LiveChannel?): LiveChannel? {
    if (key == null) return null
    // History stores the original feed. Reuse its visible copy so the guide can
    // find the same row again, including its custom name and group numbering.
    if (selectedGroupId.startsWith(ChannelGroup.CUSTOM_PREFIX)) {
        val spot = ChannelPlacement.keyFor(key, selectedGroupId)
        channels.firstOrNull { it.key == spot || it.key == key }?.let { return it }
    }
    return lookup(key)
}

internal fun channelInGroup(channel: LiveChannel, groupId: String, user: LiveUserState): Boolean = when {
    groupId == ChannelGroup.ALL -> true
    groupId == ChannelGroup.FAVORITES -> channel.key in user.favorites
    groupId == ChannelGroup.RECENT -> channel.key in user.recent
    groupId.startsWith(ChannelGroup.CUSTOM_PREFIX) ->
        user.customGroups.firstOrNull { it.id == groupId }?.channelKeys?.let { keys ->
            channel.key in keys || ChannelPlacement.keyFor(channel.key, groupId) in keys
        } == true
    else -> channel.groupId == groupId || channel.key in user.channelCopies[groupId].orEmpty() ||
        ChannelPlacement.keyFor(channel.key, groupId) in user.channelCopies[groupId].orEmpty()
}
