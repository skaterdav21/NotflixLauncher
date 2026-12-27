package com.nuvio.tv.livetv.data

import com.nuvio.tv.R
import android.util.Log
import com.nuvio.tv.livetv.model.EpgSource
import com.nuvio.tv.livetv.model.LiveTvLoadReport as LIVE_REPORT
import com.nuvio.tv.livetv.model.PlaylistSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID
import com.nuvio.tv.livetv.data.LiveTvRepository.Companion.TAG
import com.nuvio.stalker.streamUsableGuide
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

internal suspend fun LiveTvRepository.addPlaylist(name: String, url: String, userAgent: String = "", epgUrl: String = "", importVod: Boolean = true, sportsOnly: Boolean = false): String {
    val id = UUID.randomUUID().toString()
    prefs.updatePlaylists {
        it + PlaylistSource(
            id = id, name = name.ifBlank { statusText(R.string.iptv_settings_support_playlist_fallback) }, url = url.trim(), userAgent = userAgent.trim(),
            importVod = importVod, vodSwitchSet = !importVod, sportsOnly = sportsOnly
        )
    }
    val guideId = addGuideForNewPlaylist(id, name.ifBlank { "Playlist" }, epgUrl)
    scope.launch { refreshInternal(forcePlaylists = false, forceEpg = false, forceIds = setOfNotNull(id, guideId)) }
    return id
}
/**
 * The guide link typed in while adding a playlist: added as a guide that's switched on for
 * that playlist only (switched off in every other playlist's Guides settings). Null when no
 * link was given. The same link as a guide already added: that guide is switched on for the
 * new playlist (it is already, unless every other playlist has it off) and no copy is made.
 */
internal suspend fun LiveTvRepository.addGuideForNewPlaylist(playlistId: String, playlistName: String, epgUrl: String): String? {
    val url = PlaylistSource.tidyLink(epgUrl)
    if (url.isBlank()) return null
    // The same link written a little differently (http/https, a trailing slash, letter case in
    // the server name) is still the same guide: making a second copy switched it off for the
    // playlists that were already getting their listings from it.
    fun sameLink(u: String): String {
        val t = PlaylistSource.tidyLink(u).trimEnd('/')
        val rest = t.substringAfter("://", t)
        val host = rest.substringBefore('/').lowercase()
        return host + rest.removePrefix(rest.substringBefore('/'))
    }
    val key = sameLink(url)
    prefs.currentEpgSources().firstOrNull { it.url.trim() == url || sameLink(it.url) == key }?.let { existing ->
        prefs.updatePlaylists { list -> list.map { if (it.id == playlistId) it.copy(guidesOff = it.guidesOff - existing.id) else it } }
        if (!existing.enabled) prefs.updateEpgSources { l -> l.map { if (it.id == existing.id) it.copy(enabled = true) else it } }
        return existing.id
    }
    val guideId = UUID.randomUUID().toString()
    prefs.updateEpgSources { it + EpgSource(id = guideId, name = "$playlistName guide", url = url) }
    prefs.updatePlaylists { list -> list.map { if (it.id == playlistId) it else it.copy(guidesOff = it.guidesOff + guideId) } }
    return guideId
}
/**
 * A playlist's Guides switch: [guideKey] (an added guide's id, or another playlist's
 * [PlaylistSource.builtInGuideKey]) on or off for playlist [playlistId]. The guide is matched
 * again; a guide that wasn't used by any playlist before is downloaded now.
 */
suspend fun LiveTvRepository.setPlaylistGuide(playlistId: String, guideKey: String, on: Boolean) {
    prefs.updatePlaylists { list ->
        list.map { if (it.id == playlistId) it.copy(guidesOff = if (on) it.guidesOff - guideKey else it.guidesOff + guideKey) else it }
    }
    scope.launch {
        refreshInternal(forcePlaylists = false, forceEpg = false, rebuildChannels = true)
    }
}
/**
 * An add-on's channel list added as a playlist (Settings › Add channels from an add-on). The
 * same list added again is left as it is. Returns the playlist's id.
 */
suspend fun LiveTvRepository.addAddonList(name: String, addonUrl: String, type: String, catalogId: String): String {
    prefs.currentPlaylists().firstOrNull { it.isAddon && it.url == addonUrl && it.addonType == type && it.addonCatalog == catalogId }
        ?.let { return it.id }
    val id = UUID.randomUUID().toString()
    prefs.updatePlaylists {
        it + PlaylistSource(
            id = id, name = name.ifBlank { "Add-on channels" }, url = addonUrl,
            sourceType = PlaylistSource.ADDON_TYPE, addonType = type, addonCatalog = catalogId,
            importVod = false, vodSwitchSet = true
        )
    }
    scope.launch { refreshInternal(forcePlaylists = false, forceEpg = false, forceIds = setOf(id)) }
    return id
}
/** One playlist downloaded again now (the guide's playlist heading menu). */
fun LiveTvRepository.updatePlaylistNow(playlistId: String) {
    scope.launch { refreshInternal(forcePlaylists = false, forceEpg = false, forceIds = setOf(playlistId)) }
}
/**
 * Guide matching by channel name for an add-on list switched on or off (its channels have no
 * guide ids, so names are all there is to go on). The guide is matched again.
 */
