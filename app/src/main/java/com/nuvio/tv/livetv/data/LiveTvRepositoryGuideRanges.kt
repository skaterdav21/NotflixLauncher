package com.nuvio.tv.livetv.data

import com.nuvio.tv.livetv.data.LiveTvRepository.Companion.isPlaceholderTitle
import com.nuvio.tv.livetv.data.LiveTvRepository.ArchiveCoverage
import com.nuvio.tv.livetv.data.LiveTvRepository.HttpStatusException
import android.util.Log
import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.EpgAssignment
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvLoadReport as LIVE_REPORT
import com.nuvio.tv.livetv.model.PlaylistSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject
import com.nuvio.tv.livetv.data.LiveTvRepository.GuideViewport
import com.nuvio.tv.livetv.data.LiveTvRepository.Companion.DEFAULT_UA
import com.nuvio.tv.livetv.data.LiveTvRepository.Companion.HOUR
import com.nuvio.tv.livetv.data.LiveTvRepository.Companion.MAX_FULL_RANGE_CHANNELS
import com.nuvio.tv.livetv.data.LiveTvRepository.Companion.TAG
import com.nuvio.stalker.streamUsableGuide
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

fun LiveTvRepository.ensureRange(fromMs: Long, toMs: Long, channelKeys: List<String>? = null) {
    if (channelKeys != null) {
        ensureBrowseRange(fromMs, toMs, channelKeys, rolling = false)
        return
    }
    if (!guideInDb || BackgroundWork.onDemandPlaying.value) return
    if (windowedGuide || (partialGuide.value && !needsAllPairs())) return
    val token = guideShowing.get()
    if (!rangeBusy.compareAndSet(0, token)) {
        pendingRange = fromMs to toMs
        return
    }
    scope.launch(BackgroundWork.reads) {
      try {
        val at = guideClock()
        val live = liveGuideKeys()
        val keys = rangeMutex.withLock {
            if (token != guideShowing.get()) return@launch
            guideNowNext.retainKeys(live)
            guideNowNext.due(live, at)
        }
        if (keys.isEmpty()) {
            rangeMutex.withLock {
                if (partialGuide.value && token == guideShowing.get() && needsAllPairs()) {
                    publishGuideBase(guideNowNext.programs())
                    partialGuide.value = false
                }
            }
            return@launch
        }
        val priority = (guideViewport.keys + pinnedGuideWindows().keys + priorityKeys()).distinct()
        val prioritySet = priority.toHashSet()
        val due = keys.toHashSet()
        val ordered = priority.filter { it in due } + keys.filter { it !in prioritySet }
        val pace = com.nuvio.tv.ui.screens.settings.MemoryBudget.isLowRamTier
        var processed = 0
        for (batch in ordered.chunked(60)) {
            if (pace && processed >= priority.size && BackgroundWork.remoteInputActive()) delay(8)
            val request = rangeMutex.withLock {
                if (token != guideShowing.get() || (partialGuide.value && !needsAllPairs())) return@launch
                guideNowNext.request(batch, at)
            }
            val got = browsingNowNext(at, batch, generation = token) ?: return@launch
            rangeMutex.withLock {
                if (token != guideShowing.get()) return@launch
                guideNowNext.record(request, got)
                processed += batch.size
                if (processed == batch.size || processed == ordered.size) publishGuideBase(guideNowNext.programs())
                if (processed == ordered.size) partialGuide.value = false
            }
        }
      } finally {
        if (rangeBusy.compareAndSet(token, 0)) {
            pendingRange?.let { (f, t) -> pendingRange = null; ensureRange(f, t) }
        }
      }
    }
}

