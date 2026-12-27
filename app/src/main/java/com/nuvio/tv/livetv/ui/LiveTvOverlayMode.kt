package com.nuvio.tv.livetv.ui

import com.nuvio.tv.ui.components.skinCard
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.background
import com.nuvio.tv.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.livetv.data.CatchupUrlBuilder
import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.ui.components.SkinPanelKind
import com.nuvio.tv.ui.components.skinPanel
import com.nuvio.tv.mobile.OverlayTouch
import com.nuvio.tv.mobile.OverlayTouch.Part
import com.nuvio.tv.mobile.mobileTapBeside
import com.nuvio.tv.mobile.mobileTapWithin
import com.nuvio.tv.mobile.overlayTap
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.spokenHeading
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar

/** Where you are in overlay mode (TiviMate's name for it). */
private enum class OverlayLevel { CHANNELS, GROUPS, SCHEDULE, DATES,
    /** Modern Interface only: the buttons on the details card (Right from the channels). */
    ACTIONS }

/** A row of a channel's schedule: a day heading, or a program. */
private sealed interface ScheduleRow {
    data class Day(val dayStart: Long) : ScheduleRow
    data class Show(val program: EpgProgram, val dayStart: Long) : ScheduleRow
}

/**
 * Overlay mode: a see-through guide over the playing video.
 *  - Channels (Left from full screen): the group's channels, with the highlighted channel's
 *    schedule beside them and the current show's details top right.
 *  - Groups (Left again): the group list; the channels move right, the schedule hides.
 *  - Schedule (Right from channels): that channel's shows, earlier and later, with a column
 *    of dates; Right again moves into the dates to jump to another day.
 */
@Composable
internal fun LiveTvOverlayMode(
    viewModel: LiveTvViewModel,
    simpleControls: Boolean,
    onClose: () -> Unit,
    onFindInNuvio: (EpgProgram, LiveChannel) -> Unit
) {
    // Interface size (Settings → Live TV → Look) sizes overlay mode through MuiScale.
    val scale = if (simpleControls) 1.2f else 1f
    androidx.compose.runtime.CompositionLocalProvider(
        LocalOverlayScale provides scale,
        LocalOverlayRowScale provides scale
    ) {
        OverlayModeContent(viewModel, onClose, onFindInNuvio, autoClose = !simpleControls)
    }
}

/** Text and icon size scale for overlay mode, from Guide Size; 1 = Standard. */
internal val LocalOverlayScale = androidx.compose.runtime.compositionLocalOf { 1f }
/** Row height scale for overlay mode, from Guide Size; 1 = Standard. */
internal val LocalOverlayRowScale = androidx.compose.runtime.compositionLocalOf { 1f }

@Composable
@androidx.compose.runtime.ReadOnlyComposable
internal fun osp(v: Float): androidx.compose.ui.unit.TextUnit = (v * LocalOverlayScale.current).sp

@Composable
@androidx.compose.runtime.ReadOnlyComposable
internal fun orow(v: Float): androidx.compose.ui.unit.Dp = (v * LocalOverlayRowScale.current).dp

@Composable
@androidx.compose.runtime.ReadOnlyComposable
internal fun odp(v: Float): androidx.compose.ui.unit.Dp = (v * LocalOverlayScale.current.coerceAtLeast(1f)).dp

