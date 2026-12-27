package com.nuvio.tv.livetv.data

import android.util.Log
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.EpgAssignment
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvLoadReport as LIVE_REPORT
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.PlaylistSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import com.nuvio.tv.livetv.data.LiveTvRepository.EpgTarget
import com.nuvio.tv.livetv.data.LiveTvRepository.Companion.GUIDE_CACHE_VERSION
import com.nuvio.tv.livetv.data.LiveTvRepository.Companion.HOUR
import com.nuvio.tv.livetv.data.LiveTvRepository.Companion.TAG
import com.nuvio.tv.livetv.data.LiveTvRepository.Companion.normalize
import com.nuvio.stalker.streamUsableGuide
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

/** The tag listings are stored under for [key]: the original's, unless this spot has its own guide. */
internal fun LiveTvRepository.guideKeyFor(key: String): String =
    if (key in placementGuideKeys) key else ChannelPlacement.baseKeyOf(key)
internal fun LiveTvRepository.guideKeysFor(keys: Collection<String>): List<String> = keys.map { guideKeyFor(it) }.distinct()
/** Everything the matched guide depends on; a different value means the cache is stale. */
internal suspend fun LiveTvRepository.guideFingerprint(settings: LiveTvSettings, targets: List<EpgTarget>): String {
    val overrides = prefs.userState.first().epgOverrides
    val sb = StringBuilder()
    sb.append(GUIDE_CACHE_VERSION).append('|')
    sb.append(settings.epgPastHours).append('|').append(settings.epgFutureDays).append('|')
    targets.forEach { t ->
        val f = epgFile(t.fileId)
        sb.append(t.fileId).append(':').append(f.length()).append(':').append(contentStamp(f))
        if (t.shiftMs != 0L) sb.append(":s=").append(t.shiftMs / 60_000L)
        sb.append(',')
    }
    sb.append('|').append(overrides.hashCode())
    sb.append('|').append(guideChannelSignature(_channels.value))
    guideUsersStamp()?.let { sb.append("|gu=").append(it) }
    nameMatchOff().takeIf { it.isNotEmpty() }?.let { sb.append("|nm=").append(it.sorted().joinToString(",")) }
    return sb.toString()
}
/** Add-on lists whose guide matching by channel name is switched off. */
internal suspend fun LiveTvRepository.nameMatchOff(): Set<String> =
    prefs.currentPlaylists().filter { it.isAddon && !it.guideNameMatch }.mapTo(HashSet()) { it.id }
/** One guide file as the fingerprint sees it (also the format of the Assign EPG lists' stamp). */
internal fun LiveTvRepository.targetStamp(t: EpgTarget): String {
    val f = epgFile(t.fileId)
    return t.fileId + ":" + f.length() + ":" + contentStamp(f) + (if (t.shiftMs != 0L) ":s=${t.shiftMs / 60_000L}" else "")
}
/** The channels' tvg-shifts as the fingerprint sees them (null when no channel has one: older stamps stay valid). */
internal fun LiveTvRepository.tvgShiftStamp(): String? {
    var h = 0L
    var any = false
    for (c in _channels.value) if (c.tvgShiftMinutes != 0) { any = true; h = h * 31 + c.key.hashCode() * 7L + c.tvgShiftMinutes }
    return if (any) h.toString() else null
}
/**
 * The fingerprint's parts, stored next to it: settings and hand-picked guides ("base"), each
 * guide file in order ("targets"), and each playlist's channels ("playlists"). With these, a
 * playlist turned off or removed can be told apart from any other change (see
 * [dropRemovedPlaylistsFromGuide]).
 */
