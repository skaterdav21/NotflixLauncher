package com.nuvio.tv.livetv.ondemand

import com.nuvio.tv.livetv.ondemand.OnDemandViewModel.Companion.lastSort
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.livetv.parental.ParentalControls
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import com.nuvio.tv.livetv.data.setGroupLocked
import com.nuvio.tv.livetv.data.updateVodHiddenCategories
import com.nuvio.tv.livetv.ondemand.OnDemandViewModel.Companion.WEEK_MS

fun OnDemandViewModel.selectKind(kind: VodKind) {
    if (kind == _ui.value.kind) return
    _ui.value = _ui.value.copy(kind = kind, selectedKey = OnDemandSection.All.key, query = "")
    reload()
}
fun OnDemandViewModel.select(section: OnDemandSection) {
    _ui.value = _ui.value.copy(selectedKey = section.key, query = "")
    loadItems(reset = true)
}
/**
 * Nuvio's search (the On Demand row): your provider's movies and series whose names match,
 * movies first. Hidden and locked groups are left out, as everywhere else.
 */
suspend fun OnDemandViewModel.searchEverywhere(text: String, limit: Int = 40): List<VodItem> {
    val q = text.trim()
    if (q.length < 2) return emptyList()
    val user = prefs.userState.first()
    val s = prefs.settings.first()
    val all = repository.categories(VodKind.MOVIE) + repository.categories(VodKind.SERIES)
    val hidden = user.vodHiddenCategories + all.filter { c ->
        c.playlistId in user.hiddenPlaylists ||
        ParentalControls.isLocked("vod:${c.uid}", c.name, s, user.lockedGroups)
    }.map { it.uid }
    val merge = s.vodMergeDuplicates
    // Fair between logins: one from each in turn, so the login imported first can't fill
    // every place when two catalogs have similar titles.
    // Movies and series at the same time.
    val (moviesRaw, seriesRaw) = kotlinx.coroutines.coroutineScope {
        val m = async { repository.search(VodKind.MOVIE, q, hidden, merge = merge) }
        val sr = async { repository.search(VodKind.SERIES, q, hidden, merge = merge) }
        m.await() to sr.await()
    }
    val movies = interleaveByPlaylist(moviesRaw)
    val series = interleaveByPlaylist(seriesRaw)
    // Some of each, so a long list of movies doesn't hide the series.
    val half = limit / 2
    val m = movies.take(maxOf(half, limit - series.size))
    val sr = series.take(limit - m.size)
    return m + sr
}
fun OnDemandViewModel.search(text: String) {
    _ui.value = _ui.value.copy(query = text.trim())
    loadItems(reset = true)
}
fun OnDemandViewModel.loadMore() {
    val s = _ui.value
    if (s.loading || s.endReached || s.query.isNotBlank()) return
    loadItems(reset = false)
}
fun OnDemandViewModel.refreshNow() = repository.refreshNow()
/** New genres arrived: update the genre list (and counts) without reloading the posters. */
internal fun OnDemandViewModel.refreshGenres() {
    viewModelScope.launch {
        val genres = repository.genres(_ui.value.kind)
        val cur = _ui.value
        if (!cur.byGenre) {
            _ui.value = cur.copy(hasGenres = genres.isNotEmpty())
            return@launch
        }
        val head = cur.sections.filter { it !is OnDemandSection.Genre }
        _ui.value = cur.copy(
            hasGenres = genres.isNotEmpty(),
            sections = head + genres.map { (g, n) -> OnDemandSection.Genre(g, n) }
        )
    }
}
fun OnDemandViewModel.toggleGenres() {
    _ui.value = _ui.value.copy(byGenre = !_ui.value.byGenre, selectedKey = OnDemandSection.All.key)
    reload()
}
fun OnDemandViewModel.setSort(sort: VodSort) {
    if (sort == _ui.value.sort) return
    lastSort = sort
    _ui.value = _ui.value.copy(sort = sort)
    loadItems(reset = true)
}

