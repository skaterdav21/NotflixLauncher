package com.nuvio.tv.livetv.data

import android.util.Log
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.EpgAssignment
import com.nuvio.tv.livetv.model.EpgChannelEntry
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvLoadReport as LIVE_REPORT
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.record.LiveTvNotice
import com.nuvio.tv.ui.util.datePattern
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import com.nuvio.tv.livetv.data.LiveTvRepository.EpgTarget
import com.nuvio.tv.livetv.data.LiveTvRepository.MergedHits
import com.nuvio.tv.livetv.data.LiveTvRepository.Companion.GUIDE_COLLAPSE_ACCEPT_AFTER
import com.nuvio.tv.livetv.data.LiveTvRepository.Companion.GUIDE_COLLAPSE_FILE
import com.nuvio.tv.livetv.data.LiveTvRepository.Companion.HOUR
import com.nuvio.tv.livetv.data.LiveTvRepository.Companion.MIN_GUIDE_FOR_COLLAPSE_CHECK
import com.nuvio.tv.livetv.data.LiveTvRepository.Companion.PLACEHOLDER_TITLES
import com.nuvio.tv.livetv.data.LiveTvRepository.Companion.REUSE_MAX_AGE_MS
import com.nuvio.tv.livetv.data.LiveTvRepository.Companion.TAG
import com.nuvio.tv.livetv.data.LiveTvRepository.Companion.guideCountry
import com.nuvio.tv.livetv.data.LiveTvRepository.Companion.idName
import com.nuvio.tv.livetv.data.LiveTvRepository.Companion.normalize
import com.nuvio.tv.livetv.data.LiveTvRepository.Companion.sameCountry
import com.nuvio.stalker.streamUsableGuide
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

internal suspend fun LiveTvRepository.buildPrograms(settings: LiveTvSettings, targets: List<EpgTarget>, forceRead: Boolean = false) {
    val t0 = System.currentTimeMillis()
    guideSkippedForMemory = false
    BackgroundWork.guideBuilding.value = true
    try { BackgroundWork.heavy { buildProgramsInner(settings, targets, forceRead) } } finally { BackgroundWork.guideBuilding.value = false }
    LIVE_REPORT.add("Guide matched and stored: ${_programs.value.size} channels in ${System.currentTimeMillis() - t0} ms")
    if (guideSkippedForMemory) scheduleSkippedGuideRetry()
}
/**
 * Tries the left-out guide again a little later, quietly, instead of waiting for the next
 * scheduled update: memory is usually free again once the update that ran short has finished.
 * Waits while something plays and while other heavy work runs; gives up after three tries.
 */
internal fun LiveTvRepository.scheduleSkippedGuideRetry() {
    if (skippedGuideRetry?.isActive == true) return
    skippedGuideRetry = scope.launch(BackgroundWork.quietUpdate) {
        var tries = 0
        while (guideSkippedForMemory && tries++ < 3) {
            delay(2 * 60_000L)
            BackgroundWork.awaitIdle()
            BackgroundWork.awaitNoHeavy()
            mutex.withLock {
                if (!guideSkippedForMemory) return@withLock
                LIVE_REPORT.add("Guide: trying the guide left out for memory again (try $tries of 3)")
                routineRun = true
                try { buildPrograms(prefs.currentSettings(), collectEpgTargets()) }
                finally {
                    routineRun = false
                    _status.value = _status.value.copy(loading = false, message = null)
                }
            }
        }
    }
}
/**
 * Matches the guides to the channels and stores the result.
 *
 * Each guide file's listings are kept in the guide database under the guide channel they
 * belong to, and playlist channels only point at a guide channel. So a guide file that hasn't
 * changed since it was last read isn't read again (only the matching is done again, which
 * takes moments), and nothing is copied: before, every update read every guide file from
 * start to finish, stored it, copied it out per playlist channel and deleted the first copy,
 * even when only one playlist or one guide had changed.
 * [forceRead]: read every guide file again for Full EPG Scan or recovery.
 */
