package com.nuvio.tv.livetv.ondemand

import com.nuvio.tv.R
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.livetv.data.LiveTvPosterResolver
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.LiveUserState
import com.nuvio.tv.livetv.parental.ParentalControls
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import com.nuvio.tv.livetv.ondemand.OnDemandViewModel.CachedHomeRow
import com.nuvio.tv.livetv.ondemand.OnDemandViewModel.HomeScreenRowSpec
import com.nuvio.tv.livetv.ondemand.OnDemandViewModel.Companion.CONTINUE_ALL
import com.nuvio.tv.livetv.ondemand.OnDemandViewModel.Companion.ENRICH_PER_ROW
import com.nuvio.tv.livetv.ondemand.OnDemandViewModel.Companion.HOME_PAGE
import com.nuvio.tv.livetv.ondemand.OnDemandViewModel.Companion.HOME_PREFETCH_ROWS
import com.nuvio.tv.livetv.ondemand.OnDemandViewModel.Companion.HOME_ROW_DETAILS
import com.nuvio.tv.ui.util.localizedGenreLabel

/** Posters already found in earlier visits (saved on the device): shown straight away. */
internal suspend fun OnDemandViewModel.primePosters(items: List<VodItem>, withDetails: Boolean = true) {
    // Matches saved on earlier visits: the card comes back complete (poster, backdrop, logo,
    // details), with no lookup, like a row from your addons.
    val saved = if (withDetails) repository.savedMatches(items.filter { !homeMatched.containsKey(it.uid) || !homeHits.containsKey(it.uid) }) else emptyMap()
    val cachedPosters = repository.cachedPosters(items.filter { !posters.containsKey(it.uid) })
    for (item in items) {
        var changed = false
        val previousPoster = posters[item.uid]
        val previousName = names[item.uid]
        VodHomeIds.rememberReal(item, null)
        val fixed = if (withDetails) matchFixes.fixes.value[com.nuvio.tv.livetv.data.TitleMatchFixes.vodKey(item.uid)] else null
        val previousHit = homeHits[item.uid]
        val needsFixed = fixed != null && (previousHit == null || previousHit.addonBaseUrl != fixed.addonBaseUrl ||
            previousHit.type != fixed.type || previousHit.meta.id != fixed.meta.id)
        ((if (needsFixed) fixed?.let { it to true } else null) ?: saved[item.uid])?.let { (hit, detailed) ->
            homeHits[item.uid] = hit
            homeMatched[item.uid] = hit.meta
            rememberHomeMatch(item.uid, hit.meta.id)
            changed = true
            if (homeMatched.containsKey(item.uid) && homeHits.containsKey(item.uid)) {
                homeTried += item.uid
                if (detailed) homeDetailed += item.uid
            }
            hit.meta.name.takeIf { it.isNotBlank() }?.let { names[item.uid] = it }
            (hit.meta.rawPosterUrl ?: hit.meta.poster)?.let { posters[item.uid] = it }
            VodHomeIds.rememberReal(item, hit.meta.id)
        }
        if (posters[item.uid] == null) {
            cachedPosters[item.uid]?.takeIf { it.isNotBlank() }?.let { posters[item.uid] = it; changed = true }
        }
        if (previousPoster != posters[item.uid] || previousName != names[item.uid]) discardHomeCard(item.uid)
        else if (changed) markHomeChanged(item.uid)
    }
    refreshPictures(items)
}
/** The rows rebuilt off the main thread, then shown. */
internal suspend fun OnDemandViewModel.updateHomeRows() {
    val request = homePublishVersion.incrementAndGet()
    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { trimHomeWorkingSet() }
    val discarded = discardedHomeShells.toSet()
    val rows = buildHomeRows()
    if (request != homePublishVersion.get()) return
    val pending = pendingHomeKinds(rows)
    _home.value = _home.value.copy(rows = rows, loading = rows.isEmpty() && pending.isNotEmpty(), pendingKinds = pending, emptyFolders = emptyFolders())
    homeFocusResetRow?.takeIf { it !in homeRefreshNeeded }?.let { resetRow ->
        val kind = homeGroups.firstOrNull { it.first.uid == resetRow }?.first?.kind
        val type = if (kind == VodKind.SERIES) com.nuvio.tv.domain.model.ContentType.SERIES else com.nuvio.tv.domain.model.ContentType.MOVIE
        val first = rows.firstOrNull { it.type == type }
        // An empty replacement may expose the next old row. Wait for that
        // first usable row too, rather than restoring into its stale prefix.
        if (first?.catalogId !in homeRefreshNeeded) resetHomePageFocus()
    }
    if (homeRowSpecs.isNotEmpty()) publishHomeScreenRows(trim = false)
    discardedHomeShells.removeAll(discarded)
}
internal fun OnDemandViewModel.pendingHomeKinds(rows: List<com.nuvio.tv.domain.model.CatalogRow>): Set<VodKind> =
    homeGroups.asSequence().map { it.first }
        .filter { !TidyIds.isFolder(it) && it.uid in homeRefreshNeeded && (homeReadFailures[it.uid] ?: 0) < 2 }
        .map { it.kind }.filter { kind ->
            val type = if (kind == VodKind.MOVIE) com.nuvio.tv.domain.model.ContentType.MOVIE else com.nuvio.tv.domain.model.ContentType.SERIES
            rows.none { it.type == type }
        }.toSet()

