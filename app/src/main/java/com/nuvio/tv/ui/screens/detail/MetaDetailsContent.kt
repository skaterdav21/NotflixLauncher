package com.nuvio.tv.ui.screens.detail

import androidx.compose.foundation.layout.padding
import androidx.compose.ui.platform.testTag
import androidx.tv.material3.Text
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.draw.drawWithContent
import com.nuvio.tv.ui.util.towardEnd
import com.nuvio.tv.ui.navigation.DetailEntryEpisodeFocus
import com.nuvio.tv.ui.util.isRtlLayout
import com.nuvio.tv.ui.components.LocalPlaybackAvailability
import com.nuvio.tv.ui.navigation.LocalDetailChildClosedEpoch
import com.nuvio.tv.ui.navigation.LocalDetailChildOverlayVisible
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.theme.NuvioMotion
import android.view.KeyEvent
import android.os.SystemClock
import androidx.compose.animation.Crossfade
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewResponder
import androidx.compose.foundation.relocation.bringIntoViewResponder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.drawBehind
import com.nuvio.tv.core.player.LocalBackgroundTrailerController
import androidx.compose.ui.graphics.Paint
import androidx.compose.runtime.State
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.role
import com.nuvio.tv.R
import com.nuvio.tv.ui.util.dpadVerticalFastScroll
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.nuvio.tv.ui.util.recompositionHighlighter
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListPrefetchStrategy
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.tv.material3.ExperimentalTvMaterial3Api
import coil3.request.ImageRequest
import coil3.request.crossfade
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.isSeriesLikeType
import com.nuvio.tv.domain.model.DetailImdbRatingsVisibility
import com.nuvio.tv.domain.model.EpisodeOptionsOverlayStyle
import com.nuvio.tv.domain.model.HomeImdbRatingsVisibility
import com.nuvio.tv.domain.model.LibrarySourceMode
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.RandomEpisodePicker
import com.nuvio.tv.domain.model.MetaCastMember
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.MetaTrailer
import com.nuvio.tv.domain.model.MDBListRatings
import com.nuvio.tv.domain.model.NextToWatch
import com.nuvio.tv.domain.model.TraktCommentReview
import com.nuvio.tv.domain.model.Video
import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.ui.components.PlayManualOverrideDialog
import com.nuvio.tv.ui.components.SynopsisOverlay
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun MetaDetailsContent(
    modifier: Modifier = Modifier,
    drawBackground: Boolean = false,
    activeProfileId: Int = 1,
    heroBackdropUrl: String? = null,
    meta: Meta,
    openedWithId: String,
    entryEpisodeFocus: DetailEntryEpisodeFocus? = null,
    detailReturnEpisodeFocusRequest: DetailReturnEpisodeFocusRequest? = null,
    onDetailReturnEpisodeFocusConsumed: () -> Unit,
    lastFocusedEpisodeIdBySeason: MutableMap<Int, String>,
    heroRestoreToken: Int = 0,
    seasons: List<Int>,
    selectedSeason: Int,
    episodesForSeason: List<Video>,
    isInLibrary: Boolean,
    librarySourceMode: LibrarySourceMode,
    nextToWatch: NextToWatch?,
    episodeProgressMap: Map<Pair<Int, Int>, WatchProgress>,
    watchedEpisodes: Set<Pair<Int, Int>>,
    rewatchEpisodes: Set<Pair<Int, Int>> = emptySet(),
    episodeWatchedPendingKeys: Set<String>,
    blurUnwatchedEpisodes: Boolean,
    seasonPostersEnabled: Boolean,
    episodeShuffle: com.nuvio.tv.domain.model.EpisodeShuffleSettings,
    onEpisodeShuffleChange: (com.nuvio.tv.domain.model.EpisodeShuffleSettings) -> Unit,
    episodeOptionsOverlayStyle: EpisodeOptionsOverlayStyle,
    showFullReleaseDate: Boolean,
    overallRatingsVisibility: HomeImdbRatingsVisibility,
    detailImdbRatingsVisibility: DetailImdbRatingsVisibility,
    isMovieWatched: Boolean,
    isMovieWatchedPending: Boolean,
    moreLikeThis: List<MetaPreview>,
    moreLikeThisSource: MoreLikeThisSource?,
    posterCardCornerRadiusDp: Int = 12,
    collection: List<MetaPreview>,
    collectionName: String?,
    relatedWatchedStatus: Map<String, Boolean> = emptyMap(),
    episodeImdbRatings: Map<Pair<Int, Int>, Double>,
    isEpisodeRatingsLoading: Boolean,
    episodeRatingsError: String?,
    mdbListRatings: MDBListRatings?,
    mdbListRatingOrder: List<String> = com.nuvio.tv.domain.model.MDBListSettings.DEFAULT_RATING_ORDER,
    isMdbListRatingsActive: Boolean,
    tmdbRating: Float?,
    comments: List<TraktCommentReview>,
    commentsCurrentPage: Int,
    commentsPageCount: Int,
    isCommentsLoading: Boolean,
    isCommentsLoadingMore: Boolean,
    commentsError: String?,
    shouldShowCommentsSection: Boolean,
    commentsMode: CommentsMode,
    commentsEpisodeTarget: Video?,
    selectedComment: TraktCommentReview?,
    onSeasonSelected: (Int) -> Unit,
    onEntryEpisodeSeasonSelected: (Int) -> Unit,
    onEpisodeClick: (Video) -> Unit,
    onEpisodeManualPlayClick: (Video) -> Unit,
    onEpisodeStartFromBeginningClick: (Video) -> Unit = {},
    onPlayClick: (String) -> Unit,
    onDownload: ((Video?) -> Unit)?,
    onPlayManuallyClick: (String) -> Unit,
    onNotflixDownload: ((Video?) -> Unit)? = null,
    onPlayStartFromBeginningClick: (String) -> Unit = {},
    showManualPlayOption: Boolean,
    onPlayButtonFocused: () -> Unit,
    onToggleLibrary: () -> Unit,
    onLibraryLongPress: () -> Unit,
    onToggleMovieWatched: () -> Unit,
    onToggleEpisodeWatched: (Video) -> Unit,
    onMarkEpisodeRewatched: (Video) -> Unit = {},
    onUnmarkEpisodeRewatched: (Video) -> Unit = {},
    onMarkSeasonWatched: (Int) -> Unit,
    onMarkSeasonUnwatched: (Int) -> Unit,
    onMarkPreviousEpisodesWatched: (Video) -> Unit,
    onMarkPreviousSeasonsWatched: (Int) -> Unit,
    isSeasonFullyWatched: (Int) -> Boolean,
    trailerUrl: String?,
    trailerAudioUrl: String?,
    isTrailerPlaying: Boolean,
    isBackgroundTrailerPlaying: Boolean,
    pauseBackgroundTrailerOnScroll: Boolean,
    isTrailerPaused: Boolean = false,
    showTrailerControls: Boolean,
    hideLogoDuringTrailer: Boolean,
    trailerButtonEnabled: Boolean,
    isSharedTrailerOverlayVisible: Boolean,
    isSharedTrailerLoading: Boolean,
    sharedTrailerUrl: String?,
    sharedTrailerAudioUrl: String?,
    sharedTrailerErrorMessage: String?,
    selectedSharedTrailer: MetaTrailer?,
    trailerSeekToken: Int,
    trailerSeekDeltaMs: Long,
    onTrailerControlKey: (keyCode: Int, action: Int, repeatCount: Int) -> Boolean,
    onTrailerProgressChanged: (Long, Long) -> Unit,
    onTrailerEnded: () -> Unit,
    onTrailerButtonClick: () -> Unit,
    onPlaySeasonRecap: (Int) -> Unit = {},
    onSharedTrailerSelected: (MetaTrailer) -> Unit,
    onDismissSharedTrailer: () -> Unit,
    onRetrySharedTrailer: () -> Unit,
    onRetryComments: () -> Unit,
    onLoadMoreComments: () -> Unit,
    onCommentsModeSelected: (CommentsMode) -> Unit,
    onCommentsEpisodeSelected: (Video) -> Unit,
    onCommentClick: (TraktCommentReview) -> Unit,
    onShowPreviousComment: () -> Unit,
    onShowNextComment: () -> Unit,
    onDismissCommentOverlay: () -> Unit,
    commentOverlayDirection: Int,
    restorePlayFocusAfterTrailerBackToken: Int,
    restoreSharedTrailerFocusToken: Int,
    onSharedTrailerFocusRestored: () -> Unit,
    onNavigateToCastDetail: (personId: Int, personName: String, preferCrew: Boolean) -> Unit = { _, _, _ -> },
    onNavigateToTmdbEntityBrowse: (entityKind: String, entityId: Int, entityName: String, sourceType: String) -> Unit = { _, _, _, _ -> },
    onNavigateToDetail: (itemId: String, itemType: String, addonBaseUrl: String?) -> Unit = { _, _, _ -> },
    onPosterLongPress: (MetaPreview) -> Unit = {},
    wikipediaExtract: com.nuvio.tv.data.wikipedia.WikipediaExtract? = null,
    onScrolledPastHero: (Boolean) -> Unit = {}
) {
    val notflix = com.nuvio.tv.ui.appearance.LocalNotflixPresentation.current.active
    var notflixPanelHasFocus by remember { mutableStateOf(false) }
    val notflixPanelFocusState = rememberUpdatedState(notflixPanelHasFocus)
    val playbackAvailability = LocalPlaybackAvailability.current
    val canLoadMoreComments = commentsCurrentPage in 1 until commentsPageCount
    val selectedCommentIndex = remember(comments, selectedComment?.id) {
        selectedComment?.let { review -> comments.indexOfFirst { it.id == review.id } } ?: -1
    }
    val isSeries = remember(meta.type, meta.videos) {
        meta.type == ContentType.SERIES || meta.videos.isNotEmpty()
    }
    val defaultSeriesVideo = remember(meta.behaviorHints?.defaultVideoId, meta.videos) {
        val defaultVideoId = meta.behaviorHints?.defaultVideoId
        meta.videos.firstOrNull { it.id == defaultVideoId && it.available != false }
    }
    val nextEpisode = remember(episodesForSeason) { episodesForSeason.firstOrNull() }
    val heroVideo = remember(meta, nextToWatch, episodesForSeason) {
        resolveHeroPlaybackVideo(
            meta = meta,
            nextToWatch = nextToWatch,
            episodesForSeason = episodesForSeason
        )
    }
    val isPlayEnabled = playbackAvailability.canStream(
        type = meta.apiType,
        videoId = heroVideo?.id ?: meta.id,
        contentId = meta.id,
        video = heroVideo,
        fallbackVideoId = if (heroVideo == null) meta.imdbId else null
    )
    val sourceLine = if (isPlayEnabled) SearchBeforePlay(meta.apiType, meta.id, heroVideo?.id ?: meta.id, heroVideo?.season, heroVideo?.episode).value else null
    val canPlayEpisode = remember(playbackAvailability, meta.apiType, meta.id) {
        { video: Video -> playbackAvailability.canStream(meta.apiType, video.id, meta.id, video) }
    }
    val nestedPrefetchStrategy = remember { LazyListPrefetchStrategy(nestedPrefetchItemCount = 2) }
    val detailCacheWindow = remember { LazyLayoutCacheWindow(aheadFraction = 1f, behindFraction = 1f) }
    val listState = rememberLazyListState(
        cacheWindow = detailCacheWindow,
        initialFirstVisibleItemIndex = if (
            entryEpisodeFocus != null || detailReturnEpisodeFocusRequest?.episode != null
        ) 1 else 0
    )
    val castRowListState = rememberLazyListState(prefetchStrategy = nestedPrefetchStrategy)
    val moreLikeThisListState = rememberLazyListState(prefetchStrategy = nestedPrefetchStrategy)
    val trailerListState = rememberLazyListState(prefetchStrategy = nestedPrefetchStrategy)
    val collectionListState = rememberLazyListState(prefetchStrategy = nestedPrefetchStrategy)
    val commentsListState = rememberLazyListState(prefetchStrategy = nestedPrefetchStrategy)
    val networkLogosListState = rememberLazyListState(prefetchStrategy = nestedPrefetchStrategy)
    val productionLogosListState = rememberLazyListState(prefetchStrategy = nestedPrefetchStrategy)
    var lastFocusedCastKey by rememberSaveable(meta.id) { mutableStateOf<String?>(null) }
    var lastFocusedMoreLikeItemId by rememberSaveable(meta.id) { mutableStateOf<String?>(null) }
    var lastFocusedTrailerId by rememberSaveable(meta.id) { mutableStateOf<String?>(null) }
    var lastFocusedCollectionItemId by rememberSaveable(meta.id) { mutableStateOf<String?>(null) }
    var lastFocusedNetworkCompanyId by rememberSaveable(meta.id) { mutableStateOf<Int?>(null) }
    var lastFocusedProductionCompanyId by rememberSaveable(meta.id) { mutableStateOf<Int?>(null) }
    var savedRestoreScrollIndex by rememberSaveable(meta.id) { mutableIntStateOf(-1) }
    var savedRestoreScrollOffset by rememberSaveable(meta.id) { mutableIntStateOf(0) }
    var pinnedPageIndex by remember { mutableIntStateOf(-1) }
    var pinnedPageOffset by remember { mutableIntStateOf(0) }
    var detailFastScrolling by remember { mutableStateOf(false) }
    var detailFastScrollToken by remember { mutableIntStateOf(0) }
    // Suppress auto-scroll when hero buttons get focus
    val heroNoScrollResponder = remember {
        object : BringIntoViewResponder {
            override fun calculateRectForParent(localRect: Rect): Rect = Rect.Zero
            override suspend fun bringChildIntoView(localRect: () -> Rect?) { }
        }
    }
    val selectedSeasonFocusRequester = remember { FocusRequester() }
    val heroPlayButtonFocusRequester = remember { FocusRequester() }
    var synopsisTruncated by remember(meta.id, meta.description) { mutableStateOf(false) }
    val heroPlayFocusRequester = if (synopsisTruncated || !isPlayEnabled) null else heroPlayButtonFocusRequester
    val castTabFocusRequester = remember { FocusRequester() }
    val moreLikeTabFocusRequester = remember { FocusRequester() }
    val trailerTabFocusRequester = remember { FocusRequester() }
    val collectionTabFocusRequester = remember { FocusRequester() }
    val ratingsTabFocusRequester = remember { FocusRequester() }
    val ratingsContentFocusRequester = remember { FocusRequester() }
    val ratingsGridFocusRequester = remember { FocusRequester() }
    val castSectionFocusRequester = remember { FocusRequester() }
    val moreLikeSectionFocusRequester = remember { FocusRequester() }
    val trailerSectionFocusRequester = remember { FocusRequester() }
    val collectionSectionFocusRequester = remember { FocusRequester() }
    val commentsTitleModeFocusRequester = remember { FocusRequester() }
    val commentsEpisodeModeFocusRequester = remember { FocusRequester() }
    val commentsRowEntryFocusRequester = remember { FocusRequester() }
    val networkSectionFocusRequester = remember { FocusRequester() }
    val productionSectionFocusRequester = remember { FocusRequester() }
    var pendingRestoreType by rememberSaveable { mutableStateOf<RestoreTarget?>(null) }
    var pendingRestoreEpisodeId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingRestoreCastPersonId by rememberSaveable { mutableStateOf<Int?>(null) }
    var pendingRestoreMoreLikeItemId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingRestoreCollectionItemId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingRestoreCompanyId by rememberSaveable { mutableStateOf<Int?>(null) }
    var restoreFocusToken by rememberSaveable { mutableIntStateOf(0) }
    // Season + direction (1 = focus first episode, -1 = focus last episode) requested by
    // pressing past the edge of the episode row. Resolved once the new season's episodes load.
    var pendingSeasonEdgeFocus by remember(meta.id) { mutableStateOf<Pair<Int, Int>?>(null) }
    var seasonEdgePageScroll by remember(meta.id) { mutableStateOf<Pair<Int, Int>?>(null) }
    var commentsEntryFocusToken by rememberSaveable { mutableIntStateOf(0) }
    var companyRestoreToken by rememberSaveable { mutableIntStateOf(0) }
    var restoreOnNextResume by rememberSaveable { mutableStateOf(false) }
    var consumeReturnEpisodeFocusOnClear by rememberSaveable(meta.id) { mutableStateOf(false) }
    var initialHeroFocusRequested by rememberSaveable(meta.id) { mutableStateOf(false) }
    var entryEpisodeFocusPending by rememberSaveable(entryEpisodeFocus) {
        mutableStateOf(entryEpisodeFocus != null)
    }
    val entryFocusEpisode = remember(entryEpisodeFocus, meta.videos) {
        entryEpisodeFocus?.resolveEpisode(meta.videos)
    }
    val entryFocusSeason = entryFocusEpisode?.season
        ?.takeIf { isSeries && it in seasons }
    val awaitingEntryEpisodeFocus = entryEpisodeFocusPending && entryFocusSeason != null
    var showHeroPlayOptionsDialog by rememberSaveable(meta.id) { mutableStateOf(false) }
    var showRatingDialog by rememberSaveable(meta.id) { mutableStateOf(false) }
    val titleRatingMedia = remember(meta) { meta.ratingReference() }
    val titleRatingState by rememberRatingState(titleRatingMedia)
    var showSynopsisOverlay by rememberSaveable(meta.id) { mutableStateOf(false) }
    var randomEpisodePlaybackPending by rememberSaveable(meta.id) { mutableStateOf(false) }
    val showRandomEpisodeButton = remember(isSeries, meta.videos, episodeShuffle.enabled) {
        isSeries && (episodeShuffle.enabled || meta.videos.any {
            (it.season ?: 0) > 0 && (it.episode ?: 0) > 0
        })
    }
    var lastReturnFocusRestoreId by rememberSaveable(
        meta.id,
        detailReturnEpisodeFocusRequest?.season,
        detailReturnEpisodeFocusRequest?.episode
    ) {
        mutableStateOf<String?>(null)
    }
    var returnEpisodeFocusDismissed by remember(
        meta.id,
        detailReturnEpisodeFocusRequest?.season,
        detailReturnEpisodeFocusRequest?.episode
    ) {
        mutableStateOf(false)
    }
    var returnEpisodeRowPending by remember(
        meta.id,
        detailReturnEpisodeFocusRequest?.season,
        detailReturnEpisodeFocusRequest?.episode
    ) {
        mutableStateOf(
            isSeries &&
                detailReturnEpisodeFocusRequest?.season != null &&
                detailReturnEpisodeFocusRequest.episode != null
        )
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val childClosedEpoch = LocalDetailChildClosedEpoch.current
    val suppressDetailRowRelocation = pendingRestoreType == RestoreTarget.EPISODE
    val suppressRestoreBringIntoView =
        pendingRestoreType == RestoreTarget.COMPANY_OR_NETWORK ||
            pendingRestoreType == RestoreTarget.CAST_MEMBER ||
            pendingRestoreType == RestoreTarget.MORE_LIKE_THIS ||
            pendingRestoreType == RestoreTarget.COLLECTION
    val defaultBringIntoViewSpec = LocalBringIntoViewSpec.current
    val restoreNoScrollBringIntoViewSpec = remember {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(
                offset: Float,
                size: Float,
                containerSize: Float
            ): Float = 0f
        }
    }
    val detailPageBringIntoViewSpec = remember(defaultBringIntoViewSpec) {
        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        object : BringIntoViewSpec {
            override val scrollAnimationSpec = defaultBringIntoViewSpec.scrollAnimationSpec

            override fun calculateScrollDistance(
                offset: Float,
                size: Float,
                containerSize: Float
            ): Float {
                if (detailFastScrolling || notflixPanelFocusState.value) return 0f
                return defaultBringIntoViewSpec.calculateScrollDistance(offset, size, containerSize)
            }
        }
    }
    var seasonTabsHeightPx by remember { mutableIntStateOf(0) }
    var episodesRowHeightPx by remember { mutableIntStateOf(0) }
    val detailRowBringIntoViewResponder = remember(suppressDetailRowRelocation) {
        object : BringIntoViewResponder {
            override fun calculateRectForParent(localRect: Rect): Rect {
                if (suppressDetailRowRelocation) return Rect.Zero
                if (seasonTabsHeightPx <= 0 || episodesRowHeightPx <= 0) return localRect
                return Rect(localRect.left, 0f, localRect.right, (seasonTabsHeightPx + episodesRowHeightPx).toFloat())
            }

            override suspend fun bringChildIntoView(localRect: () -> Rect?) { }
        }
    }
    var lastDetailDpadKey by rememberSaveable(meta.id) { mutableIntStateOf(0) }
    val tapScroll = remember { DetailTapScroll() }
    var offscreenHeroFocusJob by remember { mutableStateOf<Job?>(null) }

    fun focusHeroFromOffscreen(): Boolean {
        if (offscreenHeroFocusJob?.isActive == true) return true
        if (listState.layoutInfo.visibleItemsInfo.any { it.key == "hero" }) return false
        offscreenHeroFocusJob = coroutineScope.launch {
            if (listState.firstVisibleItemIndex == 1) {
                listState.scroll { scrollBy(-(listState.firstVisibleItemScrollOffset + 2f)) }
            } else {
                listState.animateScrollToItem(0)
            }
            // Wait for hero composition/layout and truncated synopsis state to settle
            // before delegating to normal upward focus traversal.
            withFrameNanos { }
            withFrameNanos { }
            if (lastDetailDpadKey != KeyEvent.KEYCODE_DPAD_UP) return@launch
            if (!focusManager.moveFocus(FocusDirection.Up)) {
                listState.animateScrollToItem(0)
                runCatching { heroPlayButtonFocusRequester.requestFocus() }
            }
        }
        return true
    }
    val episodeRowStayVerticalResponder = remember(pendingRestoreType) {
        object : BringIntoViewResponder {
            override fun calculateRectForParent(localRect: Rect): Rect {
                val stayVertical = pendingRestoreType == RestoreTarget.EPISODE ||
                    lastDetailDpadKey == KeyEvent.KEYCODE_DPAD_LEFT ||
                    lastDetailDpadKey == KeyEvent.KEYCODE_DPAD_RIGHT
                return when {
                    stayVertical -> Rect(localRect.left, 0f, localRect.right, 0f)
                    seasonTabsHeightPx > 0 && episodesRowHeightPx > 0 -> Rect(
                        localRect.left,
                        -seasonTabsHeightPx.toFloat(),
                        localRect.right,
                        episodesRowHeightPx.toFloat()
                    )
                    else -> localRect
                }
            }

            override suspend fun bringChildIntoView(localRect: () -> Rect?) { }
        }
    }

    suspend fun scrollToEpisodeRow() {
        listState.scrollToItem(1)
        val episodesItem = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "episodes" }
        if (episodesItem != null && seasonTabsHeightPx > 0 && episodesRowHeightPx > 0) {
            val distance = detailPageBringIntoViewSpec.calculateScrollDistance(
                offset = (episodesItem.offset - seasonTabsHeightPx).toFloat(),
                size = (seasonTabsHeightPx + episodesRowHeightPx).toFloat(),
                containerSize = listState.layoutInfo.viewportSize.height.toFloat()
            )
            if (kotlin.math.abs(distance) > 1f) {
                listState.scrollBy(distance)
            }
        }
    }

    fun capturePageScroll() {
        savedRestoreScrollIndex = listState.firstVisibleItemIndex
        savedRestoreScrollOffset = listState.firstVisibleItemScrollOffset
    }

    fun pinDetailPageScroll() {
        if (pinnedPageIndex >= 0) return
        pinnedPageIndex = listState.firstVisibleItemIndex
        pinnedPageOffset = listState.firstVisibleItemScrollOffset
    }

    suspend fun animateDetailScrollTo(index: Int, offset: Int) {
        if (index < 0) return
        val currentIndex = listState.firstVisibleItemIndex
        val currentOffset = listState.firstVisibleItemScrollOffset
        if (currentIndex == index) {
            val delta = (offset - currentOffset).toFloat()
            if (kotlin.math.abs(delta) > 1f) {
                listState.animateScrollBy(delta, NuvioMotion.slowTween())
            }
            return
        }
        listState.animateScrollToItem(index, offset)
    }

    fun remainingDetailScrollPx(): Int {
        val info = listState.layoutInfo
        val lastVisible = info.visibleItemsInfo.lastOrNull() ?: return 0
        val tail = (lastVisible.offset + lastVisible.size - info.viewportEndOffset).coerceAtLeast(0)
        return if (lastVisible.index < info.totalItemsCount - 1) Int.MAX_VALUE else tail
    }

    fun allowCompanyPageScroll(): Boolean {
        val key = tapScroll.lastKey
        val vertical = key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN
        if (!vertical) return false
        if (key == KeyEvent.KEYCODE_DPAD_DOWN && tapScroll.rapidDown) return true
        return key == KeyEvent.KEYCODE_DPAD_UP && remainingDetailScrollPx() !in 1..200
    }

    fun onCompanyRowFocused(revealOverflowPx: Float) {
        if (!detailFastScrolling && tapScroll.rapidDown && tapScroll.lastKey == KeyEvent.KEYCODE_DPAD_DOWN) return
        pinDetailPageScroll()
        if (pendingRestoreType == RestoreTarget.COMPANY_OR_NETWORK) return
        if (tapScroll.lastKey == KeyEvent.KEYCODE_DPAD_UP) return
        val remaining = remainingDetailScrollPx()
        val distance = when {
            revealOverflowPx > 1f -> {
                if (remaining == Int.MAX_VALUE) revealOverflowPx else minOf(revealOverflowPx, remaining.toFloat())
            }
            remaining in 1..200 -> remaining.toFloat()
            (detailFastScrolling || tapScroll.lastKey == KeyEvent.KEYCODE_DPAD_DOWN) &&
                remaining != Int.MAX_VALUE && remaining > 0 -> remaining.toFloat()
            else -> 0f
        }
        if (distance <= 1f) return
        coroutineScope.launch {
            listState.animateScrollBy(distance, NuvioMotion.slowTween())
        }
    }

    fun restorePinnedDetailPageIfNudge() {
        val index = pinnedPageIndex
        val offset = pinnedPageOffset
        if (index < 0) return
        pinnedPageIndex = -1
        val currentIndex = listState.firstVisibleItemIndex
        val currentOffset = listState.firstVisibleItemScrollOffset
        val offsetDelta = kotlin.math.abs(currentOffset - offset)
        if (currentIndex != index || offsetDelta !in 1..200) return
        coroutineScope.launch {
            animateDetailScrollTo(index, offset)
        }
    }

    fun clearPendingRestore() {
        savedRestoreScrollIndex = -1
        savedRestoreScrollOffset = 0
        val shouldConsumeReturnFocus = consumeReturnEpisodeFocusOnClear
        pendingRestoreType = null
        pendingRestoreEpisodeId = null
        pendingRestoreCastPersonId = null
        pendingRestoreMoreLikeItemId = null
        pendingRestoreCollectionItemId = null
        pendingRestoreCompanyId = null
        restoreFocusToken = 0
        companyRestoreToken = 0
        restoreOnNextResume = false
        consumeReturnEpisodeFocusOnClear = false
        if (shouldConsumeReturnFocus) {
            onDetailReturnEpisodeFocusConsumed()
        }
    }

    fun dismissReturnEpisodeFocus() {
        val hasRequest = detailReturnEpisodeFocusRequest?.season != null &&
            detailReturnEpisodeFocusRequest.episode != null
        if (hasRequest || consumeReturnEpisodeFocusOnClear) {
            returnEpisodeFocusDismissed = true
            consumeReturnEpisodeFocusOnClear = false
            onDetailReturnEpisodeFocusConsumed()
        }
    }

    fun markHeroRestore() {
        restoreOnNextResume = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        pendingRestoreType = RestoreTarget.HERO
        pendingRestoreEpisodeId = null
        pendingRestoreCastPersonId = null
        pendingRestoreMoreLikeItemId = null
        pendingRestoreCollectionItemId = null
        pendingRestoreCompanyId = null
    }

    fun markEpisodeRestore(episodeId: String, restoreOnResume: Boolean = true) {
        restoreOnNextResume = restoreOnResume &&
            lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        restoreFocusToken = 0
        pendingRestoreType = RestoreTarget.EPISODE
        pendingRestoreEpisodeId = episodeId
        pendingRestoreCastPersonId = null
        pendingRestoreMoreLikeItemId = null
        pendingRestoreCollectionItemId = null
        pendingRestoreCompanyId = null
    }

    fun markCastMemberRestore(personId: Int) {
        capturePageScroll()
        restoreOnNextResume = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        restoreFocusToken = 0
        pendingRestoreType = RestoreTarget.CAST_MEMBER
        pendingRestoreEpisodeId = null
        pendingRestoreCastPersonId = personId
        pendingRestoreMoreLikeItemId = null
        pendingRestoreCollectionItemId = null
        pendingRestoreCompanyId = null
    }

    fun markMoreLikeThisRestore(itemId: String) {
        capturePageScroll()
        restoreOnNextResume = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        restoreFocusToken = 0
        pendingRestoreType = RestoreTarget.MORE_LIKE_THIS
        pendingRestoreEpisodeId = null
        pendingRestoreCastPersonId = null
        pendingRestoreMoreLikeItemId = itemId
        pendingRestoreCollectionItemId = null
        pendingRestoreCompanyId = null
    }

    fun markCollectionRestore(itemId: String) {
        capturePageScroll()
        restoreOnNextResume = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        restoreFocusToken = 0
        pendingRestoreType = RestoreTarget.COLLECTION
        pendingRestoreEpisodeId = null
        pendingRestoreCastPersonId = null
        pendingRestoreMoreLikeItemId = null
        pendingRestoreCollectionItemId = itemId
        pendingRestoreCompanyId = null
    }

    fun markCompanyRestore(companyId: Int) {
        capturePageScroll()
        restoreOnNextResume = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        pendingRestoreType = RestoreTarget.COMPANY_OR_NETWORK
        pendingRestoreEpisodeId = null
        pendingRestoreCastPersonId = null
        pendingRestoreMoreLikeItemId = null
        pendingRestoreCollectionItemId = null
        pendingRestoreCompanyId = companyId
    }

    LaunchedEffect(heroRestoreToken) {
        if (heroRestoreToken > 0) {
            markHeroRestore()
            restoreFocusToken += 1
        }
    }

    val childOverlayVisible = LocalDetailChildOverlayVisible.current
    fun launchPendingFocusRestore() {
        if (childOverlayVisible) return
        if (!restoreOnNextResume || pendingRestoreType == null) return
        restoreOnNextResume = false
        val index = savedRestoreScrollIndex
        val offset = savedRestoreScrollOffset
        val bumpCompany = pendingRestoreType == RestoreTarget.COMPANY_OR_NETWORK
        coroutineScope.launch {
            if (index >= 0) {
                animateDetailScrollTo(index, offset)
            }
            if (bumpCompany) {
                companyRestoreToken += 1
            }
            restoreFocusToken += 1
        }
    }

    LaunchedEffect(childClosedEpoch, childOverlayVisible) {
        if (childClosedEpoch > 0 && !childOverlayVisible) {
            launchPendingFocusRestore()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                randomEpisodePlaybackPending = false
                launchPendingFocusRestore()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    var lastCastRowMetaId by remember { mutableStateOf(meta.id) }
    LaunchedEffect(meta.id) {
        if (lastCastRowMetaId == meta.id) return@LaunchedEffect
        lastCastRowMetaId = meta.id
        if (castRowListState.firstVisibleItemIndex != 0 ||
            castRowListState.firstVisibleItemScrollOffset != 0
        ) {
            castRowListState.scrollToItem(0)
        }
        if (moreLikeThisListState.firstVisibleItemIndex != 0 ||
            moreLikeThisListState.firstVisibleItemScrollOffset != 0
        ) {
            moreLikeThisListState.scrollToItem(0)
        }
        if (collectionListState.firstVisibleItemIndex != 0 ||
            collectionListState.firstVisibleItemScrollOffset != 0
        ) {
            collectionListState.scrollToItem(0)
        }
        if (commentsListState.firstVisibleItemIndex != 0 ||
            commentsListState.firstVisibleItemScrollOffset != 0
        ) {
            commentsListState.scrollToItem(0)
        }
    }

    LaunchedEffect(pendingSeasonEdgeFocus, selectedSeason, episodesForSeason) {
        val (targetSeason, direction) = pendingSeasonEdgeFocus ?: return@LaunchedEffect
        if (selectedSeason != targetSeason) return@LaunchedEffect
        if (episodesForSeason.none { it.season == targetSeason }) return@LaunchedEffect
        val distinctEpisodes = episodesForSeason.distinctBy { it.id }
        val target = if (direction > 0) distinctEpisodes.firstOrNull() else distinctEpisodes.lastOrNull()
        pendingSeasonEdgeFocus = null
        target ?: return@LaunchedEffect
        markEpisodeRestore(target.id, restoreOnResume = false)
        restoreFocusToken += 1
        // Swapping the episode row drops focus for a moment, which lets the page scroll away from
        // the season tabs. Put the page back where it was once the new episode holds focus.
        // Launched outside this effect: clearing pendingSeasonEdgeFocus above restarts the effect.
        val (pageIndex, pageOffset) = seasonEdgePageScroll ?: return@LaunchedEffect
        seasonEdgePageScroll = null
        coroutineScope.launch {
            snapshotFlow { pendingRestoreType == RestoreTarget.EPISODE }.first { !it }
            listState.scrollToItem(pageIndex, pageOffset)
        }
    }

    LaunchedEffect(
        pendingRestoreType,
        pendingRestoreEpisodeId,
        selectedSeason,
        seasons
    ) {
        if (pendingRestoreType != RestoreTarget.EPISODE) return@LaunchedEffect
        val episodeId = pendingRestoreEpisodeId ?: return@LaunchedEffect
        val targetSeason = meta.videos
            .firstOrNull { it.id == episodeId }
            ?.season
            ?.takeIf { it in seasons }
            ?: return@LaunchedEffect
        if (targetSeason != selectedSeason) {
            onSeasonSelected(targetSeason)
        }
    }

    LaunchedEffect(
        meta.id,
        detailReturnEpisodeFocusRequest?.season,
        detailReturnEpisodeFocusRequest?.episode,
        detailReturnEpisodeFocusRequest?.allowSeasonAdvance,
        returnEpisodeFocusDismissed,
        selectedSeason,
        nextToWatch?.nextSeason,
        nextToWatch?.nextVideoId,
        episodesForSeason.size,
        episodesForSeason.firstOrNull()?.id,
        meta.videos.size
    ) {
        if (!isSeries || returnEpisodeFocusDismissed) {
            returnEpisodeRowPending = false
            return@LaunchedEffect
        }
        val request = detailReturnEpisodeFocusRequest
        if (request?.season == null || request.episode == null) {
            returnEpisodeRowPending = false
            return@LaunchedEffect
        }
        val targetEpisode = resolveDetailReturnEpisodeFocusTarget(
            meta = meta,
            request = request
        )
        if (targetEpisode == null) {
            returnEpisodeRowPending = false
            initialHeroFocusRequested = true
            return@LaunchedEffect
        }
        if (episodesForSeason.isEmpty()) {
            returnEpisodeRowPending = false
            initialHeroFocusRequested = true
            return@LaunchedEffect
        }

        suspend fun applyReturnFocusStep(step: ReturnFocusStep) {
            when (step) {
                ReturnFocusStep.WaitForSeasonAdvance -> {
                    delay(RETURN_FOCUS_SEASON_ADVANCE_WAIT_MS)
                    // If nextToWatch advanced, this effect is cancelled and restarted.
                    // Otherwise fall through with the same snapshot as a fallback restore.
                    applyReturnFocusStep(
                        resolveReturnFocusStep(
                            playedSeason = targetEpisode.season,
                            playedEpisode = targetEpisode.episode,
                            selectedSeason = selectedSeason,
                            nextSeason = nextToWatch?.nextSeason,
                            availableSeasons = seasons,
                            allVideos = meta.videos,
                            requestedEpisodeId = targetEpisode.id,
                            episodesForSeason = episodesForSeason,
                            nextVideoId = nextToWatch?.nextVideoId,
                            alreadyRestoredId = lastReturnFocusRestoreId,
                            hasWaitedForSeasonAdvance = true,
                            allowWaitForSeasonAdvance = request.allowSeasonAdvance
                        )
                    )
                }
                is ReturnFocusStep.SelectSeason -> {
                    onSeasonSelected(step.season)
                }
                is ReturnFocusStep.RestoreEpisode -> {
                    lastReturnFocusRestoreId = step.episodeId
                    // Prevent the default hero autofocus from stealing focus after the episode restore completes.
                    initialHeroFocusRequested = true
                    consumeReturnEpisodeFocusOnClear = step.consumeRequest
                    markEpisodeRestore(step.episodeId, restoreOnResume = false)
                    restoreFocusToken += 1
                    if (seasons.isNotEmpty()) {
                        // Ensure the episodes row is composed before requesting focus on a card.
                        if (notflix) listState.scrollToItem(0) else scrollToEpisodeRow()
                    }
                    returnEpisodeRowPending = false
                }
                ReturnFocusStep.Idle -> returnEpisodeRowPending = false
            }
        }

        applyReturnFocusStep(
            resolveReturnFocusStep(
                playedSeason = targetEpisode.season,
                playedEpisode = targetEpisode.episode,
                selectedSeason = selectedSeason,
                nextSeason = nextToWatch?.nextSeason,
                availableSeasons = seasons,
                allVideos = meta.videos,
                requestedEpisodeId = targetEpisode.id,
                episodesForSeason = episodesForSeason,
                nextVideoId = nextToWatch?.nextVideoId,
                alreadyRestoredId = lastReturnFocusRestoreId,
                hasWaitedForSeasonAdvance = false,
                allowWaitForSeasonAdvance = request.allowSeasonAdvance
            )
        )
    }

    // Track if scrolled past hero (first item)
    val isScrolledPastHero by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 ||
            (listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset > 200)
        }
    }
    LaunchedEffect(isScrolledPastHero) { onScrolledPastHero(isScrolledPastHero) }

    val belowHeroAlpha = animateFloatAsState(
        targetValue = if (isTrailerPlaying) 0f else 1f,
        animationSpec = tween(NuvioMotion.tokens.durations.overlay),
        label = "belowHeroFade"
    )

    // Pre-compute cast members to avoid recomputation in lazy scope
    val castMembersToShow = remember(meta.castMembers, meta.cast) {
        if (meta.castMembers.isNotEmpty()) {
            meta.castMembers
        } else {
            meta.cast.map { name -> MetaCastMember(name = name) }
        }
    }

    fun isLeadCreditRole(role: String?): Boolean {
        val r = role?.trim().orEmpty()
        return r.equals("Creator", ignoreCase = true) ||
            r.equals("Director", ignoreCase = true) ||
            r.equals("Writer", ignoreCase = true)
    }

    val directorWriterMembers = remember(castMembersToShow) {
        val creators = castMembersToShow.filter { it.character.equals("Creator", ignoreCase = true) }
        val directors = castMembersToShow.filter { it.character.equals("Director", ignoreCase = true) }
        val writers = castMembersToShow.filter { it.character.equals("Writer", ignoreCase = true) }
        when {
            creators.isNotEmpty() -> creators
            directors.isNotEmpty() -> directors
            else -> writers
        }
    }

    val normalCastMembers = remember(castMembersToShow, directorWriterMembers) {
        val leadingKeys = directorWriterMembers.map {
            listOf(
                it.tmdbId?.toString().orEmpty(),
                it.name.trim().lowercase(),
                it.character.orEmpty().trim().lowercase()
            ).joinToString("|")
        }.toSet()
        castMembersToShow.filterNot {
            isLeadCreditRole(it.character) && listOf(
                it.tmdbId?.toString().orEmpty(),
                it.name.trim().lowercase(),
                it.character.orEmpty().trim().lowercase()
            ).joinToString("|") in leadingKeys
        }
    }
    val isTvShow = remember(meta.type, meta.apiType) {
        meta.type == ContentType.SERIES ||
            meta.type == ContentType.TV ||
            isSeriesLikeType(meta.apiType, includeAnime = false)
    }
    val hasCastSection = directorWriterMembers.isNotEmpty() || normalCastMembers.isNotEmpty()
    val hasMoreLikeThisSection = moreLikeThis.isNotEmpty()
    val trailerLanguage = LocalConfiguration.current.locales[0].toLanguageTag()
    val detailTrailers = remember(meta.trailers, notflix, trailerLanguage) {
        if (notflix) meta.trailers.filter {
            com.nuvio.tv.data.trailer.matchesNotflixTrailerLanguage(it.lang, trailerLanguage)
        } else meta.trailers
    }
    val hasTrailerSection = detailTrailers.any { it.playbackKey != null }
    val showEpisodeImdbRatings = detailImdbRatingsVisibility.showEpisodeRatings
    val visibleEpisodeImdbRatings = remember(
        episodeImdbRatings,
        detailImdbRatingsVisibility,
        episodeProgressMap,
        watchedEpisodes
    ) {
        episodeImdbRatings.filterKeys { episodeKey ->
            val isWatched = episodeProgressMap[episodeKey]?.isCompleted() == true ||
                watchedEpisodes.contains(episodeKey)
            detailImdbRatingsVisibility.showEpisodeRating(isWatched)
        }
    }
    val showStandardOverallRatings = overallRatingsVisibility
        .showStandardDetailRatings(isMdbListRatingsActive)
    val visibleMdbListRatings = mdbListRatings.takeIf { isMdbListRatingsActive }
    val hasRatingsSection = isTvShow && showEpisodeImdbRatings
    val strTabCast = stringResource(R.string.detail_tab_cast)
    val strTabRatings = stringResource(R.string.detail_tab_ratings)
    val strTabMoreLikeThis = stringResource(R.string.detail_tab_more_like_this)
    val strTabTrailer = stringResource(R.string.detail_tab_trailer)
    val strTabCollection = stringResource(R.string.tmdb_collections_title)
    val moreLikeThisSourceLabel = when (moreLikeThisSource) {
        MoreLikeThisSource.TMDB -> stringResource(R.string.detail_more_like_this_powered_by_tmdb)
        MoreLikeThisSource.TRAKT -> stringResource(R.string.detail_more_like_this_powered_by_trakt)
        MoreLikeThisSource.SIMKL -> stringResource(R.string.detail_more_like_this_powered_by_simkl)
        null -> null
    }
    val peopleTabItems = remember(
        hasCastSection,
        hasMoreLikeThisSection,
        hasTrailerSection,
        hasRatingsSection,
        collection,
        castTabFocusRequester,
        ratingsTabFocusRequester,
        moreLikeTabFocusRequester,
        trailerTabFocusRequester,
        collectionTabFocusRequester,
        collectionName
    ) {
        buildList {
            if (hasCastSection) {
                add(
                    PeopleTabItem(
                        tab = PeopleSectionTab.CAST,
                        label = strTabCast,
                        focusRequester = castTabFocusRequester
                    )
                )
            }
            if (hasRatingsSection) {
                add(
                    PeopleTabItem(
                        tab = PeopleSectionTab.RATINGS,
                        label = strTabRatings,
                        focusRequester = ratingsTabFocusRequester
                    )
                )
            }
            if (hasMoreLikeThisSection) {
                add(
                    PeopleTabItem(
                        tab = PeopleSectionTab.MORE_LIKE_THIS,
                        label = strTabMoreLikeThis,
                        focusRequester = moreLikeTabFocusRequester
                    )
                )
            }
            if (hasTrailerSection) {
                add(
                    PeopleTabItem(
                        tab = PeopleSectionTab.TRAILER,
                        label = strTabTrailer,
                        focusRequester = trailerTabFocusRequester
                    )
                )
            }
            if (collection.isNotEmpty()) {
                add(
                    PeopleTabItem(
                        tab = PeopleSectionTab.COLLECTION,
                        label = collectionName ?: strTabCollection,
                        focusRequester = collectionTabFocusRequester
                    )
                )
            }
        }
    }
    val availablePeopleTabs = remember(peopleTabItems) { peopleTabItems.map { it.tab } }
    val shouldSplitCollection = peopleTabItems.size > 3 && peopleTabItems.any { it.tab == PeopleSectionTab.COLLECTION }
    val visiblePeopleTabItems = if (shouldSplitCollection) peopleTabItems.filterNot { it.tab == PeopleSectionTab.COLLECTION } else peopleTabItems
    val hasVisiblePeopleSection = visiblePeopleTabItems.isNotEmpty()
    val hasVisiblePeopleTabs = visiblePeopleTabItems.size > 1
    val commentsItemIndex = remember(
        notflix,
        isSeries,
        seasons,
        hasVisiblePeopleSection,
        hasVisiblePeopleTabs
    ) {
        var index = 1
        if (!notflix && isSeries && seasons.isNotEmpty()) {
            index += 2
        }
        if (hasVisiblePeopleSection) {
            if (hasVisiblePeopleTabs) index += 1
            index += 1
        }
        index
    }
    val initialPeopleTab = when {
        availablePeopleTabs.contains(PeopleSectionTab.CAST) -> PeopleSectionTab.CAST
        availablePeopleTabs.isNotEmpty() -> availablePeopleTabs.first()
        else -> PeopleSectionTab.RATINGS
    }
    var activePeopleTab by rememberSaveable(meta.id) { mutableStateOf(initialPeopleTab) }
    var seasonOptionsDialogSeason by remember { mutableStateOf<Int?>(null) }
    val seasonPosterStyle = remember(seasonPostersEnabled, meta, seasons) {
        if (!seasonPostersEnabled) {
            null
        } else {
            resolveSeasonPosters(meta, seasons)?.let { posters ->
                SeasonPosterTabsStyle(
                    posters = seasons.associateWith { season -> posters[season] ?: meta.poster }
                )
            }
        }
    }
    // Tracks whether the initial auto-scroll to the "next to play" episode has fired.
    // Once it fires, no more auto-scrolls happen for the lifetime of this detail screen.
    var initialEpisodeScrollDone by remember(meta.id) { mutableStateOf(false) }
    LaunchedEffect(entryEpisodeFocusPending, entryFocusEpisode?.id, entryFocusSeason, selectedSeason, episodesForSeason) {
        if (!entryEpisodeFocusPending) return@LaunchedEffect
        val targetId = entryFocusEpisode?.id
        if (targetId == null || entryFocusSeason == null) {
            entryEpisodeFocusPending = false
            return@LaunchedEffect
        }
        if (entryFocusSeason != selectedSeason) {
            onEntryEpisodeSeasonSelected(entryFocusSeason)
            return@LaunchedEffect
        }
        if (episodesForSeason.none { it.id == targetId }) {
            entryEpisodeFocusPending = false
            return@LaunchedEffect
        }

        // Keep late watch-progress updates from replacing the focused row on entry.
        onEntryEpisodeSeasonSelected(entryFocusSeason)
        scrollToEpisodeRow()
        entryEpisodeFocusPending = false
        initialHeroFocusRequested = true
        initialEpisodeScrollDone = true
        markEpisodeRestore(targetId, restoreOnResume = false)
        restoreFocusToken += 1
    }
    val episodeFocusRequestersBySeason = remember(meta.id) { mutableMapOf<Int, MutableMap<String, FocusRequester>>() }
    val seasonEpisodeFocusRequesters = remember(selectedSeason, episodesForSeason) {
        val byEpisodeId = episodeFocusRequestersBySeason.getOrPut(selectedSeason) { mutableMapOf() }
        episodesForSeason.forEach { episode ->
            if (!byEpisodeId.containsKey(episode.id)) {
                byEpisodeId[episode.id] = FocusRequester()
            }
        }
        byEpisodeId.keys.retainAll(episodesForSeason.map { it.id }.toSet())
        byEpisodeId
    }
    val episodeRowLandingFocusRequesters = remember(meta.id) { mutableMapOf<Int, FocusRequester>() }
    fun resolveSeasonEpisodeFocusRequester(): FocusRequester? =
        resolveSeasonEpisodeFocusId(
            episodesForSeason = episodesForSeason,
            lastFocusedEpisodeId = lastFocusedEpisodeIdBySeason[selectedSeason],
            nextToWatch = nextToWatch,
            defaultSeriesVideoId = defaultSeriesVideo?.id,
            isRestoringEpisode = pendingRestoreType == RestoreTarget.EPISODE
        )?.let { seasonEpisodeFocusRequesters[it] }
    val seasonDownFocusRequester = if (episodesForSeason.isEmpty()) {
        null
    } else {
        episodeRowLandingFocusRequesters.getOrPut(selectedSeason) { FocusRequester() }
    }

    val activePeopleTabFocusRequester = visiblePeopleTabItems
        .firstOrNull { it.tab == activePeopleTab }
        ?.focusRequester
        ?: if (activePeopleTab == PeopleSectionTab.RATINGS && !hasVisiblePeopleTabs) {
            ratingsContentFocusRequester
        } else {
            castTabFocusRequester
        }
    val episodesDownFocusRequester = when {
        hasVisiblePeopleTabs -> activePeopleTabFocusRequester
        activePeopleTab == PeopleSectionTab.RATINGS -> ratingsContentFocusRequester
        else -> null
    }
    val commentsUpFocusRequester = when {
        shouldSplitCollection && collection.isNotEmpty() -> collectionSectionFocusRequester
        hasVisiblePeopleSection -> when (activePeopleTab) {
            PeopleSectionTab.CAST -> castSectionFocusRequester
            PeopleSectionTab.MORE_LIKE_THIS -> moreLikeSectionFocusRequester
            PeopleSectionTab.TRAILER -> trailerSectionFocusRequester
            PeopleSectionTab.COLLECTION -> collectionSectionFocusRequester
            PeopleSectionTab.RATINGS -> ratingsGridFocusRequester
        }
        isSeries -> seasonDownFocusRequester ?: heroPlayFocusRequester
        else -> heroPlayFocusRequester
    }
    val canToggleEpisodeComments = isSeries && episodesForSeason.isNotEmpty()
    val commentsSelectedModeFocusRequester =
        if (commentsMode == CommentsMode.EPISODE) commentsEpisodeModeFocusRequester else commentsTitleModeFocusRequester

    val visiblePeopleTabsList = visiblePeopleTabItems.map { it.tab }
    LaunchedEffect(visiblePeopleTabsList, pendingRestoreType, shouldSplitCollection) {
        if (visiblePeopleTabsList.isEmpty() || activePeopleTab in visiblePeopleTabsList) return@LaunchedEffect
        if (pendingRestoreType == RestoreTarget.MORE_LIKE_THIS) return@LaunchedEffect
        if (pendingRestoreType == RestoreTarget.COLLECTION && !shouldSplitCollection) {
            return@LaunchedEffect
        }
        activePeopleTab = visiblePeopleTabsList.first()
    }

    LaunchedEffect(pendingRestoreType, shouldSplitCollection) {
        when (pendingRestoreType) {
            RestoreTarget.MORE_LIKE_THIS -> activePeopleTab = PeopleSectionTab.MORE_LIKE_THIS
            RestoreTarget.COLLECTION -> {
                if (!shouldSplitCollection) {
                    activePeopleTab = PeopleSectionTab.COLLECTION
                }
            }
            RestoreTarget.CAST_MEMBER -> if (PeopleSectionTab.CAST in visiblePeopleTabsList) {
                activePeopleTab = PeopleSectionTab.CAST
            }
            else -> Unit
        }
    }

    // Backdrop alpha for crossfade
    val backgroundColor = NuvioTheme.colors.Background

    // Pre-compute gradient brushes once

    // Stable hero play callback
    val heroPlayClick = remember(heroVideo, meta.id, onEpisodeClick, onPlayClick, isPlayEnabled) {
        {
            if (isPlayEnabled) markHeroRestore()
            if (heroVideo != null) {
                onEpisodeClick(heroVideo)
            } else {
                onPlayClick(meta.id)
            }
        }
    }
    val heroPlayManualClick = remember(heroVideo, meta.id, onEpisodeManualPlayClick, onPlayManuallyClick, isPlayEnabled) {
        {
            if (isPlayEnabled) markHeroRestore()
            if (heroVideo != null) {
                onEpisodeManualPlayClick(heroVideo)
            } else {
                onPlayManuallyClick(meta.id)
            }
        }
    }
    val heroPlayStartFromBeginningClick = remember(heroVideo, meta.id, onEpisodeStartFromBeginningClick, onPlayStartFromBeginningClick, isPlayEnabled) {
        {
            if (isPlayEnabled) markHeroRestore()
            if (heroVideo != null) {
                onEpisodeStartFromBeginningClick(heroVideo)
            } else {
                onPlayStartFromBeginningClick(meta.id)
            }
        }
    }
    val episodeClick = remember(onEpisodeClick, canPlayEpisode) {
        { video: Video ->
            if (canPlayEpisode(video)) markEpisodeRestore(video.id)
            onEpisodeClick(video)
        }
    }
    val episodeManualClick = remember(onEpisodeManualPlayClick, canPlayEpisode) {
        { video: Video ->
            if (canPlayEpisode(video)) markEpisodeRestore(video.id)
            onEpisodeManualPlayClick(video)
        }
    }
    val episodeCommentsClick = remember(
        onCommentsEpisodeSelected,
        shouldShowCommentsSection
    ) {
        { video: Video ->
            if (shouldShowCommentsSection) {
                onCommentsEpisodeSelected(video)
                commentsEntryFocusToken += 1
            }
            Unit
        }
    }

    LaunchedEffect(commentsEntryFocusToken, shouldShowCommentsSection, commentsItemIndex) {
        if (commentsEntryFocusToken <= 0 || !shouldShowCommentsSection) return@LaunchedEffect
        listState.animateScrollToItem(commentsItemIndex)
    }

    LaunchedEffect(
        pendingRestoreType,
        pendingRestoreEpisodeId,
        initialHeroFocusRequested,
        awaitingEntryEpisodeFocus,
        isTrailerPlaying,
        detailReturnEpisodeFocusRequest?.season,
        detailReturnEpisodeFocusRequest?.episode
    ) {
        if (
            !initialHeroFocusRequested &&
            !awaitingEntryEpisodeFocus &&
            pendingRestoreType == null &&
            pendingRestoreEpisodeId == null &&
            detailReturnEpisodeFocusRequest?.season == null &&
            detailReturnEpisodeFocusRequest?.episode == null &&
            !isTrailerPlaying
        ) {
            repeat(3) {
                if (initialHeroFocusRequested) return@repeat
                heroPlayButtonFocusRequester.requestFocusAfterFrames()
                delay(80)
            }
        }
    }

    // Pre-compute screen dimensions to avoid BoxWithConstraints subcomposition overhead
    val configuration = LocalConfiguration.current
    val localContext = LocalContext.current
    val localDensity = LocalDensity.current
    val isRtl = isRtlLayout()
    val screenWidthDp = remember(configuration) { configuration.screenWidthDp.dp }
    val screenHeightDp = remember(configuration) { configuration.screenHeightDp.dp }
    val backdropWidthPx = remember(screenWidthDp, localDensity) {
        with(localDensity) { screenWidthDp.roundToPx() }
    }
    val backdropHeightPx = remember(screenHeightDp, localDensity) {
        with(localDensity) { screenHeightDp.roundToPx() }
    }
    val hasHeroBackdrop = !heroBackdropUrl.isNullOrBlank()
    val seedBackdropUrl = heroBackdropUrl?.takeIf { it.isNotBlank() }
    val backdropDataUrl = meta.backdropUrl ?: meta.poster
    val shouldReuseSeedBackdrop = seedBackdropUrl != null && seedBackdropUrl == backdropDataUrl
    val shouldShowSeedBackdropUnderlay = seedBackdropUrl != null && !shouldReuseSeedBackdrop
    val heroBackdropRequest = remember(
        localContext,
        seedBackdropUrl,
        backdropWidthPx,
        backdropHeightPx
    ) {
        seedBackdropUrl?.let {
            ImageRequest.Builder(localContext)
                .data(it)
                .crossfade(false)
                .size(width = backdropWidthPx, height = backdropHeightPx)
                .build()
        }
    }
    val backdropRequest = remember(
        localContext,
        backdropDataUrl,
        shouldReuseSeedBackdrop,
        hasHeroBackdrop,
        heroBackdropRequest,
        backdropWidthPx,
        backdropHeightPx
    ) {
        if (shouldReuseSeedBackdrop && heroBackdropRequest != null) {
            heroBackdropRequest
        } else {
            ImageRequest.Builder(localContext)
                .data(backdropDataUrl)
                .apply { if (shouldShowSeedBackdropUnderlay) crossfade(400) else if (hasHeroBackdrop) crossfade(false) else crossfade(400) }
                .size(width = backdropWidthPx, height = backdropHeightPx)
                .build()
        }
    }

    val leftGradientBitmap = remember(backgroundColor, backdropWidthPx, backdropHeightPx, isRtl) {
        val w = backdropWidthPx.coerceAtLeast(1)
        val h = backdropHeightPx.coerceAtLeast(1)
        val transparent = backgroundColor.copy(alpha = 0f).toArgb()
        val bmp = android.graphics.Bitmap.createBitmap(w, 2, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        val fadeWidth = w * LEFT_GRADIENT_FADE_FRACTION
        val shader = if (isRtl) {
            android.graphics.LinearGradient(
                w.toFloat(), 0f, w - fadeWidth, 0f,
                intArrayOf(
                    backgroundColor.copy(alpha = 1f).toArgb(),
                    backgroundColor.copy(alpha = 0.95f).toArgb(),
                    backgroundColor.copy(alpha = 0.84f).toArgb(),
                    backgroundColor.copy(alpha = 0.70f).toArgb(),
                    backgroundColor.copy(alpha = 0.52f).toArgb(),
                    backgroundColor.copy(alpha = 0.34f).toArgb(),
                    backgroundColor.copy(alpha = 0.18f).toArgb(),
                    backgroundColor.copy(alpha = 0.07f).toArgb(),
                    transparent
                ),
                floatArrayOf(0f, 0.10f, 0.22f, 0.36f, 0.52f, 0.66f, 0.78f, 0.90f, 1f),
                android.graphics.Shader.TileMode.CLAMP
            )
        } else {
            android.graphics.LinearGradient(
                0f, 0f, fadeWidth, 0f,
                intArrayOf(
                    backgroundColor.copy(alpha = 1f).toArgb(),
                    backgroundColor.copy(alpha = 0.95f).toArgb(),
                    backgroundColor.copy(alpha = 0.84f).toArgb(),
                    backgroundColor.copy(alpha = 0.70f).toArgb(),
                    backgroundColor.copy(alpha = 0.52f).toArgb(),
                    backgroundColor.copy(alpha = 0.34f).toArgb(),
                    backgroundColor.copy(alpha = 0.18f).toArgb(),
                    backgroundColor.copy(alpha = 0.07f).toArgb(),
                    transparent
                ),
                floatArrayOf(0f, 0.10f, 0.22f, 0.36f, 0.52f, 0.66f, 0.78f, 0.90f, 1f),
                android.graphics.Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), 2f, android.graphics.Paint().apply {
            this.shader = shader
        })
        bmp.asImageBitmap()
    }
    val bottomGradientBitmap = remember(backgroundColor, backdropWidthPx, backdropHeightPx) {
        val w = backdropWidthPx.coerceAtLeast(1)
        val h = backdropHeightPx.coerceAtLeast(1)
        val transparent = backgroundColor.copy(alpha = 0f).toArgb()
        val bmp = android.graphics.Bitmap.createBitmap(2, h, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        val startY = h * 0.38f
        val shader = android.graphics.LinearGradient(
            0f, startY, 0f, h.toFloat(),
            intArrayOf(
                transparent,
                backgroundColor.copy(alpha = 0.05f).toArgb(),
                backgroundColor.copy(alpha = 0.18f).toArgb(),
                backgroundColor.copy(alpha = 0.38f).toArgb(),
                backgroundColor.copy(alpha = 0.60f).toArgb(),
                backgroundColor.copy(alpha = 0.78f).toArgb(),
                backgroundColor.copy(alpha = 0.91f).toArgb(),
                backgroundColor.copy(alpha = 0.97f).toArgb(),
                backgroundColor.copy(alpha = 1f).toArgb()
            ),
            floatArrayOf(0f, 0.10f, 0.22f, 0.36f, 0.52f, 0.66f, 0.78f, 0.90f, 1f),
            android.graphics.Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, 2f, h.toFloat(), android.graphics.Paint().apply {
            this.shader = shader
        })
        bmp.asImageBitmap()
    }

    val showSeasonTabs = isSeries && seasons.isNotEmpty() && !(seasons.size == 1 && meta.apiType.equals("other", ignoreCase = true))
    val showEpisodesRow = isSeries && seasons.isNotEmpty()
    val heroContent: @Composable () -> Unit = {
        HeroContentSection(
            meta = meta,
            sourceLine = sourceLine,
            activeProfileId = activeProfileId,
            nextEpisode = nextEpisode,
            nextToWatch = nextToWatch,
            onDownloadMovie = if (isSeries) null else onDownload?.let { { it(null) } },
            onPlayClick = { heroPlayClick() },
            isPlayEnabled = isPlayEnabled,
            onDownload = onNotflixDownload?.takeIf { notflix && isPlayEnabled && (!isSeries || heroVideo != null) }
                ?.let { download -> { download(heroVideo) } },
            // Holding Play opens the sources; a title to resume has Start from Beginning too, so a menu.
            onPlayLongPress = when {
                !isPlayEnabled -> null
                nextToWatch?.isResume == true -> ({ showHeroPlayOptionsDialog = true })
                showManualPlayOption -> ({ heroPlayManualClick() })
                else -> null
            },
            isInLibrary = isInLibrary,
            onToggleLibrary = onToggleLibrary,
            onLibraryLongPress = onLibraryLongPress,
            isMovieWatched = isMovieWatched,
            isMovieWatchedPending = isMovieWatchedPending,
            onToggleMovieWatched = onToggleMovieWatched,
            ratingState = titleRatingState,
            onRateClick = { showRatingDialog = true }, openedWithId = openedWithId,
            mdbListRatings = visibleMdbListRatings,
            mdbListRatingOrder = mdbListRatingOrder,
            hideMetaInfoImdb = !showStandardOverallRatings,
            tmdbRating = tmdbRating.takeIf { showStandardOverallRatings },
            showFullReleaseDate = showFullReleaseDate,
            trailerAvailable = trailerButtonEnabled && !trailerUrl.isNullOrBlank(),
            onTrailerClick = onTrailerButtonClick,
            previousSeasonForRecap = if (isSeries && selectedSeason > 1) selectedSeason - 1 else null,
            onPlaySeasonRecap = onPlaySeasonRecap,
            showRandomEpisodeButton = showRandomEpisodeButton,
            onRandomEpisodeClick = {
                if (episodeShuffle.enabled) {
                    onEpisodeShuffleChange(episodeShuffle.copy(enabled = false))
                } else {
                    val picker = RandomEpisodePicker(meta, watchedEpisodes, episodeProgressMap)
                    val includeWatched = picker.count(includeWatched = false) == 0
                    picker.pick(includeWatched)?.let { video ->
                        if (canPlayEpisode(video)) {
                            onEpisodeShuffleChange(episodeShuffle.copy(enabled = true, includeWatched = includeWatched))
                            randomEpisodePlaybackPending = true
                            video.season?.let(onSeasonSelected)
                        }
                        episodeClick(video)
                    }
                }
            },
            episodeShuffle = episodeShuffle,
            hideLogoDuringTrailer = hideLogoDuringTrailer,
            isTrailerPlaying = isTrailerPlaying,
            playButtonFocusRequester = heroPlayButtonFocusRequester,
            onHeroActionFocused = {
                if (notflix) notflixPanelHasFocus = false
                if (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) {
                    coroutineScope.launch {
                        listState.animateScrollToItem(0)
                    }
                }
                initialHeroFocusRequested = true
                if (pendingRestoreType != RestoreTarget.HERO) {
                    clearPendingRestore()
                }
            },
            restorePlayFocusToken = (if (pendingRestoreType == RestoreTarget.HERO) restoreFocusToken else 0) +
                    restorePlayFocusAfterTrailerBackToken,
            onPlayFocusRestored = {
                onPlayButtonFocused()
                initialHeroFocusRequested = true
                clearPendingRestore()
            },
            onShowFullDescription = { showSynopsisOverlay = true },
            onTruncationChanged = { synopsisTruncated = it }
        )
    }
    val seasonContent: @Composable () -> Unit = {
        if (showSeasonTabs) {
            SeasonTabs(
                seasons = seasons,
                selectedSeason = selectedSeason,
                onSeasonSelected = onSeasonSelected,
                onSeasonLongPress = { seasonOptionsDialogSeason = it },
                selectedTabFocusRequester = selectedSeasonFocusRequester,
                upFocusRequester = if (notflix) heroPlayButtonFocusRequester else heroPlayFocusRequester,
                downFocusRequester = seasonDownFocusRequester,
                isFocusEnabled = pendingRestoreType != RestoreTarget.EPISODE,
                posterStyle = seasonPosterStyle
            )
        }
    }
    val episodeContent: @Composable () -> Unit = {
      CompositionLocalProvider(LocalBringIntoViewSpec provides
          if (notflix) defaultBringIntoViewSpec else LocalBringIntoViewSpec.current) {
        if (showEpisodesRow) {
            val visibleEpisodeRestoreId = if (pendingRestoreType == RestoreTarget.EPISODE) {
                resolveVisibleEpisodeRestoreId(
                    requestedId = pendingRestoreEpisodeId,
                    episodesForSeason = episodesForSeason,
                    nextVideoId = nextToWatch?.nextVideoId
                )
            } else {
                null
            }
            EpisodesRow(
                episodes = episodesForSeason,
                panelLeftFocusRequester = heroPlayButtonFocusRequester,
                episodeProgressMap = episodeProgressMap,
                episodeRatings = visibleEpisodeImdbRatings,
                watchedEpisodes = watchedEpisodes,
                episodeWatchedPendingKeys = episodeWatchedPendingKeys,
                blurUnwatchedEpisodes = blurUnwatchedEpisodes,
                episodeOptionsOverlayStyle = episodeOptionsOverlayStyle,
                posterCardCornerRadiusDp = posterCardCornerRadiusDp,
                onEpisodeClick = episodeClick,
                canPlayEpisode = canPlayEpisode,
                onEpisodeManualPlayClick = episodeManualClick,
                onEpisodeStartFromBeginningClick = { video ->
                    if (canPlayEpisode(video)) markEpisodeRestore(video.id)
                    onEpisodeStartFromBeginningClick(video)
                },
                showManualPlayOption = showManualPlayOption,
                onToggleEpisodeWatched = onToggleEpisodeWatched,
                onMarkSeasonWatched = onMarkSeasonWatched,
                onMarkSeasonUnwatched = onMarkSeasonUnwatched,
                isSeasonFullyWatched = isSeasonFullyWatched(selectedSeason),
                selectedSeason = selectedSeason,
                onOpenEpisodeComments = episodeCommentsClick,
                showOpenEpisodeComments = shouldShowCommentsSection,
                onMarkPreviousEpisodesWatched = onMarkPreviousEpisodesWatched,
                upFocusRequester = if (showSeasonTabs) selectedSeasonFocusRequester else (heroPlayFocusRequester ?: heroPlayButtonFocusRequester),
                downFocusRequester = episodesDownFocusRequester,
                onPanelDownBoundary = if (notflix) {
                    val entry = when {
                        hasVisiblePeopleTabs -> activePeopleTabFocusRequester
                        hasVisiblePeopleSection -> when (activePeopleTab) {
                            PeopleSectionTab.CAST -> castSectionFocusRequester
                            PeopleSectionTab.MORE_LIKE_THIS -> moreLikeSectionFocusRequester
                            PeopleSectionTab.TRAILER -> trailerSectionFocusRequester
                            PeopleSectionTab.COLLECTION -> collectionSectionFocusRequester
                            PeopleSectionTab.RATINGS -> ratingsContentFocusRequester
                        }
                        shouldShowCommentsSection -> commentsSelectedModeFocusRequester
                        isTvShow && meta.networks.isNotEmpty() -> networkSectionFocusRequester
                        isTvShow && meta.productionCompanies.isNotEmpty() -> productionSectionFocusRequester
                        else -> null
                    }
                    entry?.let { requester ->
                        {
                            notflixPanelHasFocus = false
                            coroutineScope.launch {
                                listState.scrollToItem(1)
                                requester.requestFocusAfterFrames(frames = 1)
                            }
                            Unit
                        }
                    }
                } else null,
                episodeFocusRequesters = seasonEpisodeFocusRequesters,
                restoreEpisodeId = visibleEpisodeRestoreId,
                restoreFocusToken = if (pendingRestoreType == RestoreTarget.EPISODE) restoreFocusToken else 0,
                onRestoreFocusHandled = {
                    val isStaleEpisodeRestore =
                        pendingRestoreType == RestoreTarget.EPISODE &&
                            pendingRestoreEpisodeId != null &&
                            visibleEpisodeRestoreId != null &&
                            pendingRestoreEpisodeId != visibleEpisodeRestoreId
                    if (!isStaleEpisodeRestore) {
                        clearPendingRestore()
                    }
                },
                onEpisodeFocused = { episodeId ->
                    lastFocusedEpisodeIdBySeason[selectedSeason] = episodeId
                    if (notflix) {
                        notflixPanelHasFocus = true
                        if (listState.firstVisibleItemIndex != 0 || listState.firstVisibleItemScrollOffset != 0) {
                            coroutineScope.launch { listState.scrollToItem(0) }
                        }
                    } else if (lastDetailDpadKey == KeyEvent.KEYCODE_DPAD_UP) {
                        val episodeListItemIndex = 1 + if (showSeasonTabs) 1 else 0
                        val episodeItem = listState.layoutInfo.visibleItemsInfo
                            .firstOrNull { it.index == episodeListItemIndex }
                        if (episodeItem == null || episodeItem.offset < 0) {
                            coroutineScope.launch {
                                listState.animateScrollToItem(episodeListItemIndex)
                            }
                        }
                    }
                },
                scrollToEpisodeId = if (lastFocusedEpisodeIdBySeason[selectedSeason] != null) {
                    null
                } else if (!initialEpisodeScrollDone && pendingRestoreType != RestoreTarget.EPISODE) {
                    val ntwId = nextToWatch?.nextVideoId
                        ?: nextToWatch?.let { ntw -> episodesForSeason.firstOrNull { it.season == ntw.nextSeason && it.episode == ntw.nextEpisode }?.id }
                    if (ntwId != null) {
                        ntwId
                    } else if (nextToWatch != null) {
                        // nextToWatch resolved but target is in a different season — mark done and fall through.
                        initialEpisodeScrollDone = true
                        defaultSeriesVideo?.id?.takeIf { defaultId -> episodesForSeason.any { it.id == defaultId } }
                    } else {
                        // nextToWatch not yet calculated — emit null so LaunchedEffect waits.
                        null
                    }
                } else if (lastFocusedEpisodeIdBySeason[selectedSeason] == null && !initialEpisodeScrollDone && pendingRestoreType != RestoreTarget.EPISODE) {
                    // Initial scroll not yet done; fall back to default only if user hasn't focused anything yet.
                    defaultSeriesVideo?.id?.takeIf { defaultId -> episodesForSeason.any { it.id == defaultId } }
                } else null,
                onScrollToEpisodeHandled = {
                    initialEpisodeScrollDone = true
                },
                anchorEpisodeId = lastFocusedEpisodeIdBySeason[selectedSeason],
                windowResetKey = meta.id,
                ratingMedia = { video -> meta.ratingReference(video) }
            )
        } else if (notflix && isSeries) {
            Text(stringResource(R.string.episodes_panel_no_episodes), modifier = Modifier.padding(16.dp))
        }
      }
    }

    // Animated gradient alpha (moved outside subcomposition scope)

    // Always-composed bottom gradient alpha (avoids add/remove during scroll)

    val contentBackgroundTrailerController = LocalBackgroundTrailerController.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                if (!drawBackground) return@drawBehind
                val ownTrailerRendering = (isTrailerPlaying || isBackgroundTrailerPlaying) &&
                    contentBackgroundTrailerController?.isRendering(trailerUrl) == true
                if (!ownTrailerRendering) drawRect(backgroundColor)
            }
            .onPreviewKeyEvent { randomEpisodePlaybackPending }
    ) {
        // Sticky background — backdrop or trailer
        BackdropLayer(
            backdropRequest = backdropRequest,
            heroBackdropRequest = if (shouldShowSeedBackdropUnderlay) heroBackdropRequest else null,
            trailerUrl = trailerUrl,
            trailerAudioUrl = trailerAudioUrl,
            isTrailerPlaying = isTrailerPlaying,
            isBackgroundTrailerPlaying = isBackgroundTrailerPlaying,
            pauseBackgroundTrailerOnScroll = pauseBackgroundTrailerOnScroll,
            isTrailerPaused = isTrailerPaused,
            showTrailerControls = showTrailerControls,
            trailerSeekToken = trailerSeekToken,
            trailerSeekDeltaMs = trailerSeekDeltaMs,
            onTrailerControlKey = onTrailerControlKey,
            onTrailerProgressChanged = onTrailerProgressChanged,
            onTrailerEnded = onTrailerEnded,
            isScrolledPastHero = isScrolledPastHero,
            pageScroll = { if (listState.firstVisibleItemIndex == 0) listState.firstVisibleItemScrollOffset else backdropHeightPx },
            leftGradient = leftGradientBitmap,
            bottomGradient = bottomGradientBitmap,
        )

        // Single scrollable column with hero + content
        CompositionLocalProvider(
            // The hero grows to full height during a trailer; keep the list from
            // scrolling to follow the focused hero while it resizes.
            LocalBringIntoViewSpec provides if (suppressRestoreBringIntoView || isTrailerPlaying) {
                restoreNoScrollBringIntoViewSpec
            } else {
                detailPageBringIntoViewSpec
            }
        ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("meta-details-page")
                .recompositionHighlighter()
                .fadeBelowHero(listState, belowHeroAlpha)
                .drawWithContent {
                    if ((!entryEpisodeFocusPending || entryFocusSeason == null) && !returnEpisodeRowPending) {
                        drawContent()
                    }
                }
                .onPreviewKeyEvent { event ->
                    val native = event.nativeKeyEvent
                    if (native.action == KeyEvent.ACTION_DOWN) {
                        when (native.keyCode) {
                            KeyEvent.KEYCODE_DPAD_UP,
                            KeyEvent.KEYCODE_DPAD_DOWN,
                            KeyEvent.KEYCODE_DPAD_LEFT,
                            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                if (awaitingEntryEpisodeFocus) {
                                    entryEpisodeFocusPending = false
                                    initialHeroFocusRequested = true
                                }
                                returnEpisodeRowPending = false
                                lastDetailDpadKey = native.keyCode
                                tapScroll.lastKey = native.keyCode
                                if (native.keyCode != KeyEvent.KEYCODE_DPAD_UP) {
                                    offscreenHeroFocusJob?.cancel()
                                }
                            }
                        }
                        if (!notflix && native.keyCode == KeyEvent.KEYCODE_DPAD_DOWN && native.repeatCount == 0) {
                            val now = SystemClock.uptimeMillis()
                            tapScroll.rapidDown = now - tapScroll.lastDownAt <= RAPID_DOWN_TAP_MS
                            tapScroll.lastDownAt = now
                            if (tapScroll.rapidDown) {
                                coroutineScope.launch {
                                    val beforeIndex = listState.firstVisibleItemIndex
                                    val beforeOffset = listState.firstVisibleItemScrollOffset
                                    repeat(2) { withFrameNanos { } }
                                    val moved = listState.firstVisibleItemIndex != beforeIndex ||
                                        kotlin.math.abs(listState.firstVisibleItemScrollOffset - beforeOffset) > 2
                                    if (moved || listState.isScrollInProgress || !listState.canScrollForward) {
                                        return@launch
                                    }
                                    val remaining = remainingDetailScrollPx()
                                    val step = when {
                                        remaining <= 0 -> return@launch
                                        remaining == Int.MAX_VALUE -> with(localDensity) { 240.dp.toPx() }
                                        else -> remaining.toFloat()
                                    }
                                    listState.scroll { scrollBy(step) }
                                }
                            }
                        } else if (native.keyCode != KeyEvent.KEYCODE_DPAD_DOWN) {
                            tapScroll.rapidDown = false
                        }
                    }
                    false
                }
                .then(if (notflix) Modifier else Modifier.dpadVerticalFastScroll(
                    scrollableState = listState,
                    throttleHorizontalRepeats = false,
                    onFastScrollingChanged = { active ->
                        if (active) {
                            detailFastScrollToken += 1
                            detailFastScrolling = true
                            pinnedPageIndex = -1
                            pinnedPageOffset = 0
                        }
                    },
                    shouldHaltForward = {
                        val info = listState.layoutInfo
                        val lastIdx = info.totalItemsCount - 1
                        val lastVisible = info.visibleItemsInfo.lastOrNull { it.index == lastIdx }
                        lastIdx >= 0 && lastVisible != null &&
                            lastVisible.offset + lastVisible.size <= info.viewportEndOffset
                    },
                    resolveVerticalLanding = { sign ->
                        val layoutInfo = listState.layoutInfo
                        val visibleItems = layoutInfo.visibleItemsInfo
                        val lastIdx = layoutInfo.totalItemsCount - 1
                        val viewportEnd = layoutInfo.viewportEndOffset
                        val lastItemAtBottom = lastIdx >= 0 &&
                            visibleItems.lastOrNull { it.index == lastIdx }?.let {
                                it.offset + it.size <= viewportEnd
                            } == true
                        val upwardTopItem = if (sign < 0) {
                            visibleItems.firstOrNull()?.takeIf { it.offset > -it.size / 2 }
                        } else {
                            null
                        }
                        val target = when {
                            lastItemAtBottom -> visibleItems.lastOrNull { it.index == lastIdx }
                            upwardTopItem != null -> upwardTopItem
                            else -> visibleItems.firstOrNull { it.offset >= 0 }
                                ?: visibleItems.firstOrNull()
                        }
                        fun requesterForKey(key: Any?): FocusRequester? {
                            val name = key as? String ?: return null
                            return when {
                                name == "hero" -> heroPlayButtonFocusRequester
                                name == "season_tabs" -> selectedSeasonFocusRequester
                                name.startsWith("episodes_") ->
                                    seasonDownFocusRequester ?: selectedSeasonFocusRequester
                                name == "cast_more_like_tabs" -> activePeopleTabFocusRequester
                                name == "cast_or_more_like" -> when (activePeopleTab) {
                                    PeopleSectionTab.CAST -> castSectionFocusRequester
                                    PeopleSectionTab.MORE_LIKE_THIS -> moreLikeSectionFocusRequester
                                    PeopleSectionTab.TRAILER -> trailerSectionFocusRequester
                                    PeopleSectionTab.COLLECTION -> collectionSectionFocusRequester
                                    PeopleSectionTab.RATINGS -> ratingsContentFocusRequester
                                }
                                name == "collection_section" -> collectionSectionFocusRequester
                                name == "trakt_comments" -> when {
                                    comments.isNotEmpty() -> commentsRowEntryFocusRequester
                                    canToggleEpisodeComments -> commentsSelectedModeFocusRequester
                                    else -> commentsRowEntryFocusRequester
                                }
                                name == "networks" -> networkSectionFocusRequester
                                name == "production" -> productionSectionFocusRequester
                                else -> null
                            }
                        }
                        val primary = requesterForKey(target?.key)
                        val fallback = visibleItems.firstNotNullOfOrNull { item ->
                            requesterForKey(item.key)?.takeIf { it != primary }
                        }
                        val landingToken = detailFastScrollToken
                        coroutineScope.launch {
                            try {
                                val candidates = listOfNotNull(primary, fallback)
                                repeat(6) {
                                    for (requester in candidates) {
                                        val focused = runCatching {
                                            requester.requestFocus(FocusDirection.Enter)
                                        }.getOrDefault(false)
                                        if (focused) return@launch
                                    }
                                    withFrameNanos { }
                                }
                            } finally {
                                if (detailFastScrollToken == landingToken) {
                                    detailFastScrolling = false
                                }
                            }
                        }
                        null
                    }
                )),
            // Only the inner list owns user scrolling while the episode panel
            // has focus. Explicit return/secondary-section scrolling remains
            // programmatic and the outer list resumes on focus exit.
            userScrollEnabled = !(notflix && notflixPanelHasFocus),
            state = listState
        ) {
            item(key = "hero", contentType = "hero") {
                Box(modifier = Modifier.bringIntoViewResponder(heroNoScrollResponder)) {
                    if (notflix && !isTrailerPlaying) {
                        NotflixDetailStage(series = isSeries,
                            panelEntryFocusRequester = if (showSeasonTabs) selectedSeasonFocusRequester else seasonDownFocusRequester,
                            onPanelFocusChanged = { notflixPanelHasFocus = it },
                            hero = heroContent, seasons = seasonContent,
                            episodes = { androidx.compose.runtime.key(selectedSeason) { episodeContent() } })
                    } else {
                        heroContent()
                    }
                }
            }
            if (notflix && !isTrailerPlaying && wikipediaExtract != null) {
                item(key = "notflix_wikipedia", contentType = "wikipedia_extract") {
                    NotflixWikipediaBlock(wikipediaExtract)
                }
            }

            // Season tabs and episodes for series
            if (showSeasonTabs && !notflix) {
                item(key = "season_tabs", contentType = "season_tabs") {
                    Box(
                        modifier = Modifier
                            .onSizeChanged { seasonTabsHeightPx = it.height }
                            .bringIntoViewResponder(detailRowBringIntoViewResponder)
                            .onPreviewKeyEvent { event ->
                                val native = event.nativeKeyEvent
                                native.keyCode == KeyEvent.KEYCODE_DPAD_UP &&
                                    native.action == KeyEvent.ACTION_DOWN &&
                                    native.repeatCount == 0 &&
                                    focusHeroFromOffscreen()
                            }
                    ) {
                        SeasonTabs(
                            seasons = seasons,
                            selectedSeason = selectedSeason,
                            onSeasonSelected = { season ->
                                dismissReturnEpisodeFocus()
                                onSeasonSelected(season)
                            },
                            onSeasonLongPress = { seasonOptionsDialogSeason = it },
                            selectedTabFocusRequester = selectedSeasonFocusRequester,
                            upFocusRequester = heroPlayFocusRequester,
                            downFocusRequester = seasonDownFocusRequester,
                            isFocusEnabled = pendingRestoreType != RestoreTarget.EPISODE,
                            posterStyle = seasonPosterStyle
                        )
                    }
                }
            }
            if (showEpisodesRow && !notflix) {
                item(key = "episodes", contentType = "episodes") {
                    val seasonOrder = remember(seasons) { seasonTabOrder(seasons) }
                    val seasonSlideRtl = isRtlLayout()
                    AnimatedContent(
                        targetState = SeasonEpisodes(selectedSeason, episodesForSeason),
                        contentKey = { it.season },
                        transitionSpec = {
                            if (entryEpisodeFocusPending || returnEpisodeRowPending) {
                                EnterTransition.None togetherWith ExitTransition.None
                            } else {
                                val from = seasonOrder.indexOf(initialState.season)
                                val to = seasonOrder.indexOf(targetState.season)
                                val direction = if (to >= from) 1 else -1
                                val enter = slideInHorizontally(NuvioMotion.mediumTween()) { width -> (direction * width / 4).towardEnd(seasonSlideRtl) } +
                                    fadeIn(NuvioMotion.mediumTween())
                                val exit = slideOutHorizontally(NuvioMotion.mediumTween()) { width -> (-direction * width / 4).towardEnd(seasonSlideRtl) } +
                                    fadeOut(NuvioMotion.focusTween())
                                enter togetherWith exit using SizeTransform(clip = false)
                            }
                        },
                        label = "seasonEpisodesSwitch"
                    ) { rowState ->
                        // The outgoing season's row stays composed while it animates out; keep it out of
                        // focus, restore and scroll handling so it can't act on the new season's state.
                        val isCurrentRow = rowState.season == selectedSeason
                        val rowSeason = rowState.season
                        val rowEpisodes = rowState.episodes
                        val rowEpisodeFocusRequesters = if (isCurrentRow) {
                            seasonEpisodeFocusRequesters
                        } else {
                            remember(rowSeason) {
                                episodeFocusRequestersBySeason.getOrPut(rowSeason) { mutableMapOf() }
                            }
                        }
                        val visibleEpisodeRestoreId = if (isCurrentRow && pendingRestoreType == RestoreTarget.EPISODE) {
                            resolveVisibleEpisodeRestoreId(
                                requestedId = pendingRestoreEpisodeId,
                                episodesForSeason = rowEpisodes,
                                nextVideoId = nextToWatch?.nextVideoId
                            )
                        } else {
                            null
                        }
                        val rowLandingFocusRequester = remember(rowSeason) {
                            episodeRowLandingFocusRequesters.getOrPut(rowSeason) { FocusRequester() }
                        }
                        Box(
                            modifier = Modifier
                                .onSizeChanged { episodesRowHeightPx = it.height }
                                .bringIntoViewResponder(episodeRowStayVerticalResponder)
                                .onPreviewKeyEvent { event ->
                                    val native = event.nativeKeyEvent
                                    !showSeasonTabs &&
                                        native.keyCode == KeyEvent.KEYCODE_DPAD_UP &&
                                        native.action == KeyEvent.ACTION_DOWN &&
                                        native.repeatCount == 0 &&
                                        focusHeroFromOffscreen()
                                }
                                .episodeRowFocusLanding(
                                    landingFocusRequester = rowLandingFocusRequester,
                                    isCurrentRow = isCurrentRow,
                                    resolveTarget = ::resolveSeasonEpisodeFocusRequester
                                )
                        ) {
                            EpisodesRow(
                                episodes = rowEpisodes,
                                episodeProgressMap = episodeProgressMap,
                                episodeRatings = visibleEpisodeImdbRatings,
                                watchedEpisodes = watchedEpisodes,
                                rewatchedEpisodes = rewatchEpisodes,
                                episodeWatchedPendingKeys = episodeWatchedPendingKeys,
                                blurUnwatchedEpisodes = blurUnwatchedEpisodes,
                                episodeOptionsOverlayStyle = episodeOptionsOverlayStyle,
                                posterCardCornerRadiusDp = posterCardCornerRadiusDp,
                                onEpisodeClick = episodeClick,
                                onDownload = onDownload?.let { download ->
                                    { video ->
                                        markEpisodeRestore(video.id)
                                        download(video)
                                    }
                                },
                                canPlayEpisode = canPlayEpisode,
                                onEpisodeManualPlayClick = episodeManualClick,
                                onEpisodeStartFromBeginningClick = { video ->
                                    if (canPlayEpisode(video)) markEpisodeRestore(video.id)
                                    onEpisodeStartFromBeginningClick(video)
                                },
                                showManualPlayOption = showManualPlayOption,
                                onToggleEpisodeWatched = onToggleEpisodeWatched,
                                onMarkEpisodeRewatched = onMarkEpisodeRewatched,
                                onUnmarkEpisodeRewatched = onUnmarkEpisodeRewatched,
                                onMarkSeasonWatched = onMarkSeasonWatched,
                                onMarkSeasonUnwatched = onMarkSeasonUnwatched,
                                isSeasonFullyWatched = isSeasonFullyWatched(rowSeason),
                                selectedSeason = rowSeason,
                                onOpenEpisodeComments = episodeCommentsClick,
                                showOpenEpisodeComments = shouldShowCommentsSection,
                                onMarkPreviousEpisodesWatched = onMarkPreviousEpisodesWatched,
                                upFocusRequester = if (showSeasonTabs) selectedSeasonFocusRequester else heroPlayFocusRequester,
                                downFocusRequester = episodesDownFocusRequester,
                                episodeFocusRequesters = rowEpisodeFocusRequesters,
                                onSeasonEdgeReached = onSeasonEdgeReached@{ direction ->
                                    if (pendingRestoreType == RestoreTarget.EPISODE || pendingSeasonEdgeFocus != null) {
                                        return@onSeasonEdgeReached false
                                    }
                                    val currentIndex = seasonOrder.indexOf(selectedSeason)
                                    val targetSeason = seasonOrder.getOrNull(currentIndex + direction)
                                    if (currentIndex < 0 || targetSeason == null) return@onSeasonEdgeReached false
                                    dismissReturnEpisodeFocus()
                                    seasonEdgePageScroll = listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
                                    pendingSeasonEdgeFocus = targetSeason to direction
                                    onSeasonSelected(targetSeason)
                                    true
                                },
                                restoreEpisodeId = visibleEpisodeRestoreId
                                    ?: entryFocusEpisode?.id?.takeIf {
                                        isCurrentRow && awaitingEntryEpisodeFocus && rowSeason == entryFocusSeason
                                    },
                                restoreFocusToken = if (isCurrentRow && pendingRestoreType == RestoreTarget.EPISODE) restoreFocusToken else 0,
                                onRestoreFocusHandled = {
                                    val isStaleEpisodeRestore =
                                        pendingRestoreType == RestoreTarget.EPISODE &&
                                            pendingRestoreEpisodeId != null &&
                                            visibleEpisodeRestoreId != null &&
                                            pendingRestoreEpisodeId != visibleEpisodeRestoreId
                                    if (!isStaleEpisodeRestore) {
                                        clearPendingRestore()
                                    }
                                },
                                onEpisodeFocused = { episodeId ->
                                    lastFocusedEpisodeIdBySeason[rowSeason] = episodeId
                                    if (lastDetailDpadKey == KeyEvent.KEYCODE_DPAD_UP && !showSeasonTabs) {
                                        val episodeListItemIndex = 1 + if (showSeasonTabs) 1 else 0
                                        val episodeItem = listState.layoutInfo.visibleItemsInfo
                                            .firstOrNull { it.index == episodeListItemIndex }
                                        if (episodeItem == null || episodeItem.offset < 0) {
                                            coroutineScope.launch {
                                                listState.animateScrollToItem(episodeListItemIndex)
                                            }
                                        }
                                    }
                                },
                                scrollToEpisodeId = if (!isCurrentRow || awaitingEntryEpisodeFocus || lastFocusedEpisodeIdBySeason[rowSeason] != null) {
                                    null
                                } else if (!initialEpisodeScrollDone && pendingRestoreType != RestoreTarget.EPISODE) {
                                    val ntwId = nextToWatch?.nextVideoId
                                        ?: nextToWatch?.let { ntw -> rowEpisodes.firstOrNull { it.season == ntw.nextSeason && it.episode == ntw.nextEpisode }?.id }
                                    if (ntwId != null) {
                                        ntwId
                                    } else if (nextToWatch != null) {
                                        // nextToWatch resolved but target is in a different season — mark done and fall through.
                                        initialEpisodeScrollDone = true
                                        defaultSeriesVideo?.id?.takeIf { defaultId -> rowEpisodes.any { it.id == defaultId } }
                                    } else {
                                        // nextToWatch not yet calculated — emit null so LaunchedEffect waits.
                                        null
                                    }
                                } else if (lastFocusedEpisodeIdBySeason[rowSeason] == null && !initialEpisodeScrollDone && pendingRestoreType != RestoreTarget.EPISODE) {
                                    // Initial scroll not yet done; fall back to default only if user hasn't focused anything yet.
                                    defaultSeriesVideo?.id?.takeIf { defaultId -> rowEpisodes.any { it.id == defaultId } }
                                } else null,
                                onScrollToEpisodeHandled = {
                                    initialEpisodeScrollDone = true
                                },
                                anchorEpisodeId = lastFocusedEpisodeIdBySeason[rowSeason],
                                windowResetKey = meta.id,
                                ratingMedia = { video -> meta.ratingReference(video) },
                                isInteractive = isCurrentRow
                            )
                        }
                    }
            }
        }

        // Cast / More like this section
        if (hasVisiblePeopleSection) {
                if (hasVisiblePeopleTabs) {
                    item(key = "cast_more_like_tabs", contentType = "horizontal_row") {
                        PeopleSectionTabs(
                            activeTab = activePeopleTab,
                            tabs = visiblePeopleTabItems,
                            tabsCanFocus = pendingRestoreType != RestoreTarget.COMPANY_OR_NETWORK,
                            upFocusRequester = seasonDownFocusRequester ?: heroPlayFocusRequester,
                            ratingsDownFocusRequester = ratingsContentFocusRequester,
                            onTabFocused = { tab ->
                                val lockedTab = when (pendingRestoreType) {
                                    RestoreTarget.MORE_LIKE_THIS -> PeopleSectionTab.MORE_LIKE_THIS
                                    RestoreTarget.COLLECTION -> {
                                        if (shouldSplitCollection) null else PeopleSectionTab.COLLECTION
                                    }
                                    RestoreTarget.CAST_MEMBER -> PeopleSectionTab.CAST
                                    RestoreTarget.COMPANY_OR_NETWORK -> activePeopleTab
                                    else -> null
                                }
                                if (lockedTab == null || tab == lockedTab) {
                                    activePeopleTab = tab
                                }
                            }
                        )
                    }
                }

                item(key = "cast_or_more_like", contentType = "horizontal_row") {
                    val visiblePeopleTabsList = visiblePeopleTabItems.map { it.tab }
                    val visiblePeopleSection = if (hasVisiblePeopleTabs) {
                        activePeopleTab
                    } else {
                        visiblePeopleTabsList.first()
                    }
                    val hasItemsBelow = meta.networks.isNotEmpty() || meta.productionCompanies.isNotEmpty() || (shouldSplitCollection && collection.isNotEmpty())
                    var castSectionHeightPx by remember { mutableIntStateOf(0) }
                    val castSectionHeight = with(LocalDensity.current) { castSectionHeightPx.toDp() }

                    Crossfade(
                        targetState = visiblePeopleSection,
                        animationSpec = tween(durationMillis = 160),
                        label = "peopleSectionSwitch"
                    ) { section ->
                        when (section) {
                            PeopleSectionTab.CAST -> {
                                CastSection(
                                    cast = normalCastMembers,
                                    listState = castRowListState,
                                    title = if (hasVisiblePeopleTabs) "" else strTabCast,
                                    leadingCast = directorWriterMembers,
                                    upFocusRequester = if (hasVisiblePeopleTabs) castTabFocusRequester else seasonDownFocusRequester ?: heroPlayFocusRequester,
                                    downFocusRequester = if (shouldShowCommentsSection && canToggleEpisodeComments) commentsSelectedModeFocusRequester else null,
                                    sectionFocusRequester = castSectionFocusRequester,
                                    restorePersonId = if (!childOverlayVisible && pendingRestoreType == RestoreTarget.CAST_MEMBER) pendingRestoreCastPersonId else null,
                                    restoreFocusToken = if (pendingRestoreType == RestoreTarget.CAST_MEMBER) restoreFocusToken else 0,
                                    blockDefaultRestore = pendingRestoreType != null && pendingRestoreType != RestoreTarget.CAST_MEMBER,
                                    lastFocusedPersonKey = { lastFocusedCastKey },
                                    onLastFocusedPersonKeyChange = { lastFocusedCastKey = it },
                                    onRestoreFocusHandled = {
                                        clearPendingRestore()
                                    },
                                    onCastMemberFocused = {
                                        restorePinnedDetailPageIfNudge()
                                    },
                                    windowResetKey = meta.id,
                                    onCastMemberClick = { member ->
                                        member.tmdbId?.let { id ->
                                            markCastMemberRestore(id)
                                            val preferCrew = member.character.equals("Creator", ignoreCase = true) ||
                                                member.character.equals("Director", ignoreCase = true) ||
                                                member.character.equals("Writer", ignoreCase = true)
                                            onNavigateToCastDetail(id, member.name, preferCrew)
                                        }
                                    },
                                    modifier = Modifier.onSizeChanged { castSectionHeightPx = it.height }
                                )
                            }

                            PeopleSectionTab.MORE_LIKE_THIS -> {
                                MoreLikeThisSection(
                                    items = moreLikeThis,
                                    listState = moreLikeThisListState,
                                    sourceLabel = moreLikeThisSourceLabel,
                                    posterCardCornerRadius = posterCardCornerRadiusDp.dp,
                                    upFocusRequester = if (hasVisiblePeopleTabs) moreLikeTabFocusRequester else seasonDownFocusRequester ?: heroPlayFocusRequester,
                                    downFocusRequester = if (shouldShowCommentsSection && canToggleEpisodeComments) commentsSelectedModeFocusRequester else null,
                                    sectionFocusRequester = moreLikeSectionFocusRequester,
                                    restoreItemId = if (!childOverlayVisible && pendingRestoreType == RestoreTarget.MORE_LIKE_THIS) pendingRestoreMoreLikeItemId else null,
                                    restoreFocusToken = if (pendingRestoreType == RestoreTarget.MORE_LIKE_THIS) restoreFocusToken else 0,
                                    blockDefaultRestore = pendingRestoreType != null && pendingRestoreType != RestoreTarget.MORE_LIKE_THIS,
                                    lastFocusedItemId = { lastFocusedMoreLikeItemId },
                                    onLastFocusedItemIdChange = { lastFocusedMoreLikeItemId = it },
                                    onRestoreFocusHandled = {
                                        clearPendingRestore()
                                    },
                                    isItemWatched = { item -> relatedWatchedStatus["${item.id}|${item.apiType}"] == true },
                                    onItemFocused = {
                                        restorePinnedDetailPageIfNudge()
                                    },
                                    onItemClick = { item ->
                                        markMoreLikeThisRestore(item.id)
                                        onNavigateToDetail(item.id, item.apiType, null)
                                    },
                                    windowResetKey = meta.id,
                                    onItemLongPress = { item ->
                                        onPosterLongPress(item)
                                    }
                                )
                            }

                            PeopleSectionTab.TRAILER -> {
                                TrailerSection(
                                    trailers = detailTrailers,
                                    fallbackThumbnail = meta.backdropUrl,
                                    listState = trailerListState,
                                    posterCardCornerRadius = posterCardCornerRadiusDp.dp,
                                    upFocusRequester = if (hasVisiblePeopleTabs) trailerTabFocusRequester else seasonDownFocusRequester ?: heroPlayFocusRequester,
                                    downFocusRequester = when {
                                        shouldSplitCollection && collection.isNotEmpty() -> collectionSectionFocusRequester
                                        shouldShowCommentsSection && canToggleEpisodeComments -> commentsSelectedModeFocusRequester
                                        else -> null
                                    },
                                    sectionFocusRequester = trailerSectionFocusRequester,
                                    restoreTrailerId = if (restoreSharedTrailerFocusToken > 0) selectedSharedTrailer?.playbackKey else null,
                                    restoreFocusToken = restoreSharedTrailerFocusToken,
                                    lastFocusedTrailerId = { lastFocusedTrailerId },
                                    onLastFocusedTrailerIdChange = { lastFocusedTrailerId = it },
                                    onRestoreFocusHandled = onSharedTrailerFocusRestored,
                                    windowResetKey = meta.id,
                                    onTrailerClick = { trailer ->
                                        onSharedTrailerSelected(trailer)
                                    }
                                )
                            }
                            
                            PeopleSectionTab.COLLECTION -> {
                                CollectionSection(
                                    items = collection,
                                    listState = collectionListState,
                                    posterCardCornerRadius = posterCardCornerRadiusDp.dp,
                                    upFocusRequester = if (hasVisiblePeopleTabs) collectionTabFocusRequester else seasonDownFocusRequester ?: heroPlayFocusRequester,
                                    downFocusRequester = if (shouldShowCommentsSection && canToggleEpisodeComments) commentsSelectedModeFocusRequester else null,
                                    sectionFocusRequester = collectionSectionFocusRequester,
                                    restoreItemId = if (!childOverlayVisible && pendingRestoreType == RestoreTarget.COLLECTION) pendingRestoreCollectionItemId else null,
                                    restoreFocusToken = if (pendingRestoreType == RestoreTarget.COLLECTION) restoreFocusToken else 0,
                                    blockDefaultRestore = pendingRestoreType != null && pendingRestoreType != RestoreTarget.COLLECTION,
                                    lastFocusedItemId = { lastFocusedCollectionItemId },
                                    onLastFocusedItemIdChange = { lastFocusedCollectionItemId = it },
                                    onRestoreFocusHandled = {
                                        clearPendingRestore()
                                    },
                                    isItemWatched = { item -> relatedWatchedStatus["${item.id}|${item.apiType}"] == true },
                                    onItemFocused = {
                                        restorePinnedDetailPageIfNudge()
                                    },
                                    onItemClick = { item ->
                                        markCollectionRestore(item.id)
                                        onNavigateToDetail(item.id, item.apiType, null)
                                    },
                                    windowResetKey = meta.id,
                                    onItemLongPress = { item ->
                                        onPosterLongPress(item)
                                    }
                                )
                            }

                            PeopleSectionTab.RATINGS -> {
                                EpisodeRatingsSection(
                                    episodes = meta.videos,
                                    ratings = visibleEpisodeImdbRatings,
                                    isLoading = isEpisodeRatingsLoading,
                                    error = episodeRatingsError,
                                    title = if (hasVisiblePeopleTabs) "" else strTabRatings,
                                    upFocusRequester = if (hasVisiblePeopleTabs) {
                                        ratingsTabFocusRequester
                                    } else {
                                        seasonDownFocusRequester ?: heroPlayFocusRequester
                                    },
                                    downFocusRequester = if (shouldShowCommentsSection && canToggleEpisodeComments) commentsSelectedModeFocusRequester else null,
                                    firstItemFocusRequester = ratingsContentFocusRequester,
                                    ratingsGridFocusRequester = ratingsGridFocusRequester,
                                    modifier = Modifier.heightIn(min = if (!hasItemsBelow) castSectionHeight else NuvioTheme.spacing.none)
                                )
                            }
                        }
                    }
                }
            }
            
            // Collection as separate section when there are too many tabs
            if (shouldSplitCollection && collection.isNotEmpty()) {
                item(key = "collection_section", contentType = "horizontal_row") {
                    CollectionSection(
                        items = collection,
                        listState = collectionListState,
                        title = collectionName ?: strTabCollection,
                        posterCardCornerRadius = posterCardCornerRadiusDp.dp,
                        upFocusRequester = if (hasVisiblePeopleSection) {
                            when (activePeopleTab) {
                                PeopleSectionTab.CAST -> castSectionFocusRequester
                                PeopleSectionTab.MORE_LIKE_THIS -> moreLikeSectionFocusRequester
                                PeopleSectionTab.TRAILER -> trailerSectionFocusRequester
                                PeopleSectionTab.RATINGS -> ratingsContentFocusRequester
                                else -> seasonDownFocusRequester ?: heroPlayFocusRequester
                            }
                        } else {
                            seasonDownFocusRequester ?: heroPlayFocusRequester
                        },
                        sectionFocusRequester = collectionSectionFocusRequester,
                        restoreItemId = if (!childOverlayVisible && pendingRestoreType == RestoreTarget.COLLECTION) pendingRestoreCollectionItemId else null,
                        restoreFocusToken = if (pendingRestoreType == RestoreTarget.COLLECTION) restoreFocusToken else 0,
                        blockDefaultRestore = pendingRestoreType != null && pendingRestoreType != RestoreTarget.COLLECTION,
                        lastFocusedItemId = { lastFocusedCollectionItemId },
                        onLastFocusedItemIdChange = { lastFocusedCollectionItemId = it },
                        onRestoreFocusHandled = {
                            clearPendingRestore()
                        },
                        onItemFocused = {
                            restorePinnedDetailPageIfNudge()
                        },
                        onItemClick = { item ->
                            markCollectionRestore(item.id)
                            onNavigateToDetail(item.id, item.apiType, null)
                        },
                        isItemWatched = { item -> relatedWatchedStatus["${item.id}|${item.apiType}"] == true },
                        windowResetKey = meta.id,
                        onItemLongPress = { item ->
                            onPosterLongPress(item)
                        }
                    )
                }
            }

            if (shouldShowCommentsSection) {
                item(key = "trakt_comments", contentType = "horizontal_row") {
                    CommentsSection(
                        comments = comments,
                        commentsMode = commentsMode,
                        canToggleEpisodeComments = canToggleEpisodeComments,
                        titleModeFocusRequester = commentsTitleModeFocusRequester,
                        episodeModeFocusRequester = commentsEpisodeModeFocusRequester,
                        selectedEpisode = commentsEpisodeTarget,
                        allEpisodes = meta.videos.filter { it.season != null && it.episode != null },
                        selectedSeason = selectedSeason,
                        availableSeasons = seasons,
                        isLoading = isCommentsLoading,
                        isLoadingMore = isCommentsLoadingMore,
                        canLoadMore = canLoadMoreComments,
                        error = commentsError,
                        upFocusRequester = commentsUpFocusRequester,
                        entryFocusToken = commentsEntryFocusToken,
                        onEntryFocusHandled = {
                            commentsEntryFocusToken = 0
                        },
                        onRetry = onRetryComments,
                        onLoadMore = onLoadMoreComments,
                        onCommentsModeSelected = onCommentsModeSelected,
                        onEpisodeSelected = onCommentsEpisodeSelected,
                        onCommentClick = onCommentClick,
                        listState = commentsListState,
                        windowResetKey = meta.id,
                        rowEntryFocusRequester = commentsRowEntryFocusRequester,
                        modifier = Modifier
                    )
                }
            }

            if (isTvShow) {
                if (meta.networks.isNotEmpty()) {
                    item(key = "networks", contentType = "horizontal_row") {
                        CompanyLogosSection(
                            title = stringResource(R.string.detail_section_network),
                            companies = meta.networks,
                            listState = networkLogosListState,
                            restoreCompanyId = if (!childOverlayVisible && pendingRestoreType == RestoreTarget.COMPANY_OR_NETWORK) pendingRestoreCompanyId else null,
                            restoreFocusToken = if (pendingRestoreType == RestoreTarget.COMPANY_OR_NETWORK) restoreFocusToken else 0,
                            lastFocusedCompanyId = { lastFocusedNetworkCompanyId },
                            onLastFocusedCompanyIdChange = { lastFocusedNetworkCompanyId = it },
                            onRestoreFocusHandled = { clearPendingRestore() },
                            onCompanyFocused = { overflow -> onCompanyRowFocused(overflow) },
                            upFocusRequester = if (shouldShowCommentsSection) {
                                commentsRowEntryFocusRequester
                            } else {
                                commentsUpFocusRequester
                            },
                            sectionFocusRequester = networkSectionFocusRequester,
                            allowPageScroll = ::allowCompanyPageScroll,
                            windowResetKey = meta.id,
                            onCompanyClick = { company ->
                                company.tmdbId?.let { entityId ->
                                    markCompanyRestore(entityId)
                                    onNavigateToTmdbEntityBrowse("network", entityId, company.name, meta.apiType)
                                }
                            }
                        )
                    }
                }

                if (meta.productionCompanies.isNotEmpty()) {
                    item(key = "production", contentType = "horizontal_row") {
                        CompanyLogosSection(
                            title = stringResource(R.string.detail_section_production),
                            companies = meta.productionCompanies,
                            listState = productionLogosListState,
                            restoreCompanyId = if (!childOverlayVisible && pendingRestoreType == RestoreTarget.COMPANY_OR_NETWORK) pendingRestoreCompanyId else null,
                            restoreFocusToken = if (pendingRestoreType == RestoreTarget.COMPANY_OR_NETWORK) restoreFocusToken else 0,
                            lastFocusedCompanyId = { lastFocusedProductionCompanyId },
                            onLastFocusedCompanyIdChange = { lastFocusedProductionCompanyId = it },
                            onRestoreFocusHandled = { clearPendingRestore() },
                            onCompanyFocused = { overflow -> onCompanyRowFocused(overflow) },
                            upFocusRequester = when {
                                shouldShowCommentsSection && meta.networks.isEmpty() -> commentsRowEntryFocusRequester
                                meta.networks.isEmpty() -> commentsUpFocusRequester
                                else -> null
                            },
                            sectionFocusRequester = productionSectionFocusRequester,
                            allowPageScroll = ::allowCompanyPageScroll,
                            windowResetKey = meta.id,
                            onCompanyClick = { company ->
                                company.tmdbId?.let { entityId ->
                                    markCompanyRestore(entityId)
                                    onNavigateToTmdbEntityBrowse("company", entityId, company.name, meta.apiType)
                                }
                            }
                        )
                    }
                }
            } else {
                if (meta.productionCompanies.isNotEmpty()) {
                    item(key = "production", contentType = "horizontal_row") {
                        CompanyLogosSection(
                            title = stringResource(R.string.detail_section_production),
                            companies = meta.productionCompanies,
                            listState = productionLogosListState,
                            restoreCompanyId = if (!childOverlayVisible && pendingRestoreType == RestoreTarget.COMPANY_OR_NETWORK) pendingRestoreCompanyId else null,
                            restoreFocusToken = if (pendingRestoreType == RestoreTarget.COMPANY_OR_NETWORK) restoreFocusToken else 0,
                            lastFocusedCompanyId = { lastFocusedProductionCompanyId },
                            onLastFocusedCompanyIdChange = { lastFocusedProductionCompanyId = it },
                            onRestoreFocusHandled = { clearPendingRestore() },
                            onCompanyFocused = { overflow -> onCompanyRowFocused(overflow) },
                            upFocusRequester = if (shouldShowCommentsSection) {
                                commentsRowEntryFocusRequester
                            } else {
                                commentsUpFocusRequester
                            },
                            sectionFocusRequester = productionSectionFocusRequester,
                            allowPageScroll = ::allowCompanyPageScroll,
                            windowResetKey = meta.id,
                            onCompanyClick = { company ->
                                company.tmdbId?.let { entityId ->
                                    markCompanyRestore(entityId)
                                    onNavigateToTmdbEntityBrowse("company", entityId, company.name, meta.apiType)
                                }
                            }
                        )
                    }
                }

                if (meta.networks.isNotEmpty()) {
                    item(key = "networks", contentType = "horizontal_row") {
                        CompanyLogosSection(
                            title = stringResource(R.string.detail_section_network),
                            companies = meta.networks,
                            listState = networkLogosListState,
                            restoreCompanyId = if (!childOverlayVisible && pendingRestoreType == RestoreTarget.COMPANY_OR_NETWORK) pendingRestoreCompanyId else null,
                            restoreFocusToken = if (pendingRestoreType == RestoreTarget.COMPANY_OR_NETWORK) restoreFocusToken else 0,
                            lastFocusedCompanyId = { lastFocusedNetworkCompanyId },
                            onLastFocusedCompanyIdChange = { lastFocusedNetworkCompanyId = it },
                            onRestoreFocusHandled = { clearPendingRestore() },
                            onCompanyFocused = { overflow -> onCompanyRowFocused(overflow) },
                            upFocusRequester = when {
                                shouldShowCommentsSection && meta.productionCompanies.isEmpty() -> commentsRowEntryFocusRequester
                                meta.productionCompanies.isEmpty() -> commentsUpFocusRequester
                                else -> null
                            },
                            sectionFocusRequester = networkSectionFocusRequester,
                            allowPageScroll = ::allowCompanyPageScroll,
                            windowResetKey = meta.id,
                            onCompanyClick = { company ->
                                company.tmdbId?.let { entityId ->
                                    markCompanyRestore(entityId)
                                    onNavigateToTmdbEntityBrowse("network", entityId, company.name, meta.apiType)
                                }
                            }
                        )
                    }
                }
            }
        }
        }

        seasonOptionsDialogSeason?.let { season ->
            val hasPreviousSeasons = remember(season, seasons) {
                seasons.any { it != 0 && it < season }
            }
            SeasonOptionsDialog(
                season = season,
                isFullyWatched = isSeasonFullyWatched(season),
                hasPreviousSeasons = hasPreviousSeasons,
                onDismiss = { seasonOptionsDialogSeason = null },
                onMarkSeasonWatched = {
                    onMarkSeasonWatched(season)
                    seasonOptionsDialogSeason = null
                },
                onMarkSeasonUnwatched = {
                    onMarkSeasonUnwatched(season)
                    seasonOptionsDialogSeason = null
                },
                onMarkPreviousSeasonsWatched = {
                    onMarkPreviousSeasonsWatched(season)
                    seasonOptionsDialogSeason = null
                }
            )
        }

        if (showRatingDialog && titleRatingState.isAvailable) {
            RatingDialog(
                media = titleRatingMedia,
                title = meta.name,
                state = titleRatingState,
                onDismiss = { showRatingDialog = false }
            )
        }

        if (showHeroPlayOptionsDialog && isPlayEnabled) {
            PlayManualOverrideDialog(
                title = meta.name,
                subtitle = nextToWatch?.displayText ?: stringResource(R.string.hero_play),
                onDismiss = { showHeroPlayOptionsDialog = false },
                showPlayManually = showManualPlayOption,
                onPlayManually = {
                    showHeroPlayOptionsDialog = false
                    heroPlayManualClick()
                },
                showStartFromBeginning = nextToWatch?.isResume == true,
                onStartFromBeginning = {
                    showHeroPlayOptionsDialog = false
                    heroPlayStartFromBeginningClick()
                }
            )
        }

        selectedComment?.let { review ->
            CommentOverlay(
                review = review,
                episode = if (commentsMode == CommentsMode.EPISODE) commentsEpisodeTarget else null,
                canNavigatePrevious = selectedCommentIndex > 0,
                canNavigateNext = selectedCommentIndex >= 0 && (
                    selectedCommentIndex < comments.lastIndex || canLoadMoreComments || isCommentsLoadingMore
                ),
                isLoadingNext = isCommentsLoadingMore,
                transitionDirection = commentOverlayDirection,
                onPrevious = onShowPreviousComment,
                onNext = onShowNextComment,
                onDismiss = onDismissCommentOverlay
            )
        }

        if (isSharedTrailerOverlayVisible) {
            SharedTrailerOverlay(
                title = selectedSharedTrailer?.name?.takeIf { it.isNotBlank() }
                    ?: selectedSharedTrailer?.type?.takeIf { it.isNotBlank() }
                    ?: stringResource(R.string.detail_tab_trailer),
                trailerUrl = sharedTrailerUrl,
                trailerAudioUrl = sharedTrailerAudioUrl,
                isLoading = isSharedTrailerLoading,
                errorMessage = sharedTrailerErrorMessage,
                onDismiss = onDismissSharedTrailer,
                onRetry = onRetrySharedTrailer
            )
        }

        meta.description?.takeIf { showSynopsisOverlay && it.isNotBlank() }?.let { synopsis ->
            SynopsisOverlay(
                title = meta.name,
                description = synopsis,
                onDismiss = { showSynopsisOverlay = false }
            )
        }
        if (randomEpisodePlaybackPending) {
            PlaybackHandoffBackdrop(backdropUrl = heroBackdropUrl ?: meta.backdropUrl)
        }
    }
}