suspend fun LiveTvRepository.setGuideNameMatch(playlistId: String, on: Boolean) {
    prefs.updatePlaylists { list -> list.map { if (it.id == playlistId) it.copy(guideNameMatch = on) else it } }
    scope.launch {
        refreshInternal(forcePlaylists = false, forceEpg = false, rebuildChannels = true)
    }
}
suspend fun LiveTvRepository.addXtream(
    name: String,
    server: String,
    username: String,
    password: String,
    importVod: Boolean = true,
    importLive: Boolean = true,
    epgUrl: String = "",
    backupHosts: List<String> = emptyList(),
    sportsOnly: Boolean = false
): String {
    val id = UUID.randomUUID().toString()
    // Accept a pasted full link: keep just the server, and take the login from it if needed.
    val fromLink = PlaylistSource.credentialsFromLink(server)
    val user = username.trim().ifBlank { fromLink?.first.orEmpty() }
    val pass = password.trim().ifBlank { fromLink?.second.orEmpty() }
    prefs.updatePlaylists {
        it + PlaylistSource(
            id = id, name = name.ifBlank { "Xtream" }, url = "",
            xtreamServer = PlaylistSource.cleanXtreamServer(server),
            xtreamUsername = user, xtreamPassword = pass,
            xtreamBackupHosts = backupHosts,
            sportsOnly = sportsOnly,
            importVod = importVod,
            importLive = importLive
        )
    }
    XtreamHostRouting.update(prefs.currentPlaylists())
    val guideId = addGuideForNewPlaylist(id, name.ifBlank { "Xtream" }, epgUrl)
    scope.launch { refreshInternal(forcePlaylists = false, forceEpg = false, forceIds = setOfNotNull(id, guideId)) }
    return id
}
internal suspend fun LiveTvRepository.addStalker(name: String, config: com.nuvio.stalker.StalkerConfig, importVod: Boolean = true, importLive: Boolean = true, useEmbeddedEpg: Boolean = true, epgUrl: String = "", sportsOnly: Boolean = false): String {
    val id = UUID.randomUUID().toString()
    prefs.updatePlaylists { it + PlaylistSource(id, name.ifBlank { statusText(R.string.iptv_repository_default_stalker_name) }, "",
        sourceType = "stalker", stalkerConfig = config, importVod = importVod, importLive = importLive, useEmbeddedEpg = useEmbeddedEpg, sportsOnly = sportsOnly) }
    val guideId = addGuideForNewPlaylist(id, name.ifBlank { statusText(R.string.iptv_repository_default_stalker_name) }, epgUrl)
    scope.launch { refreshInternal(forcePlaylists = false, forceEpg = false, forceIds = setOfNotNull(id, guideId)) }
    return id
}

