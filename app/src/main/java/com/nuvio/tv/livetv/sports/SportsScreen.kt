@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.sports

import com.nuvio.tv.mobile.LocalStatusBarRoom
import com.nuvio.tv.ui.theme.NuvioPrimitives

import com.nuvio.tv.ui.theme.NuvioColors

import com.nuvio.tv.R
import com.nuvio.tv.ui.util.tryRequestFocus

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.material.icons.outlined.Event
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.nuvio.tv.livetv.model.LiveSubtitleAppearance
import com.nuvio.tv.livetv.record.LiveTvNotice
import com.nuvio.tv.livetv.ui.LivePlayerSurface
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.livetv.ui.formatClock
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type

/** Asks the Sports page to do something when it opens (from Settings, a reminder…). */
object SportsLaunch {
    @Volatile private var openPicker = false
    @Volatile private var openEvent: String? = null

    fun openPicker() { openPicker = true }
    @Volatile private var openArrange = false
    /** Open Follow Teams & Leagues straight on Arrange My Sports (from Sports settings). */
    fun openArrange() { openArrange = true; openPicker = true }
    fun takeOpenArrange(): Boolean = openArrange.also { openArrange = false }
    fun takeOpenPicker(): Boolean = openPicker.also { openPicker = false }
    /** Where a game was opened from (a page's route and its name), for Back on the game page. */
    data class Origin(val route: String, val label: String)
    /** An [Origin] route meaning "Live TV, full screen" (a game opened from the player's Games list). */
    const val LIVE_FULLSCREEN = "livetv_fullscreen"
    @Volatile private var openFrom: Origin? = null
    /** Open a game. [from]: the page it was opened from; Back on the game goes back there. */
    fun openEvent(id: String, from: Origin? = null) { openEvent = id; openFrom = from }
    fun takeOpenEvent(): String? = openEvent.also { openEvent = null }
    /** The pending game to open, without clearing it: the Sports page only takes it once the game is loaded. */
    fun peekOpenEvent(): String? = openEvent
    fun takeOpenFrom(): Origin? = openFrom.also { openFrom = null }

    /** A replay from the start, for Live TV to start when it opens. */
    data class Catchup(val channelKey: String, val program: com.nuvio.tv.livetv.model.EpgProgram)

    /** A network channel can return to Sports without having an associated game. */
    private data class SportsReturn(val eventId: String?)
    /** Live TV was opened from the Sports page (Back goes back there), and on which game. */
    @Volatile private var returnTo: SportsReturn? = null
    @Volatile private var focusEvent: String? = null
    @Volatile private var returnSetAt = 0L
    fun openedFromSports(eventId: String? = null) { returnTo = SportsReturn(eventId); focusEvent = eventId; lastReplay = null; returnSetAt = System.currentTimeMillis() }
    /** Back goes to the game, even when this live channel has already moved on to another show. */
    fun openedLiveChannelFromEndedGame(eventId: String) {
        openedFromSports()
        focusEvent = eventId
        pickGame(null, null)
        catchup = null
    }
    fun takeReturnToSports(): Boolean = (returnTo != null).also { returnTo = null }
    val isWatchingFromSports: Boolean get() = returnTo != null
    val watchingEventId: String? get() = returnTo?.eventId
    fun clearReturn() { returnTo = null; focusEvent = null; lastReplay = null }
    /** Live TV closed some other way: Back there no longer goes to Sports. */
    fun dropReturn() {
        // Not while Live TV is still opening (its screens are swapped in once on the way).
        if (System.currentTimeMillis() - returnSetAt > 5_000) returnTo = null
    }
    fun takeFocusEvent(): String? = focusEvent.also { focusEvent = null }
    fun peekFocusEvent(): String? = focusEvent // Fork
    /** The replay or highlight last played from a game page: the highlight goes back on it. */
    @Volatile private var lastReplay: String? = null
    fun watchedReplay(channelKey: String) { lastReplay = channelKey }
    fun takeLastReplay(): String? = lastReplay.also { lastReplay = null }

    /**
     * The game picked to watch and its channel. One channel often carries several games (a league
     * channel, a network's whole afternoon), so only the picked game's card says PLAYING.
     */
    private var picked by mutableStateOf<Pair<String, String>?>(null)
    fun pickGame(eventId: String?, channelKey: String?) {
        picked = if (eventId != null && channelKey != null) channelKey to eventId else null
        SportsLive.picked.value = picked
    }
    /** The game picked on [channelKey], or null when that channel wasn't started from a game. */
    fun pickedGame(channelKey: String?): String? =
        picked?.takeIf { channelKey != null && it.first == channelKey }?.second

    @Volatile private var catchup: Catchup? = null
    fun catchup(c: Catchup) { catchup = c }
    fun takeCatchup(): Catchup? = catchup.also { catchup = null }
}

private val gameSelectKeys = setOf(
    android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER,
    android.view.KeyEvent.KEYCODE_NUMPAD_ENTER, android.view.KeyEvent.KEYCODE_BUTTON_A,
)

