@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
    kotlinx.coroutines.FlowPreview::class
)

package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.ui.components.underSideMenu
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import com.nuvio.tv.core.performance.PerformanceMode
import com.nuvio.tv.ui.theme.NuvioTheme

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import com.nuvio.tv.core.player.LocalBackgroundTrailerController
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.metrics.performance.PerformanceMetricsState
import androidx.compose.ui.input.key.key
import kotlin.math.abs
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.compose.ui.platform.LocalConfiguration
import com.nuvio.tv.domain.model.ContinueWatchingCardStyle
import com.nuvio.tv.domain.model.FocusedPosterTrailerPlaybackTarget
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.ui.components.LoadingIndicator
import com.nuvio.tv.ui.components.ContinueWatchingOptionsDialog
import com.nuvio.tv.LocalSidebarExpanded
import com.nuvio.tv.LocalContentFocusRequester
import com.nuvio.tv.ui.util.StableList
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.ui.util.StableRef
import com.nuvio.tv.ui.util.asStable
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableFloatStateOf
import com.nuvio.tv.mobile.heroScrolledPx
import com.nuvio.tv.mobile.mobileHeroDrag
import com.nuvio.tv.mobile.mobileHeroSwipe

// Height of the wide card as a fraction of its width, matching the 2.5:1 shape of the mobile card.
private const val WIDE_CARD_HEIGHT_RATIO = 0.4f

/** Scrolled this far by finger, the rows come under the top bar: it goes. */
private const val TOP_BAR_LEAVES_PX = 24f

