package com.nuvio.tv.livetv.calendar

import com.nuvio.tv.ui.util.datePattern
import java.time.format.DateTimeFormatter
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.activity.compose.BackHandler
import com.nuvio.tv.ui.util.tryRequestFocus
import com.nuvio.tv.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.livetv.record.LiveTvNotice
import com.nuvio.tv.livetv.ui.formatClock
import com.nuvio.tv.livetv.ui.guideBackdrop
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import androidx.compose.ui.platform.LocalContext

private enum class CalTab { UPCOMING, RECENT, AIRING, FOLLOWING, HIDDEN }
private enum class CalKind { ALL, SHOWS, MOVIES, SPORTS, ON_TV }

private val RING_W = 2.dp

/** The theme's focus ring around [shape], only while [focused]. */
@Composable
internal fun Modifier.focusRing(focused: Boolean, shape: androidx.compose.ui.graphics.Shape): Modifier {
    val ring = NuvioTheme.focusRing.border(RING_W)
    return if (focused) this.border(ring, shape) else this
}

/** Called when the card Back returns to (the first one, or today) gets the focus. */
private val LocalAtHome = staticCompositionLocalOf<() -> Unit> { {} }

/** Marks the card Back returns to. */
@Composable
internal fun Modifier.homeMark(): Modifier {
    val mark = LocalAtHome.current
    return this.onFocusChanged { if (it.isFocused) mark() }
}

/**
 * The card the highlight is on, so coming back to the Calendar (from a game, a show page, the
 * player) puts it back on that card instead of the first one.
 */
private class CardFocus(val requester: (String) -> FocusRequester, val onFocused: (String) -> Unit)
private val LocalCardFocus = staticCompositionLocalOf<CardFocus?> { null }

/** Marks a card (or a day in the month) by [key], so the highlight can come back to it. */
@Composable
internal fun Modifier.cardFocus(key: String): Modifier {
    val cf = LocalCardFocus.current ?: return this
    return this.focusRequester(cf.requester(key)).onFocusChanged { if (it.isFocused) cf.onFocused(key) }
}

/**
 * Focus can't leave this row ([right]) or column ([down]) that way: at the end of a row, Right
 * stays put instead of jumping to a card in another row (or up to the buttons).
 */
internal fun Modifier.keepFocusIn(right: Boolean = false, down: Boolean = false): Modifier =
    this.focusProperties {
        onExit = {
            val d = requestedFocusDirection
            if ((right && d == FocusDirection.Right) || (down && d == FocusDirection.Down)) cancelFocusChange()
        }
    }.focusGroup()

/**
 * The Calendar: your shows' and movies' release dates as rows of big cards by day (or a week,
 * or a month), what's airing today, and the shows you follow. The highlighted entry fills the
 * top, like Nuvio's Home. Live TV comes first: OK on an episode in your guide opens its Live TV
 * options (watch, from the start, record it or every new episode, remind, channel).
 */
