package com.nuvio.tv.livetv.ui

import androidx.lifecycle.viewModelScope
import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveUserState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.nuvio.tv.livetv.player.setSleepTimer
import com.nuvio.tv.livetv.data.addReminder
import com.nuvio.tv.livetv.data.removeReminder
import com.nuvio.tv.livetv.data.setChannelQuality
import com.nuvio.tv.livetv.data.setGroupFavorite
import com.nuvio.tv.livetv.data.setGroupLocked
import com.nuvio.tv.livetv.data.setPictureShape

fun LiveTvViewModel.pictureShapeOf(channelKey: String?): com.nuvio.tv.livetv.player.PictureShape =
    com.nuvio.tv.livetv.player.PictureShape.of(channelKey?.let {
        pictureShapes.value[it] ?: pictureShapes.value[ChannelPlacement.baseKeyOf(it)]
    })
fun LiveTvViewModel.setPictureShape(channelKey: String, shape: com.nuvio.tv.livetv.player.PictureShape) {
    viewModelScope.launch { prefs.setPictureShape(channelKey, shape) }
}
internal fun LiveTvViewModel.sameForLists(a: LiveUserState, b: LiveUserState): Boolean = sameForLiveTvLists(a, b)

// ------------------------------------------------------------ actions
fun LiveTvViewModel.selectGroup(id: String) {
    session.currentGroupId.value = id
}

// ------------------------------------------------------------ sleep timer, quality
fun LiveTvViewModel.setSleepTimer(minutes: Int?) = playback.setSleepTimer(minutes)
/** Remembers the picture quality a channel played at, for the guide's badges. */
fun LiveTvViewModel.recordQuality(channelKey: String, height: Int) {
    val q = when {
        height >= 1800 -> "4K"
        height >= 1000 -> "FHD"
        height >= 700 -> "HD"
        height > 0 -> "SD"
        else -> return
    }
    if (userState.value.channelQuality[ChannelPlacement.baseKeyOf(channelKey)] == q) return
    viewModelScope.launch { prefs.setChannelQuality(channelKey, q) }
}

// ------------------------------------------------------------ reminders
/** Sets or cancels "Remind me" for an upcoming show. */
fun LiveTvViewModel.toggleReminder(channel: LiveChannel, program: EpgProgram) = viewModelScope.launch {
    // Reminders are kept on the original channel, whichever spot they were set from.
    val base = ChannelPlacement.baseKeyOf(channel.key)
    val exists = userState.value.reminders.any { it.channelKey == base && it.startMs == program.startMs }
    if (exists) prefs.removeReminder(base, program.startMs)
    else prefs.addReminder(com.nuvio.tv.livetv.model.Reminder(base, channel.name, program.title, program.startMs))
}

// ------------------------------------------------------------ parental controls
fun LiveTvViewModel.parentalEnabled(): Boolean = com.nuvio.tv.livetv.parental.ParentalControls.enabled(settings.value)
/** Opens a locked group with the PIN; false if the PIN is wrong. */
fun LiveTvViewModel.unlockGroup(group: ChannelGroup, pin: String): Boolean =
    com.nuvio.tv.livetv.parental.ParentalControls.unlock(group.id, pin, settings.value)
fun LiveTvViewModel.isGroupLockSet(groupId: String) = groupId in userState.value.lockedGroups
fun LiveTvViewModel.setGroupLocked(groupId: String, locked: Boolean) = viewModelScope.launch { prefs.setGroupLocked(groupId, locked) }
fun LiveTvViewModel.isGroupFavorite(groupId: String) = groupId in userState.value.favoriteGroups
/** Stars a group so it's listed first (or takes the star off). */
fun LiveTvViewModel.setGroupFavorite(groupId: String, favorite: Boolean) = viewModelScope.launch { prefs.setGroupFavorite(groupId, favorite) }
fun LiveTvViewModel.checkPin(pin: String) = com.nuvio.tv.livetv.parental.ParentalControls.checkPin(pin, settings.value)
fun LiveTvViewModel.setSearchQuery(q: String) {
    val previous = session.currentGroupId.value
    if (previous != null && previous != ChannelGroup.SEARCH) searchReturnGroup = previous
    searchQuery.value = q
    session.currentGroupId.value = ChannelGroup.SEARCH
}
/** Back from search results: the group you were in before searching (or the first group). */
fun LiveTvViewModel.leaveSearch() {
    searchQuery.value = ""
    val back = searchReturnGroup?.takeIf { id -> uiState.value.groups.any { it.id == id } }
    session.currentGroupId.value = back ?: uiState.value.defaultGroupId
    searchReturnGroup = null
}
