package com.nuvio.tv.ui.screens.search

import com.nuvio.tv.ui.components.menuReturn
import com.nuvio.tv.ui.components.pageBackground
import com.nuvio.tv.ui.util.tryRequestFocus
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.appearance.LocalNotflixPresentation
import com.nuvio.tv.ui.screens.home.HeroBackdropState

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.KeyEvent
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import com.nuvio.tv.ui.util.recompositionHighlighter
import com.nuvio.tv.ui.util.dpadRepeatThrottle
import com.nuvio.tv.ui.util.ImeTeardownKeyBypass
import com.nuvio.tv.ui.util.imeTeardownKeyBypass
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.tv.material3.ExperimentalTvMaterial3Api
import com.nuvio.tv.ui.components.CatalogRowSection
import com.nuvio.tv.ui.components.EmptyScreenState
import com.nuvio.tv.ui.components.ErrorState
import com.nuvio.tv.ui.components.PosterCardDefaults
import com.nuvio.tv.ui.components.PosterCardStyle
import com.nuvio.tv.domain.model.DiscoverLocation
import com.nuvio.tv.domain.model.stableKey
import android.view.inputmethod.CompletionInfo
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.livetv.ui.only
import com.nuvio.tv.ui.screens.discover.ask.AskAccessViewModel
import com.nuvio.tv.ui.screens.discover.ask.AskSearchLine
import com.nuvio.tv.ui.screens.discover.ask.askLineSentence
import com.nuvio.tv.ui.screens.discover.ask.askLineWanted

/** Skeleton rows shown while a search is pending, matching the two mobile renders. */
private const val SEARCH_SKELETON_ROW_COUNT = 2

