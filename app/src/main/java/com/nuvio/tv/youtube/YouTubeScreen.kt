package com.nuvio.tv.youtube

import com.nuvio.tv.mobile.MobileNuTubeChannel
import com.nuvio.tv.mobile.besideMenuPill
import com.nuvio.tv.mobile.MobileNuTubeYou
import com.nuvio.tv.mobile.MobilePullRefresh
import com.nuvio.tv.mobile.NuTubeBellButton
import com.nuvio.tv.mobile.mobileTabSwipe
import com.nuvio.tv.mobile.rememberIsMobileView
import com.nuvio.tv.ui.components.NUVIO_TAB_ROUND
import androidx.compose.ui.platform.LocalConfiguration
import com.nuvio.tv.ui.theme.NuvioTheme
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.tv.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.flow.drop
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.key
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.unit.toSize
import com.nuvio.tv.ui.screens.settings.NuTubePanel
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.nuvio.tv.R
import com.nuvio.tv.ui.util.spokenHeading
import com.nuvio.tv.ui.util.stopHeldLeft
import kotlin.math.abs
import kotlinx.coroutines.delay

internal val YtRed = NuTubeColors.Red
/** Nuvio's card colour, for nuTube's chips, rows and search box. */
internal val CardBg: Color @androidx.compose.runtime.Composable get() = com.nuvio.tv.ui.theme.NuvioTheme.colors.BackgroundCard
/** Small edge margin for the page; with [CARD_EDGE], what every page keeps beside the side menu (PAGE_START_MARGIN). */
private val YouTubeEdgeInset = 12.dp

/** One header line: Search, the tabs, then the profile. */
internal val HEADER_LINE = 52.dp

/** Space above the header. */
internal val HEADER_TOP = 20.dp

/** Space between the header and the cards. */
internal val HEADER_GAP = 12.dp

/** What [HEADER_LINE] has free under its round buttons and search box. */
internal val HEADER_LINE_SLACK = 4.dp

/** How far down a channel's picture reaches: past its header, fading out behind the first row's name. */
private val CHANNEL_BACKDROP_HEIGHT = 340.dp

