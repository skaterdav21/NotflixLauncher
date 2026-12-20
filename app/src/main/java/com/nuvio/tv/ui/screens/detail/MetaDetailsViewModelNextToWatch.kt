package com.nuvio.tv.ui.screens.detail

import androidx.lifecycle.viewModelScope
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.NextToWatch
import com.nuvio.tv.domain.model.Video
import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.domain.model.isSeriesLikeType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import com.nuvio.tv.R

internal fun MetaDetailsViewModel.selectEntryEpisodeSeason(season: Int) {
    selectSeason(season, SeasonSelectionMode.ENTRY_EPISODE)
}

internal fun MetaDetailsViewModel.selectSeason(season: Int, mode: SeasonSelectionMode = SeasonSelectionMode.MANUAL) {
    val meta = _uiState.value.meta ?: return
    seasonSelectionMode = mode
    val episodes = getEpisodesForSeason(meta, season)
    _uiState.update {
        it.copy(
            selectedSeason = season,
            episodesForSeason = episodes
        )
    }
}
internal fun MetaDetailsViewModel.getEpisodesForSeason(meta: Meta, season: Int): List<Video> {
    val videos = meta.videos
    if (meta.apiType.equals("tv", ignoreCase = true)) {
        // Match Mobile's groupedEpisodesForDisplay: ignore unnumbered EPG
        // rows and group videos without a season under specials (season 0).
        return videos
            .filter { it.season != null || it.episode != null }
            .filter { (it.season ?: 0) == season }
            .map { if (it.season == null) it.copy(season = 0) else it }
            .sortedBy { it.episode }
    }
    val filtered = videos.filter { it.season == season }
    if (filtered.isNotEmpty()) return filtered.sortedBy { it.episode }
    // Fallback: if no videos match the season (e.g. "other" type with
    // null seasons), return all videos with synthetic season/episode
    // numbers so the episode UI can track watched state.
    if (videos.isNotEmpty() && videos.all { it.season == null }) {
        return videos.mapIndexed { index, video ->
            video.copy(season = 1, episode = index + 1)
        }
    }
    return emptyList()
}
internal fun MetaDetailsViewModel.reevaluateSeriesWatchedBadge() {
    val badge = currentSeriesWatchedBadge() ?: return
    // The saved badge ids change once the profile is resolved and its ids are loaded, from the
    // episodes as they are then; a newer call replaces this one.
    seriesBadgeSync.sync { currentSeriesWatchedBadge() }
    _uiState.update { state ->
        if (state.isMovieWatched == badge.allWatched) state else state.copy(isMovieWatched = badge.allWatched)
    }
}

/** The series' badge from the episodes Details shows now, or null when it is not a series with episodes. */
internal fun MetaDetailsViewModel.currentSeriesWatchedBadge(): SeriesWatchedBadge? {
    val contentId = _effectiveContentId.value
    val meta = _uiState.value.meta ?: return null
    if (!isSeriesLikeType(meta.apiType)) return null

    val episodes = meta.watchableEpisodes()
    if (episodes.isEmpty()) return null

    val watchedEpisodes = _uiState.value.watchedEpisodes
    val progressMap = _uiState.value.episodeProgressMap

    val allWatched = episodes.all { video ->
        val key = video.season!! to video.episode!!
        key in watchedEpisodes || progressMap[key]?.isCompleted() == true
    }

    val allIds = buildSet {
        add(contentId)
        meta.id.takeIf { it.isNotBlank() && it != contentId }?.let { add(it) }
        itemId.takeIf { it.isNotBlank() && it != contentId }?.let { add(it) }
    }
    // Both inputs must come from one profile; until both have been read, the badge belongs to none.
    val episodesProfileId = watchedEpisodesProfileId?.takeIf { it == episodeProgressProfileId }
    return SeriesWatchedBadge(allIds, allWatched, episodesProfileId)
}
private var shownLocaleTag = com.nuvio.tv.LocaleCache.localeTag
private var trailerAppLanguage: String? = null

