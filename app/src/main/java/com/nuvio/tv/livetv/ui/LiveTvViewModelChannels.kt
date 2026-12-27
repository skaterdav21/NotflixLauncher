package com.nuvio.tv.livetv.ui

import com.nuvio.tv.R
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.OpenGroup
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import com.nuvio.tv.livetv.data.removeRecent
import com.nuvio.tv.livetv.data.updateHiddenChannels
import com.nuvio.tv.livetv.data.updateHiddenGroups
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

internal fun LiveTvViewModel.previewGuideChannel(channel: LiveChannel, startFullscreen: Boolean = false) {
    val feeds = uiState.value.alternatives(channel.key)
    val picked = guideProbe?.checkedGuideFeed(channel, feeds) ?: channel
    if (picked.key == channel.key) preview(channel, startFullscreen = startFullscreen)
    else previewBackup(picked, channel, startFullscreen)
}
/** [watchedIn] is the group used for a selection outside the guide, such as Quick Channels. */
internal fun LiveTvViewModel.preview(channel: LiveChannel, watchedIn: String? = null, startFullscreen: Boolean = false) {
    startPreview(channel, watchedIn, startFullscreen, null)
}

/** Keep the guide position separate from the actual feed used for playback and history. */
internal fun LiveTvViewModel.previewBackup(channel: LiveChannel, station: LiveChannel? = playback.playingChannel, startFullscreen: Boolean = false) {
    val origin = station?.let {
        uiState.value.backupReturnFor(activeProfileId.value, it.key, channel.key, session.backupReturn)
    }
    startPreview(channel, null, startFullscreen, origin)
}

internal fun LiveTvViewModel.backupReturn(key: String?, ui: LiveTvUiState = uiState.value): BackupGuideReturn? =
    session.backupReturn?.validFor(activeProfileId.value, key, ui)

internal fun LiveTvViewModel.startPreview(channel: LiveChannel, watchedIn: String?, startFullscreen: Boolean, origin: BackupGuideReturn?) {
    session.backupReturn = origin
    guideProbe?.stop()
    _catchup.value = null
    // Another channel from a provider that's recording: the recording holds a connection.
    recorder.recordings.value.firstOrNull {
        it.isRecording && ChannelPlacement.baseKeyOf(it.channelKey) != ChannelPlacement.baseKeyOf(channel.key) &&
            repository.channels.value.firstOrNull { c -> c.key == ChannelPlacement.baseKeyOf(it.channelKey) }?.sourceId == channel.sourceId
    }?.let { rec ->
        if (playback.playingChannel?.key != channel.key) {
            com.nuvio.tv.livetv.record.LiveTvNotice.showOnce(
                "rec-connection:${rec.id}",
                vmText(R.string.iptv_vm_rec_uses_connection, rec.title)
            )
        }
    }
    playback.play(channel, startFullscreen = startFullscreen)
    // Remember the group you watched in, so Live TV reopens there (Favorites and your own
    // groups included). Only a group you were really looking at is saved: starting straight
    // in full screen, or playing from Sports / the Calendar / a launcher row, no longer
    // replaces it with the channel's own group or the default one.
    val shown = (watchedIn ?: session.currentGroupId.value)?.takeIf { it != ChannelGroup.SEARCH }
    viewModelScope.launch {
        val addToRecent = !isAdultChannel(channel)
        // Played from Recently Watched: keep the list as it is on screen (the change is still saved).
        if (addToRecent && shown == ChannelGroup.RECENT && session.heldRecent.value == null) {
            session.heldRecent.value = prefs.userState.first().recent
        }
        prefs.recordWatched(channel.key, addToRecent = addToRecent)
        val user = prefs.userState.first()
        if (origin != null) {
            if (origin.profile == activeProfileId.value) prefs.setLastGroup(origin.group)
        } else if (shown != null) {
            if (channelInGroup(channel, shown, user)) {
                prefs.setLastGroup(shown)
                // Recently Watched brings you back to this group later (not to Recently
                // Watched itself, which would replace the group it really lives in).
                if (addToRecent && shown != ChannelGroup.RECENT) prefs.setRecentGroup(channel.key, shown)
            }
        } else if (user.lastGroupId == null) {
            prefs.setLastGroup(uiState.value.selectedGroupId)
        }
    }
}
/** Adult channels never show in Recently watched (by their name or their group's name). */
fun LiveTvViewModel.isAdultChannel(ch: LiveChannel): Boolean =
    com.nuvio.tv.livetv.parental.ParentalControls.isAdult(ch.group) ||
        com.nuvio.tv.livetv.parental.ParentalControls.isAdult(ch.name)
