@file:OptIn(ExperimentalFoundationApi::class, kotlinx.coroutines.FlowPreview::class)

package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.ui.components.nuvioTileRing
import androidx.compose.animation.core.VectorConverter
import com.nuvio.tv.mobile.mobileHold
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.ui.draw.drawBehind
import com.nuvio.tv.ui.theme.NuvioTheme
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.constrain
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.tv.material3.Border
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Glow
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.Image
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.nuvio.tv.core.image.collectionCover
import com.nuvio.tv.domain.model.CardDepthSurface
import com.nuvio.tv.domain.model.isPlaceholder
import com.nuvio.tv.ui.components.posterTitleStyle
import com.nuvio.tv.ui.components.LocalCardDepthStyle
import com.nuvio.tv.ui.components.MonochromePosterPlaceholder
import com.nuvio.tv.ui.components.TrailerPlayer
import com.nuvio.tv.ui.components.LibraryMarker
import com.nuvio.tv.ui.components.WatchedMarker
import com.nuvio.tv.ui.components.placeholderCardShimmer
import com.nuvio.tv.ui.components.nuvioCardDepth
import com.nuvio.tv.ui.components.LightweightCard
import com.nuvio.tv.ui.components.rememberArtworkBackedFocusGlow
import com.nuvio.tv.ui.components.rememberPlaceholderShimmerOffsetState
import com.nuvio.tv.ui.util.recompositionHighlighter
import com.nuvio.tv.ui.util.contentTextDirection
import com.nuvio.tv.ui.util.rememberLongPressKeyTracker
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.spring
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import com.nuvio.tv.ui.components.LightweightBoxCard
import com.nuvio.tv.livetv.data.BackgroundWork
import com.nuvio.tv.ui.screens.settings.MemoryBudget
import kotlinx.coroutines.flow.collectLatest

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun ModernCarouselCard(
    item: ModernCarouselItem,
    useLandscapeOverlayTreatment: Boolean,
    alwaysShowLandscapeClearlogo: Boolean = false,
    showLabels: Boolean,
    placeholderShimmerOffsetState: State<Float>? = null,
    cardCornerRadius: Dp,
    cardWidth: Dp,
    cardHeight: Dp,
    focusedPosterBackdropExpandEnabled: Boolean,
    isBackdropExpanded: Boolean,
    playTrailerInExpandedCard: Boolean,
    focusedPosterBackdropTrailerMuted: Boolean,
    trailerPreviewUrl: String?,
    trailerPreviewAudioUrl: String?,
    isWatched: Boolean,
    isInLibrary: Boolean,
    enrichedLogoUrl: String? = null,
    enrichedBackdropUrl: String? = null,
    focusRequester: FocusRequester,
    onFocused: () -> Unit,
    onFocusStateChanged: (Boolean) -> Unit = {},
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    onBackdropInteraction: () -> Unit,
    onTrailerEnded: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cardShape = remember(cardCornerRadius) { RoundedCornerShape(cardCornerRadius) }
    val cardDepthStyle = LocalCardDepthStyle.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val expandedCardWidth = if (useLandscapeOverlayTreatment) {
        cardWidth
    } else {
        cardHeight * (16f / 9f)
    }
    val targetCardWidth = if (focusedPosterBackdropExpandEnabled && isBackdropExpanded) {
        expandedCardWidth
    } else {
        cardWidth
    }
    val payload = item.payload as? ModernPayload.CollectionFolder
    val isCollectionFolder = item.payload is ModernPayload.CollectionFolder
    val collectionFocusedState = if (isCollectionFolder) {
        remember { mutableStateOf(false) }
    } else {
        null
    }
    val cardFocusedRef = remember { booleanArrayOf(false) }
    // Lazily allocate width Animatable starting from cardWidth only once this card actually
    // expands, matching dev's animateDpAsState (Dp.VisibilityThreshold spring while focused,
    // snapping back to cardWidth when unfocused and collapsed) with zero non-expanded focus state.
    val widthAnimatableRef = remember { arrayOfNulls<Animatable<Dp, AnimationVector1D>>(1) }
    if (!isBackdropExpanded && !cardFocusedRef[0]) {
        widthAnimatableRef[0] = null
    }
    val activeWidthAnim = widthAnimatableRef[0] ?: if (focusedPosterBackdropExpandEnabled && isBackdropExpanded) {
        Animatable(cardWidth, Dp.VectorConverter, visibilityThreshold = Dp.VisibilityThreshold)
            .also { widthAnimatableRef[0] = it }
    } else {
        null
    }
    if (activeWidthAnim != null) {
        LaunchedEffect(activeWidthAnim, targetCardWidth) {
            if (activeWidthAnim.targetValue != targetCardWidth) {
                activeWidthAnim.animateTo(
                    targetValue = targetCardWidth,
                    animationSpec = spring(visibilityThreshold = Dp.VisibilityThreshold)
                )
            }
        }
    }
    val animatedCardWidthState: State<Dp> = activeWidthAnim?.asState() ?: rememberUpdatedState(cardWidth)
    // Freeze the logo URL for row cards - enrichment updates must not cause flickering.
    // Plain non-snapshot ref avoids composition-phase MutableState writes.
    val dataFrozenLogo = item.heroPreview.frozenLogoUrl?.takeIf { !it.isPlaceholder() }
    val frozenLogoUrlRef = remember(item.key) { arrayOf(dataFrozenLogo ?: item.heroPreview.logo?.takeIf { !it.isPlaceholder() }) }
    if ((frozenLogoUrlRef[0].isNullOrBlank() || frozenLogoUrlRef[0].isPlaceholder()) &&
        !item.heroPreview.logo.isNullOrBlank() && !item.heroPreview.logo.isPlaceholder()) {
        frozenLogoUrlRef[0] = item.heroPreview.logo
    }
    if (!enrichedLogoUrl.isNullOrBlank() && frozenLogoUrlRef[0] != enrichedLogoUrl) {
        if (!useLandscapeOverlayTreatment || frozenLogoUrlRef[0].isNullOrBlank()) {
            frozenLogoUrlRef[0] = enrichedLogoUrl
        }
    }
    val effectiveLogoUrl = frozenLogoUrlRef[0]?.takeIf { !it.isPlaceholder() }
    // Freeze the backdrop URL for landscape cards - prevents image reload when enrichment updates backdrop.
    val dataFrozenBackdrop = item.heroPreview.frozenBackdropUrl?.takeIf { !it.isPlaceholder() }
    val frozenBackdropUrlRef = remember(item.key) { arrayOf(dataFrozenBackdrop ?: item.heroPreview.backdrop?.takeIf { !it.isPlaceholder() }) }
    if ((frozenBackdropUrlRef[0].isNullOrBlank() || frozenBackdropUrlRef[0].isPlaceholder()) &&
        !item.heroPreview.backdrop.isNullOrBlank() && !item.heroPreview.backdrop.isPlaceholder()) {
        frozenBackdropUrlRef[0] = item.heroPreview.backdrop
    }
    if (!useLandscapeOverlayTreatment && !enrichedBackdropUrl.isNullOrBlank() && frozenBackdropUrlRef[0] != enrichedBackdropUrl) {
        frozenBackdropUrlRef[0] = enrichedBackdropUrl
    }
    val effectiveBackdropUrl = frozenBackdropUrlRef[0]?.takeIf { !it.isPlaceholder() }
    val effectiveIgnoreLandscapePoster = alwaysShowLandscapeClearlogo
    val useLandscapeAsExpanded = focusedPosterBackdropExpandEnabled && isBackdropExpanded &&
        !alwaysShowLandscapeClearlogo &&
        !item.metaPreview?.landscapePoster.isNullOrBlank()
    val baseImageUrl = if (payload?.textCardTint != null) {
        // A name-only card (Tidy View's genres): no picture, the hero keeps its own.
        null
    } else if (focusedPosterBackdropExpandEnabled && isBackdropExpanded) {
        if (useLandscapeOverlayTreatment) {
            if (effectiveIgnoreLandscapePoster) {
                effectiveBackdropUrl ?: item.heroPreview.backdrop ?: item.imageUrl ?: item.heroPreview.poster
            } else {
                item.metaPreview?.landscapePoster ?: effectiveBackdropUrl ?: item.heroPreview.backdrop ?: item.imageUrl ?: item.heroPreview.poster
            }
        } else if (useLandscapeAsExpanded) {
            item.metaPreview?.landscapePoster
        } else {
            item.heroPreview.backdrop ?: item.imageUrl ?: item.heroPreview.poster
        }
    } else if (useLandscapeOverlayTreatment && !isCollectionFolder) {
        if (effectiveIgnoreLandscapePoster) {
            effectiveBackdropUrl ?: item.heroPreview.poster
        } else {
            item.metaPreview?.landscapePoster ?: effectiveBackdropUrl ?: item.heroPreview.poster
        }
    } else if (isCollectionFolder && !payload?.coverEmoji.isNullOrBlank()) {
        // Emoji cover folders: never fall back to backdrop for the card poster
        item.imageUrl
    } else {
        item.imageUrl ?: item.heroPreview.poster ?: item.heroPreview.backdrop
    }
    val mixRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val imageUrl = when {
        payload?.discoverMix != null -> (if (mixRtl) payload.discoverMix.deckMirrored else payload.discoverMix.deck) ?: baseImageUrl
        payload == null -> baseImageUrl
        !payload.focusGifEnabled -> baseImageUrl
        else -> baseImageUrl
    }
    // GIF overlay: shown on top of the base image only when focused and loaded
    val gifFocus = rememberSettledFocus(collectionFocusedState?.value == true) // GIF only on the card focus stops on
    val focusGifUrl = when {
        payload == null -> null
        !payload.focusGifEnabled -> null
        gifFocus -> payload.focusGifUrl
        else -> null
    }
    val imageContentScale = when (item.payload) {
        is ModernPayload.CollectionFolder -> ContentScale.FillBounds
        else -> ContentScale.Crop
    }
    val maxRequestCardWidth = if (focusedPosterBackdropExpandEnabled) {
        maxOf(cardWidth, expandedCardWidth)
    } else {
        cardWidth
    }
    val imageRequestCardWidth = if (focusedPosterBackdropExpandEnabled && isBackdropExpanded) {
        maxRequestCardWidth
    } else {
        cardWidth
    }
    val requestWidthPx = remember(imageRequestCardWidth, density) {
        with(density) { imageRequestCardWidth.roundToPx() }.coerceAtLeast(1)
    }
    val requestHeightPx = remember(cardHeight, density) {
        with(density) { cardHeight.roundToPx() }.coerceAtLeast(1)
    }

    val revalidationKey = com.nuvio.tv.core.image.rememberImageRevalidationKey(imageUrl)
    var customPosterLoadFailed by remember(imageUrl) { mutableStateOf(false) }
    val imageModel = remember(context, imageUrl, requestWidthPx, requestHeightPx, revalidationKey, isCollectionFolder) {
        imageUrl?.let {
            val isLandscapeCustomPoster = useLandscapeOverlayTreatment && !effectiveIgnoreLandscapePoster && !item.metaPreview?.landscapePoster.isNullOrBlank()
            val fallbackUrl = item.cardImageFallbackUrl(isLandscapeCustomPoster)
            val builder = ImageRequest.Builder(context)
                .data(it)
                .crossfade(true)
                .memoryCacheKey(cardImageMemoryCacheKey(it, requestWidthPx, requestHeightPx, fallbackUrl, revalidationKey))
                .size(width = requestWidthPx, height = requestHeightPx)
            if (isCollectionFolder) builder.collectionCover()
            if (revalidationKey > 0) {
                builder.placeholderMemoryCacheKey(
                    cardImageMemoryCacheKey(it, requestWidthPx, requestHeightPx, fallbackUrl, revalidationKey - 1)
                )
            }
            builder.build()
        }
    }
    var landscapeLogoLoadFailed by remember(effectiveLogoUrl) { mutableStateOf(false) }
    val shouldPlayTrailerInCard = playTrailerInExpandedCard && !trailerPreviewUrl.isNullOrBlank()
    var trailerFirstFrameRendered by remember(trailerPreviewUrl) { mutableStateOf(false) }

    // Use the image model directly — Coil's memory cache handles repeated
    // requests efficiently without needing scroll-aware request swapping.
    val hasImage = !imageUrl.isNullOrBlank()
    val hasLandscapeLogo =
        (useLandscapeOverlayTreatment || isBackdropExpanded) &&
            !isCollectionFolder &&
            !effectiveLogoUrl.isNullOrBlank() &&
            !landscapeLogoLoadFailed &&
            !(useLandscapeAsExpanded && !trailerFirstFrameRendered) &&
            (effectiveIgnoreLandscapePoster || isBackdropExpanded || item.metaPreview?.landscapePoster.isNullOrBlank() || customPosterLoadFailed)
    val logoModel = if (hasLandscapeLogo) {
        val logoHeight = cardHeight * 0.34f
        val logoHeightPx = remember(logoHeight, density) {
            with(density) { logoHeight.roundToPx() }.coerceAtLeast(1)
        }
        val maxLogoWidthPx = remember(maxRequestCardWidth, density) {
            with(density) { (maxRequestCardWidth * 0.62f).roundToPx() }.coerceAtLeast(1)
        }
        remember(context, effectiveLogoUrl, maxLogoWidthPx, logoHeightPx) {
            ImageRequest.Builder(context)
                .data(effectiveLogoUrl)
                .crossfade(true)
                .memoryCacheKey("${effectiveLogoUrl}_${maxLogoWidthPx}x${logoHeightPx}")
                .size(width = maxLogoWidthPx, height = logoHeightPx)
                .build()
        }
    } else {
        null
    }
    var longPressTriggered by remember { mutableStateOf(false) }
    val longPressKeyTracker = rememberLongPressKeyTracker()
    val backgroundCardColor = NuvioTheme.colors.BackgroundCard
    val titleMedium = MaterialTheme.typography.titleMedium
    val backgroundPainter = remember(backgroundCardColor) { ColorPainter(backgroundCardColor) }
    val focusedBorder = nuvioTileRing(cardShape)
    val isFastScrollingState = LocalFastScrollActive.current
    // Nothing is highlighted on a phone. Fast scrolling hides the focus chrome in the card itself.
    val isMobileView = com.nuvio.tv.mobile.rememberIsMobileView()
    val transparentFocusBorder = remember(cardShape) {
        Border(
            border = BorderStroke(NuvioTheme.spacing.none, Color.Transparent),
            shape = cardShape
        )
    }
    val loadedCover = if (isCollectionFolder) {
        remember(imageModel) { mutableStateOf<Image?>(null) }
    } else {
        null
    }
    val cardFocusGlow = when (payload) {
        is ModernPayload.CollectionFolder -> rememberArtworkBackedFocusGlow(
            cover = loadedCover?.value,
            isFocused = collectionFocusedState?.value == true,
            fallbackSeed = "${item.title}:${payload.collectionTitle}",
            enabled = payload.focusGlowEnabled
        )
        else -> Glow.None
    }
    val titleStyle = remember(titleMedium) {
        titleMedium.copy(fontWeight = FontWeight.Medium)
    }
    val titleSmall = MaterialTheme.typography.titleSmall
    val labelTitleStyle = remember(titleSmall) { titleSmall.posterTitleStyle() }

    // A Mix card has its name on the card itself.
    val labelled = showLabels && payload?.discoverMix == null
    val cardBaseModifier = (if (labelled) {
        Modifier.fillMaxWidth()
    } else {
        modifier
            .animatedWidth(animatedCardWidthState)
            .recompositionHighlighter()
    })
        .height(cardHeight)
        .focusRequester(focusRequester)
        .onFocusChanged {
            cardFocusedRef[0] = it.isFocused
            collectionFocusedState?.value = it.isFocused
            onFocusStateChanged(it.isFocused)
            if (it.isFocused) {
                onFocused()
            }
        }
        .onPreviewKeyEvent { event ->
            val native = event.nativeKeyEvent
            if (native.action == AndroidKeyEvent.ACTION_DOWN) {
                if (focusedPosterBackdropExpandEnabled && shouldResetBackdropTimer(event.key)) {
                    onBackdropInteraction()
                }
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
    val cardDepthModifier = Modifier.nuvioCardDepth(
        shape = cardShape,
        surface = CardDepthSurface.POSTERS,
        style = cardDepthStyle
    )

    val renderCard: @Composable () -> Unit = {
        LightweightBoxCard(
            onClick = {
                if (longPressTriggered) {
                    longPressTriggered = false
                } else {
                    onClick()
                }
            },
            modifier = cardBaseModifier.mobileHold(onLongPress),
            shape = cardShape,
            containerColor = backgroundCardColor,
            focusedBorder = if (isMobileView) transparentFocusBorder else focusedBorder,
            focusedGlow = if (isMobileView) Glow.None else cardFocusGlow,
            suppressFocusChrome = isFastScrollingState,
            contentModifier = cardDepthModifier
        ) {
            val isPlaceholderItem = item.imageUrl.isPlaceholder()
            val hasOverlayMedia = !focusGifUrl.isNullOrBlank() || shouldPlayTrailerInCard
            val mediaLayerModifier = remember(hasLandscapeLogo, hasOverlayMedia) {
                if (hasLandscapeLogo && !hasOverlayMedia) {
                    Modifier
                        .fillMaxSize()
                        .drawWithCache {
                            onDrawWithContent {
                                drawContent()
                                drawRect(brush = MODERN_LANDSCAPE_LOGO_GRADIENT, size = size)
                            }
                        }
                } else {
                    Modifier.fillMaxSize()
                }
            }

            if (isPlaceholderItem) {
                val effectivePlaceholderShimmerOffsetState =
                    placeholderShimmerOffsetState ?: rememberPlaceholderShimmerOffsetState(
                        label = "placeholderShimmer"
                    )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .placeholderCardShimmer(effectivePlaceholderShimmerOffsetState)
                )
            } else if (hasImage) {
                AsyncImage(
                    model = imageModel,
                    contentDescription = item.title,
                    modifier = mediaLayerModifier,
                    placeholder = backgroundPainter,
                    error = backgroundPainter,
                    fallback = backgroundPainter,
                    contentScale = imageContentScale,
                    onSuccess = loadedCover?.let { cover ->
                        { success: AsyncImagePainter.State.Success -> cover.value = success.result.image }
                    },
                    onError = {
                        if (!item.metaPreview?.landscapePoster.isNullOrBlank() || !item.metaPreview?.rawPosterUrl.isNullOrBlank()) {
                            customPosterLoadFailed = true
                        }
                    }
                )
            } else if (payload?.textCardTint != null) {
                com.nuvio.tv.ui.components.TextFolderCardFace(title = item.title, tint = payload.textCardTint, locked = payload.textCardLocked)
            } else if (payload?.textCardTint != null) {
                com.nuvio.tv.ui.components.TextFolderCardFace(title = item.title, tint = payload.textCardTint, locked = payload.textCardLocked)
            } else if (isCollectionFolder && !payload?.coverEmoji.isNullOrBlank()) {
                Box(
                    modifier = mediaLayerModifier.clearAndSetSemantics { contentDescription = item.title },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = payload!!.coverEmoji!!,
                        fontSize = 48.sp
                    )
                }
            } else {
                MonochromePosterPlaceholder(modifier = mediaLayerModifier, contentDescription = item.title)
            }

            // GIF overlay: renders on top of image or emoji, visible only once loaded
            if (!focusGifUrl.isNullOrBlank()) {
                val gifModel = remember(context, focusGifUrl, requestWidthPx, requestHeightPx) {
                    ImageRequest.Builder(context)
                        .data(focusGifUrl)
                        .memoryCacheKey("${focusGifUrl}_${requestWidthPx}x${requestHeightPx}")
                        .size(width = requestWidthPx, height = requestHeightPx)
                        .build()
                }
                var gifLoaded by remember(focusGifUrl) { mutableStateOf(false) }
                val gifAlpha by animateFloatAsState(
                    targetValue = if (gifLoaded) 1f else 0f,
                    animationSpec = tween(durationMillis = 200),
                    label = "gifFadeIn"
                )
                AsyncImage(
                    model = gifModel,
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = gifAlpha },
                    contentScale = imageContentScale,
                    onSuccess = { gifLoaded = true }
                )
            }

            if (shouldPlayTrailerInCard) {
                key(trailerPreviewUrl) {
                    TrailerPlayer(
                        trailerUrl = trailerPreviewUrl,
                        trailerAudioUrl = trailerPreviewAudioUrl,
                        isPlaying = true,
                        onEnded = onTrailerEnded,
                        onFirstFrameRendered = { trailerFirstFrameRendered = true },
                        muted = focusedPosterBackdropTrailerMuted,
                        cropToFill = true,
                        overscanZoom = MODERN_TRAILER_OVERSCAN_ZOOM,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            if (hasLandscapeLogo && hasOverlayMedia) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawBehind { drawRect(brush = MODERN_LANDSCAPE_LOGO_GRADIENT, size = size) }
                )
            }

            payload?.discoverMix?.let { mix -> DiscoverMixCardWords(name = item.title, shows = mix.shows, rtl = mixRtl) }

            if (hasLandscapeLogo) {
                AsyncImage(
                    model = logoModel,
                    contentDescription = item.title,
                    onError = { landscapeLogoLoadFailed = true },
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth(0.62f)
                        .height(cardHeight * 0.34f)
                        .padding(start = 10.dp, end = 10.dp, bottom = NuvioTheme.spacing.sm),
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.CenterStart
                )
            } else if ((useLandscapeOverlayTreatment || isBackdropExpanded) && !isCollectionFolder && !(useLandscapeAsExpanded && !trailerFirstFrameRendered) && (effectiveIgnoreLandscapePoster || item.metaPreview?.landscapePoster.isNullOrBlank() || customPosterLoadFailed)) {
                val overlayTitleStyle = remember(item.title, titleStyle) {
                    titleStyle.copy(textDirection = item.title.contentTextDirection())
                }
                NuvioFastText(
                    text = item.title,
                    style = overlayTitleStyle,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth(0.62f)
                        .padding(start = 10.dp, end = 10.dp, bottom = NuvioTheme.spacing.md)
                )
            }

            if (isWatched) {
                WatchedMarker(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = NuvioTheme.spacing.sm, top = NuvioTheme.spacing.sm)
                        .zIndex(2f)
                )
            } else if (isInLibrary) {
                LibraryMarker(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = NuvioTheme.spacing.sm, top = NuvioTheme.spacing.sm)
                        .zIndex(2f)
                )
            }
        }
    }

    if (labelled) {
        Column(
            modifier = modifier
                .animatedWidth(animatedCardWidthState)
                .recompositionHighlighter()
        ) {
            renderCard()
            if (item.title.isNotBlank()) {
                val resolvedLabelTitleStyle = remember(item.title, labelTitleStyle) {
                    labelTitleStyle.copy(textDirection = item.title.contentTextDirection())
                }
                val labelSmallStyle = MaterialTheme.typography.labelSmall
                val labelHorizontalPadding = NuvioTheme.spacing.xs
                NuvioFastText(
                    text = item.title,
                    style = resolvedLabelTitleStyle,
                    color = NuvioTheme.colors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clearAndSetSemantics {}.padding( // The card above says it
                        top = NuvioTheme.spacing.sm,
                        start = labelHorizontalPadding,
                        end = labelHorizontalPadding
                    )
                )
                item.subtitle?.takeIf { it.isNotBlank() }?.let { subtitle ->
                    val resolvedSubtitleStyle = remember(subtitle, labelSmallStyle) {
                        labelSmallStyle.copy(textDirection = subtitle.contentTextDirection())
                    }
                    NuvioFastText(
                        text = subtitle,
                        style = resolvedSubtitleStyle,
                        color = NuvioTheme.colors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(
                            top = NuvioTheme.spacing.xxs,
                            start = labelHorizontalPadding,
                            end = labelHorizontalPadding
                        )
                    )
                }
            }
        }
    } else {
        renderCard()
    }
}


