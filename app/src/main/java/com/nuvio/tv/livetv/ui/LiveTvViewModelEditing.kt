package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.data.setChannelNumbers
import com.nuvio.tv.R
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.ChannelSort
import com.nuvio.tv.livetv.model.LiveChannel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import com.nuvio.tv.livetv.data.renamePlaylist
import com.nuvio.tv.livetv.data.setGuideNameMatch
import com.nuvio.tv.livetv.data.updatePlaylistNow
import com.nuvio.tv.livetv.data.addManyToCustomGroup
import com.nuvio.tv.livetv.data.addToCustomGroup
import com.nuvio.tv.livetv.data.copyChannel
import com.nuvio.tv.livetv.data.copyChannels
import com.nuvio.tv.livetv.data.createCustomGroup
import com.nuvio.tv.livetv.data.deleteCustomGroup
import com.nuvio.tv.livetv.data.markOwnOrder
import com.nuvio.tv.livetv.data.moveFavorite
import com.nuvio.tv.livetv.data.moveGroup
import com.nuvio.tv.livetv.data.moveInCustomGroup
import com.nuvio.tv.livetv.data.removeChannelCopy
import com.nuvio.tv.livetv.data.removeFromCustomGroup
import com.nuvio.tv.livetv.data.setChannelHidden
import com.nuvio.tv.livetv.data.setChannelNumber
import com.nuvio.tv.livetv.data.setChannelOrder
import com.nuvio.tv.livetv.data.setCollapsedPlaylists
import com.nuvio.tv.livetv.data.setCustomGroupOrder
import com.nuvio.tv.livetv.data.setFavoritesIn
import com.nuvio.tv.livetv.data.setFavoritesOrder
import com.nuvio.tv.livetv.data.setGroupHidden
import com.nuvio.tv.livetv.data.setGroupName
import android.content.Context
import androidx.annotation.StringRes
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.livetv.data.archiveCovers
import com.nuvio.tv.livetv.model.GuideListings
import androidx.collection.MutableScatterSet
import com.nuvio.tv.livetv.data.BackgroundWork
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.buffer

fun LiveTvViewModel.toggleFavorite(channel: LiveChannel) = viewModelScope.launch { prefs.toggleFavorite(channel.key) }
fun LiveTvViewModel.moveFavorite(channel: LiveChannel, delta: Int) = viewModelScope.launch {
    keepShownOrder(ChannelGroup.FAVORITES)
    when (prefs.moveFavorite(channel.key, delta)) {
        -1 -> com.nuvio.tv.livetv.record.LiveTvNotice.show(repository.text(R.string.iptv_live_notice_not_in_favorites))
        0 -> com.nuvio.tv.livetv.record.LiveTvNotice.show(if (delta < 0) vmText(R.string.iptv_vm_top_favorites) else vmText(R.string.iptv_vm_bottom_favorites))
    }
}
/** A group's channels as the guide shows them (for Pick favorites from the group menu). */
fun LiveTvViewModel.channelsInGroup(groupId: String): List<LiveChannel> =
    buildUi(displayChannels.value, userState.value, settings.value, groupId, "", true, exactGroup = true, context = recorder.appContext).channels
/** Saves Pick favorites: of [inList], exactly [chosen] are favorites. */
fun LiveTvViewModel.saveFavorites(inList: List<LiveChannel>, chosen: Set<String>) = viewModelScope.launch {
    prefs.setFavoritesIn(inList.map { it.key }, chosen)
}
fun LiveTvViewModel.hideChannel(channel: LiveChannel) = viewModelScope.launch { prefs.setChannelHidden(channel.key, true) }
fun LiveTvViewModel.hideGroup(groupId: String) = viewModelScope.launch {
    // Favorites, Recently watched and All channels are switched off in the settings rather
    // than hidden like a playlist group (hiding them that way did nothing).
    when (groupId) {
        ChannelGroup.FAVORITES -> prefs.updateSettings { it.copy(showFavoritesGroup = false) }
        ChannelGroup.RECENT -> prefs.updateSettings { it.copy(showRecentGroup = false) }
        ChannelGroup.ALL -> prefs.updateSettings { it.copy(showAllChannelsGroup = false) }
        else -> prefs.setGroupHidden(groupId, true)
    }
    if (session.currentGroupId.value == groupId) selectGroup(uiState.value.defaultGroupId)
}
fun LiveTvViewModel.refresh() = repository.refreshAll(force = true)

