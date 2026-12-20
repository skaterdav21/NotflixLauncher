package com.nuvio.tv.data.repository

import android.util.Log
import com.nuvio.tv.data.mediaserver.ServerWatchMark
import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.domain.model.WatchedMutationKey
import com.nuvio.tv.core.tracking.buildTrackingMediaReference
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import com.nuvio.tv.data.repository.WatchProgressRepositoryImpl.Companion.TAG

internal fun WatchProgressRepositoryImpl.addonEpisodeVideoId(contentId: String, videoId: String?, season: Int?, episode: Int?): String =
    videoId?.takeIf { it.isNotBlank() && it != contentId } ?: "$contentId:${season ?: 0}:${episode ?: 0}"
internal suspend fun WatchProgressRepositoryImpl.resolveAddonContentType(contentId: String, isEpisode: Boolean): String {
    val profileId = profileManager.activeProfileId.value
    val knownType = runCatching {
        watchedItemsPreferences.getAllItems(profileId).firstOrNull { it.contentId == contentId }?.contentType
            ?: watchProgressPreferences.getAllRawEntries(profileId).values
                .firstOrNull { it.contentId == contentId }?.contentType
    }.getOrNull()
    return knownType?.takeIf { it.isNotBlank() } ?: if (isEpisode) "series" else "movie"
}
internal suspend fun WatchProgressRepositoryImpl.removeFromHistoryInternal(contentId: String, videoId: String?, season: Int?, episode: Int?) {
    val profileId = profileManager.activeProfileId.value
    val remoteDeleteKeys = resolveRemoteDeleteKeys(contentId, season, episode, profileId = profileId)
    val watchedDeleteKey = WatchedMutationKey(contentId, season, episode)
    mutationStore.queueProgressDeletes(remoteDeleteKeys, profileId)
    mutationStore.queueWatchedDeletes(listOf(watchedDeleteKey), profileId)
    val media = buildTrackingMediaReference(
        contentType = if (season != null || episode != null) "series" else "movie",
        parentMetaId = contentId,
        videoId = videoId,
        seasonNumber = season,
        episodeNumber = episode
    )
    connectedProgressProviders().forEach { provider ->
        provider.applyOptimisticRemoval(contentId, season, episode)
    }
    broadcastHistoryRemoval(profileId, listOf(media))
    syncServerWatched(
        listOf(ServerWatchMark(contentId, if (season != null || episode != null) "series" else "movie", videoId, season, episode)),
        played = false,
        profileId = profileId
    )
    watchProgressPreferences.removeProgress(contentId, season, episode, profileId)
    watchedItemsPreferences.unmarkAsWatched(contentId, season, episode, profileId = profileId)
    if (authManager.isAuthenticated && remoteDeleteKeys.isNotEmpty()) {
        watchProgressSyncService.deleteFromRemote(remoteDeleteKeys, profileId)
            .onFailure { error ->
                Log.w(TAG, "removeFromHistory remote delete failed; pending mutation retained", error)
            }
    }
    if (authManager.isAuthenticated) {
        watchedItemsSyncService.deleteFromRemote(contentId, season, episode, profileId = profileId)
            .onFailure { error ->
                Log.w(TAG, "removeFromHistory watched item remote delete failed; pending mutation retained", error)
                triggerWatchedItemsSync(profileId)
            }
    }
    triggerRemoteSync(profileId = profileId)
}
internal suspend fun WatchProgressRepositoryImpl.removeFromHistoryBatchInternal(
    contentId: String,
    videoId: String?,
    episodes: List<Triple<Int, Int, String?>>
) {
    val profileId = profileManager.activeProfileId.value
    val episodePairs = episodes.map { (season, episode, _) -> season to episode }
    val remoteDeleteKeys = episodes.map { (season, episode, _) ->
        "${contentId}_s${season}e${episode}"
    } + contentId
    val watchedDeleteKeys = episodePairs.map { (season, episode) ->
        WatchedMutationKey(contentId, season, episode)
    }
    mutationStore.queueProgressDeletes(remoteDeleteKeys, profileId)
    mutationStore.queueWatchedDeletes(watchedDeleteKeys, profileId)
    watchProgressPreferences.removeProgressBatch(contentId, episodePairs, profileId)
    watchedItemsPreferences.unmarkAsWatchedBatch(contentId, episodePairs, profileId = profileId)
    connectedProgressProviders().forEach { provider ->
        episodes.forEach { (season, episode, _) ->
            provider.applyOptimisticRemoval(contentId, season, episode)
        }
    }
    val media = episodes.map { (season, episode, epVideoId) ->
        buildTrackingMediaReference(
            contentType = "series",
            parentMetaId = contentId,
            videoId = epVideoId ?: videoId,
            seasonNumber = season,
            episodeNumber = episode
        )
    }
    broadcastHistoryRemoval(profileId, media)
    syncServerWatched(
        episodes.map { (season, episode, epVideoId) ->
            ServerWatchMark(contentId, "series", epVideoId ?: videoId, season, episode)
        },
        played = false,
        profileId = profileId
    )
    if (authManager.isAuthenticated) {
        watchProgressSyncService.deleteFromRemote(remoteDeleteKeys.distinct(), profileId)
            .onFailure { error -> Log.w(TAG, "removeFromHistoryBatch remote delete failed", error) }
        watchedItemsSyncService.deleteFromRemoteBatch(contentId, episodePairs, profileId = profileId)
            .onFailure { error ->
                Log.w(TAG, "removeFromHistoryBatch watched item remote delete failed; pending mutation retained", error)
                triggerWatchedItemsSync(profileId)
            }
    }
    triggerRemoteSync(profileId = profileId)
}
internal fun WatchProgressRepositoryImpl.emitAddonWatchedEvents(progressList: List<WatchProgress>) {
    progressList.groupBy { it.contentType to it.contentId }.forEach { (key, items) ->
        val (type, contentId) = key
        val episodes = items.filter { it.season != null || it.episode != null }
        if (episodes.size < items.size) {
            addonEventDispatcher.library(type, contentId, AddonLibraryAction.WATCHED)
        } else {
            addonEventDispatcher.libraryVideos(
                type = type,
                id = contentId,
                action = AddonLibraryAction.WATCHED,
                videoIds = episodes.map { addonEpisodeVideoId(contentId, it.videoId, it.season, it.episode) }
            )
        }
    }
}
internal suspend fun WatchProgressRepositoryImpl.markAsCompletedInternal(
    progress: WatchProgress,
    profileId: Int,
    broadcastTrackingHistory: Boolean
) {
    if (progress.contentType.equals("series", ignoreCase = true) ||
        progress.contentType.equals("tv", ignoreCase = true)) {
        traktSettingsDataStore.removeDismissedNextUpKeysForContent(progress.contentId, profileId)
    }
    val now = System.currentTimeMillis()
    val progressKey = progressKey(progress)
    val duration = progress.duration.takeIf { it > 1L }
        ?: watchProgressPreferences.getAllRawEntries(profileId)[progressKey]
            ?.duration
            ?.takeIf { it > 1L }
        ?: 1L
    val completed = progress.copy(
        position = duration,
        duration = duration,
        progressPercent = 100f,
        lastWatched = now
    )
    mutationStore.queueProgressUpserts(mapOf(progressKey to completed), profileId)
    if (profileManager.activeProfileId.value == profileId) {
        optimisticContinueWatchingUpdates.tryEmit(completed)
        activeProgressProvider()?.applyOptimisticProgress(completed, quiet = false)
    }
    watchProgressPreferences.saveProgress(completed, profileId = profileId)
    val watchedItem = completed.toWatchedItem(watchedAt = now)
    // With a tracking provider as the source, only its data decides what shows as watched, and it
    // may never report a single item such as an add-on's YouTube video, so keep the mark pending.
    val pendingProviderMark = watchedItem.season == null && watchedItem.episode == null &&
        profileManager.activeProfileId.value == profileId && activeProgressProvider() != null
    watchedItemsPreferences.markAsWatched(
        watchedItem,
        profileId = profileId,
        pendingProviderMark = pendingProviderMark
    )
    mutationStore.queueWatchedUpserts(listOf(watchedItem), profileId)
    if (broadcastTrackingHistory) {
        broadcastHistoryAdd(profileId, listOf(completed.toTrackingHistoryItem(now)))
        syncServerWatched(listOf(completed.toServerWatchMark()), played = true, profileId = profileId)
    }
    triggerRemoteSync(profileId = profileId)
    triggerWatchedItemsSync(listOf(watchedItem), profileId = profileId)
}
internal suspend fun WatchProgressRepositoryImpl.markAsCompletedBatchInternal(progressList: List<WatchProgress>) {
    val profileId = profileManager.activeProfileId.value
    val firstProgress = progressList.first()
    if (firstProgress.contentType.equals("series", ignoreCase = true) ||
        firstProgress.contentType.equals("tv", ignoreCase = true)) {
        traktSettingsDataStore.removeDismissedNextUpKeysForContent(firstProgress.contentId, profileId)
    }
    val now = System.currentTimeMillis()
    val rawEntries = watchProgressPreferences.getAllRawEntries(profileId)

    val completedList = progressList.map { progress ->
        val duration = progress.duration.takeIf { it > 1L }
            ?: rawEntries[progressKey(progress)]?.duration?.takeIf { it > 1L }
            ?: 1L
        progress.copy(
            position = duration,
            duration = duration,
            progressPercent = 100f,
            lastWatched = now
        )
    }

    mutationStore.queueProgressUpserts(completedList.associateBy(::progressKey), profileId)
    if (profileManager.activeProfileId.value == profileId) {
        activeProgressProvider()?.let { provider ->
            completedList.forEach { progress ->
                optimisticContinueWatchingUpdates.tryEmit(progress)
                provider.applyOptimisticProgress(progress, quiet = false)
            }
        }
    }
    watchProgressPreferences.saveProgressBatch(completedList, profileId = profileId)
    val watchedItems = completedList.map { progress -> progress.toWatchedItem(watchedAt = now) }
    watchedItemsPreferences.markAsWatchedBatch(watchedItems, profileId = profileId)
    mutationStore.queueWatchedUpserts(watchedItems, profileId)
    broadcastHistoryAdd(profileId, completedList.map { it.toTrackingHistoryItem(now) })
    syncServerWatched(completedList.map { it.toServerWatchMark() }, played = true, profileId = profileId)
    triggerRemoteSync(profileId = profileId)
    triggerWatchedItemsSync(watchedItems, profileId = profileId)
}
internal suspend fun WatchProgressRepositoryImpl.resolveRemoteDeleteKeys(
    contentId: String,
    season: Int?,
    episode: Int?,
    profileId: Int = profileManager.activeProfileId.value
): List<String> {
    val rawEntries = watchProgressPreferences.getAllRawEntries(profileId)
    val keys = if (season != null && episode != null) {
        listOf("${contentId}_s${season}e${episode}", contentId)
    } else {
        val matchingLocalKeys = rawEntries
            .keys
            .filter { key ->
                key == contentId || key.startsWith("${contentId}_")
            }
        matchingLocalKeys + contentId
    }
    val resolvedKeys = keys
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
    return resolvedKeys
}
