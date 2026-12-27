package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.domain.model.LibrarySourceMode
import com.nuvio.tv.core.tracking.providerId
import com.nuvio.tv.ui.appearance.LocalNotflixPresentation

import com.nuvio.tv.ui.theme.NuvioTheme

import androidx.activity.compose.ReportDrawnWhen
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import android.util.Log
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.domain.model.HomeLayout
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.isSeriesLikeType
import com.nuvio.tv.data.mediaserver.ServerCatalog
import com.nuvio.tv.livetv.home.HomeVodPosterActions
import com.nuvio.tv.livetv.ondemand.PlaylistDownloadPick
import com.nuvio.tv.livetv.ondemand.VodHomeIds
import com.nuvio.tv.livetv.ondemand.rememberPlaylistDownloadAction
import com.nuvio.tv.ui.components.ErrorState
import com.nuvio.tv.ui.components.LoadingIndicator
import com.nuvio.tv.ui.components.LocalStartupLoadingState
import com.nuvio.tv.ui.components.LocalStartupSplashEnabled
import com.nuvio.tv.ui.components.shouldShowHomeStartupLoader
import com.nuvio.tv.ui.components.PosterCardDefaults
import com.nuvio.tv.ui.components.PosterCardStyle
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.posteroptions.PosterListPickerDialog
import com.nuvio.tv.ui.components.posteroptions.PosterOptionsDialog
import com.nuvio.tv.core.tracking.supportsMembershipFor
import com.nuvio.tv.data.local.StartupAuthNotice
import com.nuvio.tv.ui.components.posteroptions.TrackingRemovalConfirmationDialog
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private data class HomePosterOptionsTarget(
    val item: MetaPreview,
    val addonBaseUrl: String,
    val playlist: HomeVodPosterActions? = null,
)

internal val LocalHomeContinueWatchingDownload = compositionLocalOf<(ContinueWatchingItem) -> (() -> Unit)?> { { null } }