@Composable
private fun OverlayModeContent(
    viewModel: LiveTvViewModel,
    onClose: () -> Unit,
    onFindInNuvio: (EpgProgram, LiveChannel) -> Unit,
    autoClose: Boolean
) {
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    val programs by viewModel.programs.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val playback by viewModel.playbackState.collectAsStateWithLifecycle()
    val user by viewModel.userState.collectAsStateWithLifecycle()
    val now by viewModel.now.collectAsStateWithLifecycle()
    val playlistNames by viewModel.playlistNames.collectAsStateWithLifecycle()
    val collapsed by viewModel.collapsedPlaylists.collectAsStateWithLifecycle()
    val use24h = settings.use24HourClock

    val playingRow = remember(playback.channelKey, ui, viewModel.activeProfileId.value) {
        viewModel.backupReturn(playback.channelKey, ui)?.takeIf { it.group == ui.selectedGroupId }?.row
    }
        ?: ui.rowKey(playback.channelKey)
    val channels = ui.channels
    val groups = remember(ui.groups) { ui.groups.filter { it.id != ChannelGroup.SEARCH } }

    var level by remember { mutableStateOf(OverlayLevel.CHANNELS) }
    // Widths of the whole overlay and of its panels, for sizing the show card beside them.
    var overlayWidthPx by remember { mutableStateOf(0) }
    var panelsWidthPx by remember { mutableStateOf(0) }
    var chIndex by remember { mutableIntStateOf(channels.indexOfFirst { it.key == playingRow }.coerceAtLeast(0)) }
    var groupIndex by remember { mutableIntStateOf(groups.indexOfFirst { it.id == ui.selectedGroupId }.coerceAtLeast(0)) }
    // Group by Playlist (more than one playlist): playlist headings in the group list, which
    // OK folds and unfolds like in the guide. [headingAt] is the heading highlighted, if any.
    val headed = settings.groupPlaylistHeadings && groups.mapNotNull { it.sourceId }.distinct().size > 1
    val groupRows = remember(groups, headed, collapsed) { overlayGroupRows(groups, headed, collapsed) }
    var headingAt by remember { mutableStateOf<String?>(null) }
    var scheduleChannel by remember { mutableStateOf<LiveChannel?>(null) }
    var rowIndex by remember { mutableIntStateOf(0) }
    var dateIndex by remember { mutableIntStateOf(0) }
    var activity by remember { mutableIntStateOf(0) }
    var futurePrompt by remember { mutableStateOf<Pair<LiveChannel, EpgProgram>?>(null) }
    // Holding OK on a channel or a show: Record / Record series, as in the guide.
    var recordMenu by remember { mutableStateOf<Pair<LiveChannel, EpgProgram>?>(null) }
    // "Program info" from that menu: the show's whole description; Back goes back to the menu.
    var infoMenu by remember { mutableStateOf<Pair<LiveChannel, EpgProgram>?>(null) }
    // Back from Program info: the menu opens again with Program info highlighted.
    var menuOnInfo by remember { mutableStateOf(false) }
    val recordingsList by viewModel.recordings.collectAsStateWithLifecycle()
    val schedulesList by viewModel.schedules.collectAsStateWithLifecycle()
    val seriesList by viewModel.seriesRules.collectAsStateWithLifecycle()
    val okScope = rememberCoroutineScope()
    var okPending by remember { mutableStateOf(false) }
    var okHoldJob by remember { mutableStateOf<Job?>(null) }
    val focus = remember { FocusRequester() }

    // Opening: the cursor on the playing channel. Picking another group: its first channel
    // (it used to stay at the same position as in the last group, somewhere in the middle).
    var shownGroup by remember { mutableStateOf<String?>(null) }
    // Set while opening switches to the playing channel's group: the cursor goes on that channel.
    var landOnPlaying by remember { mutableStateOf(false) }
    var previousRows by remember { mutableStateOf(emptyList<LiveChannel>()) }
    var previouslyGrouped by remember { mutableStateOf(false) }
    LaunchedEffect(ui.selectedGroupId, channels.size, ui.stations) {
        val keep = if (previouslyGrouped || ui.stations != null) previousRows.getOrNull(chIndex)?.key else null
        previousRows = channels
        previouslyGrouped = ui.stations != null
        val changed = shownGroup != null && shownGroup != ui.selectedGroupId
        shownGroup = ui.selectedGroupId
        val playing = channels.indexOfFirst { it.key == playingRow }
        val keptRow = keep?.let { key -> channels.indexOfFirst { it.key == ui.rowKey(key) } } ?: -1
        chIndex = when {
            changed && landOnPlaying && playing >= 0 -> { landOnPlaying = false; playing }
            changed -> 0
            keptRow >= 0 -> keptRow
            playing >= 0 -> playing
            else -> chIndex.coerceIn(0, (channels.size - 1).coerceAtLeast(0))
        }
    }
    // Opening: always on the group the playing channel was watched in, as the guide does when it
    // goes back to what's playing (it used to open on whatever group was browsed last time).
    LaunchedEffect(Unit) {
        val playing = viewModel.channelByKey(playback.channelKey) ?: return@LaunchedEffect
        val group = runCatching { viewModel.groupToShow(playing) }.getOrNull() ?: return@LaunchedEffect
        if (group != viewModel.uiState.value.selectedGroupId) {
            landOnPlaying = true
            viewModel.selectGroup(group)
        }
    }
    LaunchedEffect(Unit) { delay(60); runCatching { focus.requestFocus() } }
    var stationPicker by remember { mutableStateOf<LiveChannel?>(null) }
    // The details card's Backups button: that channel's copies (null: the station's own streams).
    var pickerFeeds by remember { mutableStateOf<List<LiveChannel>?>(null) }
    val modern = ModernLook.on
    // Modern: which button on the details card the remote is on, and whether the schedule was
    // opened from those buttons (Left / Back go back to them).
    var actionIndex by remember { mutableIntStateOf(0) }
    var scheduleFromActions by remember { mutableStateOf(false) }
    // Closes itself after a while without a key press.
    if (autoClose && stationPicker == null && !com.nuvio.tv.mobile.MobileMode.phoneDevice) LaunchedEffect(activity) {
        delay(15_000)
        if (futurePrompt == null && recordMenu == null && infoMenu == null) onClose()
    }

    ChannelGuideWindow(viewModel, channels, chIndex, now, settings.epgOffsetMinutes)
    val focusedChannel = channels.getOrNull(chIndex)
    if (level == OverlayLevel.CHANNELS && recordMenu == null && futurePrompt == null && stationPicker == null) {
        focusedChannel?.let { stationChecks(viewModel, it.key, ui.alternatives(it.key)) }
    }
    // The schedule preview and show details follow the highlight once it settles, not on
    // every step while scrolling (that redrew both panels many times a second).
    var settledChannel by remember { mutableStateOf(focusedChannel) }
    LaunchedEffect(focusedChannel?.key) {
        if (settledChannel != null) delay(200)
        settledChannel = focusedChannel
    }

    // ---- schedule of one channel, grouped by day
    val dayLabels = rememberGuideDayLabels()
    val schedule: List<ScheduleRow> = remember(scheduleChannel, programs, dayLabels) {
        val ch = scheduleChannel ?: return@remember emptyList()
        val out = ArrayList<ScheduleRow>()
        var lastDay = Long.MIN_VALUE
        // Real listings only: the guide's empty catch-up hours filled the top of this list with
        // days of "No Program Guide Available" on channels with no past listings.
        programs[ch.key].orEmpty().forEach { p ->
            val day = startOfDay(p.startMs)
            if (day != lastDay) {
                out += ScheduleRow.Day(day)
                lastDay = day
            }
            out += ScheduleRow.Show(p, day)
        }
        out
    }
    val days: List<Long> = remember(schedule) { schedule.filterIsInstance<ScheduleRow.Day>().map { it.dayStart } }

    fun openSchedule(ch: LiveChannel) {
        scheduleChannel = ch
        level = OverlayLevel.SCHEDULE
    }
    // Land on what's on now when a schedule opens.
    // The full schedule (all days) for the channel being browsed, from the guide database.
    val guideGeneration by viewModel.guideGeneration.collectAsStateWithLifecycle()
    LaunchedEffect(level, scheduleChannel?.key, settledChannel?.key, focusedChannel?.key.takeIf { level == OverlayLevel.ACTIONS }, settings.overlayShowDetails, settings.epgOffsetMinutes, guideGeneration) {
        when (level) {
            OverlayLevel.CHANNELS, OverlayLevel.ACTIONS -> if (settings.overlayShowDetails || level == OverlayLevel.ACTIONS) {
                (if (level == OverlayLevel.ACTIONS) focusedChannel else settledChannel)?.let { viewModel.ensureSchedulePreview(it.key) }
            } else viewModel.releaseScheduleViewport()
            OverlayLevel.SCHEDULE, OverlayLevel.DATES -> scheduleChannel?.let { viewModel.ensureChannelSchedule(it.key) }
            else -> viewModel.releaseScheduleViewport()
        }
    }
    androidx.compose.runtime.DisposableEffect(viewModel) { onDispose { viewModel.releaseScheduleViewport() } }
    LaunchedEffect(scheduleChannel, schedule.size) {
        if (schedule.isEmpty()) return@LaunchedEffect
        val live = schedule.indexOfFirst { it is ScheduleRow.Show && now >= it.program.startMs && now < it.program.stopMs }
        val next = schedule.indexOfFirst { it is ScheduleRow.Show && it.program.startMs >= now }
        rowIndex = when {
            live >= 0 -> live
            next >= 0 -> next
            else -> schedule.indexOfLast { it is ScheduleRow.Show }.coerceAtLeast(0)
        }
    }
    val focusedShow = (schedule.getOrNull(rowIndex) as? ScheduleRow.Show)
    LaunchedEffect(level, focusedShow?.dayStart) {
        if (level != OverlayLevel.DATES) focusedShow?.let { s -> dateIndex = days.indexOf(s.dayStart).coerceAtLeast(0) }
    }

    fun moveShow(delta: Int) {
        if (schedule.isEmpty()) return
        var i = rowIndex
        repeat(kotlin.math.abs(delta)) {
            var j = i + if (delta > 0) 1 else -1
            while (j in schedule.indices && schedule[j] !is ScheduleRow.Show) j += if (delta > 0) 1 else -1
            if (j in schedule.indices) i = j
        }
        rowIndex = i
    }

    fun jumpToDate(index: Int) {
        val day = days.getOrNull(index) ?: return
        dateIndex = index
        val first = schedule.indexOfFirst { it is ScheduleRow.Show && it.dayStart == day }
        if (first >= 0) rowIndex = first
    }

    fun activateShow(show: EpgProgram? = focusedShow?.program) {
        val ch = scheduleChannel ?: return
        val p = show ?: return
        when {
            now >= p.startMs && now < p.stopMs -> { viewModel.preview(ch); onClose() }
            p.stopMs <= now && CatchupUrlBuilder.isAvailable(ch, p, now) -> {
                if (viewModel.playCatchup(ch, p)) onClose()
            }
            p.startMs > now -> futurePrompt = ch to p
            else -> Unit // already over, and this channel has no catch-up
        }
    }

    // Scrolling the group list moves only the highlight; the channel list switches to that group
    // once the highlight rests (or straight away on Right / OK / Back). Switching on every step
    // rebuilt the channel list over every channel and started loading its listings and pictures
    // each time, so scrolling through the groups lagged and froze.
    var pendingGroupId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(pendingGroupId) {
        val id = pendingGroupId ?: return@LaunchedEffect
        delay(500)
        if (id != viewModel.uiState.value.selectedGroupId) viewModel.selectGroup(id)
        pendingGroupId = null
    }
    fun applyPendingGroup() {
        val id = pendingGroupId ?: return
        pendingGroupId = null
        if (id != viewModel.uiState.value.selectedGroupId) viewModel.selectGroup(id)
    }

    fun selectGroupAt(index: Int) {
        if (groups.isEmpty()) return
        groupIndex = index.coerceIn(0, groups.lastIndex)
        pendingGroupId = groups[groupIndex].id
    }

    /** Up / Down in the group list: onto the next group or playlist heading. */
    fun moveGroup(delta: Int) {
        if (groupRows.isEmpty()) return
        val at = headingAt
        val pos = if (at != null) groupRows.indexOfFirst { it.group < 0 && it.source == at }
        else groupRows.indexOfFirst { it.group == groupIndex }
        val next = groupRows[(pos.coerceAtLeast(0) + delta).coerceIn(0, groupRows.lastIndex)]
        if (next.group < 0) headingAt = next.source
        else { headingAt = null; selectGroupAt(next.group) }
    }

    fun pickChannel(ch: LiveChannel) {
        // "Keep list open": switch and stay on the list; OK on the playing one closes it.
        if (settings.overlayKeepOpen && ch.key != playingRow) viewModel.previewGuideChannel(ch)
        else {
            if (ch.key != playingRow) viewModel.previewGuideChannel(ch)
            onClose()
        }
    }
    /** The show the record menu is for: the highlighted show, or what's on now on the highlighted channel. */
    fun openRecordMenu() {
        val target: Pair<LiveChannel, EpgProgram> = when (level) {
            OverlayLevel.SCHEDULE -> scheduleChannel?.let { c -> focusedShow?.program?.let { c to it } }
            OverlayLevel.CHANNELS, OverlayLevel.ACTIONS -> focusedChannel?.let { c ->
                programs[c.key]?.firstOrNull { now >= it.startMs && now < it.stopMs }?.let { c to it }
            }
            else -> null
        } ?: run {
            // No show on now to record, but the station has several copies: straight to its streams.
            val ch = if (level == OverlayLevel.CHANNELS || level == OverlayLevel.ACTIONS) focusedChannel else null
            if (ch != null && ui.alternatives(ch.key).size > 1) stationPicker = ch
            return
        }
        recordMenu = target
    }
    /** OK is acted on when released, so holding it can open the record menu instead. */
    fun armOk() {
        okPending = true
        okHoldJob?.cancel()
        okHoldJob = okScope.launch {
            delay(LONG_PRESS_MS)
            if (okPending) { okPending = false; openRecordMenu() }
        }
    }

    // ---- Modern: the details card's buttons, for the highlighted channel and what's on it now.
    val actionChannel = if (level == OverlayLevel.ACTIONS) focusedChannel else settledChannel
    val actionNow = actionChannel?.let { c -> programs[c.key]?.firstOrNull { now >= it.startMs && now < it.stopMs } }
    val actionFeeds = remember(modern, actionChannel?.key, ui.stations) {
        val c = actionChannel
        if (!modern || c == null) emptyList()
        else ui.alternatives(c.key).takeIf { it.size > 1 } ?: runCatching { viewModel.backupsFor(c) }.getOrDefault(emptyList())
    }
    val canRestart = remember(modern, actionChannel?.key, actionNow?.startMs) { modern && actionChannel != null && runCatching { viewModel.canWatchFromStart(actionChannel) }.getOrDefault(false) }
    val labelWatch = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.mui_watch_now)
    val labelRecord = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.mpb_record)
    val labelStart = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.mui_from_the_start)
    val labelBackups = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.mpb_backups)
    val labelFind = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.mpb_find_in_nuvio)
    val actions: List<Pair<String, () -> Unit>> = if (!modern || actionChannel == null) emptyList() else buildList<Pair<String, () -> Unit>> {
        val c = actionChannel
        val onNow = actionNow
        add(labelWatch to { pickChannel(c) })
        if (onNow != null) add(labelRecord to { recordMenu = c to onNow })
        if (canRestart) add(labelStart to { if (viewModel.watchFromStart(c)) onClose() })
        if (actionFeeds.size > 1) add(labelBackups to { pickerFeeds = actionFeeds; stationPicker = c })
        if (onNow != null && !com.nuvio.tv.livetv.data.LiveTvRepository.isPlaceholderTitle(onNow.title)) add(labelFind to { onFindInNuvio(onNow, c) })
    }
    if (actionIndex > actions.lastIndex) actionIndex = actions.lastIndex.coerceAtLeast(0)
    // Phone: the same choices by a tap or a long press on a row.
    val touch = OverlayTouch(
        onTap = { part, i ->
            when (part) {
                Part.GROUP -> groupRows.getOrNull(i)?.let { row ->
                    if (row.group < 0) viewModel.togglePlaylistCollapsed(row.source.orEmpty())
                    else { selectGroupAt(row.group); applyPendingGroup(); headingAt = null; level = OverlayLevel.CHANNELS }
                }
                Part.CHANNEL -> channels.getOrNull(i)?.let { applyPendingGroup(); level = OverlayLevel.CHANNELS; chIndex = i; pickChannel(it) }
                Part.SHOW -> { rowIndex = i; level = OverlayLevel.SCHEDULE; activateShow((schedule.getOrNull(i) as? ScheduleRow.Show)?.program) }
                Part.DATE -> { jumpToDate(i); level = OverlayLevel.SCHEDULE }
                Part.BUTTON -> actions.getOrNull(i)?.second?.invoke()
                Part.OPEN_GROUPS -> { groupIndex = groups.indexOfFirst { it.id == ui.selectedGroupId }.coerceAtLeast(0); headingAt = null; level = OverlayLevel.GROUPS }
                Part.OPEN_SCHEDULE -> actionChannel?.let { scheduleFromActions = false; openSchedule(it) }
            }
        },
        onHold = { part, i ->
            if (part == Part.CHANNEL) channels.getOrNull(i)?.let { c ->
                chIndex = i
                val p = programs[c.key]?.firstOrNull { now >= it.startMs && now < it.stopMs }
                if (p != null) recordMenu = c to p else if (ui.alternatives(c.key).size > 1) stationPicker = c
            } else (schedule.getOrNull(i) as? ScheduleRow.Show)?.let { s -> rowIndex = i; scheduleChannel?.let { recordMenu = it to s.program } }
        },
    )

    com.nuvio.tv.mobile.MobileOverlayTouch(touch, inside = level != OverlayLevel.CHANNELS, onChannels = { level = OverlayLevel.CHANNELS }) { Box(
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(focus)
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) {
                    val isOk = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                    if (isOk && e.type == KeyEventType.KeyUp) {
                        okHoldJob?.cancel()
                        if (okPending) {
                            okPending = false
                            activity++
                            when (level) {
                                OverlayLevel.CHANNELS -> focusedChannel?.let { pickChannel(it) }
                                OverlayLevel.SCHEDULE -> activateShow()
                                OverlayLevel.ACTIONS -> actions.getOrNull(actionIndex)?.second?.invoke()
                                else -> Unit
                            }
                        }
                    }
                    return@onPreviewKeyEvent isOk || e.key == Key.Back
                }
                activity++
                val isOk = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                when (level) {
                    OverlayLevel.CHANNELS -> when {
                        e.key == Key.DirectionUp -> chIndex = (chIndex - 1).let { if (it < 0) channels.lastIndex else it }.coerceAtLeast(0)
                        e.key == Key.DirectionDown -> chIndex = (chIndex + 1).let { if (it > channels.lastIndex) 0 else it }
                        e.key == Key.PageUp || e.key == Key.ChannelUp -> chIndex = (chIndex - 8).coerceAtLeast(0)
                        e.key == Key.PageDown || e.key == Key.ChannelDown -> chIndex = (chIndex + 8).coerceAtMost((channels.size - 1).coerceAtLeast(0))
                        e.key == Key.DirectionLeft -> {
                            groupIndex = groups.indexOfFirst { it.id == ui.selectedGroupId }.coerceAtLeast(0)
                            headingAt = null
                            // The group showing is in a folded playlist: unfold it, so it can be seen.
                            groups.getOrNull(groupIndex)?.sourceId?.let { src ->
                                if (headed && src in collapsed) viewModel.togglePlaylistCollapsed(src)
                            }
                            level = OverlayLevel.GROUPS
                        }
                        // Modern: Right goes to the details card's buttons (Down from there: the schedule).
                        e.key == Key.DirectionRight -> if (modern && focusedChannel != null) { actionIndex = 0; level = OverlayLevel.ACTIONS }
                            else focusedChannel?.let { scheduleFromActions = false; openSchedule(it) }
                        isOk -> if (e.nativeKeyEvent.repeatCount == 0) armOk()
                        e.key == Key.Back -> onClose()
                    }
                    OverlayLevel.ACTIONS -> when {
                        e.key == Key.DirectionLeft -> if (actionIndex > 0) actionIndex-- else level = OverlayLevel.CHANNELS
                        e.key == Key.DirectionRight -> if (actionIndex < actions.lastIndex) actionIndex++
                        e.key == Key.DirectionDown -> focusedChannel?.let { scheduleFromActions = true; openSchedule(it) }
                        e.key == Key.DirectionUp || e.key == Key.Back -> level = OverlayLevel.CHANNELS
                        isOk -> if (e.nativeKeyEvent.repeatCount == 0) armOk()
                    }
                    OverlayLevel.GROUPS -> when {
                        e.key == Key.DirectionUp -> moveGroup(-1)
                        e.key == Key.DirectionDown -> moveGroup(1)
                        // OK on a playlist heading: fold or unfold it (the highlight stays on it).
                        isOk && headingAt != null -> headingAt?.let { viewModel.togglePlaylistCollapsed(it) }
                        e.key == Key.DirectionRight || isOk || e.key == Key.Back -> { applyPendingGroup(); headingAt = null; level = OverlayLevel.CHANNELS }
                        // Left: straight back to the top of the group list.
                        e.key == Key.DirectionLeft -> if (e.nativeKeyEvent.repeatCount == 0) moveGroup(-groupRows.size)
                    }
                    OverlayLevel.SCHEDULE -> when {
                        e.key == Key.DirectionUp -> moveShow(-1)
                        e.key == Key.DirectionDown -> moveShow(1)
                        e.key == Key.PageUp || e.key == Key.ChannelUp -> moveShow(-8)
                        e.key == Key.PageDown || e.key == Key.ChannelDown -> moveShow(8)
                        e.key == Key.DirectionRight -> if (days.isNotEmpty()) level = OverlayLevel.DATES
                        e.key == Key.DirectionLeft || e.key == Key.Back -> level = if (modern && scheduleFromActions) OverlayLevel.ACTIONS else OverlayLevel.CHANNELS
                        isOk -> if (e.nativeKeyEvent.repeatCount == 0) armOk()
                    }
                    OverlayLevel.DATES -> when {
                        e.key == Key.DirectionUp -> jumpToDate((dateIndex - 1).coerceAtLeast(0))
                        e.key == Key.DirectionDown -> jumpToDate((dateIndex + 1).coerceAtMost(days.lastIndex))
                        e.key == Key.DirectionLeft || isOk || e.key == Key.Back -> level = OverlayLevel.SCHEDULE
                        e.key == Key.DirectionRight -> Unit
                    }
                }
                true
            }
            .mobileTapBeside(onClose) // Beside the lists: back to the video
            .onSizeChanged { overlayWidthPx = it.width }
            .spokenCursor(when (level) {
                OverlayLevel.GROUPS -> listOf(headingAt?.let { playlistNames[it] } ?: groups.getOrNull(groupIndex)?.title)
                OverlayLevel.CHANNELS -> channels.getOrNull(chIndex)?.let { ch ->
                    listOf(ch.name, programs[ch.key]?.firstOrNull { now >= it.startMs && now < it.stopMs }?.let { titleMarks(it.title).title })
                }.orEmpty()
                OverlayLevel.SCHEDULE -> focusedShow?.program?.let { listOf(titleMarks(it.title).title, dayLabels.label(it.startMs, now), formatRange(it.startMs, it.stopMs, use24h)) }.orEmpty()
                OverlayLevel.DATES -> listOf(days.getOrNull(dateIndex)?.let { dayLabels.label(it, now, fullWeekday = true) })
                else -> emptyList()
            })
            .focusable()
    ) {
        if (modern) com.nuvio.tv.livetv.mui.MuiTheme {
            // The video stays in view: a soft dark edge on the left, where the cards are.
            Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.horizontalGradient(
                0f to Color.Black.copy(alpha = 0.72f), 0.45f to Color.Black.copy(alpha = 0.40f), 0.8f to Color.Transparent)))
            val group = ui.groups.firstOrNull { it.id == ui.selectedGroupId }
            val groupTitle = group?.title ?: androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_settings_channels)
            val playlistTitle = group?.sourceId?.let { playlistNames[it] }
            val recordingKeys = remember(recordingsList) { recordingsList.filter { it.isRecording }.mapTo(HashSet()) { it.channelKey } }
            // Drawn at the new look's design scale (board 7: the channel card about 37% of the screen's width, the
            // board's text sizes); Interface size and the overlay text size still scale it from there.
            com.nuvio.tv.livetv.mui.MuiScale(force = true) {
            Row(Modifier.fillMaxHeight()) {
                when (level) {
                    OverlayLevel.GROUPS -> {
                        GroupsPanel(groups, groupRows, groupIndex, headingAt, settings.showGroupCounts, playlistNames, collapsed)
                        ModernChannelsPanel(playlistTitle, groupTitle, channels, chIndex, focused = false, playingRow, programs, now,
                            user.favorites, recordingKeys, settings.showChannelNumbers, settings.showChannelLogos, use24h)
                    }
                    OverlayLevel.CHANNELS, OverlayLevel.ACTIONS -> {
                        ModernChannelsPanel(playlistTitle, groupTitle, channels, chIndex, focused = level == OverlayLevel.CHANNELS, playingRow, programs, now,
                            user.favorites, recordingKeys, settings.showChannelNumbers, settings.showChannelLogos, use24h)
                        if (level == OverlayLevel.ACTIONS || settings.overlayShowDetails) actionChannel?.let { ch ->
                            val listed = programs[ch.key].orEmpty()
                            ModernDetailsCard(
                                viewModel, ch, actionNow, now, use24h, dayLabels, settings.showEpisodeNumbers, settings.showPosters,
                                buttons = actions.map { it.first },
                                focusedButton = if (level == OverlayLevel.ACTIONS) actionIndex else -1,
                                upcoming = remember(listed, actionNow?.stopMs, now / 60_000L) { listed.filter { it.startMs >= (actionNow?.stopMs ?: now) }.take(2) },
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                    }
                    OverlayLevel.SCHEDULE, OverlayLevel.DATES -> scheduleChannel?.let { ch ->
                        SchedulePanel(ch, schedule, rowIndex, focused = level == OverlayLevel.SCHEDULE, playingRow, now, use24h, dayLabels)
                        DatesPanel(days, dateIndex, focused = level == OverlayLevel.DATES, today = startOfDay(now), dayLabels = dayLabels)
                        focusedShow?.program?.let { p ->
                            ModernDetailsCard(
                                viewModel, ch, p, now, use24h, dayLabels, settings.showEpisodeNumbers, settings.showPosters,
                                buttons = emptyList(), focusedButton = -1, upcoming = emptyList(),
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                    }
                }
            }
            }
        } else {
            Row(modifier = Modifier.fillMaxHeight().onSizeChanged { panelsWidthPx = it.width }) {
                when (level) {
                    OverlayLevel.GROUPS -> {
                        GroupsPanel(groups, groupRows, groupIndex, headingAt, settings.showGroupCounts, playlistNames, collapsed)
                        ChannelsPanel(ui.groups.firstOrNull { it.id == ui.selectedGroupId }?.title ?: androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_settings_channels),
                            channels, chIndex, focused = false, playingRow, programs, now, user.favorites, settings.showChannelNumbers, settings.showChannelLogos)
                    }
                    OverlayLevel.CHANNELS, OverlayLevel.ACTIONS -> {
                        ChannelsPanel(ui.groups.firstOrNull { it.id == ui.selectedGroupId }?.title ?: androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_settings_channels),
                            channels, chIndex, focused = true, playingRow, programs, now, user.favorites, settings.showChannelNumbers, settings.showChannelLogos)
                        if (settings.overlayShowDetails) settledChannel?.let { SchedulePreview(it, programs[it.key].orEmpty(), now, use24h) }
                    }
                    OverlayLevel.SCHEDULE, OverlayLevel.DATES -> scheduleChannel?.let { ch ->
                        SchedulePanel(ch, schedule, rowIndex, focused = level == OverlayLevel.SCHEDULE, playingRow, now, use24h, dayLabels)
                        DatesPanel(days, dateIndex, focused = level == OverlayLevel.DATES, today = startOfDay(now), dayLabels = dayLabels)
                    }
                }
            }

            // Details of the highlighted show, top right, in the space the panels leave (it used to be
            // a fixed width and covered the schedule on narrower screens or with a bigger guide size).
            val density = androidx.compose.ui.platform.LocalDensity.current
            val cardWidth = with(density) { (overlayWidthPx - panelsWidthPx).coerceAtLeast(0).toDp() } - 24.dp - 16.dp
            val cardFits = overlayWidthPx > 0 && cardWidth >= 200.dp
            val cardW = if (cardWidth > 360.dp) 360.dp else cardWidth
            val card: EpgProgram? = when (level) {
                // "Show schedule and details" off: on the channel list only Right brings the details up.
                OverlayLevel.CHANNELS, OverlayLevel.ACTIONS -> if (!settings.overlayShowDetails) null
                    else settledChannel?.let { ch -> programs[ch.key]?.firstOrNull { now >= it.startMs && now < it.stopMs } }
                OverlayLevel.SCHEDULE, OverlayLevel.DATES -> focusedShow?.program
                OverlayLevel.GROUPS -> null
            }
            val cardChannelKey = if (level == OverlayLevel.CHANNELS) settledChannel?.key else scheduleChannel?.key
            // 24/7 channels with no listing: what the channel plays, as the card.
            val about = if (level == OverlayLevel.CHANNELS && settings.overlayShowDetails) rememberChannelAbout(settledChannel, card) else null
            if (cardFits && card == null && about != null && !about.description.isNullOrBlank()) {
                Column(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 24.dp, end = 24.dp)
                        .width(cardW)
                        .clip(RoundedCornerShape(12.dp))
                        .background(LiveLook.Shade.copy(alpha = 0.55f))
                        .padding(16.dp)
                ) {
                    LiveText(about.name, size = osp(20f), weight = FontWeight.Bold, marquee = true, modifier = Modifier.fillMaxWidth())
                    aboutLine(about).takeIf { it.isNotBlank() }?.let {
                        Spacer(Modifier.height(6.dp))
                        LiveText(it, size = osp(13f), color = LiveLook.OnImage.copy(alpha = 0.75f))
                    }
                    Spacer(Modifier.height(8.dp))
                    ScrollingDescription(about.description.orEmpty(), size = osp(13f), color = Color.White.copy(alpha = 0.85f), maxLines = 6)
                }
            }
            rememberShowDetails(cardChannelKey, card)?.takeIf { cardFits }?.let { p ->
                Column(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 24.dp, end = 24.dp)
                        .width(cardW)
                        .clip(RoundedCornerShape(12.dp))
                        .background(LiveLook.Shade.copy(alpha = 0.55f))
                        .padding(16.dp)
                ) {
                    LiveText(titleMarks(p.title).title, size = osp(20f), weight = FontWeight.Bold, marquee = true, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    val live = now >= p.startMs && now < p.stopMs
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val range = (if (startOfDay(p.startMs) != startOfDay(now)) "${dayLabels.label(p.startMs, now, fullWeekday = true)}, " else "") +
                            formatRange(p.startMs, p.stopMs, use24h)
                        LiveText(range, color = NuvioTheme.colors.TextSecondary, size = osp(14f))
                        if (live) {
                            Spacer(Modifier.width(10.dp))
                            ProgressBar(p.progress(now), Modifier.width(60.dp))
                            Spacer(Modifier.width(10.dp))
                            LiveText(minutesLeftLabel(androidx.compose.ui.platform.LocalContext.current, p.stopMs, now), color = NuvioTheme.colors.TextSecondary, size = osp(14f))
                        }
                    }
                    p.description?.let {
                        Spacer(Modifier.height(8.dp))
                        ScrollingDescription(it, color = NuvioTheme.colors.TextSecondary, size = osp(14f), maxLines = 4)
                    }
                }
            }
        }
    } }

    stationPicker?.let { station ->
        GroupedGuideChannelPicker(
            viewModel, station, pickerFeeds ?: ui.alternatives(station.key), programs, playback.channelKey, now, use24h,
            onDismiss = { stationPicker = null; pickerFeeds = null; activity++ },
            onPick = { feed ->
                stationPicker = null
                pickerFeeds = null
                val wasPlaying = feed.key == playback.channelKey && playback.catchupTitle == null
                if (!wasPlaying) viewModel.previewBackup(feed, station)
                if (wasPlaying || !settings.overlayKeepOpen || level == OverlayLevel.SCHEDULE) onClose() else activity++
            },
        )
    }
    futurePrompt?.let { (ch, p) ->
        val first = remember { FocusRequester() }
        val bell = com.nuvio.tv.livetv.calendar.rememberLiveBell(p, ch)
        com.nuvio.tv.ui.components.NuvioMenuDialog(titleMarks(p.title).title, onDismiss = { futurePrompt = null; activity++ }, details = {
            LiveText(
                "${dayLabels.label(p.startMs, now, fullWeekday = true)}, ${formatRange(p.startMs, p.stopMs, use24h)} · ${ch.name}",
                color = NuvioTheme.colors.TextSecondary, size = osp(13f)
            )
        }) {
            MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_find_stream), Modifier.focusRequester(first)) {
                futurePrompt = null
                onFindInNuvio(p, ch)
            }
            MenuItem(
                androidx.compose.ui.res.stringResource(
                    if (user.reminders.any { it.channelKey == ch.key && it.startMs == p.startMs }) com.nuvio.tv.R.string.iptv_guide_cancel_reminder
                    else com.nuvio.tv.R.string.iptv_guide_remind_me
                )
            ) {
                viewModel.toggleReminder(ch, p)
                futurePrompt = null
                activity++
            }
            if (bell != null) MenuItem(bell.label) {
                bell.toggle()
                futurePrompt = null
                activity++
            }
            MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_watch_this_channel_now)) {
                futurePrompt = null
                viewModel.preview(ch)
                onClose()
            }
            MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.action_close)) { futurePrompt = null; activity++ }
        }
        LaunchedEffect(Unit) { delay(60); runCatching { first.requestFocus() } }
    }
    LaunchedEffect(futurePrompt) {
        if (futurePrompt == null) { delay(60); runCatching { focus.requestFocus() } }
    }
    recordMenu?.let { (ch, p) ->
        val first = remember { FocusRequester() }
        val infoItem = remember { FocusRequester() }
        val onNow = now >= p.startMs && now < p.stopMs
        val recordingNow = recordingsList.any { it.channelKey == ch.key && it.isRecording }
        val recordLabel = when {
            onNow && recordingNow -> com.nuvio.tv.R.string.livetv_backups_stop_recording
            schedulesList.any { it.channel.key == ch.key && it.startMs == p.startMs } -> com.nuvio.tv.R.string.livetv_backups_cancel_recording
            p.stopMs <= now -> if (CatchupUrlBuilder.isAvailable(ch, p, now)) com.nuvio.tv.R.string.iptv_guide_save_to_recordings else null
            else -> com.nuvio.tv.R.string.livetv_backups_record
        }
        val seriesLabel = if (p.stopMs <= now) null else {
            val n = com.nuvio.tv.livetv.data.LiveTvRepository.normalize(titleMarks(p.title).title)
            if (seriesList.any { !it.matchKeyword && it.channel.key == ch.key && it.norm == n }) com.nuvio.tv.R.string.livetv_backups_stop_recording_series
            else com.nuvio.tv.R.string.livetv_backups_record_series
        }
        com.nuvio.tv.ui.components.NuvioMenuDialog(titleMarks(p.title).title, onDismiss = { recordMenu = null; activity++ }, details = {
            LiveText(
                "${dayLabels.label(p.startMs, now, fullWeekday = true)}, ${formatRange(p.startMs, p.stopMs, use24h)} · ${ch.name}",
                color = NuvioTheme.colors.TextSecondary, size = osp(13f)
            )
        }) {
            if (recordLabel != null) MenuItem(androidx.compose.ui.res.stringResource(recordLabel), Modifier.focusRequester(first)) {
                if (onNow && recordingNow) viewModel.toggleRecording(ch) else viewModel.toggleScheduled(ch, p)
                recordMenu = null
                activity++
            }
            if (seriesLabel != null) MenuItem(androidx.compose.ui.res.stringResource(seriesLabel), if (recordLabel == null) Modifier.focusRequester(first) else Modifier) {
                com.nuvio.tv.livetv.record.LiveTvNotice.show(viewModel.toggleSeries(ch, p))
                recordMenu = null
                activity++
            }
            if (seriesLabel == com.nuvio.tv.R.string.livetv_backups_record_series) MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_record_new_episodes)) {
                com.nuvio.tv.livetv.record.LiveTvNotice.show(viewModel.toggleSeries(ch, p, newOnly = true))
                recordMenu = null
                activity++
            }
            val streams = ui.alternatives(ch.key).size
            if (streams > 1 && onNow) MenuItem(
                androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_choose_stream) + " · " +
                    androidx.compose.ui.res.pluralStringResource(com.nuvio.tv.R.plurals.iptv_grouped_stream_count, streams, streams)
            ) {
                recordMenu = null
                stationPicker = ch
            }
            MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_program_info), Modifier.focusRequester(infoItem)) {
                recordMenu = null
                infoMenu = ch to p
                activity++
            }
            MenuItem(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.action_close), if (recordLabel == null && seriesLabel == null) Modifier.focusRequester(first) else Modifier) {
                recordMenu = null
                activity++
            }
        }
        LaunchedEffect(Unit) {
            delay(60)
            val onInfo = menuOnInfo
            menuOnInfo = false
            runCatching { (if (onInfo) infoItem else first).requestFocus() }
        }
    }
    LaunchedEffect(recordMenu) {
        if (recordMenu == null) {
            delay(60)
            if (recordMenu == null && infoMenu == null) runCatching { focus.requestFocus() }
        }
    }
    infoMenu?.let { (ch, listed) ->
        val p = rememberShowDetails(ch.key, listed) ?: listed
        val close = remember { FocusRequester() }
        val scroll = androidx.compose.foundation.rememberScrollState()
        val scope = rememberCoroutineScope()
        val lineSize = osp(16f)
        val stepPx = with(androidx.compose.ui.platform.LocalDensity.current) { (lineSize * 1.3f).toPx() } * 3
        // Back (or Close) goes back to the hold-OK menu, one step at a time.
        val back: () -> Unit = {
            infoMenu = null
            menuOnInfo = true
            recordMenu = ch to listed
            activity++
        }
        LiveDialog(onDismiss = back, width = 640.dp) {
            Column(
                Modifier.dpadScrollsText(scroll, scope, stepPx).onPreviewKeyEvent { e ->
                    // Reading counts as using the overlay: it doesn't close itself meanwhile.
                    if (e.type == KeyEventType.KeyDown) activity++
                    false
                }
            ) {
                LiveText(titleMarks(p.title).title, size = osp(22f), weight = FontWeight.Bold, maxLines = 2, modifier = Modifier.spokenHeading())
                Spacer(Modifier.height(6.dp))
                val meta = listOfNotNull(
                    "${dayLabels.label(p.startMs, now, fullWeekday = true)}, ${formatRange(p.startMs, p.stopMs, use24h)}",
                    ch.name,
                    p.episode?.takeIf { settings.showEpisodeNumbers && it.isNotBlank() },
                    p.category?.takeIf { it.isNotBlank() }
                ).joinToString("  ·  ")
                LiveText(meta, color = NuvioTheme.colors.TextSecondary, size = osp(14f), maxLines = 2)
                Spacer(Modifier.height(12.dp))
                ReadableDescription(
                    p.description?.takeIf { it.isNotBlank() } ?: androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_no_description),
                    scroll,
                    size = lineSize,
                    maxLines = 12
                )
                Spacer(Modifier.height(16.dp))
                LiveFocusRow(modifier = Modifier.focusRequester(close), onClick = back) { f ->
                    LiveText(stringResource(R.string.iptv_player_close), color = focusedTextColor(f))
                }
            }
        }
        LaunchedEffect(Unit) { delay(60); runCatching { close.requestFocus() } }
    }
}