// ============================================== On Demand rows on Nuvio's home screen
internal fun OnDemandViewModel.homeRowKey(rowId: String) = "homerow:$rowId"
internal fun OnDemandViewModel.readHomeScreenRows(specs: List<HomeScreenRowSpec>) {
    homeRowsJob?.cancel()
    homeRowMoreJobs.values.toList().forEach { it.cancel() }
    homeRowMoreJobs.clear()
    homeScreenRowsActive = true
    val generation = ++homeRowsGeneration
    val revision = repository.version.value
    homeRowsJob = viewModelScope.launch {
        val user = prefs.userState.first()
        val s = prefs.settings.first()
        val cats = repository.categories(VodKind.MOVIE) + repository.categories(VodKind.SERIES)
        val excluded = user.vodHiddenCategories + cats.filter { c ->
            c.playlistId in user.hiddenPlaylists ||
            ParentalControls.isLocked("vod:${c.uid}", c.name, s, user.lockedGroups)
        }.map { it.uid }
        val merge = s.vodMergeDuplicates
        homeItems.keys.filter { it.startsWith("homerow:") && specs.none { sp -> homeRowKey(sp.rowId) == it } }
            .forEach { homeItems.remove(it) }
        val rowIds = specs.mapTo(HashSet()) { it.rowId }
        homeRowRead.keys.retainAll(rowIds)
        homeRowEnded.retainAll(rowIds)
        homeRowVersions.keys.filter { it.startsWith("homerow:") && it.removePrefix("homerow:") !in rowIds }
            .forEach { homeRowVersions.remove(it) }
        for (spec in specs) {
            if (spec.rowId !in homeRowsPending) continue
            // A row set to show all its titles reads a page now and more as you scroll along it.
            val size = if (spec.limit == 0) HOME_PAGE else spec.limit
            val (kind, raw) = readHomeRow(spec, 0, size, user, s, cats, excluded, merge)
            val page = dedupe(emptyList(), withoutRemovedFromHome(raw, user, spec))
            primePosters(page, withDetails = homeRowKey(spec.rowId) in homeWorkingRowKeys())
            if (generation != homeRowsGeneration || revision != repository.version.value) return@launch
            setHomeItems(homeRowKey(spec.rowId), page)
            homeRowRead[spec.rowId] = raw.size
            if (spec.limit != 0 || raw.size < size || spec.source == com.nuvio.tv.livetv.home.HomeLiveRow.VOD_CONTINUE) homeRowEnded += spec.rowId
            else homeRowEnded -= spec.rowId
            if (kind != null) homeRowKinds[spec.rowId] = kind else homeRowKinds.remove(spec.rowId)
            homeRowsPending.remove(spec.rowId)
        }
        publishHomeScreenRows()
        // Posters and names from your addons, the titles still showing the provider's picture first.
        val queue = homeWorkingItems()
        if (queue.any { !homeMatched.containsKey(it.uid) || !homeHits.containsKey(it.uid) }) {
            primePosters(queue)
            publishHomeScreenRows()
        }
        enrichAll(queue.filter { posters[it.uid] == null } + queue.filter { posters[it.uid] != null })
        // Full details (backdrop, clear logo) for the first titles of each row, so Home's hero
        // has them as soon as a card is highlighted. Saved, so this happens once per title.
        var detailed = 0
        for (spec in specs) {
            for (item in homeItems[homeRowKey(spec.rowId)].orEmpty().take(HOME_ROW_DETAILS)) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                if (!homeHits.containsKey(item.uid) || item.uid in homeDetailed) continue
                com.nuvio.tv.livetv.data.BackgroundWork.awaitIdle()
                fetchDetails(item.uid)
                if (++detailed % 4 == 0) publishHomeScreenRows()
            }
        }
        if (detailed > 0) publishHomeScreenRows()
    }
}
/** One page of a Home row's titles: a group, the newest movies or series, or what you're watching. */
internal suspend fun OnDemandViewModel.readHomeRow(
    spec: HomeScreenRowSpec, offset: Int, size: Int,
    user: LiveUserState, s: LiveTvSettings, cats: List<VodCategory>, excluded: Set<String>, merge: Boolean
): Pair<VodKind?, List<VodItem>> {
    val recentKind = when (spec.source) {
        "recent:movie" -> VodKind.MOVIE
        "recent:series" -> VodKind.SERIES
        else -> null
    }
    return if (spec.source == com.nuvio.tv.livetv.home.HomeLiveRow.VOD_CONTINUE) {
        if (offset > 0) null to emptyList()
        else {
            val started = continueWatching(user, if (spec.limit == 0) CONTINUE_ALL else spec.limit)
            // A mix of movies and series: the row's own kind follows its first title.
            (started.firstOrNull()?.kind ?: VodKind.MOVIE) to started
        }
    } else if (recentKind != null) {
        recentKind to repository.items(recentKind, null, excluded, true, size, offset, VodSort.DEFAULT, merge = merge)
    } else {
        val uid = spec.source.removePrefix("group:")
        val c = cats.firstOrNull { it.uid == uid }
        if (c == null || c.uid in excluded) null to emptyList()
        else {
            val (sort, seed) = VodSort.parse(user.vodSorts[c.uid]) ?: VodSort.parse(s.vodDefaultSort) ?: (VodSort.DEFAULT to 1L)
            c.kind to repository.items(c.kind, c, emptySet(), false, size, offset, sort, merge = merge, seed = seed)
        }
    }
}
internal suspend fun OnDemandViewModel.publishHomeScreenRows(trim: Boolean = true) {
    if (trim) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { trimHomeWorkingSet() }
    val specs = homeRowSpecs
    val previous = _homeScreenRows.value
    val reuseShell = homeScreenPosterPattern == posterPattern
    _homeScreenRows.value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        specs.mapNotNull { spec ->
            val items = homeItems[homeRowKey(spec.rowId)].orEmpty()
            val kind = homeRowKinds[spec.rowId]
            if (items.isEmpty() || kind == null) return@mapNotNull null
            spec.rowId to VodHomeIds.row(
                uid = "home:${spec.rowId}",
                name = spec.name,
                kind = kind,
                items = items.mapIndexed { i, item ->
                    homeCard(item, posterPattern, spec.wide, if (reuseShell) previous[spec.rowId]?.items?.getOrNull(i) else null)
                        .let { if (spec.source == com.nuvio.tv.livetv.home.HomeLiveRow.VOD_CONTINUE) it.copy(id = VodHomeIds.continueMetaId(item.uid)) else it }
                },
                hasMore = spec.limit == 0 && spec.rowId !in homeRowEnded,
                page = (items.size + HOME_PAGE - 1) / HOME_PAGE,
                addonName = str(R.string.iptv_settings_on_demand)
            ).let { it.copy(supportsSkip = it.hasMore) }
        }.toMap()
    }
    homeScreenPosterPattern = posterPattern
}
internal fun OnDemandViewModel.homeCard(item: VodItem, pattern: String, wide: Boolean, previous: com.nuvio.tv.domain.model.MetaPreview?): com.nuvio.tv.domain.model.MetaPreview {
    val matched = homeMatched[item.uid]
    if (matched == null && item.uid !in discardedHomeShells && previous != null && VodHomeIds.uidOf(previous.id) == item.uid) {
        return homeCardShell(previous)
    }
    return VodHomeIds.toMeta(item, matched, posters[item.uid] ?: icons[item.uid],
        names[item.uid] ?: OnDemandDatabase.displayTitle(item.name), pattern, wide)
}
/**
 * The page's rows, worked out off the main thread: cleaning up thousands of provider titles
 * (tags like "EN -", "4K") on the main thread froze slower devices (Fire TV Stick 4K) long
 * enough for Android to close the app.
 */
