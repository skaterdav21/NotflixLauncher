package com.nuvio.tv.ui.screens.player

import androidx.compose.runtime.Immutable
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.core.tmdb.TmdbService
import com.nuvio.tv.data.local.LayoutPreferenceDataStore
import com.nuvio.tv.data.local.MDBListSettingsDataStore
import com.nuvio.tv.data.local.PauseScreenPart
import com.nuvio.tv.data.local.PlayerSettingsDataStore
import com.nuvio.tv.data.repository.AddonEpisodeAirDate
import com.nuvio.tv.data.repository.ImdbEpisodeRatingsRepository
import com.nuvio.tv.data.repository.MDBListRepository
import com.nuvio.tv.data.repository.TraktCommentsService
import com.nuvio.tv.domain.model.DetailImdbRatingsVisibility
import com.nuvio.tv.domain.model.MDBListRatings
import com.nuvio.tv.domain.model.MDBListSettings
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.TraktCommentReview
import com.nuvio.tv.domain.model.Video
import com.nuvio.tv.domain.repository.MetaRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

private const val LOAD_TIMEOUT_MS = 15_000L
private const val MAX_REVIEWS = 8
private const val MIN_REVIEW_LENGTH = 20
private val IMDB_ID_REGEX = Regex("tt\\d+")
private val WHITESPACE_REGEX = Regex("\\s+")
private val SERIES_TYPES = setOf("series", "tv")

/** What the pause screen shows on top of the title's own details, which the player already has. */
@Immutable
internal data class PauseScreenExtras(
    val parts: Set<PauseScreenPart> = PauseScreenPart.entries.toSet(),
    /** Age rating, runtime and genres. */
    val details: List<String> = emptyList(),
    val ratings: MDBListRatings? = null,
    val ratingOrder: List<String> = MDBListSettings.DEFAULT_RATING_ORDER,
    val reviews: List<TraktCommentReview> = emptyList()
)

private data class PausedTitle(val id: String, val type: String, val season: Int?, val episode: Int?) {
    val isSeries: Boolean get() = type in SERIES_TYPES
}

private data class PauseRatings(val ratings: MDBListRatings, val order: List<String>)

