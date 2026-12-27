@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.record

import com.nuvio.tv.ui.components.menuReturn
import com.nuvio.tv.core.util.KnownText
import com.nuvio.tv.livetv.ui.LiveType
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Delete
import androidx.compose.foundation.background
import androidx.compose.ui.res.stringResource
import androidx.compose.material.icons.filled.Settings
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.nuvio.tv.R
import com.nuvio.tv.livetv.ui.plainProblem
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.map
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.livetv.ui.liveCorner
import com.nuvio.tv.livetv.ui.guideBackdrop
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.livetv.mui.muiScreenBackground
import com.nuvio.tv.livetv.mui.muiPageFrame

/**
 * Recordings: what's recording now in a thin strip across the top, then three tabs: Recorded
 * (posters, shows with several episodes in folders), Scheduled (by day; Left/Right jump a day) and
 * Series. OK plays (full screen in Live TV's player, with its seek bar); the menu button or a long press
 * offers Resume / Play from Beginning, Stop and Delete. Same background as the guide (the
 * theme's glow at the top), not plain black.
 */
@Composable
fun RecordingsScreen(
    onPlay: (url: String, title: String, poster: String?, recordingId: String, fromStart: Boolean) -> Unit,
    /** The gear by the title: Recordings settings (where they're saved, the network folder…). */
    onOpenSettings: () -> Unit = {},
    /** Leaves the page: Back from a show's folder that a Home row card opened goes back to Home. */
    onLeave: (() -> Unit)? = null,
    viewModel: RecordingsViewModel = hiltViewModel()
) {
    val recordings by viewModel.recordings.collectAsStateWithLifecycle()
    val schedules by viewModel.schedules.collectAsStateWithLifecycle()
    val seriesRules by viewModel.series.collectAsStateWithLifecycle()
    val keywordRuleIds = remember(seriesRules) { seriesRules.filter { it.matchKeyword }.map { it.id }.toSet() }
    val repeatRules by viewModel.repeats.collectAsStateWithLifecycle()
    val posters by viewModel.posters.collectAsStateWithLifecycle()
    val art by viewModel.art.collectAsStateWithLifecycle()
    val about by viewModel.about.collectAsStateWithLifecycle()
    val episodeNames by viewModel.episodeNames.collectAsStateWithLifecycle()
    var scheduleMenu by remember { mutableStateOf<RecordingSchedule?>(null) }
    // Back from the player: read where you got to again (the progress bars).
    var resumeTick by remember { mutableStateOf(0) }
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) resumeTick++ }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    // The clock, for "recording until" bars (moves on every few seconds).
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) { kotlinx.coroutines.delay(5_000); nowMs = System.currentTimeMillis() }
    }
    var seriesMenu by remember { mutableStateOf<SeriesRule?>(null) }
    var seriesKeepMenu by remember { mutableStateOf<SeriesRule?>(null) }
    // A series' Backup Channels (by id, so ticking a copy shows at once).
    var seriesBackupMenu by remember { mutableStateOf<String?>(null) }
    // A series' own extra time: which one is being picked ("pre" / "post").
    var seriesPadMenu by remember { mutableStateOf<Pair<SeriesRule, String>?>(null) }
    val liveSettings by viewModel.look.collectAsStateWithLifecycle()
    val recContext = androidx.compose.ui.platform.LocalContext.current
    fun minLabel(m: Int): String = if (m <= 0) recContext.getString(R.string.iptv_recording_optimization_off)
        else recContext.getString(R.string.iptv_manual_recording_length_min, m)
    fun padLine(r: SeriesRule): String? = if (!r.hasOwnTimes) null else listOfNotNull(
        r.preMin.takeIf { it >= 0 }?.let { if (it == 0) recContext.getString(R.string.iptv_recui_no_early) else recContext.getString(R.string.iptv_recui_min_before, it) },
        r.postMin.takeIf { it >= 0 }?.let { if (it == 0) recContext.getString(R.string.iptv_recui_no_extra) else recContext.getString(R.string.iptv_recui_min_after, it) }
    ).joinToString(" · ")
    var repeatMenu by remember { mutableStateOf<RepeatRule?>(null) }
    // Which playlist each recording uses: shown on the cards when there's more than one (handy
    // with a one-connection login: don't watch that playlist while it records).
    val playlistNames by viewModel.playlistNames.collectAsStateWithLifecycle()
    fun playlistOf(sourceId: String): String? = playlistNames[sourceId]
    val showPlaylist = playlistNames.size > 1
    fun withPlaylist(channelName: String, sourceId: String): String =
        if (showPlaylist) listOfNotNull(channelName, playlistOf(sourceId)).joinToString(" · ") else channelName
    LaunchedEffect(recordings) { viewModel.loadPosters(recordings); viewModel.loadArt(recordings); viewModel.loadAbout(recordings); viewModel.loadEpisodeNames(recordings) }
    var menuFor by remember { mutableStateOf<LiveTvRecording?>(null) }
    var renameFor by remember { mutableStateOf<LiveTvRecording?>(null) }
    LaunchedEffect(Unit) { viewModel.refreshRecordingTitles() }
    // Fix match: the show's name, and whether it's surely a show (null = don't know).
    var fixMatchFor by remember { mutableStateOf<Pair<String, Boolean?>?>(null) }
    var confirmDelete by remember { mutableStateOf<LiveTvRecording?>(null) }
    // Stopping a recording or a series asks first: what the button said, what it stops, and how.
    var confirmStop by remember { mutableStateOf<Triple<String, String, () -> Unit>?>(null) }
    var infoFor by remember { mutableStateOf<LiveTvRecording?>(null) }
    // New Recording: picking the channel, then the time.
    var pickingChannel by remember { mutableStateOf(false) }
    var manualFor by remember { mutableStateOf<com.nuvio.tv.livetv.model.LiveChannel?>(null) }
    val pickerChannels by viewModel.pickerChannels.collectAsStateWithLifecycle()
    val displayChannels by viewModel.displayChannels.collectAsStateWithLifecycle()
    val logoByKey = remember(displayChannels) { displayChannels.associate { it.key to it.logo } }
    val use24h by viewModel.use24h.collectAsStateWithLifecycle()
    val newButton = remember { FocusRequester() }
    val first = remember { FocusRequester() }
    val colors = NuvioTheme.colors
    val look by viewModel.look.collectAsStateWithLifecycle()
    val storage by viewModel.storage.collectAsStateWithLifecycle()
    val upright = com.nuvio.tv.mobile.rememberIsMobileView()

    val now = recordings.filter { it.isRecording }
    val done = recordings.filter { !it.isRecording }
    val entries = remember(done, posters) { groupRecorded(done, posters) }
    // A folder that's open, a move being chosen, and a whole folder being deleted.
    // Kept while a recording plays (Recordings leaves the screen), so Back returns to the folder.
    var openShowKey by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    // A show's folder picked on a Home row card: open on it (also when the page comes back as it was).
    // The folder a Home card opened: Back from it returns to Home, not to the Recordings list.
    var launchedShowKey by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { RecordingsLaunch.takeShow()?.let { openShowKey = it; launchedShowKey = it } }
    val openShow = entries.firstOrNull { it.key == openShowKey } as? RecordedShow
    LaunchedEffect(openShow == null) {
        if (openShow == null) {
            // (Opened from Home: give the list a moment to be read before giving up on the folder.)
            if (openShowKey != null) kotlinx.coroutines.delay(1_500)
            openShowKey = null
            // Back from a folder: the highlight returns to the top of the Recorded tab.
            kotlinx.coroutines.delay(120)
            runCatching { first.requestFocus() }
        }
    }
    // The open folder's page, to hand it the highlight back.
    val folderFocus = remember { FocusRequester() }
    var movePick by remember { mutableStateOf<List<LiveTvRecording>?>(null) }
    var confirmDeleteShow by remember { mutableStateOf<RecordedShow?>(null) }
    val moving by viewModel.move.collectAsStateWithLifecycle()
    val optimization by viewModel.optimization.collectAsStateWithLifecycle()
    var showOptimization by remember(optimization) { mutableStateOf(true) }
    LaunchedEffect(optimization) {
        val shown = optimization
        if (shown?.cancellable == false) { kotlinx.coroutines.delay(10_000); showOptimization = false; viewModel.recorder.dismissOptimization(shown) }
    }
    val playNow: (LiveTvRecording) -> Unit = { rec ->
        // Nothing saved yet (it's still connecting): say so instead of an error.
        if (rec.durationSec <= 0) LiveTvNotice.show(
            plainProblem(recContext, rec.problem)?.let { recContext.getString(R.string.iptv_recui_nothing_yet_why, rec.title, it) }
                ?: recContext.getString(R.string.iptv_recui_nothing_yet, rec.title)
        )
        else onPlay(viewModel.playUrl(rec), rec.title, posters[rec.id], rec.id, false)
    }
    // The tabs: Recorded first. Until one is picked, it opens on the first one that has anything.
    var pickedTab by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(-1) }
    val hasSeries = seriesRules.isNotEmpty() || repeatRules.isNotEmpty()
    val tab = if (pickedTab >= 0) pickedTab else when {
        done.isNotEmpty() -> TAB_RECORDED
        schedules.isNotEmpty() -> TAB_SCHEDULED
        hasSeries -> TAB_SERIES
        else -> TAB_RECORDED
    }
    val tabHasItems = when (tab) {
        TAB_RECORDED -> entries.isNotEmpty()
        TAB_SCHEDULED -> schedules.isNotEmpty()
        else -> hasSeries
    }
    val tabReqs = remember { List(3) { FocusRequester() } }
    // Watch on the Recording now strip (Up from the list lands there).
    val nowWatchReq = remember { FocusRequester() }
    // Posters for the shows set to record (the recordings' own are looked up above).
    val titlePosters by viewModel.titlePosters.collectAsStateWithLifecycle()
    LaunchedEffect(schedules, seriesRules, repeatRules) {
        viewModel.loadTitlePosters(
            schedules.map { RecordingsViewModel.TitleAsk(it.title, it.channel.name, !it.episode.isNullOrBlank()) } +
                seriesRules.filterNot { it.matchKeyword }.map { RecordingsViewModel.TitleAsk(it.title, it.channel.name, series = true) } +
                repeatRules.map { RecordingsViewModel.TitleAsk(it.title, it.channel.name) }
        )
    }
    fun posterOf(rec: LiveTvRecording): String? = posters[rec.id] ?: titlePosters[posterKey(rec.title)]
    // Backdrops and descriptions for the Modern Series rules tab's cards (board 49).
    val titleArt by viewModel.titleArt.collectAsStateWithLifecycle()
    LaunchedEffect(seriesRules, repeatRules) {
        viewModel.loadTitleArt(
            seriesRules.filterNot { it.matchKeyword }.map { RecordingsViewModel.TitleAsk(it.title, it.channel.name, series = true) } +
                repeatRules.map { RecordingsViewModel.TitleAsk(it.title, it.channel.name) }
        )
    }

    androidx.compose.runtime.CompositionLocalProvider(
        com.nuvio.tv.livetv.ui.LocalGuideDarkness provides look.guideInfoBackground
    ) {
    com.nuvio.tv.mobile.RedesignedPage("recordings") { ModernWrap {
    Box(
        modifier = Modifier
            .fillMaxSize()
            // The same background as the guide and Sports (Settings → Live TV → Guide & Sports Background).
            .muiScreenBackground()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .menuReturn()
                // While a folder is open on top, nothing underneath can take the highlight: the
                // highlight can't move in here, and a key pressed while it's somehow in here
                // (it's hidden under the folder) sends it back to the folder instead.
                .focusProperties { enter = { if (openShowKey != null) androidx.compose.ui.focus.FocusRequester.Cancel else androidx.compose.ui.focus.FocusRequester.Default } }
                .focusGroup()
                .onPreviewKeyEvent { e ->
                    if (openShowKey == null) false
                    else {
                        if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) runCatching { folderFocus.requestFocus() }
                        true
                    }
                }
                .muiPageFrame()
        ) {
            com.nuvio.tv.livetv.record.MuiRecordingsHeader(
                tab = tab,
                scheduledCount = schedules.size,
                seriesCount = seriesRules.size + repeatRules.size,
                freeText = storage.freeBytes.takeIf { it != Long.MAX_VALUE }?.let { androidx.compose.ui.res.stringResource(R.string.iptv_place_free, sizeLabel(it)) },
                tabReqs = tabReqs,
                newRequester = newButton,
                onTab = { pickedTab = it },
                onSettings = onOpenSettings,
                onNew = { pickingChannel = true },
            )
            // No room for it in the upright phone's top line.
            if (upright && storage.freeBytes != Long.MAX_VALUE) com.nuvio.tv.livetv.mui.MuiText(
                stringResource(R.string.iptv_place_free, sizeLabel(storage.freeBytes)), Modifier.padding(top = 6.dp, start = 2.dp), size = 13, color = com.nuvio.tv.livetv.mui.Mui.Dim
            )
            Spacer(Modifier.height(if (upright) 10.dp else 18.dp))
            if (recordings.isEmpty() && schedules.isEmpty() && seriesRules.isEmpty() && repeatRules.isEmpty()) {
                com.nuvio.tv.ui.components.NuvioMessage(
                    stringResource(R.string.iptv_recordings_no_recordings_yet),
                    stringResource(com.nuvio.tv.mobile.touchHint(R.string.iptv_recordings_in_the_live_tv_guide_hold_ok_on, R.string.iptv_recordings_guide_hold_touch)),
                    Modifier.fillMaxSize(),
                )
                return@Column
            }

            // ---- Recording now: a thin strip each, above the tabs.
            if (now.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    now.take(2).forEach { rec ->
                        MuiRecordingNow(
                            rec = rec,
                            nowMs = nowMs,
                            onWatch = { playNow(rec) },
                            onStop = { confirmStop = Triple(recContext.getString(R.string.iptv_recui_stop_recording), rec.title) { viewModel.stop(rec) } },
                            onMenu = { menuFor = rec },
                            // The last strip takes Up from the list; Up from a strip goes to the tab you're on.
                            watchRequester = if (rec === now.take(2).last()) nowWatchReq else null,
                            upTo = if (rec === now.first()) tabReqs[tab] else null,
                        )
                    }
                    if (now.size > 2) {
                        LiveText(androidx.compose.ui.res.pluralStringResource(R.plurals.iptv_recordings_more_now, now.size - 2, now.size - 2), size = LiveType.Body, color = colors.TextSecondary)
                    }
                }
                Spacer(Modifier.height(16.dp))
            }

            // Up out of the list: the Recording now strip right above it (the tabs and buttons are further up and
            // nearer the list's left edge, so the highlight used to jump over the strip's Watch / Stop at the right).
            val leaveUp = if (now.isNotEmpty()) Modifier.focusProperties {
                exit = { d -> if (d == androidx.compose.ui.focus.FocusDirection.Up) nowWatchReq else FocusRequester.Default }
            }.focusGroup() else Modifier
            Box(Modifier.fillMaxWidth().weight(1f).then(leaveUp)) {
                when (tab) {
                    TAB_RECORDED -> {
                        if (done.isEmpty()) EmptyNote(androidx.compose.ui.res.stringResource(R.string.iptv_rec_empty_recorded))
                        else MuiRecordedTab(
                            entries = entries,
                            posters = posters,
                            titlePosters = titlePosters,
                            episodeNames = episodeNames,
                            about = about,
                            resumeTick = resumeTick,
                            isWatched = { viewModel.isWatched(it) },
                            resumeOf = { viewModel.resume(it) },
                            seriesRuleFor = { title -> seriesRules.firstOrNull { !it.matchKeyword && posterKey(it.title) == posterKey(title) } },
                            firstRequester = first,
                            onPlay = { rec ->
                                if (rec.status != RecordingStatus.FAILED) playNow(rec) else menuFor = rec
                            },
                            onMenu = { menuFor = it },
                            onOpenFolder = { openShowKey = it },
                            onSeriesOptions = { seriesMenu = it },
                            art = art,
                            onPlayFromStart = { rec -> onPlay(viewModel.playUrl(rec), rec.title, posters[rec.id], rec.id, true) },
                            onMove = if (storage.choices.size > 1) ({ recs -> movePick = recs }) else null,
                            onDelete = { confirmDelete = it },
                            onDeleteAll = { confirmDeleteShow = it },
                            onSeriesBackups = { seriesBackupMenu = it.id },
                            nextOf = { title ->
                                val ruleId = seriesRules.firstOrNull { !it.matchKeyword && posterKey(it.title) == posterKey(title) }?.id
                                if (ruleId == null) null else schedules.filter { it.seriesId == ruleId && it.startMs > System.currentTimeMillis() }.minOfOrNull { it.startMs }
                            },
                        )
                    }
                    TAB_SCHEDULED -> {
                        if (schedules.isEmpty()) EmptyNote(stringResource(com.nuvio.tv.mobile.touchHint(R.string.iptv_recui_empty_scheduled, R.string.iptv_recui_empty_scheduled_touch)))
                        else ScheduledByDay(
                            schedules = schedules,
                            posterOf = { titlePosters[posterKey(it.title)] },
                            channelLine = { withPlaylist(it.channel.name, it.channel.sourceId) },
                            noteOf = {
                                when {
                                    it.useCatchup -> viewModel.catchupNote(it)
                                    it.seriesId in keywordRuleIds && it.nextTryMs > 0L ->
                                        recContext.getString(R.string.iptv_keyword_recording_waiting)
                                    else -> null
                                }
                            },
                            badgeOf = {
                                when {
                                    it.seriesId in keywordRuleIds -> recContext.getString(R.string.iptv_keyword_recording_badge)
                                    it.seriesId != null -> recContext.getString(R.string.iptv_recui_tab_series)
                                    else -> null
                                }
                            },
                            use24h = use24h,
                            firstModifier = Modifier.focusRequester(first),
                            onClick = { scheduleMenu = it }
                        )
                    }
                    else -> {
                        if (!hasSeries) EmptyNote(androidx.compose.ui.res.stringResource(com.nuvio.tv.mobile.touchHint(R.string.iptv_rec_empty_series, R.string.iptv_recui_empty_series_touch)))
                        else MuiSeriesTab(
                            entries = seriesRules.map { MuiRuleEntry.Series(it) } + repeatRules.map { MuiRuleEntry.Repeat(it) },
                            titlePosters = titlePosters,
                            titleArt = titleArt,
                            schedules = schedules,
                            logoOf = { c -> if (logoByKey.containsKey(c.key)) logoByKey[c.key] else c.logo },
                            use24h = use24h,
                            firstRequester = first,
                            lineOf = { e ->
                                when (e) {
                                    is MuiRuleEntry.Series -> (when {
                                        e.rule.matchKeyword -> recContext.getString(R.string.iptv_keyword_recording_rule)
                                        e.rule.newOnly -> recContext.getString(R.string.iptv_rec_new_episodes)
                                        else -> recContext.getString(R.string.iptv_rec_all_episodes)
                                    }) + " · " + (if (e.rule.keepLast > 0) recContext.getString(R.string.iptv_rec_keep_last, e.rule.keepLast) else recContext.getString(R.string.iptv_rec_keep_all))
                                    is MuiRuleEntry.Repeat -> RepeatRule.daysLabel(recContext, e.rule.days) + " " + repeatTime(e.rule.minuteOfDay, use24h)
                                }
                            },
                            extraOf = { r ->
                                val pre = if (r.preMin >= 0) r.preMin else liveSettings.recordPreMinutes
                                val post = if (r.postMin >= 0) r.postMin else liveSettings.recordPostMinutes
                                listOf(
                                    if (pre == 0) recContext.getString(R.string.iptv_rec_pad_no_early) else recContext.getString(R.string.iptv_rec_pad_before, pre),
                                    if (post == 0) recContext.getString(R.string.iptv_rec_pad_no_extra) else recContext.getString(R.string.iptv_rec_pad_after, post),
                                ).joinToString(" · ")
                            },
                            recordedCount = { title -> done.count { posterKey(it.title) == posterKey(title) } },
                            backupCount = { r -> viewModel.scheduler.backupCopies(r).count { it.usable && !it.skipped } },
                            onRecorded = { title ->
                                val show = entries.firstOrNull { it is RecordedShow && posterKey(it.title) == posterKey(title) }
                                pickedTab = TAB_RECORDED
                                if (show != null) openShowKey = show.key
                            },
                            onOptions = { e ->
                                when (e) {
                                    is MuiRuleEntry.Series -> seriesMenu = e.rule
                                    is MuiRuleEntry.Repeat -> repeatMenu = e.rule
                                }
                            },
                            onStop = { e ->
                                confirmStop = when (e) {
                                    is MuiRuleEntry.Series -> Triple(
                                        recContext.getString(if (e.rule.matchKeyword) R.string.iptv_keyword_recording_stop else R.string.iptv_recui_stop_series), e.title,
                                    ) { viewModel.scheduler.removeSeries(e.rule.id) }
                                    is MuiRuleEntry.Repeat -> Triple(recContext.getString(R.string.iptv_recui_stop_repeating), e.title) { viewModel.scheduler.removeRepeat(e.rule.id) }
                                }
                            },
                            onBackups = { seriesBackupMenu = it.id },
                            onSchedule = { scheduleMenu = it },
                        )
                    }
                }
            }
        }
        // An open folder: the show's page, over the tabs.
        openShow?.let { show ->
            RecordedShowPage(
                show = show,
                art = art,
                about = about,
                episodeNames = episodeNames,
                resumeTick = resumeTick,
                resumeOf = { viewModel.resume(it) },
                isWatched = { viewModel.isWatched(it) },
                onPlay = { playNow(it) },
                onMenu = { menuFor = it },
                onMarkAllWatched = { viewModel.markWatched(show.episodes); resumeTick++ },
                onMoveAll = if (storage.choices.size > 1) ({ movePick = show.episodes }) else null,
                onDeleteAll = { confirmDeleteShow = show },
                onClose = {
                    val leave = onLeave
                    if (leave != null && openShowKey != null && openShowKey == launchedShowKey) {
                        launchedShowKey = null
                        leave()
                    } else openShowKey = null
                },
                backdrop = look.guideBackdrop,
                pageFocus = folderFocus
            )
        }
        if (moving == null && showOptimization) optimization?.let { state ->
            Column(
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = 28.dp).width(360.dp)
                    .clip(RoundedCornerShape(liveCorner())).background(com.nuvio.tv.livetv.ui.guideSurface())
                    .border(1.dp, com.nuvio.tv.livetv.ui.GuideGlassEdge, RoundedCornerShape(liveCorner())).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LiveText(androidx.compose.ui.platform.LocalContext.current.getString(R.string.iptv_recording_optimization_heading), size = LiveType.Body, weight = FontWeight.Bold)
                LiveText(state.title, size = LiveType.Body, color = colors.TextSecondary)
                LiveText(state.message + (state.progress?.let { " · $it%" } ?: ""), size = LiveType.Small, color = colors.TextTertiary)
                state.progress?.let { ProgressLine(it / 100f, colors.Secondary, Modifier.fillMaxWidth()) }
                if (state.cancellable) LiveText(stringResource(com.nuvio.tv.mobile.touchHint(R.string.iptv_recordings_to_cancel_hold_ok_on_this_recording, R.string.iptv_recordings_cancel_hold_touch)), size = LiveType.Small, color = colors.TextTertiary)
            }
        }
        // A move between drives: what's moving and how far along.
        moving?.let { m ->
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 48.dp, bottom = 28.dp)
                    .width(340.dp)
                    .clip(RoundedCornerShape(liveCorner()))
                    .background(com.nuvio.tv.livetv.ui.guideSurface())
                    .border(1.dp, com.nuvio.tv.livetv.ui.GuideGlassEdge, RoundedCornerShape(liveCorner()))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LiveText(
                    stringResource(if (m.stopping) R.string.iptv_recui_stopping else R.string.iptv_recordings_moving_recordings) + if (m.count > 1) stringResource(R.string.iptv_recui_of_count, m.index, m.count) else "",
                    size = LiveType.Body, weight = FontWeight.Bold
                )
                LiveText(m.title, size = LiveType.Body, color = colors.TextSecondary)
                ProgressLine(if (m.totalBytes > 0) m.doneBytes.toFloat() / m.totalBytes else 0f, colors.Secondary, Modifier.fillMaxWidth())
                LiveText(stringResource(R.string.iptv_recui_size_of, sizeLabel(m.doneBytes), sizeLabel(m.totalBytes)), size = LiveType.Small, color = colors.TextTertiary)
                LiveText(
                    stringResource(if (m.stopping) (if (m.network) R.string.iptv_recui_stops_when_done else R.string.iptv_recui_stopping_dots)
                    else R.string.iptv_recui_to_stop),
                    size = LiveType.Small, color = colors.TextTertiary
                )
            }
            }
        }
    } }
    }
    val anything = recordings.isNotEmpty() || schedules.isNotEmpty() || seriesRules.isNotEmpty() || repeatRules.isNotEmpty()
    LaunchedEffect(anything) {
        kotlinx.coroutines.delay(120)
        // A folder open (back from watching one of its episodes): the folder keeps the highlight.
        if (openShowKey != null) return@LaunchedEffect
        // The top of the tab that's open; its tab when it's empty; nothing yet: New Recording.
        runCatching {
            when {
                !anything -> newButton.requestFocus()
                tabHasItems -> first.requestFocus()
                else -> tabReqs[tab].requestFocus()
            }
        }
    }
    scheduleMenu?.let { s ->
        RecordingActionDialog(
            title = s.title,
            detail = s.channel.name + " · " + dateLabel(recContext, s.startMs) +
                (playlistOf(s.channel.sourceId)?.let { "\n" + recContext.getString(R.string.iptv_recui_from_playlist, it) } ?: ""),
            actions = listOf(
                recContext.getString(R.string.iptv_recui_cancel_recording) to { scheduleMenu = null; viewModel.scheduler.cancel(s.id) },
                recContext.getString(R.string.iptv_recui_fix_match) to { scheduleMenu = null; fixMatchFor = s.title to (if (s.episode.isNullOrBlank()) null else true) },
                recContext.getString(R.string.iptv_menu_close) to { scheduleMenu = null }
            ),
            onDismiss = { scheduleMenu = null }
        )
    }
    // A series: stop it, or choose how many episodes to keep (its own list, so Stop is never
    // pushed off the bottom by the keep choices).
    seriesMenu?.let { r ->
        val ruleDetail = if (r.matchKeyword) recContext.getString(R.string.iptv_keyword_recording_rule_detail, r.channel.name)
            else recContext.getString(if (r.newOnly) R.string.iptv_recui_rule_new_only else R.string.iptv_recui_rule_every, r.channel.name)
        val stopLabel = if (r.matchKeyword) recContext.getString(R.string.iptv_keyword_recording_stop) else recContext.getString(R.string.iptv_recui_stop_series)
        val keepLabel = if (r.matchKeyword) recContext.getString(R.string.iptv_keyword_recording_keep) else recContext.getString(R.string.iptv_recui_episodes_to_keep)
        // Backup channels: the same channel in other playlists, for when catch-up fails here.
        var backupCopies by remember(r.id) { mutableStateOf<List<SeriesBackupCopy>?>(null) }
        LaunchedEffect(r) { if (!r.matchKeyword) backupCopies = runCatching { viewModel.scheduler.backupCopies(r) }.getOrNull() }
        val usableBackups = backupCopies.orEmpty().filter { it.usable && !it.skipped }
        val backupState = when {
            r.backupsOff -> recContext.getString(R.string.iptv_series_backup_off)
            backupCopies == null -> recContext.getString(R.string.iptv_series_backup_automatic)
            usableBackups.isEmpty() -> recContext.getString(R.string.iptv_series_backup_none)
            else -> recContext.getString(R.string.iptv_series_backup_automatic_count, usableBackups.size)
        }
        val backupLine = when {
            r.matchKeyword -> null
            r.backupsOff -> recContext.getString(R.string.iptv_series_backup_detail_off)
            usableBackups.isNotEmpty() -> recContext.getString(R.string.iptv_series_backup_detail, usableBackups.first().playlistName)
            else -> null
        }
        RecordingActionDialog(
            title = r.title,
            detail = (playlistOf(r.channel.sourceId)?.let { recContext.getString(R.string.iptv_recui_from_playlist, it) + "\n" } ?: "") + ruleDetail +
                (backupLine?.let { "\n$it" } ?: ""),
            actions = buildList {
                add(stopLabel to { seriesMenu = null; confirmStop = Triple(stopLabel, r.title) { viewModel.scheduler.removeSeries(r.id) } })
                if (!r.matchKeyword) add(recContext.getString(if (r.newOnly) R.string.iptv_recui_record_new_only else R.string.iptv_recui_record_all) to {
                    seriesMenu = null; viewModel.scheduler.setNewOnly(r.id, !r.newOnly)
                })
                add(recContext.getString(R.string.iptv_recui_setting_value, keepLabel, if (r.keepLast == 0) recContext.getString(R.string.iptv_recui_keep_all_value) else recContext.getString(R.string.iptv_recui_keep_last_value, r.keepLast)) to { seriesMenu = null; seriesKeepMenu = r })
                add(recContext.getString(R.string.iptv_recui_setting_value, recContext.getString(R.string.iptv_recui_start_early), if (r.preMin < 0) recContext.getString(R.string.iptv_recui_default_value, minLabel(liveSettings.recordPreMinutes)) else minLabel(r.preMin)) to {
                    seriesMenu = null; seriesPadMenu = r to "pre"
                })
                add(recContext.getString(R.string.iptv_recui_setting_value, recContext.getString(R.string.iptv_recui_keep_after), if (r.postMin < 0) recContext.getString(R.string.iptv_recui_default_value, minLabel(liveSettings.recordPostMinutes)) else minLabel(r.postMin)) to {
                    seriesMenu = null; seriesPadMenu = r to "post"
                })
                if (!r.matchKeyword) add(recContext.getString(R.string.iptv_series_backup_row, backupState) to {
                    seriesMenu = null; seriesBackupMenu = r.id
                })
                if (!r.matchKeyword) add(recContext.getString(R.string.iptv_recui_fix_match) to { seriesMenu = null; fixMatchFor = r.title to true })
                add(recContext.getString(R.string.iptv_menu_close) to { seriesMenu = null })
            },
            onDismiss = { seriesMenu = null }
        )
    }
    repeatMenu?.let { r ->
        RecordingActionDialog(
            title = r.title,
            detail = (playlistOf(r.channel.sourceId)?.let { recContext.getString(R.string.iptv_recui_from_playlist, it) + "\n" } ?: "") +
                recContext.getString(R.string.iptv_recui_repeat_detail, r.channel.name, RepeatRule.daysLabel(recContext, r.days), repeatTime(r.minuteOfDay, use24h)),
            actions = listOf(
                recContext.getString(R.string.iptv_recui_stop_repeating) to {
                    repeatMenu = null
                    confirmStop = Triple(recContext.getString(R.string.iptv_recui_stop_repeating), r.title) { viewModel.scheduler.removeRepeat(r.id) }
                },
                recContext.getString(R.string.iptv_menu_close) to { repeatMenu = null }
            ),
            onDismiss = { repeatMenu = null }
        )
    }
    val backupRule = seriesBackupMenu?.let { id -> seriesRules.firstOrNull { it.id == id } }
    if (seriesBackupMenu != null && backupRule == null) LaunchedEffect(seriesBackupMenu) { seriesBackupMenu = null }
    backupRule?.let { r ->
        val id = r.id
        var copies by remember(id) { mutableStateOf<List<SeriesBackupCopy>?>(null) }
        // Again after each tick, so the list shows what's used now.
        LaunchedEffect(r) { copies = runCatching { viewModel.scheduler.backupCopies(r) }.getOrDefault(emptyList()) }
        val check = ACTION_TICK
        RecordingActionDialog(
            title = recContext.getString(R.string.iptv_series_backup_title),
            detail = recContext.getString(R.string.iptv_series_backup_help, r.title, playlistOf(r.channel.sourceId) ?: r.channel.name),
            actions = buildList {
                add((recContext.getString(R.string.iptv_series_backup_automatic) + if (!r.backupsOff) check else "") to {
                    viewModel.scheduler.setBackupsOff(r.id, false)
                })
                add((recContext.getString(R.string.iptv_series_backup_off) + if (r.backupsOff) check else "") to {
                    viewModel.scheduler.setBackupsOff(r.id, true)
                })
                val list = copies
                if (list != null && list.isEmpty()) {
                    add(recContext.getString(R.string.iptv_series_backup_none_found) to {})
                }
                var n = 0
                list.orEmpty().forEach { c ->
                    val name = c.channel.name + " · " + c.playlistName
                    if (c.usable) {
                        n++
                        val used = !r.backupsOff && !c.skipped
                        add(("$n. $name" + if (used) check else "") to {
                            viewModel.scheduler.setBackupUsed(r.id, com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(c.channel.key), !used)
                        })
                    } else {
                        add(recContext.getString(R.string.iptv_series_backup_no_catchup, name) to {
                            LiveTvNotice.show(recContext.getString(R.string.iptv_series_backup_no_catchup_notice))
                        })
                    }
                }
                add(recContext.getString(R.string.iptv_series_backup_close) to { seriesBackupMenu = null })
            },
            onDismiss = { seriesBackupMenu = null }
        )
    }
    seriesPadMenu?.let { (r, which) ->
        val pre = which == "pre"
        val current = if (pre) r.preMin else r.postMin
        val default = if (pre) liveSettings.recordPreMinutes else liveSettings.recordPostMinutes
        val choices = if (pre) listOf(0, 1, 2, 5, 10, 15, 30) else listOf(0, 2, 5, 10, 15, 20, 30, 45, 60)
        RecordingActionDialog(
            title = recContext.getString(if (pre) R.string.iptv_recui_start_early else R.string.iptv_recui_keep_after),
            detail = if (r.matchKeyword) recContext.getString(R.string.iptv_keyword_recording_padding_help)
                else recContext.getString(if (pre) R.string.iptv_recui_pad_pre_detail else R.string.iptv_recui_pad_post_detail, r.title),
            actions = (listOf(-1) + choices).map { m ->
                val label = (if (m < 0) recContext.getString(R.string.iptv_recui_default_value, minLabel(default)) else minLabel(m)) + if (current == m) ACTION_TICK else ""
                label to {
                    seriesPadMenu = null
                    if (pre) viewModel.scheduler.setPadding(r.id, m, r.postMin) else viewModel.scheduler.setPadding(r.id, r.preMin, m)
                }
            },
            onDismiss = { seriesPadMenu = null }
        )
    }
    seriesKeepMenu?.let { r ->
        RecordingActionDialog(
            title = if (r.matchKeyword) recContext.getString(R.string.iptv_keyword_recording_keep) else recContext.getString(R.string.iptv_recui_episodes_to_keep),
            detail = if (r.matchKeyword) recContext.getString(R.string.iptv_keyword_recording_retention_help)
                else recContext.getString(R.string.iptv_recui_keep_detail, r.title),
            actions = listOf(0, 1, 3, 5, 10).map { n ->
                val label = (when {
                    n != 0 -> recContext.getString(R.string.iptv_recui_keep_the_last, n)
                    r.matchKeyword -> recContext.getString(R.string.iptv_keyword_recording_keep_all)
                    else -> recContext.getString(R.string.iptv_recui_keep_all_episodes)
                }) + if (r.keepLast == n) ACTION_TICK else ""
                label to { seriesKeepMenu = null; viewModel.scheduler.setKeep(r.id, n) }
            },
            onDismiss = { seriesKeepMenu = null }
        )
    }

    menuFor?.let { rec ->
        val scanLabel = androidx.compose.ui.res.stringResource(R.string.iptv_dvr_scan_action)
        val renameLabel = androidx.compose.ui.res.stringResource(R.string.iptv_rec_rename)
        val actions = buildList<Pair<String, () -> Unit>> {
            if (optimization?.id == rec.id && optimization?.cancellable == true) add(
                androidx.compose.ui.platform.LocalContext.current.getString(R.string.iptv_recording_optimization_cancel) to {
                    menuFor = null; viewModel.recorder.cancelOptimization(rec.id)
                }
            )
            if (rec.status != RecordingStatus.FAILED) {
                val resumeAt = viewModel.resume(rec)
                add(recContext.getString(if (resumeAt != null) R.string.iptv_recui_resume else R.string.iptv_recui_play) to { menuFor = null; onPlay(viewModel.playUrl(rec), rec.title, posters[rec.id], rec.id, false) })
                if (resumeAt != null) add(recContext.getString(R.string.iptv_recui_play_from_beginning) to { menuFor = null; onPlay(viewModel.playUrl(rec), rec.title, posters[rec.id], rec.id, true) })
            }
            // Another TV's recording is stopped on that TV.
            if (rec.isRecording && !rec.fromOtherTv) add(recContext.getString(R.string.iptv_recui_stop_recording) to {
                menuFor = null
                confirmStop = Triple(recContext.getString(R.string.iptv_recui_stop_recording), rec.title) { viewModel.stop(rec) }
            })
            if (!rec.isRecording && rec.status != RecordingStatus.FAILED) {
                if (viewModel.isWatched(rec)) add(recContext.getString(R.string.iptv_recui_mark_unwatched) to { menuFor = null; viewModel.markUnwatched(listOf(rec)); resumeTick++ })
                else add(recContext.getString(R.string.iptv_recui_mark_watched) to { menuFor = null; viewModel.markWatched(listOf(rec)); resumeTick++ })
                if (storage.choices.size > 1) add(recContext.getString(R.string.iptv_recui_move_to) to { menuFor = null; movePick = listOf(rec) })
                // Never removed by "Delete recordings after" (Settings › Live TV › Recordings).
                if (!rec.fromOtherTv) add((recContext.getString(R.string.iptv_recui_keep_forever) + if (rec.keepForever) ACTION_TICK else "") to {
                    menuFor = null; viewModel.setKeepForever(rec, !rec.keepForever)
                })
            }
            add(recContext.getString(R.string.iptv_recui_information) to { menuFor = null; infoFor = rec })
            if (liveSettings.detectCommercials && !rec.fromOtherTv && rec.status == RecordingStatus.DONE && !rec.commercialScanPending)
                add(scanLabel to { menuFor = null; viewModel.requestCommercialScan(rec) })
            if (!rec.isRecording) add(renameLabel to { menuFor = null; renameFor = rec })
            // Wrong poster or artwork (a film instead of the show, the US version of a UK show):
            // pick the right one; it's used for every recording of this show.
            if (!com.nuvio.tv.livetv.data.LiveTvPosterResolver.isSportsRecording(rec.channelName, rec.title))
                add(recContext.getString(R.string.iptv_recui_fix_match) to { menuFor = null; fixMatchFor = rec.title to (if (rec.episode.isNullOrBlank()) null else true) })
            add(recContext.getString(R.string.iptv_recui_delete) to { menuFor = null; confirmDelete = rec })
        }
        RecordingActionDialog(title = rec.title, detail = plainProblem(recContext, rec.problem), actions = actions, onDismiss = { menuFor = null })
    }
    fixMatchFor?.let { (title, series) ->
        val fix = viewModel.fixFor(title)
        com.nuvio.tv.livetv.ui.FixMatchDialog(
            title = title,
            initialQuery = fix?.meta?.name ?: com.nuvio.tv.livetv.ui.LiveTvSearchBridge.cleanTitle(title).ifBlank { title },
            initialSeries = series,
            scopeNote = recContext.getString(R.string.iptv_recui_fix_match_scope),
            hasFix = fix != null,
            current = com.nuvio.tv.livetv.data.TitleMatchFixes.currentOf(fix),
            search = { q, kind, year -> viewModel.searchMatches(q, kind, year) },
            onPick = { c -> fixMatchFor = null; viewModel.setMatch(title, c) },
            onReset = { fixMatchFor = null; viewModel.setMatch(title, null) },
            onDismiss = { fixMatchFor = null }
        )
    }

    renameFor?.let { rec ->
        RecordingRenameDialog(rec, onDismiss = { renameFor = null }, onSave = { viewModel.rename(rec, it) })
    }
    // Move To while a move is going on: stop it, or let it carry on.
    if (movePick != null && moving != null) {
        val m = moving!!
        RecordingActionDialog(
            title = stringResource(R.string.iptv_recordings_moving_recordings),
            detail = recContext.getString(
                R.string.iptv_recui_move_busy_detail, m.title,
                if (m.count > 1) recContext.getString(R.string.iptv_recui_of_count, m.index, m.count) else "",
                recContext.getString(R.string.iptv_recui_size_of, sizeLabel(m.doneBytes), sizeLabel(m.totalBytes))
            ) + if (m.network) recContext.getString(R.string.iptv_recui_move_busy_network) else "",
            actions = (if (m.stopping) emptyList<Pair<String, () -> Unit>>() else listOf(recContext.getString(R.string.iptv_recui_stop_moving) to { movePick = null; viewModel.stopMove() })) +
                listOf(recContext.getString(R.string.iptv_recui_keep_going) to { movePick = null }),
            onDismiss = { movePick = null }
        )
    } else movePick?.let { recs ->
        val here = recs.mapNotNull { storage.idOf(it) }.distinct()
        val current = storage.currentId
        // Each drive once: a drive moves recordings into the folder chosen for it (Save Recordings To).
        val allPlaces = storage.places
        fun placeName(p: RecordingStorage.Place, c: RecordingStorage.Choice): String =
            RecordingStorage.folderName(c)?.let { p.label + " › " + it } ?: p.label
        val nowOn = here.singleOrNull()?.let { id ->
            allPlaces.firstNotNullOfOrNull { p -> p.all.firstOrNull { it.id == id }?.let { placeName(p, it) } }
        }
        val places = allPlaces.filter { p -> val c = p.choice; c != null && recs.any { storage.idOf(it) != c.id } }
        RecordingActionDialog(
            title = if (recs.size == 1) recContext.getString(R.string.iptv_recui_move_one, recs.first().title) else recContext.getString(R.string.iptv_recui_move_many, recs.size),
            detail = listOfNotNull(
                nowOn?.let { recContext.getString(R.string.iptv_move_now_on, it) },
                recContext.getString(R.string.iptv_recui_move_detail)
            ).joinToString(" "),
            actions = places.map { p ->
                val c = p.choice!!
                val parts = ArrayList<String>()
                parts += p.label
                if (!(c.isNetwork && c.totalBytes <= 0)) parts += recContext.getString(R.string.iptv_recui_free, RecordingStorage.sizeLabel(c.freeBytes))
                if (p.isDrive) parts += RecordingStorage.folderName(c)?.let { recContext.getString(R.string.iptv_move_into_folder, it) }
                    ?: if (c.isFolder) recContext.getString(R.string.iptv_move_into_folder, recContext.getString(R.string.iptv_place_top_of_drive).lowercase()) else recContext.getString(R.string.iptv_move_into_app_folder)
                if (c.id == current) parts += recContext.getString(R.string.iptv_move_new_ones_go_here)
                parts.joinToString(" · ") to { movePick = null; viewModel.moveTo(recs, c) }
            } + listOf(recContext.getString(R.string.iptv_recui_cancel) to { movePick = null }),
            onDismiss = { movePick = null }
        )
    }
    confirmDeleteShow?.let { show ->
        RecordingActionDialog(
            title = recContext.getString(R.string.iptv_recui_delete_all_title, show.title),
            detail = recContext.getString(R.string.iptv_recui_delete_all_detail, show.episodes.size),
            actions = listOf(
                recContext.getString(R.string.iptv_recui_cancel) to { confirmDeleteShow = null },
                recContext.getString(R.string.iptv_recui_delete_all) to { confirmDeleteShow = null; show.episodes.forEach { viewModel.delete(it) } }
            ),
            onDismiss = { confirmDeleteShow = null }
        )
    }
    if (pickingChannel) ManualRecordingChannelPicker(
        channels = pickerChannels,
        onPick = { ch -> pickingChannel = false; manualFor = ch },
        onDismiss = { pickingChannel = false }
    )
    manualFor?.let { ch ->
        ManualRecordingDialog(
            channel = ch,
            use24h = use24h,
            onSchedule = { title, start, stop, days -> manualFor = null; viewModel.scheduleManual(ch, title, start, stop, days) },
            onKeyword = { keyword ->
                viewModel.scheduler.addKeyword(ch, keyword).also { if (it == KeywordRecordingResult.ADDED) pickedTab = TAB_SERIES }
            },
            onDismiss = { manualFor = null }
        )
    }
    infoFor?.let { picked ->
        // Live: a recording still going keeps its size and length up to date.
        val rec = recordings.firstOrNull { it.id == picked.id } ?: picked
        RecordingInfoDialog(rec, savedOnLabel(recContext, storage, rec.dir), playlistOf(rec.channelKey.substringBefore('|')), about = recordingAbout(rec, about), onDismiss = { infoFor = null })
    }
    confirmStop?.let { (label, what, stop) ->
        RecordingActionDialog(
            title = label,
            detail = what,
            actions = listOf(
                recContext.getString(R.string.iptv_recui_cancel) to { confirmStop = null },
                label to { confirmStop = null; stop() }
            ),
            onDismiss = { confirmStop = null }
        )
    }
    confirmDelete?.let { rec ->
        RecordingActionDialog(
            title = recContext.getString(R.string.iptv_recui_delete_title, rec.title),
            detail = recContext.getString(if (rec.isRecording) R.string.iptv_recui_delete_recording_detail else R.string.iptv_recui_cant_undo),
            actions = listOf(
                recContext.getString(R.string.iptv_recui_cancel) to { confirmDelete = null },
                recContext.getString(R.string.iptv_recui_delete) to { confirmDelete = null; viewModel.delete(rec) }
            ),
            onDismiss = { confirmDelete = null }
        )
    }
}

internal const val TAB_RECORDED = 0
internal const val TAB_SCHEDULED = 1
internal const val TAB_SERIES = 2
/** Posters across a row in the Recorded and Series tabs. */
private const val POSTER_COLUMNS = 6
