@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.sports

import com.nuvio.tv.ui.components.MenuButton
import com.nuvio.tv.mobile.behindStatusBar
import com.nuvio.tv.ui.components.rowEdgeFade
import com.nuvio.tv.ui.theme.NuvioColors

import com.nuvio.tv.R
import com.nuvio.tv.ui.util.datePattern
import com.nuvio.tv.ui.util.tryRequestFocus
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import com.nuvio.tv.mobile.mobileTapBack
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.outlined.Event
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.nuvio.tv.livetv.model.BackupOrder
import com.nuvio.tv.ui.screens.settings.BackupOrderDialog
import com.nuvio.tv.livetv.sports.probe.sportsGameChannelRows
import com.nuvio.tv.livetv.sports.probe.bestChannelKey
import com.nuvio.tv.livetv.sports.probe.checkSummary
import com.nuvio.tv.livetv.sports.probe.needsRecheck
import com.nuvio.tv.livetv.record.LiveTvNotice
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.ui.input.key.key
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun GamePage(
    ev: SportsEvent,
    matches: List<ChannelMatch>,
    follows: SportsFollows,
    settings: SportsSettings,
    now: Long,
    use24h: Boolean,
    matching: Boolean,
    hasChannels: Boolean,
    videoOn: Boolean,
    playingKey: String?,
    videoSlot: @Composable (Modifier) -> Unit,
    viewModel: SportsViewModel,
    onChoose: (ChannelMatch) -> Unit,
    onWatch: (SportsEvent, List<ChannelMatch>) -> Unit,
    suspendChecks: Boolean,
    onWatchLiveChannel: () -> Unit,
    /** A replay or highlights video from a sports addon (finished games). */
    onPlayReplay: (ChannelMatch) -> Unit,
    onFromStart: (ChannelMatch) -> Unit,
    onFix: () -> Unit,
    /** OK on the Table panel: the league's whole table. */
    onTable: () -> Unit,
    /** A game picked on a team's card. */
    onOpenGame: (SportsEvent) -> Unit,
    onQuickWatch: (SportsEvent) -> Unit,
    /** Where Back goes, shown at the top ("‹  Calendar"); null: the Sports page. */
    backLabel: String? = null,
    onClose: () -> Unit,
    /** The day's other games, for the row across the top (the open one too). */
    others: List<SportsEvent> = emptyList(),
    /** Anything in the video window: the picture takes the score's place. */
    windowInUse: Boolean = false,
    /** Opened from the row across the top of the last game page: the highlight goes back on that row. */
    fromStrip: Boolean = false,
    onStripFocused: () -> Unit = {},
    onOpenFromStrip: (SportsEvent) -> Unit = {}
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val sportsFallback = stringResource(R.string.remote_screen_sports)
    val backText = backLabel ?: sportsFallback
    val noticeContext = androidx.compose.ui.platform.LocalContext.current
    val playScope = androidx.compose.runtime.rememberCoroutineScope()
    val latestEventId = androidx.compose.runtime.rememberUpdatedState(ev.id)
    val gameIsClosing = remember(ev.id) { mutableStateOf(false) }
    var pendingPlay by remember(ev.id) { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun leaveGame(action: () -> Unit) {
        gameIsClosing.value = true
        pendingPlay?.cancel()
        viewModel.closeChannelChecks(ev.id)
        action()
    }
    BackHandler { leaveGame(onClose) }
    // The channel picked while a check lets go of the provider: its row says STARTING.
    var startingKey by remember(ev.id) { mutableStateOf<String?>(null) }
    fun playAfterChecks(startKey: String? = null, action: () -> Unit) {
        pendingPlay?.cancel()
        startingKey = startKey
        pendingPlay = playScope.launch {
            try {
                viewModel.stopChannelChecksForPlayback()
                coroutineContext.ensureActive()
                if (!gameIsClosing.value && latestEventId.value == ev.id &&
                    lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) action()
            } finally {
                if (startingKey == startKey) startingKey = null
            }
        }
    }
    // A team's card: Up to the teams at the top, OK on one.
    var cardTeam by remember(ev.id) { mutableStateOf<TeamInfo?>(null) }
    cardTeam?.let { t ->
        TeamCard(
            team = t, row = null, table = null, viewModel = viewModel, follows = follows, settings = settings,
            now = now, use24h = use24h,
            onOpen = { g -> cardTeam = null; if (g.id != ev.id) leaveGame { onOpenGame(g) } },
            onWatch = { g -> cardTeam = null; playAfterChecks { onQuickWatch(g) } },
            onDismiss = { cardTeam = null }
        )
    }
    val league = SportsCatalog.league(ev.leagueId)
    val sport = league?.sport ?: Sport.OTHER
    val sides = ev.ordered(sport)
    val showScore = ev.hasScore && !settings.hideScores
    val first = remember(ev.id) { FocusRequester() }
    // Recording works from your own playlists' channels, not from an addon's streams.
    val ownChannels = remember(matches) { matches.filter { it.channel.sourceId != SportsAddonSource.SOURCE_ID } }
    var askRecord by remember(ev.id) { mutableStateOf(false) }
    if (askRecord) {
        val pad by viewModel.recordPadding.collectAsStateWithLifecycle()
        RecordDialog(
            ev = ev, matches = ownChannels, padding = pad, use24h = use24h, hideScores = settings.hideScores,
            onRecord = { m, minutes ->
                askRecord = false
                playAfterChecks { LiveTvNotice.show(viewModel.record(ev, m, minutes)) }
            },
            onDismiss = { askRecord = false }
        )
    }
    val firstAction = remember(ev.id) { FocusRequester() }
    // Your sports addons (HighFly, StremVerse…): streams for this game, or replays once it's over.
    DisposableEffect(ev.id) {
        viewModel.repo.openGame(ev)
        onDispose { gameIsClosing.value = true; pendingPlay?.cancel(); viewModel.repo.closeGame(ev.id) }
    }
    val vodLooked = viewModel.repo.vodMatches.collectAsStateWithLifecycle().value[ev.id]
    // Official highlights and condensed games (ESPN, NHL, MLB, YouTube) go in the same list.
    val official = viewModel.repo.videoMatches.collectAsStateWithLifecycle().value[ev.id]
    val replays = remember(vodLooked, official, settings.showHighlights, settings.showCondensed) {
        SportsVideos.merge(vodLooked.orEmpty(), official.orEmpty(), settings.showHighlights, settings.showCondensed)
    }
    val vodAddons = viewModel.repo.vodAddons.collectAsStateWithLifecycle().value[ev.id]
    val suggestNuvioSports by viewModel.repo.suggestNuvioSports.collectAsStateWithLifecycle()
    val nuvioSportsTipText = stringResource(R.string.iptv_sports_nuvio_sports_tip, SportsAddonSource.NUVIO_SPORTS_NAME, SportsAddonSource.NUVIO_SPORTS_SITE)
    val nuvioSportsTip = if (suggestNuvioSports) nuvioSportsTipText else ""
    // A finished game: once replays turn up, put the highlight on the first one (once per visit).
    val firstReplay = remember(ev.id) { FocusRequester() }
    // Back from watching one of them (or it finished): the highlight goes back on that one.
    val backReplayKey = remember(ev.id) { SportsLaunch.takeLastReplay() }
    val backReplay = remember(ev.id) { FocusRequester() }
    val replayList = rememberLazyListState()
    var replayFocused by remember(ev.id) { mutableStateOf(false) }
    LaunchedEffect(ev.id, replays.isNotEmpty()) {
        if (ev.state == GameState.POST && replays.isNotEmpty() && !replayFocused) {
            delay(150)
            val back = replays.indexOfFirst { it.channel.key == backReplayKey }
            if (back > 0) {
                runCatching { replayList.scrollToItem(back) }
                delay(50)
                if (backReplay.tryRequestFocus()) { replayFocused = true; return@LaunchedEffect }
            }
            if (firstReplay.tryRequestFocus()) replayFocused = true
        }
    }
    val plays = rememberScoringPlays(ev, settings.hideScores, viewModel)

    // More about the game, in the space under it all (see SportsGameExtras), and before it
    // starts, each team's place, form and chances beside its name.
    val extras = rememberGameExtras(ev, viewModel)
    val preGame = if (ev.state == GameState.PRE && sides.size == 2 && !settings.hideScores) {
        val tables by viewModel.repo.standings.collectAsStateWithLifecycle()
        LaunchedEffect(ev.leagueId) {
            if (league != null && viewModel.repo.mayHaveTable(league)) runCatching { viewModel.repo.standings(ev.leagueId) }
        }
        preGameTeams(ev, sides, tables[ev.leagueId], extras)
    } else null

    // "Channels from": the chosen region's channels only, the rest a click away. Worked out from
    // this game's own dozen matches (no new guide search), so it's instant.
    val regionChoice = settings.channelRegion
    val regionCodes = remember(matches) { matches.map { SportsMatcher.channelRegionCode(it.channel) } }
    var pickRegion by remember(ev.id) { mutableStateOf(false) }
    var otherRegions by remember(ev.id, regionChoice) { mutableStateOf(false) }
    val inRegion = if (regionChoice.isBlank()) matches else matches.filterIndexed { i, m ->
        m.score >= 150 || m.channel.sourceId == SportsAddonSource.SOURCE_ID || (videoOn && playingKey == m.channel.key) || ChannelRegions.includes(regionCodes[i], regionChoice)
    }
    // None of them from that region: show them all (with a line saying so) rather than nothing.
    val noneInRegion = regionChoice.isNotBlank() && matches.isNotEmpty() && inRegion.isEmpty()
    val shown = if (regionChoice.isBlank() || otherRegions || noneInRegion) matches else inRegion
    val liveSettings by viewModel.liveSettings.collectAsStateWithLifecycle(initialValue = null)
    val playlists by viewModel.playlists.collectAsStateWithLifecycle(initialValue = null)
    val addonNames = remember(matches) {
        matches.map { it.channel }.filter(BackupOrder::isAddon).map { it.sourceName }.distinct()
    }
    // Your channel order (Channel Order): once set, every feed is its own row in that order.
    val channelSort by viewModel.repo.channelOrder.collectAsStateWithLifecycle()
    val separateFeeds = channelSort.enabled
    val shownRows = remember(shown, playingKey, separateFeeds) {
        if (separateFeeds) shown.map { listOf(it) } else SportsMatcher.groupCopies(shown, playingKey)
    }
    val channelChecks by viewModel.channelChecks.collectAsStateWithLifecycle()
    val checksPaused by viewModel.probeBlockedByPlayback.collectAsStateWithLifecycle()
    val rechecking by viewModel.recheckingChannels.collectAsStateWithLifecycle()
    var manuallyChecked by remember(ev.id) { mutableStateOf(false) }
    val showChecks = settings.autoCheckChannels || manuallyChecked
    // Each actual provider/copy is playable. Verified working sources lead, unavailable ones trail.
    val displayRows = remember(shownRows, showChecks, settings.bestChannelFirst, channelChecks, channelSort) {
        sportsGameChannelRows(shownRows, channelChecks, showChecks, settings.bestChannelFirst, channelSort)
    }
    // BEST: the working channel with the biggest, smoothest picture, when the list's channels differ.
    val bestKey = remember(displayRows, channelChecks, showChecks) {
        bestChannelKey(displayRows.map { it[0] }, channelChecks, showChecks)
    }
    val probeChannels = remember(shownRows) { shownRows.flatten().map { it.channel }.distinctBy { it.key } }
    val latestProbeChannels = androidx.compose.runtime.rememberUpdatedState(probeChannels)
    val channelListState = remember(ev.id) { LazyListState() }
    val watchFocus = remember(ev.id) { FocusRequester() }
    val showWatch = (ev.state == GameState.PRE || ev.state == GameState.LIVE) && (matches.isNotEmpty() || hasChannels)
    val latestPlayingRow = androidx.compose.runtime.rememberUpdatedState(
        if (playingKey == null) -1 else displayRows.indexOfFirst { g -> g.any { it.channel.key == playingKey } }
    )
    // Back from watching one of these channels: the highlight goes back on it, wherever the
    // checks have moved it in the list (not on the top row).
    val playingRow = remember(ev.id) { FocusRequester() }
    LaunchedEffect(ev.id, settings.autoCheckChannels) {
        if (fromStrip) return@LaunchedEffect
        if (matches.isNotEmpty() && ev.state != GameState.POST) {
            val playing = latestPlayingRow.value
            if (playing >= 0) {
                runCatching { channelListState.scrollToItem(playing) }
                androidx.compose.runtime.withFrameNanos { }
                if (playingRow.tryRequestFocus()) return@LaunchedEffect
            }
            requestSportsFocus(if (showWatch) watchFocus else first)
        } else requestSportsFocus(if (showWatch) watchFocus else firstAction)
    }
    DisposableEffect(lifecycleOwner, ev.id, settings.autoCheckChannels, ev.state, suspendChecks) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> if (!suspendChecks && !gameIsClosing.value && ev.state != GameState.POST) {
                    viewModel.openChannelChecks(ev.id, latestProbeChannels.value, settings.autoCheckChannels)
                }
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> {
                    pendingPlay?.cancel()
                    viewModel.closeChannelChecks(ev.id)
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.closeChannelChecks(ev.id)
        }
    }
    // Candidate changes update the same lease; they must not undo a playback handoff's stop.
    LaunchedEffect(lifecycleOwner, ev.id, probeChannels, settings.autoCheckChannels, ev.state, suspendChecks) {
        if (!suspendChecks && !gameIsClosing.value && ev.state != GameState.POST &&
            lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            viewModel.openChannelChecks(ev.id, probeChannels, settings.autoCheckChannels)
        }
    }
    LaunchedEffect(lifecycleOwner, ev.id, displayRows, showChecks, ev.state, channelListState, suspendChecks) {
        if (suspendChecks || !showChecks || ev.state == GameState.POST) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            snapshotFlow {
                channelListState.layoutInfo.visibleItemsInfo.flatMap { item ->
                    displayRows.getOrNull(item.index).orEmpty().map { it.channel.key }
                }
            }.distinctUntilChanged().collect { viewModel.prioritizeChannelChecks(it) }
        }
    }
    val elsewhere = remember(matches, inRegion) {
        if (inRegion === matches) 0 else {
            val keep = inRegion.mapTo(HashSet()) { it.channel.key }
            SportsMatcher.groupCopies(matches.filter { it.channel.key !in keep }).size
        }
    }
    // Only worth a button when this game's channels come from more than one place (or a region is set).
    val regionButton = matches.isNotEmpty() && (regionChoice.isNotBlank() || regionCodes.toSet().size > 1)
    // Up from the first channel and Down from the lower team go to it (it sits off to the right,
    // so the TV would otherwise jump past it).
    val regionFocus = remember(ev.id) { FocusRequester() }
    val sortFocus = remember(ev.id) { FocusRequester() }
    val recheckFocus = remember(ev.id) { FocusRequester() }
    val recheckButton = probeChannels.isNotEmpty() && (ev.state == GameState.PRE || ev.state == GameState.LIVE)
    val canRecheck = recheckButton && !rechecking && probeChannels.any { channelChecks[it.key].needsRecheck() }
    val recheckUnavailable = stringResource(R.string.iptv_sports_recheck_unavailable)
    var sortSources by remember(ev.id) { mutableStateOf(false) }
    var restoreSortFocus by remember(ev.id) { mutableStateOf(false) }
    val sortButton = liveSettings != null && playlists != null
    fun dismissSort() {
        sortSources = false
        restoreSortFocus = true
    }
    LaunchedEffect(sortSources, restoreSortFocus, sortButton) {
        if (!sortSources && restoreSortFocus && sortButton && ev.state != GameState.POST) {
            androidx.compose.runtime.withFrameNanos { }
            sortFocus.requestFocus()
            restoreSortFocus = false
        }
    }
    if (sortSources && sortButton && ev.state != GameState.POST) {
        // The same Channel Order screen as Live TV settings and Sports settings.
        BackupOrderDialog(
            settings = checkNotNull(liveSettings), playlists = playlists.orEmpty(),
            addonNames = { (viewModel.repo.liveStreamAddonNames() + addonNames).distinct() },
            groupNames = viewModel::groupNames,
            onUpdate = viewModel::updateLiveSettings, onDismiss = ::dismissSort,
        )
    }
    // What each channel's guide says now (the "Watch on" list's coloured lines), checked every minute.
    var guideNow by remember(ev.id) { mutableStateOf<Map<String, com.nuvio.tv.livetv.model.EpgProgram?>>(emptyMap()) }
    val guideKeys = remember(matches) { matches.filter { it.channel.sourceId != SportsAddonSource.SOURCE_ID }.map { it.channel.key }.distinct() }
    LaunchedEffect(ev.id, guideKeys, now / 60_000L) {
        if (ev.state == GameState.POST || guideKeys.isEmpty()) return@LaunchedEffect
        guideNow = runCatching { viewModel.repo.nowAndNext(guideKeys).mapValues { it.value.first } }.getOrDefault(guideNow)
    }
    // The day's other games (the row across the top): OK on one opens it; the highlight stays on the row.
    val stripReq = remember { FocusRequester() }
    val top: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 6.dp)) {
            LiveText("‹  $backLabel", color = SportsLook.Dim, size = SportsType.Small, weight = FontWeight.Bold, modifier = Modifier.mobileTapBack(onClose))
            Spacer(Modifier.width(10.dp))
            LiveText(listOfNotNull(league?.name, displaySubtitle(noticeContext, ev)?.takeIf { sides.size == 2 }).joinToString(" · "), color = SportsLook.Dim, size = 12.sp)
        }
    }
    val scoreboard: @Composable () -> Unit = {
        ScoreboardStrip(ev, settings.hideScores, now, use24h, height = if (sides.size == 2) 124.dp else 100.dp, big = true, onTeam = { cardTeam = it.team },
            channel = shownRows.firstOrNull()?.firstOrNull()?.channel?.name,
            preGame = preGame, extras = extras.takeIf { !settings.hideScores })
    }
    if (pickRegion) {
        RegionDialog(
            codes = regionCodes,
            current = regionChoice,
            onPick = { code -> pickRegion = false; viewModel.repo.updateSettings { it.copy(channelRegion = code) } },
            onDismiss = { pickRegion = false }
        )
    }
    // Finished games: replays from your sports addons and the leagues' own highlights, so this
    // list goes first and says where they come from when there are none.
    val replaysBlock: @Composable () -> Unit = {
        SectionHeader(sportsText(R.string.sportsui_replays_highlights))
        when {
            replays.isNotEmpty() -> LazyColumn(
                Modifier.heightIn(max = 170.dp).keepFocusWhileHeld(horizontal = false),
                state = replayList,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
            ) {
                itemsIndexed(replays, key = { _, m -> m.channel.key }) { i, m ->
                    ChannelLine(m.channel, m.how.text(), teams = sides.takeIf { it.size == 2 }?.map { bandColor(teamColor(it.team)) }, modifier = when {
                        i == 0 -> Modifier.focusRequester(firstReplay)
                        m.channel.key == backReplayKey -> Modifier.focusRequester(backReplay)
                        else -> Modifier
                    },
                        onClick = { playAfterChecks { onPlayReplay(m) } })
                }
            }
            vodLooked == null || official == null -> LiveText(sportsText(R.string.sportsui_looking_replays), color = SportsLook.Dim, size = SportsType.Small,
                modifier = Modifier.padding(start = 6.dp, bottom = 4.dp))
            vodAddons != null && vodAddons.isEmpty() -> LiveText(
                sportsText(R.string.sportsui_replays_need_addon) + nuvioSportsTip,
                color = SportsLook.Dim, size = SportsType.Small, maxLines = 4, modifier = Modifier.padding(start = 6.dp, bottom = 4.dp)
            )
            else -> LiveText(
                (vodAddons?.takeIf { it.isNotEmpty() }?.let { sportsText(R.string.sportsui_no_replay_in, it.joinToString(", ")) }
                    ?: sportsText(R.string.sportsui_no_replay_yet)) + " " +
                    sportsText(R.string.sportsui_replays_added_later) + nuvioSportsTip,
                color = SportsLook.Dim, size = SportsType.Small, maxLines = 4, modifier = Modifier.padding(start = 6.dp, bottom = 4.dp)
            )
        }
        Spacer(Modifier.height(6.dp))
    }
    // "Watch on": the right-hand column. Once it's over, only the replays and highlights (your
    // channels have moved on; "From start" still plays it from a channel that keeps catch-up).
    // Before and during the game, your channels, each with what its guide says.
    val watchOn: @Composable (Modifier) -> Unit = { mod ->
        Column(mod) {
            if (ev.state == GameState.POST) { replaysBlock(); return@Column }
            Row(Modifier.padding(top = SportsSpace.SectionTop, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                // The heading always shows in full; the buttons take the room that's left (on a
                // narrow window they slide along as you move through them, instead of squeezing
                // the heading down to "YOUR CHAN…").
                LiveText(sportsText(R.string.sportsui_your_channels), color = SportsLook.Soft, size = SportsType.Small, weight = FontWeight.Black, maxLines = 1)
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    Row(
                        // clip-check: ok: its buttons keep their size when highlighted
                        Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (showWatch) SportsAction(
                            stringResource(R.string.iptv_sports_watch_now),
                            modifier = Modifier.padding(end = 6.dp).focusRequester(watchFocus).focusProperties {
                                if (displayRows.isNotEmpty()) down = first
                            },
                        ) { onWatch(ev, displayRows.flatten()) }
                        if (sortButton) SportsAction(
                            androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_sports_sort_sources),
                            modifier = Modifier.padding(end = 6.dp).focusRequester(sortFocus).focusProperties {
                                if (displayRows.isNotEmpty()) down = first
                            },
                        ) { sortSources = true }
                        if (recheckButton) SportsAction(
                            stringResource(R.string.iptv_sports_recheck),
                            modifier = Modifier.padding(end = 6.dp).focusRequester(recheckFocus).focusProperties { down = first },
                            enabled = canRecheck,
                        ) {
                            if (viewModel.recheckChannels(ev.id)) {
                                manuallyChecked = true
                                val next = if (sortButton) sortFocus else first
                                runCatching { next.requestFocus() }
                            } else LiveTvNotice.show(recheckUnavailable)
                        }
                        if (regionButton) Box(Modifier.padding(end = 6.dp)) { MenuButton({ pickRegion = true }) { place, open ->
                            RegionButton(regionChoice, place.focusRequester(regionFocus).focusProperties { down = first }, open)
                        } }
                    }
                }
            }
            // "● 7 of 8 working · checked 2m ago": the stream check's result for the whole list, so the
            // rows only speak up when one has a problem.
            if (showChecks && displayRows.isNotEmpty()) {
                val summary = if (manuallyChecked && checksPaused) {
                    stringResource(R.string.iptv_sports_recheck_paused) to SportsLook.Dim
                } else {
                    val keys = if (manuallyChecked) probeChannels.map { it.key } else displayRows.map { it.first().channel.key }
                    checkSummary(keys.map { channelChecks[it] }, now)
                }
                summary?.let { (text, color) ->
                    Row(Modifier.padding(start = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(6.dp).clip(androidx.compose.foundation.shape.CircleShape).background(color))
                        Spacer(Modifier.width(6.dp))
                        LiveText(text, color = SportsLook.Dim, size = SportsType.Tiny, weight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }
            if (noneInRegion) LiveText(
                sportsText(R.string.sportsui_none_in_region, ChannelRegions.shortName(regionChoice)),
                color = SportsLook.Dim, size = SportsType.Small, maxLines = 2, modifier = Modifier.padding(start = 6.dp, bottom = 4.dp)
            )
            when {
                matches.isNotEmpty() -> LazyColumn(
                    // The whole column (the rest scroll). Target the group: row 0 can be recycled after
                    // scrolling or returning from playback.
                    Modifier.weight(1f, fill = false).focusRequester(first).keepFocusWhileHeld(horizontal = false),
                    state = channelListState,
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                ) {
                    itemsIndexed(displayRows, key = { _, g -> g.first().channel.key }) { i, g ->
                        val m = g[0]
                        val probe = channelChecks[m.channel.key]
                        SportsChannelRow(
                            m = m,
                            finished = ev.state == GameState.POST,
                            playing = videoOn && playingKey == m.channel.key && (SportsLaunch.pickedGame(playingKey) ?: ev.id) == ev.id,
                            now = now,
                            eventStartMs = ev.startMs,
                            use24h = use24h,
                            copies = g.drop(1),
                            probe = probe,
                            showProbe = showChecks || probe?.failedOver == true,
                            probePosition = i.takeIf { showChecks },
                            best = m.channel.key == bestKey,
                            guide = if (ev.state == GameState.POST || m.channel.sourceId == SportsAddonSource.SOURCE_ID) null
                                else guideLine(noticeContext, ev, m, guideNow[m.channel.key], now, use24h),
                            modifier = (if (i == 0 && (regionButton || sortButton || canRecheck))
                                Modifier.focusProperties {
                                    up = when {
                                        sortButton -> sortFocus
                                        canRecheck -> recheckFocus
                                        else -> regionFocus
                                    }
                                } else Modifier)
                                .then(if (playingKey != null && g.any { it.channel.key == playingKey }) Modifier.focusRequester(playingRow) else Modifier),
                            starting = startingKey == m.channel.key,
                            onClick = { playAfterChecks(m.channel.key) { onChoose(m) } }
                        )
                    }
                    if (regionChoice.isNotBlank() && !noneInRegion && elsewhere > 0) item(key = "other-regions") {
                        SportsAction(
                            if (otherRegions) sportsText(R.string.sportsui_only_region, ChannelRegions.shortName(regionChoice))
                            else sportsText(R.string.sportsui_from_other_regions, elsewhere),
                            onClick = { otherRegions = !otherRegions }
                        )
                    }
                }
                matching -> LiveText(sportsText(R.string.sportsui_looking_channels), color = SportsLook.Dim, size = SportsType.Small)
                !hasChannels -> LiveText(sportsText(R.string.sportsui_no_playlist_add), color = SportsLook.Dim, size = SportsType.Small)
                // Too far off to have been looked for yet: say when it will be.
                ev.startMs - System.currentTimeMillis() > SportsMatcher.AHEAD_MS -> LiveText(
                    sportsText(R.string.sportsui_checked_from,
                        java.text.SimpleDateFormat(if (use24h) "EEE HH:mm" else "EEE h:mm a", java.util.Locale.getDefault())
                            .format(java.util.Date(ev.startMs - SportsMatcher.AHEAD_MS))),
                    color = SportsLook.Dim, size = SportsType.Small, maxLines = 3
                )
                else -> LiveText(
                    sportsText(if (ev.state == GameState.LIVE) R.string.sportsui_not_found_live else R.string.sportsui_not_found_guides) + " " +
                        sportsText(R.string.sportsui_know_where),
                    color = SportsLook.Dim, size = SportsType.Small, maxLines = 3
                )
            }
        }
    }
    // Remind me, record, follow the teams, fix the channel: one line under the game.
    val actions: @Composable () -> Unit = {
        val actionRow = rememberLazyListState()
        LazyRow(
            Modifier.fillMaxWidth().rowEdgeFade(actionRow).keepFocusWhileHeld(vertical = false),
            state = actionRow,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
        ) {
            var firstSet = false
            fun f(): Modifier = if (!firstSet) { firstSet = true; Modifier.focusRequester(firstAction) } else Modifier
            if (ev.state == GameState.POST) {
                val m = f()
                item { SportsAction(sportsText(R.string.sportsui_watch_live_channel), modifier = m, onClick = onWatchLiveChannel) }
            }
            val replay = matches.firstOrNull { it.catchup }
            if (replay != null && (ev.state == GameState.LIVE || ev.state == GameState.POST)) {
                val m = f()
                item { SportsAction("⏮  " + sportsText(R.string.sportsui_from_start), modifier = m, onClick = { playAfterChecks { onFromStart(replay) } }) }
            }
            if (ev.state == GameState.PRE && ev.hasTime) {
                val m = f()
                item {
                    val on = follows.reminders.any { it.eventId == ev.id }
                    SportsAction(if (on) "🔔  " + sportsText(R.string.sportsui_reminder_set) else "🔔  " + sportsText(R.string.sportsui_remind_me), modifier = m, selected = on, onClick = {
                        viewModel.repo.toggleReminder(ev)
                        LiveTvNotice.show(sportsText(if (on) R.string.sportsui_reminder_cancelled else R.string.sportsui_reminder_will))
                    })
                }
                // With a reminder: switch to the game by itself just before it starts.
                if (follows.reminders.any { it.eventId == ev.id }) {
                    item {
                        val auto = follows.reminders.firstOrNull { it.eventId == ev.id }?.autoSwitch ?: settings.autoSwitch
                        SportsAction(if (auto) "⏩  " + sportsText(R.string.sportsui_auto_switch_on) else "⏩  " + sportsText(R.string.sportsui_auto_switch), selected = auto, onClick = {
                            viewModel.repo.setAutoSwitch(ev, !auto)
                            LiveTvNotice.show(sportsText(if (auto) R.string.sportsui_auto_ask else R.string.sportsui_auto_switch_will))
                        })
                    }
                }
            }
            // Score alerts for just this game (its scores and the final result), when its teams aren't followed.
            if ((ev.state == GameState.PRE || ev.state == GameState.LIVE) && sides.size == 2 && !settings.hideScores &&
                !viewModel.repo.alertsFromFollows(ev, follows)
            ) {
                val m = f()
                item {
                    val on = follows.alertGames.any { it.eventId == ev.id }
                    SportsAction(if (on) "📣  " + sportsText(R.string.sportsui_score_alerts_on) else "📣  " + sportsText(R.string.sportsui_score_alerts), modifier = m, selected = on, onClick = {
                        viewModel.repo.toggleGameAlerts(ev)
                        LiveTvNotice.show(sportsText(if (on) R.string.sportsui_alerts_off else R.string.sportsui_alerts_will))
                    })
                }
            }
            // Record: pick the channel and how long.
            if (ev.hasTime && (ev.state == GameState.PRE || ev.state == GameState.LIVE) && ownChannels.isNotEmpty()) {
                val m = f()
                item {
                    val rec = isRecording(ev)
                    SportsAction(if (rec) sportsText(R.string.sportsui_recording_set) else sportsText(R.string.sportsui_record), modifier = m, selected = rec, dot = SportsLook.Live, onClick = {
                        if (rec) { viewModel.cancelRecording(ev); LiveTvNotice.show(sportsText(R.string.sportsui_recording_cancelled)) } else askRecord = true
                    })
                }
            }
            // Pin the live score to the corner (up to three games; shows while something plays).
            if (ev.state == GameState.LIVE && sides.size == 2 && showScore && settings.pinnedScores) {
                val m = f()
                item {
                    val pinned = SportsLive.pins.collectAsStateWithLifecycle().value.contains(ev.id)
                    SportsAction(if (pinned) "📌  " + sportsText(R.string.sportsui_pinned) else "📌  " + sportsText(R.string.sportsui_pin_score), modifier = m, selected = pinned, onClick = {
                        val now = SportsLive.togglePin(ev.id)
                        LiveTvNotice.show(sportsText(if (now) R.string.sportsui_score_pinned else R.string.sportsui_score_unpinned))
                    })
                }
            }
            sides.forEach { side ->
                val m = f()
                item {
                    val following = follows.followsTeam(ev.leagueId, side.team.id)
                    SportsAction(
                        if (following) "★  ${side.team.name}" else "☆  ${side.team.name}",
                        modifier = m, selected = following,
                        tint = bandColor(teamColor(side.team)),
                        onClick = { viewModel.repo.toggleTeam(side.team) }
                    )
                }
            }
            val m = f()
            item { SportsAction(sportsText(R.string.sportsui_fix_channel), modifier = m, onClick = onFix) }
        }
    }
    val details: @Composable (Boolean) -> Unit = { detailsFocused ->
        Column(Modifier.fillMaxWidth()) {
            if (sides.size == 2 && showScore && sides.any { it.periods.isNotEmpty() } && (sport != Sport.RUGBY || periodsAddUp(sides))) {
                Column(Modifier.fillMaxWidth().sportsFrame(false, accent = NuvioTheme.colors.Secondary).padding(horizontal = 12.dp, vertical = 9.dp)) {
                    LiveText(stringResource(periodHeading(sport)), color = SportsLook.Dim, size = 9.sp, weight = FontWeight.Black)
                    Spacer(Modifier.height(4.dp))
                    PeriodTable(sides)
                }
                Spacer(Modifier.height(8.dp))
            }
            Column(Modifier.fillMaxWidth().sportsFrame(detailsFocused, accent = NuvioTheme.colors.Secondary).padding(horizontal = 12.dp, vertical = 9.dp)) {
                when {
                    settings.hideScores && ev.state != GameState.PRE -> LiveText(
                        stringResource(R.string.sports_hub_show_scores_hint), color = SportsLook.Dim, size = SportsType.Small, maxLines = 2
                    )
                    ev.standings.isNotEmpty() -> {
                        // A race's finishing order (running order while it's on), a golf leaderboard.
                        LiveText(
                            when {
                                sport == Sport.TENNIS -> sportsText(R.string.sportsui_matches)
                                sport == Sport.FIGHTING -> if (ev.state == GameState.PRE) sportsText(R.string.sportsui_fight_card) else sportsText(R.string.sportsui_results)
                                sport == Sport.GOLF -> if (ev.state == GameState.LIVE) sportsText(R.string.sportsui_leaderboard) else sportsText(R.string.sportsui_final_leaderboard)
                                ev.state == GameState.LIVE -> sportsText(R.string.sportsui_running_order)
                                else -> sportsText(R.string.sportsui_results)
                            },
                            color = SportsLook.Dim, size = SportsType.Tiny, weight = FontWeight.Black
                        )
                        Spacer(Modifier.height(2.dp))
                        // All of it (a whole fight card or leaderboard): the box scrolls.
                        val posWidth = standingPosWidth(ev.standings)
                        ev.standings.forEach { st -> StandingRow(st, posWidth) }
                    }
                    plays.isNotEmpty() -> {
                        LiveText(sportsText(R.string.sportsui_latest_scoring), color = SportsLook.Dim, size = SportsType.Tiny, weight = FontWeight.Black)
                        Spacer(Modifier.height(2.dp))
                        plays.takeLast(4).reversed().forEach { p -> PlayRow(p, sport, sides) }
                    }
                    ev.state == GameState.PRE -> {
                        LiveText(
                            SimpleDateFormat(datePattern("EEEEdMMMM"), Locale.getDefault()).format(Date(ev.startMs)) + " · " + startLabel(noticeContext, ev, use24h),
                            size = SportsType.Body, weight = FontWeight.Bold
                        )
                        if (ev.broadcasts.isNotEmpty()) LiveText(sportsText(R.string.sportsui_on_tv, ev.broadcasts.joinToString(", ")), color = SportsLook.Dim, size = SportsType.Small)
                    }
                    ev.state == GameState.LIVE && !ev.hasScore -> LiveText(
                        sportsText(R.string.sportsui_no_live_score),
                        color = SportsLook.Dim, size = SportsType.Small, maxLines = 2
                    )
                    else -> LiveText(displayNote(noticeContext, ev) ?: displaySubtitle(noticeContext, ev) ?: league?.name.orEmpty(), color = SportsLook.Dim, size = 12.sp, maxLines = 3)
                }
                // What the show or event is (wrestling: from TheSportsDB).
                ev.about?.let {
                    Spacer(Modifier.height(6.dp))
                    LiveText(it, color = NuvioColors.TextPrimary.copy(alpha = 0.85f), size = SportsType.Small, maxLines = 5)
                }
            }
        }
    }

    // The tabs under the game: Overview (the score by period, the scoring, a race's order…), then
    // every panel the game has (stats, line-ups, the table, head to head…). Moving onto a tab shows it.
    val tabs = gameExtrasTabs(ev, extras, settings, viewModel)
    var tab by remember(ev.id) { mutableStateOf("overview") }
    val tabKey = tab.takeIf { k -> k == "overview" || tabs.any { it.second.key == k } } ?: "overview"
    val showVideo = videoOn && windowInUse
    // Overview's box: when there's more than fits (a fight card, a leaderboard), OK on Overview
    // (or Down from the tabs) puts the highlight in it, and Up/Down scroll it.
    val detailsReq = remember(ev.id) { FocusRequester() }
    val detailsScroll = remember(ev.id) { androidx.compose.foundation.ScrollState(0) }
    val tabRow: @Composable () -> Unit = tabRow@{
        // Overview on its own (no stats, line-ups…): nothing to switch between, so no tab.
        if (tabs.isEmpty()) return@tabRow
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val tabList = rememberLazyListState()
            LazyRow(
                Modifier.weight(1f).rowEdgeFade(tabList).keepFocusWhileHeld(vertical = false),
                state = tabList,
                horizontalArrangement = Arrangement.spacedBy(com.nuvio.tv.ui.theme.NuvioTheme.spacing.md),
                contentPadding = PaddingValues(horizontal = com.nuvio.tv.ui.components.NUVIO_TAB_LIFT_ROOM, vertical = SportsSpace.RowPad)
            ) {
                item(key = "overview") {
                    GameTabButton(sportsText(R.string.sportsui_overview), tabKey == "overview", onSelect = { tab = "overview" }, onClick = {
                        if (detailsScroll.maxValue > 0) runCatching { detailsReq.requestFocus() }
                    })
                }
                items(tabs, key = { it.second.key }) { (label, panel) ->
                    GameTabButton(
                        label, tabKey == panel.key,
                        onSelect = { tab = panel.key },
                        onClick = { if (panel.key == "table") leaveGame(onTable) }
                    )
                }
            }
        }
    }
    val tabContent: @Composable (Modifier) -> Unit = { m ->
        val panel = tabs.firstOrNull { it.second.key == tabKey }?.second
        if (panel == null) ScrollingDetails(m, detailsScroll, detailsReq) { f -> details(f) }
        else Row(m) { ExtrasBox(panel) }
    }
    // Back on this page after OK on a game in the top row: the highlight stays on that row.
    LaunchedEffect(ev.id, fromStrip) {
        if (!fromStrip) return@LaunchedEffect
        requestSportsFocus(stripReq)
        onStripFocused()
    }
    // Something playing: the two teams' colours wash across the top of the page and fade into it.
    Box(Modifier.fillMaxSize().swallowPressFromBefore(ev.id)) {
    if (showVideo && sides.size == 2) TeamColourWash(sides, Modifier.fillMaxWidth().height(TEAM_WASH_HEIGHT).behindStatusBar())
    if (com.nuvio.tv.mobile.MobileMode.scaffoldShown) { // One scrolling column on a phone
        Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 32.dp)) {
            top()
            Spacer(Modifier.height(8.dp))
            if (showVideo) { videoSlot(Modifier.fillMaxWidth().aspectRatio(16f / 9f)); Spacer(Modifier.height(8.dp)) }
            scoreboard()
            Spacer(Modifier.height(8.dp))
            actions()
            Spacer(Modifier.height(4.dp))
            tabRow()
            Spacer(Modifier.height(6.dp))
            // At most this tall: a short overview no longer leaves a screen of empty space above the channels.
            tabContent(Modifier.fillMaxWidth().heightIn(max = 420.dp))
            Spacer(Modifier.height(8.dp))
            watchOn(Modifier.fillMaxWidth().height(360.dp))
        }
    } else
    Column(Modifier.fillMaxSize().padding(start = com.nuvio.tv.mobile.mobileDp(56.dp, 12.dp), end = com.nuvio.tv.mobile.mobileDp(28.dp, 12.dp), top = 14.dp)) {
        if (others.size > 1) {
            GamesStrip(others, ev.id, settings.hideScores, use24h, openReq = stripReq,
                onOpen = { game -> leaveGame { onOpenFromStrip(game) } })
            Spacer(Modifier.height(6.dp))
        }
        top()
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val watchWidth = minOf(WATCH_WIDTH, maxWidth * 0.42f)
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    if (showVideo) {
                        GamePreviewHeader(ev, sides, settings.hideScores, now, use24h, sport, videoSlot)
                    } else scoreboard()
                    Spacer(Modifier.height(8.dp))
                    actions()
                    Spacer(Modifier.height(4.dp))
                    tabRow()
                    Spacer(Modifier.height(6.dp))
                    tabContent(Modifier.weight(1f).fillMaxWidth().padding(start = 6.dp, bottom = 14.dp))
                }
                Spacer(Modifier.width(18.dp))
                watchOn(Modifier.width(watchWidth).fillMaxHeight().padding(bottom = 14.dp))
            }
        }
    }
    }
}
