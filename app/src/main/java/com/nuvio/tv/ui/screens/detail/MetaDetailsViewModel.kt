package com.nuvio.tv.ui.screens.detail

import kotlinx.coroutines.flow.first
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.core.player.StreamAutoPlayPolicy
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.tmdb.TmdbMetadataService
import com.nuvio.tv.core.tmdb.TmdbService
import com.nuvio.tv.core.tmdb.withLocalizedTmdbText
import com.nuvio.tv.data.local.LayoutPreferenceDataStore
import com.nuvio.tv.data.local.MDBListSettingsDataStore
import com.nuvio.tv.data.local.PlayerSettingsDataStore
import com.nuvio.tv.data.local.TraktAuthDataStore
import com.nuvio.tv.data.local.TraktSettingsDataStore
import com.nuvio.tv.data.local.TmdbSettingsDataStore
import com.nuvio.tv.data.repository.ImdbEpisodeRatingsRepository
import com.nuvio.tv.data.repository.MDBListRepository
import com.nuvio.tv.data.repository.TraktCommentsService
import com.nuvio.tv.data.repository.TraktRelatedService
import com.nuvio.tv.data.repository.parseContentIds
import com.nuvio.tv.domain.model.LibraryEntryInput
import com.nuvio.tv.domain.model.MDBListRatings
import com.nuvio.tv.domain.model.MDBListSettings
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.NextToWatch
import com.nuvio.tv.domain.model.isSeriesLikeType
import com.nuvio.tv.domain.repository.LibraryRepository
import com.nuvio.tv.domain.repository.MetaRepository
import com.nuvio.tv.domain.repository.WatchProgressRepository
import com.nuvio.tv.data.local.WatchedItemsPreferences
import com.nuvio.tv.data.local.TrailerSettingsDataStore
import com.nuvio.tv.data.mediaserver.ServerItemRef
import com.nuvio.tv.data.trailer.TrailerService
import com.nuvio.tv.core.util.withAppLocale
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import android.content.Context
import com.nuvio.tv.R
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

internal const val TAG = "MetaDetailsViewModel"

/**
 * Whether pressing Back on the full-screen trailer should hand playback back to the
 * detail page as a background trailer instead of stopping it.
 */
internal fun shouldContinueTrailerInBackgroundOnBack(
    isTrailerPlaying: Boolean,
    autoplayEnabled: Boolean,
    playInBackground: Boolean
): Boolean = isTrailerPlaying && autoplayEnabled && playInBackground

internal enum class SeasonSelectionMode {
    FOLLOW_PROGRESS,
    MANUAL,
    ENTRY_EPISODE;

    fun afterEpisodeWatchedChange(): SeasonSelectionMode =
        if (this == ENTRY_EPISODE) FOLLOW_PROGRESS else this
}

