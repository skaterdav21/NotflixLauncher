@file:OptIn(
    ExperimentalTvMaterial3Api::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class
)

package com.nuvio.tv.ui.screens.player

import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.ui.layout.layout
import com.nuvio.tv.data.local.StreamAutoPlayPriorityRule
import androidx.compose.foundation.layout.offset
import com.nuvio.tv.mobile.mobilePlayerTap

import com.nuvio.tv.ui.util.towardEnd
import com.nuvio.tv.ui.util.isRtlLayout
import com.nuvio.tv.ui.screens.detail.formatPlaybackTime
import com.nuvio.tv.ui.theme.NuvioMotion
import kotlinx.coroutines.delay

import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.appearance.LocalNotflixControlColors
import com.nuvio.tv.ui.appearance.NotflixVisualSpec

import android.util.Log
import android.view.KeyEvent
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxHeight
import com.nuvio.tv.mobile.MobilePlayerButtons
import com.nuvio.tv.youtube.NuTubeUprightPanelRoom
import com.nuvio.tv.youtube.NuTubeTouchHints
import com.nuvio.tv.youtube.nuTubeBackdrop
import com.nuvio.tv.youtube.nuTubeFullScreenDrag
import com.nuvio.tv.youtube.nuTubeTouch
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.tv.material3.Card
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.core.party.PartyMedia
import com.nuvio.tv.core.party.PartyNotice
import com.nuvio.tv.core.party.PartySync
import com.nuvio.tv.ui.screens.party.PartyPanel
import com.nuvio.tv.ui.screens.party.PartyStatusPill
import com.nuvio.tv.ui.screens.party.PartyWatchOverlay
import com.nuvio.tv.core.player.PlayerWindowBackdrop
import com.nuvio.tv.ui.util.contentTextDirection
import com.nuvio.tv.ui.util.keepLtr
import com.nuvio.tv.ui.util.localizeEpisodeTitle
import com.nuvio.tv.data.local.InternalPlayerEngine
import com.nuvio.tv.data.local.StreamAutoPlayMode
import com.nuvio.tv.domain.model.Subtitle
import com.nuvio.tv.domain.model.WatchProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.graphicsLayer
import com.nuvio.tv.core.player.cleanupDisplayListener
import com.nuvio.tv.core.player.clearOriginalDisplayMode
import com.nuvio.tv.core.player.restoreOriginalDisplayMode

internal const val PLAYER_CONTROLS_FADE_DURATION_MS = 200

private fun PlayerUiState.returnFocusSeasonEpisode(completed: Boolean): Pair<Int?, Int?> {
    val next = nextEpisode?.takeIf {
        it.mixName == null && it.hasAired && !(it.released.isNullOrBlank() && it.available == false)
    }
    return if (completed && next != null) {
        next.season to next.episode
    } else {
        currentSeason to currentEpisode
    }
}

internal fun playerBackTreatsSkipAsAutoPlay(
    streamAutoPlayMode: StreamAutoPlayMode,
    preferBingeGroupForNextEpisode: Boolean,
    priorityList: List<StreamAutoPlayPriorityRule> = emptyList()
): Boolean = (
    streamAutoPlayMode != StreamAutoPlayMode.MANUAL &&
        (streamAutoPlayMode != StreamAutoPlayMode.PRIORITY_LIST || priorityList.isNotEmpty())
    ) || preferBingeGroupForNextEpisode

internal fun playerBackOpensCurrentEpisodeStreams(
    episodeChangedInPlace: Boolean,
    autoPlayEnabled: Boolean
): Boolean = episodeChangedInPlace && !autoPlayEnabled