internal suspend fun LiveTvRepository.guideParts(settings: LiveTvSettings, targets: List<EpgTarget>, fingerprint: String): String {
    val overrides = prefs.userState.first().epgOverrides
    val noNameMatch = nameMatchOff()
    val playlists = JSONObject()
    _channels.value.groupBy { it.sourceId }.forEach { (id, list) ->
        // Guides switched off for this playlist go with it (a playlist taken away takes its switches along).
        val off = targets.filter { !guideFor(it.fileId, id) }.map { it.fileId }.sorted()
        playlists.put(id, guideChannelSignature(list) + (if (off.isEmpty()) "" else "|off=" + off.joinToString(",")) +
            (if (id in noNameMatch) "|nm=off" else ""))
    }
    return JSONObject()
        .put("fp", fingerprint)
        .put("base", "$GUIDE_CACHE_VERSION|${settings.epgPastHours}|${settings.epgFutureDays}|${overrides.hashCode()}" +
            (tvgShiftStamp()?.let { "|tvg=$it" } ?: ""))
        .put("targets", org.json.JSONArray(targets.map { targetStamp(it) }))
        .put("playlists", playlists)
        .toString()
}
/**
 * A playlist turned off or removed changes the guide's fingerprint, which used to mean reading
 * every other guide file again from start to finish. But each channel's guide match only
 * depends on that channel and the guides, so taking a playlist away changes nothing for the
 * others: its channels' listings are simply deleted from the stored guide.
 *
 * Only when nothing else changed: same settings and hand-picked guides, every other playlist
 * with exactly the channels it had, and the remaining guide files unchanged and in the same
 * order (a playlist's built-in guide may go with it, as long as no remaining channel was
 * matched to it). Otherwise (or for a guide stored by an older version) false: read it all.
 */
internal suspend fun LiveTvRepository.dropRemovedPlaylistsFromGuide(settings: LiveTvSettings, targets: List<EpgTarget>): Boolean = withContext(Dispatchers.IO) {
    val channels = _channels.value
    if (channels.isEmpty()) return@withContext false
    val stored = runCatching { guideDb.fingerprint() }.getOrNull() ?: return@withContext false
    val old = runCatching { guideDb.parts()?.let { JSONObject(it) } }.getOrNull() ?: return@withContext false
    if (old.optString("fp") != stored) return@withContext false
    val fingerprint = guideFingerprint(settings, targets)
    val partsText = guideParts(settings, targets, fingerprint)
    val now = JSONObject(partsText)
    if (old.optString("base") != now.optString("base")) return@withContext false

    // Guide files: the remaining ones unchanged and in the same order, the rest only taken away.
    fun list(o: JSONObject): List<String> {
        val a = o.optJSONArray("targets") ?: return emptyList()
        return List(a.length()) { a.getString(it) }
    }
    val oldTargets = list(old)
    val newTargets = list(now)
    var i = 0
    for (t in oldTargets) if (i < newTargets.size && newTargets[i] == t) i++
    if (i != newTargets.size) return@withContext false
    val keptTargetIds = targets.mapTo(HashSet()) { it.fileId }
    val removedTargets = oldTargets.map { it.substringBefore(':') }.filterTo(HashSet()) { it !in keptTargetIds }

    // Playlists: every one still on has exactly the channels it had.
    val oldPl = old.optJSONObject("playlists") ?: return@withContext false
    val newPl = now.getJSONObject("playlists")
    for (id in newPl.keys()) if (oldPl.optString(id) != newPl.getString(id)) return@withContext false
    val removedPlaylists = oldPl.keys().asSequence().filterTo(HashSet()) { !newPl.has(it) }
    if (removedPlaylists.isEmpty()) return@withContext false

    val keys = channels.mapTo(HashSet()) { it.key }
    // A remaining channel matched to a guide that went away would need another match: read it all.
    val auto = runCatching { guideDb.autoMatches() }.getOrNull() ?: return@withContext false
    if (auto.any { (key, a) -> key in keys && a.sourceId in removedTargets }) return@withContext false

    // Hidden channels: group ids can change with the number of playlists ("playlist::group"
    // with several, just "group" with one), so check what's hidden against the stored guide.
    val hidden = prefs.currentHiddenEverywhere()
    val nowHidden = channels.filter { hidden.hides(it.key, it.groupId) }.mapTo(HashSet()) { it.key }
    val skipped = (loadSkipped() ?: emptySet()).filterTo(HashSet()) { it in keys }
    if (keys.any { it in skipped && it !in nowHidden }) return@withContext false // shown again: needs listings
    val newlyHidden = nowHidden - skipped
    // Remaining channels hand-assigned to a guide that went away have no listings any more.
    val overrides = prefs.userState.first().epgOverrides
    val lostPinned = overrides.filter { (key, a) -> key in keys && a.sourceId in removedTargets }.keys

    runCatching { guideDb.dropPlaylists(removedPlaylists, newlyHidden + lostPinned, fingerprint, partsText, removedTargets) }
        .onFailure { Log.w(TAG, "Couldn't take turned-off playlists out of the guide", it); return@withContext false }
    saveSkipped(skipped + newlyHidden)
    val logos = _epgLogos.value.filterKeys { it in keys && it !in lostPinned }
    if (logos.size != _epgLogos.value.size) { _epgLogos.value = logos; saveEpgLogos(logos) }
    if (_epgSources.value.isNotEmpty()) _epgSources.value = _epgSources.value.filter { it.sourceId !in removedTargets }
    LIVE_REPORT.add("Guide: ${removedPlaylists.size} playlist(s) taken out without re-reading the guides")
    scheduleCompact()
    // The guide now matches its fingerprint: load it the usual way.
    loadGuideFromDb(settings, targets, preReadGuide())
}
/**
 * How far a channel's stored listings were moved: the time shift of the guide it's matched to
 * (or given in Assign EPG; its playlist's own guide when it has none) plus the playlist's
 * tvg-shift for it. Catch-up takes this back off: the archive goes by the guide's own times.
 */
