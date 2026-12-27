package com.nuvio.tv.livetv.ondemand

import com.nuvio.tv.core.util.withAppLocale
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withPermit
import com.nuvio.tv.livetv.data.setVodSort
import com.nuvio.tv.livetv.ondemand.OnDemandViewModel.Companion.ENRICH_AT_ONCE
import com.nuvio.tv.livetv.ondemand.OnDemandViewModel.Companion.HOME_PAGE
import com.nuvio.tv.livetv.ondemand.OnDemandViewModel.Companion.HOME_PREFETCH_ROWS
import com.nuvio.tv.livetv.ondemand.OnDemandViewModel.Companion.RETRY_AFTER_MS

internal fun OnDemandViewModel.requestHomeWindow(kind: VodKind, focused: String? = null) {
    if (!homeActive) return
    // Tidy View's folders are only read when one is opened.
    val rows = homeGroups.map { it.first }.filterNot { TidyIds.isFolder(it) }
    vodHomeWindow(rows, kind, focused?.takeIf { f -> rows.any { it.uid == f } }, HOME_PREFETCH_ROWS).forEach { loadInitialHomeRow(it) }
}
internal fun OnDemandViewModel.loadInitialHomeRow(category: VodCategory) {
    val uid = category.uid
    if (uid !in homeRefreshNeeded || (homeReadFailures[uid] ?: 0) >= 2 || homeInitialJobs[uid]?.isActive == true) return
    val generation = homeGeneration
    val revision = repository.version.value
    homeInitialJobs[uid] = viewModelScope.launch {
        try {
            homeReadGate.withPermit {
                val (sort, seed) = sortOf(uid)
                val raw = readHomePage(category, HOME_PAGE, 0, sort, seed)
                val page = dedupe(emptyList(), raw)
                primePosters(page)
                if (generation != homeGeneration || revision != repository.version.value) return@withPermit
                setHomeItems(uid, page)
                homeRead[uid] = raw.size
                homeRefreshNeeded.remove(uid)
                homeReadFailures.remove(uid)
                if (raw.size < HOME_PAGE) homeEnded += uid else homeEnded -= uid
                updateHomeRows()
                enrichHome()
                // Language filtering can empty a whole category. Continue until the
                // first screenful is usable rather than leaving later groups unreachable.
                if (page.isEmpty()) loadNextHomeRow(category.kind)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (generation == homeGeneration) {
                android.util.Log.w("OnDemand", "Could not read a home row", e)
                // One retry for transient storage/read failures; reopening the page
                // starts a fresh attempt. Keep any usable previous rows on screen.
                val failures = (homeReadFailures[uid] ?: 0) + 1
                homeReadFailures[uid] = failures
                if (failures == 1) viewModelScope.launch {
                    kotlinx.coroutines.delay(1_000)
                    if (homeActive && generation == homeGeneration) loadInitialHomeRow(category)
                }
                if (failures >= 2) loadNextHomeRow(category.kind)
                val pending = pendingHomeKinds(_home.value.rows)
                _home.value = _home.value.copy(loading = _home.value.rows.isEmpty() && pending.isNotEmpty(), pendingKinds = pending, emptyFolders = emptyFolders())
            }
        } finally { if (homeInitialJobs[uid] === coroutineContext[Job]) homeInitialJobs.remove(uid) }
    }
}
internal fun OnDemandViewModel.loadNextHomeRow(kind: VodKind) {
    homeGroups.asSequence().map { it.first }.filterNot { TidyIds.isFolder(it) }.firstOrNull {
        it.kind == kind && it.uid in homeRefreshNeeded && (homeReadFailures[it.uid] ?: 0) < 2 && homeInitialJobs[it.uid]?.isActive != true
    }?.let { loadInitialHomeRow(it) }
}
internal fun OnDemandViewModel.resetHomePageFocus() {
    homeFocusResetRow = null
    homeFocusState = com.nuvio.tv.ui.screens.home.HomeScreenFocusState()
    homeGridFocusState = com.nuvio.tv.ui.screens.home.HomeScreenFocusState()
    homeFocusJob?.cancel()
    homeFocusedUid = null
    homeLastFocusedUid = null
    _homeFocusEpoch.value++
}
/**
 * "Merge Duplicates": [more] without titles already in [have] (or earlier in [more]). The
 * catalog merges by TMDB id, or by name and year when there's none, so a copy with a TMDB id
 * and one without stayed apart; sorting A–Z put them side by side. Same name and year, or
 * same TMDB id, counts as the same title here. Play still offers every copy.
 */
internal fun OnDemandViewModel.dedupe(have: List<VodItem>, more: List<VodItem>): List<VodItem> {
    if (!settings.value.vodMergeDuplicates) return more
    val tmdbSeen = HashSet<String>()
    // Name -> the years seen with it (0 = no year). A copy without a year matches any year,
    // so "Movie" and "Movie (2019)" are one title.
    val namesSeen = HashMap<String, MutableSet<Int>>()
    fun isDup(i: VodItem): Boolean {
        val t = i.tmdbId?.takeIf { it.isNotBlank() }
        if (t != null && t in tmdbSeen) return true
        val n = OnDemandDatabase.normalize(i.name)
        if (n.isEmpty()) return false
        val years = namesSeen[n] ?: return false
        val y = i.year ?: 0
        // Copies a year apart are the same title (one provider lists the release, another the premiere).
        return y == 0 || 0 in years || y in years || (y - 1) in years || (y + 1) in years
    }
    fun note(i: VodItem) {
        i.tmdbId?.takeIf { it.isNotBlank() }?.let { tmdbSeen += it }
        val n = OnDemandDatabase.normalize(i.name)
        if (n.isNotEmpty()) namesSeen.getOrPut(n) { HashSet() } += (i.year ?: 0)
    }
    have.forEach { note(it) }
    return more.filter { i -> if (isDup(i)) false else { note(i); true } }
}
/** A group's sort: the one picked for it, else Default Sort Order from Settings. */
internal fun OnDemandViewModel.sortOf(uid: String): Pair<VodSort, Long> =
    VodSort.parse(homeSorts[uid]) ?: VodSort.parse(settings.value.vodDefaultSort) ?: (VodSort.DEFAULT to 1L)
/** What a group is sorted by right now (for the Sort button). */
fun OnDemandViewModel.currentSort(uid: String): VodSort = sortOf(uid).first
/** The default sort's name, for "Default (…)" in the sort list. */
fun OnDemandViewModel.defaultSortLabel(): String = str(vodSortLabelResource(VodSort.parse(settings.value.vodDefaultSort)?.first ?: VodSort.DEFAULT))
/** Text in the app's language. */
internal fun OnDemandViewModel.str(@androidx.annotation.StringRes id: Int, vararg args: Any): String =
    appContext.withAppLocale().getString(id, *args)
/**
 * Sort picked for one group (null = back to the default). Saved for this profile, and the
 * group's row (and its See all) loads again from the top in the new order.
 */
fun OnDemandViewModel.setGroupSort(uid: String, sort: VodSort?) {
    val saved = sort?.let { VodSort.encode(it) }
    homeSorts = if (saved == null) homeSorts - uid else homeSorts + (uid to saved)
    _home.value = _home.value.copy(groups = _home.value.groups.map { if (it.uid == uid) it.copy(sort = saved) else it })
    homeInitialJobs.remove(uid)?.cancel()
    val generation = homeGeneration
    val revision = repository.version.value
    homeInitialJobs[uid] = viewModelScope.launch {
      try {
        prefs.setVodSort(uid, saved)
        val (c, _) = homeGroups.firstOrNull { it.first.uid == uid } ?: return@launch
        val (s, seed) = sortOf(uid)
        val raw = readHomePage(c, HOME_PAGE, 0, s, seed)
        val page = dedupe(emptyList(), raw)
        primePosters(page)
        if (generation != homeGeneration || revision != repository.version.value) return@launch
        homeRefreshNeeded.remove(uid)
        setHomeItems(uid, page)
        homeRead[uid] = raw.size
        if (raw.size < HOME_PAGE) homeEnded += uid else homeEnded -= uid
        updateHomeRows()
        enrichHome()
      } finally { if (homeInitialJobs[uid] === coroutineContext[Job]) homeInitialJobs.remove(uid) }
    }
}
/** "See all" on a row: proper posters and names for every title in it, not just the first few. */
fun OnDemandViewModel.enrichSeeAll(uid: String) {
    seeAllJob?.cancel()
    seeAllJob = viewModelScope.launch {
        val list = homeItems[uid].orEmpty()
        enrichAll(list.filter { posters[it.uid] == null } + list.filter { posters[it.uid] != null })
    }
}
/**
 * Posters and names for [queue], a few titles at a time (one at a time took half a minute
 * for a row), in order. The page is redrawn a few times a second while they come in.
 */
internal suspend fun OnDemandViewModel.enrichAll(queue: List<VodItem>) {
    if (refreshPictures(queue)) updateHomeRows()
    val dirty = java.util.concurrent.atomic.AtomicBoolean(false)
    kotlinx.coroutines.coroutineScope {
        val redraw = launch {
            while (true) {
                kotlinx.coroutines.delay(400)
                if (dirty.getAndSet(false)) updateHomeRows()
            }
        }
        forEachVodWorker(queue, ENRICH_AT_ONCE) { item ->
            if (!homeTried.add(item.uid)) return@forEachVodWorker
            // One title failing doesn't stop the others.
            try {
                if (enrichOne(item)) {
                    homeTried.remove(item.uid)
                    retryLater.set(true)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                // Stopped part-way (the rows were reloaded): not counted as tried, so the
                // next pass looks it up (it used to be skipped until the app restarted).
                homeTried.remove(item.uid)
                throw e
            } catch (e: Exception) { }
            dirty.set(true)
        }
        redraw.cancel()
    }
    if (dirty.get()) updateHomeRows()
    // Titles whose lookups couldn't run (paused after your addons kept failing): once more
    // after the pause, then the provider's own picture is saved for the rest.
    if (retryLater.getAndSet(false)) scheduleRetry(queue)
    savePictures(queue)
}
internal fun OnDemandViewModel.scheduleRetry(queue: List<VodItem>) {
    if (retryJob?.isActive == true) return
    retryJob = viewModelScope.launch {
        kotlinx.coroutines.delay(RETRY_AFTER_MS)
        enrichAll(queue.filter { it.uid !in homeTried })
    }
}

// ------------------------------------------------------------------ provider pictures
internal fun OnDemandViewModel.rememberedHomeCard(uid: String): com.nuvio.tv.domain.model.MetaPreview? {
    fun inRow(row: String?): com.nuvio.tv.domain.model.MetaPreview? {
        if (row == null) return null
        val at = (homeItems[row] as? VodHomeItems)?.position(uid)?.takeIf { it >= 0 } ?: return null
        val cards = homeRowCache[row]?.row?.items
            ?: _homeScreenRows.value[row.removePrefix("homerow:")]?.items
        return cards?.getOrNull(at)
    }
    inRow(homeFocusRow)?.let { return it }
    inRow(homeItemRows[uid])?.let { return it }
    for (row in homeItems.keys) inRow(row)?.let { return it }
    return null
}
/** A quota eviction must not leave a remembered file:// pointing at a missing file. */
internal suspend fun OnDemandViewModel.refreshPictures(queue: List<VodItem>): Boolean {
    val candidates = queue.filter { posters[it.uid] == null && !it.icon.isNullOrBlank() }
    val saved = candidates.mapNotNull { it.icon }.distinct().mapNotNull { url ->
        VodPictures.saved(appContext, url)?.let { url to it }
    }.toMap()
    var changed = false
    for (item in candidates) {
        val path = saved[item.icon]
        val previous = if (path == null) icons.remove(item.uid) else icons.put(item.uid, path)
        val card = rememberedHomeCard(item.uid)
        val staleFile = path == null && (card?.poster?.startsWith("file://") == true || card?.rawPosterUrl?.startsWith("file://") == true)
        if (previous != path || staleFile) { discardHomeCard(item.uid); changed = true }
    }
    return changed
}
/**
 * The provider's own picture, saved on the device, for titles with nothing better: provider
 * picture servers are slow and often tell apps not to keep a copy, so a card showed it once
 * and went grey when it was drawn again.
 */
internal suspend fun OnDemandViewModel.savePictures(queue: List<VodItem>) {
    val need = queue.filter { posters[it.uid] == null && homeMatched[it.uid] == null && icons[it.uid] == null && !it.icon.isNullOrBlank() }
    if (need.isEmpty()) return
    val got = java.util.concurrent.atomic.AtomicInteger()
    forEachVodWorker(need, 4) { item ->
        com.nuvio.tv.livetv.data.BackgroundWork.awaitIdle()
        VodPictures.save(appContext, item.icon!!)?.let {
            icons[item.uid] = it
            discardHomeCard(item.uid)
            got.incrementAndGet()
        }
    }
    if (got.get() > 0) updateHomeRows()
}
fun OnDemandViewModel.stopSeeAll() { seeAllJob?.cancel() }
