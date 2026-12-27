package com.nuvio.tv.livetv.ui

import com.nuvio.tv.R
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.livetv.data.LiveTvRepository
import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import com.nuvio.tv.livetv.data.programDetails
import com.nuvio.tv.livetv.data.rememberPriority
import com.nuvio.tv.livetv.data.setChannelLogo
import com.nuvio.tv.livetv.data.setChannelName
import com.nuvio.tv.livetv.ui.LiveTvViewModel.CatchupSession
import android.content.Context
import androidx.annotation.StringRes
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.livetv.data.archiveCovers
import com.nuvio.tv.livetv.model.GuideListings
import androidx.collection.MutableScatterSet
import com.nuvio.tv.livetv.data.BackgroundWork
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.buffer

/** The poster Nuvio's catalogs would show for this program, or null if there's no good match. */
suspend fun LiveTvViewModel.posterFor(
    programTitle: String,
    program: EpgProgram? = null,
    channel: LiveChannel? = null,
    /** The show on screen (fast lane); false for fetching ahead of time (slow lane). */
    urgent: Boolean = true
): String? = if (!settings.value.showPosters) null // "Show posters" off: logo only, no lookups
// Sports: the channel's logo (game titles found random films and shows).
else if (com.nuvio.tv.livetv.data.LiveTvPosterResolver.isSports(channel, program)) null
// Picked by hand with Fix match: always wins.
else if (fixedPoster(programTitle) != null) fixedPoster(programTitle)
else if (channel != null && com.nuvio.tv.livetv.data.LiveTvPosterResolver.isChannelFiller(channel, program)) {
    // A 24/7 channel whose "listing" is just the channel ("24/7 South Park" all day, or no
    // guide at all): the show's poster, by the channel's name.
    channelPoster(channel, program, urgent)
} else {
    // Details (year, cast, description) sharpen the match; fetch them if not loaded yet.
    val full = if (program != null && channel != null) details(channel.key, program) else program
    posterResolver.posterFor(
        programTitle,
        com.nuvio.tv.livetv.data.LiveTvPosterResolver.typeHint(full, channel),
        com.nuvio.tv.livetv.data.LiveTvPosterResolver.Clues(
            year = full?.year,
            people = full?.people.orEmpty(),
            description = full?.description
        ),
        urgent = urgent
    ) ?: channel?.let { channelPoster(it, urgent = urgent) } // 24/7 channel, episode not found: the show's poster
}

/**
 * The poster for a recording playing here, found the way Recordings finds it: from the
 * recording's own title, description and episode (not as a channel with no guide), and
 * none for sports (the channel's logo, as in Recordings).
 */
suspend fun LiveTvViewModel.recordingPosterFor(session: CatchupSession): String? {
    session.recordingPoster?.let { return it }
    if (!settings.value.showPosters) return null
    val program = session.program
    if (com.nuvio.tv.livetv.data.LiveTvPosterResolver.isSportsRecording(session.channel.name, program.title)) return null
    return posterResolver.posterFor(
        program.title,
        com.nuvio.tv.livetv.data.LiveTvPosterResolver.typeHint(program, null),
        com.nuvio.tv.livetv.data.LiveTvPosterResolver.Clues(description = program.description),
        urgent = true
    )
}

// ------------------------------------------------------------ show details on demand
/**
 * A show with its full details (description, cast, category, year). The guide keeps only
 * the short form of every listing in memory (much faster to load); the details of the show
 * you're looking at are fetched here, once, and remembered.
 */
suspend fun LiveTvViewModel.details(channelKey: String, program: EpgProgram): EpgProgram {
    if (!repository.lightPrograms || program.description != null || program.people.isNotEmpty()) return program
    val version = GuideDetailsVersion(guideGeneration.value, settings.value.epgOffsetMinutes)
    return detailCache.get(channelKey, program, version)
}

// ------------------------------------------------------------ 24/7 channels
/**
 * For 24/7 channels (one show, or one star's films, all day, usually with no guide): what
 * the channel plays, from your addons, by the channel's name. "24/7 Seinfeld" -> Seinfeld's
 * description. Only for channels marked 24/7 (in the name or group), never for others.
 * If the channel's name finds nothing, the name of its one long listing is tried
 * ("24/7 South Park" as the show's title), then the playlist's original channel name.
 */