/** The play button keeps its resolved text; rebuild it when the app language changed with this page open. */
fun notifyLocaleChanged(appLanguage: String? = null) {
    val tag = com.nuvio.tv.LocaleCache.localeTag
    if (tag != shownLocaleTag) {
        shownLocaleTag = tag
        calculateNextToWatch()
    }
    if (trailerAppLanguage != appLanguage) {
        trailerAppLanguage = appLanguage
        idleTimerJob?.cancel()
        trailerHasPlayed = false
        _uiState.update { it.copy(trailerUrl = null, trailerAudioUrl = null) }
        fetchTrailerUrl()
    }
}

internal fun MetaDetailsViewModel.calculateNextToWatch() {
    refreshRewatchEpisodes()
    val meta = _uiState.value.meta ?: return
    val progressMap = _uiState.value.episodeProgressMap
    val watchedEpisodes = _uiState.value.watchedEpisodes
    val isSeries = isSeriesLikeType(meta.apiType)

    // Don't override an existing nextToWatch with a computation from empty progress data.
    // The inline computation in applyMetaWithEnrichment reads directly from the repo
    // and may have better data than the UI state observer at this point.
    if (isSeries && progressMap.isEmpty() && watchedEpisodes.isEmpty() && _uiState.value.nextToWatch != null) {
        return
    }

    nextToWatchJob?.cancel()

    nextToWatchJob = viewModelScope.launch {
        val nextToWatch = computeNextToWatch(meta, progressMap, watchedEpisodes)
        updateNextToWatch(nextToWatch)
    }
}
/**
 * The last completed canonical mark, by time, or null when there is none.
 *
 * A mark inside the run and a mark past it both carry the time of the viewing, so the newest mark
 * is what tells the run where the user is now. The local watched items cover batch marks that
 * have not reached the progress map yet, and the progress map covers playback marks.
 */