// ------------------------------------------------------------ per-channel EPG
/** Assign EPG opened: makes sure it has the guides' channel lists. */
fun LiveTvViewModel.ensureEpgLists() = repository.ensureSourceLists()
/** Assign EPG and the logo picker both closed: the guides' channel lists aren't kept in memory. */
fun LiveTvViewModel.releaseEpgLists() = repository.releaseSourceLists()

// ------------------------------------------------------------ home screen row
fun LiveTvViewModel.setChannelNumber(channel: LiveChannel, number: Int?) = viewModelScope.launch {
    val original = repository.channels.value.firstOrNull { it.key == ChannelPlacement.baseKeyOf(channel.key) }?.number
    prefs.setChannelNumber(channel.key, number?.takeIf { it != original })
}
fun LiveTvViewModel.renameGroup(groupId: String, name: String?) = viewModelScope.launch { prefs.setGroupName(groupId, name) }
fun LiveTvViewModel.setGuideNameMatch(playlistId: String, on: Boolean) = viewModelScope.launch { repository.setGuideNameMatch(playlistId, on) }
fun LiveTvViewModel.updatePlaylistNow(playlistId: String) = repository.updatePlaylistNow(playlistId)
fun LiveTvViewModel.renamePlaylist(playlistId: String, name: String) = viewModelScope.launch { repository.renamePlaylist(playlistId, name) }
fun LiveTvViewModel.togglePlaylistCollapsed(id: String) {
    val cur = session.collapsedPlaylists.value
    val next = if (id in cur) cur - id else cur + id
    session.collapsedPlaylists.value = next
    viewModelScope.launch { prefs.setCollapsedPlaylists(next) }
}
/** Saves the whole group order at once (Reorder groups). */
fun LiveTvViewModel.saveGroupOrder(ids: List<String>) {
    // Reordering by hand means "my order" from now on.
    if (settings.value.groupSort != "custom") viewModelScope.launch { prefs.updateSettings { it.copy(groupSort = "custom") } }
    if (ids.isEmpty()) return
    viewModelScope.launch { prefs.moveGroup(ids.first(), 0, ids) }
}

/**
 * Moves a category one place in your own order. Whatever order is on screen (a sort by name, say) becomes
 * "my order" first, so the move starts from what you see.
 */
internal fun LiveTvViewModel.moveGroupManual(groupId: String, delta: Int) {
    viewModelScope.launch {
        if (settings.value.groupSort != "custom") prefs.updateSettings { it.copy(groupSort = "custom") }
        prefs.moveGroup(groupId, delta, uiState.value.orderableGroupIds)
    }
}
fun LiveTvViewModel.moveGroup(groupId: String, delta: Int) {
    viewModelScope.launch { prefs.moveGroup(groupId, delta, uiState.value.orderableGroupIds) }
}
fun LiveTvViewModel.createGroupWith(name: String, channel: LiveChannel?) = viewModelScope.launch {
    val id = prefs.createCustomGroup(name)
    channel?.let { prefs.addToCustomGroup(id, it.key) }
}
/** Groups that several channels can be copied to: yours and the playlist's, not the special ones. */
fun LiveTvViewModel.bulkCopyTargets(): List<ChannelGroup> = uiState.value.groups.filter { !it.special }
/**
 * Copies all of [channels] into [groupId] (one of yours, or a playlist group) in one go.
 * Channels already in that group are skipped. Returns how many were added.
 */