@HiltViewModel
class MetaDetailsViewModel @Inject constructor(
    @ApplicationContext internal val context: Context,
    internal val metaRepository: MetaRepository,
    internal val streamRepository: com.nuvio.tv.domain.repository.StreamRepository,
    internal val tmdbSettingsDataStore: TmdbSettingsDataStore,
    internal val tmdbService: TmdbService,
    internal val tmdbMetadataService: TmdbMetadataService,
    internal val imdbEpisodeRatingsRepository: ImdbEpisodeRatingsRepository,
    internal val mdbListRepository: MDBListRepository,
    internal val mdbListSettingsDataStore: MDBListSettingsDataStore,
    internal val libraryRepository: LibraryRepository,
    internal val watchProgressRepository: WatchProgressRepository,
    internal val watchedItemsPreferences: WatchedItemsPreferences,
    internal val trailerService: TrailerService,
    internal val trailerSettingsDataStore: TrailerSettingsDataStore,
    internal val trailerPlayerPool: com.nuvio.tv.core.player.TrailerPlayerPool,
    internal val backgroundTrailerController: com.nuvio.tv.core.player.BackgroundTrailerController,
    internal val traktAuthDataStore: TraktAuthDataStore,
    internal val traktCommentsService: TraktCommentsService,
    internal val traktRelatedService: TraktRelatedService,
    internal val traktSettingsDataStore: TraktSettingsDataStore,
    internal val simklRelatedService: com.nuvio.tv.data.simkl.SimklRelatedService,
    internal val simklAuthRepository: com.nuvio.tv.data.simkl.SimklAuthRepository,
    internal val layoutPreferenceDataStore: LayoutPreferenceDataStore,
    private val episodeShuffleStore: com.nuvio.tv.data.local.EpisodeShuffleStore,
    private val episodeShuffle: com.nuvio.tv.domain.model.EpisodeShuffle,
    private val playerSettingsDataStore: PlayerSettingsDataStore,
    internal val profileManager: ProfileManager,
    internal val activeProfileAgeGate: com.nuvio.tv.core.profile.ActiveProfileAgeGate,
    internal val metaDetailsSessionState: MetaDetailsSessionState,
    internal val watchedSeriesStateHolder: com.nuvio.tv.data.local.WatchedSeriesStateHolder,
    val posterOptions: com.nuvio.tv.ui.components.posteroptions.PosterOptionsController,
    internal val simklSyncRepository: com.nuvio.tv.data.simkl.SimklSyncRepository,
    internal val simklTrackingHistoryWriter: com.nuvio.tv.data.simkl.SimklTrackingHistoryWriter,
    savedStateHandle: SavedStateHandle
) : ViewModel() {
    internal val itemId: String = savedStateHandle["itemId"] ?: ""
    internal val isServerItem = ServerItemRef.isServerId(itemId)
    internal val itemType: String = savedStateHandle["itemType"] ?: ""
    internal val preferredAddonBaseUrl: String? = savedStateHandle["addonBaseUrl"]

    internal var shownLocaleTag = com.nuvio.tv.LocaleCache.localeTag
    internal var trailerAppLanguage: String? = null
    internal val _uiState = MutableStateFlow(MetaDetailsUiState())
    private val shuffleVisit = System.nanoTime()
    val uiState: StateFlow<MetaDetailsUiState> by lazy {
        combine(
            _uiState, episodeShuffleStore.profiles, watchProgressRepository.continueWatching
        ) { state, profile, progress ->
            applyDetailShuffle(state, profile, progress, episodeShuffle, shuffleVisit, localizedContext)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, _uiState.value)
    }

    private val _posterCardCornerRadiusDp = MutableStateFlow(12)
    val posterCardCornerRadiusDp: StateFlow<Int> = _posterCardCornerRadiusDp.asStateFlow()
    val activeProfileId: StateFlow<Int> get() = profileManager.activeProfileId

    internal val localizedContext: Context
        get() = context.withAppLocale()
    val effectiveAutoplayEnabled = playerSettingsDataStore.playerSettings
        .map(StreamAutoPlayPolicy::isEffectivelyEnabled)
        .distinctUntilChanged()

    internal var idleTimerJob: Job? = null
    internal var trailerFetchJob: Job? = null
    internal var streamPrewarmJob: Job? = null
    internal var lastPrewarmedKey: String? = null
    internal var moreLikeThisJob: Job? = null
    internal var collectionJob: Job? = null

    val lastFocusedEpisodeIdBySeason = androidx.compose.runtime.mutableStateMapOf<Int, String>()
    internal var episodeRatingsJob: Job? = null
    internal var nextToWatchJob: Job? = null
    internal var commentsJob: Job? = null
    internal var commentsLoadMoreJob: Job? = null
    internal var pendingDefaultLibraryToggle: LibraryEntryInput? = null
    internal var mdbListSettingsAtLoad: MDBListSettings? = null

    internal var trailerDelayMs = 7000L
    internal var trailerAutoplayEnabled = false
    internal var trailerPlayInBackground = false
    internal var trailerHasPlayed = false
    internal var trailerHandoffActive = false
    internal var trailerUrlIsExternal = false
    internal var handoffTrailerYoutubeKey: String? = null
    internal var seasonSelectionMode = SeasonSelectionMode.FOLLOW_PROGRESS

    internal var isPlayButtonFocused = false
    internal var hideUnreleasedContent = false
    internal var traktCommentsEnabled = false
    internal var traktAuthenticated = false
    internal var moreLikeThisSourcePreference = com.nuvio.tv.data.local.MoreLikeThisSourcePreference.TRAKT

    /** Content ID used for watch-progress and watched-items lookups.
     *  Starts as the navigation [itemId] (which may be "tmdb:123") and is
     *  updated to [Meta.id] once meta loads (typically an IMDB ID like "tt0396375").
     *  This ensures progress is read from the same key it was written under. */
    internal val _effectiveContentId = MutableStateFlow(itemId)
    internal val seriesBadgeSync =
        SeriesWatchedBadgeSync(viewModelScope, profileManager, watchedSeriesStateHolder, watchProgressRepository)
    internal val episodeSources = DetailEpisodeSources(profileManager, watchedItemsPreferences, watchProgressRepository)
    /** The profiles the state's watched episodes and episode progress were read from; null until first read. */
    internal var watchedEpisodesProfileId: Int? = null
    internal var episodeProgressProfileId: Int? = null
    internal val _optimisticMarks = mutableSetOf<Pair<Int, Int>>()
    internal val _optimisticUnmarks = mutableSetOf<Pair<Int, Int>>()

    init {
        applyTrailerHandoff()
        posterOptions.bind(viewModelScope)
        observeMetaViewSettings()
        observeTrailerAutoplaySettings()
        observeTraktCommentsAvailability()
        observeLibraryState()
        observeWatchProgress()
        observeMovieResumeProgress()
        observeWatchedEpisodes()
        observeMovieWatched()
        observeRelatedWatchedStatus()
        observeBlurUnwatchedEpisodes()
        observeSeasonPostersEnabled()
        observeEpisodeOptionsOverlayStyle()
        observeOverallRatingsVisibility()
        observeDetailImdbRatingsVisibility()
        viewModelScope.launch {
            layoutPreferenceDataStore.posterCardCornerRadiusDp
                .collect { _posterCardCornerRadiusDp.value = it }
        }
        observeShowFullReleaseDate()
        observeHideUnreleasedContent()
        observeRewatchRuns()
        loadMeta()
    }

    fun onEvent(event: MetaDetailsEvent) {
        when (event) {
            is MetaDetailsEvent.OnSeasonSelected -> selectSeason(event.season)
            is MetaDetailsEvent.OnEpisodeClick -> { /* Navigate to stream */ }
            is MetaDetailsEvent.OnCommentsModeSelected -> selectCommentsMode(event.mode)
            is MetaDetailsEvent.OnCommentsEpisodeSelected -> selectCommentsEpisode(event.video)
            MetaDetailsEvent.OnPlayClick -> { /* Start playback */ }
            MetaDetailsEvent.OnToggleLibrary -> toggleLibrary()
            MetaDetailsEvent.OnRetry -> loadMeta()
            MetaDetailsEvent.OnRetryComments -> _uiState.value.meta?.let { loadComments(it, forceRefresh = true) }
            MetaDetailsEvent.OnLoadMoreComments -> loadMoreComments()
            is MetaDetailsEvent.OnCommentSelected -> openCommentOverlay(event.review)
            is MetaDetailsEvent.OnAdvanceCommentOverlay -> advanceCommentOverlay(event.direction)
            MetaDetailsEvent.OnDismissCommentOverlay -> dismissCommentOverlay()
            MetaDetailsEvent.OnBackPress -> { /* Handle in screen */ }
            MetaDetailsEvent.OnUserInteraction -> handleUserInteraction()
            MetaDetailsEvent.OnPlayButtonFocused -> handlePlayButtonFocused()
            MetaDetailsEvent.OnTrailerButtonClick -> handleTrailerButtonClick()
            is MetaDetailsEvent.OnPlaySeasonRecap -> handlePlaySeasonRecap(event.seasonNumber)
            MetaDetailsEvent.OnTrailerEnded -> handleTrailerEnded()
            MetaDetailsEvent.OnTrailerBackPress -> handleTrailerBackPress()
            is MetaDetailsEvent.OnSharedTrailerSelected -> handleSharedTrailerSelected(event.trailer)
            MetaDetailsEvent.OnDismissSharedTrailer -> dismissSharedTrailerOverlay()
            MetaDetailsEvent.OnRetrySharedTrailer -> retrySharedTrailer()
            MetaDetailsEvent.OnToggleMovieWatched -> toggleMovieWatched()
            is MetaDetailsEvent.OnToggleEpisodeWatched -> toggleEpisodeWatched(event.video)
            is MetaDetailsEvent.OnMarkEpisodeRewatched -> markEpisodeRewatched(event.video)
            is MetaDetailsEvent.OnUnmarkEpisodeRewatched -> unmarkEpisodeRewatched(event.video)
            is MetaDetailsEvent.OnMarkSeasonWatched -> markSeasonWatched(event.season)
            is MetaDetailsEvent.OnMarkSeasonUnwatched -> markSeasonUnwatched(event.season)
            is MetaDetailsEvent.OnMarkPreviousEpisodesWatched -> markPreviousEpisodesWatched(event.video)
            is MetaDetailsEvent.OnMarkPreviousSeasonsWatched -> markPreviousSeasonsWatched(event.season)
            MetaDetailsEvent.OnLibraryLongPress -> openListPicker()
            is MetaDetailsEvent.OnPickerMembershipToggled -> togglePickerMembership(event.listKey)
            MetaDetailsEvent.OnPickerSave -> savePickerMembership()
            MetaDetailsEvent.OnPickerDismiss -> dismissListPicker()
            MetaDetailsEvent.OnRemovalConfirmed -> confirmPickerRemoval()
            MetaDetailsEvent.OnRemovalCancelled -> cancelPickerRemoval()
            is MetaDetailsEvent.OnShowMessage -> showMessage(event.message, event.isError)
            MetaDetailsEvent.OnClearMessage -> clearMessage()
            MetaDetailsEvent.OnLifecyclePause -> handleLifecyclePause()
        }
    }

    suspend fun setEpisodeShuffle(settings: com.nuvio.tv.domain.model.EpisodeShuffleSettings): Boolean {
        val meta = uiState.value.meta ?: return false
        val profileId = profileManager.activeProfileId.value
        val previous = uiState.value.episodeShuffle
        return try {
            episodeShuffleStore.save(meta.id, settings, profileId)
            if (profileManager.activeProfileId.value != profileId) return false
            if (previous.enabled != settings.enabled || (settings.enabled && previous.includeWatched != settings.includeWatched)) {
                val message = when {
                    !settings.enabled -> R.string.shuffle_disabled
                    settings.includeWatched -> R.string.shuffle_enabled_all
                    else -> R.string.shuffle_enabled_unwatched
                }
                showMessage(localizedContext.getString(message))
            }
            true
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            showMessage(localizedContext.getString(R.string.shuffle_save_failed), isError = true)
            false
        }
    }

    internal fun NextToWatch.resolveForMeta(meta: Meta): NextToWatch? {
        val isSeries = isSeriesLikeType(meta.apiType)
        if (!isSeries) return copy(nextVideoId = meta.id)

        val matchingEpisode = if (nextSeason != null && nextEpisode != null) {
            meta.videos.firstOrNull { video ->
                video.season == nextSeason && video.episode == nextEpisode
            }
        } else {
            nextVideoId?.let { id -> meta.videos.firstOrNull { it.id == id } }
        } ?: return null

        return copy(nextVideoId = matchingEpisode.id)
    }

    internal class CachedMdbListRatings(val ratings: MDBListRatings, val order: List<String>)

    fun isSeasonFullyWatched(season: Int): Boolean {
        val state = _uiState.value
        val meta = state.meta ?: return false
        // For "other" type, use episodesForSeason which has synthetic season/episode.
        // For regular series, use meta.videos to support checking any season.
        val episodes = if (meta.apiType.equals("other", ignoreCase = true)) {
            state.episodesForSeason.filter { it.season == season && it.episode != null }
        } else {
            meta.videos.filter { it.season == season && it.episode != null }
        }
        if (episodes.isEmpty()) return false
        return episodes.all { video ->
            val s = video.season ?: return@all false
            val e = video.episode ?: return@all false
            state.episodeProgressMap[s to e]?.isCompleted() == true
                || state.watchedEpisodes.contains(s to e)
        }
    }

    internal fun Meta.toLibraryEntryInput(): LibraryEntryInput {
        val year = Regex("(\\d{4})").find(releaseInfo ?: "")
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
        val parsedIds = parseContentIds(id)
        return LibraryEntryInput(
            itemId = id,
            itemType = apiType,
            title = name,
            year = year,
            traktId = parsedIds.trakt,
            imdbId = parsedIds.imdb,
            tmdbId = parsedIds.tmdb,
            poster = poster,
            posterShape = posterShape,
            background = background,
            logo = logo,
            description = description,
            releaseInfo = releaseInfo,
            imdbRating = imdbRating,
            genres = genres,
            addonBaseUrl = preferredAddonBaseUrl
        )
    }

    fun getNextEpisodeInfo(): String? {
        val nextToWatch = _uiState.value.nextToWatch
        return nextToWatch?.displayText
    }

    // --- Trailer ---

    override fun onCleared() {
        super.onCleared()
        idleTimerJob?.cancel()
        trailerFetchJob?.cancel()
        nextToWatchJob?.cancel()
    }
}
