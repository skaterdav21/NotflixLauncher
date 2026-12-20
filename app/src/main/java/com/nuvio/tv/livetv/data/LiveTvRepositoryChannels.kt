package com.nuvio.tv.livetv.data

import android.util.Log
import com.nuvio.tv.R
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.livetv.model.CatchupInfo
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvLoadReport as LIVE_REPORT
import com.nuvio.tv.livetv.model.PlaylistSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.util.zip.GZIPInputStream
import com.nuvio.tv.livetv.data.LiveTvRepository.Reusable
import com.nuvio.tv.livetv.data.LiveTvRepository.Companion.CHANNELS_CACHE_VERSION
import com.nuvio.tv.livetv.data.LiveTvRepository.Companion.TAG

/** Which parts of a saved copy's fingerprint differ (for the start-up report). */
internal fun LiveTvRepository.fingerprintDiff(old: String, new: String): String {
    val a = old.split('|', ',').toSet()
    val b = new.split('|', ',').toSet()
    val changed = (b - a).take(4).joinToString("; ") { it.take(60) }
    return if (changed.isBlank()) "format changed" else "changed: $changed"
}

// ---------------------------------------------------------------- saved channel list
/** Everything the channel list is built from; a different value means it must be re-read. */
internal suspend fun LiveTvRepository.channelsFingerprint(
    playlists: List<PlaylistSource>? = null
): String {
    val sb = StringBuilder().append(CHANNELS_CACHE_VERSION).append('|')
    (playlists ?: prefs.currentPlaylists().filter { it.liveEnabled }).forEach { pl ->
        sb.append(playlistSegment(pl)).append(',')
    }
    return sb.toString()
}
/** One playlist's part of [channelsFingerprint]: the same value means its channels are unchanged. */
internal suspend fun LiveTvRepository.playlistSegment(pl: PlaylistSource): String {
    val f = playlistFile(pl.id)
    val sb = StringBuilder()
    sb.append(pl.id).append(':').append(pl.name.hashCode()).append(':').append(pl.effectiveUserAgent.hashCode())
        .append(':').append(f.length()).append(':').append(contentStamp(f))
    // M3U links: the chosen stream format changes the channel links (Auto adds nothing,
    // so lists saved before this setting existed stay valid).
    if (!pl.hasCatalog && pl.streamFormat != "auto") sb.append(":fmt=").append(pl.streamFormat)
    if (pl.isStalker) sb.append(":stalker=").append(pl.stalkerConfig?.let { com.nuvio.tv.livetv.stalker.StalkerGateway.configIdentity(it) } ?: "invalid")
    // Stray entries are left out unless that's switched off. Only "off" is added, so lists
    // saved before this setting existed stay valid (they're cleaned at the next update).
    if (!pl.isStalker && !prefs.currentSettings().hideStrayEntries) sb.append(":stray=off")
    // Playlist reading version: changing it makes each playlist read once more after an
    // update, so channels saved by an older version pick up what it couldn't read (the
    // newer Kodi DRM lines). The saved list still shows right away while that happens.
    if (!pl.isStalker) sb.append(":read=2")
    return sb.toString()
}
/**
 * Saved channel list, format 3: not zipped (unzipping cost more than reading a slightly
 * bigger file on TV boxes), and text that repeats across channels (playlist, group,
 * catch-up type) stored once and referred to by number. Faster to read, less memory.
 */
