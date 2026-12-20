package com.nuvio.tv.youtube

import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.Image
import com.nuvio.tv.ui.util.tryRequestFocus
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.nuvio.tv.R
import kotlin.math.abs
import kotlinx.coroutines.delay

internal val YtRed = OneTubeColors.Red
/** Nuvio's card colour, for nuTube's chips, rows and search box. */
internal val CardBg: Color @androidx.compose.runtime.Composable get() = com.nuvio.tv.ui.theme.NuvioTheme.colors.BackgroundCard
/** Small edge margin for the page. The side menu's own room comes from LocalForkPageInset. */
private val YouTubeEdgeInset = 12.dp

/** One header line: search and settings, then the tabs. */
private val HEADER_LINE = 52.dp

/** Space above the header. Kept small now that Search and the profile sit on the far right. */
private val HEADER_TOP = 20.dp

/**
 * The YouTube page: its own section in the side menu, laid out like the YouTube app: feeds along
 * the top, then rows or a grid. Videos play in Nuvio's own player via [onPlay]; nothing here feeds
 * Home or Continue Watching.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun YouTubeScreen(
    onPlay: (YtItem) -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: YouTubeViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsState()
    val error by viewModel.error.collectAsState()
    val cardMenu by viewModel.menu.collectAsState()

    // YouTube changes its recommendations over time. A TV app can stay in memory for days, so
    // reload a stale feed when the app comes back instead of showing the same rows forever.
    val lifecycleOwner = LocalLifecycleOwner.current
    val accountViewModel: YouTubeAccountViewModel = hiltViewModel()
    DisposableEffect(lifecycleOwner, accountViewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshIfStale()
                accountViewModel.refresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    // Coming back to OneTube from another tab should refresh it too, if it has gone stale.
    LaunchedEffect(Unit) {
        viewModel.ensureLoaded()
        viewModel.refreshIfStale()
    }
    // Once a feed has loaded, warm its first video so the first click doesn't wait for a cold start.
    LaunchedEffect(state.tab, state.loading) {
        if (!state.loading) viewModel.prefetchFirstFeedVideo()
    }

    var query by remember { mutableStateOf("") }
    // OneTube sits slightly smaller than the rest of the app; the section scaling above the
    // NavHost applies that now, so this is already the page's final density.
    val contentDensity = LocalDensity.current

    // Signing in happens on this page: the code shows here and the tab reloads when it's approved.
    val account by accountViewModel.state.collectAsState()
    var signInStarted by remember { mutableStateOf(false) }
    var suggestionsOpen by remember { mutableStateOf(false) }
    val suggestions by viewModel.suggestions.collectAsState()
    val firstSuggestion = remember { FocusRequester() }
    // Search stays a magnifier until it's opened, so the header isn't dominated by a text box.
    var searchExpanded by remember { mutableStateOf(false) }
    var searchEditing by remember { mutableStateOf(false) }
    var collapseToSearchIcon by remember { mutableStateOf(false) }
    // The box pulls out to the right when opened and stays on screen while it shrinks back to the magnifier.
    var searchBoxShown by remember { mutableStateOf(false) }
    val searchBoxWidth by androidx.compose.animation.core.animateDpAsState(
        if (searchExpanded) 420.dp else 44.dp, tween(240), label = "searchWidth" // theme-check: ok: animation label, not shown
    )
    LaunchedEffect(searchExpanded) {
        if (searchExpanded) searchBoxShown = true else { delay(240); searchBoxShown = false }
    }
    // Scrolling down through the cards collapses the header and tab strip so more cards fit.
    var headerHidden by remember { mutableStateOf(false) }
    var focusHeaderAfterBack by remember { mutableStateOf(false) }
    val selectedTabFocus = remember { FocusRequester() }
    val searchIconFocus = remember { FocusRequester() }
    // Down from any tab should land on the first video card, not whichever card happens
    // to sit underneath that tab.
    val firstCardFocus = remember { FocusRequester() }
    var feedScrollToTopTick by remember { mutableIntStateOf(0) }
    val focusFeedFromTabs = {
        if (state.rows.isNotEmpty() || state.grid.isNotEmpty()) feedScrollToTopTick++
    }
    val tabsDownFocus = if (state.rows.isNotEmpty() || state.grid.isNotEmpty()) firstCardFocus else null
    // Down from the header should land on the tab you're actually on, not whichever tab
    // happens to sit underneath the search icon.
    val headerDownFocus = if (state.subTitle == null) selectedTabFocus else null
    // While recent searches or suggestions are showing, Down from the search buttons goes into them first.
    val searchDownFocus = if (suggestionsOpen && suggestions.isNotEmpty()) firstSuggestion else headerDownFocus
    // Kept outside the collapsing band so the tab strip doesn't jump back to the start when the
    // header is shown again.
    val tabScrollState = rememberScrollState()
    // Keep focused tabs where they are when they're already fully visible. The default
    // bring-into-view spec centres them, which used to scroll Home off-screen just for pressing
    // Up on the first card.
    val tabDensity = contentDensity
    val defaultBringIntoViewSpec = LocalBringIntoViewSpec.current
    val tabBringIntoViewSpec = remember(tabDensity, defaultBringIntoViewSpec) {
        val margin = with(tabDensity) { TAB_FADE_WIDTH.toPx() }
        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        object : BringIntoViewSpec {
            override val scrollAnimationSpec = defaultBringIntoViewSpec.scrollAnimationSpec
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                if (containerSize <= 0f) return 0f
                val end = offset + abs(size)
                return when {
                    offset < margin -> offset - margin
                    end > containerSize - margin -> end - (containerSize - margin)
                    else -> 0f
                }
            }
        }
    }

    // The tabs you've left on in Settings. Read each time you come to the page.
    val appContext = androidx.compose.ui.platform.LocalContext.current
    val tabs = remember { YouTubeSettings.visibleTabs(appContext) }
    var pinnedPlaylists by remember { mutableStateOf(YouTubeSettings.pinnedPlaylists(appContext)) }
    // Pinning or unpinning happens in the card menu; refresh the row when that closes.
    LaunchedEffect(cardMenu) {
        if (cardMenu == null) pinnedPlaylists = YouTubeSettings.pinnedPlaylists(appContext)
    }
    LaunchedEffect(tabs) {
        // A tab you've since turned off can't stay open.
        if (state.tab !in tabs) viewModel.selectTab(tabs.first())
    }
    LaunchedEffect(account.signedIn) {
        if (signInStarted && account.signedIn) {
            signInStarted = false
            viewModel.selectTab(state.tab)
        }
    }
    com.nuvio.tv.launcher.OneTubeAutoSignIn( // Signed out, the sign-in card shows straight away
        needed = account.checked && !account.signedIn && !state.signedIn && !state.loading && state.subTitle == null &&
            account.code == null && (state.tab.needsSignIn || (state.tab == YtTab.HOME && state.isEmpty)),
        code = account.code, failed = account.error != null
    ) { signInStarted = true; accountViewModel.startSignIn() }
    // The page can open before the account is known; once it turns out you're signed in, load your feed.
    LaunchedEffect(account.checked, account.signedIn) {
        if (account.checked && account.signedIn && !state.signedIn) viewModel.selectTab(state.tab)
    }
    // A sign-in that YouTube's account list didn't answer keeps the token but not the name yet.
    var nameRefreshTried by remember { mutableStateOf(false) }
    LaunchedEffect(account.checked, account.signedIn, account.accountName) {
        if (account.checked && account.signedIn && account.accountName == null && !nameRefreshTried) {
            nameRefreshTried = true
            accountViewModel.refreshAccountInfo()
        }
    }
    // An error from a card action is useful for a moment, then it should get out of the way.
    LaunchedEffect(error) {
        if (error != null) {
            delay(6000)
            viewModel.clearError()
        }
    }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val sidebarExpanded = com.nuvio.tv.LocalSidebarExpanded.current
    val openNuvioSidebar = com.nuvio.tv.LocalOpenSidebar.current
    // Room for the side menu only while it is showing, plus a small edge margin, without black bands when it's hidden.
    // The shared inset (54 dp) is narrower than the menu itself (72 dp): scaled up to the menu's width, so the
    // highlighted card, the search list and the sign-in code aren't cut off by it.
    val forkInset = com.nuvio.tv.LocalForkPageInset.current
    val menuShare = forkInset / com.nuvio.tv.ui.theme.NuvioLayout.tokens.sidebarContentOffset
    val pageStartInset = com.nuvio.tv.ui.theme.NuvioComponents.tokens.sidebar.legacyCollapsedWidth * menuShare + YouTubeEdgeInset
    val pageEndInset = YouTubeEdgeInset

    // Leaving the search behind (another tab, a card, settings) should put the magnifier back,
    // not leave a text box sitting in the header of the next page.
    fun collapseSearch() {
        keyboard?.hide()
        suggestionsOpen = false
        searchEditing = false
        searchExpanded = false
        query = ""
    }

    // Opening the side menu ends the search. Left open, the suggestions stayed up and Down from the tabs had
    // nowhere to go when you came back.
    LaunchedEffect(sidebarExpanded) {
        if (sidebarExpanded) collapseSearch()
    }

    // After the search box closes, the remote's highlight goes back to the magnifier.
    LaunchedEffect(collapseToSearchIcon, searchBoxShown) {
        if (collapseToSearchIcon && !searchBoxShown) {
            repeat(6) {
                delay(30)
                if (searchIconFocus.tryRequestFocus()) {
                    collapseToSearchIcon = false
                    return@LaunchedEffect
                }
            }
            collapseToSearchIcon = false
        }
    }

    // Back goes up from a channel, playlist or search before it leaves the page.
    BackHandler(enabled = state.subTitle == null && !suggestionsOpen && !searchExpanded && !sidebarExpanded) { openNuvioSidebar() }
    BackHandler(enabled = state.subTitle != null) {
        viewModel.back()
        // Put focus back on the tab strip so Down can enter the restored feed. Without this,
        // focus stayed on the removed channel/playlist page and the remote seemed stuck.
        headerHidden = false
        focusHeaderAfterBack = true
    }
    // Back out of a search closes the suggestions and the box together, and the highlight returns to the magnifier.
    BackHandler(enabled = suggestionsOpen || searchExpanded) {
        collapseSearch()
        collapseToSearchIcon = true
    }
    BackHandler(
        enabled = headerHidden && state.subTitle == null &&
            !suggestionsOpen && !sidebarExpanded
    ) {
        headerHidden = false
        focusHeaderAfterBack = true
    }

    LaunchedEffect(focusHeaderAfterBack, headerHidden) {
        if (focusHeaderAfterBack && !headerHidden) {
            // The header expands with an animation, so the selected tab may not be placed on
            // the first frame. Keep asking across a few frames until focus actually lands.
            repeat(8) {
                delay(30)
                if (selectedTabFocus.tryRequestFocus()) {
                    focusHeaderAfterBack = false
                    return@LaunchedEffect
                }
            }
            focusHeaderAfterBack = false
        }
    }

    CompositionLocalProvider(LocalDensity provides contentDensity) {
    Column(Modifier.fillMaxSize().padding(start = pageStartInset, end = pageEndInset, top = HEADER_TOP)) {
        // The header and tab strip share one collapsing band, so the cards get the full screen height while browsing.
        // It follows the row you're on (shown on the first), so going back up is one movement, not two.
        AnimatedVisibility(
            visible = !headerHidden,
            enter = expandVertically(tween(220)) + fadeIn(tween(160)),
            exit = shrinkVertically(tween(200)) + fadeOut(tween(120))
        ) {
            Column(Modifier.padding(bottom = 14.dp)) {
                // Search and your YouTube profile on the far right, level with the profile picture at the top of the side menu.
                Row(
                    Modifier.fillMaxWidth().height(HEADER_LINE).padding(end = CARD_EDGE - CHIP_FOCUS_GAP),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)
                ) {
                    if (!searchBoxShown) {
                        IconChip(
                            Icons.Default.Search,
                            stringResource(R.string.onetube_search),
                            searchIconFocus,
                            downFocusRequester = searchDownFocus
                        ) {
                            searchExpanded = true
                            // Open straight into typing: the field takes focus and the
                            // keyboard comes up without an extra OK press.
                            searchEditing = true
                        }
                    } else {
                        // The box is selected like any other item on the page (it's just something the arrows land on),
                        // and only starts taking text, with the keyboard, once OK is pressed on it.
                        var boxFocused by remember { mutableStateOf(false) }
                        var boxHadFocus by remember { mutableStateOf(false) }
                        var textPlaced by remember { mutableStateOf(false) }
                        // Moving across to the microphone is not leaving the search: the box closes only when focus
                        // has settled somewhere else.
                        var micFocused by remember { mutableStateOf(false) }
                        var collapseCheck by remember { mutableIntStateOf(0) }
                        LaunchedEffect(collapseCheck) {
                            if (collapseCheck > 0) {
                                delay(80)
                                // The box itself isn't focused while its text field is, so typing and "something inside
                                // has focus" count as still being in the search (the mic reports a focus loss as it appears).
                                if (!micFocused && !boxFocused && !boxHadFocus && !searchEditing) {
                                    searchExpanded = false
                                    suggestionsOpen = false
                                }
                            }
                        }
                        // The keyboard coming up can knock focus off the field without the remote moving. Only an arrow
                        // press just before the loss counts as leaving; otherwise the field takes its focus back.
                        var lastArrowAt by remember { mutableLongStateOf(0L) }
                        var reclaims by remember { mutableIntStateOf(0) }
                        var reclaimTick by remember { mutableIntStateOf(0) }
                        val voiceSearch = rememberYouTubeVoiceSearch { spoken ->
                            collapseSearch()
                            collapseToSearchIcon = true
                            viewModel.search(spoken)
                        }
                        // The field gets a focus-lost callback as it enters composition. Only
                        // leave typing mode after it has actually held focus and then lost it.
                        var hadTextFocus by remember { mutableStateOf(false) }
                        val textFocus = remember { FocusRequester() }
                        val clearFocus = remember { FocusRequester() }
                        LaunchedEffect(reclaimTick) {
                            if (reclaimTick > 0 && searchEditing) {
                                delay(40)
                                if (textFocus.tryRequestFocus()) keyboard?.show()
                            }
                        }
                        LaunchedEffect(searchEditing, textPlaced) {
                            if (searchEditing) reclaims = 0
                            if (searchEditing && textPlaced) {
                                // Focus restoration after the search icon disappears can land on the
                                // account chip. Keep asking for the field across a few frames until
                                // it actually owns focus.
                                repeat(6) {
                                    delay(30)
                                    if (textFocus.tryRequestFocus()) {
                                        keyboard?.show()
                                        return@LaunchedEffect
                                    }
                                }
                                keyboard?.show()
                            }
                        }
                        // Back out of the search: the keyboard goes, the suggestions close, and the
                        // magnifier takes its place again. The query is kept for the next time it opens.
                        BackHandler {
                            keyboard?.hide()
                            suggestionsOpen = false
                            searchEditing = false
                            searchExpanded = false
                            query = ""
                            collapseToSearchIcon = true
                        }
                        Box(
                            Modifier
                                .width(searchBoxWidth)
                                .focusRequester(searchIconFocus)
                                .clip(RoundedCornerShape(24.dp))
                                .background(CardBg)
                                .border(if (boxFocused || searchEditing) com.nuvio.tv.ui.theme.NuvioTheme.focusRing.border(com.nuvio.tv.ui.theme.NuvioTheme.spacing.xxs) else androidx.compose.foundation.BorderStroke(2.dp, Color.Transparent), RoundedCornerShape(24.dp))
                                // Down from the box goes into the suggestions when they're showing.
                                .focusProperties {
                                    if (query.isNotEmpty()) right = clearFocus
                                    if (suggestionsOpen && suggestions.isNotEmpty()) down = firstSuggestion
                                    else if (headerDownFocus != null) down = headerDownFocus
                                }
                                .onFocusChanged { focusState ->
                                    boxFocused = focusState.isFocused
                                    // Moving focus out to the page (not down into a visible suggestion list) means the
                                    // search is done: collapse it. While typing, the field itself decides (below).
                                    if (boxHadFocus && !focusState.hasFocus && !searchEditing &&
                                        !(suggestionsOpen && suggestions.isNotEmpty())
                                    ) {
                                        collapseCheck++
                                    }
                                    boxHadFocus = focusState.hasFocus
                                }
                                .clickable(
                                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                    indication = null
                                ) { searchEditing = true }
                                .padding(horizontal = 20.dp, vertical = 10.dp)
                        ) {
                            Row(
                                // Laid out at full size and revealed as the box widens, not squeezed with it.
                                Modifier.wrapContentWidth(Alignment.Start, unbounded = true).width(380.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                BasicTextField(
                                    value = query,
                                    onValueChange = {
                                        query = it
                                        viewModel.suggest(it)
                                    },
                                    singleLine = true,
                                    textStyle = TextStyle(color = Color.White, fontSize = 18.sp),
                                    cursorBrush = SolidColor(Color.White),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(onSearch = {
                                        // Close the keyboard and move on to the results.
                                        keyboard?.hide()
                                        suggestionsOpen = false
                                        searchEditing = false
                                        focusManager.moveFocus(FocusDirection.Down)
                                        viewModel.search(query)
                                        query = ""
                                    }),
                                    modifier = Modifier
                                        .weight(1f)
                                        .onPlaced { textPlaced = true }
                                        .focusRequester(textFocus)
                                        .onPreviewKeyEvent { e ->
                                            if (e.type == KeyEventType.KeyDown && (e.key == Key.DirectionDown || e.key == Key.DirectionUp ||
                                                    e.key == Key.DirectionLeft || e.key == Key.DirectionRight)
                                            ) lastArrowAt = android.os.SystemClock.uptimeMillis()
                                            false
                                        }
                                        // Only while typing: the arrows never land inside the text field by themselves.
                                        .focusProperties {
                                            canFocus = searchEditing
                                            if (suggestionsOpen && suggestions.isNotEmpty()) {
                                                down = firstSuggestion
                                            } else if (headerDownFocus != null) {
                                                down = headerDownFocus
                                            }
                                        }
                                        .onFocusChanged {
                                            if (it.isFocused) {
                                                hadTextFocus = true
                                                // Each key tapped on the on-screen keyboard can knock focus off the field and
                                                // back; only a run of failed returns counts as giving up.
                                                reclaims = 0
                                                suggestionsOpen = true
                                                viewModel.suggest(query)
                                            } else if (hadTextFocus && searchEditing) {
                                                hadTextFocus = false
                                                val moved = android.os.SystemClock.uptimeMillis() - lastArrowAt < 600
                                                if (!moved && reclaims < 3) {
                                                    // Not the remote: keep typing.
                                                    reclaims++
                                                    reclaimTick++
                                                } else {
                                                    // Focus left the box (down into the suggestions, say): done typing.
                                                    searchEditing = false
                                                    // With no suggestion list to browse, the arrows have moved on to the
                                                    // page itself, so put the magnifier back instead of leaving the box open.
                                                    if (!(suggestionsOpen && suggestions.isNotEmpty())) {
                                                        collapseCheck++
                                                    }
                                                }
                                            }
                                        },
                                    decorationBox = { inner ->
                                        if (query.isEmpty()) Text(stringResource(R.string.onetube_search), color = Color.Gray, fontSize = 18.sp)
                                        inner()
                                    }
                                )
                                if (query.isNotEmpty()) {
                                    var clearFocused by remember { mutableStateOf(false) }
                                    Box(
                                        Modifier
                                            .size(24.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (clearFocused) Color.White.copy(alpha = 0.16f)
                                                else Color.Transparent
                                            )
                                            .focusRequester(clearFocus)
                                            .onFocusChanged { clearFocused = it.isFocused }
                                            .clickable {
                                                query = ""
                                                viewModel.suggest("")
                                                if (searchEditing) {
                                                    runCatching { textFocus.requestFocus() }
                                                } else {
                                                    runCatching { searchIconFocus.requestFocus() }
                                                }
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Default.Close,
                                            contentDescription = stringResource(R.string.onetube_clear_search),
                                            tint = if (clearFocused) Color.White else Color.Gray,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                        // The microphone, in its own circle beside the box (SmartTube's search page has the same).
                        if (voiceSearch != null) {
                            IconChip(
                                Icons.Default.Mic,
                                stringResource(R.string.onetube_voice_search),
                                downFocusRequester = searchDownFocus,
                                onFocusChange = { micFocused = it; if (!it) collapseCheck++ },
                                onClick = voiceSearch
                            )
                        }
                    }
                    // Your YouTube profile picture shows who is signed in; it opens the settings, as the gear did.
                    IconChip(
                        Icons.Default.Settings,
                        stringResource(R.string.onetube_settings_title),
                        downFocusRequester = searchDownFocus,
                        pictureUrl = account.accounts.firstOrNull { it.selected }?.avatar?.takeIf { it.isNotBlank() }
                    ) {
                        collapseSearch()
                        onOpenSettings()
                    }
                }
                // The suggestions sit right under the search box, above the tabs.
                if (suggestionsOpen && suggestions.isNotEmpty()) {
                    SuggestionRow(
                        items = suggestions,
                        recent = query.isBlank(),
                        first = firstSuggestion,
                        upFocusRequester = searchIconFocus,
                        downFocusRequester = headerDownFocus ?: tabsDownFocus,
                        onPick = { text ->
                            query = text
                            suggestionsOpen = false
                            keyboard?.hide()
                            viewModel.search(text)
                        },
                        onClearHistory = {
                            viewModel.clearSearchHistory()
                            suggestionsOpen = false
                        }
                    )
                }
                // Then the tabs, or the name of the channel or playlist you're in.
                Row(
                    Modifier.fillMaxWidth().height(HEADER_LINE).padding(start = CARD_EDGE - CHIP_FOCUS_GAP),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val subTitle = state.subTitle
                    if (subTitle != null) {
                        Text(
                            subTitle,
                            color = Color.White,
                            style = androidx.compose.material3.MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(start = CHIP_FOCUS_GAP)
                        )
                    } else {
                        // With every tab switched on the strip can be wider than the TV: its edges fade where
                        // there are more tabs that way. The strip keeps its place when the header comes back.
                        CompositionLocalProvider(LocalBringIntoViewSpec provides tabBringIntoViewSpec) {
                            Row(
                                Modifier
                                    .weight(1f)
                                    .tabStripEdgeFade(tabScrollState)
                                    .horizontalScroll(tabScrollState),
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                tabs.forEach { tab ->
                                    TabChip(
                                        stringResource(tab.titleRes),
                                        selected = state.tab == tab,
                                        focusRequester = if (state.tab == tab) selectedTabFocus else null,
                                        upFocusRequester = if (suggestionsOpen && suggestions.isNotEmpty()) firstSuggestion else searchIconFocus,
                                        downFocusRequester = tabsDownFocus,
                                        onDownKey = focusFeedFromTabs,
                                        stopHeldLeft = tab == tabs.first()
                                    ) {
                                        query = ""
                                        collapseSearch()
                                        viewModel.selectTab(tab)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Playlists pinned from their card menu, so they're one press away from the top of the page.
        if (pinnedPlaylists.isNotEmpty() && state.subTitle == null) {
            LazyRow(
                Modifier.padding(start = CARD_EDGE - CHIP_FOCUS_GAP, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                item {
                    Text(stringResource(R.string.onetube_pinned), color = Color.Gray, fontSize = 14.sp)
                }
                items(pinnedPlaylists) { (id, title) ->
                    TabChip(
                        title,
                        selected = false,
                        upFocusRequester = if (!headerHidden) selectedTabFocus else null,
                        downFocusRequester = tabsDownFocus,
                        onDownKey = focusFeedFromTabs
                    ) {
                        query = ""
                        collapseSearch()
                        viewModel.openPlaylistById(id, title)
                    }
                }
            }
        }

        error?.let {
            Text(it, color = com.nuvio.tv.ui.theme.NuvioTheme.colors.Error, modifier = Modifier.padding(bottom = 8.dp).clickable { viewModel.clearError() })
        }

        // A failed sign-in used to be silent: the code screen closed and nothing said why.
        account.error?.let {
            Text(it, color = com.nuvio.tv.ui.theme.NuvioTheme.colors.Error, modifier = Modifier.padding(bottom = 8.dp))
        }

        Content(
            state = state,
            account = account,
            viewModel = viewModel,
            pageStartInset = pageStartInset,
            pageEndInset = pageEndInset,
            onPlay = { item ->
                collapseSearch()
                onPlay(item)
            },
            onSignIn = {
                signInStarted = true
                accountViewModel.startSignIn()
            },
            onCancelSignIn = {
                signInStarted = false
                accountViewModel.cancelSignIn()
            },
            // Up from the first row should land on the tab that's actually selected, not
            // whichever tab happens to sit under the card by geometry. A channel or playlist
            // has no selected tab, so there is nothing to point at then.
            tabsFocus = if (!headerHidden && state.subTitle == null) selectedTabFocus else null,
            firstCardFocus = firstCardFocus,
            feedScrollToTopTick = feedScrollToTopTick,
            onFeedRowFocused = { row -> headerHidden = row > 0 }
        )
    }
    }

    cardMenu?.let { open ->
        YouTubeItemMenuDialog(
            menu = open,
            onClose = { viewModel.closeMenu() },
            onOpenChannel = {
                open.item.channelId?.let { id ->
                    viewModel.openChannel(id, open.item.author?.takeIf { it.isNotBlank() } ?: open.item.title)
                }
                viewModel.closeMenu()
            },
            onOpenItem = {
                viewModel.open(open.item)
                viewModel.closeMenu()
            },
            onToggleSubscribe = { viewModel.menuToggleSubscribe() },
            onTogglePlaylist = { viewModel.menuTogglePlaylist(it) },
            onNewPlaylist = { viewModel.menuCreatePlaylist(it) },
            onTogglePinned = { viewModel.menuTogglePinned() },
            onDeletePlaylist = { viewModel.menuDeletePlaylist() },
            onNotInterested = { viewModel.menuNotInterested() },
            onBlockChannel = { viewModel.menuBlockChannel() },
            onRemoveFromPlaylist = { viewModel.menuRemoveFromThisPlaylist() }
        )
    }
}
