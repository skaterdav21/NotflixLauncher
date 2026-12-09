package com.nuvio.tv.data.wetrakr

import com.nuvio.tv.core.tracking.TrackingListStatus
import com.nuvio.tv.core.tracking.selectPreferredTrackingNextUpSeeds
import com.nuvio.tv.domain.model.LibraryEntry
import com.nuvio.tv.domain.model.LibraryListTab
import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.domain.model.WatchedItem

internal const val WETRAKR_SOURCE_PLAYBACK = "wetrakr_playback"
internal const val WETRAKR_SOURCE_PROGRESS = "wetrakr_progress"
private const val WETRAKR_MAX_PLAYBACK_PERCENT = 97.0
internal const val WETRAKR_STATUS_SELECTION_GROUP = "wetrakr:status"

internal data class WeTrakrStatusDefinition(
    val status: String,
    val key: String,
    val title: String,
    val trackingStatus: TrackingListStatus?,
    val contentTypes: Set<String>,
    val isMembershipDestination: Boolean = true
) {
    fun toTab() = LibraryListTab(
        key = key,
        title = title,
        type = if (status == WeTrakrStatus.PLANNING) LibraryListTab.Type.WATCHLIST else LibraryListTab.Type.STATUS,
        trackingProviderId = WeTrakrConfig.PROVIDER_ID,
        selectionGroup = WETRAKR_STATUS_SELECTION_GROUP,
        supportedContentTypes = contentTypes,
        isMembershipDestination = isMembershipDestination
    )
}

private val weTrakrAllTypes = setOf("movie", "series")
private val weTrakrSeriesTypes = setOf("series")

internal val weTrakrStatusDefinitions = listOf(
    WeTrakrStatusDefinition(WeTrakrStatus.PLANNING, "wetrakr:status:planning", "Planning", TrackingListStatus.PLAN_TO_WATCH, weTrakrAllTypes),
    WeTrakrStatusDefinition(WeTrakrStatus.WATCHING, "wetrakr:status:watching", "Watching", TrackingListStatus.WATCHING, weTrakrSeriesTypes),
    WeTrakrStatusDefinition(WeTrakrStatus.WAITING, "wetrakr:status:waiting", "Waiting", null, weTrakrSeriesTypes, isMembershipDestination = false),
    WeTrakrStatusDefinition(WeTrakrStatus.WATCHED, "wetrakr:status:watched", "Watched", TrackingListStatus.COMPLETED, weTrakrAllTypes),
    WeTrakrStatusDefinition(WeTrakrStatus.PAUSED, "wetrakr:status:paused", "Paused", TrackingListStatus.ON_HOLD, weTrakrSeriesTypes),
    WeTrakrStatusDefinition(WeTrakrStatus.DROPPED, "wetrakr:status:dropped", "Dropped", TrackingListStatus.DROPPED, weTrakrAllTypes)
)

internal fun weTrakrStatusDefinition(key: String): WeTrakrStatusDefinition? =
    weTrakrStatusDefinitions.firstOrNull { it.key == key }

internal fun weTrakrStatusDefinitionFor(status: String?): WeTrakrStatusDefinition? =
    weTrakrStatusDefinitions.firstOrNull { it.status.equals(status, ignoreCase = true) }

internal fun weTrakrStatusFor(status: TrackingListStatus, isMovie: Boolean): String = when (status) {
    TrackingListStatus.PLAN_TO_WATCH -> WeTrakrStatus.PLANNING
    TrackingListStatus.COMPLETED -> WeTrakrStatus.WATCHED
    TrackingListStatus.DROPPED -> WeTrakrStatus.DROPPED
    TrackingListStatus.WATCHING -> if (isMovie) WeTrakrStatus.PLANNING else WeTrakrStatus.WATCHING
    TrackingListStatus.ON_HOLD -> if (isMovie) WeTrakrStatus.PLANNING else WeTrakrStatus.PAUSED
}

internal fun weTrakrTypeMatches(isMovie: Boolean, contentType: String?): Boolean {
    val normalized = contentType?.trim()?.lowercase()?.takeIf(String::isNotEmpty) ?: return true
    return if (normalized == "movie" || normalized == "film") isMovie else !isMovie
}

internal fun weTrakrShowKey(contentId: String): String = "show:${normalizeWeTrakrContentId(contentId)}"

internal class WeTrakrProjection(val snapshot: WeTrakrSyncSnapshot) {
    val listEntries: List<WeTrakrListEntry> = snapshot.entries
        .filter { entry -> weTrakrStatusDefinitionFor(entry.status) != null && entry.media.ids.contentId() != null }
        .groupBy { entry -> "${entry.media.type.lowercase()}:${entry.media.id}" }
        .map { (_, group) -> group.maxBy { maxOf(it.addedAtEpochMs, it.watchedAtEpochMs) } }

