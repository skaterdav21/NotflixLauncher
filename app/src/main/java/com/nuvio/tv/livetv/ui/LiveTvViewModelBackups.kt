package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.R
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.livetv.model.LiveChannel
import kotlinx.coroutines.flow.first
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

/**
 * Switches from a channel that won't play to another one with the same name (a different
 * group or playlist: "US: ESPN HD" / "ESPN Backup"), other playlists first. Each one is tried
 * once; when none are left it stops and the channel shows its error as before.
 */
internal fun LiveTvViewModel.switchToBackup(failedKey: String, canTry: (LiveChannel) -> Boolean): Boolean {
    if (!settings.value.autoBackupChannel) return false
    val failed = playback.playingChannel?.takeIf { it.key == failedKey }
        ?: channelByKey(failedKey) ?: return false
    val pick = backupsFor(failed).firstOrNull { it.key != failedKey && canTry(it) } ?: return false
    com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Channel ${failed.name} won't play: switched to ${pick.name} (${pick.group})")
    com.nuvio.tv.livetv.record.LiveTvNotice.show(repository.text(R.string.iptv_live_notice_switched_backup, failed.name, pick.name, pick.group))
    previewBackup(pick, failed)
    return true
}
/**
 * The bar's backup button: [ch] first, then every other channel with the same name (quality and
 * backup notes ignored, see [backupName]), other playlists first. Hidden channels and groups are
 * included; locked groups and other local stations ("FOX (WNYW)" vs "FOX (KTTV)") are not.
 * Empty when there are no others.
 */
fun LiveTvViewModel.backupsFor(ch: LiveChannel): List<LiveChannel> {
    val baseKey = ChannelPlacement.baseKeyOf(ch.key)
    uiState.value.stations?.let { stations ->
        val feeds = stations.backups(ch.key) ?: return emptyList()
        val others = feeds.filter { it.key != baseKey && guideBackupLanguage(it) }
            .mapNotNull { channelByKey(it.key) }.filter(::canOfferAsBackup)
        return if (others.isEmpty()) emptyList() else listOf(ch) + others
    }
    val candidates = hooks.backupCandidates(ch.name)
    if (candidates.isEmpty()) return emptyList()
    val s = settings.value
    val locked = userState.value.lockedGroups
    val note = stationNote(ch.name)
    val others = candidates.asSequence()
        .filter { it.key != baseKey }
        .filter(::guideBackupLanguage)
        .filter { c -> val b = stationNote(c.name); note == null || b == null || note == b }
        .filter { !com.nuvio.tv.livetv.parental.ParentalControls.isLocked(it.groupId, it.group, s, locked) }
        .distinctBy { it.key }
        .sortedBy { if (it.sourceId != ch.sourceId) 0 else 1 }
        .toList()
    return if (others.isEmpty()) emptyList() else listOf(ch) + others
}
internal fun LiveTvViewModel.guideBackupLanguage(ch: LiveChannel): Boolean {
    return guideFilters.value.matchesLanguage(ch.name, ch.group, ch.guideLanguage)
}
/** Backup lists: false for channels in a locked group (as in [backupsFor]). */
fun LiveTvViewModel.canOfferAsBackup(ch: LiveChannel): Boolean =
    !com.nuvio.tv.livetv.parental.ParentalControls.isLocked(ch.groupId, ch.group, settings.value, userState.value.lockedGroups)
internal suspend fun LiveTvViewModel.watchStationFeeds(key: String, feeds: List<LiveChannel>, onResults: (Map<String, com.nuvio.tv.livetv.sports.probe.SportsProbeResult>) -> Unit) {
    if (feeds.size < 2) return
    val probe = guideProbe ?: guideProbeProvider.get().bindGuide(viewModelScope) { id ->
        channelStore.displayedChannel(id)
    }.also { guideProbe = it }
    val owner = Any()
    guideProbeOwner = owner
    probe.open(key, feeds, automatic = true)
    try {
        probe.results.collect { onResults(it) }
    } finally {
        if (guideProbeOwner === owner) {
            guideProbeOwner = null
            probe.close(key)
        }
    }
}
/** Wait for the probe to give up the provider connection before opening the exact feed. */
internal suspend fun LiveTvViewModel.prepareStationFeed(stationKey: String, key: String): LiveChannel? {
    val feed = uiState.value.alternatives(stationKey).firstOrNull { it.key == key } ?: return null
    val probe = guideProbe
    val allowed = probe?.playbackGuard(feed)
    probe?.stopAndJoin()
    if (!settings.value.groupDuplicateChannels || allowed?.invoke() == false || !canOfferAsBackup(feed)) return null
    return feed.takeIf { it in uiState.value.alternatives(stationKey) }
}