// ------------------------------------------------------------------ locks and hiding
/** Categories that need the PIN right now. */
fun OnDemandViewModel.isLocked(section: OnDemandSection): Boolean {
    val c = (section as? OnDemandSection.Category)?.category ?: return false
    return ParentalControls.isLocked("vod:${c.uid}", c.name, settings.value, user.value.lockedGroups)
}
fun OnDemandViewModel.unlock(section: OnDemandSection, pin: String): Boolean {
    val c = (section as? OnDemandSection.Category)?.category ?: return true
    return ParentalControls.unlock("vod:${c.uid}", pin, settings.value)
}
fun OnDemandViewModel.setLocked(section: OnDemandSection, locked: Boolean) {
    val c = (section as? OnDemandSection.Category)?.category ?: return
    viewModelScope.launch { prefs.setGroupLocked("vod:${c.uid}", locked) }
}
/** Every category of this kind, hidden ones included (Manage visibility). */
suspend fun OnDemandViewModel.allCategories(): List<OnDemandSection.Category> {
    val names = playlistNames.value
    val multi = repository.categories(_ui.value.kind).map { it.playlistId }.distinct().size > 1
    return repository.categories(_ui.value.kind).map { OnDemandSection.Category(it, if (multi) names[it.playlistId] else null) }
}
fun OnDemandViewModel.saveVisibility(all: List<OnDemandSection.Category>, hidden: Set<String>) {
    val ids = all.map { it.key }.toSet()
    viewModelScope.launch { prefs.updateVodHiddenCategories(show = ids - hidden, hide = hidden intersect ids) }
}

// ------------------------------------------------------------------ opening and posters
/** Your own addon's poster when it has the title; otherwise the provider's. */
suspend fun OnDemandViewModel.posterFor(item: VodItem): String? {
    posters[item.uid]?.let { return withProvider(item, it) }
    // "Use posters from my addons" off: the provider's image, no lookups at all.
    if (!settings.value.onDemandAddonPosters) return item.icon
    // Picked with Fix match (maybe on another TV): that title's poster.
    matchFixes.fixes.value[com.nuvio.tv.livetv.data.TitleMatchFixes.vodKey(item.uid)]?.let { p ->
        (p.meta.rawPosterUrl ?: p.meta.poster)?.let { posters[item.uid] = it; return withProvider(item, it, p.meta) }
    }
    // Remembered from an earlier visit (kept between app starts).
    repository.cachedPoster(item)?.let { (cached, checked) ->
        val fresh = System.currentTimeMillis() - checked < WEEK_MS
        if (cached.isNotBlank()) { posters[item.uid] = cached; return withProvider(item, cached) }
        if (fresh) return item.icon
    }
    // The provider's TMDB id, when it sends one, says exactly which title it is: same-named
    // films, remakes and titles in another language no longer get another title's poster.
    // One lookup per title, remembered with the poster. (Not with "Fix poster": then the
    // name you typed decides.)
    val fixed = repository.posterFix(item) != null || pinned(item) != null
    val imdb = if (fixed) null else kotlinx.coroutines.withTimeoutOrNull(4_000) { imdbFor(item) }
    var hit = matchAny(item, urgent = false, imdb = imdb)
    val answered = hit != null || matchAnswered(item, imdb)
    var byId: String? = null
    if (!fixed && (hit == null || wrongTitle(hit, imdb))) {
        val t = tmdbMatch(item)
        if (t != null) { hit = t; byId = t.meta.poster; noteMatch(item, t, detailed = true) }
    } else if (hit != null) noteMatch(item, hit, detailed = false)
    // Nothing found only because lookups were paused or your addons didn't answer: not
    // remembered as "no poster" (that kept the provider's picture for a week).
    val raw = hit?.meta?.let { it.rawPosterUrl ?: it.poster }
    if (hit != null || answered) repository.cachePoster(item, raw ?: byId, hit?.meta?.name)
    hit?.meta?.name?.let { names[item.uid] = it }
    // The same match carries the title's genres: keep them for "By genre".
    hit?.meta?.genres?.takeIf { it.isNotEmpty() }?.let { repository.fillGenres(item, it) }
    val poster = raw ?: byId ?: item.icon
    if (poster != null) posters[item.uid] = poster
    return poster?.let { withProvider(item, it, hit?.meta) }
}
/** [poster], or your poster provider's picture for the title when one is set (as on Home). */
internal fun OnDemandViewModel.withProvider(item: VodItem, poster: String, matched: com.nuvio.tv.domain.model.MetaPreview? = null): String =
    VodHomeIds.customPoster(item, matched ?: homeMatched[item.uid], posterPattern) ?: poster
