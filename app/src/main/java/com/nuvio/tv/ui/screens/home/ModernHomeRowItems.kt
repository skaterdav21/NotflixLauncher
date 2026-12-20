@file:OptIn(ExperimentalFoundationApi::class, kotlinx.coroutines.FlowPreview::class)

package com.nuvio.tv.ui.screens.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.Dp
import com.nuvio.tv.domain.model.FocusedPosterTrailerPlaybackTarget
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.ContinueWatchingCardStyle
import com.nuvio.tv.ui.components.ContinueWatchingCard
import com.nuvio.tv.ui.components.LocalLibraryMembershipLookup
import com.nuvio.tv.LocalSidebarExpanded
import kotlinx.coroutines.delay
import com.nuvio.tv.ui.util.StableMap
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun ModernContinueWatchingRowItem(
    payload: ModernPayload.ContinueWatching,
    rowKey: String,
    itemIndex: Int,
    requester: FocusRequester,
    targetFocusStore: TargetFocusStore,
    cardWidth: Dp,
    imageHeight: Dp,
    blurUnwatchedEpisodes: Boolean,
    useEpisodeThumbnails: Boolean,
    continueWatchingCardStyle: ContinueWatchingCardStyle,
    continueWatchingCornerRadius: Dp,
    onFocused: () -> Unit,
    onContinueWatchingClick: (ContinueWatchingItem) -> Unit,
    onShowOptions: (ContinueWatchingItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val item = payload.item
    val onClick = remember(item) { { onContinueWatchingClick(item) } }
    val onLongPress = remember(item) { { onShowOptions(item) } }
    var isCardFocused by remember { mutableStateOf(false) }
    val isCardFocusedRef = remember { booleanArrayOf(false) }
    val latestOnFocused = rememberUpdatedState(onFocused)

    FocusTargetClaimEffect(
        store = targetFocusStore,
        rowKey = rowKey,
        index = itemIndex,
        requester = requester,
        isCardFocusedRef = isCardFocusedRef
    )

    ContinueWatchingCard(
        item = item,
        onClick = onClick,
        onLongPress = onLongPress,
        cardWidth = cardWidth,
        imageHeight = imageHeight,
        blurUnwatchedEpisodes = blurUnwatchedEpisodes,
        useEpisodeThumbnails = useEpisodeThumbnails,
        cardStyle = continueWatchingCardStyle,
        cornerRadius = continueWatchingCornerRadius,
        isFocused = isCardFocused,
        modifier = modifier
            .focusRequester(requester)
            .onFocusChanged {
                isCardFocusedRef[0] = it.isFocused
                isCardFocused = it.isFocused
                if (it.isFocused) {
                    latestOnFocused.value()
                }
            }
    )
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun ModernCatalogRowItem(
    item: ModernCarouselItem,
    payload: ModernPayload,
    rowKey: String,
    itemIndex: Int,
    requester: FocusRequester,
    targetFocusStore: TargetFocusStore,
    useLandscapePosters: Boolean,
    alwaysShowLandscapeClearlogo: Boolean = false,
    showLabels: Boolean,
    placeholderShimmerOffsetState: State<Float>?,
    posterCardCornerRadius: Dp,
    portraitCatalogCardWidth: Dp,
    portraitCatalogCardHeight: Dp,
    landscapeCatalogCardWidth: Dp,
    landscapeCatalogCardHeight: Dp,
    focusedPosterBackdropTrailerMuted: Boolean,
    effectiveExpandEnabled: Boolean,
    effectiveAutoplayEnabled: Boolean,
    trailerPlaybackTarget: FocusedPosterTrailerPlaybackTarget,
    isBackdropExpanded: () -> Boolean,
    expandedTrailerPreviewUrl: () -> String?,
    expandedTrailerPreviewAudioUrl: () -> String?,
    isCatalogItemWatched: (MetaPreview) -> Boolean,
    onFocused: () -> Unit,
    onItemFocus: (MetaPreview) -> Unit,
    onPreloadAdjacentItem: () -> Unit,
    onCatalogSelectionFocused: (FocusedCatalogSelection) -> Unit,
    onNavigateToDetail: (String, String, String) -> Unit,
    onNavigateToFolderDetail: (String, String) -> Unit,
    onLongPress: () -> Unit,
    onBackdropInteraction: () -> Unit,
    onExpandedCatalogFocusKeyChange: (String?) -> Unit,
    enrichedCardArtStore: EnrichedCardArtStore,
    modifier: Modifier = Modifier
) {
    val focusKey = when (payload) {
        is ModernPayload.Catalog -> payload.focusKey
        is ModernPayload.CollectionFolder -> payload.focusKey
        is ModernPayload.ContinueWatching, is ModernPayload.InstalledApp -> error("Unsupported payload for ModernCatalogRowItem")
    }

    val metaPreview = item.metaPreview
    val isWatched = metaPreview?.let { isCatalogItemWatched(it) } ?: false
    val libraryMembershipLookup = LocalLibraryMembershipLookup.current.value
    val isInLibrary = metaPreview?.let { libraryMembershipLookup.contains(it.id, it.apiType) } ?: false
    val catalogItemId = (payload as? ModernPayload.Catalog)?.itemId
    val enrichedArtState = if (catalogItemId != null) {
        val state = remember(enrichedCardArtStore, catalogItemId) {
            mutableStateOf(enrichedCardArtStore.currentArt(catalogItemId))
        }
        DisposableEffect(enrichedCardArtStore, catalogItemId) {
            enrichedCardArtStore.register(catalogItemId, state)
            onDispose { enrichedCardArtStore.unregister(catalogItemId, state) }
        }
        state
    } else {
        null
    }
    val enrichedArt = enrichedArtState?.value
    val enrichedLogoUrl = enrichedArt?.logo
    val enrichedBackdropUrl = enrichedArt?.backdropUrl

    val isCardFocusedRef = remember { booleanArrayOf(false) }
    val isCardFocusedState = remember { mutableStateOf(false) }
    val focusJobRef = remember { arrayOfNulls<Job>(1) }
    val cardCoroutineScope = rememberCoroutineScope()
    val latestItem = rememberUpdatedState(item)
    val latestPayload = rememberUpdatedState(payload)
    val latestFocusKey = rememberUpdatedState(focusKey)
    val latestOnFocused = rememberUpdatedState(onFocused)
    val latestOnItemFocus = rememberUpdatedState(onItemFocus)
    val latestOnPreloadAdjacentItem = rememberUpdatedState(onPreloadAdjacentItem)
    val latestOnCatalogSelectionFocused = rememberUpdatedState(onCatalogSelectionFocused)

    val scheduleSettledFocus = remember(cardCoroutineScope) {
        {
            focusJobRef[0]?.cancel()
            focusJobRef[0] = cardCoroutineScope.launch {
                delay(MODERN_HORIZONTAL_FOCUS_DEBOUNCE_MS)
                if (!isCardFocusedRef[0]) return@launch
                latestItem.value.metaPreview?.let { latestOnItemFocus.value(it) }
                latestOnPreloadAdjacentItem.value()
                when (val currentPayload = latestPayload.value) {
                    is ModernPayload.Catalog -> {
                        if (!currentPayload.itemId.startsWith("__placeholder_")) {
                            latestOnCatalogSelectionFocused.value(
                                FocusedCatalogSelection(
                                    focusKey = latestFocusKey.value,
                                    payload = currentPayload
                                )
                            )
                        }
                    }
                    is ModernPayload.CollectionFolder -> {
                        latestOnCatalogSelectionFocused.value(
                            FocusedCatalogSelection(
                                focusKey = latestFocusKey.value,
                                payload = currentPayload
                            )
                        )
                    }
                    is ModernPayload.ContinueWatching, is ModernPayload.InstalledApp -> Unit
                }
            }
        }
    }

    // Re-fire settled-focus callbacks when the focused slot swaps in place
    // (e.g. a pinned loading placeholder replaced by real catalog data).
    LaunchedEffect(focusKey) {
        if (isCardFocusedRef[0]) {
            latestOnFocused.value()
            scheduleSettledFocus()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            focusJobRef[0]?.cancel()
            focusJobRef[0] = null
        }
    }

    FocusTargetClaimEffect(
        store = targetFocusStore,
        rowKey = rowKey,
        index = itemIndex,
        requester = requester,
        isCardFocusedRef = isCardFocusedRef
    )

    val suppressCardExpansionForHeroTrailer =
        effectiveAutoplayEnabled &&
                trailerPlaybackTarget == FocusedPosterTrailerPlaybackTarget.HERO_MEDIA_NO_EXPAND
    // Expansion is armed from a parent-level focusKey timer that can outlive real
    // card focus (e.g. user moves left into the sidebar or onto a placeholder row).
    // Checking isBackdropExpanded() first short-circuits non-candidate cards so
    // ordinary focus moves still do not subscribe to or recompose on isCardFocusedState (#2815).
    val effectiveBackdropExpanded = if (effectiveExpandEnabled && !suppressCardExpansionForHeroTrailer) {
        val state = remember(isBackdropExpanded) {
            derivedStateOf { isBackdropExpanded() && isCardFocusedState.value }
        }
        state.value
    } else {
        false
    }

    val playTrailerInExpandedCard =
        effectiveAutoplayEnabled &&
            trailerPlaybackTarget == FocusedPosterTrailerPlaybackTarget.EXPANDED_CARD &&
            effectiveBackdropExpanded &&
            !LocalSidebarExpanded.current
    val trailerPreviewUrl = if (playTrailerInExpandedCard) {
        expandedTrailerPreviewUrl()
    } else {
        null
    }
    val trailerPreviewAudioUrl = if (playTrailerInExpandedCard) {
        expandedTrailerPreviewAudioUrl()
    } else {
        null
    }
    val cardMetrics = remember(
        item,
        useLandscapePosters,
        portraitCatalogCardWidth,
        portraitCatalogCardHeight,
        landscapeCatalogCardWidth,
        landscapeCatalogCardHeight
    ) {
        item.catalogCardMetrics(
            useLandscapePosters = useLandscapePosters,
            portraitCardWidth = portraitCatalogCardWidth,
            portraitCardHeight = portraitCatalogCardHeight,
            landscapeCardWidth = landscapeCatalogCardWidth,
            landscapeCardHeight = landscapeCatalogCardHeight
        )
    }

    ModernCarouselCard(
        item = item,
        useLandscapeOverlayTreatment = useLandscapePosters,
        alwaysShowLandscapeClearlogo = alwaysShowLandscapeClearlogo,
        showLabels = showLabels,
        placeholderShimmerOffsetState = placeholderShimmerOffsetState,
        cardCornerRadius = posterCardCornerRadius,
        cardWidth = cardMetrics.width,
        cardHeight = cardMetrics.height,
        modifier = modifier,
        focusedPosterBackdropExpandEnabled = effectiveExpandEnabled,
        isBackdropExpanded = effectiveBackdropExpanded,
        playTrailerInExpandedCard = playTrailerInExpandedCard,
        focusedPosterBackdropTrailerMuted = focusedPosterBackdropTrailerMuted,
        trailerPreviewUrl = trailerPreviewUrl,
        trailerPreviewAudioUrl = trailerPreviewAudioUrl,
        isWatched = isWatched,
        isInLibrary = isInLibrary,
        enrichedLogoUrl = enrichedLogoUrl,
        enrichedBackdropUrl = enrichedBackdropUrl,
        focusRequester = requester,
        onFocused = remember(scheduleSettledFocus) {
            {
                latestOnFocused.value()
                scheduleSettledFocus()
            }
        },
        onFocusStateChanged = remember {
            { focused: Boolean ->
                isCardFocusedRef[0] = focused
                isCardFocusedState.value = focused
                if (!focused) {
                    focusJobRef[0]?.cancel()
                    focusJobRef[0] = null
                }
            }
        },
        onClick = {
            onFocused()
            item.metaPreview?.let { onItemFocus(it) }
            when (payload) {
                is ModernPayload.Catalog -> {
                    if (!payload.itemId.startsWith("__placeholder_")) {
                        onNavigateToDetail(
                            payload.itemId,
                            payload.itemType,
                            payload.addonBaseUrl
                        )
                    }
                }
                is ModernPayload.CollectionFolder -> {
                    onNavigateToFolderDetail(
                        payload.collectionId,
                        payload.folderId
                    )
                }
                is ModernPayload.ContinueWatching, is ModernPayload.InstalledApp -> Unit
            }
        },
        onLongPress = onLongPress,
        onBackdropInteraction = onBackdropInteraction,
        onTrailerEnded = { onExpandedCatalogFocusKeyChange(null) }
    )
}