internal suspend fun MetaDetailsViewModel.latestCompletedCanonicalMark(
    progressMap: Map<Pair<Int, Int>, WatchProgress>,
): Triple<Int, Int, Long>? {
    val marks = buildMap<Pair<Int, Int>, Long> {
        watchedItemsPreferences.getWatchedEpisodesWithTimestamps(_effectiveContentId.value)
            .first()
            .forEach { (position, watchedAt) -> put(position, watchedAt) }
        progressMap.values.forEach { progress ->
            val season = progress.season ?: return@forEach
            val episode = progress.episode ?: return@forEach
            if (!progress.isCompleted()) return@forEach
            val position = season to episode
            put(position, maxOf(get(position) ?: 0L, progress.lastWatched))
        }
    }
    val latest = marks.maxByOrNull { (_, watchedAt) -> watchedAt } ?: return null
    return Triple(latest.key.first, latest.key.second, latest.value)
}
internal suspend fun MetaDetailsViewModel.computeNextToWatch(
    meta: Meta,
    progressMap: Map<Pair<Int, Int>, WatchProgress> = emptyMap(),
    watchedEpisodes: Set<Pair<Int, Int>> = emptySet()
): NextToWatch {
    val isSeries = isSeriesLikeType(meta.apiType)

    if (!isSeries) {
        val progress = watchProgressRepository.getProgress(_effectiveContentId.value).first()
        return if (progress != null && shouldResumeProgress(progress)) {
            NextToWatch(
                watchProgress = progress,
                isResume = true,
                nextVideoId = meta.id,
                nextSeason = null,
                nextEpisode = null,
                displayText = localizedContext.getString(R.string.detail_btn_resume)
            )
        } else {
            NextToWatch(
                watchProgress = null,
                isResume = false,
                nextVideoId = meta.id,
                nextSeason = null,
                nextEpisode = null,
                displayText = localizedContext.getString(R.string.detail_btn_play)
            )
        }
    }

    val allEpisodes = meta.videos
        .filter { it.season != null && it.episode != null }
        .filter { it.available != false }
        .sortedWith(compareBy({ it.season }, { it.episode }))

    if (allEpisodes.isEmpty()) {
        return NextToWatch(
            watchProgress = null,
            isResume = false,
            nextVideoId = meta.id,
            nextSeason = null,
            nextEpisode = null,
            displayText = localizedContext.getString(R.string.detail_btn_play)
        )
    }

    val nonSpecialEpisodes = allEpisodes.filter { (it.season ?: 0) > 0 }
    val episodePool = if (nonSpecialEpisodes.isNotEmpty()) nonSpecialEpisodes else allEpisodes

    // A rewatch run the user is following decides where Play goes while the canonical watch has
    // not moved past the run's next step. A local mark of that step is part of the run and moves
    // it forward, while an episode the user watched further after the run retires it. When the
    // run has no episode after it, or the account holds no run for this series, the canonical
    // position decides exactly as it does without a run.
    val rewatchRun = rewatchRunFor(meta.id) ?: rewatchRunFor(_effectiveContentId.value)
    if (rewatchRun != null) {
        val showUnairedNextUp = layoutPreferenceDataStore.showUnairedNextUp.first()
        val expectedNext = nextEpisodeAfterRun(
            episodes = episodePool,
            run = rewatchRun,
            showUnairedNextUp = showUnairedNextUp,
        )
        val latestMark = latestCompletedCanonicalMark(progressMap)
        val action = rewatchRun.playActionFor(
            expectedNextSeason = expectedNext?.season,
            expectedNextEpisode = expectedNext?.episode,
            latestMarkSeason = latestMark?.first,
            latestMarkEpisode = latestMark?.second,
            latestMarkedAtEpochMs = latestMark?.third ?: 0L,
        )
        val runEpisode = when (action) {
            RewatchPlayAction.KEEP -> expectedNext
            RewatchPlayAction.ADVANCE -> expectedNext?.let { next ->
                val advancedRun = rewatchRun.copy(
                    seasonNumber = next.season ?: rewatchRun.seasonNumber,
                    episodeNumber = next.episode ?: rewatchRun.episodeNumber,
                    markedAtEpochMs = latestMark?.third ?: rewatchRun.markedAtEpochMs,
                )
                nextEpisodeAfterRun(episodePool, advancedRun, showUnairedNextUp)
            }
            RewatchPlayAction.REJECT -> null
        }
        if (runEpisode != null) {
            // Starting the run's next episode does not throw away the position the user already
            // reached in it: the player resumes from there, and the button says so.
            val runProgress = runEpisode.season?.let { season ->
                runEpisode.episode?.let { episode -> progressMap[season to episode] }
            }?.takeIf { progress -> shouldResumeProgress(progress) }
            return NextToWatch(
                watchProgress = runProgress,
                isResume = runProgress != null,
                nextVideoId = runEpisode.id,
                nextSeason = runEpisode.season,
                nextEpisode = runEpisode.episode,
                displayText = if (runProgress != null) {
                    localizedContext.getString(
                        R.string.detail_btn_resume_episode,
                        runEpisode.season,
                        runEpisode.episode
                    )
                } else {
                    localizedContext.getString(
                        R.string.detail_btn_next_episode,
                        runEpisode.season,
                        runEpisode.episode
                    )
                }
            )
        }
    }

    val useFurthestEpisode = layoutPreferenceDataStore.nextUpFromFurthestEpisode.first()
    val latestSeriesProgress = if (useFurthestEpisode) {
        // When using furthest episode mode, consider both progressMap entries
        // AND watchedEpisodes (batch marks) to find the furthest watched episode.
        val furthestFromProgress = progressMap.values
            .filter { it.isCompleted() || shouldResumeProgress(it) }
            .maxWithOrNull(
                compareBy<WatchProgress> { it.season ?: 0 }
                    .thenBy { it.episode ?: 0 }
            )
        val furthestFromWatched = watchedEpisodes
            .maxWithOrNull(compareBy<Pair<Int, Int>> { it.first }.thenBy { it.second })
            ?.let { (s, e) ->
                // Only use watchedEpisodes entry if it's further than progressMap
                val progressFurthest = furthestFromProgress?.let { (it.season ?: 0) to (it.episode ?: 0) }
                if (progressFurthest == null || s > progressFurthest.first || (s == progressFurthest.first && e > progressFurthest.second)) {
                    episodePool.firstOrNull { it.season == s && it.episode == e }?.let { video ->
                        WatchProgress(
                            contentId = _effectiveContentId.value,
                            contentType = "series",
                            name = "",
                            poster = null, backdrop = null, logo = null,
                            videoId = video.id,
                            season = video.season,
                            episode = video.episode,
                            episodeTitle = video.title,
                            position = 1L, duration = 1L,
                            lastWatched = System.currentTimeMillis(),
                            progressPercent = 100f
                        )
                    }
                } else null
            }
        furthestFromWatched ?: furthestFromProgress
    } else {
        progressMap.values
            .sortedWith(
                compareByDescending<WatchProgress> { it.lastWatched }
                    .thenByDescending { it.season ?: 0 }
                    .thenByDescending { it.episode ?: 0 }
            )
            .firstOrNull()
    }
    val effectiveLatestProgress = latestSeriesProgress ?: run {
        if (watchedEpisodes.isEmpty()) null
        else {
            val watchedWithTimestamps = watchedItemsPreferences
                .getWatchedEpisodesWithTimestamps(_effectiveContentId.value)
                .first()
            val highest = watchedWithTimestamps.entries
                .maxWithOrNull(compareBy<Map.Entry<Pair<Int, Int>, Long>> { it.value }
                    .thenBy { it.key.first }
                    .thenBy { it.key.second })
            highest?.let { (key, watchedAt) ->
                val (s, e) = key
                episodePool.firstOrNull { it.season == s && it.episode == e }?.let { video ->
                    WatchProgress(
                        contentId = _effectiveContentId.value,
                        contentType = "series",
                        name = "",
                        poster = null, backdrop = null, logo = null,
                        videoId = video.id,
                        season = video.season,
                        episode = video.episode,
                        episodeTitle = video.title,
                        position = 1L, duration = 1L,
                        lastWatched = watchedAt,
                        progressPercent = 100f
                    )
                }
            }
        }
    }
    val defaultEpisode = findPreferredDefaultEpisode(meta)?.takeIf { preferred ->
        episodePool.any { it.id == preferred.id }
    }

    return buildNextToWatchFromLatestProgress(
        latestProgress = effectiveLatestProgress,
        episodes = episodePool,
        fallbackProgressMap = progressMap,
        watchedEpisodes = watchedEpisodes,
        metaId = meta.id,
        defaultEpisode = defaultEpisode,
        isRewatchMode = !useFurthestEpisode
    )
}
internal fun MetaDetailsViewModel.buildNextToWatchFromLatestProgress(
    latestProgress: WatchProgress?,
    episodes: List<Video>,
    fallbackProgressMap: Map<Pair<Int, Int>, WatchProgress>,
    watchedEpisodes: Set<Pair<Int, Int>> = emptySet(),
    metaId: String,
    defaultEpisode: Video? = null,
    isRewatchMode: Boolean = false
): NextToWatch {
    if (episodes.isEmpty()) {
        return NextToWatch(
            watchProgress = null,
            isResume = false,
            nextVideoId = metaId,
            nextSeason = null,
            nextEpisode = null,
            displayText = localizedContext.getString(R.string.detail_btn_play)
        )
    }

    val anchoredProgress = resolveNextToWatchLatestProgress(
        latestProgress = latestProgress,
        progressEntries = fallbackProgressMap.values,
        isResumable = ::shouldResumeProgress
    )

    if (anchoredProgress?.season != null && anchoredProgress.episode != null) {
        val season = anchoredProgress.season
        val episode = anchoredProgress.episode
        val matchedIndex = episodes.indexOfFirst { it.season == season && it.episode == episode }

        if (shouldResumeProgress(anchoredProgress)) {
            val matchedEpisode = if (matchedIndex >= 0) episodes[matchedIndex] else null
            return NextToWatch(
                watchProgress = anchoredProgress,
                isResume = true,
                nextVideoId = matchedEpisode?.id ?: anchoredProgress.videoId,
                nextSeason = season,
                nextEpisode = episode,
                displayText = localizedContext.getString(R.string.detail_btn_resume_episode, season, episode)
            )
        }

        if (anchoredProgress.isCompleted() && matchedIndex >= 0) {
            if (isRewatchMode) {
                // In rewatch mode, simply take the next episode regardless of watched state
                val next = episodes.getOrNull(matchedIndex + 1)
                if (next != null) {
                    return NextToWatch(
                        watchProgress = null,
                        isResume = false,
                        nextVideoId = next.id,
                        nextSeason = next.season,
                        nextEpisode = next.episode,
                        displayText = localizedContext.getString(R.string.detail_btn_next_episode, next.season, next.episode)
                    )
                }
            } else {
                // Normal mode: skip already watched episodes
                val nextUnwatched = episodes.subList(matchedIndex + 1, episodes.size)
                    .firstOrNull { candidate ->
                        val s = candidate.season ?: return@firstOrNull true
                        val e = candidate.episode ?: return@firstOrNull true
                        val progress = fallbackProgressMap[s to e]
                        val isWatched = progress?.isCompleted() == true || (s to e) in watchedEpisodes
                        !isWatched
                    }
                if (nextUnwatched != null) {
                    return NextToWatch(
                        watchProgress = null,
                        isResume = false,
                        nextVideoId = nextUnwatched.id,
                        nextSeason = nextUnwatched.season,
                        nextEpisode = nextUnwatched.episode,
                        displayText = localizedContext.getString(R.string.detail_btn_next_episode, nextUnwatched.season, nextUnwatched.episode)
                    )
                }
            }
        }
    }

    var resumeEpisode: Video? = null
    var resumeProgress: WatchProgress? = null
    var nextUnwatchedEpisode: Video? = null

    for (episode in episodes) {
        val season = episode.season ?: continue
        val ep = episode.episode ?: continue
        val progress = fallbackProgressMap[season to ep]

        if (progress != null) {
            if (shouldResumeProgress(progress)) {
                resumeEpisode = episode
                resumeProgress = progress
                break
            } else if (progress.isCompleted()) {
                continue
            }
        }
        // Check watchedEpisodes — covers both batch marks and episodes
        // that haven't propagated to episodeProgressMap yet.
        if (progress == null && (season to ep) in watchedEpisodes) {
            continue
        }
        if (progress == null) {
            if (nextUnwatchedEpisode == null) {
                nextUnwatchedEpisode = episode
            }
            if (resumeEpisode == null) {
                break
            }
        }
    }

    return when {
        resumeEpisode != null && resumeProgress != null -> {
            NextToWatch(
                watchProgress = resumeProgress,
                isResume = true,
                nextVideoId = resumeEpisode.id,
                nextSeason = resumeEpisode.season,
                nextEpisode = resumeEpisode.episode,
                displayText = localizedContext.getString(R.string.detail_btn_resume_episode, resumeEpisode.season, resumeEpisode.episode)
            )
        }
        nextUnwatchedEpisode != null -> {
            val hasWatchedSomething = fallbackProgressMap.isNotEmpty()
            val preferredEpisode = if (hasWatchedSomething) nextUnwatchedEpisode else (defaultEpisode ?: nextUnwatchedEpisode)
            val s = preferredEpisode.season
            val e = preferredEpisode.episode
            NextToWatch(
                watchProgress = null,
                isResume = false,
                nextVideoId = preferredEpisode.id,
                nextSeason = s,
                nextEpisode = e,
                displayText = if (hasWatchedSomething) {
                    localizedContext.getString(R.string.detail_btn_next_episode, s, e)
                } else {
                    localizedContext.getString(R.string.detail_btn_play_episode, s, e)
                }
            )
        }
        else -> {
            val firstEpisode = episodes.firstOrNull()
            NextToWatch(
                watchProgress = null,
                isResume = false,
                nextVideoId = firstEpisode?.id ?: metaId,
                nextSeason = firstEpisode?.season,
                nextEpisode = firstEpisode?.episode,
                displayText = if (firstEpisode != null) {
                    localizedContext.getString(R.string.detail_btn_play_episode, firstEpisode.season, firstEpisode.episode)
                } else {
                    localizedContext.getString(R.string.detail_btn_play)
                }
            )
        }
    }
}
internal fun MetaDetailsViewModel.findPreferredDefaultEpisode(meta: Meta): Video? {
    val defaultVideoId = meta.behaviorHints?.defaultVideoId ?: return null
    return meta.videos.firstOrNull { it.id == defaultVideoId && it.available != false }
}
// Same rule the player uses to resume, so Resume never restarts from 0
internal fun MetaDetailsViewModel.shouldResumeProgress(progress: WatchProgress): Boolean = progress.isInProgress()