internal suspend fun LiveTvRepository.setXtreamLineup(id: String, url: String) {
    val clean = PlaylistSource.tidyLink(url)
    var changed = false
    prefs.updatePlaylists { list ->
        list.map {
            if (it.id == id && it.isXtream && it.lineupM3uUrl.orEmpty() != clean) {
                changed = true
                it.copy(lineupM3uUrl = clean)
            } else it
        }
    }
    if (changed) scope.launch {
        refreshInternal(forcePlaylists = false, forceEpg = false, forceIds = setOf(id), rebuildChannels = true)
    }
}
suspend fun LiveTvRepository.updatePlaylist(input: PlaylistSource) {
    val source = if (input.isXtream) {
        val fromLink = PlaylistSource.credentialsFromLink(input.xtreamServer)
        input.copy(
            xtreamServer = PlaylistSource.cleanXtreamServer(input.xtreamServer),
            xtreamUsername = input.xtreamUsername.trim().ifBlank { fromLink?.first.orEmpty() },
            xtreamPassword = input.xtreamPassword.trim().ifBlank { fromLink?.second.orEmpty() }
        )
    } else input
    val saved = prefs.currentPlaylists().firstOrNull { it.id == source.id }
    // Visibility alone does not invalidate credentials, channel data or guide listings.
    if (saved != null && saved.sportsOnly != source.sportsOnly &&
        sameSetup(saved.copy(sportsOnly = source.sportsOnly), source) && saved.name == source.name) {
        setSportsOnly(source.id, source.sportsOnly)
        return
    }
    // Only the name changed: nothing to download again (an add-on list was asked for again
    // and could fail with "no longer offers" while its channels were fine).
    if (saved != null && saved.name != source.name && sameSetup(saved, source)) {
        renamePlaylist(source.id, source.name)
        return
    }
    val wasLive = saved?.liveEnabled == true
    prefs.updatePlaylists { list -> list.map { if (it.id == source.id) source else it } }
    XtreamHostRouting.update(prefs.currentPlaylists())
    stalker.invalidate(source.id)
    if (!source.liveEnabled) {
        // TV channels switched off (or never on, for an On Demand-only login): take them out
        // of the guide straight away and leave Live TV alone. Nothing to download for the
        // guide, so no "Loading Live TV" bubble; On Demand imports on its own.
        dropPlaylistNow(source.id)
        if (wasLive) scope.launch { rebuild() }
        return
    }
    scope.launch {
        refreshInternal(forcePlaylists = false, forceEpg = false, forceIds = setOf(source.id), rebuildChannels = true)
    }
}
/**
 * A playlist's name changed (Settings › Edit, or holding OK on its heading in the guide).
 * The channel list is made again from the saved playlist so the new name shows everywhere;
 * nothing is downloaded.
 */
suspend fun LiveTvRepository.renamePlaylist(id: String, name: String) {
    val clean = name.trim()
    if (clean.isBlank()) return
    var changed = false
    prefs.updatePlaylists { list ->
        list.map { if (it.id == id && it.name != clean) { changed = true; it.copy(name = clean) } else it }
    }
    if (changed) scope.launch { rebuild() }
}
/** The same playlist apart from its name and what the app notes about it after each update. */
internal fun LiveTvRepository.sameSetup(a: PlaylistSource, b: PlaylistSource): Boolean {
    fun PlaylistSource.setup() = copy(name = "", lastUpdatedMs = 0L, lastError = null, channelCount = 0,
        fallbackUserAgent = "", serverTimezone = "")
    return a.setup() == b.setup()
}
suspend fun LiveTvRepository.removePlaylist(id: String) {
    prefs.updatePlaylists { list -> list.filterNot { it.id == id } }
    stalker.invalidate(id)
    File(playlistDir, "$id.m3u").delete()
    playlistDir.listFiles()?.filter { it.name.startsWith("$id-lineup-") }?.forEach { it.delete() }
    groupOrderFile(id).delete()
    addonGuideFile(id).delete()
    embeddedEpgUrls.remove(id)
    dropPlaylistNow(id)
    // Its hidden groups, favorites, custom groups' channels, reminders and so on go with it.
    runCatching {
        val n = prefs.forgetDeletedPlaylists(prefs.currentPlaylists().mapTo(HashSet()) { it.id })
        if (n > 0) LIVE_REPORT.add("Playlist deleted: took out $n saved settings for its channels and groups")
    }.onFailure { Log.w(TAG, "Clean-up of deleted playlist failed", it) }
    scope.launch { rebuild() }
}
/**
 * Takes a deleted or turned-off playlist's channels out of the guide straight away, without
 * waiting for the full rebuild (which can be queued behind a long guide download).
 */
