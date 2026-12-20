@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.record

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
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.map
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.livetv.ui.liveCorner
import com.nuvio.tv.livetv.ui.guideBackdrop
import com.nuvio.tv.ui.theme.NuvioTheme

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
    fun minLabel(m: Int): String = if (m <= 0) recContext.getString(R.string.iptv_recui_off) else recContext.getString(R.string.iptv_recui_minutes, m)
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
    var infoFor by remember { mutableStateOf<LiveTvRecording?>(null) }
    // New Recording: picking the channel, then the time.
    var pickingChannel by remember { mutableStateOf(false) }
    var manualFor by remember { mutableStateOf<com.nuvio.tv.livetv.model.LiveChannel?>(null) }
    val pickerChannels by viewModel.pickerChannels.collectAsStateWithLifecycle()
    val use24h by viewModel.use24h.collectAsStateWithLifecycle()
    val newButton = remember { FocusRequester() }
    val first = remember { FocusRequester() }
    val colors = NuvioTheme.colors
    val look by viewModel.look.collectAsStateWithLifecycle()
    val storage by viewModel.storage.collectAsStateWithLifecycle()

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
            "\"${rec.title}\" hasn't recorded anything yet" + (rec.problem?.let { ": $it" } ?: ". Give it a few seconds.")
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

    androidx.compose.runtime.CompositionLocalProvider(
        com.nuvio.tv.livetv.ui.LocalGuideDarkness provides look.guideInfoBackground
    ) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            // The same background as the guide and Sports (Settings → Live TV → Guide & Sports Background).
            .guideBackdrop(look.guideBackdrop)
    ) {
        // The guide's background: the theme's glow behind the top of the screen.
        com.nuvio.tv.livetv.ui.ThemeGlow(look.guideBackdrop, Modifier.fillMaxWidth().height(260.dp))
        Column(
            modifier = Modifier
                .fillMaxSize()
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
                .padding(start = 56.dp, end = 48.dp, top = 32.dp)
        ) {
            Row(verticalAlignment = Alignment.Bottom) {
                // Recordings settings; Up or Left from the page reaches it, the page keeps the first highlight.
                RecordingsGearButton(onClick = onOpenSettings)
                Spacer(Modifier.width(14.dp))
                LiveText(stringResource(R.string.iptv_recordings_recordings), size = 30.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
                val free = storage.freeBytes
                if (free != Long.MAX_VALUE) LiveText(
                    "${sizeLabel(free)} free",
                    size = 15.sp,
                    color = colors.TextSecondary
                )
                Spacer(Modifier.width(18.dp))
                // Schedule by time or set a keyword rule for a channel.
                PillButton(
                    "+ New Recording",
                    primary = false,
                    modifier = Modifier.focusRequester(newButton),
                    onFocus = {},
                    onClick = { pickingChannel = true },
                    onMenu = { pickingChannel = true }
                )
            }
            Spacer(Modifier.height(20.dp))
            if (recordings.isEmpty() && schedules.isEmpty() && seriesRules.isEmpty() && repeatRules.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        LiveText(stringResource(R.string.iptv_recordings_no_recordings_yet), size = 20.sp, weight = FontWeight.SemiBold)
                        Spacer(Modifier.height(8.dp))
                        LiveText(
                            stringResource(com.nuvio.tv.mobile.touchHint(R.string.iptv_recordings_in_the_live_tv_guide_hold_ok_on, R.string.iptv_recordings_guide_hold_touch)),
                            size = 14.sp, color = colors.TextSecondary, maxLines = 3
                        )
                    }
                }
                return@Column
            }

            // ---- Recording now: a thin strip each, above the tabs.
            if (now.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    now.take(2).forEach { rec ->
                        RecordingNowCard(
                            rec = rec,
                            nowMs = nowMs,
                            onWatch = { playNow(rec) },
                            onStop = { viewModel.stop(rec) },
                            onMenu = { menuFor = rec }
                        )
                    }
                    if (now.size > 2) {
                        LiveText(androidx.compose.ui.res.pluralStringResource(R.plurals.iptv_recordings_more_now, now.size - 2, now.size - 2), size = 13.sp, color = colors.TextSecondary)
                    }
                }
                Spacer(Modifier.height(16.dp))
            }

            // ---- Recorded · Scheduled · Series. Coming in from above or below lands on the tab you're on.
            Row(
                modifier = Modifier
                    .focusProperties { enter = { tabReqs[tab] } }
                    .focusGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RecordingsTab(stringResource(R.string.iptv_recui_tab_recorded), done.size, tab == TAB_RECORDED, Modifier.focusRequester(tabReqs[TAB_RECORDED])) { pickedTab = TAB_RECORDED }
                RecordingsTab(stringResource(R.string.iptv_recui_tab_scheduled), schedules.size, tab == TAB_SCHEDULED, Modifier.focusRequester(tabReqs[TAB_SCHEDULED])) { pickedTab = TAB_SCHEDULED }
                RecordingsTab(stringResource(R.string.iptv_recui_tab_series), seriesRules.size + repeatRules.size, tab == TAB_SERIES, Modifier.focusRequester(tabReqs[TAB_SERIES])) { pickedTab = TAB_SERIES }
            }
            Spacer(Modifier.height(18.dp))

            Box(Modifier.fillMaxWidth().weight(1f)) {
                when (tab) {
                    TAB_RECORDED -> {
                        if (done.isEmpty()) EmptyNote(stringResource(R.string.iptv_recui_empty_recorded))
                        else LazyVerticalGrid(
                            columns = GridCells.Fixed(POSTER_COLUMNS),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalArrangement = Arrangement.spacedBy(18.dp),
                            contentPadding = PaddingValues(top = 4.dp, bottom = 40.dp)
                        ) {
                            gridItems(entries, key = { it.key }) { entry ->
                                val isFirst = entry.key == entries.firstOrNull()?.key
                                when (entry) {
                                    is RecordedShow -> {
                                        val counts = remember(entry, resumeTick) {
                                            val st = entry.episodes.map { viewModel.isWatched(it) to viewModel.resume(it) }
                                            st.count { it.first } to st.count { !it.first && it.second == null }
                                        }
                                        RecordedFolderCard(
                                            show = entry,
                                            poster = entry.episodes.firstNotNullOfOrNull { posters[it.id] } ?: titlePosters[posterKey(entry.title)],
                                            watched = counts.first,
                                            fresh = counts.second,
                                            modifier = if (isFirst) Modifier.focusRequester(first) else Modifier,
                                            onClick = { openShowKey = entry.key },
                                            onMenu = { openShowKey = entry.key }
                                        )
                                    }
                                    is SingleRecording -> {
                                        val rec = entry.rec
                                        RecordedCard(
                                            rec = rec,
                                            poster = posterOf(rec),
                                            watched = resumeTick.let { viewModel.isWatched(rec) },
                                            resumeFraction = resumeTick.let { viewModel.resume(rec) }?.let { ms ->
                                                if (rec.durationSec > 0) (ms / 1000.0 / rec.durationSec).toFloat().coerceIn(0f, 1f) else null
                                            },
                                            modifier = if (isFirst) Modifier.focusRequester(first) else Modifier,
                                            onClick = {
                                                if (rec.status != RecordingStatus.FAILED) onPlay(viewModel.playUrl(rec), rec.title, posters[rec.id], rec.id, false)
                                                else menuFor = rec
                                            },
                                            onMenu = { menuFor = rec }
                                        )
                                    }
                                }
                            }
                        }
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
                        if (!hasSeries) EmptyNote(stringResource(com.nuvio.tv.mobile.touchHint(R.string.iptv_recui_empty_series, R.string.iptv_recui_empty_series_touch)))
                        else LazyVerticalGrid(
                            columns = GridCells.Fixed(POSTER_COLUMNS),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalArrangement = Arrangement.spacedBy(18.dp),
                            contentPadding = PaddingValues(top = 4.dp, bottom = 40.dp)
                        ) {
                            gridItems(seriesRules, key = { it.id }) { r ->
                                SeriesPosterCard(
                                    title = r.title,
                                    poster = if (r.matchKeyword) null else titlePosters[posterKey(r.title)],
                                    channelLogo = r.channel.logo,
                                    line = (when {
                                        r.matchKeyword -> recContext.getString(R.string.iptv_keyword_recording_rule)
                                        r.newOnly -> recContext.getString(R.string.iptv_recui_new_episodes)
                                        else -> recContext.getString(R.string.iptv_recui_all_episodes)
                                    }) + " · " +
                                        (if (r.keepLast > 0) recContext.getString(R.string.iptv_recui_keep_last, r.keepLast) else recContext.getString(R.string.iptv_recui_keep_all)) +
                                        (padLine(r)?.let { " · $it" } ?: ""),
                                    channel = withPlaylist(r.channel.name, r.channel.sourceId),
                                    modifier = if (r.id == seriesRules.first().id) Modifier.focusRequester(first) else Modifier,
                                    onClick = { seriesMenu = r }
                                )
                            }
                            // Repeating recordings set by hand (Schedule a Recording → Repeat).
                            gridItems(repeatRules, key = { it.id }) { r ->
                                SeriesPosterCard(
                                    title = r.title,
                                    poster = titlePosters[posterKey(r.title)],
                                    channelLogo = r.channel.logo,
                                    line = RepeatRule.daysLabel(r.days) + " " + repeatTime(r.minuteOfDay, use24h),
                                    channel = withPlaylist(r.channel.name, r.channel.sourceId),
                                    modifier = if (seriesRules.isEmpty() && r.id == repeatRules.first().id) Modifier.focusRequester(first) else Modifier,
                                    onClick = { repeatMenu = r }
                                )
                            }
                        }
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
                LiveText(androidx.compose.ui.platform.LocalContext.current.getString(R.string.iptv_recording_optimization_heading), size = 14.sp, weight = FontWeight.Bold)
                LiveText(state.title, size = 13.sp, color = colors.TextSecondary)
                LiveText(state.message + (state.progress?.let { " · $it%" } ?: ""), size = 12.sp, color = colors.TextTertiary)
                state.progress?.let { ProgressLine(it / 100f, colors.Secondary, Modifier.fillMaxWidth()) }
                if (state.cancellable) LiveText(stringResource(com.nuvio.tv.mobile.touchHint(R.string.iptv_recordings_to_cancel_hold_ok_on_this_recording, R.string.iptv_recordings_cancel_hold_touch)), size = 12.sp, color = colors.TextTertiary)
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
                    size = 14.sp, weight = FontWeight.Bold
                )
                LiveText(m.title, size = 13.sp, color = colors.TextSecondary)
                ProgressLine(if (m.totalBytes > 0) m.doneBytes.toFloat() / m.totalBytes else 0f, colors.Secondary, Modifier.fillMaxWidth())
                LiveText(stringResource(R.string.iptv_recui_size_of, sizeLabel(m.doneBytes), sizeLabel(m.totalBytes)), size = 12.sp, color = colors.TextTertiary)
                LiveText(
                    stringResource(if (m.stopping) (if (m.network) R.string.iptv_recui_stops_when_done else R.string.iptv_recui_stopping_dots)
                    else R.string.iptv_recui_to_stop),
                    size = 12.sp, color = colors.TextTertiary
                )
            }
        }
    }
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
                add(stopLabel to { seriesMenu = null; viewModel.scheduler.removeSeries(r.id) })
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
                recContext.getString(R.string.iptv_recui_repeat_detail, r.channel.name, RepeatRule.daysLabel(r.days), repeatTime(r.minuteOfDay, use24h)),
            actions = listOf(
                recContext.getString(R.string.iptv_recui_stop_repeating) to { repeatMenu = null; viewModel.scheduler.removeRepeat(r.id) },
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
        val check = "  ✓"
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
                val label = (if (m < 0) recContext.getString(R.string.iptv_recui_default_value, minLabel(default)) else minLabel(m)) + if (current == m) "  ✓" else ""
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
                }) + if (r.keepLast == n) "  ✓" else ""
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
            if (rec.isRecording && !rec.fromOtherTv) add(recContext.getString(R.string.iptv_recui_stop_recording) to { menuFor = null; viewModel.stop(rec) })
            if (!rec.isRecording && rec.status != RecordingStatus.FAILED) {
                if (viewModel.isWatched(rec)) add(recContext.getString(R.string.iptv_recui_mark_unwatched) to { menuFor = null; viewModel.markUnwatched(listOf(rec)); resumeTick++ })
                else add(recContext.getString(R.string.iptv_recui_mark_watched) to { menuFor = null; viewModel.markWatched(listOf(rec)); resumeTick++ })
                if (storage.choices.size > 1) add(recContext.getString(R.string.iptv_recui_move_to) to { menuFor = null; movePick = listOf(rec) })
                // Never removed by "Delete recordings after" (Settings › Live TV › Recordings).
                if (!rec.fromOtherTv) add((recContext.getString(R.string.iptv_recui_keep_forever) + if (rec.keepForever) "  ✓" else "") to {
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
        RecordingActionDialog(title = rec.title, detail = rec.problem, actions = actions, onDismiss = { menuFor = null })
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