/** Under the splash: time for the first cards to draw their pictures. */
private const val HOME_SETTLE_MS = 600L
private const val HOME_STABLE_GATE_TIMEOUT_MS = 5_000L

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel = hiltViewModel(),
    onNavigateToDetail: (String, String, String) -> Unit,
    onNavigateToBillboardPlay: (String, String, String, Boolean) -> Unit,
    onContinueWatchingDetails: (ContinueWatchingItem) -> Unit,
    onContinueWatchingClick: (ContinueWatchingItem) -> Unit = onContinueWatchingDetails,
    onContinueWatchingStartFromBeginning: (ContinueWatchingItem) -> Unit = onContinueWatchingClick,
    onContinueWatchingPlayManually: (ContinueWatchingItem) -> Unit = onContinueWatchingClick,
    onNavigateToCatalogSeeAll: (String, String, String) -> Unit = { _, _, _ -> },
    onNavigateToFolderDetail: (String, String) -> Unit = { _, _ -> },
    onDownloadCatalogMovie: ((MetaPreview) -> Unit)? = null,
    onDownloadContinueWatching: ((ContinueWatchingItem) -> Unit)? = null,
    onDownloadCatalogSeries: ((MetaPreview, String) -> Unit)? = null,
    onNavigateToSettings: () -> Unit = {},
    /** M66: KIDS notice shortcut to Settings → Integraciones → Notflix. */
    onNavigateToNotflixIntegrations: () -> Unit = {},
    onOpenMusic: () -> Unit = {},
    onOpenLibrary: () -> Unit = {}, // The gear panel's Library button
    /** Empty Home without add-ons: shortcut to the add-on manager (install by link or QR). */
    onNavigateToAddons: () -> Unit = {},
    onOpenWatchParty: (com.nuvio.tv.core.party.ActiveParty) -> Unit = {} // Watch Party in the gear panel
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val notflix = LocalNotflixPresentation.current.active
    val notflixEnriched by viewModel.enrichedPreviews.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel, notflix) {
        viewModel.setNotflixPresentation(notflix)
    }


    // Home was the only major screen without a lifecycle observer, so nothing ever told it to
    // look at its catalogs again.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.beginShuffleHomeVisit()
                viewModel.refreshHomeCatalogsIfStale()
                viewModel.refreshContinueWatchingIfReleased()
                viewModel.refreshLibraryPremieresIfStale()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val initialCwResolved by viewModel.initialCwResolved.collectAsStateWithLifecycle()
    val effectiveAutoplayEnabled by viewModel.effectiveAutoplayEnabled.collectAsStateWithLifecycle()
    val hasCatalogContent = uiState.catalogRows.any { it.items.isNotEmpty() }
    val hasCollectionContent = uiState.homeRows.any { it is HomeRow.CollectionRow }
    val hasInstalledAppsContent = uiState.homeRows.any { it is HomeRow.InstalledApps && it.apps.isNotEmpty() }
    val hasHeroContent = uiState.heroItems.isNotEmpty()
    val modernPresentationReady = if (uiState.homeLayout != HomeLayout.MODERN) {
        true
    } else {
        val hasModernPresentationRows by viewModel.hasModernPresentationRows.collectAsStateWithLifecycle()
        hasModernPresentationRows ||
            (uiState.heroSectionEnabled && hasHeroContent && !hasCatalogContent && !hasCollectionContent)
    }
    val scrollToTopTrigger by viewModel.scrollToTopTrigger.collectAsStateWithLifecycle()
    var hasShownInitialHomeContent by rememberSaveable { mutableStateOf(false) }
    // Once we've shown stable home content, never go back to loading gate.
    var homeStableGateReleased by rememberSaveable { mutableStateOf(false) }
    // Track that catalog loading has started at least once (isLoading went true→false).
    var catalogLoadingStarted by rememberSaveable { mutableStateOf(false) }
    val homeRevealState = remember { MutableTransitionState(hasShownInitialHomeContent) }
    var posterOptionsTarget by remember { mutableStateOf<HomePosterOptionsTarget?>(null) }
    val cardPreview = if (notflix) rememberNotflixPreviewSession(viewModel, uiState, posterOptionsTarget != null || uiState.showPosterListPicker) else null
    // M28: personal rows from official library/recommendations; Notflix only.
    val personalRows = if (notflix) hiltViewModel<NotflixPersonalRowsViewModel>() else null
    val myListItems = personalRows?.myList?.collectAsStateWithLifecycle()?.value.orEmpty()
    val top10MoviesItems = personalRows?.top10Movies?.collectAsStateWithLifecycle()?.value.orEmpty()
    val top10SeriesItems = personalRows?.top10Series?.collectAsStateWithLifecycle()?.value.orEmpty()
    val top10KidsItems = personalRows?.top10Kids?.collectAsStateWithLifecycle()?.value.orEmpty()
    val personalProfile = personalRows?.activeProfileId?.collectAsStateWithLifecycle()?.value
    val because = personalRows?.becauseYouWatched?.collectAsStateWithLifecycle()?.value?.takeIf { it.profileId == personalProfile }
    val myListTitle = stringResource(R.string.notflix_my_list)
    val becauseTitle = because?.let { stringResource(R.string.notflix_for_you) }
    val countryOverride by NotflixCountryPreference.selectedCountry.collectAsStateWithLifecycle()
    val homeLocale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    val countryName = remember(countryOverride, homeLocale) {
        val code = NotflixCountryPreference.resolveCountryCode(homeLocale, countryOverride)
        NotflixCountryPreference.displayCountryName(code, homeLocale)
    }
    val top10MoviesTitle = stringResource(R.string.top10_movies_country, countryName)
    val top10SeriesTitle = stringResource(R.string.top10_series_country, countryName)
    val top10KidsTitle = stringResource(R.string.top10_kids_country, countryName)
    val myListRow = remember(myListItems, myListTitle) { notflixPersonalRow(NOTFLIX_MY_LIST_KEY, myListTitle, myListItems) }
    val becauseRow = remember(because, becauseTitle) {
        if (because != null && becauseTitle != null) notflixPersonalRow(NOTFLIX_BECAUSE_KEY, becauseTitle, because.items) else null
    }
    val top10MoviesRow = remember(top10MoviesItems, top10MoviesTitle) {
        notflixPersonalRow(NOTFLIX_TOP10_MOVIES_KEY, top10MoviesTitle, top10MoviesItems)
    }
    val top10SeriesRow = remember(top10SeriesItems, top10SeriesTitle) {
        notflixPersonalRow(NOTFLIX_TOP10_SERIES_KEY, top10SeriesTitle, top10SeriesItems)
    }
    val top10KidsRow = remember(top10KidsItems, top10KidsTitle) {
        notflixPersonalRow(NOTFLIX_TOP10_KIDS_KEY, top10KidsTitle, top10KidsItems)
    }
    val latestCardUi = androidx.compose.runtime.rememberUpdatedState(uiState)
    val notflixCardActions = remember(viewModel, uiState.librarySourceMode) {
        notflixCardActionHost(
            status = { item ->
                val key = homeItemStatusKey(item.id, item.apiType)
                val state = latestCardUi.value
                // The card dims from the live watched sets, so the action reads them too; movieWatchedStatus is
                // only loaded for Nuvio posters and went stale here (promoter 09-11: button never flipped).
                val pending = key in state.movieWatchedPending
                val isSeries = item.apiType.equals("series", ignoreCase = true) || item.apiType.equals("tv", ignoreCase = true)
                val live = if (isSeries) item.id in state.fullyWatchedSeriesIds else item.id in state.watchedMovieIds
                NotflixCardStatus(state.posterLibraryMembership[key], key in state.posterLibraryPending,
                    if (pending) state.movieWatchedStatus[key] ?: live else live, pending)
            },
            manageLists = uiState.librarySourceMode != LibrarySourceMode.LOCAL,
            onExpanded = { viewModel.refreshPosterLibraryStatus(it) },
            onLibrary = { item, base ->
                if (latestCardUi.value.librarySourceMode != LibrarySourceMode.LOCAL) viewModel.openPosterListPicker(item, base)
                else viewModel.togglePosterLibrary(item, base)
            },
            onWatched = { item ->
                if (item.apiType.equals("movie", ignoreCase = true)) viewModel.togglePosterMovieWatched(item)
                else viewModel.togglePosterSeriesWatched(item)
            },
            onHide = { item -> viewModel.hideTitle(item) }
        )
    }
    val onFolderLongPress = homeMixMenu(onOpen = onNavigateToFolderDetail)

    LaunchedEffect(uiState.homeLayout) {
        if (uiState.homeLayout != HomeLayout.MODERN) {
            HeroBackdropState.update(null)
        }
    }

    // Notify ViewModel of locale changes after activity recreation
    LaunchedEffect(Unit) {
        viewModel.notifyLocaleChanged()
    }

    val movieWatchedStatus = uiState.movieWatchedStatus
    // Use a stable lambda whose identity NEVER changes. The lambda captures
    // movieWatchedStatus via rememberUpdatedState so it always reads the latest
    // value without forcing downstream recomposition from lambda identity change.
    val latestMovieWatchedStatus = androidx.compose.runtime.rememberUpdatedState(movieWatchedStatus)
    val isCatalogItemWatched: (MetaPreview) -> Boolean = remember {
        { item: MetaPreview -> latestMovieWatchedStatus.value[homeItemStatusKey(item.id, item.apiType)] == true }
    }
    // On Demand rows' cards open and show options like on the On Demand page.
    val vodActions = com.nuvio.tv.livetv.home.LocalHomeVodActions.current
    val onCatalogItemLongPress: (MetaPreview, String) -> Unit = remember(vodActions) {
        { item, addonBaseUrl ->
            val handled = vodActions.longPress(item) { meta, base, playlist ->
                posterOptionsTarget = HomePosterOptionsTarget(meta, base, playlist)
                viewModel.refreshPosterLibraryStatus(meta)
            }
            if (!handled) {
                posterOptionsTarget = HomePosterOptionsTarget(item, addonBaseUrl)
                viewModel.refreshPosterLibraryStatus(item)
            }
        }
    }

    // The confirmation, version and folder dialogs outlive a poster or Continue Watching menu.
    val playlistDownload = rememberPlaylistDownloadAction(scopeKey = "home")
    val latestPlaylistDownload by rememberUpdatedState(playlistDownload)
    val latestDownloadContinueWatching by rememberUpdatedState(onDownloadContinueWatching)
    val continueWatchingDownload: (ContinueWatchingItem) -> (() -> Unit)? = remember {
        download@{ item ->
            val id = item.contentId()
            val type = item.contentType()
            val season = item.season()
            val episode = item.episode()
            if (id.isBlank() || item.shufflePlayback || (item is ContinueWatchingItem.NextUp && !item.info.hasAired)) {
                return@download null
            }
            if (!type.trim().equals("movie", ignoreCase = true) &&
                !(isSeriesLikeType(type) && season != null && episode != null)
            ) return@download null
            val uid = VodHomeIds.uidOf(id)
            if (uid != null) {
                { latestPlaylistDownload(PlaylistDownloadPick(uid, season, episode, chooseVersion = true)) }
            } else {
                val videoId = when (item) {
                    is ContinueWatchingItem.InProgress -> item.progress.videoId
                    is ContinueWatchingItem.NextUp -> item.info.videoId
                }
                if (isSeriesLikeType(type) && videoId.isBlank()) return@download null
                latestDownloadContinueWatching?.let { download -> { download(item) } }
            }
        }
    }

    val onNavigateToDetailStable = remember(onNavigateToDetail, vodActions, viewModel) {
        { id: String, type: String, addonBaseUrl: String ->
            if (!vodActions.open(id)) {
                viewModel.beginTrailerHandoff(id)
                onNavigateToDetail(id, type, addonBaseUrl)
            }
        }
    }
    val latestContinueWatchingClickAction = androidx.compose.runtime.rememberUpdatedState(uiState.continueWatchingClickAction)
    val onContinueWatchingClickStable = remember(onContinueWatchingClick, onContinueWatchingDetails) {
        { item: ContinueWatchingItem ->
            // These have no Nuvio details page; they always resume in the player.
            val youtube = item is ContinueWatchingItem.InProgress &&
                com.nuvio.tv.youtube.YouTubeProgress.isYouTubeId(item.progress.contentId)
            // An upcoming episode hasn't aired, so there is nothing to play: it opens its details like any other title.
            val notAiredYet = item is ContinueWatchingItem.NextUp && !item.info.hasAired
            if (!youtube && (notAiredYet || latestContinueWatchingClickAction.value.opensDetails(item))) {
                onContinueWatchingDetails(item)
            } else {
                onContinueWatchingClick(item)
            }
        }
    }
    val onContinueWatchingDetailsFromMenu = remember(onContinueWatchingDetails, viewModel) {
        { item: ContinueWatchingItem ->
            viewModel.beginTrailerHandoff(item.contentId())
            onContinueWatchingDetails(item)
        }
    }
    val onContinueWatchingStartFromBeginningStable = remember(onContinueWatchingStartFromBeginning) { onContinueWatchingStartFromBeginning }
    val onContinueWatchingPlayManuallyStable = remember(onContinueWatchingPlayManually) { onContinueWatchingPlayManually }
    val onNavigateToCatalogSeeAllStable = remember(onNavigateToCatalogSeeAll, vodActions) {
        { catalogId: String, addonId: String, type: String ->
            if (!vodActions.seeAll(addonId)) onNavigateToCatalogSeeAll(catalogId, addonId, type)
        }
    }
    val onNavigateToFolderDetailStable = remember(onNavigateToFolderDetail) { onNavigateToFolderDetail }

    val effectiveCatalogLoadingStarted = catalogLoadingStarted || uiState.installedAddonsCount > 0 ||
        (hasInstalledAppsContent && !uiState.isLoading)
    val effectiveGateReleased = homeStableGateReleased || (
        effectiveCatalogLoadingStarted &&
            !uiState.isLoading &&
            initialCwResolved &&
            modernPresentationReady &&
            (hasCatalogContent || hasInstalledAppsContent || uiState.installedAddonsCount == 0)
        )
    SideEffect {
        if (effectiveCatalogLoadingStarted && !catalogLoadingStarted) {
            catalogLoadingStarted = true
        }
        if (effectiveGateReleased && !homeStableGateReleased) {
            Log.d("HomeGate", "RELEASE: catalogs=$hasCatalogContent cwResolved=$initialCwResolved cwItems=${uiState.continueWatchingItems.size} addons=${uiState.installedAddonsCount}")
            homeStableGateReleased = true
        }
    }

    LaunchedEffect(Unit) {
        // Safety timeout — if catalogs and CW haven't loaded within this
        // window, show whatever is available.  Covers edge cases like
        // clean cache (addons loading from remote sync) and users with
        // no addons at all.
        delay(HOME_STABLE_GATE_TIMEOUT_MS)
        if (!homeStableGateReleased) {
            Log.d("HomeGate", "RELEASE timeout: isLoading=${uiState.isLoading} cwResolved=$initialCwResolved catalogs=$hasCatalogContent cwItems=${uiState.continueWatchingItems.size}")
            homeStableGateReleased = true
        }
    }

    val posterCardStyle = remember(
        uiState.posterCardWidthDp,
        uiState.posterCardCornerRadiusDp
    ) {
        val computedHeightDp = (uiState.posterCardWidthDp * 1.5f).roundToInt()
        PosterCardStyle(
            width = uiState.posterCardWidthDp.dp,
            height = computedHeightDp.dp,
            cornerRadius = uiState.posterCardCornerRadiusDp.dp,
            focusedBorderWidth = PosterCardDefaults.Style.focusedBorderWidth,
            focusedScale = PosterCardDefaults.Style.focusedScale
        )
    }

    val noAddonsError = stringResource(R.string.home_empty_no_sources_title)
    val noCatalogAddonsError = stringResource(R.string.home_error_no_catalog_addons)
    val ageEmptyText = stringResource(R.string.notflix_age_empty)
    val ageEmptyNoTmdbText = stringResource(R.string.notflix_age_empty_no_tmdb)
    val hasAnyContent = uiState.catalogRows.isNotEmpty() ||
        (uiState.continueWatchingEnabled && uiState.continueWatchingItems.isNotEmpty()) ||
        uiState.heroItems.isNotEmpty() ||
        hasCollectionContent ||
        hasInstalledAppsContent
    val showStartupLoader = when {
        !uiState.layoutPreferencesReady -> true
        uiState.isLoading && !hasAnyContent -> true
        uiState.error == noAddonsError && uiState.catalogRows.isEmpty() && !hasInstalledAppsContent -> !effectiveGateReleased
        uiState.error == noCatalogAddonsError && uiState.catalogRows.isEmpty() && !hasCollectionContent && !hasHeroContent && !hasInstalledAppsContent -> !effectiveGateReleased
        uiState.error != null && uiState.catalogRows.isEmpty() && !hasInstalledAppsContent -> false
        !uiState.isLoading && !hasAnyContent -> !effectiveGateReleased
        else -> !effectiveGateReleased || !modernPresentationReady || !homeRevealState.targetState
    }

    // Reports the home screen as fully drawn once it leaves the loading state so startup timing is measurable and post-launch work can be deferred.
    ReportDrawnWhen { !showStartupLoader }

    val startupLoadingState = LocalStartupLoadingState.current
    val showHomeLoader = shouldShowHomeStartupLoader(
        loading = showStartupLoader,
        sharedSplashEnabled = LocalStartupSplashEnabled.current,
        startupComplete = startupLoadingState?.complete != false
    )
    // The full hero loads along with the rows, and the splash stays until its picture is up and the rows' first
    // pictures have had a moment (HeroLandingViewModel gives up waiting by itself). Notflix has no full hero.
    val heroReady = if (!notflix && uiState.homeLayout == HomeLayout.MODERN && !com.nuvio.tv.mobile.rememberIsMobileView()) {
        hiltViewModel<HeroLandingViewModel>().ready.collectAsStateWithLifecycle().value
    } else {
        true
    }
    LaunchedEffect(showStartupLoader, heroReady, startupLoadingState, notflix, uiState.notflixCatalog.configured) {
        // Notflix shows its own loading state, so its splash ends once its catalog is set up.
        if (notflix && uiState.layoutPreferencesReady && uiState.notflixCatalog.configured) {
            startupLoadingState?.complete = true
            return@LaunchedEffect
        }
        if (showStartupLoader || !heroReady) return@LaunchedEffect
        delay(HOME_SETTLE_MS)
        startupLoadingState?.complete = true
    }

    HiddenTitleUndoScope(active = notflix) {
    Box(
        modifier = Modifier.fillMaxSize()
    ) {
        // The focused Apps-row app's artwork as the background (behind the rows).
        AppsRowBackdrop()
        val notflixHeaderFocus = remember { androidx.compose.ui.focus.FocusRequester() }
        when {
            notflix -> NotflixHomeContent(
                state = notflixHomeEntryState(uiState), memory = viewModel.notflixMemory, enriched = notflixEnriched,
                scrollToTopTrigger = scrollToTopTrigger, // Notflix Launcher: Home button on Home goes to the top
                onUpFromTop = { runCatching { notflixHeaderFocus.requestFocus() }.isSuccess },
                loadLocalizedPoster = viewModel::loadNotflixPoster,
                localizePick = viewModel::localizeNotflixPick,
                onDetail = onNavigateToDetailStable,
                onPlay = { id, type, base -> onNavigateToBillboardPlay(id, type, base, !effectiveAutoplayEnabled) },
                onContinue = onContinueWatchingClickStable,
                onContinueFromBeginning = onContinueWatchingStartFromBeginningStable,
                onContinueManually = onContinueWatchingPlayManuallyStable,
                showContinueManually = effectiveAutoplayEnabled,
                onRemoveContinue = { item -> viewModel.onEvent(HomeEvent.OnRemoveContinueWatching(
                    item.contentId(), item.season(), item.episode(), item is ContinueWatchingItem.NextUp)) },
                onFolder = onNavigateToFolderDetailStable,
                onSeeAllCatalog = onNavigateToCatalogSeeAll,
                onVisibleRow = viewModel::requestLazyCatalogLoad,
                onHiddenRow = viewModel::releaseNotflixCollectionRow,
                onLoadMore = { catalog, addon, type -> viewModel.onEvent(HomeEvent.OnLoadMoreCatalog(catalog, addon, type)) },
                onFocusedMeta = viewModel::onItemFocus,
                previewSession = cardPreview,
                cardActions = notflixCardActions,
                myListRow = myListRow,
                becauseRow = becauseRow,
                top10MoviesRow = top10MoviesRow,
                top10SeriesRow = top10SeriesRow,
                top10KidsRow = top10KidsRow,
                onOpenIntegrations = onNavigateToNotflixIntegrations,
                onOpenAddons = onNavigateToAddons,
                onLongPress = onCatalogItemLongPress,
                onRetry = { viewModel.onEvent(HomeEvent.OnRetry) },
                showAppsRow = hasInstalledAppsContent
            )
            !uiState.layoutPreferencesReady -> {
                Unit
            }

            uiState.isLoading && !hasAnyContent -> {
                Unit
            }

            uiState.error == noAddonsError && uiState.catalogRows.isEmpty() && !hasInstalledAppsContent -> {
                if (!effectiveGateReleased) {
                    Unit
                } else {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.home_no_addons),
                            style = MaterialTheme.typography.bodyLarge,
                            color = NuvioTheme.colors.TextSecondary
                        )
                    }
                }
            }

            uiState.error == noCatalogAddonsError && uiState.catalogRows.isEmpty() && !hasCollectionContent && !hasHeroContent && !hasInstalledAppsContent -> {
                if (!effectiveGateReleased) {
                    Unit
                } else {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.home_no_catalog_addons),
                            style = MaterialTheme.typography.bodyLarge,
                            color = NuvioTheme.colors.TextSecondary
                        )
                    }
                }
            }

            uiState.error != null && uiState.catalogRows.isEmpty() && !hasInstalledAppsContent -> {
                ErrorState(
                    message = uiState.error ?: stringResource(R.string.error_generic),
                    onRetry = { viewModel.onEvent(HomeEvent.OnRetry) }
                )
            }

            !uiState.isLoading && uiState.ageLimit != null &&
                uiState.catalogRows.none { it.items.isNotEmpty() } &&
                uiState.continueWatchingItems.isEmpty() && uiState.upcomingItems.isEmpty() &&
                uiState.heroItems.isEmpty() && !hasCollectionContent -> {
                if (!homeStableGateReleased) {
                    Unit
                } else {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (uiState.ageTmdbKeyAvailable) ageEmptyText
                            else ageEmptyText + "\n" + ageEmptyNoTmdbText,
                            style = MaterialTheme.typography.bodyLarge,
                            color = NuvioTheme.colors.TextSecondary,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                }
            }

            !uiState.isLoading && !hasAnyContent -> {
                // Don't show "no catalogs" until the stable gate has released —
                // addons may still be loading from remote after a cache clear.
                if (!effectiveGateReleased) {
                    Unit
                } else {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        // Every catalog failed (no connection, say): that and Retry, not "no catalogs".
                        val failure by viewModel.catalogsFailure.collectAsStateWithLifecycle()
                        failure?.let { ErrorState(message = it, onRetry = { viewModel.onEvent(HomeEvent.OnRetry) }) }
                        if (failure == null) Text(
                            text = stringResource(R.string.web_no_catalogs),
                            style = MaterialTheme.typography.bodyLarge,
                            color = NuvioTheme.colors.TextSecondary
                        )
                    }
                }
            }

            else -> {
                // On first launch, wait for stable content before revealing home.
                // Once released, never go back to loading (homeStableGateReleased is rememberSaveable).
                if (!effectiveGateReleased) {
                    Unit
                } else if (!modernPresentationReady) {
                    Unit
                } else {
                    val useNoEnterTransition = remember { hasShownInitialHomeContent }
                    SideEffect {
                        if (!homeRevealState.targetState) {
                            homeRevealState.targetState = true
                        }
                        if (!hasShownInitialHomeContent) {
                            hasShownInitialHomeContent = true
                        }
                    }
                    AnimatedVisibility(
                        visibleState = homeRevealState,
                        enter = if (useNoEnterTransition) {
                            EnterTransition.None
                        } else {
                            fadeIn(animationSpec = tween(320)) +
                                slideInVertically(
                                    initialOffsetY = { it / 24 },
                                    animationSpec = tween(320)
                                )
                        }
                    ) {
                        androidx.compose.runtime.CompositionLocalProvider(com.nuvio.tv.mobile.LocalMobileSeeAll provides onNavigateToCatalogSeeAllStable) { // The phone's ">" on a row
                        CompositionLocalProvider(LocalHomeContinueWatchingDownload provides continueWatchingDownload) {
                            when (uiState.homeLayout) {
                                HomeLayout.CLASSIC -> ClassicHomeRoute(
                                    viewModel = viewModel,
                                    uiState = uiState,
                                    posterCardStyle = posterCardStyle,
                                    onNavigateToDetail = onNavigateToDetailStable,
                                    onContinueWatchingClick = onContinueWatchingClickStable,
                                    onContinueWatchingDetails = onContinueWatchingDetailsFromMenu,
                                    onContinueWatchingStartFromBeginning = onContinueWatchingStartFromBeginningStable,
                                    onContinueWatchingPlayManually = onContinueWatchingPlayManuallyStable,
                                    showContinueWatchingManualPlayOption = effectiveAutoplayEnabled,
                                    onNavigateToCatalogSeeAll = onNavigateToCatalogSeeAllStable,
                                    onNavigateToFolderDetail = onNavigateToFolderDetailStable,
                                    isCatalogItemWatched = isCatalogItemWatched,
                                    onCatalogItemLongPress = onCatalogItemLongPress
                                )

                                HomeLayout.GRID -> GridHomeRoute(
                                    viewModel = viewModel,
                                    uiState = uiState,
                                    posterCardStyle = posterCardStyle,
                                    onNavigateToDetail = onNavigateToDetailStable,
                                    onContinueWatchingClick = onContinueWatchingClickStable,
                                    onContinueWatchingDetails = onContinueWatchingDetailsFromMenu,
                                    onContinueWatchingStartFromBeginning = onContinueWatchingStartFromBeginningStable,
                                    onContinueWatchingPlayManually = onContinueWatchingPlayManuallyStable,
                                    showContinueWatchingManualPlayOption = effectiveAutoplayEnabled,
                                    onNavigateToCatalogSeeAll = onNavigateToCatalogSeeAllStable,
                                    onNavigateToFolderDetail = onNavigateToFolderDetailStable,
                                    isCatalogItemWatched = isCatalogItemWatched,
                                    onCatalogItemLongPress = onCatalogItemLongPress
                                )

                                // Hero Landing (HeroLanding.kt): a full-screen hero over the rows, when the setting is on.
                                HomeLayout.MODERN -> HeroLandingHost(
                                    onOpen = { itemId, apiType -> onNavigateToDetailStable(itemId, apiType, "") },
                                    scrollToTopTrigger = scrollToTopTrigger,
                                    actions = rememberHeroTitleActions(viewModel, uiState)
                                ) {
                                    ModernHomeRoute(
                                        viewModel = viewModel,
                                        uiState = uiState,
                                        onNavigateToDetail = onNavigateToDetailStable,
                                        onContinueWatchingClick = onContinueWatchingClickStable,
                                        onContinueWatchingDetails = onContinueWatchingDetailsFromMenu,
                                        onContinueWatchingStartFromBeginning = onContinueWatchingStartFromBeginningStable,
                                        onContinueWatchingPlayManually = onContinueWatchingPlayManuallyStable,
                                        showContinueWatchingManualPlayOption = effectiveAutoplayEnabled,
                                        onNavigateToFolderDetail = onNavigateToFolderDetailStable,
                                        isCatalogItemWatched = isCatalogItemWatched,
                                        onCatalogItemLongPress = onCatalogItemLongPress,
                                        onFolderLongPress = onFolderLongPress
                                    )
                                }
                            }
                        }
                        }
                    }
                }
            }
        }

        if (showHomeLoader && !notflix) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                LoadingIndicator()
            }
        }

        val startupAuthNotice = uiState.startupAuthNotice
        if (startupAuthNotice != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = NuvioTheme.spacing.xl)
                    .background(
                        color = NuvioTheme.colors.ErrorContainer,
                        shape = RoundedCornerShape(NuvioTheme.skin.parts.overlayCorner)
                    )
                    .padding(horizontal = 18.dp, vertical = 10.dp)
            ) {
                Text(
                    text = when (startupAuthNotice) {
                        StartupAuthNotice.NUVIO -> stringResource(R.string.auth_notice_nuvio_logged_out)
                        StartupAuthNotice.TRAKT -> stringResource(R.string.auth_notice_trakt_logged_out)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = NuvioTheme.colors.TextPrimary
                )
            }
        }

        // Top-right buttons (Downloads now lives in Library, as in Nuvio One). Notflix has its own top bar.
        // Notflix Launcher: the Notflix home keeps them too (clock, weather, notifications, quick settings, inputs,
        // music); Up from the billboard reaches the bar and Down returns to Home.
        if (!notflix) LauncherHomeOverlays(scrollToTopTrigger, showHomeLoader, onNavigateToSettings, onOpenMusic, onOpenLibrary, onOpenWatchParty = onOpenWatchParty)
        else if (!com.nuvio.tv.mobile.rememberIsMobileView()) {
            val notflixNavigation = com.nuvio.tv.ui.appearance.LocalNotflixPresentation.current.navigation
            // The classic loader flag can stay up under Notflix, which shows its own loading state.
            LauncherHomeOverlays(scrollToTopTrigger, false, onNavigateToSettings, onOpenMusic, onOpenLibrary,
                headerFocusRequester = notflixHeaderFocus,
                headerVisible = notflixNavigation?.homeBrowsing != true,
                onHeaderDown = { notflixNavigation?.homeDown?.invoke() },
                onOpenWatchParty = onOpenWatchParty)
        }
        uiState.hiddenTitleUndo?.takeIf { !notflix || it.profileId == viewModel.profileManager.activeProfileId.value }?.let { undo ->
            HiddenTitleUndoNotice(
                undo = undo,
                onUndo = viewModel::undoHideTitle,
                autoFocus = !notflix,
                onFocusChange = { if (notflix) viewModel.setHiddenUndoFocused(undo, it) },
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = NuvioTheme.spacing.xl)
            )
        }
    }

    }
    val selectedPoster = posterOptionsTarget
    if (selectedPoster != null) {
        val item = selectedPoster.item
        val statusKey = homeItemStatusKey(item.id, item.apiType)
        val isSeries = isSeriesLikeType(item.apiType)
        val isMovie = item.apiType.trim().equals("movie", ignoreCase = true)
        val playlist = selectedPoster.playlist
        val download: (() -> Unit)? = when {
            playlist != null -> when {
                !playlist.canDownload -> null
                isSeries -> playlist.openDownloadEpisodes
                isMovie -> { { playlistDownload(PlaylistDownloadPick(playlist.uid, chooseVersion = true)) } }
                else -> null
            }
            item.id.isBlank() || VodHomeIds.uidOf(item.id) != null || ServerCatalog.isCollection(item.id, item.apiType) -> null
            isSeries -> onDownloadCatalogSeries?.let { action -> { action(item, selectedPoster.addonBaseUrl) } }
            isMovie -> onDownloadCatalogMovie?.let { action -> { action(item) } }
            else -> null
        }
        HomePosterOptionsDialog(
            title = item.name,
            isInLibrary = uiState.posterLibraryMembership[statusKey] == true,
            isLibraryPending = statusKey in uiState.posterLibraryPending,
            isWatched = movieWatchedStatus[statusKey] == true,
            isWatchedPending = statusKey in uiState.movieWatchedPending,
            discoverItem = item.takeIf { playlist == null },
            discoverAddonBaseUrl = selectedPoster.addonBaseUrl,
            onDismiss = { posterOptionsTarget = null },
            onDetails = {
                posterOptionsTarget = null
                if (playlist != null) playlist.openDetails()
                else onNavigateToDetail(item.id, item.apiType, selectedPoster.addonBaseUrl)
            },
            downloadLabel = if (isSeries) R.string.home_action_download_episodes else R.string.home_action_download_movie,
            onDownload = download?.let { action -> { posterOptionsTarget = null; action() } },
            onToggleLibrary = {
                viewModel.togglePosterLibrary(item, selectedPoster.addonBaseUrl)
                posterOptionsTarget = null
            },
            onManageLists = {
                viewModel.openPosterListPicker(item, selectedPoster.addonBaseUrl)
                posterOptionsTarget = null
            },
            onToggleWatched = {
                if (isSeries) {
                    viewModel.togglePosterSeriesWatched(item)
                } else {
                    viewModel.togglePosterMovieWatched(item)
                }
                posterOptionsTarget = null
            },
            onRemoveFromHome = playlist?.let { p -> { posterOptionsTarget = null; p.removeFromHome() } },
            removeLabel = if (playlist?.removeIsContinue == true) R.string.livetv_home_remove_continue else R.string.livetv_home_remove_home
        )
    }

    if (uiState.showPosterListPicker) {
        val contentType = uiState.posterListPickerContentType.orEmpty()
        val destinationTabs = uiState.libraryListTabs.filter { tab ->
            tab.supportsMembershipFor(contentType)
        }
        PosterListPickerDialog(
            title = uiState.posterListPickerTitle ?: stringResource(R.string.detail_lists_fallback),
            tabs = destinationTabs,
            membership = uiState.posterListPickerMembership,
            isPending = uiState.posterListPickerPending,
            error = uiState.posterListPickerError,
            onToggle = { key -> viewModel.togglePosterListPickerMembership(key) },
            onSave = { viewModel.savePosterListPickerMembership() },
            onDismiss = { viewModel.dismissPosterListPicker() },
            preferredSourceId = uiState.librarySourceMode.providerId?.storageId
        )
    }

    if (uiState.posterListPickerRemovalConfirmations.isNotEmpty()) {
        TrackingRemovalConfirmationDialog(
            itemTitle = uiState.posterListPickerTitle.orEmpty(),
            confirmations = uiState.posterListPickerRemovalConfirmations,
            isPending = uiState.posterListPickerPending,
            onConfirm = viewModel::confirmPosterListPickerRemoval,
            onDismiss = viewModel::cancelPosterListPickerRemoval
        )
    }
}

