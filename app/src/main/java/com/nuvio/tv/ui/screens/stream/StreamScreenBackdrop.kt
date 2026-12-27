@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.stream

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.party.PartySource
import com.nuvio.tv.core.streams.StreamBadgeSettings
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.ui.appearance.LocalNotflixPresentation
import com.nuvio.tv.ui.screens.detail.notflixDetailScrim
import com.nuvio.tv.ui.screens.player.LoadingOverlay
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import com.nuvio.tv.mobile.behindStatusBar
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.layout.ContentScale
import coil3.request.ImageRequest
import coil3.request.crossfade
import androidx.compose.ui.platform.LocalContext
import androidx.tv.material3.ExperimentalTvMaterial3Api
import coil3.compose.AsyncImage
import com.nuvio.tv.ui.theme.NuvioTheme

/** UI seam only. The screen above retains resolution, routing, consent and lifecycle. */
@Composable
internal fun StreamScreenContent(
    uiState: StreamScreenUiState,
    onBackPress: () -> Unit,
    resumeText: String? = null,
    badgeSettings: StreamBadgeSettings = StreamBadgeSettings(),
    sharedStream: SharedStream? = null,
    partySource: PartySource? = null,
    focusedStreamIndex: Int = 0,
    shouldRestoreFocusedStream: Boolean = false,
    onRestoreFocusedStreamHandled: () -> Unit = {},
    onAddonFilterSelected: (String?) -> Unit = {},
    onRefresh: () -> Unit = {},
    onSharedStreamSelected: (Stream) -> Unit = {},
    onStreamSelected: (Stream) -> Unit = {},
    onRetry: () -> Unit = {},
    onAddAddons: () -> Unit = {},
    onExpandStreams: () -> Unit = {},
    hazeState: HazeState? = null,
    downloadSelected: Boolean = false,
    downloadSelection: Boolean = false,
    onToggleDownload: (() -> Unit)? = null,
    downloadMode: Boolean = false,
    findCopy: @Composable () -> Unit = {},
) {
    val notflix = LocalNotflixPresentation.current.active
    val showOverlay = uiState.showDirectAutoPlayOverlay || uiState.externalPlayerOverlayVisible
    val heading: @Composable (Modifier) -> Unit = { headingModifier ->
        LeftContentSection(
                title = uiState.title,
                logo = uiState.logo,
                isEpisode = uiState.isEpisode,
                season = uiState.season,
                episode = uiState.episode,
                episodeName = uiState.episodeName,
                runtime = uiState.runtime,
                genres = uiState.genres,
                year = uiState.year,
                modifier = headingModifier
            )
    }
    val left: @Composable (Modifier) -> Unit = { slotModifier ->
        if (notflix && downloadSelection) {
            Box(slotModifier) {
                heading(Modifier.fillMaxSize())
                Text(
                    stringResource(R.string.notflix_offline_choose_source),
                    modifier = Modifier.align(Alignment.BottomStart)
                )
            }
        } else if (notflix && onToggleDownload != null) {
            Box(slotModifier) {
                heading(Modifier.fillMaxSize())
                com.nuvio.tv.ui.appearance.notflix.NotflixFlatButton(
                    label = stringResource(if (downloadSelected) R.string.notflix_offline_choose_source else R.string.update_download),
                    onClick = onToggleDownload,
                    modifier = Modifier.align(Alignment.BottomStart),
                    trailing = "",
                    primary = downloadSelected,
                )
            }
        } else {
            heading(slotModifier)
        }
    }
    val right: @Composable (Modifier) -> Unit = { slotModifier ->
            RightStreamSection(
                downloadMode = downloadMode,
                isLoading = uiState.isLoading,
                resumeText = resumeText,
                error = uiState.error,
                sourceNotice = uiState.sourceNotice,
                streams = uiState.filteredStreams,
                availableAddons = uiState.availableAddons,
                sourceChips = uiState.sourceChips,
                selectedAddonFilter = uiState.selectedAddonFilter,
                showFileSizeBadges = badgeSettings.showFileSizeBadges,
                showAddonLogo = badgeSettings.showAddonLogo,
                badgePlacement = badgeSettings.badgePlacement,
                hasBadgeRules = badgeSettings.rules.hasImport,
                onAddonFilterSelected = onAddonFilterSelected,
                onRefresh = onRefresh,
                sharedStream = sharedStream,
                partySource = partySource,
                onSharedStreamSelected = onSharedStreamSelected,
                onStreamSelected = onStreamSelected,
                focusedStreamIndex = focusedStreamIndex,
                shouldRestoreFocusedStream = shouldRestoreFocusedStream,
                onRestoreFocusedStreamHandled = onRestoreFocusedStreamHandled,
                onRetry = onRetry,
                noStreamAddons = uiState.noStreamAddons,
                onAddAddons = onAddAddons,
                onExpandStreams = onExpandStreams,
                hazeState = hazeState,
                findCopy = findCopy,
                modifier = slotModifier
            )
    }
    Box(Modifier.fillMaxSize().testTag("stream_screen_content")) {
        StreamBackdrop(backdrop = uiState.backdrop ?: uiState.poster, isLoading = uiState.isLoading,
            modifier = if (!notflix && hazeState != null && uiState.autoPlayDecided && !showOverlay) {
                Modifier.hazeSource(state = hazeState)
            } else Modifier)
        if (!uiState.autoPlayDecided) {
            LoadingOverlay(visible = true, backdropUrl = uiState.backdrop ?: uiState.poster,
                logoUrl = uiState.logo, title = uiState.title,
                message = stringResource(R.string.stream_finding_source), modifier = Modifier.fillMaxSize())
        } else if (showOverlay) {
            LoadingOverlay(visible = true, backdropUrl = uiState.backdrop ?: uiState.poster,
                logoUrl = uiState.logo, title = uiState.title, message = uiState.directAutoPlayMessage,
                progress = uiState.directAutoPlayProgress, modifier = Modifier.fillMaxSize())
        } else if (notflix) {
            NotflixStreamStage(isEpisode = uiState.isEpisode, onBack = onBackPress, left = left, right = right)
        } else {
            com.nuvio.tv.mobile.MobileSourcesLayout(title = left, sources = right)
            com.nuvio.tv.mobile.MobileBackArrow(onBackPress)
        }
    }
}

