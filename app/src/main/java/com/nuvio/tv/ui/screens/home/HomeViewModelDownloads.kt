package com.nuvio.tv.ui.screens.home

import androidx.lifecycle.viewModelScope
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.domain.model.Video
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Picking which episode to download.
 *
 * A film has one stream, so the poster's Download choice goes straight to its sources. A series
 * does not: there is no single episode "the show" to save, so the show's episodes are fetched and
 * listed, and the source list opens for the one picked.
 *
 * The episodes come from the same add-on lookup the detail screen uses, so a show that opens there
 * opens here too, and nothing is fetched twice for one pick.
 */
data class EpisodePickerState(
    val title: String,
    val poster: String?,
    /** The show's type, needed again when the picked episode goes to its sources. */
    val showType: String,
    /** The show's own id: what the saved episode is grouped under in Downloads. */
    val showId: String,
    val loading: Boolean = true,
    val error: String? = null,
    /** Every season that has episodes, lowest first. */
    val seasons: List<Int> = emptyList(),
    val selectedSeason: Int? = null,
    /** The episodes of [selectedSeason], in order. */
    val episodes: List<Video> = emptyList(),
    /** Every episode of the show, so switching season does not fetch again. */
    val allEpisodes: List<Video> = emptyList()
) {
    val isEmpty: Boolean get() = !loading && error == null && episodes.isEmpty()
}

/** The picker on screen, or null when it is closed. */
val HomeViewModel.episodePicker: StateFlow<EpisodePickerState?> get() = episodePickerState.asStateFlow()

/**
 * Fetches the episodes for [id] and opens the picker.
 *
 * A show with no episodes is not an error: the picker closes and nothing happens, rather than
 * opening a list that cannot be used.
 */
fun HomeViewModel.openEpisodePicker(
    id: String,
    type: String,
    title: String,
    poster: String?
) {
    episodePickerState.value = EpisodePickerState(title = title, poster = poster, showType = type, showId = id, loading = true)
    viewModelScope.launch {
        runCatching {
            metaRepository.getMetaFromAllAddons(type = type, id = id).collect { result ->
                when (result) {
                    is NetworkResult.Success -> {
                        val episodes = result.data.videos
                            .filter { it.season != null && it.episode != null }
                            .sortedWith(compareBy({ it.season ?: 0 }, { it.episode ?: 0 }))
                        if (episodes.isEmpty()) {
                            episodePickerState.value = null
                            return@collect
                        }
                        // Season 0 is a provider's specials shelf, not a season the user asked
                        // for. Listing it beside Season 1 read as the same season twice, so the
                        // real seasons come first and specials are only offered when there is
                        // nothing else.
                        val realSeasons = episodes.mapNotNull { it.season }.filter { it > 0 }.distinct().sorted()
                        val specialsOnly = episodes.mapNotNull { it.season }.distinct().sorted()
                        val seasons = realSeasons.ifEmpty { specialsOnly }
                        val first = seasons.firstOrNull()
                        episodePickerState.value = EpisodePickerState(
                            title = title,
                            poster = poster,
                            showType = type,
                            showId = id,
                            loading = false,
                            seasons = seasons,
                            selectedSeason = first,
                            episodes = episodes.filter { it.season == first },
                            allEpisodes = episodes
                        )
                    }
                    is NetworkResult.Error -> {
                        episodePickerState.value = episodePickerState.value?.copy(
                            loading = false,
                            error = result.message ?: "Could not load the episodes"
                        )
                    }
                    is NetworkResult.Loading -> Unit
                }
            }
        }.onFailure { error ->
            episodePickerState.value = episodePickerState.value?.copy(
                loading = false,
                error = error.message ?: "Could not load the episodes"
            )
        }
    }
}

/** Switches the picker to another season without fetching again. */
fun HomeViewModel.selectPickerSeason(season: Int) {
    val current = episodePickerState.value ?: return
    episodePickerState.value = current.copy(
        selectedSeason = season,
        episodes = current.allEpisodes.filter { it.season == season }
    )
}

