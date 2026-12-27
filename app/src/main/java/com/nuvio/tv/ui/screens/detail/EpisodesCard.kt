package com.nuvio.tv.ui.screens.detail

import com.nuvio.tv.ui.components.nuvioTileRing
import com.nuvio.tv.ui.util.toAbsoluteAlignment
import com.nuvio.tv.mobile.mobileHold
import com.nuvio.tv.core.util.formatRuntimeMinutes
import android.view.KeyEvent as AndroidKeyEvent
import com.nuvio.tv.ui.theme.NuvioPrimitives
import kotlinx.coroutines.delay
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.tv.core.util.parseEpisodeReleaseLocalDate
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.imageLoader
import coil3.memory.MemoryCache
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.request.transformations
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.Video
import com.nuvio.tv.ui.components.FocusMarqueeText
import com.nuvio.tv.ui.components.ImdbRatingSourceLabel
import com.nuvio.tv.ui.components.LightweightCard
import com.nuvio.tv.ui.components.RewatchMarker
import com.nuvio.tv.ui.components.WatchedMarker
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.domain.model.CardDepthSurface
import com.nuvio.tv.ui.components.LocalCardDepthStyle
import com.nuvio.tv.ui.components.nuvioCardDepth
import android.text.format.DateFormat
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import java.util.Locale
import com.nuvio.tv.ui.util.contentTextDirection
import com.nuvio.tv.ui.util.localizeEpisodeTitle
import com.nuvio.tv.ui.util.rememberLongPressKeyTracker
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.nuvio.tv.core.util.parseEpisodeReleaseInstant

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun EpisodeCard(
    episode: Video,
    watchProgress: com.nuvio.tv.domain.model.WatchProgress? = null,
    imdbRating: Double? = null,
    isMarkedWatched: Boolean = false,
    isMarkedRewatched: Boolean = false,
    blurUnwatched: Boolean = false,
    suppressMarquee: Boolean = false,
    cardMetrics: EpisodeCardMetrics,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    upFocusRequester: FocusRequester? = null,
    panelLeftFocusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null,
    focusRequester: FocusRequester,
    isFocusEnabled: Boolean = true,
    onFocused: (() -> Unit)? = null,
    onFocusRestored: (() -> Unit)? = null
) {
    val verticalPanel = com.nuvio.tv.ui.appearance.LocalNotflixPresentation.current.active
    val context = LocalContext.current
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val formattedDate = remember(episode.released) {
        episode.released?.let(::formatEpisodeCardDate).orEmpty()
    }
    val runtimeLabel = remember(episode.runtime) {
        episode.runtime?.takeIf { it > 0 }?.let(::formatEpisodeRuntime)
    }
    val ratingLabel = remember(imdbRating) {
        imdbRating?.takeIf { it > 0.0 }?.let { String.format(Locale.US, "%.1f", it) }
    }
    val description = remember(episode.overview) { episode.overview?.trim().orEmpty() }
    val isWatched = remember(watchProgress, isMarkedWatched) { watchProgress?.isCompleted() == true || isMarkedWatched }
    val shouldBlur = remember(blurUnwatched, isWatched) { blurUnwatched && !isWatched }
    val progressPercent = remember(watchProgress) { watchProgress?.progressPercentage ?: 0f }
    val showProgress = remember(watchProgress) { watchProgress?.isInProgress() == true }
    val showCompletedBadge = isWatched
    // The check marks any watched episode. The R beside it is the rewatch marker and only appears
    // when the running session has covered this exact episode.
    val showRewatchBadge = showCompletedBadge && isMarkedRewatched
    val showNotStartedBadge = !showCompletedBadge && !showProgress
    val releaseAt = remember(episode.released) { parseEpisodeReleaseInstant(episode.released)?.toEpochMilli() }
    var beforeRelease by remember(releaseAt) {
        mutableStateOf(releaseAt != null && System.currentTimeMillis() < releaseAt)
    }
    val isUnavailable = episode.available == false || beforeRelease
    if (episode.available != false && beforeRelease && releaseAt != null) {
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(lifecycle, releaseAt) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                delay(releaseAt - System.currentTimeMillis())
                beforeRelease = false
            }
        }
    }
    val cardBgColor = NuvioTheme.colors.BackgroundCard
    val isFocusedState = remember { mutableStateOf(false) }
    var isFocused by isFocusedState
    var longPressTriggered by remember { mutableStateOf(false) }
    val longPressKeyTracker = rememberLongPressKeyTracker()
    val shape = remember(cardMetrics.cornerRadius) { RoundedCornerShape(cardMetrics.cornerRadius) }
    val cardDepthStyle = LocalCardDepthStyle.current
    val thumbnailWidthPx = remember(cardMetrics.cardWidth, density) {
        with(density) { (if (verticalPanel) 104.dp else cardMetrics.cardWidth).roundToPx() }
    }
    val thumbnailHeightPx = remember(cardMetrics.cardHeight, density) {
        with(density) { (if (verticalPanel) 58.dp else cardMetrics.cardHeight).roundToPx() }
    }
    val typography = MaterialTheme.typography
    val episodeBadgeStyle = remember(typography, cardMetrics) {
        typography.labelSmall.copy(
            fontWeight = FontWeight.SemiBold,
            letterSpacing = cardMetrics.episodeBadgeLetterSpacing,
            color = Color.White.copy(alpha = 0.9f)
        )
    }
    val titleStyle = remember(typography, cardMetrics) {
        typography.titleMedium.copy(
            fontWeight = FontWeight.ExtraBold,
            lineHeight = cardMetrics.titleLineHeight,
            shadow = Shadow(
                color = Color.Black,
                offset = Offset(0f, 1f),
                blurRadius = 1f
            )
        )
    }
    val descriptionStyle = remember(typography, cardMetrics) {
        typography.bodySmall.copy(
            color = Color.White.copy(alpha = 0.9f),
            lineHeight = cardMetrics.descriptionLineHeight,
            shadow = Shadow(
                color = Color.Black,
                offset = Offset(0f, 1f),
                blurRadius = 1f
            )
        )
    }
    val textSecondary = NuvioTheme.colors.TextSecondary
    val metaLabelStyle = remember(typography, textSecondary) {
        typography.labelSmall.copy(color = textSecondary)
    }
    val ratingStyle = remember(typography) {
        typography.labelSmall.copy(
            color = NuvioPrimitives.imdb,
            fontWeight = FontWeight.SemiBold
        )
    }
    val badgeBgColor = remember { Color.Black.copy(alpha = 0.42f) }
    val badgeShape = remember(cardMetrics.episodeBadgeCornerRadius) { RoundedCornerShape(cardMetrics.episodeBadgeCornerRadius) }
    val progressBgColor = remember { Color.Black.copy(alpha = 0.45f) }
    val notStartedBadgeColor = remember(textSecondary) { textSecondary.copy(alpha = 0.9f) }
    val thumbnailRequest = remember(context, episode.thumbnail, thumbnailWidthPx, thumbnailHeightPx, shouldBlur) {
        ImageRequest.Builder(context)
            .data(episode.thumbnail)
            .crossfade(true)
            .size(width = thumbnailWidthPx, height = thumbnailHeightPx)
            .apply {
                if (shouldBlur) {
                    transformations(com.nuvio.tv.ui.util.BlurTransformation())
                }
            }
            .build()
    }
    val overlayBackdropUrl = remember(episode.thumbnail) {
        episodeOverlayBackdropUrl(episode.thumbnail)
    }
    val overlayBackdropWidthPx = remember(configuration, density) {
        with(density) { configuration.screenWidthDp.dp.roundToPx() }
    }
    val overlayBackdropHeightPx = remember(configuration, density) {
        with(density) { configuration.screenHeightDp.dp.roundToPx() }
    }
    val imageLoader = context.imageLoader
    val overlayPrefetchUrl = remember(episode.thumbnail, shouldBlur) {
        if (shouldBlur) {
            episode.thumbnail?.takeIf { it.isNotBlank() }
        } else {
            overlayBackdropUrl
        }
    }
    LaunchedEffect(
        isFocused,
        overlayPrefetchUrl,
        overlayBackdropWidthPx,
        overlayBackdropHeightPx,
        shouldBlur
    ) {
        if (!isFocused) return@LaunchedEffect
        val url = overlayPrefetchUrl ?: return@LaunchedEffect
        if (overlayBackdropWidthPx <= 0 || overlayBackdropHeightPx <= 0) return@LaunchedEffect
        delay(EPISODE_OVERLAY_PREFETCH_DELAY_MS)
        val (decodeWidthPx, decodeHeightPx) = episodeOverlayBackdropDecodeSize(
            overlayBackdropWidthPx,
            overlayBackdropHeightPx,
            shouldBlur
        )
        val cacheKey = episodeOverlayBackdropMemoryCacheKey(
            url,
            decodeWidthPx,
            decodeHeightPx,
            shouldBlur
        )
        if (imageLoader.memoryCache?.get(MemoryCache.Key(cacheKey)) != null) return@LaunchedEffect
        imageLoader.enqueue(
            episodeOverlayBackdropRequest(
                context,
                url,
                overlayBackdropWidthPx,
                overlayBackdropHeightPx,
                blur = shouldBlur
            )
        )
    }
    val strEpisode = stringResource(R.string.episodes_episode)
    val strUnavailable = stringResource(R.string.episodes_unavailable)
    val episodeCode = remember(episode.episode, strEpisode) {
        val prefix = strEpisode.uppercase(Locale.getDefault())
        episode.episode?.let { number -> "$prefix $number" } ?: prefix
    }

    val primaryColor = NuvioTheme.colors.Secondary
    val textPrimary = NuvioTheme.colors.TextPrimary

    LightweightCard(
        onClick = {
            if (longPressTriggered) {
                longPressTriggered = false
            } else {
                onClick()
            }
        },
        modifier = Modifier
            .width(cardMetrics.cardWidth)
            .then(if (verticalPanel) Modifier.testTag("notflix-detail-episode-${episode.id}") else Modifier)
            .mobileHold(onLongPress)
            .focusRequester(focusRequester)
            .onFocusChanged {
                isFocused = it.isFocused
                if (it.isFocused) {
                    onFocused?.invoke()
                    onFocusRestored?.invoke()
                }
            }
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                if (native.action == AndroidKeyEvent.ACTION_DOWN) {
                    if (native.keyCode == AndroidKeyEvent.KEYCODE_MENU) {
                        longPressTriggered = true
                        onLongPress()
                        return@onPreviewKeyEvent true
                    }
                }
                if (longPressKeyTracker.handle(native, ::isSelectKey) {
                        longPressTriggered = true
                        onLongPress()
                    }
                ) {
                    if (native.action == AndroidKeyEvent.ACTION_UP) {
                        longPressTriggered = false
                    }
                    return@onPreviewKeyEvent true
                }
                if (native.action == AndroidKeyEvent.ACTION_UP &&
                    longPressTriggered &&
                    (isSelectKey(native.keyCode) || native.keyCode == AndroidKeyEvent.KEYCODE_MENU)
                ) {
                    longPressTriggered = false
                    return@onPreviewKeyEvent true
                }
                false
            }
            .focusProperties {
                canFocus = isFocusEnabled
                if (verticalPanel) {
                    left = panelLeftFocusRequester ?: FocusRequester.Default
                    right = FocusRequester.Cancel
                }
                if (upFocusRequester != null) {
                    up = upFocusRequester
                }
                if (downFocusRequester != null) {
                    down = downFocusRequester
                }
            },
        shape = shape,
        containerColor = Color.Transparent,
        focusedBorder = nuvioTileRing(shape)
    ) {
        if (verticalPanel) {
            NotflixEpisodeVisual(image = thumbnailRequest, title = episode.title.localizeEpisodeTitle(context),
                episodeNumber = episode.episode, date = formattedDate, runtime = runtimeLabel, rating = ratingLabel,
                watched = isWatched, unavailable = strUnavailable.takeIf { isUnavailable },
                showProgress = showProgress, progress = progressPercent)
        } else {
        Box(
            modifier = Modifier
                .width(cardMetrics.cardWidth)
                .height(cardMetrics.cardHeight)
                .clip(shape)
                .nuvioCardDepth(
                    shape = shape,
                    surface = CardDepthSurface.EPISODE_CARDS,
                    style = cardDepthStyle,
                    fallbackBorderAlpha = 0.12f
                )
        ) {
            val bgPainter = remember(cardBgColor) { androidx.compose.ui.graphics.painter.ColorPainter(cardBgColor) }
            AsyncImage(
                model = thumbnailRequest,
                // The card announces the episode title through FocusMarqueeText below, so the
                // artwork must not repeat it.
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds()

                    //Gradient for text legibility
                    .drawWithCache {
                        // Floor-fade text-protection scrim across the whole card: fully transparent
                        // over the artwork up top, easing in gradually (no abrupt onset, which banded
                        // into a visible "line" over smooth/blurred thumbnails) and ramping to ~95%
                        // black in the bottom strip where the text sits. The scrim — not the shadow —
                        // carries legibility (WCAG 3:1 title / ~4.5:1 description).
                        val localBrush = Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to Color.Transparent,
                                0.20f to Color.Black.copy(alpha = 0.04f),
                                0.38f to Color.Black.copy(alpha = 0.26f),
                                0.54f to Color.Black.copy(alpha = 0.56f),
                                0.70f to Color.Black.copy(alpha = 0.76f),
                                0.86f to Color.Black.copy(alpha = 0.88f),
                                1.0f to Color.Black.copy(alpha = 0.95f)
                            ),
                            startY = 0f,
                            endY = size.height
                        )
                        onDrawWithContent {
                            drawContent()
                            drawRect(
                                brush = localBrush,
                                alpha = if (isFocusedState.value) 1f else 0.94f
                            )
                        }
                    },
                contentScale = ContentScale.Crop,
                placeholder = bgPainter,
                error = bgPainter,
                fallback = bgPainter
            )

            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(
                        start = cardMetrics.contentPadding,
                        end = cardMetrics.contentPadding,
                        top = cardMetrics.contentPadding,
                        bottom = cardMetrics.contentBottomPadding
                    ),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .background(
                            color = badgeBgColor,
                            shape = badgeShape
                        )
                        .padding(
                            horizontal = cardMetrics.episodeBadgeHorizontalPadding,
                            vertical = cardMetrics.episodeBadgeVerticalPadding
                        )
                ) {
                    Text(
                        text = episodeCode,
                        style = episodeBadgeStyle,
                        maxLines = 1
                    )
                }

                val episodeName = episode.title.localizeEpisodeTitle(context)
                FocusMarqueeText(
                    text = episodeName,
                    focused = isFocused && !suppressMarquee,
                    modifier = Modifier.align(episodeName.contentTextDirection().toAbsoluteAlignment()),
                    style = titleStyle.copy(textDirection = episodeName.contentTextDirection()),
                    color = textPrimary,
                )

                if (description.isNotBlank()) {
                    Text(
                        text = description,
                        modifier = Modifier.align(description.contentTextDirection().toAbsoluteAlignment()),
                        style = descriptionStyle.copy(textDirection = description.contentTextDirection()),
                        maxLines = cardMetrics.descriptionMaxLines,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (runtimeLabel != null || ratingLabel != null || formattedDate.isNotBlank()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        runtimeLabel?.let { runtime ->
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Schedule,
                                    contentDescription = null,
                                    tint = textSecondary,
                                    modifier = Modifier.size(cardMetrics.metadataIconSize)
                                )
                                Text(
                                    text = runtime,
                                    style = metaLabelStyle,
                                    maxLines = 1
                                )
                            }
                        }

                        ratingLabel?.let { rating ->
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ImdbRatingSourceLabel(
                                    logoModifier = Modifier
                                        .width(cardMetrics.imdbLogoWidth)
                                        .height(cardMetrics.imdbLogoHeight),
                                    textStyle = metaLabelStyle,
                                    textColor = textSecondary
                                )
                                Text(
                                    text = rating,
                                    style = ratingStyle,
                                    maxLines = 1
                                )
                            }
                        }

                        if (formattedDate.isNotBlank()) {
                            Text(
                                text = formattedDate,
                                style = metaLabelStyle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.End,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            if (showProgress) {
                val progressBarRadius = cardMetrics.progressBarHeight / 2
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(
                            start = cardMetrics.contentPadding,
                            end = cardMetrics.contentPadding,
                            bottom = cardMetrics.contentPadding * 0.5f
                        )
                        .fillMaxWidth()
                        .height(cardMetrics.progressBarHeight)
                        .drawWithCache {
                            val r = progressBarRadius.toPx()
                            val cr = androidx.compose.ui.geometry.CornerRadius(r)
                            val fillWidth = size.width * progressPercent
                            onDrawBehind {
                                drawRoundRect(color = progressBgColor, cornerRadius = cr)
                                drawRoundRect(
                                    color = primaryColor,
                                    size = androidx.compose.ui.geometry.Size(fillWidth, size.height),
                                    cornerRadius = cr
                                )
                            }
                        }
                )
            }

            if (showCompletedBadge) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(
                            end = cardMetrics.statusBadgeInset,
                            top = cardMetrics.statusBadgeInset
                        ),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (showRewatchBadge) {
                        RewatchMarker(
                            size = cardMetrics.statusBadgeSize,
                            iconSize = cardMetrics.statusRewatchIconSize
                        )
                    }
                    WatchedMarker(
                        size = cardMetrics.statusBadgeSize,
                        iconSize = cardMetrics.statusIconSize
                    )
                }
            }

            if (isUnavailable) {
                Box(
                    modifier = Modifier
                        .align(if (showCompletedBadge) Alignment.TopStart else Alignment.TopEnd)
                        .padding(
                            start = if (showCompletedBadge) cardMetrics.statusBadgeInset else 0.dp,
                            end = if (showCompletedBadge) 0.dp else cardMetrics.statusBadgeInset,
                            top = cardMetrics.statusBadgeInset
                        )
                        .background(
                            color = Color(0xCC5D4037),
                            shape = badgeShape
                        )
                        .padding(
                            horizontal = cardMetrics.episodeBadgeHorizontalPadding,
                            vertical = cardMetrics.episodeBadgeVerticalPadding
                        )
                ) {
                    Text(
                        text = strUnavailable.uppercase(Locale.getDefault()),
                        style = episodeBadgeStyle,
                        maxLines = 1
                    )
                }
            } else if (showNotStartedBadge) {
                val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(7f, 5f), 0f) }
                Canvas(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(
                            end = cardMetrics.statusBadgeInset,
                            top = cardMetrics.statusBadgeInset
                        )
                        .size(cardMetrics.statusBadgeSize)
                ) {
                    drawCircle(
                        color = notStartedBadgeColor,
                        style = Stroke(
                            width = NuvioTheme.spacing.xxs.toPx(),
                            pathEffect = dashEffect
                        )
                    )
                }
            }
        }
        }
    }
}