internal suspend fun OnDemandViewModel.buildHomeRows(): List<com.nuvio.tv.domain.model.CatalogRow> =
    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { buildHomeRowsNow() }
/**
 * Copies that are the same title but weren't caught by name or TMDB id (one playlist names it
 * differently, or sends no TMDB id): once both are matched to the same title in Nuvio, only the
 * first shows. Play asks which copy to use (see [VodTwins]).
 */
internal fun OnDemandViewModel.mergeMatched(items: List<VodItem>): List<VodItem> {
    if (!settings.value.vodMergeDuplicates || items.size < 2) return items
    val first = HashMap<String, String>()
    var dropped = false
    val out = items.filter { item ->
        val id = homeMatched[item.uid]?.id?.takeIf { it.isNotBlank() } ?: return@filter true
        val kept = first.putIfAbsent(id, item.uid) ?: return@filter true
        VodTwins.note(kept, item.uid)
        dropped = true
        false
    }
    return if (dropped) out else items
}
internal fun OnDemandViewModel.buildHomeRowsNow(): List<com.nuvio.tv.domain.model.CatalogRow> = homeGroups.mapNotNull { (c, name) ->
    val stored = homeItems[c.uid].orEmpty()
    if (stored.isEmpty()) return@mapNotNull null
    val items = stored
    val stamp = homeRowVersions[c.uid] ?: 0L
    val pattern = posterPattern
    val hasMore = c.uid !in homeEnded
    val cached = homeRowCache[c.uid]
    if (cached != null && cached.items === stored && cached.metadataVersion == stamp &&
        cached.pattern == pattern && cached.hasMore == hasMore) {
        if (cached.name == name) return@mapNotNull cached.row
        // A label edit retains the cards, focus keys and metadata already on screen.
        val renamed = cached.row.copy(catalogName = name)
        homeRowCache[c.uid] = cached.copy(name = name, row = renamed)
        return@mapNotNull renamed
    }
    val shown = mergeMatched(items)
    val previous = if (cached?.pattern == pattern) cached.row.items.associateBy { VodHomeIds.uidOf(it.id) } else emptyMap()
    val row = VodHomeIds.row(
        uid = c.uid,
        name = name,
        kind = c.kind,
        items = shown.map { item -> homeCard(item, pattern, false, previous[item.uid]) },
        hasMore = hasMore,
        page = (items.size + HOME_PAGE - 1) / HOME_PAGE,
        addonName = str(R.string.iptv_settings_on_demand)
    )
    homeRowCache[c.uid] = CachedHomeRow(stored, stamp, name, pattern, hasMore, row)
    row
}
/**
 * Fills in posters, backdrops, logos and details from your addons, a few rows at a time in
 * the background (what's on screen first), so the hero and cards look like Nuvio's own.
 */
