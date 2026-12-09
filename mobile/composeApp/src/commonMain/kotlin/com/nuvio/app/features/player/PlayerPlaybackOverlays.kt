package com.nuvio.app.features.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.p2p.P2pLoadingStatus
import com.nuvio.app.features.player.skip.NextEpisodeCard
import com.nuvio.app.features.player.skip.NextEpisodeInfo
import com.nuvio.app.features.player.skip.NotflixSkipSegmentButton
import com.nuvio.app.features.player.skip.SkipIntroButton
import com.nuvio.app.features.player.skip.SkipInterval

@Composable
internal fun BoxScope.PlayerPlaybackOverlays(
    playerControlsLocked: Boolean,
    useLegacyLayout: Boolean,
    lockedOverlayVisible: Boolean,
    showRemainingTime: Boolean = false,
    playbackSnapshot: PlayerPlaybackSnapshot,
    displayedPositionMs: Long,
    metrics: PlayerLayoutMetrics,
    horizontalSafePadding: Dp,
    onUnlock: () -> Unit,
    showOpeningOverlay: Boolean,
    backdropArtwork: String?,
    logo: String?,
    title: String,
    onBackWithProgress: () -> Unit,
    openingLoadingMessage: String?,
    p2pInitialLoadingProgress: Float?,
    showP2pRebufferStats: Boolean,
    p2pRebufferMessage: String?,
    p2pRebufferProgress: Float?,
    currentGestureFeedback: GestureFeedbackState?,
    renderedGestureFeedback: GestureFeedbackState?,
    initialLoadCompleted: Boolean,
    pausedOverlayVisible: Boolean,
    activeSkipInterval: SkipInterval?,
    skipsToPostCredits: Boolean,
    skipIntervalDismissed: Boolean,
    controlsVisible: Boolean,
    onSkipInterval: (SkipInterval) -> Unit,
    onDismissSkipInterval: () -> Unit,
    sliderEdgePadding: Dp,
    overlayBottomPadding: Dp,
    isSeries: Boolean,
    nextEpisodeInfo: NextEpisodeInfo?,
    showNextEpisodeCard: Boolean,
    nextEpisodeAutoPlaySearching: Boolean,
    nextEpisodeAutoPlaySourceName: String?,
    nextEpisodeAutoPlayCountdown: Int?,
    blurUnwatchedEpisodes: Boolean,
    onPlayNextEpisode: () -> Unit,
    onDismissNextEpisode: () -> Unit,
    errorMessage: String?,
    onDismissError: () -> Unit,
    notflix: Boolean = false,
    hideNotflixSkip: Boolean = false,
) {
    AnimatedVisibility(
        visible = playerControlsLocked && lockedOverlayVisible,
        enter = fadeIn(),
        exit = fadeOut(),
    ) {
        LockedPlayerOverlay(
            playbackSnapshot = playbackSnapshot,
            displayedPositionMs = displayedPositionMs,
            metrics = metrics,
            horizontalSafePadding = horizontalSafePadding,
            onUnlock = onUnlock,
            useLegacyLayout = useLegacyLayout,
            showRemainingTime = showRemainingTime,
            modifier = Modifier.fillMaxSize(),
        )
    }

    AnimatedVisibility(
        visible = showOpeningOverlay,
        enter = fadeIn(),
        exit = fadeOut(),
    ) {
        OpeningOverlay(
            artwork = backdropArtwork,
            logo = logo,
            title = title,
            onBack = onBackWithProgress,
            horizontalSafePadding = horizontalSafePadding,
            modifier = Modifier.fillMaxSize(),
            message = openingLoadingMessage,
            progress = p2pInitialLoadingProgress,
        )
    }

    P2pLoadingStatus(
        visible = showP2pRebufferStats && errorMessage == null,
        message = p2pRebufferMessage,
        progress = p2pRebufferProgress,
        modifier = Modifier
            .align(Alignment.Center)
            .padding(top = 58.dp),
    )

    PlayerGestureOverlay(
        currentFeedback = currentGestureFeedback,
        renderedFeedback = renderedGestureFeedback,
        useLegacyLayout = useLegacyLayout,
        horizontalSafePadding = horizontalSafePadding,
        horizontalPadding = metrics.horizontalPadding,
    )

    val showNext = showNextEpisodeCard || nextEpisodeAutoPlaySearching || nextEpisodeAutoPlayCountdown != null
    val nextCard: @Composable (Modifier) -> Unit = { modifier ->
        if (isSeries && !playerControlsLocked) {
            NextEpisodeCard(
                nextEpisode = nextEpisodeInfo,
                visible = showNext,
                isAutoPlaySearching = nextEpisodeAutoPlaySearching,
                autoPlaySourceName = nextEpisodeAutoPlaySourceName,
                autoPlayCountdownSec = nextEpisodeAutoPlayCountdown,
                blurred = blurUnwatchedEpisodes && nextEpisodeInfo?.isWatched == false,
                onPlayNext = onPlayNextEpisode,
                onDismiss = onDismissNextEpisode,
                modifier = modifier,
            )
        }
    }

    if (notflix) {
        // Above the timeline while the controls show, down in the corner once they hide (promoter 03-12).
        val bottomTarget = if (controlsVisible) overlayBottomPadding else {
            WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding() + 24.dp
        }
        val bottom by androidx.compose.animation.core.animateDpAsState(bottomTarget, label = "notflix-corner-buttons")
        Column(
            Modifier.align(Alignment.BottomEnd).padding(end = sliderEdgePadding, bottom = bottom),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!playerControlsLocked && initialLoadCompleted && !hideNotflixSkip && errorMessage == null && !(isSeries && showNext)) {
                // Notflix never stacks Skip (e.g. Skip outro) above the Next episode buttons, same as TV.
                NotflixSkipSegmentButton(
                    interval = activeSkipInterval,
                    skipsToPostCredits = skipsToPostCredits,
                    dismissed = skipIntervalDismissed,
                    onSkip = { activeSkipInterval?.let(onSkipInterval) },
                )
            }
            if (isSeries && !playerControlsLocked) {
                com.notflix.mobile.personal.NotflixNextEpisodeButtons(
                    nextEpisode = nextEpisodeInfo,
                    visible = showNext,
                    isAutoPlaySearching = nextEpisodeAutoPlaySearching,
                    autoPlayCountdownSec = nextEpisodeAutoPlayCountdown,
                    onPlayNext = onPlayNextEpisode,
                    onDismiss = onDismissNextEpisode,
                )
            }
        }
    } else if (!playerControlsLocked) {
        SkipIntroButton(
            interval = if (!initialLoadCompleted || pausedOverlayVisible) null else activeSkipInterval,
            skipsToPostCredits = skipsToPostCredits,
            dismissed = skipIntervalDismissed,
            controlsVisible = controlsVisible,
            onSkip = {
                activeSkipInterval?.let(onSkipInterval)
            },
            onDismiss = onDismissSkipInterval,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = sliderEdgePadding, bottom = overlayBottomPadding),
        )
    }

    if (!notflix) {
        nextCard(
            Modifier.align(Alignment.BottomEnd).padding(end = sliderEdgePadding, bottom = overlayBottomPadding)
        )
    }

    if (errorMessage != null) {
        ErrorModal(
            message = errorMessage,
            onDismiss = onDismissError,
        )
    }
}