@Composable
fun PlayerScreen(
    viewModel: PlayerViewModel = hiltViewModel(),
    onBackPress: (currentVideoId: String?, currentSeason: Int?, currentEpisode: Int?, autoPlayEnabled: Boolean, playbackCompleted: Boolean) -> Unit,
    onPlaybackErrorBack: () -> Unit = { onBackPress(null, null, null, false, false) },
    onPlaybackEnded: ((nextVideoId: String?, nextSeason: Int?, nextEpisode: Int?, exitReason: PlayerExitReason?) -> Unit)? = null,
    /** Anything extra to draw over the player, such as the "up next" card. */
    extraOverlay: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit = {},
    /** Show the YouTube button in the controls. */
    showYouTubeButton: Boolean = false,
    /** The video is live, even when the player doesn't flag the stream as live. */
    youtubeLive: Boolean = false,
    /** Whether you're subscribed to this video's channel, and the Subscribe and Channel buttons' actions. */
    youtubeSubscribed: Boolean = false,
    onYouTubeSubscribe: (() -> Unit)? = null,
    youtubeLiked: Boolean = false,
    youtubeDisliked: Boolean = false,
    onYouTubeLike: (() -> Unit)? = null,
    onYouTubeDislike: (() -> Unit)? = null,
    onYouTubeComments: (() -> Unit)? = null,
    onYouTubeSavePlaylist: (() -> Unit)? = null,
    onYouTubeDownload: (() -> Unit)? = null,
    onYouTubeChannel: (() -> Unit)? = null,
    onYouTubeHideChannel: (() -> Unit)? = null,
    youtubeChannelHidden: Boolean = false,
    youtubeChannelImage: String? = null,
    /** The channel name, shown above the video title in the controls. */
    youtubeChannelName: String? = null,
    /** The channel's subscriber count, shown after the channel name. */
    youtubeSubscribers: String? = null,
    /** The video's view count, upload date and like/dislike counts. */
    youtubeViewCount: String? = null,
    youtubePublishedDate: String? = null,
    youtubeLikeCount: String? = null,
    youtubeDislikeCount: String? = null,
    /** The live chat button (null when the stream has no chat), and whether chat is showing. */
    onYouTubeChat: (() -> Unit)? = null,
    youtubeChatOn: Boolean = false,
    /** nuTube's repeat button, and what happens when the video ends. */
    onYouTubeLoop: (() -> Unit)? = null, onYouTubeCarryOn: ((com.nuvio.tv.youtube.NuTubeBackground.CarryOn) -> Unit)? = null,
    youtubeRepeat: com.nuvio.tv.youtube.NuTubeRepeat = com.nuvio.tv.youtube.NuTubeRepeat.NEXT,
    /** Previous and next videos of this session (null while a live stream is on). */
    onYouTubePrevious: (() -> Unit)? = null,
    onYouTubeNext: (() -> Unit)? = null,
    /** Phone: the page under an upright nuTube video (NuTubeUprightPage.kt). */
    youtubeUprightPage: @Composable () -> Unit = {},
    /** Sees every key first; returns true to keep the player from acting on it. */
    previewKeyHook: ((androidx.compose.ui.input.key.KeyEvent) -> Boolean)? = null,
    onPlayRecommendation: (PostPlayRecommendation, manualSelection: Boolean) -> Unit = { _, _ -> },
    onOpenRecommendationDetails: (PostPlayRecommendation) -> Unit = {},
    onOpenPartyMedia: (PartyMedia) -> Unit = {}
) {
    val uiState by viewModel.uiState.collectAsState()
    // Seek thumbnails (off unless turned on in Settings > Playback).
    PlayerSeekThumbsHook(viewModel)
    // nuTube: the whole player (video and controls) scrolls up when the YouTube page opens.
    val youtubeScroll by animateFloatAsState(
        targetValue = if (YouTubePageScrollUi.ENABLED) uiState.youTubeScrollFraction else 0f,
        animationSpec = tween(460),
        label = "youtube-scroll"
    )
    val notflixControls = com.nuvio.tv.ui.appearance.LocalNotflixPresentation.current.active
    val notflixActionsFocus = remember(uiState.currentVideoId) { NotflixPlayerFocus() }
    val playerBadges = rememberPlayerBadges(viewModel, uiState)
    val partyState by viewModel.party.state.collectAsState()
    val partyPlayback by viewModel.party.playback.collectAsState()
    val partyAvailable by viewModel.party.available.collectAsState()
    val partyCanUse by viewModel.party.canUse.collectAsState()
    val partyProfile by viewModel.party.profile.collectAsState()
    val partyCinemaMode by viewModel.party.cinemaMode.collectAsState()
    var partyNotice by remember { mutableStateOf<PartyNotice?>(null) }
    LaunchedEffect(Unit) {
        viewModel.party.notices.collectLatest { next ->
            partyNotice = next
            kotlinx.coroutines.delay(3000)
            partyNotice = null
        }
    }
    val postPlayRecommendationState by viewModel.postPlayRecommendationUiState.collectAsState()
    val pauseScreenExtras by viewModel.pauseScreenExtras.collectAsState()
    val effectiveAutoplayEnabled by viewModel.effectiveAutoplayEnabled.collectAsState(initial = false)
    val lifecycleOwner = LocalLifecycleOwner.current
    // A keyboard left open on the page before (Search) never stays over the video.
    com.nuvio.tv.livetv.ui.HideKeyboardOn(onOpen = true)
    val context = LocalContext.current
    val isRtl = isRtlLayout()
    val containerFocusRequester = remember { FocusRequester() }
    val playPauseFocusRequester = remember { FocusRequester() }
    val progressBarFocusRequester = remember { FocusRequester() }
    val youtubeActionsFocusRequester = remember { FocusRequester() }
    val episodesFocusRequester = remember { FocusRequester() }
    val chaptersFocusRequester = remember { FocusRequester() }
    val subtitleSyncFocusRequester = remember { FocusRequester() }
    val streamsFocusRequester = remember { FocusRequester() }
    val sourceStreamsFocusRequester = remember { FocusRequester() }
    val skipIntroFocusRequester = remember { FocusRequester() }
    val streamInfoFocusRequester = remember { FocusRequester() }
    val postPlayRecommendationFocusRequester = remember { FocusRequester() }
    val postPlayRecommendationPlayerWindowFocusRequester = remember { FocusRequester() }
    var skipButtonActuallyVisible by remember { mutableStateOf(false) }
    var restoreStreamInfoFocus by remember { mutableStateOf(false) }
    val controlFocus = remember { PlayerControlFocus() }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    var hideControlsAfterStreamInfo by remember { mutableStateOf(false) }
    val nextEpisodeFocusRequester = remember { FocusRequester() }
    var subtitleDelayFocusTarget by remember { mutableStateOf(SubtitleDelayFocusTarget.SLIDER) }
    val subtitleDelayResetFocusRequester = remember { FocusRequester() }
    val subtitleDelaySyncLineFocusRequester = remember { FocusRequester() }
    var subtitleTimingConsumeNextConfirmKeyUp by remember { mutableStateOf(false) }
    var reportCodeVisible by remember { mutableStateOf(false) }
    var exitDispatched by remember { mutableStateOf(false) }
    var externalHandoffInProgress by remember { mutableStateOf(false) }
    val autoPlayEnabledForBack = playerBackTreatsSkipAsAutoPlay(
        streamAutoPlayMode = uiState.streamAutoPlayMode,
        preferBingeGroupForNextEpisode = uiState.streamAutoPlayPreferBingeGroupForNextEpisode,
        priorityList = uiState.streamAutoPlayPriorityList
    )

    val offerDiscoverAsk = rememberDiscoverAskOffer(uiState, viewModel.discoverContentId)
    val exitPlayer: () -> Unit = exitPlayer@{
        if (exitDispatched) return@exitPlayer
        exitDispatched = true
        val timeline = viewModel.playbackTimeline.value
        viewModel.stopAndRelease()
        val completed = postPlayRecommendationState.isVisible || uiState.playbackEnded ||
            (!timeline.isLive &&
                timeline.duration > 0L &&
                (timeline.currentPosition.toFloat() / timeline.duration.toFloat()) >= WatchProgress.COMPLETED_THRESHOLD)
        offerDiscoverAsk(completed, false)
        val (focusSeason, focusEpisode) = uiState.returnFocusSeasonEpisode(completed)
        onBackPress(
            uiState.currentVideoId,
            focusSeason,
            focusEpisode,
            autoPlayEnabledForBack,
            completed
        )
    }
    val exitPlayerFromError: () -> Unit = exitPlayerFromError@{
        if (exitDispatched) return@exitPlayerFromError
        exitDispatched = true
        viewModel.stopAndRelease()
        onPlaybackErrorBack()
    }
    val dismissStreamInfoOverlay = {
        viewModel.onEvent(PlayerEvent.OnDismissStreamInfo)
    }
    val returnToPlayerFromPostPlay = {
        viewModel.returnToPlayerFromPostPlay()
    }

    val currentOnPlaybackEnded by rememberUpdatedState(onPlaybackEnded)
    val currentOnBackPress by rememberUpdatedState(onBackPress)
    val currentOnPlayRecommendation by rememberUpdatedState(onPlayRecommendation)
    val currentOnOpenRecommendationDetails by rememberUpdatedState(onOpenRecommendationDetails)
    val nextEpisodeForEndPrompt = uiState.nextEpisode?.takeIf {
        it.mixName == null && it.hasAired && !(it.released.isNullOrBlank() && it.available == false)
    }
    val shouldConfirmNextEpisodeOnEnd =
        uiState.playbackEnded &&
            uiState.error == null &&
            autoPlayEnabledForBack &&
            !uiState.streamAutoPlayNextEpisodeEnabled &&
            nextEpisodeForEndPrompt != null
    val returnToDetailsFromEndPrompt = {
        viewModel.stopAndRelease()
        offerDiscoverAsk(true, false)
        val (focusSeason, focusEpisode) = uiState.returnFocusSeasonEpisode(completed = true)
        currentOnBackPress(
            uiState.currentVideoId,
            focusSeason,
            focusEpisode,
            true,
            true
        )
    }
    val continueToNextEpisodeFromEndPrompt = {
        val next = nextEpisodeForEndPrompt
        if (next != null) {
            viewModel.stopAndRelease()
            val cb = currentOnPlaybackEnded
            if (cb != null) {
                cb(next.videoId, next.season, next.episode, null)
            } else {
                val (focusSeason, focusEpisode) = uiState.returnFocusSeasonEpisode(completed = true)
                currentOnBackPress(
                    uiState.currentVideoId,
                    focusSeason,
                    focusEpisode,
                    false,
                    true
                )
            }
        }
    }

    LaunchedEffect(uiState.playbackIssueReportStatus, uiState.playbackIssueReportId) {
        if (uiState.playbackIssueReportStatus == PlaybackIssueReportStatus.Sent &&
            !uiState.playbackIssueReportId.isNullOrBlank()
        ) {
            reportCodeVisible = true
            viewModel.scheduleHideControls()
            viewModel.onUserInteraction()
            delay(5000)
            reportCodeVisible = false
        } else if (uiState.playbackIssueReportStatus != PlaybackIssueReportStatus.Sent) {
            reportCodeVisible = false
        }
    }

    fun closeMoreFromBack() {
        // Android can dispatch its Back callback between the remote down and up.
        // The outstanding release still belongs to More, not the player underneath.
        controlFocus.reset(preserveMenuBack = true)
        // Both buttons are still attached. Move before the closing animation
        // so a rapid Right starts at Play and cannot reach the seek bar.
        // Notflix focuses its own action row, not Play.
        if (!notflixControls && runCatching { playPauseFocusRequester.requestFocus() }.getOrDefault(false)) {
            controlFocus.awaitingFocus = false
            controlFocus.keepToggle = true
        }
        viewModel.onEvent(PlayerEvent.OnDismissMoreDialog)
    }

    val handleBackPress = handleBackPress@{
        if (externalHandoffInProgress) return@handleBackPress
        if (postPlayRecommendationState.canReturnToPlayer && !uiState.playbackEnded) {
            returnToPlayerFromPostPlay()
            viewModel.hideControls()
        } else if (postPlayRecommendationState.isVisible || postPlayRecommendationState.isLoadingRecommendation) {
            exitPlayer()
        } else if (shouldConfirmNextEpisodeOnEnd) {
            returnToDetailsFromEndPrompt()
        } else if (uiState.error != null) {
            exitPlayerFromError()
        } else if (uiState.subtitleSyncPanel != null && uiState.showSubtitleOverlay) {
            viewModel.onEvent(PlayerEvent.OnDismissSubtitleSyncPanel)
        } else if (uiState.showAudioOverlay || uiState.showSubtitleOverlay || uiState.showYouTubePanel) {
            viewModel.onEvent(PlayerEvent.OnDismissTransientOverlay)
        } else if (uiState.showStreamInfoOverlay) {
            dismissStreamInfoOverlay()
            if (hideControlsAfterStreamInfo) {
                viewModel.hideControls()
            } else if (uiState.showControls) {
                restoreStreamInfoFocus = true
                viewModel.onEvent(PlayerEvent.OnShowMoreDialog)
            }
            hideControlsAfterStreamInfo = false
        } else if (uiState.showPauseOverlay) {
            viewModel.onEvent(PlayerEvent.OnDismissPauseOverlay)
        } else if (uiState.showMoreDialog) {
            closeMoreFromBack()
        } else if (NuTubeMoreActions.close()) {
            viewModel.scheduleHideControls()
        } else if (uiState.showSubtitleTimingDialog) {
            viewModel.onEvent(PlayerEvent.OnDismissSubtitleTimingDialog)
        } else if (uiState.showSubtitleDelayOverlay) {
            viewModel.onEvent(PlayerEvent.OnHideSubtitleDelayOverlay)
        } else if (uiState.showSubtitleStylePanel) {
            viewModel.onEvent(PlayerEvent.OnDismissSubtitleStylePanel)
        } else if (uiState.showPartyPanel) {
            viewModel.onEvent(PlayerEvent.OnDismissPartyPanel)
        } else if (uiState.showSourcesPanel) {
            if (uiState.currentStreamUrl.isNullOrBlank()) {
                exitPlayer()
            } else {
                viewModel.onEvent(PlayerEvent.OnDismissSourcesPanel)
            }
        } else if (uiState.showChaptersPanel) {
            viewModel.onEvent(PlayerEvent.OnDismissChaptersPanel)
        } else if (uiState.showEpisodesPanel) {
            if (uiState.showEpisodeStreams) {
                viewModel.onEvent(PlayerEvent.OnBackFromEpisodeStreams)
            } else {
                viewModel.onEvent(PlayerEvent.OnDismissEpisodesPanel)
            }
        } else if (uiState.postPlayMode is PostPlayMode.AutoPlay &&
            postPlayRecommendationState.recommendation == null
        ) {
            viewModel.onEvent(PlayerEvent.OnDismissNextEpisodeCard)
            if (skipButtonActuallyVisible) {
                runCatching { skipIntroFocusRequester.requestFocus() }
            } else {
                runCatching { containerFocusRequester.requestFocus() }
            }
        } else if (skipButtonActuallyVisible && !uiState.showControls) {
            viewModel.onEvent(PlayerEvent.OnDismissSkipIntro)
        } else if (uiState.postPlayMode is PostPlayMode.StillWatching) {
            viewModel.onEvent(PlayerEvent.OnDismissStillWatchingPrompt)
        } else if (viewModel.isYouTubePlayback() && com.nuvio.tv.youtube.NuTubeUpright.back()) { // Fork: a phone's nuTube video leaves full screen, then goes on in the small window
            viewModel.hideControls()
        } else if (uiState.showControls) {
            viewModel.hideControls()
        } else {
            exitPlayer()
        }
    }

    BackHandler {
        handleBackPress()
    }

    LaunchedEffect(
        uiState.playbackEnded,
        uiState.error,
        uiState.pendingExitReason,
        shouldConfirmNextEpisodeOnEnd,
        postPlayRecommendationState.blocksNaturalCompletion
    ) {
        val explicitReason = uiState.pendingExitReason
        val shouldDispatchNatural = uiState.playbackEnded &&
            uiState.error == null &&
            uiState.postPlayMode?.blocksNaturalCompletion() != true &&
            !postPlayRecommendationState.blocksNaturalCompletion &&
            !shouldConfirmNextEpisodeOnEnd &&
            explicitReason == null
        when {
            explicitReason == PlayerExitReason.StillWatchingPrompt || explicitReason == PlayerExitReason.DiscoverMixNext -> {
                viewModel.stopAndRelease()
                val cb = currentOnPlaybackEnded
                if (cb != null) {
                    cb(null, null, null, explicitReason)
                } else {
                    val (focusSeason, focusEpisode) = uiState.returnFocusSeasonEpisode(completed = true)
                    currentOnBackPress(
                        uiState.currentVideoId,
                        focusSeason,
                        focusEpisode,
                        autoPlayEnabledForBack,
                        true
                    )
                }
                viewModel.consumePendingExitReason()
            }
            shouldDispatchNatural -> {
                viewModel.stopAndRelease()
                val next = uiState.nextEpisode?.takeIf {
                    it.mixName == null && it.hasAired && !(it.released.isNullOrBlank() && it.available == false)
                }
                val cb = currentOnPlaybackEnded
                offerDiscoverAsk(true, cb != null && next != null)
                if (cb != null) {
                    cb(next?.videoId, next?.season, next?.episode, null)
                } else {
                    val (focusSeason, focusEpisode) = uiState.returnFocusSeasonEpisode(completed = true)
                    currentOnBackPress(
                        uiState.currentVideoId,
                        focusSeason,
                        focusEpisode,
                        autoPlayEnabledForBack,
                        true
                    )
                }
            }
        }
    }

    // Handle lifecycle events
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    // Going to the phone's home screen keeps playing in a picture-in-picture window
                    if (!com.nuvio.tv.mobile.MobileMode.pipReady && !com.nuvio.tv.mobile.PhoneFilmWindow.keeps(viewModel)) viewModel.pauseForLifecycle()
                }
                Lifecycle.Event.ON_STOP -> {
                    // This back stack entry also stops when the player is navigated away from or
                    // exited, where the normal release has to run; only act when the app itself
                    // left the foreground.
                    val hostActivity = context as? androidx.activity.ComponentActivity
                    if (
                        hostActivity != null &&
                        isAppBackgroundStop(
                            isFinishing = hostActivity.isFinishing,
                            isChangingConfigurations = hostActivity.isChangingConfigurations,
                            hostState = hostActivity.lifecycle.currentState
                        )
                    ) {
                        viewModel.stopScrobbleForBackground()
                        viewModel.releaseForBackground()
                    }
                }
                Lifecycle.Event.ON_RESUME -> {
                    // Re-create the MediaSession so media controls work in foreground.
                    // Don't auto-resume playback — let the user press play.
                    viewModel.resumeForLifecycle()
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Bump UI thread priority to THREAD_PRIORITY_DISPLAY (-4) while the player is active.
    // The Linux scheduler favors the thread under CPU pressure (background addon prefetch,
    // Trakt sync, image decode), reducing dropped frames at scene cuts and during decoder
    // spin-up. Restored on dispose so non-player screens stay at default priority.
    DisposableEffect(Unit) {
        val tid = android.os.Process.myTid()
        val previousPriority = runCatching { android.os.Process.getThreadPriority(tid) }.getOrDefault(0)
        runCatching {
            android.os.Process.setThreadPriority(tid, android.os.Process.THREAD_PRIORITY_DISPLAY)
        }
        onDispose {
            runCatching {
                android.os.Process.setThreadPriority(tid, previousPriority)
            }
        }
    }

    // Frame rate matching lifecycle.
    val activity = LocalContext.current as? android.app.Activity
    LaunchedEffect(activity) {
        viewModel.attachHostActivity(activity)
        viewModel.startInitialPlaybackIfNeeded()
    }
    DisposableEffect(activity) {
        onDispose {
            viewModel.attachHostActivity(null)
        }
    }
    // A phone plays in landscape, and goes back to however it was held when the player closes
    val phoneDevice = com.nuvio.tv.mobile.rememberIsPhoneDevice()
    // Full screen on a phone (no status or navigation bar), and a picture-in-picture window when the app is left
    // Upright (NuTubeUpright.kt, MobileFilmUpright.kt): the phone turns as it is held; sideways is full screen, upright
    // shows the video at the top. Films open sideways. nuTube with that switched off always plays in landscape.
    val uprightSetting = phoneDevice && remember { !viewModel.isYouTubePlayback() || com.nuvio.tv.youtube.NuTubeUpright.enabled(context) }
    com.nuvio.tv.mobile.MobileFullscreenLandscape(active = !uprightSetting); com.nuvio.tv.mobile.PhoneSideRelease(uprightSetting, { com.nuvio.tv.youtube.NuTubeUpright.sideways }) { com.nuvio.tv.youtube.NuTubeUpright.sideways = null }
    val uprightNow = uprightSetting &&
        androidx.compose.ui.platform.LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT
    remember { if (!com.nuvio.tv.mobile.MobileMode.hold) com.nuvio.tv.youtube.NuTubeUpright.sideways = true.takeUnless { viewModel.isYouTubePlayback() || viewModel.playbackTimeline.value.duration > 0L } } // Kept from one video to the next; back from the small window a film is as the phone is held
    com.nuvio.tv.mobile.MobileFullscreenFollowRotation(active = uprightSetting, fullScreen = !uprightNow, sideways = com.nuvio.tv.youtube.NuTubeUpright.sideways)
    val playerPanelOpen = uiState.showYouTubePanel || uiState.showAudioOverlay || uiState.showSubtitleOverlay || uiState.showSubtitleStylePanel ||
        uiState.showSubtitleDelayOverlay || uiState.showSubtitleTimingDialog || uiState.showChaptersPanel || uiState.showStreamInfoOverlay ||
        uiState.showEpisodesPanel || uiState.showSourcesPanel || uiState.showSpeedDialog || uiState.showZoomDialog || uiState.showDiscTitlesDialog
    val nuTubeTouch = com.nuvio.tv.youtube.rememberNuTubeTouch(viewModel) // Fork: hold for 2x, tap on to skip more, pinch (NuTubeTouch.kt)
    LaunchedEffect(uiState.showControls, playerPanelOpen) { if (uiState.showControls || playerPanelOpen) nuTubeTouch?.letGo() }
    val pipPlaying = phoneDevice && uiState.isPlaying
    val inPip = com.nuvio.tv.mobile.rememberMobilePictureInPicture(activity, pipPlaying)
    LaunchedEffect(inPip) { if (inPip && uiState.showControls) viewModel.onEvent(PlayerEvent.OnToggleControls) }
    LaunchedEffect(uiState.frameRateMatchingMode) {
        if (activity != null &&
            uiState.frameRateMatchingMode == com.nuvio.tv.data.local.FrameRateMatchingMode.OFF
        ) {
            com.nuvio.tv.core.player.FrameRateUtils.restoreOriginalDisplayMode(activity)
        }
    }
    // Restore original display mode when leaving the player
    val currentFrameRateMatchingMode by rememberUpdatedState(uiState.frameRateMatchingMode)
    DisposableEffect(activity) {
        onDispose {
            if (activity != null) {
                if (currentFrameRateMatchingMode == com.nuvio.tv.data.local.FrameRateMatchingMode.START_STOP) {
                    com.nuvio.tv.core.player.FrameRateUtils.restoreOriginalDisplayMode(activity)
                } else {
                    com.nuvio.tv.core.player.FrameRateUtils.cleanupDisplayListener()
                    com.nuvio.tv.core.player.FrameRateUtils.clearOriginalDisplayMode()
                }
            }
        }
    }

    // Request focus for key events when controls visibility or panel state changes
    LaunchedEffect(
        uiState.showControls,
        uiState.showEpisodesPanel,
        uiState.showSourcesPanel,
        uiState.showChaptersPanel,
        uiState.showPartyPanel,
        uiState.showSubtitleStylePanel,
        uiState.showSubtitleDelayOverlay,
        uiState.showSubtitleTimingDialog,
        uiState.showAudioOverlay,
        uiState.showSubtitleOverlay,
        uiState.showYouTubePanel,
        (uiState.showSpeedDialog || uiState.showDiscTitlesDialog),
        uiState.showSleepTimerDialog,
        if (notflixControls) uiState.showMoreDialog else false,
        if (notflixControls) uiState.showStreamInfoOverlay else false,
        uiState.showZoomDialog,
        shouldConfirmNextEpisodeOnEnd,
        postPlayRecommendationState.isVisible,
    ) {
        if (shouldConfirmNextEpisodeOnEnd || postPlayRecommendationState.isVisible) return@LaunchedEffect
        if (uiState.error != null) return@LaunchedEffect
        if (uiState.showPartyPanel) return@LaunchedEffect
        if (notflixControls && !uiState.showControls) notflixActionsFocus.reset()
        if (notflixControls && uiState.notflixActionPanelOpen()) return@LaunchedEffect
        if (!uiState.showControls) {
            controlFocus.reset()
            // When controls are hidden, let skip intro button take focus if visible
            val skipVisible = uiState.activeSkipInterval != null && !uiState.skipIntervalDismissed
            val nextEpisodeVisible = uiState.postPlayMode is PostPlayMode.AutoPlay
            if (!skipVisible && !nextEpisodeVisible) {
                try {
                    containerFocusRequester.requestFocus()
                } catch (e: Exception) {
                    // Focus requester may not be ready yet
                }
            }
            // If skip or next episode card is visible, their own LaunchedEffect will request focus
        }
    }

    // Keep native remote and Escape events routed while loading has no buttons.
    LaunchedEffect(Unit) {
        if (uiState.error == null && uiState.showLoadingOverlay && uiState.showControls) {
            runCatching { containerFocusRequester.requestFocus() }
        }
    }
    LaunchedEffect(uiState.showSubtitleDelayOverlay) {
        subtitleDelayFocusTarget = SubtitleDelayFocusTarget.SLIDER
    }
    LaunchedEffect(uiState.showSubtitleTimingDialog) {
        if (!uiState.showSubtitleTimingDialog) {
            subtitleTimingConsumeNextConfirmKeyUp = false
        }
    }

    val transparentLetterbox = uiState.transparentLetterbox &&
        uiState.internalPlayerEngine != InternalPlayerEngine.MVP_PLAYER
    DisposableEffect(transparentLetterbox) {
        if (!transparentLetterbox) {
            return@DisposableEffect onDispose {}
        }
        PlayerWindowBackdrop.acquireTransparent()
        onDispose { PlayerWindowBackdrop.releaseTransparent() }
    }

    // Controls and menus drawn over HDR video get the HDR brightness when the user enables it;
    // the video surface and its subtitles are never inside this layer.
    val playerControlsDim = Modifier.playerControlsBrightness(uiState.playerControlsBrightness)

    // Fork: a phone can play nuTube upright (NuTubeUpright.kt): the video at the top, its page under it.
    com.nuvio.tv.youtube.NuTubeUprightFrame(
        enabled = uprightSetting,
        upright = uprightNow,
        details = if (viewModel.isYouTubePlayback()) youtubeUprightPage else ({ com.nuvio.tv.mobile.MobileFilmPage(viewModel) }),
    ) {
    NotflixPlayerTypography {
    Box(
        modifier = Modifier
            .zIndex(if (uprightNow) 1f else 0f) // Fork: over the page under it while it shrinks to the small window
            .then(if (uprightNow && !playerPanelOpen) Modifier.fillMaxWidth().aspectRatio(16f / 9f) else Modifier.fillMaxSize()) // Fork: nuTube upright on a phone; an open panel gets the room under the video
            .then(if (transparentLetterbox) Modifier else Modifier.nuTubeBackdrop())
            .focusRequester(containerFocusRequester)
            .focusable(enabled = uiState.error == null)
            .then(if (nuTubeTouch != null) Modifier.nuTubeTouch(nuTubeTouch, enabled = !playerPanelOpen, sideways = !uprightNow) { viewModel.onEvent(PlayerEvent.OnToggleControls) } else Modifier)
            .then(if (nuTubeTouch != null) Modifier else Modifier.mobilePlayerTap(onTap = { viewModel.onEvent(PlayerEvent.OnToggleControls) }, onSkip = { fwd -> viewModel.onEvent(PlayerEvent.OnSeekBy(if (fwd) 10_000L else -10_000L)) })) // Tap shows or hides the controls, double-tap skips 10s on a phone
            .nuTubeFullScreenDrag( // Fork: drag up for full screen, down to leave it or for the small window
                enabled = uprightSetting && !playerPanelOpen, upright = uprightNow,
                canShrink = { if (viewModel.isYouTubePlayback()) onYouTubeCarryOn != null && viewModel.playbackTimeline.value.duration > 0 else com.nuvio.tv.mobile.PhoneFilmWindow.canShrink(viewModel) },
                onDrag = { nuTubeTouch?.slowDown() }, onReady = { if (viewModel.isYouTubePlayback()) com.nuvio.tv.youtube.NuTubeBackground.getReady(context, viewModel.youtubeVideoId()) },
                onSmall = { if (!viewModel.isYouTubePlayback()) com.nuvio.tv.mobile.PhoneFilmWindow.shrink(context, viewModel) else com.nuvio.tv.youtube.NuTubeHandoff.toWindow(context, activity, viewModel.youtubeVideoId(), uiState.isPlaying, onYouTubeCarryOn) }
            )
            .onPreviewKeyEvent { keyEvent ->
                if (previewKeyHook?.invoke(keyEvent) == true) return@onPreviewKeyEvent true // nuTube
                // Pause and More/Back update the controller before Compose can
                // attach the buttons. An outgoing seek bar must not see this press.
                if (controlFocus.ownsConfirm(keyEvent.nativeKeyEvent)) return@onPreviewKeyEvent true
                val arrow = keyEvent.nativeKeyEvent
                if (arrow.keyCode == KeyEvent.KEYCODE_DPAD_LEFT || arrow.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    if (arrow.action == KeyEvent.ACTION_UP && controlFocus.releaseArrow(arrow.keyCode)) {
                        return@onPreviewKeyEvent true
                    }
                    if (arrow.action == KeyEvent.ACTION_DOWN && controlFocus.awaitingFocus) {
                        val current = viewModel.uiState.value
                        if (current.controlsVisible(postPlayRecommendationState.isVisible) &&
                            !current.showMoreDialog && !current.showSubtitleTimingDialog && !shouldConfirmNextEpisodeOnEnd &&
                            !(skipButtonActuallyVisible && current.postPlayMode is PostPlayMode.AutoPlay)) {
                            controlFocus.queue(arrow.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT, arrow.keyCode)
                            return@onPreviewKeyEvent true
                        }
                    }
                }
                // Consume the confirm KEY_UP that opened the subtitle timing dialog before
                // the newly focused "Sync" button can treat it as a second click. Preview
                // is required: after open, focus moves into the dialog so onKeyEvent on
                // this container no longer receives the release.
                if (subtitleTimingConsumeNextConfirmKeyUp &&
                    keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_UP &&
                    (keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
                        keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_ENTER ||
                        keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER)
                ) {
                    subtitleTimingConsumeNextConfirmKeyUp = false
                    return@onPreviewKeyEvent true
                }

                val postPlayHandlesBack = postPlayRecommendationState.isVisible ||
                    postPlayRecommendationState.isLoadingRecommendation ||
                    postPlayRecommendationState.isTrailerPlaying
                // With the YouTube panel open, Back belongs to the panel: replies → comments → closed.
                if (uiState.showYouTubePanel &&
                    (keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_BACK ||
                        keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_ESCAPE)
                ) {
                    return@onPreviewKeyEvent false
                }
                if (keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_ESCAPE ||
                    (keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_BACK && !postPlayHandlesBack)
                ) {
                    return@onPreviewKeyEvent when (keyEvent.nativeKeyEvent.action) {
                        KeyEvent.ACTION_DOWN -> {
                            val current = viewModel.uiState.value
                            if (current.showMoreDialog && current.controlsVisible(postPlayRecommendationState.isVisible) &&
                                !current.showSubtitleTimingDialog && !shouldConfirmNextEpisodeOnEnd) {
                                controlFocus.beginMenuBack(keyEvent.nativeKeyEvent.keyCode)
                            }
                            true
                        }
                        KeyEvent.ACTION_UP -> {
                            if (controlFocus.finishMenuBack(keyEvent.nativeKeyEvent.keyCode)) {
                                if (viewModel.uiState.value.showMoreDialog) closeMoreFromBack()
                            } else {
                            handleBackPress()
                            }
                            true
                        }
                        else -> true
                    }
                }

                val keyCode = keyEvent.nativeKeyEvent.keyCode
                if (keyCode != KeyEvent.KEYCODE_CAPTIONS && keyCode != KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK) {
                    return@onPreviewKeyEvent false
                }

                if (keyEvent.nativeKeyEvent.action != KeyEvent.ACTION_UP) {
                    return@onPreviewKeyEvent true
                }

                if (keyCode == KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK) {
                    if (
                        !uiState.showSubtitleDelayOverlay &&
                        !uiState.showEpisodesPanel &&
                        !uiState.showSourcesPanel && !uiState.showChaptersPanel &&
                        !uiState.showPartyPanel &&
                        !uiState.showAudioOverlay &&
                        !uiState.showSubtitleOverlay &&
                        !uiState.showSubtitleStylePanel &&
                        !uiState.showSubtitleTimingDialog &&
                        !(uiState.showSpeedDialog || uiState.showDiscTitlesDialog)
                    ) {
                        viewModel.onEvent(PlayerEvent.OnShowAudioOverlay)
                    }
                    return@onPreviewKeyEvent true
                }

                if (uiState.showSubtitleDelayOverlay) {
                    viewModel.onEvent(PlayerEvent.OnHideSubtitleDelayOverlay)
                } else if (
                    !uiState.showEpisodesPanel &&
                    !uiState.showSourcesPanel && !uiState.showChaptersPanel &&
                    !uiState.showPartyPanel &&
                    !uiState.showAudioOverlay &&
                    !uiState.showSubtitleOverlay &&
                    !uiState.showSubtitleStylePanel &&
                    !uiState.showSubtitleTimingDialog &&
                    !(uiState.showSpeedDialog || uiState.showDiscTitlesDialog) && !uiState.showZoomDialog
                ) {
                    viewModel.onEvent(PlayerEvent.OnShowSubtitleOverlay)
                }
                true
            }
            .onKeyEvent { keyEvent ->
                // KEY_UP confirm for Sync Line is consumed in onPreviewKeyEvent so it still
                // runs after focus moves into the timing dialog.
                if (uiState.showSubtitleDelayOverlay) {
                    if (keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                        when (subtitleDelayFocusTarget) {
                            SubtitleDelayFocusTarget.SLIDER -> {
                                when (keyEvent.nativeKeyEvent.keyCode) {
                                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                                        viewModel.onEvent(PlayerEvent.OnAdjustSubtitleDelay(-SUBTITLE_DELAY_STEP_MS))
                                        return@onKeyEvent true
                                    }
                                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                        viewModel.onEvent(PlayerEvent.OnAdjustSubtitleDelay(SUBTITLE_DELAY_STEP_MS))
                                        return@onKeyEvent true
                                    }
                                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                                        subtitleDelayFocusTarget = SubtitleDelayFocusTarget.SYNC_LINE
                                        return@onKeyEvent true
                                    }
                                    KeyEvent.KEYCODE_DPAD_CENTER,
                                    KeyEvent.KEYCODE_ENTER,
                                    KeyEvent.KEYCODE_NUMPAD_ENTER,
                                    KeyEvent.KEYCODE_DPAD_UP -> {
                                        return@onKeyEvent true
                                    }
                                }
                            }
                            SubtitleDelayFocusTarget.RESET -> {
                                val towardSyncLine = if (isRtl) {
                                    KeyEvent.KEYCODE_DPAD_LEFT
                                } else {
                                    KeyEvent.KEYCODE_DPAD_RIGHT
                                }
                                val awayFromSyncLine = if (isRtl) {
                                    KeyEvent.KEYCODE_DPAD_RIGHT
                                } else {
                                    KeyEvent.KEYCODE_DPAD_LEFT
                                }
                                when (keyEvent.nativeKeyEvent.keyCode) {
                                    KeyEvent.KEYCODE_DPAD_CENTER,
                                    KeyEvent.KEYCODE_ENTER,
                                    KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                                        viewModel.onEvent(PlayerEvent.OnResetSubtitleDelay())
                                        subtitleDelayFocusTarget = SubtitleDelayFocusTarget.SLIDER
                                        return@onKeyEvent true
                                    }
                                    KeyEvent.KEYCODE_DPAD_UP -> {
                                        subtitleDelayFocusTarget = SubtitleDelayFocusTarget.SLIDER
                                        return@onKeyEvent true
                                    }
                                    towardSyncLine -> {
                                        subtitleDelayFocusTarget = SubtitleDelayFocusTarget.SYNC_LINE
                                        return@onKeyEvent true
                                    }
                                    KeyEvent.KEYCODE_DPAD_DOWN,
                                    awayFromSyncLine -> {
                                        return@onKeyEvent true
                                    }
                                }
                            }
                            SubtitleDelayFocusTarget.SYNC_LINE -> {
                                val towardReset = if (isRtl) {
                                    KeyEvent.KEYCODE_DPAD_RIGHT
                                } else {
                                    KeyEvent.KEYCODE_DPAD_LEFT
                                }
                                val awayFromReset = if (isRtl) {
                                    KeyEvent.KEYCODE_DPAD_LEFT
                                } else {
                                    KeyEvent.KEYCODE_DPAD_RIGHT
                                }
                                when (keyEvent.nativeKeyEvent.keyCode) {
                                    KeyEvent.KEYCODE_DPAD_CENTER,
                                    KeyEvent.KEYCODE_ENTER,
                                    KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                                        subtitleDelayFocusTarget = SubtitleDelayFocusTarget.SLIDER
                                        // KEY_DOWN open: swallow the trailing KEY_UP so the
                                        // dialog's Sync control does not treat it as a click.
                                        subtitleTimingConsumeNextConfirmKeyUp = true
                                        viewModel.onEvent(PlayerEvent.OnShowSubtitleTimingDialog)
                                        return@onKeyEvent true
                                    }
                                    KeyEvent.KEYCODE_DPAD_UP -> {
                                        subtitleDelayFocusTarget = SubtitleDelayFocusTarget.SLIDER
                                        return@onKeyEvent true
                                    }
                                    towardReset -> {
                                        subtitleDelayFocusTarget = SubtitleDelayFocusTarget.RESET
                                        return@onKeyEvent true
                                    }
                                    KeyEvent.KEYCODE_DPAD_DOWN,
                                    awayFromReset -> {
                                        return@onKeyEvent true
                                    }
                                }
                            }
                        }
                    }
                    if (keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_UP &&
                        (keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_LEFT ||
                            keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT)
                    ) {
                        return@onKeyEvent true
                    }
                    if (keyEvent.nativeKeyEvent.keyCode != KeyEvent.KEYCODE_BACK) {
                        // While open, consume all non-back keys to avoid accidental dismissal.
                        return@onKeyEvent true
                    }
                }

                // When a side panel or dialog is open, let it handle all keys
                val panelOrDialogOpen = uiState.showEpisodesPanel || uiState.showSourcesPanel || uiState.showPartyPanel ||
                        uiState.showChaptersPanel ||
                        uiState.showAudioOverlay || uiState.showSubtitleOverlay || uiState.showYouTubePanel ||
                        uiState.showSubtitleStylePanel || (uiState.showSpeedDialog || uiState.showDiscTitlesDialog) || uiState.showSleepTimerDialog || uiState.showZoomDialog ||
                        uiState.showSubtitleDelayOverlay || uiState.showSubtitleTimingDialog ||
                        uiState.showMoreDialog ||
                        shouldConfirmNextEpisodeOnEnd ||
                        uiState.postPlayMode is PostPlayMode.StillWatching ||
                        postPlayRecommendationState.isVisible ||
                        uiState.error != null
                if (viewModel.handleRemoteMediaKey(keyEvent.nativeKeyEvent, uiState.showPauseOverlay)) return@onKeyEvent true // Play/Pause stays with the video always, or Android hands it to Music (PlayerMediaKeys.kt).
                if (panelOrDialogOpen) return@onKeyEvent false

                if (keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_UP) {
                    when (keyEvent.nativeKeyEvent.keyCode) {
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER ->
                            if (nuTubeTouch?.okReleased { viewModel.onEvent(PlayerEvent.OnPlayPause) } == true) return@onKeyEvent true // Fork: nuTube pauses as OK is let go; held, it plays at 2x
                        KeyEvent.KEYCODE_DPAD_LEFT,
                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            if (!uiState.showControls && !viewModel.uiState.value.showControls) {
                                viewModel.onEvent(PlayerEvent.OnCommitPreviewSeek)
                                return@onKeyEvent true
                            }
                        }
                    }
                    return@onKeyEvent false
                }

                if (keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                    if (uiState.showPauseOverlay) {
                        when (keyEvent.nativeKeyEvent.keyCode) {
                            KeyEvent.KEYCODE_DPAD_CENTER,
                            KeyEvent.KEYCODE_ENTER,
                            KeyEvent.KEYCODE_NUMPAD_ENTER,
                            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                                // Resume directly from pause overlay in one click.
                                controlFocus.beginConfirm(keyEvent.nativeKeyEvent.keyCode)
                                viewModel.onEvent(PlayerEvent.OnSetPlaybackPaused(paused = false))
                            }
                            KeyEvent.KEYCODE_MEDIA_PLAY -> viewModel.setRemotePaused(false)
                            KeyEvent.KEYCODE_MEDIA_PAUSE -> viewModel.setRemotePaused(true)
                            KeyEvent.KEYCODE_MEDIA_STOP -> exitPlayer()
                            else -> {
                                viewModel.onEvent(PlayerEvent.OnDismissPauseOverlay)
                            }
                        }
                        return@onKeyEvent true
                    }
                    when (keyEvent.nativeKeyEvent.keyCode) {
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                            if (!uiState.showControls && nuTubeTouch?.okPressed(repeat = keyEvent.nativeKeyEvent.repeatCount > 0) == true) {
                                true
                            } else if (!uiState.showControls) {
                                controlFocus.beginConfirm(keyEvent.nativeKeyEvent.keyCode)
                                viewModel.onEvent(PlayerEvent.OnPlayPause)
                                true
                            } else {
                                // Let the focused button handle it
                                false
                            }
                        }
                        KeyEvent.KEYCODE_DPAD_LEFT,
                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            val overlayButtonsCoexist = skipButtonActuallyVisible &&
                                uiState.postPlayMode is PostPlayMode.AutoPlay
                            if (!uiState.showControls && !overlayButtonsCoexist) {
                                val isLeft =
                                    keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                                val deltaMs = PlayerScrubRates.deltaMsForKeyRepeat(
                                    repeatCount = keyEvent.nativeKeyEvent.repeatCount,
                                    forward = !isLeft
                                )
                                viewModel.onEvent(PlayerEvent.OnPreviewSeekBy(deltaMs))
                                true
                            } else {
                                // Let focus system handle navigation when controls are visible
                                // or both skip and next-episode buttons are on screen
                                false
                            }
                        }
                        KeyEvent.KEYCODE_DPAD_UP -> {
                                if (!uiState.showControls) {
                                    viewModel.onEvent(PlayerEvent.OnToggleControls)
                                } else {
                                    try {
                                        if (showYouTubeButton) youtubeActionsFocusRequester.requestFocus()
                                        else progressBarFocusRequester.requestFocus()
                                    } catch (_: Exception) {
                                        val skipVisible = skipButtonActuallyVisible
                                        if (skipVisible) {
                                            try {
                                                skipIntroFocusRequester.requestFocus()
                                            } catch (_: Exception) {
                                            }
                                        } else if (uiState.postPlayMode is PostPlayMode.AutoPlay) {
                                            try {
                                                nextEpisodeFocusRequester.requestFocus()
                                            } catch (_: Exception) {
                                            }
                                        } else {
                                            viewModel.hideControls()
                                        }
                                    }
                                }
                                true
                            }
                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                            if (!uiState.showControls) {
                                viewModel.onEvent(PlayerEvent.OnToggleControls)
                                true
                            } else {
                                // Let focus system handle navigation when controls are visible
                                false
                            }
                        }
                        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                            viewModel.onEvent(PlayerEvent.OnPlayPause)
                            true
                        }
                        KeyEvent.KEYCODE_MEDIA_PLAY -> {
                            viewModel.setRemotePaused(false)
                            true
                        }
                        KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                            viewModel.setRemotePaused(true)
                            true
                        }
                        KeyEvent.KEYCODE_MEDIA_STOP -> {
                            // The remote's Stop button stops playback.
                            exitPlayer()
                            true
                        }
                        KeyEvent.KEYCODE_MEDIA_NEXT,
                        KeyEvent.KEYCODE_CHANNEL_UP,
                        KeyEvent.KEYCODE_MEDIA_PREVIOUS,
                        KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                            if (uiState.chapters.isEmpty()) {
                                false
                            } else {
                                val forward = keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_MEDIA_NEXT ||
                                    keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_CHANNEL_UP
                                viewModel.onEvent(PlayerEvent.OnSkipChapter(forward))
                                true
                            }
                        }
                        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                            viewModel.onEvent(
                                PlayerEvent.OnSeekBy(
                                    PlayerScrubRates.deltaMsForKeyRepeat(
                                        repeatCount = keyEvent.nativeKeyEvent.repeatCount,
                                        forward = true
                                    )
                                )
                            )
                            true
                        }
                        KeyEvent.KEYCODE_MEDIA_REWIND -> {
                            viewModel.onEvent(
                                PlayerEvent.OnSeekBy(
                                    PlayerScrubRates.deltaMsForKeyRepeat(
                                        repeatCount = keyEvent.nativeKeyEvent.repeatCount,
                                        forward = false
                                    )
                                )
                            )
                            true
                        }
                        KeyEvent.KEYCODE_INFO -> {
                            if (uiState.showStreamInfoOverlay) {
                                viewModel.onEvent(PlayerEvent.OnDismissStreamInfo)
                                if (hideControlsAfterStreamInfo) {
                                    viewModel.hideControls()
                                } else if (uiState.showControls) {
                                    restoreStreamInfoFocus = true
                                    viewModel.onEvent(PlayerEvent.OnShowMoreDialog)
                                }
                                hideControlsAfterStreamInfo = false
                            } else {
                                hideControlsAfterStreamInfo = !uiState.showControls
                                viewModel.onEvent(PlayerEvent.OnShowStreamInfo)
                            }
                            true
                        }
                        else -> false
                    }
                } else false
            }
    ) {
        val postPlayRecommendationPlayerWidth by animateFloatAsState(
            targetValue = if (postPlayRecommendationState.isVisible) 0.32f else 1f,
            animationSpec = tween(durationMillis = POST_PLAY_RECOMMENDATION_TRANSITION_MS),
            label = "postPlayRecommendationPlayerWidth"
        )
        val postPlayRecommendationPlayerPadding by animateDpAsState(
            targetValue = if (postPlayRecommendationState.isVisible) NuvioTheme.spacing.xxl else 0.dp,
            animationSpec = tween(durationMillis = POST_PLAY_RECOMMENDATION_TRANSITION_MS),
            label = "postPlayRecommendationPlayerPadding"
        )
        val postPlayRecommendationPlayerCornerRadius by animateDpAsState(
            targetValue = if (postPlayRecommendationState.isVisible) 12.dp else 0.dp,
            animationSpec = tween(durationMillis = POST_PLAY_RECOMMENDATION_TRANSITION_MS),
            label = "postPlayRecommendationPlayerCornerRadius"
        )
        val postPlayRecommendationPlayerBorderAlpha by animateFloatAsState(
            targetValue = if (postPlayRecommendationState.isVisible) 0.2f else 0f,
            animationSpec = tween(durationMillis = POST_PLAY_RECOMMENDATION_TRANSITION_MS),
            label = "postPlayRecommendationPlayerBorderAlpha"
        )
        val playerSurfaceShape = RoundedCornerShape(postPlayRecommendationPlayerCornerRadius)
        val playerSurfaceIsFullscreen = !postPlayRecommendationState.isVisible &&
            postPlayRecommendationPlayerWidth >= 0.999f
        var subtitleControlsClearancePx by remember { mutableFloatStateOf(0f) }
        var progressBarSubtitleClearancePx by remember { mutableFloatStateOf(0f) }
        var controlsTitleRightPx by remember { mutableFloatStateOf(0f) }
        var subtitleTextMetrics by remember { mutableStateOf<SubtitleTextMetrics?>(null) }
        val skipClearancePx = remember { mutableFloatStateOf(0f) }
        var postPlayClearancePx by remember { mutableFloatStateOf(0f) }
        var seekClearancePx by remember { mutableFloatStateOf(0f) }
        val subtitleClearanceGapPx = with(LocalDensity.current) { SUBTITLE_CONTROLS_GAP.toPx() }
        val postPlayOverlayMode = uiState.postPlayMode.takeIf {
            uiState.error == null &&
                !postPlayRecommendationState.isVisible &&
                postPlayRecommendationState.recommendation == null &&
                !shouldConfirmNextEpisodeOnEnd &&
                !uiState.showLoadingOverlay &&
                !uiState.showPauseOverlay &&
                !uiState.showStreamInfoOverlay &&
                !uiState.showEpisodesPanel &&
                !uiState.showSourcesPanel && !uiState.showChaptersPanel &&
                !uiState.showPartyPanel &&
                !uiState.showAudioOverlay &&
                !uiState.showSubtitleOverlay &&
                !uiState.showSubtitleStylePanel &&
                !uiState.showSubtitleDelayOverlay &&
                !uiState.showSubtitleTimingDialog &&
                !(uiState.showSpeedDialog || uiState.showDiscTitlesDialog) && !uiState.showZoomDialog &&
                !uiState.showMoreDialog
        }
        val seekOverlayVisible = uiState.showSeekOverlay && !uiState.showControls && uiState.error == null &&
            !uiState.showLoadingOverlay && !uiState.showPauseOverlay &&
            !uiState.showSubtitleDelayOverlay && !uiState.showSubtitleTimingDialog &&
            !uiState.showMoreDialog &&
            !uiState.isLive
        val playerControlsVisible = uiState.controlsVisible(postPlayRecommendationState.isVisible)
        val latestPlayerControlsVisible by rememberUpdatedState(playerControlsVisible)
        LaunchedEffect(playerControlsVisible) {
            if (!playerControlsVisible) {
                subtitleControlsClearancePx = 0f
                progressBarSubtitleClearancePx = 0f
                controlsTitleRightPx = 0f
            }
        }
        val fallbackSubtitleLiftPx = with(LocalDensity.current) { SUBTITLE_CONTROLS_LIFT.toPx() }
        val playerSurfaceModifier = Modifier
            .align(Alignment.TopEnd)
            .padding(end = postPlayRecommendationPlayerPadding, top = postPlayRecommendationPlayerPadding)
            .fillMaxWidth(postPlayRecommendationPlayerWidth)
            // A phone is wider than 16:9: a 16:9 box as wide as its screen lost the picture's top and bottom.
            .then(if (phoneDevice && !uprightNow && postPlayRecommendationPlayerWidth >= 0.999f) Modifier.fillMaxHeight() else Modifier.aspectRatio(16f / 9f))
            .clip(playerSurfaceShape)
            .border(
                BorderStroke(1.dp, Color.White.copy(alpha = postPlayRecommendationPlayerBorderAlpha)),
                playerSurfaceShape
            )
            .then(
                if (transparentLetterbox && playerSurfaceIsFullscreen) Modifier
                else Modifier.background(Color.Black)
            )
            .zIndex(
                if (postPlayRecommendationState.isVisible || postPlayRecommendationPlayerWidth < 0.999f) {
                    2.2f
                } else {
                    0f
                }
            )

        if (!exitDispatched &&
            !postPlayRecommendationState.isTrailerPlaying &&
            (!postPlayRecommendationState.isVisible || !postPlayRecommendationState.hasAutoPlayedTrailer)
        ) {
            LaunchedEffect(postPlayRecommendationState.isVisible) {
                val playerView = viewModel.controller.exoPlayerView
                val vis = if (postPlayRecommendationState.isVisible) {
                    android.view.View.GONE
                } else {
                    android.view.View.VISIBLE
                }
                playerView?.subtitleView?.visibility = vis
            }

            Box(modifier = playerSurfaceModifier) {
                val renderedSubtitleStyle = uiState.effectiveSubtitleStyle
                val subtitleTrackKey = remember(
                    uiState.selectedSubtitleTrackIndex,
                    uiState.selectedAddonSubtitle
                ) {
                    listOf(uiState.selectedSubtitleTrackIndex, uiState.selectedAddonSubtitle)
                }
                var subtitleLiftPx by remember { mutableFloatStateOf(0f) }
                SubtitleLiftEffect(
                    viewModel = viewModel,
                    selectedSubtitleTrackIndex = uiState.selectedSubtitleTrackIndex,
                    selectedAddonSubtitle = uiState.selectedAddonSubtitle,
                    renderedSubtitleStyle = renderedSubtitleStyle,
                    subtitleTextMetrics = subtitleTextMetrics,
                    previewConfiguredSubtitlePosition = uiState.showSubtitleOverlay || uiState.showSubtitleStylePanel,
                    playerControlsVisible = playerControlsVisible,
                    isPlaying = uiState.isPlaying,
                    subtitleControlsClearancePx = subtitleControlsClearancePx,
                    progressBarSubtitleClearancePx = progressBarSubtitleClearancePx,
                    controlsTitleRightPx = controlsTitleRightPx,
                    fallbackSubtitleLiftPx = fallbackSubtitleLiftPx,
                    skipButtonActuallyVisible = skipButtonActuallyVisible,
                    skipClearancePx = skipClearancePx,
                    postPlayVisible = postPlayOverlayMode != null,
                    postPlayClearancePx = postPlayClearancePx,
                    seekOverlayVisible = seekOverlayVisible,
                    seekClearancePx = seekClearancePx,
                    onSubtitleLiftChanged = { subtitleLiftPx = it }
                )
                if (uiState.internalPlayerEngine == InternalPlayerEngine.MVP_PLAYER) {
                    MpvPlayerSurface(
                        viewModel = viewModel,
                        isPlaying = uiState.isPlaying,
                        isBuffering = uiState.isBuffering,
                        aspectMode = uiState.aspectMode,
                        videoZoom = uiState.videoZoom,
                        subtitleStyle = uiState.effectiveSubtitleStyle,
                        assSubtitleStyle = uiState.effectiveAssSubtitleStyle,
                        subtitleLiftPx = subtitleLiftPx,
                        subtitleTrackKey = subtitleTrackKey,
                        onSubtitleTextMetricsChanged = { subtitleTextMetrics = it },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    viewModel.exoPlayer?.let { player ->
                        ExoPlayerSurface(
                            player = player,
                            controller = viewModel.controller,
                            isPlaying = uiState.isPlaying,
                            isBuffering = uiState.isBuffering,
                            aspectMode = uiState.aspectMode,
                            videoZoom = uiState.videoZoom,
                            tunnelingEnabled = uiState.tunnelingEnabled,
                            tunneledSurfaceFill = uiState.tunneledSurfaceFill,
                            useLibass = uiState.useLibass,
                            libassRenderMode = uiState.libassRenderMode,
                            libassOverlayHidden = postPlayRecommendationState.isVisible,
                            letterboxMaskEnabled = !(transparentLetterbox && playerSurfaceIsFullscreen),
                            subtitleStyle = uiState.effectiveSubtitleStyle,
                            assSubtitleStyle = uiState.effectiveAssSubtitleStyle,
                            subtitleLiftPx = subtitleLiftPx,
                            onBindSubtitleView = viewModel::bindExoSubtitleView,
                            onSubtitleTextMetricsChanged = { subtitleTextMetrics = it },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                if (!postPlayRecommendationState.isVisible) {
                    val fallbackSubtitleTextSizePx = with(LocalDensity.current) {
                        (SUBTITLE_BASE_TEXT_SP * renderedSubtitleStyle.size / 100f).sp.toPx()
                    }
                    StyledSubtitleOverlayHost(
                        viewModel = viewModel,
                        style = renderedSubtitleStyle,
                        textSizePx = subtitleTextMetrics?.textSizePx ?: fallbackSubtitleTextSizePx,
                        liftPx = subtitleLiftPx,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                if (postPlayRecommendationState.canReturnToPlayer) {
                    PostPlayRecommendationPlayerWindow(
                        focusRequester = postPlayRecommendationPlayerWindowFocusRequester,
                        downFocusRequester = postPlayRecommendationFocusRequester,
                        onBack = handleBackPress,
                        onClick = {
                            returnToPlayerFromPostPlay()
                            if (!uiState.showControls) {
                                viewModel.onEvent(PlayerEvent.OnToggleControls)
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }

        if (!exitDispatched) {
            PostPlayRecommendationOverlay(
                state = postPlayRecommendationState,
                currentTitle = uiState.contentName ?: uiState.title,
                showManualPlayOption = effectiveAutoplayEnabled,
                playFocusRequester = postPlayRecommendationFocusRequester,
                playerWindowFocusRequester = postPlayRecommendationPlayerWindowFocusRequester,
                onBack = handleBackPress,
                onForceExit = { exitPlayer() },
                onStopTrailer = viewModel::onPostPlayTrailerEnded,
                onPlay = { recommendation ->
                    if (!exitDispatched) {
                        exitDispatched = true
                        viewModel.stopAndRelease()
                        currentOnPlayRecommendation(recommendation, false)
                    }
                },
                onPlayManually = { recommendation ->
                    if (!exitDispatched) {
                        exitDispatched = true
                        viewModel.stopAndRelease()
                        currentOnPlayRecommendation(recommendation, true)
                    }
                },
                onOpenDetails = { recommendation ->
                    if (!exitDispatched) {
                        exitDispatched = true
                        viewModel.stopAndRelease()
                        currentOnOpenRecommendationDetails(recommendation)
                    }
                },
                onPlayTrailer = viewModel::playPostPlayTrailer,
                onTrailerEnded = viewModel::onPostPlayTrailerEnded,
                onPreviousRecommendation = viewModel::showPreviousPostPlayRecommendation,
                onNextRecommendation = viewModel::showNextPostPlayRecommendation,
                mdbListRatingOrder = postPlayRecommendationState.mdbListRatingOrder,
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(1f)
            )
        }
        var showNuTubeQuality by remember { mutableStateOf(false) } // nuTube's quality menu
        if (showYouTubeButton) NuTubeQualityHost(viewModel.exoPlayer, showNuTubeQuality) { showNuTubeQuality = false }
        LoadingOverlay(
            visible = (uiState.showLoadingOverlay || uiState.showEpisodeAutoPlayLoadingOverlay) &&
                uiState.error == null && !postPlayRecommendationState.isVisible,
            backdropUrl = uiState.backdrop.takeUnless { viewModel.isYouTubePlayback() }, // nuTube: the spinner only
            logoUrl = uiState.logo.takeUnless { viewModel.isYouTubePlayback() },
            title = uiState.title.takeUnless { viewModel.isYouTubePlayback() },
            message = if (uiState.isEpisodeAutoPlaySearching) {
                stringResource(R.string.stream_finding_source).takeIf { uiState.showPlayerLoadingStatus }
            } else {
                uiState.loadingMessage.takeIf { uiState.showPlayerLoadingStatus || uiState.isTorrentStream }
            },
            progress = uiState.loadingProgress.takeUnless { uiState.isEpisodeAutoPlaySearching },
            modifier = Modifier
                .then(if (uprightNow) Modifier.fillMaxWidth().aspectRatio(16f / 9f) else Modifier.fillMaxSize()) // Fork: over an upright nuTube video, not the page or comments under it
                .zIndex(2f)
        )
        if (uiState.playbackIssueReportsEnabled &&
            uiState.showLoadingOverlay &&
            uiState.error == null &&
            uiState.loadingIssueReportVisible &&
            !postPlayRecommendationState.isVisible
        ) {
            LoadingIssueReportAction(
                elapsedMs = uiState.loadingIssueElapsedMs,
                reportStatus = uiState.playbackIssueReportStatus,
                reportId = uiState.playbackIssueReportId,
                reportError = uiState.playbackIssueReportError,
                onReport = { viewModel.onEvent(PlayerEvent.OnReportPlaybackIssue) },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 72.dp)
                    .zIndex(2.4f)
            )
        }

        PauseOverlay(
            visible = uiState.showPauseOverlay && !uprightNow && uiState.error == null &&
                !uiState.showLoadingOverlay && !postPlayRecommendationState.isVisible,
            onClose = { viewModel.onEvent(PlayerEvent.OnDismissPauseOverlay) },
            title = uiState.title,
            logo = uiState.logo,
            episodeTitle = uiState.currentEpisodeTitle,
            season = uiState.currentSeason,
            episode = uiState.currentEpisode,
            year = uiState.releaseYear,
            type = uiState.contentType,
            description = uiState.description,
            cast = uiState.castMembers,
            extras = pauseScreenExtras,
            timeline = viewModel.playbackTimeline,
            showClock = !uiState.isLive,
            modifier = Modifier
                .fillMaxSize()
                .zIndex(2.5f)
                .then(playerControlsDim)
        )

        StreamInfoOverlay(
            visible = uiState.showStreamInfoOverlay && uiState.error == null &&
                !uiState.showLoadingOverlay && !postPlayRecommendationState.isVisible,
            onClose = dismissStreamInfoOverlay,
            data = uiState.streamInfoData,
            hudEnabled = uiState.playerStatsHudEnabled,
            hudButtonShown = uiState.playerStatsHudButtonAvailable,
            onToggleHud = { viewModel.onEvent(PlayerEvent.OnTogglePlayerStatsHud) },
            modifier = Modifier
                .fillMaxSize()
                .zIndex(2.6f)
                .then(playerControlsDim)
        )
        if (nuTubeTouch != null && !inPip) NuTubeTouchHints(nuTubeTouch)
        if (uprightNow && !inPip) com.nuvio.tv.youtube.NuTubeUprightOver(uiState, viewModel, Modifier.align(Alignment.TopCenter).zIndex(2.8f))
        if (phoneDevice && uiState.showControls && !inPip) MobilePlayerButtons( // Back, and nuTube's full screen, on a phone
            onBack = { if (playerPanelOpen) handleBackPress() else if (!viewModel.isYouTubePlayback() || !com.nuvio.tv.youtube.NuTubeUpright.back()) exitPlayer() },
            upright = uprightNow,
            onFullScreen = if (!uprightSetting || playerPanelOpen || (playerControlsVisible && (uprightNow || viewModel.isYouTubePlayback()))) null else ({ com.nuvio.tv.youtube.NuTubeUpright.toggleFullScreen(uprightNow) })
        )

        if (uiState.playerStatsHudEnabled && uiState.playerStatsHudButtonAvailable && uiState.error == null) {
            PlayerDebugStatsOverlay(
                viewModel = viewModel,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = NuvioTheme.spacing.xl, top = NuvioTheme.spacing.xl)
                    .zIndex(2.75f)
                    .then(playerControlsDim)
            )
        }

        // Torrent stats overlay (top-right corner)
        TorrentOverlay(
            visible = uiState.isTorrentStream && uiState.showTorrentStats &&
                !uiState.hideTorrentStats && uiState.error == null && !postPlayRecommendationState.isVisible,
            downloadSpeed = uiState.torrentDownloadSpeed,
            uploadSpeed = uiState.torrentUploadSpeed,
            peers = uiState.torrentPeers,
            seeds = uiState.torrentSeeds,
            totalProgress = uiState.torrentTotalProgress,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = NuvioTheme.spacing.lg, end = NuvioTheme.spacing.lg)
                .zIndex(2.7f)
                .then(playerControlsDim)
        )

        // Buffering indicator — isolated in its own composable scope so that
        // isBuffering state changes only recompose this small subtree instead
        // of the entire PlayerScreen.
        PlayerBufferingIndicator(
            isBuffering = uiState.isBuffering && !postPlayRecommendationState.isVisible,
            showLoadingOverlay = uiState.showLoadingOverlay,
            isTorrentStream = uiState.isTorrentStream,
            torrentBufferingMessage = uiState.torrentBufferingMessage,
            torrentBufferingProgress = uiState.torrentBufferingProgress,
            modifier = playerControlsDim
        )

        // Dead-link card: the link that is playing stopped like a placeholder.
        DeadLinkOverlay(
            visible = uiState.deadLinkCardVisible && uiState.error == null,
            keepsStopping = uiState.deadLinkCardStops,
            onPlayNextBest = { viewModel.onEvent(PlayerEvent.OnDeadLinkPlayNextBest) },
            onKeepWatching = { viewModel.onEvent(PlayerEvent.OnDeadLinkKeepWatching) },
            modifier = Modifier.align(Alignment.BottomEnd)
                .padding(end = 26.dp, bottom = if (uiState.showControls) 122.dp else 30.dp)
                .zIndex(2.1f)
        )

        // Error state
        if (uiState.error != null) {
            ErrorOverlay(
                message = uiState.error!!,
                showPlayWithoutAudioAction = uiState.canPlayWithoutAudio,
                onPlayWithoutAudio = { viewModel.onEvent(PlayerEvent.OnPlayWithoutAudio) },
                showSwitchToMpvAction = uiState.showSwitchToMpvErrorAction &&
                    uiState.internalPlayerEngine != InternalPlayerEngine.MVP_PLAYER,
                onSwitchToMpv = { viewModel.onEvent(PlayerEvent.OnSwitchToMpvPlayer) },
                showReportAction = uiState.playbackIssueReportsEnabled,
                reportStatus = uiState.playbackIssueReportStatus,
                reportId = uiState.playbackIssueReportId,
                reportError = uiState.playbackIssueReportError,
                onReport = { viewModel.onEvent(PlayerEvent.OnReportPlaybackIssue) },
                onBack = exitPlayerFromError
            )
        }

        val endPromptEpisode = nextEpisodeForEndPrompt.takeIf { shouldConfirmNextEpisodeOnEnd }
        if (endPromptEpisode != null) {
            NextEpisodeEndPromptOverlay(
                nextEpisode = endPromptEpisode,
                onContinue = continueToNextEpisodeFromEndPrompt,
                onReturnToDetails = returnToDetailsFromEndPrompt,
                modifier = playerControlsDim
            )
        }

        val skipButtonBottomPaddingState = animateDpAsState(
            targetValue = if (uiState.showControls) com.nuvio.tv.mobile.mobileDp(122.dp, 200.dp) else 30.dp, // Clear the taller phone control bar
            animationSpec = tween(durationMillis = NuvioMotion.tokens.durations.fast),
            label = "skipButtonBottomPadding"
        )

        // Skip Intro button (bottom-left, lifted when controls are visible; Notflix: bottom-right)
        val notflixPostPlay = com.nuvio.tv.ui.appearance.LocalNotflixPresentation.current.active
        val skipIntroCanFocus = isSkipIntroCanFocus(
            subtitleOverlayVisible = uiState.showSubtitleOverlay,
        )
        SkipIntroButton(
            // Notflix never shows Skip and the next-episode notice together.
            interval = if (uiState.showPauseOverlay || uiState.showLoadingOverlay || postPlayRecommendationState.isVisible ||
                (notflixPostPlay && postPlayOverlayMode != null)) {
                null
            } else {
                uiState.activeSkipInterval
            },
            dismissed = uiState.skipIntervalDismissed,
            targetsPostCredits = uiState.activeSkipTargetsPostCredits,
            controlsVisible = uiState.showControls,
            // Autoplay next-episode card owns focus; subtitle menu must keep D-pad focus (#2874).
            suppressFocus = (uiState.postPlayMode is PostPlayMode.AutoPlay &&
                postPlayRecommendationState.recommendation == null) || !skipIntroCanFocus,
            canFocus = skipIntroCanFocus,
            onSkip = {
                if (uiState.showControls) {
                    runCatching { playPauseFocusRequester.requestFocus() }
                }
                viewModel.onEvent(PlayerEvent.OnSkipIntro)
            },
            onDismiss = { viewModel.onEvent(PlayerEvent.OnDismissSkipIntro) },
            onVisibilityChanged = { skipButtonActuallyVisible = it },
            onFocused = { viewModel.scheduleHideControls() },
            focusRequester = skipIntroFocusRequester,
            downFocusRequester = if (uiState.showControls) progressBarFocusRequester else null,
            upFocusRequester = if (uiState.showSubtitleDelayOverlay || uiState.showSubtitleTimingDialog) {
                if (subtitleDelayFocusTarget == SubtitleDelayFocusTarget.RESET) {
                    subtitleDelayResetFocusRequester
                } else {
                    subtitleDelaySyncLineFocusRequester
                }
            } else {
                null
            },
            rightFocusRequester = if (uiState.postPlayMode is PostPlayMode.AutoPlay) nextEpisodeFocusRequester else null,
            onHideControls = {
                if (uiState.showControls) viewModel.hideControls()
                else viewModel.onEvent(PlayerEvent.OnToggleControls)
            },
            modifier = Modifier
                .align(if (notflixPostPlay) Alignment.BottomEnd else Alignment.BottomStart)
                .padding(start = if (notflixPostPlay) 0.dp else NuvioTheme.spacing.xxl, end = if (notflixPostPlay) 48.dp else 0.dp)
                .offset { IntOffset(0, -skipButtonBottomPaddingState.value.roundToPx()) }
                .zIndex(2.1f)
                .then(playerControlsDim)
                .reportSubtitleClearance(subtitleClearanceGapPx) { skipClearancePx.floatValue = it }
        )
        PostPlayOverlay(
            mode = postPlayOverlayMode,
            controlsVisible = uiState.showControls,
            blurUnwatchedEpisodes = uiState.blurUnwatchedEpisodes,
            nextEpisodeFocusRequester = nextEpisodeFocusRequester,
            progressBarFocusRequester = if (uiState.showControls) progressBarFocusRequester else null,
            leftFocusRequester = if (skipButtonActuallyVisible) skipIntroFocusRequester else null,
            onPlayNext = { viewModel.onEvent(PlayerEvent.OnPlayNextEpisode) },
            onContinueStillWatching = { viewModel.onEvent(PlayerEvent.OnStillWatchingContinue) },
            onDismissStillWatching = { viewModel.onEvent(PlayerEvent.OnDismissStillWatchingPrompt) },
            // «Ver créditos»: the same official dismissal and focus hand-off as Back on the card.
            onWatchCredits = {
                viewModel.onEvent(PlayerEvent.OnDismissNextEpisodeCard)
                runCatching { containerFocusRequester.requestFocus() }
            },
            modifier = if (notflixPostPlay && postPlayOverlayMode is PostPlayMode.StillWatching) {
                Modifier.fillMaxSize().zIndex(2.1f)
            } else Modifier
                .align(Alignment.BottomEnd)
                .padding(end = if (notflixPostPlay) 48.dp else 26.dp, bottom = if (uiState.showControls) 122.dp else 30.dp)
                .zIndex(2.1f)
                .then(playerControlsDim)
                .reportSubtitleClearance(subtitleClearanceGapPx) { postPlayClearancePx = it },
        )

        // Parental guide overlay (shows when video first starts playing)
        ParentalGuideOverlay(
            warnings = uiState.parentalWarnings,
            isVisible = uiState.showParentalGuide,
            onAnimationComplete = {
                viewModel.onEvent(PlayerEvent.OnParentalGuideHide)
            },
            modifier = Modifier
                .align(Alignment.TopStart)
                .then(playerControlsDim)
        )

        DisplayModeOverlay(
            info = uiState.displayModeInfo,
            isVisible = uiState.showDisplayModeInfo,
            onAnimationComplete = {
                viewModel.onEvent(PlayerEvent.OnHideDisplayModeInfo)
            },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .zIndex(2.2f)
                .then(playerControlsDim)
        )

        val showClockOverlay = uiState.showControls && !uprightNow && !(phoneDevice && showYouTubeButton) && // Fork: no room in the upright nuTube video, nor beside a phone's buttons
            uiState.osdClockEnabled &&
            uiState.error == null &&
            !uiState.showLoadingOverlay &&
            !uiState.showPauseOverlay &&
            !uiState.showEpisodesPanel &&
            !uiState.showSourcesPanel && !uiState.showChaptersPanel &&
            !uiState.showPartyPanel &&
            !uiState.showAudioOverlay &&
            !uiState.showSubtitleOverlay &&
            !uiState.showSubtitleStylePanel &&
            !(uiState.showSpeedDialog || uiState.showDiscTitlesDialog) && !uiState.showZoomDialog &&
            !uiState.showMoreDialog && !uiState.showYouTubePanel && // Fork: the clock lay on its first card
            !uiState.showDisplayModeInfo &&
            !postPlayRecommendationState.isVisible

        AnimatedVisibility(
            visible = showClockOverlay,
            enter = fadeIn(animationSpec = tween(150)),
            exit = fadeOut(animationSpec = tween(150)),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = 28.dp, top = NuvioTheme.spacing.xl)
                .zIndex(2.15f)
                .then(playerControlsDim)
        ) {
            PlayerClockOverlayHost(
                viewModel = viewModel,
                playbackSpeed = uiState.playbackSpeed
            )
        }

        // Controls overlay
        AnimatedVisibility(
            visible = playerControlsVisible,
            enter = fadeIn(animationSpec = tween(PLAYER_CONTROLS_FADE_DURATION_MS)),
            exit = fadeOut(animationSpec = tween(PLAYER_CONTROLS_FADE_DURATION_MS)),
            modifier = playerControlsDim.graphicsLayer { translationY = -youtubeScroll * size.height }
        ) {
            // Inside AnimatedVisibility the buttons are attached. The visual fade
            // continues independently of D-pad readiness, including on panel return.
            val ready = playerControlsVisible && !uiState.showSubtitleTimingDialog && !shouldConfirmNextEpisodeOnEnd
            LaunchedEffect(ready, uiState.showMoreDialog) {
                if (!ready) return@LaunchedEffect
                val target = when {
                    uiState.showMoreDialog && restoreStreamInfoFocus -> streamInfoFocusRequester
                    // Notflix requests focus once its controls are actually mounted.
                    notflixControls -> {
                        controlFocus.stopWaiting()
                        return@LaunchedEffect
                    }
                    uiState.showMoreDialog && !controlFocus.awaitingFocus -> return@LaunchedEffect
                    controlFocus.consumeToggle() -> return@LaunchedEffect
                    else -> playPauseFocusRequester
                }
                restoreStreamInfoFocus = false
                val before = controlFocus.moves
                repeat(4) { attempt ->
                    if (controlFocus.moves != before) return@LaunchedEffect
                    if (runCatching { target.requestFocus() }.getOrDefault(false)) {
                        controlFocus.awaitingFocus = false
                        val pending = controlFocus.takeDirection()
                        if (pending != null && target === playPauseFocusRequester) {
                            val direction = if (pending) androidx.compose.ui.focus.FocusDirection.Right
                                else androidx.compose.ui.focus.FocusDirection.Left
                            val atPlay = controlFocus.moves
                            if (!focusManager.moveFocus(direction)) {
                                androidx.compose.runtime.withFrameNanos { }
                                if (atPlay == controlFocus.moves) focusManager.moveFocus(direction)
                            }
                        }
                        return@LaunchedEffect
                    }
                    if (attempt < 3) androidx.compose.runtime.withFrameNanos { }
                }
                controlFocus.stopWaiting()
            }
            val context = LocalContext.current
            PlayerControlsOverlay(
                uiState = uiState,
                playerBadges = playerBadges,
                viewModel = viewModel,
                subtitleReportingActive = playerControlsVisible,
                onSubtitleClearanceChanged = {
                    if (latestPlayerControlsVisible) subtitleControlsClearancePx = it
                },
                onSubtitleTitleBoundsChanged = { progressBarClearance, titleRight ->
                    if (latestPlayerControlsVisible) {
                        progressBarSubtitleClearancePx = progressBarClearance
                        controlsTitleRightPx = titleRight
                    }
                },
                playPauseFocusRequester = playPauseFocusRequester,
                progressBarFocusRequester = progressBarFocusRequester,
                youtubeActionsFocusRequester = youtubeActionsFocusRequester,
                streamInfoFocusRequester = streamInfoFocusRequester,
                reportCodeVisible = reportCodeVisible,
                progressBarUpFocusRequester = when {
                    skipButtonActuallyVisible -> skipIntroFocusRequester
                    uiState.postPlayMode is PostPlayMode.AutoPlay -> nextEpisodeFocusRequester
                    else -> null
                },
                onPlayPause = { viewModel.onEvent(PlayerEvent.OnPlayPause) },
                onPlayNextEpisode = { viewModel.onEvent(PlayerEvent.OnPlayNextEpisode) },
                onSeekForward = { viewModel.onEvent(PlayerEvent.OnSeekForward) },
                onSeekBackward = { viewModel.onEvent(PlayerEvent.OnSeekBackward) },
                onSeekTo = { viewModel.onEvent(PlayerEvent.OnSeekTo(it)) },
                onShowChaptersPanel = { viewModel.onEvent(PlayerEvent.OnShowChaptersPanel) },
                onShowEpisodesPanel = { viewModel.onEvent(PlayerEvent.OnShowEpisodesPanel) },
                onShowSourcesPanel = { viewModel.onEvent(PlayerEvent.OnShowSourcesPanel) },
                // No watch party for YouTube videos.
                onShowPartyPanel = if (partyAvailable && viewModel.canUseParty && !showYouTubeButton) {
                    { viewModel.onEvent(PlayerEvent.OnShowPartyPanel) }
                } else {
                    null
                },
                partyActive = partyState.party != null,
                onShowAudioDialog = { viewModel.onEvent(PlayerEvent.OnShowAudioOverlay) },
                onShowSubtitleDialog = { viewModel.onEvent(PlayerEvent.OnShowSubtitleOverlay) },
                onToggleSubtitles = { viewModel.onEvent(PlayerEvent.OnToggleSubtitles) },
                onShowSpeedDialog = { viewModel.onEvent(PlayerEvent.OnShowSpeedDialog) },
                onToggleAspectRatio = {
                    Log.d("PlayerScreen", "onToggleAspectRatio called - dispatching event")
                    viewModel.onEvent(PlayerEvent.OnToggleAspectRatio)
                },
                onShowZoomDialog = { viewModel.onEvent(PlayerEvent.OnShowZoomDialog) },
                onShowYouTubeDescription = { viewModel.onEvent(PlayerEvent.OnShowYouTubeDescription) },
                onShowYouTubeRecommendations = { viewModel.onEvent(PlayerEvent.OnShowYouTubeRecommendations) },
                showYouTubeButton = showYouTubeButton,
                youtubeLive = youtubeLive,
                youtubeSubscribed = youtubeSubscribed,
                onYouTubeSubscribe = onYouTubeSubscribe,
                youtubeLiked = youtubeLiked,
                youtubeDisliked = youtubeDisliked,
                onYouTubeLike = onYouTubeLike,
                onYouTubeDislike = onYouTubeDislike,
                onYouTubeComments = onYouTubeComments,
                onYouTubeSavePlaylist = onYouTubeSavePlaylist,
                onYouTubeDownload = onYouTubeDownload,
                onYouTubeChannel = onYouTubeChannel,
                onYouTubeHideChannel = onYouTubeHideChannel,
                youtubeChannelHidden = youtubeChannelHidden,
                youtubeChannelImage = youtubeChannelImage,
                youtubeChannelName = youtubeChannelName,
                youtubeSubscribers = youtubeSubscribers,
                youtubeViewCount = youtubeViewCount,
                youtubePublishedDate = youtubePublishedDate,
                youtubeLikeCount = youtubeLikeCount,
                youtubeDislikeCount = youtubeDislikeCount,
                onYouTubeChat = onYouTubeChat,
                youtubeChatOn = youtubeChatOn,
                onYouTubeLoop = onYouTubeLoop, onYouTubeCarryOn = onYouTubeCarryOn,
                youtubeRepeat = youtubeRepeat,
                onYouTubeQuality = if (showYouTubeButton && !youtubeLive) ({ showNuTubeQuality = true }) else null,
                onYouTubePrevious = onYouTubePrevious,
                onYouTubeNext = onYouTubeNext,
                onToggleNotflixSharpen = { viewModel.onEvent(PlayerEvent.OnToggleNotflixSharpen) },
                onToggleNightMode = { viewModel.onEvent(PlayerEvent.OnToggleNightMode) },
                onShowSleepTimerDialog = { viewModel.onEvent(PlayerEvent.OnShowSleepTimerDialog) },
                onSkipIntro = { viewModel.onEvent(PlayerEvent.OnSkipIntro) },
                actionFocus = notflixActionsFocus,
                onSwitchPlayerEngine = { viewModel.onEvent(PlayerEvent.OnSwitchInternalPlayerEngine) },
                onReportPlaybackIssue = { viewModel.onEvent(PlayerEvent.OnReportPlaybackIssue) },
                onToggleMoreActions = {
                    if (uiState.showMoreDialog) {
                        // Closing via the toggle leaves focus there. Back returns to Play.
                        controlFocus.keepToggle = true
                        viewModel.onEvent(PlayerEvent.OnDismissMoreDialog)
                    } else {
                        viewModel.onEvent(PlayerEvent.OnShowMoreDialog)
                    }
                },
                onOpenInExternalPlayer = {
                    if (!externalHandoffInProgress) {
                        externalHandoffInProgress = true
                        val timeline = viewModel.playbackTimeline.value
                        val completed = !timeline.isLive &&
                            timeline.duration > 0L &&
                            (timeline.currentPosition.toFloat() / timeline.duration.toFloat()) >= WatchProgress.COMPLETED_THRESHOLD
                        viewModel.launchInExternalPlayer(context, timeline.currentPosition) { launched ->
                            externalHandoffInProgress = false
                            if (launched && !exitDispatched) {
                                exitDispatched = true
                                val (focusSeason, focusEpisode) = uiState.returnFocusSeasonEpisode(completed)
                                currentOnBackPress(
                                    uiState.currentVideoId,
                                    focusSeason,
                                    focusEpisode,
                                    autoPlayEnabledForBack,
                                    completed
                                )
                            }
                        }
                    }
                }.takeUnless { uiState.isServerStream },
                onShowStreamInfo = {
                    restoreStreamInfoFocus = true
                    viewModel.onEvent(PlayerEvent.OnShowStreamInfo)
                },
                onResetHideTimer = {
                    controlFocus.awaitingFocus = false
                    controlFocus.moves++
                    viewModel.scheduleHideControls()
                    viewModel.onUserInteraction()
                },
                onHideControls = { viewModel.hideControls() },
                onBack = { exitPlayer() },
                skipButtonVisible = skipButtonActuallyVisible,
                onMarkCurrentLinkNotWorking = { viewModel.onEvent(PlayerEvent.OnCurrentLinkMarkedNotWorking) }
            )
        }

        // Aspect ratio indicator (floating pill)
        AnimatedVisibility(
            visible = uiState.showAspectRatioIndicator,
            enter = fadeIn(animationSpec = tween(200)),
            exit = fadeOut(animationSpec = tween(200)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 80.dp)
                .then(playerControlsDim)
        ) {
            AspectRatioIndicator(text = uiState.aspectRatioIndicatorText)
        }

        AnimatedVisibility(
            visible = uiState.showStreamSourceIndicator,
            enter = fadeIn(animationSpec = tween(NuvioMotion.tokens.durations.fast)),
            exit = fadeOut(animationSpec = tween(NuvioMotion.tokens.durations.fast)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 128.dp)
                .then(playerControlsDim)
        ) {
            StreamSourceIndicator(text = uiState.streamSourceIndicatorText)
        }

        partyState.party?.let { party ->
            val waitingNames = if (partyPlayback?.paused == true && partyPlayback?.waiting == true) {
                PartySync.waitingMemberIds(party, emptySet())
                    .filter { it != party.memberId }
                    .mapNotNull { id -> party.member(id)?.displayName }
            } else {
                emptyList()
            }
            val noticeText = partyNotice?.let { notice -> partyNoticeText(notice) }
            val partyPausedBehind = uiState.partyBehind && !uiState.isPlaying && !uiState.isBuffering
            PartyStatusPill(
                visible = (uiState.showControls || waitingNames.isNotEmpty() || !party.connected || noticeText != null || partyPausedBehind) &&
                    !uiState.showPartyPanel && uiState.error == null,
                members = party.members,
                message = when {
                    !party.connected -> stringResource(R.string.party_reconnecting)
                    waitingNames.isNotEmpty() -> stringResource(R.string.party_waiting_for, waitingNames.joinToString())
                    partyPlayback?.waiting == true -> stringResource(R.string.party_waiting)
                    noticeText != null -> noticeText
                    partyPausedBehind -> stringResource(R.string.party_paused_for_you)
                    uiState.partyBehind -> uiState.partyBehindMs?.let { stringResource(R.string.party_behind, formatPlaybackTime(it)) }
                    else -> null
                },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 28.dp)
                    .then(playerControlsDim)
            )
            if (uiState.error == null) PartyWatchOverlay(repository = viewModel.party)
        }

        AnimatedVisibility(
            visible = uiState.showPlayerEngineSwitchInfo && uiState.error == null,
            enter = fadeIn(animationSpec = tween(NuvioMotion.tokens.durations.fast)),
            exit = fadeOut(animationSpec = tween(NuvioMotion.tokens.durations.fast)),
            modifier = Modifier
                .align(Alignment.Center)
                .zIndex(2.35f)
                .then(playerControlsDim)
        ) {
            PlayerEngineSwitchIndicator(
                title = stringResource(R.string.player_engine_switching_title),
                message = uiState.playerEngineSwitchInfoText
            )
        }

        // Seek-only overlay (progress bar + time) when controls are hidden
        AnimatedVisibility(
            visible = uiState.showSubtitleDelayOverlay &&
                !uiState.showControls &&
                uiState.error == null &&
                !uiState.showLoadingOverlay &&
                !uiState.showPauseOverlay &&
                !uiState.showSubtitleStylePanel &&
                !uiState.showEpisodesPanel &&
                !uiState.showSourcesPanel && !uiState.showChaptersPanel &&
                !uiState.showPartyPanel &&
                !uiState.showAudioOverlay &&
                !uiState.showSubtitleOverlay &&
                !uiState.showSubtitleTimingDialog &&
                !(uiState.showSpeedDialog || uiState.showDiscTitlesDialog) && !uiState.showZoomDialog,
            enter = fadeIn(animationSpec = tween(120)),
            exit = fadeOut(animationSpec = tween(120)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 44.dp)
                .zIndex(2.3f)
                .then(playerControlsDim)
        ) {
            SubtitleDelayOverlay(
                subtitleDelayMs = uiState.subtitleDelayMs,
                isResetButtonFocused = subtitleDelayFocusTarget == SubtitleDelayFocusTarget.RESET,
                isSyncLineButtonFocused = subtitleDelayFocusTarget == SubtitleDelayFocusTarget.SYNC_LINE,
                isSliderFocused = subtitleDelayFocusTarget == SubtitleDelayFocusTarget.SLIDER,
                resetFocusRequester = subtitleDelayResetFocusRequester,
                syncLineFocusRequester = subtitleDelaySyncLineFocusRequester,
                onResetFocused = { subtitleDelayFocusTarget = SubtitleDelayFocusTarget.RESET },
                onSyncLineFocused = { subtitleDelayFocusTarget = SubtitleDelayFocusTarget.SYNC_LINE },
                onResetDelay = {
                    viewModel.onEvent(PlayerEvent.OnResetSubtitleDelay())
                    subtitleDelayFocusTarget = SubtitleDelayFocusTarget.SLIDER
                },
                onOpenSyncByLine = {
                    subtitleDelayFocusTarget = SubtitleDelayFocusTarget.SLIDER
                    // Card onClick already runs on confirm KEY_UP — no trailing release
                    // to swallow. KEY_DOWN open (SYNC_LINE branch above) sets the flag.
                    viewModel.onEvent(PlayerEvent.OnShowSubtitleTimingDialog)
                }
            )
        }

        AnimatedVisibility(
            visible = seekOverlayVisible,
            enter = fadeIn(animationSpec = tween(150)),
            exit = fadeOut(animationSpec = tween(150)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .reportSubtitleClearance(subtitleClearanceGapPx) { seekClearancePx = it }
                .then(playerControlsDim)
        ) {
            SeekOverlayHost(
                viewModel = viewModel,
                chapters = uiState.chapters,
                showChapterTitle = uiState.showChapterTitle
            )
        }

        // Chapters side panel (slides in from right, over a scrim)
        AnimatedVisibility(
            visible = uiState.showChaptersPanel && uiState.chapters.isNotEmpty() && uiState.error == null,
            enter = fadeIn(animationSpec = tween(120)),
            exit = fadeOut(animationSpec = tween(120))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
            )
        }
        AnimatedVisibility(
            visible = uiState.showChaptersPanel && uiState.chapters.isNotEmpty() && uiState.error == null,
            enter = slideInHorizontally(animationSpec = tween(220), initialOffsetX = { it.towardEnd(isRtl) }),
            exit = slideOutHorizontally(animationSpec = tween(220), targetOffsetX = { it.towardEnd(isRtl) }),
            modifier = playerControlsDim
        ) {
            val chaptersTimeline by viewModel.playbackTimeline.collectAsState()
            Box(modifier = Modifier.fillMaxSize()) {
                ChaptersSidePanel(
                    chapters = uiState.chapters,
                    positionMs = chaptersTimeline.currentPosition,
                    durationMs = chaptersTimeline.duration,
                    focusRequester = chaptersFocusRequester,
                    onChapterSelected = { viewModel.onEvent(PlayerEvent.OnSelectChapter(it)) },
                    onClose = { viewModel.onEvent(PlayerEvent.OnDismissChaptersPanel) },
                    modifier = Modifier.align(Alignment.CenterEnd)
                )
            }
        }

        // Episodes/streams side panel (slides in from right)
        AnimatedVisibility(
            visible = uiState.showEpisodesPanel && uiState.error == null &&
                !uiState.showEpisodeAutoPlayLoadingOverlay,
            enter = fadeIn(animationSpec = tween(120)),
            exit = fadeOut(animationSpec = tween(120))
        ) {
            // Scrim (fades in/out, no slide)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
            )
        }

        // Panel itself (slides in from right)
        AnimatedVisibility(
            visible = uiState.showEpisodesPanel && uiState.error == null &&
                !uiState.showEpisodeAutoPlayLoadingOverlay,
            enter = slideInHorizontally(
                animationSpec = tween(220),
                initialOffsetX = { it.towardEnd(isRtl) }
            ),
            exit = slideOutHorizontally(
                animationSpec = tween(220),
                targetOffsetX = { it.towardEnd(isRtl) }
            ),
            modifier = playerControlsDim
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                EpisodesSidePanel(
                    uiState = uiState,
                    episodesFocusRequester = episodesFocusRequester,
                    streamsFocusRequester = streamsFocusRequester,
                    onClose = { viewModel.onEvent(PlayerEvent.OnDismissEpisodesPanel) },
                    onBackToEpisodes = { viewModel.onEvent(PlayerEvent.OnBackFromEpisodeStreams) },
                    onReloadEpisodeStreams = { viewModel.onEvent(PlayerEvent.OnReloadEpisodeStreams) },
                    onSeasonSelected = { viewModel.onEvent(PlayerEvent.OnEpisodeSeasonSelected(it)) },
                    onAddonFilterSelected = { viewModel.onEvent(PlayerEvent.OnEpisodeAddonFilterSelected(it)) },
                    onEpisodeSelected = { viewModel.onEvent(PlayerEvent.OnEpisodeSelected(it)) },
                    onEpisodeManualPlay = {
                        viewModel.onEvent(PlayerEvent.OnEpisodeSelected(it, manualSelection = true))
                    },
                    onStreamSelected = { viewModel.onEvent(PlayerEvent.OnEpisodeStreamSelected(it)) },
                    modifier = Modifier.align(Alignment.CenterEnd)
                )
            }
        }

        // Sources panel scrim
        AnimatedVisibility(
            visible = uiState.showSourcesPanel && uiState.error == null,
            enter = fadeIn(animationSpec = tween(120)),
            exit = fadeOut(animationSpec = tween(120))
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
            )
        }

        // Sources panel (slides in from right)
        AnimatedVisibility(
            visible = uiState.showSourcesPanel && uiState.error == null,
            enter = slideInHorizontally(
                animationSpec = tween(220),
                initialOffsetX = { it.towardEnd(isRtl) }
            ),
            exit = slideOutHorizontally(
                animationSpec = tween(220),
                targetOffsetX = { it.towardEnd(isRtl) }
            ),
            modifier = playerControlsDim
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                StreamSourcesSidePanel(
                    uiState = uiState,
                    currentFilename = viewModel.playerStreamFilename(),
                    streamsFocusRequester = sourceStreamsFocusRequester,
                    onClose = {
                        if (uiState.currentStreamUrl.isNullOrBlank()) {
                            exitPlayer()
                        } else {
                            viewModel.onEvent(PlayerEvent.OnDismissSourcesPanel)
                        }
                    },
                    onReload = { viewModel.onEvent(PlayerEvent.OnReloadSourceStreams) },
                    onAddonFilterSelected = { viewModel.onEvent(PlayerEvent.OnSourceAddonFilterSelected(it)) },
                    onStreamSelected = { viewModel.onEvent(PlayerEvent.OnSourceStreamSelected(it)) },
                    onExpandStreams = { viewModel.controller.expandSourceFilteredStreamsIfNeeded() },
                    modifier = Modifier.align(Alignment.CenterEnd)
                )
            }
        }

        AnimatedVisibility(
            visible = uiState.showPartyPanel && uiState.error == null,
            enter = fadeIn(animationSpec = tween(120)),
            exit = fadeOut(animationSpec = tween(120))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
            )
        }

        AnimatedVisibility(
            visible = uiState.showPartyPanel && uiState.error == null,
            enter = slideInHorizontally(
                animationSpec = tween(220),
                initialOffsetX = { it.towardEnd(isRtl) }
            ),
            exit = slideOutHorizontally(
                animationSpec = tween(220),
                targetOffsetX = { it.towardEnd(isRtl) }
            ),
            modifier = playerControlsDim
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                PartyPanel(
                    state = partyState,
                    profile = partyProfile,
                    playerMedia = viewModel.partyMedia,
                    isSupported = partyAvailable,
                    canStart = partyCanUse,
                    canShareStream = viewModel.currentPartyStream() != null,
                    onStart = { viewModel.startParty() },
                    onSwitchParty = { viewModel.switchParty() },
                    onWatchWithParty = {
                        partyState.party?.media?.let { media ->
                            viewModel.onEvent(PlayerEvent.OnDismissPartyPanel)
                            viewModel.stopAndRelease()
                            onOpenPartyMedia(media)
                        }
                    },
                    onLeave = {
                        viewModel.onEvent(PlayerEvent.OnDismissPartyPanel)
                        viewModel.party.leave()
                    },
                    onEnd = {
                        viewModel.onEvent(PlayerEvent.OnDismissPartyPanel)
                        viewModel.party.end()
                    },
                    onRemove = { member -> viewModel.party.removeMember(member.id) },
                    onHostOnlyChange = { enabled -> viewModel.party.setHostOnly(enabled) },
                    onSharingChange = { enabled -> viewModel.party.setSharing(enabled) },
                    cinemaMode = partyCinemaMode,
                    onCinemaModeChange = { enabled -> viewModel.party.setCinemaMode(enabled) },
                    behindMs = if (uiState.partyBehind) uiState.partyBehindMs ?: 0L else null,
                    onCatchUp = {
                        viewModel.catchUpParty()
                        viewModel.onEvent(PlayerEvent.OnDismissPartyPanel)
                    },
                    onClose = { viewModel.onEvent(PlayerEvent.OnDismissPartyPanel) },
                    modifier = Modifier.align(Alignment.CenterEnd)
                )
            }
        }

        // Subtitle style panel scrim
        AnimatedVisibility(
            visible = uiState.showSubtitleStylePanel && uiState.error == null,
            enter = fadeIn(animationSpec = tween(120)),
            exit = fadeOut(animationSpec = tween(120))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.35f))
            )
        }

        // Subtitle style panel
        AnimatedVisibility(
            visible = uiState.showSubtitleStylePanel && uiState.error == null,
            enter = slideInVertically(
                animationSpec = tween(220),
                initialOffsetY = { -it }
            ),
            exit = slideOutVertically(
                animationSpec = tween(220),
                targetOffsetY = { -it }
            ),
            modifier = playerControlsDim
        ) {
            Box(
                modifier = Modifier.fillMaxSize()
            ) {
                val isUsingMpv = uiState.internalPlayerEngine == InternalPlayerEngine.MVP_PLAYER
                val supportsAssStyleCustomization = uiState.isAssSubtitleSelected && isUsingMpv
                val isAssStyleRestricted = uiState.isAssSubtitleStyleActive &&
                    !(supportsAssStyleCustomization && uiState.editableSubtitleStyle.customizeAss)

                SubtitleStyleSidePanel(
                    subtitleStyle = uiState.editableSubtitleStyle,
                    isEditingHdrStyle = uiState.isEditingHdrSubtitleStyle,
                    onEvent = { event ->
                        val allowed = !isAssStyleRestricted ||
                            event is PlayerEvent.OnSetSubtitleSize ||
                            (supportsAssStyleCustomization && event is PlayerEvent.OnSetSubtitleCustomizeAss)
                        if (allowed) viewModel.onEvent(event)
                    },
                    isStyleDisabledByLibass = isAssStyleRestricted,
                    supportsAssStyleCustomization = supportsAssStyleCustomization,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                )
            }
        }

        // nuTube: up next, SponsorBlock, chat and the video's page
        if (uprightSetting) NuTubeUprightPanelRoom(underVideo = uprightNow && uiState.showYouTubePanel, content = extraOverlay)
        else extraOverlay()

        // Audio track dialog
        AudioSelectionOverlay(
            visible = uiState.showAudioOverlay,
            tracks = uiState.serverAudioTracks.ifEmpty { uiState.audioTracks },
            selectedIndex = uiState.serverAudioTracks.firstOrNull { it.isSelected }?.index ?: uiState.selectedAudioTrackIndex,
            audioDelayMs = uiState.audioDelayMs,
            audioAmplificationDb = uiState.audioAmplificationDb,
            isAmplificationAvailable = uiState.isAudioAmplificationAvailable,
            persistAmplification = uiState.persistAudioAmplification,
            centerMixLevelDb = uiState.centerMixLevelDb,
            isCenterMixAvailable = uiState.isCenterMixAvailable,
            nightMode = uiState.nightMode,
            isNightModeAvailable = uiState.isNightModeAvailable,
            onTrackSelected = { viewModel.onEvent(PlayerEvent.OnSelectAudioTrack(it)) },
            onAudioDelayChange = { viewModel.onEvent(PlayerEvent.OnSetAudioDelayMs(it)) },
            onAmplificationChange = { viewModel.onEvent(PlayerEvent.OnSetAudioAmplificationDb(it)) },
            onPersistAmplificationChange = {
                viewModel.onEvent(PlayerEvent.OnSetPersistAudioAmplification(it))
            },
            onCenterMixLevelChange = {
                viewModel.onEvent(PlayerEvent.OnSetCenterMixLevelDb(it))
            },
            onNightModeChange = { viewModel.onEvent(PlayerEvent.OnSetNightMode(it)) },
            onDismiss = { viewModel.onEvent(PlayerEvent.OnDismissTransientOverlay) },
            onSwitchToSubtitles = if (notflixControls) ({ viewModel.onEvent(PlayerEvent.OnShowSubtitleOverlay) }) else null,
            modifier = Modifier
                .fillMaxSize()
                .zIndex(2.6f)
                .then(playerControlsDim)
        )

        SubtitleSlotsOverlay( // Subtitle 1 / Subtitle 2 tabs (SubtitleSlots.kt), else SubtitleSelectionOverlay
            visible = uiState.showSubtitleOverlay,
            internalTracks = uiState.serverSubtitleTracks.ifEmpty { uiState.subtitleTracks },
            selectedInternalIndex = if (uiState.serverSubtitleTracks.isEmpty()) {
                uiState.selectedSubtitleTrackIndex
            } else {
                uiState.serverSubtitleTracks.firstOrNull { it.isSelected }?.index ?: -1
            },
            addonSubtitles = uiState.addonSubtitles,
            selectedAddonSubtitle = uiState.selectedAddonSubtitle,
            subtitleStyle = uiState.editableSubtitleStyle,
            isEditingHdrStyle = uiState.isEditingHdrSubtitleStyle,
            subtitleDelayMs = uiState.subtitleDelayMs,
            installedSubtitleAddonOrder = uiState.installedSubtitleAddonOrder,
            isLoadingAddons = uiState.isLoadingAddonSubtitles,
            useLibass = uiState.useLibass,
            isUsingMpv = uiState.internalPlayerEngine == InternalPlayerEngine.MVP_PLAYER,
            onInternalTrackSelected = { viewModel.onEvent(PlayerEvent.OnSelectSubtitleTrack(it)) },
            onAddonSubtitleSelected = { viewModel.onEvent(PlayerEvent.OnSelectAddonSubtitle(it)) },
            onDisableSubtitles = { viewModel.onEvent(PlayerEvent.OnDisableSubtitles) },
            isSyncPanelOpen = uiState.subtitleSyncPanel != null,
            onOpenSyncPanel = { viewModel.onEvent(PlayerEvent.OnOpenSubtitleSyncPanel) },
            onEvent = { viewModel.onEvent(it) },
            onDismiss = { viewModel.onEvent(PlayerEvent.OnDismissTransientOverlay) },
            onSwitchToAudio = if (notflixControls) ({ viewModel.onEvent(PlayerEvent.OnShowAudioOverlay) }) else null,
            secondSubtitle = secondSubtitleRail(uiState), // Dual subtitles (Nuvio One): the Subtitle 2 tab
            modifier = Modifier
                .fillMaxSize()
                .zIndex(2.6f)
                .then(playerControlsDim)
        )
        var lastSubtitleSyncPanel by remember { mutableStateOf<SubtitleSyncPanelState?>(null) }
        uiState.subtitleSyncPanel?.let { lastSubtitleSyncPanel = it }
        AnimatedVisibility(
            visible = uiState.subtitleSyncPanel != null && uiState.showSubtitleOverlay && uiState.error == null,
            enter = slideInHorizontally(animationSpec = tween(220), initialOffsetX = { it.towardEnd(isRtl) }),
            exit = slideOutHorizontally(animationSpec = tween(220), targetOffsetX = { it.towardEnd(isRtl) }),
            modifier = Modifier
                .zIndex(2.7f)
                .then(playerControlsDim)
        ) {
            val subtitleSyncTimeline by viewModel.playbackTimeline.collectAsState()
            Box(modifier = Modifier.fillMaxSize()) {
                lastSubtitleSyncPanel?.let { panel ->
                    SubtitleSyncSidePanel(
                        panel = panel,
                        positionMs = subtitleSyncTimeline.currentPosition,
                        userDelayMs = uiState.subtitleDelayMs,
                        isOpen = uiState.subtitleSyncPanel != null,
                        focusRequester = subtitleSyncFocusRequester,
                        onAction = { viewModel.onEvent(PlayerEvent.OnApplySubtitleSyncAction(it)) },
                        onClose = { viewModel.onEvent(PlayerEvent.OnDismissSubtitleSyncPanel) },
                        modifier = Modifier.align(Alignment.CenterEnd)
                    )
                }
            }
        }

        PlayerOverlayScaffold(
            visible = uiState.showSubtitleTimingDialog &&
                uiState.error == null &&
                !uiState.showLoadingOverlay &&
                !uiState.showPauseOverlay &&
                !uiState.showEpisodesPanel &&
                !uiState.showSourcesPanel && !uiState.showChaptersPanel &&
                !uiState.showPartyPanel &&
                !uiState.showAudioOverlay &&
                !uiState.showSubtitleOverlay &&
                !uiState.showSubtitleStylePanel &&
                !uiState.showSubtitleDelayOverlay &&
                !(uiState.showSpeedDialog || uiState.showDiscTitlesDialog) && !uiState.showZoomDialog &&
                !uiState.showMoreDialog,
            onDismiss = { viewModel.onEvent(PlayerEvent.OnDismissSubtitleTimingDialog) },
            modifier = Modifier
                .fillMaxSize()
                .zIndex(2.35f)
                .then(playerControlsDim),
            captureKeys = false,
            contentPadding = PaddingValues(top = 44.dp)
        ) {
            SubtitleTimingDialogHost(
                viewModel = viewModel,
                modifier = Modifier.align(Alignment.TopCenter),
                subtitleDelayMs = uiState.subtitleDelayMs,
                selectedAddonSubtitle = uiState.selectedAddonSubtitle,
                cues = uiState.subtitleAutoSyncCues,
                capturedVideoMs = uiState.subtitleAutoSyncCapturedVideoMs,
                statusMessage = uiState.subtitleAutoSyncStatus,
                errorMessage = uiState.subtitleAutoSyncError,
                isLoadingCues = uiState.subtitleAutoSyncLoading,
                onCaptureNow = { viewModel.onEvent(PlayerEvent.OnCaptureSubtitleAutoSyncTime) },
                onCueSelected = { cue ->
                    viewModel.onEvent(PlayerEvent.OnApplySubtitleAutoSyncCue(cue.startTimeMs))
                }
            )
        }

        if (uiState.showZoomDialog) {
            VideoZoomDialog(
                zoom = uiState.videoZoom,
                onAdjust = { axis, steps -> viewModel.onEvent(PlayerEvent.OnAdjustVideoZoom(axis, steps)) },
                onReset = { viewModel.onEvent(PlayerEvent.OnResetVideoZoom) },
                onDismiss = { viewModel.onEvent(PlayerEvent.OnDismissTransientOverlay) }
            )
        }
        if (uiState.showDiscTitlesDialog) {
            DiscTitlesDialog(
                titles = uiState.discTitles,
                currentTitle = uiState.currentDiscTitle,
                onTitleSelected = { viewModel.onEvent(PlayerEvent.OnSelectDiscTitle(it)) },
                onDismiss = { viewModel.onEvent(PlayerEvent.OnDismissTransientOverlay) }
            )
        }

        if (uiState.showSpeedDialog) {
            SpeedSelectionDialog(
                currentSpeed = uiState.playbackSpeed,
                onSpeedSelected = { viewModel.onEvent(PlayerEvent.OnSetPlaybackSpeed(it)) },
                onDismiss = { viewModel.onEvent(PlayerEvent.OnDismissTransientOverlay) },
                brightness = uiState.playerControlsBrightness
            )
        }

        if (uiState.showSleepTimerDialog) {
            val isSeries = uiState.currentSeason != null && uiState.currentEpisode != null
            val sleepChoices = buildList {
                add(com.nuvio.tv.ui.appearance.notflix.NotflixPanelChoice(
                    key = "off",
                    label = stringResource(R.string.sleep_timer_off),
                    selected = uiState.sleepTimerMinutes == null && !uiState.sleepTimerEndOfEpisode
                ))
                for (mins in listOf(15, 30, 45, 60)) {
                    add(com.nuvio.tv.ui.appearance.notflix.NotflixPanelChoice(
                        key = "min_$mins",
                        label = stringResource(R.string.sleep_timer_minutes, mins),
                        selected = uiState.sleepTimerMinutes == mins && !uiState.sleepTimerEndOfEpisode
                    ))
                }
                if (isSeries) {
                    add(com.nuvio.tv.ui.appearance.notflix.NotflixPanelChoice(
                        key = "end_ep",
                        label = stringResource(R.string.sleep_timer_end_episode),
                        selected = uiState.sleepTimerEndOfEpisode
                    ))
                }
            }
            com.nuvio.tv.ui.appearance.notflix.NotflixSidePanel(
                title = stringResource(R.string.sleep_timer_label),
                onDismiss = { viewModel.onEvent(PlayerEvent.OnDismissSleepTimerDialog) },
                width = 420.dp
            ) {
                com.nuvio.tv.ui.appearance.notflix.NotflixPanelChoices(
                    choices = sleepChoices,
                    onSelect = { choice ->
                        when (choice.key) {
                            "off" -> viewModel.onEvent(PlayerEvent.OnSetSleepTimer(null, false))
                            "end_ep" -> viewModel.onEvent(PlayerEvent.OnSetSleepTimer(null, true))
                            else -> choice.key.removePrefix("min_").toIntOrNull()?.let { mins ->
                                viewModel.onEvent(PlayerEvent.OnSetSleepTimer(mins, false))
                            }
                        }
                    }
                )
            }
        }
    }
    }
    } // NuTubeUprightFrame
}
