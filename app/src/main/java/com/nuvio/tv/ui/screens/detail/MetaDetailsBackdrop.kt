package com.nuvio.tv.ui.screens.detail
import androidx.compose.ui.platform.testTag

import com.nuvio.tv.mobile.MobileDetailPicture
import com.nuvio.tv.mobile.MobileDetailShade
import com.nuvio.tv.mobile.mobileScrollX
import com.nuvio.tv.mobile.rememberBackdropFocusState
import com.nuvio.tv.mobile.rememberIsMobileView
import com.nuvio.tv.mobile.mobileTap
import com.nuvio.tv.ui.navigation.LocalDetailChildOverlayVisible
import com.nuvio.tv.ui.theme.NuvioTheme
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.draw.drawWithCache
import com.nuvio.tv.ui.components.BackgroundTrailerRequestEffect
import com.nuvio.tv.core.player.LocalBackgroundTrailerController
import com.nuvio.tv.core.player.BackgroundTrailerRequest
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.runtime.State
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.lazy.items
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import com.nuvio.tv.ui.components.TrailerPlayer
import kotlinx.coroutines.flow.first

internal enum class PeopleSectionTab {
    CAST,
    RATINGS,
    MORE_LIKE_THIS,
    TRAILER,
    COLLECTION
}

internal data class PeopleTabItem(
    val tab: PeopleSectionTab,
    val label: String,
    val focusRequester: FocusRequester
)

@Composable
internal fun PlaybackHandoffBackdrop(backdropUrl: String?) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        if (!backdropUrl.isNullOrBlank()) {
            val context = LocalContext.current
            val density = LocalDensity.current
            val configuration = LocalConfiguration.current
            val widthPx = remember(configuration, density) {
                with(density) { configuration.screenWidthDp.dp.roundToPx() }
            }
            val heightPx = remember(configuration, density) {
                with(density) { configuration.screenHeightDp.dp.roundToPx() }
            }
            val request = remember(context, backdropUrl, widthPx, heightPx) {
                ImageRequest.Builder(context)
                    .data(backdropUrl)
                    .crossfade(false)
                    .size(width = widthPx, height = heightPx)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopEnd
            )
        }
    }
}

/**
 * Fades the rows below the hero item while a full-screen trailer plays. On screens
 * taller than the hero (lower-density TV boxes) the next row would otherwise sit over
 * the trailer.
 */
internal fun Modifier.fadeBelowHero(
    listState: LazyListState,
    alpha: State<Float>
): Modifier = drawWithCache {
    val layerPaint = Paint()
    onDrawWithContent {
        val belowHeroAlpha = alpha.value
        if (belowHeroAlpha >= 1f) {
            drawContent()
            return@onDrawWithContent
        }
        val heroBottom = listState.layoutInfo.visibleItemsInfo
            .firstOrNull { it.key == "hero" }
            ?.let { (it.offset + it.size).toFloat() }
            ?: 0f
        clipRect(bottom = heroBottom) { this@onDrawWithContent.drawContent() }
        if (belowHeroAlpha > 0f) {
            layerPaint.alpha = belowHeroAlpha
            drawContext.canvas.saveLayer(Rect(0f, heroBottom, size.width, size.height), layerPaint)
            clipRect(top = heroBottom) { this@onDrawWithContent.drawContent() }
            drawContext.canvas.restore()
        }
    }
}

