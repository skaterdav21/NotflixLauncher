package com.nuvio.tv.livetv.ondemand

import androidx.lifecycle.viewModelScope
import com.nuvio.tv.livetv.model.LiveUserState
import com.nuvio.tv.livetv.parental.ParentalControls
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.nuvio.tv.livetv.data.hideVodOnHome
import com.nuvio.tv.livetv.data.setVodSorts
import com.nuvio.tv.livetv.data.setVodTidyHidden
import com.nuvio.tv.livetv.ondemand.OnDemandViewModel.HomeScreenRowSpec
import com.nuvio.tv.livetv.ondemand.OnDemandViewModel.Companion.PAGE
import com.nuvio.tv.livetv.ondemand.OnDemandViewModel.Companion.YEAR

/**
 * What Home's options menu (details, library, watched) works on for a card: the title as
 * your addons know it, with its real id. Null when only your provider has it; those titles
 * can't be added to the library or marked watched, since Nuvio has nothing to file them under.
 */
internal suspend fun OnDemandViewModel.optionsForItem(item: VodItem): Pair<com.nuvio.tv.domain.model.MetaPreview, String?>? {
    val uid = item.uid
    val t = findTarget(item) as? OnDemandTarget.Details ?: return null
    val isSeries = item.kind == VodKind.SERIES
    val card = VodHomeIds.toMeta(item, homeMatched[uid], posters[item.uid], nameFor(item), posterPattern)
    val meta = card.copy(
        id = t.itemId,
        type = if (isSeries) com.nuvio.tv.domain.model.ContentType.SERIES else com.nuvio.tv.domain.model.ContentType.MOVIE,
        rawType = if (isSeries) "series" else "movie",
        imdbId = card.imdbId ?: t.itemId.takeIf { it.startsWith("tt") } ?: imdbIds[uid]?.takeIf { it.isNotBlank() }
    )
    // The watched mark follows straight away (the match is what the mark looks up).
    if (!homeMatched.containsKey(uid)) homeMatched[uid] = meta
    return meta to t.addonBaseUrl
}

// ------------------------------------------------------------ trailers (On Demand's own)
fun OnDemandViewModel.requestTrailer(cardId: String) {
    if (trailerUrls.containsKey(cardId) || cardId in trailerMisses) return
    trailerJob?.cancel()
    trailerJob = viewModelScope.launch {
        kotlinx.coroutines.delay(180) // wait for the highlight to settle
        val uid = VodHomeIds.uidOf(cardId) ?: return@launch
        val hit = homeHits[uid] ?: return@launch
        val real = homeMatched[uid] ?: hit.meta
        val year = YEAR.find(real.releaseInfo.orEmpty())?.value
        val source = runCatching {
            val tmdbId = runCatching { tmdb.ensureTmdbId(real.id, hit.type) }.getOrNull()
            trailerService.getTrailerPlaybackSource(title = real.name, year = year, tmdbId = tmdbId, type = hit.type)
                ?: real.trailerYtIds.firstOrNull()?.let { yt ->
                    trailerService.getTrailerPlaybackSourceFromYouTubeUrl("https://www.youtube.com/watch?v=$yt", real.name, year)
                }
        }.rethrowCancel().getOrNull()
        if (source?.videoUrl.isNullOrBlank()) { trailerMisses += cardId; return@launch }
        trailerUrls[cardId] = source!!.videoUrl
        source.audioUrl?.takeIf { it.isNotBlank() }?.let { trailerAudioUrls[cardId] = it }
    }
}
/** Leaving the page: no trailer lookups carry on in the background. */
fun OnDemandViewModel.stopTrailers() { trailerJob?.cancel() }
/**
 * The provider titles played from On Demand (saved under their "nuviovod:" ids) that you
 * started and haven't finished, last watched first: one card per movie or series, the series
 * on the episode you watched last. Hidden groups and playlists (and locked ones) stay out.
 */