suspend fun LiveTvViewModel.channelAbout(channel: LiveChannel, programTitle: String? = null, urgent: Boolean = true): com.nuvio.tv.domain.model.MetaPreview? {
    if (!com.nuvio.tv.livetv.data.LiveTvPosterResolver.is247(channel)) return null
    val names = showNames247(channel, programTitle)
    // TMDB first: it knows shows, film series, actors and films by name.
    matcher247.match(channel, names)?.let { match ->
        val meta = match.toMeta()
        // A person match's overview is built from a template ("Films directed by ….
        // Known for …"): say it in the user's language when the pieces are known
        // (older saved matches only carry the English wording, and keep it).
        return if (match.kind == "person" && match.knownFor.isNotEmpty()) {
            meta.copy(description = string(
                if (match.directing) R.string.iptv_247_person_directed else R.string.iptv_247_person_with,
                match.title, match.knownFor.joinToString(", ")
            ))
        } else meta
    }
    for (name in names) posterResolver.aboutTitle(name, urgent)?.let { return it }
    return null
}
/** The names a 24/7 channel's show can be found by, best first ("24/7: Seinfeld" -> "Seinfeld"). */
internal fun LiveTvViewModel.showNames247(channel: LiveChannel, programTitle: String?): List<String> =
    listOfNotNull(channel.name, programTitle?.takeIf { !LiveTvRepository.isPlaceholderTitle(it) }, channel.tvgName)
        .map { com.nuvio.tv.livetv.data.LiveTvPosterResolver.showNameOf(it) }
        // "Netflix Drama", "Horror Movies": only a genre, so no show or film to look up.
        .filter { it.length >= 2 && !com.nuvio.tv.livetv.data.LiveTvPosterResolver.isGenericName(it) }
        .distinctBy { LiveTvRepository.normalize(it) }
/**
 * A 24/7 channel's show poster, or null for other channels. The cleaned-up channel name goes
 * through the same poster lookup as every other show in the guide (saved on the TV once
 * found, the same limits on how much runs at once); the other names are only tried if that
 * finds nothing.
 */
suspend fun LiveTvViewModel.channelPoster(channel: LiveChannel, program: EpgProgram? = null, urgent: Boolean = true): String? {
    if (!settings.value.showPosters) return null
    if (com.nuvio.tv.livetv.data.LiveTvPosterResolver.isSports(channel, program)) return null
    if (!com.nuvio.tv.livetv.data.LiveTvPosterResolver.is247(channel)) return null
    // TMDB first (a show, a film series' collection cover, an actor's photo or a film);
    // your addons' catalogs if TMDB has nothing by that name.
    matcher247.match(channel, showNames247(channel, program?.title))?.let { return it.poster }
    val hint = com.nuvio.tv.livetv.data.LiveTvPosterResolver.TypeHint(
        com.nuvio.tv.livetv.data.LiveTvPosterResolver.Kind.SERIES,
        strong = false,
        weight = com.nuvio.tv.livetv.data.LiveTvPosterResolver.SHOW_247_WEIGHT
    )
    for (name in showNames247(channel, program?.title)) {
        posterResolver.posterFor(name, hint, com.nuvio.tv.livetv.data.LiveTvPosterResolver.Clues(), urgent)?.let { return it }
    }
    return null
}
/**
 * Find & stream in Nuvio: the movie or series this show clearly is in your addons' catalogs
 * ([onTitle]: its page opens, on the episode when the guide gives it), else Nuvio's search
 * for it ([onSearch], as before). Games and other sports events always go to search.
 */