internal suspend fun LiveTvRepository.loadSavedChannels(): Boolean = withContext(Dispatchers.IO) {
    runCatching { File(baseDir, "channels_cache.bin").delete() } // the old zipped format
    val file = savedChannelsFile
    if (!file.exists()) return@withContext false
    val livePlaylists = prefs.currentPlaylists().filter { it.liveEnabled }
    val expected = channelsFingerprint(livePlaylists)
    runCatching {
        java.io.DataInputStream(java.io.BufferedInputStream(file.inputStream(), 256 * 1024)).use { input ->
            val stored = input.readUTF()
            // Out of date: only the playlists that changed are read again (see
            // [buildChannels]); the others' channels are taken from here as they are.
            val outdated = stored != expected
            if (outdated) {
                LIVE_REPORT.add("Saved channel list out of date: ${fingerprintDiff(stored, expected)}")
                if (stored.substringBefore('|').toIntOrNull() !in 8..CHANNELS_CACHE_VERSION) return@withContext false
            }
            val storedVersion = stored.substringBefore('|').toInt()
            val epg = HashMap<String, List<String>>()
            repeat(input.readInt()) {
                val id = input.readUTF()
                epg[id] = List(input.readInt()) { input.readUTF() }
            }
            val table = Array(input.readInt()) { input.readUTF() }
            fun shared(): String = table[input.readInt()]
            fun opt(): String? = if (input.readBoolean()) input.readUTF() else null
            val count = input.readInt()
            val list = ArrayList<LiveChannel>(count)
            // Channels from a playlist that's turned off (a list saved while one was being
            // switched off): left out, and the saved copy is put right.
            val liveIds = livePlaylists.mapTo(HashSet()) { it.id }
            var strayFound = false
            repeat(count) {
                val key = input.readUTF()
                val sourceId = shared()
                val sourceName = shared()
                val name = input.readUTF()
                val tvgId = opt()
                val tvgName = opt()
                val logo = opt()
                val groupId = shared()
                val group = shared()
                val number = input.readInt()
                val autoNumber = input.readBoolean()
                val url = input.readUTF()
                val headerCount = input.readInt()
                val headers: Map<String, String> = if (headerCount == 0) emptyMap()
                else HashMap<String, String>(headerCount * 2).apply { repeat(headerCount) { put(shared(), input.readUTF()) } }
                val catchup = if (input.readBoolean()) CatchupInfo(shared(), opt(), input.readInt(), input.readDouble()) else null
                val drm = if (input.readBoolean()) {
                    val scheme = shared()
                    val license = input.readUTF()
                    val lh = HashMap<String, String>().apply { repeat(input.readInt()) { put(input.readUTF(), input.readUTF()) } }
                    com.nuvio.tv.livetv.model.DrmInfo(scheme, license, lh, opt())
                } else null
                val tvgShift = input.readInt()
                val stalkerRef = if (storedVersion >= 9) opt()?.let(com.nuvio.stalker.StalkerStreamRef::decode) else null
                val guideLanguage = if (storedVersion >= 10) opt() else null
                if (sourceId !in liveIds) strayFound = true
                else list += LiveChannel(key, sourceId, sourceName, name, tvgId, tvgName, logo, groupId, group,
                    number, url, headers, catchup, drm, tvgShift, autoNumber, stalkerRef, guideLanguage = guideLanguage)
            }
            embeddedEpgUrls.clear()
            embeddedEpgUrls.putAll(epg.filterKeys { it in liveIds })
            if (outdated || strayFound) {
                if (strayFound && !outdated) LIVE_REPORT.add("Saved channel list had channels from a turned-off playlist: taking them out")
                // Kept for [buildChannels] (it reuses the playlists that haven't changed and
                // lets go of this straight after), stream links included for renamed channels.
                // Older rows are still displayed, but their cached playlist files need
                // parsing once more to populate the newly stored metadata.
                val savedSegments = if (storedVersion >= 10) segmentsOf(stored) else emptyMap()
                reusable = Reusable(list, savedSegments)
                // Shown as it is in the meantime: the channels (and the stored guide) are on
                // screen straight away while the playlists that changed are read again,
                // instead of an empty Live TV until that's done. (An update cut short, for
                // one, left the saved list out of date and every start looked like a reload.)
                if (list.isNotEmpty()) {
                    loadGroupOrder()
                    _channels.value = list
                    builtSegments = savedSegments
                }
                return@withContext false
            }
            loadGroupOrder()
            _channels.value = list
            builtSegments = segmentsOf(stored)
            true
        }
    }.getOrElse {
        Log.w(TAG, "Saved channel list unreadable", it)
        reusable = null
        false
    }
}
/** Splits a fingerprint into each playlist's part, by playlist id. */
internal fun LiveTvRepository.segmentsOf(fingerprint: String): Map<String, String> =
    fingerprint.substringAfter('|').split(',').filter { it.isNotBlank() }.associateBy { it.substringBefore(':') }