internal suspend fun LiveTvRepository.buildProgramsInner(settings: LiveTvSettings, targets: List<EpgTarget>, forceRead: Boolean = false) = withContext(BackgroundWork.cpu()) {
    val automatic = BackgroundWork.isAutomaticUpdate()
    val paceParser = automatic && com.nuvio.tv.ui.screens.settings.MemoryBudget.isLowRamTier
    val all = _channels.value
    if (all.isEmpty()) {
        rangeMutex.withLock {
            guideShowing.incrementAndGet()
            rangeBusy.set(0)
            guideRangeCache.clear()
            guideNowNext.clear()
            fullRangeChannels.clear()
            _programs.value = emptyMap()
            storedGuideMode.value = false
        }
        return@withContext
    }
    // Channels no profile shows (hidden, or in a hidden group, in every profile) get no
    // listings: nobody sees them, and big providers' hidden groups made the guide database
    // many times bigger than what's watched. Showing them again reads their listings back.
    val hidden = prefs.currentHiddenEverywhere()
    val skipped = HashSet<String>()
    val shownChannels = all.filter { c -> (!hidden.hides(c.key, c.groupId)).also { shown -> if (!shown) skipped += c.key } }
    // The same guide files that were just refused (see "kept the stored guide" below): reading
    // them again would only be refused again, so the stored guide stays without the work.
    if (!forceRead) readGuideCollapse()?.let { (fp, _) ->
        if (fp == guideFingerprint(settings, targets)) {
            LIVE_REPORT.add("Guide: same guide files as the read that was kept back; stored guide stays")
            return@withContext
        }
    }
    LIVE_REPORT.add(
        "Guide matching: ${shownChannels.size} of ${all.size} channels shown somewhere" +
            " (${shownChannels.count { !it.tvgId.isNullOrBlank() }} with a tvg-id)"
    )
    // Copy spots with a guide picked for that spot alone join the matching as channels
    // of their own, so their listings are stored under the spot's tag. Spots without
    // their own guide read the original's listings and need nothing here.
    val userNow = prefs.userState.first()
    // Built only when a copy spot has a guide of its own (a map of every channel otherwise).
    val byBaseKey by lazy { shownChannels.associateBy { it.key } }
    val spotChannels = buildList {
        val spots = HashSet<String>()
        userNow.channelCopies.values.forEach { spots += it }
        userNow.customGroups.forEach { spots += it.channelKeys }
        spots.forEach { spot ->
            if (spot in userNow.epgOverrides) {
                byBaseKey[ChannelPlacement.baseKeyOf(spot)]?.let { base ->
                    add(base.copy(key = spot, groupId = ChannelPlacement.groupOf(spot) ?: base.groupId))
                }
            }
        }
    }
    val channels = if (spotChannels.isEmpty()) shownChannels else shownChannels + spotChannels
    // Which playlist the channels come from (so "171,518 channels" can be told apart: one huge
    // playlist, or several), and how full the app's memory is to begin with.
    run {
        val counts = all.groupingBy { it.sourceId }.eachCount()
        LIVE_REPORT.add("Playlists: " + counts.entries.sortedByDescending { it.value }.joinToString { "${it.key.take(12)} ${it.value}" })
        val rt = Runtime.getRuntime()
        LIVE_REPORT.add("Memory before matching: ${(rt.totalMemory() - rt.freeMemory()) / 1048576} of ${rt.maxMemory() / 1048576} MB")
    }
    val now = System.currentTimeMillis()
    val windowStart = now - settings.epgPastHours.coerceAtLeast(1) * HOUR
    val futureMs = settings.epgFutureDays.coerceAtLeast(1) * 24 * HOUR
    val windowEnd = now + futureMs

    // Hand-picked guides (long-press > Change EPG) win over automatic matching.
    // Only the hand-picked keys are looked up (not a set of every channel's key).
    val overrides = userNow.epgOverrides.let { picked ->
        if (picked.isEmpty()) emptyMap()
        else {
            val present = HashSet<String>()
            channels.forEach { if (it.key in picked) present += it.key }
            picked.filterKeys { it in present }
        }
    }

    val nameMatchers = GuideNameMatchers()
    val byTvgId = HashMap<String, List<LiveChannel>>()
    val byName = HashMap<String, List<LiveChannel>>()
    fun addToIndex(index: MutableMap<String, List<LiveChannel>>, key: String, channel: LiveChannel) {
        // Most IDs and names belong to one channel. Only allocate a growable array for aliases.
        when (val matches = index[key]) {
            null -> index[key] = listOf(channel)
            is ArrayList -> matches.add(channel)
            else -> index[key] = ArrayList<LiveChannel>(matches.size + 1).apply {
                addAll(matches)
                add(channel)
            }
        }
    }
    // No guide can use these indexes when this setup has no EPG sources.
    // Add-on lists with guide matching switched off: their channels only get listings that
    // were picked by hand (they have no guide ids, so name matching is all they'd get).
    val noNameMatch = nameMatchOff()
    if (targets.isNotEmpty()) channels.forEach { c ->
        if (c.key in overrides) return@forEach
        // An add-on channel's own id: its list's own guide (when it has one) lists it under that.
        val addonId = if (c.tvgId.isNullOrBlank()) AddonChannels.channelId(c.url) else null
        if (addonId != null) {
            addToIndex(byTvgId, addonId.lowercase(), c)
            // Guide matching off: only the add-on's own guide (by id), no matching by name.
            if (c.sourceId in noNameMatch) return@forEach
            val tvgKey = normalize(c.tvgName ?: "", nameMatchers)
            if (tvgKey.isNotEmpty()) addToIndex(byName, tvgKey, c)
            if (c.name != c.tvgName) normalize(c.name, nameMatchers).takeIf { it.isNotEmpty() && it != tvgKey }
                ?.let { addToIndex(byName, it, c) }
            return@forEach
        }
        if (c.sourceId in noNameMatch) return@forEach
        c.tvgId?.lowercase()?.let { addToIndex(byTvgId, it, c) }
        // Each channel goes into a name's list once, even when its names read the same.
        val tvgKey = normalize(c.tvgName ?: "", nameMatchers)
        if (tvgKey.isNotEmpty()) addToIndex(byName, tvgKey, c)
        val nameKey = if (c.name == c.tvgName) tvgKey else normalize(c.name, nameMatchers)
        if (nameKey.isNotEmpty() && nameKey != tvgKey) addToIndex(byName, nameKey, c)
        // The tvg-id read as a name ("GloboSP.br" ~ a guide channel called "Globo SP").
        c.tvgId?.let { idName(it, nameMatchers) }?.takeIf { it.length >= 3 && it != tvgKey && it != nameKey }?.let { k ->
            addToIndex(byName, k, c)
        }
    }
    if (com.nuvio.tv.BuildConfig.IS_DEBUG_BUILD) {
        val rt = Runtime.getRuntime()
        LIVE_REPORT.add("Guide matching: indexed ${byTvgId.size} ids and ${byName.size} names; " +
            "Java heap ${(rt.totalMemory() - rt.freeMemory()) / 1048576} MB")
    }

    // What an earlier run left when it was interrupted (the app closed mid-update) is marked for
    // clearing up; the deleting itself happens in the background, after the guide is on screen.
    guideDb.tidy()

    /**
     * One guide file as far as matching goes: its channel list, what's known about each guide
     * channel kept from it, and which of its guide channels the playlist channels could use.
     */
    class GuideRead(
        val target: EpgTarget,
        val order: Int,
        val entries: List<EpgChannelEntry>,
        val meta: Map<String, EpgDatabase.StagedMeta>,
        val idHits: Map<String, Collection<LiveChannel>>,
        val nameHits: Map<String, Collection<LiveChannel>>,
        val reused: Boolean,
        /** Logos of the guide channels kept after [slim] (the full channel list is let go). */
        val icons: Map<String, String> = emptyMap()
    )
    /**
     * Once a guide's report is written, only what picking between guides needs is kept from
     * it: the counts and logos of the guide channels that matched or were picked by hand. Its
     * whole channel list (tens of thousands of names and logo links on big guides) used to
     * stay in memory while the next guide was read, which left the second guide no room.
     */
    fun slim(read: GuideRead): GuideRead {
        val needed = HashSet<String>((read.idHits.size + read.nameHits.size) * 2 + 16)
        needed += read.idHits.keys
        needed += read.nameHits.keys
        overrides.values.forEach { if (it.sourceId == read.target.fileId) needed += it.xmltvId }
        val icons = HashMap<String, String>()
        read.entries.forEach { e -> if (e.id in needed) e.icon?.takeIf { it.isNotBlank() }?.let { icons[e.id] = it } }
        val meta = HashMap<String, EpgDatabase.StagedMeta>(needed.size * 2)
        needed.forEach { id -> read.meta[id]?.let { meta[id] = it } }
        return GuideRead(read.target, read.order, emptyList(), meta, read.idHits, read.nameHits, read.reused, icons)
    }
    // What a guide's stored listings depend on besides the file itself: the hours kept.
    val windowStamp = "|${settings.epgPastHours}|${settings.epgFutureDays}"

    /**
     * A guide file's listings, in the guide database: used as they are when the file was
     * already read in and nothing it depends on has changed, otherwise read in now. Not a
     * suspending function on purpose: a read is written in one go, on one thread.
     * [force]: read the file even if its stored copy looks up to date.
     */
    fun readGuide(order: Int, target: EpgTarget, force: Boolean): GuideRead? {
        val file = epgFile(target.fileId)
        val src = target.fileId
        val stamp = targetStamp(target) + windowStamp
        val pinnedIds = overrides.values.filter { it.sourceId == target.fileId }.mapTo(HashSet()) { it.xmltvId }
        // A guide channel's matches point at the playlist index's own lists (no copy each);
        // only a guide channel matched through more than one list gets a merged set.
        val idHits = HashMap<String, Collection<LiveChannel>>()
        val nameHits = HashMap<String, Collection<LiveChannel>>()
        val matchedNames = HashSet<String>()
        fun matchEntry(id: String, names: List<String>) {
                byTvgId[id.lowercase()]?.let { addHit(idHits, id, it) }
                // Names match only within the same country: "AT| TV1" isn't Bulgaria's "TV1.bg".
            val theirs = guideCountry(id, nameMatchers)
            matchedNames.clear()
            fun matchName(key: String) {
                val candidates = byName[key] ?: return
                if (!matchedNames.add(key)) return
                val ok = sameCountry(candidates, theirs)
                        if (ok.isNotEmpty()) addHit(nameHits, id, ok)
                    }
            names.forEach { matchName(normalize(it, nameMatchers)) }
            matchName(normalize(id, nameMatchers))
            matchName(idName(id, nameMatchers))
        }
        // A guide with no channel list: a guide channel is wanted when a playlist channel could
        // use it (the same id / name test the matching uses) or it's picked by hand.
        fun wantedUnlisted(id: String): Boolean =
            byTvgId.containsKey(id.lowercase()) || byName.containsKey(normalize(id, nameMatchers)) || byName.containsKey(idName(id, nameMatchers)) || id in pinnedIds
        fun done(entries: List<EpgChannelEntry>, meta: Map<String, EpgDatabase.StagedMeta>, reused: Boolean): GuideRead {
            if (idHits.isEmpty() && nameHits.isEmpty()) {
                // Guide had no <channel> list before programs: match program channel ids directly.
                meta.keys.forEach { id ->
                    byTvgId[id.lowercase()]?.let { addHit(idHits, id, it) }
                    (byName[normalize(id, nameMatchers)] ?: byName[idName(id, nameMatchers)])?.let { l ->
                        val ok = sameCountry(l, guideCountry(id, nameMatchers))
                        if (ok.isNotEmpty()) addHit(nameHits, id, ok)
                    }
                }
            }
            return GuideRead(target, order, entries, meta, idHits, nameHits, reused)
        }
        /**
         * The guide channels wanted from a guide whose shows came before any channel list:
         * every channel id it mentions that a playlist channel could use, plus hand-picked ones.
         */
        fun wantedUnlistedFrom(ids: Collection<String>): Set<String> = ids.filterTo(HashSet()) { wantedUnlisted(it) } + pinnedIds
        /**
         * The stored copy's channel list, and the guide channels wanted from it now: worked out
         * exactly the way a read of the file works them out (from the channels it lists before
         * its first show, which also fills in the matches; or by id alone when it lists none).
         */
        fun stored(state: EpgDatabase.SourceState): Pair<List<EpgChannelEntry>, Set<String>>? {
            val list = runCatching { guideDb.sourceChannels(src) }.getOrNull() ?: return null
            val entries = list.map { (id, names, icon) -> EpgChannelEntry(id, names, icon) }
            idHits.clear(); nameHits.clear()
            val wanted = if (state.listed > 0) {
                for (i in 0 until minOf(entries.size, state.listed)) {
                    val entry = entries[i]
                    matchEntry(entry.id, entry.names)
                }
                idHits.keys + nameHits.keys + pinnedIds
            } else {
                val extra = runCatching { guideDb.sourceExtraIds(src) }.getOrNull() ?: return null
                wantedUnlistedFrom(entries.map { it.id } + extra)
            }
            return entries to wanted
        }
        /** Reading the file didn't work out: what was stored from it before is kept in use. */
        fun fallBack(): GuideRead? {
            val state = runCatching { guideDb.sourceState(src) }.getOrNull() ?: return null
            val (entries, _) = stored(state) ?: return null
            LIVE_REPORT.add("Guide \"${target.name}\": kept the listings stored from it before")
            return done(entries, state.meta, reused = true)
        }

        if (!file.exists()) {
            LIVE_REPORT.add("Guide \"${target.name}\": no file downloaded yet")
            return fallBack()
        }
        val before = runCatching { guideDb.sourceState(src) }.getOrNull()
        if (!force) {
            val state = before
            if (state != null && state.stamp == stamp) {
                // The file had more days than were kept, and that was a while ago: reading it
                // again brings the later days in (the days kept count from when it's read).
                val cutShort = (state.meta.values.maxOfOrNull { it.lastStop } ?: 0L) >= state.made + futureMs - HOUR
                val old = cutShort && now - state.made > REUSE_MAX_AGE_MS
                val got = if (old) null else stored(state)
                if (got != null) {
                    val (entries, wanted) = got
                    val missing = wanted.count { it !in state.meta }
                    if (missing == 0) {
                        LIVE_REPORT.add("Guide \"${target.name}\": file unchanged, used the listings stored before (${state.meta.count { it.value.count > 0 }} guide channels)")
                        return done(entries, state.meta, reused = true)
                    }
                    LIVE_REPORT.add("Guide \"${target.name}\": file unchanged, but $missing more of its channels are needed now: reading it again")
                } else if (old) {
                    LIVE_REPORT.add("Guide \"${target.name}\": file unchanged, read again for its later days")
                }
                idHits.clear(); nameHits.clear()
            }
        }

        // Memory nearly full (a huge playlist): reading another guide would freeze the
        // app, so it's left for later and the report says so.
        if (order > 0) {
            val rt = Runtime.getRuntime()
            fun used() = rt.totalMemory() - rt.freeMemory()
            if (used() > rt.maxMemory() * 0.85) System.gc()
            if (used() > rt.maxMemory() * 0.85) {
                LIVE_REPORT.add("Guide \"${target.name}\" skipped: memory nearly full (${used() / 1048576} of ${rt.maxMemory() / 1048576} MB)")
                guideSkippedForMemory = true
                // Its listings from before stay in use: nothing to see, so nothing said during
                // an automatic update. With nothing kept from it, it's always said.
                val kept = fallBack()
                setStatus(loading = true, message = statusText(R.string.iptv_repository_status_guide_memory_skipped, target.name), loud = kept == null)
                return kept
            }
        }
        // How far through each guide file it is, so a big guide doesn't look frozen.
        val fileSize = file.length().coerceAtLeast(1L)
        var shownAt = 0L
        val showProgress: (Long) -> Unit = { bytes ->
            val at = System.currentTimeMillis()
            if (at - shownAt > 750) {
                shownAt = at
                setStatus(loading = true, message = readingGuideMessage(target.name, order + 1, targets.size, (bytes * 100 / fileSize).coerceIn(0, 99)))
            }
        }
        setStatus(loading = true, message = readingGuideMessage(target.name, order + 1, targets.size))
        val readStart = System.currentTimeMillis()
        if (com.nuvio.tv.BuildConfig.IS_DEBUG_BUILD) {
            LIVE_REPORT.add("Guide \"${target.name}\": starting XMLTV staging")
        }
        val writer = runCatching { guideDb.startSource(src) }
            .onFailure { Log.w(TAG, "Couldn't start storing ${target.name}", it) }.getOrNull()
        if (writer == null) { LIVE_REPORT.add("Guide \"${target.name}\": couldn't be stored"); return fallBack() }
        var selected: Set<String>? = null
        var listed = 0
        // Guide channels no playlist channel used last time (another guide was the better
        // pick): their shows are only counted, not stored, so they aren't written and deleted
        // again at every update. If one becomes the pick, the file is read once more for it.
        val countOnly: Set<String> =
            if (force || before == null) emptySet()
            else before.meta.filterValues { !it.hasRows && it.count > 0 }.keys - pinnedIds
        var batches = 0
        val parsed = runCatching {
            openMaybeGzip(file, showProgress).use { input ->
                XmltvParser.parse(
                    input, windowStart, windowEnd,
                    // No channel list in this guide: keep only shows for channels the matching
                    // can use (the same id / name test) or picked by hand.
                    keepUnlisted = { id -> wantedUnlisted(id) },
                    // Each channel's shows go to the database as soon as they're read, with
                    // this guide's own time shift applied as they're stored.
                    onPrograms = { xid, list ->
                        // The staging writer owns this thread. Yield a short timeslice without
                        // suspending its transaction or delaying playback/visible guide reads.
                        if (paceParser && ++batches % 64 == 0 && !manualQueued.value && BackgroundWork.remoteInputActive()) {
                            Thread.sleep(4)
                        }
                        writer.add(xid, cleanListings(list).shiftedBy(target.shiftMs), { isPlaceholder(it) }, keepRows = xid !in countOnly)
                    },
                    selectChannels = { xmlChannels ->
                        xmlChannels.values.forEach { matchEntry(it.id, it.displayNames) }
                        if (xmlChannels.isEmpty()) null
                        else (idHits.keys + nameHits.keys + pinnedIds).also { selected = it; listed = xmlChannels.size }
                    }
                )
            }
        }.onFailure {
            writer.abort()
            Log.w(TAG, "EPG parse ${target.name} failed", it)
            if (isStorageFull(it)) {
                LIVE_REPORT.add("Guide \"${target.name}\": storage full while storing it (${runCatching { baseDir.usableSpace / 1048576 }.getOrDefault(-1)} MB free); kept the listings from before")
                LiveTvNotice.show(statusText(R.string.iptv_repository_status_guide_update_failed, target.name, statusText(R.string.iptv_repository_status_storage_full_short)))
                return fallBack()
            }
            val start = runCatching {
                openMaybeGzip(file).use { inp -> String(inp.readNBytesCompat(120), Charsets.UTF_8) }
            }.getOrDefault("").replace(Regex("\\s+"), " ").trim()
            LIVE_REPORT.add("Guide \"${target.name}\" couldn't be read (${it.message?.take(140) ?: it.javaClass.simpleName}); ${file.length() / 1024} KB starting \"$start\"")
        }.getOrNull() ?: return fallBack()
        parsed.error?.let { err ->
            LIVE_REPORT.add("Guide \"${target.name}\" is broken at $err. Kept what was read before that.")
        }
        val entries = if (parsed.channels.isNotEmpty()) {
            parsed.channels.values.map { EpgChannelEntry(it.id, it.displayNames, it.icon) }
        } else {
            // No channel list: every channel the shows mention (kept or not), for Change EPG.
            parsed.programChannelIds.map { EpgChannelEntry(it, emptyList(), null) }
        }
        // Every guide channel this read looked for, with or without shows in the days kept: the
        // next update works out the same list from the stored copy, so the file isn't read
        // again just for a guide channel that has nothing.
        val listedIds = entries.mapTo(HashSet()) { it.id }
        val extraIds = if (selected == null) parsed.programChannelIds.filter { it !in listedIds } else emptyList()
        val kept = selected ?: wantedUnlistedFrom(listedIds + extraIds)
        // A guide file broken part-way (cut off, bad characters) is still used for what it has,
        // but not when the listings stored from it before reach further ahead: a short broken
        // copy then replaced a good one, leaving channels with empty guides for days.
        if (parsed.error != null && before != null) {
            val (newCount, newLast) = writer.progress()
            val oldLast = before.meta.values.maxOfOrNull { if (it.hasRows) it.lastStop else 0L } ?: 0L
            val oldCount = before.meta.values.sumOf { if (it.hasRows) it.count.toLong() else 0L }
            if (oldLast > now && oldLast > newLast && newCount < oldCount) {
                writer.abort()
                LIVE_REPORT.add("Guide \"${target.name}\": the new copy is broken and has less in it ($newCount listings) than the one stored before ($oldCount); kept the stored one")
                return fallBack()
            }
        }
        val meta = runCatching { writer.finish(stamp, entries.map { Triple(it.id, it.names, it.icon) }, kept, listed, extraIds, keepFrom = windowStart, isPlaceholder = { isPlaceholder(it) }) }
            .onFailure {
                writer.abort(); Log.w(TAG, "Couldn't store ${target.name}", it)
                if (isStorageFull(it)) {
                    LIVE_REPORT.add("Guide \"${target.name}\": storage full while saving it; kept the listings from before")
                    LiveTvNotice.show(statusText(R.string.iptv_repository_status_guide_update_failed, target.name, statusText(R.string.iptv_repository_status_storage_full_short)))
                }
            }
            .getOrNull() ?: run { LIVE_REPORT.add("Guide \"${target.name}\": couldn't be stored"); return fallBack() }
        LIVE_REPORT.add(
            "Guide \"${target.name}\": read and stored in ${(System.currentTimeMillis() - readStart) / 1000} s " +
                "(${meta.values.sumOf { if (it.hasRows) it.count else 0 }} listings" +
                (if (countOnly.isEmpty()) ")" else ", ${meta.values.sumOf { if (it.hasRows) 0 else it.count }} more not needed)")
        )
        return done(entries, meta, reused = false)
    }

    val reads = LinkedHashMap<String, GuideRead>()
    for ((order, target) in targets.withIndex()) {
        if (automatic) BackgroundWork.awaitRemoteIdle(manualQueued)
        val read = readGuide(order, target, force = forceRead) ?: continue
        reads[target.fileId] = read
        val meta = read.meta
        val entries = read.entries
        setStatus(loading = true, message = matchingGuideMessage(target.name, order + 1, targets.size))
        // How far ahead this guide's listings actually go (the file's own last show), so a
        // guide that stops early can be told apart from the app cutting it short.
        run {
            val lastStop = meta.values.maxOfOrNull { it.lastStop } ?: 0L
            // A guide whose listings have all run out: the next download asks for the whole
            // file (not "only if changed"), in case a cache keeps answering "not changed".
            if (lastStop in 1 until System.currentTimeMillis()) {
                val file = epgFile(target.fileId)
                runCatching { File(file.parentFile, file.name + ".meta").delete() }
            }
            if (lastStop > 0) {
                val fmt = java.text.SimpleDateFormat(datePattern("EEEdMMM") + ", " + com.nuvio.tv.livetv.ui.LiveClock.timePattern(), java.util.Locale.getDefault())
                val hours = ((lastStop - System.currentTimeMillis()) / HOUR).coerceAtLeast(0)
                LIVE_REPORT.add(
                    "Guide \"${target.name}\": listings until ${fmt.format(java.util.Date(lastStop))} " +
                        "(about $hours hours ahead; set to ${settings.epgFutureDays} days)"
                )
            }
        }
        var count = 0
        read.idHits.keys.forEach { id -> count += meta[id]?.count?.coerceAtLeast(0) ?: 0 }
        read.nameHits.keys.forEach { id -> count += meta[id]?.count?.coerceAtLeast(0) ?: 0 }
        // What this guide matched, and when it's nothing, a few ids from each side, so a
        // "0 programs matched" can be told apart: ids that don't line up, a guide with no
        // listings for these days, or no channels left to match.
        run {
            val rt = Runtime.getRuntime()
            LIVE_REPORT.add("  memory after \"${target.name}\": ${(rt.totalMemory() - rt.freeMemory()) / 1048576} of ${rt.maxMemory() / 1048576} MB")
        }
        val matchedChannels = HashSet<String>().also { keys ->
            read.idHits.values.forEach { l -> l.forEach { keys += it.key } }
            read.nameHits.values.forEach { l -> l.forEach { keys += it.key } }
        }.size
        LIVE_REPORT.add(
            "Guide \"${target.name}\": ${entries.size} guide channels, ${meta.count { it.value.count > 0 }} with listings kept; " +
                "matched ${read.idHits.size} by id, ${read.nameHits.size} by name → $matchedChannels channels, $count listings"
        )
        // Most of the guide left unmatched: a few names from each side, so it's clear why.
        if (count > 0 && entries.size >= 20 && read.idHits.size + read.nameHits.size < entries.size / 5) {
            val hit = read.idHits.keys + read.nameHits.keys
            val guideSide = entries.filter { it.id !in hit }.take(4).joinToString { e -> e.id + (e.names.firstOrNull()?.let { " ($it)" } ?: "") }
            val ourSide = channels.filter { it.tvgId?.isNotBlank() == true }.take(4).joinToString { "${it.tvgId} (${it.name})" }
            LIVE_REPORT.add("Guide \"${target.name}\" mostly unmatched: guide has [$guideSide], playlist has [$ourSide]")
        }
        if (count == 0) {
            val guideIds = entries.take(3).joinToString { it.id }
            val ourIds = channels.mapNotNull { it.tvgId?.takeIf { id -> id.isNotBlank() } }.take(3).joinToString()
            val totalListings = meta.values.sumOf { it.count }
            LIVE_REPORT.add(
                "Guide \"${target.name}\" matched nothing: guide ids like [$guideIds], playlist tvg-ids like [$ourIds], " +
                    "$totalListings listings in the guide between ${settings.epgPastHours} h ago and ${settings.epgFutureDays} days ahead"
            )
        }
        if (target.sourceId != null) {
            prefs.updateEpgSources { l -> l.map { if (it.id == target.sourceId) it.copy(programCount = count) else it } }
        }
        reads[target.fileId] = slim(read)
    }

    // Every guide is looked at; each channel keeps its best candidate:
    //   1. real listings beat placeholder listings ("Programming", "No information", …)
    //   2. a tvg-id match beats a name match
    //   3. then the one that goes further ahead, then the earlier guide in the list
    // so a guide full of placeholders can't hide real listings from another guide.
    data class Candidate(val score: Long, val sourceId: String, val xmltvId: String)
    fun choose(): HashMap<String, Candidate> {
        val best = HashMap<String, Candidate>()
        for (read in reads.values) {
            fun offer(xmlId: String, chans: Collection<LiveChannel>, idMatch: Boolean) {
                val m = read.meta[xmlId] ?: return
                if (m.count <= 0) return
                val real = m.placeholders * 10 < m.count * 8
                // Higher is better; then more days ahead, then the guide's position.
                val score = guideRank(real, idMatch, m.lastStop, read.order)
                chans.forEach { c ->
                    if (!guideFor(read.target.fileId, c.sourceId)) return@forEach // switched off for its playlist
                    val cur = best[c.key]
                    if (cur == null || score > cur.score) best[c.key] = Candidate(score, read.target.fileId, xmlId)
                }
            }
            read.idHits.forEach { (xmlId, chans) -> offer(xmlId, chans, idMatch = true) }
            read.nameHits.forEach { (xmlId, chans) -> offer(xmlId, chans, idMatch = false) }
        }
        return best
    }
    var best = choose()
    // A guide channel that's now the pick (or picked by hand) but whose listings weren't kept,
    // because no channel used it last time: its guide file is read once more to get them.
    run {
        val again = LinkedHashMap<String, Int>()
        fun check(src: String, xid: String) {
            val m = reads[src]?.meta?.get(xid) ?: return
            if (!m.hasRows && m.count > 0) again[src] = (again[src] ?: 0) + 1
        }
        best.values.forEach { check(it.sourceId, it.xmltvId) }
        overrides.values.forEach { if (!it.isNone) check(it.sourceId, it.xmltvId) }
        if (again.isNotEmpty()) {
            again.forEach { (src, n) ->
                val old = reads[src] ?: return@forEach
                LIVE_REPORT.add("Guide \"${old.target.name}\": read again, $n channel(s) use listings from it that weren't kept")
                readGuide(old.order, old.target, force = true)?.let { reads[src] = slim(it) }
            }
            best = choose()
        }
    }

    val auto = HashMap<String, EpgAssignment>()
    best.forEach { (key, c) -> auto[key] = EpgAssignment(c.sourceId, c.xmltvId) }
    best.clear()
    // Unassigned in Assign EPG: no guide for these channels, automatic match included.
    val unassigned = overrides.filterValues { it.isNone }.keys
    unassigned.forEach { key -> auto.remove(key) }
    // A re-read must never leave the guide worse off than it was. A provider's guide file
    // that's still being filled in matches almost nothing, and storing that replaced a guide
    // that worked (and the next update read the same half-empty file again). So when this
    // read loses more than half of the channels the stored guide had, it's not stored and the
    // working guide stays. Only channels still in the playlists, matched automatically, from
    // a guide that's still on for them, are counted, so deleting channels or playlists or
    // switching a guide off never trips it. A guide that really did shrink is taken on the
    // third update in a row that finds it the same way.
    run {
        val sourceOf = channels.associate { it.key to it.sourceId }
        val liveFiles = reads.keys
        // Add-on lists with name matching switched off lose their name matches on purpose.
        val nameOff = nameMatchOff()
        val before = _autoMatches.value.count { (key, m) ->
            val src = sourceOf[key]
            src != null && src !in nameOff && key !in overrides && m.sourceId in liveFiles && guideFor(m.sourceId, src)
        }
        val after = auto.keys.count { key -> key !in overrides && sourceOf[key].let { it != null && it !in nameOff } }
        if (before >= MIN_GUIDE_FOR_COLLAPSE_CHECK && after * 2 < before) {
            // Counted once per new guide download (the fingerprint holds each guide file's
            // stamp), not once per app start that reads the same file again.
            val fp = guideFingerprint(settings, targets)
            val last = readGuideCollapse()
            val seen = if (last?.first == fp) last.second else (last?.second ?: 0) + 1
            if (seen < GUIDE_COLLAPSE_ACCEPT_AFTER) {
                writeGuideCollapse(fp, seen)
                LIVE_REPORT.add(
                    "Guide: kept the stored guide — this read matched $after channels against the $before it had " +
                        "(the guide file is probably still being filled in; seen $seen time(s))"
                )
                return@withContext
            }
            LIVE_REPORT.add("Guide: matched $after channels against $before in $seen guide downloads in a row, so the smaller guide is used")
        }
        clearGuideCollapse()
    }
    _autoMatches.value = auto
    // Assign EPG's lists: only kept in memory while a picker that shows them is open.
    // (Read back from the stored guide: the guides' full channel lists aren't kept during matching.)
    if (listsWanted) runCatching { sourceListsFromDb(targets) }
        .onFailure { Log.w(TAG, "Couldn't get the guides' channel lists", it) }
        .getOrNull()?.let { if (listsWanted) _epgSources.value = it }
    // Each channel's logo in the guide it's matched to (or assigned), for playlists that
    // prefer the guide's logos, and for channels whose playlist has none.
    val iconsBySource = reads.values.associate { read -> read.target.fileId to read.icons }
    val logos = HashMap<String, String>()
    auto.forEach { (key, a) -> iconsBySource[a.sourceId]?.get(a.xmltvId)?.let { logos[key] = it } }
    overrides.forEach { (key, a) -> iconsBySource[a.sourceId]?.get(a.xmltvId)?.let { logos[key] = it } }
    // Matching is done: its indexes and the guides' read results are let go before the guide
    // is stored and read back.
    val readCount = reads.size
    val reusedCount = reads.values.count { it.reused }
    reads.clear()
    byTvgId.clear()
    byName.clear()
    _epgLogos.value = logos
    saveEpgLogos(logos)
    epgDetailsPending = false
    // The guide shown: each channel pointed at its guide channel (the automatic pick, or the
    // hand-picked one), with the playlist's tvg-shift for it. Nothing is copied.
    val tvgShifts = channels.filter { it.tvgShiftMinutes != 0 }.associate { it.key to it.tvgShiftMinutes * 60_000L }
    if (tvgShifts.isNotEmpty()) LIVE_REPORT.add("Guide: ${tvgShifts.size} channels moved by the playlist's tvg-shift")
    val links = HashMap<String, EpgDatabase.GuideLink>(auto.size + overrides.size)
    auto.forEach { (key, a) -> links[key] = EpgDatabase.GuideLink(a.sourceId, a.xmltvId, tvgShifts[key] ?: 0L) }
    overrides.forEach { (key, a) -> if (!a.isNone) links[key] = EpgDatabase.GuideLink(a.sourceId, a.xmltvId, tvgShifts[key] ?: 0L) }
    val storeStart = System.currentTimeMillis()
    val stored = runCatching {
        val fp = guideFingerprint(settings, targets)
        guideDb.applyGuide(fp, links, auto, guideParts(settings, targets, fp), targets.map { it.fileId })
    }.onFailure { Log.w(TAG, "Couldn't store the guide", it) }.isSuccess
    LIVE_REPORT.add(
        "Guide: ${links.size} channels pointed at their guide in ${System.currentTimeMillis() - storeStart} ms" +
            " ($reusedCount of $readCount guide files used as stored, ${readCount - reusedCount} read)"
    )
    if (stored) {
        // Rebuilding the persistent guide must not implicitly expand the display cache.
        val at = guideClock()
        val window = if (windowedGuide || PlaybackMemory.compact.value) null else runCatching { guideDb.nowNext(at) }
            .onFailure { Log.w(TAG, "Couldn't read the guide back", it) }.getOrDefault(emptyMap())
        val visibleGuide = readVisibleGuide()
        rangeMutex.withLock {
            // A stored guide still being put on screen from before this update is dropped.
            guideShowing.incrementAndGet()
            rangeBusy.set(0)
            guideRangeCache.clear()
            guideNowNext.clear()
            val defer = window == null || PlaybackMemory.compact.value
            partialGuide.value = defer
            if (!defer) guideNowNext.record(mappedGuideKeys(), window.orEmpty(), at)
            fullRangeChannels.clear()
            replaceGuideBase(if (defer) emptyMap() else window.orEmpty(), visibleGuide)
        }
        lightPrograms = true
        browseRangeJob?.cancel()
        fullRangeJob.getAndSet(null)?.cancel()
        guideInDb = true
        storedGuideMode.value = true
        _guideGeneration.value++
        saveSkipped(skipped)
        if (skipped.isNotEmpty()) LIVE_REPORT.add("Guide: ${skipped.size} hidden channels left out")
        scheduleCompact()
    } else {
        // Not stored: what was on screen before stays until the next update.
        LIVE_REPORT.add("Guide couldn't be stored: the guide stays as it was until the next update")
    }
}