fun LiveTvViewModel.findInNuvio(program: EpgProgram, channel: LiveChannel?, onTitle: (NuvioTitle) -> Unit, onSearch: (String) -> Unit) {
    val searchTitle = com.nuvio.tv.livetv.data.LiveTvPosterResolver.searchTitleFor(program, channel)
    if (LiveTvRepository.isPlaceholderTitle(program.title) ||
        com.nuvio.tv.livetv.data.LiveTvPosterResolver.isSports(channel, program)) { onSearch(searchTitle); return }
    viewModelScope.launch {
        // Picked by hand with Fix match: that title, by its IMDb id with your own addons.
        fixFor(program.title)?.let { fix ->
            val type = fix.meta.rawType.ifBlank { fix.type }
            val series = !type.equals("movie", ignoreCase = true)
            val id = if (fix.addonBaseUrl == com.nuvio.tv.livetv.ondemand.VodMatchJson.TMDB_SOURCE) fix.meta.imdbId else fix.meta.id
            if (id.isNullOrBlank()) { onSearch(fix.meta.name); return@launch }
            val ep = if (series) guideSeasonEpisode(program.episode, program.title) else null
            onTitle(NuvioTitle(id, type, fix.addonBaseUrl.takeIf { it != com.nuvio.tv.livetv.ondemand.VodMatchJson.TMDB_SOURCE }, ep?.first, ep?.second))
            return@launch
        }
        val hint = com.nuvio.tv.livetv.data.LiveTvPosterResolver.typeHint(program, channel)
        com.nuvio.tv.livetv.record.LiveTvNotice.show(repository.text(R.string.iptv_live_notice_finding_in_nuvio, titleMarks(program.title).title))
        val looking = com.nuvio.tv.livetv.record.LiveTvNotice.current.value
        val hit = try {
            withTimeoutOrNull(6_000) {
                // The guide's year, cast and description pick between same-named titles, the
                // same way the poster is picked (it used to search by the name alone).
                val full = if (channel != null) runCatching { details(channel.key, program) }.getOrDefault(program) else program
                val clues = com.nuvio.tv.livetv.data.LiveTvPosterResolver.Clues(
                    year = full.year, people = full.people, description = full.description
                )
                runCatching { posterResolver.titleFor(program.title, hint, clues, urgent = true) }
                    .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
            }
        } finally {
            looking?.let { com.nuvio.tv.livetv.record.LiveTvNotice.clear(it) }
        }
        if (hit == null || hit.meta.id.isBlank()) { onSearch(searchTitle); return@launch }
        val type = hit.meta.rawType.ifBlank { hit.type }
        val series = !type.equals("movie", ignoreCase = true)
        val ep = if (series) guideSeasonEpisode(program.episode, program.title) else null
        onTitle(NuvioTitle(hit.meta.id, type, hit.addonBaseUrl, ep?.first, ep?.second))
    }
}
/** Remembers which channels to fill in first next time (the group on screen, favorites). */
fun LiveTvViewModel.rememberPriority(keys: List<String>) = repository.rememberPriority(keys)

// ------------------------------------------------------------ channel management
fun LiveTvViewModel.renameChannel(channel: LiveChannel, name: String?) = viewModelScope.launch {
    val original = repository.channels.value.firstOrNull { it.key == ChannelPlacement.baseKeyOf(channel.key) }?.name
    prefs.setChannelName(channel.key, name?.takeIf { it.isNotBlank() && it != original })
}
/** "Change Logo": the logo picked for [channel] (null: back to its own). */
fun LiveTvViewModel.setChannelLogo(channel: LiveChannel, url: String?) = viewModelScope.launch {
    prefs.setChannelLogo(channel.key, url)
}
/** Whether [channel] has a logo picked with "Change Logo" (its own spot's, or the original's it falls back to). */
fun LiveTvViewModel.hasPickedLogo(channel: LiveChannel): Boolean =
    channel.key in userState.value.channelLogos || ChannelPlacement.baseKeyOf(channel.key) in userState.value.channelLogos
/**
 * Logos for [channel], closest first: the same channel in your other playlists, your guides,
 * then the two logo libraries (their lists are fetched here, the first time, and kept a
 * week). [query]: what was typed in Search, instead of the channel's own name.
 */