internal fun LiveTvRepository.dropPlaylistNow(id: String) {
    builtSegments = builtSegments - id
    val remaining = _channels.value.filterNot { it.sourceId == id }
    if (remaining.size == _channels.value.size) return
    val keys = remaining.mapTo(HashSet()) { it.key }
    _channels.value = remaining
    _programs.value = _programs.value.filterKeys { it in keys }
}
suspend fun LiveTvRepository.setPlaylistEnabled(id: String, enabled: Boolean) {
    prefs.updatePlaylists { list -> list.map { if (it.id == id) it.copy(enabled = enabled) else it } }
    if (!enabled) dropPlaylistNow(id)
    // Rebuild from the cached files first (turning a playlist on or off downloads nothing,
    // so the refresh alone wouldn't rebuild the channel list), then fetch anything missing.
    scope.launch {
        refreshInternal(forcePlaylists = false, forceEpg = false, rebuildChannels = true)
    }
}
suspend fun LiveTvRepository.movePlaylist(id: String, delta: Int) {
    prefs.updatePlaylists { list ->
        val m = list.toMutableList()
        val i = m.indexOfFirst { it.id == id }
        if (i < 0) return@updatePlaylists list
        val item = m.removeAt(i)
        m.add((i + delta).coerceIn(0, m.size), item)
        m
    }
    scope.launch { rebuild() }
}
suspend fun LiveTvRepository.addEpg(name: String, url: String, userAgent: String = ""): String {
    val id = UUID.randomUUID().toString()
    prefs.updateEpgSources { it + EpgSource(id = id, name = name.ifBlank { "EPG" }, url = url.trim(), userAgent = userAgent.trim()) }
    scope.launch { refreshInternal(forcePlaylists = false, forceEpg = false, forceIds = setOf(id)) }
    return id
}
suspend fun LiveTvRepository.updateEpg(source: EpgSource) {
    prefs.updateEpgSources { list ->
        list.map { old ->
            if (old.id != source.id) old
            // A new link or user agent: the remembered fallback is worked out again.
            else if (old.url.trim() != source.url.trim() || old.userAgent.trim() != source.userAgent.trim())
                source.copy(url = source.url.trim(), userAgent = source.userAgent.trim(), fallbackUserAgent = "")
            else source
        }
    }
    scope.launch { refreshInternal(forcePlaylists = false, forceEpg = false, forceIds = setOf(source.id)) }
}
suspend fun LiveTvRepository.removeEpg(id: String) {
    prefs.updateEpgSources { list -> list.filterNot { it.id == id } }
    File(epgDir, "$id.xml").delete()
    scope.launch { rebuild() }
}
suspend fun LiveTvRepository.setEpgEnabled(id: String, enabled: Boolean) {
    prefs.updateEpgSources { list -> list.map { if (it.id == id) it.copy(enabled = enabled) else it } }
    scope.launch {
        refreshInternal(forcePlaylists = false, forceEpg = false, rebuildChannels = true)
    }
}

// ---------------------------------------------------------------- core
/** Catch-up time zone picked for one playlist ("" = Automatic): only replay links change, nothing reloads. */
suspend fun LiveTvRepository.setPlaylistCatchupZone(id: String, zone: String) {
    prefs.updatePlaylists { list -> list.map { if (it.id == id) it.copy(catchupTimezone = zone) else it } }
}
/**
 * Catch-up format picked for one playlist ("" Automatic, "hls", "ts"). Also forgets what the
 * app had learned there, so the pick (or Automatic starting fresh) counts from the next replay.
 */
suspend fun LiveTvRepository.setPlaylistCatchupFormat(id: String, format: String) {
    prefs.updatePlaylists { list -> list.map { if (it.id == id) it.copy(catchupFormat = format) else it } }
    prefs.forgetLearnedCatchupHls(id)
}
/** "Prefer HLS for Catch-Up" switched on: every playlist tries HLS again on its next replay. */
suspend fun LiveTvRepository.forgetLearnedCatchupHls() = prefs.forgetLearnedCatchupHls(null)

internal suspend fun LiveTvRepository.setSportsOnly(id: String, enabled: Boolean) {
    prefs.updatePlaylists { list -> list.map { if (it.id == id) it.copy(sportsOnly = enabled) else it } }
}
/** "Prefer logos from playlist / EPG" for one playlist: only the logos change, nothing reloads. */
suspend fun LiveTvRepository.setPlaylistLogoSource(id: String, logoSource: String) {
    prefs.updatePlaylists { list -> list.map { if (it.id == id) it.copy(logoSource = logoSource) else it } }
}
/** A playlist's built-in guide time shift: the guide is matched and stored again with it. */
suspend fun LiveTvRepository.setPlaylistGuideShift(id: String, minutes: Int) {
    val before = prefs.currentPlaylists().firstOrNull { it.id == id }?.guideShiftMinutes ?: return
    if (before == minutes) return
    prefs.updatePlaylists { list -> list.map { if (it.id == id) it.copy(guideShiftMinutes = minutes) else it } }
    restoreShiftedGuide()
}
/** A playlist's catch-up time shift: only the next catch-up link changes, nothing reloads. */
suspend fun LiveTvRepository.setPlaylistCatchupShift(id: String, minutes: Int) {
    prefs.updatePlaylists { list -> list.map { if (it.id == id) it.copy(catchupShiftMinutes = minutes) else it } }
}
/** A guide source's time shift: the guide is matched and stored again with it. */
suspend fun LiveTvRepository.setEpgShift(id: String, minutes: Int) {
    val before = prefs.currentEpgSources().firstOrNull { it.id == id }?.shiftMinutes ?: return
    if (before == minutes) return
    prefs.updateEpgSources { list -> list.map { if (it.id == id) it.copy(shiftMinutes = minutes) else it } }
    restoreShiftedGuide()
}
internal fun LiveTvRepository.restoreShiftedGuide() {
    // Past listings from the Xtream API are fetched again (with the new shift) as you browse.
    archiveCoverage.clear()
    rematchEpg()
}