internal suspend fun LiveTvRepository.saveChannels() = withContext(BackgroundWork.cpu()) {
    // Labelled with the playlists the list was actually read from, not the ones on now: a
    // playlist switched on or off while it was being read makes the next start read again.
    val fingerprint = CHANNELS_CACHE_VERSION.toString() + "|" + builtSegments.values.joinToString("") { "$it," }
    runCatching {
        val list = _channels.value
        // Text shared by many channels, stored once.
        val index = LinkedHashMap<String, Int>()
        fun id(v: String): Int = index.getOrPut(v) { index.size }
        list.forEach { c ->
            id(c.sourceId); id(c.sourceName); id(c.groupId); id(c.group)
            c.headers.keys.forEach { id(it) }
            c.catchup?.let { id(it.type) }
            c.drm?.let { id(it.scheme) }
        }
        val tmp = File(baseDir, "channels_cache3.tmp")
        java.io.DataOutputStream(java.io.BufferedOutputStream(tmp.outputStream(), 256 * 1024)).use { out ->
            fun opt(v: String?) { out.writeBoolean(v != null); if (v != null) out.writeUTF(v) }
            out.writeUTF(fingerprint)
            out.writeInt(embeddedEpgUrls.size)
            embeddedEpgUrls.forEach { (eid, urls) -> out.writeUTF(eid); out.writeInt(urls.size); urls.forEach { out.writeUTF(it) } }
            out.writeInt(index.size)
            index.keys.forEach { out.writeUTF(it) }
            out.writeInt(list.size)
            list.forEach { c ->
                out.writeUTF(c.key)
                out.writeInt(index.getValue(c.sourceId)); out.writeInt(index.getValue(c.sourceName))
                out.writeUTF(c.name)
                opt(c.tvgId); opt(c.tvgName); opt(c.logo)
                out.writeInt(index.getValue(c.groupId)); out.writeInt(index.getValue(c.group))
                out.writeInt(c.number)
                out.writeBoolean(c.autoNumber)
                out.writeUTF(c.url)
                out.writeInt(c.headers.size)
                c.headers.forEach { (k, v) -> out.writeInt(index.getValue(k)); out.writeUTF(v) }
                out.writeBoolean(c.catchup != null)
                c.catchup?.let { cu -> out.writeInt(index.getValue(cu.type)); opt(cu.source); out.writeInt(cu.days); out.writeDouble(cu.correctionHours) }
                out.writeBoolean(c.drm != null)
                c.drm?.let { d ->
                    out.writeInt(index.getValue(d.scheme)); out.writeUTF(d.license)
                    out.writeInt(d.licenseHeaders.size); d.licenseHeaders.forEach { (k, v) -> out.writeUTF(k); out.writeUTF(v) }
                    opt(d.manifestType)
                }
                out.writeInt(c.tvgShiftMinutes)
                opt(c.stalkerRef?.encode())
                opt(c.guideLanguage)
            }
        }
        if (!tmp.renameTo(savedChannelsFile)) { tmp.copyTo(savedChannelsFile, overwrite = true); tmp.delete() }
    }.onFailure { Log.w(TAG, "Couldn't save the channel list", it) }
}

// ---------------------------------------------------------------- saved guide
internal fun LiveTvRepository.saveSkipped(keys: Set<String>) {
    guideSkipped = keys
    runCatching {
        val tmp = File(baseDir, skippedFile.name + ".tmp")
        java.io.DataOutputStream(java.io.BufferedOutputStream(java.util.zip.GZIPOutputStream(tmp.outputStream()))).use { out ->
            out.writeInt(keys.size)
            keys.forEach { out.writeUTF(it) }
        }
        if (!tmp.renameTo(skippedFile)) { tmp.copyTo(skippedFile, overwrite = true); tmp.delete() }
    }
}
/** Null for a guide stored before channels were left out (it has everything). */
internal fun LiveTvRepository.loadSkipped(): Set<String>? = guideSkipped ?: runCatching {
    if (!skippedFile.exists()) return@runCatching null
    java.io.DataInputStream(java.io.BufferedInputStream(java.util.zip.GZIPInputStream(skippedFile.inputStream()))).use { input ->
        HashSet<String>().apply { repeat(input.readInt()) { add(input.readUTF()) } }
    }
}.getOrNull()?.also { guideSkipped = it }
/** Follows hiding and showing groups and channels (in any profile) once the guide is loaded. */
internal fun LiveTvRepository.watchHidden() {
    if (hiddenWatch != null) return
    hiddenWatch = scope.launch {
        prefs.hiddenEverywhere.collectLatest {
            delay(2_000) // a few changes in a row are handled together
            // Once started, finished (a newer change waits its turn instead of cutting it short).
            withContext(kotlinx.coroutines.NonCancellable) { mutex.withLock { syncHidden() } }
        }
    }
}
/**
 * Keeps the stored guide in step with what's hidden everywhere:
 *  - newly hidden channels: their listings are deleted (nothing is read);
 *  - channels shown again: the guide is read from the saved guide files, so they get listings.
 */