@Composable
private fun ClassicHomeRoute(
    viewModel: HomeViewModel,
    uiState: HomeUiState,
    posterCardStyle: PosterCardStyle,
    onNavigateToDetail: (String, String, String) -> Unit,
    onContinueWatchingClick: (ContinueWatchingItem) -> Unit,
    onContinueWatchingDetails: (ContinueWatchingItem) -> Unit,
    onContinueWatchingStartFromBeginning: (ContinueWatchingItem) -> Unit,
    onContinueWatchingPlayManually: (ContinueWatchingItem) -> Unit,
    showContinueWatchingManualPlayOption: Boolean,
    onNavigateToCatalogSeeAll: (String, String, String) -> Unit,
    onNavigateToFolderDetail: (String, String) -> Unit = { _, _ -> },
    isCatalogItemWatched: (MetaPreview) -> Boolean,
    onCatalogItemLongPress: (MetaPreview, String) -> Unit
) {
    val focusState by viewModel.focusState.collectAsStateWithLifecycle()
    val scrollToTopTrigger by viewModel.scrollToTopTrigger.collectAsStateWithLifecycle()
    ClassicHomeContent(
        uiState = uiState,
        posterCardStyle = posterCardStyle,
        focusState = focusState,
        scrollToTopTrigger = scrollToTopTrigger,
        trailerPreviewUrls = viewModel.trailerPreviewUrls,
        trailerPreviewAudioUrls = viewModel.trailerPreviewAudioUrls,
        onNavigateToDetail = onNavigateToDetail,
        onContinueWatchingClick = onContinueWatchingClick,
        onContinueWatchingDetails = onContinueWatchingDetails,
        onContinueWatchingStartFromBeginning = onContinueWatchingStartFromBeginning,
        onContinueWatchingPlayManually = onContinueWatchingPlayManually,
        showContinueWatchingManualPlayOption = showContinueWatchingManualPlayOption,
        onNavigateToCatalogSeeAll = onNavigateToCatalogSeeAll,
        onNavigateToFolderDetail = onNavigateToFolderDetail,
        onMarkContinueWatchingWatched = remember(viewModel) {
            { item -> viewModel.onEvent(HomeEvent.OnMarkContinueWatchingWatched(item)) }
        },
        onRemoveContinueWatching = { contentId, season, episode, isNextUp ->
            viewModel.onEvent(HomeEvent.OnRemoveContinueWatching(contentId, season, episode, isNextUp))
        },
        isCatalogItemWatched = isCatalogItemWatched,
        onCatalogItemLongPress = onCatalogItemLongPress,
        onRequestTrailerPreview = { item ->
            viewModel.requestTrailerPreview(item)
        },
        onItemFocus = { item ->
            viewModel.onItemFocus(item)
        },
        onSaveFocusState = { vi, vo, rk, ikm, m, ma, ri, ii ->
            viewModel.saveFocusState(vi, vo, rk, ikm, m, ma, ri, ii)
            // Authoritative: this is the row that actually held focus when Home went away.
            viewModel.setLiveFocusedRowKey(rk)
        },
        onFocusedRowKeyChanged = remember(viewModel) {
            { key: String? -> viewModel.setLiveFocusedRowKey(key) }
        },
        onRequestLazyCatalogLoad = remember(viewModel) {
            { catalogKey: String -> viewModel.requestLazyCatalogLoad(catalogKey) }
        }
    )
}

