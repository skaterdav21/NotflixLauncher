package com.nuvio.tv.livetv.data

import android.util.Log
import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveTvLoadReport as LIVE_REPORT
import com.nuvio.tv.livetv.model.LiveTvSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import com.nuvio.tv.livetv.data.LiveTvRepository.EpgTarget
import com.nuvio.tv.livetv.data.LiveTvRepository.GuidePreRead
import com.nuvio.tv.livetv.data.LiveTvRepository.Companion.HOUR
import com.nuvio.tv.livetv.data.LiveTvRepository.Companion.TAG

/**
 * What Assign EPG needs when the stored guide was used: only the guides' channel lists. It
 * used to read every guide again here (minutes on big guides, "Reading guide…" as soon as
 * Assign EPG opened), but the automatic matches come from the stored guide and the channel
 * lists are saved or read on their own, which is all Assign EPG uses.
 */
fun LiveTvRepository.ensureEpgDetails() {
    if (!epgDetailsPending) return
    epgDetailsPending = false
    ensureSourceLists()
}
internal fun LiveTvRepository.liveGuideKeys(): Set<String> {
    val chans = _channels.value
    val mapped = mappedGuideKeys()
    liveGuideKeysCache?.let { (c, m, live) -> if (c === chans && m === mapped) return live }
    val live = mapped.intersect(chans.mapTo(HashSet(chans.size * 2)) { it.key })
    liveGuideKeysCache = Triple(chans, mapped, live)
    return live
}
internal fun LiveTvRepository.mappedGuideKeys(): Set<String> {
    val revision = guideDb.changes
    mappedGuideCache?.takeIf { it.first == revision }?.let { return it.second }
    val keys = guideDb.mappedChannels()
    if (guideDb.changes == revision) mappedGuideCache = revision to keys
    return keys
}
internal fun LiveTvRepository.pinnedGuideWindows(): Map<String, List<GuideRangeCache.Window>> = buildMap {
    listOfNotNull(scheduleWindow.current(), catchupWindow.current()).forEach { selection ->
        put(selection.channel, get(selection.channel).orEmpty() + selection.window)
    }
}
/** Called under [rangeMutex], after changing the baseline or optional browsed hours. */
internal fun LiveTvRepository.retainGuideRanges(programs: Map<String, List<EpgProgram>>, trimBase: Boolean = false): Map<String, List<EpgProgram>> {
    val viewport = guideViewport
    val kept = guideRangeCache.retain(programs, noBaseWindow,
        viewport.keys, viewport.window, trimBase, guideNowNext.programs(), pinnedGuideWindows())
    fullRangeChannels.removeAll(kept.incomplete)
    return kept.programs
}
/** A complete now/next projection, merged with valid extra hours; called under [rangeMutex]. */
internal fun LiveTvRepository.publishGuideBase(read: Map<String, List<EpgProgram>>, keep: Map<String, List<EpgProgram>> = _programs.value) {
    val viewport = guideViewport
    val retained = guideRangeCache.mergeBase(read, keep, noBaseWindow,
        viewport.keys, viewport.window, read, pinnedGuideWindows())
    fullRangeChannels.removeAll(retained.incomplete)
    _programs.value = retained.programs
}
internal suspend fun LiveTvRepository.guideClock() = System.currentTimeMillis() - prefs.currentSettings().epgOffsetMinutes * 60_000L
internal fun LiveTvRepository.priorityKeys(): List<String> =
    runCatching { priorityFile.readLines().filter { it.isNotBlank() } }.getOrDefault(emptyList())
