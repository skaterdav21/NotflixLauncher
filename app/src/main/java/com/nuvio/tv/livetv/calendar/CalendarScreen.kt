package com.nuvio.tv.livetv.calendar

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.activity.compose.BackHandler
import com.nuvio.tv.ui.util.tryRequestFocus
import com.nuvio.tv.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.livetv.record.LiveTvNotice
import com.nuvio.tv.livetv.ui.LiveFocusRow
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.livetv.ui.focusedTextColor
import com.nuvio.tv.livetv.ui.formatClock
import com.nuvio.tv.livetv.ui.guideBackdrop
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/** Band and badge colour for a team the feed gives no colour. */
internal val NoTeamColor = Color(0xFF3A4150)

private enum class CalTab { UPCOMING, RECENT, AIRING, FOLLOWING, HIDDEN }
private enum class CalKind { ALL, SHOWS, MOVIES, SPORTS, ON_TV }

/** Holding Up/Down in the List view moves one row this often (ms). */
internal const val HELD_ROW_MS = 180L
internal const val HERO_H = 212

/** Nuvio's card focus: the theme's focus ring, 2 dp, and a 1.02 scale (same as ContentCard). */
internal const val FOCUS_SCALE = 1.02f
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

/** Calendar card keys for a day in the month view. */
internal fun dayKey(day: LocalDate) = "day|$day"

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
    var heroKey by rememberSaveable { mutableStateOf<String?>(null) }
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
    // The header's buttons: Right at the end of the filters goes to List / Week / Month (or
    // Refresh), and Down from those comes back to the end of the filters.
    val viewFocus = remember { FocusRequester() }
    val refreshFocus = remember { FocusRequester() }
    val filterEnd = remember { FocusRequester() }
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
            f.isAiring -> menuContext.getString(R.string.iptv_calendar_follow_on_at, f.channelName ?: menuContext.getString(R.string.iptv_calendar_tv), dayWord(java.time.Instant.ofEpochMilli(f.startMs).atZone(ZoneId.systemDefault()).toLocalDate(), today, menuContext), formatClock(f.startMs, use24h))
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
    val followRows = if (tab == CalTab.FOLLOWING) following.map { it.follow to followEntry(it.follow) } else emptyList()
    // The entry shown big at the top: the one highlighted, else the next thing coming.
    val hero = if (tab == CalTab.FOLLOWING) (followRows.firstOrNull { "follow|" + it.first.id == heroKey } ?: followRows.firstOrNull())?.second
        else pool.firstOrNull { it.key == heroKey } ?: pool.firstOrNull()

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
        e, viewModel.status(e), channels(e), viewModel.repo.bestHit(e), now, use24h,
        viewModel.repo.canWaitForGuide(e), handlers(e, close), menuContext
    )

    Box(Modifier.fillMaxSize().guideBackdrop(settings.guideBackdrop).onFocusChanged { screenFocused = it.hasFocus }) {
        val showHero = when (tab) {
            CalTab.UPCOMING, CalTab.RECENT -> !grid
            CalTab.AIRING -> true
            CalTab.FOLLOWING -> following.isNotEmpty()
            else -> false
        }
        if (showHero) HeroBackdrop(hero, use24h)
        Column(Modifier.fillMaxSize()) {
            // ---------------------------------------------------------------- the big picture
            if (showHero) {
                val st = hero?.let { viewModel.status(it) } ?: CalendarLiveStatus()
                Hero(
                    e = hero,
                    st = st,
                    now = now,
                    use24h = use24h,
                    loading = (state.loading && state.entries.isEmpty()) || (tab == CalTab.AIRING && airing.loading && airing.entries.isEmpty())
                )
            } else {
                Spacer(Modifier.height(24.dp))
                Row(Modifier.padding(start = com.nuvio.tv.mobile.mobileDp(64.dp, 12.dp), end = com.nuvio.tv.mobile.mobileDp(40.dp, 12.dp)), verticalAlignment = Alignment.CenterVertically) {
                    LiveText(
                        when (tab) { CalTab.FOLLOWING -> stringResource(R.string.iptv_calendar_ui_following); CalTab.HIDDEN -> stringResource(R.string.iptv_calendar_ui_hidden_shows); else -> stringResource(R.string.iptv_calendar_ui_calendar) },
                        size = 28.sp, weight = FontWeight.ExtraBold
                    )
                    Spacer(Modifier.width(14.dp))
                    LiveText(
                        when {
                            tab == CalTab.FOLLOWING -> stringResource(R.string.iptv_calendar_ui_followed_count, following.size, following.count { it.bell })
                            tab == CalTab.HIDDEN -> stringResource(R.string.iptv_calendar_ui_left_off_your_calendar)
                            state.loading -> state.progress?.let { (a, b) -> stringResource(R.string.iptv_calendar_ui_looking_up_progress, a, b) } ?: stringResource(R.string.iptv_calendar_ui_looking_up_your_shows)
                            else -> stringResource(R.string.iptv_calendar_ui_times_in_your_time_zone)
                        },
                        size = 13.sp, color = NuvioTheme.colors.TextSecondary
                    )
                }
                Spacer(Modifier.height(12.dp))
            }
            // ---------------------------------------------------------------- where you are: tabs, view, refresh
            Row(
                Modifier.then(if (com.nuvio.tv.mobile.rememberIsMobileView()) Modifier.horizontalScroll(rememberScrollState()) else Modifier).padding(start = com.nuvio.tv.mobile.mobileDp(56.dp, 12.dp), end = com.nuvio.tv.mobile.mobileDp(32.dp, 12.dp), bottom = 2.dp), // The phone's tab row scrolls sideways
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                fun tabMod(on: Boolean) = if (on) Modifier.focusRequester(tabFocus) else Modifier
                if (grid) {
                    val mine = tab == CalTab.UPCOMING || tab == CalTab.RECENT
                    TabPill(stringResource(R.string.iptv_calendar_ui_my_calendar), mine, tabMod(mine)) { tab = CalTab.UPCOMING }
                } else {
                    TabPill(stringResource(R.string.iptv_calendar_ui_upcoming), tab == CalTab.UPCOMING, tabMod(tab == CalTab.UPCOMING)) { tab = CalTab.UPCOMING; heroKey = null }
                    TabPill(stringResource(R.string.iptv_calendar_ui_recently_aired), tab == CalTab.RECENT, tabMod(tab == CalTab.RECENT)) { tab = CalTab.RECENT; heroKey = null }
                }
                TabPill(stringResource(R.string.iptv_calendar_ui_airing_today), tab == CalTab.AIRING, tabMod(tab == CalTab.AIRING)) { tab = CalTab.AIRING; heroKey = null }
                TabPill(stringResource(R.string.iptv_calendar_ui_following), tab == CalTab.FOLLOWING, tabMod(tab == CalTab.FOLLOWING)) { tab = CalTab.FOLLOWING }
                if (hidden.isNotEmpty() || tab == CalTab.HIDDEN) TabPill(stringResource(R.string.iptv_calendar_ui_hidden), tab == CalTab.HIDDEN, tabMod(tab == CalTab.HIDDEN)) { tab = CalTab.HIDDEN }
                if (!com.nuvio.tv.mobile.rememberIsMobileView()) Spacer(Modifier.weight(1f)) else Spacer(Modifier.width(12.dp)) // Fork
                val hasFilters = tab == CalTab.UPCOMING || tab == CalTab.RECENT || tab == CalTab.AIRING
                // Down from the buttons on the right: the end of the filter row under them (not
                // straight into the cards, past the filters).
                val downToFilters = if (hasFilters) Modifier.focusProperties { down = filterEnd } else Modifier
                if (tab == CalTab.UPCOMING || tab == CalTab.RECENT) {
                    Segmented(
                        listOf("LIST" to stringResource(R.string.iptv_calendar_ui_agenda), "WEEK" to stringResource(R.string.iptv_calendar_ui_week), "MONTH" to stringResource(R.string.iptv_calendar_ui_month)), view,
                        selectedModifier = Modifier.focusRequester(viewFocus),
                        modifier = downToFilters
                    ) { v ->
                        viewModel.setView(v); heroKey = null
                        if (v != "LIST") tab = CalTab.UPCOMING
                    }
                    Spacer(Modifier.width(6.dp))
                }
                // The last button on the row: Right stays here.
                IconPill(Modifier.focusRequester(refreshFocus).then(downToFilters).focusProperties { right = FocusRequester.Cancel }) {
                    if (tab == CalTab.AIRING) viewModel.loadAiring(force = true) else viewModel.refresh()
                }
            }
            // ---------------------------------------------------------------- what you see: filters (quieter)
            if (tab == CalTab.UPCOMING || tab == CalTab.RECENT || tab == CalTab.AIRING) {
                Row(
                    Modifier.then(if (com.nuvio.tv.mobile.rememberIsMobileView()) Modifier.horizontalScroll(rememberScrollState()) else Modifier).padding(start = com.nuvio.tv.mobile.mobileDp(64.dp, 12.dp), end = com.nuvio.tv.mobile.mobileDp(32.dp, 12.dp), bottom = 8.dp), // The phone's filter row scrolls sideways
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // The last button on this row: Right goes across to List / Week / Month (the
                    // buttons above on the right; Refresh on Airing today), never down into the
                    // cards. Down from those buttons comes back here.
                    val endMod = Modifier.focusRequester(filterEnd).focusProperties {
                        right = if (tab == CalTab.AIRING) refreshFocus else viewFocus
                    }
                    when (tab) {
                        CalTab.UPCOMING, CalTab.RECENT -> {
                            val switchShown = tab == CalTab.RECENT && !grid
                            Pill(stringResource(R.string.iptv_cx_all), kind == CalKind.ALL, quiet = true) { kind = CalKind.ALL; heroKey = null }
                            Pill(stringResource(R.string.iptv_calendar_ui_shows), kind == CalKind.SHOWS, quiet = true) { kind = CalKind.SHOWS; heroKey = null }
                            Pill(stringResource(R.string.iptv_calendar_ui_movies), kind == CalKind.MOVIES, quiet = true) { kind = CalKind.MOVIES; heroKey = null }
                            if (kind == CalKind.SPORTS || all.any { it.kind == CalendarKind.GAME }) Pill(stringResource(R.string.iptv_calendar_ui_sports), kind == CalKind.SPORTS, quiet = true) { kind = CalKind.SPORTS; heroKey = null }
                            Pill(stringResource(R.string.iptv_calendar_ui_on_my_tv), kind == CalKind.ON_TV, if (switchShown) Modifier else endMod, quiet = true) { kind = CalKind.ON_TV; heroKey = null }
                            if (switchShown) {
                                Divider()
                                SwitchPill(stringResource(R.string.iptv_calendar_ui_unwatched_only), settings.calendarHideWatched, endMod) { viewModel.setHideWatched(!settings.calendarHideWatched); heroKey = null }
                            }
                        }
                        CalTab.AIRING -> {
                            Pill(stringResource(R.string.iptv_cx_all), airFilter == AirFilter.ALL, quiet = true) { airFilter = AirFilter.ALL; heroKey = null }
                            Pill(stringResource(R.string.iptv_calendar_ui_prime_time), airFilter == AirFilter.PRIME, quiet = true) { airFilter = AirFilter.PRIME; heroKey = null }
                            Pill(stringResource(R.string.iptv_calendar_ui_streaming), airFilter == AirFilter.STREAMING, quiet = true) { airFilter = AirFilter.STREAMING; heroKey = null }
                            Pill(stringResource(R.string.iptv_calendar_ui_following), airFilter == AirFilter.FOLLOWING, quiet = true) { airFilter = AirFilter.FOLLOWING; heroKey = null }
                            Divider()
                            // A switch, not a filter: news and talk shows in the list, or left out.
                            SwitchPill(stringResource(R.string.iptv_calendar_ui_news_talk_shows), !settings.calendarSkipNewsTalk, endMod) { viewModel.setSkipNewsTalk(!settings.calendarSkipNewsTalk) }
                        }
                        else -> Unit
                    }
                }
            } else {
                Spacer(Modifier.height(8.dp))
            }
            // ---------------------------------------------------------------- what's on
            Box(
                Modifier.weight(1f).fillMaxWidth()
                    .onFocusChanged { inContent = it.hasFocus }
                    // Any move among the cards leaves "home" (landing back on it marks it again).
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
                val onFocus: (CalendarEntry) -> Unit = { heroKey = it.key }
                val status: (CalendarEntry) -> CalendarLiveStatus = { viewModel.status(it) }
                when (tab) {
                    CalTab.UPCOMING, CalTab.RECENT -> when {
                        view == "MONTH" -> MonthView(
                            entries = filtered, use24h = use24h, now = now, firstFocus = firstItem, reset = resetKey, restore = restoreKey,
                            status = status, onOpen = ::open, onOptions = { options = it }
                        )
                        view == "WEEK" -> WeekView(
                            entries = filtered, use24h = use24h, now = now, firstFocus = firstItem, reset = resetKey, restore = restoreKey,
                            status = status, onOpen = ::open, onOptions = { options = it }
                        )
                        pool.isEmpty() && state.problem != null && state.entries.isEmpty() -> EmptyNote(
                            text = stringResource(R.string.iptv_calendar_ui_check_your_connection_and_try_again),
                            headline = stringResource(R.string.iptv_calendar_ui_couldn_t_load_the_calendar),
                            action = stringResource(R.string.iptv_calendar_ui_retry), actionFocus = firstItem, onAction = { viewModel.refresh() }
                        )
                        pool.isEmpty() -> {
                            val text = when {
                                state.loading && state.entries.isEmpty() -> stringResource(R.string.iptv_calendar_ui_looking_up_your_shows)
                                state.showCount == 0 -> stringResource(R.string.iptv_calendar_ui_nothing_here_yet_shows_you_watch)
                                kind == CalKind.ON_TV -> stringResource(R.string.iptv_calendar_ui_none_of_your_shows_are_in)
                                tab == CalTab.UPCOMING -> stringResource(R.string.iptv_calendar_ui_nothing_coming_up_in_the_next)
                                settings.calendarHideWatched -> stringResource(R.string.iptv_calendar_ui_you_re_all_caught_up)
                                else -> stringResource(R.string.iptv_calendar_ui_nothing_aired_in_the_last_month)
                            }
                            val loadingNow = state.loading && state.entries.isEmpty()
                            if (loadingNow || tab == CalTab.RECENT) EmptyNote(text)
                            else EmptyNote(text, action = stringResource(R.string.iptv_calendar_ui_see_what_s_airing_today), actionFocus = firstItem, onAction = { tab = CalTab.AIRING; heroKey = null })
                        }
                        else -> DayRows(
                            entries = pool,
                            newestFirst = tab == CalTab.RECENT,
                            use24h = use24h, now = now, firstFocus = firstItem, reset = resetKey, restore = restoreKey,
                            status = status,
                            onFocus = onFocus, onOpen = ::open, onOptions = { options = it }
                        )
                    }
                    CalTab.AIRING -> when {
                        airing.problem != null && airing.entries.isEmpty() -> EmptyNote(
                            text = airing.problem!!, headline = stringResource(R.string.iptv_calendar_ui_couldn_t_load_today_s_shows),
                            action = stringResource(R.string.iptv_calendar_ui_retry), actionFocus = firstItem, onAction = { viewModel.loadAiring(force = true) }
                        )
                        airing.entries.isEmpty() ->
                            if (airing.loading) EmptyNote(stringResource(R.string.iptv_calendar_ui_getting_today_s_shows))
                            else EmptyNote(stringResource(R.string.iptv_calendar_ui_no_new_episodes_found_for_today), action = stringResource(R.string.iptv_calendar_ui_refresh), actionFocus = firstItem, onAction = { viewModel.loadAiring(force = true) })
                        airingShown.isEmpty() -> EmptyNote(stringResource(R.string.iptv_calendar_ui_nothing_here_with_this_filter))
                        else -> PosterGrid(
                            entries = airingShown, use24h = use24h, firstFocus = firstItem, reset = resetKey,
                            isFollowed = ::isFollowed, status = status,
                            onFocus = onFocus, onOpen = ::open, onOptions = { options = it }
                        )
                    }
                    CalTab.FOLLOWING -> {
                        if (following.isEmpty()) EmptyNote(
                            stringResource(R.string.iptv_calendar_ui_following_empty),
                            headline = if (state.loading) stringResource(R.string.iptv_calendar_ui_looking_up_your_shows) else stringResource(R.string.iptv_calendar_ui_nothing_followed_yet),
                            action = stringResource(R.string.iptv_calendar_ui_see_what_s_airing_today), actionFocus = firstItem, onAction = { tab = CalTab.AIRING; heroKey = null }
                        )
                        else FollowingGrid(
                            following = following, entries = all, now = now, use24h = use24h, firstFocus = firstItem, reset = resetKey,
                            seriesOn = { f -> viewModel.plans.value.any { it.kind == CalendarPlan.SERIES && (it.contentId == f.id || it.contentId == f.imdbId) } },
                            statusOf = { f -> followEntry(f).takeIf { !isPlainFollow(it) }?.let { e -> viewModel.status(e) } },
                            onFocus = { f -> heroKey = "follow|" + f.id },
                            onOpen = { fw ->
                                val f = fw.follow
                                // No page for a show TVmaze alone knows: its options instead.
                                if (f.id.startsWith("tvmaze:")) followOptions = fw
                                else if (!f.isAiring) onOpenDetail(f.id, f.type, f.addonBaseUrl, null, null)
                                else f.imdbId?.let { onOpenDetail(it, "movie", null, null, null) }
                            },
                            onOptions = { followOptions = it }
                        )
                    }
                    CalTab.HIDDEN -> {
                        if (hidden.isEmpty()) EmptyNote(stringResource(R.string.iptv_calendar_ui_no_hidden_shows))
                        else LazyColumn(
                            Modifier.padding(start = com.nuvio.tv.mobile.mobileDp(64.dp, 12.dp), end = com.nuvio.tv.mobile.mobileDp(40.dp, 12.dp)),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            contentPadding = PaddingValues(bottom = 30.dp)
                        ) {
                            val list = hidden.distinctBy { it.id }
                            items(list, key = { it.id }) { h ->
                                LiveFocusRow(
                                    modifier = Modifier.fillMaxWidth().then(if (h == list.first()) Modifier.focusRequester(firstItem).homeMark() else Modifier),
                                    onClick = { viewModel.unhide(h); focusAfterRemoving(null) }
                                ) { focused ->
                                    LiveText(h.name.ifBlank { h.id }, size = 17.sp, weight = FontWeight.SemiBold, color = focusedTextColor(focused), modifier = Modifier.weight(1f))
                                    LiveText(stringResource(com.nuvio.tv.mobile.touchHint(R.string.iptv_calendar_ok_show_it_on_the_calendar_again, R.string.iptv_calendar_show_again_touch)), size = 12.sp, color = focusedTextColor(focused).copy(alpha = 0.7f))
                                }
                            }
                        }
                    }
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