// Directional Guide reads contributed by ghbarker (2026) for Nuvio + IPTV.
/** The visible rows, with a small margin, at the guide's current horizontal position. */
internal fun LiveTvRepository.ensureBrowseRange(fromMs: Long, toMs: Long, channelKeys: List<String>, rolling: Boolean): kotlinx.coroutines.Job? {
    // Saved opening rows may already be visible while the playlist is still being read.
    if ((!guideInDb && !showingGuide()) || BackgroundWork.onDemandPlaying.value) return null
    val trimPage = rolling && windowedGuide
    val keys = guideKeysFor(channelKeys).take(60)
    val page = GuideRangeCache.Window(fromMs, toMs)
    val changedHours = guideViewport.window != page
    guideViewport = GuideViewport(keys.toSet(), page)
    browseRangeJob?.cancel()
    if (keys.isEmpty()) return null
    val token = guideShowing.get()
    return scope.launch(BackgroundWork.reads) {
        var read = page
        val todo = rangeMutex.withLock {
            if (token != guideShowing.get()) return@launch
            if (windowedGuide &&
                PlaybackMemory.destination.value == PlaybackMemory.Destination.GUIDE &&
                guideNowNext.trim(64, keys + pinnedGuideWindows().keys)) {
                publishGuideBase(guideNowNext.programs())
            }
            val missing = keys.filter { !guideRangeCache.covers(it, fromMs, toMs) }
            if (trimPage && missing.isEmpty() && changedHours) {
                // Back can restore a smaller page already inside the cached one.
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                guideRangeCache.record(keys, fromMs, toMs)
                _programs.value = retainGuideRanges(_programs.value, trimBase = true, trimKeys = keys)
            }
            if (trimPage && missing.isNotEmpty()) read = guideRangeCache.missingEdge(missing, page)
            missing
        }
        if (todo.isEmpty()) return@launch
        while (true) {
            val got = browsingRange(read.from, read.to, lightPrograms || !guideInDb, todo) ?: return@launch
        rangeMutex.withLock {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
                if (token != guideShowing.get()) return@launch
                // If the overlap was evicted during the read, retry once with the whole page.
                if (read != page && guideRangeCache.missingEdge(todo, page) != read) {
                    read = page
                    return@withLock
                }
                val current = _programs.value
                var merged: HashMap<String, List<EpgProgram>>? = null
                got.forEach { (key, list) ->
                    val previous = current[key]
                    val combined = addShows(previous, list)
                    if (combined !== previous) {
                        val next = merged ?: HashMap(current).also { merged = it }
                        next[key] = combined
                    }
                }
            guideRangeCache.record(todo, fromMs, toMs)
                _programs.value = retainGuideRanges(merged ?: current, trimBase = trimPage, trimKeys = todo)
                return@launch
            }
        }
    }.also { browseRangeJob = it }
}

// ---------------------------------------------------------------- a group's full guide
internal suspend fun LiveTvRepository.releaseOffScreenGuide() {
    fullRangeJob.getAndSet(null)?.cancel()
    if (!guideInDb) return
    rangeMutex.withLock {
        val viewport = guideViewport
        val kept = guideRangeCache.retain(_programs.value, noBaseWindow, viewport.keys, viewport.window,
            baseProgramsFor = guideNowNext::programsFor, pinnedWindows = pinnedGuideWindows(),
            maxChannels = 0, maxPrograms = 0)
        fullRangeChannels.removeAll(kept.incomplete)
        if (kept.programs !== _programs.value) _programs.value = kept.programs
    }
}

/** Playback needs the memory: keep now and next, and read the rest of the guide again when a screen asks for it. */
internal suspend fun LiveTvRepository.releasePlaybackGuide() {
    rangeMutex.withLock {
        if (!guideInDb || !PlaybackMemory.compact.value) return
        // Reads under way are dropped, but no new guide is announced to Sports or recordings.
        guideShowing.incrementAndGet()
        rangeBusy.set(0)
        pendingRange = null
        browseRangeJob?.cancel()
        browseRangeJob = null
        fullRangeJob.getAndSet(null)?.cancel()
        fullRangeChannels.clear()
        guideViewport = GuideViewport(emptySet(), null)
        guideNowNext.clear()
        liveGuideKeysCache = null
        mappedGuideCache = null
        guideDb.releaseReadCache()
        partialGuide.value = true
        _programs.value = guideRangeCache.releaseForPlayback(_programs.value, pinnedGuideWindows())
    }
}

/** A cold window cannot distinguish an unloaded row from an unassigned channel. */
internal suspend fun LiveTvRepository.unassignedChannels(channels: List<LiveChannel>): List<LiveChannel>? =
    withContext(BackgroundWork.reads) {
        val token = guideShowing.get()
        val revision = guideDb.changes
        val profile = prefs.activeProfileId.value
        if (!guideInDb) return@withContext null
        val at = guideClock()
        try {
            BackgroundWork.browsingRead(discardOnTrim = true) { checkpoint ->
                val known = guideDb.listedKeys(at, channels.map { guideKeyFor(it.key) }, checkpoint)
                channels.filterNot { guideKeyFor(it.key) in known }.takeIf {
                    token == guideShowing.get() && revision == guideDb.changes && profile == prefs.activeProfileId.value
                }
            }
        } catch (_: BackgroundWork.ProjectionReleased) {
            null
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Log.w(TAG, "Could not check selected group", failure)
            null
        }
    }