// ==================================================================== panels

internal val PanelDark get() = ModernLook.PanelDark
private val PanelMid get() = ModernLook.PanelMid

/**
 * Keeps the highlighted row on screen the way a normal list does: the list moves one row at a
 * time once the highlight reaches the top or bottom row (with the next row peeking in), instead
 * of jumping so the highlight sat near the middle again. A big jump (wrapping round, a page at
 * a time, another group) lands it with a few rows above it.
 */
@Composable
internal fun keepVisible(state: LazyListState, index: Int, instant: Boolean = false) {
    // When the last move was a moment ago (holding the button, quick presses), the list moves
    // at once instead of sliding: a slide that's cut short by the next press never finished, so
    // the highlight could run off the bottom of the panel faster than the list followed.
    val lastMove = remember { longArrayOf(0L) }
    LaunchedEffect(index) {
        if (index < 0) return@LaunchedEffect
        val nowMs = android.os.SystemClock.uptimeMillis()
        val quick = instant || nowMs - lastMove[0] < 400
        lastMove[0] = nowMs
        val info = state.layoutInfo
        val visible = info.visibleItemsInfo
        if (visible.isEmpty()) {
            state.scrollToItem((index - 3).coerceAtLeast(0))
            return@LaunchedEffect
        }
        // Rows fully on screen.
        val full = visible.filter { it.offset >= info.viewportStartOffset && it.offset + it.size <= info.viewportEndOffset }
        val first = full.firstOrNull()?.index ?: visible.first().index
        val last = full.lastOrNull()?.index ?: visible.last().index
        val rows = (last - first + 1).coerceAtLeast(1)
        val lastItem = info.totalItemsCount - 1
        when {
            index in (first + 1) until last -> Unit
            index == first && first == 0 -> Unit
            index == last && last == lastItem -> Unit
            index > last + rows || index < first - rows -> state.scrollToItem((index - 3).coerceAtLeast(0))
            index >= last -> (index - rows + 2).coerceIn(0, maxOf(0, lastItem - rows + 1)).let {
                if (quick) state.scrollToItem(it) else state.animateScrollToItem(it)
            }
            else -> (index - 1).coerceAtLeast(0).let {
                if (quick) state.scrollToItem(it) else state.animateScrollToItem(it)
            }
        }
    }
}