fun LiveTvViewModel.copyChannelsToGroup(groupId: String, channels: List<LiveChannel>): Int {
    val user = userState.value
    val isCustom = groupId.startsWith(ChannelGroup.CUSTOM_PREFIX)
    val already: Set<String> = if (isCustom) user.customGroups.firstOrNull { it.id == groupId }?.channelKeys.orEmpty().toSet()
        else user.channelCopies[groupId].orEmpty().toSet()
    val fresh = channels.filter {
        ChannelPlacement.keyFor(it.key, groupId) !in already && (isCustom || it.groupId != groupId)
    }.distinctBy { ChannelPlacement.baseKeyOf(it.key) }
    if (fresh.isEmpty()) return 0
    viewModelScope.launch {
        if (isCustom) prefs.addManyToCustomGroup(groupId, fresh.map { it.key })
        else prefs.copyChannels(groupId, fresh.map { it.key })
    }
    return fresh.size
}
/** Makes a new group of your own holding all of [channels]. */
fun LiveTvViewModel.createGroupWithChannels(name: String, channels: List<LiveChannel>) = viewModelScope.launch {
    val id = prefs.createCustomGroup(name)
    prefs.addManyToCustomGroup(id, channels.map { it.key })
}
fun LiveTvViewModel.addToGroup(groupId: String, channel: LiveChannel) = viewModelScope.launch { prefs.addToCustomGroup(groupId, channel.key) }
fun LiveTvViewModel.removeFromGroup(groupId: String, channel: LiveChannel) = viewModelScope.launch { prefs.removeFromCustomGroup(groupId, channel.key) }
fun LiveTvViewModel.moveInGroup(groupId: String, channel: LiveChannel, delta: Int) = viewModelScope.launch {
    keepShownOrder(groupId)
    when (prefs.moveInCustomGroup(groupId, channel.key, delta)) {
        -1 -> com.nuvio.tv.livetv.record.LiveTvNotice.show(repository.text(R.string.iptv_live_notice_not_in_group))
        0 -> com.nuvio.tv.livetv.record.LiveTvNotice.show(if (delta < 0) vmText(R.string.iptv_vm_top_group) else vmText(R.string.iptv_vm_bottom_group))
    }
}
fun LiveTvViewModel.deleteGroup(groupId: String) = viewModelScope.launch {
    prefs.deleteCustomGroup(groupId)
    if (session.currentGroupId.value == groupId) selectGroup(uiState.value.defaultGroupId)
}

/** Sports replays can come from a playlist omitted from all regular channel pickers. */
internal fun LiveTvViewModel.sportsChannelByKey(key: String): LiveChannel? =
    channelStore.allDisplayChannels.value.firstOrNull { it.key == key }
fun LiveTvViewModel.channelByKey(key: String?): LiveChannel? =
    key?.let { k ->
        channelStore.displayedChannel(k)
            ?: playback.playingChannel?.takeIf { it.key == k }
            // A copy spot: its original, shown as that spot.
            ?: if (ChannelPlacement.isPlacement(k)) {
                channelStore.displayedChannel(ChannelPlacement.baseKeyOf(k))
                    ?.let { com.nuvio.tv.livetv.model.placedChannel(it, k, userState.value) }
            } else null
    }
/**
 * The channel as the current group shows it, for on-screen labels: with "Number channels
 * 1, 2, 3… in each group" on, its number in that group (as in the guide), not the playlist's.
 */
fun LiveTvViewModel.shownChannel(key: String?): LiveChannel? =
    key?.let { k -> uiState.value.channels.firstOrNull { it.key == k } } ?: channelByKey(key)

// ------------------------------------------------------------ recording
/**
 * Groups you can reorder: not Search or Recently watched (that one follows what you watch).
 * Playlist groups only with Playlist order (Name and Number sort them, so a moved channel
 * wouldn't stay put); Favorites and your own groups always (they keep your order once moved).
 */
fun LiveTvViewModel.canReorder(groupId: String) = groupId != ChannelGroup.SEARCH && groupId != ChannelGroup.RECENT &&
    (settings.value.channelSort == ChannelSort.PLAYLIST || isOwnList(groupId))
internal fun LiveTvViewModel.isOwnList(groupId: String) =
    groupId == ChannelGroup.FAVORITES || groupId.startsWith(ChannelGroup.CUSTOM_PREFIX)
