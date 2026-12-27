package com.nuvio.tv.livetv.ondemand

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import com.nuvio.tv.livetv.ondemand.OnDemandViewModel.HomeOptions
import com.nuvio.tv.livetv.ondemand.OnDemandViewModel.HomeReadStamp
import com.nuvio.tv.livetv.ondemand.OnDemandViewModel.Companion.HOME_DETAIL_ITEMS
import com.nuvio.tv.livetv.ondemand.OnDemandViewModel.Companion.HOME_PAGE
import com.nuvio.tv.livetv.ondemand.OnDemandViewModel.Companion.HOME_PREFETCH_ROWS
import com.nuvio.tv.ui.util.localizedGenreLabel

/** Hidden categories, plus locked ones (kept out of All, Recently added and search). */
internal fun OnDemandViewModel.excluded(): Set<String> = excludedNow

// ================================================================ the Nuvio-style page
internal fun OnDemandViewModel.discardHomeCard(uid: String) { discardedHomeShells += uid; markHomeChanged(uid) }
internal fun OnDemandViewModel.rememberHomeMatch(uid: String, id: String) {
    homeItems.values.forEach { (it as? VodHomeItems)?.rememberMatch(uid, id) }
}
internal fun OnDemandViewModel.forgetHomeMatch(item: VodItem) {
    VodHomeIds.forgetMatch(item)
    homeItems.values.forEach { (it as? VodHomeItems)?.forgetMatch(item.uid) }
}
internal fun OnDemandViewModel.homeMatchId(uid: String): String? {
    (homeFocusRow?.let { homeItems[it] } as? VodHomeItems)?.matchId(uid)?.let { return it }
    homeItemRows[uid]?.let { (homeItems[it] as? VodHomeItems)?.matchId(uid) }?.let { return it }
    return homeItems.values.firstNotNullOfOrNull { (it as? VodHomeItems)?.matchId(uid) }
}
internal fun OnDemandViewModel.markHomeChanged(uid: String) {
    val stamp = homeMetadataClock.incrementAndGet()
    homeItems.forEach { (row, items) ->
        if ((items as? VodHomeItems)?.containsUid(uid) == true) homeRowVersions[row] = stamp
    }
}
internal fun OnDemandViewModel.setHomeItems(row: String, items: List<VodItem>) {
    ensureFullItemRevision()
    homeItems[row] = VodHomeItems.create(items, homeFullItems)
    items.forEach { homeItemRows[it.uid] = row }
    items.forEach { item -> VodHomeIds.matchId(VodHomeIds.metaId(item.uid))?.let { (homeItems[row] as? VodHomeItems)?.rememberMatch(item.uid, it) } }
    homeRowVersions[row] = homeMetadataClock.incrementAndGet()
}
internal fun OnDemandViewModel.appendHomeItems(row: String, more: List<VodItem>) {
    ensureFullItemRevision()
    homeItems[row] = (homeItems[row] as? VodHomeItems)?.append(more) ?: VodHomeItems.create(more, homeFullItems)
    more.forEach { homeItemRows[it.uid] = row }
    more.forEach { item -> VodHomeIds.matchId(VodHomeIds.metaId(item.uid))?.let { (homeItems[row] as? VodHomeItems)?.rememberMatch(item.uid, it) } }
    homeRowVersions[row] = homeMetadataClock.incrementAndGet()
}
/** Only heavy detail data is evicted: every published prefix and paging offset survives. */
internal fun OnDemandViewModel.homeWorkingRowKeys(): Set<String> {
    val rows = LinkedHashSet<String>()
    homeFocusRow?.takeIf { homeActive || (homeScreenRowsActive && homeRowSpecs.any { spec -> homeRowKey(spec.rowId) == it }) }?.let(rows::add)
    val focusedKind = homeGroups.firstOrNull { it.first.uid == homeFocusRow }?.first?.kind ?: OnDemandHomeTab.last
    if (homeActive) for (kind in listOf(focusedKind) + VodKind.entries.filter { it != focusedKind }) {
        val groups = homeGroups.filter { it.first.kind == kind }
        val at = groups.indexOfFirst { it.first.uid == homeFocusRow }.coerceAtLeast(0)
        groups.subList((at - 2).coerceAtLeast(0), (at + HOME_PREFETCH_ROWS).coerceAtMost(groups.size))
            .forEach { rows += it.first.uid }
    }
    if (!homeActive && homeScreenRowsActive && homeRowSpecs.isNotEmpty()) {
        val at = homeRowSpecs.indexOfFirst { homeRowKey(it.rowId) == homeFocusRow }.coerceAtLeast(0)
        homeRowSpecs.subList((at - 2).coerceAtLeast(0), (at + HOME_PREFETCH_ROWS).coerceAtMost(homeRowSpecs.size))
            .forEach { rows += homeRowKey(it.rowId) }
    }
    return rows
}
internal fun OnDemandViewModel.homeWorkingItems(): List<VodItem> {
    ensureFullItemRevision()
    val keep = LinkedHashMap<String, VodItem>()
    for (row in homeWorkingRowKeys()) {
        val items = homeItems[row] ?: continue
        val center = homeFocusedUid?.let { (items as? VodHomeItems)?.position(it) }?.coerceAtLeast(0) ?: 0
        val from = (center - HOME_PAGE).coerceAtLeast(0)
        val to = (center + HOME_PAGE * 2).coerceAtMost(items.size)
        for (i in from until to) {
            if (keep.size >= HOME_DETAIL_ITEMS) break
            val item = items[i]
            keep.putIfAbsent(item.uid, item)
        }
    }
    return keep.values.toList()
}
internal fun OnDemandViewModel.trimHomeWorkingSet() {
    val keep = homeWorkingItems().mapTo(HashSet()) { it.uid }
    homeFocusedUid?.let(keep::add)
    homeMatched.retain(keep); homeHits.retain(keep)
    homeDetailed.retain(keep); homeTried.retain(keep); homeFullItems.retain(keep)
}