fun HomeViewModel.closeEpisodePicker() {
    episodePickerState.value = null
}

/**
 * The sources for one title, listed in the poster's own dialog.
 *
 * A film and an episode both come here, so Download never leaves the poster: the addon filter
 * and the source list that the source screen draws are shown in a dialog instead, and the source
 * picked is what gets saved.
 */
data class SourcePickerState(
    val title: String,
    val loading: Boolean = true,
    val error: String? = null,
    /** Every addon that answered, in the order the source screen would show them. */
    val addons: List<String> = emptyList(),
    /** Which addon's sources are listed; null is "All". */
    val selectedAddon: String? = null,
    val allStreams: List<com.nuvio.tv.domain.model.Stream> = emptyList(),
    /** What the save needs to reach the right title once a source is picked. */
    val videoId: String = "",
    val contentType: String? = null,
    val poster: String? = null,
    val backdrop: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val episodeName: String? = null,
    /** The show's own id, so the saved episode groups under one poster. */
    val contentId: String? = null
) {
    /** The sources on screen: everything, or the ones from the chosen addon. */
    val streams: List<com.nuvio.tv.domain.model.Stream>
        get() = allStreams.filter { selectedAddon == null || it.addonName == selectedAddon }
}

/** The source picker a poster's Download opens last; null when it is closed. */
val HomeViewModel.sourcePicker: StateFlow<SourcePickerState?> get() = sourcePickerState.asStateFlow()

/**
 * Fetches every addon's sources for [videoId] and opens the picker.
 *
 * [season] and [episode] are the chosen episode for a series, and null for a film — the same
 * pair the source screen passes, so a source that appears there appears here.
 */
fun HomeViewModel.openSourcePicker(
    videoId: String,
    type: String,
    title: String,
    season: Int? = null,
    episode: Int? = null,
    poster: String? = null,
    backdrop: String? = null,
    episodeName: String? = null,
    contentId: String? = null
) {
    sourcePickerState.value = SourcePickerState(
        title = title,
        loading = true,
        videoId = videoId,
        contentType = type,
        poster = poster,
        backdrop = backdrop,
        season = season,
        episode = episode,
        episodeName = episodeName,
        contentId = contentId
    )
    viewModelScope.launch {
        runCatching {
            streamRepository.getStreamsFromAllAddons(
                type = type,
                videoId = videoId,
                season = season,
                episode = episode
            ).collect { result ->
                when (result) {
                    is com.nuvio.tv.core.network.NetworkResult.Success -> {
                        val streams = result.data.flatMap { it.streams }
                        // copy() rather than a new state: the title's details set above have to
                        // survive, or the save would not know what it is saving.
                        sourcePickerState.value = sourcePickerState.value?.copy(
                            loading = false,
                            error = null,
                            addons = result.data.map { it.addonName }.distinct(),
                            // Keeping what every addon answered means the filter is instant: it
                            // only narrows the list, it never fetches again.
                            allStreams = streams
                        )
                    }
                    is com.nuvio.tv.core.network.NetworkResult.Error -> {
                        sourcePickerState.value = sourcePickerState.value?.copy(
                            loading = false,
                            error = result.message ?: "Could not find any sources"
                        )
                    }
                    is com.nuvio.tv.core.network.NetworkResult.Loading -> Unit
                }
            }
        }.onFailure { error ->
            sourcePickerState.value = sourcePickerState.value?.copy(
                loading = false,
                error = error.message ?: "Could not find any sources"
            )
        }
    }
}

fun HomeViewModel.selectSourceAddon(addon: String?) {
    val current = sourcePickerState.value ?: return
    sourcePickerState.value = current.copy(selectedAddon = addon)
}

fun HomeViewModel.closeSourcePicker() {
    sourcePickerState.value = null
}

/** A source resolved to a URL that can be written to disk, waiting to be told where to go. */
data class PendingDownload(
    val url: String,
    val headers: Map<String, String>,
    val filename: String?,
    val title: String,
    val poster: String?,
    val contentType: String?,
    val contentId: String?,
    val season: Int?,
    val episode: Int?,
    val episodeTitle: String?
)

