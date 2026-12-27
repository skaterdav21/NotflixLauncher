package com.nuvio.tv.livetv.data

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.nuvio.tv.livetv.model.EpgSource
import com.nuvio.tv.livetv.model.PlaylistSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import java.util.UUID

// ---------- Playlists on This Profile ----------
// A profile either shares the TV's playlists and guides with the other profiles (the default), or
// keeps its own: then it sees only the playlists and guides added while it was the profile in use
// (their ownerProfileId), and no other profile sees those, in Live TV or in Settings, so each
// person's provider logins stay their own. Channel numbers, renames and guide matches stay shared.

/** The profiles (their ids) that keep their own playlists. Synced with the playlists themselves. */
internal val OWN_PLAYLIST_PROFILES = stringSetPreferencesKey("own_playlist_profiles")

internal fun ownPlaylistProfiles(p: Preferences): Set<Int> =
    p[OWN_PLAYLIST_PROFILES].orEmpty().mapNotNullTo(HashSet()) { it.toIntOrNull() }

/** Whether profile [profileId] sees a playlist or guide that belongs to [ownerProfileId] (0: shared). */
internal fun sourceVisibleTo(ownerProfileId: Int, profileId: Int, ownProfiles: Set<Int>): Boolean = when {
    ownerProfileId == profileId -> true
    ownerProfileId > 0 -> false
    else -> profileId !in ownProfiles
}

/** The playlists [profileId] doesn't see because they're another profile's, or it keeps its own. */
internal fun LiveTvPreferences.privatelyHiddenPlaylists(p: Preferences, profileId: Int): Set<String> {
    val own = ownPlaylistProfiles(p)
    val lists = decodePlaylists(p[LiveTvPreferences.Keys.playlists])
    if (own.isEmpty() && lists.none { it.ownerProfileId > 0 }) return emptySet()
    return lists.filterNot { sourceVisibleTo(it.ownerProfileId, profileId, own) }.mapTo(HashSet()) { it.id }
}

/** New playlists or guides made while the profile in use keeps its own belong to that profile. */
internal fun <T> claimNewSources(
    p: Preferences,
    profileId: Int,
    before: List<T>,
    after: List<T>,
    id: (T) -> String,
    owner: (T) -> Int,
    claim: (T, Int) -> T
): List<T> {
    if (profileId !in ownPlaylistProfiles(p)) return after
    val old = before.mapTo(HashSet(), id)
    return after.map { if (id(it) !in old && owner(it) == 0) claim(it, profileId) else it }
}

internal fun LiveTvPreferences.claimNewPlaylists(p: Preferences, before: List<PlaylistSource>, after: List<PlaylistSource>) =
    claimNewSources(p, currentProfile, before, after, { it.id }, { it.ownerProfileId }) { s, owner -> s.copy(ownerProfileId = owner) }

internal fun LiveTvPreferences.claimNewEpgs(p: Preferences, before: List<EpgSource>, after: List<EpgSource>) =
    claimNewSources(p, currentProfile, before, after, { it.id }, { it.ownerProfileId }) { s, owner -> s.copy(ownerProfileId = owner) }

/** Whether the profile in use keeps its own playlists. */
val LiveTvPreferences.keepsOwnPlaylists: Flow<Boolean>
    get() = combine(store.data, profileManager.activeProfileId) { p, id -> id in ownPlaylistProfiles(p) }
        .distinctUntilChanged()

/** The playlists the profile in use sees, for Settings → Live TV. */
val LiveTvPreferences.myPlaylists: Flow<List<PlaylistSource>>
    get() = combine(playlists, store.data, profileManager.activeProfileId) { lists, p, id ->
        val own = ownPlaylistProfiles(p)
        lists.filter { sourceVisibleTo(it.ownerProfileId, id, own) }
    }.distinctUntilChanged()

/** The guides the profile in use sees, for Settings → Live TV. */
val LiveTvPreferences.myEpgSources: Flow<List<EpgSource>>
    get() = combine(epgSources, store.data, profileManager.activeProfileId) { lists, p, id ->
        val own = ownPlaylistProfiles(p)
        lists.filter { sourceVisibleTo(it.ownerProfileId, id, own) }
    }.distinctUntilChanged()

/**
 * The profile in use starts keeping its own playlists ([own]) or goes back to the shared ones.
 * Starting its own with [copyShared]: it begins with a copy of each shared playlist and guide
 * (logins included), which it can then change or remove without touching the shared ones.
 * Going back to shared keeps its own playlists, still only for it.
 */
suspend fun LiveTvPreferences.setKeepOwnPlaylists(own: Boolean, copyShared: Boolean = false) {
    val id = currentProfile
    if (own && copyShared) {
        val p = store.data.first()
        val guideCopies = decodeEpgs(p[LiveTvPreferences.Keys.epgs])
            .filter { it.ownerProfileId == 0 }
            .associate { it.id to it.copy(id = UUID.randomUUID().toString(), ownerProfileId = id, lastUpdatedMs = 0L, programCount = 0) }
        val sharedPlaylists = decodePlaylists(p[LiveTvPreferences.Keys.playlists]).filter { it.ownerProfileId == 0 }
        val newIds = sharedPlaylists.associate { it.id to UUID.randomUUID().toString() }
        // The copies' guide switches point at the copied guides and the copied playlists' built-in guides.
        val keyMap = guideCopies.mapValues { it.value.id } +
            newIds.entries.associate { (old, new) -> PlaylistSource.builtInGuideKey(old) to PlaylistSource.builtInGuideKey(new) }
        val playlistCopies = sharedPlaylists.map {
            it.copy(
                id = newIds.getValue(it.id),
                ownerProfileId = id,
                lastUpdatedMs = 0L,
                lastError = null,
                channelCount = 0,
                guidesOff = it.guidesOff.mapTo(HashSet()) { off -> keyMap[off] ?: off }
            )
        }
        if (guideCopies.isNotEmpty()) updateEpgSources { it + guideCopies.values }
        if (playlistCopies.isNotEmpty()) updatePlaylists { it + playlistCopies }
    }
    store.edit { p ->
        val cur = p[OWN_PLAYLIST_PROFILES].orEmpty()
        p[OWN_PLAYLIST_PROFILES] = if (own) cur + id.toString() else cur - id.toString()
    }
}

/** Another profile's playlists, or the shared ones for a profile with its own, count as hidden here. */
internal fun com.nuvio.tv.livetv.model.LiveUserState.withPrivatePlaylists(hidden: Set<String>) =
    if (hidden.isEmpty() || hiddenPlaylists.containsAll(hidden)) this else copy(hiddenPlaylists = hiddenPlaylists + hidden)

/** A removed profile's own playlists and guides go with it (no one else could ever see them). */
internal suspend fun LiveTvPreferences.forgetOwnPlaylists(id: Int) {
    if (decodePlaylists(store.data.first()[LiveTvPreferences.Keys.playlists]).any { it.ownerProfileId == id }) {
        updatePlaylists { list -> list.filterNot { it.ownerProfileId == id } }
    }
    if (decodeEpgs(store.data.first()[LiveTvPreferences.Keys.epgs]).any { it.ownerProfileId == id }) {
        updateEpgSources { list -> list.filterNot { it.ownerProfileId == id } }
    }
    store.edit { p -> p[OWN_PLAYLIST_PROFILES]?.let { p[OWN_PLAYLIST_PROFILES] = it - id.toString() } }
}