/** Where [item] opens, remembering the title it opens as: that title then offers this copy. */
suspend fun OnDemandViewModel.targetFor(item: VodItem): OnDemandTarget = findTarget(item).also { t ->
    if (t is OnDemandTarget.Details) viewModelScope.launch {
        repository.rememberCopy(item, VodTitleIds.of(t.itemId, tmdb.tmdbIdFor(t.itemId, t.itemType)))
    }
}
internal suspend fun OnDemandViewModel.findTarget(item: VodItem): OnDemandTarget {
    // Adult titles never open Nuvio's details page (which would put them in Continue watching).
    if (repository.isAdult(item)) return OnDemandTarget.Provider(item)
    val type = if (item.kind == VodKind.SERIES) "series" else "movie"
    // The catalog search and the TMDB id lookup run at the same time, and neither may hold
    // the screen up for long: past a few seconds we open with whatever we have.
    val (hit, imdb) = kotlinx.coroutines.coroutineScope {
        val idJob = async { kotlinx.coroutines.withTimeoutOrNull(3_000) { imdbFor(item) } }
        val hitJob = async {
            kotlinx.coroutines.withTimeoutOrNull(4_000) { matchAny(item, urgent = true) }
        }
        hitJob.await() to idJob.await()
    }
    hit?.meta?.genres?.takeIf { it.isNotEmpty() }?.let { repository.fillGenres(item, it) }
    // Picked with Fix match from TMDB: opens by its IMDb id with your own addons.
    if (hit != null && hit.addonBaseUrl == VodMatchJson.TMDB_SOURCE) {
        return hit.meta.imdbId?.let { OnDemandTarget.Details(it, type, null, item.uid) } ?: OnDemandTarget.Provider(item)
    }
    return when {
        hit != null && (imdb == null || hit.meta.imdbId == imdb || hit.meta.id == imdb) ->
            OnDemandTarget.Details(hit.meta.id, hit.meta.rawType.ifBlank { hit.type }, hit.addonBaseUrl, item.uid)
        // Known by id: Nuvio opens it with your own metadata addons.
        imdb != null -> OnDemandTarget.Details(imdb, type, null, item.uid)
        hit != null -> OnDemandTarget.Details(hit.meta.id, hit.meta.rawType.ifBlank { hit.type }, hit.addonBaseUrl, item.uid)
        else -> OnDemandTarget.Provider(item)
    }
}
suspend fun OnDemandViewModel.info(item: VodItem): VodInfo? = repository.info(item)
internal fun OnDemandViewModel.reload(keepSelection: Boolean = false) {
    viewModelScope.launch {
        val kind = _ui.value.kind
        val user = prefs.userState.first()
        val names = playlistNames.value
        val all = repository.categories(kind)
        val multi = all.map { it.playlistId }.distinct().size > 1
        val picked = pickedPlaylistOf(user, all)
        val visible = all.filter { !user.hidesVodCategory(it.uid) && (picked == null || it.playlistId == picked) }
            .map { OnDemandSection.Category(it, if (multi && picked == null) names[it.playlistId] else null) }
        val genres = repository.genres(kind)
        val byGenre = _ui.value.byGenre && genres.isNotEmpty()
        val sections = listOf(OnDemandSection.All, OnDemandSection.Recent) +
            if (byGenre) genres.map { (g, n) -> OnDemandSection.Genre(g, n) } else visible
        val s = prefs.settings.first()
        excludedNow = user.vodHiddenCategories + all.filter { c ->
            c.playlistId in user.hiddenPlaylists || (picked != null && c.playlistId != picked) ||
            ParentalControls.isLocked("vod:${c.uid}", c.name, s, user.lockedGroups)
        }.map { it.uid }
        val selected = _ui.value.selectedKey.takeIf { k -> keepSelection && sections.any { it.key == k } }
            ?: OnDemandSection.All.key
        _ui.value = _ui.value.copy(
            sections = sections,
            selectedKey = selected,
            byGenre = byGenre,
            hasGenres = genres.isNotEmpty(),
            movieCount = runCatching { repository.categories(VodKind.MOVIE).sumOf { it.count } }.getOrDefault(0),
            seriesCount = runCatching { repository.categories(VodKind.SERIES).sumOf { it.count } }.getOrDefault(0)
        )
        loadItems(reset = true)
    }
}