/** The resolved source waiting for a destination, or null when nothing is pending. */
val HomeViewModel.pendingDownload: kotlinx.coroutines.flow.StateFlow<PendingDownload?>
    get() = pendingDownloadFlow.asStateFlow()

/**
 * Turns the picked [stream] into something savable, without leaving the poster.
 *
 * The source screen resolves a stream through the debrid resolver and its own header handling,
 * which is the delicate part of playback. This calls the same [DirectDebridResolver] rather than
 * reimplementing it, so a source resolves here exactly as it would there.
 */
fun HomeViewModel.resolveAndSaveSource(
    stream: com.nuvio.tv.domain.model.Stream,
    videoId: String,
    type: String,
    title: String,
    poster: String?,
    season: Int?,
    episode: Int?,
    episodeTitle: String?,
    contentId: String?
) {
    viewModelScope.launch {
        val resolved = runCatching {
            if (directDebridResolver.shouldResolveToPlayableStream(stream)) {
                when (val result = directDebridResolver.resolve(stream, season, episode)) {
                    is com.nuvio.tv.core.debrid.DirectDebridResolveResult.Success ->
                        result.url to (result.filename ?: stream.behaviorHints?.filename)
                    else -> null
                }
            } else {
                stream.url to stream.behaviorHints?.filename
            }
        }.getOrNull()

        val url = resolved?.first
        val filename = resolved?.second
        if (url.isNullOrBlank()) {
            sourcePickerState.value = sourcePickerState.value?.copy(
                error = "That source could not be prepared for saving"
            )
            return@launch
        }
        pendingDownloadFlow.value = PendingDownload(
            url = url,
            headers = stream.behaviorHints?.proxyHeaders?.request.orEmpty(),
            filename = filename,
            title = title,
            poster = poster,
            contentType = type,
            contentId = contentId,
            season = season,
            episode = episode,
            episodeTitle = episodeTitle
        )
    }
}

fun HomeViewModel.clearPendingDownload() {
    pendingDownloadFlow.value = null
}

/** Saves the pending download to [destinationId]. Returns false when it can't be saved. */
fun HomeViewModel.startPendingDownload(destinationId: String, settings: LiveTvSettingsLike?): Boolean {
    val pending = pendingDownloadFlow.value ?: return false
    val request = com.nuvio.tv.core.downloads.VodDownloads.Request(
        url = pending.url,
        headers = pending.headers,
        title = pending.title,
        filename = pending.filename,
        isLive = false,
        isYoutube = false,
        knownDrm = false,
        poster = pending.poster,
        contentType = pending.contentType,
        contentId = pending.contentId,
        season = pending.season,
        episode = pending.episode,
        episodeTitle = pending.episodeTitle,
        savePoster = settings?.downloadPostersEnabled ?: true,
        posterLocation = settings?.downloadPosterLocation ?: "DEVICE"
    )
    val started = com.nuvio.tv.core.downloads.VodDownloads.start(
        context = appContext,
        request = request,
        destinationId = destinationId,
        permissionConfirmed = true
    ) { url, headers, method, connectTimeout, readTimeout ->
        com.nuvio.tv.ui.screens.player.PlayerPlaybackNetworking.openConnection(
            url, headers, method, connectTimeout, readTimeout
        )
    }
    if (started) {
        pendingDownloadFlow.value = null
        // Say so out loud. The dialog closes on save, so without this the only evidence a download
        // began is a poster appearing in a library the user is not looking at.
        android.widget.Toast.makeText(
            appContext,
            appContext.getString(com.nuvio.tv.R.string.vod_download_started),
            android.widget.Toast.LENGTH_SHORT
        ).show()
    }
    return started
}

/** The poster settings the save needs; kept as a narrow holder so this file stays decoupled. */
typealias LiveTvSettingsLike = com.nuvio.tv.livetv.model.LiveTvSettings
