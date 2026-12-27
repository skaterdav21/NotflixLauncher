package com.nuvio.tv.ui.screens.detail

import androidx.compose.runtime.collectAsState
import com.nuvio.tv.ui.components.skinShape
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.animation.core.Animatable
import com.nuvio.tv.mobile.mobileTap
import com.nuvio.tv.core.tracking.providerId
import com.nuvio.tv.ui.components.LocalPlaybackAvailability
import com.nuvio.tv.ui.navigation.DetailEntryEpisodeFocus
import com.nuvio.tv.ui.navigation.LocalDetailChildOverlayVisible
import android.widget.Toast

import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.theme.NuvioMotion

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawBehind
import com.nuvio.tv.ui.components.BackgroundTrailerRequestEffect
import com.nuvio.tv.core.player.LocalBackgroundTrailerController
import com.nuvio.tv.core.player.BackgroundTrailerRequest
import androidx.compose.runtime.State
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.posteroptions.PosterListPickerDialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.navigation.compose.hiltViewModel
import com.nuvio.tv.ui.util.localizedGenreLabel
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.isSeriesLikeType
import com.nuvio.tv.domain.model.LibraryListTab
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.resolveContentLanguage
import com.nuvio.tv.domain.model.Video
import com.nuvio.tv.ui.components.ErrorState
import com.nuvio.tv.ui.components.MetaDetailsSkeleton
import com.nuvio.tv.ui.components.posteroptions.TrackingRemovalConfirmationDialog
import com.nuvio.tv.core.tracking.supportsMembershipFor
import com.nuvio.tv.ui.util.spokenButton
import kotlinx.coroutines.delay

internal enum class RestoreTarget {
    HERO,
    EPISODE,
    CAST_MEMBER,
    MORE_LIKE_THIS,
    TRAILER,
    COLLECTION,
    COMPANY_OR_NETWORK
}

internal class DetailTapScroll {
    var rapidDown: Boolean = false
    var lastKey: Int = 0
    var lastDownAt: Long = 0L
}

internal const val RAPID_DOWN_TAP_MS = 280L
private const val LOADING_SKELETON_DELAY_MS = 300L
internal const val LEFT_GRADIENT_FADE_FRACTION = 0.78f

private const val USER_INTERACTION_DISPATCH_DEBOUNCE_MS = 120L


