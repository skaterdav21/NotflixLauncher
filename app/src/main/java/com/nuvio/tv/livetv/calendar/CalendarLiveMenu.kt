package com.nuvio.tv.livetv.calendar

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.nuvio.tv.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.tv.livetv.ui.LIVE_RED
import com.nuvio.tv.livetv.ui.LiveDialog
import com.nuvio.tv.livetv.ui.LiveFocusRow
import com.nuvio.tv.livetv.ui.LiveTag
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.livetv.ui.focusedTextColor
import com.nuvio.tv.livetv.ui.formatClock
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.datePattern
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.nuvio.tv.livetv.record.LiveTvNotice
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** One line in a Calendar menu. [hint]: a quieter second line. */
internal data class MenuAction(
    val text: String,
    val hint: String? = null,
    val onClick: () -> Unit
)

/** What the Live TV options do; the screen showing them decides how (it knows the navigation). */
internal class LiveMenuHandlers(
    val watch: () -> Unit,
    val fromStart: () -> Unit,
    val record: () -> Unit,
    val series: () -> Unit,
    val remind: () -> Unit,
    val choose: () -> Unit,
    val waitRecord: () -> Unit,
    val waitRemind: () -> Unit,
    val playRecording: (() -> Unit)? = null,
    /** "Set the channel for this show" (TV shows): opens the channel search. */
    val setChannel: (() -> Unit)? = null,
    /** The channel you set for the show, if any (its name). */
    val myChannel: String? = null
)

/**
 * The Live TV options for an episode (or a movie airing): watch it live or from the start,
 * record it or every new episode, a reminder, the channel, a recording already made, and, for
 * an episode further ahead than your guide goes, "when it's in my guide" plans.
 */