/** Only the guide's coverage filter asks for this; leave the default guide startup alone. */
internal suspend fun LiveTvRepository.providerGuideCoverage(
    channels: List<LiveChannel>,
    fromMs: Long,
    toMs: Long
): Map<String, com.nuvio.tv.livetv.model.GuideListings>? = withContext(Dispatchers.IO) {
    if (!guideInDb || channels.isEmpty()) return@withContext emptyMap()
    try {
        BackgroundWork.browsingRead { checkpoint ->
            val revision = guideDb.changes
            val scan = GuideListingCoverage(channels)
            guideDb.scanCoverage(fromMs, toMs, checkpoint, scan::add)
            scan.result().takeIf { revision == guideDb.changes }
        }
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Log.w(TAG, "Couldn't check provider guide coverage", failure)
        null
    }
}
/**
 * Days-ahead listings for the rows around the guide cursor, read in the background so
 * scrolling ahead doesn't run out. Low-memory devices skip this (and the read while
 * watching below): there the guide reads what's on screen from disk as you browse.
 */
internal suspend fun LiveTvRepository.ensureFullRange(channelKeys: List<String>) {
    if (channelKeys.isNotEmpty()) readGuideAhead(false) { guideKeysFor(channelKeys).take(guidePrefetchLimit) }
}

internal suspend fun LiveTvRepository.warmGuideWhileWatching(
    playing: String, group: List<LiveChannel>, all: List<LiveChannel>
) {
    readGuideAhead(true) {
        // Work outwards from playback, then fill spare room from other visible groups.
        // Stop generating keys at the cache limit, even with tens of thousands of stations.
        val anchor = guideKeyFor(playing)
        val groupIndex = group.indexOfFirst { guideKeyFor(it.key) == anchor }
        val allIndex = if (groupIndex < 0) all.indexOfFirst { guideKeyFor(it.key) == anchor } else 0
        sequence {
            yield(anchor)
            if (groupIndex < 0 && allIndex >= 0) yieldAll(nearbyGuideKeys(all, allIndex).take(40))
            yieldAll(nearbyGuideKeys(group, groupIndex.coerceAtLeast(0)))
            yieldAll(nearbyGuideKeys(all, allIndex.coerceAtLeast(0)))
        }.distinct().take(guidePrefetchLimit).toList()
    }
}

internal fun LiveTvRepository.nearbyGuideKeys(rows: List<LiveChannel>, center: Int): Sequence<String> = sequence {
    for (distance in rows.indices) {
        rows.getOrNull(center + distance)?.let { yield(guideKeyFor(it.key)) }
        if (distance > 0 && distance <= center) yield(guideKeyFor(rows[center - distance].key))
    }
}

internal suspend fun LiveTvRepository.readGuideAhead(watching: Boolean, select: () -> List<String>) {
    if (!guideInDb || BackgroundWork.onDemandPlaying.value || com.nuvio.tv.ui.screens.settings.MemoryBudget.isLowRamTier) return
    val token = guideShowing.get()
    withContext(if (watching) BackgroundWork.quiet else BackgroundWork.reads) {
        val owner = kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]!!
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        fullRangeJob.getAndSet(owner)?.cancel()
        owner.invokeOnCompletion { fullRangeJob.compareAndSet(owner, null) }
        if (watching) delay(8_000)
        if (token != guideShowing.get()) return@withContext
        val keys = select()
        val settings = prefs.currentSettings()
        val now = System.currentTimeMillis() - settings.epgOffsetMinutes * 60_000L
        val from = now - HOUR
        val to = now + settings.epgFutureDays.coerceAtLeast(1) * 24 * HOUR
        val todo = rangeMutex.withLock {
            keys.filter { it !in fullRangeChannels || !guideRangeCache.covers(it, from, to - HOUR) }
        }
        for ((index, batch) in todo.chunked(if (watching) 16 else 40).withIndex()) {
            if (watching) {
                if (index > 0) delay(750)
                BackgroundWork.awaitNoHeavy()
            }
            if (token != guideShowing.get()) return@withContext
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            val got = browsingRange(from, to, light = lightPrograms, channels = batch) ?: return@withContext
            rangeMutex.withLock {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                if (token != guideShowing.get()) return@withContext
                val merged = HashMap(_programs.value)
                batch.forEach { ch ->
                    val list = got[ch].orEmpty()
                    val cur = merged[ch]
                    merged[ch] = if (list.isEmpty()) cur ?: return@forEach else addShows(cur, list)
                }
                guideRangeCache.record(batch, from, to)
                fullRangeChannels += batch
                _programs.value = retainGuideRanges(merged)
                // Stop when the program budget is reached instead of churning the cache.
                if (watching && keys.first() !in fullRangeChannels) return@withContext
            }
        }
    }
}