/** Optional browsing reads release their cursor if a movie starts, then retry on return. */
internal suspend fun LiveTvRepository.browsingRange(
    fromMs: Long,
    toMs: Long,
    light: Boolean,
    channels: Collection<String>? = null
): Map<String, List<EpgProgram>>? = try {
    BackgroundWork.browsingRead { checkpoint ->
        guideDb.range(fromMs, toMs, light = light, channels = channels, checkpoint = checkpoint)
    }
} catch (cancelled: kotlinx.coroutines.CancellationException) {
    throw cancelled
} catch (failure: Exception) {
    Log.w(TAG, "Couldn't read browsing listings", failure)
    null
}
internal suspend fun LiveTvRepository.browsingNowNext(at: Long, keys: Collection<String>, pre: GuidePreRead? = null): Map<String, List<EpgProgram>>? = try {
    val reusable = if (pre == null || at < pre.at || at - pre.at >= 5 * 60_000L) emptyList()
        else pre.keys.filter { key -> pre.window[key]?.firstOrNull()?.let { it.stopMs > at } ?: true }
    BackgroundWork.browsingRead { checkpoint ->
        guideDb.nowNext(at, channels = keys, reusableChannels = reusable,
            reuse = pre?.window.orEmpty(), reuseRevision = pre?.revision ?: -1, checkpoint = checkpoint)
    }
} catch (cancelled: kotlinx.coroutines.CancellationException) {
    throw cancelled
} catch (failure: Exception) {
    Log.w(TAG, "Couldn't read now and next", failure)
    null
}
internal suspend fun LiveTvRepository.loadBaseChannels(keys: List<String>) {
    val token = guideShowing.get()
    val at = guideClock()
    val live = liveGuideKeys()
    val request = rangeMutex.withLock {
        guideNowNext.retainKeys(live)
        val missing = guideNowNext.due(keys.filter { it in live }, at)
        if (missing.isEmpty()) null else guideNowNext.request(missing, at)
    }
    if (request == null) return
    val got = browsingNowNext(at, request.keys) ?: return
    rangeMutex.withLock {
        if (token != guideShowing.get()) return
        guideNowNext.record(request, got)
        publishGuideBase(guideNowNext.programs())
    }
}
/** Loads these channels' listings straight away if they aren't loaded yet (the group you open). */
fun LiveTvRepository.loadChannelsNow(keys: List<String>) {
    if (!guideInDb || keys.isEmpty()) return
    scope.launch(Dispatchers.IO) {
        loadBaseChannels(guideKeysFor(keys))
    }
}
/** Remembers which channels to load first next time, and loads them now if needed. */
fun LiveTvRepository.rememberPriority(keys: List<String>) {
    // The saved list is one tag per line, and a copy's tag contains a line break: originals only.
    val list = keys.map { ChannelPlacement.baseKeyOf(it) }.distinct().take(600)
    if (list.isEmpty()) return
    scope.launch(Dispatchers.IO) {
        runCatching { priorityFile.writeText(list.joinToString("\n")) }
        if (!guideInDb) return@launch
        loadBaseChannels(guideKeysFor(keys))
    }
}
internal suspend fun LiveTvRepository.preReadGuide(): GuidePreRead? = runCatching {
    val at = guideClock()
    val fp = guideDb.fingerprint() ?: return@runCatching null
    val mapped = mappedGuideKeys()
    val keys = priorityKeys().filter { it in mapped }
    val revision = guideDb.changes
    val window = if (keys.isEmpty()) emptyMap() else guideDb.nowNext(at, channels = keys)
    GuidePreRead(fp, at, keys, revision, window)
}.getOrNull()
/**
 * Opening Live TV: if the guide database matches the current guide and channels, show the
 * channels you were last looking at straight away (read ahead, now/next), then fill in all
 * the others in the background. Instant, however big the guide is.
 *
 * When it doesn't match (a guide file or playlist changed since it was stored, often an update
 * cut short when the app was closed), the stored guide is still shown as it was, and false
 * tells the caller to bring it up to date in the background. It used to be left out until
 * then, so the guide stayed empty for minutes and every start looked like a full reload.
 * [alreadyShown]: the stored guide is on screen already (see [rebuildLocked]).
 */
internal suspend fun LiveTvRepository.loadGuideFromDb(settings: LiveTvSettings, targets: List<EpgTarget>, pre: GuidePreRead?, alreadyShown: Boolean = false): Boolean = withContext(Dispatchers.IO) {
    if (_channels.value.isEmpty()) return@withContext false
    runCatching { savedGuideFile.delete() } // the old single-file copy isn't used any more
    val expected = guideFingerprint(settings, targets)
    val stored = pre?.fingerprint ?: runCatching { guideDb.fingerprint() }.getOrNull()
    if (stored != expected || guideDb.hasPendingTitleMigration()) {
        LIVE_REPORT.add(when (stored) {
            null -> "No stored guide yet"
            expected -> "Stored guide has XMLTV titles still to read"
            else -> "Stored guide out of date: ${fingerprintDiff(stored, expected)}"
        })
        if (stored != null && !alreadyShown && showStoredGuide(pre, checkGaps = false, targets = targets)) {
            LIVE_REPORT.add("Stored guide shown as it was while it's brought up to date")
        }
        return@withContext false
    }
    if (!alreadyShown) showStoredGuide(pre, checkGaps = true, targets = targets)
    true
}
/**
 * Puts the stored guide on screen: priority channels first, then every channel's now/next
 * in the background without rereading priority aliases. [checkGaps]: the
 * stored guide is up to date, so look out for one that ran out (see below).
 */
