package com.nuvio.tv.data.repository

import android.util.Log
import com.nuvio.tv.core.tracking.TrackingProgressProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import com.nuvio.tv.data.repository.WatchProgressRepositoryImpl.Companion.TAG

/**
 * Ends a pending provider mark once the active provider reports the item as watched. From then
 * on the provider's data decides, so an unmark made through it elsewhere shows up here.
 */
internal suspend fun WatchProgressRepositoryImpl.acknowledgeReportedProviderMarks() {
    activeProgressProviderState
        .flatMapLatest { provider -> provider?.let(::pendingMarksReportedBy) ?: emptyFlow() }
        .collect { (profileId, reported) ->
            runCatching { watchedItemsPreferences.acknowledgePendingProviderMarks(reported, profileId) }
                .onFailure { error -> Log.w(TAG, "Failed to acknowledge provider-reported marks", error) }
        }
}
/** The active profile's pending provider marks that [provider] now reports as watched. */
internal fun WatchProgressRepositoryImpl.pendingMarksReportedBy(provider: TrackingProgressProvider): Flow<Pair<Int, Set<String>>> =
    profileManager.activeProfileId.flatMapLatest { profileId ->
        combine(
            provider.reportedWatchedMovieIds,
            watchedItemsPreferences.observePendingProviderMarks(profileId)
        ) { reported, pending ->
            profileId to pending.filterTo(linkedSetOf()) { contentId -> contentId in reported }
        }
    }
internal fun WatchProgressRepositoryImpl.activeProgressProviderFlow(): Flow<TrackingProgressProvider?> = activeProgressProviderState
internal fun WatchProgressRepositoryImpl.profileProgressProviderFlow(profileId: Int): Flow<TrackingProgressProvider?> =
    profileManager.activeProfileId.flatMapLatest { activeProfileId ->
        if (activeProfileId == profileId) activeProgressProviderFlow() else flowOf(null)
    }
internal suspend fun WatchProgressRepositoryImpl.activeProgressProvider(): TrackingProgressProvider? =
    activeProgressProviderFlow().first()
internal suspend fun WatchProgressRepositoryImpl.connectedProgressProviders(): List<TrackingProgressProvider> =
    trackingProgressProviders.providers().filter { provider -> provider.isAuthenticated.first() }
internal fun WatchProgressRepositoryImpl.isMalformedNextUpSeedContentId(contentId: String?): Boolean {
    val trimmed = contentId?.trim().orEmpty()
    if (trimmed.isEmpty()) return true
    val lowered = trimmed.lowercase()
    return lowered == "tmdb" ||
        lowered == "imdb" ||
        lowered == "trakt" ||
        lowered == "tmdb:" ||
        lowered == "imdb:" ||
        lowered == "trakt:"
}