@Composable
internal fun PanelHeader(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(orow(56f))
            .background(LiveLook.Tint.copy(alpha = 0.05f))
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.CenterStart
    ) { content() }
}

@Composable
private fun ChannelsPanel(
    title: String,
    channels: List<LiveChannel>,
    index: Int,
    focused: Boolean,
    playingKey: String?,
    programs: Map<String, List<EpgProgram>>,
    now: Long,
    favorites: List<String>,
    showNumbers: Boolean,
    showLogos: Boolean
) {
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (index - 3).coerceAtLeast(0))
    keepVisible(state, index)
    // Digits in this list's longest channel number: the number column is just that wide (as in the guide).
    val numberDigits = remember(channels) { channels.maxOfOrNull { it.number.toString().length } ?: 1 }
    var restingIndex by remember { mutableIntStateOf(-1) }
    LaunchedEffect(index) {
        restingIndex = -1
        delay(900)
        restingIndex = index
    }
    Column(modifier = Modifier.width(300.dp).fillMaxHeight().background(PanelDark)) {
        PanelHeader { LiveText(title, size = osp(17f), weight = FontWeight.SemiBold) }
        LazyColumn(state = state, modifier = Modifier.fillMaxSize()) {
            itemsIndexed(channels, key = { _, c -> c.key }) { i, ch ->
                val p = programs[ch.key]?.firstOrNull { now >= it.startMs && now < it.stopMs }
                val isFocused = i == index
                val colors = liveCellColors(focused = isFocused && focused, idle = if (isFocused) LiveLook.Tint.copy(alpha = 0.08f) else Color.Transparent)
                val accent = NuvioTheme.colors.Secondary
                val shape = RoundedCornerShape(8.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(orow(62f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                        .liveCellLook(colors, shape)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (showNumbers) {
                        // Right-aligned, so every number sits the same short gap from the logo.
                        LiveText(ch.number.toString(), modifier = Modifier.width(odp(8f * numberDigits + 2f)), align = androidx.compose.ui.text.style.TextAlign.End,
                            color = NuvioTheme.colors.TextSecondary, size = osp(13f))
                        Spacer(Modifier.width(8.dp))
                    }
                    if (showLogos) {
                        ChannelLogo(ch.logo, backup = ch.logoBackup, size = 32.dp)
                        Spacer(Modifier.width(8.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            LiveText(ch.name, color = colors.text, size = osp(15f), modifier = Modifier.weight(1f, fill = false), marquee = isFocused && i == restingIndex)
                            if (ch.catchup != null) {
                                Spacer(Modifier.width(4.dp))
                                Icon(androidx.compose.material.icons.Icons.Default.History, contentDescription = stringResource(R.string.iptv_bar_catchup), tint = NuvioTheme.colors.TextSecondary, modifier = Modifier.size(odp(13f)))
                            }
                            if (ch.key in favorites) LiveText("  ★", color = NuvioTheme.colors.Rating, size = osp(12f))
                        }
                        LiveText(
                            p?.title?.let { titleMarks(it).title } ?: androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_no_program_info),
                            color = when {
                                p == null -> NuvioTheme.colors.TextTertiary
                                else -> accent
                            },
                            size = osp(13f),
                            marquee = isFocused && i == restingIndex
                        )
                        if (p != null) {
                            Spacer(Modifier.height(3.dp))
                            ProgressBar(
                                p.progress(now),
                                Modifier.fillMaxWidth(),
                                color = null,
                                trackColor = null
                            )
                        }
                    }
                    if (ch.key == playingKey) {
                        Icon(Icons.Default.PlayArrow, contentDescription = stringResource(R.string.iptv_mx_a11y_playing), tint = accent, modifier = Modifier.size(odp(20f)))
                    }
                }
            }
        }
    }
}

/** A row of the overlay's group list: a group ([group] is its index) or a playlist heading ([group] -1). */
private class GroupRow(val source: String?, val group: Int)

/** The group list as the guide lays it out: groups of no playlist first, then each playlist's heading and (unless folded) its groups. */
private fun overlayGroupRows(groups: List<ChannelGroup>, headed: Boolean, collapsed: Set<String>): List<GroupRow> {
    if (!headed) return groups.indices.map { GroupRow(groups[it].sourceId, it) }
    val out = ArrayList<GroupRow>()
    // Favorite groups first, outside their playlist's heading (as in the guide).
    groups.forEachIndexed { i, g -> if (g.section == null) out += GroupRow(null, i) }
    groups.mapNotNull { it.section }.distinct().forEach { src ->
        out += GroupRow(src, -1)
        if (src !in collapsed) groups.forEachIndexed { i, g -> if (g.section == src) out += GroupRow(src, i) }
    }
    return out
}

@Composable
private fun GroupsPanel(
    groups: List<ChannelGroup>,
    rows: List<GroupRow>,
    index: Int,
    headingAt: String?,
    showCounts: Boolean,
    playlistNames: Map<String, String>,
    collapsed: Set<String>
) {
    val itemIndex = if (headingAt != null) rows.indexOfFirst { it.group < 0 && it.source == headingAt }
    else rows.indexOfFirst { it.group == index }
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (itemIndex - 3).coerceAtLeast(0))
    // The group list moves a row at a time with no sliding, like the channels do when held.
    keepVisible(state, itemIndex, instant = true)
    Column(modifier = Modifier.overlayPanel(250.dp, PanelDark).padding(top = 20.dp)) {
        LazyColumn(state = state, modifier = Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 12.dp)) {
            itemsIndexed(rows, key = { _, row -> if (row.group >= 0) groups[row.group].id else "header:${row.source}" }) { at, row ->
                val shape = RoundedCornerShape(8.dp)
                if (row.group < 0) {
                    val src = row.source.orEmpty()
                    val focused = headingAt == src
                    val isCollapsed = src in collapsed
                    val inSource = groups.filter { it.section == src }
                    val colors = liveCellColors(focused = focused, idle = Color.Transparent, idleText = NuvioTheme.colors.Secondary)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 2.dp)
                            .height(orow(34f))
                            .liveCellLook(colors, shape).overlayTap(Part.GROUP, at)
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LiveText(if (isCollapsed) "▸" else "▾", color = colors.text, size = osp(13f), modifier = Modifier.width(18.dp))
                        LiveText(
                            (playlistNames[src] ?: stringResource(R.string.iptv_gx_playlist)).uppercase(),
                            color = colors.text, size = osp(12f), weight = FontWeight.Bold,
                            modifier = Modifier.weight(1f), marquee = focused
                        )
                        LiveText(
                            // Folded, but its group is the one showing: a dot says so.
                            if (isCollapsed && inSource.any { groups.indexOf(it) == index }) "•" else "${inSource.size}",
                            color = if (focused) colors.text else NuvioTheme.colors.TextSecondary,
                            size = osp(11f)
                        )
                    }
                    return@itemsIndexed
                }
                val i = row.group
                val g = groups[i]
                val colors = liveCellColors(focused = headingAt == null && i == index, idle = Color.Transparent)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(orow(44f))
                        .padding(horizontal = 12.dp, vertical = 2.dp)
                        .liveCellLook(colors, shape).overlayTap(Part.GROUP, at)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LiveText(g.title, color = colors.text, size = osp(16f), modifier = Modifier.weight(1f), marquee = headingAt == null && i == index)
                    if (g.favorite) {
                        androidx.compose.material3.Icon(
                            androidx.compose.material.icons.Icons.Default.Star, contentDescription = null,
                            tint = if (headingAt == null && i == index) colors.text else NuvioTheme.colors.Secondary,
                            modifier = Modifier.size(14.dp)
                        )
                        if (showCounts) Spacer(Modifier.width(6.dp))
                    }
                    if (showCounts) LiveText(g.count.toString(), color = NuvioTheme.colors.TextSecondary, size = osp(12f))
                }
            }
        }
    }
}