// ---------------------------------------------------------------- Xtream catch-up archive
/**
 * Past listings for Xtream catch-up channels, the way TiviMate gets them: many providers'
 * guide file only covers about a day back, while the Xtream API keeps the full catch-up
 * archive (up to 7 days or more) per channel. Fetched for the channels you're looking at,
 * once per session, and stored with the rest of the guide.
 */
fun LiveTvRepository.loadXtreamArchive(channels: List<LiveChannel>, missingOnly: Boolean = false) {
    requestArchive(channels, missingOnly)
}

internal suspend fun LiveTvRepository.fillPastShows(channel: LiveChannel) {
    if (channel.catchup == null || guideKeyFor(channel.key) != ChannelPlacement.baseKeyOf(channel.key)) return
    val profile = prefs.activeProfileId.value
    val generation = guideGeneration.value
    // A pending import may belong to an older profile or a smaller window.
    // Wait for it, then re-evaluate coverage against the caller's settings.
    archiveFetched[ChannelPlacement.baseKeyOf(channel.key)]?.join()
    if (profile == prefs.activeProfileId.value && generation == guideGeneration.value) {
        requestArchive(listOf(channel), missingOnly = false)?.join()
    }
}

internal fun LiveTvRepository.requestArchive(channels: List<LiveChannel>, missingOnly: Boolean): Job? = synchronized(archiveFetched) {
    if (System.currentTimeMillis() < archivePausedUntil) return null
    // missingOnly: channels the guide file has nothing for. Most Xtream apps read each
    // channel's listings from the provider's API by stream number, so they show a guide
    // even when the guide file's ids don't line up with the channel list; this does the same.
    // Archive listings belong to the original channel, whichever spot asked for them.
    val originals = channels.map { ch ->
        val base = ChannelPlacement.baseKeyOf(ch.key)
        if (base == ch.key) ch else ch.copy(key = base)
    }.distinctBy { it.key }
    val candidates = originals.filter { ch ->
        if (missingOnly) ch.stalkerRef == null && _programs.value[ch.key].isNullOrEmpty()
        else ch.catchup != null
    }
    // A lookup that just finished may still be listed for a moment: only a running one is shared.
    val pending = candidates.filter { archiveFetched[it.key]?.isCompleted != false }
    if (pending.isEmpty()) return candidates.singleOrNull()?.let { archiveFetched[it.key] }

    val profile = prefs.activeProfileId.value
    val generation = guideGeneration.value
    fun current() = prefs.activeProfileId.value == profile && guideGeneration.value == generation
    val job = scope.launch(start = CoroutineStart.LAZY) {
        val settings = prefs.currentSettings()
        val hours = settings.epgPastHours.coerceAtLeast(1)
        val wanted = pending.filterNot { ch ->
            val old = archiveCoverage[ch.key]
            old != null && old.profile == profile && old.generation == generation &&
                old.hours >= hours && old.until > android.os.SystemClock.elapsedRealtime()
    }
        if (wanted.isEmpty() || !current()) return@launch
        fun remember(ch: LiveChannel, incomplete: Boolean = false) {
            if (current()) archiveCoverage[ch.key] = ArchiveCoverage(profile, generation, hours,
                if (incomplete) android.os.SystemClock.elapsedRealtime() + 30_000L else Long.MAX_VALUE)
        }
        val playlists = prefs.currentPlaylists().associateBy { it.id }
        val overrides = runCatching { prefs.userState.first().epgOverrides }.getOrDefault(emptyMap())
        // Eviction is not evidence of a provider gap. Check the authoritative
        // pairs in one batch before attempting the missing-listings fallback.
        val stored = if (missingOnly && guideInDb) {
            runCatching { guideDb.nowNext(guideClock(), channels = wanted.map { it.key }) }.getOrElse {
                return@launch
            }
        } else emptyMap()
        wanted.forEach { ch ->
            if (!current()) return@launch
            if (!stored[ch.key].isNullOrEmpty()) {
                return@forEach
            }
            val pl = playlists[ch.sourceId]?.takeIf { it.hasCatalog && it.liveEnabled }
            if (pl == null) {
                return@forEach
            }
            if (pl.isStalker) {
                // Bulk guide loading stays one streaming request. Archive dates are fetched only
                // when the existing guide UI asks for a channel's catch-up, never during import.
                if (!missingOnly && ch.stalkerRef != null && ch.catchup != null) archivePermits.withPermit {
                    try { remember(ch, incomplete = !loadStalkerArchive(pl, ch, overrides)) }
                    catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                    catch (_: Exception) { Log.w(TAG, "Stalker archive is unavailable") }
                }
                return@forEach
            }
            val streamId = Regex("""/(\d+)(?:\.[a-z0-9]+)?(?:\?.*)?$""", RegexOption.IGNORE_CASE)
                .find(ch.url)?.groupValues?.get(1) ?: return@forEach
            archivePermits.withPermit {
                // The provider said "too many requests": leave it alone for a few minutes, so
                // these lookups never stand between you and playing something.
                if (!current() || System.currentTimeMillis() < archivePausedUntil) return@withPermit
                archiveSpacingMs.takeIf { it > 0 }?.let { kotlinx.coroutines.delay(it) }
                runCatching {
                    val url = "${pl.xtreamBase()}/player_api.php?username=" +
                        java.net.URLEncoder.encode(pl.xtreamUsername.trim(), "UTF-8") +
                        "&password=" + java.net.URLEncoder.encode(pl.xtreamPassword.trim(), "UTF-8") +
                        "&action=get_simple_data_table&stream_id=$streamId"
                    val json = JSONObject(getText(url, pl.userAgent.ifBlank { DEFAULT_UA }))
                    // It answered: the pace comes back up.
                    if (archiveSpacingMs > 0) archiveSpacingMs = (archiveSpacingMs / 2).let { if (it < 500) 0L else it }
                    val arr = json.optJSONArray("epg_listings") ?: return@runCatching remember(ch, incomplete = true)
                    fun b64(v: String): String = runCatching {
                        String(android.util.Base64.decode(v, android.util.Base64.DEFAULT), Charsets.UTF_8)
                    }.getOrDefault(v)
                    val list = ArrayList<EpgProgram>()
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val start = o.optString("start_timestamp").toLongOrNull()?.times(1000) ?: continue
                        val stop = o.optString("stop_timestamp").toLongOrNull()?.times(1000)
                            ?: o.optString("end_timestamp").toLongOrNull()?.times(1000) ?: continue
                        if (stop <= start) continue
                        val title = b64(o.optString("title")).trim()
                        if (title.isEmpty()) continue
                        list += EpgProgram(
                            startMs = start,
                            stopMs = stop,
                            title = title,
                            description = b64(o.optString("description")).trim().takeIf { it.isNotEmpty() }
                        )
                    }
                    if (list.isEmpty()) return@runCatching remember(ch, incomplete = true)
                    list.sortBy { it.startMs }
                    // Moved like the rest of this channel's listings (its guide's time shift).
                    val shift = guideShiftMs(ch, overrides)
                    if (shift != 0L) for (i in list.indices) list[i] = list[i].let { it.copy(startMs = it.startMs + shift, stopMs = it.stopMs + shift) }
                    val displayAt = System.currentTimeMillis() - settings.epgOffsetMinutes * 60_000L
                    val keptFrom = displayAt - hours * HOUR
                    val accepted = rangeMutex.withLock {
                        if (!current()) return@withLock false
                        // Only the on-screen window may be in memory. Check saved rows under the
                        // same lock as the write, including when another channel shares this guide.
                    val existing = _programs.value[ch.key].orEmpty()
                        val end = if (guideInDb) guideDb.channelEnd(ch.key) else existing.maxOfOrNull { it.stopMs }
                        val candidates = list.filter {
                            it.stopMs > keptFrom && (it.startMs < displayAt || it.startMs >= (end ?: displayAt))
                    }
                        if (candidates.isEmpty()) return@withLock true
                        val from = candidates.first().startMs
                        val to = candidates.maxOf { it.stopMs }
                        val stored = if (guideInDb) guideDb.channelRange(ch.key, from, to) else existing
                        val additions = archiveGaps(candidates, stored)
                        if (additions.isEmpty()) return@withLock true
                        prefs.publishXtreamArchive(pl) {
                            if (!current()) return@publishXtreamArchive
                        if (guideInDb) {
                                guideDb.putChannelRange(ch.key, from, to, additions)
                                // The player needs neither a new request nor an expanded range.
                                if (PlaybackMemory.compact.value) return@publishXtreamArchive
                                val keys = listOf(ch.key)
                                val base = guideDb.nowNext(displayAt, channels = keys)
                            guideRangeCache.track(ch.key)
                                guideNowNext.record(keys, base, displayAt)
                        }
                            val next = _programs.value + (ch.key to addShows(existing, additions))
                        _programs.value = if (guideInDb) retainGuideRanges(next) else next
                    }
                    }
                    if (!accepted) return@runCatching
                    // A live or future row alone is not proof of a working archive.
                    val complete = if (ch.catchup == null) list.any { it.isLive(displayAt) } else {
                        val from = maxOf(keptFrom, displayAt - ch.catchup.days.coerceIn(1, 14) * 24L * HOUR)
                        archiveCovers(list, ch, from, displayAt)
                    }
                    remember(ch, incomplete = !complete)
                    if (missingOnly && !apiFillReported) {
                        apiFillReported = true
                        LIVE_REPORT.add("Guide: listings for channels the guide file doesn't cover are coming from the Xtream API (first: ${ch.name})")
                    }
                }.onFailure {
                    // Failed requests are retryable on a later visit, including after losing connectivity.
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    Log.w(TAG, "Catch-up archive for ${ch.name} unavailable", it)
                    if (it is HttpStatusException && it.code == 429) {
                        // Slow down rather than stop: the next lookups wait longer, and the
                        // pace recovers as the provider answers again.
                        archiveSpacingMs = (archiveSpacingMs * 2).coerceIn(2_000L, 60_000L)
                        archivePausedUntil = System.currentTimeMillis() + archiveSpacingMs
                        LIVE_REPORT.add("Provider said too many requests (HTTP 429): catch-up lookups now ${archiveSpacingMs / 1000} s apart")
                    }
                }
            }
        }
    }
    pending.forEach { archiveFetched[it.key] = job }
    job.invokeOnCompletion {
        synchronized(archiveFetched) { pending.forEach { if (archiveFetched[it.key] === job) archiveFetched.remove(it.key) } }
    }
    job.start()
    job
}

