package com.nuvio.tv.livetv.data

import androidx.compose.foundation.layout.size
import kotlinx.coroutines.delay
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
import com.nuvio.stalker.streamUsableGuide
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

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
    val live = HashSet<String>(mapped.size)
    for (channel in chans) if (channel.key in mapped) live += channel.key
    if (!PlaybackMemory.compact.value) liveGuideKeysCache = Triple(chans, mapped, live)
    return live
}
internal fun LiveTvRepository.mappedGuideKeys(): Set<String> {
    val revision = guideDb.changes
    mappedGuideCache?.takeIf { it.first == revision }?.let { return it.second }
    val keys = guideDb.mappedChannels()
    if (guideDb.changes == revision && !PlaybackMemory.compact.value) mappedGuideCache = revision to keys
    return keys
}
internal fun LiveTvRepository.pinnedGuideWindows(): Map<String, List<GuideRangeCache.Window>> = buildMap {
    listOfNotNull(scheduleWindow.current(), catchupWindow.current()).forEach { selection ->
        put(selection.channel, get(selection.channel).orEmpty() + selection.window)
    }
}
/** Called under [rangeMutex], after changing the baseline or optional browsed hours. */
internal fun LiveTvRepository.retainGuideRanges(
    programs: Map<String, List<EpgProgram>>,
    trimBase: Boolean = false,
    trimKeys: Collection<String>? = null,
): Map<String, List<EpgProgram>> {
    val viewport = guideViewport
    val kept = guideRangeCache.retain(programs, noBaseWindow,
        viewport.keys, viewport.window, trimBase, guideNowNext::programsFor, pinnedGuideWindows(), trimKeys = trimKeys)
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
internal suspend fun LiveTvRepository.browsingNowNext(
    at: Long,
    keys: Collection<String>,
    pre: GuidePreRead? = null,
    generation: Int? = null,
): Map<String, List<EpgProgram>>? = try {
    val reusable = if (pre == null || at < pre.at || at - pre.at >= 5 * 60_000L) emptyList()
        else pre.keys.filter { key -> pre.window[key]?.firstOrNull()?.let { it.stopMs > at } ?: true }
    BackgroundWork.browsingRead(discardOnTrim = true) { checkpoint ->
        guideDb.nowNext(at, channels = keys, reusableChannels = reusable,
            reuse = pre?.window.orEmpty(), reuseRevision = pre?.revision ?: -1) {
            if (generation != null && generation != guideShowing.get()) {
                throw BackgroundWork.ProjectionReleased()
    }
            checkpoint()
        }
    }
} catch (_: BackgroundWork.ProjectionReleased) {
    // Discard just this read. Home's clock and selection collectors still own their jobs.
    null
} catch (cancelled: kotlinx.coroutines.CancellationException) {
    throw cancelled
} catch (failure: Exception) {
    Log.w(TAG, "Couldn't read now and next", failure)
    null
}
internal suspend fun LiveTvRepository.loadBaseChannels(keys: List<String>, token: Int = guideShowing.get()) {
    if (PlaybackMemory.compact.value) return
    val profile = prefs.activeProfileId.value
    if (token != guideShowing.get()) return
    val at = guideClock()
    // A row request after eviction must not scan or rebuild the entire channel map.
    val partial = partialGuide.value
    val live = if (partial) guideDb.mappedChannels(keys) else liveGuideKeys()
    val request = rangeMutex.withLock {
        if (token != guideShowing.get()) return
        if (!partial) guideNowNext.retainKeys(live)
        val missing = guideNowNext.due(keys.filter { it in live }, at)
        if (missing.isEmpty()) null else guideNowNext.request(missing, at)
    }
    if (request == null) return
    var finished = false
    try {
        val got = browsingNowNext(at, request.keys, generation = token) ?: return
    rangeMutex.withLock {
        if (token != guideShowing.get()) return
            if (PlaybackMemory.compact.value || profile != prefs.activeProfileId.value) return
        guideNowNext.record(request, got)
            finished = true
            if (windowedGuide && PlaybackMemory.destination.value != PlaybackMemory.Destination.HOME) {
                // Quick Channels, search results (up to 200), and the playing station can
                // coexist. A long series of channel changes must not grow this indefinitely.
                guideNowNext.trim(256, keys)
            }
        publishGuideBase(guideNowNext.programs())
        }
    } finally {
        if (!finished) withContext(kotlinx.coroutines.NonCancellable) {
            rangeMutex.withLock { guideNowNext.cancel(request) }
        }
    }
}

/** A grid on another day is not authoritative for Remind me or Schedule next. */
internal suspend fun LiveTvRepository.menuPrograms(channelKey: String, offsetMinutes: Int): List<EpgProgram> =
    withContext(Dispatchers.IO) {
        val profile = prefs.activeProfileId.value
        val token = guideShowing.get()
        val key = guideKeyFor(channelKey)
        // Actions own this one small read. A simultaneous scroll can replace a pending
        // display request, but cannot turn this result into an empty programme list.
        val shift = offsetMinutes * 60_000L
        val rows = if (guideInDb) {
            try {
                guideDb.nowNext(System.currentTimeMillis() - shift, channels = listOf(key))[key].orEmpty()
            } catch (failure: android.database.sqlite.SQLiteException) {
                Log.w(TAG, "Could not read current programme", failure)
                _programs.value[key].orEmpty()
            }
        } else _programs.value[key].orEmpty()
        if (profile != prefs.activeProfileId.value || token != guideShowing.get()) return@withContext emptyList()
        if (offsetMinutes == 0) rows else {
            rows.map { it.copy(startMs = it.startMs + shift, stopMs = it.stopMs + shift) }
        }
    }

/** Prioritize the first cards. Ending order and hidden placeholders also
 * need the remainder of the selected row. Never run that pass behind Details. */
internal suspend fun LiveTvRepository.loadHomeGuide(keys: List<String>) {
    if (keys.isEmpty() || !guideInDb || BackgroundWork.onDemandPlaying.value) return
    val profile = prefs.activeProfileId.value
    val token = guideShowing.get()
    fun visible() = profile == prefs.activeProfileId.value && token == guideShowing.get() &&
        !BackgroundWork.onDemandPlaying.value &&
        (!partialGuide.value || PlaybackMemory.destination.value == PlaybackMemory.Destination.HOME)
    if (!visible()) return
    withContext(Dispatchers.IO) {
        loadBaseChannels(guideKeysFor(keys.take(200)), token)
        if (keys.size > 200 && visible() && partialGuide.value) {
            loadBaseChannels(guideKeysFor(keys.drop(200)), token)
        }
    }
}

/** Owned by a list on screen. Scrolling away cancels even a queued read. */
internal suspend fun LiveTvRepository.loadChannelWindow(keys: List<String>) {
    if (!guideInDb || keys.isEmpty() || BackgroundWork.onDemandPlaying.value) return
    val token = guideShowing.get()
    val profile = prefs.activeProfileId.value
    withContext(BackgroundWork.reads) {
        if (profile == prefs.activeProfileId.value) loadBaseChannels(guideKeysFor(keys), token)
    }
}
/** Loads these channels' listings straight away if they aren't loaded yet (the group you open). */
fun LiveTvRepository.loadChannelsNow(keys: List<String>) {
    if (!guideInDb || keys.isEmpty() || BackgroundWork.onDemandPlaying.value) return
    val token = guideShowing.get()
    val profile = prefs.activeProfileId.value
    scope.launch(Dispatchers.IO) {
        if (profile == prefs.activeProfileId.value) loadBaseChannels(guideKeysFor(keys), token)
    }
}
/** Remembers which channels to load first next time, and loads them now if needed. */
fun LiveTvRepository.rememberPriority(keys: List<String>) {
    // The saved list is one tag per line, and a copy's tag contains a line break: originals only.
    val list = keys.map { ChannelPlacement.baseKeyOf(it) }.distinct().take(600)
    if (list.isEmpty()) return
    scope.launch(Dispatchers.IO) {
        runCatching { priorityFile.writeText(list.joinToString("\n")) }
        if (!guideInDb || BackgroundWork.onDemandPlaying.value || partialGuide.value) return@launch
        loadBaseChannels(guideKeysFor(keys))
    }
}
internal suspend fun LiveTvRepository.preReadGuide(): GuidePreRead? = runCatching {
    val at = guideClock()
    val fp = guideDb.fingerprint() ?: return@runCatching null
    val revision = guideDb.changes
    // A small opening window can paint while the full assignment map is read.
    val priority = if (windowedGuide) priorityKeys().take(40) else priorityKeys()
    val mapped = if (priority.isEmpty()) emptySet() else guideDb.mappedChannels(priority)
    val keys = priority.filter { it in mapped }
    val window = if (keys.isEmpty()) emptyMap() else guideDb.nowNext(at, channels = keys)
    GuidePreRead(fp, at, keys, revision, window)
}.getOrNull()
/**
 * Opening Live TV: if the guide database matches the current guide and channels, show the
 * requested rows from SQLite. Larger devices also read saved priorities and fill the
 * remaining now/next pairs in the background.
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
 * Publish the new guide generation so the current screen can request its own rows.
 * On low-memory devices there is no implicit all-channel pass. [checkGaps]: the
 * stored guide is up to date, so look out for one that ran out (see below).
 */
internal suspend fun LiveTvRepository.showStoredGuide(pre: GuidePreRead?, checkGaps: Boolean, targets: List<EpgTarget>): Boolean = withContext(Dispatchers.IO) {
    if (_channels.value.isEmpty()) return@withContext false
    val at = pre?.at ?: guideClock()
    // A guide already on screen (shown out of date a moment ago) stays until the new one is
    // read, rather than dropping to just the first channels for a moment.
    val replacing = _programs.value.isNotEmpty()
    val first = pre?.window.orEmpty()
    val visibleGuide = if (!replacing || windowedGuide) readVisibleGuide() else null
    val token = rangeMutex.withLock {
        val next = guideShowing.incrementAndGet()
        rangeBusy.set(if (windowedGuide) 0 else next)
        if (windowedGuide) {
            pendingRange = null
            partialGuide.value = true
        }
    browseRangeJob?.cancel()
        fullRangeJob.getAndSet(null)?.cancel()
        guideRangeCache.clear()
        guideNowNext.clear()
        if (pre != null) guideNowNext.record(pre.keys, first, at)
        fullRangeChannels.clear()
        if (!replacing || windowedGuide) replaceGuideBase(first, visibleGuide)
        next
    }
    _autoMatches.value = runCatching { guideDb.autoMatches() }.getOrDefault(_autoMatches.value)
    guideInDb = true
    storedGuideMode.value = true
    lightPrograms = true
    epgDetailsPending = true
    _guideGeneration.value++
    if (PlaybackMemory.compact.value) {
        releasePlaybackGuide()
        if (token != guideShowing.get()) return@withContext true
    }
    if (windowedGuide) {
        if (checkGaps && targets.isNotEmpty()) checkStoredCoverage(token, targets)
        return@withContext true
    }
    LIVE_REPORT.add("First channels' listings ready: ${first.size} channels")
    // Everything else (short form), in the background.
    scope.launch(BackgroundWork.reads) {
      try {
        BackgroundWork.awaitLiveTune()
        val t0 = System.currentTimeMillis()
        // A viewport can arrive just after the saved priority read. Give it the head
        // start too, without turning the background pass into one read per alias.
        val visible = guideViewport.keys.toList()
        if (!replacing && visible.isNotEmpty()) loadBaseChannels(visible, token)
        BackgroundWork.awaitRemoteIdle()
        val keys = liveGuideKeys()
        val queryAt = guideClock()
        val request = rangeMutex.withLock {
            if (token != guideShowing.get()) return@launch
            guideNowNext.request(keys, queryAt)
        }
        // Priority aliases reuse the first read, including an empty result. Every other
        // guide identity is read only once; no overlapping all-channel 5h/21h passes.
        val near = browsingNowNext(queryAt, keys, pre, generation = token) ?: return@launch
        val complete = rangeMutex.withLock {
            // A newer guide went on screen meanwhile (an update finished): this read is old.
            if (token != guideShowing.get()) return@launch
            // Replacing an out-of-date guide: only what was read from this one is kept.
            val extraKeys = guideRangeCache.channels()
            val keep = if (replacing) first + _programs.value.filterKeys { it in extraKeys } else _programs.value
            guideNowNext.retainKeys(keys)
            guideNowNext.record(request, near)
            publishGuideBase(guideNowNext.programs(), keep)
            partialGuide.value = false
            _programs.value
        }
        LIVE_REPORT.add("Now and next ready for all channels: ${near.size} in ${System.currentTimeMillis() - t0} ms")
        if (!checkGaps) return@launch
        val matched = _autoMatches.value.keys
        checkStoredGaps(targets, complete.isEmpty(), matched.size,
            matched.count { complete[it].isNullOrEmpty() }, checkedRecently(targets))
      } finally {
        if (rangeBusy.compareAndSet(token, 0)) {
            pendingRange?.let { (f, t) -> pendingRange = null; ensureRange(f, t) }
        }
      }
    }
    true
}

internal fun LiveTvRepository.checkedRecently(targets: List<EpgTarget>) =
    targets.none { System.currentTimeMillis() - epgFile(it.fileId).lastModified() > 3 * HOUR }

internal fun LiveTvRepository.checkStoredCoverage(token: Int, targets: List<EpgTarget>) {
    val profile = prefs.activeProfileId.value
    val revision = guideDb.changes
    fun current() = token == guideShowing.get() && revision == guideDb.changes &&
        profile == prefs.activeProfileId.value
    scope.launch(BackgroundWork.quiet) {
        // Give the first viewport and any immediately requested station priority.
        delay(2_000)
        BackgroundWork.awaitRemoteIdle()
        if (!current()) return@launch
        val recent = checkedRecently(targets)
        val matched = _autoMatches.value.size
        val count = !recent && !holeRefreshTried && matched >= 20
        val at = guideClock()
        val coverage = try {
            BackgroundWork.browsingRead(discardOnTrim = true) { checkpoint ->
                guideDb.storedCoverage(at, count) {
                    checkpoint()
                    if (!current()) throw BackgroundWork.ProjectionReleased()
                }
            }
        } catch (_: BackgroundWork.ProjectionReleased) {
            null
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Log.w(TAG, "Could not check stored guide coverage", failure)
            null
        } ?: return@launch
        if (!current()) return@launch
        val missing = if (count) matched - coverage.matchedWithListings else 0
        checkStoredGaps(targets, !coverage.hasListings, matched, missing, recent)
    }
}

// Absence of a display row is never evidence of a gap on a windowed guide.
internal fun LiveTvRepository.checkStoredGaps(
    targets: List<EpgTarget>, empty: Boolean, matched: Int, missing: Int, checkedRecently: Boolean
) {
    // Once per run of the app: a provider whose guide simply lacks many channels would
        // otherwise have the whole guide downloaded and read again every few hours, which
        // makes the app crawl while it works.
    if (!holeRefreshTried && !checkedRecently && !empty && matched >= 20 && missing * 100 > matched * 15 && targets.isNotEmpty()) {
            holeRefreshTried = true
            guideHoles = true
            LIVE_REPORT.add("Stored guide has no listings now for $missing of $matched matched channels: updating the guides")
            scope.launch { runCatching { refreshStale() } }
        }
    if (empty && _channels.value.isNotEmpty() && targets.isNotEmpty()) {
            storedGuideEmpty = true
            // Also download the guides whole (not "only if changed"): a guide file that stopped
            // refreshing kept being matched again and again, still empty. At most every 3 hours.
            guideHoles = !checkedRecently
            LIVE_REPORT.add("Stored guide has no listings for now: reading the guides again")
            scope.launch { runCatching { refreshStale() } }
        }
}
/** One show's full details (description, cast…), from the stored guide. */
suspend fun LiveTvRepository.programDetails(channelKey: String, startMs: Long): EpgProgram? = withContext(Dispatchers.IO) {
    if (channelKey.startsWith("list:")) com.nuvio.tv.livetv.lists.ListChannels.schedule(channelKey).firstOrNull { it.startMs == startMs }
    else if (!guideInDb) null else runCatching { guideDb.program(guideKeyFor(channelKey), startMs) }.getOrNull()
}
/** Search reads its full requested window from SQLite, independent of the browsing cache. */
/** Every airing of shows whose title contains [query] (see EpgDatabase.titleAirings). */
internal suspend fun LiveTvRepository.searchAirings(
    query: String, channelKeys: List<String>, fromMs: Long, toMs: Long, limit: Int,
    eligible: (String, EpgProgram) -> Boolean,
): List<Pair<String, EpgProgram>> =
    withContext(Dispatchers.IO) {
        if (query.isBlank() || channelKeys.isEmpty()) return@withContext emptyList()
        // Asked by spot tag, answered by spot tag; listings are read by original tag.
        val askedByGuide = channelKeys.groupBy { guideKeyFor(it) }
        if (guideInDb) try {
            val found = BackgroundWork.browsingRead { checkpoint ->
                guideDb.titleAirings(fromMs, toMs, query, askedByGuide.keys.toList(), limit, checkpoint) { key, p ->
                    askedByGuide[key].orEmpty().any { eligible(it, p) }
            }
            }
            return@withContext found.flatMap { (guideKey, p) ->
                askedByGuide[guideKey].orEmpty().filter { eligible(it, p) }.map { it to p }
            }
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
                .filter { eligible(key, it) }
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
