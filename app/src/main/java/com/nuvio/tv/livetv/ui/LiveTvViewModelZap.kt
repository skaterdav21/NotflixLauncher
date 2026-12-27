package com.nuvio.tv.livetv.ui

import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.ZapMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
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

fun LiveTvViewModel.nextProgram(channelKey: String, at: Long = _now.value): EpgProgram? =
    programs.value[channelKey]?.firstOrNull { it.startMs >= at }
/** Channel list used for up/down zapping in the full-screen player. */
fun LiveTvViewModel.zapList(): List<LiveChannel> {
    val ui = uiState.value
    return if (settings.value.zapMode == ZapMode.ALL || ui.channels.isEmpty()) ui.allRows?.channels ?: ui.allVisibleChannels else ui.channels
}
fun LiveTvViewModel.zap(currentKey: String?, direction: Int): LiveChannel? {
    val list = zapList()
    if (list.isEmpty()) return null
    val dir = if (settings.value.reverseZap) -direction else direction
    val ui = uiState.value
    val all = settings.value.zapMode == ZapMode.ALL || ui.channels.isEmpty()
    val anchor = if (all) null else backupReturn(currentKey, ui)?.takeIf { it.group == ui.selectedGroupId }
    val key = anchor?.row ?: ui.rowKey(currentKey, if (all) ui.allRows else ui.selectedRows)
    val found = list.indexOfFirst { it.key == key }
    // Playing from one spot, zapping in another spot's group: start from that channel's spot here.
    val idx = if (found >= 0) found else list.indexOfFirst {
        key != null && ChannelPlacement.baseKeyOf(it.key) == ChannelPlacement.baseKeyOf(key)
    }
    val next = if (idx < 0) 0 else Math.floorMod(idx + dir, list.size)
    return list[next]
}
/** The channel with this number, looking in the current group first (numbers can repeat). */
fun LiveTvViewModel.channelByNumber(number: Int): LiveChannel? =
    uiState.value.channels.firstOrNull { it.number == number }
        ?: uiState.value.allVisibleChannels.firstOrNull { it.number == number }

// ------------------------------------------------------------ reorder / copy
internal fun LiveTvViewModel.previousChannel(): LiveChannel? =
    uiState.value.resolvePreviousChannel(userState.value.previousChannelKey, ::channelByKey)
/** The channel to start in the preview when Live TV opens ("Resume last channel in preview"). */
suspend fun LiveTvViewModel.resumeCandidate(): LiveChannel? {
    val s = prefs.currentSettings()
    if (!s.resumeLastInPreview || !s.showPreview) return null
    val profile = prefs.currentProfile
    val key = prefs.userState.first().lastChannelKey ?: return null
    val channels = withTimeoutOrNull(15_000) {
        channelStore.allDisplayChannels.first { list -> list.any { it.key == key } }
    } ?: return null
    val channel = channels.firstOrNull { it.key == key } ?: return null
    if (!lastChannelAllowed(channel, profile) || skipCrashed(key)) return null
    return channel
}
/**
 * The app closed while [key] was starting last time: don't start it by itself again (a
 * channel that freezes the app would otherwise close it every time Live TV opens).
 */
internal fun LiveTvViewModel.skipCrashed(key: String): Boolean {
    if (playback.crashedWhileStarting != key) return false
    if (session.crashNoticeShown) return true
    session.crashNoticeShown = true
    val name = displayChannels.value.firstOrNull { it.key == key }?.name ?: repository.text(R.string.iptv_gt_last_channel)
    com.nuvio.tv.livetv.record.LiveTvNotice.show(repository.text(R.string.iptv_live_notice_not_restarted, name))
    com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Start-up: the app closed while $name was starting last time; not starting it by itself")
    return true
}
/** The last watched channel, once each time the app is opened, when "Start in Full Screen" is on. */
internal suspend fun LiveTvViewModel.autoPlayCandidate(waitForChannelsMs: Long = 15_000L, consumeOnMiss: Boolean = true): LiveChannel? {
    val open = LiveTvAppOpens.count
    if (session.autoPlayedForOpen == open) return null
    if (consumeOnMiss) session.autoPlayedForOpen = open
    val profile = prefs.currentProfile
    if (!prefs.currentSettings().autoPlayLastChannel) return null
    val key = prefs.userState.first().lastChannelKey ?: return null
    val channels = withTimeoutOrNull(waitForChannelsMs) {
        repository.channels.first { it.isNotEmpty() }
    } ?: return null
    val source = channels.firstOrNull { it.key == key } ?: return null
    if (!consumeOnMiss && !repository.startupChannelIsCurrent(source)) return null
    val channel = displayChannels.value.firstOrNull { it.key == key } ?: source
    if (!lastChannelAllowed(channel, profile, fullscreen = true)) return null
    session.autoPlayedForOpen = open
    if (skipCrashed(key)) return null
    return channel
}

internal suspend fun LiveTvViewModel.lastChannelAllowed(channel: LiveChannel, profile: Int, fullscreen: Boolean = false): Boolean {
    val settings = prefs.currentSettings()
    val user = prefs.userState.first()
    val configured = if (fullscreen) settings.autoPlayLastChannel else settings.resumeLastInPreview && settings.showPreview
    return configured && prefs.currentPlaylists().any { it.id == channel.sourceId && it.liveEnabled && !it.sportsOnly } &&
        prefs.currentProfile == profile && user.lastChannelKey == channel.key &&
        liveTvChannelVisibility(listOf(channel), user, settings).visible.isNotEmpty()
}
