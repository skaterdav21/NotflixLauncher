package com.nuvio.tv.livetv.ondemand

import androidx.lifecycle.viewModelScope
import com.nuvio.tv.livetv.data.LiveTvPosterResolver
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import com.nuvio.tv.livetv.ondemand.OnDemandViewModel.Companion.AFTER_SEPARATOR

/** The title picked with Fix match for this one, if any (it always wins). */
internal suspend fun OnDemandViewModel.pinned(item: VodItem): LiveTvPosterResolver.Hit? =
    matchFixes.get(com.nuvio.tv.livetv.data.TitleMatchFixes.vodKey(item.uid))
/** The pick for this title, for the Fix match window. */
fun OnDemandViewModel.pinnedNow(item: VodItem): LiveTvPosterResolver.Hit? =
    matchFixes.fixes.value[com.nuvio.tv.livetv.data.TitleMatchFixes.vodKey(item.uid)]
/** Shows and movies for the Fix match search. */
suspend fun OnDemandViewModel.searchMatches(text: String, series: Boolean?, year: Int?) = matchFixes.search(text, series, year)
/**
 * Fix match: this title is [picked] from now on (poster, artwork, details, and what it opens);
 * null goes back to automatic. Also clears a name typed with the old "Fix poster".
 */
fun OnDemandViewModel.pickMatch(item: VodItem, picked: com.nuvio.tv.livetv.data.TitleMatchFixes.Candidate?) {
    viewModelScope.launch {
        val hit = picked?.let { runCatching { matchFixes.toHit(it) }.rethrowCancel().getOrNull() }
        if (picked != null && hit == null) return@launch
        repository.setPosterFix(item, "", null)
        matchFixes.set(com.nuvio.tv.livetv.data.TitleMatchFixes.vodKey(item.uid), hit, picked?.tmdbId)
        posters.remove(item.uid)
        names.remove(item.uid)
        homeMatched.remove(item.uid)
        homeHits.remove(item.uid)
        homeDetailed.remove(item.uid)
        forgetHomeMatch(item)
        discardHomeCard(item.uid)
        // The title's own page offers this copy from now on (or no longer does).
        repository.forgetCopy(item)
        if (hit != null) repository.rememberCopy(item, VodTitleIds.of(hit.meta.id, picked?.tmdbId?.toString()))
        if (hit != null) useMatch(item, hit, detailed = true)
        else {
            enrichOne(item, urgent = true)
            if (!homeMatched.containsKey(item.uid)) posterFor(item)
        }
        updateHomeRows()
    }
}
/** The provider's TMDB id as an IMDb id (what Nuvio and its addons use), if it has one. */
internal suspend fun OnDemandViewModel.imdbFor(item: VodItem): String? {
    imdbIds[item.uid]?.let { return it.ifBlank { null } }
    val id = item.tmdbId?.toIntOrNull()?.let { t ->
        runCatching { tmdb.tmdbToImdb(t, if (item.kind == VodKind.SERIES) "tv" else "movie") }.getOrNull()
    }
    imdbIds[item.uid] = id.orEmpty()
    return id
}
internal fun OnDemandViewModel.matchTitle(item: VodItem) = OnDemandDatabase.displayTitle(item.name)
/**
 * Titles to try in your addons: the cleaned title, then the part after a " - " or ": " when
 * there is one ("007 - A View to a Kill" -> "A View to a Kill", "Marvel - Iron Man" ->
 * "Iron Man"), for series-style names the provider puts in front.
 */
internal fun OnDemandViewModel.matchTitles(item: VodItem): List<String> {
    val clean = matchTitle(item)
    val after = AFTER_SEPARATOR.find(clean)?.groupValues?.get(1)?.trim()
    // Without the audio language, and a series listed by season ("Loki S02", "Dark Season 1") by the show's own name.
    val plain = VodTitleKeys.plainName(clean, item.kind).takeIf { it.length >= 2 }
    // "Game of Thrones - Juego de Tronos": the first part too, only when the year can tell it's right.
    val before = VodTitleKeys.parts(plain ?: clean).takeIf { it.size > 1 && item.year != null }?.first()
    // A year at the end with just a space ("Troll 2 2025"): the name without it, after the full one.
    val noYear = OnDemandDatabase.withoutTrailingYear(clean)
    // Words in parentheses are searched with (they are part of the title), then without.
    return listOfNotNull(clean, noYear, plain, VodTitleMatch.withoutParens(clean), after?.takeIf { it.length >= 2 }, before?.takeIf { it.length >= 2 }).distinct()
}
/**
 * The title in your addons. With "Fix poster", the name you typed; otherwise the cleaned
 * names. [imdb]: the provider's own id for it, when known, which picks out the right one
 * among same-named titles.
 */
