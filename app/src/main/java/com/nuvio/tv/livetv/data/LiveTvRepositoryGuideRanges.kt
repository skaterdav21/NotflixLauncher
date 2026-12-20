package com.nuvio.tv.livetv.data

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

fun LiveTvRepository.ensureRange(fromMs: Long, toMs: Long, channelKeys: List<String>? = null) {
    if (!guideInDb) return
    if (channelKeys != null) ensureBrowseRange(fromMs, toMs, channelKeys)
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
            guideNowNext.retainKeys(live)
            guideNowNext.due(live, at)
        }
        if (keys.isEmpty()) return@launch
        val priority = (guideViewport.keys + pinnedGuideWindows().keys + priorityKeys()).distinct()
        val prioritySet = priority.toHashSet()
        val due = keys.toHashSet()
        val ordered = priority.filter { it in due } + keys.filter { it !in prioritySet }
        var processed = 0
        for (batch in ordered.chunked(60)) {
            val request = rangeMutex.withLock { guideNowNext.request(batch, at) }
            val got = browsingNowNext(at, batch) ?: return@launch
            rangeMutex.withLock {
                if (token != guideShowing.get()) return@launch
                guideNowNext.record(request, got)
                processed += batch.size
                if (processed == batch.size || processed == ordered.size) publishGuideBase(guideNowNext.programs())
            }
        }
      } finally {
        if (rangeBusy.compareAndSet(token, 0)) {
            pendingRange?.let { (f, t) -> pendingRange = null; ensureRange(f, t) }
        }
      }
    }
}
/** The visible rows, with a small margin, at the guide's current horizontal position. */
internal fun LiveTvRepository.ensureBrowseRange(fromMs: Long, toMs: Long, channelKeys: List<String>) {
    val keys = guideKeysFor(channelKeys).take(60)
    guideViewport = GuideViewport(keys.toSet(), GuideRangeCache.Window(fromMs, toMs))
    browseRangeJob?.cancel()
    if (keys.isEmpty()) return
    val token = guideShowing.get()
    browseRangeJob = scope.launch(BackgroundWork.reads) {
        val todo = rangeMutex.withLock {
            keys.filter { !guideRangeCache.covers(it, fromMs, toMs) }
        }
        if (todo.isEmpty()) return@launch
        val got = browsingRange(fromMs, toMs, lightPrograms, todo) ?: return@launch
        rangeMutex.withLock {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (token != guideShowing.get()) return@withLock
            val merged = HashMap(_programs.value)
            got.forEach { (key, list) -> merged[key] = addShows(merged[key], list) }
            guideRangeCache.record(todo, fromMs, toMs)
            _programs.value = retainGuideRanges(merged)
        }
    }
}

