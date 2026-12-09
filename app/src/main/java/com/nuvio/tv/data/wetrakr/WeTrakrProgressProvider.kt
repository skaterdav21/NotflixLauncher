package com.nuvio.tv.data.wetrakr

import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.tracking.TrackingMediaKind
import com.nuvio.tv.core.tracking.TrackingMediaReference
import com.nuvio.tv.core.tracking.TrackingMutationResult
import com.nuvio.tv.core.tracking.TrackingProgressProvider
import com.nuvio.tv.core.tracking.TrackingProviderId
import com.nuvio.tv.core.tracking.TrackingRatingProvider
import com.nuvio.tv.core.tracking.TrackingRefreshIntent
import com.nuvio.tv.data.local.LayoutPreferenceDataStore
import com.nuvio.tv.domain.model.WatchProgress
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Singleton
class WeTrakrProgressProvider @Inject internal constructor(
    private val sync: WeTrakrSyncRepository,
    private val api: WeTrakrApiClient,
    private val writes: WeTrakrWrites,
    auth: WeTrakrAuthStore,
    profiles: ProfileManager,
    layout: LayoutPreferenceDataStore
) : TrackingProgressProvider {
    private val coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val providerId = TrackingProviderId.WETRAKR
    override val isAuthenticated = combine(auth.state, profiles.activeProfileId) { authorization, profileId ->
        authorization.isAuthenticated && authorization.scope.profileId == profileId
    }.distinctUntilChanged()
    private val projection = combine(sync.projectionState, auth.state, profiles.activeProfileId) { state, authorization, profileId ->
        if (authorization.isAuthenticated && authorization.scope.profileId == profileId && state.scope == authorization.scope) {
            state.projection
        } else {
            WeTrakrProjection.Empty
        }
    }.distinctUntilChanged()

    override val allProgress = projection.map { it.progress }.loadOnStart()
    override val watchedItems = projection.map { it.watchedItems }.loadOnStart()
    override val watchedMovieIds = projection.map { it.watchedMovieIds }.loadOnStart()
    override val nextUpSeeds = combine(projection, layout.nextUpFromFurthestEpisode) { projection, furthest ->
        projection.nextUp(furthest)
    }.loadOnStart()
    override val remoteProgressLoaded = combine(sync.state, auth.state, profiles.activeProfileId) { state, authorization, profileId ->
        state.hasLoaded && state.scope == authorization.scope && authorization.scope.profileId == profileId &&
            authorization.isAuthenticated
    }.distinctUntilChanged()

    override fun episodeProgress(contentId: String): Flow<Map<Pair<Int, Int>, WatchProgress>> =
        projection.map { it.episodeProgress(contentId) }.loadOnStart()

    override fun airedEpisodeOrder(contentId: String): Flow<List<Pair<Int, Int>>> = flowOf(emptyList())

    override fun isWatched(contentId: String, videoId: String?, season: Int?, episode: Int?): Flow<Boolean> =
        projection.map { it.isWatched(contentId, season, episode) }.loadOnStart()

    override suspend fun watchedShowEpisodes(): Map<String, Set<Pair<Int, Int>>> {
        sync.ensureLoaded()
        sync.refresh(TrackingRefreshIntent.AUTOMATIC)
        return sync.currentProjection().watchedShowEpisodes
    }

    override suspend fun showIdSiblings(): Map<String, Set<String>> {
        sync.ensureLoaded()
        return sync.currentProjection().showIdSiblings
    }

    override suspend fun refresh(intent: TrackingRefreshIntent) {
        sync.ensureLoaded()
        sync.refresh(intent)
    }

    override suspend fun removeProgress(contentId: String, season: Int?, episode: Int?) {
        val scope = sync.currentScope()
        val playback = sync.currentProjection().playbackFor(contentId, season, episode)
        if (playback != null) {
            sync.removePlayback(scope, listOf(playback))
            try {
                writes.cancelPlayback(scope, playback)
            } catch (error: CancellationException) {
                throw error
            } catch (error: WeTrakrAuthException) {
                throw error
            } catch (_: Exception) {
            }
        }
        // A "continue watching" entry built from the latest watched episode is dismissed for that episode.
        val seed = sync.currentProjection().seeds.firstOrNull { it.contentId == contentId }
        if (seed != null) sync.dismiss(scope, mapOf(weTrakrShowKey(contentId) to seed.lastWatched))
    }

    override fun applyOptimisticProgress(progress: WatchProgress, quiet: Boolean) = Unit
    override fun applyOptimisticRemoval(contentId: String, season: Int?, episode: Int?) = Unit
    override fun clearOptimistic() = Unit
    override fun isHiddenFromProgress(contentId: String): Boolean = false

    override suspend fun prepareNextUpSeed(progress: WatchProgress): WatchProgress = progress

    private fun <T> Flow<T>.loadOnStart(): Flow<T> = onStart {
        sync.ensureLoaded()
        sync.refreshAsync(TrackingRefreshIntent.AUTOMATIC)
    }.distinctUntilChanged()
}

