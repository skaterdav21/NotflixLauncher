package com.nuvio.tv.livetv.ui

import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.ZapMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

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
    val key = ui.rowKey(currentKey, if (settings.value.zapMode == ZapMode.ALL || ui.channels.isEmpty()) ui.allRows else ui.selectedRows)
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
fun LiveTvViewModel.previousChannel(): LiveChannel? = channelByKey(userState.value.previousChannelKey)
/** The channel to start in the preview when Live TV opens ("Resume last channel in preview"). */
suspend fun LiveTvViewModel.resumeCandidate(): LiveChannel? {
    val s = prefs.currentSettings()
    if (!s.resumeLastInPreview || !s.showPreview) return null
    val key = prefs.userState.first().lastChannelKey ?: return null
    val channels = withTimeoutOrNull(15_000) {
        displayChannels.first { list -> list.any { it.key == key } }
    } ?: return null
    if (skipCrashed(key)) return null
    return channels.firstOrNull { it.key == key }
}
/**
 * The app closed while [key] was starting last time: don't start it by itself again (a
 * channel that freezes the app would otherwise close it every time Live TV opens).
 */
internal fun LiveTvViewModel.skipCrashed(key: String): Boolean {
    if (playback.crashedWhileStarting != key || session.crashNoticeShown) return false
    session.crashNoticeShown = true
    val name = displayChannels.value.firstOrNull { it.key == key }?.name ?: "the last channel"
    com.nuvio.tv.livetv.record.LiveTvNotice.show(repository.text(R.string.iptv_live_notice_not_restarted, name))
    com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Start-up: the app closed while $name was starting last time; not starting it by itself")
    return true
}
/** The last watched channel, once each time the app is opened, when "Start in Full Screen" is on. */
suspend fun LiveTvViewModel.autoPlayCandidate(): LiveChannel? {
    val open = LiveTvAppOpens.count
    if (session.autoPlayedForOpen == open) return null
    session.autoPlayedForOpen = open
    if (!prefs.currentSettings().autoPlayLastChannel) return null
    val key = prefs.userState.first().lastChannelKey ?: return null
    val channels = withTimeoutOrNull(15_000) {
        repository.channels.first { it.isNotEmpty() }
    } ?: return null
    if (skipCrashed(key)) return null
    return channels.firstOrNull { it.key == key }
        ?.let { c -> displayChannels.value.firstOrNull { it.key == c.key } ?: c }
}
