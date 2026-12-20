package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.ChannelSort
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.LiveUserState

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
    stations: GuideStations? = null
): LiveTvUiState {
    val visibility = liveTvChannelVisibility(channels, user, s)
    val notHidden = visibility.notHidden
    val shown = visibility.shown
    val lockedIds = visibility.lockedIds
    val visible = visibility.visible
    val byKey = visible.associateBy { it.key }
    // Every channel from a playlist this profile shows, for building copy spots: a spot can
    // show even when the channel's own group (or its home spot) is hidden.
    // Only built when something needs it (favorites from a hidden group, copied channels).
    val pool by lazy(LazyThreadSafetyMode.NONE) {
        HashMap<String, LiveChannel>().also { m -> channels.forEach { if (!user.hidesPlaylistOf(it)) m[it.key] = it } }
    }
    // A favorite stays in Favorites when its group is hidden (hiding a group only hides the
    // group, like your own groups). Hidden channels and parental-locked groups still keep it out.
    val favorites = user.favorites.mapNotNull { k ->
        if (k in user.hiddenChannels) return@mapNotNull null
        if (ChannelPlacement.isPlacement(k)) {
            val base = pool[ChannelPlacement.baseKeyOf(k)] ?: return@mapNotNull null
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
            val base = pool[ChannelPlacement.baseKeyOf(spot)] ?: return@mapNotNull null
            // A locked (parental) or hidden home group still keeps its channels out, copy spots
            // included, as before: hiding a group hides that group's channels everywhere.
            if (base.key in ownKeys || base.groupId in lockedIds || base.groupId in user.hiddenGroups) null else com.nuvio.tv.livetv.model.placedChannel(base, spot, user)
        }
        return own + copies
    }

    fun countRows(list: List<LiveChannel>): Int =
        stations?.let { index -> list.distinctBy { index.station(it.key) }.size } ?: list.size
    val groups = mutableListOf<ChannelGroup>()
    groups += ChannelGroup(ChannelGroup.SEARCH, com.nuvio.tv.livetv.model.SpecialGroupTitles.search(), 0, special = true)
    if (s.showFavoritesGroup) groups += ChannelGroup(ChannelGroup.FAVORITES, com.nuvio.tv.livetv.model.SpecialGroupTitles.favorites(), countRows(favorites), special = true)
    if (s.showRecentGroup) groups += ChannelGroup(ChannelGroup.RECENT, com.nuvio.tv.livetv.model.SpecialGroupTitles.recent(), countRows(recent), special = true)
    if (s.showAllChannelsGroup) groups += ChannelGroup(ChannelGroup.ALL, com.nuvio.tv.livetv.model.SpecialGroupTitles.all(), countRows(visible), special = true)

    // Your own groups first, then the playlist's groups, then the saved order on top.
    val regular = mutableListOf<ChannelGroup>()
    val custom = user.customGroups
        .filter { it.id !in user.hiddenGroups }
        .map { g -> ChannelGroup(g.id, g.name, if (stations == null) g.channelKeys.count { spot -> pool[ChannelPlacement.baseKeyOf(spot)]?.let { it.groupId !in lockedIds } == true && spot !in user.hiddenChannels } else countRows(g.channelKeys.mapNotNull { spot -> pool[ChannelPlacement.baseKeyOf(spot)]?.takeIf { it.groupId !in lockedIds }?.let { com.nuvio.tv.livetv.model.placedChannel(it, spot, user) } }.filter { it.key !in user.hiddenChannels }), locked = g.id in lockedIds) }
    regular += custom
    val playlistGroups = LinkedHashMap<String, Pair<String, Int>>()
    val groupStations = if (stations != null) HashMap<String, MutableSet<String>>() else null
    shown.forEach { c ->
        if (stations != null && !groupStations!!.getOrPut(c.groupId) { HashSet() }.add(stations.station(c.key))) return@forEach
        val cur = playlistGroups[c.groupId]
        playlistGroups[c.groupId] = (cur?.first ?: c.group) to ((cur?.second ?: 0) + 1)
    }
    val groupSource = HashMap<String, String>()
    shown.forEach { c -> groupSource.putIfAbsent(c.groupId, c.sourceId) }
    // Each playlist's groups in the provider's own order where it gave one (Xtream logins),
    // not the order their channels happen to come in. Groups it didn't name follow.
    val providerRanks = com.nuvio.tv.livetv.model.PlaylistGroupOrder.ranks
    val sourceIndex = HashMap<String, Int>().also { m -> shown.forEach { c -> m.putIfAbsent(c.sourceId, m.size) } }
    val playlistGroupList = if (providerRanks.isEmpty()) playlistGroups.entries.toList()
    else playlistGroups.entries.sortedWith(
        compareBy({ sourceIndex[groupSource[it.key]] ?: Int.MAX_VALUE }, { providerRanks[it.key] ?: Int.MAX_VALUE })
    )
    playlistGroupList.forEach { (id, v) ->
        val copied = user.channelCopies[id].orEmpty().count { spot ->
            val base = pool[ChannelPlacement.baseKeyOf(spot)]
            base != null && base.groupId != id && base.groupId !in lockedIds && base.groupId !in user.hiddenGroups && spot !in user.hiddenChannels &&
                (stations == null || groupStations!!.getValue(id).add(stations.station(base.key)))
        }
        regular += ChannelGroup(id, v.first, v.second + copied, sourceId = groupSource[id], locked = id in lockedIds)
    }
    val orderIndex = user.groupOrder.withIndex().associate { (i, id) -> id to i }
    // Playlists in their own order (your own groups first), for keeping each playlist's
    // groups together when sorting by name.
    val playlistIndex = HashMap<String, Int>().also { m -> shown.forEach { c -> m.putIfAbsent(c.sourceId, m.size) } }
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
    val groupId = if (exactGroup) groupIdRaw ?: "" else groupIdRaw?.takeIf { id -> groups.any { it.id == id } } ?: defaultGroupId
    val rawList = when {
        groupId == ChannelGroup.ALL && s.showAllChannelsGroup -> ordered(ChannelGroup.ALL, visible)
        // Favorites follow Name / Number sort, until you move a channel in them by hand:
        // from then on they keep your order (picking a sort again in Settings undoes that).
        groupId == ChannelGroup.FAVORITES -> if (groupId in user.ownOrderLists) favorites else sorted(favorites)
        groupId == ChannelGroup.RECENT -> recent
        groupId == ChannelGroup.SEARCH -> {
            val q = query.trim()
            if (q.isEmpty()) emptyList() else sorted(visible.filter {
                it.name.contains(q, ignoreCase = true) || it.number.toString() == q
            })
        }
        groupId in lockedIds -> emptyList()
        groupId.startsWith(ChannelGroup.CUSTOM_PREFIX) ->
            // Your own groups work like Favorites: sorted, or your order once you've moved one.
            (user.customGroups.firstOrNull { it.id == groupId }?.channelKeys
                ?.mapNotNull { spot -> pool[ChannelPlacement.baseKeyOf(spot)]?.takeIf { it.groupId !in lockedIds }?.let { com.nuvio.tv.livetv.model.placedChannel(it, spot, user) } }
                ?.filter { it.key !in user.hiddenChannels }.orEmpty())
                .let { if (groupId in user.ownOrderLists) it else sorted(it) }
        else -> ordered(groupId, groupChannels(groupId)).distinctBy { it.key }
    }
    val selectedRows = stations?.rows(rawList)
    val guideList = selectedRows?.channels ?: rawList
    val allRows = if (rawList === sortedVisible) selectedRows else stations?.rows(sortedVisible)
    // TiviMate's number override: 1, 2, 3… in the order the group shows them.
    val list = if (s.sequentialNumbers && groupId != ChannelGroup.SEARCH) {
        guideList.mapIndexed { i, c -> c.copy(number = i + 1) }
    } else guideList
    return LiveTvUiState(
        groups = groups,
        selectedGroupId = groupId,
        channels = list,
        stations = stations, selectedRows = selectedRows, allRows = allRows,
        ungroupedChannels = if (stations == null) list else rawList,
        allVisibleChannels = sortedVisible,
        hasSources = hasSrc,
        searchQuery = query,
        orderableGroupIds = pinned.map { it.id },
        customGroups = custom,
        defaultGroupId = defaultGroupId
    )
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