    private val aliasIndex: Map<String, List<WeTrakrListEntry>> = buildMap<String, MutableList<WeTrakrListEntry>> {
        listEntries.forEach { entry ->
            entry.media.ids.aliases().forEach { alias ->
                getOrPut(alias.lowercase()) { mutableListOf() }.add(entry)
            }
        }
    }

    private val showMedia: Map<Long, WeTrakrMedia> = buildMap {
        snapshot.playback.map(WeTrakrPlayback::media).filterNot(WeTrakrMedia::isMovie).forEach { put(it.id, it) }
        listEntries.map(WeTrakrListEntry::media).filterNot(WeTrakrMedia::isMovie).forEach { put(it.id, it) }
    }

    private val showMediaByAlias: Map<String, WeTrakrMedia> = buildMap {
        showMedia.values.forEach { media ->
            media.ids.aliases().forEach { alias ->
                val key = alias.lowercase()
                if (!containsKey(key)) put(key, media)
            }
        }
    }

    private val episodesByShow: Map<String, List<WeTrakrWatchedEpisode>> = snapshot.watchedEpisodes
        .mapNotNull { episode -> showContentId(episode)?.let { normalizeWeTrakrContentId(it) to episode } }
        .groupBy({ it.first }, { it.second })

    fun entriesFor(contentId: String, contentType: String? = null): List<WeTrakrListEntry> =
        aliasIndex[normalizeWeTrakrContentId(contentId)].orEmpty()
            .filter { weTrakrTypeMatches(it.media.isMovie, contentType) }

    fun entryFor(contentId: String, contentType: String? = null): WeTrakrListEntry? =
        entriesFor(contentId, contentType).maxByOrNull { maxOf(it.addedAtEpochMs, it.watchedAtEpochMs) }

    fun membershipKeys(contentId: String, contentType: String? = null): Set<String> =
        entriesFor(contentId, contentType).mapNotNullTo(linkedSetOf()) { weTrakrStatusDefinitionFor(it.status)?.key }

    fun mediaFor(contentId: String, contentType: String? = null): WeTrakrMedia? =
        entryFor(contentId, contentType)?.media
            ?: if (contentType == null || !weTrakrTypeMatches(true, contentType)) {
                showMediaByAlias[normalizeWeTrakrContentId(contentId)]
            } else {
                null
            }

    val libraryEntries: List<LibraryEntry>
    val tabs: List<LibraryListTab> = weTrakrStatusDefinitions.map(WeTrakrStatusDefinition::toTab)

    init {
        val combined = linkedMapOf<String, LibraryEntry>()
        weTrakrStatusDefinitions.forEach { definition ->
            listEntries.filter { it.status.equals(definition.status, ignoreCase = true) }
                .sortedByDescending { maxOf(it.addedAtEpochMs, it.watchedAtEpochMs) }
                .forEachIndexed { position, entry ->
                    val item = entry.toLibraryEntry(definition.key, position) ?: return@forEachIndexed
                    combined.putIfAbsent("${item.type}|${item.id}", item)
                }
        }
        libraryEntries = combined.values.sortedByDescending(LibraryEntry::listedAt)
    }

    val watchedMovieIds: Set<String> = listEntries
        .filter { it.media.isMovie && it.status.equals(WeTrakrStatus.WATCHED, ignoreCase = true) }
        .flatMapTo(linkedSetOf()) { it.media.ids.aliases() }

    val watchedShowEpisodes: Map<String, Set<Pair<Int, Int>>> = buildMap {
        val acc = mutableMapOf<String, MutableSet<Pair<Int, Int>>>()
        snapshot.watchedEpisodes.forEach { episode ->
            val aliases = (showFor(episode)?.ids?.aliases().orEmpty() + episode.showIds.aliases()).distinct()
            aliases.forEach { alias ->
                acc.getOrPut(alias) { linkedSetOf() }.add(episode.season to episode.number)
            }
        }
        putAll(acc)
    }

    val showIdSiblings: Map<String, Set<String>> = buildMap {
        showMedia.values.forEach { media ->
            val aliases = media.ids.aliases().toSet()
            if (aliases.size > 1) aliases.forEach { alias -> put(alias, aliases) }
        }
    }

    val watchedItems: List<WatchedItem> = buildWatchedItems()

    /** Partly watched items WeTrakr reports as playing. */
    val progress: List<WatchProgress> = snapshot.playback.mapNotNull { it.toProgress() }
        .sortedByDescending(WatchProgress::lastWatched)