internal suspend fun OnDemandViewModel.matchAny(item: VodItem, urgent: Boolean, imdb: String? = null): LiveTvPosterResolver.Hit? {
    pinned(item)?.let { return it }
    repository.posterFix(item)?.let { (title, year) ->
        return resolver.matchFor(title, item.kind == VodKind.SERIES, year, urgent = urgent)
    }
    for (t in matchTitles(item)) {
        resolver.matchFor(t, item.kind == VodKind.SERIES, item.year, imdbId = imdb, urgent = urgent)?.let { return it }
    }
    return null
}
/**
 * Whether a failed [matchAny] was a real answer (none of your catalogs has it) rather than
 * lookups being paused or your addons not answering; then the title is tried again later.
 */
internal suspend fun OnDemandViewModel.matchAnswered(item: VodItem, imdb: String?): Boolean {
    if (pinned(item) != null) return true
    repository.posterFix(item)?.let { (title, year) -> return resolver.answered(title, item.kind == VodKind.SERIES, year) }
    return matchTitles(item).all { resolver.answered(it, item.kind == VodKind.SERIES, item.year, imdb) }
}
/**
 * The title as TMDB knows it, as a card's match (poster, backdrop, description, rating, and a
 * "tmdb:" id for trailers), for titles none of your addons has. One request, saved.
 */
internal suspend fun OnDemandViewModel.tmdbMatch(item: VodItem): LiveTvPosterResolver.Hit? {
    val f = runCatching { repository.tmdbFacts(item) }.rethrowCancel().getOrNull() ?: return null
    val id = f.tmdbId ?: return null
    if (f.poster == null && f.backdrop == null) return null
    val series = item.kind == VodKind.SERIES
    val meta = com.nuvio.tv.domain.model.MetaPreview(
        id = "tmdb:$id",
        type = if (series) com.nuvio.tv.domain.model.ContentType.SERIES else com.nuvio.tv.domain.model.ContentType.MOVIE,
        rawType = if (series) "series" else "movie",
        name = f.title?.takeIf { it.isNotBlank() } ?: OnDemandDatabase.displayTitle(item.name),
        poster = f.poster,
        posterShape = com.nuvio.tv.domain.model.PosterShape.POSTER,
        background = f.backdrop,
        logo = null,
        description = f.overview,
        releaseInfo = (f.year ?: item.year)?.toString(),
        imdbRating = f.rating?.toFloat(),
        genres = item.genre?.split(',')?.map { it.trim() }?.filter { it.isNotBlank() }.orEmpty()
    )
    return LiveTvPosterResolver.Hit(meta, VodMatchJson.TMDB_SOURCE, if (series) "series" else "movie")
}
/** True when the provider's id says the match is another title (a same-named film, a remake). */
internal fun OnDemandViewModel.wrongTitle(hit: LiveTvPosterResolver.Hit, imdb: String?): Boolean =
    imdb != null && hit.meta.imdbId != imdb && hit.meta.id != imdb
/** "Fix poster": look this title up by [title] (and [year]) from now on; a blank title goes back to automatic. */
fun OnDemandViewModel.fixPoster(item: VodItem, title: String, year: Int?) {
    viewModelScope.launch {
        repository.setPosterFix(item, title, year)
        posters.remove(item.uid)
        names.remove(item.uid)
        homeMatched.remove(item.uid)
        homeHits.remove(item.uid)
        homeDetailed.remove(item.uid)
        forgetHomeMatch(item)
        enrichOne(item, urgent = true)
        if (!homeMatched.containsKey(item.uid)) posterFor(item)
        // The home row reuses unchanged cards: mark this one changed so the fix shows.
        discardHomeCard(item.uid)
        updateHomeRows()
    }
}
/** The name and year set with "Fix poster" for this title, if any. */
suspend fun OnDemandViewModel.posterFixFor(item: VodItem): Pair<String, Int?>? = repository.posterFix(item)
/** The proper name from your addons once matched ("A View to a Kill"), else the cleaned title. */
suspend fun OnDemandViewModel.nameFor(item: VodItem): String =
    names[item.uid] ?: repository.cachedTitle(item)?.also { names[item.uid] = it } ?: OnDemandDatabase.displayTitle(item.name)
/** Every version of a title (qualities, categories, providers), best quality first. */
suspend fun OnDemandViewModel.versions(item: VodItem) = repository.versions(item)