internal suspend fun LiveTvRepository.syncHidden() = withContext(Dispatchers.IO) {
    if (!guideInDb) return@withContext
    val channels = _channels.value
    if (channels.isEmpty()) return@withContext
    val hidden = prefs.currentHiddenEverywhere()
    val nowHidden = channels.filter { hidden.hides(it.key, it.groupId) }.mapTo(HashSet()) { it.key }
    val skipped = loadSkipped() ?: emptySet() // older guides stored every channel
    val keys = channels.mapTo(HashSet()) { it.key }
    val shownAgain = skipped.filter { it in keys && it !in nowHidden }
    if (shownAgain.isNotEmpty()) {
        LIVE_REPORT.add("Guide: ${shownAgain.size} channels shown again, reading their listings")
        setStatus(loading = true, message = statusText(R.string.iptv_repository_status_updating_guide))
        buildPrograms(prefs.currentSettings(), collectEpgTargets())
        _status.value = LiveTvStatus(loading = false, loadedOnce = true)
        return@withContext
    }
    val newlyHidden = nowHidden - skipped
    if (newlyHidden.isEmpty()) return@withContext
    runCatching { guideDb.deleteChannels(newlyHidden) }.onFailure { Log.w(TAG, "Couldn't drop hidden listings", it) }
    rangeMutex.withLock {
        guideShowing.incrementAndGet()
        rangeBusy.set(0)
        guideNowNext.removeAll(newlyHidden)
        guideRangeCache.removeAll(newlyHidden)
        fullRangeChannels.removeAll(newlyHidden)
        _programs.value = _programs.value - newlyHidden
    }
    _guideGeneration.value++
    saveSkipped(skipped.filterTo(HashSet()) { it in keys } + newlyHidden)
    scheduleCompact()
}
/**
 * A channel renamed in the playlist (by the provider or a playlist editor) gets a new key.
 * This moves favorites, hidden channels, groups you made, renames, guide choices and so on
 * over to it (see [RenamedChannels]). [before]: each channel's stream link before the
 * playlists were read again, null when there's no earlier list. Without one, any channel can
 * be the match, so that's only done once per TV (for channels renamed before this existed).
 */
internal suspend fun LiveTvRepository.carryOverRenamedChannels(before: Map<String, String>?, now: List<LiveChannel>) {
    runCatching {
        if (now.isEmpty()) return
        val firstTime = !prefs.renamedChannelsChecked()
        if (before == null && !firstTime) return
        val current = now.mapTo(HashSet(now.size * 2)) { it.key }
        val lost = prefs.channelKeysInUse().filter { it !in current }
        val moves = RenamedChannels.match(lost, now, before.orEmpty(), onlyNew = !firstTime)
        if (moves.isNotEmpty()) {
            prefs.moveChannelKeys(moves)
            LIVE_REPORT.add("Renamed channels: settings moved over for ${moves.size}")
        }
        if (firstTime) prefs.setRenamedChannelsChecked()
    }.onFailure { Log.w(TAG, "Carrying settings over to renamed channels failed", it) }
}
/** "Adding channels from …" for playlists just added, or null when none were. */
internal fun LiveTvRepository.addingMessage(names: List<String>): String? = when (names.size) {
    0 -> null
    1 -> statusText(R.string.iptv_repository_status_adding_playlist, names[0])
    else -> context.withAppLocale().resources.getQuantityString(R.plurals.iptv_repository_status_adding_playlists, names.size, names.size)
}