internal const val CHIP_MINE = "mine"
internal const val CHIP_LIVE = "live"
internal const val CHIP_ALL = "all"
/** A league from the top bar: "lg:" + its id. */
internal const val CHIP_LEAGUE = "lg:"
/** A sport you follow: My Teams' rows for that sport only ("sp:" + the sport's name). */
internal const val CHIP_SPORT = "sp:"
/** Tables: your leagues' tables (see SportsTables). */
internal const val CHIP_TABLES = "tables"
internal const val CHIP_NETWORKS = "networks"

/** Width of the game list next to the video window. */
internal val LIST_WIDTH = 470.dp

/**
 * The Sports page. With the video window on (the default): the games on the left and a video
 * window on the right, where games play while you browse. With it off: the same cards, two to a
 * row across the whole width, and games open full screen.
 *
 *  - OK on a live game follows Game Autoplay. Other games open their details.
 *  - Hold OK opens live game details when autoplay is enabled.
 *  - On the game page, OK on a channel plays it in the window; OK on it again goes full screen.
 *
 * The window is the same video player as Live TV's preview and full screen, so the picture
 * carries on without restarting from the list to the game page, to full screen and back.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SportsScreen(
    /** Live TV is playing the picked channel: open it full screen. */
    onOpenLive: () -> Unit,
    /** Back on a game opened from another page (the Calendar): that page's route. */
    onReturnTo: (route: String) -> Unit = {},
    viewModel: SportsViewModel = hiltViewModel(),
    onOpenMultiview: (String?) -> Unit = {}
) {
    val events = viewModel.events.collectAsStateWithLifecycle()
    val known by viewModel.known.collectAsStateWithLifecycle()
    val matches by viewModel.matches.collectAsStateWithLifecycle()
    val follows by viewModel.follows.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val clock = viewModel.now.collectAsStateWithLifecycle()
    val now by remember(clock) {
        derivedStateOf(structuralEqualityPolicy()) { clock.value / 60_000L * 60_000L }
    }
    val use24h by viewModel.use24h.collectAsStateWithLifecycle()
    val loading by viewModel.loading.collectAsStateWithLifecycle()
    val matching by viewModel.matching.collectAsStateWithLifecycle()
    val problem by viewModel.problem.collectAsStateWithLifecycle()
    val updatedAt by viewModel.updatedAt.collectAsStateWithLifecycle()
    // Scores refresh quietly. Only when they haven't been updated for a while (no connection, or
    // the scores service is down) does the corner say how old they are.
    val updatedAgo = stringResource(R.string.iptv_sports_scores_updated_ago, SportsStale.ageText(androidx.compose.ui.platform.LocalContext.current, now - updatedAt))
    val updateNote: String? =
        if (!loading && updatedAt > 0L && now - updatedAt > 10 * 60_000L) sportsText(R.string.sportsui_scores_updated, SportsStale.ageText(now - updatedAt))
        else null
    val hasChannels by viewModel.hasChannels.collectAsStateWithLifecycle()
    val playingKey by viewModel.playingKey.collectAsStateWithLifecycle()
    // The background: the highlighted game's team colours, else the theme's (SportsBackdrop).
    val backdropPainter = remember { SportsBackdropPainter() }


    // Keep the selected page current while a game is open. Only the hub reads the value.
    val preparedPage = viewModel.pageData.collectAsStateWithLifecycle()
    var day by rememberSaveable { mutableIntStateOf(0) }
    var chip by rememberSaveable { mutableStateOf<String?>(null) }
    // All Events' sport row (Football…): kept here with the day and filter, so opening a game and coming back finds it still picked.
    var allSportPick by rememberSaveable { mutableStateOf<String?>(null) }
    // All Events' league row (under the sports): one league of the picked sport, or all of them.
    var leaguePick by rememberSaveable { mutableStateOf<String?>(null) }
    // The game card under the highlight on the page (its preview and table show beside the list
    // while nothing plays in the window). State, read only by that panel, so moving the highlight
    // doesn't redraw the list.
    val hubFocus = remember { mutableStateOf<String?>(null) }
    val gameCardFocus = remember { GameCardFocus() }
    var focusedGameId by remember { mutableStateOf<String?>(null) }
    val hasFocusedGame by remember {
        derivedStateOf(structuralEqualityPolicy()) { focusedGameId != null }
    }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    // The page the open game came from (the Calendar): Back goes back there, not to the hub.
    var fromRoute by rememberSaveable { mutableStateOf<String?>(null) }
    var fromLabel by rememberSaveable { mutableStateOf<String?>(null) }
    // Set when Back took you back there: next time Sports opens, it opens on the hub.
    var leftForOrigin by rememberSaveable { mutableStateOf(false) }
    var picker by rememberSaveable { mutableStateOf(false) }
    // A game asked for (Calendar, a reminder, a launcher card) opens straight away, before the
    // first frame (the hub used to flash first and grab the highlight).
    remember {
        val asked = SportsLaunch.takeOpenEvent()
        val from = SportsLaunch.takeOpenFrom()
        if (asked != null) {
            openId = asked; fromRoute = from?.route; fromLabel = from?.label; leftForOrigin = false
        } else if (leftForOrigin) {
            // Last time Back went from a game to where it was opened: this visit starts on the hub.
            openId = null; fromRoute = null; fromLabel = null; leftForOrigin = false
        } else if (fromRoute != null) {
            // Sports opened again (the side menu) with that game still showing: it's now a Sports page like any
            // other, so Back goes to the hub instead of to the page the game first came from (Home, say), which
            // left the rest of Sports out of reach.
            fromRoute = null; fromLabel = null
        }
        true
    }
    com.nuvio.tv.mobile.MobileSportsTurn.Opened(openId, fromRoute?.let { SportsLaunch.Origin(it, fromLabel.orEmpty()) })
    var fixFor by remember { mutableStateOf<SportsEvent?>(null) }
    var overtimeFor by remember { mutableStateOf<SportsEvent?>(null) }
    // A game opened from the row of games across the top of a game page (the highlight stays there).
    var openedFromStrip by remember { mutableStateOf(false) }
    val windowInUse by viewModel.windowInUse.collectAsStateWithLifecycle()
    // A league's whole table, opened from a game page (Back goes back to the game).
    var tableReq by remember { mutableStateOf<TableRequest?>(null) }
    // Back from a game (or Pick Your Teams): the highlight goes back to where you were.
    val requesters = remember { HashMap<String, FocusRequester>() }
    fun requesterFor(id: String) = requesters.getOrPut(id) { FocusRequester() }
    var returnTo by remember { mutableStateOf<String?>(null) }
    // Kept while a game is open, so the list is where you left it when you come back.
    val listState = rememberLazyListState()
    // My Sports shows about two rows. Keep nearby rows ready when focus scrolls back to them.
    val rowsCacheWindow = remember { LazyLayoutCacheWindow(aheadFraction = 1f, behindFraction = 1f) }
    val rowsState = rememberLazyListState(cacheWindow = rowsCacheWindow)
    val rowStates = remember { HashMap<String, androidx.compose.foundation.lazy.LazyListState>() }
    // The card last highlighted (not page state: moving the highlight mustn't redraw the page).
    val rowFocus = remember { arrayOfNulls<String>(1) }
    var rowsReturning by remember { mutableStateOf(false) }
    // The side menu closing: back to the game you were on, unless the menu was opened from the top bar.
    val menuContentFocus = com.nuvio.tv.LocalContentFocusRequester.current
    val lastOnTopBar = remember { booleanArrayOf(false) }
    // The top bar's first button (My Sports): where Back goes if the page's own button can't take it.
    val sportsFirstChip = remember { FocusRequester() }
    val hubFocusManager = androidx.compose.ui.platform.LocalFocusManager.current
    // The button of the page you're on (Back takes the highlight up to it).
    val sportsPageChip = remember { FocusRequester() }
    var topBarFocused by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val openSidebar = com.nuvio.tv.LocalOpenSidebar.current

    // ---- the video window: the shared player, shown where the page puts its slot
    val videoOn = settings.videoWindow && hasChannels
    var playerRef by remember { mutableStateOf<androidx.media3.common.Player?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestVideoOnForLeave = androidx.compose.runtime.rememberUpdatedState(videoOn)
    DisposableEffect(videoOn, lifecycleOwner) {
        var attachedPlayer = if (videoOn) viewModel.attachPlayer() else null
        fun bind() {
            if (!videoOn) return
            if (attachedPlayer !== viewModel.player) {
                viewModel.detachPlayer()
                attachedPlayer = viewModel.attachPlayer()
            }
            playerRef = attachedPlayer
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> bind()
                Lifecycle.Event.ON_PAUSE -> playerRef = null
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) bind()
        // Preserve the existing lease across app backgrounding; only rebind a released player.
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (videoOn) viewModel.detachPlayer()
            playerRef = null
        }
    }
    // Leaving the page (Settings, another page): its window's channel starts again on return,
    // as Live TV's preview does. Disposed before the player above is let go.
    DisposableEffect(viewModel) {
        onDispose { if (latestVideoOnForLeave.value) viewModel.rememberWindowOnLeave() }
    }
    val previewReturn by viewModel.previewReturn.pending.collectAsStateWithLifecycle()
    // Reuse Sports' current source/parental rules, only when a preview needs to return.
    val returnSource = if (previewReturn != null) hiltViewModel<SportsWatchViewModel>() else null
    val latestReturnSource = androidx.compose.runtime.rememberUpdatedState(returnSource)
    val latestVideoOn = androidx.compose.runtime.rememberUpdatedState(videoOn)
    LaunchedEffect(viewModel, lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            // The request is prepared by the click after this block has run. Read it again only
            // on the page's next resume, never while Multiview is opening or on a game's page.
            val request = viewModel.previewReturn.pending.value ?: return@repeatOnLifecycle
            // A retained page's lifecycle can resume before its state collector recomposes it.
            val source = withTimeoutOrNull(5_000L) {
                snapshotFlow { latestReturnSource.value }.first { it != null }
            } ?: return@repeatOnLifecycle
            val channel = if (latestVideoOn.value && source.currentProfile.value == request.profileId) {
                withTimeoutOrNull(5_000L) {
                    source.allowedChannels.first { channels ->
                        channels.any { it.key == request.channelKey && source.mayPlay(it) }
                    }
                        .firstOrNull { it.key == request.channelKey }
                }
            } else null
            val stillWanted = viewModel.mayResumeAfterLeaving(request)
            if (viewModel.previewReturn.pending.value != request) return@repeatOnLifecycle
            val allowed = channel?.takeIf {
                stillWanted && !viewModel.hasPlaybackSelection && latestVideoOn.value && source.mayPlay(it)
            }
            if (viewModel.previewReturn.finish(request, source.currentProfile.value) && allowed != null) {
                viewModel.playChannelHere(allowed)
                SportsLaunch.pickGame(request.eventId, allowed.key)
                playerRef = viewModel.player
            }
        }
    }
    // A game playing in the window: keep the TV awake (no screen saver), as Live TV does.
    val playingNow by viewModel.playingNow.collectAsStateWithLifecycle()
    com.nuvio.tv.livetv.ui.KeepScreenAwake(videoOn && playingNow)
    var slot by remember { mutableStateOf<Rect?>(null) }
    var root by remember { mutableStateOf<Rect?>(null) }
    val videoSlot: @Composable (Modifier) -> Unit = { m -> VideoSlot(m) { slot = it } }

    // A phone's Sports page starts with nothing playing (not what Live TV had on)
    LaunchedEffect(Unit) { if (com.nuvio.tv.mobile.MobileMode.scaffoldShown && !rowsReturning && SportsLaunch.peekFocusEvent() == null) viewModel.stopPlayback() }
    DisposableEffect(Unit) {
        viewModel.repo.setViewing(true)
        onDispose { viewModel.repo.setViewing(false) }
    }
    LaunchedEffect(Unit) {
        // Back from watching a game: the highlight goes back on it.
        SportsLaunch.takeFocusEvent()?.let { if (openId == null) { returnTo = it; rowsReturning = true } }
        if (SportsLaunch.takeOpenPicker() || viewModel.isFirstVisit()) picker = true
    }

    // Hold OK can wait for the game's first channel in the background.
    var pendingPlay by remember { mutableStateOf<SportsEvent?>(null) }
    val autoplayPickSource = stringResource(R.string.iptv_sports_autoplay_pick_source)
    val noticeContext = androidx.compose.ui.platform.LocalContext.current
    val sportsTitle = stringResource(R.string.remote_screen_sports)
    val noneShowGame = stringResource(R.string.sportsui_none_show_game)
    data class WatchRequest(val event: SportsEvent, val mode: SportsAutoplayMode, val matches: List<ChannelMatch>)
    var watchRequest by remember { mutableStateOf<WatchRequest?>(null) }

    fun watchNow(event: SportsEvent, visibleMatches: List<ChannelMatch> = matches[event.id].orEmpty()) {
        pendingPlay = null
        watchRequest = WatchRequest(event, settings.gameAutoplay, visibleMatches)
    }

    fun showDetails(event: SportsEvent) {
        watchRequest = null
        pendingPlay = null
        openId = event.id
    }

    fun openGame(event: SportsEvent) {
        if (settings.gameAutoplay != SportsAutoplayMode.OFF && event.state == GameState.LIVE) watchNow(event)
        else showDetails(event)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) watchRequest = null
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(watchRequest) {
        val request = watchRequest ?: return@LaunchedEffect
        val candidates = request.matches.ifEmpty {
            viewModel.repo.findChannelsNow(request.event)
            withTimeoutOrNull(6_000L) {
                viewModel.matches.first { !it[request.event.id].isNullOrEmpty() }[request.event.id].orEmpty()
            }.orEmpty()
        }
        val selected = viewModel.autoplaySource(request.event, candidates, request.mode, settings.gameAutoplayChecks)
        val started = selected != null && viewModel.startAutoplay(request.event, selected)
        watchRequest = null
        if (started) onOpenLive() else {
            openId = request.event.id
            // Nothing found at all: say so, rather than "choose from the channels" with none listed.
            if (selected == null) LiveTvNotice.show(if (candidates.isEmpty()) noneShowGame else autoplayPickSource)
        }
    }

    /** Full screen in Live TV (from the start when the game is over). */
    fun watch(ev: SportsEvent, m: ChannelMatch?) {
        if (SportsWatchPolicy.needsEndedChannelPicker(ev, m)) {
            overtimeFor = ev
            return
        }
        if (m == null) {
            if (!hasChannels) LiveTvNotice.show(sportsText(R.string.sportsui_no_playlist_go))
            else {
                LiveTvNotice.show(sportsText(R.string.sportsui_looking_channel, ev.title))
                pendingPlay = ev
                viewModel.repo.findChannelsNow(ev)
            }
            return
        }
        SportsLaunch.openedFromSports(ev.id)
        SportsLaunch.pickGame(ev.id, m.channel.key)
        if (ev.state == GameState.POST) viewModel.watchFromStart(ev, m) else viewModel.watch(m)
        onOpenLive()
    }
    fun fromStart(ev: SportsEvent, m: ChannelMatch) {
        SportsLaunch.openedFromSports(ev.id)
        if (viewModel.watchFromStart(ev, m)) onOpenLive()
        else LiveTvNotice.show(sportsText(R.string.sportsui_cant_replay, m.channel.name))
    }
    /** A channel picked on the game page: in the window (again: full screen), or full screen. */
    fun choose(ev: SportsEvent, m: ChannelMatch) {
        when {
            !videoOn -> watch(ev, m)
            ev.state == GameState.POST -> watch(ev, m)
            playingKey == m.channel.key -> watch(ev, m)
            else -> { SportsLaunch.pickGame(ev.id, m.channel.key); viewModel.playHere(m) }
        }
    }
    /** Hold OK on a game: its best channel, straight away. */
    fun quickWatch(ev: SportsEvent) {
        if (settings.gameAutoplay != SportsAutoplayMode.OFF && ev.state == GameState.LIVE) {
            watchNow(ev)
            return
        }
        val m = matches[ev.id]?.firstOrNull()
        if (m == null && ev.state == GameState.POST) {
            overtimeFor = ev
            return
        }
        when {
            m == null && !hasChannels -> LiveTvNotice.show(sportsText(R.string.sportsui_no_playlist_go))
            m == null -> {
                // Don't just say so: start looking for it now, and play it when it's found.
                LiveTvNotice.show(sportsText(R.string.sportsui_looking_channel, ev.title))
                pendingPlay = ev
                viewModel.repo.findChannelsNow(ev)
            }
            videoOn && ev.state != GameState.POST -> { SportsLaunch.pickGame(ev.id, m.channel.key); viewModel.playHere(m) }
            else -> watch(ev, m)
        }
    }

    LaunchedEffect(pendingPlay, matches) {
        val ev = pendingPlay ?: return@LaunchedEffect
        val m = matches[ev.id]?.firstOrNull() ?: return@LaunchedEffect
        pendingPlay = null
        LiveTvNotice.show(sportsText(R.string.sportsui_found_channel, m.channel.name, ev.title))
        if (videoOn && ev.state != GameState.POST) { SportsLaunch.pickGame(ev.id, m.channel.key); viewModel.playHere(m) } else watch(ev, m)
    }
    // Gives up on a request that finds nothing (the search itself stops after about ten minutes).
    LaunchedEffect(pendingPlay) {
        if (pendingPlay == null) return@LaunchedEffect
        kotlinx.coroutines.delay(10 * 60_000L)
        pendingPlay = null
    }

    // Back up to the top bar (Left: its first button, My Sports, so one more Left opens Nuvio's
    // menu; Back: the button of the page you're on, so one more Back opens the menu).
    fun hubToTop(toPage: Boolean = false) {
        scope.launch {
            // Only lists that have been on screen: scrolling one that never was (All Events while
            // you're on My Sports) waits for it to be drawn, so Back did nothing.
            if (listState.layoutInfo.totalItemsCount > 0) runCatching { listState.scrollToItem(0) }
            if (rowsState.layoutInfo.totalItemsCount > 0) runCatching { rowsState.scrollToItem(0) }
            repeat(2) { androidx.compose.runtime.withFrameNanos { } }
            val done = (toPage && sportsPageChip.tryRequestFocus()) ||
                sportsFirstChip.tryRequestFocus()
            if (!done) openSidebar()
        }
    }
    // Hold Back: full screen on what's playing in the window (like Live TV's guide). Nothing
    // playing: Back works as usual.
    val hostActivity = androidx.compose.ui.platform.LocalContext.current as? com.nuvio.tv.MainActivity
    // The Watch button gains focus while OK is still down. Drain that gesture
    // across the page change, but always allow the next fresh press.
    var drainGameHold by remember { mutableStateOf(false) }
    var backStartedHere by remember { mutableStateOf(false) }
    fun backToFullscreen() {
        val key = playingKey ?: return
        SportsLaunch.openedFromSports(playingEventId(key, events.value, matches, System.currentTimeMillis()))
        onOpenLive()
    }
    com.nuvio.tv.livetv.ui.FrameMeter("Sports")
    // A finished game's replays are looked for as soon as its card is highlighted.
    DisposableEffect(viewModel) {
        val warm: (SportsEvent) -> Unit = { lastOnTopBar[0] = false; hubFocus.value = it.id; viewModel.repo.warmGame(it) }
        val focus: (Any, SportsEvent, Boolean) -> Unit = { owner, event, focused ->
            val previous = focusedGameId
            val current = gameCardFocus.update(owner, event.id, focused)
            focusedGameId = current
            if (previous != null && previous != current) viewModel.repo.cancelPendingReplayPrefetch(previous)
        }
        GameFocus.onGame = warm
        GameFocus.onFocusChanged = focus
        onDispose {
            if (GameFocus.onGame === warm) {
                GameFocus.onGame = null
                viewModel.repo.cancelPendingReplayPrefetch()
            }
            if (GameFocus.onFocusChanged === focus) GameFocus.onFocusChanged = null
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { root = it.boundsInRoot() }
            .onPreviewKeyEvent { e ->
                if (drainGameHold && e.nativeKeyEvent.keyCode in gameSelectKeys) {
                    val fresh = e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0 && !e.nativeKeyEvent.isLongPress
                    if (fresh || e.type == KeyEventType.KeyUp) drainGameHold = false
                    if (!fresh) return@onPreviewKeyEvent true
                }
                if (e.key != Key.Back) return@onPreviewKeyEvent false
                val native = e.nativeKeyEvent
                val canGo = videoOn && playingKey != null && playingNow
                when {
                    e.type == KeyEventType.KeyDown && native.repeatCount == 0 && !native.isLongPress -> { backStartedHere = true; false }
                    // Remotes that repeat a held button: go while it's still held.
                    e.type == KeyEventType.KeyDown -> {
                        if (!backStartedHere || !canGo) return@onPreviewKeyEvent false
                        backStartedHere = false
                        // The rest of this press is swallowed (letting go isn't also a Back).
                        hostActivity?.longPressBackHeld?.value = true
                        backToFullscreen()
                        true
                    }
                    // Remotes that don't repeat: held half a second or more, judged on release.
                    e.type == KeyEventType.KeyUp -> {
                        val started = backStartedHere
                        backStartedHere = false
                        if (started && canGo && native.eventTime - native.downTime >= 500) { backToFullscreen(); true } else false
                    }
                    else -> false
                }
            }
    ) {
        val opened = openId?.let { id -> known.firstOrNull { it.id == id } ?: viewModel.eventById(id) }
        // The highlighted game; else the game page that's open; else the team highlighted on Tables.
        val glowGame = focusedGameId?.let { id -> known.firstOrNull { it.id == id } } ?: opened?.takeIf { !picker }
        val themeGlow = NuvioTheme.colors.Secondary to NuvioTheme.colors.SecondaryVariant
        val glow = glowGame?.let { gameGlowColors(it, themeGlow) }
            ?: SportsTableGlow.color?.takeIf { !picker }?.let { it to it }
        SportsBackdrop(backdropPainter, glow, themeGlow)
        if (openId != null && opened == null && known.isNotEmpty()) { openId = null; fromRoute = null; fromLabel = null }
        when {
            picker -> SportsPicker(viewModel = viewModel, onClose = { picker = false; returnTo = null; rowsReturning = false; viewModel.repo.markSetUp() })
            tableReq != null -> {
                BackHandler { tableReq = null }
                com.nuvio.tv.mobile.MobileInnerPage()
                TablesPage(
                    viewModel = viewModel,
                    follows = follows,
                    settings = settings,
                    now = now,
                    use24h = use24h,
                    videoOn = videoOn,
                    videoSlot = videoSlot,
                    header = {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 2.dp)) {
                            LiveText(stringResource(R.string.iptv_sports_back_label, opened?.title ?: sportsTitle), color = SportsLook.Dim, size = 12.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f, fill = false))
                            Spacer(Modifier.width(10.dp))
                            LiveText(sportsText(R.string.sportsui_tables), size = SportsType.Headline, weight = FontWeight.Black)
                        }
                    },
                    request = tableReq,
                    focusTable = true,
                    onOpen = { ev -> tableReq = null; showDetails(ev) },
                    onQuickWatch = { ev -> if (ev.state == GameState.POST) quickWatch(ev) else watchNow(ev) }
                )
            }
            opened != null -> GamePage(
                ev = opened,
                matches = matches[opened.id].orEmpty(),
                follows = follows,
                settings = settings,
                now = clock.value,
                use24h = use24h,
                matching = matching,
                hasChannels = hasChannels,
                videoOn = videoOn,
                playingKey = playingKey,
                videoSlot = videoSlot,
                viewModel = viewModel,
                onChoose = { m -> choose(opened, m) },
                onWatch = ::watchNow,
                suspendChecks = watchRequest != null,
                onWatchLiveChannel = { overtimeFor = opened },
                onPlayReplay = { m -> viewModel.playReplay(m, opened.id) { SportsLaunch.openedFromSports(opened.id); SportsLaunch.watchedReplay(m.channel.key); onOpenLive() } },
                onFromStart = { m -> fromStart(opened, m) },
                onFix = { fixFor = opened },
                onTable = { tableReq = TableRequest(opened.leagueId, opened.sides.map { it.team.id }.toSet()) },
                onOpenGame = ::showDetails,
                onQuickWatch = { ev -> if (ev.state == GameState.POST) quickWatch(ev) else watchNow(ev) },
                backLabel = fromLabel ?: sportsTitle,
                others = remember(known, opened.id, opened.startMs) {
                    val day = java.util.Calendar.getInstance().apply {
                        timeInMillis = opened.startMs
                        set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
                        set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
                    }.timeInMillis
                    val next = java.util.Calendar.getInstance().apply { timeInMillis = day; add(java.util.Calendar.DAY_OF_MONTH, 1) }.timeInMillis
                    stripGames(opened, known, day, next)
                },
                windowInUse = windowInUse,
                fromStrip = openedFromStrip,
                onStripFocused = { openedFromStrip = false },
                onOpenFromStrip = { g -> openedFromStrip = true; openGame(g) },
                onClose = {
                    val back = fromRoute
                    if (back != null) {
                        // Opened from the Calendar (or another page): back there, where you were.
                        // The game stays on screen while that page comes in; the hub is next time.
                        leftForOrigin = true
                        onReturnTo(back)
                    } else {
                        returnTo = opened.id; rowsReturning = true; openId = null
                    }
                }
            )
            // Left moves along the row and never up to the top bar; once there's nowhere further left, it opens
            // Nuvio's menu, as on every other page. From the top bar, Left opens the menu as before.
            else -> Box(
                Modifier.fillMaxSize().focusRequester(menuContentFocus).focusProperties {
                    onEnter = {
                        // My Sports knows its cards by row and game, the other pages by game.
                        if (!lastOnTopBar[0]) listOfNotNull(rowFocus[0], hubFocus.value).any { requesterFor(it).tryRequestFocus() }
                    }
                }.focusGroup().onKeyEvent { e ->
                    if (e.key != Key.DirectionLeft || e.type != KeyEventType.KeyDown || topBarFocused) {
                        return@onKeyEvent false
                    }
                    if (!hubFocusManager.moveFocus(FocusDirection.Left)) openSidebar()
                    true
                }
            ) { SportsHub(
                preparedPage = preparedPage,
                firstChip = sportsFirstChip,
                pageChip = sportsPageChip,
                topBarFocused = topBarFocused,
                onBackToTop = { hubToTop(toPage = true) },
                onTopBarFocus = { topBarFocused = it; if (it) lastOnTopBar[0] = true },
                events = events,
                rowsState = rowsState,
                rowState = { key, start -> rowStates.getOrPut(key) { androidx.compose.foundation.lazy.LazyListState(start) } },
                lastRowFocus = rowFocus[0],
                onRowFocus = { lastOnTopBar[0] = false; rowFocus[0] = it },
                rowsReturning = rowsReturning,
                onRowsReturned = { rowsReturning = false },
                matches = matches,
                follows = follows,
                settings = settings,
                now = now,
                use24h = use24h,
                loading = loading,
                matching = matching,
                problem = problem,
                updateNote = updateNote,
                hasChannels = hasChannels,
                videoOn = videoOn,
                playingKey = playingKey,
                day = day,
                onDay = { day = it },
                chip = chip,
                onChip = { chip = it },
                allSportPick = allSportPick,
                onAllSportPick = { allSportPick = it; leaguePick = null },
                leaguePick = leaguePick,
                onLeaguePick = { leaguePick = it },
                hubFocus = hubFocus,
                listState = listState,
                requesterFor = ::requesterFor,
                returnTo = returnTo,
                onReturned = { returnTo = null; rowsReturning = false },
                videoSlot = videoSlot,
                viewModel = viewModel,
                // Opened here: Back comes back here.
                onOpen = { ev -> fromRoute = null; fromLabel = null; openGame(ev) },
                onQuickWatch = ::quickWatch,
                onGameHold = { ev ->
                    if (ev.state == GameState.LIVE && settings.gameAutoplay != SportsAutoplayMode.OFF) {
                        drainGameHold = true
                        fromRoute = null
                        fromLabel = null
                        showDetails(ev)
                    } else quickWatch(ev)
                },
                onPick = { picker = true },
                onOpenMultiview = { onOpenMultiview(viewModel.prepareMultiview()) },
                onWatchChannel = { ch -> SportsLaunch.openedFromSports(); viewModel.watchChannel(ch); onOpenLive() }
            ) }
        }
        // The picture, on top of the page where its slot is (one view for every page, so it
        // never restarts), then the rounded corners and the "nothing playing" note over it.
        if (videoOn) {
            val subtitleAppearance by remember(viewModel) {
                viewModel.liveSettings.map { it.subtitleAppearance }.distinctUntilChanged()
            }.collectAsStateWithLifecycle(initialValue = LiveSubtitleAppearance())
            VideoLayer(
                slot, root, playerRef, subtitleAppearance, playing = playingKey != null, backdrop = backdropPainter,
                onAttached = { viewModel.onSurfaceAttached() },
                onHidden = { viewModel.setPictureHidden(it) }
            )
        }
    }
    watchRequest?.let { request ->
        if (request.mode == SportsAutoplayMode.CHECK || request.matches.isEmpty()) {
            com.nuvio.tv.livetv.ui.LiveDialog(onDismiss = { watchRequest = null }, width = 440.dp) {
                LiveText(request.event.title, size = SportsType.Large, weight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                LiveText(
                    stringResource(if (request.mode == SportsAutoplayMode.CHECK) R.string.iptv_sports_autoplay_checking
                        else R.string.iptv_sports_autoplay_finding),
                    size = SportsType.Small, color = SportsLook.Dim,
                )
            }
        } else BackHandler { watchRequest = null }
    }
    overtimeFor?.let { ev ->
        EndedGameChannelsDialog(ev, matches[ev.id].orEmpty(), viewModel, onDismiss = { overtimeFor = null }) { channel ->
            overtimeFor = null
            SportsLaunch.openedLiveChannelFromEndedGame(ev.id)
            viewModel.watchChannel(channel)
            onOpenLive()
        }
    }
    fixFor?.let { ev -> FixChannelDialog(ev, matches[ev.id].orEmpty(), settings.hideScores, viewModel) { fixFor = null } }
}

