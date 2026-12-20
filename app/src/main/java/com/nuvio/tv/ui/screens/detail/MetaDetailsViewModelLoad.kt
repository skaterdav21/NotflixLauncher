package com.nuvio.tv.ui.screens.detail

import com.nuvio.tv.core.tmdb.withLocalizedTmdbText
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.RatingSource
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.filterNotNull
import android.util.Log
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.data.repository.AddonEpisodeAirDate
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.NextToWatch
import com.nuvio.tv.domain.model.isSeriesLikeType
import com.nuvio.tv.core.util.selectEpisodeReleaseValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import com.nuvio.tv.R
import com.nuvio.tv.ui.screens.detail.MetaDetailsViewModel.CachedMdbListRatings
import com.nuvio.tv.core.tmdb.fetchEpisodeEnrichment

internal fun MetaDetailsViewModel.loadMeta() {
    viewModelScope.launch {
        cancelCommentsRequests()
        val mdbListSettings = mdbListSettingsDataStore.settings.first()
        mdbListSettingsAtLoad = mdbListSettings
        val isMdbListActive = mdbListRepository.isAvailable(mdbListSettings)
        _uiState.update {
            it.copy(
                isLoading = true,
                error = null,
                episodeImdbRatings = emptyMap(),
                isEpisodeRatingsLoading = false,
                episodeRatingsError = null,
                mdbListRatings = null,
                isMdbListRatingsActive = isMdbListActive,
                tmdbRating = null,
                moreLikeThis = emptyList(),
                moreLikeThisSource = null,
                collection = emptyList(),
                collectionName = null,
                comments = emptyList(),
                commentsCurrentPage = 0,
                commentsPageCount = 0,
                isCommentsLoading = false,
                isCommentsLoadingMore = false,
                commentsError = null,
                shouldShowCommentsSection = false,
                commentsMode = CommentsMode.TITLE,
                commentsEpisodeTarget = null,
                selectedComment = null,
                isSharedTrailerOverlayVisible = false,
                isSharedTrailerLoading = false,
                sharedTrailerUrl = null,
                sharedTrailerAudioUrl = null,
                sharedTrailerErrorMessage = null,
                selectedSharedTrailer = null
            )
        }

        val metaLookupId = resolveMetaLookupId(itemId = itemId, itemType = itemType)
        // Update effective content ID as early as possible so watch-progress
        // observers use the canonical (usually IMDB) ID, not the navigation ID.
        if (metaLookupId != itemId) {
            _effectiveContentId.value = metaLookupId
        }
        val preferExternal = layoutPreferenceDataStore.preferExternalMetaAddonDetail.first()

        if (preferExternal) {
            // 1) Try meta addons first
            metaRepository.getMetaFromAllAddons(type = itemType, id = metaLookupId).collect { result ->
                when (result) {
                    is NetworkResult.Success -> {
                        applyMetaWithEnrichment(result.data)
                    }
                    is NetworkResult.Error -> {
                        // 2) Fallback: try originating addon if meta addons failed
                        val preferred = preferredAddonBaseUrl?.takeIf { it.isNotBlank() }
                        val preferredMeta: Meta? = preferred?.let { baseUrl ->
                            when (val fallbackResult = metaRepository.getMeta(addonBaseUrl = baseUrl, type = itemType, id = metaLookupId)
                                .first { it !is NetworkResult.Loading }) {
                                is NetworkResult.Success -> fallbackResult.data
                                else -> null
                            }
                        }

                        if (preferredMeta != null) {
                            applyMetaWithEnrichment(preferredMeta)
                        } else if (tryApplyTmdbFallbackMeta()) {
                            Unit
                        } else {
                            val errorMsg = buildMetaLoadErrorMessage(result.message, metaLookupId)
                            _uiState.update { it.copy(isLoading = false, error = errorMsg) }
                        }
                    }
                    NetworkResult.Loading -> {
                        _uiState.update { it.copy(isLoading = true) }
                    }
                }
            }
        } else {
            // Original: prefer catalog addon
            val preferred = preferredAddonBaseUrl?.takeIf { it.isNotBlank() }
            val preferredMeta: Meta? = preferred?.let { baseUrl ->
                when (val result = metaRepository.getMeta(addonBaseUrl = baseUrl, type = itemType, id = metaLookupId)
                    .first { it !is NetworkResult.Loading }) {
                    is NetworkResult.Success -> result.data
                    else -> null
                }
            }

            if (preferredMeta != null) {
                applyMetaWithEnrichment(preferredMeta)
            } else {
                metaRepository.getMetaFromAllAddons(type = itemType, id = metaLookupId).collect { result ->
                    when (result) {
                        is NetworkResult.Success -> {
                            applyMetaWithEnrichment(result.data)
                        }
                        is NetworkResult.Error -> {
                            if (!tryApplyTmdbFallbackMeta()) {
                                val errorMsg = buildMetaLoadErrorMessage(result.message, metaLookupId)
                                _uiState.update { it.copy(isLoading = false, error = errorMsg) }
                            }
                        }
                        NetworkResult.Loading -> {
                            _uiState.update { it.copy(isLoading = true) }
                        }
                    }
                }
            }
        }
    }
}
internal suspend fun MetaDetailsViewModel.tryApplyTmdbFallbackMeta(): Boolean {
    val tmdbId = itemId
        .takeIf { it.startsWith("tmdb:", ignoreCase = true) }
        ?.substringAfter(':')
        ?.substringBefore(':')
        ?.toIntOrNull()
        ?: return false
    val type = ContentType.fromString(itemType)
    val settings = tmdbSettingsDataStore.settings.first()
    val enrichment = tmdbMetadataService.fetchEnrichment(
        tmdbId = tmdbId.toString(),
        contentType = type,
        language = settings.language
    ) ?: return false
    val meta = Meta(
        id = itemId,
        type = type,
        rawType = itemType,
        name = enrichment.localizedTitle ?: enrichment.originalTitle
            ?: context.getString(R.string.detail_tmdb_fallback_title, tmdbId),
        poster = enrichment.poster,
        posterShape = com.nuvio.tv.domain.model.PosterShape.POSTER,
        background = enrichment.backdrop,
        logo = enrichment.logo,
        description = enrichment.description,
        releaseInfo = enrichment.releaseInfo,
        status = enrichment.status,
        imdbRating = enrichment.rating?.toFloat(),
        // M57: this fallback meta is built from TMDB's vote_average.
        ratingSource = RatingSource.TMDB,
        genres = enrichment.genres,
        runtime = enrichment.runtimeMinutes?.toString(),
        director = enrichment.director,
        writer = enrichment.writer,
        cast = enrichment.castMembers.map { it.name },
        castMembers = enrichment.castMembers,
        videos = emptyList(),
        productionCompanies = enrichment.productionCompanies,
        networks = enrichment.networks,
        ageRating = enrichment.ageRating,
        country = enrichment.countries?.joinToString(", "),
        awards = null,
        language = enrichment.language,
        links = emptyList(),
        // Honor the "Disable Trailers in TMDB Enrichment" toggle even on
        // this synthetic fallback meta (issue #1647). The main enrichment
        // merge at the bottom of applyMetaWithEnrichment already gates on
        // settings.useTrailers; without the same gate here, the fallback
        // path would smuggle TMDB trailers in unconditionally.
        trailers = if (settings.useTrailers) enrichment.trailers else emptyList()
    )
    applyMetaWithEnrichment(meta)
    return true
}
internal suspend fun MetaDetailsViewModel.resolveMetaLookupId(itemId: String, itemType: String): String {
    val raw = itemId.trim()
    if (!raw.startsWith("tmdb:", ignoreCase = true)) return raw

    val tmdbNumericId = raw
        .substringAfter(':', missingDelimiterValue = "")
        .substringBefore(':')
        .toIntOrNull()
        ?: return raw

    // Use a short timeout so a blocked TMDB API doesn't stall the detail screen.
    return kotlinx.coroutines.withTimeoutOrNull(5_000L) {
        tmdbService.tmdbToImdb(tmdbNumericId, itemType)
    }
        ?.takeIf { it.isNotBlank() }
        ?: raw
}
internal fun MetaDetailsViewModel.buildMetaLoadErrorMessage(originalMessage: String?, lookupId: String): String {
    val base = originalMessage ?: "Failed to load metadata"
    return "$base\n\nID: $lookupId"
}
internal fun MetaDetailsViewModel.syncEffectiveContentId(meta: Meta) {
    if (meta.id.isNotBlank() && meta.id != itemId) {
        val currentIsImdb = _effectiveContentId.value.startsWith("tt")
        val newIsImdb = meta.id.startsWith("tt")
        if (!currentIsImdb || newIsImdb) {
            _effectiveContentId.value = meta.id
        }
    }
}
internal fun MetaDetailsViewModel.applyMeta(
    meta: Meta,
    initialNextToWatch: NextToWatch?,
    cachedMdbListRatings: CachedMdbListRatings?
) {
    // Update the effective content ID so watch-progress observers pick up
    // the canonical ID (e.g. IMDB "tt0396375") instead of the navigation ID
    // (which may be "tmdb:13836").  Don't downgrade from an IMDB ID to a
    // less canonical one (e.g. tmdb:) — Trakt stores progress under IMDB.
    syncEffectiveContentId(meta)

    val seasons = if (meta.apiType.equals("tv", ignoreCase = true)) {
        meta.videos
            .filter { it.season != null || it.episode != null }
            .map { it.season ?: 0 }
            .distinct()
            .sorted()
    } else {
        meta.videos
            .mapNotNull { it.season }
            .distinct()
            .sorted()
            .ifEmpty {
                // For "other" type content videos lack season/episode numbers.
                // Treat them as a single virtual season so the episodes UI can display them.
                if (meta.videos.isNotEmpty()) listOf(1) else emptyList()
            }
    }

    val defaultEpisodeSeason = findPreferredDefaultEpisode(meta)?.season
    // Prefer addon-specified default episode season, otherwise first regular season (> 0), fallback to season 0 (specials)
    val selectedSeason = defaultEpisodeSeason
        ?.takeIf { it in seasons }
        ?: seasons.firstOrNull { it > 0 }
        ?: seasons.firstOrNull()
        ?: 1
    val episodesForSeason = getEpisodesForSeason(meta, selectedSeason)

    _uiState.update {
        // If nextToWatch already set a season (from pre-computed remap), prefer it
        // over the default season selection.
        val effectiveNextToWatch = initialNextToWatch ?: it.nextToWatch
        val effectiveSeason = effectiveNextToWatch?.nextSeason
            ?.takeIf { s -> s in seasons }
            ?: selectedSeason
        val effectiveEpisodes = if (effectiveSeason != selectedSeason) {
            getEpisodesForSeason(meta, effectiveSeason)
        } else {
            episodesForSeason
        }
        it.copy(
            isLoading = false,
            meta = meta,
            seasons = seasons,
            selectedSeason = effectiveSeason,
            episodesForSeason = effectiveEpisodes,
            nextToWatch = effectiveNextToWatch,
            error = null,
            commentsEpisodeTarget = null,
            shouldShowCommentsSection = traktCommentsEnabled && traktAuthenticated && supportsComments(meta),
            mdbListRatings = cachedMdbListRatings?.ratings ?: it.mdbListRatings,
            mdbListRatingOrder = cachedMdbListRatings?.order ?: it.mdbListRatingOrder
        )
    }

    // Calculate next to watch after meta is loaded
    reevaluateSeriesWatchedBadge()

    // Start fetching trailer after meta is loaded
    fetchTrailerUrl()
    scheduleSpeculativeStreamPrewarm()

    if (traktCommentsEnabled && traktAuthenticated && supportsComments(meta)) {
        loadComments(meta)
    }
}
internal suspend fun MetaDetailsViewModel.applyMetaWithEnrichment(meta: Meta) {
    if (!isServerItem) loadMoreLikeThisAsync(meta)
    val enriched = (if (isServerItem) meta else enrichMeta(meta)).let { m ->
        // Episodes an add-on dates by day only: the Calendar's air time, so the dates agree with Home and the Calendar.
        m.copy(videos = m.videos.map { v ->
            val r = com.nuvio.tv.livetv.calendar.CalendarHomeFeed.releaseFor(m.id, v.season, v.episode, v.released)
            if (r == v.released) v else v.copy(released = r)
        })
    }

    syncEffectiveContentId(enriched)
    val cachedNextToWatch = metaDetailsSessionState.getNextToWatch(
        profileId = profileManager.activeProfileId.value,
        progressSource = traktSettingsDataStore.watchProgressSource.value.name,
        contentId = _effectiveContentId.value,
        contentType = enriched.apiType
    )?.resolveForMeta(enriched)

    // Home rows usually fetched this title's ratings already. Showing them with the meta avoids a second
    // layout and draw of the hero when they would land a moment later, which froze a playing trailer.
    val cachedMdbListRatings = if (isServerItem) null else cachedMdbListRatings(enriched)
    applyMeta(
        meta = withHandoffTrailer(enriched),
        initialNextToWatch = cachedNextToWatch,
        cachedMdbListRatings = cachedMdbListRatings
    )

    val contentId = _effectiveContentId.value

    // Ratings don't depend on watch progress, so start them before the remote
    // progress wait below, which can take long or never finish if the sync keeps failing.
    if (!isServerItem) {
        loadEpisodeRatingsAsync(enriched)
        if (cachedMdbListRatings == null) viewModelScope.launch { loadMDBListRatings(enriched) }
    }

        // The resolved profile's episodes: until it is resolved the active profile is the default 1.
        profileManager.activeProfileReady.first { it }
        // Wait for that profile's remote progress provider (Simkl/Trakt) to finish its initial load: the one
        // its own settings resolve to, not a provider still left from the default or previous profile.
        val episodesProfileId = profileManager.activeProfileId.flatMapLatest { profileId ->
            watchProgressRepository.observeRemoteProgressLoaded(profileId).map { loaded -> profileId.takeIf { loaded } }
        }.filterNotNull().first()

    // After remote is loaded, getAllEpisodeProgress may start with an onStart{emptyMap()}
    // then emit real data. Take the first non-empty emission, or fallback to empty after timeout.
    val progressDeferred = viewModelScope.async {
        val flow = watchProgressRepository.getAllEpisodeProgress(contentId, episodesProfileId)
        // Try to get a non-empty result within 150ms; fall back to whatever is available.
        withTimeoutOrNull(150L) {
            flow.first { it.isNotEmpty() }
        } ?: flow.first()
    }
    val watchedDeferred = viewModelScope.async {
        watchedItemsPreferences.getWatchedEpisodesForContent(contentId, episodesProfileId).first()
    }
    val progressMap = progressDeferred.await()
    val watchedEpisodes = watchedDeferred.await()
    val precomputedNextToWatch = computeNextToWatch(enriched, progressMap, watchedEpisodes)
    updateNextToWatch(precomputedNextToWatch)
}
internal fun MetaDetailsViewModel.cachedMdbListRatings(meta: Meta): CachedMdbListRatings? {
    val settings = mdbListSettingsAtLoad ?: return null
    val result = mdbListRepository.cachedRatingsForMeta(
        meta = meta,
        fallbackItemId = itemId,
        fallbackItemType = itemType,
        settings = settings
    ) ?: return null
    return CachedMdbListRatings(result.ratings, settings.enabledRatingOrder())
}
internal suspend fun MetaDetailsViewModel.loadMDBListRatings(meta: Meta) {
    val settings = mdbListSettingsDataStore.settings.first()
    val isMdbListActive = mdbListRepository.isAvailable(settings)
    val ratingsResult = runCatching {
        mdbListRepository.getRatingsForMeta(
            meta = meta,
            fallbackItemId = itemId,
            fallbackItemType = itemType
        )
    }.getOrNull()

    _uiState.update { state ->
        state.copy(
            mdbListRatings = ratingsResult?.ratings,
            mdbListRatingOrder = settings.enabledRatingOrder(),
            isMdbListRatingsActive = isMdbListActive
        )
    }
}
internal fun MetaDetailsViewModel.loadEpisodeRatingsAsync(meta: Meta) {
    episodeRatingsJob?.cancel()

    val isSeries = meta.type == ContentType.SERIES || meta.type == ContentType.TV || isSeriesLikeType(meta.apiType)
    if (!isSeries) {
        _uiState.update {
            it.copy(
                episodeImdbRatings = emptyMap(),
                isEpisodeRatingsLoading = false,
                episodeRatingsError = null
            )
        }
        return
    }

    episodeRatingsJob = viewModelScope.launch {
        _uiState.update {
            it.copy(
                episodeImdbRatings = emptyMap(),
                isEpisodeRatingsLoading = true,
                episodeRatingsError = null
            )
        }

        // Ratings the addon supplied on meta.videos[].rating. The repository below
        // still wins wherever it has an entry.
        val addonRatings: Map<Pair<Int, Int>, Double> = meta.videos.mapNotNull { video ->
            val season = video.season ?: return@mapNotNull null
            val episode = video.episode ?: return@mapNotNull null
            val rating = video.rating ?: return@mapNotNull null
            (season to episode) to rating
        }.toMap()

        try {
            val tmdbContentType = resolveTmdbContentType(meta)
            if (tmdbContentType !in listOf(ContentType.SERIES, ContentType.TV)) {
                _uiState.update {
                    it.copy(
                        episodeImdbRatings = addonRatings,
                        isEpisodeRatingsLoading = false,
                        episodeRatingsError = null
                    )
                }
                return@launch
            }

            val tmdbLookupType = tmdbContentType.toApiString()
            val tmdbIdString = tmdbService.ensureTmdbId(meta.id, tmdbLookupType, fallbackImdbId = meta.imdbId)
                ?: tmdbService.ensureTmdbId(itemId, itemType, fallbackImdbId = meta.imdbId)
            val tmdbId = tmdbIdString?.toIntOrNull()
            val imdbId = extractImdbId(meta.id) ?: extractImdbId(itemId) ?: meta.imdbId

            if (tmdbId == null && imdbId == null) {
                _uiState.update { state ->
                    if (state.meta == null || state.meta.id != meta.id) {
                        state
                    } else {
                        state.copy(
                            episodeImdbRatings = addonRatings,
                            isEpisodeRatingsLoading = false,
                            episodeRatingsError = if (addonRatings.isEmpty()) {
                                localizedContext.getString(R.string.ratings_unavailable)
                            } else {
                                null
                            }
                        )
                    }
                }
                return@launch
            }

            val expectedEpisodes = meta.videos.mapNotNull { video ->
                val s = video.season?.takeIf { it > 0 } ?: return@mapNotNull null
                val e = video.episode?.takeIf { it > 0 } ?: return@mapNotNull null
                s to e
            }.toSet()
            val ratings = imdbEpisodeRatingsRepository.getEpisodeRatings(
                imdbId = imdbId,
                tmdbId = tmdbId,
                addonEpisodes = meta.videos.map { AddonEpisodeAirDate(it.season, it.episode, it.released) },
                expectedEpisodes = expectedEpisodes
            )

            _uiState.update { state ->
                if (state.meta == null || state.meta.id != meta.id) {
                    state
                } else {
                    state.copy(
                        episodeImdbRatings = addonRatings + ratings,
                        isEpisodeRatingsLoading = false,
                        episodeRatingsError = null
                    )
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "Failed to load episode ratings for ${meta.id}: ${error.message}")
            _uiState.update { state ->
                if (state.meta == null || state.meta.id != meta.id) {
                    state
                } else {
                    state.copy(
                        episodeImdbRatings = addonRatings,
                        isEpisodeRatingsLoading = false,
                        episodeRatingsError = if (addonRatings.isEmpty()) {
                            localizedContext.getString(R.string.ratings_load_error)
                        } else {
                            null
                        }
                    )
                }
            }
        }
    }
}
internal suspend fun MetaDetailsViewModel.enrichMeta(meta: Meta): Meta {
    val settings = tmdbSettingsDataStore.settings.first()
    if (!settings.enabled) return meta

    val tmdbContentType = resolveTmdbContentType(meta)
    val tmdbLookupType = tmdbContentType.toApiString()
    val tmdbId = tmdbService.ensureTmdbId(meta.id, tmdbLookupType, fallbackImdbId = meta.imdbId)
        ?: tmdbService.ensureTmdbId(itemId, itemType, fallbackImdbId = meta.imdbId)
        ?: return meta

    val isSeries = isSeriesLikeType(meta.apiType)
    val needsEpisodes = (settings.useEpisodes || settings.useSeasonPosters) && isSeries

    // Fetch main enrichment and episode enrichment in parallel.
    val (enrichment, episodeMap) = coroutineScope {
        val main = async(Dispatchers.IO) {
            tmdbMetadataService.fetchEnrichment(
                tmdbId = tmdbId,
                contentType = tmdbContentType,
                language = settings.language
            )
        }
        val episodes = if (needsEpisodes) {
            async(Dispatchers.IO) {
                val seasonNumbers = meta.videos.mapNotNull { it.season }.distinct()
                tmdbMetadataService.fetchEpisodeEnrichment(
                    tmdbId = tmdbId,
                    seasonNumbers = seasonNumbers,
                    language = settings.language
                )
            }
        } else null
        main.await() to episodes?.await()
    }

    var updated = meta

    if (enrichment != null && settings.useArtwork) {
        updated = updated.copy(
            background = enrichment.backdrop ?: updated.background,
            logo = enrichment.logo ?: updated.logo
        )
    }

    if (enrichment != null && settings.useBasicInfo) {
        // M61: the same localized title and synopsis the home cards show.
        updated = updated.withLocalizedTmdbText(enrichment)
        if (enrichment.genres.isNotEmpty()) {
            updated = updated.copy(genres = enrichment.genres)
        }
    }

    // Store TMDB rating separately so it can be shown with its own icon on the details screen.
    if (enrichment?.rating != null && settings.useBasicInfo) {
        _uiState.update { it.copy(tmdbRating = enrichment.rating.toFloat()) }
    }

    if (enrichment != null && settings.useDetails) {
        updated = updated.copy(
            runtime = enrichment.runtimeMinutes?.toString() ?: updated.runtime,
            status = enrichment.status ?: updated.status,
            ageRating = enrichment.ageRating ?: updated.ageRating,
            country = enrichment.countries?.joinToString(", ") ?: updated.country,
            language = enrichment.language ?: updated.language
        )
    }

    if (enrichment != null && settings.useCredits) {
        val peopleCredits = buildList {
            addAll(enrichment.directorMembers)
            addAll(enrichment.writerMembers)
            addAll(enrichment.castMembers)
        }
            .filter { it.name.isNotBlank() }
            .distinctBy { it.tmdbId ?: (it.name.lowercase() + "|" + (it.character ?: "")) }

        if (peopleCredits.isNotEmpty()) {
            updated = updated.copy(
                castMembers = peopleCredits,
                cast = enrichment.castMembers.takeIf { it.isNotEmpty() }?.map { it.name } ?: updated.cast
            )
        }
        updated = updated.copy(
            director = if (enrichment.director.isNotEmpty()) enrichment.director else updated.director,
            writer = if (enrichment.writer.isNotEmpty()) enrichment.writer else updated.writer
        )
    }

    if (enrichment != null && settings.useProductions && enrichment.productionCompanies.isNotEmpty()) {
        updated = updated.copy(productionCompanies = enrichment.productionCompanies)
    }

    if (enrichment != null && settings.useNetworks && enrichment.networks.isNotEmpty()) {
        updated = updated.copy(networks = enrichment.networks)
    }

    if (enrichment != null && settings.useTrailers && enrichment.trailers.isNotEmpty()) {
        val mergedTrailers = mergeTrailers(
            existing = updated.trailers,
            incoming = enrichment.trailers
        )
        if (mergedTrailers.isNotEmpty()) {
            updated = updated.copy(
                trailers = mergedTrailers,
                trailerYtIds = mergedTrailers.mapNotNull { it.ytId }.distinct(),
                trailerUrls = mergedTrailers.mapNotNull { it.url }.distinct()
            )
        }
    }

    if (!episodeMap.isNullOrEmpty()) {
        updated = updated.copy(
            videos = meta.videos.map { video ->
                val key = if (video.season != null && video.episode != null) video.season to video.episode else null
                val ep = key?.let { episodeMap[it] }
                video.copy(
                    title = if (settings.useEpisodes) ep?.title ?: video.title else video.title,
                    overview = if (settings.useEpisodes) ep?.overview ?: video.overview else video.overview,
                    released = selectEpisodeReleaseValue(
                        addonReleased = video.released,
                        tmdbAirDate = ep?.airDate,
                        useTmdbReleaseDates = false
                    ),
                    thumbnail = if (settings.useEpisodes) ep?.thumbnail ?: video.thumbnail else video.thumbnail,
                    runtime = if (settings.useEpisodes) ep?.runtimeMinutes ?: video.runtime else video.runtime,
                    seasonPoster = if (settings.useSeasonPosters) ep?.seasonPoster ?: video.seasonPoster else video.seasonPoster
                )
            }
        )
    }

    if (enrichment?.collectionId != null) {
        loadCollectionAsync(enrichment.collectionId, enrichment.collectionName, settings)
    }

    return updated
}
internal fun MetaDetailsViewModel.resolveTmdbContentType(meta: Meta): ContentType {
    val fromRoute = parseApiTypeToContentType(itemType)
    if (fromRoute != null) return fromRoute

    val fromMetaApi = parseApiTypeToContentType(meta.apiType)
    if (fromMetaApi != null) return fromMetaApi

    return when (meta.type) {
        ContentType.SERIES, ContentType.TV -> ContentType.SERIES
        ContentType.MOVIE -> ContentType.MOVIE
        else -> ContentType.MOVIE
    }
}
internal fun MetaDetailsViewModel.parseApiTypeToContentType(apiType: String?): ContentType? {
    val normalized = apiType?.trim()?.lowercase().orEmpty()
    return when (normalized) {
        "movie", "film" -> ContentType.MOVIE
        "series", "tv", "show", "tvshow", "anime" -> ContentType.SERIES
        else -> null
    }
}