/**
 * Before the first hand move in Favorites / your own group while Name or Number sort is on:
 * save the order on screen as yours, so the move starts from what you see, and keep it from then on.
 */
internal suspend fun LiveTvViewModel.keepShownOrder(groupId: String) {
    if (settings.value.channelSort == ChannelSort.PLAYLIST || groupId in userState.value.ownOrderLists) return
    val shown = channelsInGroup(groupId).map { it.key }
    if (groupId == ChannelGroup.FAVORITES) prefs.setFavoritesOrder(shown) else prefs.setCustomGroupOrder(groupId, shown)
    prefs.markOwnOrder(groupId)
}
/** "Sort by name (A–Z)" on Favorites / your own group: saves that order as the list's own. */
fun LiveTvViewModel.sortListByName(groupId: String) = viewModelScope.launch {
    if (!isOwnList(groupId)) return@launch
    val keys = ChannelNameSort.sort(channelsInGroup(groupId)).map { it.key }
    if (groupId == ChannelGroup.FAVORITES) prefs.setFavoritesOrder(keys) else prefs.setCustomGroupOrder(groupId, keys)
    prefs.markOwnOrder(groupId)
}

/**
 * A channel moved one place takes the number of the place it moves to, and the channel it passes takes
 * the number it leaves (so the numbers keep following the order). Not with "Number channels 1, 2, 3 in
 * each group", which numbers by position already.
 */
internal fun LiveTvViewModel.swapChannelNumbers(a: LiveChannel, b: LiveChannel) {
    if (settings.value.sequentialNumbers) return
    viewModelScope.launch {
        val all = repository.channels.value
        val originalA = all.firstOrNull { it.key == a.key }?.number
        val originalB = all.firstOrNull { it.key == b.key }?.number
        prefs.setChannelNumbers(mapOf(
            a.key to b.number.takeIf { it != originalA },
            b.key to a.number.takeIf { it != originalB },
        ))
    }
}
fun LiveTvViewModel.saveOrder(groupId: String, keys: List<String>) = viewModelScope.launch {
    if (isOwnList(groupId) && settings.value.channelSort != ChannelSort.PLAYLIST) prefs.markOwnOrder(groupId)
    when {
        groupId == ChannelGroup.FAVORITES -> prefs.setFavoritesOrder(keys)
        groupId.startsWith(ChannelGroup.CUSTOM_PREFIX) -> prefs.setCustomGroupOrder(groupId, keys)
        else -> prefs.setChannelOrder(groupId, keys)
    }
}
/** Copy to a playlist group, or add to one of your own groups. */
fun LiveTvViewModel.copyToGroup(groupId: String, channel: LiveChannel) = viewModelScope.launch {
    if (groupId.startsWith(ChannelGroup.CUSTOM_PREFIX)) prefs.addToCustomGroup(groupId, channel.key)
    else prefs.copyChannel(groupId, channel.key)
}
/** True if [channel] is only in [groupId] because it was copied there. */
fun LiveTvViewModel.isCopyIn(groupId: String, channel: LiveChannel): Boolean =
    channel.groupId != groupId && (channel.key in userState.value.channelCopies[groupId].orEmpty() ||
        ChannelPlacement.keyFor(channel.key, groupId) in userState.value.channelCopies[groupId].orEmpty())
fun LiveTvViewModel.removeCopy(groupId: String, channel: LiveChannel) = viewModelScope.launch {
    prefs.removeChannelCopy(groupId, channel.key)
}
/** Groups a channel can be copied to (yours and the playlist's), minus the one it's in. */
fun LiveTvViewModel.copyTargets(channel: LiveChannel): List<ChannelGroup> =
    uiState.value.groups.filter { g ->
        !g.special && g.id != channel.groupId &&
            (g.id.startsWith(ChannelGroup.CUSTOM_PREFIX) ||
                ChannelPlacement.keyFor(channel.key, g.id) !in userState.value.channelCopies[g.id].orEmpty())
    }
