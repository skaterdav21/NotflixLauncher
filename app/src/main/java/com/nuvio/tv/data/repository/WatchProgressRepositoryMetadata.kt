package com.nuvio.tv.data.repository

import com.nuvio.tv.core.network.NetworkResult
import android.util.Log
import com.nuvio.tv.domain.model.WatchProgress
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import com.nuvio.tv.data.repository.WatchProgressRepositoryImpl.ContentMetadata
import com.nuvio.tv.data.repository.WatchProgressRepositoryImpl.EpisodeMetadata
import com.nuvio.tv.data.repository.WatchProgressRepositoryImpl.MetadataAttempt
import com.nuvio.tv.data.repository.WatchProgressRepositoryImpl.ProfileContentKey
import com.nuvio.tv.data.repository.WatchProgressRepositoryImpl.Companion.METADATA_MAX_ATTEMPTS
import com.nuvio.tv.data.repository.WatchProgressRepositoryImpl.Companion.TAG

internal fun WatchProgressRepositoryImpl.canAttemptMetadata(key: ProfileContentKey, now: Long = metadataClock()): Boolean =
    synchronized(metadataAttempts) {
        val attempt = metadataAttempts[key] ?: return true
        if (attempt.count >= METADATA_MAX_ATTEMPTS) return false
        now - attempt.lastAttemptEpochMs >= (metadataRetryWindowMs * attempt.count)
    }