internal fun liveActions(
    context: Context,
    e: CalendarEntry,
    st: CalendarLiveStatus,
    channels: List<CalendarGuideHit>,
    best: CalendarGuideHit?,
    now: Long,
    use24h: Boolean,
    canWait: Boolean,
    h: LiveMenuHandlers
): List<MenuAction> = buildList {
    fun t(id: Int, vararg args: Any): String = context.getString(id, *args)
    val onNow = channels.firstOrNull { it == best && now in it.startMs until it.stopMs } ?: channels.firstOrNull { now in it.startMs until it.stopMs }
    val replay = channels.firstOrNull { it.catchup && it.startMs <= now }
    // Already aired: nothing about this airing can be recorded or picked any more; only the
    // show-wide things (every new episode, the show's channel) still mean something.
    val over = e.airMs?.let { it + (e.runtimeMin ?: 30) * 60_000L <= now } ?: e.day.isBefore(java.time.LocalDate.now())
    if (onNow != null) add(MenuAction(t(R.string.iptv_calendar_live_watch_live_on, onNow.channelName), if (channels.size > 1) t(R.string.iptv_calendar_live_or_choose_below) else null, h.watch))
    if (replay != null) add(MenuAction(t(R.string.iptv_calendar_live_watch_from_start), t(R.string.iptv_calendar_live_through_catchup, replay.channelName), h.fromStart))
    if (st.recordedId != null && h.playRecording != null) add(MenuAction(t(R.string.iptv_calendar_live_play_recording), null, h.playRecording))
    if (best != null && best.stopMs > now) {
        add(
            if (st.recording) MenuAction(t(R.string.iptv_calendar_live_cancel_recording), null, h.record)
            else MenuAction(t(when (e.kind) { CalendarKind.MOVIE -> R.string.iptv_calendar_live_record_movie; CalendarKind.GAME -> R.string.iptv_calendar_live_record_game; else -> R.string.iptv_calendar_live_record_episode }),
                t(R.string.iptv_calendar_live_on_channel_at, best.channelName, whenLabel(context, best.startMs, now, use24h)), h.record)
        )
    }
    if (e.kind == CalendarKind.EPISODE) {
        add(
            if (st.series) MenuAction(context.getString(R.string.iptv_calendar_stop_recording_new), context.getString(R.string.iptv_calendar_recordings_kept), h.series)
            else MenuAction(context.getString(R.string.iptv_calendar_record_every_new),
                context.getString(if (over) R.string.iptv_calendar_record_every_new_from_now else R.string.iptv_calendar_record_every_new_hint), h.series)
        )
    }
    if (best != null && best.startMs > now) {
        add(if (st.reminder) MenuAction(t(R.string.iptv_calendar_live_cancel_reminder), null, h.remind) else MenuAction(t(R.string.iptv_calendar_live_remind_me), t(R.string.iptv_calendar_live_remind_me_hint), h.remind))
    }
    if (!over && (e.kind != CalendarKind.GAME || channels.size > 1) && (channels.isEmpty() || channels.any { it.stopMs > now })) {
        add(
            MenuAction(
                t(R.string.iptv_calendar_live_choose_channel),
                when (channels.size) {
                    0 -> t(R.string.iptv_calendar_live_choose_channel_none)
                    1 -> t(R.string.iptv_calendar_live_choose_channel_one)
                    else -> t(R.string.iptv_calendar_live_choose_channel_many, channels.size)
                },
                h.choose
            )
        )
    }
    if (h.setChannel != null && e.kind == CalendarKind.EPISODE && !e.streaming) {
        add(
            MenuAction(
                context.getString(if (h.myChannel != null) R.string.iptv_calendar_change_channel_for_show else R.string.iptv_calendar_set_channel_for_show),
                if (h.myChannel != null) context.getString(R.string.iptv_calendar_now_channel_undo, h.myChannel)
                else context.getString(R.string.iptv_calendar_set_channel_hint),
                h.setChannel
            )
        )
    }
    if (canWait || st.waitRecord || st.waitRemind) {
        add(
            if (st.waitRecord) MenuAction(t(R.string.iptv_calendar_live_wait_record_off), null, h.waitRecord)
            else MenuAction(t(R.string.iptv_calendar_live_wait_record), t(R.string.iptv_calendar_live_wait_record_hint), h.waitRecord)
        )
        add(
            if (st.waitRemind) MenuAction(t(R.string.iptv_calendar_live_wait_remind_off), null, h.waitRemind)
            else MenuAction(t(R.string.iptv_calendar_live_wait_remind), null, h.waitRemind)
        )
    }
}

/** "Tonight 10:00 PM", "Tomorrow 9:00 PM", "Fri 8:00 PM", "Now". */
internal fun whenLabel(context: Context, ms: Long, now: Long, use24h: Boolean): String {
    if (ms <= now) return context.getString(R.string.iptv_calendar_now)
    val day = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
    val d = ChronoUnit.DAYS.between(LocalDate.now(), day)
    val clock = formatClock(ms, use24h)
    return when (d) {
        0L -> context.getString(R.string.iptv_calendar_when_today, clock)
        1L -> context.getString(R.string.iptv_calendar_when_tomorrow, clock)
        in 2L..6L -> day.format(java.time.format.DateTimeFormatter.ofPattern("EEE")) + " " + clock
        else -> day.format(java.time.format.DateTimeFormatter.ofPattern(datePattern("EEEMMMd"))) + " " + clock
    }
}