// ---------------------------------------------------------------- a group's full guide
internal suspend fun LiveTvRepository.releaseOffScreenGuide() {
    if (!guideInDb) return
    rangeMutex.withLock {
        val viewport = guideViewport
        val kept = guideRangeCache.retain(_programs.value, noBaseWindow, viewport.keys, viewport.window,
            basePrograms = guideNowNext.programs(), pinnedWindows = pinnedGuideWindows(),
            maxChannels = 0, maxPrograms = 0)
        fullRangeChannels.removeAll(kept.incomplete)
        if (kept.programs !== _programs.value) _programs.value = kept.programs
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
 * The group on screen: its channels' listings for every day the guide keeps (Guide Days
 * Ahead), read in the background, so scrolling ahead in it never runs into the end of
 * what's loaded. Only the group's first 128 channels on small heaps, or at most
 * [MAX_FULL_RANGE_CHANNELS] otherwise. Visible rows beyond that are read on demand.
 */
fun LiveTvRepository.ensureFullRange(channelKeys: List<String>) {
    if (!guideInDb || channelKeys.isEmpty()) return
    val keys = guideKeysFor(channelKeys).take(guidePrefetchLimit)
    fullRangeJob?.cancel()
    val token = guideShowing.get()
    fullRangeJob = scope.launch(BackgroundWork.reads) {
        val settings = prefs.currentSettings()
        val now = System.currentTimeMillis() - settings.epgOffsetMinutes * 60_000L
        val from = now - HOUR
        val to = now + settings.epgFutureDays.coerceAtLeast(1) * 24 * HOUR
        val todo = rangeMutex.withLock {
            keys.filter { it !in fullRangeChannels || !guideRangeCache.covers(it, from, to - HOUR) }
        }
        // A batch at a time, so the first channels fill in quickly and a group change
        // stops the rest.
        for (batch in todo.chunked(60)) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            val got = browsingRange(from, to, light = lightPrograms, channels = batch) ?: return@launch
            rangeMutex.withLock {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                if (token != guideShowing.get()) return@launch
                val merged = HashMap(_programs.value)
                batch.forEach { ch ->
                    val list = got[ch].orEmpty()
                    val cur = merged[ch]
                    merged[ch] = if (list.isEmpty()) cur ?: return@forEach else addShows(cur, list)
                }
                guideRangeCache.record(batch, from, to)
                fullRangeChannels += batch
                _programs.value = retainGuideRanges(merged)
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
    // missingOnly: channels the guide file has nothing for. Most Xtream apps read each
    // channel's listings from the provider's API by stream number, so they show a guide
    // even when the guide file's ids don't line up with the channel list; this does the same.
    // Archive listings belong to the original channel, whichever spot asked for them.
    val originals = channels.map { ch ->
        val base = ChannelPlacement.baseKeyOf(ch.key)
        if (base == ch.key) ch else ch.copy(key = base)
    }.distinctBy { it.key }
    val wanted = originals.filter { ch ->
        ch.key !in archiveFetched && (!missingOnly || ch.stalkerRef == null) &&
            (if (missingOnly) _programs.value[ch.key].isNullOrEmpty() else ch.catchup != null)
    }
    if (wanted.isEmpty()) return

    wanted.forEach { archiveFetched += it.key }
    if (System.currentTimeMillis() < archivePausedUntil) {
        wanted.forEach { archiveFetched -= it.key }
        return
    }
    scope.launch {
        val playlists = prefs.currentPlaylists().associateBy { it.id }
        val settings = prefs.currentSettings()
        val overrides = runCatching { prefs.userState.first().epgOverrides }.getOrDefault(emptyMap())
        wanted.forEach { ch ->
            val pl = playlists[ch.sourceId]?.takeIf { it.hasCatalog } ?: return@forEach
            if (pl.isStalker) {
                // Bulk guide loading stays one streaming request. Archive dates are fetched only
                // when the existing guide UI asks for a channel's catch-up, never during import.
                if (!missingOnly && ch.stalkerRef != null && ch.catchup != null) archivePermits.withPermit {
                    try { loadStalkerArchive(pl, ch, overrides) }
                    catch (cancelled: kotlinx.coroutines.CancellationException) { archiveFetched -= ch.key; throw cancelled }
                    catch (_: Exception) { archiveFetched -= ch.key; Log.w(TAG, "Stalker archive is unavailable") }
                }
                return@forEach
            }
            val streamId = Regex("""/(\d+)(?:\.[a-z0-9]+)?(?:\?.*)?$""", RegexOption.IGNORE_CASE)
                .find(ch.url)?.groupValues?.get(1) ?: return@forEach
            archivePermits.withPermit {
                // The provider said "too many requests": leave it alone for a few minutes, so
                // these lookups never stand between you and playing something.
                if (System.currentTimeMillis() < archivePausedUntil) { archiveFetched -= ch.key; return@withPermit }
                archiveSpacingMs.takeIf { it > 0 }?.let { kotlinx.coroutines.delay(it) }
                runCatching {
                    val url = "${pl.xtreamBase()}/player_api.php?username=" +
                        java.net.URLEncoder.encode(pl.xtreamUsername.trim(), "UTF-8") +
                        "&password=" + java.net.URLEncoder.encode(pl.xtreamPassword.trim(), "UTF-8") +
                        "&action=get_simple_data_table&stream_id=$streamId"
                    val json = JSONObject(getText(url, pl.userAgent.ifBlank { DEFAULT_UA }))
                    // It answered: the pace comes back up.
                    if (archiveSpacingMs > 0) archiveSpacingMs = (archiveSpacingMs / 2).let { if (it < 500) 0L else it }
                    val arr = json.optJSONArray("epg_listings") ?: return@runCatching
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
                    if (list.isEmpty()) return@runCatching
                    list.sortBy { it.startMs }
                    // Moved like the rest of this channel's listings (its guide's time shift).
                    val shift = guideShiftMs(ch, overrides)
                    if (shift != 0L) for (i in list.indices) list[i] = list[i].let { it.copy(startMs = it.startMs + shift, stopMs = it.stopMs + shift) }
                    val now = System.currentTimeMillis()
                    // Keep what the guide file already has from about now on; the archive
                    // fills in the past.
                    val pastEnd = minOf(now, list.last().stopMs)
                    // Only as far back as "Past guide kept", like the guide file's listings
                    // (the provider's list went back its whole catch-up, whatever the setting).
                    val keptFrom = now - settings.epgPastHours.coerceAtLeast(1) * HOUR
                    val past = list.filter { it.startMs < pastEnd && it.stopMs > keptFrom }
                    val existing = _programs.value[ch.key].orEmpty()
                    // Beyond the end of the guide file's listings, the archive's later
                    // shows are used too (some guide files only cover a day ahead).
                    val existingEnd = if (guideInDb) guideDb.channelEnd(ch.key) ?: now
                        else existing.maxOfOrNull { it.stopMs } ?: now
                    val later = list.filter { it.startMs >= maxOf(existingEnd, now) }
                    if (past.isEmpty() && later.isEmpty()) return@runCatching
                    val from = past.firstOrNull()?.startMs ?: pastEnd
                    // Shows already there stay wherever the archive has nothing at that time
                    // (some providers leave hours out of it).
                    val keep = existing.filter { e -> e.startMs >= pastEnd || past.none { it.startMs < e.stopMs && it.stopMs > e.startMs } }
                    val merged = (past + keep + later).sortedBy { it.startMs }
                        .fold(ArrayList<EpgProgram>()) { acc, p -> if (acc.isEmpty() || p.startMs >= acc.last().stopMs - 60_000) acc += p; acc }
                    if (guideInDb) runCatching {
                        if (past.isNotEmpty()) guideDb.putChannelRange(ch.key, from, pastEnd, past)
                        if (later.isNotEmpty()) guideDb.putChannelRange(ch.key, later.first().startMs, later.last().stopMs, later)
                    }
                    val displayAt = guideClock()
                    val request = if (guideInDb) rangeMutex.withLock { guideNowNext.request(listOf(ch.key), displayAt) } else null
                    val base = if (guideInDb) guideDb.nowNext(displayAt, channels = listOf(ch.key)) else emptyMap()
                    rangeMutex.withLock {
                        if (guideInDb) {
                            guideRangeCache.track(ch.key)
                            if (request != null) guideNowNext.record(request, base)
                        }
                        val next = _programs.value + (ch.key to merged)
                        _programs.value = if (guideInDb) retainGuideRanges(next) else next
                    }
                    if (missingOnly && !apiFillReported) {
                        apiFillReported = true
                        LIVE_REPORT.add("Guide: listings for channels the guide file doesn't cover are coming from the Xtream API (first: ${ch.name})")
                    }
                }.onFailure {
                    Log.w(TAG, "Catch-up archive for ${ch.name} unavailable", it)
                    if (it.message?.contains("429") == true) {
                        // Slow down rather than stop: the next lookups wait longer, and the
                        // pace recovers as the provider answers again.
                        archiveSpacingMs = (archiveSpacingMs * 2).coerceIn(2_000L, 60_000L)
                        archivePausedUntil = System.currentTimeMillis() + archiveSpacingMs
                        archiveFetched -= ch.key
                        LIVE_REPORT.add("Provider said too many requests (HTTP 429): catch-up lookups now ${archiveSpacingMs / 1000} s apart")
                    }
                }
            }
        }
    }
}
internal suspend fun LiveTvRepository.loadStalkerArchive(pl: PlaylistSource, ch: LiveChannel, overrides: Map<String, EpgAssignment>) {
    val ref = ch.stalkerRef ?: return
    if (ref.sourceIdentity != com.nuvio.tv.livetv.stalker.StalkerGateway.identity(pl))
        throw com.nuvio.stalker.StalkerException(com.nuvio.stalker.StalkerError.STALE_SESSION)
    val days = ch.catchup?.days?.takeIf { it > 0 } ?: return
    val client = stalker.client(pl)
    val zone = runCatching { java.time.ZoneId.of(pl.stalkerConfig?.timezone ?: "UTC") }.getOrElse {
        throw com.nuvio.stalker.StalkerException(com.nuvio.stalker.StalkerError.GUIDE_TIMEZONE_UNSUPPORTED)
    }
    val today = java.time.Instant.ofEpochMilli(System.currentTimeMillis()).atZone(zone).toLocalDate()
    val shift = guideShiftMs(ch, overrides)
    val imported = ArrayList<EpgProgram>()
    // Do not assume the bulk EPG contains past shows: portals expose their archive by date.
    for (offset in 0..days) {
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        for (p in client.archiveGuide(ref.providerId, today.minusDays(offset.toLong()).toString())) {
            imported += EpgProgram(p.startMillis + shift, p.stopMillis + shift, p.title,
                description = p.description, category = p.category,
                providerProgramId = p.archiveProgramId,
                providerSourceIdentity = ref.sourceIdentity.takeIf { p.archiveProgramId != null })
        }
    }
    // Only as far back as "Past guide kept", like the guide file's listings.
    val keptFrom = System.currentTimeMillis() - prefs.currentSettings().epgPastHours.coerceAtLeast(1) * HOUR
    imported.removeAll { it.stopMs <= keptFrom }
    if (imported.isEmpty()) return
    stalker.assertCurrent(pl)
    val from = imported.minOf { it.startMs }
    val to = imported.maxOf { it.stopMs }
    // Preserve any guide rows the archive omits, and let an archive row add its replay id.
    val existing = if (guideInDb) guideDb.channelRange(ch.key, from, to) else _programs.value[ch.key].orEmpty()
    val merged = (existing + imported).associateBy { it.startMs }.values.sortedBy { it.startMs }
    stalker.assertCurrent(pl)
    val displayAt = guideClock()
    rangeMutex.withLock {
        prefs.withCurrentPlaylist(pl) {
            if (guideInDb) guideDb.putChannelRange(ch.key, from, to, merged)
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