/** One matching pass owns these mutable matchers. Android allocates native ICU state for
 * each new Matcher, so allocating one per name can fill the native heap on large guides. */
internal class GuideNameMatchers {
    private val matchers = HashMap<Regex, java.util.regex.Matcher>()

    fun match(pattern: Regex, input: String): java.util.regex.Matcher =
        matchers.getOrPut(pattern) { pattern.toPattern().matcher("") }.reset(input)
}
/**
 * Adds [chans] to a guide channel's matches. The first match keeps the index's own list as it
 * is (on huge playlists, copying it for every guide channel ran the app out of memory); a
 * second one merges both into a set of its own, so the index lists are never changed.
 */
internal fun LiveTvRepository.addHit(hits: HashMap<String, Collection<LiveChannel>>, id: String, chans: Collection<LiveChannel>) {
    if (chans.isEmpty()) return
    val cur = hits[id]
    when {
        cur == null -> hits[id] = chans
        cur === chans -> Unit
        cur is MergedHits -> cur.addAll(chans)
        else -> hits[id] = MergedHits(cur).apply { addAll(chans) }
    }
}
internal fun LiveTvRepository.readGuideCollapse(): Pair<String, Int>? = runCatching {
    val lines = File(baseDir, GUIDE_COLLAPSE_FILE).takeIf { it.exists() }?.readLines() ?: return null
    lines[0] to lines[1].trim().toInt()
}.getOrNull()
internal fun LiveTvRepository.writeGuideCollapse(fingerprint: String, count: Int) {
    runCatching { File(baseDir, GUIDE_COLLAPSE_FILE).writeText(fingerprint + "\n" + count) }
}
internal fun LiveTvRepository.clearGuideCollapse() {
    runCatching { File(baseDir, GUIDE_COLLAPSE_FILE).delete() }
}
/**
 * How good a guide's listings for a channel are, higher is better: real listings over
 * placeholders, then a tvg-id match over a name match, then the one that goes further ahead
 * (in half-days, so a few hours either way don't count), and only then the guide higher in
 * the list. Before, the guide higher in the list won even with a day of listings against
 * another guide's week, so the same provider showed "until Saturday" on one TV and "until
 * Monday" on another depending on the order of their guides.
 */