private val NAVIGATION_KEYS = setOf(
    KeyEvent.KEYCODE_DPAD_UP,
    KeyEvent.KEYCODE_DPAD_DOWN,
    KeyEvent.KEYCODE_DPAD_LEFT,
    KeyEvent.KEYCODE_DPAD_RIGHT,
    KeyEvent.KEYCODE_DPAD_CENTER,
    KeyEvent.KEYCODE_ENTER,
    KeyEvent.KEYCODE_NUMPAD_ENTER
)

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun SearchScreen(
    viewModel: SearchViewModel = hiltViewModel(),
    onNavigateToDetail: (String, String, String) -> Unit,
    onNavigateToSeeAll: (catalogId: String, addonId: String, type: String) -> Unit = { _, _, _ -> },
    onOpenDiscover: () -> Unit = {},
    onOpenLiveTv: () -> Unit = {},
    // nuTube's and Music's rows: a video plays; channels, playlists, songs and albums open on their own page.
    onPlayNuTube: (com.nuvio.tv.youtube.YtItem) -> Unit = {},
    onOpenNuTube: (com.nuvio.tv.youtube.YtItem) -> Unit = {},
    onOpenMusic: () -> Unit = {},
    onAskDiscover: (String) -> Unit = {},
    askAccess: AskAccessViewModel = hiltViewModel(),
    // Your provider's On Demand titles (the On Demand row).
    onOpenOnDemand: (itemId: String, itemType: String, addonBaseUrl: String?, onDemandUid: String) -> Unit = { _, _, _, _ -> },
    onPlayOnDemand: (url: String, title: String, type: String, poster: String?, contentId: String, contentName: String, season: Int?, episode: Int?, episodeName: String?) -> Unit = { _, _, _, _, _, _, _, _, _ -> }
) {
    val askHasKey by askAccess.hasKey.collectAsState()
    var askLineFocusCount by remember { mutableStateOf(0) }
    val askLineFocus = remember { FocusRequester() }
    val rawUiState by viewModel.uiState.collectAsState()
    val ageGateState by viewModel.ageGateState.collectAsState()
    val hiddenTitleKeys by viewModel.hiddenTitleKeys.collectAsState()
    val uiState = remember(rawUiState, ageGateState, hiddenTitleKeys) {
        rawUiState.filteredForAge(ageGateState, hiddenTitleKeys)
    }
    val watchedMovieIds by viewModel.watchedMovieIds.collectAsState()
    val watchedSeriesIds by viewModel.watchedSeriesIds.collectAsState()
    val localizedTitles by viewModel.localizedTitles.collectAsState()
    val context = LocalContext.current
    val view = LocalView.current
    val keyboardController = LocalSoftwareKeyboardController.current
    // Leaving Search (a details page, the player): don't let the keyboard follow.
    com.nuvio.tv.livetv.ui.HideKeyboardOn(onClose = true)
    val strVoiceNoSpeech = stringResource(R.string.search_voice_no_speech)
    val strVoiceMicPermission = stringResource(R.string.search_voice_mic_permission)
    val strVoiceFailed = stringResource(R.string.search_voice_failed)
    val strVoiceUnavailable = stringResource(R.string.search_voice_unavailable)
    val voiceFocusRequester = remember { FocusRequester() }
    val searchFocusRequester = remember { FocusRequester() }
    val recentClearHistoryFocusRequester = remember { FocusRequester() }
    val discoverButtonFocusRequester = remember { FocusRequester() }
    var isSearchFieldFocused by remember { mutableStateOf(false) }
    // Track the whole input row, including voice and Discover.
    var inputRowHasFocus by remember { mutableStateOf(false) }
    var isRecentSearchSectionFocused by remember { mutableStateOf(false) }
    var focusResults by remember { mutableStateOf(false) }
    var pendingFocusMoveToResultsQuery by remember { mutableStateOf<String?>(null) }
    var pendingFocusMoveSawSearching by remember { mutableStateOf(false) }
    var pendingFocusMoveHadExistingSearchRows by remember { mutableStateOf(false) }
    var isVoiceListening by remember { mutableStateOf(false) }
    var voiceRmsLevel by remember { mutableStateOf(0f) }
    var restoreDiscoverFocus by rememberSaveable { mutableStateOf(false) }
    var pendingDiscoverRestoreOnResume by rememberSaveable { mutableStateOf(false) }
    val restoringSearchFocus = remember { mutableStateOf(viewModel.hasSavedSearchFocus) }
    val didRestoreSearchFocus = remember { mutableStateOf(false) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()
    // Latches the Back-to-field step until the user navigates, types or submits. Focus alone cannot
    // lift it: closing the Fire TV keyboard moves focus into the recent searches with no key press,
    // which would otherwise re-enable this handler.
    var backToFieldLatched by remember { mutableStateOf(false) }
    val onVoiceQueryResultState = rememberUpdatedState<(String) -> Unit> { recognized ->
        if (recognized.isNotBlank()) {
            backToFieldLatched = false
            viewModel.onEvent(SearchEvent.QueryChanged(recognized))
            viewModel.onEvent(SearchEvent.SubmitSearch)
            focusResults = false
            // A spoken sentence goes to Ask Discover's line rather than the results.
            val toAskLine = askHasKey && askLineSentence(recognized)
            if (toAskLine) askLineFocusCount++
            pendingFocusMoveToResultsQuery = recognized.takeUnless { toAskLine }
            pendingFocusMoveSawSearching = false
            pendingFocusMoveHadExistingSearchRows =
                uiState.submittedQuery.trim().length >= MIN_SEARCH_QUERY_LENGTH &&
                    uiState.catalogRows.any { it.items.isNotEmpty() }
        } else {
            Toast.makeText(context, strVoiceNoSpeech, Toast.LENGTH_SHORT).show()
        }
    }
    val isSpeechRecognizerAvailable = remember(context) { SpeechRecognizer.isRecognitionAvailable(context) }
    val isVoiceIntentAvailable = remember(context) {
        runCatching {
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).resolveActivity(context.packageManager) != null
        }.getOrDefault(false)
    }
    val isVoiceSearchAvailable = isSpeechRecognizerAvailable || isVoiceIntentAvailable
    val topInputFocusRequester = remember(isVoiceSearchAvailable) {
        if (isVoiceSearchAvailable) voiceFocusRequester else searchFocusRequester
    }
    // Whichever of voice/text field was focused last is where Up or Back from results returns to.
    var lastInputWasVoice by remember { mutableStateOf(isVoiceSearchAvailable) }
    val lastInputFocusRequester =
        if (isVoiceSearchAvailable && lastInputWasVoice) voiceFocusRequester else searchFocusRequester
    val speechRecognizer = remember(context, isSpeechRecognizerAvailable) {
        if (isSpeechRecognizerAvailable) {
            runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull()
        } else {
            null
        }
    }
    val buildRecognizeIntent: () -> Intent = {
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        }
    }
    val voiceIntentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        isVoiceListening = false
        val recognized = result.data
            ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull()
            .orEmpty()
            .trim()
        if (recognized.isNotEmpty()) {
            onVoiceQueryResultState.value(recognized)
        }
    }
    val hasRecordAudioPermission by remember(context) {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var recordAudioPermissionGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val requestAudioPermission = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        recordAudioPermissionGranted = granted
        if (granted) {
            isVoiceListening = true
            runCatching {
                speechRecognizer?.cancel()
                speechRecognizer?.startListening(buildRecognizeIntent())
            }.onFailure {
                isVoiceListening = false
                Toast.makeText(context, strVoiceUnavailable, Toast.LENGTH_SHORT).show()
            }
        } else {
            Toast.makeText(context, strVoiceMicPermission, Toast.LENGTH_SHORT).show()
        }
    }
    LaunchedEffect(hasRecordAudioPermission) {
        recordAudioPermissionGranted = hasRecordAudioPermission
    }
    DisposableEffect(speechRecognizer) {
        val listener = object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) {
                // Normalize RMS dB to 0..1 range. Typical values: -2 (silence) to 10 (loud).
                voiceRmsLevel = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
            }
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit

            override fun onError(error: Int) {
                isVoiceListening = false
                voiceRmsLevel = 0f
                Log.w("SearchScreen", "Voice recognition error: $error")
                when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                        Toast.makeText(context, strVoiceNoSpeech, Toast.LENGTH_SHORT).show()
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                    SpeechRecognizer.ERROR_CLIENT -> Unit
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                        Toast.makeText(context, strVoiceMicPermission, Toast.LENGTH_SHORT).show()
                    else ->
                        Toast.makeText(context, strVoiceFailed, Toast.LENGTH_SHORT).show()
                }
            }

            override fun onResults(results: Bundle?) {
                isVoiceListening = false
                voiceRmsLevel = 0f
                val recognized = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    .orEmpty()
                    .replace("\u200E", "")
                    .replace("\u200F", "")
                    .trim()
                onVoiceQueryResultState.value(recognized)
            }

            override fun onPartialResults(partialResults: Bundle?) = Unit
        }

        speechRecognizer?.setRecognitionListener(listener)
        onDispose {
            speechRecognizer?.setRecognitionListener(null)
            speechRecognizer?.destroy()
        }
    }
    val launchVoiceSearch: () -> Unit = {
        if (!isVoiceSearchAvailable) {
            Toast.makeText(context, strVoiceUnavailable, Toast.LENGTH_SHORT).show()
        } else if (speechRecognizer == null && isVoiceIntentAvailable) {
            runCatching {
                voiceIntentLauncher.launch(buildRecognizeIntent())
            }.onFailure {
                Toast.makeText(context, strVoiceUnavailable, Toast.LENGTH_SHORT).show()
            }
        } else if (!recordAudioPermissionGranted) {
            requestAudioPermission.launch(Manifest.permission.RECORD_AUDIO)
        } else {
            isVoiceListening = true
            runCatching {
                speechRecognizer?.cancel()
                speechRecognizer?.startListening(buildRecognizeIntent())
            }.onFailure {
                isVoiceListening = false
                if (isVoiceIntentAvailable) {
                    runCatching { voiceIntentLauncher.launch(buildRecognizeIntent()) }
                        .onFailure { Toast.makeText(context, strVoiceUnavailable, Toast.LENGTH_SHORT).show() }
                } else {
                    Toast.makeText(context, strVoiceUnavailable, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // M31: Notflix presentation only. Query, debounce, suggestions, Discover and voice remain the
    // official SearchViewModel and the official screen stays byte-for-byte on its own path.
    val pendingCompanionQuery by viewModel.companionPendingSearchQuery.collectAsState()
    LaunchedEffect(pendingCompanionQuery) {
        val remoteQuery = viewModel.consumeCompanionSearchQuery()
        if (!remoteQuery.isNullOrBlank()) {
            viewModel.onEvent(SearchEvent.QueryChanged(remoteQuery))
        }
    }
    if (LocalNotflixPresentation.current.active) {
        val language = com.nuvio.tv.data.local.defaultTmdbLanguage(
            androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
        )
        val localizedPosters by viewModel.localizedPosters.collectAsState()
        val localizedRatings by viewModel.localizedRatings.collectAsState()
        val checkingKidsSearch by viewModel.checkingKidsSearch.collectAsState()
        DisposableEffect(viewModel, language) {
            viewModel.setNotflixSearchActive(true, language)
            onDispose { viewModel.setNotflixSearchActive(false) }
        }
        val personalRows = hiltViewModel<com.nuvio.tv.ui.screens.home.NotflixPersonalRowsViewModel>()
        val becauseState by personalRows.becauseYouWatched.collectAsState()
        val profile by personalRows.activeProfileId.collectAsState()
        val because = becauseState?.takeIf { it.profileId == profile }
        val startRecommendations = remember(because, ageGateState, hiddenTitleKeys) {
            notflixSearchStartItems(because?.items.orEmpty(), ageGateState, hiddenTitleKeys)
        }
        var showCompanionQr by remember { mutableStateOf(false) }
        val systemKeyboard by NotflixSearchModePreference.systemKeyboard.collectAsState()
        NotflixSearchContent(
            systemKeyboard = systemKeyboard,
            recommendedResults = startRecommendations,
            recommendationTitle = because?.let { stringResource(R.string.notflix_for_you) },
            query = uiState.query,
            submittedQuery = uiState.submittedQuery,
            recentSearches = uiState.recentSearches,
            discoverResults = uiState.discoverResults.takeIf { uiState.discoverProfileId == profile }.orEmpty(),
            catalogRows = uiState.catalogRows,
            isSearching = uiState.isSearching || checkingKidsSearch,
            error = uiState.error,
            isVoiceSearchAvailable = isVoiceSearchAvailable,
            isVoiceListening = isVoiceListening,
            onQueryChange = { viewModel.onEvent(SearchEvent.QueryChanged(it)) },
            onRecentSearchClick = { viewModel.onEvent(SearchEvent.QueryChanged(it)) },
            onVoiceSearch = launchVoiceSearch,
            onOpenCompanion = { showCompanionQr = true },
            onRetry = { viewModel.onEvent(SearchEvent.Retry) },
            onRememberSearch = { viewModel.onEvent(SearchEvent.RememberSearchFromTextInput) },
            onSubmitSearch = { viewModel.onEvent(SearchEvent.SubmitSearch) },
            // M34: same warm-up the official grid runs when a card gains focus / opens.
            onItemFocused = { item -> viewModel.prefetchMetaOnFocus(item.id, item.rawType) },
            onItemSelected = { item ->
                HeroBackdropState.update(viewModel.getCachedBackdrop(item.id, item.apiType) ?: item.backdropUrl)
            },
            onNavigateToDetail = onNavigateToDetail,
            localizedTitles = localizedTitles,
            localizedPosters = localizedPosters,
            localizedRatings = localizedRatings,
            onRequestTitles = viewModel::requestLocalizedTitles
        )
        if (showCompanionQr) {
            NotflixCompanionQrDialog(
                url = viewModel.companionUrl(),
                pairCode = viewModel.companionPairCode(),
                onDismiss = { showCompanionQr = false }
            )
        }
        return
    }

    val cardWidthDp = com.nuvio.tv.ui.components.pageCardWidth(uiState.posterCardWidthDp)
    val cardCorner = com.nuvio.tv.ui.components.pageCorner(uiState.posterCardCornerRadiusDp.dp)
    val posterCardStyle = remember(cardWidthDp, cardCorner) {
        PosterCardStyle(
            width = cardWidthDp.dp,
            height = (cardWidthDp * 3 / 2).dp,
            cornerRadius = cardCorner,
            focusedBorderWidth = PosterCardDefaults.Style.focusedBorderWidth,
            focusedScale = PosterCardDefaults.Style.focusedScale
        )
    }

    val trimmedQuery = remember(uiState.query) { uiState.query.trim() }
    val trimmedSubmittedQuery = remember(uiState.submittedQuery) { uiState.submittedQuery.trim() }
    // What this search shows (by where it was opened from: the guide and On Demand
    // as set in Live TV settings; from anywhere else, everything).
    val baseSearchScope = com.nuvio.tv.livetv.ui.rememberSearchScope()
    // Modern Interface: the tabs (Everything / Live TV / On Demand / Movies & series) decide what is searched.
    val muiSearch = com.nuvio.tv.livetv.mui.rememberMuiSearch()
    val searchScope = muiSearch?.scope ?: baseSearchScope
    val muiTabsFocus = remember { FocusRequester() }
    val muiSearchGearFocus = remember { FocusRequester() }
    var muiSearchSettingsOpen by remember { mutableStateOf(false) }
    // Matching IPTV channels and programmes.
    val liveTvResults = com.nuvio.tv.livetv.ui.rememberLiveTvSearchResults(
        query = trimmedSubmittedQuery,
        onOpened = onOpenLiveTv,
        enabled = searchScope.live
    )
    val liveTvRowFocusRequester = remember { FocusRequester() }
    val hasLiveTvResults = trimmedSubmittedQuery.length >= MIN_SEARCH_QUERY_LENGTH && liveTvResults.hits.isNotEmpty()
    // Your provider's own movies and series (also ones none of your addons have).
    val onDemandResults = com.nuvio.tv.livetv.ondemand.rememberOnDemandSearchResults(
        query = trimmedSubmittedQuery,
        enabled = searchScope.onDemand
    )
    val onDemandRowFocusRequester = remember { FocusRequester() }
    val hasOnDemandResults = trimmedSubmittedQuery.length >= MIN_SEARCH_QUERY_LENGTH && onDemandResults.items.isNotEmpty()
    val nuTubeResults = rememberNuTubeSearch(trimmedSubmittedQuery, searchScope.nuTube, everyKind = searchScope.only("nutube"))
    val nuTubeFocusRequester = remember { FocusRequester() }
    val musicResults = rememberMusicSearch(trimmedSubmittedQuery, searchScope.music, everyKind = searchScope.only("music"))
    val musicFocusRequester = remember { FocusRequester() }
    val hasForkResults = hasLiveTvResults || hasOnDemandResults || nuTubeResults.rows.isNotEmpty() || musicResults.rows.isNotEmpty()
    // Live TV fork: a search that leaves out movies & series (opened from the guide or On Demand,
    // as set in Live TV settings) reads as what it searches, not as Nuvio's movie search: its own
    // wording, no Discover, no recent movie searches, and the addons aren't searched at all.
    LaunchedEffect(searchScope.catalog) { viewModel.setAddonSearchEnabled(searchScope.catalog) }
    val searchPlaceholder = when {
        searchScope.catalog && (searchScope.nuTube || searchScope.music) -> stringResource(R.string.search_placeholder_everything)
        searchScope.catalog -> stringResource(R.string.search_placeholder)
        searchScope.nuTube -> stringResource(R.string.search_placeholder_nutube)
        searchScope.music -> stringResource(R.string.search_placeholder_music)
        searchScope.live && searchScope.onDemand -> stringResource(R.string.search_placeholder_live_on_demand)
        searchScope.live -> stringResource(R.string.search_placeholder_live)
        else -> stringResource(R.string.search_placeholder_on_demand)
    }
    val searchStartSubtitle = when {
        searchScope.catalog -> null
        searchScope.nuTube -> stringResource(R.string.search_start_subtitle_nutube)
        searchScope.music -> stringResource(R.string.search_start_subtitle_music)
        searchScope.live -> stringResource(R.string.search_start_subtitle_live)
        else -> stringResource(R.string.search_start_subtitle_on_demand)
    }
    val noResultsTitle = when {
        searchScope.catalog || searchScope.nuTube || searchScope.music -> stringResource(R.string.search_no_results_title)
        searchScope.live && searchScope.onDemand -> stringResource(R.string.search_no_results_live_on_demand)
        searchScope.live -> stringResource(R.string.search_no_results_live)
        else -> stringResource(R.string.search_no_results_on_demand)
    }

    // Stable per-row state maps — mirrors ClassicHomeContent pattern so
    // CatalogRowSection keeps focus when placeholder→real data transitions.
    val searchRowStates = remember { mutableMapOf<String, LazyListState>() }
    val searchRowFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    val searchRowEntryFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    val searchRowFocusedItemIndex = remember { mutableMapOf<String, Int>() }
    // Clears the row-local focus index so the row's entry requester moves to the first card.
    // Scoped to one row so a Back in one does not reset what the others remember.
    var focusResetCounter by remember { mutableIntStateOf(0) }
    var focusResetRowKey by remember { mutableStateOf<String?>(null) }
    // Mirrors the focused index for the active row. The map above is a plain MutableMap,
    // so its values cannot drive recomposition of the Back handler.
    val focusedResultItemIndex = remember { mutableIntStateOf(viewModel.savedFocusItemIndex.coerceAtLeast(0)) }
    var lastFocusedRowKey by remember { mutableStateOf(viewModel.savedFocusRowKey) }
    var posterOptionsRowKey by remember { mutableStateOf<String?>(null) }

    val saveSearchFocusForDetail: (String) -> Unit = { rowKey ->
        viewModel.savedFocusRowKey = rowKey
        viewModel.savedFocusItemIndex = searchRowFocusedItemIndex[rowKey] ?: 0
        viewModel.savedRowScrollPositions = searchRowStates.mapValues {
            it.value.firstVisibleItemIndex to it.value.firstVisibleItemScrollOffset
        }
        viewModel.hasSavedSearchFocus = true
    }

    // Clean up stale keys when the catalog rows change.
    val visibleRowKeys = remember(uiState.catalogRows) {
        uiState.catalogRows.mapTo(mutableSetOf()) {
            it.stableKey()
        }
    }
    // Stable list of non-empty catalog rows — mirrors ClassicHomeContent's
    // visibleHomeRows pattern so the LazyColumn receives a remember'd list.
    // Every search shows everything (Live TV, movies and series), wherever it
    // was opened from, unless set otherwise for the guide and On Demand in Live TV settings.
    // Back to "everything" once this search is closed for good (not while a details page it
    // opened is on top, so coming back keeps the same results).
    val searchLifecycle = androidx.compose.ui.platform.LocalLifecycleOwner.current
    remember(searchLifecycle) {
        searchLifecycle.lifecycle.addObserver(androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_DESTROY) {
                com.nuvio.tv.livetv.ui.LiveTvSearchBridge.origin.value = com.nuvio.tv.livetv.ui.LiveTvSearchBridge.HOME
            }
        })
        true
    }
    val visibleCatalogRows = remember(uiState.catalogRows, searchScope.catalog) {
        if (!searchScope.catalog) emptyList() else uiState.catalogRows.filter { it.items.isNotEmpty() }
    }
    // The sections in the order set in Live TV settings (Search & Streams), only
    // the ones with results. Down from the field goes to the first; Up from each to the one above.
    // nuTube and Music come after them.
    val sectionOrder = searchScope.order + listOf("nutube", "music")
    val presentSections = sectionOrder.filter { kind ->
        when (kind) {
            "live" -> hasLiveTvResults
            "ondemand" -> hasOnDemandResults
            "nutube" -> nuTubeResults.rows.isNotEmpty()
            "music" -> musicResults.rows.isNotEmpty()
            else -> visibleCatalogRows.isNotEmpty()
        }
    }
    fun sectionEntry(kind: String): FocusRequester? = when (kind) {
        "live" -> liveTvRowFocusRequester
        "ondemand" -> onDemandRowFocusRequester
        "nutube" -> nuTubeFocusRequester
        "music" -> musicFocusRequester
        else -> null // the addon rows: their own focus handling
    }
    /** What Up from a section's first row goes to: the section above it, or the search field. */
    fun sectionUp(kind: String): FocusRequester? {
        val i = presentSections.indexOf(kind)
        if (i <= 0) return if (muiSearch != null) muiTabsFocus else lastInputFocusRequester
        // Below the addon rows: plain Up reaches their last row.
        return sectionEntry(presentSections[i - 1])
    }
    val catalogIndexInOrder = sectionOrder.indexOf("catalog").coerceAtLeast(0)
    val forkBeforeCatalog = sectionOrder.take(catalogIndexInOrder)
    val forkAfterCatalog = sectionOrder.drop(catalogIndexInOrder + 1)
    LaunchedEffect(visibleRowKeys) {
        searchRowStates.keys.retainAll(visibleRowKeys)
        searchRowFocusRequesters.keys.retainAll(visibleRowKeys)
        searchRowEntryFocusRequesters.keys.retainAll(visibleRowKeys)
        searchRowFocusedItemIndex.keys.retainAll(visibleRowKeys)
    }

    val hasPendingUnsubmittedQuery = remember(trimmedQuery, trimmedSubmittedQuery) {
        trimmedQuery.length >= MIN_SEARCH_QUERY_LENGTH &&
            trimmedQuery != trimmedSubmittedQuery
    }
    val showRecentSearches = remember(
        trimmedQuery,
        uiState.recentSearches,
        searchScope.catalog
    ) {
        searchScope.catalog &&
            trimmedQuery.isEmpty() &&
            uiState.recentSearches.isNotEmpty()
    }
    val canMoveToResults = remember(
        trimmedSubmittedQuery,
        uiState.catalogRows
    ) {
        trimmedSubmittedQuery.length >= MIN_SEARCH_QUERY_LENGTH &&
            uiState.catalogRows.any { it.items.isNotEmpty() }
    }
    val showAskLine = askHasKey && askLineWanted(
        query = trimmedQuery,
        noResults = trimmedSubmittedQuery.length >= MIN_SEARCH_QUERY_LENGTH &&
            !uiState.isSearching &&
            !hasPendingUnsubmittedQuery &&
            !hasForkResults && !nuTubeResults.searching && !musicResults.searching &&
            uiState.catalogRows.none { it.items.isNotEmpty() }
    )
    LaunchedEffect(askLineFocusCount, showAskLine) {
        if (askLineFocusCount > 0 && showAskLine) runCatching { askLineFocus.requestFocus() }
    }
    val submitCurrentQuery: (String) -> Unit = { submittedQuery ->
        viewModel.onEvent(SearchEvent.SubmitSearch)
        // Submitting moves focus into the results without a key event on an on-screen keyboard.
        backToFieldLatched = false
        focusResults = false
        if (submittedQuery.length >= MIN_SEARCH_QUERY_LENGTH) {
            pendingFocusMoveToResultsQuery = submittedQuery
            pendingFocusMoveSawSearching = false
            pendingFocusMoveHadExistingSearchRows =
                trimmedSubmittedQuery.length >= MIN_SEARCH_QUERY_LENGTH &&
                    uiState.catalogRows.any { row -> row.items.isNotEmpty() }
        } else {
            pendingFocusMoveToResultsQuery = null
            pendingFocusMoveSawSearching = false
            pendingFocusMoveHadExistingSearchRows = false
        }
    }
    // A programme sent from the TV guide ("Find & stream in Nuvio").
    LaunchedEffect(Unit) {
        com.nuvio.tv.livetv.ui.LiveTvSearchBridge.pending.collect { title ->
            if (title == null) return@collect
            com.nuvio.tv.livetv.ui.LiveTvSearchBridge.consume()
            viewModel.onEvent(SearchEvent.QueryChanged(title))
            submitCurrentQuery(title)
        }
    }
    // Notflix Launcher: a search sent by Google Assistant, Nuvio Remote or the remote's Search key.
    LaunchedEffect(Unit) {
        VoiceSearchBridge.query.collect { words ->
            if (words == null) return@collect
            VoiceSearchBridge.consumeQuery()
            viewModel.onEvent(SearchEvent.QueryChanged(words))
            submitCurrentQuery(words)
        }
    }
    LaunchedEffect(Unit) {
        VoiceSearchBridge.listen.collect { start ->
            if (!start) return@collect
            VoiceSearchBridge.consumeListen()
            kotlinx.coroutines.delay(400) // let the page settle before the microphone opens
            launchVoiceSearch()
        }
    }
    val handleQueryChanged: (String, Boolean) -> Unit = { nextQuery, cleared ->
        // A real edit is user intent. An IME that re-commits the same text on dismiss is not.
        if (nextQuery != uiState.query) backToFieldLatched = false
        val previousQuery = uiState.query.trim()
        val trimmedNextQuery = nextQuery.trim()
        val selectedSuggestion = trimmedNextQuery.length >= MIN_SEARCH_QUERY_LENGTH &&
            trimmedNextQuery != trimmedSubmittedQuery &&
            uiState.suggestions.any { it.equals(trimmedNextQuery, ignoreCase = true) } &&
            trimmedNextQuery.startsWith(previousQuery, ignoreCase = true) &&
            trimmedNextQuery.length - previousQuery.length > 1

        focusResults = false
        pendingFocusMoveToResultsQuery = null
        pendingFocusMoveSawSearching = false
        pendingFocusMoveHadExistingSearchRows = false
        viewModel.onEvent(if (cleared) SearchEvent.ClearQuery else SearchEvent.QueryChanged(nextQuery))
        if (selectedSuggestion) {
            submitCurrentQuery(trimmedNextQuery)
        }
    }
    val submitRecentSearch: (String) -> Unit = { recentQuery ->
        val trimmedRecentQuery = recentQuery.trim()
        if (trimmedRecentQuery.isNotEmpty()) {
            viewModel.onEvent(SearchEvent.QueryChanged(trimmedRecentQuery))
            submitCurrentQuery(trimmedRecentQuery)
        }
    }

    LaunchedEffect(
        pendingFocusMoveToResultsQuery,
        pendingFocusMoveSawSearching,
        pendingFocusMoveHadExistingSearchRows,
        uiState.isSearching,
        uiState.submittedQuery,
        canMoveToResults
    ) {
        val pendingQuery = pendingFocusMoveToResultsQuery ?: return@LaunchedEffect
        val currentSubmittedQuery = uiState.submittedQuery.trim()
        if (currentSubmittedQuery != pendingQuery) return@LaunchedEffect

        if (uiState.isSearching) {
            pendingFocusMoveSawSearching = true
            return@LaunchedEffect
        }

        val shouldRequireSeenSearching = pendingFocusMoveHadExistingSearchRows
        if ((shouldRequireSeenSearching && !pendingFocusMoveSawSearching) || !canMoveToResults) {
            return@LaunchedEffect
        }

        // Use explicit first-item focus for deterministic landing on row 1 / column 1.
        delay(80)
        focusResults = true
        pendingFocusMoveToResultsQuery = null
        pendingFocusMoveSawSearching = false
        pendingFocusMoveHadExistingSearchRows = false
    }

    val initialFocusRequester = topInputFocusRequester

    LaunchedEffect(Unit) {
        if (viewModel.hasSavedSearchFocus) return@LaunchedEffect
        if (pendingDiscoverRestoreOnResume || restoreDiscoverFocus) return@LaunchedEffect
        repeat(2) { withFrameNanos { } }
        runCatching { initialFocusRequester.requestFocus() }
    }

    // Restore the Discover button after returning.
    LaunchedEffect(restoreDiscoverFocus) {
        if (!restoreDiscoverFocus) return@LaunchedEffect
        repeat(2) { withFrameNanos { } }
        runCatching { discoverButtonFocusRequester.requestFocus() }
        restoreDiscoverFocus = false
    }

    // Push search suggestions to the native keyboard suggestion bar. Keyed on the query as well
    // as the list: the keyboard rebuilds its strip as the query changes, so completions have to
    // be pushed again even when the list is unchanged.
    LaunchedEffect(uiState.query, uiState.suggestions) {
        val imm = context.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            ?: return@LaunchedEffect
        val completions = uiState.suggestions.mapIndexed { index, name ->
            CompletionInfo(index.toLong(), index, name)
        }.toTypedArray()
        imm.displayCompletions(view, completions)
    }

    var isScreenActive by remember { mutableStateOf(true) }
    val latestPendingDiscoverRestore by rememberUpdatedState(pendingDiscoverRestoreOnResume)
    val latestInitialFocusRequester by rememberUpdatedState(initialFocusRequester)
    val latestShouldKeepSearchFocus by rememberUpdatedState(
        focusResults || uiState.isSearching || isVoiceListening
    )
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isScreenActive = true
                if (latestPendingDiscoverRestore) {
                    restoreDiscoverFocus = true
                    pendingDiscoverRestoreOnResume = false
                } else if (viewModel.hasSavedSearchFocus || didRestoreSearchFocus.value) {
                    // Returning from details — don't steal focus, CatalogRowSection
                    // already restored it or will restore it via focusedItemIndex.
                    didRestoreSearchFocus.value = false
                } else if (!latestShouldKeepSearchFocus) {
                    // Keep resume and entry consistent; ON_RESUME also fires on entry.
                    coroutineScope.launch {
                        repeat(2) { withFrameNanos { } }
                        runCatching { latestInitialFocusRequester.requestFocus() }
                    }
                }
            } else if (event == Lifecycle.Event.ON_PAUSE) {
                isScreenActive = false
                keyboardController?.hide()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val imeTeardownKeyBypass = remember { ImeTeardownKeyBypass() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .menuReturn()
            .imeTeardownKeyBypass(imeTeardownKeyBypass)
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN &&
                    keyEvent.nativeKeyEvent.keyCode in NAVIGATION_KEYS
                ) {
                    backToFieldLatched = false
                }
                false
            }
            .pageBackground(),
        contentAlignment = Alignment.TopCenter
    ) {
        // A channel picked in the results plays behind them (TiviMate style).
        com.nuvio.tv.livetv.ui.LiveTvSearchPreview(liveTvResults, Modifier.matchParentSize())
        val listState = rememberLazyListState()

        // Step back within Search before falling through to the root handler.
        val focusedRowKey = lastFocusedRowKey
        val focusedItemIndex = focusedResultItemIndex.intValue
        BackHandler(
            enabled = !inputRowHasFocus && !backToFieldLatched &&
                (isRecentSearchSectionFocused || focusedRowKey != null)
        ) {
            if (!isRecentSearchSectionFocused && focusedItemIndex > 0 && focusedRowKey != null) {
                searchRowFocusedItemIndex[focusedRowKey] = 0
                focusedResultItemIndex.intValue = 0
                focusResetRowKey = focusedRowKey
                focusResetCounter++
                coroutineScope.launch {
                    // Let the reset take effect so the entry requester moves to the first card.
                    repeat(2) { withFrameNanos { } }
                    searchRowStates[focusedRowKey]?.scrollToItem(0)
                    searchRowEntryFocusRequesters[focusedRowKey]
                        ?.let { runCatching { it.requestFocus() } }
                }
            } else {
                backToFieldLatched = true
                coroutineScope.launch {
                    listState.scrollToItem(0)
                    runCatching { lastInputFocusRequester.requestFocus() }
                    // The focus request can start an input session and show the keyboard.
                    keyboardController?.hide()
                }
            }
        }

        // Skip the initial composition; there is nothing stale to reset yet.
        var lastScrollResetQuery by remember { mutableStateOf(uiState.query) }
        LaunchedEffect(uiState.query) {
            if (uiState.query == lastScrollResetQuery) return@LaunchedEffect
            lastScrollResetQuery = uiState.query
            // Clear stale focus so the restorer cannot return to an item from the previous query.
            searchRowFocusedItemIndex.clear()
            focusedResultItemIndex.intValue = 0
            // Clear saved offsets too; rebuilt rows can otherwise inherit the old query's position.
            viewModel.savedRowScrollPositions = emptyMap()
            listState.scrollToItem(0)
            // Snapshot the states because scrollToItem suspends.
            searchRowStates.values.toList().forEach { it.scrollToItem(0) }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .recompositionHighlighter()
                .dpadRepeatThrottle(),
            state = listState,
            contentPadding = PaddingValues(
                top = NuvioTheme.spacing.lg,
                bottom = NuvioTheme.spacing.lg
            ),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg)
        ) {
            item(key = "search_input") {
                SearchInputField(
                    modifier = Modifier.onFocusChanged { inputRowHasFocus = it.hasFocus },
                    query = uiState.query,
                    canMoveToResults = (canMoveToResults && searchScope.catalog) || hasForkResults,
                    voiceFocusRequester = if (isVoiceSearchAvailable) voiceFocusRequester else null,
                    searchFocusRequester = searchFocusRequester,
                    onSearchFieldFocusChanged = { focused ->
                        isSearchFieldFocused = focused
                        imeTeardownKeyBypass.onTextFieldFocusChanged(focused)
                        if (focused) lastInputWasVoice = false
                    },
                    onVoiceFocusChanged = { focused -> if (focused) lastInputWasVoice = true },
                    onQueryChanged = handleQueryChanged,
                    onSubmit = {
                        submitCurrentQuery(uiState.query.trim())
                    },
                    showVoiceSearch = isVoiceSearchAvailable,
                    isVoiceListening = isVoiceListening,
                    voiceRmsLevel = voiceRmsLevel,
                    onVoiceSearch = launchVoiceSearch,
                    onMoveToResults = {
                        // D-pad down from the text field is the user's confirmation that the
                        // live-search results are useful, even before a particular card opens.
                        viewModel.onEvent(SearchEvent.RememberSearchFromTextInput)
                        // To the first section in the set order (Live TV or On Demand
                        // when they come first; otherwise the addon rows, as usual).
                        val firstEntry = presentSections.firstOrNull()?.let { sectionEntry(it) }
                        if (muiSearch != null && muiTabsFocus.tryRequestFocus()) {
                            focusResults = false
                        } else if (firstEntry != null && firstEntry.tryRequestFocus()) {
                            focusResults = false
                        } else {
                            focusResults = true
                        }
                    },
                    onOpenDiscover = {
                        // Arm the restore so coming back lands on this button rather than the
                        // default entry focus.
                        pendingDiscoverRestoreOnResume = true
                        onOpenDiscover()
                    },
                    discoverFocusRequester = discoverButtonFocusRequester,
                    showDiscoverButton = searchScope.catalog && uiState.discoverLocation == DiscoverLocation.IN_SEARCH,
                    placeholder = searchPlaceholder,
                    keyboardController = keyboardController,
                    clearHistoryFocusRequester = if (showRecentSearches) recentClearHistoryFocusRequester else null,
                    isScreenActive = isScreenActive
                )
            }

            // Modern Interface: the tabs under the search box and the gear for the search settings.
            if (muiSearch != null) {
                item(key = "mui_search_tabs") {
                    com.nuvio.tv.livetv.mui.MuiTheme {
                        com.nuvio.tv.livetv.mui.MuiSearchTabs(
                            model = muiSearch,
                            entry = muiTabsFocus,
                            upTo = lastInputFocusRequester,
                            downTo = presentSections.firstOrNull()?.let { sectionEntry(it) },
                            gearFocus = muiSearchGearFocus,
                            onGear = { muiSearchSettingsOpen = true },
                        )
                    }
                }
            }

            if (showAskLine) {
                item(key = "ask_discover") {
                    AskSearchLine(
                        query = trimmedQuery,
                        onClick = { onAskDiscover(trimmedQuery) },
                        modifier = Modifier.focusRequester(askLineFocus)
                    )
                }
            }

            // The "press Done to search" hint is gone: search now runs as you type, so the
            // instruction is wrong, and it was re-appearing on every keystroke. Neither the
            // mobile nor the desktop client shows an equivalent message.

            // The Live TV and On Demand rows, above or below the addon rows as
            // set in Live TV settings (Search & Streams).
            fun androidx.compose.foundation.lazy.LazyListScope.forkSection(kind: String) {
                when (kind) {
                    "live" -> if (hasLiveTvResults) {
                        item(key = "live_tv_results") {
                            com.nuvio.tv.livetv.ui.LiveTvSearchRow(
                                results = liveTvResults,
                                entryFocusRequester = liveTvRowFocusRequester,
                                upFocusRequester = sectionUp("live"),
                                posterCardStyle = posterCardStyle
                            )
                        }
                    }
                    "ondemand" -> if (hasOnDemandResults) {
                        item(key = "on_demand_results") {
                            com.nuvio.tv.livetv.ondemand.OnDemandSearchRow(
                                results = onDemandResults,
                                entryFocusRequester = onDemandRowFocusRequester,
                                upFocusRequester = sectionUp("ondemand"),
                                onOpenDetail = onOpenOnDemand,
                                onPlay = onPlayOnDemand,
                                posterCardStyle = posterCardStyle
                            )
                        }
                    }
                    "nutube" -> if (nuTubeResults.rows.isNotEmpty()) {
                        item(key = "nutube_results") {
                            NuTubeSearchRows(
                                nuTubeResults.rows, nuTubeFocusRequester, sectionUp("nutube"), posterCardStyle,
                                onPlay = onPlayNuTube, onOpen = onOpenNuTube
                            )
                        }
                    }
                    "music" -> if (musicResults.rows.isNotEmpty()) {
                        item(key = "music_results") {
                            MusicSearchRows(
                                musicResults.rows, musicFocusRequester, sectionUp("music"), posterCardStyle,
                                onPlay = { songs, index ->
                                    com.nuvio.tv.music.MusicLaunch.playOnOpen(songs, index)
                                    onOpenMusic()
                                },
                                onOpen = { page ->
                                    com.nuvio.tv.music.MusicLaunch.page.value = page
                                    onOpenMusic()
                                }
                            )
                        }
                    }
                }
            }
            forkBeforeCatalog.forEach { forkSection(it) }

            when {
                trimmedSubmittedQuery.length < MIN_SEARCH_QUERY_LENGTH && !hasPendingUnsubmittedQuery -> {
                    item {
                        if (showRecentSearches) {
                            RecentSearchesSection(
                                recentSearches = uiState.recentSearches,
                                onSearchSelected = submitRecentSearch,
                                onClearHistory = {
                                    viewModel.onEvent(SearchEvent.ClearRecentSearches)
                                },
                                onRemoveSearch = { query ->
                                    viewModel.onEvent(SearchEvent.RemoveRecentSearch(query))
                                },
                                onSectionFocusChanged = { focused ->
                                    isRecentSearchSectionFocused = focused
                                },
                                clearHistoryFocusRequester = recentClearHistoryFocusRequester,
                                emptyHistoryFocusRequester = searchFocusRequester,
                                modifier = Modifier.padding(horizontal = 52.dp)
                            )
                        } else {
                            EmptyScreenState(
                                title = stringResource(R.string.search_start_title),
                                subtitle = if (searchStartSubtitle != null) {
                                    searchStartSubtitle
                                } else if (uiState.discoverLocation == DiscoverLocation.OFF) {
                                    stringResource(R.string.search_start_subtitle_no_discover)
                                } else {
                                    stringResource(R.string.search_start_subtitle)
                                },
                                icon = Icons.Default.Search
                            )
                        }
                    }
                }

                // Nothing to show yet, either still waiting on the debounce or on the first
                // responses. Mobile renders skeleton rows for both, so this does too. Unlike
                // mobile it only applies with an empty screen: mobile swaps results out for
                // skeletons on every keystroke, which on a remote reads as flicker because each
                // letter outlasts the debounce, so existing results are kept instead.
                searchScope.catalog && (hasPendingUnsubmittedQuery || uiState.isSearching) && visibleCatalogRows.isEmpty() -> {
                    items(SEARCH_SKELETON_ROW_COUNT, key = { "search_skeleton_$it" }) { index ->
                        val skeletonRow = remember(index) {
                            com.nuvio.tv.domain.model.CatalogRow(
                                addonId = "__skeleton",
                                addonName = "",
                                addonBaseUrl = "",
                                catalogId = "skeleton_$index",
                                catalogName = "",
                                type = com.nuvio.tv.domain.model.ContentType.MOVIE,
                                items = (0 until 8).map { i ->
                                    com.nuvio.tv.domain.model.MetaPreview(
                                        id = "__placeholder_skeleton_${index}_$i",
                                        type = com.nuvio.tv.domain.model.ContentType.MOVIE,
                                        name = " ",
                                        poster = com.nuvio.tv.domain.model.PLACEHOLDER_IMAGE_URL,
                                        posterShape = com.nuvio.tv.domain.model.PosterShape.POSTER,
                                        background = null,
                                        logo = null,
                                        description = null,
                                        releaseInfo = " ",
                                        imdbRating = null,
                                        genres = emptyList()
                                    )
                                },
                                isLoading = true
                            )
                        }
                        CatalogRowSection(
                            catalogRow = skeletonRow,
                            onItemClick = { _, _, _ -> },
                            posterCardStyle = posterCardStyle,
                            showAddonName = uiState.catalogAddonNameEnabled,
                            modifier = Modifier.padding(bottom = 24.dp)
                        )
                    }
                }

                searchScope.catalog && uiState.error != null && uiState.catalogRows.isEmpty() -> {
                    item {
                        ErrorState(
                            message = uiState.error ?: stringResource(R.string.search_error_failed),
                            onRetry = { viewModel.onEvent(SearchEvent.Retry) }
                        )
                    }
                }

                // On Demand (big providers take a few seconds), nuTube or Music is still looking:
                // say so, instead of "no results" until its row turns up.
                (!searchScope.catalog || (!uiState.isSearching && !hasPendingUnsubmittedQuery)) &&
                    visibleCatalogRows.isEmpty() &&
                    !hasForkResults && (onDemandResults.searching || nuTubeResults.searching || musicResults.searching) -> {
                    item {
                        EmptyScreenState(
                            title = stringResource(R.string.search_still_searching),
                            subtitle = stringResource(R.string.search_still_searching_subtitle),
                            icon = Icons.Default.Search
                        )
                    }
                }

                (!searchScope.catalog || (!uiState.isSearching && !hasPendingUnsubmittedQuery)) &&
                    visibleCatalogRows.isEmpty() && !hasForkResults -> {
                    item {
                        EmptyScreenState(
                            title = noResultsTitle,
                            subtitle = stringResource(R.string.search_no_results_subtitle),
                            icon = Icons.Default.Search
                        )
                    }
                }

                else -> {
                    itemsIndexed(
                        items = visibleCatalogRows,
                        key = { index, item ->
                            "${item.stableKey()}_$index"
                        },
                        contentType = { _, _ -> "catalog_row" }
                    ) { index, catalogRow ->
                        val catalogKey = catalogRow.stableKey()
                        val isPlaceholder = catalogRow.isLoading &&
                            catalogRow.items.firstOrNull()?.id?.startsWith("__placeholder_") == true
                        val hasEnoughForSeeAll = !isPlaceholder && catalogRow.items.size >= 15

                        val listState = searchRowStates.getOrPut(catalogKey) {
                            val saved = viewModel.savedRowScrollPositions[catalogKey]
                            LazyListState(
                                firstVisibleItemIndex = saved?.first ?: 0,
                                firstVisibleItemScrollOffset = saved?.second ?: 0
                            )
                        }
                        val rowFocusRequester = searchRowFocusRequesters.getOrPut(catalogKey) { FocusRequester() }
                        val entryFocusRequester = searchRowEntryFocusRequesters.getOrPut(catalogKey) { FocusRequester() }

                        CatalogRowSection(
                            catalogRow = catalogRow,
                            posterCardStyle = posterCardStyle,
                            showSeeAll = hasEnoughForSeeAll,
                            showPosterLabels = uiState.posterLabelsEnabled,
                            showAddonName = uiState.catalogAddonNameEnabled,
                            showCatalogTypeSuffix = uiState.catalogTypeSuffixEnabled,
                            enableRowFocusRestorer = true,
                            rowFocusRequester = rowFocusRequester,
                            entryFocusRequester = entryFocusRequester,
                            // Anchor Up to the field; geometric focus varies with the card.
                            upFocusRequester = if (index == 0) sectionUp("catalog") else null,
                            listState = listState,
                            restorerFocusedIndex = if (restoringSearchFocus.value && catalogKey == viewModel.savedFocusRowKey) {
                                viewModel.savedFocusItemIndex
                            } else {
                                searchRowFocusedItemIndex[catalogKey] ?: -1
                            },
                            focusResetToken = if (catalogKey == focusResetRowKey) {
                                "${uiState.query}#$focusResetCounter"
                            } else {
                                uiState.query
                            },
                            isItemWatched = { item ->
                                val isSeries = item.apiType.equals("series", ignoreCase = true) || item.apiType.equals("tv", ignoreCase = true)
                                if (isSeries) item.id in watchedSeriesIds else item.id in watchedMovieIds
                            },
                            focusedItemIndex = when {
                                restoringSearchFocus.value && catalogKey == viewModel.savedFocusRowKey ->
                                    viewModel.savedFocusItemIndex
                                // The remembered card, not item 0. A query change clears
                                // the map, so a new search still lands on the first item.
                                focusResults && index == 0 ->
                                    searchRowFocusedItemIndex[catalogKey] ?: 0
                                else -> -1
                            },
                            onItemFocused = { itemIndex ->
                                if (focusResults) {
                                    focusResults = false
                                }
                                if (restoringSearchFocus.value) {
                                    restoringSearchFocus.value = false
                                    didRestoreSearchFocus.value = true
                                    viewModel.hasSavedSearchFocus = false
                                }
                                // User manually navigated to a row — cancel any
                                // pending auto-focus so it doesn't steal focus later.
                                pendingFocusMoveToResultsQuery = null
                                searchRowFocusedItemIndex[catalogKey] = itemIndex
                                focusedResultItemIndex.intValue = itemIndex
                                // Prefetch meta for the focused item to warm cache for detail screen.
                                catalogRow.items.getOrNull(itemIndex)?.let { item ->
                                    viewModel.prefetchMetaOnFocus(item.id, item.rawType)
                                }
                                lastFocusedRowKey = catalogKey
                            },
                            onItemClick = { id, type, addonBaseUrl ->
                                lastFocusedRowKey = catalogKey
                                saveSearchFocusForDetail(catalogKey)
                                val clickedItem = catalogRow.items.firstOrNull { it.id == id }
                                val backdrop = viewModel.getCachedBackdrop(id, type)
                                    ?: clickedItem?.backdropUrl
                                HeroBackdropState.update(backdrop)
                                onNavigateToDetail(id, type, addonBaseUrl)
                            },
                            onItemLongPress = { item, addonBaseUrl ->
                                posterOptionsRowKey = catalogKey
                                viewModel.posterOptions.show(item, addonBaseUrl)
                            },
                            onSeeAll = {
                                onNavigateToSeeAll(
                                    catalogRow.catalogId,
                                    catalogRow.addonId,
                                    catalogRow.apiType
                                )
                            }
                        )
                    }

                    // Results are up but more catalogs are still answering, as on mobile.
                    if (uiState.isSearching || hasPendingUnsubmittedQuery) {
                        item(key = "search_loading_more") {
                            val skeletonRow = remember {
                                com.nuvio.tv.domain.model.CatalogRow(
                                    addonId = "__skeleton",
                                    addonName = "",
                                    addonBaseUrl = "",
                                    catalogId = "skeleton_more",
                                    catalogName = "",
                                    type = com.nuvio.tv.domain.model.ContentType.MOVIE,
                                    items = (0 until 8).map { i ->
                                        com.nuvio.tv.domain.model.MetaPreview(
                                            id = "__placeholder_skeleton_more_$i",
                                            type = com.nuvio.tv.domain.model.ContentType.MOVIE,
                                            name = " ",
                                            poster = com.nuvio.tv.domain.model.PLACEHOLDER_IMAGE_URL,
                                            posterShape = com.nuvio.tv.domain.model.PosterShape.POSTER,
                                            background = null,
                                            logo = null,
                                            description = null,
                                            releaseInfo = " ",
                                            imdbRating = null,
                                            genres = emptyList()
                                        )
                                    },
                                    isLoading = true
                                )
                            }
                            CatalogRowSection(
                                catalogRow = skeletonRow,
                                onItemClick = { _, _, _ -> },
                                posterCardStyle = posterCardStyle,
                                showAddonName = uiState.catalogAddonNameEnabled,
                                modifier = Modifier.padding(bottom = 24.dp)
                            )
                        }
                    }
                }
            }
            // Sections set to come after the addon rows.
            forkAfterCatalog.forEach { forkSection(it) }
        }
        if (muiSearch != null && muiSearchSettingsOpen) {
            com.nuvio.tv.livetv.mui.MuiTheme {
                com.nuvio.tv.livetv.mui.MuiSearchSettingsPanel(muiSearch, onClose = {
                    muiSearchSettingsOpen = false
                    coroutineScope.launch {
                        withFrameNanos { }
                        muiSearchGearFocus.requestFocus()
                    }
                })
            }
        }
    }

    val posterOptionsState by viewModel.posterOptions.state.collectAsState()
    com.nuvio.tv.ui.components.posteroptions.PosterOptionsHost(
        calendarBell = true,
        state = posterOptionsState,
        controller = viewModel.posterOptions,
        onNavigateToDetail = { id, type, addonBaseUrl ->
            // Consume it, so a later navigation cannot reuse this row.
            posterOptionsRowKey?.let(saveSearchFocusForDetail)
            posterOptionsRowKey = null
            val clickedItem = uiState.catalogRows
                .flatMap { it.items }
                .firstOrNull { it.id == id }
            HeroBackdropState.update(clickedItem?.backdropUrl)
            onNavigateToDetail(id, type, addonBaseUrl)
        }
    )
}