internal fun OnDemandViewModel.warmHomeWorkingSet() {
    homeWarmJob?.cancel()
    homeWarmJob = viewModelScope.launch {
        val queue = homeWorkingItems()
        primePosters(queue)
        updateHomeRows()
    }
}
/** A row-context hint avoids choosing another occurrence of the same provider title. */
fun OnDemandViewModel.focusHomeRow(row: String?) {
    if (row == null || row == homeFocusRow) return
    homeFocusRow = row
    homeWarmAnchor = null
    homeGroups.firstOrNull { it.first.uid == row }?.first?.let { requestHomeWindow(it.kind, row) }
    enrichHome()
}
internal fun OnDemandViewModel.homeReadStamp() = HomeReadStamp(repository.version.value, homeGeneration, homeRowsGeneration)
internal fun OnDemandViewModel.homeReadStampCurrent(stamp: HomeReadStamp) = stamp == homeReadStamp()
internal suspend fun <T> OnDemandViewModel.homeSnapshot(metaId: String, action: suspend (VodItem) -> T): T? {
    val stamp = homeReadStamp()
    val item = resolveHomeItem(metaId) ?: return null
    if (!homeReadStampCurrent(stamp)) return null
    val result = action(item)
    kotlinx.coroutines.currentCoroutineContext().ensureActive()
    return if (homeReadStampCurrent(stamp)) result else null
}
suspend fun OnDemandViewModel.homeOptions(metaId: String): HomeOptions? = homeSnapshot(metaId) { HomeOptions(it, optionsForItem(it)) }
internal fun OnDemandViewModel.ensureFullItemRevision(): Int = synchronized(homeCacheLock) {
    val revision = repository.version.value
    if (homeFullItemRevision != revision) { homeFullItems.clear(); homeFullItemRevision = revision }
    revision
}
/** Apply the latest display policy at publication, even if a catalogue read was in flight. */
internal fun OnDemandViewModel.withGroupLabels(state: VodHomeState, labels: Pair<VodGroupNames, Map<String, String>>? = groupLabels): VodHomeState {
    val (policy, renamed) = labels ?: return state
    val groups = state.groups.map { g ->
        g.copy(name = renamed[g.uid]?.takeIf { it.isNotBlank() } ?: g.defaultName,
            cleanedDefaultName = policy.display(g.defaultName),
            manuallyNamed = !renamed[g.uid].isNullOrBlank())
    }
    val names = groups.associate { it.uid to it.displayName }
    val rows = state.rows.map { row ->
        val name = names[row.catalogId]
        if (name == null || name == row.catalogName) row else row.copy(catalogName = name)
    }
    return state.copy(groups = groups, rows = rows)
}