@Singleton
class WeTrakrRatings @Inject internal constructor(
    private val api: WeTrakrApiClient,
    private val sync: WeTrakrSyncRepository
) : TrackingRatingProvider {
    override val providerId = TrackingProviderId.WETRAKR
    override val changes: Flow<Any?> = sync.state

    override fun supports(media: TrackingMediaReference): Boolean = media.ids.toWeTrakrIds().hasAny

    override fun rating(media: TrackingMediaReference): Double? {
        val ids = media.ids.toWeTrakrIds()
        val type = ratingType(media)
        val season = media.episode?.season
        val number = media.episode?.number
        val probe = WeTrakrRatingEntry(type = type, ids = ids, season = season, number = number, rating = 0.0)
        return sync.currentSnapshot()?.ratings?.firstOrNull { it.sameTargetAs(probe) }?.rating
    }

    override suspend fun rate(profileId: Int, media: TrackingMediaReference, rating: Int?): TrackingMutationResult {
        val scope = sync.currentScope()
        if (scope.profileId != profileId) return TrackingMutationResult(attemptedCount = 1, notFoundCount = 1)
        val ids = media.ids.toWeTrakrIds()
        if (!ids.hasAny) return TrackingMutationResult(attemptedCount = 1, notFoundCount = 1)
        val type = ratingType(media)
        val episode = media.episode
        val body = buildJsonObject {
            val item = buildJsonObject {
                put("ids", ids.toJson())
                if (rating != null) put("rating", rating)
                if (type == WeTrakrMediaType.EPISODE && episode != null) {
                    put("season", episode.season ?: 1)
                    put("number", episode.number)
                }
            }
            val key = when (type) {
                WeTrakrMediaType.MOVIE -> "movies"
                WeTrakrMediaType.EPISODE -> "episodes"
                else -> "shows"
            }
            put(key, buildJsonArray { add(item) })
        }
        val response = api.post(scope, if (rating == null) "/sync/ratings/remove" else "/sync/ratings", body)
        val failed = response.notFoundCount() > 0
        if (!failed) {
            sync.applyRating(
                scope,
                WeTrakrRatingEntry(type = type, ids = ids, season = episode?.season, number = episode?.number, rating = rating?.toDouble() ?: 0.0),
                rating?.toDouble()
            )
        }
        return TrackingMutationResult(attemptedCount = 1, notFoundCount = if (failed) 1 else 0)
    }

    override fun onEnabled() {
        sync.refreshAsync(TrackingRefreshIntent.INVALIDATED)
    }

    private fun ratingType(media: TrackingMediaReference): String = when {
        media.kind == TrackingMediaKind.MOVIE -> WeTrakrMediaType.MOVIE
        media.episode != null -> WeTrakrMediaType.EPISODE
        else -> WeTrakrMediaType.SHOW
    }
}
