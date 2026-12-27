package com.nuvio.tv.livetv.ondemand

import com.nuvio.tv.R
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.livetv.model.LiveUserState
import com.nuvio.tv.livetv.parental.ParentalControls
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import com.nuvio.tv.livetv.data.setVodPlaylist
import com.nuvio.tv.livetv.data.setVodTidy
import com.nuvio.tv.livetv.data.setVodTidyHidden
import com.nuvio.tv.livetv.ondemand.OnDemandViewModel.TidyHiddenEntry
import com.nuvio.tv.livetv.ondemand.OnDemandViewModel.TidyPart
import com.nuvio.tv.livetv.ondemand.OnDemandViewModel.TidySettings
import com.nuvio.tv.livetv.ondemand.OnDemandViewModel.VodPlaylistChoice
import com.nuvio.tv.ui.util.localizedGenreLabel

/** Tidy View's Adult card is locked: opening it asks for the parental PIN. */
fun OnDemandViewModel.isTidyFolderLocked(folderId: String): Boolean = folderId == TidyIds.ADULT_FOLDER && tidyAdultLocked
/** The parental PIN for On Demand's adult content (stays open until the app closes); the page redraws. */
fun OnDemandViewModel.unlockAdult(pin: String): Boolean = ParentalControls.unlockAdult(pin, settings.value)
internal fun OnDemandViewModel.adultFilter() = TidyFilter(adult = true, adultGroups = tidyAdult, adultTitles = tidyAdultTitles)
/** Tidy View's parts (on or off) and what's hidden, for the top of the On Demand settings. */
fun OnDemandViewModel.tidySettings(): TidySettings {
    val hidden = tidyHidden
    val parts = listOf(
        TidyParts.of(TidyList.TRENDING) to R.string.iptv_od_part_trending,
        TidyParts.of(TidyList.POPULAR) to R.string.iptv_od_part_popular,
        TidyParts.of(TidyList.TOP_RATED) to R.string.iptv_od_part_top_rated,
        TidyParts.GENRES to R.string.iptv_od_genres,
        TidyParts.DIRECTORS to R.string.iptv_od_directors
    ).map { (id, res) -> TidyPart(id, str(res), id !in hidden) }
    val names = tidyAllNames
    val folders = hidden.filterNot { it.startsWith(TidyParts.PREFIX) }.map { id ->
        val known = names[id]
        TidyHiddenEntry(id, known?.first ?: id.removePrefix("dir"), known?.second ?: id.startsWith("dir"))
    }.sortedWith(compareBy({ it.director }, { it.name.lowercase() }))
    return TidySettings(parts, folders)
}
/** A Genres or Directors card you can hide (not the first-time "Sorting" / "Finding" cards). */
fun OnDemandViewModel.canHideTidyFolder(folderId: String): Boolean =
    folderId != TidyIds.SORTING_FOLDER && folderId != TidyIds.FINDING_FOLDER
/** Hold OK on a genre or director → Hide: kept out of Tidy View for this profile (the settings can bring it back). */
fun OnDemandViewModel.hideTidyFolder(folderId: String) {
    if (!canHideTidyFolder(folderId)) return
    saveTidyHidden(tidyHidden + folderId)
}
/** The settings' Tidy View part: parts switched off and genres / directors hidden. */
fun OnDemandViewModel.saveTidyHidden(hidden: Set<String>) {
    if (hidden == tidyHidden) return
    tidyHidden = hidden
    viewModelScope.launch {
        prefs.setVodTidyHidden(hidden)
        if (homeActive) loadHome()
    }
}
/** How many titles each Tidy View folder holds (genres, Other, directors), for the Modern Interface's tiles. */
@Volatile internal var tidyFolderCounts: Map<String, Int> = emptyMap()
/** One page of a row: the provider's group, or a Tidy View row or folder. */
internal suspend fun OnDemandViewModel.readHomePage(c: VodCategory, limit: Int, offset: Int, sort: VodSort, seed: Long): List<VodItem> {
    val merge = settings.value.vodMergeDuplicates
    if (!TidyIds.isTidy(c)) return repository.items(c.kind, c, emptySet(), false, limit, offset, sort, merge = merge, seed = seed)
    // Genre rows: what's trending first, then the rest (or only the sort picked in See all).
    val trendFirst = homeSorts[c.uid] == null
    TidyIds.genreOf(c)?.let { key ->
        val g = TidyGenres.byKey(key) ?: return emptyList()
        return repository.items(c.kind, null, tidyExclude, false, limit, offset, sort, merge = merge, seed = seed, playlist = tidyPlaylist,
            tidy = TidyFilter(genreMask = g.mask, trendFirst = trendFirst))
    }
    if (TidyIds.isOther(c)) return repository.items(c.kind, null, tidyExclude, false, limit, offset, sort, merge = merge, seed = seed,
        playlist = tidyPlaylist, tidy = TidyFilter(other = true, trendFirst = trendFirst))
    if (TidyIds.isAdult(c)) return repository.items(c.kind, null, tidyExclude - tidyAdult, false, limit, offset, sort, merge = merge, seed = seed,
        playlist = tidyPlaylist, tidy = adultFilter())
    val all = TidyIds.directorOf(c)?.let { id -> tidy.directorItems(id, tidyExclude, tidyPlaylist) }
        ?: tidy.listRow(TidyIds.listOfRow(c) ?: TidyList.TRENDING, c.kind, tidyExclude, tidyPlaylist, tidyStamp).items
    return all.drop(offset).take(limit)
}
/** A Tidy View folder's rows (a genre's movies, then its series), by uid. */
fun OnDemandViewModel.tidyFolderRows(folderId: String): List<String> =
    homeGroups.map { it.first }.filter { TidyIds.folderIdOf(it) == folderId }.sortedBy { it.kind.ordinal }.map { it.uid }