/** Little tags for where an entry stands with Live TV: REC, SERIES, REMINDER, WAITING FOR GUIDE, RECORDED. */
@Composable
internal fun LiveBadges(st: CalendarLiveStatus, compact: Boolean = false) {
    val dim = CalendarLook.ImageTag
    val rec = stringResource(R.string.iptv_calendar_badge_rec); val series = stringResource(R.string.iptv_calendar_badge_series); val reminder = stringResource(R.string.iptv_calendar_badge_reminder)
    val waiting = stringResource(R.string.iptv_calendar_badge_waiting); val waitingForGuide = stringResource(R.string.iptv_calendar_badge_waiting_for_guide); val recorded = stringResource(R.string.iptv_calendar_badge_recorded)
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (st.recording) LiveTag(stringResource(R.string.iptv_calendar_badge_rec), LIVE_RED, Color.White)
        if (st.series) LiveTag(stringResource(if (compact) R.string.iptv_calendar_badge_series else R.string.iptv_calendar_badge_series_dot), if (st.recording) dim else LIVE_RED.copy(alpha = 0.85f), Color.White)
        if (st.reminder) LiveTag(if (compact) "⏰" else stringResource(R.string.iptv_calendar_badge_reminder), dim, Color.White)
        if (st.waitRecord || st.waitRemind) LiveTag(stringResource(if (compact) R.string.iptv_calendar_badge_waiting else R.string.iptv_calendar_badge_waiting_for_guide), dim, Color(0xFFFFD27A))
        if (st.recordedId != null) LiveTag(stringResource(R.string.iptv_calendar_badge_recorded), Color(0xFF1C6B45), Color.White)
    }
}

/** A Calendar menu in Live TV's glass dialog: a heading, then [actions] (the first one highlighted). */
@Composable
internal fun CalendarMenu(
    kicker: String?,
    title: String,
    subtitle: String?,
    status: CalendarLiveStatus?,
    actions: List<MenuAction>,
    onDismiss: () -> Unit,
    footer: (@Composable () -> Unit)? = null
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(80); runCatching { first.requestFocus() } }
    com.nuvio.tv.ui.components.NuvioMenuDialog(
        title = title,
        subtitle = kicker,
        onDismiss = onDismiss,
        details = if (subtitle == null && (status == null || status == CalendarLiveStatus())) null else ({
            subtitle?.let { LiveText(it, size = CalendarType.Body, color = NuvioTheme.colors.TextSecondary, maxLines = 2) }
            if (status != null && status != CalendarLiveStatus()) LiveBadges(status)
        })
    ) {
        actions.forEachIndexed { i, a ->
            com.nuvio.tv.ui.components.NuvioMenuRow(
                a.text,
                onClick = a.onClick,
                modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                description = a.hint
            )
        }
        footer?.invoke()
    }
}

/**
 * Pick the channel: every one of yours found showing it (best match first, this very episode,
 * favorites and later feeds marked), the channel saved for its network (with Forget), and a
 * search of all your channels for one that wasn't found.
 */