fun LiveTvRepository.guideShiftMs(channel: LiveChannel, overrides: Map<String, EpgAssignment>): Long {
    // A guide picked for this spot alone wins; otherwise the original's guide (picked or automatic).
    val base = ChannelPlacement.baseKeyOf(channel.key)
    val picked = overrides[channel.key] ?: overrides[base]
    val a = picked?.takeUnless { it.isNone } ?: _autoMatches.value[base]
    val source = a?.let { targetShifts[it.sourceId] } ?: playlistGuideShifts[channel.sourceId] ?: 0L
    return source + channel.tvgShiftMinutes * 60_000L
}
/** Named EPG sources first (they win on conflicts), then EPG URLs embedded in playlists. */
internal suspend fun LiveTvRepository.collectEpgTargets(): List<EpgTarget> {
    // The old one-for-everything time shifts, moved onto each playlist and guide (once).
    if (runCatching { prefs.moveTimeShiftsToSources() }.getOrDefault(false)) {
        LIVE_REPORT.add("Time shifts: the old Guide / Catch-Up Time Shift moved onto each playlist and guide")
    }
    val targets = mutableListOf<EpgTarget>()
    // Guide link -> the playlists that bring it as their own (built-in) guide.
    val ownersByUrl = HashMap<String, MutableSet<String>>()
    // A guide added on its own from the same server as a playlist (often that playlist's own
    // guide link) is asked for with that playlist's user agent, like the playlist itself:
    // some servers answer a different user agent with a different (or empty) guide.
    val allPlaylists = prefs.currentPlaylists()
    fun hostOf(u: String) = runCatching { java.net.URI(u.trim()).host?.lowercase() }.getOrNull()
    prefs.currentEpgSources().filter { it.enabled && it.url.isNotBlank() }.forEach { src ->
        val host = hostOf(src.url)
        val borrowed = if (src.userAgent.isNotBlank()) "" else allPlaylists.firstOrNull { pl ->
            pl.effectiveUserAgent.isNotBlank() && host != null &&
                hostOf(if (pl.isXtream) pl.xtreamBase() else pl.url) == host
        }?.effectiveUserAgent.orEmpty()
        // Its own user agent first, then its playlist's, then the one that worked last time.
        val ua = src.userAgent.ifBlank { borrowed }.ifBlank { src.fallbackUserAgent }
        targets += EpgTarget(src.id, src.id, src.name, src.url, ua, shiftMs = src.shiftMinutes * 60_000L,
            autoAgent = src.userAgent.isBlank() && borrowed.isBlank())
    }
    val playlists = prefs.currentPlaylists().filter { it.liveEnabled && it.useEmbeddedEpg }
    for (pl in playlists) {
        if (pl.isAddon) {
            // The add-on's own guide, when its list has one (Stremio's native EPG).
            if (addonGuideFile(pl.id).exists()) {
                targets += EpgTarget("auto_addon_${pl.id}", null, "${pl.name} (built-in)", "addon:${pl.id}", "",
                    playlistId = pl.id, shiftMs = pl.guideShiftMinutes * 60_000L)
            }
            continue
        }
        if (pl.isStalker) {
            val identity = pl.stalkerConfig?.let { com.nuvio.tv.livetv.stalker.StalkerGateway.configIdentity(it) } ?: "invalid"
            targets += EpgTarget("auto_stalker_${pl.id}_$identity", null, "${pl.name} (built-in)", "stalker:${pl.id}", "",
                playlistId = pl.id, shiftMs = pl.guideShiftMinutes * 60_000L)
            continue
        }
        val urls = mutableListOf<String>()
        pl.xtreamEpgUrl()?.let { urls += it }
        urls += embeddedEpgUrls[pl.id].orEmpty()
        urls.distinctBy { guideKey(it) }.forEach { link ->
            // The same guide as one already in the list (even written differently): that one
            // is this playlist's built-in guide too, so it isn't downloaded and read twice.
            val existing = targets.firstOrNull { !it.url.startsWith("stalker:") && !it.url.startsWith("addon:") && it.url.isNotBlank() && guideKey(it.url) == guideKey(link) }
            val url = existing?.url ?: link
            ownersByUrl.getOrPut(url) { HashSet() } += pl.id
            if (existing == null) {
                targets += EpgTarget(
                    "auto_" + sha1(url), null, "${pl.name} (built-in)", url, pl.effectiveUserAgent,
                    playlistId = pl.id, shiftMs = pl.guideShiftMinutes * 60_000L,
                    autoAgent = pl.userAgent.isBlank()
                )
            }
        }
    }
    // Channels matched by hand to a built-in guide on an older phone version carry the phone's
    // old name for it: read as this TV's name, so they keep their guide after syncing.
    prefs.setGuideIdAliases(targets.filter { it.sourceId == null && it.fileId.startsWith("auto_") && !it.url.startsWith("stalker:") && !it.url.startsWith("addon:") }
        .associate { oldPhoneGuideId(it.url) to it.fileId })
    // Which playlists each guide is for (each playlist's Guides switches). A playlist's own
    // built-in guide is always on for it (its "Load built-in guide" switch decides that).
    val live = allPlaylists.filter { it.liveEnabled }
    val users = HashMap<String, Set<String>>()
    for (t in targets) {
        val owners = if (t.url.startsWith("stalker:") || t.url.startsWith("addon:")) setOfNotNull(t.playlistId) else ownersByUrl[t.url].orEmpty()
        val key = t.sourceId ?: t.playlistId?.let { PlaylistSource.builtInGuideKey(it) }
        users[t.fileId] = live.filter { it.id in owners || key == null || key !in it.guidesOff }.mapTo(HashSet()) { it.id }
    }
    // A guide no playlist uses isn't downloaded or read (only when there are playlists to use one).
    if (live.isNotEmpty()) targets.removeAll { users[it.fileId].isNullOrEmpty() }
    val everyone = live.mapTo(HashSet()) { it.id }
    guideUsers = users.filter { (id, set) -> set != everyone && targets.any { it.fileId == id } }
    targetShifts = targets.associate { it.fileId to it.shiftMs }
    playlistGuideShifts = allPlaylists.associate { it.id to it.guideShiftMinutes * 60_000L }
    return targets
}
/**
 * What makes two guide links the same guide: one Xtream login's xmltv.php (on any of the
 * provider's addresses), or the same address written differently (http/https, letter case,
 * order of the parts after "?").
 */