/** Loads the pause screen's ratings and reviews. It starts on pause, so they are usually in before the screen comes up. */
class PauseScreenExtrasLoader @Inject constructor(
    private val metaRepository: MetaRepository,
    private val mdbListRepository: MDBListRepository,
    private val mdbListSettingsDataStore: MDBListSettingsDataStore,
    private val imdbEpisodeRatingsRepository: ImdbEpisodeRatingsRepository,
    private val traktCommentsService: TraktCommentsService,
    private val tmdbService: TmdbService,
    private val layoutPreferenceDataStore: LayoutPreferenceDataStore,
    private val playerSettingsDataStore: PlayerSettingsDataStore
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    internal fun extras(state: Flow<PlayerUiState>, contentId: String?, contentType: String?): Flow<PauseScreenExtras> {
        val parts = playerSettingsDataStore.playerSettings.map { it.pauseScreenParts }.distinctUntilChanged()
        val paused = state.map { it.pausedTitle(contentId, contentType) }.distinctUntilChanged()
        return combine(parts, paused) { shown, title -> shown to title }
            .transformLatest { (shown, title) ->
                // Nothing is sent on resume, so the screen keeps its content while it fades out.
                if (title != null) emitAll(load(title, shown))
            }
    }

    private fun PlayerUiState.pausedTitle(contentId: String?, contentType: String?): PausedTitle? {
        val type = contentType?.lowercase()
        if (contentId.isNullOrBlank() || (type != "movie" && type !in SERIES_TYPES)) return null
        val paused = !isPlaying && !isBuffering && !showLoadingOverlay && !playbackEnded && error == null
        if (!pauseOverlayEnabled || !paused || isLive) return null
        return PausedTitle(contentId, type.orEmpty(), currentSeason, currentEpisode)
    }

    private fun load(title: PausedTitle, parts: Set<PauseScreenPart>): Flow<PauseScreenExtras> = flow {
        val empty = PauseScreenExtras(parts = parts)
        emit(empty)
        val meta = quietly { loadMeta(title) } ?: return@flow
        val video = meta.videos.firstOrNull { it.season == title.season && it.episode == title.episode }
            .takeIf { title.isSeries }
        val base = empty.copy(details = pauseDetails(meta, title.isSeries))
        val ratings: Flow<PauseRatings?> = flow {
            emit(null)
            if (PauseScreenPart.RATINGS in parts) emit(quietly { loadRatings(title, meta, video) })
        }
        val reviews: Flow<List<TraktCommentReview>> = flow {
            emit(emptyList())
            if (PauseScreenPart.REVIEWS in parts) emit(quietly { loadReviews(title, meta, video) }.orEmpty())
        }
        emitAll(
            combine(ratings, reviews) { loadedRatings, loadedReviews ->
                base.copy(
                    ratings = loadedRatings?.ratings,
                    ratingOrder = loadedRatings?.order ?: base.ratingOrder,
                    reviews = loadedReviews
                )
            }
        )
    }

    private suspend fun loadMeta(title: PausedTitle): Meta? {
        metaRepository.getCachedMeta(title.type, title.id)?.let { return it }
        val result = metaRepository.getMetaFromAllAddons(type = title.type, id = title.id)
            .first { it !is NetworkResult.Loading }
        return (result as? NetworkResult.Success)?.data
    }

    /** An episode shows only its own rating: the show's score says nothing about the episode on screen. */
    private suspend fun loadRatings(title: PausedTitle, meta: Meta, video: Video?): PauseRatings? {
        val visibility = layoutPreferenceDataStore.detailImdbRatingsVisibility.first()
        if (title.isSeries) {
            if (!visibility.showEpisodeRating(isWatched = false)) return null
            val rating = loadEpisodeRating(title, meta) ?: video?.rating ?: return null
            return PauseRatings(MDBListRatings(imdb = rating), listOf("imdb"))
        }

        val settings = mdbListSettingsDataStore.settings.first()
        val fromMdbList = quietly { mdbListRepository.getRatingsForMeta(meta, title.id, title.type) }?.ratings
        if (fromMdbList != null) return PauseRatings(fromMdbList, settings.enabledRatingOrder())
        val imdb = meta.imdbRating?.takeIf { it > 0f && visibility != DetailImdbRatingsVisibility.HIDE_ALL } ?: return null
        return PauseRatings(MDBListRatings(imdb = imdb.toDouble()), listOf("imdb"))
    }

    private suspend fun loadEpisodeRating(title: PausedTitle, meta: Meta): Double? {
        val season = title.season ?: return null
        val episode = title.episode ?: return null
        val imdbId = IMDB_ID_REGEX.find(meta.id)?.value ?: IMDB_ID_REGEX.find(title.id)?.value ?: meta.imdbId
        val tmdbId = tmdbService.ensureTmdbId(meta.id, title.type, fallbackImdbId = imdbId)?.toIntOrNull()
        return imdbEpisodeRatingsRepository.getEpisodeRatings(
            imdbId = imdbId,
            tmdbId = tmdbId,
            addonEpisodes = meta.videos.map { AddonEpisodeAirDate(it.season, it.episode, it.released) }
        )[season to episode]
    }

    /** An episode shows only its own reviews: reviews of the whole show give away what is still to come. */
    private suspend fun loadReviews(title: PausedTitle, meta: Meta, video: Video?): List<TraktCommentReview> {
        if (title.isSeries && video == null) return emptyList()
        val page = traktCommentsService.getCommentsPage(
            meta = meta,
            fallbackItemId = title.id,
            fallbackItemType = title.type,
            targetEpisode = video
        )
        return pauseReviews(page.items)
    }

    /** The pause screen never shows an error or waits: what can't be loaded is left out. */
    private suspend fun <T> quietly(block: suspend () -> T?): T? = try {
        withTimeoutOrNull(LOAD_TIMEOUT_MS) { block() }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
}

/** The most-liked reviews worth reading at a glance, never one marked as a spoiler. */
internal fun pauseReviews(reviews: List<TraktCommentReview>): List<TraktCommentReview> =
    reviews.asSequence()
        .filterNot { it.hasSpoilerContent }
        .map { it.copy(comment = it.comment.replace(WHITESPACE_REGEX, " ").trim()) }
        .filter { it.comment.length >= MIN_REVIEW_LENGTH }
        .take(MAX_REVIEWS)
        .toList()

private fun pauseDetails(meta: Meta, isSeries: Boolean): List<String> = listOfNotNull(
    meta.ageRating,
    meta.runtime.takeUnless { isSeries },
    meta.genres.take(2).joinToString(", ")
).filter { it.isNotBlank() }