@Composable
internal fun ChannelPicker(
    entry: CalendarEntry,
    record: Boolean,
    options: List<CalendarGuideHit>,
    now: Long,
    use24h: Boolean,
    pickedKey: String?,
    isRecording: (CalendarGuideHit) -> Boolean,
    onDismiss: () -> Unit,
    /** The channel, whether to always use it for this network, and whether to record it (hold OK). */
    onPick: (CalendarGuideHit, Boolean, Boolean) -> Unit,
    /** A channel's name, with its group when another of yours has the same name. */
    label: (CalendarGuideHit) -> String = { it.channelName },
    /** "Always using Comedy Central · UK | Entertainment for Comedy Central" (null: nothing saved). */
    savedText: String? = null,
    onForget: (() -> Unit)? = null,
    /** Opens the search of all your channels (it sets the channel for the show). */
    onSearchAll: (() -> Unit)? = null
) {
    var always by remember { mutableStateOf(pickedKey != null) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(80); runCatching { first.requestFocus() } }
    LiveDialog(onDismiss = onDismiss, width = 600.dp) {
        LiveText(stringResource(if (record) R.string.iptv_calendar_picker_record_title else R.string.iptv_calendar_picker_watch_title), size = 11.sp, weight = FontWeight.Bold, color = NuvioTheme.colors.TextSecondary)
        LiveText(entry.title, size = 21.sp, weight = FontWeight.Bold, maxLines = 2)
        LiveText(
            listOfNotNull(
                entry.episodeCode,
                entry.airMs?.let { whenLabel(context, it, now, use24h).replaceFirstChar { c -> c.uppercase() } },
                if (options.isEmpty()) stringResource(R.string.iptv_calendar_not_found_in_guide) else stringResource(R.string.iptv_calendar_found_on_channels, options.size)
            ).joinToString(" · "),
            size = CalendarType.Body, color = NuvioTheme.colors.TextSecondary
        )
        Spacer(Modifier.height(10.dp))
        // The first row gets the focus: the saved choice, else the best channel, else the search.
        val savedRow = savedText != null && onForget != null
        LazyColumn(Modifier.heightIn(max = 440.dp)) {
            if (savedRow) item {
                LiveFocusRow(modifier = Modifier.fillMaxWidth().focusRequester(first), onClick = { onForget?.invoke() }) { focused ->
                    Column(Modifier.weight(1f)) {
                        LiveText(savedText, size = CalendarType.Body, weight = FontWeight.SemiBold, color = focusedTextColor(focused), maxLines = 2)
                        LiveText(stringResource(com.nuvio.tv.mobile.touchHint(R.string.iptv_calendar_ok_forget_it_the_calendar_picks_the_channel, R.string.iptv_calendar_forget_touch)), size = CalendarType.Small, color = focusedTextColor(focused).copy(alpha = 0.65f))
                    }
                }
            }
            if (options.isEmpty()) item {
                LiveText(
                    stringResource(R.string.iptv_calendar_none_of_your_channels_were_found_showing_it),
                    size = CalendarType.Body, color = NuvioTheme.colors.TextSecondary, maxLines = 3, modifier = Modifier.padding(12.dp)
                )
            }
            itemsIndexed(options) { i, h ->
                val onNow = now in h.startMs until h.stopMs
                LiveFocusRow(
                    modifier = Modifier.fillMaxWidth().then(if (!savedRow && i == 0) Modifier.focusRequester(first) else Modifier),
                    onClick = { onPick(h, always, false) },
                    onLongClick = { onPick(h, always, true) }
                ) { focused ->
                    Box(Modifier.size(width = 52.dp, height = 32.dp), contentAlignment = Alignment.Center) {
                        com.nuvio.tv.livetv.ui.ChannelLogo(h.channelLogo, 28.dp)
                    }
                    Column(Modifier.weight(1f)) {
                        LiveText(label(h), size = CalendarType.Title, weight = FontWeight.Bold, color = focusedTextColor(focused).copy(alpha = if (h.later && !focused) 0.65f else 1f))
                        LiveText(
                            listOfNotNull(
                                h.group ?: h.playlist,
                                if (h.favorite) stringResource(R.string.iptv_calendar_pick_favorite) else null,
                                if (h.catchup) stringResource(R.string.iptv_calendar_pick_catchup) else null,
                                when {
                                    onNow -> stringResource(R.string.iptv_calendar_pick_on_now)
                                    h.later -> stringResource(R.string.iptv_calendar_pick_airs_later, formatClock(h.startMs, use24h))
                                    else -> stringResource(R.string.iptv_calendar_pick_starts, formatClock(h.startMs, use24h))
                                }
                            ).joinToString(" · "),
                            size = CalendarType.Small, color = focusedTextColor(focused).copy(alpha = 0.7f), maxLines = 2
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (isRecording(h)) LiveTag("● ${stringResource(R.string.iptv_calendar_badge_rec)}", LIVE_RED, CalendarLook.OnImage)
                        when {
                            h.mine -> LiveTag(stringResource(R.string.iptv_calendar_badge_your_channel), CalendarLook.QuietTag, focusedTextColor(focused))
                            h.channelKey == pickedKey -> LiveTag(stringResource(R.string.iptv_calendar_badge_your_channel), CalendarLook.QuietTag, focusedTextColor(focused))
                            i == 0 && !h.later -> LiveTag(stringResource(R.string.iptv_calendar_badge_best_match), CalendarLook.QuietTag, focusedTextColor(focused))
                            h.later -> LiveTag(stringResource(R.string.iptv_calendar_badge_later), CalendarLook.QuietTag, focusedTextColor(focused))
                            else -> Unit
                        }
                        if (h.confirmed) LiveTag(stringResource(R.string.iptv_calendar_badge_this_episode), CalendarLook.Good, CalendarLook.OnImage)
                    }
                }
            }
            if (entry.network != null && options.isNotEmpty()) item {
                LiveFocusRow(modifier = Modifier.fillMaxWidth().padding(top = 6.dp), onClick = { always = !always }) { focused ->
                    SwitchMark(always)
                    Spacer(Modifier.width(4.dp))
                    LiveText(stringResource(R.string.iptv_calendar_pick_always, entry.title), size = CalendarType.Body, color = focusedTextColor(focused))
                }
            }
            if (onSearchAll != null) item {
                LiveFocusRow(modifier = Modifier.fillMaxWidth().then(if (options.isEmpty() && !savedRow) Modifier.focusRequester(first) else Modifier), onClick = onSearchAll) { focused ->
                    Column {
                        LiveText(stringResource(R.string.iptv_calendar_search_all_my_channels), size = CalendarType.Title, weight = FontWeight.SemiBold, color = focusedTextColor(focused))
                        LiveText(stringResource(R.string.iptv_calendar_for_a_channel_that_wasn_t_found_it), size = CalendarType.Small, color = focusedTextColor(focused).copy(alpha = 0.65f))
                    }
                }
            }
            if (options.isNotEmpty()) item {
                LiveText(
                    stringResource(if (record) R.string.iptv_calendar_ok_records else R.string.iptv_calendar_ok_watches),
                    size = 12.sp, color = NuvioTheme.colors.TextSecondary, maxLines = 2,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }
    }
}

/** A small on/off switch. */
@Composable
internal fun SwitchMark(on: Boolean) = com.nuvio.tv.ui.components.NuvioSwitch(on)

/**
 * Type part of a channel's name and pick it: that channel is used for the show from now on
 * (like Fix Channel in Sports), whatever the guide calls the show.
 */
@Composable
internal fun ShowChannelPicker(
    title: String,
    initial: String,
    channels: List<com.nuvio.tv.livetv.model.LiveChannel>,
    hasPick: Boolean,
    onPick: (com.nuvio.tv.livetv.model.LiveChannel?) -> Unit,
    onDismiss: () -> Unit
) {
    var q by remember { mutableStateOf(initial) }
    fun norm(x: String) = x.lowercase().filter { it.isLetterOrDigit() }
    val list = remember(q, channels) {
        val n = norm(q)
        if (n.length < 2) emptyList() else channels.asSequence().filter { norm(it.name).contains(n) }.take(80).toList()
    }
    val field = remember { FocusRequester() }
    val firstResult = remember { FocusRequester() }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { delay(80); runCatching { if (initial.isBlank()) field.requestFocus() else firstResult.requestFocus() } }
    LiveDialog(onDismiss = onDismiss, width = 620.dp) {
        LiveText(stringResource(R.string.iptv_calendar_the_channel_for_this_show), size = CalendarType.Small, weight = FontWeight.Bold, color = NuvioTheme.colors.TextSecondary)
        LiveText(title, size = CalendarType.Large, weight = FontWeight.Bold, maxLines = 2)
        LiveText(stringResource(R.string.iptv_calendar_its_episodes_are_watched_and_recorded_on_the),
            size = CalendarType.Small, color = NuvioTheme.colors.TextSecondary, maxLines = 2)
        Spacer(Modifier.height(10.dp))
        com.nuvio.tv.livetv.ui.LiveTextField(
            value = q, onValueChange = { q = it }, hint = stringResource(R.string.iptv_calendar_type_part_of_the_channel_s_name), focusRequester = field,
            onDone = {
                keyboard?.hide()
                if (list.isNotEmpty()) runCatching { firstResult.requestFocus() }
            }
        )
        Spacer(Modifier.height(8.dp))
        LazyColumn(Modifier.heightIn(max = 360.dp)) {
            if (hasPick) item {
                LiveFocusRow(modifier = Modifier.fillMaxWidth(), onClick = { onPick(null) }) { focused ->
                    LiveText(stringResource(R.string.iptv_calendar_use_the_guide_s_channels_again), size = CalendarType.Title, weight = FontWeight.SemiBold, color = focusedTextColor(focused))
                }
            }
            if (q.trim().length >= 2 && list.isEmpty()) item {
                LiveText(stringResource(R.string.iptv_calendar_no_channel_names_match), size = CalendarType.Body, color = NuvioTheme.colors.TextSecondary, modifier = Modifier.padding(12.dp))
            }
            itemsIndexed(list) { i, ch ->
                LiveFocusRow(
                    modifier = Modifier.fillMaxWidth().then(if (i == 0) Modifier.focusRequester(firstResult) else Modifier),
                    onClick = { onPick(ch) }
                ) { focused ->
                    Box(Modifier.size(width = 52.dp, height = 30.dp), contentAlignment = Alignment.Center) {
                        com.nuvio.tv.livetv.ui.ChannelLogo(ch.logo, backup = ch.logoBackup, size = 26.dp)
                    }
                    Column(Modifier.weight(1f)) {
                        LiveText(ch.name, size = CalendarType.Title, weight = FontWeight.SemiBold, color = focusedTextColor(focused))
                        LiveText(ch.sourceName, size = CalendarType.Small, color = focusedTextColor(focused).copy(alpha = 0.65f))
                    }
                }
            }
        }
    }
}

// -------------------------------------------------------------------- Live TV options outside the Calendar

/** Which of the Live TV pop-ups is open, for which episode. */
@androidx.compose.runtime.Stable
internal class LiveMenuState {
    var entry by mutableStateOf<CalendarEntry?>(null)
    var menu by mutableStateOf(false)
    /** The channel list is open (true: to record, false: to watch). */
    var picker by mutableStateOf<Boolean?>(null)
    var search by mutableStateOf(false)
}

@Composable
internal fun rememberLiveMenuState(): LiveMenuState = remember { LiveMenuState() }

private fun entryPointOf(context: android.content.Context): CalendarEntryPoint? = runCatching {
    dagger.hilt.android.EntryPointAccessors.fromApplication(context.applicationContext, CalendarEntryPoint::class.java)
}.getOrNull()

/**
 * Record or watch [e] on the channel to use: the one saved for the show or its network, else
 * (watching) the only one showing it. Recording with nothing saved, or [forceList], opens the
 * channel list, so you always see which channel it is. Looks in the guide again first.
 */
internal fun liveAct(
    repo: CalendarRepository,
    entryPoint: CalendarEntryPoint,
    state: LiveMenuState,
    scope: kotlinx.coroutines.CoroutineScope,
    e: CalendarEntry,
    record: Boolean,
    forceList: Boolean = false
) {
    scope.launch {
        val f = repo.rematch(e)
        state.entry = f
        if (forceList) { state.picker = record; return@launch }
        val opts = repo.channelsOf(f)
        val now = System.currentTimeMillis()
        if (record) opts.firstOrNull { repo.isRecording(it) }?.let { LiveTvNotice.show(repo.record(f, it)); return@launch }
        val usable = if (record) opts.filter { it.stopMs > now } else opts.filter { now in it.startMs until it.stopMs }
        val saved = opts.firstOrNull { it.mine }?.channelKey ?: repo.savedKey(f)
        val direct = usable.firstOrNull { it.channelKey == saved } ?: if (!record) usable.singleOrNull() else null
        if (direct == null) { state.picker = record; return@launch }
        if (record) LiveTvNotice.show(repo.record(f, direct))
        else repo.channelOf(direct)?.let { entryPoint.liveTvPlayback().play(it); CalendarNav.openLiveTv() }
    }
}

/** "S2 · E5 · Tonight 10:00 PM · Comedy Central". */
internal fun liveSubtitle(context: Context, e: CalendarEntry, now: Long, use24h: Boolean): String = listOfNotNull(
    e.episodeCode,
    e.airMs?.takeIf { !e.streaming }?.let { whenLabel(context, it, now, use24h).replaceFirstChar { c -> c.uppercase() } },
    e.guide?.channelName ?: e.network
).joinToString(" · ")

/** The Live TV menu, channel list and channel search for one episode, on a show's page. */
@Composable
internal fun LiveMenuHost(state: LiveMenuState, kicker: String) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val entryPoint = remember { entryPointOf(context) } ?: return
    val repo = remember { entryPoint.liveCalendarRepository() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // Changes (recordings, plans, reminders, picks) redraw it.
    repo.plans.collectAsState().value
    repo.reminders.collectAsState().value
    repo.channelPicks.collectAsState().value
    val e = state.entry ?: return
    val now = System.currentTimeMillis()
    val use24h = repo.settings.collectAsState().value.use24HourClock
    if (state.menu) {
        val close = { state.menu = false }
        val st = repo.liveStatus(e)
        val mine = repo.showChannel(e.contentId)?.let { k -> repo.channelsForPicker().firstOrNull { it.key == k }?.name }
        val h = LiveMenuHandlers(
            watch = { close(); liveAct(repo, entryPoint, state, scope, e, record = false) },
            fromStart = {
                close()
                val replay = repo.channelsOf(e).firstOrNull { it.catchup && it.startMs <= System.currentTimeMillis() }
                if (replay != null && repo.channelOf(replay) != null) {
                    com.nuvio.tv.livetv.sports.SportsLaunch.catchup(
                        com.nuvio.tv.livetv.sports.SportsLaunch.Catchup(
                            replay.channelKey,
                            com.nuvio.tv.livetv.model.EpgProgram(startMs = replay.startMs, stopMs = replay.stopMs, title = replay.title.ifBlank { e.title })
                        )
                    )
                    CalendarNav.openLiveTv()
                } else LiveTvNotice.show(repo.text(R.string.iptv_calendar_notice_no_replay))
            },
            record = { close(); liveAct(repo, entryPoint, state, scope, e, record = true) },
            series = { close(); scope.launch { LiveTvNotice.show(repo.toggleSeries(e)) } },
            remind = { close(); repo.bestHit(e)?.let { hit -> scope.launch { LiveTvNotice.show(repo.toggleReminder(e, hit)) } } },
            choose = { close(); liveAct(repo, entryPoint, state, scope, e, record = repo.channelsOf(e).none { now in it.startMs until it.stopMs }, forceList = true) },
            waitRecord = { close(); scope.launch { LiveTvNotice.show(repo.toggleWait(e, CalendarPlan.RECORD)) } },
            waitRemind = { close(); scope.launch { LiveTvNotice.show(repo.toggleWait(e, CalendarPlan.REMIND)) } },
            setChannel = { close(); state.search = true },
            myChannel = mine
        )
        CalendarMenu(
            kicker = kicker,
            title = e.title,
            subtitle = liveSubtitle(context, e, now, use24h),
            status = st,
            actions = liveActions(context, e, st, repo.channelsOf(e), repo.bestHit(e), now, use24h, repo.canWaitForGuide(e), h),
            onDismiss = close
        )
    }
    state.picker?.let { record ->
        val saved = repo.savedChoice(e)
        ChannelPicker(
            entry = e,
            record = record,
            options = repo.channelsOf(e).filter { it.stopMs > now || it.catchup },
            now = now,
            use24h = use24h,
            pickedKey = repo.savedKey(e),
            isRecording = { repo.isRecording(it) },
            onDismiss = { state.picker = null },
            onPick = { hit, always, holdRecord ->
                state.picker = null
                scope.launch {
                    val had = repo.savedKey(e)
                    if (always && had != hit.channelKey) repo.setAlways(e, hit)
                    else if (!always && had != null) repo.setAlways(e, null)
                }
                if (holdRecord || record || System.currentTimeMillis() !in hit.startMs until hit.stopMs) LiveTvNotice.show(repo.record(e, hit))
                else repo.channelOf(hit)?.let { entryPoint.liveTvPlayback().play(it); CalendarNav.openLiveTv() }
            },
            label = { repo.channelLabel(it) },
            savedText = saved?.first,
            onForget = if (saved == null) null else ({
                state.picker = null
                scope.launch {
                    repo.forgetSaved(saved.second)
                    state.entry = repo.rematch(e)
                    LiveTvNotice.show(repo.text(R.string.iptv_calendar_notice_forgotten_picks))
                }
            }),
            onSearchAll = { state.picker = null; state.search = true }
        )
    }
    if (state.search) {
        ShowChannelPicker(
            title = e.title,
            initial = e.network.orEmpty(),
            channels = repo.channelsForPicker(),
            hasPick = repo.showChannel(e.contentId) != null,
            onPick = { ch ->
                state.search = false
                scope.launch {
                    repo.setShowChannel(e.contentId, ch?.key)
                    state.entry = repo.rematch(e)
                    LiveTvNotice.show(if (ch != null) context.getString(R.string.iptv_calendar_uses_channel_now_on, e.title, ch.name) else context.getString(R.string.iptv_calendar_uses_guide_channels_again, e.title))
                }
            },
            onDismiss = { state.search = false }
        )
    }
}

/** Settings → Calendar → Saved Channels: every channel you told the Calendar to use, OK forgets one. */
@Composable
fun CalendarSavedChannelsDialog(onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val repo = remember { entryPointOf(context)?.liveCalendarRepository() } ?: run { onDismiss(); return }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val picks by repo.channelPicks.collectAsState()
    val list = remember(picks) { repo.savedChannels() }
    val first = remember { FocusRequester() }
    LaunchedEffect(list.size) { delay(80); runCatching { first.requestFocus() } }
    LiveDialog(onDismiss = onDismiss, width = 620.dp) {
        LiveText(stringResource(R.string.iptv_calendar_saved_channels), size = CalendarType.Large, weight = FontWeight.Bold)
        LiveText(stringResource(R.string.iptv_calendar_channels_you_told_the_calendar_to_use_for),
            size = CalendarType.Small, color = NuvioTheme.colors.TextSecondary, maxLines = 3)
        Spacer(Modifier.height(10.dp))
        if (list.isEmpty()) {
            LiveText(stringResource(R.string.iptv_calendar_nothing_saved), size = CalendarType.Body, color = NuvioTheme.colors.TextSecondary, modifier = Modifier.padding(12.dp))
            com.nuvio.tv.livetv.ui.MenuItem(stringResource(R.string.iptv_menu_close), Modifier.focusRequester(first)) { onDismiss() }
        } else {
            LazyColumn(Modifier.heightIn(max = 440.dp)) {
                itemsIndexed(list, key = { _, c -> c.pickKey }) { i, c ->
                    LiveFocusRow(
                        modifier = Modifier.fillMaxWidth().then(if (i == 0) Modifier.focusRequester(first) else Modifier),
                        onClick = { scope.launch { repo.forgetSaved(c.pickKey) } }
                    ) { focused ->
                        Column(Modifier.weight(1f)) {
                            LiveText(if (c.forShow) c.label else stringResource(R.string.iptv_calendar_saved_network, c.label), size = CalendarType.Title, weight = FontWeight.SemiBold, color = focusedTextColor(focused))
                            LiveText(c.channel, size = CalendarType.Small, color = focusedTextColor(focused).copy(alpha = 0.7f))
                        }
                        LiveText(if (focused) stringResource(R.string.iptv_calendar_ok_forget) else "", size = CalendarType.Small, color = focusedTextColor(focused).copy(alpha = 0.7f))
                    }
                }
            }
        }
    }
}