private val stalkerGuideRequests = StalkerGuideRequests()

/** Called by the visible guide, never by the playlist importer or the sports scan. */
internal suspend fun LiveTvRepository.fillStalkerGuide(rows: List<LiveChannel>, at: Long) = withContext(Dispatchers.IO) {
    val settings = prefs.currentSettings()
    val target = at - settings.epgOffsetMinutes * 60_000L
    val now = System.currentTimeMillis()
    val from = now - settings.epgPastHours.coerceAtLeast(1) * HOUR
    val to = now + settings.epgFutureDays.coerceAtLeast(1) * 24L * HOUR
    if (target !in from until to) return@withContext
    val sources = prefs.currentPlaylists().filter { it.isStalker && it.liveEnabled && it.useEmbeddedEpg }.associateBy { it.id }
    val generation = guideGeneration.value
    val overrides = prefs.userState.first().epgOverrides
    for (row in rows) {
        coroutineContext.ensureActive()
        val ref = row.stalkerRef ?: continue
        val pl = sources[row.sourceId] ?: continue
        val key = ChannelPlacement.baseKeyOf(row.key)
        val identity = ref.sourceIdentity ?: continue
        if (key in overrides || row.key in overrides || identity != com.nuvio.tv.livetv.stalker.StalkerGateway.identity(pl)) continue
        // putChannelRange writes through shared guide links. Never write portal data
        // into an external guide or a different channel matched by name.
        val auto = _autoMatches.value[key]
        if (auto != null && (auto.sourceId != "auto_stalker_${pl.id}_$identity" || auto.xmltvId != ref.providerId)) continue
        val ch = if (key == row.key) row else row.copy(key = key)
        val shift = guideShiftMs(ch, overrides)
        try {
            if (_programs.value[key].orEmpty().any { it.stopMs > target && it.startMs < target + HOUR }) continue
            if (guideInDb && guideDb.channelRange(key, target, target + HOUR).isNotEmpty()) continue
            val zone = java.time.ZoneId.of(pl.stalkerConfig?.timezone ?: "UTC")
            val date = java.time.Instant.ofEpochMilli(target - shift).atZone(zone).toLocalDate().toString()
            stalkerGuideRequests.request(identity, ref.providerId, date) {
                val day = stalker.client(pl).channelDay(ref.providerId, date)
                val imported = day.mapNotNull { p ->
                    if (p.stopMillis + shift <= from || p.startMillis + shift >= to || p.title.isBlank() ||
                        (p.description.isNullOrBlank() && isPlaceholderTitle(p.title))) null
                    else EpgProgram(p.startMillis + shift, p.stopMillis + shift, p.title,
                        description = p.description, category = p.category, providerProgramId = p.archiveProgramId,
                        providerSourceIdentity = ref.sourceIdentity.takeIf { p.archiveProgramId != null })
                }
                coroutineContext.ensureActive()
                if (imported.isNotEmpty() && guideGeneration.value == generation) {
                    val latest = prefs.userState.first().epgOverrides
                    if (key !in latest && row.key !in latest) storeStalkerListings(pl, ch, imported, missingOnly = true)
                }
                LIVE_REPORT.add("Stalker visible guide: ${day.size} decoded, ${imported.size} usable")
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            LIVE_REPORT.add("Stalker visible guide: " + com.nuvio.tv.livetv.stalker.StalkerGateway.safeUpdateError(failure))
        }
    }
}

internal suspend fun LiveTvRepository.loadStalkerArchive(pl: PlaylistSource, ch: LiveChannel, overrides: Map<String, EpgAssignment>): Boolean {
    val ref = ch.stalkerRef ?: return false
    if (ref.sourceIdentity != com.nuvio.tv.livetv.stalker.StalkerGateway.identity(pl))
        throw com.nuvio.stalker.StalkerException(com.nuvio.stalker.StalkerError.STALE_SESSION)
    val days = ch.catchup?.days?.takeIf { it > 0 } ?: return false
    val client = stalker.client(pl)
    val zone = runCatching { java.time.ZoneId.of(pl.stalkerConfig?.timezone ?: "UTC") }.getOrElse {
        throw com.nuvio.stalker.StalkerException(com.nuvio.stalker.StalkerError.GUIDE_TIMEZONE_UNSUPPORTED)
    }
    val profile = prefs.activeProfileId.value
    val generation = guideGeneration.value
    val settings = prefs.currentSettings()
    val now = System.currentTimeMillis() - settings.epgOffsetMinutes * 60_000L
    val shift = guideShiftMs(ch, overrides)
    val keptFrom = now - minOf(settings.epgPastHours.coerceAtLeast(1), days.coerceAtMost(14) * 24) * HOUR
    // The portal takes local calendar dates, including 23- and 25-hour days.
    fun date(at: Long) = java.time.Instant.ofEpochMilli(at - shift).atZone(zone).toLocalDate()
    var day = date(now)
    val first = date(keptFrom)
    val imported = ArrayList<EpgProgram>()
    var failed: Exception? = null
    while (!day.isBefore(first)) {
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        val rows = try {
            client.archiveGuide(ref.providerId, day.toString())
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            if (e is com.nuvio.stalker.StalkerException && e.error == com.nuvio.stalker.StalkerError.STALE_SESSION) throw e
            failed = e
            break
        }
        for (p in rows) {
            imported += EpgProgram(p.startMillis + shift, p.stopMillis + shift, p.title,
                description = p.description, category = p.category,
                providerProgramId = p.archiveProgramId,
                providerSourceIdentity = ref.sourceIdentity.takeIf { p.archiveProgramId != null })
        }
        day = day.minusDays(1)
    }
    kotlinx.coroutines.currentCoroutineContext().ensureActive()
    if (profile != prefs.activeProfileId.value || generation != guideGeneration.value)
        throw com.nuvio.stalker.StalkerException(com.nuvio.stalker.StalkerError.STALE_SESSION)
    // Preserve successful dates, but let the caller retry the incomplete archive.
    if (failed != null) {
        val usable = imported.filter { it.stopMs > keptFrom }
        if (usable.isNotEmpty()) storeStalkerListings(pl, ch, usable, missingOnly = false)
        throw failed
    }
    imported.removeAll { it.stopMs <= keptFrom }
    if (imported.isEmpty()) return false
    storeStalkerListings(pl, ch, imported, missingOnly = false)
    val at = guideClock()
    return imported.any { it.stopMs <= at && CatchupUrlBuilder.isAvailable(ch, it, at) }
}

internal suspend fun LiveTvRepository.storeStalkerListings(pl: PlaylistSource, ch: LiveChannel, imported: List<EpgProgram>, missingOnly: Boolean) {
    stalker.assertCurrent(pl)
    val from = imported.minOf { it.startMs }
    val to = imported.maxOf { it.stopMs }
    val displayAt = guideClock()
    rangeMutex.withLock {
        // Browsing fills gaps only. An explicit catch-up read can still add replay IDs.
        val existing = if (guideInDb) guideDb.channelRange(ch.key, from, to) else _programs.value[ch.key].orEmpty()
        val additions = if (!missingOnly) imported else imported.filter { p ->
            existing.none { it.stopMs > p.startMs && it.startMs < p.stopMs }
        }
        if (additions.isEmpty()) return
        val merged = (existing + additions).associateBy { it.startMs }.values.sortedBy { it.startMs }
        prefs.withCurrentPlaylist(pl) {
            if (guideInDb) guideDb.putChannelRange(ch.key, from, to, merged)
            if (guideInDb && PlaybackMemory.compact.value) return@withCurrentPlaylist
            val current = _programs.value[ch.key].orEmpty()
            val all = (current + merged).associateBy { it.startMs }.values.sortedBy { it.startMs }
            if (guideInDb) {
                guideRangeCache.track(ch.key)
                guideNowNext.record(listOf(ch.key), guideDb.nowNext(displayAt, channels = listOf(ch.key)), displayAt)
            }
            val next = _programs.value + (ch.key to all)
            _programs.value = if (guideInDb) retainGuideRanges(next) else next
        }
    }
}
/** A channel's stored listings between [fromMs] and [toMs] (a series' backup copy looks for its airing). */
suspend fun LiveTvRepository.listingsBetween(channelKey: String, fromMs: Long, toMs: Long): List<EpgProgram> = withContext(Dispatchers.IO) {
    val key = guideKeyFor(channelKey)
    val list = if (!guideInDb) null else runCatching { guideDb.channelRange(key, fromMs, toMs) }.getOrNull()
    (list?.takeIf { it.isNotEmpty() } ?: _programs.value[key].orEmpty()).filter { it.stopMs > fromMs && it.startMs < toMs }
}
fun LiveTvRepository.ensureChannelSchedule(channelKey: String) = loadScheduleWindow(channelKey, full = true)
/** The overlay's fourteen-row preview previously used the global 21-hour window. */
fun LiveTvRepository.ensureSchedulePreview(channelKey: String) = loadScheduleWindow(channelKey, full = false)
fun LiveTvRepository.releaseScheduleViewport() {
    scheduleWindow.clear()
    scheduleReadJob?.cancel()
}
internal fun LiveTvRepository.loadScheduleWindow(channelKey: String, full: Boolean) {
    if (!guideInDb) return
    val key = guideKeyFor(channelKey)
    val request = scheduleWindow.begin()
    scheduleReadJob?.cancel()
    val token = guideShowing.get()
    scheduleReadJob = scope.launch(BackgroundWork.reads) {
        val settings = prefs.currentSettings()
        val at = System.currentTimeMillis() - settings.epgOffsetMinutes * 60_000L
        val from = at - (if (full) settings.epgPastHours.coerceAtLeast(1) else 3) * HOUR
        val to = at + (if (full) settings.epgFutureDays.coerceAtLeast(1) * 24 else 18) * HOUR
        if (!scheduleWindow.select(request, key, GuideRangeCache.Window(from, to))) return@launch
        val list = browsingRange(from, to, light = !full, channels = listOf(key))?.get(key) ?: return@launch
        rangeMutex.withLock {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (token != guideShowing.get() || !scheduleWindow.owns(request)) return@withLock
            val cur = _programs.value
            guideRangeCache.record(listOf(key), from, to)
            _programs.value = retainGuideRanges(cur + (key to addShows(cur[key], list)))
        }
    }
}
/** Keep a replay's playhead/next show available even after its overlay and group are gone. */
fun LiveTvRepository.ensureCatchupRange(channelKey: String, at: Long) {
    if (!guideInDb) return
    val key = guideKeyFor(channelKey)
    val token = guideShowing.get()
    val existing = catchupWindow.current()
    if (existing?.channel == key && existing.window.contains(at - 5 * 60_000L, at + HOUR) &&
        catchupLoadedGeneration == token && (catchupReadJob?.isActive == true ||
            (catchupLoadedRequest == existing.request && catchupLoadedRevision == guideDb.changes))) return
    val request = catchupWindow.begin()
    catchupReadJob?.cancel()
    val window = GuideRangeCache.Window(at - 3 * HOUR, at + 18 * HOUR)
    if (!catchupWindow.select(request, key, window)) return
    catchupLoadedGeneration = token
    catchupReadJob = scope.launch(BackgroundWork.reads) {
        val revision = guideDb.changes
        val got = browsingRange(window.from, window.to, light = true, channels = listOf(key)) ?: return@launch
        val list = got[key].orEmpty()
        rangeMutex.withLock {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (token != guideShowing.get() || revision != guideDb.changes || !catchupWindow.owns(request)) return@withLock
            val cur = _programs.value
            guideRangeCache.record(listOf(key), window.from, window.to)
            _programs.value = retainGuideRanges(cur + (key to addShows(cur[key], list)))
            catchupLoadedRequest = request
            catchupLoadedRevision = revision
        }
    }
}
fun LiveTvRepository.releaseCatchupViewport() { catchupWindow.clear(); catchupReadJob?.cancel() }
/**
 * [list] added to a channel's loaded listings [cur]: shows already there (by start time) are
 * kept as they are, the rest go in, in start order. The one way every read adds listings,
 * so the guide and overlay mode always have the same shows.
 */
internal fun LiveTvRepository.addShows(cur: List<EpgProgram>?, list: List<EpgProgram>): List<EpgProgram> = mergeGuideShows(cur, list)