@Composable
fun CalendarScreen(
    /** Opens a show's or movie's page (at the episode, when there is one). */
    onOpenDetail: (id: String, type: String, addonBaseUrl: String?, season: Int?, episode: Int?) -> Unit,
    /** Finds sources for an episode that's out. */
    onFindSources: (CalendarEntry) -> Unit,
    /** Live TV is tuned: open it full screen. */
    onOpenLive: () -> Unit,
    /** Opens a game on the Sports page. */
    onOpenGame: (eventId: String) -> Unit = {},
    /** Plays a finished recording (address, title, poster, recording id). */
    onPlayRecording: (url: String, title: String, poster: String?, recordingId: String) -> Unit = { _, _, _, _ -> },
    viewModel: CalendarViewModel = hiltViewModel()
) {
    val menuContext = androidx.compose.ui.platform.LocalContext.current
    fun ct(id: Int, vararg args: Any): String = menuContext.getString(id, *args)
    val state by viewModel.state.collectAsStateWithLifecycle()
    val airing by viewModel.airing.collectAsStateWithLifecycle()
    val follows by viewModel.follows.collectAsStateWithLifecycle()
    val following by viewModel.following.collectAsStateWithLifecycle()
    val hidden by viewModel.hidden.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val use24h by viewModel.use24h.collectAsStateWithLifecycle()
    val now by viewModel.now.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Anything Live TV changes (recordings, plans, reminders, picks) redraws the badges and menus.
    viewModel.schedules.collectAsStateWithLifecycle().value
    viewModel.channelPicks.collectAsStateWithLifecycle().value
    viewModel.plans.collectAsStateWithLifecycle().value
    viewModel.reminders.collectAsStateWithLifecycle().value
    viewModel.recordings.collectAsStateWithLifecycle().value

    var tab by rememberSaveable { mutableStateOf(CalTab.UPCOMING) }
    var kind by rememberSaveable { mutableStateOf(CalKind.ALL) }
    var airFilter by rememberSaveable { mutableStateOf(AirFilter.ALL) }
    val view = settings.calendarView.takeIf { it == "WEEK" || it == "MONTH" } ?: "LIST"
    val grid = view != "LIST"
    // Kept when you leave (a game, a show page) so the same entry is up top when you come back.
    // The card (or month day) the highlight was last on: coming back puts it there again.
    var lastCard by rememberSaveable { mutableStateOf<String?>(null) }
    val cardRequesters = remember { HashMap<String, FocusRequester>() }
    val focusedCard = remember { arrayOfNulls<String>(1) }
    val cardFocuses = remember {
        CardFocus(
            requester = { k -> cardRequesters.getOrPut(k) { FocusRequester() } },
            onFocused = { k -> lastCard = k; focusedCard[0] = k }
        )
    }
    // What the highlight was on when this screen opened (null: a fresh start).
    val restoreKey = remember { lastCard }
    var options by remember { mutableStateOf<CalendarEntry?>(null) }
    var liveCard by remember { mutableStateOf<CalendarEntry?>(null) }
    var followOptions by remember { mutableStateOf<CalendarFollowing?>(null) }
    var picker by remember { mutableStateOf<Pair<CalendarEntry, Boolean>?>(null) }
    var channelFor by remember { mutableStateOf<CalendarEntry?>(null) }
    val firstItem = remember { FocusRequester() }
    val tabFocus = remember { FocusRequester() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // Back: deep in the cards, back to the first one (or today); from there, the side menu.
    var resetKey by remember { mutableStateOf(0) }
    var atHome by remember { mutableStateOf(true) }
    var inContent by remember { mutableStateOf(false) }
    // Anything on this page has the highlight (false: it was lost, e.g. its card went away).
    var screenFocused by remember { mutableStateOf(false) }
    val openSidebar = com.nuvio.tv.LocalOpenSidebar.current
    val sidebarOpen = com.nuvio.tv.LocalSidebarExpanded.current
    val sidebarOpenNow by androidx.compose.runtime.rememberUpdatedState(sidebarOpen)
    BackHandler(enabled = !sidebarOpen) {
        if (inContent && !atHome) { resetKey++; atHome = true } else openSidebar()
    }

    LaunchedEffect(tab) { if (tab == CalTab.AIRING) viewModel.loadAiring() }

    val today = LocalDate.now()
    val all = state.entries
    val zone = ZoneId.systemDefault()
    val filtered = if (kind == CalKind.ON_TV) {
        // Live status also reads scheduler and recorder state; keep it fresh on every redraw.
        all.filter { it.guide != null || viewModel.status(it).let { st -> st.waitRecord || st.waitRemind || st.series || st.recordedId != null } }
    } else {
        rememberCalendarKindEntries(all, when (kind) {
            CalKind.SHOWS -> CalendarKind.EPISODE
            CalKind.MOVIES -> CalendarKind.MOVIE
            CalKind.SPORTS -> CalendarKind.GAME
            else -> null
        })
    }
    val (upcoming, recent) = rememberCalendarPeriods(filtered, today, now, settings.calendarHideWatched, zone)
    val airingShown = rememberCalendarAiring(airing.entries, airFilter, follows, zone)
    val pool = when (tab) {
        CalTab.UPCOMING -> upcoming
        CalTab.RECENT -> recent
        CalTab.AIRING -> airingShown
        else -> emptyList()
    }
    // Following: each followed show up top as its episode on now, else its next one, else the
    // last one aired. With nothing at all, a plain card ("follow|…" key) with a line about it.
    fun followEntry(f: CalendarFollow): CalendarEntry {
        val ids = setOf(f.id, f.imdbId ?: f.id)
        val mine = all.filter { it.contentId in ids || it.key == f.id }
        mine.firstOrNull { whenOf(it) <= now && whenOf(it) + (it.runtimeMin ?: 30) * 60_000L > now }?.let { return it }
        mine.firstOrNull { whenOf(it) > now }?.let { return it }
        if (!f.isAiring) mine.lastOrNull { whenOf(it) <= now }?.let { return it }
        val note = when {
            f.isAiring -> menuContext.getString(R.string.iptv_calendar_follow_on_at, f.channelName ?: menuContext.getString(R.string.iptv_calendar_tv), dayWord(menuContext, java.time.Instant.ofEpochMilli(f.startMs).atZone(ZoneId.systemDefault()).toLocalDate(), today), formatClock(f.startMs, use24h))
            f.type == "movie" -> ct(R.string.iptv_calendar_waiting_to_come_out)
            else -> ct(R.string.iptv_calendar_nothing_announced)
        }
        return CalendarEntry(
            key = "follow|" + f.id, kind = if (f.type == "movie") CalendarKind.MOVIE else CalendarKind.EPISODE,
            contentId = f.imdbId ?: f.id, type = if (f.type == "movie") "movie" else "series", title = f.name,
            poster = f.poster, background = f.background, day = today, note = note
        )
    }
    fun isPlainFollow(e: CalendarEntry) = e.key.startsWith("follow|")
    fun channels(e: CalendarEntry) = viewModel.repo.channelsOf(e)
    fun isFollowed(e: CalendarEntry) = follows.any { it.id == e.contentId || it.imdbId == e.contentId || it.id == e.key }
    fun page(e: CalendarEntry) {
        if (e.kind == CalendarKind.GAME) { e.eventId?.let(onOpenGame); return }
        if (e.kind == CalendarKind.MOVIE && !e.contentId.startsWith("tt")) return
        if (!hasPage(e)) return
        val today2 = e.key.startsWith("today|")
        onOpenDetail(e.contentId, e.type, e.addonBaseUrl, if (today2) null else e.season, if (today2) null else e.episode)
    }
    /** OK: an episode or movie airing in your guide opens its Live TV options (unless set to open the page). */
    fun open(e: CalendarEntry) {
        if (e.kind == CalendarKind.GAME) { page(e); return }
        val inGuide = channels(e).any { it.stopMs > now || it.catchup }
        val tvFirst = settings.calendarOkAction != "PAGE"
        // A show with no page (TVmaze only knows it, like many news shows): its Live TV options either way.
        if (!hasPage(e) || (inGuide && (tvFirst || (e.kind == CalendarKind.MOVIE && !e.contentId.startsWith("tt"))))) liveCard = e else page(e)
    }
    /**
     * Watch live / record. Looks in the guide again first (a guide that finished loading since
     * counts). Then the channel saved for the show or its network; watching with only one
     * channel showing it goes straight there. Recording with nothing saved (or [forceList], hold
     * OK) opens the channel list, so you always see which channel it is.
     */
    fun act(e0: CalendarEntry, record: Boolean, forceList: Boolean = false) {
        scope.launch {
            val e = viewModel.fresh(e0)
            if (forceList) { picker = e to record; return@launch }
            val opts = channels(e)
            val t = System.currentTimeMillis()
            if (record) opts.firstOrNull { viewModel.repo.isRecording(it) }?.let { viewModel.record(e, it); return@launch }
            val usable = if (!record) opts.filter { t in it.startMs until it.stopMs } else opts.filter { it.stopMs > t }
            val saved = opts.firstOrNull { it.mine }?.channelKey ?: viewModel.repo.savedKey(e)
            val direct = usable.firstOrNull { it.channelKey == saved } ?: if (!record) usable.singleOrNull() else null
            if (direct == null) { picker = e to record; return@launch }
            if (record) viewModel.record(e, direct)
            else if (viewModel.watchLive(direct)) onOpenLive()
        }
    }
    /**
     * The highlighted card is about to go away (hidden, taken off, bell off): once it's gone, the
     * highlight goes to the card next to it (else the first card, else the tabs) instead of being
     * lost, which left the remote doing nothing until a press picked something at random.
     */
    fun focusAfterRemoving(neighbour: String?) {
        scope.launch {
            // Saving the change can take a moment: wait (up to a couple of seconds) for the card to
            // go. Only when nothing on the page has the highlight any more.
            repeat(12) {
                delay(150)
                if (sidebarOpenNow) return@launch
                if (screenFocused) return@repeat
                if (neighbour != null && cardFocuses.requester(neighbour).tryRequestFocus()) return@launch
                if (runCatching { firstItem.requestFocus() }.isFailure) runCatching { tabFocus.requestFocus() }
                return@launch
            }
        }
    }
    /** The card next to [e] that stays when its whole show goes (the next one, else the one before). */
    fun neighbourOf(e: CalendarEntry): String? {
        val list = (if (grid || tab == CalTab.AIRING) (if (tab == CalTab.AIRING) airingShown else filtered) else pool).distinctBy { it.key }
        val i = list.indexOfFirst { it.key == e.key }
        if (i < 0) return null
        return (list.drop(i + 1) + list.take(i).reversed()).firstOrNull { it.contentId != e.contentId }?.key
    }
    fun playRecording(e: CalendarEntry, id: String) {
        val (url, title) = viewModel.recordingToPlay(id) ?: run { LiveTvNotice.show(ct(R.string.iptv_calendar_notice_recording_gone)); return }
        onPlayRecording(url, title, e.poster, id)
    }
    fun handlers(e: CalendarEntry, close: () -> Unit): LiveMenuHandlers {
        val st = viewModel.status(e)
        val mine = viewModel.repo.showChannel(e.contentId)?.let { k -> viewModel.repo.channelsForPicker().firstOrNull { it.key == k }?.name }
        return LiveMenuHandlers(
            watch = { close(); act(e, record = false) },
            fromStart = {
                close()
                val replay = channels(e).firstOrNull { it.catchup && it.startMs <= now }
                if (replay != null && viewModel.watchFromStart(e, replay)) onOpenLive()
                else LiveTvNotice.show(ct(R.string.iptv_calendar_notice_no_replay))
            },
            record = { close(); act(e, record = true) },
            series = { close(); viewModel.toggleSeries(e) },
            remind = { close(); viewModel.repo.bestHit(e)?.let { viewModel.toggleReminder(e, it) } },
            choose = { close(); act(e, record = channels(e).none { now in it.startMs until it.stopMs }, forceList = true) },
            waitRecord = { close(); viewModel.toggleWait(e, CalendarPlan.RECORD) },
            waitRemind = { close(); viewModel.toggleWait(e, CalendarPlan.REMIND) },
            playRecording = st.recordedId?.let { id -> { close(); playRecording(e, id) } },
            setChannel = { close(); channelFor = e },
            myChannel = mine
        )
    }
    fun liveList(e: CalendarEntry, close: () -> Unit): List<MenuAction> = liveActions(
        context, e, viewModel.status(e), channels(e), viewModel.repo.bestHit(e), now, use24h,
        viewModel.repo.canWaitForGuide(e), handlers(e, close)
    )

    Box(Modifier.fillMaxSize().guideBackdrop(settings.guideBackdrop).onFocusChanged { screenFocused = it.hasFocus }) {
        com.nuvio.tv.mobile.RedesignedPage("calendar") {
            val upright = com.nuvio.tv.mobile.rememberIsMobileView()
            var gear by remember { mutableStateOf(false) }
            var dayDrawer by remember { mutableStateOf<Pair<LocalDate, List<CalendarEntry>>?>(null) }
            val statusOf: (CalendarEntry) -> CalendarLiveStatus = { viewModel.status(it) }
            val openIt: (CalendarEntry) -> Unit = ::open
            @Composable fun rowFor(e: CalendarEntry): MuiCalRow = muiRow(e, statusOf(e), use24h, onOpen = { openIt(e) }, onLong = { options = e })
            val mine = tab == CalTab.UPCOMING || tab == CalTab.RECENT
            // Same as Live TV's top-bar clock: the day and date, then the time.
            val clock = remember(now / 60_000L, use24h) {
                java.text.SimpleDateFormat(datePattern("EEEdMMM") + (if (use24h) " · HH:mm" else " · h:mm a"), java.util.Locale.getDefault()).format(java.util.Date(now))
            }
            val note = when {
                state.loading -> state.progress?.let { (a, b) -> stringResource(R.string.iptv_calendar_looking_up_progress, a, b) } ?: stringResource(R.string.iptv_calendar_looking_up)
                tab == CalTab.FOLLOWING -> stringResource(R.string.iptv_calendar_followed_count, following.size, following.count { it.bell })
                else -> null
            }
            var filtering by remember { mutableStateOf(false) }
            val everything = stringResource(R.string.iptv_cx_all)
            val filters = when (tab) {
                CalTab.UPCOMING, CalTab.RECENT -> buildList {
                    add(MuiCalFilter(everything, kind == CalKind.ALL) { kind = CalKind.ALL })
                    add(MuiCalFilter(stringResource(R.string.trakt_stat_shows), kind == CalKind.SHOWS) { kind = CalKind.SHOWS })
                    add(MuiCalFilter(stringResource(R.string.type_movies), kind == CalKind.MOVIES) { kind = CalKind.MOVIES })
                    add(MuiCalFilter(stringResource(R.string.mui_live_tv), kind == CalKind.ON_TV) { kind = CalKind.ON_TV })
                    if (kind == CalKind.SPORTS || all.any { it.kind == CalendarKind.GAME }) add(MuiCalFilter(stringResource(R.string.iptv_player_games), kind == CalKind.SPORTS) { kind = CalKind.SPORTS })
                }
                CalTab.AIRING -> listOf(
                    MuiCalFilter(everything, airFilter == AirFilter.ALL) { airFilter = AirFilter.ALL },
                    MuiCalFilter(stringResource(R.string.iptv_calendar_prime_time), airFilter == AirFilter.PRIME) { airFilter = AirFilter.PRIME },
                    MuiCalFilter(stringResource(R.string.collections_editor_emoji_category_streaming), airFilter == AirFilter.STREAMING) { airFilter = AirFilter.STREAMING },
                    MuiCalFilter(stringResource(R.string.iptv_calendar_following), airFilter == AirFilter.FOLLOWING) { airFilter = AirFilter.FOLLOWING },
                )
                else -> emptyList()
            }
            val tabItems = listOfNotNull(
                MuiCalTabItem(stringResource(R.string.calendar_upcoming), tab == CalTab.UPCOMING, if (tab == CalTab.UPCOMING) tabFocus else null) { tab = CalTab.UPCOMING },
                MuiCalTabItem(stringResource(R.string.iptv_calendar_recently_aired), tab == CalTab.RECENT, if (tab == CalTab.RECENT) tabFocus else null) { tab = CalTab.RECENT }
                    .takeIf { !grid },
                MuiCalTabItem(stringResource(R.string.iptv_calendar_airing_today), tab == CalTab.AIRING, if (tab == CalTab.AIRING) tabFocus else null) { tab = CalTab.AIRING },
                MuiCalTabItem(stringResource(R.string.iptv_calendar_following), tab == CalTab.FOLLOWING, if (tab == CalTab.FOLLOWING) tabFocus else null) { tab = CalTab.FOLLOWING },
                MuiCalTabItem(stringResource(R.string.trakt_unaired_hidden), tab == CalTab.HIDDEN, if (tab == CalTab.HIDDEN) tabFocus else null) { tab = CalTab.HIDDEN }
                    .takeIf { hidden.isNotEmpty() || tab == CalTab.HIDDEN },
            )
            com.nuvio.tv.livetv.mui.MuiTheme { com.nuvio.tv.livetv.mui.MuiScale {
                MuiCalendarChrome(
                    viewsShown = mine, view = view,
                    onView = { v -> viewModel.setView(v); if (v != "LIST") tab = CalTab.UPCOMING },
                    filter = filters.firstOrNull { it.selected }?.label, onFilter = { filtering = true }, tabs = tabItems, clock = clock, note = note,
                    onSettings = { gear = true },
                ) {
                    Box(
                        Modifier.fillMaxSize().onFocusChanged { inContent = it.hasFocus }
                            .onPreviewKeyEvent { k ->
                                if (k.type == KeyEventType.KeyDown) {
                                    when (k.nativeKeyEvent.keyCode) {
                                        android.view.KeyEvent.KEYCODE_DPAD_DOWN, android.view.KeyEvent.KEYCODE_DPAD_UP,
                                        android.view.KeyEvent.KEYCODE_DPAD_LEFT, android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> atHome = false
                                    }
                                }
                                false
                            }
                    ) { CompositionLocalProvider(LocalAtHome provides { atHome = true }, LocalCardFocus provides cardFocuses) {
                        when (tab) {
                            CalTab.UPCOMING, CalTab.RECENT -> when {
                                upright && view == "MONTH" -> MuiMonthPhone(filtered, use24h, statusOf, ::open) { options = it }
                                upright && view == "WEEK" -> MuiWeekPhone(filtered, use24h, statusOf, ::open) { options = it }
                                view == "MONTH" -> MuiMonth(filtered, use24h, firstItem, resetKey, restoreKey, statusOf) { d, l -> dayDrawer = d to l }
                                view == "WEEK" -> MuiWeek(filtered, use24h, firstItem, resetKey, restoreKey, statusOf, ::open) { options = it }
                                pool.isEmpty() && state.problem != null && state.entries.isEmpty() -> MuiCalEmpty(
                                    stringResource(R.string.iptv_calendar_check_connection), stringResource(R.string.iptv_calendar_load_failed),
                                    stringResource(R.string.action_retry), firstItem
                                ) { viewModel.refresh() }
                                pool.isEmpty() -> {
                                    val text = when {
                                        state.loading && state.entries.isEmpty() -> stringResource(R.string.iptv_calendar_looking_up)
                                        state.showCount == 0 -> stringResource(R.string.iptv_calendar_empty_nothing_yet)
                                        kind == CalKind.ON_TV -> stringResource(R.string.iptv_calendar_empty_none_in_guide)
                                        tab == CalTab.UPCOMING -> stringResource(R.string.iptv_calendar_empty_nothing_coming)
                                        settings.calendarHideWatched -> stringResource(R.string.iptv_calendar_all_caught_up)
                                        else -> stringResource(R.string.iptv_calendar_empty_nothing_aired)
                                    }
                                    if ((state.loading && state.entries.isEmpty()) || tab == CalTab.RECENT) MuiCalEmpty(text)
                                    else MuiCalEmpty(text, null, stringResource(R.string.iptv_calendar_see_airing_today), firstItem) { tab = CalTab.AIRING }
                                }
                                else -> MuiAgenda(pool, recent, tab == CalTab.RECENT, use24h, firstItem, resetKey, restoreKey, statusOf, ::open) { options = it }
                            }
                            CalTab.AIRING -> when {
                                airing.problem != null && airing.entries.isEmpty() -> MuiCalEmpty(
                                    airing.problem!!, stringResource(R.string.iptv_calendar_load_today_failed),
                                    stringResource(R.string.action_retry), firstItem
                                ) { viewModel.loadAiring(force = true) }
                                airing.entries.isEmpty() ->
                                    if (airing.loading) MuiCalEmpty(stringResource(R.string.iptv_calendar_getting_today))
                                    else MuiCalEmpty(stringResource(R.string.iptv_calendar_no_new_today), null, stringResource(R.string.cd_refresh), firstItem) { viewModel.loadAiring(force = true) }
                                airingShown.isEmpty() -> MuiCalEmpty(stringResource(R.string.iptv_calendar_nothing_with_filter))
                                else -> MuiCalList(
                                    listOf(MuiCalSection(null, airingShown.distinctBy { it.key }.map { rowFor(it) })),
                                    firstItem, resetKey, restoreKey
                                )
                            }
                            CalTab.FOLLOWING -> {
                                if (following.isEmpty()) MuiCalEmpty(
                                    stringResource(R.string.iptv_calendar_following_empty_note),
                                    if (state.loading) stringResource(R.string.iptv_calendar_looking_up) else stringResource(R.string.iptv_calendar_nothing_followed),
                                    stringResource(R.string.iptv_calendar_see_airing_today), firstItem
                                ) { tab = CalTab.AIRING }
                                else MuiCalList(
                                    listOf(MuiCalSection(null, following.map { fw ->
                                        val f = fw.follow
                                        val fe = followEntry(f)
                                        val plain = isPlainFollow(fe)
                                        val base = if (plain) null else statusOf(fe)
                                        MuiCalRow(
                                            key = "follow|" + f.id, time = null, poster = f.poster, title = f.name,
                                            subtitle = if (plain) fe.note else entryLine(fe, use24h, context),
                                            tag = if (f.type == "movie") stringResource(R.string.type_movie).uppercase() else stringResource(R.string.iptv_fix_match_show).uppercase(),
                                            badge = when {
                                                base != null && (base.recording || base.series) -> stringResource(R.string.iptv_gear_recording)
                                                fw.bell -> stringResource(R.string.iptv_guide_reminder_set)
                                                else -> null
                                            },
                                            badgeRed = base != null && (base.recording || base.series),
                                            onOpen = {
                                                if (f.id.startsWith("tvmaze:")) followOptions = fw
                                                else if (!f.isAiring) onOpenDetail(f.id, f.type, f.addonBaseUrl, null, null)
                                                else f.imdbId?.let { onOpenDetail(it, "movie", null, null, null) }
                                            },
                                            onLong = { followOptions = fw },
                                        )
                                    })),
                                    firstItem, resetKey, restoreKey
                                )
                            }
                            CalTab.HIDDEN -> {
                                if (hidden.isEmpty()) MuiCalEmpty(stringResource(R.string.iptv_calendar_no_hidden_shows))
                                else MuiCalList(
                                    listOf(MuiCalSection(null, hidden.distinctBy { it.id }.map { h ->
                                        MuiCalRow(
                                            key = "hidden|" + h.id, time = null, poster = null, title = h.name.ifBlank { h.id },
                                            subtitle = stringResource(com.nuvio.tv.mobile.touchHint(R.string.iptv_calendar_show_again_hint, R.string.iptv_calendar_show_again_touch)), tag = null,
                                            onOpen = { viewModel.unhide(h); focusAfterRemoving(null) }, onLong = {},
                                        )
                                    })),
                                    firstItem, resetKey, restoreKey
                                )
                            }
                        }
                    } }
                }
                if (gear) com.nuvio.tv.ui.screens.settings.CalendarPanel(viewModel, settings) { gear = false }
                if (filtering) com.nuvio.tv.livetv.mui.MuiMenu(
                    title = stringResource(R.string.usenet_filters),
                    items = filters.map { f -> com.nuvio.tv.livetv.mui.MuiItem(f.label, selected = f.selected) { filtering = false; f.onClick() } },
                    focusIndex = filters.indexOfFirst { it.selected }.coerceAtLeast(0),
                    onClose = { filtering = false },
                )
                dayDrawer?.let { (d, list) ->
                    com.nuvio.tv.livetv.mui.MuiMenu(
                        title = dayWord(context, d, today),
                        subtitle = d.format(DateTimeFormatter.ofPattern(datePattern("EEEEdMMMM"))),
                        items = list.map { e ->
                            com.nuvio.tv.livetv.mui.MuiItem(e.title, hint = entryLine(e, use24h, context)) { dayDrawer = null; openIt(e) }
                        },
                        onClose = { dayDrawer = null },
                    )
                }
            } }
        }

        // Opening the Calendar: back on the card you were on (coming back from a game, a show page
        // or the player), else straight onto the first card, else the tabs.
        LaunchedEffect(Unit) {
            delay(300)
            val back = restoreKey
            if (back != null) {
                // Back isn't "at home" unless the card it lands on is the first one (it marks itself).
                atHome = false
                // The rows put that card on screen as they open; give them a moment if needed.
                repeat(6) {
                    runCatching { cardFocuses.requester(back).requestFocus() }
                    delay(80)
                    if (focusedCard[0] == back) return@LaunchedEffect
                }
                atHome = true
            }
            if (runCatching { firstItem.requestFocus() }.isFailure) runCatching { tabFocus.requestFocus() }
        }

        // OK on an episode in your guide: its Live TV options.
        liveCard?.let { e ->
            val close = { liveCard = null }
            CalendarMenu(
                kicker = ct(R.string.iptv_calendar_kicker_live_tv),
                title = e.title,
                subtitle = entryLine(e, use24h, menuContext),
                status = viewModel.status(e),
                actions = liveList(e, close) + listOfNotNull(MenuAction(
                    if (e.kind == CalendarKind.MOVIE) ct(R.string.iptv_calendar_menu_open_movie_page) else ct(R.string.iptv_calendar_menu_show_page),
                    if (e.kind == CalendarKind.EPISODE) ct(R.string.iptv_calendar_menu_show_page_hint) else null
                ) { close(); page(e) }.takeIf { hasPage(e) }),
                onDismiss = close
            )
        }
        // Hold OK: everything for it.
        options?.let { e ->
            val close = { options = null }
            val fromAiringToday = e.key.startsWith("today|")
            val airingFollow = e.key.startsWith("air|")
            val followed = isFollowed(e)
            val extra = buildList {
                if (e.kind == CalendarKind.GAME) {
                    add(MenuAction(ct(R.string.iptv_calendar_menu_open_in_sports)) { close(); page(e) })
                    return@buildList
                }
                if (e.kind == CalendarKind.EPISODE && e.videoId != null && whenOf(e) <= now) {
                    add(MenuAction(ct(R.string.iptv_calendar_menu_find_sources)) { close(); onFindSources(e) })
                }
                if ((e.contentId.startsWith("tt") || e.kind == CalendarKind.EPISODE) && hasPage(e)) {
                    add(MenuAction(
                        when {
                            e.kind == CalendarKind.MOVIE -> ct(R.string.iptv_calendar_menu_open_movie_page)
                            e.episode != null && !fromAiringToday -> ct(R.string.iptv_calendar_menu_open_show_page_at_episode)
                            else -> ct(R.string.iptv_calendar_menu_open_show_page)
                        }
                    ) { close(); page(e) })
                }
                if (e.kind == CalendarKind.EPISODE) {
                    add(MenuAction(if (followed) ct(R.string.iptv_calendar_menu_bell_off) else ct(R.string.iptv_calendar_menu_bell_on),
                        if (followed) null else ct(R.string.iptv_calendar_menu_bell_on_hint_follow)) { close(); viewModel.toggleFollow(e) })
                }
                when {
                    airingFollow -> add(MenuAction(ct(R.string.iptv_calendar_menu_take_off)) { val n = neighbourOf(e); close(); viewModel.toggleFollow(e); focusAfterRemoving(n) })
                    // Airing Today lists every show on today: nothing there is yours to take off.
                    fromAiringToday -> Unit
                    e.kind == CalendarKind.MOVIE && followed -> add(MenuAction(ct(R.string.iptv_calendar_menu_bell_off)) { val n = neighbourOf(e); close(); viewModel.toggleFollow(e); focusAfterRemoving(n) })
                    else -> add(MenuAction(if (e.kind == CalendarKind.MOVIE) ct(R.string.iptv_calendar_menu_hide_movie) else ct(R.string.iptv_calendar_menu_hide_show),
                        ct(R.string.iptv_calendar_menu_hide_hint)) { val n = neighbourOf(e); close(); viewModel.hide(e); focusAfterRemoving(n) })
                }
            }
            CalendarMenu(
                kicker = null,
                title = e.title,
                subtitle = entryLine(e, use24h, menuContext),
                status = viewModel.status(e),
                actions = liveList(e, close) + extra,
                onDismiss = close
            )
        }
        followOptions?.let { fw ->
            val f = fw.follow
            val close = { followOptions = null }
            val fe = followEntry(f).takeIf { !isPlainFollow(it) }
            CalendarMenu(
                kicker = null, title = f.name, subtitle = fe?.let { entryLine(it, use24h, menuContext) }, status = fe?.let { viewModel.status(it) },
                actions = buildList {
                    if (fe != null) addAll(liveList(fe, close))
                    if ((!f.isAiring || f.imdbId != null) && !f.id.startsWith("tvmaze:")) add(MenuAction(if (f.type == "series") ct(R.string.iptv_calendar_menu_open_show_page) else ct(R.string.iptv_calendar_menu_open_movie_page)) {
                        close()
                        if (f.isAiring) onOpenDetail(f.imdbId!!, "movie", null, null, null) else onOpenDetail(f.id, f.type, f.addonBaseUrl, null, null)
                    })
                    val list = following
                    val i = list.indexOfFirst { it.follow.id == f.id }
                    val n = (list.getOrNull(i + 1) ?: list.getOrNull(i - 1))?.let { "follow|" + it.follow.id }
                    if (fw.bell) {
                        // Still followed for you (you're watching it, it's in your Library): it stays.
                        val left = fw.reasons - CalendarReason.BELL
                        val stays = !f.isAiring && left.isNotEmpty()
                        val because = when {
                            CalendarReason.WATCHING in left -> ct(R.string.iptv_calendar_menu_because_watching)
                            CalendarReason.LIBRARY in left -> ct(R.string.iptv_calendar_menu_because_library)
                            else -> ct(R.string.iptv_calendar_menu_because_lists)
                        }
                        add(MenuAction(if (f.isAiring) ct(R.string.iptv_calendar_menu_take_off) else ct(R.string.iptv_calendar_menu_bell_off),
                            if (stays) ct(R.string.iptv_calendar_menu_stays_because, because) else null) {
                            close(); viewModel.toggleFollow(f); if (!stays) focusAfterRemoving(n)
                        })
                    } else {
                        add(MenuAction(ct(R.string.iptv_calendar_menu_bell_on), ct(R.string.iptv_calendar_menu_bell_on_hint)) { close(); viewModel.toggleFollow(f) })
                        add(MenuAction(ct(R.string.iptv_calendar_menu_take_off), ct(R.string.iptv_calendar_menu_hide_hint)) {
                            close(); viewModel.hide(f); focusAfterRemoving(n)
                        })
                    }
                },
                onDismiss = close
            )
        }
        picker?.let { (e, record) ->
            val saved = viewModel.repo.savedChoice(e)
            ChannelPicker(
                label = { viewModel.repo.channelLabel(it) },
                savedText = saved?.first,
                onForget = if (saved == null) null else ({
                    picker = null
                    viewModel.forgetSaved(saved.second)
                }),
                onSearchAll = { picker = null; channelFor = e },
                entry = e,
                record = record,
                options = channels(e).filter { it.stopMs > now || it.catchup },
                now = now,
                use24h = use24h,
                pickedKey = viewModel.repo.savedKey(e),
                isRecording = { viewModel.repo.isRecording(it) },
                onDismiss = { picker = null },
                onPick = { hit, always, holdRecord ->
                    picker = null
                    val had = viewModel.repo.savedKey(e)
                    if (always && had != hit.channelKey) viewModel.setAlways(e, hit)
                    else if (!always && had != null) viewModel.setAlways(e, null)
                    // OK on a channel that isn't showing it yet records it there.
                    if (holdRecord || record || now !in hit.startMs until hit.stopMs) viewModel.record(e, hit)
                    else if (viewModel.watchLive(hit)) onOpenLive()
                }
            )
        }
        channelFor?.let { e ->
            ShowChannelPicker(
                title = e.title,
                initial = e.network.orEmpty(),
                channels = viewModel.repo.channelsForPicker(),
                hasPick = viewModel.repo.showChannel(e.contentId) != null,
                onPick = { ch -> channelFor = null; viewModel.setShowChannel(e, ch) },
                onDismiss = { channelFor = null }
            )
        }
    }
}
