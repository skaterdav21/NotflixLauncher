package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.data.local.SubtitleStyleSettings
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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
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
import com.nuvio.tv.R
import com.nuvio.tv.core.party.PartyMedia
import com.nuvio.tv.core.party.PartyNotice
import com.nuvio.tv.core.party.PartySync
import com.nuvio.tv.core.player.PlayerWindowBackdrop
import com.nuvio.tv.core.player.cleanupDisplayListener
import com.nuvio.tv.core.player.clearOriginalDisplayMode
import com.nuvio.tv.core.player.restoreOriginalDisplayMode
import com.nuvio.tv.data.local.InternalPlayerEngine
import com.nuvio.tv.data.local.StreamAutoPlayMode
import com.nuvio.tv.domain.model.Subtitle
import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.mobile.mobilePlayerTap
import com.nuvio.tv.ui.screens.detail.formatPlaybackTime
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.screens.party.PartyPanel
import com.nuvio.tv.ui.screens.party.PartyStatusPill
import com.nuvio.tv.ui.theme.NuvioMotion
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.contentTextDirection
import com.nuvio.tv.ui.util.isRtlLayout
import com.nuvio.tv.ui.util.keepLtr
import com.nuvio.tv.ui.util.localizeEpisodeTitle
import com.nuvio.tv.ui.util.towardEnd
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

// From NuvioTV 1.2.0-beta.9's PlayerScreen.kt: where subtitles sit as the controls, skip button and
// post-play card come and go, and the styled subtitle layer. Kept here so PlayerScreen.kt stays small.