/**
 * The YouTube page: its own section in the side menu, laid out like the YouTube app: feeds along
 * the top, then rows or a grid. Videos play in Nuvio's own player via [onPlay]; nothing here feeds
 * Home or Continue Watching.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun YouTubeScreen(
    onPlay: (YtItem) -> Unit,
    onPlayId: (videoId: String, title: String, picture: String?) -> Unit,
    onDownloads: () -> Unit,
    viewModel: YouTubeViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsState()
    val error by viewModel.error.collectAsState()
    val cardMenu by viewModel.menu.collectAsState()
    val searchFilterFocus = remember { FocusRequester() }
    // Links, search results and Open Channel on a saved video in Downloads come here.
    LaunchedEffect(viewModel) {
        NuTubeLinks.pending.collect { link ->
            if (link == null) return@collect
            NuTubeLinks.pending.value = null
            viewModel.openLink(link, onPlay, onPlayId)
        }
    }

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
    // Coming back to nuTube from another tab should refresh it too, if it has gone stale.
    LaunchedEffect(Unit) {
        viewModel.ensureLoaded()
        viewModel.refreshIfStale()
        viewModel.refreshAfterWatching() // Fork: back from the player
    }
    // Once a feed has loaded, warm its first video so the first click doesn't wait for a cold start.
    LaunchedEffect(state.tab, state.loading) {
        if (!state.loading) viewModel.prefetchFirstFeedVideo()
    }

    // nuTube sits slightly smaller than the rest of the app; the section scaling above the
    // NavHost applies that now, so this is already the page's final density.
    val contentDensity = LocalDensity.current

    // Signing in happens on this page: the code shows here and the tab reloads when it's approved.
    val account by accountViewModel.state.collectAsState()
    var signInStarted by remember { mutableStateOf(false) }
    val search = remember { NuTubeSearchState() }
    val suggestions by viewModel.suggestions.collectAsState()
    // Below the first row of cards: the lines under the header (Pinned, a search's filters) make way for more cards.
    // The header itself always stays.
    var scrolledDown by remember { mutableStateOf(false) }
    var focusHeaderAfterBack by remember { mutableStateOf(false) }
    val selectedTabFocus = remember { FocusRequester() }
    // Down from any tab should land on the first video card, not whichever card happens
    // to sit underneath that tab.
    val firstCardFocus = remember { FocusRequester() }
    var feedScrollToTopTick by remember { mutableIntStateOf(0) }
    val focusFeedFromTabs = {
        if (state.rows.isNotEmpty() || state.grid.isNotEmpty()) feedScrollToTopTick++
    }
    val tabsDownFocus = if (state.rows.isNotEmpty() || state.grid.isNotEmpty()) firstCardFocus else null
    val channelHeaderFocus = remember { FocusRequester() } // the channel header's first button
    // Down from Search and the profile goes to a channel's buttons, else to the cards (the tabs are on the same line).
    val headerDownFocus = if (state.channel != null) channelHeaderFocus else tabsDownFocus
    // While recent searches or suggestions are showing, Down from the search buttons goes into them first.
    val searchDownFocus = search.downFocus(suggestions, headerDownFocus)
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
    var tabs by remember { mutableStateOf(YouTubeSettings.visibleTabs(appContext)) }
    // Holding a tab hides it (YouTubeTabHide.kt); the highlight then goes to the tab you're on.
    var tabHidden by remember { mutableIntStateOf(0) }
    // Hold OK on a tab: its menu (Move, Hide), and the tab being moved (YouTubeTabMenu.kt).
    var tabMenu by remember { mutableStateOf<YtTab?>(null) }
    val tabMove = com.nuvio.tv.ui.components.rememberAppMoveState()
    tabMenu?.let { menuTab ->
        YouTubeTabMenu(
            tab = menuTab,
            showing = tabs,
            move = tabMove,
            onHidden = { tabs = it; tabHidden++ },
            onDismiss = { tabMenu = null }
        )
    }
    LaunchedEffect(tabHidden) { if (tabHidden > 0) focusSoon(selectedTabFocus) }
    var pinnedPlaylists by remember { mutableStateOf(YouTubeSettings.pinnedPlaylists(appContext)) }
    // Fork: channels pinned from their page's header share the line (NuTubePins.kt); hold OK on one to unpin it.
    val pinnedChannels = remember(NuTubePinnedChannels.changes) { NuTubePinnedChannels.all(appContext) }
    var unpinChannel by remember { mutableStateOf<NuTubePinnedChannels.Pin?>(null) }
    // The Pinned line sits between the tabs and the rows: Down from a tab and Up from the first row stop there.
    // (Down used to jump past it to the rows, so pinned playlists couldn't be reached with the remote.)
    val pinnedShown = (pinnedPlaylists.isNotEmpty() || pinnedChannels.isNotEmpty()) && state.subTitle == null
    val pinnedFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    val libraryShown = state.tab == YtTab.LIBRARY && state.subTitle == null && state.signedIn
    val libraryFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    unpinChannel?.let { pin ->
        com.nuvio.tv.ui.components.NuvioMenuDialog(title = pin.name, onDismiss = { unpinChannel = null }) {
            com.nuvio.tv.ui.components.NuvioMenuRow(stringResource(R.string.nutube_pinned_unpin), onClick = {
                NuTubePinnedChannels.unpin(appContext, pin.id)
                unpinChannel = null
            })
        }
    }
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
    com.nuvio.tv.launcher.NuTubeAutoSignIn( // Signed out, the sign-in card shows straight away
        needed = account.checked && !account.signedIn && !state.signedIn && !state.loading && state.subTitle == null &&
            account.code == null && (state.tab.needsSignIn || (state.tab == YtTab.HOME && state.isEmpty)),
        code = account.code, failed = account.error != null
    ) { signInStarted = true; accountViewModel.startSignIn() }
    // The page can open before the account is known; once it turns out you're signed in, load your feed.
    LaunchedEffect(account.checked, account.signedIn) {
        if (account.checked && account.signedIn && !state.signedIn && state.subTitle == null) viewModel.selectTab(state.tab)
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
    val sidebarExpanded = com.nuvio.tv.LocalSidebarExpanded.current
    val openNuvioSidebar = com.nuvio.tv.LocalOpenSidebar.current
    // Room for the side menu only while it is showing, plus a small edge margin, without black bands when it's hidden.
    // An upright phone's pictures reach both edges (mobile/MobileNuTubeFeed.kt).
    val upright = rememberIsMobileView()
    val pageStartInset = if (upright) 0.dp else com.nuvio.tv.LocalForkPageInset.current + YouTubeEdgeInset
    val pageEndInset = if (upright) 0.dp else YouTubeEdgeInset
    var phoneTopTick by remember { mutableIntStateOf(0) }
    // New videos after a pull: the page shows them, not the one it stood at.
    LaunchedEffect(viewModel) { viewModel.refreshedAt.drop(1).collect { phoneTopTick++ } }

    // Leaving the search behind (another tab, a card, settings) should put the magnifier back,
    // not leave a text box sitting in the header of the next page.
    fun collapseSearch() {
        keyboard?.hide()
        search.collapse()
    }

    // Back goes up from a channel, playlist or search before it leaves the page.
    BackHandler(enabled = state.subTitle == null && !search.suggestionsOpen && !search.expanded && !sidebarExpanded) { openNuvioSidebar() }
    com.nuvio.tv.mobile.MobileInnerPage(state.subTitle != null, beside = upright)
    val lineStart = if (com.nuvio.tv.mobile.LocalBackInTopLine.current) com.nuvio.tv.mobile.BACK_IN_LINE else CARD_EDGE - CHIP_FOCUS_GAP
    BackHandler(enabled = state.subTitle != null) {
        viewModel.back()
        // Back onto the card that opened the page (it's highlighted by the feed); otherwise put focus back on the tab
        // strip so Down can enter the restored feed. Without either, focus stayed on the removed page.
        if (viewModel.refocusKey.value == null) {
            scrolledDown = false
            focusHeaderAfterBack = true
        }
    }
    BackHandler(
        enabled = scrolledDown && state.subTitle == null &&
            !search.suggestionsOpen && !sidebarExpanded
    ) {
        scrolledDown = false
        focusHeaderAfterBack = true
    }

    LaunchedEffect(focusHeaderAfterBack) {
        if (focusHeaderAfterBack) {
            // Coming back from a channel the tabs are only just being placed. Keep asking across a few frames
            // until focus actually lands.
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

    // Fork: a channel's page opens at its top, wherever the row it was opened from was.
    LaunchedEffect(state.channel?.id) { if (state.channel != null) scrolledDown = false }
    val channelPicture = remember(state.channel?.id) { com.nuvio.tv.mobile.ChannelPictureScroll() }
    CompositionLocalProvider(LocalDensity provides contentDensity, com.nuvio.tv.mobile.LocalChannelPictureScroll provides channelPicture) {
    Box(Modifier.fillMaxSize()) {
    if (upright && !search.expanded && !search.shown) com.nuvio.tv.mobile.MobileChannelPicture(state, channelPicture) // Recent searches show there
    // Fork: a channel's picture, behind the whole top of its page (NuTubeChannelPage.kt).
    if (state.channel != null && !upright) NuTubeChannelBackdrop(state, shown = !scrolledDown, height = CHANNEL_BACKDROP_HEIGHT)
    Column(Modifier.fillMaxSize().stopHeldLeft().padding(start = pageStartInset, end = pageEndInset, top = if (upright) CHIP_FOCUS_GAP else HEADER_TOP)) {
        Column(Modifier.padding(bottom = HEADER_GAP).onFocusChanged { if (it.hasFocus) scrolledDown = false }) {
            // One line: Search, the tabs (only they scroll), then your YouTube profile on the far right.
            Row(
                Modifier.fillMaxWidth().besideMenuPill(HEADER_TOP).height(HEADER_LINE).padding(start = lineStart, end = CARD_EDGE - CHIP_FOCUS_GAP),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)
            ) {
                val searchBox = @Composable {
                    // Upright it opens over the whole line, with room for the microphone.
                    val width = if (upright) LocalConfiguration.current.screenWidthDp.dp - lineStart - CARD_EDGE - CHIP_FOCUS_GAP - NUVIO_TAB_ROUND - 12.dp else SEARCH_WIDTH
                    NuTubeSearchBox(search, suggestions, headerDownFocus, viewModel::suggest, viewModel::search, openWidth = width)
                }
                // Upright, as in the YouTube app: the tabs first, then Search and your profile, which make way for the search box.
                val searching = upright && (search.expanded || search.shown)
                if (!upright) searchBox()
                // The tabs, or the name of the channel or playlist you're in.
                if (!searching) Row(Modifier.weight(1f).fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
                    val subTitle = state.subTitle
                    if (subTitle != null && state.channel != null) {
                        // A channel's name is in its header, under this line.
                        androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                    } else if (subTitle != null) {
                        Text(
                            subTitle,
                            color = NuvioTheme.colors.TextPrimary,
                            style = androidx.tv.material3.MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.spokenHeading().weight(1f).padding(start = CHIP_FOCUS_GAP)
                        )
                    } else {
                        // With every tab switched on the strip can be wider than the TV: its edges fade where
                        // there are more tabs that way. The strip keeps its place when the header comes back.
                        CompositionLocalProvider(LocalBringIntoViewSpec provides tabBringIntoViewSpec) {
                            Row(
                                Modifier
                                    .weight(1f)
                                    // The whole line's height: the fade draws on its own layer, which cuts off a focused tab's lift.
                                    .fillMaxHeight()
                                    .tabStripEdgeFade(tabScrollState)
                                    .horizontalScroll(tabScrollState)
                                    // Left and Right go through the tabs, also those scrolled out of sight, before leaving the strip.
                                    .focusGroup()
                                    // Room for a focused tab to lift without its sides being cut off.
                                    .padding(horizontal = if (upright) CHIP_FOCUS_GAP else com.nuvio.tv.ui.components.NUVIO_TAB_LIFT_ROOM),
                                // Nuvio's tab spacing (ui/components/NuvioTabs.kt), as on Library.
                                horizontalArrangement = Arrangement.spacedBy(com.nuvio.tv.ui.theme.NuvioTheme.spacing.md),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // Keyed, so a tab being moved keeps the focus as it changes places.
                                tabs.forEach { tab -> androidx.compose.runtime.key(tab) {
                                    TabChip(
                                        stringResource(tab.titleRes),
                                        selected = state.tab == tab,
                                        focusRequester = if (state.tab == tab) selectedTabFocus else null,
                                        upFocusRequester = search.iconFocus,
                                        downFocusRequester = tabsDownFocus,
                                        onDownKey = if (pinnedShown || libraryShown) ({ runCatching { (if (pinnedShown) pinnedFocus else libraryFocus).requestFocus() }; Unit }) else focusFeedFromTabs,
                                        onLongClick = { tabMenu = tab },
                                        modifier = Modifier.youTubeTabCarried(tab, tabs, tabMove) { tabs = it }
                                    ) {
                                        if (tabMove.placeAt(tab.name, tabs.map { it.name })) return@TabChip
                                        collapseSearch()
                                        if (upright && state.tab == tab && !state.isEmpty) phoneTopTick++ else viewModel.selectTab(tab)
                                    }
                                } }
                            }
                        }
                    }
                }
                if (upright) searchBox()
                if (upright && !searching && account.signedIn && state.subTitle == null) NuTubeBellButton(viewModel, ::collapseSearch)
                // Your YouTube profile picture shows who is signed in; the quick settings open round it.
                val profilePicture = account.accounts.firstOrNull { it.selected }?.avatar?.takeIf { it.isNotBlank() }
                // Upright it opens the You page, whose line has the gear for the settings.
                val opensYou = upright && account.signedIn && !state.isYou
                LaunchedEffect(account.accountName) { viewModel.likes.use(account.accountName) }
                var settingsOpen by remember { mutableStateOf(false) }
                var profileBounds by remember { mutableStateOf(Rect.Zero) }
                val ringRoom = with(contentDensity) { CHIP_FOCUS_GAP.toPx() }
                if (!searching) IconChip(
                    Icons.Default.Settings,
                    stringResource(if (opensYou) R.string.nutube_you else R.string.nutube_settings_title),
                    downFocusRequester = searchDownFocus,
                    pictureUrl = profilePicture.takeIf { !(upright && state.isYou) },
                    modifier = Modifier.onGloballyPositioned { profileBounds = Rect(it.positionOnScreen(), it.size.toSize()).deflate(ringRoom) }
                ) {
                    collapseSearch()
                    if (opensYou) viewModel.openYours(YtYours.YOU) else settingsOpen = true
                }
                if (settingsOpen) NuTubePanel(profileBounds, profilePicture, accountViewModel, viewModel) { settingsOpen = false }
            }
            // The suggestions sit right under the search box, above the tabs.
            NuTubeSearchSuggestions(search, suggestions, headerDownFocus ?: tabsDownFocus, viewModel::search, viewModel::clearSearchHistory)
        }

        // Channels and playlists you've pinned, one press away from the top of the page.
        val pinnedLine = @Composable {
            NuTubePinnedLine(
                channels = pinnedChannels,
                playlists = pinnedPlaylists,
                firstFocus = pinnedFocus,
                upFocus = selectedTabFocus,
                downFocus = if (libraryShown) libraryFocus else tabsDownFocus,
                onDown = if (libraryShown) ({ runCatching { libraryFocus.requestFocus() }; Unit }) else focusFeedFromTabs,
                onUnpinChannel = { unpinChannel = it },
                onOpenChannel = { collapseSearch(); viewModel.openChannel(it.id, it.name) },
                onOpenPlaylist = { id, title -> collapseSearch(); viewModel.openPlaylistById(id, title) }
            )
        }
        if (!upright) LineUnderHeader(pinnedShown && !scrolledDown, pinnedLine)
        // The Library's own lists, whole.
        if (!upright) LineUnderHeader(libraryShown && !scrolledDown) {
            NuTubeLibraryLine(libraryFocus, if (pinnedShown) pinnedFocus else selectedTabFocus, if (state.isEmpty) null else firstCardFocus, onDownloads) { collapseSearch(); viewModel.openYours(it) }
        }

        // A search's filter chips, as YouTube has them. Picking one swaps the results in place.
        state.search?.let { found -> LineUnderHeader(!scrolledDown) {
            SearchFilterChips(found.filter, searchFilterFocus, search.iconFocus, if (state.isEmpty) null else firstCardFocus, viewModel::setSearchFilter)
        } }

        error?.let {
            Text(it, color = com.nuvio.tv.ui.theme.NuvioTheme.colors.Error, modifier = Modifier.padding(start = CARD_EDGE, bottom = 8.dp).clickable { viewModel.clearError() })
        }

        // A failed sign-in used to be silent: the code screen closed and nothing said why.
        account.error?.let {
            Text(it, color = com.nuvio.tv.ui.theme.NuvioTheme.colors.Error, modifier = Modifier.padding(start = CARD_EDGE, bottom = 8.dp))
        }

        // Phone: a swipe sideways goes to the tab beside this one, also on a channel's page.
        val channelTabs = state.channel?.allTabs.orEmpty()
        val swipe = if (state.subTitle == null) Modifier.mobileTabSwipe(tabs.indexOf(state.tab), tabs.size) { collapseSearch(); viewModel.selectTab(tabs[it]) }
            else Modifier.mobileTabSwipe(channelTabs.indexOf(state.channel?.tab), channelTabs.size) { viewModel.selectChannelTab(channelTabs[it]) }
        val refreshing by viewModel.refreshing.collectAsState()
        MobilePullRefresh(refreshing, viewModel::pullRefresh, Modifier.fillMaxSize().then(swipe)) { Content(
            page = state,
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
            onCheckSignIn = accountViewModel::checkSignIn,
            onCancelSignIn = {
                signInStarted = false
                accountViewModel.cancelSignIn()
            },
            // Up from the first row should land on the tab that's actually selected, not
            // whichever tab happens to sit under the card by geometry. A channel or playlist
            // has no selected tab, so there is nothing to point at then.
            tabsFocus = if (state.subTitle == null) (if (libraryShown && !scrolledDown) libraryFocus else if (pinnedShown && !scrolledDown) pinnedFocus else selectedTabFocus)
                else if (state.search != null) searchFilterFocus
                else if (state.channel != null) channelHeaderFocus else null, // Fork: Up to the channel's buttons
            firstCardFocus = firstCardFocus,
            feedScrollToTopTick = feedScrollToTopTick,
            onFeedRowFocused = { row -> scrolledDown = row > 0 },
            // Fork: a channel's header is the first thing in its list, so it scrolls with the rows.
            phoneTopTick = phoneTopTick,
            header = if (upright && state.isYou && account.signedIn) {
                { MobileNuTubeYou(account.accounts.firstOrNull { it.selected }?.avatar, account.accountName, onDownloads) }
            } else if (upright) state.channel?.let { { MobileNuTubeChannel(it, viewModel) } } ?: pinnedLine.takeIf { pinnedShown } else state.channel?.let { channel ->
                {
                    // Up from its buttons goes to Search, as from the tabs: the list keeps the focus otherwise.
                    Box(Modifier.focusProperties { up = search.iconFocus }) {
                        NuTubeChannelHeader(channel, state, viewModel, pageStartInset + pageEndInset, channelHeaderFocus) { item -> collapseSearch(); onPlay(item) }
                    }
                }
            }
        ) }
    }
    } // Box (channel backdrop)
    }

    YouTubePageOverlays(viewModel, onPlay)
}

/** A line between the header and the cards, which slides away while you browse further down. */
@Composable
private fun LineUnderHeader(shown: Boolean, content: @Composable () -> Unit) = AnimatedVisibility(
    visible = shown,
    enter = expandVertically(tween(220)) + fadeIn(tween(160)),
    exit = shrinkVertically(tween(200)) + fadeOut(tween(120))
) { content() }