/** The highlighted channel's shows around now (just to look at; Right opens the full schedule). */
@Composable
private fun SchedulePreview(channel: LiveChannel, list: List<EpgProgram>, now: Long, use24h: Boolean) {
    val liveIndex = list.indexOfFirst { now >= it.startMs && now < it.stopMs }
    val anchor = if (liveIndex >= 0) liveIndex else list.indexOfFirst { it.startMs >= now }.coerceAtLeast(0)
    val shown = list.drop((anchor - 5).coerceAtLeast(0)).take(14)
    Column(modifier = Modifier.width(320.dp).fillMaxHeight().background(PanelMid)) {
        PanelHeader {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ChannelLogo(channel.logo, backup = channel.logoBackup, size = 26.dp)
                Spacer(Modifier.width(10.dp))
                Column {
                    LiveText(channel.name, size = osp(15f), weight = FontWeight.SemiBold)
                    LiveText(channel.group, color = NuvioTheme.colors.TextSecondary, size = osp(12f))
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        if (shown.isEmpty()) {
            LiveText(stringResource(R.string.iptv_player_no_program_information), color = NuvioTheme.colors.TextSecondary, modifier = Modifier.padding(18.dp))
        }
        shown.forEach { p ->
            val live = now >= p.startMs && now < p.stopMs
            val color = when {
                live -> NuvioTheme.colors.Secondary
                // Past shows: a clearly darker grey, so they stand apart from what's coming up.
                p.stopMs <= now -> NuvioTheme.colors.TextTertiary
                else -> NuvioTheme.colors.TextPrimary
            }
            // The show on now is bold with a LIVE tag, so it stays easy to spot whatever the highlight color.
            val weight = if (live) FontWeight.Bold else FontWeight.Normal
            Row(modifier = Modifier.fillMaxWidth().height(orow(36f)).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                LiveText(formatClock(p.startMs, use24h), color = color, size = osp(14f), weight = weight, modifier = Modifier.widthIn(min = odp(if (use24h) 40f else 60f)))
                Spacer(Modifier.width(10.dp))
                LiveText(titleMarks(p.title).title, color = color, size = osp(14f), weight = weight, modifier = Modifier.weight(1f))
                if (live) {
                    Spacer(Modifier.width(6.dp))
                    LiveText(
                        stringResource(R.string.iptv_player_live),
                        modifier = Modifier
                            .border(1.dp, color.copy(alpha = 0.7f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                        color = color,
                        size = osp(10f),
                        weight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun SchedulePanel(
    channel: LiveChannel,
    rows: List<ScheduleRow>,
    index: Int,
    focused: Boolean,
    playingKey: String?,
    now: Long,
    use24h: Boolean,
    dayLabels: GuideDayLabels,
) {
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (index - 3).coerceAtLeast(0))
    keepVisible(state, index)
    Column(modifier = Modifier.overlayPanel(460.dp, PanelDark)) {
        PanelHeader {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ChannelLogo(channel.logo, backup = channel.logoBackup, size = 28.dp)
                Spacer(Modifier.width(10.dp))
                Column {
                    LiveText(channel.name, size = osp(16f), weight = FontWeight.SemiBold)
                    LiveText(channel.group, color = NuvioTheme.colors.TextSecondary, size = osp(12f))
                }
            }
        }
        if (rows.isEmpty()) {
            LiveText(stringResource(R.string.iptv_player_no_program_information_for_this_channel), color = NuvioTheme.colors.TextSecondary, modifier = Modifier.padding(18.dp))
        }
        LazyColumn(state = state, modifier = Modifier.fillMaxSize()) {
            itemsIndexed(rows) { i, row ->
                when (row) {
                    is ScheduleRow.Day -> LiveText(
                        dayLabels.label(row.dayStart, now, fullWeekday = true),
                        color = NuvioTheme.colors.Secondary,
                        size = osp(14f),
                        weight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 18.dp, top = 12.dp, bottom = 4.dp)
                    )
                    is ScheduleRow.Show -> {
                        val p = row.program
                        val live = now >= p.startMs && now < p.stopMs
                        val past = p.stopMs <= now
                        val isFocused = i == index
                        val colors = liveCellColors(
                            focused = isFocused && focused,
                            idle = if (isFocused) LiveLook.Tint.copy(alpha = 0.08f) else Color.Transparent,
                            idleText = if (past) NuvioTheme.colors.TextTertiary else NuvioTheme.colors.TextPrimary
                        )
                        val shape = RoundedCornerShape(8.dp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(orow(40f))
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                                .skinCard(shape, colors.background)
                                .border(2.dp, colors.border, shape).overlayTap(Part.SHOW, i)
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            LiveText(formatClock(p.startMs, use24h), color = colors.text, size = osp(14f), weight = if (live) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.widthIn(min = odp(if (use24h) 40f else 60f)))
                            Spacer(Modifier.width(10.dp))
                            LiveText(titleMarks(p.title).title, color = colors.text, size = osp(14f), weight = if (live) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.weight(1f), marquee = isFocused)
                            if (live && channel.key == playingKey) {
                                Icon(
                                    Icons.Default.PlayArrow, contentDescription = null,
                                    tint = NuvioTheme.colors.Secondary,
                                    modifier = Modifier.size(odp(18f))
                                )
                            }
                            if (live) {
                                Spacer(Modifier.width(6.dp))
                                LiveText(
                                    stringResource(R.string.iptv_player_live),
                                    modifier = Modifier
                                        .border(1.dp, colors.text.copy(alpha = 0.7f), RoundedCornerShape(4.dp))
                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                    color = colors.text,
                                    size = osp(10f),
                                    weight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DatesPanel(days: List<Long>, index: Int, focused: Boolean, today: Long, dayLabels: GuideDayLabels) {
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (index - 3).coerceAtLeast(0))
    keepVisible(state, index)
    Column(modifier = Modifier.overlayPanel(100.dp, PanelMid).padding(top = 56.dp)) {
        LazyColumn(state = state, modifier = Modifier.fillMaxSize()) {
            itemsIndexed(days) { i, day ->
                val isSelected = i == index
                val colors = liveCellColors(focused = isSelected && focused, idle = if (isSelected) LiveLook.Tint.copy(alpha = 0.10f) else Color.Transparent)
                val shape = RoundedCornerShape(8.dp)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(orow(64f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                        .liveCellLook(colors, shape).overlayTap(Part.DATE, i),
                    contentAlignment = Alignment.Center
                ) {
                    LiveText(
                        dayLabels.twoLineDate(day),
                        color = if (day == today && !(isSelected && focused)) NuvioTheme.colors.Secondary else colors.text,
                        size = osp(13f),
                        maxLines = 2,
                        align = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            }
        }
    }
}

/**
 * A panel of overlay mode: a full-height strip on the classic look; with the Modern Interface a
 * floating card (rounded, inset from the edge and from its neighbour) so the video shows around it.
 */
@Composable
private fun Modifier.overlayPanel(width: androidx.compose.ui.unit.Dp, classic: Color): Modifier =
    this.padding(start = 20.dp, top = 20.dp, bottom = 20.dp).width(width).fillMaxHeight().mobileTapWithin()
        .skinPanel(RoundedCornerShape(18.dp), fill = com.nuvio.tv.livetv.mui.Mui.Panel.copy(alpha = 0.92f), border = null, kind = SkinPanelKind.OVER_VIDEO)

/**
 * Modern Interface: the channel card. "Playlist › Group" and the count on top, then each channel
 * with its logo, number and name, what's on with its times and progress, PLAYING on the one you're
 * watching and a red dot while it records; the hints at the bottom.
 */
@Composable
private fun ModernChannelsPanel(
    playlistTitle: String?,
    groupTitle: String,
    channels: List<LiveChannel>,
    index: Int,
    focused: Boolean,
    playingKey: String?,
    programs: Map<String, List<EpgProgram>>,
    now: Long,
    favorites: List<String>,
    recordingKeys: Set<String>,
    showNumbers: Boolean,
    showLogos: Boolean,
    use24h: Boolean,
) {
    val mui = com.nuvio.tv.livetv.mui.Mui
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (index - 3).coerceAtLeast(0))
    keepVisible(state, index)
    var restingIndex by remember { mutableIntStateOf(-1) }
    LaunchedEffect(index) {
        restingIndex = -1
        delay(900)
        restingIndex = index
    }
    Column(Modifier.overlayPanel(360.dp, PanelDark).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 8.dp).overlayTap(Part.OPEN_GROUPS)) {
            val chip = Modifier.clip(RoundedCornerShape(50)).background(mui.Card).padding(horizontal = 12.dp, vertical = 6.dp)
            if (playlistTitle != null) {
                LiveText(playlistTitle, size = osp(13f), weight = FontWeight.SemiBold, modifier = chip.widthIn(max = 130.dp))
                LiveText("  ›  ", color = mui.Dim, size = osp(13f))
            }
            LiveText(groupTitle, size = osp(13f), weight = FontWeight.SemiBold, modifier = chip.weight(1f, fill = false))
            Spacer(Modifier.weight(1f))
            LiveText("${channels.size}", color = mui.Dim, size = osp(12f))
        }
        LazyColumn(state = state, modifier = Modifier.weight(1f).fillMaxWidth()) {
            itemsIndexed(channels, key = { _, c -> c.key }) { i, ch ->
                val p = programs[ch.key]?.firstOrNull { now >= it.startMs && now < it.stopMs }
                val isFocused = i == index
                val playing = ch.key == playingKey
                val colors = liveCellColors(focused = isFocused && focused, idle = when {
                    playing -> mui.Raised
                    isFocused -> Color.White.copy(alpha = 0.06f)
                    else -> Color.Transparent
                })
                val shape = RoundedCornerShape(12.dp)
                Row(
                    modifier = Modifier.fillMaxWidth().height(orow(64f)).padding(vertical = 2.dp)
                        .liveCellLook(colors, shape).overlayTap(Part.CHANNEL, i)
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (showLogos) {
                        ChannelLogo(ch.logo, backup = ch.logoBackup, size = 36.dp)
                        Spacer(Modifier.width(10.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            LiveText(
                                (if (showNumbers) "${ch.number}  " else "") + ch.name, color = colors.text, size = osp(15f),
                                weight = if (playing || isFocused) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier.weight(1f, fill = false), marquee = isFocused && i == restingIndex
                            )
                            if (ch.key in recordingKeys) {
                                Spacer(Modifier.width(6.dp))
                                Box(Modifier.size(8.dp).clip(androidx.compose.foundation.shape.CircleShape).background(mui.Live))
                            }
                            if (ch.catchup != null) {
                                Spacer(Modifier.width(4.dp))
                                Icon(Icons.Default.History, contentDescription = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_catch_up), tint = mui.Dim, modifier = Modifier.size(odp(13f)))
                            }
                            if (ch.key in favorites) LiveText("  ★", color = NuvioTheme.colors.Rating, size = osp(12f))
                            Spacer(Modifier.weight(1f))
                            if (playing) LiveText(
                                androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.mpb_playing).uppercase(),
                                color = mui.accent, size = osp(10f), weight = FontWeight.Bold
                            )
                        }
                        LiveText(
                            p?.let { titleMarks(it.title).title + " · " + formatRange(it.startMs, it.stopMs, use24h) }
                                ?: androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_no_program_info),
                            color = if (p == null) mui.Dim else colors.text.copy(alpha = 0.75f), size = osp(12f),
                            marquee = isFocused && i == restingIndex
                        )
                        if (p != null) {
                            Spacer(Modifier.height(4.dp))
                            com.nuvio.tv.livetv.mui.MuiProgress(p.progress(now), height = 3.dp, color = if (playing || isFocused) mui.Text.copy(alpha = 0.8f) else mui.Dim)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            if (com.nuvio.tv.mobile.keyHintsShown) LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.mov_hint_channels), color = mui.Dim, size = osp(11f), modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            if (com.nuvio.tv.mobile.keyHintsShown) LiveText(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.mov_hint_hold), color = mui.Dim, size = osp(11f))
        }
    }
}

// ==================================================================== dates

private fun startOfDay(ms: Long): Long = Calendar.getInstance().apply {
    timeInMillis = ms
    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis

// ==================================================================== backup channels flyout