internal fun OnDemandViewModel.enrichHome() {
    if (!homeActive) return
    homeEnrichJob?.cancel()
    retryJob?.cancel()
    homeEnrichJob = viewModelScope.launch {
        // What's on screen first (the first titles of the first rows), and titles still
        // showing the provider's picture before ones that already have a saved poster.
        val focused = homeGroups.firstOrNull { it.first.uid == homeFocusRow }?.first
        val kind = focused?.kind ?: OnDemandHomeTab.last
        val window = vodHomeWindow(homeGroups.map { it.first }, kind, homeFocusRow, HOME_PREFETCH_ROWS)
        val queue = window.withIndex().flatMap { (row, g) ->
            homeItems[g.uid].orEmpty().take(ENRICH_PER_ROW).withIndex().map { (i, item) -> Triple(row, i, item) }
        }.sortedBy { (row, i, item) ->
            (if (posters[item.uid] != null) 2 else if (row < 4 && i < 8) 0 else 1)
        }.map { it.third }
        primePosters(queue)
        enrichAll(queue)
        // Full details (clear logos) for the first few titles of the first rows.
        var detailed = 0
        for (c in window.take(3)) {
            for (item in homeItems[c.uid].orEmpty().take(6)) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                if (!homeHits.containsKey(item.uid) || item.uid in homeDetailed) continue
                fetchDetails(item.uid)
                detailed++
            }
        }
        if (detailed > 0) updateHomeRows()
    }
}
/**
 * The title's full details from your addons, the way Home gets them for its hero: search
 * results only sometimes include the clear logo (and backdrop, description, rating), the
 * full details almost always do.
 */