internal fun LiveTvRepository.guideKey(link: String): String {
    val u = link.trim().toHttpUrlOrNull() ?: return link.trim()
    val user = u.queryParameter("username")
    val pass = u.queryParameter("password")
    if (u.encodedPath.endsWith("xmltv.php", ignoreCase = true) && !user.isNullOrBlank() && !pass.isNullOrBlank()) return "xmltv|$user|$pass"
    val params = u.queryParameterNames.flatMap { k -> u.queryParameterValues(k).map { "$k=$it" } }.sorted().joinToString("&")
    val port = if (u.port != okhttp3.HttpUrl.defaultPort(u.scheme)) ":${u.port}" else ""
    return "${u.host.lowercase()}$port${u.encodedPath}?$params"
}
/** Whether channels of playlist [playlistId] may get their listings from guide file [fileId]. */
internal fun LiveTvRepository.guideFor(fileId: String, playlistId: String): Boolean =
    guideUsers[fileId]?.let { playlistId in it } ?: true
/** The guides' per-playlist switches as the fingerprint sees them (null when every guide is on for every playlist: older stamps stay valid). */
internal fun LiveTvRepository.guideUsersStamp(): String? {
    val g = guideUsers
    if (g.isEmpty()) return null
    return g.toSortedMap().entries.joinToString(";") { (id, set) -> id + "=" + set.sorted().joinToString(",") }.hashCode().toString()
}
/**
 * Assign EPG changes applied straight to the stored guide instead of reading every guide
 * file again (which took as long as a full guide update, just to change one channel):
 *  - Unassign: the channel's listings are simply dropped. Nothing is read.
 *  - A guide channel picked by hand: only that one guide file is read, for just that channel.
 *  - Back to automatic: the guides' channel lists (already in memory, the ones Assign EPG
 *    shows) say which guide channels could match; only the guides that have one are read,
 *    for just those channels, and the best is picked the same way a full update picks.
 * Only if those lists aren't loaded yet does it fall back to reading every guide.
 * [changes]: channel key -> its new assignment (null = back to automatic).
 */
