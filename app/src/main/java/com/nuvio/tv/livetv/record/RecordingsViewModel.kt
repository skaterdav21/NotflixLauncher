@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.record

import androidx.compose.foundation.background
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.guideDescriptionText
import kotlinx.coroutines.flow.first
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.stateIn
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import com.nuvio.tv.core.tmdb.fetchEpisodeEnrichment
import com.nuvio.tv.livetv.mui.muiScreenBackground
import com.nuvio.tv.livetv.mui.muiPageFrame

/**
 * A recording's artwork: the show's backdrop, and its title logo to put over it; plus the
 * matched title's id (for Home's details look-ups) and the show's own description.
 */
data class RecordingArt(
    val backdrop: String?,
    val logo: String?,
    val titleId: String? = null,
    val about: String? = null,
    // The matched title's details, for the Modern Recordings page's details card (genres, year, length, rating, people).
    val genres: List<String> = emptyList(),
    val release: String? = null,
    val runtime: String? = null,
    val rating: String? = null,
    val director: List<String> = emptyList(),
    val cast: List<String> = emptyList(),
    /** False for artwork saved before the details were kept: looked up once more to add them. */
    val detailed: Boolean = false,
)

/** [RecordingArt] as one saved line set (backdrop, logo, id, about, then the details). */
private fun RecordingArt.saveText(): String = listOf(
    backdrop.orEmpty(), logo.orEmpty(), titleId.orEmpty(), about.orEmpty().replace('\n', '\u2028'),
    genres.joinToString("|"), release.orEmpty(), runtime.orEmpty(), rating.orEmpty(),
    director.joinToString("|"), cast.joinToString("|"), "v2",
).joinToString("\n") { it.replace('\n', ' ') }

private fun readRecordingArt(v: String): RecordingArt {
    val parts = v.split('\n')
    fun at(i: Int) = parts.getOrNull(i)?.ifBlank { null }
    fun list(i: Int) = at(i)?.split('|')?.filter { it.isNotBlank() }.orEmpty()
    return RecordingArt(
        at(0), at(1), at(2), at(3)?.replace('\u2028', '\n'),
        genres = list(4), release = at(5), runtime = at(6), rating = at(7),
        director = list(8), cast = list(9), detailed = at(10) == "v2",
    )
}