suspend fun LiveTvViewModel.logoChoices(
    context: android.content.Context,
    channel: LiveChannel,
    query: String,
    withLibrary: Boolean
): List<com.nuvio.tv.livetv.data.LogoChoice> = kotlinx.coroutines.withContext(Dispatchers.Default) {
    // Names without tags ("US: ESPN ᴿᴬᵂ" is ESPN), so they match the libraries' names.
    val clean: (String) -> String = { com.nuvio.tv.livetv.data.ChannelNameCleaner.clean(it) }
    val norm: (String) -> String = { com.nuvio.tv.livetv.data.LiveTvRepository.normalize(clean(it)) }
    val off = settings.value.logoSourcesOff.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    val original = repository.channels.value.firstOrNull { it.key == channel.key }?.name
    val targets = listOfNotNull(
        norm(channel.name),
        com.nuvio.tv.livetv.data.LiveTvRepository.normalize(channel.name),
        channel.tvgName?.let { norm(it) },
        channel.tvgId?.let { com.nuvio.tv.livetv.data.LiveTvRepository.idName(it) },
        original?.let { norm(it) }
    ).filter { it.length >= 2 }.distinct()
    val words = clean(query).lowercase().split(Regex("\\s+")).map { w -> w.filter { it.isLetterOrDigit() } }.filter { it.isNotEmpty() }
    fun score(key: String): Int {
        if (key.isEmpty()) return 0
        if (words.isNotEmpty()) return if (words.all { key.contains(it) }) 50 + (if (key in targets) 50 else 0) - (key.length / 8) else 0
        var best = 0
        for (t in targets) {
            val sc = when {
                key == t -> 100
                (key.startsWith(t) || t.startsWith(key)) && minOf(key.length, t.length) >= 3 ->
                    70 - kotlin.math.abs(key.length - t.length).coerceAtMost(30)
                t.length >= 4 && key.contains(t) -> 35
                else -> 0
            }
            if (sc > best) best = sc
        }
        return best
    }
    val out = ArrayList<com.nuvio.tv.livetv.data.LogoChoice>()
    val seen = HashSet<String>()
    fun add(url: String?, name: String, from: String, group: Int, sc: Int) {
        val u = url?.trim()
        if (u.isNullOrEmpty() || sc <= 0 || !seen.add(u)) return
        out += com.nuvio.tv.livetv.data.LogoChoice(u, name, from, group, sc)
    }
    // Your other playlists (and other copies of this channel in the same one).
    if ("playlists" !in off) repository.guideChannels.value.asSequence()
        .filter { it.key != channel.key && !it.logo.isNullOrBlank() }
        .map { it to maxOf(score(norm(it.name)), it.tvgName?.let { n -> score(norm(n)) } ?: 0) }
        .filter { it.second > 0 }
        .sortedByDescending { it.second }
        .take(40)
        .forEach { (c, sc) -> add(c.logo, c.name, c.sourceName, com.nuvio.tv.livetv.data.LogoChoice.PLAYLISTS, sc) }
    // Your guides.
    if ("guides" !in off) repository.epgSources.value.forEach { src ->
        src.channels.asSequence()
            .filter { !it.icon.isNullOrBlank() }
            .map { e -> e to maxOf(score(com.nuvio.tv.livetv.data.LiveTvRepository.idName(e.id)), e.names.maxOfOrNull { score(norm(it)) } ?: 0) }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .take(25)
            .forEach { (e, sc) -> add(e.icon, e.displayName, src.name, com.nuvio.tv.livetv.data.LogoChoice.GUIDES, sc) }
    }
    // A 24/7 channel (or a search): the show's or film's own title logos from TMDB, first.
    val is247 = com.nuvio.tv.livetv.data.LiveTvPosterResolver.is247(channel)
    if (withLibrary && "tmdb" !in off && (is247 || words.isNotEmpty())) {
        val name = clean(query).ifBlank { LiveTvSearchBridge.cleanTitle(clean(channel.name)).trim() }
        runCatching { com.nuvio.tv.livetv.data.TmdbLogos.find(name) }.getOrDefault(emptyList())
            .forEach { add(it.url, it.name, it.from, it.group, it.score) }
    }
    // The libraries.
    if (withLibrary && !("tv-logos" in off && "iptv-org" in off)) {
        com.nuvio.tv.livetv.data.LogoLibrary.entries(context, skip = off).asSequence()
            .map { it to score(it.key) }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<com.nuvio.tv.livetv.data.LogoLibrary.Entry, Int>> { it.second }.thenBy { if (it.first.from == "tv-logos") 0 else 1 })
            .take(80)
            .forEach { (e, sc) -> add(e.url, e.label, e.from, com.nuvio.tv.livetv.data.LogoChoice.LIBRARY, sc) }
    }
    // The logo libraries first (clean, consistent logos), TMDB's title logos leading for 24/7
    // channels; the logos your own playlists and guides already use always at the bottom.
    val order = if (is247) listOf(com.nuvio.tv.livetv.data.LogoChoice.TMDB, 2, 0, 1) else listOf(2, com.nuvio.tv.livetv.data.LogoChoice.TMDB, 0, 1)
    out.sortedWith(compareBy<com.nuvio.tv.livetv.data.LogoChoice>({ order.indexOf(it.group) }, { -it.score }))
}