@Composable
internal fun SubtitleLiftEffect(
    viewModel: PlayerViewModel,
    selectedSubtitleTrackIndex: Int,
    selectedAddonSubtitle: Subtitle?,
    renderedSubtitleStyle: SubtitleStyleSettings,
    subtitleTextMetrics: SubtitleTextMetrics?,
    previewConfiguredSubtitlePosition: Boolean,
    playerControlsVisible: Boolean,
    isPlaying: Boolean,
    subtitleControlsClearancePx: Float,
    progressBarSubtitleClearancePx: Float,
    controlsTitleRightPx: Float,
    fallbackSubtitleLiftPx: Float,
    skipButtonActuallyVisible: Boolean,
    skipClearancePx: FloatState,
    postPlayVisible: Boolean,
    postPlayClearancePx: Float,
    seekOverlayVisible: Boolean,
    seekClearancePx: Float,
    onSubtitleLiftChanged: (Float) -> Unit
) {
    val latestOnSubtitleLiftChanged by rememberUpdatedState(onSubtitleLiftChanged)
    val subtitleCueState by viewModel.controller.subtitleCueTracker.state.collectAsState()
    val prescannedSubtitleTexts by viewModel.controller.subtitleCueTracker.prescannedTexts.collectAsState()
    val styledSubtitleTypeface = rememberSubtitleTypeface(renderedSubtitleStyle.fontId)
    val measuredSubtitleTextMetrics = remember(
        subtitleTextMetrics,
        renderedSubtitleStyle.usesStyledRenderer,
        styledSubtitleTypeface
    ) {
        subtitleTextMetrics?.let { metrics ->
            if (renderedSubtitleStyle.usesStyledRenderer) metrics.forStyledRenderer(styledSubtitleTypeface) else metrics
        }
    }
    val subtitleWidthKey = listOf(selectedSubtitleTrackIndex, selectedAddonSubtitle, measuredSubtitleTextMetrics)
    var widestSubtitleBlockPx by remember(subtitleWidthKey) { mutableStateOf<Float?>(null) }
    val subtitleMeasurePaint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
    LaunchedEffect(subtitleWidthKey, prescannedSubtitleTexts) {
        val metrics = measuredSubtitleTextMetrics ?: return@LaunchedEffect
        val texts = prescannedSubtitleTexts
        val widest = withContext(Dispatchers.Default) {
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            texts.maxOfOrNull { measureSubtitleBlockPx(paint, it, metrics) }
        } ?: return@LaunchedEffect
        widestSubtitleBlockPx = maxOf(widestSubtitleBlockPx ?: 0f, widest)
    }
    LaunchedEffect(subtitleWidthKey, subtitleCueState) {
        val metrics = measuredSubtitleTextMetrics ?: return@LaunchedEffect
        if (!subtitleCueState.visible) return@LaunchedEffect
        val width = if (subtitleCueState.hasBitmap) {
            Float.MAX_VALUE
        } else {
            measureSubtitleBlockPx(subtitleMeasurePaint, subtitleCueState.text, metrics)
        }
        widestSubtitleBlockPx = maxOf(widestSubtitleBlockPx ?: 0f, width)
    }
    val subtitleTitleMarginPx = with(LocalDensity.current) { SUBTITLE_TITLE_MARGIN.toPx() }
    val subtitleClearsControlsTitle = measuredSubtitleTextMetrics?.let {
        subtitleClearsTitle(widestSubtitleBlockPx, it.centerXPx, controlsTitleRightPx, subtitleTitleMarginPx)
    } == true
    val effectiveControlsClearancePx = effectiveSubtitleControlsClearancePx(
        fullClearancePx = subtitleControlsClearancePx,
        progressBarClearancePx = progressBarSubtitleClearancePx,
        clearsTitle = subtitleClearsControlsTitle
    )
    var heldControlsClearancePx by remember { mutableFloatStateOf(0f) }
    val controlsClearanceMeasured = playerControlsVisible && subtitleControlsClearancePx > 0f
    LaunchedEffect(controlsClearanceMeasured, effectiveControlsClearancePx) {
        heldControlsClearancePx = if (controlsClearanceMeasured) {
            maxOf(heldControlsClearancePx, effectiveControlsClearancePx)
        } else {
            0f
        }
    }
    val targetSubtitleLiftPx = computeSubtitleLiftPx(
        previewConfiguredPosition = previewConfiguredSubtitlePosition,
        controlsVisible = controlsClearanceMeasured,
        controlsClearancePx = maxOf(heldControlsClearancePx, effectiveControlsClearancePx),
        fallbackControlsLiftPx = fallbackSubtitleLiftPx,
        skipVisible = skipButtonActuallyVisible,
        skipClearancePx = skipClearancePx.floatValue,
        postPlayVisible = postPlayVisible,
        postPlayClearancePx = postPlayClearancePx,
        seekVisible = seekOverlayVisible,
        seekClearancePx = seekClearancePx
    )
    var subtitleLiftPx by remember { mutableFloatStateOf(0f) }
    var pendingDropCueVersion by remember { mutableStateOf<Long?>(null) }
    var subtitleDropTimedOut by remember { mutableStateOf(false) }
    var controlsHideAnimationFinished by remember { mutableStateOf(false) }
    LaunchedEffect(playerControlsVisible) {
        controlsHideAnimationFinished = false
        if (!playerControlsVisible) {
            delay(PLAYER_CONTROLS_FADE_DURATION_MS.toLong())
            controlsHideAnimationFinished = true
        }
    }
    val applySubtitleLiftImmediately = shouldApplySubtitleLiftImmediately(
        isPlaying = isPlaying,
        previewConfiguredPosition = previewConfiguredSubtitlePosition,
        controlsVisible = playerControlsVisible || !controlsHideAnimationFinished
    )
    LaunchedEffect(
        targetSubtitleLiftPx,
        subtitleCueState,
        applySubtitleLiftImmediately,
        subtitleDropTimedOut
    ) {
        val decision = nextSubtitleLift(
            targetLiftPx = targetSubtitleLiftPx,
            appliedLiftPx = subtitleLiftPx,
            cueVersion = subtitleCueState.version,
            cueVisible = subtitleCueState.visible,
            applyImmediately = applySubtitleLiftImmediately,
            pendingDropCueVersion = pendingDropCueVersion,
            dropTimedOut = subtitleDropTimedOut
        )
        subtitleLiftPx = decision.appliedLiftPx
        latestOnSubtitleLiftChanged(decision.appliedLiftPx)
        pendingDropCueVersion = decision.pendingDropCueVersion
        if (decision.pendingDropCueVersion == null) subtitleDropTimedOut = false
    }
    LaunchedEffect(pendingDropCueVersion) {
        if (pendingDropCueVersion != null) {
            delay(SUBTITLE_LIFT_DROP_TIMEOUT_MS)
            subtitleDropTimedOut = true
        }
    }
}

@Composable
internal fun StyledSubtitleOverlayHost(
    viewModel: PlayerViewModel,
    style: SubtitleStyleSettings,
    textSizePx: Float,
    liftPx: Float,
    modifier: Modifier = Modifier
) {
    val styledSubtitleCues by viewModel.controller.styledSubtitles.cues.collectAsState()
    StyledSubtitleOverlay(
        cues = styledSubtitleCues,
        style = style,
        textSizePx = textSizePx,
        liftPx = liftPx,
        modifier = modifier
    )
}