@Composable
internal fun StreamBackdrop(
    backdrop: String?,
    isLoading: Boolean,
    modifier: Modifier = Modifier
) {
    val notflix = LocalNotflixPresentation.current.active
    val context = LocalContext.current
    val backgroundColor = NuvioTheme.colors.Background
    val backdropModel = remember(context, backdrop) {
        backdrop?.let { image ->
            ImageRequest.Builder(context)
                .data(image)
                .crossfade(false)
                .build()
        }
    }
    val imageAlpha by animateFloatAsState(
        targetValue = if (isLoading) 0.7f else 0.5f,
        animationSpec = tween(500),
        label = "backdrop_image_alpha"
    )

    Box(modifier = modifier
        .fillMaxSize()
        .behindStatusBar()
        .then(if (notflix) Modifier else Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen })
    ) {
        // Backdrop image
        if (backdropModel != null) {
            AsyncImage(
                model = backdropModel,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = if (notflix) 1f else imageAlpha },
                contentScale = ContentScale.Crop,
                alignment = if (notflix) androidx.compose.ui.BiasAlignment(0f, -.6f) else Alignment.TopEnd
            )
        }

        if (notflix) {
            Box(Modifier.fillMaxSize().notflixDetailScrim { 1f })
        } else StreamGradientLayer(
            bgColor = backgroundColor,
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
private fun StreamGradientLayer(
    bgColor: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .drawWithCache {
                val combinedGradient = Brush.horizontalGradient(
                    colorStops = arrayOf(
                        0.0f to bgColor,
                        0.15f to bgColor.copy(alpha = 0.85f),
                        0.30f to bgColor.copy(alpha = 0.40f),
                        0.50f to bgColor.copy(alpha = 0.15f),
                        0.70f to bgColor.copy(alpha = 0.40f),
                        0.85f to bgColor.copy(alpha = 0.85f),
                        1.0f to bgColor
                    ),
                    startX = 0f,
                    endX = size.width
                )
                onDrawBehind {
                    drawRect(brush = combinedGradient)
                }
            }
    )
}