@HiltViewModel
class RecordingsViewModel @Inject constructor(
    val recorder: LiveTvRecorder,
    val scheduler: LiveTvRecordingScheduler,
    private val posterResolver: com.nuvio.tv.livetv.data.LiveTvPosterResolver,
    private val tmdbService: com.nuvio.tv.core.tmdb.TmdbService,
    private val tmdbMetadataService: com.nuvio.tv.core.tmdb.TmdbMetadataService,
    private val liveRepository: com.nuvio.tv.livetv.data.LiveTvRepository,
    private val livePrefs: com.nuvio.tv.livetv.data.LiveTvPreferences,
    private val channelStore: com.nuvio.tv.livetv.data.LiveTvChannelStore,
    private val matchFixes: com.nuvio.tv.livetv.data.TitleMatchFixes,
    private val tmdbApi: com.nuvio.tv.data.remote.api.TmdbApi
) : ViewModel() {
    val recordings = recorder.recordings
    internal val optimization = recorder.optimization
    /** How far a move between drives has got (null when nothing is moving). */
    val move = recorder.move

    // Other TVs' recordings on the network folder show up as soon as the page opens.
    init { recorder.refreshLibrary() }

    /**
     * The drives and folders recordings can be on, looked up in the background: a sleeping hard
     * drive can take several seconds to answer, and the page shouldn't wait for it to open.
     * Looked up again when recordings come or go (a drive plugged in, a move finished) or
     * Save Recordings To changes.
     */
    class Storage(
        val choices: List<RecordingStorage.Choice> = emptyList(),
        val places: List<RecordingStorage.Place> = emptyList(),
        /** Where new recordings go now (Save Recordings To). */
        val currentId: String = "",
        /** Room left there (Long.MAX_VALUE: not known yet, or a network folder that hasn't said). */
        val freeBytes: Long = Long.MAX_VALUE
    ) {
        /** The place id a recording is on ("" for this device), or null if its drive isn't plugged in. */
        fun idOf(rec: LiveTvRecording): String? = choiceOf(rec.dir)?.id
        fun choiceOf(dir: String): RecordingStorage.Choice? =
            choices.filter { dir.startsWith(it.dir.absolutePath + java.io.File.separator) }
                .maxByOrNull { it.dir.absolutePath.length }
    }
    private val _storage = MutableStateFlow(Storage())
    val storage: StateFlow<Storage> = _storage.asStateFlow()

    init {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            kotlinx.coroutines.flow.combine(
                recorder.recordings.map { list -> list.map { it.dir } }.distinctUntilChanged(),
                recorder.move.map { it == null }.distinctUntilChanged(),
                livePrefs.settings.map { it.recordingStorage }.distinctUntilChanged()
            ) { _, _, wanted -> wanted }.collectLatest { wanted ->
                runCatching {
                    val context = recorder.appContext
                    val all = RecordingStorage.choices(context)
                    val current = all.firstOrNull { it.id == wanted } ?: all.firstOrNull { it.isDevice }
                    val free = when {
                        current == null -> Long.MAX_VALUE
                        current.id == NetworkFolderStore.STORAGE_ID -> NetworkFolderStore.cachedSpace(context)?.first ?: Long.MAX_VALUE
                        else -> current.freeBytes
                    }
                    val id = current?.id.orEmpty()
                    _storage.value = Storage(all, RecordingStorage.places(context, id, all), id, free)
                }
            }
        }
    }

    /** New Recording's channel list: favorites, then channels watched recently. */
    val pickerChannels: kotlinx.coroutines.flow.StateFlow<List<com.nuvio.tv.livetv.model.LiveChannel>> =
        kotlinx.coroutines.flow.combine(liveRepository.channels, livePrefs.userState) { all, user ->
            val byKey = all.associateBy { it.key }
            (user.favorites + user.recent).distinct().mapNotNull { byKey[it] }.take(80)
        }.stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The channels as the guide shows them (the playlist's or the guide's logo, as chosen), for the logos here. */
    val displayChannels: kotlinx.coroutines.flow.StateFlow<List<com.nuvio.tv.livetv.model.LiveChannel>> = channelStore.displayChannels

    /** Playlist id -> its name, to say which playlist a recording is from (and which it uses). */
    val playlistNames: kotlinx.coroutines.flow.StateFlow<Map<String, String>> = livePrefs.playlists
        .map { list -> list.associate { it.id to it.name } }
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, emptyMap())

    /** The guide's look (background, panel darkness, highlight style), so this screen matches it. */
    val look: kotlinx.coroutines.flow.StateFlow<com.nuvio.tv.livetv.model.LiveTvSettings> = livePrefs.settings
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, com.nuvio.tv.livetv.model.LiveTvSettings())

    val use24h: kotlinx.coroutines.flow.StateFlow<Boolean> = livePrefs.settings
        .map { it.use24HourClock }
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, false)

    fun scheduleManual(channel: com.nuvio.tv.livetv.model.LiveChannel, title: String, startMs: Long, stopMs: Long, days: Set<Int> = emptySet()) {
        LiveTvNotice.show(scheduler.addManual(channel, title, startMs, stopMs, days))
    }
    val schedules = scheduler.schedules
    val series = scheduler.series
    val repeats = scheduler.repeats

    init {
        // Anything that should have started already (catch-up saves included) starts now.
        scheduler.fireOverdue()
    }

    /** "Saving from catch-up at 7:10 PM", "Not ready yet: trying again at 7:40 PM (2 of 3)". */
    fun catchupNote(s: RecordingSchedule): String {
        val at = scheduler.startsAt(s)
        val time = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(at))
        val context = recorder.appContext
        return when {
            s.attempts > 0 -> liveRepository.text(R.string.iptv_recui_catchup_retry, time, s.attempts + 1, LiveTvRecordingScheduler.MAX_TRIES + 1)
            at <= System.currentTimeMillis() -> liveRepository.text(R.string.iptv_recui_saving_catchup_now)
            else -> liveRepository.text(R.string.iptv_recui_catchup_after, time)
        }
    }

    private val _posters = MutableStateFlow<Map<String, String>>(emptyMap())
    /** Recording id -> poster, looked up by title the same way the guide does. */
    val posters: StateFlow<Map<String, String>> = _posters.asStateFlow()
    private val tried = HashSet<String>()

    /** A show set to record or recorded: its name, channel, and whether it's surely a show (an episode number, a series rule). */
    data class TitleAsk(val title: String, val channelName: String?, val series: Boolean = false, val description: String? = null)

    private fun hintFor(series: Boolean) =
        if (series) com.nuvio.tv.livetv.data.LiveTvPosterResolver.TypeHint(com.nuvio.tv.livetv.data.LiveTvPosterResolver.Kind.SERIES, strong = true) else null

    // ---- "Fix match": your pick wins; otherwise the channel's country can pick between same-named shows.
    private val countryPicks = java.util.concurrent.ConcurrentHashMap<String, Any>()
    private object NoPick

    /** The title picked with Fix match, or the one the channel's country points to; null = the automatic lookup. */
    private suspend fun pickedHit(title: String, channelName: String?, series: Boolean): com.nuvio.tv.livetv.data.LiveTvPosterResolver.Hit? {
        matchFixes.get(com.nuvio.tv.livetv.data.TitleMatchFixes.recordingKey(title))?.let { return it }
        val country = com.nuvio.tv.livetv.data.TitleMatchFixes.countryOf(channelName) ?: return null
        val key = posterKey(title) + "|" + country
        countryPicks[key]?.let { return it as? com.nuvio.tv.livetv.data.LiveTvPosterResolver.Hit }
        val clean = com.nuvio.tv.livetv.ui.LiveTvSearchBridge.cleanTitle(title).ifBlank { title.trim() }
        val c = runCatching { matchFixes.byCountry(clean, country) }.getOrNull()
        val hit = c?.let { runCatching { matchFixes.toHit(it) }.getOrNull() }
        countryPicks[key] = hit ?: NoPick
        return hit
    }

    private suspend fun posterOf(ask: TitleAsk): String? {
        if (com.nuvio.tv.livetv.data.LiveTvPosterResolver.isSportsRecording(ask.channelName, ask.title)) return null
        pickedHit(ask.title, ask.channelName, ask.series)?.meta?.let { m -> (m.rawPosterUrl ?: m.poster)?.let { return it } }
        return posterResolver.posterFor(
            ask.title, hintFor(ask.series),
            com.nuvio.tv.livetv.data.LiveTvPosterResolver.Clues(description = ask.description), urgent = false
        )
    }

    private fun askOf(r: LiveTvRecording) = TitleAsk(r.title, r.channelName, !r.episode.isNullOrBlank(), r.description)

    private var lastRecordings: List<LiveTvRecording> = emptyList()

    fun loadPosters(list: List<LiveTvRecording>) {
        val previous = lastRecordings.associateBy { it.id }
        invalidateRecordingArt(list.filter { r -> previous[r.id]?.let { it.title != r.title } == true })
        lastRecordings = list
        val todo = list.filter { tried.add(it.id) }
        if (todo.isEmpty()) return
        viewModelScope.launch {
            for (r in todo) {
                // Sports recordings: the channel's logo (game titles found random films).
                val poster = runCatching { posterOf(askOf(r)) }.getOrNull()
                if (poster != null && currentTitle(r)) _posters.value = _posters.value + (r.id to poster)
            }
        }
    }

    private val _titlePosters = MutableStateFlow<Map<String, String>>(emptyMap())
    /** Show title (see [posterKey]) -> poster, for the Scheduled and Series tabs. */
    val titlePosters: StateFlow<Map<String, String>> = _titlePosters.asStateFlow()
    private val triedTitles = HashSet<String>()
    private var lastTitles: List<TitleAsk> = emptyList()

    /** Posters for shows set to record (sports keep the channel logo). */
    fun loadTitlePosters(list: List<TitleAsk>) {
        lastTitles = list
        val todo = list.filter { it.title.isNotBlank() && triedTitles.add(posterKey(it.title)) }
        if (todo.isEmpty()) return
        viewModelScope.launch {
            for (ask in todo) {
                val poster = runCatching { posterOf(ask) }.getOrNull()
                if (poster != null) _titlePosters.value = _titlePosters.value + (posterKey(ask.title) to poster)
            }
        }
    }

    // ---- Artwork: the show's backdrop with its logo over it, like Nuvio's landscape cards.
    private val _art = MutableStateFlow<Map<String, RecordingArt>>(emptyMap())
    /** Recording id -> backdrop and logo (from TMDB, else your addons). */
    val art: StateFlow<Map<String, RecordingArt>> = _art.asStateFlow()
    private val triedArt = HashSet<String>()
    private val artPrefs = recorder.appContext.getSharedPreferences("livetv_recording_art", android.content.Context.MODE_PRIVATE)

    fun loadArt(list: List<LiveTvRecording>) {
        val todo = list.filter { triedArt.add(it.id) }
        if (todo.isEmpty()) return
        val fixed = matchFixes.fixes.value
        // Found before: straight away, no lookup (not when a Fix match pick is set: the pick decides).
        val saved = HashMap<String, RecordingArt>()
        todo.forEach { r ->
            if (fixed.containsKey(com.nuvio.tv.livetv.data.TitleMatchFixes.recordingKey(r.title))) return@forEach
            runCatching { artPrefs.getString(r.id, null) }.getOrNull()?.let { v -> saved[r.id] = readRecordingArt(v) }
        }
        if (saved.isNotEmpty()) _art.value = _art.value + saved
        viewModelScope.launch {
            for (r in todo) {
                // Saved before this kept the title's id and details: shown now, looked up once more to add them.
                if (saved[r.id]?.let { it.titleId != null && it.detailed } == true) continue
                // Sports: no guessed artwork (the card shows the channel's logo).
                if (com.nuvio.tv.livetv.data.LiveTvPosterResolver.isSportsRecording(r.channelName, r.title)) continue
                val found = runCatching { findArt(askOf(r)) }.getOrNull() ?: continue
                if (!currentTitle(r)) continue
                _art.value = _art.value + (r.id to found)
                runCatching { artPrefs.edit().putString(r.id, found.saveText()).apply() }
                }
        }
    }

    // ---- The same artwork and details by show name, for series rules that have nothing recorded to look it up from.
    private val _titleArt = MutableStateFlow<Map<String, RecordingArt>>(emptyMap())
    /** posterKey(title) -> backdrop, description and details. */
    val titleArt: StateFlow<Map<String, RecordingArt>> = _titleArt.asStateFlow()
    private val triedTitleArt = HashSet<String>()
    private var lastArtTitles: List<TitleAsk> = emptyList()

    fun loadTitleArt(list: List<TitleAsk>) {
        lastArtTitles = list
        val todo = list.filter { it.title.isNotBlank() && triedTitleArt.add(posterKey(it.title)) }
        if (todo.isEmpty()) return
        viewModelScope.launch {
            for (ask in todo) {
                if (com.nuvio.tv.livetv.data.LiveTvPosterResolver.isSportsRecording(ask.channelName, ask.title)) continue
                val found = runCatching { findArt(ask) }.getOrNull() ?: continue
                _titleArt.value = _titleArt.value + (posterKey(ask.title) to found)
            }
        }
    }

    /** The picked title's artwork, else the show in your addons' catalogs, then its TMDB backdrop and logo. */
    private suspend fun findArt(ask: TitleAsk): RecordingArt? {
        pickedHit(ask.title, ask.channelName, ask.series)?.meta?.let { m ->
            val backdrop = m.background ?: m.landscapePoster ?: return null
            return RecordingArt(
                backdrop, m.logo, m.id.takeIf { it.isNotBlank() }, m.description?.takeIf { it.isNotBlank() },
                genres = m.genres, release = m.releaseInfo?.takeIf { it.isNotBlank() }, runtime = m.runtime?.takeIf { it.isNotBlank() },
                rating = m.imdbRating?.takeIf { it > 0f }?.let { String.format(java.util.Locale.US, "%.1f", it) },
                director = m.director, detailed = true,
            )
        }
        val hit = posterResolver.titleFor(ask.title, hintFor(ask.series)) ?: return null
        val movie = hit.type.equals("movie", ignoreCase = true)
        val tmdb = runCatching {
            tmdbService.ensureTmdbId(hit.meta.id, if (movie) "movie" else "series")?.let { id ->
                tmdbMetadataService.fetchEnrichment(
                    tmdbId = id,
                    contentType = if (movie) com.nuvio.tv.domain.model.ContentType.MOVIE else com.nuvio.tv.domain.model.ContentType.SERIES
                )
            }
        }.getOrNull()
        val backdrop = tmdb?.backdrop ?: hit.meta.background ?: hit.meta.landscapePoster
        val logo = tmdb?.logo ?: hit.meta.logo
        if (backdrop == null) return null
        val about = (tmdb?.description ?: hit.meta.description)?.takeIf { it.isNotBlank() }
        return RecordingArt(
            backdrop, logo, hit.meta.id.takeIf { it.isNotBlank() }, about,
            genres = tmdb?.genres?.takeIf { it.isNotEmpty() } ?: hit.meta.genres,
            release = (tmdb?.releaseInfo ?: hit.meta.releaseInfo)?.takeIf { it.isNotBlank() },
            runtime = tmdb?.runtimeMinutes?.takeIf { it > 0 }?.let { "$it min" } ?: hit.meta.runtime?.takeIf { it.isNotBlank() },
            rating = (tmdb?.rating?.takeIf { it > 0.0 } ?: hit.meta.imdbRating?.takeIf { it > 0f }?.toDouble())
                ?.let { String.format(java.util.Locale.US, "%.1f", it) },
            director = tmdb?.director?.takeIf { it.isNotEmpty() } ?: hit.meta.director,
            cast = tmdb?.castMembers?.map { it.name }?.filter { it.isNotBlank() }?.takeIf { it.isNotEmpty() } ?: emptyList(),
            detailed = true,
        )
    }

    // ---- Episode names, for recordings whose guide gave none (shown first in a show's folder).
    private val _episodeNames = MutableStateFlow<Map<String, String>>(emptyMap())
    /** Recording id -> the episode's name from Nuvio's own metadata (TMDB). */
    val episodeNames: StateFlow<Map<String, String>> = _episodeNames.asStateFlow()
    private val triedNames = HashSet<String>()
    private val namePrefs = recorder.appContext.getSharedPreferences("livetv_recording_episode_names", android.content.Context.MODE_PRIVATE)

    fun loadEpisodeNames(list: List<LiveTvRecording>) {
        val todo = list.filter { r ->
            r.title.isNotBlank() && recordingEpisodeName(r, emptyMap()) == null &&
                r.episode?.let { RECORDING_EPISODE_NUMBERS.containsMatchIn(it) } == true && triedNames.add(r.id)
        }
        if (todo.isEmpty()) return
        val saved = HashMap<String, String>()
        todo.forEach { r ->
            runCatching { namePrefs.getString(r.id, null) }.getOrNull()?.takeIf { it.isNotBlank() }?.let { saved[r.id] = it }
        }
        if (saved.isNotEmpty()) _episodeNames.value = _episodeNames.value + saved
        viewModelScope.launch {
            for (r in todo) {
                if (r.id in saved) continue
                if (com.nuvio.tv.livetv.data.LiveTvPosterResolver.isSportsRecording(r.channelName, r.title)) continue
                val name = runCatching { findEpisodeName(r) }.getOrNull()?.trim()?.takeIf { it.isNotBlank() } ?: continue
                if (!currentTitle(r)) continue
                _episodeNames.value = _episodeNames.value + (r.id to name)
                runCatching { namePrefs.edit().putString(r.id, name).apply() }
            }
        }
    }

    /** The same show Nuvio would open (Fix match pick, else your addons' match), then TMDB's name for the episode. */
    private suspend fun findEpisodeName(r: LiveTvRecording): String? {
        val (season, episode) = r.episode?.let { RECORDING_EPISODE_NUMBERS.find(it) }
            ?.let { it.groupValues[1].toInt() to it.groupValues[2].toInt() } ?: return null
        val hit = pickedHit(r.title, r.channelName, true)
            ?: posterResolver.titleFor(r.title, hintFor(true)) ?: return null
        if (hit.type.equals("movie", ignoreCase = true)) return null
        val tmdbId = runCatching { tmdbService.ensureTmdbId(hit.meta.id, "series") }.getOrNull() ?: return null
        val episodes = runCatching { tmdbMetadataService.fetchEpisodeEnrichment(tmdbId, listOf(season)) }.getOrNull()
        return episodes?.get(season to episode)?.title
    }

    // ---- About: what the episode or movie is about, for recordings the guide gave no description.
    private val _about = MutableStateFlow<Map<String, String>>(emptyMap())
    /** Recording id -> description from Nuvio's own metadata (TMDB, else your addons). */
    val about: StateFlow<Map<String, String>> = _about.asStateFlow()
    private val triedAbout = HashSet<String>()
    private val aboutPrefs = recorder.appContext.getSharedPreferences("livetv_recording_about", android.content.Context.MODE_PRIVATE)

    fun loadAbout(list: List<LiveTvRecording>) {
        val todo = list.filter { guideDescriptionText(it.description).isNullOrBlank() && it.title.isNotBlank() && triedAbout.add(it.id) }
        if (todo.isEmpty()) return
        val fixed = matchFixes.fixes.value
        val saved = HashMap<String, String>()
        todo.forEach { r ->
            if (fixed.containsKey(com.nuvio.tv.livetv.data.TitleMatchFixes.recordingKey(r.title))) return@forEach
            runCatching { aboutPrefs.getString(r.id, null) }.getOrNull()?.takeIf { it.isNotBlank() }?.let { saved[r.id] = it }
        }
        if (saved.isNotEmpty()) _about.value = _about.value + saved
        viewModelScope.launch {
            for (r in todo) {
                if (r.id in saved) continue
                // Sports: only the guide's own text (a title lookup finds the wrong things for games).
                val sports = com.nuvio.tv.livetv.data.LiveTvPosterResolver.isSportsRecording(r.channelName, r.title)
                val text = runCatching { if (sports) guideAbout(r) else findAbout(r) }.getOrNull()?.trim()?.takeIf { it.isNotBlank() } ?: continue
                if (!currentTitle(r)) continue
                _about.value = _about.value + (r.id to text)
                runCatching { aboutPrefs.edit().putString(r.id, text).apply() }
            }
        }
    }

    /**
     * The guide's own listing for this airing first (it may have had a description by the time
     * the recording finished, or one a guide update moved). Then the same title Nuvio would open
     * (Fix match pick, else your addons' match) and TMDB: an episode's own description by its
     * season and episode, else by the episode's name; a movie's description. A show with no
     * episode numbers or name gets nothing (its general description would read as if it were
     * this episode's).
     */
    private suspend fun findAbout(r: LiveTvRecording): String? {
        guideAbout(r)?.let { return it }
        val ask = askOf(r)
        val hit = pickedHit(ask.title, ask.channelName, ask.series)
            ?: posterResolver.titleFor(ask.title, hintFor(ask.series)) ?: return null
        val movie = hit.type.equals("movie", ignoreCase = true)
        val numbers = r.episode?.let { RECORDING_EPISODE_NUMBERS.find(it) }
            ?.let { it.groupValues[1].toInt() to it.groupValues[2].toInt() }
        val episodeName = if (movie || numbers != null) null
            else (recordingEpisodeName(r, emptyMap()) ?: recordingTitleRest(r.title))
        if (!movie && numbers == null && episodeName == null) return null
        val tmdbId = runCatching { tmdbService.ensureTmdbId(hit.meta.id, if (movie) "movie" else "series") }.getOrNull()
        if (movie) {
            val tmdb = tmdbId?.let {
                runCatching { tmdbMetadataService.fetchEnrichment(it, com.nuvio.tv.domain.model.ContentType.MOVIE) }.getOrNull()
            }
            return tmdb?.description ?: hit.meta.description
        }
        val id = tmdbId ?: return null
        if (numbers == null) return episodeAboutByName(id, episodeName ?: return null)
        val episodes = runCatching { tmdbMetadataService.fetchEpisodeEnrichment(id, listOf(numbers.first)) }.getOrNull()
        return episodes?.get(numbers)?.overview
    }

    /** The guide's listing for the recorded airing, when it's still in the guide and has a description. */
    private suspend fun guideAbout(r: LiveTvRecording): String? {
        if (r.programStartMs <= 0L) return null
        val offset = runCatching { livePrefs.settings.first().epgOffsetMinutes * 60_000L }.getOrNull() ?: return null
        val listing = com.nuvio.tv.livetv.model.EpgProgram(r.programStartMs, r.programStopMs, r.title, r.description, episode = r.episode)
        val full = runCatching {
            listing.withRecordingGuideDetails(offset) { liveRepository.recordingProgramDetails(r.channelKey, it) }
        }.getOrNull() ?: return null
        return guideDescriptionText(full.description)?.trim()?.takeIf { it.isNotEmpty() }
    }

    /** An episode found by its name across the show's seasons (for guides that give a name but no numbers). */
    private suspend fun episodeAboutByName(tmdbId: String, name: String): String? {
        fun key(t: String) = t.lowercase(java.util.Locale.ROOT).filter { it.isLetterOrDigit() }
        val wanted = key(name).takeIf { it.length >= 3 } ?: return null
        val seasons = runCatching {
            tmdbApi.getTvDetails(tmdbId.toInt(), com.nuvio.tv.BuildConfig.TMDB_API_KEY).body()?.seasons
        }.getOrNull().orEmpty().mapNotNull { it.seasonNumber }.filter { it >= 0 }
        if (seasons.isEmpty()) return null
        val episodes = runCatching { tmdbMetadataService.fetchEpisodeEnrichment(tmdbId, seasons) }.getOrNull() ?: return null
        return episodes.values.firstOrNull { e -> e.title?.let { key(it) == wanted } == true }?.overview?.takeIf { it.isNotBlank() }
    }

    // ---- Fix match

    /** Shows and movies for the Fix match search. */
    suspend fun searchMatches(text: String, series: Boolean?, year: Int?) = matchFixes.search(text, series, year)

    /** The pick for this show's name, if one is set. */
    fun fixFor(title: String) = matchFixes.fixes.value[com.nuvio.tv.livetv.data.TitleMatchFixes.recordingKey(title)]

    /** Every recording named [title] (and future ones) uses [picked]; null goes back to automatic. */
    fun setMatch(title: String, picked: com.nuvio.tv.livetv.data.TitleMatchFixes.Candidate?) {
        viewModelScope.launch {
            val hit = picked?.let { matchFixes.toHit(it) }
            matchFixes.set(com.nuvio.tv.livetv.data.TitleMatchFixes.recordingKey(title), hit, picked?.tmdbId)
            // The collector below redraws the cards (here and when a pick comes in from another TV).
        }
    }

    init {
        // A pick changed (here, or synced from another TV): look those shows up again.
        viewModelScope.launch {
            var before = matchFixes.fixes.value
            matchFixes.fixes.collect { now ->
                val changed = (before.keys + now.keys).filter { k -> k.startsWith("rec:") && before[k]?.meta != now[k]?.meta }.toSet()
                before = now
                if (changed.isNotEmpty()) redo(changed)
            }
        }
    }

    private fun redo(keys: Set<String>) {
        fun hit(title: String) = com.nuvio.tv.livetv.data.TitleMatchFixes.recordingKey(title) in keys
        val recs = lastRecordings.filter { hit(it.title) }
        invalidateRecordingArt(recs)
        val titles = lastTitles.filter { hit(it.title) }
        titles.forEach { triedTitles.remove(posterKey(it.title)) }
        _titlePosters.value = _titlePosters.value - titles.map { posterKey(it.title) }.toSet()
        if (recs.isNotEmpty()) { loadPosters(lastRecordings); loadArt(lastRecordings); loadAbout(lastRecordings); loadEpisodeNames(lastRecordings) }
        if (titles.isNotEmpty()) loadTitlePosters(lastTitles)
        val artTitles = lastArtTitles.filter { hit(it.title) }
        if (artTitles.isNotEmpty()) {
            artTitles.forEach { triedTitleArt.remove(posterKey(it.title)) }
            _titleArt.value = _titleArt.value - artTitles.map { posterKey(it.title) }.toSet()
            loadTitleArt(lastArtTitles)
        }
    }

    private fun currentTitle(rec: LiveTvRecording) = lastRecordings.any {
        it.id == rec.id && it.dir == rec.dir && it.title == rec.title
    }

    private fun invalidateRecordingArt(recs: List<LiveTvRecording>) {
        if (recs.isEmpty()) return
        recs.forEach { r ->
            tried.remove(r.id); triedArt.remove(r.id); triedAbout.remove(r.id); triedNames.remove(r.id)
            runCatching { artPrefs.edit().remove(r.id).apply() }
            runCatching { aboutPrefs.edit().remove(r.id).apply() }
            runCatching { namePrefs.edit().remove(r.id).apply() }
        }
        _posters.value = _posters.value - recs.map { it.id }.toSet()
        _art.value = _art.value - recs.map { it.id }.toSet()
        _about.value = _about.value - recs.map { it.id }.toSet()
        _episodeNames.value = _episodeNames.value - recs.map { it.id }.toSet()
    }

    fun playUrl(rec: LiveTvRecording): String = recorder.playUrl(rec)
    /** Where you left off (ms), if partly watched. */
    fun resume(rec: LiveTvRecording): Long? = RecordingResume.load(recorder.appContext, RecordingResume.contentIdFor(rec.id))?.first
    fun stop(rec: LiveTvRecording) = recorder.stop(rec.id)
    fun delete(rec: LiveTvRecording) {
        recorder.delete(rec.id)
        runCatching { artPrefs.edit().remove(rec.id).apply() }
        runCatching { aboutPrefs.edit().remove(rec.id).apply() }
    }

    fun requestCommercialScan(rec: LiveTvRecording) {
        viewModelScope.launch(Dispatchers.IO) { recorder.requestCommercialScan(rec.id) }
    }

    fun setKeepForever(rec: LiveTvRecording, keep: Boolean) = recorder.setKeepForever(rec.id, keep)
    suspend fun rename(rec: LiveTvRecording, title: String): String? = recorder.rename(rec, title)
    suspend fun refreshRecordingTitles() = recorder.refreshRecordingTitles()
    fun isWatched(rec: LiveTvRecording): Boolean = RecordingResume.isWatched(recorder.appContext, rec.id)
    fun markWatched(recs: List<LiveTvRecording>) = recs.forEach { RecordingResume.markWatched(recorder.appContext, it.id) }
    fun markUnwatched(recs: List<LiveTvRecording>) = recs.forEach { RecordingResume.clear(recorder.appContext, it.id) }
    fun moveTo(recs: List<LiveTvRecording>, target: RecordingStorage.Choice) = recorder.moveTo(recs.map { it.id }, target)
    fun stopMove() = recorder.stopMove()
}
