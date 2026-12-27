package com.nuvio.tv.livetv.ondemand

import android.util.Log
import com.nuvio.tv.core.tmdb.TmdbService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

private const val TAG = "OnDemand"

/** The ids a title in Nuvio is remembered by (see [saveLink]). */
internal object VodTitleIds {
    private val BASE = Regex("""^(?:tt\d+|[a-z]+:\d+)(?=[:/]|$)""", RegexOption.IGNORE_CASE)

    /** The provider copy a "nuviovod:" id names (its episode ending taken off), or null for any other id. */
    fun copyUid(videoId: String, season: Int?, episode: Int?): String? =
        VodHomeIds.uidOf(if (season != null && episode != null) videoId.removeSuffix(":$season:$episode") else videoId)

    /** [id] without its season and episode, and the title's TMDB id when known. */
    fun of(id: String, tmdbId: String?): Set<String> = buildSet {
        if (id.isNotBlank() && VodHomeIds.uidOf(id) == null) add(BASE.find(id)?.value?.lowercase() ?: id)
        if (!tmdbId.isNullOrBlank()) add("tmdb:$tmdbId")
    }
}

/** The TMDB id behind any of Nuvio's ids (tt, tmdb, tvdb…); null for a provider's own title, or when unknown. */
internal suspend fun TmdbService.tmdbIdFor(videoId: String, type: String): String? {
    if (videoId.isBlank() || VodHomeIds.uidOf(videoId) != null) return null
    return runCatching { ensureTmdbId(videoId, type) }.rethrowCancel().getOrNull()
        ?.takeIf { id -> id.isNotEmpty() && id.all(Char::isDigit) }
}

/** What [findCopies] found: [direct] are the uids named by the id itself or remembered for it. */
internal data class FoundCopies(val items: List<VodItem>, val direct: Set<String>)

/**
 * The provider copies of a title you may see: the one its id names, the remembered ones, then by
 * TMDB id and name. Its other names (and its year, when not given) are asked from TMDB only when
 * nothing was found or a name alone can't tell a remake apart. Says in the log why there are none.
 */
internal suspend fun OnDemandRepository.findCopies(
    kind: VodKind, videoId: String?, tmdbId: String?, title: String, year: Int?, season: Int?, episode: Int?
): FoundCopies {
    val user = prefs.userState.first()
    val settings = prefs.settings.first()
    val own = videoId?.let { VodTitleIds.copyUid(it, season, episode) }?.let { itemByUid(it) }?.takeIf { it.kind == kind }
    val linked = runCatching { db.linkedCopies(kind, VodTitleIds.of(videoId.orEmpty(), tmdbId)).map { it.item } }
        .onFailure { Log.w(TAG, "Remembered copies couldn't be read: ${it.javaClass.simpleName}") }.getOrDefault(emptyList())
    // Picked by hand with Fix Match: certain, whatever the names say.
    val picked = runCatching { pickedCopies(kind, VodTitleIds.of(videoId.orEmpty(), tmdbId)) }.rethrowCancel()
        .onFailure { Log.w(TAG, "Fix Match picks couldn't be read: ${it.javaClass.simpleName}") }.getOrDefault(emptyList())
    val direct = listOfNotNull(own) + picked + linked
    val directUids = direct.mapTo(HashSet()) { it.uid }
    var hidden = false

    fun visible(copies: List<VodItem>): List<VodItem> {
        val all = copies.distinctBy { it.uid }.filter { VodTitleKeys.hasSeason(it, season) }
        val shown = OnDemandVisibility.allowed(all, null, user.vodHiddenCategories, user.hiddenPlaylists) { isCategoryLocked(it, settings, user.lockedGroups) }
        if (shown.size < all.size) hidden = true
        return shown
    }

    fun offer(wanted: WantedTitle): List<VodItem> {
        val fits = runCatching { db.couldBe(wanted).groupBy { wanted.fit(it) } }
            .onFailure { Log.w(TAG, "The catalog couldn't be searched: ${it.javaClass.simpleName}") }.getOrDefault(emptyMap())
        return visible(direct + fits[WantedTitle.Fit.WHOLE].orEmpty())
            .ifEmpty { visible(fits[WantedTitle.Fit.PART].orEmpty()) }
    }

    runCatching { db.ensurePrefixes() }
    var wanted = WantedTitle(
        kind, tmdbId ?: own?.tmdbId?.takeIf { it.isNotBlank() }, listOf(title).filter { it.isNotBlank() }, year ?: own?.year
    )
    var shown = offer(wanted)
    val id = wanted.tmdbId?.toIntOrNull()
    val unsure = wanted.year == null && shown.any { it.uid !in directUids && it.tmdbId != wanted.tmdbId }
    if (id != null && (shown.isEmpty() || unsure)) {
        languages.names(kind, id)?.let { known ->
            wanted = wanted.copy(names = (wanted.names + known.names).distinct(), year = wanted.year ?: known.year)
            shown = offer(wanted)
        }
    }
    if (shown.isEmpty()) {
        Log.i(TAG, "OnDemand left out for \"$title\": " + if (hidden) "its copies are in hidden or locked groups or playlists" else "no match in the catalog")
    }
    return FoundCopies(shown, directUids)
}