internal suspend fun OnDemandViewModel.continueWatching(user: com.nuvio.tv.livetv.model.LiveUserState, limit: Int): List<VodItem> {
    val settings = prefs.settings.first()
    val all = runCatching { watchProgressRepository.allProgress.first() }.getOrDefault(emptyList())
    val latest = all.asSequence()
        .filter { VodHomeIds.uidOf(it.contentId) != null }
        .filter { p -> p.duration <= 0L || p.position < p.duration * 0.92 }
        .filter { p -> p.position > 0L || (p.progressPercent ?: 0f) > 0f }
        .sortedByDescending { it.lastWatched }
        .distinctBy { it.contentId }
        .toList()
    continueAt.clear()
    val out = ArrayList<VodItem>()
    for (p in latest) {
        if (out.size >= limit) break
        val uid = VodHomeIds.uidOf(p.contentId) ?: continue
        val item = repository.itemByUid(uid) ?: continue
        val cat = "${item.kind.key}:${item.playlistId}:${item.categoryId}"
        if (user.hidesVodCategory(cat)) continue
        val catName = runCatching { repository.categories(item.kind).firstOrNull { it.uid == cat }?.name }.getOrNull().orEmpty()
        if (ParentalControls.isLocked("vod:$cat", catName, settings, user.lockedGroups)) continue
        // Adult titles never show here (and their saved place is taken out).
        if (repository.isAdult(item)) continue
        continueAt[item.uid] = p
        out += item
    }
    return out
}
/** Titles taken off Home stay off its On Demand rows; Continue Watching On Demand keeps its own list. */
internal fun OnDemandViewModel.withoutRemovedFromHome(items: List<VodItem>, user: com.nuvio.tv.livetv.model.LiveUserState, spec: HomeScreenRowSpec): List<VodItem> =
    if (spec.source == com.nuvio.tv.livetv.home.HomeLiveRow.VOD_CONTINUE || user.vodHiddenHome.isEmpty()) items
    else items.filterNot { it.uid in user.vodHiddenHome }
/**
 * Home's remove on an On Demand card. On a Continue Watching card its saved place is cleared, so
 * it leaves Continue Watching (the row reads again by itself); on any other card the title stops
 * showing on Home's On Demand rows (it stays in On Demand).
 */
fun OnDemandViewModel.removeFromHome(metaId: String) {
    val uid = VodHomeIds.uidOf(metaId) ?: return
    viewModelScope.launch {
        if (VodHomeIds.isContinue(metaId)) {
            val contentId = continueAt[uid]?.contentId ?: VodHomeIds.metaId(uid)
            runCatching { watchProgressRepository.removeProgress(contentId) }
        } else {
            prefs.hideVodOnHome(uid)
            for (spec in homeRowSpecs) {
                if (spec.source == com.nuvio.tv.livetv.home.HomeLiveRow.VOD_CONTINUE) continue
                val key = homeRowKey(spec.rowId)
                val have = homeItems[key] ?: continue
                if (have.none { it.uid == uid }) continue
                setHomeItems(key, have.filterNot { it.uid == uid })
            }
            publishHomeScreenRows()
        }
    }
}
/** A Continue Watching On Demand card: the title and where it was left (null for any other card). */
fun OnDemandViewModel.continueTarget(metaId: String): Pair<VodItem, com.nuvio.tv.domain.model.WatchProgress>? {
    if (!VodHomeIds.isContinue(metaId)) return null
    val item = homeItem(metaId) ?: return null
    val at = continueAt[item.uid] ?: return null
    return item to at
}
/** Manage VOD Groups → Reset to Default: every group shown, provider order and names. */
fun OnDemandViewModel.resetGroups(tidyToo: Boolean = false) {
    viewModelScope.launch {
        // With Tidy View on: every part back on, nothing hidden there either.
        if (tidyToo) {
            tidyHidden = emptySet()
            prefs.setVodTidyHidden(emptySet())
        }
        prefs.saveVodGroups(hidden = emptySet(), order = emptyList(), names = emptyMap())
        prefs.setVodSorts(emptyMap())
        loadHome()
    }
}
internal fun OnDemandViewModel.loadItems(reset: Boolean) {
    loadJob?.cancel()
    val state = _ui.value
    val offset = if (reset) 0 else state.items.size
    _ui.value = state.copy(loading = true, items = if (reset) emptyList() else state.items, endReached = if (reset) false else state.endReached)
    loadJob = viewModelScope.launch {
        val section = state.sections.firstOrNull { it.key == state.selectedKey } ?: OnDemandSection.All
        val merge = settings.value.vodMergeDuplicates
        val page = when {
            state.query.isNotBlank() -> repository.search(state.kind, state.query, excluded(), state.sort, merge = merge)
            section is OnDemandSection.Category -> repository.items(state.kind, section.category, emptySet(), false, PAGE, offset, state.sort, merge = merge)
            section is OnDemandSection.Genre -> repository.items(state.kind, null, excluded(), false, PAGE, offset, state.sort, genre = section.name, merge = merge)
            else -> repository.items(state.kind, null, excluded(), section == OnDemandSection.Recent, PAGE, offset, state.sort, merge = merge)
        }
        val cur = _ui.value
        _ui.value = cur.copy(
            items = if (reset) page else cur.items + page,
            loading = false,
            endReached = state.query.isNotBlank() || page.size < PAGE || (section == OnDemandSection.Recent && offset + page.size >= 200)
        )
    }
}