@Composable
internal fun BackdropLayer(
    backdropRequest: ImageRequest,
    heroBackdropRequest: ImageRequest? = null,
    trailerUrl: String?,
    trailerAudioUrl: String?,
    isTrailerPlaying: Boolean,
    isBackgroundTrailerPlaying: Boolean,
    pauseBackgroundTrailerOnScroll: Boolean,
    isTrailerPaused: Boolean = false,
    showTrailerControls: Boolean,
    trailerSeekToken: Int,
    trailerSeekDeltaMs: Long,
    onTrailerControlKey: (keyCode: Int, action: Int, repeatCount: Int) -> Boolean,
    onTrailerProgressChanged: (Long, Long) -> Unit,
    onTrailerEnded: () -> Unit,
    isScrolledPastHero: Boolean,
    pageScroll: () -> Int = { 0 },
    leftGradient: ImageBitmap,
    bottomGradient: ImageBitmap,
) {
    val notflix = com.nuvio.tv.ui.appearance.LocalNotflixPresentation.current.active
    var showHeroBackdropUnderlay by remember(heroBackdropRequest, backdropRequest) {
        mutableStateOf(heroBackdropRequest != null)
    }
    // Upright, the picture stands at the top of the page and moves up with it, so it needn't dim once the page is scrolled.
    val upright = rememberIsMobileView()
    val pictureDims = isScrolledPastHero && !upright
    val focus = rememberBackdropFocusState(if (upright) backdropRequest.data as? String else null)
    val isBackgroundTrailerPaused =
        isBackgroundTrailerPlaying && pauseBackgroundTrailerOnScroll && isScrolledPastHero
    val isBackgroundTrailerVisible = isBackgroundTrailerPlaying && !isBackgroundTrailerPaused
    val isTrailerPlaybackPaused =
        isTrailerPaused || isBackgroundTrailerPaused || LocalDetailChildOverlayVisible.current
    // Keep the backdrop until the trailer has a frame to show; the request alone can be many
    // seconds ahead of it while the stream is fetched and buffered.
    // Keyed on "any trailer playing" rather than the individual modes: switching between the
    // background and full-screen trailer keeps the same player running, so no new first frame
    // arrives and resetting here would leave the gradient and backdrop stuck on screen.
    val isAnyTrailerPlaying = isTrailerPlaying || isBackgroundTrailerPlaying
    val backgroundTrailerController = LocalBackgroundTrailerController.current
    var isTrailerRendered by remember(isAnyTrailerPlaying, trailerUrl) {
        mutableStateOf(isAnyTrailerPlaying && backgroundTrailerController?.isRendering(trailerUrl) == true)
    }
    val isTrailerShown = isTrailerRendered ||
        (isAnyTrailerPlaying && backgroundTrailerController?.isRendering(trailerUrl) == true)
    val backdropAlphaState = animateFloatAsState(
        targetValue = when {
            isTrailerPlaying && isTrailerShown -> 0f
            isBackgroundTrailerVisible && isTrailerShown -> 0f
            pictureDims -> 0.15f
            else -> 1f
        },
        animationSpec = tween(durationMillis = if (isScrolledPastHero) 220 else 280),
        label = "backdropFade"
    )
    val trailerAlphaState = animateFloatAsState(
        targetValue = when {
            isTrailerPlaying -> 1f
            !isBackgroundTrailerVisible -> 0f
            isScrolledPastHero -> 0.15f
            else -> 1f
        },
        animationSpec = tween(durationMillis = if (isScrolledPastHero) 220 else 280),
        label = "trailerFade"
    )
    val gradientAlphaState = animateFloatAsState(
        targetValue = if ((isTrailerPlaying && isTrailerShown) || pictureDims) 0f else 1f,
        animationSpec = tween(durationMillis = if (isScrolledPastHero) 220 else 280),
        label = "gradientFade"
    )
    Box(modifier = Modifier.fillMaxSize()) {
        // Show hero backdrop from previous screen as persistent underlay
        // to prevent flash/re-render during navigation transition
        if (upright) {
            val visible = { backdropAlphaState.value }
            // The one from the page before stays until this one is framed.
            if (heroBackdropRequest != null && (showHeroBackdropUnderlay || !focus.isResolved)) {
                MobileDetailPicture(heroBackdropRequest, visible = visible, scroll = pageScroll)
            }
            MobileDetailPicture(backdropRequest, focus, visible, pageScroll, onLoaded = { showHeroBackdropUnderlay = false })
        } else if (showHeroBackdropUnderlay && heroBackdropRequest != null) {
            AsyncImage(
                model = heroBackdropRequest,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = backdropAlphaState.value
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    },
                contentScale = ContentScale.Crop,
                alignment = if (notflix) androidx.compose.ui.BiasAlignment(0f, -.6f) else Alignment.TopEnd
            )
        }
        if (!upright) AsyncImage(
            model = backdropRequest,
            contentDescription = null,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = backdropAlphaState.value
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                },
            onSuccess = { showHeroBackdropUnderlay = false },
            contentScale = ContentScale.Crop,
            alignment = if (notflix) androidx.compose.ui.BiasAlignment(0f, -.6f) else Alignment.TopEnd
        )
        if (backgroundTrailerController != null) {
            val trailerOwner = remember { "details_backdrop_${System.identityHashCode(Any())}" }
            val latestOnTrailerEnded by rememberUpdatedState(onTrailerEnded)
            val latestOnTrailerProgressChanged by rememberUpdatedState(onTrailerProgressChanged)
            val latestOnTrailerControlKey by rememberUpdatedState(onTrailerControlKey)
            val request = if (isAnyTrailerPlaying && trailerUrl != null) {
                BackgroundTrailerRequest(
                    videoUrl = trailerUrl,
                    audioUrl = trailerAudioUrl,
                    isPaused = isTrailerPlaybackPaused,
                    cropToFill = isBackgroundTrailerPlaying,
                    autoCropLetterbox = isBackgroundTrailerPlaying,
                    seekRequestToken = if (showTrailerControls) trailerSeekToken else 0,
                    seekDeltaMs = if (showTrailerControls) trailerSeekDeltaMs else 0L,
                    alpha = { trailerAlphaState.value },
                    onEnded = { latestOnTrailerEnded() },
                    onFirstFrameRendered = { isTrailerRendered = true },
                    onProgressChanged = { position, duration -> latestOnTrailerProgressChanged(position, duration) },
                    onRemoteKey = { keyCode, action, repeatCount -> latestOnTrailerControlKey(keyCode, action, repeatCount) }
                )
            } else {
                null
            }
            BackgroundTrailerRequestEffect(
                controller = backgroundTrailerController,
                owner = trailerOwner,
                request = request
            )
        } else {
            TrailerPlayer(
                trailerUrl = trailerUrl,
                trailerAudioUrl = trailerAudioUrl,
                isPlaying = isTrailerPlaying || isBackgroundTrailerPlaying,
                isPaused = isTrailerPlaybackPaused,
                seekRequestToken = if (showTrailerControls) trailerSeekToken else 0,
                seekDeltaMs = if (showTrailerControls) trailerSeekDeltaMs else 0L,
                onRemoteKey = onTrailerControlKey,
                onProgressChanged = onTrailerProgressChanged,
                onEnded = onTrailerEnded,
                onError = onTrailerEnded,
                onFirstFrameRendered = { isTrailerRendered = true },
                cropToFill = isBackgroundTrailerPlaying,
                autoCropLetterbox = isBackgroundTrailerPlaying,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = if (isAnyTrailerPlaying) trailerAlphaState.value else 1f
                    }
            )
        }
        if (notflix) {
            Box(Modifier.fillMaxSize().notflixDetailScrim { gradientAlphaState.value })
        } else if (upright) {
            MobileDetailShade({ gradientAlphaState.value }, pageScroll)
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        onDrawBehind {
                            if (gradientAlphaState.value > 0f) {
                                val srcWidth = kotlin.math.ceil(leftGradient.width * LEFT_GRADIENT_FADE_FRACTION).toInt()
                                    .coerceIn(1, leftGradient.width)
                                val dstWidth = kotlin.math.ceil(size.width * srcWidth / leftGradient.width).toInt()
                                val rtl = layoutDirection == LayoutDirection.Rtl
                                drawImage(
                                    leftGradient,
                                    srcOffset = androidx.compose.ui.unit.IntOffset(
                                        if (rtl) leftGradient.width - srcWidth else 0,
                                        0
                                    ),
                                    srcSize = androidx.compose.ui.unit.IntSize(srcWidth, leftGradient.height),
                                    dstOffset = androidx.compose.ui.unit.IntOffset(
                                        if (rtl) size.width.toInt() - dstWidth else 0,
                                        0
                                    ),
                                    dstSize = androidx.compose.ui.unit.IntSize(dstWidth, size.height.toInt()),
                                    alpha = gradientAlphaState.value,
                                    filterQuality = androidx.compose.ui.graphics.FilterQuality.Low
                                )
                            }
                        }
                    }
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
internal fun PeopleSectionTabs(
    activeTab: PeopleSectionTab,
    tabs: List<PeopleTabItem>,
    tabsCanFocus: Boolean = true,
    upFocusRequester: FocusRequester? = null,
    ratingsDownFocusRequester: FocusRequester? = null,
    onTabFocused: (PeopleSectionTab) -> Unit
) {
    val defaultRequester = tabs.first().focusRequester
    val restorerRequester = tabs.firstOrNull { it.tab == activeTab }?.focusRequester ?: defaultRequester

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 20.dp, start = com.nuvio.tv.mobile.mobileDp(NuvioTheme.spacing.xxxl, 16.dp), end = com.nuvio.tv.mobile.mobileDp(NuvioTheme.spacing.xxxl, 16.dp)),
        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
    ) {
        @Composable
        fun androidx.compose.foundation.layout.RowScope.renderTabs(items: List<PeopleTabItem>) {
            items.forEachIndexed { index, item ->
                if (index > 0) {
                    Spacer(
                        modifier = Modifier
                            .padding(horizontal = 10.dp)
                            .width(1.dp)
                            .height(16.dp)
                            .background(NuvioTheme.colors.TextPrimary.copy(alpha = 0.45f))
                    )
                }

                PeopleSectionTabButton(
                    label = item.label,
                    selected = activeTab == item.tab,
                    canFocus = tabsCanFocus,
                    focusRequester = item.focusRequester,
                    activeFocusRequester = if (activeTab != item.tab) restorerRequester else null,
                    upFocusRequester = upFocusRequester,
                    downFocusRequester = if (item.tab == PeopleSectionTab.RATINGS) ratingsDownFocusRequester else null,
                    onFocused = { onTabFocused(item.tab) }
                )
            }
        }

        Row(
            modifier = Modifier.mobileScrollX(), // Scrolls sideways in the mobile view
            verticalAlignment = Alignment.CenterVertically,
        ) {
            renderTabs(tabs)
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun PeopleSectionTabButton(
    label: String,
    selected: Boolean,
    canFocus: Boolean = true,
    focusRequester: FocusRequester,
    activeFocusRequester: FocusRequester? = null,
    upFocusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null,
    onFocused: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }

    LaunchedEffect(isFocused, selected) {
        if (isFocused && !selected && activeFocusRequester != null) {
            runCatching { activeFocusRequester.requestFocus() }
        }
    }

    Card(
        onClick = onFocused,
        modifier = Modifier
            .mobileTap(onFocused) // A finger tap on a tab
            .focusRequester(focusRequester)
            .focusProperties {
                this.canFocus = canFocus
                if (upFocusRequester != null) {
                    up = upFocusRequester
                }
                if (downFocusRequester != null) {
                    down = downFocusRequester
                }
            }
            .onFocusChanged { state ->
                val focusedNow = state.isFocused
                isFocused = focusedNow
                if (focusedNow) {
                    onFocused()
                }
            }
            .semantics {
                role = Role.Tab
                this.selected = selected
            },
        colors = CardDefaults.colors(
            containerColor = Color.Transparent,
            focusedContainerColor = Color.Transparent
        ),
        border = CardDefaults.border(
            focusedBorder = Border(
                border = BorderStroke(NuvioTheme.spacing.none, Color.Transparent),
                shape = RoundedCornerShape(NuvioTheme.radii.xl)
            )
        ),
        scale = CardDefaults.scale(focusedScale = 1.03f)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleLarge,
            color = when {
                isFocused -> NuvioTheme.colors.TextPrimary
                selected -> NuvioTheme.colors.TextPrimary.copy(alpha = 0.92f)
                else -> NuvioTheme.colors.TextPrimary.copy(alpha = 0.55f)
            },
            modifier = Modifier.padding(horizontal = NuvioTheme.spacing.xxs, vertical = NuvioTheme.spacing.xxs)
        )
    }
}