internal fun LiveTvRepository.guideRank(real: Boolean, idMatch: Boolean, listings: List<EpgProgram>, order: Int): Long =
    guideRank(real, idMatch, listings.maxOfOrNull { it.stopMs } ?: 0L, order)
internal fun LiveTvRepository.guideRank(real: Boolean, idMatch: Boolean, lastStop: Long, order: Int): Long {
    val halfDaysAhead = ((lastStop - System.currentTimeMillis()).coerceAtLeast(0L) / (12 * HOUR)).coerceAtMost(999L)
    return (if (real) 4_000_000L else 0L) + (if (idMatch) 2_000_000L else 0L) + halfDaysAhead * 1_000L - order
}
/**
 * Some guides add a long placeholder ("Programming", "No information") that overlaps the real
 * listings for the same time. Keep the real ones wherever they overlap.
 */
internal fun LiveTvRepository.cleanListings(list: List<EpgProgram>): List<EpgProgram> {
    if (list.size < 2) return list
    val real = list.filter { !isPlaceholder(it.title) }
    val kept = if (real.isEmpty() || real.size == list.size) list else {
        // The real shows' time spans, merged into separate stretches, so each placeholder is
        // checked against them with a quick search (every placeholder against every real show
        // took minutes on big guides).
        val spans = ArrayList<LongArray>()
        for (r in real.sortedBy { it.startMs }) {
            val last = spans.lastOrNull()
            if (last != null && r.startMs <= last[1]) { if (r.stopMs > last[1]) last[1] = r.stopMs }
            else spans += longArrayOf(r.startMs, r.stopMs)
        }
        fun overlapsReal(p: EpgProgram): Boolean {
            var lo = 0; var hi = spans.size - 1; var idx = -1
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                if (spans[mid][0] < p.stopMs) { idx = mid; lo = mid + 1 } else hi = mid - 1
            }
            return idx >= 0 && spans[idx][1] > p.startMs
        }
        list.filter { p -> !isPlaceholder(p.title) || !overlapsReal(p) }
    }
    return resolveOverlaps(kept)
}
/**
 * Makes sure only one program covers any moment. When a long entry (often a "Programming"
 * filler) runs across later shows, it's cut off where the next show starts. Otherwise the
 * filler, having started earlier, is what counts as "on now" even while a real show is airing.
 */
internal fun LiveTvRepository.resolveOverlaps(list: List<EpgProgram>): List<EpgProgram> {
    val sorted = list.sortedWith(compareBy<EpgProgram>({ it.startMs }, { isPlaceholder(it.title) }, { it.stopMs - it.startMs }))
    val out = ArrayList<EpgProgram>(sorted.size)
    for (p in sorted) {
        val last = out.lastOrNull()
        if (last != null && last.stopMs > p.startMs) {
            if (last.startMs == p.startMs) continue // same start: keep the one sorted first
            out[out.lastIndex] = last.copy(stopMs = p.startMs)
        }
        if (p.stopMs > p.startMs) out += p
    }
    return out
}
/** True when (almost) everything in a channel's listings is a placeholder. */
internal fun LiveTvRepository.isPlaceholderListing(list: List<EpgProgram>): Boolean {
    val placeholders = list.count { isPlaceholder(it.title) }
    return placeholders * 10 >= list.size * 8
}
internal fun LiveTvRepository.isPlaceholder(title: String): Boolean {
    if (placeholderCache.size > 50_000) placeholderCache.clear()
    return placeholderCache.getOrPut(title) { PLACEHOLDER_TITLES.matches(title.trim().lowercase()) }
}