@Composable
private fun GridHomeRoute(
    viewModel: HomeViewModel,
    uiState: HomeUiState,
    posterCardStyle: PosterCardStyle,
    onNavigateToDetail: (String, String, String) -> Unit,
    onContinueWatchingClick: (ContinueWatchingItem) -> Unit,
    onContinueWatchingDetails: (ContinueWatchingItem) -> Unit,
    onContinueWatchingStartFromBeginning: (ContinueWatchingItem) -> Unit,
    onContinueWatchingPlayManually: (ContinueWatchingItem) -> Unit,
    showContinueWatchingManualPlayOption: Boolean,
    onNavigateToCatalogSeeAll: (String, String, String) -> Unit,
    onNavigateToFolderDetail: (String, String) -> Unit = { _, _ -> },
    isCatalogItemWatched: (MetaPreview) -> Boolean,
    onCatalogItemLongPress: (MetaPreview, String) -> Unit
) {
    val gridFocusState by viewModel.gridFocusState.collectAsStateWithLifecycle()
    val scrollToTopTrigger by viewModel.scrollToTopTrigger.collectAsStateWithLifecycle()
    GridHomeContent(
        onFocusedRowKeyChanged = remember(viewModel) {
            { key: String? -> viewModel.setLiveFocusedRowKey(key) }
        },
        uiState = uiState,
        posterCardStyle = posterCardStyle,
        gridFocusState = gridFocusState,
        scrollToTopTrigger = scrollToTopTrigger,
        onNavigateToDetail = onNavigateToDetail,
        onContinueWatchingClick = onContinueWatchingClick,
        onContinueWatchingDetails = onContinueWatchingDetails,
        onContinueWatchingStartFromBeginning = onContinueWatchingStartFromBeginning,
        onContinueWatchingPlayManually = onContinueWatchingPlayManually,
        showContinueWatchingManualPlayOption = showContinueWatchingManualPlayOption,
        onNavigateToCatalogSeeAll = onNavigateToCatalogSeeAll,
        onNavigateToFolderDetail = onNavigateToFolderDetail,
        onMarkContinueWatchingWatched = remember(viewModel) {
            { item -> viewModel.onEvent(HomeEvent.OnMarkContinueWatchingWatched(item)) }
        },
        onRemoveContinueWatching = remember(viewModel) {
            { contentId, season, episode, isNextUp ->
                viewModel.onEvent(HomeEvent.OnRemoveContinueWatching(contentId, season, episode, isNextUp))
            }
        },
        isCatalogItemWatched = isCatalogItemWatched,
        onCatalogItemLongPress = onCatalogItemLongPress,
        onItemFocus = remember(viewModel) {
            { item ->
                viewModel.onItemFocus(item)
            }
        },
        onSaveGridFocusState = remember(viewModel) {
            { vi, vo, key ->
                viewModel.saveGridFocusState(vi, vo, focusedItemKey = key)
            }
        }
    )
}