@Composable
fun ModernHomeContent(
    uiState: HomeUiState,
    modernPresentation: ModernHomePresentationState = ModernHomePresentationState(),
    focusState: HomeScreenFocusState,
    // Taken as State: enrichment changes on most focus moves, and taking the values as
    // parameters recomposed all of the home content each time instead of only the hero state.
    enrichingItemId: State<String?>,
    enrichedPreviews: State<Map<String, MetaPreview>>,
    failedEnrichmentIds: State<Set<String>>,
    trailerPreviewUrls: Map<String, String> = emptyMap(),
    trailerPreviewAudioUrls: Map<String, String> = emptyMap(),
    onNavigateToDetail: (String, String, String) -> Unit,
    onContinueWatchingClick: (ContinueWatchingItem) -> Unit,
    onContinueWatchingDetails: (ContinueWatchingItem) -> Unit = { item ->
        onNavigateToDetail(item.contentId(), item.contentType(), "")
    },
    onContinueWatchingStartFromBeginning: (ContinueWatchingItem) -> Unit = {},
    onContinueWatchingPlayManually: (ContinueWatchingItem) -> Unit = {},
    showContinueWatchingManualPlayOption: Boolean = false,
    onRequestTrailerPreview: (String, String, String?, String) -> Unit,
    onLoadMoreCatalog: (String, String, String) -> Unit,
    onRemoveContinueWatching: (String, Int?, Int?, Boolean) -> Unit,
    onMarkContinueWatchingWatched: (ContinueWatchingItem) -> Unit = {},
    isCatalogItemWatched: (MetaPreview) -> Boolean = { false },
    onCatalogItemLongPress: (MetaPreview, String) -> Unit = { _, _ -> },
    onNavigateToFolderDetail: (String, String) -> Unit = { _, _ -> },
    /** Holding OK on a collection folder (null = nothing happens, as on Home). */
    onFolderLongPress: ((String, String) -> Unit)? = null,
    onItemFocus: (MetaPreview) -> Unit = {},
    onPreloadAdjacentItem: (MetaPreview) -> Unit = {},
    onSaveFocusState: (Int, Int, String?, Map<String, String>, Map<String, Int>, Map<String, String>, Int, Int) -> Unit,
    onFocusedRowKeyChanged: (String?) -> Unit = {},
    scrollToTopTrigger: Int = 0,
    onRequestLazyCatalogLoad: (String) -> Unit = {},
    onRowItemFocusedCallback: (String, Int, Boolean) -> Unit = { _, _, _ -> },
    blockLeftOnFirstExpandedItem: Boolean = false,
    onTopRowUp: (() -> Boolean)? = null,
) {
    val onRowItemFocusedPassedDown = rememberUpdatedState(onRowItemFocusedCallback)
    val defaultBringIntoViewSpec = LocalBringIntoViewSpec.current
    val sidebarExpanded = LocalSidebarExpanded.current
    val isSidebarExpanded = remember(sidebarExpanded) { derivedStateOf { sidebarExpanded } }
    val lifecycleOwner = LocalLifecycleOwner.current
    val heroPeek = LocalHeroPeek.current
    val touchHome = com.nuvio.tv.mobile.rememberTouchHome() // Hero and rows scroll as one page, by finger
    val touchHero = touchHome && heroPeek?.touchScroll == null // This hero, not the full one, is the page's top
    val useLandscapePosters = uiState.modernLandscapePostersEnabled
    val alwaysShowLandscapeClearlogo = uiState.alwaysShowLandscapeClearlogo
    val presentation = modernPresentation
    val carouselRows = presentation.rows

    val hasCollections = remember(uiState.homeRows) {
        uiState.homeRows.any { it is HomeRow.CollectionRow }
    }
    val hasCatalogs = uiState.catalogRows.isNotEmpty()
    if (hasCollections && !hasCatalogs && uiState.installedAddonsCount > 0 && uiState.isLoading) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            LoadingIndicator()
        }
        return
    }

    if (carouselRows.list.isEmpty()) {
        if (uiState.heroSectionEnabled && uiState.heroItems.isNotEmpty()) {
            Box(modifier = Modifier.fillMaxSize()) {
                com.nuvio.tv.ui.components.HeroCarousel(
                    items = uiState.heroItems.asStable(),
                    showImdbRatings = uiState.homeImdbRatingsVisibility.showRatings,
                    descriptionAutoScrollEnabled = uiState.heroDescriptionAutoScrollEnabled,
                    onItemClick = { item ->
                        onNavigateToDetail(item.id, item.apiType, "")
                    },
                    onItemFocus = { item -> onItemFocus(item) }
                )
            }
        }
        return
    }

    val livePreview = com.nuvio.tv.livetv.home.rememberHomePreview()
    val showingLive = livePreview?.active == true
    val fullScreenBackdrop = !showingLive &&
        (uiState.modernHeroFullScreenBackdropEnabled || com.nuvio.tv.mobile.rememberIsMobileView()) // The hero picture fills the phone's width
    val trailerPlaybackTarget = uiState.focusedPosterBackdropTrailerPlaybackTarget
    val effectiveAutoplayEnabled =
        !showingLive && uiState.focusedPosterBackdropTrailerEnabled &&
            (useLandscapePosters || uiState.focusedPosterBackdropExpandEnabled)
    val landscapeExpandedCardMode =
        useLandscapePosters && !com.nuvio.tv.mobile.rememberIsMobileView() &&
            effectiveAutoplayEnabled &&
            trailerPlaybackTarget == FocusedPosterTrailerPlaybackTarget.EXPANDED_CARD
    val effectiveExpandEnabled =
        (uiState.focusedPosterBackdropExpandEnabled && !useLandscapePosters && !com.nuvio.tv.mobile.rememberIsMobileView()) || // A touched card does not grow on a phone
            landscapeExpandedCardMode
    val shouldActivateFocusedPosterFlow =
        effectiveExpandEnabled ||
            (effectiveAutoplayEnabled &&
                trailerPlaybackTarget != FocusedPosterTrailerPlaybackTarget.EXPANDED_CARD)

    val carouselLookups = presentation.lookups
    val rowIndexByKey = carouselLookups.rowIndexByKey
    val rowByKey = carouselLookups.rowByKey
    val rowKeyByGlobalRowIndex = carouselLookups.rowKeyByGlobalRowIndex
    val activeRowKeys = carouselLookups.activeRowKeys
    val activeCatalogItemIds = carouselLookups.activeCatalogItemIds

    // Rows half a screen above and below are kept built. Without it the page built the next row only once it was
    // already scrolling: at the top of Home nothing had scrolled yet, so going down from Continue Watching to the
    // Apps row built the whole row below it (posters and all) in the frame the scroll started, every time: the
    // pause there. Further down, rows were already being built ahead, so the same move was quick.
    val verticalRowCacheWindow = remember {
        androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow(aheadFraction = 0.5f, behindFraction = 0.5f)
    }
    val verticalRowListState = rememberLazyListState(
        cacheWindow = verticalRowCacheWindow,
        initialFirstVisibleItemIndex = focusState.verticalScrollIndex,
        initialFirstVisibleItemScrollOffset = focusState.verticalScrollOffset
    )
    val isVerticalRowsScrollingState = remember(verticalRowListState) {
        derivedStateOf { verticalRowListState.isScrollInProgress }
    }

    val rowListStates = remember { HashMap<String, LazyListState>() }
    val loadMoreRequestedTotals = remember { HashMap<String, Int>() }

    val focusedItemByRow = remember { HashMap<String, Int>() }
    val itemIdentitySnapshot = remember { ItemIdentitySnapshot() }
    val stableFocusedItemByRow = remember { StableRef<MutableMap<String, Int>>(focusedItemByRow) }
    val stableRowListStates = remember { StableRef<MutableMap<String, LazyListState>>(rowListStates) }
    val stableLoadMoreRequestedTotals = remember { StableRef<MutableMap<String, Int>>(loadMoreRequestedTotals) }
    val enrichedCardArtStore = remember {
        EnrichedCardArtStore(Snapshot.withoutReadObservation { enrichedPreviews.value })
    }
    val targetFocusStore = remember { TargetFocusStore() }
    LaunchedEffect(enrichedPreviews) {
        snapshotFlow { enrichedPreviews.value }
            .collect { map -> enrichedCardArtStore.publish(map) }
    }
    if (focusState.hasSavedFocus && focusedItemByRow.isEmpty()) {
        // Every row is saved, so restore every row, not only the one that held focus.
        val rowsByKey = carouselRows.list.associateBy { it.key }
        focusState.focusedItemKeyByRow.forEach { (rowKey, savedItemKey) ->
            if (savedItemKey.isBlank()) return@forEach
            val row = rowsByKey[rowKey] ?: return@forEach
            val itemIndex = row.items.list.indexOfFirst { it.key == savedItemKey }
            if (itemIndex >= 0) focusedItemByRow[rowKey] = itemIndex
        }
    }

    val focusHolder = remember {
        object {
            var activeRowKey: String? = null
            var activeItemIndex: Int = 0
        }
    }
    val activeRowKey = remember { mutableStateOf<String?>(null) }
    val activeItemIndex = remember { mutableIntStateOf(0) }
    var initialAutoSelectedKey by remember { mutableStateOf<String?>(null) }
    val pendingRowFocusKey = remember { mutableStateOf<String?>(null) }
    val pendingRowFocusIndex = remember { mutableStateOf<Int?>(null) }
    val pendingRowFocusNonce = remember { mutableIntStateOf(0) }
    val restoredFromSavedState = remember { mutableStateOf(false) }
    val optionsItem = remember { mutableStateOf<ContinueWatchingItem?>(null) }
    val lastFocusedContinueWatchingIndex = remember { mutableIntStateOf(-1) }
    val lastHeroNavigationAtMs = remember { mutableLongStateOf(0L) }
    val heroFocusSettleDelayMs = remember { mutableLongStateOf(MODERN_HERO_FOCUS_DEBOUNCE_MS) }
    val isFastScrolling = remember { mutableStateOf(false) }
    val isRapidHorizontalNav = remember { mutableStateOf(false) }
    val focusedCatalogSelection = remember { mutableStateOf<FocusedCatalogSelection?>(null) }
    var lastRequestedTrailerFocusKey by remember { mutableStateOf<String?>(null) }
    val expandedCatalogFocusKey = remember { mutableStateOf<String?>(null) }
    val focusedHeroMediaNonce = remember { mutableIntStateOf(0) }
    var endedCollectionHeroVideoPlaybackKey by remember { mutableStateOf<String?>(null) }
    var endedHeroTrailerFocusKey by remember { mutableStateOf<String?>(null) }
    val expansionInteractionNonce = remember { mutableIntStateOf(0) }

    // Improved Back navigation: when focused item is not the first in a row,
    // scroll the row to the start and focus the first item instead of opening the sidebar.
    // Disabled when the sidebar owns focus (expanded) so Back can exit the app.
    val backScrollScope = rememberCoroutineScope()
    val contentHasFocus = remember { mutableStateOf(false) }
    val fullscreenHeroTrailerPlaying = remember { mutableStateOf(false) }
    val stopHeroTrailer = remember { mutableStateOf<(() -> Unit)?>(null) }
    val firstRowKey = rememberUpdatedState(carouselRows.list.firstOrNull()?.key)
    val shouldInterceptBack = remember {
        derivedStateOf {
            if (!contentHasFocus.value) return@derivedStateOf false
            if (fullscreenHeroTrailerPlaying.value) return@derivedStateOf true
            // First Back: to the start of the row. Second Back: to the first item of the first row (the top).
            val rowKey = activeRowKey.value
            rowKey != null && (activeItemIndex.intValue > 0 || rowKey != firstRowKey.value)
        }
    }
    // The slots of the active card and of a focus request still waiting for its card.
    val currentTargetSlots = remember {
        {
            val activeKey = activeRowKey.value
            val activeSlot = if (activeKey != null) {
                TargetFocusStore.slotKey(activeKey, activeItemIndex.intValue)
            } else null
            val pendingKey = pendingRowFocusKey.value
            val pendingSlot = if (pendingKey != null) {
                TargetFocusStore.slotKey(pendingKey, pendingRowFocusIndex.value ?: 0)
            } else null
            activeSlot to pendingSlot
        }
    }
    LaunchedEffect(targetFocusStore) {
        snapshotFlow(currentTargetSlots).collect { (activeSlot, pendingSlot) ->
            targetFocusStore.updateTargets(activeSlot, pendingSlot)
        }
    }
    // Focus on the first item of the first row, with Home scrolled to the top.
    suspend fun focusTopOfHome() {
        verticalRowListState.scrollToItem(0, 0)
        val firstRow = carouselRows.list.firstOrNull() ?: return
        rowListStates[firstRow.key]?.scrollToItem(0, 0)
        focusedItemByRow[firstRow.key] = 0
        activeRowKey.value = firstRow.key
        activeItemIndex.intValue = 0
        focusHolder.activeRowKey = firstRow.key
        focusHolder.activeItemIndex = 0
        pendingRowFocusKey.value = firstRow.key
        pendingRowFocusIndex.value = 0
        pendingRowFocusNonce.intValue++
    }
    IsolatedReadScope {
        BackHandler(enabled = shouldInterceptBack.value) {
            if (fullscreenHeroTrailerPlaying.value) {
                stopHeroTrailer.value?.invoke()
                return@BackHandler
            }
            val rowKey = activeRowKey.value ?: return@BackHandler
            if ((focusedItemByRow[rowKey] ?: 0) == 0) {
                backScrollScope.launch { focusTopOfHome() }
                return@BackHandler
            }
            val listState = rowListStates[rowKey]
            focusedItemByRow[rowKey] = 0
            focusHolder.activeItemIndex = 0
            activeItemIndex.intValue = 0
            pendingRowFocusKey.value = rowKey
            pendingRowFocusIndex.value = 0
            pendingRowFocusNonce.intValue++
            backScrollScope.launch {
                listState?.scrollToItem(0, 0)
            }
        }
    }

    // "Go to Apps Row" button action: the Apps row to the top, focus on its first app.
    val appsJumpNonce by AppsRowJump.nonce.collectAsState()
    LaunchedEffect(appsJumpNonce, carouselRows) {
        val appsKey = com.nuvio.tv.core.apps.INSTALLED_APPS_CATALOG_KEY
        val rowIndex = carouselRows.list.indexOfFirst { it.key == appsKey && it.items.list.isNotEmpty() }
        if (rowIndex < 0 || !AppsRowJump.takeScroll()) return@LaunchedEffect
        verticalRowListState.scrollToItem(rowIndex, 0)
        rowListStates[appsKey]?.scrollToItem(0, 0)
        focusedItemByRow[appsKey] = 0
        activeRowKey.value = appsKey
        activeItemIndex.intValue = 0
        focusHolder.activeRowKey = appsKey
        focusHolder.activeItemIndex = 0
        pendingRowFocusKey.value = appsKey
        pendingRowFocusIndex.value = 0
        pendingRowFocusNonce.intValue++
    }

    // Each press once: coming back from a title keeps the place.
    var topHandled by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger > 0 && scrollToTopTrigger != topHandled) {
            topHandled = scrollToTopTrigger
            focusTopOfHome()
        }
    }

    val currentView = LocalView.current
    val metricsHolder = PerformanceMetricsState.getHolderForHierarchy(currentView)
    LaunchedEffect(verticalRowListState) {
        snapshotFlow { verticalRowListState.isScrollInProgress }
            .collect { scrolling ->
                metricsHolder.state?.putState("HomeScrolling", scrolling.toString())
            }
    }
    val currentEnrichingItemId by rememberUpdatedState(enrichingItemId)
    LaunchedEffect(Unit) {
        snapshotFlow { currentEnrichingItemId.value != null }
            .collect { enriching ->
                metricsHolder.state?.putState("HeroEnriching", enriching.toString())
            }
    }

    // Both effects restart when the settled selection or scroll state changes. Hosting them in their
    // own scope keeps those changes from recomposing the whole home content on every focus move.
    IsolatedReadScope {
        LaunchedEffect(
            focusedCatalogSelection.value?.focusKey,
            expansionInteractionNonce.intValue,
            shouldActivateFocusedPosterFlow,
            trailerPlaybackTarget,
            uiState.focusedPosterBackdropExpandDelaySeconds,
            verticalRowListState.isScrollInProgress,
            // Re-run when the sidebar takes/returns focus so a pending expand cannot
            // complete while the user is on the Home button (#2815).
            isSidebarExpanded.value
        ) {
            // Always clear first so sidebar open / selection change collapses immediately.
            expandedCatalogFocusKey.value = null
            endedHeroTrailerFocusKey = null
            if (!shouldActivateFocusedPosterFlow) return@LaunchedEffect
            if (isSidebarExpanded.value) return@LaunchedEffect
            if (verticalRowListState.isScrollInProgress) return@LaunchedEffect
            val selection = focusedCatalogSelection.value ?: return@LaunchedEffect
            if (selection.payload !is ModernPayload.Catalog) return@LaunchedEffect
            // Fork: a song or station has no film picture to open out into.
            if (com.nuvio.tv.livetv.home.SavedHomeIds.isMusic(selection.payload.itemId)) return@LaunchedEffect
            val expansionDelayMs = (uiState.focusedPosterBackdropExpandDelaySeconds.coerceAtLeast(0) * 1000L).coerceAtLeast(150L)
            delay(expansionDelayMs)
            if (!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect
            if (shouldActivateFocusedPosterFlow &&
                !isSidebarExpanded.value &&
                !verticalRowListState.isScrollInProgress &&
                focusedCatalogSelection.value?.focusKey == selection.focusKey
            ) {
                expandedCatalogFocusKey.value = selection.focusKey
            }
        }

        LaunchedEffect(
            focusedCatalogSelection.value?.focusKey,
            effectiveAutoplayEnabled,
            verticalRowListState.isScrollInProgress
        ) {
            if (!effectiveAutoplayEnabled) {
                lastRequestedTrailerFocusKey = null
                return@LaunchedEffect
            }
            if (verticalRowListState.isScrollInProgress) return@LaunchedEffect
            val selection = focusedCatalogSelection.value ?: run {
                lastRequestedTrailerFocusKey = null
                return@LaunchedEffect
            }
            val payload = selection.payload as? ModernPayload.Catalog ?: run {
                lastRequestedTrailerFocusKey = null
                return@LaunchedEffect
            }
            if (selection.focusKey == lastRequestedTrailerFocusKey) return@LaunchedEffect
            delay(150)
            if (focusedCatalogSelection.value?.focusKey != selection.focusKey) return@LaunchedEffect
            onRequestTrailerPreview(
                payload.itemId,
                payload.trailerTitle,
                payload.trailerReleaseInfo,
                payload.trailerApiType
            )
            lastRequestedTrailerFocusKey = selection.focusKey
        }
    }

    val currentItemIdentitiesByRow = carouselLookups.itemIdentitiesByRow.map
    if (itemIdentitySnapshot.byRow !== currentItemIdentitiesByRow) {
        // Runs when the rows change, not when focus does: reading focusedItemByRow observably here
        // would subscribe this whole composable to every focus move.
        Snapshot.withoutReadObservation {
            var relocatedAny = false
            currentItemIdentitiesByRow.forEach { (rowKey, currentIdentities) ->
                val storedIndex = focusedItemByRow[rowKey]
                val relocatedIndex = findRelocatedItemIndex(
                    previousIdentities = itemIdentitySnapshot.byRow[rowKey]?.list,
                    currentIdentities = currentIdentities.list,
                    storedIndex = storedIndex
                )
                if (relocatedIndex != null && relocatedIndex != storedIndex) {
                    focusedItemByRow[rowKey] = relocatedIndex
                    // The hero reads its own index, synced by an effect keyed on the row size, so it
                    // would land a frame late and show whatever took the old index meanwhile.
                    if (rowKey == activeRowKey.value) {
                        focusHolder.activeItemIndex = relocatedIndex
                        activeItemIndex.intValue = relocatedIndex
                        // A focused card that only moves is not scrolled into view, so a card moving
                        // to the front would stay partly behind the edge the row was scrolled past.
                        rowListStates[rowKey]?.let { listState ->
                            if (relocatedIndex < listState.firstVisibleItemIndex ||
                                (relocatedIndex == listState.firstVisibleItemIndex &&
                                    listState.firstVisibleItemScrollOffset > 0)
                            ) {
                                listState.requestScrollToItem(relocatedIndex)
                            }
                        }
                    }
                    // Focus restored on return can still be waiting for its card, as when playback
                    // returns to Home before Continue Watching moves the watched card to the front.
                    if (pendingRowFocusKey.value == rowKey && pendingRowFocusIndex.value == storedIndex) {
                        pendingRowFocusIndex.value = relocatedIndex
                        pendingRowFocusNonce.intValue++
                    }
                    relocatedAny = true
                }
            }
            // The cards are composed at their new places in this frame, but the store's flow only
            // catches up after it. Until then the store still marks the old place, and the card that
            // moved into it would take focus from the card that moved away.
            if (relocatedAny) {
                val (activeSlot, pendingSlot) = currentTargetSlots()
                targetFocusStore.updateTargets(activeSlot, pendingSlot)
            }
        }
        itemIdentitySnapshot.byRow = currentItemIdentitiesByRow
    }

    LaunchedEffect(carouselRows, focusState.hasSavedFocus) {
        rowListStates.keys.retainAll(activeRowKeys)
        loadMoreRequestedTotals.keys.retainAll(activeRowKeys)
        val staleSelection = focusedCatalogSelection.value?.let { selection ->
            when (val payload = selection.payload) {
                is ModernPayload.Catalog -> !payload.itemId.startsWith("__placeholder_") && payload.itemId !in activeCatalogItemIds.set
                is ModernPayload.CollectionFolder -> carouselRows.list.none { row ->
                    row.items.list.any { item ->
                        (item.payload as? ModernPayload.CollectionFolder)?.focusKey == selection.focusKey
                    }
                }
                is ModernPayload.ContinueWatching, is ModernPayload.InstalledApp -> true
            }
        } ?: false
        if (staleSelection) {
            focusedCatalogSelection.value = null
            expandedCatalogFocusKey.value = null
        }
        val currentSelection = focusedCatalogSelection.value
        val currentCatalogPayload = currentSelection?.payload as? ModernPayload.Catalog
        if (currentSelection != null && currentCatalogPayload != null && currentCatalogPayload.itemId.startsWith("__placeholder_")) {
            val activeKey = focusHolder.activeRowKey
            val activeIdx = focusHolder.activeItemIndex
            val activeRow = activeKey?.let { rowByKey.map[it] }
            val realItem = activeRow?.items?.list?.getOrNull(activeIdx)
            val realPayload = realItem?.payload as? ModernPayload.Catalog
            if (realPayload != null && !realPayload.itemId.startsWith("__placeholder_")) {
                focusedCatalogSelection.value = FocusedCatalogSelection(
                    focusKey = realPayload.focusKey,
                    payload = realPayload
                )
                lastRequestedTrailerFocusKey = null
                expandedCatalogFocusKey.value = null
            }
        }

        carouselRows.list.forEach { row ->
            if (row.items.list.isNotEmpty() && row.key !in focusedItemByRow) {
                focusedItemByRow[row.key] = 0
            }
        }

        if (!restoredFromSavedState.value && focusState.hasSavedFocus) {
            val savedRowKey = focusState.focusedRowKey ?: when {
                focusState.focusedRowIndex == -1 && uiState.continueWatchingEnabled && uiState.continueWatchingItems.isNotEmpty() -> "continue_watching"
                focusState.focusedRowIndex >= 0 -> rowKeyByGlobalRowIndex.map[focusState.focusedRowIndex]
                else -> null
            }

            val resolvedRow = savedRowKey?.let { rowByKey.map[it] }
                ?: carouselRows.list.homeStartRow { it.key }
            if (resolvedRow != null) {
                val savedItemKey = focusState.focusedItemKeyByRow[resolvedRow.key]
                val resolvedIndex = if (savedItemKey != null) {
                    resolvedRow.items.list.indexOfFirst { it.key == savedItemKey }.coerceAtLeast(0)
                } else {
                    focusState.focusedItemIndex
                        .coerceAtLeast(0)
                        .coerceAtMost((resolvedRow.items.list.size - 1).coerceAtLeast(0))
                }

                focusHolder.activeRowKey = resolvedRow.key
                focusHolder.activeItemIndex = resolvedIndex
                activeRowKey.value = resolvedRow.key
                activeItemIndex.intValue = resolvedIndex
                focusedItemByRow[resolvedRow.key] = resolvedIndex
                pendingRowFocusKey.value = resolvedRow.key
                pendingRowFocusIndex.value = resolvedIndex
                pendingRowFocusNonce.intValue++
                restoredFromSavedState.value = true
                return@LaunchedEffect
            }
        }

        val hadActiveRow = focusHolder.activeRowKey != null
        // Start on the first poster row, not on a Live TV row or the Apps row (HomeStartRow.kt).
        val firstRow = carouselRows.list.homeStartRow { it.key }
        // Focus is on the Apps row's first app without the user having moved it: there because it is the first thing
        // that takes focus, or because Home put it there when nothing else had loaded yet. Move on to the first poster
        // row once there is one.
        val appsKey = com.nuvio.tv.core.apps.INSTALLED_APPS_CATALOG_KEY
        if (!restoredFromSavedState.value && !focusState.hasSavedFocus && focusHolder.activeRowKey == appsKey) {
            initialAutoSelectedKey = appsKey
        }
        val handOff = initialAutoSelectedKey == appsKey && focusHolder.activeRowKey == appsKey && (focusedItemByRow[appsKey] ?: 0) == 0 &&
            firstRow != null && isHomeStartRow(firstRow.key)
        if (handOff) focusHolder.activeRowKey = null
        val existingActive = focusHolder.activeRowKey?.let { rowByKey[it] }

        val resolvedActive = when {
            handOff -> firstRow
            existingActive != null -> existingActive
            hadActiveRow -> null // Wait for data to reappear
            else -> firstRow.let { first -> if (touchHero) carouselRows.list.firstOrNull { r -> r.items.list.firstOrNull()?.payload is ModernPayload.Catalog } ?: first else first } // The phone's hero is the first catalog title, not Continue Watching
        }

        if (resolvedActive != null) {
            val resolvedIndex = focusedItemByRow[resolvedActive.key]
                ?.coerceIn(0, (resolvedActive.items.size - 1).coerceAtLeast(0))
                ?: 0
            focusHolder.activeRowKey = resolvedActive.key
            focusHolder.activeItemIndex = resolvedIndex
            activeRowKey.value = resolvedActive.key
            activeItemIndex.intValue = resolvedIndex
            focusedItemByRow[resolvedActive.key] = resolvedIndex

            if ((!focusState.hasSavedFocus && !hadActiveRow) || handOff) {
                initialAutoSelectedKey = resolvedActive.key
                pendingRowFocusKey.value = resolvedActive.key
                pendingRowFocusIndex.value = resolvedIndex
                pendingRowFocusNonce.intValue++
            }
        }

        if (!restoredFromSavedState.value && carouselRows.list.isNotEmpty()) {
            restoredFromSavedState.value = true
        }
    }

    LaunchedEffect(focusState.verticalScrollIndex, focusState.verticalScrollOffset) {
        val targetIndex = focusState.verticalScrollIndex
        val targetOffset = focusState.verticalScrollOffset
        if (verticalRowListState.firstVisibleItemIndex == targetIndex &&
            verticalRowListState.firstVisibleItemScrollOffset == targetOffset
        ) {
            return@LaunchedEffect
        }
        if (targetIndex > 0 || targetOffset > 0) {
            verticalRowListState.scrollToItem(targetIndex, targetOffset)
        }
    }

    // These derive from each other inside the derivations instead of through remember keys, so
    // nothing here reads them during composition of this whole function. The focused row and item
    // change on every D-pad press, and reading them here used to recompose all of the home content.
    val activeRowState = remember(carouselRows, rowByKey) {
        derivedStateOf {
            val activeKey = activeRowKey.value
            if (activeKey == null) null
            else rowByKey[activeKey]
        }
    }
    val clampedActiveItemIndexState = remember(activeRowState) {
        derivedStateOf {
            activeRowState.value?.let { row ->
                activeItemIndex.intValue.coerceIn(0, (row.items.size - 1).coerceAtLeast(0))
            } ?: 0
        }
    }
    val activeHeroItemKeyState = remember(activeRowState, clampedActiveItemIndexState) {
        derivedStateOf {
            val row = activeRowState.value ?: return@derivedStateOf null
            row.items.getOrNull(clampedActiveItemIndexState.value)?.key ?: row.items.firstOrNull()?.key
        }
    }

    // Detect rapid horizontal navigation (holding DPAD left/right).
    // Activates only when two successive item changes occur within the SAME row within 300ms
    // (evaluated in onRowItemFocused using the previous navigation timestamp before overwriting it).
    val rapidNavSettleTrigger = remember { mutableIntStateOf(0) }
    val onRapidHorizontalNavChangeLambda = remember {
        { rapid: Boolean ->
            if (rapid) {
                isRapidHorizontalNav.value = true
                rapidNavSettleTrigger.intValue += 1
            } else if (isRapidHorizontalNav.value) {
                isRapidHorizontalNav.value = false
            }
        }
    }
    // Written from the scope below the same way rememberUpdatedState would be, for the dispose save.
    val latestActiveRowHolder = remember { mutableStateOf<HeroCarouselRow?>(null) }
    val heroRowBeforeKey = remember { mutableStateOf<String?>(null) }
    // True for a moment after the highlight leaves the Apps row: the hero's kept picture and text are from before the
    // Apps row, so they must not be held over the scroll off it (the old show showed, then the one you are on).
    val heroJustLeftApps = remember { mutableStateOf(false) }
    LaunchedEffect(heroJustLeftApps.value) {
        if (!heroJustLeftApps.value) return@LaunchedEffect
        delay(1_000)
        heroJustLeftApps.value = false
    }
    LaunchedEffect(Unit) {
        snapshotFlow { activeRowKey.value }.collect { key ->
            if (heroRowBeforeKey.value == com.nuvio.tv.core.apps.INSTALLED_APPS_CATALOG_KEY &&
                key != com.nuvio.tv.core.apps.INSTALLED_APPS_CATALOG_KEY
            ) {
                heroJustLeftApps.value = true
            }
            heroRowBeforeKey.value = key
        }
    }

    IsolatedReadScope {
        val activeRow = activeRowState.value

        LaunchedEffect(activeRow?.key, activeRow?.items?.size) {
            val row = activeRow ?: return@LaunchedEffect
            val savedIdx = focusedItemByRow[row.key] ?: 0
            val clampedIndex = savedIdx.coerceIn(0, (row.items.size - 1).coerceAtLeast(0))
            if (focusHolder.activeItemIndex != clampedIndex) {
                focusHolder.activeItemIndex = clampedIndex
                activeItemIndex.intValue = clampedIndex
            }
            focusedItemByRow[row.key] = clampedIndex
        }

        if (isRapidHorizontalNav.value) {
            LaunchedEffect(rapidNavSettleTrigger.intValue) {
                delay(heroFocusSettleDelayMs.longValue)
                isRapidHorizontalNav.value = false
            }
        }

        latestActiveRowHolder.value = activeRow
    }

    val latestCarouselRows by rememberUpdatedState(carouselRows)
    val latestVerticalRowListState by rememberUpdatedState(verticalRowListState)
    val latestRowIndexByKey = rememberUpdatedState(rowIndexByKey)
    val latestSavedScrollAnchors by rememberUpdatedState(focusState.catalogRowScrollAnchors)
    DisposableEffect(Unit) {
        onDispose {
            val row = latestActiveRowHolder.value
            val focusedRowKey = row?.key
            // Only save focus state if home screen actually had focus (focusedRowKey is not null)
            // This prevents saving invalid state like row -1 when sidebar was open
            if (focusedRowKey == null) {
                // Home screen didn't have focus, don't overwrite the saved state
                return@onDispose
            }
            
            val focusedRowIndex = focusedRowKey?.let { latestRowIndexByKey.value.map[it] } ?: -1
            val focusedItemIndex = activeItemIndex.intValue
            
            val focusedItemKeyByRow = latestCarouselRows
                .associate { rowState ->
                    val focusedIdx = focusedItemByRow[rowState.key] ?: 0
                    val itemKey = rowState.items.list.getOrNull(focusedIdx)?.key ?: ""
                    rowState.key to itemKey
                }

            val catalogRowScrollStates = latestCarouselRows
                .associate { rowState ->
                    val scrollIndex = rowListStates[rowState.key]?.firstVisibleItemIndex
                        ?: (focusedItemByRow[rowState.key] ?: 0)
                    rowState.key to scrollIndex
                }

            // A row not composed since the return has no state: keep the anchor it came back with.
            val liveRowKeys = latestCarouselRows.map { it.key }.toSet()
            val catalogRowScrollAnchors = latestSavedScrollAnchors.filterKeys { it in liveRowKeys } + latestCarouselRows
                .mapNotNull { rowState ->
                    val state = rowListStates[rowState.key] ?: return@mapNotNull null
                    // The card last measured there: an off-screen row is not re-measured when items land in front.
                    val anchorKey = (state.layoutInfo.visibleItemsInfo
                        .firstOrNull { it.index == state.firstVisibleItemIndex }?.key as? String)
                        ?.takeIf { key -> rowState.items.list.any { it.key == key } }
                        ?: rowState.items.list.getOrNull(state.firstVisibleItemIndex)?.key
                        ?: return@mapNotNull null
                    rowState.key to anchorKey
                }
                .toMap()

            onSaveFocusState(
                latestVerticalRowListState.firstVisibleItemIndex,
                latestVerticalRowListState.firstVisibleItemScrollOffset,
                focusedRowKey,
                focusedItemKeyByRow,
                catalogRowScrollStates,
                catalogRowScrollAnchors,
                focusedRowIndex,
                focusedItemIndex
            )
        }
    }

    val portraitBaseWidth = uiState.posterCardWidthDp.dp
    val portraitBaseHeight = uiState.posterCardHeightDp.dp
    val portraitModernPosterScale = 1.08f
    val landscapeModernPosterScale = 1.34f
    val portraitCatalogCardWidth = portraitBaseWidth * 0.84f * portraitModernPosterScale
    val portraitCatalogCardHeight = portraitBaseHeight * 0.84f * portraitModernPosterScale
    val landscapeCatalogCardWidth = portraitBaseWidth * 1.24f * landscapeModernPosterScale
    val landscapeCatalogCardHeight = landscapeCatalogCardWidth / 1.77f
    // Poster style reuses the portrait catalog dimensions so its artwork matches the catalogs below it.
    val continueWatchingStyle = uiState.continueWatchingCardStyle
    val continueWatchingScale = 1.34f
    val continueWatchingCardWidth = when (continueWatchingStyle) {
        ContinueWatchingCardStyle.POSTER -> portraitCatalogCardWidth
        // Wide still scales with the poster width setting so it matches the rest of the row.
        ContinueWatchingCardStyle.WIDE -> portraitBaseWidth * 2.1f
        ContinueWatchingCardStyle.CARD -> portraitBaseWidth * 1.24f * continueWatchingScale
    }
    val continueWatchingCardHeight = when (continueWatchingStyle) {
        ContinueWatchingCardStyle.POSTER -> portraitCatalogCardHeight
        ContinueWatchingCardStyle.WIDE -> continueWatchingCardWidth * WIDE_CARD_HEIGHT_RATIO
        ContinueWatchingCardStyle.CARD -> continueWatchingCardWidth / 1.77f
    }

    val localConfiguration = LocalConfiguration.current
    val screenWidth = localConfiguration.screenWidthDp.dp
    val screenHeight = localConfiguration.screenHeightDp.dp - com.nuvio.tv.mobile.systemButtonsHeight()

    val backgroundTrailerController = LocalBackgroundTrailerController.current
    val rootBackgroundColor = NuvioTheme.colors.Background
    val phoneHero = remember { com.nuvio.tv.mobile.MobileHeroTurn() } // Which title the phone's hero shows (swipe to change)
    val phoneHeroScope = rememberCoroutineScope()
    val uprightHero = touchHero && !showingLive && com.nuvio.tv.mobile.rememberIsMobileView() // Upright has a hero of its own: MobileHomeHero
    val phoneNoHero = com.nuvio.tv.mobile.LocalMobileNoHero.current
    var touchHeroHeightPx by remember { mutableFloatStateOf(0f) }
    if (touchHome) ReportHomeContentScrolled(remember(verticalRowListState) { derivedStateOf { verticalRowListState.heroScrolledPx() > TOP_BAR_LEAVES_PX } }.value)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                if (showingLive && event.key == Key.MediaStop) {
                    if (event.type == KeyEventType.KeyDown) livePreview?.stop()
                    true
                } else false
            }
            .mobileHeroDrag(phoneHero, uprightHero && !phoneNoHero, bottomPx = { touchHeroHeightPx - verticalRowListState.heroScrolledPx() })
            .mobileHeroSwipe(touchHero && !uprightHero && !phoneNoHero, bottomPx = { touchHeroHeightPx - verticalRowListState.heroScrolledPx() }) { forward ->
                if (phoneHero.count > 1) phoneHeroScope.launch { phoneHero.step(forward) }
            }
            .drawBehind {
                if ((heroPeek == null || heroPeek.pastHero()) && backgroundTrailerController?.isRenderingFor(HOME_HERO_TRAILER_OWNER) != true) drawRect(rootBackgroundColor)
            }
    ) {
            val posterCardCornerRadius = remember(uiState.posterCardCornerRadiusDp) { uiState.posterCardCornerRadiusDp.dp }
            val rowHorizontalPadding = com.nuvio.tv.mobile.mobileHomeRowPadding(52.dp) // Narrower on a phone

            val phoneCatalogsLate = rememberPhoneCatalogsLate()
            val activeCarouselItemState = remember(carouselRows, rowByKey, touchHero) {
                derivedStateOf {
                    val activeKey = activeRowKey.value
                    val phoneHeroRow = if (touchHero) pickPhoneHeroRow(carouselRows.list, phoneCatalogsLate.value) else null // The phone's hero is static: the first catalog row
                    val row = if (phoneHeroRow != null) phoneHeroRow else if (activeKey == null) null
                    else rowByKey[activeKey]
                    
                    val index = if (phoneHeroRow != null) phoneHero.index else activeItemIndex.intValue
                    val clampedIdx = row?.let {
                        index.coerceIn(0, (it.items.size - 1).coerceAtLeast(0))
                    } ?: 0
                    row?.items?.getOrNull(clampedIdx)
                }
            }

            // A highlighted Live TV or Sports card's own hero (see LiveHomeHero).
            val liveRowHeroState = com.nuvio.tv.livetv.home.LiveHomeHero.hero.collectAsStateWithLifecycle()
            val resolvedHeroState = remember(activeCarouselItemState, enrichedPreviews, enrichingItemId, uiState.heroEnrichmentEnabled, uiState.homeImdbRatingsVisibility, failedEnrichmentIds) {
                derivedStateOf {
                    val liveKey = activeRowKey.value?.takeIf { com.nuvio.tv.livetv.home.isLiveHomeRowKey(it) }
                    if (liveKey != null) {
                        val live = liveRowHeroState.value?.takeIf { it.rowKey == liveKey }
                        if (live != null) {
                            return@derivedStateOf Triple(
                                live.backdrop,
                                HeroPreview(
                                    title = live.title,
                                    logo = null,
                                    description = null,
                                    contentTypeText = null,
                                    yearText = null,
                                    secondaryHighlightText = null,
                                    imdbText = null,
                                    genres = StableList(emptyList()),
                                    poster = null,
                                    backdrop = live.backdrop,
                                    imageUrl = live.backdrop
                                ),
                                false
                            )
                        }
                    }
                    val activeCarouselItem = activeCarouselItemState.value
                    val activeItemId = activeCarouselItem?.metaPreview?.id
                    val enrichingId = enrichingItemId.value
                    val enrichmentActive = enrichingId != null && enrichingId == activeItemId

                    // Fork: a song or station changes by itself (its artist's picture, the song on air), so its own card is the current one.
                    val musicCard = activeItemId != null && com.nuvio.tv.livetv.home.SavedHomeIds.isMusic(activeItemId)
                    val enrichedItem = activeItemId?.takeUnless { musicCard }?.let { enrichedPreviews.value[it] }
                    val enrichedHero = enrichedItem?.let { activeCarouselItem.heroPreviewWith(it) }

                    val resolvedHero = when {
                        activeCarouselItem == null -> null
                        enrichmentActive -> activeCarouselItem.heroPreview
                        enrichedHero != null -> enrichedHero
                        else -> activeCarouselItem.heroPreview
                    }
                    
                    // Only use the real enrichmentActive flag from the ViewModel.
                    // Additionally, if enrichment is enabled but no enriched data exists yet
                    // for this item, treat as pending to avoid showing un-enriched addon data.
                    // Exception: if enrichment already failed for this item, show addon data.
                    // Also treat as pending when activeCarouselItem is null (row not yet resolved).
                    val heroEnrichmentEnabled = uiState.heroEnrichmentEnabled
                    val enrichmentFailed = activeItemId != null && activeItemId in failedEnrichmentIds.value
                    val effectiveEnrichmentActive = activeCarouselItem == null || enrichmentActive ||
                        (enrichedHero == null && activeItemId != null && heroEnrichmentEnabled && !enrichmentFailed && !musicCard)
                    
                    val activeRowKeyVal = activeRowKey.value
                    val activeRow = activeRowKeyVal?.let { rowByKey[it] }
                    val activeRowFallbackBackdrop = activeRow?.items?.list?.firstNotNullOfOrNull { item ->
                        item.heroPreview.backdrop?.takeIf { it.isNotBlank() }
                    }
                    
                    val heroBackdrop = firstNonBlank(
                        resolvedHero?.backdrop,
                        resolvedHero?.imageUrl,
                        resolvedHero?.poster,
                        activeRowFallbackBackdrop
                    )
                    
                    Triple(heroBackdrop, resolvedHero, effectiveEnrichmentActive)
                }
            }

            val expandedFocusedSelectionState = remember {
                derivedStateOf {
                    focusedCatalogSelection.value
                        ?.takeIf { it.focusKey == expandedCatalogFocusKey.value }
                        ?.takeIf { it.payload is ModernPayload.Catalog }
                }
            }

            val heroTrailerUrlsState = remember(trailerPreviewUrls, trailerPreviewAudioUrls) {
                derivedStateOf {
                    val expandedFocusedSelection = expandedFocusedSelectionState.value
                        ?.takeIf { it.focusKey != endedHeroTrailerFocusKey }
                    val itemId = (expandedFocusedSelection?.payload as? ModernPayload.Catalog)?.itemId
                    val url = itemId?.let { trailerPreviewUrls[it] }
                    val audioUrl = itemId?.let { trailerPreviewAudioUrls[it] }
                    url to audioUrl
                }
            }
            // Derived so that this composable only recomposes when the collection video actually
            // changes. Reading focusedCatalogSelection directly here recomposed all of the home
            // content each time a catalog card settled focus, where both values stay null.
            val collectionHeroVideoUrlState = remember {
                derivedStateOf {
                    (focusedCatalogSelection.value?.payload as? ModernPayload.CollectionFolder)?.heroVideoUrl
                }
            }
            val collectionHeroVideoPlaybackKeyState = remember {
                derivedStateOf {
                    val focusKey = focusedCatalogSelection.value?.focusKey
                    val url = collectionHeroVideoUrlState.value?.takeIf { it.isNotBlank() }
                    if (focusKey != null && url != null) "$focusKey::${focusedHeroMediaNonce.intValue}::$url" else null
                }
            }
            val isScrollStoppedState = remember(verticalRowListState) {
                derivedStateOf { !verticalRowListState.isScrollInProgress }
            }
            val shouldPlayCatalogHeroTrailerState = remember(
                isScrollStoppedState,
                effectiveAutoplayEnabled,
                trailerPlaybackTarget,
                heroTrailerUrlsState,
                isSidebarExpanded,
                isRapidHorizontalNav
            ) {
                derivedStateOf {
                    isScrollStoppedState.value &&
                        effectiveAutoplayEnabled &&
                        !isSidebarExpanded.value &&
                        !isRapidHorizontalNav.value &&
                        trailerPlaybackTarget != FocusedPosterTrailerPlaybackTarget.EXPANDED_CARD &&
                        !heroTrailerUrlsState.value.first.isNullOrBlank()
                }
            }
            val shouldPlayCollectionHeroVideoState = remember(
                showingLive,
                isScrollStoppedState,
                collectionHeroVideoUrlState,
                collectionHeroVideoPlaybackKeyState,
                endedCollectionHeroVideoPlaybackKey,
                isSidebarExpanded
            ) {
                derivedStateOf {
                    val collectionUrl = collectionHeroVideoUrlState.value
                    val collectionPlaybackKey = collectionHeroVideoPlaybackKeyState.value
                    isScrollStoppedState.value &&
                        !isSidebarExpanded.value &&
                        !showingLive && !collectionUrl.isNullOrBlank() &&
                        collectionPlaybackKey != null &&
                        endedCollectionHeroVideoPlaybackKey != collectionPlaybackKey
                }
            }
            val heroMediaDataState = remember(shouldPlayCollectionHeroVideoState, collectionHeroVideoUrlState, heroTrailerUrlsState, collectionHeroVideoPlaybackKeyState) {
                derivedStateOf {
                    val shouldPlayCollectionHeroVideo = shouldPlayCollectionHeroVideoState.value
                    val (heroTrailerUrl, heroTrailerAudioUrl) = heroTrailerUrlsState.value
                    val url = if (shouldPlayCollectionHeroVideo) collectionHeroVideoUrlState.value else heroTrailerUrl
                    val audioUrl = if (shouldPlayCollectionHeroVideo) null else heroTrailerAudioUrl
                    val playbackKey = if (shouldPlayCollectionHeroVideo) collectionHeroVideoPlaybackKeyState.value else heroTrailerUrl
                    Triple(url, audioUrl, playbackKey)
                }
            }
            val shouldPlayHeroTrailerState = remember(shouldPlayCatalogHeroTrailerState, shouldPlayCollectionHeroVideoState) {
                derivedStateOf { shouldPlayCatalogHeroTrailerState.value || shouldPlayCollectionHeroVideoState.value }
            }
            val heroMediaMutedState = remember(uiState.focusedPosterBackdropTrailerMuted) {
                derivedStateOf { uiState.focusedPosterBackdropTrailerMuted }
            }
            var heroTrailerFirstFrameRendered by remember { mutableStateOf(false) }
            IsolatedReadScope {
                LaunchedEffect(heroMediaDataState.value.third) {
                    heroTrailerFirstFrameRendered = false
                }
            }

            val liveHeroSceneState = remember(
                activeCarouselItemState,
                resolvedHeroState,
                shouldPlayHeroTrailerState,
                heroMediaDataState,
                heroMediaMutedState,
                fullScreenBackdrop
            ) {
                derivedStateOf {
                    val (heroBackdrop, resolvedHero, enrichmentActive) = resolvedHeroState.value
                    val (heroMediaUrl, heroMediaAudioUrl, heroMediaPlaybackKey) = heroMediaDataState.value
                    val preview = if (enrichmentActive) null else resolvedHero
                    ModernHeroSceneState(
                        heroBackdrop = heroBackdrop,
                        preview = preview,
                        enrichmentActive = enrichmentActive,
                        shouldPlayTrailer = shouldPlayHeroTrailerState.value,
                        trailerFirstFrameRendered = heroTrailerFirstFrameRendered,
                        trailerUrl = heroMediaUrl,
                        trailerAudioUrl = heroMediaAudioUrl,
                        trailerPlaybackKey = heroMediaPlaybackKey,
                        trailerMuted = heroMediaMutedState.value,
                        fullScreenBackdrop = fullScreenBackdrop,
                        previewFinal = activeCarouselItemState.value?.payload is ModernPayload.CollectionFolder
                    )
                }
            }
            val stableHeroRef = remember { arrayOfNulls<ModernHeroSceneState>(1) }
            val latestLiveHeroSceneState = rememberUpdatedState(liveHeroSceneState)

            val heroSceneStateLambda = remember {
                {
                    val currentLive = latestLiveHeroSceneState.value.value
                    // Just off the Apps row, the kept hero is from before it: follow the live one through the scroll.
                    val isScrolling = latestVerticalRowListState.isScrollInProgress && !heroJustLeftApps.value
                    val isRapidNav = isRapidHorizontalNav.value
                    stableHeroRef[0] = nextStableHeroSceneState(
                        currentLive = currentLive,
                        stable = stableHeroRef[0],
                        isScrolling = isScrolling,
                        isRapidNav = isRapidNav
                    )
                    resolveHeroSceneState(
                        currentLive = currentLive,
                        stable = stableHeroRef[0],
                        isScrolling = isScrolling,
                        isRapidNav = isRapidNav
                    )
                }
            }

            val isFullScreenState = remember {
                derivedStateOf { latestLiveHeroSceneState.value.value.fullScreenBackdrop }
            }
            val isFullScreenLambda = remember {
                { isFullScreenState.value }
            }

            val localDensity = LocalDensity.current
            val rowsViewportHeightFraction = com.nuvio.tv.mobile.mobileHomeRowsFraction(if (useLandscapePosters) 0.49f else 0.52f) // Phone pushes the rows down to show the hero
            val rowsViewportHeight = remember(screenHeight, rowsViewportHeightFraction) { screenHeight * rowsViewportHeightFraction }
            val rowTitleLineHeight = MaterialTheme.typography.titleMedium.lineHeight
            val rowTitleHeight = remember(rowTitleLineHeight, localDensity) {
                with(localDensity) {
                    runCatching { rowTitleLineHeight.toDp() }
                        .getOrDefault(NuvioTheme.spacing.xl)
                }
            }
            val heroBackdropHeight = remember(screenHeight, rowsViewportHeight, rowTitleHeight) { (screenHeight - rowsViewportHeight + rowTitleHeight + MODERN_ROW_TITLE_GAP).coerceAtMost(screenHeight) }
            val inputMode = androidx.compose.ui.platform.LocalInputModeManager.current
            val verticalRowBringIntoViewSpec = remember(touchHome, inputMode, localDensity, defaultBringIntoViewSpec, rowTitleHeight) {
                val topInsetPx = with(localDensity) { (rowTitleHeight + MODERN_ROW_TITLE_GAP + NuvioTheme.spacing.xxs).toPx() } // Room for the whole title above the card
                @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
                object : BringIntoViewSpec {
                    override val scrollAnimationSpec: AnimationSpec<Float> = defaultBringIntoViewSpec.scrollAnimationSpec
                    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                        if (touchHome && inputMode.inputMode == androidx.compose.ui.input.InputMode.Touch) return 0f // Touch scrolling only; a focus request must not move the phone's list
                        val currentLeadingEdge = offset
                        if (abs(currentLeadingEdge - topInsetPx) < 1f) return 0f
                        val distance = currentLeadingEdge - topInsetPx
                        if (distance < 0f && !verticalRowListState.canScrollBackward) return 0f
                        return distance
                    }
                }
            }
            val contentFocusRequester = LocalContentFocusRequester.current
            val lighterArt by PerformanceMode.active.collectAsState()
            val heroScreenWidthPx = with(localDensity) { screenWidth.roundToPx() }
            val heroMediaWidthPx = remember(screenWidth, localDensity, fullScreenBackdrop, lighterArt) {
                with(localDensity) {
                    if (fullScreenBackdrop) screenWidth.roundToPx()
                    else (screenWidth * MODERN_HERO_MEDIA_WIDTH_FRACTION).roundToPx()
                }.let { PerformanceMode.backdropPx(it, heroScreenWidthPx, lighterArt) }.coerceAtLeast(1)
            }
            val heroMediaHeightPx = remember(heroBackdropHeight, screenHeight, localDensity, fullScreenBackdrop, heroScreenWidthPx, lighterArt) {
                with(localDensity) {
                    if (fullScreenBackdrop) screenHeight.roundToPx()
                    else heroBackdropHeight.roundToPx()
                }.let { PerformanceMode.backdropPx(it, heroScreenWidthPx, lighterArt) }.coerceAtLeast(1)
            }

            val heroMediaModifier = remember(heroBackdropHeight, screenHeight, fullScreenBackdrop) {
                if (fullScreenBackdrop) {
                    Modifier.align(Alignment.TopStart).fillMaxWidth().height(screenHeight)
                } else {
                    Modifier.align(Alignment.TopEnd).offset(x = NuvioTheme.spacing.huge).fillMaxWidth(MODERN_HERO_MEDIA_WIDTH_FRACTION).height(heroBackdropHeight)
                }
            }

            val onTrailerEndedLambda = remember(shouldPlayCollectionHeroVideoState, collectionHeroVideoPlaybackKeyState) {
                {
                    val playbackKey = collectionHeroVideoPlaybackKeyState.value
                    if (shouldPlayCollectionHeroVideoState.value && playbackKey != null) {
                        endedCollectionHeroVideoPlaybackKey = playbackKey
                    } else {
                        endedHeroTrailerFocusKey = expandedCatalogFocusKey.value
                    }
                }
            }
            val onFirstFrameRenderedLambda = remember { { heroTrailerFirstFrameRendered = true } }
            val isHeroTrailerPlayingFullscreenState = remember(
                fullScreenBackdrop,
                shouldPlayCatalogHeroTrailerState,
                shouldPlayCollectionHeroVideoState
            ) {
                derivedStateOf {
                    fullScreenBackdrop &&
                        (shouldPlayCatalogHeroTrailerState.value || shouldPlayCollectionHeroVideoState.value) &&
                        heroTrailerFirstFrameRendered
                }
            }
            LaunchedEffect(isHeroTrailerPlayingFullscreenState) {
                androidx.compose.runtime.snapshotFlow { isHeroTrailerPlayingFullscreenState.value }.collect { playing ->
                    fullscreenHeroTrailerPlaying.value = playing
                }
            }
            androidx.compose.runtime.SideEffect {
                stopHeroTrailer.value = onTrailerEndedLambda
            }

            if (!phoneNoHero && !uprightHero) Box(Modifier.fillMaxSize().graphicsLayer { if (touchHero) translationY = -verticalRowListState.heroScrolledPx() }.hiddenUnderHeroLanding(heroPeek)) { // The phone's hero scrolls up and away with the rows
            if (livePreview?.active == true) {
                com.nuvio.tv.livetv.home.HomePreviewSurface(
                    livePreview,
                    Modifier.align(Alignment.TopEnd)
                        .padding(top = 16.dp, end = 28.dp)
                        .height(screenHeight - rowsViewportHeight - 32.dp)
                        .aspectRatio(16f / 9f, matchHeightConstraintsFirst = true)
                )
            } else ModernHeroSection(
                heroSceneState = heroSceneStateLambda,
                isFullScreen = isFullScreenLambda,
                heroMediaWidthPx = heroMediaWidthPx,
                heroMediaHeightPx = heroMediaHeightPx,
                modifier = heroMediaModifier.then(if (fullScreenBackdrop) Modifier.underSideMenu() else Modifier).hiddenUnderAppsRowBackdrop(),
                onTrailerEnded = onTrailerEndedLambda,
                onFirstFrameRendered = onFirstFrameRenderedLambda
            )
            // A highlighted Apps-row app replaces the hero picture with its own artwork.
            val appsRowShowing = AppsRowBackdrop(coverHero = true)

            val mobileHeroExtra = com.nuvio.tv.mobile.mobileDp(0.dp, 44.dp) // Fork
            val mobileHeroEnd = com.nuvio.tv.mobile.mobileDp(NuvioTheme.spacing.xxxl, rowHorizontalPadding) // Fork
            val mobileHeroWidth = com.nuvio.tv.mobile.mobileDp(MODERN_HERO_TEXT_WIDTH_FRACTION.dp, 1.dp).value // Fork
            val heroMetadataModifier = remember(rowHorizontalPadding, rowsViewportHeight, mobileHeroExtra, mobileHeroEnd, mobileHeroWidth) {
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = rowHorizontalPadding, end = mobileHeroEnd, bottom = NuvioTheme.spacing.none + rowsViewportHeight + NuvioTheme.spacing.lg + mobileHeroExtra) // Room for View Details on a phone
                    .fillMaxWidth(mobileHeroWidth) // Full width, centred, on a phone
            }

            // A highlighted Live TV or Sports card gets its own text block (LiveHeroTitle).
            val liveHeroShownState = remember(livePreview) {
                derivedStateOf {
                    val liveKey = activeRowKey.value?.takeIf { com.nuvio.tv.livetv.home.isLiveHomeRowKey(it) }
                    livePreview?.rowHero ?: liveRowHeroState.value?.takeIf { liveKey != null && it.rowKey == liveKey }
                }
            }
            IsolatedReadScope {
                // Only one title block owns this space. The movie block keeps its last
                // title during rapid navigation and must leave composition on a live row.
                val liveHero = liveHeroShownState.value
                if (liveHero != null) {
                    com.nuvio.tv.livetv.home.LiveHeroTitle(liveHero, heroMetadataModifier)
                } else if (!appsRowShowing) { // The Apps row shows no title
                    HeroTitleBlock(
                        previewProvider = {
                            val state = heroSceneStateLambda()
                            if (isRapidHorizontalNav.value || state.enrichmentActive) null else state.preview
                        },
                        enrichmentActive = { !isRapidHorizontalNav.value && heroSceneStateLambda().enrichmentActive },
                        portraitMode = !useLandscapePosters,
                        showImdbRatings = uiState.homeImdbRatingsVisibility.showRatings,
                        mdbListShowOnHero = uiState.mdbListShowOnHero,
                        mdbListRatingOrder = uiState.mdbListRatingOrder,
                        descriptionAutoScrollEnabled = uiState.heroDescriptionAutoScrollEnabled,
                        modifier = heroMetadataModifier
                    )
                }
            }
            } // End of the hero Box

            val latestOnFocusedRowKeyChanged by rememberUpdatedState(onFocusedRowKeyChanged)
            val onActiveRowKeyChangeLambda = remember {
                { key: String? ->
                    // Live TV and Sports cards aren't movies, so the last movie
                    // highlighted (and its trailer) lets go when you move onto one of their rows.
                    if (key != null && com.nuvio.tv.livetv.home.isLiveHomeRowKey(key)) {
                        focusedCatalogSelection.value = null
                        expandedCatalogFocusKey.value = null
                    }
                    focusHolder.activeRowKey = key
                    activeRowKey.value = key
                    // saveFocusState only runs on dispose, which a system Home press never
                    // triggers, so report the focused row as it changes instead.
                    latestOnFocusedRowKeyChanged(key)
                }
            }
            val onActiveItemIndexChangeLambda = remember { { index: Int -> focusHolder.activeItemIndex = index; activeItemIndex.intValue = index } }
            val onLastHeroNavigationAtMsChangeLambda = remember { { ms: Long -> lastHeroNavigationAtMs.longValue = ms } }
            val onHeroFocusSettleDelayChangeLambda = remember { { delay: Long -> heroFocusSettleDelayMs.longValue = delay } }
            val onLastFocusedContinueWatchingIndexChangeLambda = remember { { index: Int -> lastFocusedContinueWatchingIndex.intValue = index } }
            val onFocusedCatalogSelectionChangeLambda = remember { { selection: FocusedCatalogSelection? -> focusedCatalogSelection.value = selection } }
            val onFocusedHeroMediaNonceChangeLambda = remember { { nonce: Int -> focusedHeroMediaNonce.intValue = nonce } }
            val onExpansionInteractionNonceChangeLambda = remember { { nonce: Int -> expansionInteractionNonce.intValue = nonce } }
            val onFastScrollingChangedLambda = remember { { scrolling: Boolean -> isFastScrolling.value = scrolling } }
            val onExpandedCatalogFocusKeyChangeLambda = remember { { key: String? -> expandedCatalogFocusKey.value = key } }
            val onBackdropInteractionLambda = remember { { expansionInteractionNonce.intValue++; Unit } }
            val onContinueWatchingOptionsLambda = remember { { item: ContinueWatchingItem -> optionsItem.value = item } }
            val onPendingRowFocusClearedLambda = remember {
                {
                    pendingRowFocusKey.value = null
                    pendingRowFocusIndex.value = null
                }
            }
            val onRowItemFocusedInternalLambda = remember(onRowItemFocusedPassedDown) {
                { rowKey: String, index: Int, isCw: Boolean ->
                    onRowItemFocusedPassedDown.value.invoke(rowKey, index, isCw)
                }
            }
            val stableExpandedTrailerPreviewUrl = remember(heroTrailerUrlsState) { { heroTrailerUrlsState.value.first } }
            val stableExpandedTrailerPreviewAudioUrl = remember(heroTrailerUrlsState) { { heroTrailerUrlsState.value.second } }
            val stableTrailerPreviewUrls = remember(trailerPreviewUrls) { trailerPreviewUrls.asStable() }
            val stableTrailerPreviewAudioUrls = remember(trailerPreviewAudioUrls) { trailerPreviewAudioUrls.asStable() }

            val stableOnRequestLazyCatalogLoad = remember(onRequestLazyCatalogLoad) {
                { catalogKey: String -> onRequestLazyCatalogLoad(catalogKey) }
            }
            val stableOnItemFocus = remember(onItemFocus) { { item: MetaPreview -> onItemFocus(item) } }
            val stableOnPreloadAdjacentItem = remember(onPreloadAdjacentItem) { { item: MetaPreview -> onPreloadAdjacentItem(item) } }

            val heroSpace = when {
                !touchHome || phoneNoHero -> 0.dp
                touchHero -> screenHeight - rowsViewportHeight
                else -> with(localDensity) { screenHeight - heroPeek!!.heightPx(screenHeight.toPx(), PEEK_BOTTOM_MARGIN.toPx()).toDp() }
            }
            touchHeroHeightPx = with(localDensity) { heroSpace.toPx() }
            ModernHomeRowsList(
                homePreview = livePreview,
                carouselRows = carouselRows,
                verticalRowListState = verticalRowListState,
                focusedItemByRow = stableFocusedItemByRow,
                rowListStates = stableRowListStates,
                loadMoreRequestedTotals = stableLoadMoreRequestedTotals,
                focusState = focusState,
                activeRowKey = activeRowKey,
                activeItemIndex = activeItemIndex,
                isFastScrolling = isFastScrolling,
                onFastScrollingChanged = onFastScrollingChangedLambda,
                contentFocusRequester = contentFocusRequester,
                rowsViewportHeight = rowsViewportHeight,
                mobileHeroSpace = heroSpace,
                byTouch = touchHome,
                catalogBottomPadding = NuvioTheme.spacing.none,
                verticalRowBringIntoViewSpec = verticalRowBringIntoViewSpec,
                onRowItemFocusedInternal = onRowItemFocusedInternalLambda,
                onNavigateToDetail = onNavigateToDetail,
                onNavigateToFolderDetail = onNavigateToFolderDetail,
                onFolderLongPress = onFolderLongPress,
                onLoadMoreCatalog = onLoadMoreCatalog,
                onContinueWatchingClick = onContinueWatchingClick,
                onContinueWatchingOptions = onContinueWatchingOptionsLambda,
                onRequestLazyCatalogLoad = stableOnRequestLazyCatalogLoad,
                onBackdropInteraction = onBackdropInteractionLambda,
                onItemFocus = stableOnItemFocus,
                onPreloadAdjacentItem = stableOnPreloadAdjacentItem,
                onExpandedCatalogFocusKeyChange = onExpandedCatalogFocusKeyChangeLambda,
                isCatalogItemWatched = isCatalogItemWatched,
                onCatalogItemLongPress = onCatalogItemLongPress,
                enrichedCardArtStore = enrichedCardArtStore,
                targetFocusStore = targetFocusStore,
                onRapidHorizontalNavChange = onRapidHorizontalNavChangeLambda,
                trailerPreviewUrls = stableTrailerPreviewUrls,
                trailerPreviewAudioUrls = stableTrailerPreviewAudioUrls,
                useLandscapePosters = useLandscapePosters,
                alwaysShowLandscapeClearlogo = alwaysShowLandscapeClearlogo,
                showLabels = uiState.posterLabelsEnabled,
                posterCardCornerRadius = posterCardCornerRadius,
                focusedPosterBackdropTrailerMuted = uiState.focusedPosterBackdropTrailerMuted,
                effectiveExpandEnabled = effectiveExpandEnabled,
                effectiveAutoplayEnabled = effectiveAutoplayEnabled,
                trailerPlaybackTarget = trailerPlaybackTarget,
                expandedCatalogFocusKey = expandedCatalogFocusKey,
                expandedTrailerPreviewUrl = stableExpandedTrailerPreviewUrl,
                expandedTrailerPreviewAudioUrl = stableExpandedTrailerPreviewAudioUrl,
                portraitCatalogCardWidth = portraitCatalogCardWidth,
                portraitCatalogCardHeight = portraitCatalogCardHeight,
                landscapeCatalogCardWidth = landscapeCatalogCardWidth,
                landscapeCatalogCardHeight = landscapeCatalogCardHeight,
                continueWatchingCardWidth = continueWatchingCardWidth,
                continueWatchingCardHeight = continueWatchingCardHeight,
                blurUnwatchedEpisodes = uiState.blurUnwatchedEpisodes,
                useEpisodeThumbnails = uiState.useEpisodeThumbnailsInCw,
                continueWatchingCardStyle = continueWatchingStyle,
                continueWatchingCornerRadius = uiState.posterCardCornerRadiusDp.dp,
                pendingRowFocusKey = pendingRowFocusKey,
                pendingRowFocusIndex = pendingRowFocusIndex,
                pendingRowFocusNonce = pendingRowFocusNonce,
                onPendingRowFocusCleared = onPendingRowFocusClearedLambda,
                onActiveRowKeyChange = onActiveRowKeyChangeLambda,
                onActiveItemIndexChange = onActiveItemIndexChangeLambda,
                lastHeroNavigationAtMs = lastHeroNavigationAtMs,
                onLastHeroNavigationAtMsChange = onLastHeroNavigationAtMsChangeLambda,
                onHeroFocusSettleDelayChange = onHeroFocusSettleDelayChangeLambda,
                lastFocusedContinueWatchingIndex = lastFocusedContinueWatchingIndex,
                onLastFocusedContinueWatchingIndexChange = onLastFocusedContinueWatchingIndexChangeLambda,
                focusedCatalogSelection = focusedCatalogSelection,
                onFocusedCatalogSelectionChange = onFocusedCatalogSelectionChangeLambda,
                focusedHeroMediaNonce = focusedHeroMediaNonce,
                onFocusedHeroMediaNonceChange = onFocusedHeroMediaNonceChangeLambda,
                onExpansionInteractionNonceChange = onExpansionInteractionNonceChangeLambda,
                blockLeftOnFirstExpandedItem = blockLeftOnFirstExpandedItem,
                onTopRowUp = onTopRowUp,
                isVerticalRowsScrollingState = isVerticalRowsScrollingState,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .onFocusChanged { contentHasFocus.value = it.hasFocus }
            )

            if (touchHero && !phoneNoHero) PhoneHero(
                rows = carouselRows,
                late = phoneCatalogsLate,
                activeRowKey = activeRowKey,
                turn = phoneHero,
                uiState = uiState,
                enrichedPreviews = enrichedPreviews,
                failedEnrichmentIds = failedEnrichmentIds,
                upright = uprightHero,
                height = heroSpace,
                onItemFocus = stableOnItemFocus,
                onPreloadAdjacentItem = stableOnPreloadAdjacentItem,
                onNavigateToDetail = onNavigateToDetail,
                modifier = Modifier.graphicsLayer { translationY = -verticalRowListState.heroScrolledPx() }
            )
    }

    val selectedOptionsItem = optionsItem.value
    if (selectedOptionsItem != null) {
        ContinueWatchingOptionsDialog(
            item = selectedOptionsItem,
            onDismiss = { optionsItem.value = null },
            onRemove = {
                // A YouTube video sits in its own row: the focus stays there, not in Continue Watching.
                val fromYoutubeRow = com.nuvio.tv.youtube.YouTubeProgress.isYouTubeId(selectedOptionsItem.contentId())
                val rowItems = if (fromYoutubeRow) uiState.youtubeContinueWatchingItems else uiState.continueWatchingItems
                val targetIndex = if (rowItems.size <= 1) null
                else (lastFocusedContinueWatchingIndex.intValue).coerceAtMost(rowItems.size - 2).coerceAtLeast(0)
                pendingRowFocusKey.value = if (targetIndex != null) {
                    if (fromYoutubeRow) MODERN_YOUTUBE_ROW_KEY else "continue_watching"
                } else null
                pendingRowFocusIndex.value = targetIndex
                pendingRowFocusNonce.intValue++
                onRemoveContinueWatching(
                    selectedOptionsItem.contentId(),
                    selectedOptionsItem.season(),
                    selectedOptionsItem.episode(),
                    selectedOptionsItem is ContinueWatchingItem.NextUp
                )
                optionsItem.value = null
            },
            onDetails = {
                onContinueWatchingDetails(selectedOptionsItem)
                optionsItem.value = null
            },
            onStartFromBeginning = {
                onContinueWatchingStartFromBeginning(selectedOptionsItem)
                optionsItem.value = null
            },
            showPlayManually = showContinueWatchingManualPlayOption,
            onPlayManually = {
                onContinueWatchingPlayManually(selectedOptionsItem)
                optionsItem.value = null
            },
            onMarkWatched = {
                val targetIndex = if (uiState.continueWatchingItems.size <= 1) null
                else lastFocusedContinueWatchingIndex.intValue.coerceAtMost(uiState.continueWatchingItems.lastIndex)
                pendingRowFocusKey.value = if (targetIndex != null) "continue_watching" else null
                pendingRowFocusIndex.value = targetIndex
                pendingRowFocusNonce.intValue++
                onMarkContinueWatchingWatched(selectedOptionsItem)
                optionsItem.value = null
            },
            // A YouTube video has no details page.
            showDetails = !com.nuvio.tv.youtube.YouTubeProgress.isYouTubeId(selectedOptionsItem.contentId())
        )
    }
}