private fun formatDetailYearRange(releaseInfo: String?): String? {
    if (releaseInfo.isNullOrBlank()) return null
    return releaseInfo.trim()
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun MetaDetailsScreen(
    viewModel: MetaDetailsViewModel = hiltViewModel(),
    entryEpisodeFocus: DetailEntryEpisodeFocus? = null,
    returnFocusSeason: Int? = null,
    returnFocusEpisode: Int? = null,
    returnFocusAllowSeasonAdvance: Boolean = true,
    heroRestoreToken: Int = 0,
    heroBackdropUrl: String? = null,
    playOnLoad: Boolean = false,
    playOnLoadManually: Boolean = false,
    onDownload: ((Meta, Video?) -> Unit)? = null,
    onBackPress: () -> Unit,
    onReturnFocusConsumed: () -> Unit = {},
    onNavigateToCastDetail: (personId: Int, personName: String, preferCrew: Boolean) -> Unit = { _, _, _ -> },
    onNavigateToTmdbEntityBrowse: (entityKind: String, entityId: Int, entityName: String, sourceType: String) -> Unit = { _, _, _, _ -> },
    onNavigateToDetail: (itemId: String, itemType: String, addonBaseUrl: String?) -> Unit = { _, _, _ -> },
    onPlayClick: (
        videoId: String,
        contentType: String,
        contentId: String,
        title: String,
        poster: String?,
        backdrop: String?,
        logo: String?,
        season: Int?,
        episode: Int?,
        episodeName: String?,
        genres: String?,
        year: String?,
        runtime: Int?,
        contentLanguage: String?
    ) -> Unit = { _, _, _, _, _, _, _, _, _, _, _, _, _, _ -> },
    onPlayManuallyClick: (
        videoId: String,
        contentType: String,
        contentId: String,
        title: String,
        poster: String?,
        backdrop: String?,
        logo: String?,
        season: Int?,
        episode: Int?,
        episodeName: String?,
        genres: String?,
        year: String?,
        runtime: Int?,
        contentLanguage: String?
    ) -> Unit = { _, _, _, _, _, _, _, _, _, _, _, _, _, _ -> },
    onDownloadClick: ((
        String, String, String, String, String?, String?, String?, Int?, Int?, String?,
        String?, String?, Int?, String?
    ) -> Unit)? = null,
    onPlayStartFromBeginningClick: (
        videoId: String,
        contentType: String,
        contentId: String,
        title: String,
        poster: String?,
        backdrop: String?,
        logo: String?,
        season: Int?,
        episode: Int?,
        episodeName: String?,
        genres: String?,
        year: String?,
        runtime: Int?,
        contentLanguage: String?
    ) -> Unit = { _, _, _, _, _, _, _, _, _, _, _, _, _, _ -> }
) {
    val playbackAvailability = LocalPlaybackAvailability.current
    val offlineModel: com.nuvio.tv.core.offline.NotflixOfflineViewModel? =
        if (com.nuvio.tv.ui.appearance.LocalNotflixPresentation.current.active && onDownloadClick != null) hiltViewModel() else null
    val canDownload = offlineModel?.owner?.collectAsStateWithLifecycle()?.value != null
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    // A language change recreates the activity but keeps this ViewModel and its resolved texts.
    val trailerLanguage = LocalConfiguration.current.locales[0].toLanguageTag()
        .takeIf { com.nuvio.tv.ui.appearance.LocalNotflixPresentation.current.active }
    LaunchedEffect(trailerLanguage) { viewModel.notifyLocaleChanged(trailerLanguage) }
    val wikipediaExtract = rememberWikipediaDetailExtract(uiState.meta)
    val posterCardCornerRadiusDp by viewModel.posterCardCornerRadiusDp.collectAsStateWithLifecycle()
    val effectiveAutoplayEnabled by viewModel.effectiveAutoplayEnabled.collectAsStateWithLifecycle(
        initialValue = false
    )
    val selectedComment = uiState.selectedComment
    var commentOverlayDirection by remember { mutableIntStateOf(0) }
    var restorePlayFocusAfterTrailerBackToken by rememberSaveable { mutableIntStateOf(0) }
    var scrolledPastHero by remember { mutableStateOf(false) }
    var restoreSharedTrailerFocusToken by rememberSaveable { mutableIntStateOf(0) }
    var isTrailerPaused by remember { mutableStateOf(false) }
    val playOnLoadConsumed = rememberSaveable { mutableStateOf(false) }
    val playOnLoadHandoffDispatched = rememberSaveable { mutableStateOf(false) }
    val playOnLoadReturnObserved = rememberSaveable { mutableStateOf(false) }
    val suppressInitialPlayOnLoadContent = playOnLoad && !playOnLoadReturnObserved.value
    val playOnLoadReturnContentReady = !uiState.isLoading && uiState.meta != null
    var playOnLoadReturnRevealRequested by remember(playOnLoad) { mutableStateOf(!playOnLoad) }
    var playOnLoadReturnContentRevealed by remember(playOnLoad) { mutableStateOf(!playOnLoad) }

    LaunchedEffect(playOnLoad, playOnLoadReturnObserved.value, playOnLoadReturnContentReady) {
        if (!playOnLoad || (playOnLoadReturnObserved.value && playOnLoadReturnContentReady)) {
            playOnLoadReturnRevealRequested = true
        }
    }
    val playOnLoadReturnContentAlpha by animateFloatAsState(
        targetValue = if (playOnLoadReturnRevealRequested) 1f else 0f,
        animationSpec = NuvioMotion.mediumTween(),
        label = "playOnLoadReturnContentAlpha",
        finishedListener = { playOnLoadReturnContentRevealed = it == 1f }
    )

    val childOverlayVisible = LocalDetailChildOverlayVisible.current
    BackHandler(enabled = !childOverlayVisible) {
        if (selectedComment != null) {
            commentOverlayDirection = 0
            viewModel.onEvent(MetaDetailsEvent.OnDismissCommentOverlay)
        } else if (uiState.isSharedTrailerOverlayVisible) {
            restoreSharedTrailerFocusToken += 1
            viewModel.onEvent(MetaDetailsEvent.OnDismissSharedTrailer)
        } else if (uiState.isTrailerPlaying) {
            restorePlayFocusAfterTrailerBackToken += 1
            isTrailerPaused = false
            viewModel.onEvent(MetaDetailsEvent.OnTrailerBackPress)
        } else {
            onBackPress()
        }
    }

    val currentIsTrailerPlaying by rememberUpdatedState(uiState.isTrailerPlaying)
    val currentShowTrailerControls by rememberUpdatedState(uiState.showTrailerControls)
    val trailerControllerFocusRequester = remember { FocusRequester() }
    var trailerSeekOverlayVisible by remember { mutableStateOf(false) }
    val trailerSeekOverlayState = remember { TrailerSeekOverlayState() }
    var trailerSeekToken by remember { mutableIntStateOf(0) }
    var trailerSeekDeltaMs by remember { mutableLongStateOf(0L) }
    var lastUserInteractionDispatchMs by remember { mutableLongStateOf(0L) }
    val onTrailerProgressChanged = remember(trailerSeekOverlayState) {
        { position: Long, duration: Long ->
            trailerSeekOverlayState.positionMs = position
            trailerSeekOverlayState.durationMs = duration
        }
    }

    LaunchedEffect(uiState.isTrailerPlaying, uiState.showTrailerControls) {
        if (uiState.isTrailerPlaying && uiState.showTrailerControls) {
            trailerControllerFocusRequester.requestFocusAfterFrames()
        }
    }

    val ratingViewModel: RatingViewModel = hiltViewModel()
    val ratingContext = LocalContext.current
    LaunchedEffect(ratingViewModel) {
        ratingViewModel.results.collect { result ->
            val message = when {
                !result.saved -> ratingContext.getString(
                    R.string.rating_failed,
                    result.provider?.let { ratingContext.getString(trackingProviderNameRes(it)) }.orEmpty()
                )
                result.removed -> ratingContext.getString(R.string.rating_removed)
                else -> ratingContext.getString(R.string.rating_saved)
            }
            viewModel.onEvent(MetaDetailsEvent.OnShowMessage(message, isError = !result.saved))
        }
    }

    LaunchedEffect(uiState.userMessage) {
        if (uiState.userMessage != null) {
            delay(2500)
            viewModel.onEvent(MetaDetailsEvent.OnClearMessage)
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        if (
            playOnLoad &&
            playOnLoadHandoffDispatched.value &&
            lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        ) {
            playOnLoadReturnObserved.value = true
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    viewModel.onEvent(MetaDetailsEvent.OnLifecyclePause)
                }
                Lifecycle.Event.ON_RESUME -> {
                    if (playOnLoad && playOnLoadHandoffDispatched.value) {
                        playOnLoadReturnObserved.value = true
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val rootBackgroundTrailerController = LocalBackgroundTrailerController.current
    val rootBackgroundColor = NuvioTheme.colors.Background
    Box(
        modifier = Modifier
            .fillMaxSize()
            .drawBehind {
                val ownTrailerRendering = (uiState.isTrailerPlaying || uiState.isBackgroundTrailerPlaying) &&
                    rootBackgroundTrailerController?.isRendering(uiState.trailerUrl) == true
                if (!ownTrailerRendering) drawRect(rootBackgroundColor)
            }
            .onPreviewKeyEvent { keyEvent ->
                if (currentIsTrailerPlaying) {
                    if (currentShowTrailerControls) {
                        if (keyEvent.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) {
                            return@onPreviewKeyEvent false
                        }
                        when (keyEvent.nativeKeyEvent.keyCode) {
                            KeyEvent.KEYCODE_DPAD_CENTER,
                            KeyEvent.KEYCODE_ENTER,
                            KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                                isTrailerPaused = !isTrailerPaused
                                trailerSeekOverlayVisible = true
                                true
                            }
                            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                                isTrailerPaused = !isTrailerPaused
                                true
                            }
                            KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                                isTrailerPaused = true
                                true
                            }
                            KeyEvent.KEYCODE_MEDIA_PLAY -> {
                                isTrailerPaused = false
                                true
                            }
                            KeyEvent.KEYCODE_DPAD_UP -> {
                                trailerSeekOverlayVisible = true
                                true
                            }
                            KeyEvent.KEYCODE_DPAD_DOWN -> {
                                trailerSeekOverlayVisible = false
                                true
                            }
                            KeyEvent.KEYCODE_DPAD_LEFT -> {
                                val repeatCount = keyEvent.nativeKeyEvent.repeatCount
                                val delta = when {
                                    repeatCount >= 12 -> -12_000L
                                    repeatCount >= 6 -> -8_000L
                                    repeatCount >= 2 -> -5_000L
                                    else -> -3_000L
                                }
                                trailerSeekDeltaMs = delta
                                trailerSeekToken += 1
                                trailerSeekOverlayVisible = true
                                true
                            }
                            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                val repeatCount = keyEvent.nativeKeyEvent.repeatCount
                                val delta = when {
                                    repeatCount >= 12 -> 12_000L
                                    repeatCount >= 6 -> 8_000L
                                    repeatCount >= 2 -> 5_000L
                                    else -> 3_000L
                                }
                                trailerSeekDeltaMs = delta
                                trailerSeekToken += 1
                                trailerSeekOverlayVisible = true
                                true
                            }
                            else -> false
                        }
                    }
                    // During auto trailer preview, consume all keys except back/ESC so content doesn't scroll.
                    val keyCode = keyEvent.nativeKeyEvent.keyCode
                    return@onPreviewKeyEvent keyCode != KeyEvent.KEYCODE_BACK &&
                            keyCode != KeyEvent.KEYCODE_ESCAPE
                }
                if (keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                    val nativeEvent = keyEvent.nativeKeyEvent
                    val shouldDispatch =
                        nativeEvent.repeatCount == 0 &&
                            (nativeEvent.eventTime - lastUserInteractionDispatchMs) >=
                            USER_INTERACTION_DISPATCH_DEBOUNCE_MS
                    if (shouldDispatch) {
                        lastUserInteractionDispatchMs = nativeEvent.eventTime
                        viewModel.onEvent(MetaDetailsEvent.OnUserInteraction)
                    }
                }
                false
            }
    ) {
        when {
            uiState.isLoading -> {
                val loadingTrailerUrl = uiState.trailerUrl?.takeIf {
                    uiState.isTrailerPlaying || uiState.isBackgroundTrailerPlaying
                }
                if (rootBackgroundTrailerController != null) {
                    val loadingTrailerOwner = remember { "details_loading_${System.identityHashCode(Any())}" }
                    BackgroundTrailerRequestEffect(
                        controller = rootBackgroundTrailerController,
                        owner = loadingTrailerOwner,
                        request = loadingTrailerUrl?.let { url ->
                            BackgroundTrailerRequest(
                                videoUrl = url,
                                audioUrl = uiState.trailerAudioUrl,
                                isPaused = isTrailerPaused,
                                cropToFill = uiState.isBackgroundTrailerPlaying,
                                autoCropLetterbox = uiState.isBackgroundTrailerPlaying,
                                onEnded = { viewModel.onEvent(MetaDetailsEvent.OnTrailerEnded) }
                            )
                        }
                    )
                }
                var showLoadingSkeleton by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) {
                    delay(LOADING_SKELETON_DELAY_MS)
                    showLoadingSkeleton = true
                }
                val loadingTrailerRendering = loadingTrailerUrl != null &&
                    rootBackgroundTrailerController?.isRendering(loadingTrailerUrl) == true
                val loadingBackdropAlpha by animateFloatAsState(
                    targetValue = when {
                        loadingTrailerRendering -> 0f
                        entryEpisodeFocus != null || returnFocusEpisode != null -> 0.15f
                        else -> 1f
                    },
                    animationSpec = tween(durationMillis = 800),
                    label = "loadingBackdropFade"
                )
                if (playOnLoad && !playOnLoadReturnContentRevealed) {
                    PlaybackHandoffBackdrop(backdropUrl = heroBackdropUrl)
                } else {
                    if (!heroBackdropUrl.isNullOrBlank()) {
                        val localContext = LocalContext.current
                        val localDensity = LocalDensity.current
                        val configuration = LocalConfiguration.current
                        val loadingBackdropWidthPx = remember(configuration, localDensity) {
                            with(localDensity) { configuration.screenWidthDp.dp.roundToPx() }
                        }
                        val loadingBackdropHeightPx = remember(configuration, localDensity) {
                            with(localDensity) { configuration.screenHeightDp.dp.roundToPx() }
                        }
                        val loadingBackdropRequest = remember(localContext, heroBackdropUrl, loadingBackdropWidthPx, loadingBackdropHeightPx) {
                            ImageRequest.Builder(localContext)
                                .data(heroBackdropUrl)
                                .crossfade(false)
                                .size(width = loadingBackdropWidthPx, height = loadingBackdropHeightPx)
                                .build()
                        }
                        if (com.nuvio.tv.mobile.rememberIsMobileView()) {
                            com.nuvio.tv.mobile.MobileDetailPicture(loadingBackdropRequest, visible = { loadingBackdropAlpha })
                            com.nuvio.tv.mobile.MobileDetailShade()
                        } else AsyncImage(
                            model = loadingBackdropRequest,
                            contentDescription = null,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { alpha = loadingBackdropAlpha },
                            contentScale = ContentScale.Crop,
                            alignment = Alignment.TopEnd
                        )
                    } else if (loadingTrailerUrl != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { alpha = loadingBackdropAlpha }
                                .background(NuvioTheme.colors.Background)
                        )
                    }
                    if (showLoadingSkeleton && !(uiState.isTrailerPlaying && loadingTrailerRendering)) {
                        val skeletonAlpha = remember { Animatable(0f) }
                        LaunchedEffect(Unit) {
                            skeletonAlpha.animateTo(1f, tween(durationMillis = NuvioMotion.tokens.durations.overlay))
                        }
                        Box(
                            modifier = Modifier.graphicsLayer {
                                alpha = skeletonAlpha.value
                                compositingStrategy = CompositingStrategy.ModulateAlpha
                            }
                        ) {
                            MetaDetailsSkeleton(
                                backdropAware = !heroBackdropUrl.isNullOrBlank() || loadingTrailerUrl != null
                            )
                        }
                    }
                }
            }
            uiState.error != null -> {
                ErrorState(
                    message = uiState.error ?: stringResource(R.string.error_generic),
                    onRetry = { viewModel.onEvent(MetaDetailsEvent.OnRetry) },
                    focusRetry = true
                )
            }
            uiState.meta != null -> {
                val meta = uiState.meta!!
                val context = LocalContext.current
                val genresString = remember(meta.genres) {
                    meta.genres.takeIf { it.isNotEmpty() }
                        ?.joinToString(" • ") { localizedGenreLabel(context, it) }
                }
                val yearString = remember(meta.releaseInfo) {
                    formatDetailYearRange(meta.releaseInfo)
                }
                val playEpisode: (Video) -> Unit = playEpisode@{ video ->
                    if (!playbackAvailability.canStream(meta.apiType, video.id, meta.id, video)) {
                        Toast.makeText(context, R.string.playback_unavailable_message, Toast.LENGTH_SHORT).show()
                        return@playEpisode
                    }
                    onPlayClick(
                        video.id,
                        meta.apiType,
                        meta.id,
                        meta.name,
                        video.thumbnail ?: meta.poster,
                        meta.backdropUrl,
                        meta.logo,
                        video.season,
                        video.episode,
                        video.title,
                        null,
                        null,
                        video.runtime,
                        meta.resolveContentLanguage()
                    )
                }
                val playEpisodeManually: (Video) -> Unit = playEpisodeManually@{ video ->
                    if (!playbackAvailability.canStream(meta.apiType, video.id, meta.id, video)) {
                        Toast.makeText(context, R.string.playback_unavailable_message, Toast.LENGTH_SHORT).show()
                        return@playEpisodeManually
                    }
                    onPlayManuallyClick(
                        video.id,
                        meta.apiType,
                        meta.id,
                        meta.name,
                        video.thumbnail ?: meta.poster,
                        meta.backdropUrl,
                        meta.logo,
                        video.season,
                        video.episode,
                        video.title,
                        null,
                        null,
                        video.runtime,
                        meta.resolveContentLanguage()
                    )
                }
                val playTitle: (String) -> Unit = playTitle@{ videoId ->
                    val resolvedVideoId = if (playbackAvailability.canStream(meta.apiType, videoId, meta.id)) {
                        videoId
                    } else {
                        meta.imdbId?.takeIf { playbackAvailability.canStream(meta.apiType, it, meta.id) } ?: videoId
                    }
                    if (!playbackAvailability.canStream(meta.apiType, resolvedVideoId, meta.id)) {
                        Toast.makeText(context, R.string.playback_unavailable_message, Toast.LENGTH_SHORT).show()
                        return@playTitle
                    }
                    onPlayClick(
                        resolvedVideoId,
                        meta.apiType,
                        meta.id,
                        meta.name,
                        meta.poster,
                        meta.backdropUrl,
                        meta.logo,
                        null,
                        null,
                        null,
                        genresString,
                        yearString,
                        null,
                        meta.resolveContentLanguage()
                    )
                }
                val playTitleManually: (String) -> Unit = playTitleManually@{ videoId ->
                    val resolvedVideoId = if (playbackAvailability.canStream(meta.apiType, videoId, meta.id)) {
                        videoId
                    } else {
                        meta.imdbId?.takeIf { playbackAvailability.canStream(meta.apiType, it, meta.id) } ?: videoId
                    }
                    if (!playbackAvailability.canStream(meta.apiType, resolvedVideoId, meta.id)) {
                        Toast.makeText(context, R.string.playback_unavailable_message, Toast.LENGTH_SHORT).show()
                        return@playTitleManually
                    }
                    onPlayManuallyClick(
                        resolvedVideoId,
                        meta.apiType,
                        meta.id,
                        meta.name,
                        meta.poster,
                        meta.backdropUrl,
                        meta.logo,
                        null,
                        null,
                        null,
                        genresString,
                        yearString,
                        null,
                        meta.resolveContentLanguage()
                    )
                }
                val isSeries = remember(meta.type, meta.videos) {
                    meta.type == ContentType.SERIES || meta.videos.isNotEmpty()
                }
                val playOnLoadVideo = remember(meta, uiState.nextToWatch, uiState.episodesForSeason) {
                    resolveHeroPlaybackVideo(
                        meta = meta,
                        nextToWatch = uiState.nextToWatch,
                        episodesForSeason = uiState.episodesForSeason
                    )
                }

                LaunchedEffect(
                    playOnLoad,
                    playOnLoadManually,
                    playOnLoadConsumed.value,
                    isSeries,
                    uiState.nextToWatch,
                    playOnLoadVideo?.id,
                    playbackAvailability
                ) {
                    if (!playOnLoad || playOnLoadConsumed.value || (isSeries && uiState.nextToWatch == null)) {
                        return@LaunchedEffect
                    }
                    if (!playbackAvailability.isLoaded) return@LaunchedEffect
                    playOnLoadConsumed.value = true
                    if (!playbackAvailability.canStream(meta.apiType, playOnLoadVideo?.id ?: meta.id, meta.id, playOnLoadVideo)) {
                        playOnLoadReturnObserved.value = true
                        Toast.makeText(context, R.string.playback_unavailable_message, Toast.LENGTH_SHORT).show()
                        return@LaunchedEffect
                    }
                    playOnLoadHandoffDispatched.value = true
                    if (playOnLoadVideo != null) {
                        if (playOnLoadManually) {
                            playEpisodeManually(playOnLoadVideo)
                        } else {
                            playEpisode(playOnLoadVideo)
                        }
                    } else if (playOnLoadManually) {
                        playTitleManually(meta.id)
                    } else {
                        playTitle(meta.id)
                    }
                }

                if (suppressInitialPlayOnLoadContent) {
                    PlaybackHandoffBackdrop(backdropUrl = heroBackdropUrl ?: meta.backdropUrl)
                    return@Box
                }
                if (playOnLoad && !playOnLoadReturnContentRevealed) {
                    PlaybackHandoffBackdrop(backdropUrl = heroBackdropUrl ?: meta.backdropUrl)
                }
                val activeProfileId by viewModel.activeProfileId.collectAsState()
                MetaDetailsContent(
                    modifier = Modifier.graphicsLayer {
                        alpha = playOnLoadReturnContentAlpha
                    },
                    drawBackground = playOnLoad && !playOnLoadReturnContentRevealed,
                    activeProfileId = activeProfileId,
                    heroBackdropUrl = heroBackdropUrl,
                    meta = meta,
                    entryEpisodeFocus = entryEpisodeFocus,
                    openedWithId = viewModel.itemId,
                    detailReturnEpisodeFocusRequest = DetailReturnEpisodeFocusRequest(
                        season = returnFocusSeason,
                        episode = returnFocusEpisode,
                        allowSeasonAdvance = returnFocusAllowSeasonAdvance
                    ),
                    onDetailReturnEpisodeFocusConsumed = onReturnFocusConsumed,
                    lastFocusedEpisodeIdBySeason = viewModel.lastFocusedEpisodeIdBySeason,
                    wikipediaExtract = wikipediaExtract,
                    heroRestoreToken = heroRestoreToken,
                    seasons = uiState.seasons,
                    selectedSeason = uiState.selectedSeason,
                    episodesForSeason = uiState.episodesForSeason,
                    isInLibrary = uiState.isInLibrary,
                    librarySourceMode = uiState.librarySourceMode,
                    nextToWatch = uiState.nextToWatch,
                    episodeProgressMap = uiState.episodeProgressMap,
                    watchedEpisodes = uiState.watchedEpisodes,
                    rewatchEpisodes = uiState.rewatchEpisodes,
                    episodeWatchedPendingKeys = uiState.episodeWatchedPendingKeys,
                    blurUnwatchedEpisodes = uiState.blurUnwatchedEpisodes,
                    seasonPostersEnabled = uiState.seasonPostersEnabled,
                    episodeShuffle = uiState.episodeShuffle,
                    onEpisodeShuffleChange = viewModel::setEpisodeShuffle,
                    episodeOptionsOverlayStyle = uiState.episodeOptionsOverlayStyle,
                    showFullReleaseDate = uiState.showFullReleaseDate,
                    overallRatingsVisibility = uiState.overallRatingsVisibility,
                    detailImdbRatingsVisibility = uiState.detailImdbRatingsVisibility,
                    isMovieWatched = uiState.isMovieWatched,
                    isMovieWatchedPending = uiState.isMovieWatchedPending,
                    moreLikeThis = uiState.moreLikeThis,
                    moreLikeThisSource = uiState.moreLikeThisSource,
                    posterCardCornerRadiusDp = posterCardCornerRadiusDp,
                    collection = uiState.collection,
                    collectionName = uiState.collectionName,
                    relatedWatchedStatus = uiState.relatedWatchedStatus,
                    episodeImdbRatings = uiState.episodeImdbRatings,
                    isEpisodeRatingsLoading = uiState.isEpisodeRatingsLoading,
                    episodeRatingsError = uiState.episodeRatingsError,
                    mdbListRatings = uiState.mdbListRatings,
                    mdbListRatingOrder = uiState.mdbListRatingOrder,
                    isMdbListRatingsActive = uiState.isMdbListRatingsActive,
                    tmdbRating = uiState.tmdbRating,
                    comments = uiState.comments,
                    commentsCurrentPage = uiState.commentsCurrentPage,
                    commentsPageCount = uiState.commentsPageCount,
                    isCommentsLoading = uiState.isCommentsLoading,
                    isCommentsLoadingMore = uiState.isCommentsLoadingMore,
                    commentsError = uiState.commentsError,
                    shouldShowCommentsSection = uiState.shouldShowCommentsSection,
                    commentsMode = uiState.commentsMode,
                    commentsEpisodeTarget = uiState.commentsEpisodeTarget,
                    selectedComment = uiState.selectedComment,
                    onSeasonSelected = { viewModel.onEvent(MetaDetailsEvent.OnSeasonSelected(it)) },
                    onEntryEpisodeSeasonSelected = viewModel::selectEntryEpisodeSeason,
                    onEpisodeClick = playEpisode,
                    onEpisodeManualPlayClick = playEpisodeManually,
                    onPlayClick = playTitle,
                    onDownload = onDownload?.takeIf {
                        meta.apiType.equals("movie", ignoreCase = true) || isSeriesLikeType(meta.apiType)
                    }?.let { download -> { video -> download(meta, video) } },
                    onPlayManuallyClick = playTitleManually,
                    onNotflixDownload = onDownloadClick?.takeIf { canDownload }?.let { download ->
                        { video: Video? ->
                            val id = video?.id ?: meta.id
                            if (playbackAvailability.canStream(meta.apiType, id, meta.id, video)) {
                                download(id, meta.apiType, meta.id, meta.name, video?.thumbnail ?: meta.poster,
                                    meta.backdropUrl, meta.logo, video?.season, video?.episode, video?.title,
                                    genresString, yearString, video?.runtime, meta.resolveContentLanguage())
                            }
                        }
                    },
                    onEpisodeStartFromBeginningClick = onEpisodeStartFromBeginningClick@{ video ->
                        if (!playbackAvailability.canStream(meta.apiType, video.id, meta.id, video)) {
                            Toast.makeText(context, R.string.playback_unavailable_message, Toast.LENGTH_SHORT).show()
                            return@onEpisodeStartFromBeginningClick
                        }
                        onPlayStartFromBeginningClick(
                            video.id,
                            meta.apiType,
                            meta.id,
                            meta.name,
                            video.thumbnail ?: meta.poster,
                            meta.backdropUrl,
                            meta.logo,
                            video.season,
                            video.episode,
                            video.title,
                            null,
                            null,
                            video.runtime,
                            meta.resolveContentLanguage()
                        )
                    },
                    onPlayStartFromBeginningClick = onPlayStartFromBeginningClick@{ videoId ->
                        if (!playbackAvailability.canStream(meta.apiType, videoId, meta.id)) {
                            Toast.makeText(context, R.string.playback_unavailable_message, Toast.LENGTH_SHORT).show()
                            return@onPlayStartFromBeginningClick
                        }
                        onPlayStartFromBeginningClick(
                            videoId,
                            meta.apiType,
                            meta.id,
                            meta.name,
                            meta.poster,
                            meta.backdropUrl,
                            meta.logo,
                            null,
                            null,
                            null,
                            genresString,
                            yearString,
                            null,
                            meta.resolveContentLanguage()
                        )
                    },
                    showManualPlayOption = effectiveAutoplayEnabled,
                    onPlayButtonFocused = { viewModel.onEvent(MetaDetailsEvent.OnPlayButtonFocused) },
                    onToggleLibrary = { viewModel.onEvent(MetaDetailsEvent.OnToggleLibrary) },
                    onLibraryLongPress = { viewModel.onEvent(MetaDetailsEvent.OnLibraryLongPress) },
                    onToggleMovieWatched = { viewModel.onEvent(MetaDetailsEvent.OnToggleMovieWatched) },
                    onToggleEpisodeWatched = { video ->
                        viewModel.onEvent(MetaDetailsEvent.OnToggleEpisodeWatched(video))
                    },
                    onMarkEpisodeRewatched = { video ->
                        viewModel.onEvent(MetaDetailsEvent.OnMarkEpisodeRewatched(video))
                    },
                    onUnmarkEpisodeRewatched = { video ->
                        viewModel.onEvent(MetaDetailsEvent.OnUnmarkEpisodeRewatched(video))
                    },
                    onMarkSeasonWatched = { season ->
                        viewModel.onEvent(MetaDetailsEvent.OnMarkSeasonWatched(season))
                    },
                    onMarkSeasonUnwatched = { season ->
                        viewModel.onEvent(MetaDetailsEvent.OnMarkSeasonUnwatched(season))
                    },
                    onMarkPreviousEpisodesWatched = { video ->
                        viewModel.onEvent(MetaDetailsEvent.OnMarkPreviousEpisodesWatched(video))
                    },
                    onMarkPreviousSeasonsWatched = { season ->
                        viewModel.onEvent(MetaDetailsEvent.OnMarkPreviousSeasonsWatched(season))
                    },
                    isSeasonFullyWatched = { season ->
                        viewModel.isSeasonFullyWatched(season)
                    },
                    trailerUrl = uiState.trailerUrl,
                    trailerAudioUrl = uiState.trailerAudioUrl,
                    isTrailerPlaying = uiState.isTrailerPlaying,
                    isBackgroundTrailerPlaying = uiState.isBackgroundTrailerPlaying,
                    pauseBackgroundTrailerOnScroll = uiState.pauseBackgroundTrailerOnScroll,
                    isTrailerPaused = isTrailerPaused,
                    showTrailerControls = uiState.showTrailerControls,
                    hideLogoDuringTrailer = uiState.hideLogoDuringTrailer,
                    trailerButtonEnabled = uiState.trailerButtonEnabled,
                    isSharedTrailerOverlayVisible = uiState.isSharedTrailerOverlayVisible,
                    isSharedTrailerLoading = uiState.isSharedTrailerLoading,
                    sharedTrailerUrl = uiState.sharedTrailerUrl,
                    sharedTrailerAudioUrl = uiState.sharedTrailerAudioUrl,
                    sharedTrailerErrorMessage = uiState.sharedTrailerErrorMessage,
                    selectedSharedTrailer = uiState.selectedSharedTrailer,
                    trailerSeekToken = trailerSeekToken,
                    trailerSeekDeltaMs = trailerSeekDeltaMs,
                    onTrailerControlKey = { keyCode, action, repeatCount ->
                        if (!uiState.showTrailerControls || !uiState.isTrailerPlaying) {
                            false
                        } else if (action != KeyEvent.ACTION_DOWN) {
                            false
                        } else {
                            val seekStepMs = when {
                                repeatCount >= 12 -> 12_000L
                                repeatCount >= 6 -> 8_000L
                                repeatCount >= 2 -> 5_000L
                                else -> 3_000L
                            }
                            when (keyCode) {
                                KeyEvent.KEYCODE_DPAD_CENTER,
                                KeyEvent.KEYCODE_ENTER,
                                KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                                    isTrailerPaused = !isTrailerPaused
                                    trailerSeekOverlayVisible = true
                                    true
                                }
                                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                                    isTrailerPaused = !isTrailerPaused
                                    true
                                }
                                KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                                    isTrailerPaused = true
                                    true
                                }
                                KeyEvent.KEYCODE_MEDIA_PLAY -> {
                                    isTrailerPaused = false
                                    true
                                }
                                KeyEvent.KEYCODE_DPAD_UP -> {
                                    trailerSeekOverlayVisible = true
                                    true
                                }
                                KeyEvent.KEYCODE_DPAD_DOWN -> {
                                    trailerSeekOverlayVisible = false
                                    true
                                }
                                KeyEvent.KEYCODE_DPAD_LEFT -> {
                                    trailerSeekDeltaMs = -seekStepMs
                                    trailerSeekToken += 1
                                    trailerSeekOverlayVisible = true
                                    true
                                }
                                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                    trailerSeekDeltaMs = seekStepMs
                                    trailerSeekToken += 1
                                    trailerSeekOverlayVisible = true
                                    true
                                }
                                else -> false
                            }
                        }
                    },
                    onTrailerProgressChanged = onTrailerProgressChanged,
                    onTrailerEnded = {
                        restorePlayFocusAfterTrailerBackToken += 1
                        isTrailerPaused = false
                        viewModel.onEvent(MetaDetailsEvent.OnTrailerEnded)
                    },
                    onTrailerButtonClick = { viewModel.onEvent(MetaDetailsEvent.OnTrailerButtonClick) },
                    onPlaySeasonRecap = { prevSeason -> viewModel.onEvent(MetaDetailsEvent.OnPlaySeasonRecap(prevSeason)) },
                    onSharedTrailerSelected = { viewModel.onEvent(MetaDetailsEvent.OnSharedTrailerSelected(it)) },
                    onDismissSharedTrailer = { viewModel.onEvent(MetaDetailsEvent.OnDismissSharedTrailer) },
                    onRetrySharedTrailer = { viewModel.onEvent(MetaDetailsEvent.OnRetrySharedTrailer) },
                    onRetryComments = { viewModel.onEvent(MetaDetailsEvent.OnRetryComments) },
                    onLoadMoreComments = { viewModel.onEvent(MetaDetailsEvent.OnLoadMoreComments) },
                    onCommentsModeSelected = { viewModel.onEvent(MetaDetailsEvent.OnCommentsModeSelected(it)) },
                    onCommentsEpisodeSelected = { viewModel.onEvent(MetaDetailsEvent.OnCommentsEpisodeSelected(it)) },
                    onCommentClick = {
                        commentOverlayDirection = 0
                        viewModel.onEvent(MetaDetailsEvent.OnCommentSelected(it))
                    },
                    onShowPreviousComment = {
                        commentOverlayDirection = -1
                        viewModel.onEvent(MetaDetailsEvent.OnAdvanceCommentOverlay(direction = -1))
                    },
                    onShowNextComment = {
                        commentOverlayDirection = 1
                        viewModel.onEvent(MetaDetailsEvent.OnAdvanceCommentOverlay(direction = 1))
                    },
                    onDismissCommentOverlay = {
                        commentOverlayDirection = 0
                        viewModel.onEvent(MetaDetailsEvent.OnDismissCommentOverlay)
                    },
                    commentOverlayDirection = commentOverlayDirection,
                    restorePlayFocusAfterTrailerBackToken = restorePlayFocusAfterTrailerBackToken,
                    restoreSharedTrailerFocusToken = restoreSharedTrailerFocusToken,
                    onSharedTrailerFocusRestored = { restoreSharedTrailerFocusToken = 0 },
                    onNavigateToCastDetail = onNavigateToCastDetail,
                    onNavigateToTmdbEntityBrowse = onNavigateToTmdbEntityBrowse,
                    onNavigateToDetail = onNavigateToDetail,
                    onPosterLongPress = { item -> viewModel.posterOptions.show(item, null) },
                    onScrolledPastHero = { scrolledPastHero = it }
                )
            }
        }

        if (uiState.showListPicker) {
            val contentType = uiState.meta?.apiType?.lowercase().orEmpty()
            val providerTabs = uiState.libraryListTabs.filter { tab ->
                tab.supportsMembershipFor(contentType)
            }
            PosterListPickerDialog(
                title = uiState.meta?.name ?: stringResource(R.string.detail_lists_fallback),
                tabs = providerTabs,
                membership = uiState.pickerMembership,
                isPending = uiState.pickerPending,
                error = uiState.pickerError,
                onToggle = { key ->
                    viewModel.onEvent(MetaDetailsEvent.OnPickerMembershipToggled(key))
                },
                onSave = { viewModel.onEvent(MetaDetailsEvent.OnPickerSave) },
                onDismiss = { viewModel.onEvent(MetaDetailsEvent.OnPickerDismiss) },
                preferredSourceId = uiState.librarySourceMode.providerId?.storageId
            )
        }

        if (uiState.removalConfirmations.isNotEmpty()) {
            TrackingRemovalConfirmationDialog(
                itemTitle = uiState.meta?.name.orEmpty(),
                confirmations = uiState.removalConfirmations,
                isPending = uiState.pickerPending || uiState.defaultLibraryTogglePending,
                onConfirm = { viewModel.onEvent(MetaDetailsEvent.OnRemovalConfirmed) },
                onDismiss = { viewModel.onEvent(MetaDetailsEvent.OnRemovalCancelled) }
            )
        }

        val message = uiState.userMessage
        if (!message.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = NuvioTheme.spacing.xl)
                    .background(
                        color = if (uiState.userMessageIsError) {
                            NuvioTheme.colors.ErrorContainer
                        } else {
                            NuvioTheme.colors.BackgroundElevated
                        },
                        shape = skinShape(NuvioTheme.skin.parts.overlayCorner)
                    )
                    .padding(horizontal = 18.dp, vertical = 10.dp)
            ) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = NuvioTheme.colors.TextPrimary
                )
            }
        }

        if (uiState.isTrailerPlaying && uiState.showTrailerControls) {
            // This surface exists only to capture remote keys (back/play/pause/seek) while the
            // trailer is playing, so it has no visible label of its own to announce.
            val trailerControlsDescription = stringResource(R.string.cd_trailer_controls)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .focusRequester(trailerControllerFocusRequester)
                    .focusable()
                    .mobileTap(onClick = { restorePlayFocusAfterTrailerBackToken += 1; isTrailerPaused = false; viewModel.onEvent(MetaDetailsEvent.OnTrailerBackPress) }) // Tap closes the trailer in the mobile view
                    .semantics { contentDescription = trailerControlsDescription }
            )
        }

        // The hero trailer has no controls surface; in the mobile view a tap anywhere closes it.
        if (uiState.isTrailerPlaying && !uiState.showTrailerControls && com.nuvio.tv.mobile.rememberIsMobileView()) {
            val closeTrailer = { restorePlayFocusAfterTrailerBackToken += 1; isTrailerPaused = false; viewModel.onEvent(MetaDetailsEvent.OnTrailerBackPress) }
            Box(
                Modifier
                    .fillMaxSize()
                    .mobileTap(onClick = closeTrailer)
                    .spokenButton(stringResource(R.string.action_close), closeTrailer)
            )
        }

        if (!scrolledPastHero) com.nuvio.tv.mobile.MobileBackArrow(onBackPress, Modifier.align(Alignment.TopStart)) // Back arrow on the phone, over the picture only: further down it would cover text

        TrailerSeekOverlayHost(
            visible = uiState.isTrailerPlaying && uiState.showTrailerControls && trailerSeekOverlayVisible,
            overlayState = trailerSeekOverlayState,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }

    LaunchedEffect(trailerSeekOverlayVisible, uiState.isTrailerPlaying, uiState.showTrailerControls, trailerSeekToken) {
        if (trailerSeekOverlayVisible && uiState.isTrailerPlaying && uiState.showTrailerControls) {
            delay(3000)
            trailerSeekOverlayVisible = false
        }
    }

    LaunchedEffect(uiState.isTrailerPlaying, uiState.showTrailerControls) {
        if (!uiState.isTrailerPlaying || !uiState.showTrailerControls) {
            trailerSeekOverlayVisible = false
        }
    }

    val posterOptionsState by viewModel.posterOptions.state.collectAsStateWithLifecycle()
    com.nuvio.tv.ui.components.posteroptions.PosterOptionsHost(
        state = posterOptionsState,
        controller = viewModel.posterOptions,
        onNavigateToDetail = { id, type, addonBaseUrl ->
            onNavigateToDetail(id, type, addonBaseUrl.takeIf { it.isNotBlank() })
        }
    )
}