internal fun WatchProgressRepositoryImpl.recordMetadataAttempt(key: ProfileContentKey, now: Long = metadataClock()) {
    synchronized(metadataAttempts) {
        val current = metadataAttempts[key]
        val nextCount = (current?.count ?: 0) + 1
        metadataAttempts[key] = MetadataAttempt(count = nextCount, lastAttemptEpochMs = now)
    }
}
internal fun WatchProgressRepositoryImpl.hydrateMetadata(progressList: List<WatchProgress>, profileId: Int) {
    val sorted = progressList.sortedByDescending { it.lastWatched }
    val uniqueByContent = linkedMapOf<String, WatchProgress>()
    sorted.forEach { progress ->
        if (uniqueByContent.size < metadataHydrationLimit) {
            uniqueByContent.putIfAbsent(progress.contentId, progress)
        }
    }

    uniqueByContent.values.forEach { progress ->
        val contentId = progress.contentId
        if (contentId.isBlank()) return@forEach
        val key = ProfileContentKey(profileId, contentId)
        if (metadataState.value.containsKey(contentId)) return@forEach
        if (!canAttemptMetadata(key)) return@forEach

        syncScope.launch {
            val shouldFetch = metadataMutex.withLock {
                if (profileManager.activeProfileId.value != profileId) return@withLock false
                if (metadataState.value.containsKey(contentId)) return@withLock false
                if (inFlightMetadataKeys.contains(key)) return@withLock false
                if (synchronized(hydratedProgressKeys) { key in hydratedProgressKeys }) return@withLock false
                if (!canAttemptMetadata(key)) return@withLock false
                inFlightMetadataKeys.add(key)
                recordMetadataAttempt(key)
                true
            }
            if (!shouldFetch) return@launch

            try {
                val metadata = fetchContentMetadata(
                    contentId = contentId,
                    contentType = progress.contentType
                ) ?: return@launch
                if (profileManager.activeProfileId.value != profileId) return@launch
                synchronized(hydratedProgressKeys) {
                    hydratedProgressKeys.add(key)
                }
                synchronized(metadataAttempts) {
                    metadataAttempts.remove(key)
                }
                metadataState.update { current ->
                    current + (contentId to metadata)
                }
            } finally {
                metadataMutex.withLock {
                    inFlightMetadataKeys.remove(key)
                }
            }
        }
    }
}
internal suspend fun WatchProgressRepositoryImpl.fetchContentMetadata(
    contentId: String,
    contentType: String
): ContentMetadata? {
    val typeCandidates = buildList {
        val normalized = contentType.lowercase()
        if (normalized.isNotBlank()) add(normalized)
        if (normalized in listOf("series", "tv")) {
            add("series")
            add("tv")
        } else {
            add("movie")
        }
    }.distinct()

    val idCandidates = buildList {
        add(contentId)
        if (contentId.startsWith("tmdb:")) add(contentId.substringAfter(':'))
        if (contentId.startsWith("trakt:")) add(contentId.substringAfter(':'))
    }.distinct()

    for (type in typeCandidates) {
        for (candidateId in idCandidates) {
            val result = withTimeoutOrNull(3500) {
                metaRepository.getMetaFromPrimaryAddon(type = type, id = candidateId)
                    .first { it !is NetworkResult.Loading }
            } ?: continue

            val meta = (result as? NetworkResult.Success)?.data ?: continue
            val episodes = meta.videos
                .mapNotNull { video ->
                    val season = video.season ?: return@mapNotNull null
                    val episode = video.episode ?: return@mapNotNull null
                    (season to episode) to EpisodeMetadata(
                        title = video.title,
                        thumbnail = video.thumbnail,
                        runtimeMs = (video.runtime ?: 0).toLong() * 60_000L
                    )
                }
                .toMap()

            return ContentMetadata(
                name = meta.name,
                poster = meta.poster,
                backdrop = meta.backdropUrl,
                logo = meta.logo,
                episodes = episodes,
                runtimeMs = parseRuntimeToMs(meta.runtime)
            )
        }
    }
    return null
}
internal fun WatchProgressRepositoryImpl.enrichWithMetadata(
    progress: WatchProgress,
    metadataMap: Map<String, ContentMetadata>
): WatchProgress {
    val metadata = metadataMap[progress.contentId] ?: return progress
    val episodeMeta = if (progress.season != null && progress.episode != null) {
        metadata.episodes[progress.season to progress.episode]
    } else {
        null
    }
    val shouldOverrideName = progress.name.isBlank() || progress.name == progress.contentId
    val backdrop = progress.backdrop
        ?: metadata.backdrop
        ?: episodeMeta?.thumbnail

    val episodeRuntimeMs = episodeMeta?.runtimeMs ?: 0L
    val runtimeMs = episodeRuntimeMs.takeIf { it > 0 } ?: metadata.runtimeMs

    return progress.copy(
        name = if (shouldOverrideName) metadata.name ?: progress.name else progress.name,
        poster = progress.poster ?: metadata.poster,
        backdrop = backdrop,
        logo = progress.logo ?: metadata.logo,
        duration = if (progress.duration > 0) progress.duration
                   else if (runtimeMs > 0) runtimeMs
                   else progress.duration,
        episodeTitle = progress.episodeTitle ?: episodeMeta?.title
    )
}
internal suspend fun WatchProgressRepositoryImpl.hydrateProgressArtwork(items: List<WatchProgress>, profileId: Int) {
    items.take(10).forEach { progress ->
        if (profileManager.activeProfileId.value != profileId) return
        val key = ProfileContentKey(profileId, progress.contentId)
        if (!canAttemptMetadata(key)) return@forEach
        val shouldFetch = metadataMutex.withLock {
            if (profileManager.activeProfileId.value != profileId) return@withLock false
            if (inFlightMetadataKeys.contains(key)) return@withLock false
            if (synchronized(hydratedProgressKeys) { key in hydratedProgressKeys }) return@withLock false
            if (!canAttemptMetadata(key)) return@withLock false
            inFlightMetadataKeys.add(key)
            recordMetadataAttempt(key)
            true
        }
        if (!shouldFetch) return@forEach
        try {
            val metadata = fetchContentMetadata(
                contentId = progress.contentId,
                contentType = progress.contentType
            ) ?: return@forEach
            if (profileManager.activeProfileId.value != profileId) return@forEach
            val episodeRuntimeMs = if (progress.season != null && progress.episode != null)
                metadata.episodes[progress.season to progress.episode]?.runtimeMs ?: 0L
            else 0L
            val durationMs = progress.duration.takeIf { it > 0 }
                ?: episodeRuntimeMs.takeIf { it > 0 }
                ?: metadata.runtimeMs

            // If addon returned no backdrop or poster, fall back to TMDB
            var backdropToSave = progress.backdrop ?: metadata.backdrop
            var posterToSave = progress.poster ?: metadata.poster
            if (backdropToSave == null && posterToSave == null) {
                val tmdbImages = tmdbService.fetchImdbImages(progress.contentId, progress.contentType)
                if (profileManager.activeProfileId.value != profileId) return@forEach
                backdropToSave = tmdbImages?.backdropUrl
                posterToSave = tmdbImages?.posterUrl
            }

            val hasNewData = posterToSave != null || backdropToSave != null
                || metadata.logo != null || durationMs > 0
            if (hasNewData) {
                watchProgressPreferences.saveProgress(
                    progress.copy(
                        poster = posterToSave,
                        backdrop = backdropToSave,
                        logo = progress.logo ?: metadata.logo,
                        name = progress.name.takeIf { it.isNotBlank() && it != progress.contentId }
                            ?: metadata.name ?: progress.name,
                        duration = if (durationMs > 0) durationMs else progress.duration
                    ),
                    profileId = profileId
                )
            }
            synchronized(hydratedProgressKeys) {
                hydratedProgressKeys.add(key)
            }
            synchronized(metadataAttempts) {
                metadataAttempts.remove(key)
            }
        } catch (e: Throwable) {
            Log.w(TAG, "Progress artwork hydration failed for ${progress.contentId}", e)
        } finally {
            metadataMutex.withLock {
                inFlightMetadataKeys.remove(key)
            }
        }
    }
}
internal fun WatchProgressRepositoryImpl.parseRuntimeToMs(raw: String?): Long {
    val minutes = raw?.trim()?.toLongOrNull() ?: return 0L
    return minutes * 60_000L
}