    /** The latest watched episode of every show in progress, used to work out what is up next. */
    val seeds: List<WatchProgress> = buildSeeds()

    private val episodeProgressById: Map<String, List<WatchProgress>> = progress
        .filter { it.season != null && it.episode != null }
        .flatMap { item -> (showIdSiblings[item.contentId] ?: setOf(item.contentId)).map { it to item } }
        .groupBy({ it.first }, { it.second })

    fun nextUp(preferFurthest: Boolean): List<WatchProgress> = selectPreferredTrackingNextUpSeeds(seeds, preferFurthest)

    fun episodeProgress(contentId: String): Map<Pair<Int, Int>, WatchProgress> =
        episodeProgressById[contentId].orEmpty().associateBy { it.season!! to it.episode!! }

    fun isWatched(contentId: String, season: Int?, episode: Int?): Boolean =
        if (season != null && episode != null) season to episode in watchedShowEpisodes[contentId].orEmpty()
        else contentId in watchedMovieIds

    fun libraryEntry(contentId: String): LibraryEntry? {
        val entry = entryFor(contentId) ?: return null
        val key = weTrakrStatusDefinitionFor(entry.status)?.key ?: return null
        return entry.toLibraryEntry(key, 0)
    }

    fun playbackFor(contentId: String, season: Int?, episode: Int?): WeTrakrPlayback? =
        snapshot.playback.firstOrNull { playback ->
            val id = playback.media.ids.contentId() ?: return@firstOrNull false
            normalizeWeTrakrContentId(id) == normalizeWeTrakrContentId(contentId) &&
                (playback.media.isMovie || (playback.season == season && playback.number == episode))
        }

    private fun showContentId(episode: WeTrakrWatchedEpisode): String? =
        episode.showId?.let(showMedia::get)?.ids?.contentId() ?: episode.showIds.contentId()

    private fun showFor(episode: WeTrakrWatchedEpisode): WeTrakrMedia? =
        episode.showId?.let(showMedia::get)
            ?: episode.showIds.aliases().firstNotNullOfOrNull { showMediaByAlias[it.lowercase()] }

    private fun buildWatchedItems(): List<WatchedItem> {
        val movies = listEntries
            .filter { it.media.isMovie && it.status.equals(WeTrakrStatus.WATCHED, ignoreCase = true) }
            .mapNotNull { entry ->
                val contentId = entry.media.ids.contentId() ?: return@mapNotNull null
                WatchedItem(
                    contentId = contentId,
                    contentType = "movie",
                    title = entry.media.displayTitle(),
                    watchedAt = entry.watchedAtEpochMs.takeIf { it > 0L } ?: entry.addedAtEpochMs,
                    poster = entry.media.posterUrl(),
                    releaseInfo = entry.media.year?.toString(),
                    trackingProviderId = WeTrakrConfig.PROVIDER_ID,
                    trackingProviderItemId = entry.media.providerItemId(),
                    trackingSourceUrl = WeTrakrConfig.WEBSITE_URL
                )
            }
        val episodes = snapshot.watchedEpisodes.mapNotNull { episode ->
            val contentId = showContentId(episode) ?: return@mapNotNull null
            val show = showFor(episode)
            WatchedItem(
                contentId = contentId,
                contentType = "series",
                title = show?.displayTitle() ?: episode.showTitle ?: contentId,
                season = episode.season,
                episode = episode.number,
                watchedAt = episode.watchedAtEpochMs,
                poster = show?.posterUrl(),
                releaseInfo = show?.year?.toString(),
                trackingProviderId = WeTrakrConfig.PROVIDER_ID,
                trackingProviderItemId = show?.providerItemId() ?: episode.showId?.let { "wetrakr:show:$it" },
                trackingSourceUrl = WeTrakrConfig.WEBSITE_URL
            )
        }
        return (movies + episodes).sortedByDescending(WatchedItem::watchedAt)
    }

