@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.sports

import com.nuvio.tv.ui.components.nuvioRowLook
import com.nuvio.tv.ui.components.rowEdgeFade
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.structuralEqualityPolicy
import com.nuvio.tv.livetv.ondemand.query
import com.nuvio.tv.ui.discover.labelRes
import com.nuvio.tv.ui.theme.NuvioColors

import com.nuvio.tv.R
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.SettingsInputAntenna
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.livetv.ui.LiveTextField
import com.nuvio.tv.livetv.ui.formatClock
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.datePattern
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import androidx.compose.ui.input.key.key
import androidx.compose.ui.semantics.Role
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun SportsHub(
    preparedPage: androidx.compose.runtime.State<SportsPageSet?>,
    events: androidx.compose.runtime.State<List<SportsEvent>>,
    rowsState: androidx.compose.foundation.lazy.LazyListState,
    rowState: (String, Int) -> androidx.compose.foundation.lazy.LazyListState,
    lastRowFocus: String?,
    onRowFocus: (String) -> Unit,
    rowsReturning: Boolean,
    onRowsReturned: () -> Unit,
    /** The top bar's first button (Left from the page's left edge comes up to it). */
    firstChip: FocusRequester,
    /** The top bar's button for the page you're on (Back comes up to it). */
    pageChip: FocusRequester,
    /** The top bar has the highlight. */
    topBarFocused: Boolean,
    /** Back on any Sports page: the highlight goes up to that page's button first. */
    onBackToTop: () -> Unit,
    onTopBarFocus: (Boolean) -> Unit,
    matches: Map<String, List<ChannelMatch>>,
    follows: SportsFollows,
    settings: SportsSettings,
    now: Long,
    use24h: Boolean,
    loading: Boolean,
    matching: Boolean,
    problem: String?,
    updateNote: String?,
    hasChannels: Boolean,
    videoOn: Boolean,
    playingKey: String?,
    day: Int,
    onDay: (Int) -> Unit,
    chip: String?,
    onChip: (String) -> Unit,
    allSportPick: String?,
    onAllSportPick: (String?) -> Unit,
    leaguePick: String?,
    onLeaguePick: (String?) -> Unit,
    hubFocus: androidx.compose.runtime.State<String?>,
    listState: androidx.compose.foundation.lazy.LazyListState,
    requesterFor: (String) -> FocusRequester,
    returnTo: String?,
    onReturned: () -> Unit,
    videoSlot: @Composable (Modifier) -> Unit,
    viewModel: SportsViewModel,
    onOpen: (SportsEvent) -> Unit,
    onQuickWatch: (SportsEvent) -> Unit,
    onGameHold: (SportsEvent) -> Unit,
    onPick: () -> Unit,
    onOpenMultiview: () -> Unit,
    onWatchChannel: (LiveChannel) -> Unit
) {
    // Back opens the side menu first, like the guide and On Demand (it used to go straight to
    // Home). With the menu open, Back is left to the app. A game page, Pick Your Teams and the
    // pop-ups handle Back themselves first.
    val openSidebar = com.nuvio.tv.LocalOpenSidebar.current
    val sidebarOpen = com.nuvio.tv.LocalSidebarExpanded.current
    val context = androidx.compose.ui.platform.LocalContext.current

    // ---- what this day holds
    // A league from the top bar: that league's whole week (yesterday to a week ahead), by date.
    val pinnedChip = chip?.takeIf { it.startsWith(CHIP_LEAGUE) }
    val followedSports = remember(follows, settings) { SportsRows.followedSports(follows, SportsCatalog.sportsOrder(settings)) }
    val sportChip = chip?.takeIf { it.startsWith(CHIP_SPORT) }
    // Picking a filter puts the highlight on the page: All Events' first game (the first one on
    // now), My Sports' big card.
    var contentJump by remember { mutableIntStateOf(0) }
    val pickChip: (String) -> Unit = { c -> onChip(c); contentJump++ }
    val dayTabReqs = remember { HashMap<Int, FocusRequester>() }
    // The day tabs' row: kept so the day you're on is on screen whenever the row isn't in use
    // (Up from the buttons below goes to it; a day scrolled off the row can't be reached).
    val tabsState = rememberLazyListState(initialFirstVisibleItemIndex = SportsRepository.DAYS_BACK - 1)
    val tabsScope = androidx.compose.runtime.rememberCoroutineScope()
    fun showPickedDay() {
        val i = (day + SportsRepository.DAYS_BACK - 1).coerceAtLeast(0)
        tabsScope.launch { runCatching { tabsState.scrollToItem(i) } }
    }
    LaunchedEffect(day) { showPickedDay() }
    fun dayTabReq(offset: Int) = dayTabReqs.getOrPut(offset) { FocusRequester() }
    // Day tabs that are on the row right now (a requester must be attached before focus goes to it).
    val composedDays = remember { HashSet<Int>() }
    val effectiveChip = when {
        // League buttons and Live were folded into My Teams' rows and All Events: saved ones go home.
        pinnedChip != null || chip == CHIP_LIVE -> if (follows.isEmpty) CHIP_ALL else CHIP_MINE
        sportChip != null && followedSports.none { CHIP_SPORT + it.name == sportChip } -> if (follows.isEmpty) CHIP_ALL else CHIP_MINE
        // Old saved filters (a sport's name on its own, from before): My Teams.
        chip != null && Sport.entries.any { it.name == chip } -> if (follows.isEmpty) CHIP_ALL else CHIP_MINE
        else -> chip ?: if (follows.isEmpty) CHIP_ALL else CHIP_MINE
    }
    // Which leagues are kept fresh follows what the page shows: every league, or just yours.
    LaunchedEffect(effectiveChip) { viewModel.repo.setViewScope(effectiveChip != CHIP_MINE) }
    val rowsSport: Sport? = effectiveChip.takeIf { it.startsWith(CHIP_SPORT) }?.let { c -> followedSports.firstOrNull { CHIP_SPORT + it.name == c } }
    val rowsPage = effectiveChip == CHIP_MINE || rowsSport != null
    // On every Sports page, the first Back takes the highlight up to the top (the page's own
    // button in the top bar); the next opens the menu.
    val topBarState = rememberLazyListState()
    val topBarScope = androidx.compose.runtime.rememberCoroutineScope()
    BackHandler(enabled = !sidebarOpen) {
        if (topBarFocused) { openSidebar(); return@BackHandler }
        topBarScope.launch {
            // The page's button scrolled off the bar's end (a sport far along): bring it back first.
            val key: Any = effectiveChip
            val index = when (effectiveChip) {
                CHIP_MINE -> 0
                CHIP_ALL -> 1
                CHIP_TABLES -> 2
                CHIP_NETWORKS -> 3
                else -> followedSports.indexOfFirst { CHIP_SPORT + it.name == effectiveChip }.takeIf { it >= 0 && followedSports.size > 1 }?.plus(5)
            }
            if (index != null && topBarState.layoutInfo.visibleItemsInfo.none { it.key == key }) {
                runCatching { topBarState.scrollToItem(index) }
            }
            onBackToTop()
        }
    }
    val leagueView = effectiveChip.takeIf { it.startsWith(CHIP_LEAGUE) }?.removePrefix(CHIP_LEAGUE)
    // Days before yesterday: their games are fetched when you open one.
    LaunchedEffect(day) { if (day < -1) viewModel.repo.wantPast() }
    // All Events only: narrow the day to one sport (the sport row under the days; kept by the screen above).
    // The day's games, sections and My Teams' rows: built by the view model in the background
    // (they used to be worked out here while the screen drew, every 15 seconds and every score).
    val pageQuery = SportsPageQuery(day, effectiveChip, allSportPick, rowsSport, leaguePick)
    androidx.compose.runtime.SideEffect { viewModel.setPageQuery(pageQuery) }
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val latestPage by remember(preparedPage, profile, pageQuery) {
        derivedStateOf(structuralEqualityPolicy()) {
            preparedPage.value?.takeIf { it.profile == profile }?.let { it.pages[pageQuery] ?: it.current }
        }
    }
    val pageData = sportsPageFor(pageQuery, latestPage)
    val pageReady = pageData != null
    // A league page: its league is asked for straight away, and until its games have been read the page shows that it is
    // loading, not that there are no games (20 seconds at most).
    val readyLeagues by viewModel.repo.readyLeagues.collectAsStateWithLifecycle()
    LaunchedEffect(leaguePick) { viewModel.repo.focusLeague(leaguePick) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { viewModel.repo.focusLeague(null) } }
    var leagueWaitOver by remember(leaguePick) { mutableStateOf(false) }
    LaunchedEffect(leaguePick) { kotlinx.coroutines.delay(20_000); leagueWaitOver = true }
    val leaguePending = !leagueWaitOver && pageData?.league?.let { !viewModel.repo.leagueSettled(it, readyLeagues) } == true
    val dayEvents = pageData?.dayEvents.orEmpty()
    // Keep the sport buttons attached while picking one of them; only the games wait. Their
    // choices don't depend on allSportPick, and a different day's choices must not carry over.
    val sportChoices = latestPage?.takeIf { it.query.copy(allSportPick = allSportPick, leaguePick = leaguePick) == pageQuery }
    // The league row's buttons: kept attached while picking one of them (only the games wait).
    val leagueChoices = latestPage?.takeIf { it.query.copy(leaguePick = leaguePick) == pageQuery }?.sportLeagues.orEmpty()
    val allSports = sportChoices?.allSports.orEmpty()
    val allSport = allSportPick?.takeIf { p -> allSports.any { it.name == p } }
    val sections = pageData?.sections ?: remember {
        DaySections(emptyList(), emptyList(), emptyList(), emptyList(), 0)
    }
    val columns = if (videoOn) 1 else 2

    // All Events: a bar above the games says how many leagues show (and how many you've hidden);
    // OK on it opens the list to turn leagues on and off.
    var leaguesOpen by remember { mutableStateOf(false) }
    var leaguesClosed by remember { mutableIntStateOf(0) }
    val leaguesBarReq = remember { FocusRequester() }
    val leaguesLine = remember(settings, follows) {
        val mine = viewModel.repo.followedLeagueIds(follows)
        val region = SportsCatalog.regionOf(settings)
        val on = viewModel.repo.activeLeagues(settings, follows).size
        val off = SportsCatalog.all.count { region in it.regions && !SportsCatalog.shown(it, settings) && it.id !in mine }
        sportsText(R.string.sportsui_leagues_shown, on) + (if (off > 0) "  ·  " + sportsText(R.string.sportsui_leagues_hidden, off) else "")
    }
    LaunchedEffect(leaguesClosed) {
        if (leaguesClosed == 0) return@LaunchedEffect
        requestSportsFocus(leaguesBarReq)
    }

    val windowInUse by viewModel.windowInUse.collectAsStateWithLifecycle()
    val firstContent = remember { FocusRequester() }
    var focusedOnce by remember { mutableStateOf(false) }
    val hasContent = sections.live.isNotEmpty() || sections.upcoming.isNotEmpty() || sections.finished.isNotEmpty() || sections.weekLong.isNotEmpty()
    var handledContentJump by remember { mutableIntStateOf(0) }
    LaunchedEffect(contentJump, hasContent, day, effectiveChip, pageReady, rowsPage) {
        if (rowsPage) {
            handledContentJump = contentJump
            return@LaunchedEffect
        }
        val jump = contentJump != handledContentJump
        if (!pageReady || (focusedOnce && !jump)) return@LaunchedEffect
        val back = if (jump) null else returnTo?.let { requesterFor(it) }
        val destination = if (hasContent) firstContent else firstChip
        if (requestSportsFocus(back, destination) || requestSportsFocus(firstChip)) {
        handledContentJump = contentJump
        focusedOnce = true
            if (!jump) onReturned()
        }
    }
    val status: String? = problem
    val statusLine: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit = {
        // Top corner: a spinner while your channels are being searched for games; gone when done.
        if (matching) {
            Row(
                Modifier.align(Alignment.TopEnd).padding(end = com.nuvio.tv.mobile.mobileDp(32.dp, 12.dp), top = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                com.nuvio.tv.livetv.ui.LoadingSpinner()
                Spacer(Modifier.width(8.dp))
                LiveText(sportsText(R.string.sportsui_finding_channels_today), color = SportsLook.Dim, size = SportsType.Small, weight = FontWeight.Bold)
            }
        }
        // Not while channels are being searched for (that line is in the same corner).
        if (!matching && updateNote != null) {
            Row(
                Modifier.align(Alignment.TopEnd).padding(end = 32.dp, top = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LiveText(updateNote, color = SportsLook.Dim, size = SportsType.Small, weight = FontWeight.Bold)
            }
        }
        status?.let {
            LiveText(it, color = NuvioTheme.colors.Error, size = SportsType.Tiny, modifier = Modifier.align(Alignment.BottomEnd).padding(end = com.nuvio.tv.mobile.mobileDp(32.dp, 12.dp), bottom = 8.dp))
        }
    }
    // The days (or the league's name): under the top bar on All Events and league pages.
    val dayBar: @Composable (Modifier) -> Unit = { dm ->
        val lv = leagueView?.let { SportsCatalog.league(it) }
        if (lv != null) {
            LiveText(sportsText(R.string.sportsui_league_next_7, lv.name), color = SportsLook.Dim, size = SportsType.Small, weight = FontWeight.Bold, modifier = dm.padding(start = 4.dp, top = SportsSpace.RowPad, bottom = SportsSpace.RowPad))
        } else {
            // A week back to a week ahead; opens on Yesterday and Today, and scrolls.
            val dayFmt = remember { SimpleDateFormat("EEE d", Locale.getDefault()) }
            LazyRow(
                dm
                    .rowEdgeFade(tabsState)
                    .onFocusChanged { if (!it.hasFocus) showPickedDay() }
                    .keepFocusWhileHeld(vertical = false)
                    // Coming in from above or below lands on the day you're on, not whichever tab
                    // happens to sit closest (that was two days ahead of Today).
                    .focusProperties { enter = { if (day in composedDays) dayTabReq(day) else FocusRequester.Default } }
                    .focusGroup(),
                state = tabsState,
                horizontalArrangement = Arrangement.spacedBy(com.nuvio.tv.ui.theme.NuvioTheme.spacing.md),
                verticalAlignment = Alignment.CenterVertically,
                contentPadding = PaddingValues(horizontal = com.nuvio.tv.ui.components.NUVIO_TAB_LIFT_ROOM, vertical = SportsSpace.RowPad)
            ) {
                items((-SportsRepository.DAYS_BACK..SportsRepository.DAYS_AHEAD).toList(), key = { it }) { offset ->
                    val label = when (offset) {
                        -1 -> sportsText(R.string.sportsui_yesterday)
                        0 -> sportsText(R.string.sportsui_today)
                        1 -> sportsText(R.string.sportsui_tomorrow)
                        else -> dayFmt.format(Date(viewModel.repo.dayStart(offset) + 12 * 3_600_000L))
                    }
                    DisposableEffect(offset) { composedDays += offset; onDispose { composedDays -= offset } }
                    DayTab(label, selected = day == offset, modifier = Modifier.focusRequester(dayTabReq(offset)), onClick = { onDay(offset); focusedOnce = true })
                }
            }
        }
    }
    val sportBar: @Composable () -> Unit = {
        if (effectiveChip == CHIP_ALL && leagueView == null && allSports.isNotEmpty()) {
            Spacer(Modifier.height(SportsSpace.RowGap))
            val chipRow = rememberLazyListState()
            LazyRow(
                Modifier.fillMaxWidth().rowEdgeFade(chipRow).keepFocusWhileHeld(vertical = false),
                state = chipRow,
                horizontalArrangement = Arrangement.spacedBy(com.nuvio.tv.ui.theme.NuvioTheme.spacing.md),
                verticalAlignment = Alignment.CenterVertically,
                contentPadding = PaddingValues(horizontal = com.nuvio.tv.ui.components.NUVIO_TAB_LIFT_ROOM, vertical = SportsSpace.RowPad)
            ) {
                item(key = "sport_all") { FilterIcon("▦", stringResource(R.string.sportsui_all), allSport == null, withLabel = true) { onAllSportPick(null); contentJump++ } }
                items(allSports, key = { "sport_" + it.name }) { sp ->
                    FilterIcon(sp.icon, stringResource(sp.labelRes), allSport == sp.name, withLabel = true) { onAllSportPick(sp.name); contentJump++ }
                }
            }
        }
        // A sport picked: its leagues (the ones with games this day first). OK on one: only its
        // games; on a day it has none, its next match day.
        if (effectiveChip == CHIP_ALL && leagueView == null && allSport != null && leagueChoices.size > 1) {
            val picked = leaguePick?.takeIf { p -> leagueChoices.any { it.id == p } }
            Spacer(Modifier.height(SportsSpace.RowGap))
            val chipRow = rememberLazyListState()
            LazyRow(
                Modifier.fillMaxWidth().rowEdgeFade(chipRow).keepFocusWhileHeld(vertical = false),
                state = chipRow,
                horizontalArrangement = Arrangement.spacedBy(com.nuvio.tv.ui.theme.NuvioTheme.spacing.md),
                verticalAlignment = Alignment.CenterVertically,
                contentPadding = PaddingValues(horizontal = com.nuvio.tv.ui.components.NUVIO_TAB_LIFT_ROOM, vertical = SportsSpace.RowPad)
            ) {
                item(key = "league_all") { LeagueChip(null, sportsText(R.string.sportsui_all), picked == null) { onLeaguePick(null); contentJump++ } }
                items(leagueChoices, key = { "league_" + it.id }) { l ->
                    LeagueChip(l, l.name, picked == l.id) { onLeaguePick(l.id); contentJump++ }
                }
            }
        }
    }
    // Narrower pills on standard 960dp TV layouts, so the pages and your sports fit beside the
    // round buttons and the clock.
    val compactHeader = LocalConfiguration.current.screenWidthDp < 1080
    val labelPadding = if (compactHeader) 7.dp else 12.dp
    val filters: @Composable (Modifier) -> Unit = { m ->
        // Switching pages swaps one top bar for another while it has the highlight, and the old
        // one never hears it lost it: without this, Back thought the highlight was still up here
        // and went straight to the menu.
        DisposableEffect(Unit) { onDispose { onTopBarFocus(false) } }
        // The button of the page you're on (Back brings the highlight up to it).
        fun on(c: String): Modifier = if (effectiveChip == c) Modifier.focusRequester(pageChip) else Modifier
        val gap = if (compactHeader) 5.dp else 7.dp
        // Pages (with their names) and your sports on the left; the round buttons on the right,
        // each showing its name only while it has the highlight.
        Row(m.keepFocusWhileHeld(vertical = false).onFocusChanged { onTopBarFocus(it.hasFocus) }, verticalAlignment = Alignment.CenterVertically) {
            // Coming up from the page lands on the page you're on, not the nearest button.
            // (Only while its button is laid out: a requester with nothing behind it can't take focus.)
            LazyRow(
                Modifier.weight(1f)
                    .rowEdgeFade(topBarState)
                    .focusProperties {
                        enter = {
                            val shown = topBarState.layoutInfo.visibleItemsInfo.any { it.key == effectiveChip }
                            if (shown) pageChip else FocusRequester.Default
                        }
                    }
                    .focusGroup(),
                state = topBarState, horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically, contentPadding = PaddingValues(horizontal = com.nuvio.tv.ui.components.NUVIO_TAB_LIFT_ROOM, vertical = SportsSpace.RowPad)) {
                item(key = CHIP_MINE) { FilterIcon("", sportsText(R.string.sportsui_my_sports), effectiveChip == CHIP_MINE, Modifier.focusRequester(firstChip).then(on(CHIP_MINE)), withLabel = true, labelPadding = labelPadding, vector = Icons.Outlined.StarOutline) { pickChip(CHIP_MINE) } }
                // Everything on, day by day (live games first), with how many are on now.
                item(key = CHIP_ALL) {
                    FilterIcon(
                        "", sportsText(R.string.sportsui_all_events), effectiveChip == CHIP_ALL, on(CHIP_ALL), withLabel = true, labelPadding = labelPadding,
                        vector = Icons.Outlined.Event, badge = sections.liveCount
                    ) { pickChip(CHIP_ALL) }
                }
                // Your leagues' tables.
                item(key = CHIP_TABLES) { FilterIcon("", sportsText(R.string.sportsui_tables), effectiveChip == CHIP_TABLES, on(CHIP_TABLES), withLabel = true, labelPadding = labelPadding, vector = Icons.Outlined.EmojiEvents) { pickChip(CHIP_TABLES) } }
                // Each league's own channel (NFL Network, NBA TV…).
                item(key = CHIP_NETWORKS) { FilterIcon("", sportsText(R.string.sportsui_league_networks), effectiveChip == CHIP_NETWORKS, on(CHIP_NETWORKS), withLabel = true, labelPadding = labelPadding, vector = Icons.Outlined.SettingsInputAntenna) { pickChip(CHIP_NETWORKS) } }
                // Sports you follow: My Teams for that sport only.
                if (followedSports.size > 1) {
                    item(key = "sep1") { ChipGap() }
                    items(followedSports, key = { CHIP_SPORT + it.name }) { s -> FilterIcon(s.icon, stringResource(s.labelRes), effectiveChip == CHIP_SPORT + s.name, on(CHIP_SPORT + s.name)) { pickChip(CHIP_SPORT + s.name) } }
                }
            }
            Spacer(Modifier.width(gap))
            Row(Modifier.padding(vertical = SportsSpace.RowPad), horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
                SportsScoresToggle(settings.hideScores, labelPadding = labelPadding) {
                    viewModel.repo.updateSettings { it.copy(hideScores = !it.hideScores) }
                }
                if (com.nuvio.tv.mobile.rememberMultiviewOffered()) FilterIcon("", sportsText(R.string.sportsui_multiview), false, labelPadding = labelPadding, vector = Icons.Outlined.GridView, labelOnFocus = true, onClick = onOpenMultiview)
                // Follow Teams & Leagues, on every page.
                FilterIcon("", sportsText(R.string.sportsui_follow_teams_leagues), false, labelPadding = labelPadding, vector = Icons.Outlined.Edit, labelOnFocus = true, onClick = onPick)
            }
        }
    }
    // A league picked on the league row with nothing this day: say so, and show its next match day.
    val pickedLeague = pageData?.league?.let { SportsCatalog.league(it) }
    val leagueNotice: Pair<String, String>? = pageData?.nextDay?.let { next ->
        val name = pickedLeague?.name ?: return@let null
        val whenWord = when (day) {
            0 -> sportsText(R.string.sportsui_no_games_today, name)
            1 -> sportsText(R.string.sportsui_no_games_tomorrow, name)
            -1 -> sportsText(R.string.sportsui_no_games_yesterday, name)
            else -> sportsText(R.string.sportsui_no_games_on_date, name, SimpleDateFormat(datePattern("EEEdMMM"), Locale.getDefault()).format(Date(viewModel.repo.dayStart(day) + 12 * 3_600_000L)))
        }
        val nextWord = SimpleDateFormat(datePattern("EEEEdMMMM"), Locale.getDefault()).format(Date(viewModel.repo.dayStart(next) + 12 * 3_600_000L))
        whenWord to sportsText(R.string.sportsui_next_match_day, nextWord)
    }
    val leagueEmpty: String? = pickedLeague?.let { context.getString(R.string.iptv_sports_no_games_this_week, it.name) }
    // With Game Autoplay on, OK on a live game plays it and hold OK opens its info.
    val autoplay = settings.gameAutoplay != SportsAutoplayMode.OFF
    val list: @Composable (Modifier) -> Unit = { m ->
        GameList(
            modifier = m,
            sections = sections,
            columns = columns,
            day = day,
            matches = matches,
            follows = follows,
            settings = settings,
            now = now,
            use24h = use24h,
            loading = !pageReady || ((loading || leaguePending) && events.value.isEmpty()),
            hasChannels = hasChannels,
            playingKey = playingKey,
            listState = listState,
            firstContent = firstContent,
            requesterFor = requesterFor,
            emptyChip = effectiveChip,
            byDate = leagueView != null || pageData?.nextDay != null,
            notice = leagueNotice,
            // No scores came in at all: that, and Retry, rather than "Nothing on this day."
            emptyText = problem?.takeIf { dayEvents.isEmpty() } ?: leagueEmpty,
            onRetry = if (problem != null && dayEvents.isEmpty()) ({ viewModel.repo.refreshNow() }) else null,
            anyToday = dayEvents.isNotEmpty(),
            onShowAll = { onChip(CHIP_ALL) },
            onPick = onPick,
            // A tap on a phone plays the game in the window
            onOpen = onOpen,
            onQuickWatch = onGameHold,
            leaguesLine = if (effectiveChip == CHIP_ALL && leagueView == null) leaguesLine else null,
            leaguesBarReq = leaguesBarReq,
            onChooseLeagues = { leaguesOpen = true }
        )
    }

    // ---- Tables: your leagues' tables
    if (effectiveChip == CHIP_TABLES) {
        TablesPage(
            viewModel = viewModel,
            follows = follows,
            settings = settings,
            now = now,
            use24h = use24h,
            videoOn = videoOn,
            videoSlot = videoSlot,
            header = { SportsHubHeader(now, use24h, filters) },
            request = null,
            focusTable = false,
            onOpen = onOpen,
            onQuickWatch = onQuickWatch
        )
        return
    }

    // ---- League Networks: each league's own channel
    if (effectiveChip == CHIP_NETWORKS) {
        LeagueNetworksPage(
            viewModel = viewModel,
            settings = settings,
            now = now,
            use24h = use24h,
            videoOn = videoOn,
            videoSlot = videoSlot,
            playingKey = playingKey,
            header = { SportsHubHeader(now, use24h, filters) },
            onWatchFull = onWatchChannel
        )
        return
    }

    // ---- My Teams: rows (the next big game, Live & Upcoming, a row per team and league)
    if (rowsPage) {
        // Always there on My Teams (the view model builds the rows with the rest of the page).
        val page = pageData?.rows ?: MyTeamsPage(emptyList(), emptyList())
        val places = if (!settings.hideScores && follows.teams.isNotEmpty()) {
            val tables by viewModel.repo.standings.collectAsStateWithLifecycle()
            LaunchedEffect(follows.teams) { viewModel.repo.loadTeamTables() }
            remember(tables, follows.teams) {
                follows.teams.mapNotNull { t -> tables[t.leagueId]?.placeText(t.teamId, context)?.let { t.key to it } }.toMap()
            }
        } else emptyMap()
        Box(Modifier.fillMaxSize()) {
            MyTeamsRows(
                page = page,
                loading = !pageReady,
                places = places,
                sport = rowsSport,
                follows = follows,
                settings = settings,
                matches = matches,
                now = now,
                use24h = use24h,
                playingKey = playingKey,
                videoOn = videoOn,
                videoSlot = videoSlot,
                windowInUse = windowInUse,
                viewModel = viewModel,
                header = { SportsHubHeader(now, use24h, filters) },
                columnState = rowsState,
                rowState = rowState,
                requesterFor = requesterFor,
                lastFocus = lastRowFocus,
                onFocusKey = onRowFocus,
                autoFocus = !focusedOnce || rowsReturning,
                returning = rowsReturning,
                onReturned = { focusedOnce = true; onRowsReturned(); onReturned() },
                jumpToHero = contentJump,
                onOpen = onOpen,
                onQuickWatch = onGameHold,
                onPick = onPick
            )
            if (status == null || !com.nuvio.tv.mobile.MobileMode.phoneDevice) LiveText( // On a phone both would sit on one line
                sportsText(if (com.nuvio.tv.mobile.MobileMode.phoneDevice) { if (videoOn) R.string.sportsui_hint_touch_window else R.string.sportsui_hint_touch } // Touch words on a phone
                    else if (videoOn) R.string.sportsui_hint_row_window else R.string.sportsui_hint_row),
                color = NuvioTheme.colors.TextTertiary, size = SportsType.Tiny,
                modifier = Modifier.align(Alignment.BottomStart).padding(start = com.nuvio.tv.mobile.mobileDp(60.dp, 12.dp), bottom = 8.dp)
            )
            statusLine()
        }
        return
    }

    Box(Modifier.fillMaxSize()) {
    if (videoOn && !com.nuvio.tv.mobile.MobileMode.scaffoldShown) { // A phone stacks the player instead
        // The same top bar as every Sports page, then the list with the video window beside it.
        // Stops above the hint line at the bottom, so no game sits behind it.
        Column(Modifier.fillMaxSize().padding(start = com.nuvio.tv.mobile.mobileDp(56.dp, 12.dp), end = com.nuvio.tv.mobile.mobileDp(28.dp, 12.dp), top = 20.dp, bottom = SportsSpace.Bottom)) {
            SportsHubHeader(now, use24h, filters)
            Spacer(Modifier.height(SportsSpace.RowGap))
            Row(Modifier.weight(1f).fillMaxWidth()) {
                Column(Modifier.width(LIST_WIDTH).fillMaxHeight()) {
                    dayBar(Modifier.fillMaxWidth())
                    sportBar()
                    Spacer(Modifier.height(SportsSpace.RowGap))
                    list(Modifier.weight(1f))
                }
                Spacer(Modifier.width(18.dp))
                Column(Modifier.weight(1f).fillMaxHeight().padding(top = SportsSpace.RowPad)) {
                    if (windowInUse) {
                        videoSlot(Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                        Spacer(Modifier.height(10.dp))
                        NowPlayingPanel(events.value, matches, settings, now, use24h, playingKey, viewModel)
                    } else {
                        // Nothing in the window: the highlighted game and its league's table.
                        HubIdlePanel(
                            focusedId = hubFocus,
                            listState = listState,
                            shown = remember(sections) { sections.live + sections.upcoming + sections.weekLong + sections.finished },
                            matches = matches,
                            settings = settings,
                            hasChannels = hasChannels,
                            now = now,
                            use24h = use24h,
                            viewModel = viewModel,
                            modifier = Modifier.fillMaxWidth().weight(1f)
                        )
                    }
                }
            }
        }
    } else {
        Column(Modifier.fillMaxSize().padding(start = com.nuvio.tv.mobile.mobileDp(56.dp, 12.dp), end = com.nuvio.tv.mobile.mobileDp(36.dp, 12.dp), top = 20.dp, bottom = SportsSpace.Bottom)) {
            SportsHubHeader(now, use24h, filters)
            Spacer(Modifier.height(SportsSpace.RowGap))
            dayBar(Modifier.fillMaxWidth())
            sportBar()
            Spacer(Modifier.height(SportsSpace.RowGap))
            if (videoOn && playingKey != null) { videoSlot(Modifier.fillMaxWidth().aspectRatio(16f / 9f)); Spacer(Modifier.height(8.dp)) } // Phone player under the bars, once something is on
            list(Modifier.weight(1f))
        }
    }
    if (status == null || !com.nuvio.tv.mobile.MobileMode.phoneDevice) LiveText( // On a phone both would sit on one line
        sportsText(if (com.nuvio.tv.mobile.MobileMode.phoneDevice) { if (videoOn) R.string.sportsui_hint_touch_window else R.string.sportsui_hint_touch } // Touch words on a phone
            else if (videoOn) R.string.sportsui_hint_window else R.string.sportsui_hint_watch),
        color = NuvioTheme.colors.TextTertiary, size = SportsType.Tiny,
        modifier = Modifier.align(Alignment.BottomStart).padding(start = com.nuvio.tv.mobile.mobileDp(60.dp, 12.dp), bottom = 8.dp)
    )
    statusLine()
    if (leaguesOpen) {
        LeaguesPicker(
            settings = settings,
            followed = remember(follows) { viewModel.repo.followedLeagueIds(follows) },
            onToggle = { l -> viewModel.repo.updateSettings { SportsCatalog.toggleShown(l, it) } },
            onSetAll = { list, on -> viewModel.repo.updateSettings { SportsCatalog.setShown(list, on, viewModel.repo.followedLeagueIds(follows), it) } },
            onDismiss = { leaguesOpen = false; leaguesClosed++ }
        )
    }
    }
}

@Composable
internal fun SportsScoresToggle(
    hideScores: Boolean,
    modifier: Modifier = Modifier,
    labelPadding: Dp = 12.dp,
    onToggle: () -> Unit
) {
    FilterIcon(
        icon = "",
        label = stringResource(if (hideScores) R.string.sports_hub_show_scores else R.string.sports_hub_hide_scores),
        selected = hideScores,
        modifier = modifier,
        labelPadding = labelPadding,
        vector = if (hideScores) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
        labelOnFocus = true,
        onClick = onToggle
    )
}

/** The top bar of every Sports page: the pages and buttons ([filters]), then the time. */
@Composable
internal fun SportsHubHeader(
    now: Long,
    use24h: Boolean,
    filters: @Composable (Modifier) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        filters(Modifier.weight(1f))
        if (!com.nuvio.tv.mobile.rememberIsMobileView()) Box( // The upright phone's status bar has the time; the pages need the width
            modifier = Modifier.padding(start = 12.dp).widthIn(min = if (use24h) 46.dp else 64.dp),
            contentAlignment = Alignment.CenterEnd
        ) {
            LiveText(formatClock(now, use24h), size = SportsType.Title, weight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun GameList(
    modifier: Modifier,
    sections: DaySections,
    columns: Int,
    day: Int,
    matches: Map<String, List<ChannelMatch>>,
    follows: SportsFollows,
    settings: SportsSettings,
    now: Long,
    use24h: Boolean,
    loading: Boolean,
    hasChannels: Boolean,
    playingKey: String?,
    listState: androidx.compose.foundation.lazy.LazyListState,
    firstContent: FocusRequester,
    requesterFor: (String) -> FocusRequester,
    emptyChip: String,
    byDate: Boolean,
    anyToday: Boolean,
    /** A picked league with nothing this day: the note above its next match day's games. */
    notice: Pair<String, String>? = null,
    /** What the empty page says instead of the usual (a picked league with nothing coming up). */
    emptyText: String? = null,
    onRetry: (() -> Unit)? = null,
    onShowAll: () -> Unit,
    onPick: () -> Unit,
    onOpen: (SportsEvent) -> Unit,
    onQuickWatch: (SportsEvent) -> Unit,
    /** All Events only: the "Edit League List" bar above the games (null: no bar). */
    leaguesLine: String? = null,
    leaguesBarReq: FocusRequester? = null,
    onChooseLeagues: () -> Unit = {}
) {
    val playingId = playingKey?.let { key ->
        val games = remember(sections) { sections.live + sections.upcoming + sections.weekLong + sections.finished }
        playingEventId(key, games, matches, now)
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    val comingUpLabel = stringResource(R.string.iptv_sports_coming_up)
    val scheduleLabel = stringResource(R.string.iptv_sports_schedule)
    val didntStartLabel = stringResource(R.string.iptv_sports_didnt_start)
    val upcomingGroups = remember(sections, byDate, day, now / 60_000L, comingUpLabel) {
        if (byDate) sections.upcoming.groupBy { dayWord(context, it.startMs, now) }.toList()
        else listOf((if (day == 0) comingUpLabel else if (day > 0) scheduleLabel else didntStartLabel) to sections.upcoming)
    }
    fun playing(ev: SportsEvent) = ev.id == playingId
    LazyColumn(
        state = listState,
        // Nothing to the right of the list (the video window isn't a button): Right stays put
        // instead of jumping up to the day tabs.
        modifier = modifier.keepFocusWhileHeld(neverRight = true),
        // Room for the highlight's glow and bigger size at the edges.
        contentPadding = PaddingValues(start = 8.dp, end = 10.dp, top = SportsSpace.RowPad, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(SportsSpace.Card)
    ) {
        if (leaguesLine != null) item(key = "leagues_bar") {
            LeaguesBar(leaguesLine, if (leaguesBarReq != null) Modifier.focusRequester(leaguesBarReq) else Modifier, onClick = onChooseLeagues)
        }
        if (!hasChannels) item(key = "nochannels") {
            LiveText(
                sportsText(R.string.sportsui_no_playlist_scores),
                color = SportsLook.Dim, size = SportsType.Small, modifier = Modifier.padding(vertical = 4.dp)
            )
        }
        if (notice != null && !loading) item(key = "next_day_note") { NextMatchDayNote(notice.first, notice.second) }
        if (loading) {
            item(key = "ph_label") { SectionHeader(sportsText(R.string.sportsui_live_now), live = true, bottom = 0.dp) }
            items(3, key = { "ph_$it" }) { PlaceholderCard() }
            return@LazyColumn
        }
        var firstUsed = false
        fun firstMod(): Modifier = if (!firstUsed) { firstUsed = true; Modifier.focusRequester(firstContent) } else Modifier
        fun cardRows(prefix: String, list: List<SportsEvent>) {
            val first = firstMod()
            items((list.size + columns - 1) / columns, key = { prefix + list[it * columns].id }) { ri ->
                val start = ri * columns
                val row = list.subList(start, minOf(start + columns, list.size))
                val rowFirst = if (ri == 0) first else Modifier
                    Row(horizontalArrangement = Arrangement.spacedBy(SportsSpace.Card)) {
                        row.forEachIndexed { i, ev ->
                            GameCard(
                                ev = ev,
                                follows = follows,
                                now = now,
                                use24h = use24h,
                                hideScores = settings.hideScores,
                                playing = playing(ev),
                                modifier = Modifier.weight(1f).then(if (i == 0) rowFirst else Modifier).focusRequester(requesterFor(ev.id)),
                                onClick = { onOpen(ev) },
                                onLongClick = { onQuickWatch(ev) }
                            )
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        if (sections.live.isNotEmpty()) {
            item(key = "live_label") { SectionHeader(sportsText(R.string.sportsui_live_now), live = true, count = sections.live.size, bottom = 0.dp) }
            cardRows("live_", sections.live)
        }
        if (sections.upcoming.isNotEmpty()) {
            // A league's week: a heading per day ("SATURDAY 24 OCT"); a day: one heading.
            upcomingGroups.forEach { (label, groupList) ->
            item(key = "up_label_$label") { SectionHeader(label.uppercase(), count = groupList.size, bottom = 0.dp) }
                val first = firstMod()
                items((groupList.size + columns - 1) / columns, key = { "up_" + groupList[it * columns].id }) { ri ->
                    val start = ri * columns
                    val row = groupList.subList(start, minOf(start + columns, groupList.size))
                    val rowFirst = if (ri == 0) first else Modifier
                    Row(horizontalArrangement = Arrangement.spacedBy(SportsSpace.Card)) {
                        row.forEachIndexed { i, ev ->
                            val ms = matches[ev.id].orEmpty()
                            UpcomingRow(
                                ev = ev,
                                channel = ms.firstOrNull()?.channel?.name ?: ev.broadcasts.firstOrNull(),
                                follows = follows,
                                reminded = follows.reminders.any { it.eventId == ev.id },
                                use24h = use24h,
                                playing = playing(ev),
                                modifier = Modifier.weight(1f).then(if (i == 0) rowFirst else Modifier).focusRequester(requesterFor(ev.id)),
                                onClick = { onOpen(ev) },
                                onLongClick = { onQuickWatch(ev) }
                            )
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            }
        if (sections.weekLong.isNotEmpty()) {
            item(key = "week_label") { SectionHeader(sportsText(R.string.sportsui_this_week), count = sections.weekLong.size, bottom = 0.dp) }
            cardRows("week_", sections.weekLong)
        }
        if (sections.finished.isNotEmpty()) {
            item(key = "done_label") { SectionHeader(if (day < 0 || byDate) sportsText(R.string.sportsui_results) else sportsText(R.string.sportsui_finished), count = sections.finished.size, bottom = 0.dp) }
            cardRows("done_", sections.finished)
        }
        val hasContent = sections.live.isNotEmpty() || sections.upcoming.isNotEmpty() || sections.finished.isNotEmpty() || sections.weekLong.isNotEmpty()
        if (!hasContent) item(key = "empty") {
            EmptyDay(chip = emptyChip, loading = false, anyToday = anyToday, followsEmpty = follows.isEmpty, onShowAll = onShowAll, onPick = onPick, text = emptyText, onRetry = onRetry)
        }
    }
}

/** All Events: how many leagues show, and the way into the list that turns them on and off. */
@Composable
private fun LeaguesBar(line: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier
            .fillMaxWidth()
            .nuvioRowLook(focused, SportsLook.SmallShape, NuvioColors.TextPrimary.copy(alpha = 0.05f), androidx.compose.foundation.BorderStroke(1.dp, NuvioColors.TextPrimary.copy(alpha = 0.08f)))
            .onFocusChanged { focused = it.isFocused }
            .clickable(role = Role.Button, interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .height(SportsSpace.Control)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LiveText(line, color = SportsLook.Dim, size = SportsType.Small, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
        LiveText(sportsText(R.string.sportsui_edit_league_list_arrow), color = NuvioColors.TextPrimary, size = SportsType.Body, weight = FontWeight.Bold)
    }
}

/**
 * The leagues on All Events, grouped by sport (each group closed to begin with) with a search box
 * on top. OK on a sport opens or closes it; OK on a league turns it on or off. Searching opens
 * every sport that has a match. The order never changes while the list is open, so a league
 * doesn't jump away from the highlight when you press OK.
 */
@Composable
private fun LeaguesPicker(
    settings: SportsSettings,
    followed: Set<String>,
    onToggle: (League) -> Unit,
    onSetAll: (List<League>, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val first = remember { FocusRequester() }
    val field = remember { FocusRequester() }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    var query by remember { mutableStateOf("") }
    var open by remember { mutableStateOf(emptySet<Sport>()) }
    val groups = remember {
        val all = SportsCatalog.ordered(settings)
        Sport.entries.mapNotNull { s -> all.filter { it.sport == s }.takeIf { it.isNotEmpty() }?.let { s to it } }
    }
    val q = query.trim().lowercase()
    val searching = q.isNotEmpty()
    val shown = if (!searching) groups else groups.mapNotNull { (s, list) ->
        val hits = if (stringResource(s.labelRes).lowercase().contains(q)) list else list.filter { it.name.lowercase().contains(q) || it.short.lowercase().contains(q) }
        if (hits.isEmpty()) null else s to hits
    }
    SportsDialog(onDismiss = onDismiss, width = 620.dp) {
        LiveText(sportsText(R.string.sportsui_edit_league_list), size = SportsType.Large, weight = FontWeight.Bold)
        LiveText(sportsText(R.string.sportsui_edit_league_list_help), color = SportsLook.Dim, size = SportsType.Small, maxLines = 3)
        Spacer(Modifier.height(8.dp))
        LiveTextField(
            value = query, onValueChange = { query = it }, hint = sportsText(R.string.sportsui_search_leagues), focusRequester = field,
            onDone = { keyboard?.hide(); runCatching { first.requestFocus() } }
        )
        Spacer(Modifier.height(8.dp))
        // Everything at once (or, with a search typed, just the leagues it found).
        val scope = shown.flatMap { it.second }
        val switchable = scope.count { it.id !in followed }
        val kept = scope.size - switchable
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            SportsAction(if (searching) sportsText(R.string.sportsui_turn_these_on) else sportsText(R.string.sportsui_turn_all_on), onClick = { onSetAll(scope, true) })
            SportsAction(if (searching) sportsText(R.string.sportsui_turn_these_off) else sportsText(R.string.sportsui_turn_all_off), onClick = { onSetAll(scope, false) })
            if (kept > 0) LiveText(sportsText(R.string.sportsui_kept_on, kept), color = SportsLook.Dim, size = SportsType.Small)
        }
        Spacer(Modifier.height(8.dp))
        if (searching && shown.isEmpty()) LiveText(sportsText(R.string.sportsui_no_leagues_match), color = SportsLook.Dim, size = SportsType.Small)
        LazyColumn(Modifier.heightIn(max = 300.dp).keepFocusWhileHeld(horizontal = false), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            shown.forEachIndexed { gi, (sport, list) ->
                val isOpen = searching || sport in open
                item(key = "g_${sport.name}") {
                    val total = groups.first { it.first == sport }.second
                    val on = total.count { it.id in followed || SportsCatalog.shown(it, settings) }
                    // Any league here that can be turned on and isn't: the button turns them on; otherwise it turns them off.
                    val someOff = list.any { it.id !in followed && !SportsCatalog.shown(it, settings) }
                    SportsMenuRow(
                        label = (if (isOpen) "▾   " else "▸   ") + "${sport.icon}  ${sport.label}",
                        detail = if (searching) sportsText(R.string.sportsui_leagues_found, list.size) else sportsText(R.string.sportsui_leagues_on_of, on, total.size),
                        modifier = if (gi == 0) Modifier.focusRequester(first) else Modifier,
                        action = if (someOff) sportsText(R.string.sportsui_turn_all_on) else sportsText(R.string.sportsui_turn_all_off),
                        onAction = { onSetAll(list, someOff) },
                        onClick = { if (!searching) open = if (sport in open) open - sport else open + sport }
                    )
                }
                if (isOpen) {
                    items(list, key = { it.id }) { l ->
                        val mine = l.id in followed
                        val on = mine || SportsCatalog.shown(l, settings)
                        SportsMenuRow(
                            label = (if (on) "✓   " else "      ") + l.name,
                            detail = when {
                                mine -> sportsText(R.string.sportsui_following)
                                l.guideOnly -> sportsText(R.string.sportsui_from_guide)
                                else -> null
                            },
                            modifier = Modifier.padding(start = 22.dp),
                            onClick = { if (!mine) onToggle(l) }
                        )
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { delay(80); runCatching { first.requestFocus() } }
}

/**
 * Under the video window: the game that's playing (both teams on their bands with the score and
 * clock), its latest scoring, and the channel it's on. A hint when nothing's playing.
 */
@Composable
private fun NowPlayingPanel(
    events: List<SportsEvent>,
    matches: Map<String, List<ChannelMatch>>,
    settings: SportsSettings,
    now: Long,
    use24h: Boolean,
    playingKey: String?,
    viewModel: SportsViewModel
) {
    val playingId = playingEventId(playingKey, events, matches, now)
    val ev = remember(playingId, events) { events.firstOrNull { it.id == playingId } }
    val match = ev?.let { e -> matches[e.id]?.firstOrNull { it.channel.key == playingKey } }
    if (ev == null) {
        Box(Modifier.fillMaxWidth().sportsFrame(false, accent = NuvioTheme.colors.Secondary).padding(14.dp)) {
            LiveText(
                if (playingKey == null) sportsText(com.nuvio.tv.mobile.touchHint(R.string.sportsui_hold_ok_browse, R.string.sportsui_hold_ok_browse_touch))
                else sportsText(R.string.sportsui_channel_not_game),
                color = SportsLook.Dim, size = SportsType.Small, maxLines = 3
            )
        }
        return
    }
    ScoreboardStrip(ev, settings.hideScores, now, use24h, height = 88.dp)
    Spacer(Modifier.height(8.dp))
    val plays = rememberScoringPlays(ev, settings.hideScores, viewModel)
    val sport = SportsCatalog.league(ev.leagueId)?.sport ?: Sport.OTHER
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f).sportsFrame(false, accent = NuvioTheme.colors.Secondary).padding(horizontal = 11.dp, vertical = 9.dp)) {
            LiveText(sportsText(R.string.sportsui_latest_scoring), color = SportsLook.Dim, size = SportsType.Tiny, weight = FontWeight.Black)
            Spacer(Modifier.height(4.dp))
            if (plays.isEmpty()) LiveText(if (settings.hideScores) sportsText(R.string.sportsui_scores_hidden) else sportsText(R.string.sportsui_no_scoring), color = SportsLook.Dim, size = SportsType.Tiny)
            plays.takeLast(2).reversed().forEach { p ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OneLine(listOfNotNull(p.clock, p.teamAbbr, p.text).joinToString(" · "), NuvioColors.TextPrimary, SportsType.Tiny, modifier = Modifier.weight(1f))
                    if (p.awayScore != null && p.homeScore != null) {
                        LiveText(if (sport.homeFirst) " ${p.homeScore}–${p.awayScore}" else " ${p.awayScore}–${p.homeScore}", size = SportsType.Tiny, weight = FontWeight.Black)
                    }
                }
            }
        }
        Column(Modifier.width(132.dp).sportsFrame(false, accent = NuvioTheme.colors.Secondary).padding(horizontal = 11.dp, vertical = 9.dp)) {
            LiveText(sportsText(R.string.sportsui_watching_on), color = SportsLook.Dim, size = SportsType.Tiny, weight = FontWeight.Black)
            Spacer(Modifier.height(4.dp))
            OneLine(match?.channel?.name.orEmpty(), NuvioColors.TextPrimary, SportsType.Small, FontWeight.ExtraBold)
            match?.quality?.let { LiveText(it, color = NuvioTheme.colors.Secondary, size = SportsType.Tiny, weight = FontWeight.Black) }
            matches[ev.id]?.firstOrNull { it.channel.key != playingKey }?.let {
                OneLine(sportsText(R.string.sportsui_also_on, it.channel.name), SportsLook.Dim, SportsType.Tiny)
            }
        }
    }
}

/** A game's two bands with the status column: the info under the video, the top of the game page. */
@Composable
internal fun ScoreboardStrip(
    ev: SportsEvent,
    hideScores: Boolean,
    now: Long,
    use24h: Boolean,
    height: androidx.compose.ui.unit.Dp,
    big: Boolean = false,
    /** The teams can be highlighted: OK on one opens its card. */
    onTeam: ((Side) -> Unit)? = null,
    /** Before the game (the game page): each team's place, form and chances, and the time column. */
    preGame: Map<String, PreGameTeam>? = null,
    extras: GameExtras? = null,
    /** Where Down from the lower team goes (the game page's "Channels from" button), or null. */
    downTo: FocusRequester? = null,
    /** The channel of yours the game is on (shown under the start time before it begins), or null. */
    channel: String? = null
) {
    val league = SportsCatalog.league(ev.leagueId)
    val sport = league?.sport ?: Sport.OTHER
    val sides = ev.ordered(sport)
    val pre = big && ev.state == GameState.PRE && sides.size == 2
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
    val wide = maxWidth > 640.dp
    Row(Modifier.fillMaxWidth().height(height).sportsFrame(false, accent = NuvioTheme.colors.Secondary)) {
        Column(Modifier.weight(1f).fillMaxHeight()) {
            if (sides.size == 2) {
                val showScore = ev.hasScore && !hideScores
                val lead = if (showScore) sides.maxByOrNull { it.score?.toDoubleOrNull() ?: 0.0 } else null
                val tied = showScore && sides[0].score == sides[1].score
                sides.forEach { s ->
                    TeamBand(
                        eventId = ev.id,
                        side = s, showScore = showScore, dim = showScore && !tied && s != lead, followed = false,
                        modifier = Modifier.weight(1f)
                            .then(if (downTo != null && s == sides.last()) Modifier.focusProperties { down = downTo } else Modifier)
                            .then(if (onTeam != null) Modifier.teamSelectable { onTeam(s) } else Modifier),
                        logo = if (big) 44.dp else 30.dp, name = if (big) SportsType.Large else SportsType.Body, score = if (big) SportsType.Display else SportsType.Headline,
                        extra = listOfNotNull(s.record, if (s.home) sportsText(R.string.sportsui_home) else sportsText(R.string.sportsui_away)).joinToString(" · "),
                        offenseSport = sport.takeIf { ev.state == GameState.LIVE && !hideScores },
                        trailing = preGame?.get(s.team.id)?.takeIf { pre }?.let { t -> @Composable { PreGameTeamStats(t, wide) } }
                    )
                }
            } else {
                EventBand(ev, league, sport, Modifier.fillMaxSize(), big = big)
            }
        }
        if (pre) PreGameTimeColumn(ev, sides, extras, now, use24h, Modifier.width(if (wide) 210.dp else 150.dp), channel = channel)
        else StatusColumn(ev, playing = false, now = now, use24h = use24h, hideScores = hideScores, modifier = Modifier.width(if (big) 150.dp else 124.dp))
    }
    }
}

@Composable
private fun EmptyDay(chip: String, loading: Boolean, anyToday: Boolean, followsEmpty: Boolean, onShowAll: () -> Unit, onPick: () -> Unit, text: String? = null, onRetry: (() -> Unit)? = null) {
    Column(Modifier.padding(top = 24.dp, start = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        LiveText(
            when {
                text != null -> text
                loading && !anyToday -> sportsText(R.string.sportsui_getting_games)
                chip == CHIP_MINE && followsEmpty -> sportsText(R.string.sportsui_no_teams_followed)
                chip == CHIP_MINE -> sportsText(R.string.sportsui_nothing_teams_day)
                chip == CHIP_LIVE -> sportsText(R.string.sportsui_nothing_now)
                else -> sportsText(R.string.sportsui_nothing_day)
            },
            size = SportsType.Title, weight = FontWeight.Bold, maxLines = 2
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (onRetry != null) SportsAction(sportsText(R.string.action_retry), onClick = onRetry)
            if (chip != CHIP_ALL && anyToday) SportsAction(sportsText(R.string.sportsui_see_everything), onClick = onShowAll)
            if (chip == CHIP_MINE) SportsAction("✎  " + sportsText(R.string.sportsui_follow_teams_leagues), onClick = onPick)
        }
    }
}

/** A rounded pill button, in the Sports look (Pick Your Teams uses it too). */
@Composable
internal fun SportsPill(
    text: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    @Suppress("UNUSED_PARAMETER") small: Boolean = false,
    onClick: () -> Unit
) = SportsAction(text, modifier, selected, onClick = onClick)

// ------------------------------------------------------------------ the game page