/** Remembers that [item] is the title known by [titles] (see [saveLink]). */
internal suspend fun OnDemandRepository.rememberCopy(item: VodItem, titles: Set<String>, played: Boolean = false) = withContext(Dispatchers.IO) {
    runCatching { db.saveLink(item, titles, played) }.onFailure { Log.w(TAG, "A title's copy couldn't be remembered: ${it.javaClass.simpleName}") }
    Unit
}

/** The copies remembered for the title known by [titles]. */
internal suspend fun OnDemandRepository.copiesOf(kind: VodKind, titles: Set<String>): List<VodItem> = withContext(Dispatchers.IO) {
    runCatching { db.linkedCopies(kind, titles).map { it.item } }.getOrDefault(emptyList())
}

internal suspend fun OnDemandRepository.forgetCopy(item: VodItem) = withContext(Dispatchers.IO) {
    runCatching { db.removeLink(item) }
    Unit
}

/** [uid] is what's playing for the title [contentId]; null: something that isn't from your provider. */
internal suspend fun OnDemandRepository.notePlayed(tmdb: TmdbService, contentId: String, type: String, uid: String?) = withContext(Dispatchers.IO) {
    val kind = VodKind.entries.firstOrNull { it.key.equals(type, ignoreCase = true) } ?: return@withContext
    if (uid == null) {
        // Nothing to undo (and no id look-up) for anyone who never played from On Demand.
        if (db.hasPlayedLinks()) db.clearPlayed(kind, VodTitleIds.of(contentId, tmdb.tmdbIdFor(contentId, type)))
        return@withContext
    }
    val item = itemByUid(uid)?.takeIf { it.kind == kind } ?: return@withContext
    if (!isAdult(item)) rememberCopy(item, VodTitleIds.of(contentId, tmdb.tmdbIdFor(contentId, type)), played = true)
}

/**
 * The copy Continue Watching resumes: the one the id names, or the one last played for the
 * title. Null when that was something else, or the copy is gone, hidden, locked or another season.
 */
internal suspend fun OnDemandRepository.resumeItem(tmdb: TmdbService, contentId: String, type: String, season: Int?): VodItem? = withContext(Dispatchers.IO) {
    val kind = VodKind.entries.firstOrNull { it.key.equals(type, ignoreCase = true) } ?: return@withContext null
    val uid = VodHomeIds.uidOf(contentId)
    val copies = if (uid != null) listOfNotNull(itemByUid(uid)) else {
        if (!db.hasPlayedLinks()) return@withContext null
        db.linkedCopies(kind, VodTitleIds.of(contentId, null))
            .ifEmpty { db.linkedCopies(kind, VodTitleIds.of(contentId, tmdb.tmdbIdFor(contentId, type))) }
            .filter { it.played }.map { it.item }
    }
    val user = prefs.userState.first()
    val settings = prefs.settings.first()
    val item = OnDemandVisibility.allowed(copies, null, user.vodHiddenCategories, user.hiddenPlaylists) { isCategoryLocked(it, settings, user.lockedGroups) }
        .firstOrNull { VodTitleKeys.hasSeason(it, season) }
    if (item == null && copies.isNotEmpty()) Log.i(TAG, "Continue Watching: the On Demand copy isn't resumed (hidden, locked or another season)")
    item
}