    private fun buildSeeds(): List<WatchProgress> {
        val playingShows = progress.filter { it.contentType == "series" }
            .mapTo(mutableSetOf()) { normalizeWeTrakrContentId(it.contentId) }
        return listEntries
            .filter { entry ->
                !entry.media.isMovie && (
                    entry.status.equals(WeTrakrStatus.WATCHING, ignoreCase = true) ||
                        entry.status.equals(WeTrakrStatus.WAITING, ignoreCase = true)
                    )
            }
            .mapNotNull { entry ->
                val contentId = entry.media.ids.contentId() ?: return@mapNotNull null
                val normalized = normalizeWeTrakrContentId(contentId)
                if (normalized in playingShows) return@mapNotNull null
                val episodes = entry.media.ids.aliases()
                    .flatMap { alias -> episodesByShow[normalizeWeTrakrContentId(alias)].orEmpty() }
                    .distinctBy { it.season to it.number }
                val latest = (episodes.filter { it.season > 0 }.ifEmpty { episodes })
                    .maxWithOrNull(
                        compareBy<WeTrakrWatchedEpisode> { it.watchedAtEpochMs }
                            .thenBy { it.season }
                            .thenBy { it.number }
                    ) ?: return@mapNotNull null
                if (snapshot.dismissed[weTrakrShowKey(contentId)] == latest.watchedAtEpochMs) return@mapNotNull null
                val runtimeMs = (entry.media.runtimeMinutes ?: 0).toLong() * 60_000L
                WatchProgress(
                    contentId = contentId,
                    contentType = "series",
                    name = entry.media.displayTitle(),
                    poster = entry.media.posterUrl(),
                    backdrop = entry.media.backdropUrl(),
                    logo = null,
                    videoId = "$contentId:${latest.season}:${latest.number}",
                    season = latest.season,
                    episode = latest.number,
                    episodeTitle = null,
                    position = runtimeMs,
                    duration = runtimeMs,
                    lastWatched = latest.watchedAtEpochMs,
                    progressPercent = 100f,
                    source = WETRAKR_SOURCE_PROGRESS,
                    trackingProviderId = WeTrakrConfig.PROVIDER_ID,
                    trackingProviderItemId = entry.media.providerItemId(),
                    trackingSourceUrl = WeTrakrConfig.WEBSITE_URL
                )
            }
            .sortedByDescending(WatchProgress::lastWatched)
    }

    private fun WeTrakrPlayback.toProgress(): WatchProgress? {
        if (progressPercent <= 0.0 || progressPercent >= WETRAKR_MAX_PLAYBACK_PERCENT) return null
        val contentId = media.ids.contentId() ?: return null
        val durationMs = runtimeSeconds?.takeIf { it > 0L }?.times(1_000L)
            ?: (media.runtimeMinutes ?: 0).toLong() * 60_000L
        val positionMs = (durationMs * (progressPercent / 100.0)).toLong()
        val isEpisode = type.equals(WeTrakrMediaType.EPISODE, ignoreCase = true)
        if (isEpisode && (season == null || number == null)) return null
        return WatchProgress(
            contentId = contentId,
            contentType = if (isEpisode) "series" else "movie",
            name = media.displayTitle(),
            poster = media.posterUrl(),
            backdrop = media.backdropUrl(),
            logo = null,
            videoId = if (isEpisode) "$contentId:$season:$number" else contentId,
            season = if (isEpisode) season else null,
            episode = if (isEpisode) number else null,
            episodeTitle = if (isEpisode) episodeTitle else null,
            position = positionMs,
            duration = durationMs,
            lastWatched = trackedAtEpochMs,
            progressPercent = progressPercent.toFloat(),
            source = WETRAKR_SOURCE_PLAYBACK,
            trackingProviderId = WeTrakrConfig.PROVIDER_ID,
            trackingProviderItemId = media.providerItemId(),
            trackingSourceUrl = WeTrakrConfig.WEBSITE_URL
        )
    }

    private fun WeTrakrListEntry.toLibraryEntry(listKey: String, position: Int): LibraryEntry? {
        val contentId = media.ids.contentId() ?: return null
        val listed = addedAtEpochMs.takeIf { it > 0L } ?: watchedAtEpochMs
        return LibraryEntry(
            id = contentId,
            type = media.contentType,
            name = media.displayTitle(),
            poster = media.posterUrl(),
            background = media.backdropUrl(),
            logo = null,
            description = null,
            releaseInfo = media.year?.toString(),
            imdbRating = null,
            genres = media.genres,
            addonBaseUrl = null,
            listKeys = setOf(listKey),
            listRanks = mapOf(listKey to position),
            listedAt = listed,
            imdbId = media.ids.imdb,
            tmdbId = media.ids.tmdb?.takeIf { it <= Int.MAX_VALUE }?.toInt(),
            rawPosterUrl = media.posterUrl(),
            trackingProviderId = WeTrakrConfig.PROVIDER_ID,
            trackingProviderItemId = media.providerItemId(),
            trackingSourceUrl = WeTrakrConfig.WEBSITE_URL
        )
    }

    companion object {
        val Empty = WeTrakrProjection(WeTrakrSyncSnapshot(userId = 0L))
    }
}