@Composable
private fun ModernHomeRoute(
    viewModel: HomeViewModel,
    uiState: HomeUiState,
    onNavigateToDetail: (String, String, String) -> Unit,
    onContinueWatchingClick: (ContinueWatchingItem) -> Unit,
    onContinueWatchingDetails: (ContinueWatchingItem) -> Unit,
    onContinueWatchingStartFromBeginning: (ContinueWatchingItem) -> Unit,
    onContinueWatchingPlayManually: (ContinueWatchingItem) -> Unit,
    showContinueWatchingManualPlayOption: Boolean,
    onNavigateToFolderDetail: (String, String) -> Unit = { _, _ -> },
    isCatalogItemWatched: (MetaPreview) -> Boolean,
    onCatalogItemLongPress: (MetaPreview, String) -> Unit,
    onFolderLongPress: (String, String) -> Unit
) {
    val focusState by viewModel.focusState.collectAsStateWithLifecycle()
    val scrollToTopTrigger by viewModel.scrollToTopTrigger.collectAsStateWithLifecycle()
    val modernPresentation by viewModel.modernHomePresentation.collectAsStateWithLifecycle()
    // Passed down as State, not values: enrichment changes on most focus moves, and reading it
    // here recomposed all of the home content for each one.
    val enrichingItemId = viewModel.enrichingItemId.collectAsStateWithLifecycle()
    val enrichedPreviews = viewModel.enrichedPreviews.collectAsStateWithLifecycle()
    val failedEnrichmentIds = viewModel.failedEnrichmentIds.collectAsStateWithLifecycle()
    val requestTrailerPreview = remember(viewModel) {
        { itemId: String, title: String, releaseInfo: String?, apiType: String ->
            viewModel.requestTrailerPreview(itemId, title, releaseInfo, apiType)
        }
    }
    val loadMoreCatalog = remember(viewModel) {
        { catalogId: String, addonId: String, type: String ->
            viewModel.onEvent(HomeEvent.OnLoadMoreCatalog(catalogId, addonId, type))
        }
    }
    val removeContinueWatching = remember(viewModel) {
        { contentId: String, season: Int?, episode: Int?, isNextUp: Boolean ->
            viewModel.onEvent(HomeEvent.OnRemoveContinueWatching(contentId, season, episode, isNextUp))
        }
    }
    val saveModernFocusState = remember(viewModel) {
        { vi: Int, vo: Int, rk: String?, ikm: Map<String, String>, m: Map<String, Int>, ma: Map<String, String>, ri: Int, ii: Int ->
            viewModel.saveFocusState(vi, vo, rk, ikm, m, ma, ri, ii)
            // Authoritative: this is the row that actually held focus when Home went away.
            viewModel.setLiveFocusedRowKey(rk)
        }
    }
    val preloadAdjacentItem = remember(viewModel) {
        { item: MetaPreview ->
            viewModel.preloadAdjacentItem(item)
        }
    }
    val hasModernRows = modernPresentation.rows.list.isNotEmpty()
    val hasCollections = uiState.homeRows.any { it is HomeRow.CollectionRow }
    val hasCatalogs = uiState.catalogRows.isNotEmpty()
    val fallbackHeroItems = if (hasModernRows) emptyList() else uiState.heroItems
    val cwCount = uiState.continueWatchingItems.size
    // ModernHomeContent must only read continueWatchingItems for size/emptiness (rendered
    // CW cards come from modernPresentation); keying on cwCount avoids recomposing it on
    // content updates when the count is unchanged.
    val projectedModernUiState = remember(
        uiState.modernLandscapePostersEnabled,
        uiState.alwaysShowLandscapeClearlogo,
        uiState.modernHeroFullScreenBackdropEnabled,
        uiState.focusedPosterBackdropTrailerPlaybackTarget,
        uiState.focusedPosterBackdropTrailerEnabled,
        uiState.focusedPosterBackdropExpandEnabled,
        uiState.focusedPosterBackdropExpandDelaySeconds,
        uiState.focusedPosterBackdropTrailerMuted,
        uiState.heroSectionEnabled,
        uiState.homeImdbRatingsVisibility,
        uiState.heroDescriptionAutoScrollEnabled,
        uiState.heroEnrichmentEnabled,
        uiState.mdbListShowOnHero,
        uiState.mdbListRatingOrder,
        uiState.posterLabelsEnabled,
        uiState.posterCardWidthDp,
        uiState.posterCardHeightDp,
        uiState.posterCardCornerRadiusDp,
        uiState.continueWatchingCardStyle,
        uiState.continueWatchingEnabled,
        uiState.blurUnwatchedEpisodes,
        uiState.useEpisodeThumbnailsInCw,
        uiState.installedAddonsCount,
        uiState.isLoading,
        hasCollections,
        hasCatalogs,
        fallbackHeroItems,
        cwCount
    ) {
        HomeUiState(
            modernLandscapePostersEnabled = uiState.modernLandscapePostersEnabled,
            alwaysShowLandscapeClearlogo = uiState.alwaysShowLandscapeClearlogo,
            modernHeroFullScreenBackdropEnabled = uiState.modernHeroFullScreenBackdropEnabled,
            focusedPosterBackdropTrailerPlaybackTarget = uiState.focusedPosterBackdropTrailerPlaybackTarget,
            focusedPosterBackdropTrailerEnabled = uiState.focusedPosterBackdropTrailerEnabled,
            focusedPosterBackdropExpandEnabled = uiState.focusedPosterBackdropExpandEnabled,
            focusedPosterBackdropExpandDelaySeconds = uiState.focusedPosterBackdropExpandDelaySeconds,
            focusedPosterBackdropTrailerMuted = uiState.focusedPosterBackdropTrailerMuted,
            heroSectionEnabled = uiState.heroSectionEnabled,
            homeImdbRatingsVisibility = uiState.homeImdbRatingsVisibility,
            heroDescriptionAutoScrollEnabled = uiState.heroDescriptionAutoScrollEnabled,
            heroEnrichmentEnabled = uiState.heroEnrichmentEnabled,
            mdbListShowOnHero = uiState.mdbListShowOnHero,
            mdbListRatingOrder = uiState.mdbListRatingOrder,
            posterLabelsEnabled = uiState.posterLabelsEnabled,
            posterCardWidthDp = uiState.posterCardWidthDp,
            posterCardHeightDp = uiState.posterCardHeightDp,
            posterCardCornerRadiusDp = uiState.posterCardCornerRadiusDp,
            continueWatchingCardStyle = uiState.continueWatchingCardStyle,
            continueWatchingEnabled = uiState.continueWatchingEnabled,
            blurUnwatchedEpisodes = uiState.blurUnwatchedEpisodes,
            useEpisodeThumbnailsInCw = uiState.useEpisodeThumbnailsInCw,
            installedAddonsCount = uiState.installedAddonsCount,
            isLoading = uiState.isLoading,
            catalogRows = if (hasCatalogs) uiState.catalogRows.take(1) else emptyList(),
            homeRows = if (hasCollections) uiState.homeRows.filterIsInstance<HomeRow.CollectionRow>().take(1) else emptyList(),
            heroItems = fallbackHeroItems,
            continueWatchingItems = uiState.continueWatchingItems
        )
    }
    ModernHomeContent(
        uiState = projectedModernUiState,
        modernPresentation = modernPresentation,
        focusState = focusState,
        scrollToTopTrigger = scrollToTopTrigger,
        enrichingItemId = enrichingItemId,
        enrichedPreviews = enrichedPreviews,
        failedEnrichmentIds = failedEnrichmentIds,
        trailerPreviewUrls = viewModel.trailerPreviewUrls,
        trailerPreviewAudioUrls = viewModel.trailerPreviewAudioUrls,
        onNavigateToDetail = onNavigateToDetail,
        onContinueWatchingClick = onContinueWatchingClick,
        onContinueWatchingDetails = onContinueWatchingDetails,
        onContinueWatchingStartFromBeginning = onContinueWatchingStartFromBeginning,
        onContinueWatchingPlayManually = onContinueWatchingPlayManually,
        showContinueWatchingManualPlayOption = showContinueWatchingManualPlayOption,
        onRequestTrailerPreview = requestTrailerPreview,
        onLoadMoreCatalog = loadMoreCatalog,
        onMarkContinueWatchingWatched = remember(viewModel) {
            { item -> viewModel.onEvent(HomeEvent.OnMarkContinueWatchingWatched(item)) }
        },
        onRemoveContinueWatching = removeContinueWatching,
        isCatalogItemWatched = isCatalogItemWatched,
        onCatalogItemLongPress = onCatalogItemLongPress,
        onNavigateToFolderDetail = onNavigateToFolderDetail,
        onFolderLongPress = onFolderLongPress,
        onItemFocus = remember(viewModel) {
            { item -> viewModel.onItemFocus(item) }
        },
        onPreloadAdjacentItem = preloadAdjacentItem,
        onSaveFocusState = saveModernFocusState,
        onFocusedRowKeyChanged = remember(viewModel) {
            { key: String? -> viewModel.setLiveFocusedRowKey(key) }
        },
        onRequestLazyCatalogLoad = remember(viewModel) {
            { catalogKey: String -> viewModel.requestLazyCatalogLoad(catalogKey) }
        }
    )
}