internal suspend fun LiveTvRepository.showStoredGuide(pre: GuidePreRead?, checkGaps: Boolean, targets: List<EpgTarget>): Boolean = withContext(Dispatchers.IO) {
    if (_channels.value.isEmpty()) return@withContext false
    val at = pre?.at ?: guideClock()
    // A guide already on screen (shown out of date a moment ago) stays until the new one is
    // read, rather than dropping to just the first channels for a moment.
    val replacing = _programs.value.isNotEmpty()
    val first = pre?.window.orEmpty()
    val token = guideShowing.incrementAndGet()
    rangeBusy.set(token)
    if (!replacing) _programs.value = first
    browseRangeJob?.cancel()
    fullRangeJob?.cancel()
    rangeMutex.withLock {
        guideRangeCache.clear()
        guideNowNext.clear()
        if (pre != null) guideNowNext.record(pre.keys, first, at)
        fullRangeChannels.clear()
    }
    _autoMatches.value = runCatching { guideDb.autoMatches() }.getOrDefault(_autoMatches.value)
    guideInDb = true
    storedGuideMode.value = true
    lightPrograms = true
    epgDetailsPending = true
    _guideGeneration.value++
    LIVE_REPORT.add("First channels' listings ready: ${first.size} channels")
    // Everything else (short form), in the background.
    scope.launch(BackgroundWork.reads) {
      try {
        val t0 = System.currentTimeMillis()
        val keys = liveGuideKeys()
        val queryAt = guideClock()
        val request = rangeMutex.withLock { guideNowNext.request(keys, queryAt) }
        // Priority aliases reuse the first read, including an empty result. Every other
        // guide identity is read only once; no overlapping all-channel 5h/21h passes.
        val near = browsingNowNext(queryAt, keys, pre) ?: return@launch
        rangeMutex.withLock {
            // A newer guide went on screen meanwhile (an update finished): this read is old.
            if (token != guideShowing.get()) return@launch
            // Replacing an out-of-date guide: only what was read from this one is kept.
            val extraKeys = guideRangeCache.channels()
            val keep = if (replacing) first + _programs.value.filterKeys { it in extraKeys } else _programs.value
            guideNowNext.retainKeys(keys)
            guideNowNext.record(request, near)
            publishGuideBase(guideNowNext.programs(), keep)
        }
        LIVE_REPORT.add("Now and next ready for all channels: ${near.size} in ${System.currentTimeMillis() - t0} ms")
        if (!checkGaps) return@launch
        // The stored guide has nothing for now or the next hours (it was stored empty, or
        // all of it has run out): it was still taken as up to date, so the guide stayed
        // empty until a playlist or guide changed. Match the guide files again now (and
        // download them again if they're old too).
        // Same when it only ran out for many of the channels (not all of them): the guide
        // was used as up to date and those channels stayed empty until Update was pressed.
        val matched = _autoMatches.value.keys
        val missing = matched.count { _programs.value[it].isNullOrEmpty() }
        // At most once every 3 hours (a download, even an unchanged one, resets the file's
        // date), so a guide that simply has no listings for many channels isn't fetched at every start.
        val checkedRecently = targets.none { System.currentTimeMillis() - epgFile(it.fileId).lastModified() > 3 * HOUR }
        // And once per run of the app: a provider whose guide simply lacks many channels would
        // otherwise have the whole guide downloaded and read again every few hours, which
        // makes the app crawl while it works.
        if (!holeRefreshTried && !checkedRecently && _programs.value.isNotEmpty() && matched.size >= 20 && missing * 100 > matched.size * 15 && targets.isNotEmpty()) {
            holeRefreshTried = true
            guideHoles = true
            LIVE_REPORT.add("Stored guide has no listings now for $missing of ${matched.size} matched channels: updating the guides")
            scope.launch { runCatching { refreshStale() } }
        }
        if (_programs.value.isEmpty() && _channels.value.isNotEmpty() && targets.isNotEmpty()) {
            storedGuideEmpty = true
            // Also download the guides whole (not "only if changed"): a guide file that stopped
            // refreshing kept being matched again and again, still empty. At most every 3 hours.
            guideHoles = !checkedRecently
            LIVE_REPORT.add("Stored guide has no listings for now: reading the guides again")
            scope.launch { runCatching { refreshStale() } }
        }
      } finally {
        if (rangeBusy.compareAndSet(token, 0)) {
            pendingRange?.let { (f, t) -> pendingRange = null; ensureRange(f, t) }
        }
      }
    }
    true
}
/** One show's full details (description, cast…), from the stored guide. */
suspend fun LiveTvRepository.programDetails(channelKey: String, startMs: Long): EpgProgram? = withContext(Dispatchers.IO) {
    if (channelKey.startsWith("list:")) com.nuvio.tv.livetv.lists.ListChannels.schedule(channelKey).firstOrNull { it.startMs == startMs }
    else if (!guideInDb) null else runCatching { guideDb.program(guideKeyFor(channelKey), startMs) }.getOrNull()
}
/** Search reads its full requested window from SQLite, independent of the browsing cache. */
/** Every airing of shows whose title contains [query] (see EpgDatabase.titleAirings). */
suspend fun LiveTvRepository.searchAirings(query: String, channelKeys: List<String>, fromMs: Long, toMs: Long, limit: Int): List<Pair<String, EpgProgram>> =
    withContext(Dispatchers.IO) {
        if (query.isBlank() || channelKeys.isEmpty()) return@withContext emptyList()
        // Asked by spot tag, answered by spot tag; listings are read by original tag.
        val askedByGuide = channelKeys.groupBy { guideKeyFor(it) }
        if (guideInDb) try {
            val found = BackgroundWork.browsingRead { checkpoint ->
                guideDb.titleAirings(fromMs, toMs, query, askedByGuide.keys.toList(), limit, checkpoint)
            }
            return@withContext found.flatMap { (guideKey, p) -> askedByGuide[guideKey].orEmpty().map { it to p } }
                .sortedBy { it.second.startMs }.take(limit)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Log.w(TAG, "Couldn't search stored listings", failure)
        }
        val loaded = _programs.value
        channelKeys.asSequence().flatMap { key ->
            loaded[guideKeyFor(key)].orEmpty().asSequence()
                .filter { it.stopMs > fromMs && it.startMs < toMs && it.title.contains(query, ignoreCase = true) }
                .map { key to it }
        }.sortedBy { it.second.startMs }.take(limit).toList()
    }
suspend fun LiveTvRepository.searchListings(query: String, channelKeys: Collection<String>, fromMs: Long, toMs: Long): Map<String, EpgProgram> =
    withContext(Dispatchers.IO) {
        if (query.isBlank() || channelKeys.isEmpty()) return@withContext emptyMap()
        val askedByGuide = channelKeys.groupBy { guideKeyFor(it) }
        if (guideInDb) try {
            val found = BackgroundWork.browsingRead { checkpoint ->
                guideDb.titleMatches(fromMs, toMs, query, askedByGuide.keys, checkpoint)
            }
            return@withContext buildMap {
                found.forEach { (guideKey, p) -> askedByGuide[guideKey].orEmpty().forEach { put(it, p) } }
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Log.w(TAG, "Couldn't search stored listings", failure)
        }
        buildMap {
            channelKeys.forEach { key ->
                _programs.value[guideKeyFor(key)]?.firstOrNull {
                    it.stopMs > fromMs && it.startMs < toMs && it.title.contains(query, ignoreCase = true)
                }?.let { put(key, it) }
            }
        }
    }
/** True while the guide is being read in bulk (start-up): other big guide searches wait for it. */
fun LiveTvRepository.guideReadBusy(): Boolean = rangeBusy.get() != 0