/**
 * The info panel's Recent row: channels watched before [currentKey], most recent first.
 * Never adult channels or ones in a group that's locked right now.
 */
fun LiveTvViewModel.recentForPanel(currentKey: String?, limit: Int = 20): List<LiveChannel> {
    val user = userState.value
    val s = settings.value
    return user.recent.asSequence()
        .filter { it != currentKey }
        .mapNotNull { channelByKey(it) }
        .filter { ch ->
            !isAdultChannel(ch) &&
                !com.nuvio.tv.livetv.parental.ParentalControls.isLocked(ch.groupId, ch.group, s, user.lockedGroups)
        }
        .take(limit)
        .toList()
}
fun LiveTvViewModel.clearRecent() {
    session.heldRecent.value = null
    viewModelScope.launch { prefs.clearRecent() }
}
/** One channel out of Recently Watched (it goes from the list on screen straight away). */
fun LiveTvViewModel.removeFromRecent(key: String) {
    session.heldRecent.update { held -> held?.filter { it != key } }
    viewModelScope.launch { prefs.removeRecent(key) }
}
/** Remember the group being browsed independently of the last channel watched. */
internal fun LiveTvViewModel.leaveLiveTv(profile: Int) {
    session.heldRecent.value = null
    session.browseReturn = session.currentGroupId.value?.takeIf { profile == activeProfileId.value }?.let {
        GuideBrowseReturn(profile, it, playbackState.value.channelKey)
    }
}
/**
 * The channels in one of the Channel Row's lists (under the full play bar): recently watched
 * (never the channel playing), your favorites (in your favorites order), or one of your
 * playlist or own groups (in the guide's order). Locked groups' channels are never listed.
 */
fun LiveTvViewModel.rowListChannels(listId: String, currentKey: String?): List<LiveChannel> {
    val user = userState.value
    val s = settings.value
    return when (listId) {
        com.nuvio.tv.livetv.model.PanelRowLists.RECENT -> recentForPanel(currentKey)
        com.nuvio.tv.livetv.model.PanelRowLists.FAVORITES -> user.favorites.asSequence()
            .mapNotNull { channelByKey(it) }
            .filter { ch ->
                !com.nuvio.tv.livetv.parental.ParentalControls.isLocked(ch.groupId, ch.group, s, user.lockedGroups) &&
                    ChannelPlacement.groupOf(ch.key)?.let { it !in user.lockedGroups } != false
            }
            .take(ROW_LIST_MAX)
            .toList()
        else -> buildUi(displayChannels.value, user, s, listId, "", true, exactGroup = true, context = recorder.appContext)
            .channels.distinctBy { it.key }.take(ROW_LIST_MAX)
    }
}
/** Every channel in the current group, hidden ones included, for Manage visibility. */
fun LiveTvViewModel.channelsWithHidden(): List<LiveChannel> {
    val user = userState.value.copy(hiddenChannels = emptySet())
    return buildUi(
        displayChannels.value, user, settings.value,
        session.currentGroupId.value ?: uiState.value.selectedGroupId, "", true,
        context = recorder.appContext
    ).channels
}
/** Every group you can hide (not Favorites, Recently watched or All), hidden ones included. */
fun LiveTvViewModel.groupsWithHidden(): List<ChannelGroup> {
    val user = userState.value.copy(hiddenGroups = emptySet())
    return buildUi(displayChannels.value, user, settings.value, uiState.value.selectedGroupId, "", true, context = recorder.appContext)
        .groups.filter { !it.special && !it.id.startsWith(ChannelGroup.CUSTOM_PREFIX) }
}
suspend fun LiveTvViewModel.saveGroupVisibility(inList: List<ChannelGroup>, hidden: Set<String>) {
    val ids = inList.map { it.id }.toSet()
    prefs.updateHiddenGroups(show = ids - hidden, hide = hidden intersect ids)
}
/** Saves Manage visibility: [hidden] is the full set of hidden keys among [inList]. */
fun LiveTvViewModel.saveVisibility(inList: List<LiveChannel>, hidden: Set<String>) = viewModelScope.launch {
    val keys = inList.map { it.key }.toSet()
    prefs.updateHiddenChannels(show = keys - hidden, hide = hidden intersect keys)
}
fun LiveTvViewModel.updateSettings(transform: (LiveTvSettings) -> LiveTvSettings) {
    viewModelScope.launch { prefs.updateSettings(transform) }
}
/** Every group that can go in Quick Channels (the same list Settings shows). */
fun LiveTvViewModel.rowGroupOptions(): List<RowGroupOption> =
    buildRowGroupOptions(userState.value, playlistList.value, repository.channels.value,
        string(R.string.iptv_settings_support_playlist_fallback))