/**
 * Keys that should collapse an expanded poster so navigation can re-arm expand.
 *
 * Select keys (Center / Enter) are intentionally excluded: holding them opens the
 * action menu / long-press options. Resetting the expand timer on those keys made
 * the Expanded Card collapse and re-expand (and restart trailers) while the menu
 * was opening (#2574).
 */
private fun shouldResetBackdropTimer(key: Key): Boolean {
    return when (key) {
        Key.DirectionUp,
        Key.DirectionDown,
        Key.DirectionLeft,
        Key.DirectionRight -> true
        else -> false
    }
}

private fun isSelectKey(keyCode: Int): Boolean {
    return keyCode == AndroidKeyEvent.KEYCODE_DPAD_CENTER ||
        keyCode == AndroidKeyEvent.KEYCODE_ENTER ||
        keyCode == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
}

/**
 * Modifier.width(width.value) that reads the width while measuring. The expand-on-focus width
 * animation then re-lays out the card on each frame instead of recomposing all of it.
 */
private fun Modifier.animatedWidth(width: State<Dp>): Modifier = this then AnimatedWidthElement(width)

private data class AnimatedWidthElement(val width: State<Dp>) : ModifierNodeElement<AnimatedWidthNode>() {
    override fun create() = AnimatedWidthNode(width)

    override fun update(node: AnimatedWidthNode) {
        node.width = width
    }
}

// Measures exactly like the node behind Modifier.width: a fixed width, coerced into the incoming
// constraints, with the incoming height constraints passed through.
private class AnimatedWidthNode(var width: State<Dp>) : LayoutModifierNode, Modifier.Node() {
    private fun Density.widthPx() = width.value.roundToPx().coerceAtLeast(0)

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints.constrain(Constraints.fixedWidth(widthPx())))
        return layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
    }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurable: IntrinsicMeasurable, height: Int) = widthPx()

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurable: IntrinsicMeasurable, height: Int) = widthPx()

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurable: IntrinsicMeasurable, width: Int) =
        measurable.minIntrinsicHeight(width)

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurable: IntrinsicMeasurable, width: Int) =
        measurable.maxIntrinsicHeight(width)
}
