package com.nuvio.tv.data.repository

import android.util.Log
import com.nuvio.tv.data.mediaserver.ServerItemRef
import com.nuvio.tv.data.mediaserver.ServerWatchMark
import com.nuvio.tv.domain.model.WatchedItem
import com.nuvio.tv.core.tracking.TrackingHistoryItem
import com.nuvio.tv.core.tracking.TrackingMediaReference
import com.nuvio.tv.core.tracking.providerId
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.async
import com.nuvio.tv.data.repository.WatchProgressRepositoryImpl.Companion.TAG

internal fun WatchProgressRepositoryImpl.triggerRemoteSync(profileId: Int) {
    if (isSyncingFromRemote) return
    if (!hasCompletedInitialPull) return
    if (!authManager.isAuthenticated) return
    synchronized(syncJobsLock) {
        syncJobs.remove(profileId)?.cancel()
        syncJobs[profileId] = syncScope.launch {
            delay(2000)
            withContext(NonCancellable) {
                watchProgressSyncService.pushToRemote(profileId)
            }
        }
    }
}
internal fun WatchProgressRepositoryImpl.triggerWatchedItemsSync(
    items: Collection<WatchedItem>,
    profileId: Int
) {
    if (items.isEmpty()) return
    triggerWatchedItemsSync(profileId)
}
internal fun WatchProgressRepositoryImpl.triggerWatchedItemsSync(profileId: Int) {
    if (isSyncingFromRemote) return
    if (!hasCompletedInitialWatchedItemsPull) return
    if (!authManager.isAuthenticated) return
    syncScope.launch {
        withContext(NonCancellable) {
            watchedItemsSyncService.pushToRemote(profileId)
        }
    }
}
internal fun WatchProgressRepositoryImpl.syncServerWatched(marks: List<ServerWatchMark>, played: Boolean, profileId: Int) {
    serverWatched.apply(marks, played) { failed -> restoreServerWatched(failed, played, profileId) }
    serverWatched.mirror(marks, played)
}
internal suspend fun WatchProgressRepositoryImpl.restoreServerWatched(failed: List<ServerWatchMark>, played: Boolean, profileId: Int) {
    if (!played) {
        watchedItemsPreferences.markAsWatchedBatch(
            failed.map { WatchedItem(it.contentId, it.contentType, "", it.season, it.episode, System.currentTimeMillis()) },
            profileId = profileId
        )
        return
    }
    failed.forEach { mark ->
        watchedItemsPreferences.unmarkAsWatched(mark.contentId, mark.season, mark.episode, profileId = profileId)
        watchProgressPreferences.removeProgress(mark.contentId, mark.season, mark.episode, profileId)
    }
}
internal suspend fun WatchProgressRepositoryImpl.broadcastHistoryAdd(
    profileId: Int,
    items: Collection<TrackingHistoryItem>
) {
    val items = items.filterNot { ServerItemRef.isServerId(it.media.catalog?.contentId) }
    if (items.isEmpty()) return
    val connectedIds = connectedProgressProviders().mapTo(mutableSetOf()) { it.providerId }
    supervisorScope {
        trackingHistoryWriters.writers()
            .filter { writer -> writer.providerId in connectedIds }
            .map { writer ->
                async {
                    runCatching { writer.addToHistory(profileId, items) }
                        .onFailure { error ->
                            Log.w(TAG, "Failed ${writer.providerId.storageId} history add", error)
                        }
                }
            }
            .forEach { operation -> operation.await() }
    }
}
internal suspend fun WatchProgressRepositoryImpl.broadcastHistoryRemoval(
    profileId: Int,
    items: Collection<TrackingMediaReference>
) {
    val items = items.filterNot { ServerItemRef.isServerId(it.catalog?.contentId) }
    if (items.isEmpty()) return
    val connectedIds = connectedProgressProviders().mapTo(mutableSetOf()) { it.providerId }
    supervisorScope {
        trackingHistoryWriters.writers()
            .filter { writer -> writer.providerId in connectedIds }
            .map { writer ->
                async {
                    runCatching { writer.removeFromHistory(profileId, items) }
                        .onFailure { error ->
                            Log.w(TAG, "Failed ${writer.providerId.storageId} history removal", error)
                        }
                }
            }
            .forEach { operation -> operation.await() }
    }
}