/** A Tidy View folder's name ("Comedy", a director's name). */
fun OnDemandViewModel.tidyFolderName(folderId: String): String? = tidyFolderNames[folderId]
internal fun OnDemandViewModel.tidyFolderCount(folderId: String): Int? = tidyFolderCounts[folderId]
/** A Tidy View folder was opened: read the first page of each of its rows now. */
fun OnDemandViewModel.openTidyFolderPage(folderId: String) {
    val rows = tidyFolderRows(folderId)
    homeFocusRow = rows.firstOrNull()
    rows.forEach { uid -> homeGroups.firstOrNull { it.first.uid == uid }?.first?.let { loadInitialHomeRow(it) } }
}
/** A Tidy View row's or folder's name (shown while its titles are read). */
fun OnDemandViewModel.tidyFolderTitle(uid: String): String? = homeGroups.firstOrNull { it.first.uid == uid && TidyIds.isTidy(it.first) }?.second
/** The sort saved for a row that isn't one of the provider's groups (a Tidy View folder). */
fun OnDemandViewModel.savedSort(uid: String): String? = homeSorts[uid]
/** Folders that were read and have nothing in them (their See all says so instead of loading). */
internal fun OnDemandViewModel.emptyFolders(): Set<String> = homeGroups.asSequence().map { it.first }
    .filter { TidyIds.isFolder(it) && (it.uid !in homeRefreshNeeded || (homeReadFailures[it.uid] ?: 0) >= 2) && homeItems[it.uid].isNullOrEmpty() }
    .map { it.uid }.toSet()
/** Tidy View on or off (saved for this profile); the page is rebuilt. */
fun OnDemandViewModel.setTidy(on: Boolean) {
    if (on == _home.value.tidy) return
    _home.value = _home.value.copy(tidy = on, tidyKnown = true, rows = emptyList(), collections = emptyList(), loading = true)
    viewModelScope.launch {
        prefs.setVodTidy(on)
        if (homeActive) loadHome()
    }
}

// ---- The playlist picker at the top of the page
/** The saved pick, while that playlist still has On Demand and this profile shows it. */
internal fun OnDemandViewModel.pickedPlaylistOf(user: LiveUserState, cats: List<VodCategory>): String? =
    user.vodPlaylist?.takeIf { id -> id !in user.hiddenPlaylists && cats.any { it.playlistId == id } }
internal fun OnDemandViewModel.publishPlaylistChoices(user: LiveUserState, cats: List<VodCategory>, picked: String?) {
    val names = playlistNames.value
    // In the order of your playlists (Settings and Live TV), not the order their groups were saved in.
    val place = names.keys.withIndex().associate { (i, id) -> id to i }
    val byPlaylist = cats.groupBy { it.playlistId }.entries.sortedBy { place[it.key] ?: Int.MAX_VALUE }
    _playlistChoices.value = byPlaylist.map { (id, list) ->
        val movies = list.any { it.kind == VodKind.MOVIE }
        val series = list.any { it.kind == VodKind.SERIES }
        val hidden = id in user.hiddenPlaylists
        VodPlaylistChoice(
            id = id,
            name = names[id]?.takeIf { it.isNotBlank() } ?: str(R.string.iptv_od_playlist),
            detail = str(when {
                hidden -> R.string.iptv_od_pl_hidden
                movies && series -> R.string.iptv_od_pl_both
                movies -> R.string.iptv_od_pl_movies
                else -> R.string.iptv_od_pl_series
            }),
            hidden = hidden
        )
    }
    _pickedPlaylist.value = picked
}
/** Show only [playlistId] on the page (null = every playlist); saved for this profile. */
fun OnDemandViewModel.pickPlaylist(playlistId: String?) {
    if (playlistId == _pickedPlaylist.value) return
    _pickedPlaylist.value = playlistId
    viewModelScope.launch {
        prefs.setVodPlaylist(playlistId)
        if (homeActive) loadHome()
    }
}
