package com.nuvio.tv.ui.screens.detail

import com.nuvio.tv.domain.model.isSeriesWithWatchableEpisodes
import kotlinx.coroutines.CancellationException
import android.util.Log
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.core.tracking.TrackingHistoryItem
import com.nuvio.tv.core.tracking.TrackingRefreshIntent
import com.nuvio.tv.core.tracking.buildTrackingMediaReference
import com.nuvio.tv.data.simkl.simklHistoryRewatchWasRecorded
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.Video
import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.domain.model.isWatchedAsOneItem
import com.nuvio.tv.livetv.ui.plainError
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import com.nuvio.tv.R

internal fun MetaDetailsViewModel.toggleMovieWatched() {
    val meta = _uiState.value.meta ?: return
    if (_uiState.value.isMovieWatchedPending) return
    if (meta.isSeriesWithWatchableEpisodes()) {
        toggleSeriesWatched(meta)
        return
    }
    if (!meta.isWatchedAsOneItem()) return

    viewModelScope.launch {
        _uiState.update { it.copy(isMovieWatchedPending = true) }
        runCatching {
            if (_uiState.value.isMovieWatched) {
                watchProgressRepository.removeFromHistory(_effectiveContentId.value, videoId = resolveFallbackVideoId())
                showMessage(localizedContext.getString(R.string.detail_movie_marked_unwatched))
            } else {
                watchProgressRepository.markAsCompleted(buildCompletedMovieProgress(meta))
                showMessage(localizedContext.getString(R.string.detail_movie_marked_watched))
            }
        }.onFailure { error ->
            showMessage(
                message = plainError(localizedContext, error, localizedContext.getString(com.nuvio.tv.R.string.detail_error_update_watched_failed)),
                isError = true
            )
        }
        _uiState.update { it.copy(isMovieWatchedPending = false) }
    }
}
internal fun MetaDetailsViewModel.toggleSeriesWatched(meta: Meta) {
    val markWatched = !_uiState.value.isMovieWatched
    viewModelScope.launch {
        _uiState.update { it.copy(isMovieWatchedPending = true) }
        val targets = meta.watchableEpisodes().filter { video ->
            val key = video.season!! to video.episode!!
            val watched = _uiState.value.episodeProgressMap[key]?.isCompleted() == true ||
                key in _uiState.value.watchedEpisodes
            watched != markWatched
        }
        val keys = targets.map { it.season!! to it.episode!! }.toSet()
        if (markWatched) {
            _optimisticUnmarks -= keys
            _optimisticMarks += keys
        } else {
            _optimisticMarks -= keys
            _optimisticUnmarks += keys
        }
        runCatching {
            if (targets.isEmpty()) return@runCatching
            if (markWatched) {
                watchProgressRepository.markAsCompletedBatch(
                    targets.map { buildCompletedEpisodeProgress(meta, it) }
                )
            } else {
                watchProgressRepository.removeFromHistoryBatch(
                    contentId = _effectiveContentId.value,
                    videoId = resolveFallbackVideoId(),
                    episodes = targets.map { Triple(it.season!!, it.episode!!, it.id) }
                )
            }
        }.onSuccess {
            showMessage(
                localizedContext.getString(
                    if (markWatched) R.string.detail_movie_marked_watched else R.string.detail_movie_marked_unwatched
                )
            )
        }.onFailure { error ->
            if (markWatched) {
                _optimisticMarks -= keys
            } else {
                _optimisticUnmarks -= keys
            }
            showMessage(
                message = plainError(localizedContext, error, localizedContext.getString(com.nuvio.tv.R.string.detail_error_update_watched_failed)),
                isError = true
            )
        }
        _uiState.update { it.copy(isMovieWatchedPending = false) }
        reevaluateSeriesWatchedBadge()
    }
}
internal fun MetaDetailsViewModel.toggleEpisodeWatched(video: Video) {
    val meta = _uiState.value.meta ?: return
    val season = video.season ?: return
    val episode = video.episode ?: return
    val pendingKey = episodePendingKey(video)
    if (_uiState.value.episodeWatchedPendingKeys.contains(pendingKey)) return

    seasonSelectionMode = seasonSelectionMode.afterEpisodeWatchedChange()
    viewModelScope.launch {
        _uiState.update {
            it.copy(episodeWatchedPendingKeys = it.episodeWatchedPendingKeys + pendingKey)
        }

        val isWatched = _uiState.value.episodeProgressMap[season to episode]?.isCompleted() == true
            || _uiState.value.watchedEpisodes.contains(season to episode)
        val key = season to episode
        val wasOptimisticMark = key in _optimisticMarks
        val wasOptimisticUnmark = key in _optimisticUnmarks
        try {
            if (isWatched) {
                _optimisticMarks -= key
                _optimisticUnmarks += key
                watchProgressRepository.removeFromHistory(_effectiveContentId.value, videoId = video.id, season = season, episode = episode)
                showMessage(localizedContext.getString(R.string.detail_episode_marked_unwatched))
            } else {
                _optimisticUnmarks -= key
                _optimisticMarks += key
                watchProgressRepository.markAsCompleted(buildCompletedEpisodeProgress(meta, video))
                showMessage(localizedContext.getString(R.string.detail_episode_marked_watched))
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            if (wasOptimisticMark) _optimisticMarks += key else _optimisticMarks -= key
            if (wasOptimisticUnmark) _optimisticUnmarks += key else _optimisticUnmarks -= key
            throw e
        } catch (error: Exception) {
            if (wasOptimisticMark) _optimisticMarks += key else _optimisticMarks -= key
            if (wasOptimisticUnmark) _optimisticUnmarks += key else _optimisticUnmarks -= key
            showMessage(
                message = plainError(context, error, context.getString(com.nuvio.tv.R.string.detail_error_update_episode_watched_failed)),
                isError = true
            )
        }

        _uiState.update {
            it.copy(episodeWatchedPendingKeys = it.episodeWatchedPendingKeys - pendingKey)
        }
    }
}
/**
 * Writes an episode the account already watched into the open rewatch run.
 *
 * The mark goes through the same history write as a first watch; Simkl turns a mark of an
 * already watched episode into a repeat viewing and pins the run the account holds. The local
 * watched state does not change, so the episode stays watched after the mark.
 */
internal fun MetaDetailsViewModel.markEpisodeRewatched(video: Video) {
    val meta = _uiState.value.meta ?: return
    val season = video.season ?: return
    val episode = video.episode ?: return
    val pendingKey = episodePendingKey(video)
    if (_uiState.value.episodeWatchedPendingKeys.contains(pendingKey)) return

    seasonSelectionMode = seasonSelectionMode.afterEpisodeWatchedChange()
    viewModelScope.launch {
        _uiState.update {
            it.copy(episodeWatchedPendingKeys = it.episodeWatchedPendingKeys + pendingKey)
        }
        runCatching {
            // Only Simkl hears about this one: a rewatch is its concept, and the shared mark
            // path would also write the viewing to Trakt or MDBList.
            val media = buildTrackingMediaReference(
                contentType = meta.apiType,
                parentMetaId = _effectiveContentId.value,
                videoId = video.id,
                title = meta.name,
                releaseInfo = meta.releaseInfo,
                seasonNumber = season,
                episodeNumber = episode,
                episodeTitle = video.title
            )
            val result = simklTrackingHistoryWriter.addToHistory(
                profileId = profileManager.activeProfileId.value,
                // The user picked the rewatch action, so the write says so. The writer still
                // owns the mode and plan gate and pins the open run only where it can take one.
                items = listOf(TrackingHistoryItem(media = media, isRewatch = true))
            )
            check(result.notFoundCount == 0) { "Simkl did not match the episode" }
            val rewatchStatus = result.resolutions
                .firstOrNull { resolution -> resolution.rewatchStatus != null }
                ?.rewatchStatus
                ?.trim()
                ?.lowercase()
            when {
                simklHistoryRewatchWasRecorded(rewatchStatus, result.addedCount) -> showMessage(
                    localizedContext.getString(R.string.detail_episode_marked_rewatched)
                )
                rewatchStatus == "too_soon" -> showMessage(
                    message = localizedContext.getString(R.string.detail_rewatch_too_soon),
                    isError = true
                )
                // A history write inside the 2-day gap can still echo the active session, so
                // the missing added episode, not the status alone, says it did not book it.
                else -> showMessage(
                    message = localizedContext.getString(R.string.detail_rewatch_not_recorded),
                    isError = true
                )
            }
        }.onFailure { error ->
            showMessage(
                message = plainError(context, error, context.getString(com.nuvio.tv.R.string.detail_error_update_episode_watched_failed)),
                isError = true
            )
        }
        // The writer reads the run this write opened or extended back from the sessions and
        // adopts it, so a second full sync here would only duplicate that read.
        _uiState.update {
            it.copy(episodeWatchedPendingKeys = it.episodeWatchedPendingKeys - pendingKey)
        }
    }
}
/**
 * Drops the visible rewatch of an episode without touching its original watch.
 *
 * The removal names the rewatch session the episode belongs to, so Simkl deletes only that
 * viewing. The writer reads the session from the account snapshot; when it cannot name one, no
 * request is sent.
 */
internal fun MetaDetailsViewModel.unmarkEpisodeRewatched(video: Video) {
    val meta = _uiState.value.meta ?: return
    val season = video.season ?: return
    val episode = video.episode ?: return
    val pendingKey = episodePendingKey(video)
    if (_uiState.value.episodeWatchedPendingKeys.contains(pendingKey)) return

    seasonSelectionMode = seasonSelectionMode.afterEpisodeWatchedChange()
    viewModelScope.launch {
        _uiState.update {
            it.copy(episodeWatchedPendingKeys = it.episodeWatchedPendingKeys + pendingKey)
        }
        runCatching {
            val media = buildTrackingMediaReference(
                contentType = meta.apiType,
                parentMetaId = _effectiveContentId.value,
                videoId = video.id,
                title = meta.name,
                releaseInfo = meta.releaseInfo,
                seasonNumber = season,
                episodeNumber = episode,
                episodeTitle = video.title
            )
            val result = simklTrackingHistoryWriter.removeRewatchFromHistory(
                profileId = profileManager.activeProfileId.value,
                items = listOf(media)
            )
            check(result != null && result.notFoundCount == 0) {
                "Simkl did not find the rewatch to remove"
            }
            // The committed receipt dropped the episode from the running session; re-read the
            // set so the original watch loses its R marker at once.
            refreshRewatchEpisodes()
            showMessage(localizedContext.getString(R.string.detail_episode_marked_not_rewatched))
        }.onFailure { error ->
            showMessage(
                message = plainError(context, error, context.getString(R.string.detail_error_update_episode_watched_failed)),
                isError = true
            )
        }
        // The removed viewing is not gone from the snapshot until a read sees it; re-deriving
        // only re-reads what is already stored.
        runCatching {
            delay(1_500)
            simklSyncRepository.refresh(TrackingRefreshIntent.USER_INITIATED)
        }.onFailure { error ->
            Log.w(TAG, "Could not refresh Simkl after a rewatch removal", error)
        }
        _uiState.update {
            it.copy(episodeWatchedPendingKeys = it.episodeWatchedPendingKeys - pendingKey)
        }
    }
}
internal fun MetaDetailsViewModel.markSeasonWatched(season: Int) {
    val meta = _uiState.value.meta ?: return
    seasonSelectionMode = SeasonSelectionMode.MANUAL
    viewModelScope.launch {
        val episodes = if (meta.apiType.equals("other", ignoreCase = true)) {
            _uiState.value.episodesForSeason.filter { it.season == season && it.episode != null }
        } else {
            meta.videos.filter { it.season == season && it.episode != null }
        }
        val unwatched = episodes.filter { video ->
            val s = video.season!!
            val e = video.episode!!
            val isWatched = _uiState.value.episodeProgressMap[s to e]?.isCompleted() == true
                || _uiState.value.watchedEpisodes.contains(s to e)
            !isWatched
        }
        if (unwatched.isEmpty()) {
            showMessage(localizedContext.getString(R.string.detail_all_episodes_watched))
            return@launch
        }

        val optimisticKeys = unwatched.map { it.season!! to it.episode!! }.toSet()
        val previousMarks = optimisticKeys.filter { it in _optimisticMarks }.toSet()
        val previousUnmarks = optimisticKeys.filter { it in _optimisticUnmarks }.toSet()
        _optimisticUnmarks -= optimisticKeys
        _optimisticMarks += optimisticKeys

        val pendingKeys = unwatched.map { episodePendingKey(it) }.toSet()
        _uiState.update {
            it.copy(episodeWatchedPendingKeys = it.episodeWatchedPendingKeys + pendingKeys)
        }

        var succeeded = false
        var failureMessage: String? = null
        try {
            val progressList = unwatched.map { buildCompletedEpisodeProgress(meta, it) }
            watchProgressRepository.markAsCompletedBatch(progressList)
            succeeded = true
        } catch (e: kotlinx.coroutines.CancellationException) {
            _optimisticMarks -= optimisticKeys
            _optimisticMarks += previousMarks
            _optimisticUnmarks -= optimisticKeys
            _optimisticUnmarks += previousUnmarks
            throw e
        } catch (error: Exception) {
            Log.w(TAG, "Failed to batch mark season $season as watched: ${error.message}")
            _optimisticMarks -= optimisticKeys
            _optimisticMarks += previousMarks
            _optimisticUnmarks -= optimisticKeys
            _optimisticUnmarks += previousUnmarks
            failureMessage = error.message
        } finally {
            _uiState.update {
                it.copy(episodeWatchedPendingKeys = it.episodeWatchedPendingKeys - pendingKeys)
            }
        }

        reevaluateSeriesWatchedBadge()
        if (succeeded) {
            showMessage(localizedContext.getString(R.string.detail_marked_episodes_watched, unwatched.size))
        } else {
            showMessage(
                message = failureMessage ?: context.getString(com.nuvio.tv.R.string.detail_error_update_episode_watched_failed),
                isError = true
            )
        }
    }
}
internal fun MetaDetailsViewModel.markSeasonUnwatched(season: Int) {
    val meta = _uiState.value.meta ?: return
    seasonSelectionMode = SeasonSelectionMode.MANUAL
    viewModelScope.launch {
        val episodes = if (meta.apiType.equals("other", ignoreCase = true)) {
            _uiState.value.episodesForSeason.filter { it.season == season && it.episode != null }
        } else {
            meta.videos.filter { it.season == season && it.episode != null }
        }
        val watched = episodes.filter { video ->
            val s = video.season!!
            val e = video.episode!!
            _uiState.value.episodeProgressMap[s to e]?.isCompleted() == true
                || _uiState.value.watchedEpisodes.contains(s to e)
        }
        if (watched.isEmpty()) {
            showMessage(localizedContext.getString(R.string.detail_no_watched_episodes))
            return@launch
        }

        val optimisticKeys = watched.map { it.season!! to it.episode!! }.toSet()
        _optimisticMarks -= optimisticKeys
        _optimisticUnmarks += optimisticKeys

        val pendingKeys = watched.map { episodePendingKey(it) }.toSet()
        _uiState.update {
            it.copy(episodeWatchedPendingKeys = it.episodeWatchedPendingKeys + pendingKeys)
        }

        runCatching {
            val episodeTriples = watched.map { Triple(it.season!!, it.episode!!, it.id) }
            watchProgressRepository.removeFromHistoryBatch(
                contentId = _effectiveContentId.value,
                videoId = resolveFallbackVideoId(),
                episodes = episodeTriples
            )
        }.onFailure { error ->
            Log.w(TAG, "Failed to batch unmark season $season: ${error.message}")
        }

        _uiState.update {
            it.copy(episodeWatchedPendingKeys = it.episodeWatchedPendingKeys - pendingKeys)
        }
        reevaluateSeriesWatchedBadge()
        showMessage(localizedContext.getString(R.string.detail_marked_episodes_unwatched, watched.size))
    }
}
internal fun MetaDetailsViewModel.markPreviousEpisodesWatched(video: Video) {
    val meta = _uiState.value.meta ?: return
    val targetSeason = video.season ?: return
    val targetEpisode = video.episode ?: return

    viewModelScope.launch {
        val previous = if (meta.apiType.equals("other", ignoreCase = true)) {
            _uiState.value.episodesForSeason.filter { v ->
                v.season == targetSeason && v.episode != null && v.episode < targetEpisode
            }
        } else {
            meta.videos.filter { v ->
                v.season == targetSeason && v.episode != null && v.episode < targetEpisode
            }
        }
        val unwatched = previous.filter { v ->
            val s = v.season!!
            val e = v.episode!!
            val isWatched = _uiState.value.episodeProgressMap[s to e]?.isCompleted() == true
                || _uiState.value.watchedEpisodes.contains(s to e)
            !isWatched
        }
        if (unwatched.isEmpty()) {
            showMessage(localizedContext.getString(R.string.detail_all_previous_watched))
            return@launch
        }

            seasonSelectionMode = seasonSelectionMode.afterEpisodeWatchedChange()
        val optimisticKeys = unwatched.map { it.season!! to it.episode!! }.toSet()
        _optimisticUnmarks -= optimisticKeys
        _optimisticMarks += optimisticKeys

        val pendingKeys = unwatched.map { episodePendingKey(it) }.toSet()
        _uiState.update {
            it.copy(episodeWatchedPendingKeys = it.episodeWatchedPendingKeys + pendingKeys)
        }

        runCatching {
            val progressList = unwatched.map { buildCompletedEpisodeProgress(meta, it) }
            watchProgressRepository.markAsCompletedBatch(progressList)
        }.onFailure { error ->
            Log.w(TAG, "Failed to batch mark previous episodes as watched: ${error.message}")
        }

        _uiState.update {
            it.copy(episodeWatchedPendingKeys = it.episodeWatchedPendingKeys - pendingKeys)
        }
        reevaluateSeriesWatchedBadge()
        showMessage(localizedContext.getString(R.string.detail_marked_previous_watched, unwatched.size))
    }
}
internal fun MetaDetailsViewModel.markPreviousSeasonsWatched(targetSeason: Int) {
    val meta = _uiState.value.meta ?: return
    seasonSelectionMode = SeasonSelectionMode.MANUAL
    viewModelScope.launch {
        val episodes = if (meta.apiType.equals("other", ignoreCase = true)) {
            _uiState.value.episodesForSeason.filter { it.season != null && it.season < targetSeason && it.season > 0 && it.episode != null }
        } else {
            meta.videos.filter { it.season != null && it.season < targetSeason && it.season > 0 && it.episode != null }
        }
        val unwatched = episodes.filter { video ->
            val s = video.season!!
            val e = video.episode!!
            val isWatched = _uiState.value.episodeProgressMap[s to e]?.isCompleted() == true
                || _uiState.value.watchedEpisodes.contains(s to e)
            !isWatched
        }
        if (unwatched.isEmpty()) {
            showMessage(localizedContext.getString(R.string.detail_all_previous_seasons_watched))
            return@launch
        }

        val optimisticKeys = unwatched.map { it.season!! to it.episode!! }.toSet()
        _optimisticUnmarks -= optimisticKeys
        _optimisticMarks += optimisticKeys

        val pendingKeys = unwatched.map { episodePendingKey(it) }.toSet()
        _uiState.update {
            it.copy(episodeWatchedPendingKeys = it.episodeWatchedPendingKeys + pendingKeys)
        }

        runCatching {
            val progressList = unwatched.map { buildCompletedEpisodeProgress(meta, it) }
            watchProgressRepository.markAsCompletedBatch(progressList)
        }.onFailure { error ->
            Log.w(TAG, "Failed to batch mark previous seasons as watched: ${error.message}")
        }

        _uiState.update {
            it.copy(episodeWatchedPendingKeys = it.episodeWatchedPendingKeys - pendingKeys)
        }
        reevaluateSeriesWatchedBadge()
        showMessage(localizedContext.getString(R.string.detail_marked_episodes_watched, unwatched.size))
    }
}
internal fun MetaDetailsViewModel.resolveFallbackVideoId(): String? {
    val meta = _uiState.value.meta ?: return null
    return meta.imdbId?.takeIf { it != itemId && it.isNotBlank() }
}
internal fun MetaDetailsViewModel.buildCompletedMovieProgress(meta: Meta): WatchProgress {
    return WatchProgress(
        contentId = _effectiveContentId.value,
        contentType = meta.apiType,
        name = meta.name,
        poster = meta.poster,
        backdrop = meta.backdropUrl,
        logo = meta.logo,
        videoId = meta.id,
        season = null,
        episode = null,
        episodeTitle = null,
        position = 1L,
        duration = 1L,
        lastWatched = System.currentTimeMillis(),
        progressPercent = 100f
    )
}
internal fun MetaDetailsViewModel.buildCompletedEpisodeProgress(meta: Meta, video: Video): WatchProgress {
    val runtimeMs = video.runtime?.toLong()?.times(60_000L) ?: 1L
    return WatchProgress(
        contentId = _effectiveContentId.value,
        contentType = meta.apiType,
        name = meta.name,
        poster = meta.poster,
        backdrop = video.thumbnail ?: meta.backdropUrl,
        logo = meta.logo,
        videoId = video.id,
        season = video.season,
        episode = video.episode,
        episodeTitle = video.title,
        position = runtimeMs,
        duration = runtimeMs,
        lastWatched = System.currentTimeMillis(),
        progressPercent = 100f
    )
}
internal fun MetaDetailsViewModel.episodePendingKey(video: Video): String {
    return "${video.id}:${video.season ?: -1}:${video.episode ?: -1}"
}
internal fun MetaDetailsViewModel.showMessage(message: String, isError: Boolean = false) {
    _uiState.update { state ->
        if (state.userMessage == message && state.userMessageIsError == isError) {
            state
        } else {
            state.copy(
                userMessage = message,
                userMessageIsError = isError
            )
        }
    }
}
internal fun MetaDetailsViewModel.clearMessage() {
    _uiState.update { state ->
        if (state.userMessage == null && !state.userMessageIsError) {
            state
        } else {
            state.copy(userMessage = null, userMessageIsError = false)
        }
    }
}
internal fun MetaDetailsViewModel.extractImdbId(rawId: String?): String? {
    if (rawId.isNullOrBlank()) return null
    val normalized = rawId.trim()
    return if (normalized.startsWith("tt", ignoreCase = true)) {
        normalized.substringBefore(':')
    } else {
        null
    }
}