internal data class EpisodeCardMetrics(
    val rowHorizontalPadding: Dp,
    val rowVerticalPadding: Dp,
    val itemSpacing: Dp,
    val cardWidth: Dp,
    val cardHeight: Dp,
    val cornerRadius: Dp,
    val contentPadding: Dp,
    val contentBottomPadding: Dp,
    val episodeBadgeHorizontalPadding: Dp,
    val episodeBadgeVerticalPadding: Dp,
    val episodeBadgeCornerRadius: Dp,
    val episodeBadgeLetterSpacing: androidx.compose.ui.unit.TextUnit,
    val titleLineHeight: androidx.compose.ui.unit.TextUnit,
    val descriptionLineHeight: androidx.compose.ui.unit.TextUnit,
    val descriptionMaxLines: Int,
    val metadataIconSize: Dp,
    val imdbLogoWidth: Dp,
    val imdbLogoHeight: Dp,
    val progressBarHeight: Dp,
    val statusBadgeSize: Dp,
    val statusIconSize: Dp,
    val statusRewatchIconSize: Dp,
    val statusBadgeInset: Dp
)

@Composable
internal fun rememberEpisodeCardMetrics(posterCardCornerRadiusDp: Int = 12): EpisodeCardMetrics {
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val userCornerRadius = posterCardCornerRadiusDp.dp
    return remember(screenWidthDp, userCornerRadius) {
        when {
            screenWidthDp >= 1300 -> EpisodeCardMetrics(
                rowHorizontalPadding = NuvioTheme.spacing.huge,
                rowVerticalPadding = 18.dp,
                itemSpacing = 20.dp,
                cardWidth = 400.dp,
                cardHeight = 263.dp,
                cornerRadius = userCornerRadius,
                contentPadding = 20.dp,
                contentBottomPadding = NuvioTheme.spacing.xl,
                episodeBadgeHorizontalPadding = 10.dp,
                episodeBadgeVerticalPadding = 5.dp,
                episodeBadgeCornerRadius = NuvioTheme.spacing.sm,
                episodeBadgeLetterSpacing = 1.0.sp,
                titleLineHeight = 28.sp,
                descriptionLineHeight = 22.sp,
                descriptionMaxLines = 4,
                metadataIconSize = NuvioTheme.spacing.lg,
                imdbLogoWidth = 28.dp,
                imdbLogoHeight = 14.dp,
                progressBarHeight = NuvioTheme.spacing.xs,
                statusBadgeSize = NuvioTheme.spacing.xxl,
                statusIconSize = 23.dp,
                statusRewatchIconSize = 26.dp,
                statusBadgeInset = NuvioTheme.spacing.lg
            )

            screenWidthDp >= 1000 -> EpisodeCardMetrics(
                rowHorizontalPadding = 52.dp,
                rowVerticalPadding = 18.dp,
                itemSpacing = 18.dp,
                cardWidth = 360.dp,
                cardHeight = 235.dp,
                cornerRadius = userCornerRadius,
                contentPadding = 18.dp,
                contentBottomPadding = 22.dp,
                episodeBadgeHorizontalPadding = 9.dp,
                episodeBadgeVerticalPadding = NuvioTheme.spacing.xs,
                episodeBadgeCornerRadius = 7.dp,
                episodeBadgeLetterSpacing = 0.9.sp,
                titleLineHeight = 25.sp,
                descriptionLineHeight = 20.sp,
                descriptionMaxLines = 4,
                metadataIconSize = 15.dp,
                imdbLogoWidth = 26.dp,
                imdbLogoHeight = 13.dp,
                progressBarHeight = NuvioTheme.spacing.xs,
                statusBadgeSize = 28.dp,
                statusIconSize = 20.dp,
                statusRewatchIconSize = 23.dp,
                statusBadgeInset = 14.dp
            )

            screenWidthDp >= 760 -> EpisodeCardMetrics(
                rowHorizontalPadding = NuvioTheme.spacing.xxxl,
                rowVerticalPadding = NuvioTheme.spacing.lg,
                itemSpacing = NuvioTheme.spacing.lg,
                cardWidth = 320.dp,
                cardHeight = 207.dp,
                cornerRadius = userCornerRadius,
                contentPadding = NuvioTheme.spacing.lg,
                contentBottomPadding = 20.dp,
                episodeBadgeHorizontalPadding = NuvioTheme.spacing.sm,
                episodeBadgeVerticalPadding = NuvioTheme.spacing.xs,
                episodeBadgeCornerRadius = 6.dp,
                episodeBadgeLetterSpacing = 0.9.sp,
                titleLineHeight = 22.sp,
                descriptionLineHeight = 18.sp,
                descriptionMaxLines = 3,
                metadataIconSize = 14.dp,
                imdbLogoWidth = NuvioTheme.spacing.xl,
                imdbLogoHeight = NuvioTheme.spacing.md,
                progressBarHeight = NuvioTheme.spacing.xs,
                statusBadgeSize = NuvioTheme.spacing.xl,
                statusIconSize = 17.dp,
                statusRewatchIconSize = 19.dp,
                statusBadgeInset = NuvioTheme.spacing.md
            )

            else -> EpisodeCardMetrics(
                rowHorizontalPadding = NuvioTheme.spacing.xxl,
                rowVerticalPadding = 14.dp,
                itemSpacing = 14.dp,
                cardWidth = 280.dp,
                cardHeight = 179.dp,
                cornerRadius = userCornerRadius,
                contentPadding = 14.dp,
                contentBottomPadding = NuvioTheme.spacing.lg,
                episodeBadgeHorizontalPadding = 7.dp,
                episodeBadgeVerticalPadding = 3.dp,
                episodeBadgeCornerRadius = 5.dp,
                episodeBadgeLetterSpacing = 0.8.sp,
                titleLineHeight = 19.sp,
                descriptionLineHeight = 16.sp,
                descriptionMaxLines = 3,
                metadataIconSize = 13.dp,
                imdbLogoWidth = 22.dp,
                imdbLogoHeight = 11.dp,
                progressBarHeight = NuvioTheme.spacing.xs,
                statusBadgeSize = 22.dp,
                statusIconSize = 16.dp,
                statusRewatchIconSize = 18.dp,
                statusBadgeInset = 10.dp
            )
        }
    }
}

private fun formatEpisodeRuntime(runtimeMinutes: Int): String {
    return formatRuntimeMinutes(runtimeMinutes).orEmpty()
}

private fun formatEpisodeCardDate(isoDate: String): String {
    val locale = Locale.getDefault()
    val bestPattern = android.text.format.DateFormat.getBestDateTimePattern(locale, "dMMMy")
    val formatter = java.time.format.DateTimeFormatter.ofPattern(bestPattern, locale)
    val localDate = parseEpisodeReleaseLocalDate(isoDate) ?: return ""
    // Episodes not out yet say when they air (instead of looking like they're missing).
    if (localDate.isAfter(java.time.LocalDate.now())) return "Airs " + formatter.format(localDate)
    return formatter.format(localDate)
}

private fun isSelectKey(keyCode: Int): Boolean {
    return keyCode == AndroidKeyEvent.KEYCODE_DPAD_CENTER ||
        keyCode == AndroidKeyEvent.KEYCODE_ENTER ||
        keyCode == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
}