internal suspend fun OnDemandViewModel.fetchDetails(uid: String) {
    val hit = homeHits[uid] ?: return
    if (!homeDetailed.add(uid)) return
    try {
    // Found on TMDB itself: its details came with it.
    if (hit.addonBaseUrl == VodMatchJson.TMDB_SOURCE) return
    val full = runCatching {
        kotlinx.coroutines.withTimeoutOrNull(5_000) {
            // The addon the match came from (one request, not one per addon).
            metaRepository.getMeta(addonBaseUrl = hit.addonBaseUrl, type = hit.type, id = hit.meta.id)
                .first { it !is com.nuvio.tv.core.network.NetworkResult.Loading }
        }
    }.rethrowCancel().getOrNull()
    val meta = (full as? com.nuvio.tv.core.network.NetworkResult.Success<*>)?.data as? com.nuvio.tv.domain.model.Meta
    if (meta == null) { homeDetailed.remove(uid); return }
    val base = homeMatched[uid] ?: hit.meta
    val enriched = base.copy(
        logo = meta.logo?.takeIf { it.isNotBlank() } ?: base.logo,
        background = meta.background?.takeIf { it.isNotBlank() } ?: base.background,
        description = meta.description?.takeIf { it.isNotBlank() } ?: base.description,
        releaseInfo = meta.releaseInfo?.takeIf { it.isNotBlank() } ?: base.releaseInfo,
        imdbRating = meta.imdbRating ?: base.imdbRating,
        genres = meta.genres.takeIf { it.isNotEmpty() } ?: base.genres,
        trailerYtIds = meta.trailerYtIds.takeIf { it.isNotEmpty() } ?: base.trailerYtIds
    )
    homeMatched[uid] = enriched
    markHomeChanged(uid)
    // Saved complete, so the card comes back with its backdrop and logo straight away.
    homeItemByUid(uid)?.let { item -> repository.saveMatch(item, VodMatchJson.encode(hit.copy(meta = enriched)), true) }
    } catch (e: kotlinx.coroutines.CancellationException) {
        homeDetailed.remove(uid)
        throw e
    }
}
internal fun OnDemandViewModel.homeItemByUid(uid: String): VodItem? {
    ensureFullItemRevision()
    fun inRow(row: String?): VodItem? = row?.let { (homeItems[it] as? VodHomeItems)?.find(uid) }
    inRow(homeFocusRow)?.let { return it }
    inRow(homeItemRows[uid])?.let { return it }
    for ((row, items) in homeItems) {
        val found = (items as? VodHomeItems)?.find(uid)
        if (found != null) { homeItemRows[uid] = row; return found }
    }
    return null
}
/** Looks a title up; true when lookups couldn't run just now and it should be tried again later. */
internal suspend fun OnDemandViewModel.enrichOne(item: VodItem, urgent: Boolean = false): Boolean {
    // Poster and title lookups (addon searches) wait while Nuvio's player is open.
    if (!urgent) com.nuvio.tv.livetv.data.BackgroundWork.awaitIdle()
    // The provider's TMDB id picks out the right title among same-named ones (see posterFor).
    val fixed = repository.posterFix(item) != null || pinned(item) != null
    val imdb = if (fixed) null else kotlinx.coroutines.withTimeoutOrNull(4_000) { runCatching { imdbFor(item) }.getOrNull() }
    val found = runCatching { matchAny(item, urgent = urgent, imdb = imdb) }.rethrowCancel().getOrNull()
    if (!fixed && (found == null || wrongTitle(found, imdb))) {
        // Not in your addons (or only another title by that name): the title on TMDB, by the
        // provider's TMDB id or by name and year (poster, backdrop and details in one request).
        val t = tmdbMatch(item)
        if (t != null) { useMatch(item, t, detailed = true); return false }
        // Lookups paused or your addons not answering: tried again later (a title that came
        // up during a pause used to keep the provider's picture until the app restarted).
        if (found == null) return !matchAnswered(item, imdb)
    }
    useMatch(item, found ?: return false, detailed = false)
    return false
}
/** A title's match: on its card now, and saved for next time (see [VodMatchJson]). */
internal suspend fun OnDemandViewModel.useMatch(item: VodItem, hit: LiveTvPosterResolver.Hit, detailed: Boolean) {
    homeHits[item.uid] = hit
    homeMatched[item.uid] = hit.meta
    if (detailed && homeMatched.containsKey(item.uid) && homeHits.containsKey(item.uid)) homeDetailed += item.uid
    // The title's own poster (your poster provider's is made from it when the card is drawn).
    (hit.meta.rawPosterUrl ?: hit.meta.poster)?.let { posters[item.uid] = it; repository.cachePoster(item, it, hit.meta.name) }
    hit.meta.name.takeIf { it.isNotBlank() }?.let { names[item.uid] = it }
    markHomeChanged(item.uid)
    hit.meta.genres.takeIf { it.isNotEmpty() && hit.addonBaseUrl != VodMatchJson.TMDB_SOURCE }?.let { repository.fillGenres(item, it) }
    noteMatch(item, hit, detailed)
}
/** Saves a match (and the title's real id, for Home's trailers and details). */
internal suspend fun OnDemandViewModel.noteMatch(item: VodItem, hit: LiveTvPosterResolver.Hit, detailed: Boolean) {
    VodHomeIds.rememberReal(item, hit.meta.id)
    rememberHomeMatch(item.uid, hit.meta.id)
    repository.saveMatch(item, VodMatchJson.encode(hit), detailed)
}
