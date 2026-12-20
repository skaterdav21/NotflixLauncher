package com.nuvio.tv.livetv.data

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.withLock
import com.nuvio.tv.livetv.data.LiveTvPreferences.Keys

/**
 * The old Guide Time Shift and Catch-Up Time Shift (one value for everything) moved onto each
 * playlist and guide source, which now have their own. A source that already has its own
 * shift keeps it. Then the old values go back to 0, so nothing is moved twice. Runs whenever
 * an old value is found: after updating, and after a setup from an older version is synced
 * or restored. Returns whether anything changed.
 */
suspend fun LiveTvPreferences.moveTimeShiftsToSources(): Boolean = sourceMutations.withLock {
    var moved = false
    store.edit { p -> moved = moveTimeShifts(p) }
    moved
}
internal fun LiveTvPreferences.moveTimeShifts(p: androidx.datastore.preferences.core.MutablePreferences): Boolean {
    val guide = p[Keys.epgOffset] ?: 0
    val catchup = p[Keys.catchupShift] ?: 0
    if (guide == 0 && catchup == 0) return false
    val playlists = decodePlaylists(p[Keys.playlists])
    if (playlists.isNotEmpty()) {
        p[Keys.playlists] = encodePlaylists(playlists.map {
            it.copy(
                guideShiftMinutes = if (it.guideShiftMinutes == 0) guide else it.guideShiftMinutes,
                catchupShiftMinutes = if (it.catchupShiftMinutes == 0) catchup else it.catchupShiftMinutes
            )
        })
    }
    val epgs = decodeEpgs(p[Keys.epgs])
    if (epgs.isNotEmpty() && guide != 0) {
        p[Keys.epgs] = encodeEpgs(epgs.map { if (it.shiftMinutes == 0) it.copy(shiftMinutes = guide) else it })
    }
    p[Keys.epgOffset] = 0
    p[Keys.catchupShift] = 0
    return true
}
// Playlists and guides removed on this TV (by you), until Google Drive sync has passed that on.
// Sync only takes a source out of the saved copy when it's listed here, so a TV that simply
// never had a playlist (or lost it) can't delete it from your other TVs.
internal suspend fun LiveTvPreferences.noteRemovedSources(ids: Set<String>) {
    val clean = ids.filter { it.isNotBlank() }
    if (clean.isEmpty()) return
    deviceStore.edit { it[Keys.removedSources] = (it[Keys.removedSources] ?: emptySet()) + clean }
}