fun LiveTvViewModel.requestGroupsOnReturn() {
    session.openGroupsOnReturn = true
}
fun LiveTvViewModel.consumeGroupsOnReturn(): Boolean =
    session.openGroupsOnReturn.also { session.openGroupsOnReturn = false }
/** Whether the guide is being shown again after full screen (without using it up). */
fun LiveTvViewModel.isReturningFromFullscreen(): Boolean = session.returningFromFullscreen
/**
 * The group to show [channel] in when Live TV opens or you come back to it: the group you
 * watched it in (a custom group, Favorites…) if it's still there, otherwise the group on
 * screen, otherwise its own playlist group.
 */
internal suspend fun LiveTvViewModel.groupToShow(channel: LiveChannel, fromMenu: Boolean = false): String? {
    val profile = activeProfileId.value
    val requested = session.currentGroupId.value
    val ui = awaitGroups() ?: uiState.value
    if (fromMenu) {
        // Do not let a late preview lookup replace a newer choice made while the guide loaded.
        if (profile != activeProfileId.value || requested != session.currentGroupId.value) return null
        if (session.browseReturn?.keepsGroup(profile, requested, channel.key, settings.value.openGroup, ui.groups) == true) return null
    }
    backupReturn(channel.key, ui)?.let { return it.group }
    // A channel started from a Sports match card: its own category (the playlist group it belongs to), with it
    // selected. It used to land on All channels: the last group (often All channels, which holds every channel) or
    // groupFor(), which answers All channels whenever that group is shown.
    if (com.nuvio.tv.livetv.sports.SportsLaunch.pickedGame(channel.key) != null) {
        ui.groups.firstOrNull { it.id == channel.groupId && !it.special && !it.locked }?.let { return it.id }
    }
    val user = prefs.userState.first()
    val last = user.lastGroupId
    if (last != null && ui.groups.any { it.id == last } && channelInGroup(channel, last, user)) return last
    if (ui.channels.any { it.key == ui.rowKey(channel.key) }) return null // already showing
    return ui.groupFor(channel)
}
fun LiveTvViewModel.markFullscreenOpened() {
    session.returningFromFullscreen = true
}
/** True once, right after coming back from full screen. */
fun LiveTvViewModel.consumeReturningFromFullscreen(): Boolean =
    session.returningFromFullscreen.also { session.returningFromFullscreen = false }
/**
 * The group Live TV opens on when "Open on" isn't Last group: Favorites when that's chosen,
 * shown and has channels, otherwise the default group (never an empty list).
 */
fun LiveTvViewModel.openingGroupId(ui: LiveTvUiState): String =
    if (settings.value.openGroup == OpenGroup.FAVORITES &&
        ui.groups.any { it.id == ChannelGroup.FAVORITES && it.count > 0 }
    ) ChannelGroup.FAVORITES else ui.defaultGroupId
/** The group list, once it has loaded (for opening Live TV on the groups). */
suspend fun LiveTvViewModel.awaitGroups(): LiveTvUiState? =
    withTimeoutOrNull(10_000) { uiState.first { it.groups.size > 1 } }