/** How long the video window can have no spot on the page before its picture is let go. */
private const val HIDE_PICTURE_AFTER_MS = 600L

/** How far down the theme glow reaches (as in the guide). */

/** Where the video goes on a page: reports its place on screen, and clears it when it leaves. */
@Composable
private fun VideoSlot(modifier: Modifier, onBounds: (Rect?) -> Unit) {
    DisposableEffect(Unit) { onDispose { onBounds(null) } }
    Box(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(NuvioPrimitives.black)
            .onGloballyPositioned { onBounds(it.boundsInRoot()) }
    )
}

@Composable
private fun VideoLayer(
    slot: Rect?, root: Rect?, player: androidx.media3.common.Player?, subtitleAppearance: LiveSubtitleAppearance,
    playing: Boolean, backdrop: SportsBackdropPainter,
    onAttached: () -> Unit, onHidden: (Boolean) -> Unit
) {
    val density = LocalDensity.current
    val statusBarRoom = LocalStatusBarRoom.current
    val placed = slot != null && root != null && slot.width > 1f
    // A page with no spot for the video (Follow Teams & Leagues…): after a moment, no picture at
    // all rather than one squeezed into a single pixel (some boxes lost their whole picture
    // playing a YouTube highlight that way), and a replay or highlight waits paused. Moving
    // between pages leaves the slot empty only for an instant: the picture stays on through that.
    var hidden by remember { mutableStateOf(false) }
    val hiddenNow = androidx.compose.runtime.rememberUpdatedState(onHidden)
    LaunchedEffect(placed) {
        if (placed) {
            if (hidden) { hidden = false; hiddenNow.value(false) }
        } else {
            delay(HIDE_PICTURE_AFTER_MS)
            hidden = true
            hiddenNow.value(true)
        }
    }
    val place = if (placed) with(density) {
        Modifier
            .offset { IntOffset((slot!!.left - root!!.left).toInt(), (slot.top - root.top).toInt()) }
            .size(slot!!.width.toDp(), slot.height.toDp())
    } else Modifier.size(1.dp)
    // A fresh view each time the window gets its spot back: a video surface shrunk to the 1 dp
    // placeholder (back from full screen, before the spot is measured) stays that small, black.
    if (!hidden || placed) androidx.compose.runtime.key(placed) {
        LivePlayerSurface(
            player = player, subtitleAppearance = subtitleAppearance, useSurfaceView = true, modifier = place, onAttached = onAttached
        )
    }
    if (!placed) return
    Box(
        place
            .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
            .drawBehind {
                // Rounded corners: exactly what's behind them (the page's background) over the
                // picture's square corners, then the rounded window cut back out.
                val dx = slot!!.left - root!!.left
                val dy = slot.top - root.top
                translate(-dx, -dy) {
                    // It starts up behind a phone's status bar (SportsBackdrop).
                    val above = statusBarRoom().toFloat()
                    translate(0f, -above) { with(backdrop) { drawAt(root.width, root.height + above) } }
                    // A game page's team colours (they'd be missing from the top corners).
                    val wash = SportsPageWash.colors
                    val washAt = SportsPageWash.bounds
                    if (wash != null && washAt != null) {
                        drawTeamWash(wash.first, wash.second, washAt.topLeft - root.topLeft, washAt.size)
                    }
                }
                drawRoundRect(
                    color = NuvioPrimitives.black,
                    cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx()),
                    blendMode = androidx.compose.ui.graphics.BlendMode.Clear
                )
            },
        contentAlignment = Alignment.Center
    ) {
        if (!playing) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(20.dp)) {
                LiveText("▶", color = SportsLook.Dim, size = SportsType.Big)
                Spacer(Modifier.height(6.dp))
                LiveText(sportsText(R.string.sportsui_pick_game_here), color = NuvioColors.TextPrimary, size = SportsType.Body, weight = FontWeight.Bold)
                LiveText(sportsText(if (com.nuvio.tv.mobile.MobileMode.phoneDevice) R.string.sportsui_hold_game_touch else R.string.sportsui_hold_ok_game), color = SportsLook.Dim, size = SportsType.Small)
            }
        }
    }
}

// Lazy items can attach a frame after their page. Stop as soon as focus succeeds.
// The caller's LaunchedEffect cancels retries when the selection changes.
internal suspend fun requestSportsFocus(vararg targets: FocusRequester?): Boolean {
    if (targets.all { it == null }) return false
    repeat(4) {
        androidx.compose.runtime.withFrameNanos { }
        for (target in targets) {
            if (target == null) continue
            try {
                if (target.requestFocus(FocusDirection.Enter)) return true
            } catch (_: IllegalStateException) {
                // Requester not attached yet.
            }
        }
    }
    return false
}

// ------------------------------------------------------------------ the list

/** "1:00 PM" etc., also used by the picker and host. */
internal fun clock(ms: Long, use24h: Boolean): String = formatClock(ms, use24h)