fun LiveTvRepository.applyEpgChanges(changes: Map<String, EpgAssignment?>) {
    if (changes.isEmpty()) return
    scope.launch {
        mutex.withLock {
            val quick = runCatching { applyEpgChangesQuick(changes) }
                .onFailure { Log.w(TAG, "Quick EPG change failed; full re-match", it) }
                .getOrDefault(false)
            if (!quick) {
                LIVE_REPORT.add("Assign EPG: guide channel lists not ready, so every guide was read")
                setStatus(loading = true, message = statusText(R.string.iptv_repository_status_updating_guide))
                buildPrograms(prefs.currentSettings(), collectEpgTargets())
            }
            _status.value = LiveTvStatus(loading = false, loadedOnce = true)
        }
    }
}
internal suspend fun LiveTvRepository.applyEpgChangesQuick(changes: Map<String, EpgAssignment?>): Boolean = withContext(Dispatchers.IO) {
    val settings = prefs.currentSettings()
    val targets = collectEpgTargets()
    val now = System.currentTimeMillis()
    val windowStart = now - settings.epgPastHours.coerceAtLeast(1) * HOUR
    val windowEnd = now + settings.epgFutureDays.coerceAtLeast(1) * 24 * HOUR
    val assigned = changes.filterValues { it != null && !it.isNone }.mapValues { it.value!! }

    // Back to automatic: possible matches, from the guides' channel lists.
    data class Cand(val order: Int, val sourceId: String, val xmltvId: String, val idMatch: Boolean)
    val autoBack = changes.filterValues { it == null }.keys
    val cands = HashMap<String, MutableList<Cand>>()
    if (autoBack.isNotEmpty()) {
        val lists = sourceListsFromDb(targets)
        if (lists.isEmpty()) return@withContext false
        val chans = _channels.value.filter { it.key in autoBack }
        targets.forEachIndexed { order, t ->
            val list = lists.firstOrNull { it.sourceId == t.fileId } ?: return@forEachIndexed
            chans.forEach { c ->
                if (!guideFor(t.fileId, c.sourceId)) return@forEach // switched off for its playlist
                val tvg = (c.tvgId?.takeIf { it.isNotBlank() } ?: AddonChannels.channelId(c.url))?.lowercase()
                val names = listOfNotNull(c.tvgName, c.name).map { normalize(it) }.filter { it.isNotEmpty() }.toSet()
                list.channels.forEach { e ->
                    val idMatch = tvg != null && e.id.lowercase() == tvg
                    val nameMatch = !idMatch && names.isNotEmpty() && (e.names + e.id).any { normalize(it) in names }
                    if (idMatch || nameMatch) cands.getOrPut(c.key) { ArrayList() } += Cand(order, t.fileId, e.id, idMatch)
                }
            }
        }
    }

    // Each guide file read once, for just the channels needed from it.
    val wantedBySource = HashMap<String, MutableSet<String>>()
    assigned.values.forEach { wantedBySource.getOrPut(it.sourceId) { HashSet() } += it.xmltvId }
    cands.values.flatten().forEach { wantedBySource.getOrPut(it.sourceId) { HashSet() } += it.xmltvId }
    val programsBySource = HashMap<String, Map<String, List<EpgProgram>>>()
    val iconsBySource = HashMap<String, Map<String, String>>()
    for ((sourceId, wanted) in wantedBySource) {
        val target = targets.firstOrNull { it.fileId == sourceId } ?: continue
        val file = epgFile(target.fileId)
        if (!file.exists()) continue
        setStatus(loading = true, message = readingGuideMessage(target.name))
        val parsed = openMaybeGzip(file).use { input ->
            XmltvParser.parse(input, windowStart, windowEnd) { wanted }
        }
        programsBySource[sourceId] = if (target.shiftMs == 0L) parsed.programs
            else parsed.programs.mapValues { (_, l) -> l.shiftedBy(target.shiftMs) }
        iconsBySource[sourceId] = parsed.channels.mapNotNull { (id, ch) -> ch.icon?.takeIf { it.isNotBlank() }?.let { id to it } }.toMap()
    }

    val newPrograms = HashMap<String, List<EpgProgram>>()
    val newIcons = HashMap<String, String>()
    // For the stored guide: which guide channel each changed channel points at now, and those
    // guide channels' shows (in the guide's own times), in case they aren't stored yet.
    val newLinks = HashMap<String, EpgDatabase.GuideLink>()
    val newListings = HashMap<String, List<EpgProgram>>()
    val tvgShiftOf = _channels.value.filter { it.tvgShiftMinutes != 0 }
        .associate { it.key to it.tvgShiftMinutes * 60_000L }
    fun tvgShiftFor(key: String): Long = tvgShiftOf[key] ?: tvgShiftOf[ChannelPlacement.baseKeyOf(key)] ?: 0L
    assigned.forEach { (key, a) ->
        val listings = cleanListings(programsBySource[a.sourceId]?.get(a.xmltvId).orEmpty())
        newPrograms[key] = listings.shiftedBy(tvgShiftFor(key))
        newLinks[key] = EpgDatabase.GuideLink(a.sourceId, a.xmltvId, tvgShiftFor(key))
        newListings[a.sourceId + "\u0000" + a.xmltvId] = listings
        iconsBySource[a.sourceId]?.get(a.xmltvId)?.let { newIcons[key] = it }
    }
    // Automatic: the same choice a full update makes (real listings first, then a tvg-id
    // match over a name match, then the guide higher in the list).
    val newAuto = HashMap<String, EpgAssignment>()
    cands.forEach { (key, list) ->
        var bestScore = Long.MIN_VALUE
        var best: Pair<Cand, List<EpgProgram>>? = null
        list.forEach { c ->
            val listings = cleanListings(programsBySource[c.sourceId]?.get(c.xmltvId).orEmpty())
            if (listings.isEmpty()) return@forEach
            val score = guideRank(!isPlaceholderListing(listings), c.idMatch, listings, c.order)
            if (score > bestScore) { bestScore = score; best = c to listings }
        }
        best?.let { (c, listings) ->
            newPrograms[key] = listings.shiftedBy(tvgShiftOf[key] ?: 0L)
            newLinks[key] = EpgDatabase.GuideLink(c.sourceId, c.xmltvId, tvgShiftOf[key] ?: 0L)
            newListings[c.sourceId + "\u0000" + c.xmltvId] = listings
            newAuto[key] = EpgAssignment(c.sourceId, c.xmltvId)
            iconsBySource[c.sourceId]?.get(c.xmltvId)?.let { newIcons[key] = it }
        }
    }

    val changed = changes.keys
    // Stored guide first (when the guide is kept in the database), then what's on screen.
    val rereadBase = guideInDb && !windowedGuide && rangeBusy.get() != 0 && !PlaybackMemory.compact.value
    val at = System.currentTimeMillis() - settings.epgOffsetMinutes * 60_000L
    val token = rangeMutex.withLock {
        // No old-assignment cursor may republish rows after this remap or mark them covered.
        val token = guideShowing.incrementAndGet()
        rangeBusy.set(if (rereadBase) token else 0)
        browseRangeJob?.cancel()
        fullRangeJob.getAndSet(null)?.cancel()
        if (guideInDb) {
            val fp = guideFingerprint(settings, targets)
            guideDb.setChannels(fp, changed, newLinks, newListings, { isPlaceholder(it) }, newAuto, guideParts(settings, targets, fp))
        }
        val wanted = if (windowedGuide && partialGuide.value) {
            changed.filter { it in _programs.value || it in guideViewport.keys }
        } else changed.toList()
        val remapped = when {
            !guideInDb -> newPrograms
            PlaybackMemory.compact.value || wanted.isEmpty() -> emptyMap()
            else -> guideDb.nowNext(at, channels = wanted)
        }
        _programs.value = HashMap(_programs.value).apply {
            changed.forEach { remove(it) }
            remapped.forEach { (k, list) ->
                if (list.isNotEmpty()) put(k, list)
            }
        }
        guideRangeCache.removeAll(changed)
        guideNowNext.removeAll(changed)
        if (guideInDb && !PlaybackMemory.compact.value && wanted.isNotEmpty()) {
            guideNowNext.record(guideDb.mappedChannels(wanted), remapped, at)
        }
        fullRangeChannels.removeAll(changed)
        token
    }
    _autoMatches.value = (_autoMatches.value - changed) + newAuto
    _guideGeneration.value++
    if (rereadBase) scope.launch(BackgroundWork.reads) {
      try {
        // A remap during startup invalidated its unfinished bulk read. Finish populating
        // every channel's now/next, keeping the current guide visible meanwhile.
        val keys = liveGuideKeys()
        val queryAt = guideClock()
        val request = rangeMutex.withLock {
            if (token != guideShowing.get()) return@launch
            guideNowNext.request(keys, queryAt)
        }
        val got = browsingNowNext(queryAt, keys, generation = token) ?: return@launch
        rangeMutex.withLock {
            if (token != guideShowing.get()) return@withLock
            guideNowNext.retainKeys(keys)
            guideNowNext.record(request, got)
            publishGuideBase(guideNowNext.programs())
        }
      } finally {
        if (rangeBusy.compareAndSet(token, 0)) {
            pendingRange?.let { (f, t) -> pendingRange = null; ensureRange(f, t) }
        }
      }
    }
    val logos = HashMap(_epgLogos.value).apply { changed.forEach { remove(it) }; putAll(newIcons) }
    _epgLogos.value = logos
    saveEpgLogos(logos)
    // Keep the "already used" marks in Assign EPG up to date.
    val used = (assigned.values + newAuto.values).groupBy({ it.sourceId }, { it.xmltvId })
    if (used.isNotEmpty()) {
        _epgSources.value = _epgSources.value.map { s ->
            used[s.sourceId]?.let { ids -> s.copy(usedIds = s.usedIds + ids) } ?: s
        }
    }
    LIVE_REPORT.add(
        "Assign EPG: ${changed.size} channel(s) updated, " +
            (if (programsBySource.isEmpty()) "no guide read" else "read ${programsBySource.size} of ${targets.size} guide(s)")
    )
    true
}
fun LiveTvRepository.rematchEpg() {
    scope.launch {
        mutex.withLock {
            setStatus(loading = true, message = statusText(R.string.iptv_repository_status_updating_guide))
            buildPrograms(prefs.currentSettings(), collectEpgTargets())
            _status.value = LiveTvStatus(loading = false, loadedOnce = true)
        }
    }
}

// ---------------------------------------------------------------- IO helpers
