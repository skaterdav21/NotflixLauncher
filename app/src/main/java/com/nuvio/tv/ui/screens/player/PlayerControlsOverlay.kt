package com.nuvio.tv.ui.screens.player

import androidx.compose.ui.focus.focusProperties
import com.nuvio.tv.ui.util.contentTextDirection
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.nuvio.tv.ui.appearance.NotflixVisualSpec
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import kotlin.math.abs
import com.nuvio.tv.ui.util.towardEnd
import com.nuvio.tv.ui.util.isRtlLayout
import androidx.compose.runtime.mutableStateMapOf
import com.nuvio.tv.ui.theme.NuvioMotion
import com.nuvio.tv.ui.theme.NuvioTheme
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Toc
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.nuvio.tv.mobile.mobileRowScroll
import com.nuvio.tv.mobile.rememberIsPhoneDevice
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.ui.screens.party.ConfirmDialog
import com.nuvio.tv.ui.util.localizeEpisodeTitle
import com.nuvio.tv.data.local.InternalPlayerEngine
import com.nuvio.tv.domain.model.StreamBadge
import com.nuvio.tv.ui.util.rememberRawSvgPainter
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.graphics.Shadow
import androidx.compose.material.icons.filled.PlaylistAdd

/** How far above the controls the dark fade behind them starts. */
private val CONTROLS_FADE_LEAD = 96.dp

@Composable
internal fun PlayerControlsOverlay(
    uiState: PlayerUiState,
    playerBadges: List<StreamBadge>,
    viewModel: PlayerViewModel,
    playPauseFocusRequester: FocusRequester,
    rightmostControlFocusRequester: FocusRequester = remember { FocusRequester() },
    progressBarFocusRequester: FocusRequester,
    youtubeActionsFocusRequester: FocusRequester,
    streamInfoFocusRequester: FocusRequester,
    progressBarUpFocusRequester: FocusRequester? = null,
    onPlayPause: () -> Unit,
    onPlayNextEpisode: () -> Unit,
    onSeekForward: () -> Unit,
    onSeekBackward: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onShowChaptersPanel: () -> Unit,
    onShowEpisodesPanel: () -> Unit,
    onShowSourcesPanel: () -> Unit,
    onShowPartyPanel: (() -> Unit)?,
    partyActive: Boolean,
    onShowAudioDialog: () -> Unit,
    onShowQualityDialog: () -> Unit = {},
    onShowYouTubeRecommendations: () -> Unit,
    onShowYouTubeDescription: () -> Unit = {},
    showYouTubeButton: Boolean,
    youtubeLive: Boolean,
    youtubeSubscribed: Boolean,
    onYouTubeSubscribe: (() -> Unit)?,
    youtubeLiked: Boolean,
    youtubeDisliked: Boolean,
    onYouTubeLike: (() -> Unit)?,
    onYouTubeDislike: (() -> Unit)?,
    onYouTubeComments: (() -> Unit)?,
    onYouTubeSavePlaylist: (() -> Unit)?,
    onYouTubeDownload: (() -> Unit)? = null,
    onYouTubeChannel: (() -> Unit)?,
    onYouTubeHideChannel: (() -> Unit)?,
    youtubeChannelHidden: Boolean = false,
    youtubeChannelImage: String?,
    youtubeChannelName: String?,
    youtubeSubscribers: String? = null,
    youtubeViewCount: String? = null,
    youtubePublishedDate: String? = null,
    youtubeLikeCount: String? = null,
    youtubeDislikeCount: String? = null,
    onYouTubeChat: (() -> Unit)?,
    youtubeChatOn: Boolean,
    onYouTubeLoop: (() -> Unit)?,
    /** Leaves the player with the video carrying on: as sound alone, or in the small window. */
    onYouTubeCarryOn: ((com.nuvio.tv.youtube.NuTubeBackground.CarryOn) -> Unit)? = null,
    youtubeRepeat: com.nuvio.tv.youtube.NuTubeRepeat,
    /** nuTube's quality menu (null while a live stream is on). */
    onYouTubeQuality: (() -> Unit)? = null,
    onYouTubePrevious: (() -> Unit)?,
    onYouTubeNext: (() -> Unit)?,
    onShowSubtitleDialog: () -> Unit,
    onToggleSubtitles: () -> Unit = {},
    onDownloadClick: () -> Unit = {},
    onShowSpeedDialog: () -> Unit,
    onToggleAspectRatio: () -> Unit,
    onToggleNotflixSharpen: () -> Unit,
    onToggleNightMode: () -> Unit = {},
    onShowSleepTimerDialog: () -> Unit = {},
    onShowZoomDialog: () -> Unit,
    onSwitchPlayerEngine: () -> Unit,
    onReportPlaybackIssue: () -> Unit,
    onToggleMoreActions: () -> Unit,
    onOpenInExternalPlayer: (() -> Unit)?,
    onShowStreamInfo: () -> Unit,
    onMarkCurrentLinkNotWorking: () -> Unit = {},
    onResetHideTimer: () -> Unit,
    onHideControls: () -> Unit,
    onBack: () -> Unit,
    reportCodeVisible: Boolean,
    skipButtonVisible: Boolean = false,
    subtitleReportingActive: Boolean = true,
    onSubtitleClearanceChanged: (Float) -> Unit = {},
    onSubtitleTitleBoundsChanged: (Float, Float) -> Unit = { _, _ -> },
    onSkipIntro: () -> Unit = {},
    actionFocus: NotflixPlayerFocus? = null
) {
    val playbackTimeline by viewModel.playbackTimeline.collectAsState()
    PlayerControlsContent(
        playbackTimeline = playbackTimeline,
        progressContent = { up, down, hide, reset, click ->
            PlayerControlsProgressBarHost(viewModel, uiState.chapters, progressBarFocusRequester, up, down, hide, reset, click, forceLive = youtubeLive)
        },
        timeTextContent = { PlayerControlsTimeTextHost(viewModel, forceLive = youtubeLive) },
        uiState = uiState,
        playerBadges = playerBadges,
        playPauseFocusRequester = playPauseFocusRequester,
        progressBarFocusRequester = progressBarFocusRequester,
        streamInfoFocusRequester = streamInfoFocusRequester,
        progressBarUpFocusRequester = progressBarUpFocusRequester,
        onPlayPause = onPlayPause,
        onPlayNextEpisode = onPlayNextEpisode,
        onSeekForward = onSeekForward,
        onSeekBackward = onSeekBackward,
        onSeekTo = onSeekTo,
        onShowChaptersPanel = onShowChaptersPanel,
        onShowEpisodesPanel = onShowEpisodesPanel,
        onShowSourcesPanel = onShowSourcesPanel,
        onShowPartyPanel = onShowPartyPanel,
        partyActive = partyActive,
        onShowAudioDialog = onShowAudioDialog,
        onShowSubtitleDialog = onShowSubtitleDialog,
        onToggleSubtitles = onToggleSubtitles,
        onShowSpeedDialog = onShowSpeedDialog,
        onToggleAspectRatio = onToggleAspectRatio,
        onToggleNotflixSharpen = onToggleNotflixSharpen,
        onToggleNightMode = onToggleNightMode,
        onShowSleepTimerDialog = onShowSleepTimerDialog,
        onSwitchPlayerEngine = onSwitchPlayerEngine,
        onReportPlaybackIssue = onReportPlaybackIssue,
        onToggleMoreActions = onToggleMoreActions,
        onOpenInExternalPlayer = onOpenInExternalPlayer,
        onShowStreamInfo = onShowStreamInfo,
        onResetHideTimer = onResetHideTimer,
        onHideControls = onHideControls,
        onBack = onBack,
        reportCodeVisible = reportCodeVisible,
        skipButtonVisible = skipButtonVisible,
        subtitleReportingActive = subtitleReportingActive,
        onSubtitleClearanceChanged = onSubtitleClearanceChanged,
        onSubtitleTitleBoundsChanged = onSubtitleTitleBoundsChanged,
        onSkipIntro = onSkipIntro,
        youtubeActionsFocusRequester = youtubeActionsFocusRequester,
        onShowQualityDialog = onShowQualityDialog,
        onShowYouTubeRecommendations = onShowYouTubeRecommendations,
        showYouTubeButton = showYouTubeButton,
        youtubeLive = youtubeLive,
        youtubeSubscribed = youtubeSubscribed,
        onYouTubeSubscribe = onYouTubeSubscribe,
        youtubeLiked = youtubeLiked,
        youtubeDisliked = youtubeDisliked,
        onYouTubeLike = onYouTubeLike,
        onYouTubeDislike = onYouTubeDislike,
        onYouTubeComments = onYouTubeComments,
        onYouTubeChannel = onYouTubeChannel,
        youtubeChannelImage = youtubeChannelImage,
        youtubeChannelName = youtubeChannelName,
        youtubeViewCount = youtubeViewCount,
        youtubePublishedDate = youtubePublishedDate,
        youtubeLikeCount = youtubeLikeCount,
        youtubeDislikeCount = youtubeDislikeCount,
        onYouTubeChat = onYouTubeChat,
        youtubeChatOn = youtubeChatOn,
        onYouTubeLoop = onYouTubeLoop,
        youtubeRepeat = youtubeRepeat,
        onYouTubeQuality = onYouTubeQuality,
        onYouTubePrevious = onYouTubePrevious,
        onYouTubeNext = onYouTubeNext,
        viewModel = viewModel,
        actionFocus = actionFocus,
        rightmostControlFocusRequester = rightmostControlFocusRequester,
        onDownloadClick = onDownloadClick,
        onYouTubeSavePlaylist = onYouTubeSavePlaylist,
        onYouTubeHideChannel = onYouTubeHideChannel,
        youtubeChannelHidden = youtubeChannelHidden,
        youtubeSubscribers = youtubeSubscribers,
        onShowZoomDialog = onShowZoomDialog,
        onMarkCurrentLinkNotWorking = onMarkCurrentLinkNotWorking,
        onShowYouTubeDescription = onShowYouTubeDescription,
        onYouTubeDownload = onYouTubeDownload,
        onYouTubeCarryOn = onYouTubeCarryOn,
    )
}

/** UI seam: one production control owner, no player or timing policy. */
@Composable
internal fun PlayerControlsContent(
    uiState: PlayerUiState,
    playerBadges: List<StreamBadge>,
    playbackTimeline: PlaybackTimelineState,
    progressContent: @Composable (FocusRequester?, FocusRequester?, (() -> Unit)?, (() -> Unit)?, (() -> Unit)?) -> Unit,
    timeTextContent: @Composable () -> Unit,
    playPauseFocusRequester: FocusRequester,
    progressBarFocusRequester: FocusRequester,
    streamInfoFocusRequester: FocusRequester,
    progressBarUpFocusRequester: FocusRequester? = null,
    onPlayPause: () -> Unit,
    onPlayNextEpisode: () -> Unit,
    onSeekForward: () -> Unit,
    onSeekBackward: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onShowChaptersPanel: () -> Unit,
    onShowEpisodesPanel: () -> Unit,
    onShowSourcesPanel: () -> Unit,
    onShowPartyPanel: (() -> Unit)?,
    partyActive: Boolean,
    onShowAudioDialog: () -> Unit,
    onShowSubtitleDialog: () -> Unit,
    onToggleSubtitles: () -> Unit = {},
    onShowSpeedDialog: () -> Unit,
    onToggleAspectRatio: () -> Unit,
    onToggleNotflixSharpen: () -> Unit = {},
    onToggleNightMode: () -> Unit = {},
    onShowSleepTimerDialog: () -> Unit = {},
    onSwitchPlayerEngine: () -> Unit,
    onReportPlaybackIssue: () -> Unit,
    onToggleMoreActions: () -> Unit,
    onOpenInExternalPlayer: (() -> Unit)?,
    onShowStreamInfo: () -> Unit,
    onResetHideTimer: () -> Unit,
    onHideControls: () -> Unit,
    onBack: () -> Unit,
    reportCodeVisible: Boolean,
    skipButtonVisible: Boolean = false,
    subtitleReportingActive: Boolean = true,
    onSubtitleClearanceChanged: (Float) -> Unit = {},
    onSubtitleTitleBoundsChanged: (Float, Float) -> Unit = { _, _ -> },
    onSkipIntro: () -> Unit = {},
    youtubeActionsFocusRequester: FocusRequester = remember { FocusRequester() },
    onShowQualityDialog: () -> Unit = {},
    onShowYouTubePanel: () -> Unit = {},
    onShowYouTubeRecommendations: () -> Unit = {},
    showYouTubeButton: Boolean = false,
    youtubeLive: Boolean = false,
    youtubeSubscribed: Boolean = false,
    onYouTubeSubscribe: (() -> Unit)? = null,
    youtubeLiked: Boolean = false,
    youtubeDisliked: Boolean = false,
    onYouTubeLike: (() -> Unit)? = null,
    onYouTubeDislike: (() -> Unit)? = null,
    onYouTubeComments: (() -> Unit)? = null,
    onYouTubeChannel: (() -> Unit)? = null,
    youtubeChannelImage: String? = null,
    youtubeChannelName: String? = null,
    youtubeViewCount: String? = null,
    youtubePublishedDate: String? = null,
    youtubeLikeCount: String? = null,
    youtubeDislikeCount: String? = null,
    onYouTubeChat: (() -> Unit)? = null,
    youtubeChatOn: Boolean = false,
    onYouTubeLoop: (() -> Unit)? = null,
    youtubeRepeat: com.nuvio.tv.youtube.NuTubeRepeat = com.nuvio.tv.youtube.NuTubeRepeat.NEXT,
    /** nuTube's quality menu (null while a live stream is on). */
    onYouTubeQuality: (() -> Unit)? = null,
    onYouTubePrevious: (() -> Unit)? = null,
    onYouTubeNext: (() -> Unit)? = null,
    /** Launcher additions inside the controls (playback info line, speed long-press) still read the player. */
    viewModel: PlayerViewModel? = null,
    actionFocus: NotflixPlayerFocus? = null,
    rightmostControlFocusRequester: FocusRequester = remember { FocusRequester() },
    onDownloadClick: () -> Unit = {},
    onYouTubeSavePlaylist: (() -> Unit)? = null,
    onYouTubeHideChannel: (() -> Unit)? = null,
    youtubeChannelHidden: Boolean = false,
    youtubeSubscribers: String? = null,
    onShowZoomDialog: () -> Unit = {},
    onMarkCurrentLinkNotWorking: () -> Unit = {},
    onShowYouTubeDescription: () -> Unit = {},
    onYouTubeDownload: (() -> Unit)? = null,
    onYouTubeCarryOn: ((com.nuvio.tv.youtube.NuTubeBackground.CarryOn) -> Unit)? = null
) {
    val notflix = com.nuvio.tv.ui.appearance.LocalNotflixPresentation.current.active
    val sourceFocusRequester = remember { FocusRequester() }
    val actionBridge = actionFocus ?: remember { NotflixPlayerFocus() }
    if (notflix) com.nuvio.tv.ui.screens.home.LocalNotflixCompositionObserver.current?.let { observer ->
        SideEffect { observer("player_controls") }
    }
    val density = LocalDensity.current
    val clearanceOffsetPx = with(density) { (NuvioTheme.spacing.xl - SUBTITLE_CONTROLS_GAP).toPx() }
    val subtitleGapPx = with(density) { SUBTITLE_CONTROLS_GAP.toPx() }
    val latestClearanceCallback by rememberUpdatedState(onSubtitleClearanceChanged)
    val latestTitleBoundsCallback by rememberUpdatedState(onSubtitleTitleBoundsChanged)
    val titleRights = remember { mutableStateMapOf<String, Float>() }
    var progressBarClearancePx by remember { mutableFloatStateOf(0f) }
    val titleRightPx = titleRights.values.maxOrNull() ?: 0f
    var controlsClearancePx by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(subtitleReportingActive, controlsClearancePx) {
        if (subtitleReportingActive && controlsClearancePx > 0f) latestClearanceCallback(controlsClearancePx)
    }
    LaunchedEffect(subtitleReportingActive, progressBarClearancePx, titleRightPx) {
        if (subtitleReportingActive) latestTitleBoundsCallback(progressBarClearancePx, if (notflix) 0f else titleRightPx)
    }
    val customPlayPainter = rememberRawSvgPainter(R.raw.ic_player_play)
    val customPausePainter = rememberRawSvgPainter(R.raw.ic_player_pause)
    val customSubtitlePainter = rememberRawSvgPainter(R.raw.ic_player_subtitles)
    val customAudioPainter = rememberRawSvgPainter(R.raw.ic_player_audio_filled)
    val customSourcePainter = rememberRawSvgPainter(R.raw.ic_player_source)
    val customAspectPainter = rememberRawSvgPainter(R.raw.ic_player_aspect_ratio)
    val customEpisodesPainter = rememberRawSvgPainter(R.raw.ic_player_episodes)
    val customSharpenPainter = rememberRawSvgPainter(R.raw.ic_player_sharpen)
    var showEngineSwitchConfirm by remember { mutableStateOf(false) }
    LaunchedEffect(notflix, uiState.currentVideoId, uiState.showControls, uiState.notflixActionPanelOpen()) {
        if (notflix && uiState.showControls && !uiState.notflixActionPanelOpen()) {
            val target = if (actionBridge.returnAction != null) actionBridge.returnRequester else playPauseFocusRequester
            target.requestFocusAfterFrames(2)
        }
    }
    BackHandler(notflix && uiState.showControls && !uiState.notflixActionPanelOpen() && !showEngineSwitchConfirm &&
        uiState.postPlayMode == null && !uiState.showPauseOverlay && uiState.error == null && !uiState.playbackEnded) { onHideControls() }
    var showMarkDeadLinkConfirm by remember { mutableStateOf(false) }
    // Long-press Speed snaps back to 1x; long-pressing again restores the last chosen speed.
    var lastNonNormalSpeed by remember { mutableFloatStateOf(1.25f) }
    LaunchedEffect(uiState.playbackSpeed) {
        val speed = uiState.playbackSpeed
        if (speed > 0f && abs(speed - 1f) > 0.01f) lastNonNormalSpeed = speed
    }
    val isLivePlayback = playbackTimeline.isLive || youtubeLive
    val topGradientBrush = remember {
        Brush.verticalGradient(
            colors = listOf(
                Color.Black.copy(alpha = 0.7f),
                Color.Transparent
            )
        )
    }
    // White text over video: a soft dark shadow behind it, on top of the fade.
    val overlayShadow = remember { Shadow(color = Color.Black.copy(alpha = 0.85f), offset = Offset(0f, 2f), blurRadius = 8f) }
    val hiddenControls = uiState.hiddenPlayerControls
    LaunchedEffect(PlayerControlButton.MORE in hiddenControls) {
        if (PlayerControlButton.MORE in hiddenControls && uiState.showMoreDialog) onToggleMoreActions()
    }
    val progressUpTarget = when {
        // YouTube's action row sits above the seek bar; Up should always reach it, including
        // on live streams where the seek bar itself is not a focus stop.
        showYouTubeButton -> youtubeActionsFocusRequester
        isLivePlayback -> progressBarUpFocusRequester ?: playPauseFocusRequester
        else -> progressBarFocusRequester
    }

    if (viewModel != null && showYouTubeButton && rememberIsPhoneDevice()) { // Fork: a phone has its own (MobileNuTubeControls.kt)
        val upright = com.nuvio.tv.youtube.LocalNuTubeUpright.current
        com.nuvio.tv.mobile.MobileNuTubeControls(
            uiState, viewModel, isLivePlayback, youtubeChannelName, youtubeLiked, youtubeDisliked, youtubeChatOn,
            com.nuvio.tv.mobile.MobileNuTubeActions(
                onPlayPause, onYouTubePrevious, onYouTubeNext, onShowSubtitleDialog.takeIf { uiState.subtitleTracks.isNotEmpty() || uiState.addonSubtitles.isNotEmpty() },
                onShowChaptersPanel, onYouTubeLike, onYouTubeDislike, onYouTubeComments, onYouTubeSavePlaylist, onYouTubeChat,
                autoplay = youtubeRepeat == com.nuvio.tv.youtube.NuTubeRepeat.NEXT,
                onAutoplay = onYouTubeLoop?.takeIf { !isLivePlayback }?.let { press -> { repeat(youtubeRepeat.pressesToAutoplay()) { press() } } },
                onStay = onResetHideTimer
            ),
            com.nuvio.tv.mobile.nuTubeMenu(
                uiState, isLivePlayback, upright, youtubeChannelHidden, youtubeRepeat,
                onYouTubeQuality, onShowSpeedDialog, onShowAudioDialog, onShowChaptersPanel, onYouTubeLoop,
                onYouTubeCarryOn?.takeIf { !isLivePlayback }?.let { go -> { go(com.nuvio.tv.youtube.NuTubeBackground.CarryOn.AUDIO) } },
                onYouTubeCarryOn?.let { go -> { go(com.nuvio.tv.youtube.NuTubeBackground.CarryOn.WINDOW) } },
                onShowYouTubeDescription, onYouTubeDownload, onYouTubeChannel, onToggleAspectRatio, onShowZoomDialog,
                onYouTubeHideChannel, onOpenInExternalPlayer, onShowStreamInfo, onReportPlaybackIssue
            ),
            playPauseFocusRequester, progressBarFocusRequester, onClearance = { if (it > 0f) controlsClearancePx = it }
        )
        return
    }

    if (viewModel != null && com.nuvio.tv.youtube.LocalNuTubeUpright.current) { // Fork: a film on an upright phone (MobileFilmUpright.kt)
        com.nuvio.tv.mobile.MobileFilmControls(uiState, viewModel, playPauseFocusRequester, progressBarFocusRequester, onResetHideTimer)
        return
    }

    // nuTube on the TV: Down from the buttons goes to the row of other videos under them (NuTubePlayerRow.kt).
    val moreVideos = com.nuvio.tv.youtube.LocalNuTubePlayerRow.current.takeIf { showYouTubeButton && !rememberIsPhoneDevice() }
    val moreVideosFocus = remember { FocusRequester() }
    val onButtonsDown: () -> Unit = if (moreVideos?.videos.isNullOrEmpty()) onHideControls else ({ runCatching { moreVideosFocus.requestFocus() }; Unit })
    // Down past the play-bar buttons opens the YouTube recommendations overlay.
    val onMainDown: () -> Unit = if (YouTubePageScrollUi.ENABLED && showYouTubeButton) {
        onShowYouTubeRecommendations
    } else {
        onButtonsDown
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Top gradient
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(150.dp)
                .align(Alignment.TopCenter)
                .background(topGradientBrush)
        )

        // Bottom gradient (Notflix's stage; the other look fades behind its controls column)
        if (notflix) Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(200.dp)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.8f)
                        )
                    )
                )
        )

        val skipIntroVisible = uiState.activeSkipInterval != null
        val titleContent: @Composable () -> Unit = {
            AnimatedVisibility(
                // Fork: the upright nuTube video shows its title under it (NuTubeUpright.kt), not over it
                visible = !skipIntroVisible && !com.nuvio.tv.youtube.LocalNuTubeUpright.current,
                enter = fadeIn(animationSpec = tween(NuvioMotion.tokens.durations.fast)),
                exit = fadeOut(animationSpec = tween(NuvioMotion.tokens.durations.fast))
            ) {
                // Lifted above the progress bar so the format badges fit under the title.
                Column(modifier = Modifier.fillMaxWidth().padding(bottom = NuvioTheme.spacing.md)) {

                    val displayName = if (uiState.currentSeason != null && uiState.currentEpisode != null) {
                        uiState.contentName ?: uiState.title
                    } else {
                        uiState.title
                    }

                    youtubeChannelName?.takeIf { it.isNotBlank() }?.let { channelName ->
                        Text(
                            text = youtubeSubscribers?.let { com.nuvio.tv.youtube.subscriberCountOnly(it) }?.let { androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.nutube_channel_subscribers, channelName, it) } ?: channelName,
                            style = MaterialTheme.typography.titleSmall.copy(shadow = overlayShadow),
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(bottom = 2.dp)
                        )
                    }

                    // A movie shows its title logo (the same art as the loading screen) when there is one.
                    val titleLogo = uiState.logo?.takeIf { !notflix && it.isNotBlank() && uiState.currentSeason == null }
                    var titleLogoFailed by remember(titleLogo) { mutableStateOf(false) }
                    if (titleLogo != null && !titleLogoFailed) {
                        AsyncImage(
                            model = ImageRequest.Builder(LocalContext.current)
                                .data(titleLogo)
                                .memoryCacheKey(titleLogo)
                                .crossfade(true)
                                .build(),
                            contentDescription = displayName,
                            contentScale = ContentScale.Fit,
                            alignment = Alignment.BottomStart,
                            modifier = Modifier.reportRightEdge("name", titleRights).height(60.dp),
                            onError = { titleLogoFailed = true }
                        )
                    } else {
                        Text(
                            text = displayName,
                            modifier = Modifier.reportRightEdge("name", titleRights),
                            style = if (notflix) {
                                MaterialTheme.typography.headlineMedium.copy(fontFamily = com.nuvio.tv.ui.appearance.NotflixVisualSpec.BodyFont, fontSize = 26.sp)
                            } else if (showYouTubeButton) {
                                MaterialTheme.typography.titleLarge.copy(shadow = overlayShadow)
                            } else {
                                MaterialTheme.typography.headlineMedium.copy(shadow = overlayShadow)
                            },
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (showYouTubeButton) {
                        val videoMeta = buildList {
                            youtubeViewCount?.takeIf { it.isNotBlank() }?.let(::add)
                            youtubePublishedDate?.takeIf { it.isNotBlank() }?.let(::add)
                            youtubeLikeCount?.takeIf { it.isNotBlank() }?.let { add("$it likes") }
                            youtubeDislikeCount?.takeIf { it.isNotBlank() }?.let { add("$it dislikes") }
                        }
                        if (videoMeta.isNotEmpty()) {
                            Text(
                                text = videoMeta.joinToString("  •  "),
                                modifier = Modifier.reportRightEdge("videoMeta", titleRights),
                                style = MaterialTheme.typography.bodySmall.copy(shadow = overlayShadow),
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (uiState.currentSeason != null && uiState.currentEpisode != null) {
                        val seasonEpisodeCode = stringResource(
                            R.string.season_episode_format,
                            uiState.currentSeason,
                            uiState.currentEpisode
                        )
                        val appContext = LocalContext.current
                        val localizedEpisodeTitle = uiState.currentEpisodeTitle
                            ?.takeIf { it.isNotBlank() }
                            ?.localizeEpisodeTitle(appContext)
                        val episodeInfo = if (localizedEpisodeTitle != null) {
                            if (notflix) "$seasonEpisodeCode \"$localizedEpisodeTitle\"" else "$seasonEpisodeCode • $localizedEpisodeTitle"
                        } else {
                            seasonEpisodeCode
                        }
                        Text(
                            text = episodeInfo,
                            modifier = Modifier.reportRightEdge("episode", titleRights),
                            style = MaterialTheme.typography.titleMedium.copy(
                                shadow = overlayShadow,
                                textDirection = (localizedEpisodeTitle ?: seasonEpisodeCode).contentTextDirection()
                            ),
                            color = Color.White.copy(alpha = 0.9f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // Format badges (HDR, 4K, audio, etc.) show for OneTube too (item 12).
                    if (playerBadges.isNotEmpty()) {
                        PlayerBadges(
                            badges = playerBadges,
                            modifier = Modifier
                                .padding(vertical = NuvioTheme.spacing.xs)
                                .reportRightEdge("badges", titleRights)
                        )
                    }

                    if (!uiState.releaseYear.isNullOrBlank()) {
                        Text(
                            text = uiState.releaseYear.orEmpty(),
                            modifier = Modifier.reportRightEdge("year", titleRights),
                            style = MaterialTheme.typography.bodyMedium.copy(shadow = overlayShadow),
                            color = Color.White.copy(alpha = 0.68f)
                        )
                    }
                }
            }

        }
        val progressBarContent: @Composable () -> Unit = {            // Resolution, codec and speed: just above the controls, in bright white (item 12).
            // OneTube shows resolution and codec as badges instead, so this line keeps only speed there.

            // nuTube: Down from its action row goes to the seek bar, or to Play on a live stream.
            val youtubeDown = if (isLivePlayback) playPauseFocusRequester else progressBarFocusRequester
            val underVideo = com.nuvio.tv.youtube.LocalNuTubeUpright.current // Phone: the page under an upright video has these buttons
            // YouTube actions, above the seek bar.
            if (showYouTubeButton) {
                PlayerNuTubeActions(
                    live = isLivePlayback,
                    actionsFocusRequester = youtubeActionsFocusRequester,
                    down = youtubeDown,
                    onShowSpeedDialog = onShowSpeedDialog,
                    onShowYouTubeRecommendations = onShowYouTubeRecommendations,
                    onShowYouTubeDescription = onShowYouTubeDescription,
                    youtubeSubscribed = youtubeSubscribed,
                    onYouTubeSubscribe = onYouTubeSubscribe,
                    youtubeLiked = youtubeLiked,
                    youtubeDisliked = youtubeDisliked,
                    onYouTubeLike = onYouTubeLike,
                    onYouTubeDislike = onYouTubeDislike,
                    onYouTubeComments = onYouTubeComments,
                    onYouTubeDownload = onYouTubeDownload,
                    onYouTubeChannel = onYouTubeChannel,
                    onYouTubeHideChannel = onYouTubeHideChannel,
                    youtubeChannelHidden = youtubeChannelHidden,
                    youtubeChannelImage = youtubeChannelImage,
                    onYouTubeChat = onYouTubeChat,
                    youtubeChatOn = youtubeChatOn,
                    onYouTubeLoop = onYouTubeLoop,
                    onYouTubeCarryOn = onYouTubeCarryOn,
                    youtubeRepeat = youtubeRepeat,
                    onYouTubeQuality = onYouTubeQuality,
                    onYouTubePrevious = onYouTubePrevious,
                    onYouTubeNext = onYouTubeNext,
                    onResetHideTimer = onResetHideTimer,
                )
                Spacer(modifier = Modifier.height(NuvioTheme.spacing.sm))
            }

            if (!isLivePlayback || youtubeLive) {
                // Progress bar — always LTR regardless of locale
                DisposableEffect(Unit) {
                    onDispose { progressBarClearancePx = 0f }
                }
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    // Column: the host stacks the chapter title above the bar.
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .onGloballyPositioned { coordinates ->
                                val rootHeight = coordinates.findRootCoordinates().size.height
                                if (rootHeight > 0) {
                                    progressBarClearancePx =
                                        (rootHeight - coordinates.boundsInRoot().top + subtitleGapPx).coerceAtLeast(0f)
                                }
                            }
                    ) {
                        progressContent(
                            if (notflix) playPauseFocusRequester else if (showYouTubeButton) youtubeActionsFocusRequester else progressBarUpFocusRequester,
                            if (notflix) sourceFocusRequester else playPauseFocusRequester,
                            if (showYouTubeButton && !notflix) null else onHideControls, { actionBridge.rowOwnsFocus = false; onResetHideTimer() }, onPlayPause
                        )
                    }
                }

                if (!notflix) Spacer(modifier = Modifier.height(if (underVideo) NuvioTheme.spacing.xs else NuvioTheme.spacing.lg)) // Little room upright
            } else {
                if (!notflix) Spacer(modifier = Modifier.height(NuvioTheme.spacing.lg))
            }

        }
        val secondaryContent: @Composable () -> Unit = {            // Left from Play wraps to the rightmost control, and Right from the rightmost control wraps back to Play.
            val subtitleButtonShown = (uiState.subtitleTracks.isNotEmpty() || uiState.addonSubtitles.isNotEmpty()) &&
                PlayerControlButton.SUBTITLES !in hiddenControls
            val audioButtonShown = uiState.audioTracks.isNotEmpty() && PlayerControlButton.AUDIO !in hiddenControls
            val moreButtonShown = PlayerControlButton.MORE !in hiddenControls && !showYouTubeButton
            val rightmostControl: PlayerControlButton? = when {
                audioButtonShown -> PlayerControlButton.AUDIO
                subtitleButtonShown -> PlayerControlButton.SUBTITLES
                moreButtonShown -> PlayerControlButton.MORE
                else -> null
            }
            // Control buttons row — always LTR regardless of locale
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (notflix) timeTextContent()
                Row(
                    // Phone: with More open the buttons ran under the time and off the screen; they scroll instead
                    modifier = if (notflix) Modifier.weight(1f).horizontalScroll(rememberScrollState()).focusGroup()
                        else Modifier.then(if (rememberIsPhoneDevice()) Modifier.weight(1f, fill = false) else Modifier).mobileRowScroll(),
                    horizontalArrangement = if (notflix) Arrangement.spacedBy(2.dp, Alignment.End) else Arrangement.spacedBy(NuvioTheme.spacing.xs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val hasEpisodeContext = uiState.currentSeason != null && uiState.currentEpisode != null
                    val showNextEpisodeButton = uiState.nextEpisode?.hasAired == true &&
                        (uiState.postPlayMode as? PostPlayMode.AutoPlay)?.let {
                            !it.searching && it.countdownSec == null
                        } != false

                    if (!notflix) {
                    ControlButton(
                        icon = if (uiState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        iconPainter = if (uiState.isPlaying) customPausePainter else customPlayPainter,
                        contentDescription = if (uiState.isPlaying) stringResource(R.string.cd_pause) else stringResource(R.string.cd_play),
                        onClick = onPlayPause,
                        focusRequester = playPauseFocusRequester,
                        leftFocusRequester = if (rightmostControl != null) rightmostControlFocusRequester else null,
                        upFocusRequester = progressUpTarget,
                        onDownKey = onMainDown,
                        onFocused = onResetHideTimer
                    )
                    }

                    val vodType = uiState.contentType?.lowercase()

                    // Fixed order: the press-and-hold / Up-Down button reorder was removed.
                    val controlOrder = PlayerControlButton.defaultOrder
                    controlOrder.forEach { control ->
                        when (control) {
                            PlayerControlButton.DOWNLOAD, PlayerControlButton.REPEAT, PlayerControlButton.QUALITY -> Unit

                            PlayerControlButton.NEXT_EPISODE -> {
                                if (showNextEpisodeButton && PlayerControlButton.NEXT_EPISODE !in hiddenControls) {
                                    ControlButton(
                                        icon = Icons.Default.SkipNext,
                                        contentDescription = stringResource(R.string.next_episode_label),
                                        onClick = onPlayNextEpisode,
                                        upFocusRequester = progressUpTarget,
                                        onDownKey = onMainDown,
                                        onFocused = onResetHideTimer
                                    )
                                }
                            }

                            // Playback speed sits up front, next to the subtitles, instead of behind "More".
                            PlayerControlButton.SPEED -> {
                                // nuTube shows Speed with its own buttons
                                if (!showYouTubeButton && PlayerControlButton.SPEED !in hiddenControls) {
                                    ControlButton(
                                        icon = Icons.Default.Speed,
                                        contentDescription = stringResource(R.string.cd_playback_speed),
                                        onClick = {
                                            onShowSpeedDialog()
                                        },
                                        onLongClick = {
                                            val current = uiState.playbackSpeed
                                            val target = if (abs(current - 1f) < 0.01f) lastNonNormalSpeed else 1f
                                            viewModel?.onEvent(PlayerEvent.OnSetPlaybackSpeed(target))
                                        },
                                        upFocusRequester = progressUpTarget,
                                        onDownKey = onMainDown,
                                        onFocused = onResetHideTimer
                                    )
                                }
                            }

                            PlayerControlButton.CHAPTERS -> {
                                if (uiState.chapters.isNotEmpty() && !isLivePlayback && PlayerControlButton.CHAPTERS !in hiddenControls) {
                                    ControlButton(
                                        icon = Icons.AutoMirrored.Filled.Toc,
                                        contentDescription = stringResource(R.string.player_chapters),
                                        onClick = onShowChaptersPanel,
                                        upFocusRequester = progressUpTarget,
                                        onDownKey = onMainDown,
                                        onFocused = onResetHideTimer
                                    )
                                }
                            }

                            // YouTube fork: a YouTube video has no other sources to switch to.
                            PlayerControlButton.SOURCES -> {
                                if (!showYouTubeButton && PlayerControlButton.SOURCES !in hiddenControls) {
                                    ControlButton(
                                        icon = Icons.Default.SwapHoriz,
                                        iconPainter = customSourcePainter,
                                        contentDescription = stringResource(R.string.cd_sources),
                                        onClick = onShowSourcesPanel,
                                        focusRequester = if (notflix) sourceFocusRequester else null,
                                        upFocusRequester = progressUpTarget,
                                        onDownKey = onMainDown,
                                        onFocused = onResetHideTimer
                                    )
                                }
                            }

                            PlayerControlButton.EPISODES -> {
                                if (hasEpisodeContext && PlayerControlButton.EPISODES !in hiddenControls) {
                                    ControlButton(
                                        icon = Icons.AutoMirrored.Filled.List,
                                        iconPainter = customEpisodesPainter,
                                        contentDescription = stringResource(R.string.cd_episodes),
                                        onClick = onShowEpisodesPanel,
                                        upFocusRequester = progressUpTarget,
                                        onDownKey = onMainDown,
                                        onFocused = onResetHideTimer
                                    )
                                }
                            }

                            PlayerControlButton.PARTY -> {
                                if (onShowPartyPanel != null && PlayerControlButton.PARTY !in hiddenControls) {
                                    ControlButton(
                                        icon = Icons.Rounded.Groups,
                                        contentDescription = stringResource(R.string.party_title),
                                        onClick = onShowPartyPanel,
                                        upFocusRequester = progressUpTarget,
                                        onDownKey = onMainDown,
                                        onFocused = onResetHideTimer,
                                        contentColor = if (partyActive) NuvioTheme.colors.Secondary else Color.White
                                    )
                                }
                            }

                            // Play/Pause, Subtitles, Audio, More and Info are not in the movable list.
                            else -> Unit
                        }
                    }

                    // Sharpness experiment (M45): mpv only, and only when the video output can
                    // run the shader. Off at the start of every playback.
                    if (notflix &&
                        uiState.internalPlayerEngine == InternalPlayerEngine.MVP_PLAYER &&
                        uiState.notflixSharpenAvailable
                    ) {
                        ControlButton(
                            icon = Icons.Default.AutoAwesome,
                            iconPainter = customSharpenPainter,
                            contentDescription = stringResource(
                                if (uiState.notflixSharpenEnabled) {
                                    R.string.cd_notflix_sharpen_on
                                } else {
                                    R.string.cd_notflix_sharpen_off
                                }
                            ),
                            onClick = onToggleNotflixSharpen,
                            contentColor = if (uiState.notflixSharpenEnabled) {
                                NotflixVisualSpec.Accent
                            } else {
                                Color.White
                            },
                            upFocusRequester = progressUpTarget,
                            onDownKey = onHideControls,
                            onFocused = onResetHideTimer
                        )
                    }

                    AnimatedVisibility(
                        // nuTube keeps the extra controls open; they don't collapse behind the arrow.
                        visible = PlayerControlButton.MORE !in hiddenControls && (uiState.showMoreDialog || showYouTubeButton),
                        modifier = Modifier.focusProperties { if (!uiState.showMoreDialog && !showYouTubeButton) canFocus = false },
                        enter = slideInHorizontally(
                            animationSpec = tween(NuvioMotion.tokens.durations.fast),
                            initialOffsetX = { it / 2 }
                        ) + fadeIn(animationSpec = tween(NuvioMotion.tokens.durations.fast)),
                        exit = slideOutHorizontally(
                            animationSpec = tween(160),
                            targetOffsetX = { it / 2 }
                        ) + fadeOut(animationSpec = tween(160))
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // OneTube: aspect ratio, engine switch and external player do nothing for a
                            // YouTube video, so its slot holds Save to playlist instead.
                            if (showYouTubeButton) {
                                if (!com.nuvio.tv.youtube.LocalNuTubeUpright.current) onYouTubeSavePlaylist?.let { savePlaylist ->
                                    ControlButton(
                                        icon = Icons.Default.PlaylistAdd,
                                        contentDescription = stringResource(R.string.nutube_save_to_playlist),
                                        onClick = savePlaylist,
                                        upFocusRequester = progressUpTarget,
                                        onDownKey = onMainDown,
                                        onFocused = onResetHideTimer
                                    )
                                }
                            } else {
                                ControlButton(
                                    icon = Icons.Default.AspectRatio,
                                    iconPainter = customAspectPainter,
                                    contentDescription = stringResource(R.string.cd_aspect_ratio),
                                    onClick = {
                                        onToggleAspectRatio()
                                    },
                                    upFocusRequester = progressUpTarget,
                                    onDownKey = onMainDown,
                                    onFocused = onResetHideTimer
                                )
                                ControlButton(
                                    icon = Icons.Default.ZoomIn,
                                    contentDescription = stringResource(R.string.player_zoom_title),
                                    onClick = onShowZoomDialog,
                                    upFocusRequester = progressUpTarget,
                                    onDownKey = onMainDown,
                                    onFocused = onResetHideTimer
                                )
                                ControlButton(
                                    icon = Icons.Default.SwapHoriz,
                                    contentDescription = stringResource(R.string.cd_switch_player_engine),
                                    onClick = { showEngineSwitchConfirm = true },
                                    upFocusRequester = progressUpTarget,
                                    onDownKey = onMainDown,
                                    onFocused = onResetHideTimer
                                )
                                onOpenInExternalPlayer?.let { openInExternalPlayer ->
                                    ControlButton(
                                        icon = Icons.AutoMirrored.Filled.OpenInNew,
                                        contentDescription = stringResource(R.string.cd_open_external_player),
                                        onClick = openInExternalPlayer,
                                        upFocusRequester = progressUpTarget,
                                        onDownKey = onMainDown,
                                        onFocused = onResetHideTimer
                                    )
                                }
                            }
                            if (PlayerControlButton.STREAM_INFO !in hiddenControls) {
                                ControlButton(
                                    icon = Icons.Default.Info,
                                    contentDescription = stringResource(R.string.cd_stream_info),
                                    onClick = {
                                        onShowStreamInfo()
                                    },
                                    focusRequester = streamInfoFocusRequester,
                                    upFocusRequester = progressUpTarget,
                                    onDownKey = onMainDown,
                                    onFocused = onResetHideTimer
                                )
                            }
                            if (!uiState.isServerStream && uiState.currentStreamUrl != null) {
                                ControlButton(
                                    icon = Icons.Default.Close,
                                    contentDescription = stringResource(R.string.player_mark_link_not_working),
                                    // Asks first, so a stray press can't drop a working link.
                                    onClick = { showMarkDeadLinkConfirm = true },
                                    upFocusRequester = progressUpTarget,
                                    onDownKey = onMainDown,
                                    onFocused = onResetHideTimer
                                )
                            }
                            if (uiState.playbackIssueReportsEnabled) {
                                ReportControlButton(
                                    reportId = uiState.playbackIssueReportId,
                                    showReportId = reportCodeVisible,
                                    onClick = onReportPlaybackIssue,
                                    enabled = uiState.playbackIssueReportStatus != PlaybackIssueReportStatus.Sending &&
                                        uiState.playbackIssueReportStatus != PlaybackIssueReportStatus.Sent,
                                    upFocusRequester = progressUpTarget,
                                    onDownKey = onMainDown,
                                    onFocused = onResetHideTimer
                                )
                            }
                        }
                    }

                    if (PlayerControlButton.MORE !in hiddenControls && !showYouTubeButton) {
                        ControlButton(
                            icon = if (uiState.showMoreDialog) Icons.AutoMirrored.Filled.KeyboardArrowLeft else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = if (uiState.showMoreDialog) stringResource(R.string.cd_close_more_actions) else stringResource(R.string.cd_more_actions),
                            onClick = onToggleMoreActions,
                            focusRequester = if (rightmostControl == PlayerControlButton.MORE) rightmostControlFocusRequester else null,
                            rightFocusRequester = if (rightmostControl == PlayerControlButton.MORE) playPauseFocusRequester else null,
                            upFocusRequester = progressUpTarget,
                            onDownKey = onMainDown,
                            onFocused = onResetHideTimer
                        )
                    }
                }

                // Subtitles and audio sit at the right end of the row, where their drawers open.
                Row(
                    horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if ((uiState.subtitleTracks.isNotEmpty() || uiState.addonSubtitles.isNotEmpty()) &&
                        PlayerControlButton.SUBTITLES !in hiddenControls
                    ) {
                        ControlButton(
                            icon = Icons.Default.ClosedCaption,
                            iconPainter = customSubtitlePainter,
                            contentDescription = stringResource(R.string.cd_subtitles),
                            onClick = onShowSubtitleDialog,
                            onLongClick = onToggleSubtitles,
                            focusRequester = if (rightmostControl == PlayerControlButton.SUBTITLES) rightmostControlFocusRequester else null,
                            rightFocusRequester = if (rightmostControl == PlayerControlButton.SUBTITLES) playPauseFocusRequester else null,
                            upFocusRequester = progressUpTarget,
                            onDownKey = onMainDown,
                            onFocused = onResetHideTimer
                        )
                    }
                    if (uiState.audioTracks.isNotEmpty() && PlayerControlButton.AUDIO !in hiddenControls) {
                        ControlButton(
                            icon = Icons.AutoMirrored.Filled.VolumeUp,
                            iconPainter = customAudioPainter,
                            contentDescription = stringResource(R.string.cd_audio_tracks),
                            onClick = onShowAudioDialog,
                            focusRequester = if (rightmostControl == PlayerControlButton.AUDIO) rightmostControlFocusRequester else null,
                            rightFocusRequester = if (rightmostControl == PlayerControlButton.AUDIO) playPauseFocusRequester else null,
                            upFocusRequester = progressUpTarget,
                            onDownKey = onMainDown,
                            onFocused = onResetHideTimer
                        )
                    }
                }

            }
            }
        }
        if (notflix) {
            NotflixPlayerStage(title = titleContent, progress = {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (!isLivePlayback) Box(Modifier.weight(1f)) { progressBarContent() }
                    timeTextContent()
                }
                }
            }, secondary = {
                NotflixPlayerActionRow(uiState, isLivePlayback, onShowPartyPanel != null, onOpenInExternalPlayer != null, partyActive,
                    actionBridge, sourceFocusRequester, progressUpTarget, onResetHideTimer, onHideControls,
                    onToggleMoreActions, onAction = { action ->
                        when (action) {
                            com.nuvio.tv.domain.model.NotflixPlayerAction.AUDIO_SUBTITLES ->
                                if (uiState.audioTracks.isNotEmpty() || uiState.serverAudioTracks.isNotEmpty()) onShowAudioDialog() else onShowSubtitleDialog()
                            com.nuvio.tv.domain.model.NotflixPlayerAction.EPISODES -> onShowEpisodesPanel()
                            com.nuvio.tv.domain.model.NotflixPlayerAction.NEXT_EPISODE -> onPlayNextEpisode()
                            com.nuvio.tv.domain.model.NotflixPlayerAction.SPEED -> onShowSpeedDialog()
                            com.nuvio.tv.domain.model.NotflixPlayerAction.NIGHT_MODE -> onToggleNightMode()
                            com.nuvio.tv.domain.model.NotflixPlayerAction.SLEEP_TIMER -> onShowSleepTimerDialog()
                            com.nuvio.tv.domain.model.NotflixPlayerAction.SOURCES -> onShowSourcesPanel()
                            com.nuvio.tv.domain.model.NotflixPlayerAction.ASPECT -> onToggleAspectRatio()
                            com.nuvio.tv.domain.model.NotflixPlayerAction.STREAM_INFO -> onShowStreamInfo()
                            com.nuvio.tv.domain.model.NotflixPlayerAction.CHAPTERS -> onShowChaptersPanel()
                            com.nuvio.tv.domain.model.NotflixPlayerAction.SKIP_SEGMENT -> onSkipIntro()
                            com.nuvio.tv.domain.model.NotflixPlayerAction.SHARPEN -> onToggleNotflixSharpen()
                            com.nuvio.tv.domain.model.NotflixPlayerAction.PARTY -> onShowPartyPanel?.invoke()
                            com.nuvio.tv.domain.model.NotflixPlayerAction.ENGINE -> showEngineSwitchConfirm = true
                            com.nuvio.tv.domain.model.NotflixPlayerAction.EXTERNAL -> onOpenInExternalPlayer?.invoke()
                            com.nuvio.tv.domain.model.NotflixPlayerAction.REPORT -> onReportPlaybackIssue()
                            com.nuvio.tv.domain.model.NotflixPlayerAction.MORE -> onToggleMoreActions()
                        }
                    }, reportCodeVisible = reportCodeVisible)
            },
                bottomModifier = Modifier.onGloballyPositioned { coordinates ->
                    val rootHeight = coordinates.findRootCoordinates().size.height
                    if (rootHeight > 0) controlsClearancePx = (rootHeight - coordinates.boundsInRoot().top + subtitleGapPx).coerceAtLeast(0f)
                }, transport = {
                    val seekEnabled = !isLivePlayback && playbackTimeline.duration > 0L
                    val transportDown = if (isLivePlayback) sourceFocusRequester else progressBarFocusRequester
                    ControlButton(icon = Icons.Default.Replay10,
                        contentDescription = stringResource(R.string.notflix_player_seek_backward, (PlayerScrubRates.STEP_SHORT_MS / 1000).toInt()),
                        onClick = onSeekBackward, enabled = seekEnabled, buttonSize = 48.dp, iconSize = 28.dp,
                        upFocusRequester = progressBarUpFocusRequester ?: FocusRequester.Cancel,
                        downFocusRequester = transportDown, onFocused = { actionBridge.rowOwnsFocus = false; onResetHideTimer() })
                    ControlButton(icon = if (uiState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        iconPainter = if (uiState.isPlaying) customPausePainter else customPlayPainter,
                        contentDescription = if (uiState.isPlaying) stringResource(R.string.cd_pause) else stringResource(R.string.cd_play),
                        onClick = onPlayPause, focusRequester = playPauseFocusRequester, buttonSize = 64.dp, iconSize = 36.dp,
                        upFocusRequester = progressBarUpFocusRequester ?: FocusRequester.Cancel,
                        downFocusRequester = transportDown, onFocused = { actionBridge.rowOwnsFocus = false; onResetHideTimer() })
                    ControlButton(icon = Icons.Default.Forward10,
                        contentDescription = stringResource(R.string.notflix_player_seek_forward, (PlayerScrubRates.STEP_SHORT_MS / 1000).toInt()),
                        onClick = onSeekForward, enabled = seekEnabled, buttonSize = 48.dp, iconSize = 28.dp,
                        upFocusRequester = progressBarUpFocusRequester ?: FocusRequester.Cancel,
                        downFocusRequester = transportDown, onFocused = { actionBridge.rowOwnsFocus = false; onResetHideTimer() })
                })
        } else {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                // The fade from the bottom reaches above the title however tall the controls are, and is already dark
                // behind it: on a bright picture the title and channel couldn't be read.
                .drawWithCache {
                    val top = -CONTROLS_FADE_LEAD.toPx()
                    val fade = Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.3f to Color.Black.copy(alpha = 0.5f),
                        1f to Color.Black.copy(alpha = 0.85f), // theme-check: ok: dark scrim over video
                        startY = top,
                        endY = size.height
                    )
                    onDrawBehind { drawRect(fade, topLeft = Offset(0f, top), size = size.copy(height = size.height - top)) }
                }
                .onGloballyPositioned { coordinates ->
                    val rootHeight = coordinates.findRootCoordinates().size.height
                    val top = coordinates.boundsInRoot().top
                    if (rootHeight > 0) {
                        controlsClearancePx = (rootHeight - top - clearanceOffsetPx).coerceAtLeast(0f)
                    }
                }
                .then(
                    if (com.nuvio.tv.youtube.LocalNuTubeUpright.current) Modifier.padding(horizontal = NuvioTheme.spacing.md, vertical = NuvioTheme.spacing.sm) // Fork: the small upright video
                    else Modifier.padding(horizontal = NuvioTheme.spacing.xxl, vertical = NuvioTheme.spacing.xl)
                )
        ) {
            titleContent()
            // nuTube: room for the name shown above a highlighted button, clear of the text over it.
            if (!com.nuvio.tv.youtube.LocalNuTubeUpright.current) Spacer(modifier = Modifier.height(if (showYouTubeButton) NuvioTheme.spacing.xl else NuvioTheme.spacing.md))
            progressBarContent()
            secondaryContent()
            if (moreVideos != null) com.nuvio.tv.youtube.NuTubePlayerRow(moreVideos, moreVideosFocus, playPauseFocusRequester, onResetHideTimer)
        }
        }
    }


    if (showEngineSwitchConfirm) {
        val targetEngine = if (uiState.internalPlayerEngine == InternalPlayerEngine.MVP_PLAYER) {
            R.string.playback_engine_exoplayer
        } else {
            R.string.playback_engine_mvplayer
        }
        ConfirmDialog(
            title = stringResource(R.string.player_engine_switch_title, stringResource(targetEngine)),
            message = stringResource(R.string.player_engine_switch_message),
            confirmLabel = stringResource(R.string.action_switch),
            onConfirm = {
                showEngineSwitchConfirm = false
                onSwitchPlayerEngine()
            },
            onDismiss = { showEngineSwitchConfirm = false }
        )
    }

    if (showMarkDeadLinkConfirm) {
        ConfirmDialog(
            title = stringResource(R.string.player_mark_dead_title),
            message = stringResource(R.string.player_mark_dead_message),
            confirmLabel = stringResource(R.string.player_mark_dead_confirm),
            onConfirm = {
                showMarkDeadLinkConfirm = false
                onMarkCurrentLinkNotWorking()
            },
            onDismiss = { showMarkDeadLinkConfirm = false }
        )
    }
}
