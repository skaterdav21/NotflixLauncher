package com.nuvio.tv.livetv.record

import com.nuvio.tv.livetv.ui.LiveType
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.ui.LiveDialog
import com.nuvio.tv.livetv.ui.LiveFocusRow
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.livetv.ui.LiveTextField
import com.nuvio.tv.livetv.ui.MenuItem
import com.nuvio.tv.livetv.ui.TextInputDialog
import com.nuvio.tv.livetv.ui.focusedTextColor
import com.nuvio.tv.livetv.ui.spokenStep
import com.nuvio.tv.mobile.mobileStepTap
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.datePattern
import com.nuvio.tv.ui.util.spokenHeading
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * "Schedule a Recording": a channel, a day, a start time and a length, for channels with no
 * listings (PPV events, a game that isn't in the guide). ◀ ▶ change the highlighted value.
 * Repeat records the same time every week on the days picked ([onSchedule]'s days, as
 * Calendar.SUNDAY..SATURDAY; empty: just once).
 * [onKeyword] saves a programme title rule for the same channel.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ManualRecordingDialog(
    channel: LiveChannel,
    use24h: Boolean,
    onSchedule: (title: String, startMs: Long, stopMs: Long, days: Set<Int>) -> Unit,
    onKeyword: suspend (String) -> KeywordRecordingResult,
    onDismiss: () -> Unit
) {
    val now = remember { System.currentTimeMillis() }
    // Start: the next quarter hour, today.
    val startCal = remember {
        Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            val m = get(Calendar.MINUTE)
            add(Calendar.MINUTE, 15 - m % 15)
        }
    }
    var dayOffset by remember { mutableIntStateOf(0) }
    var minuteOfDay by remember {
        mutableIntStateOf(startCal.get(Calendar.HOUR_OF_DAY) * 60 + startCal.get(Calendar.MINUTE))
    }
    // The next quarter hour can be after midnight.
    LaunchedEffect(Unit) {
        val today = Calendar.getInstance().apply { timeInMillis = now }
        if (startCal.get(Calendar.DAY_OF_YEAR) != today.get(Calendar.DAY_OF_YEAR)) dayOffset = 1
    }
    var lengthMin by remember { mutableIntStateOf(120) }
    var customName by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val pickDayError = stringResource(R.string.iptv_manual_recording_pick_day_error)
    val timePassedError = stringResource(R.string.iptv_manual_recording_time_passed_error)
    val badTimeError = stringResource(R.string.iptv_manual_recording_bad_time_error)
    // Repeat: one of the presets, or days picked one by one (Custom).
    var repeat by remember { mutableIntStateOf(0) }
    var customDays by remember { mutableStateOf(setOf<Int>()) }
    var pickingDays by remember { mutableStateOf(false) }
    val baseContext = androidx.compose.ui.platform.LocalContext.current
    val textCtx = remember(baseContext) { baseContext.withAppLocale() }
    fun repeatDays(): Set<Int> = when (REPEATS[repeat]) {
        R.string.iptv_manual_recording_repeat_every_day -> (1..7).toSet()
        R.string.iptv_manual_recording_repeat_weekdays -> setOf(2, 3, 4, 5, 6)
        R.string.iptv_manual_recording_repeat_weekends -> setOf(1, 7)
        R.string.iptv_manual_recording_repeat_custom -> customDays
        else -> emptySet()
    }
    @Composable
    fun repeatLabel(): String = when (REPEATS[repeat]) {
        R.string.iptv_manual_recording_repeat_custom -> if (customDays.isEmpty()) textCtx.getString(R.string.iptv_mr_pick_days) else RepeatRule.daysLabel(textCtx, customDays)
        R.string.iptv_manual_recording_repeat_every_day -> textCtx.getString(R.string.iptv_mr_every_day)
        R.string.iptv_manual_recording_repeat_weekdays -> textCtx.getString(R.string.iptv_mr_weekdays)
        R.string.iptv_manual_recording_repeat_weekends -> textCtx.getString(R.string.iptv_mr_weekends)
        else -> textCtx.getString(R.string.iptv_settings_never)
    }

    fun startMs(): Long = Calendar.getInstance().apply {
        timeInMillis = now
        add(Calendar.DAY_OF_YEAR, dayOffset)
        set(Calendar.HOUR_OF_DAY, minuteOfDay / 60)
        set(Calendar.MINUTE, minuteOfDay % 60)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    val timeFmt = remember(use24h) { SimpleDateFormat(if (use24h) "HH:mm" else "h:mm a", Locale.getDefault()) }
    val dayFmt = remember { SimpleDateFormat(datePattern("EEEdMMM"), Locale.getDefault()) }
    @Composable
    fun dayLabel(offset: Int): String = when (offset) {
        0 -> textCtx.getString(R.string.iptv_mr_today)
        1 -> textCtx.getString(R.string.iptv_mr_tomorrow)
        else -> dayFmt.format(Date(now + offset * 86_400_000L))
    }
    @Composable
    fun lengthLabel(m: Int): String = when {
        m < 60 -> textCtx.getString(R.string.iptv_mr_len_min, m)
        m % 60 == 0 -> textCtx.getString(R.string.iptv_mr_len_h, m / 60)
        else -> textCtx.getString(R.string.iptv_mr_len_h_min, m / 60, m % 60)
    }
    val defaultName = if (repeat == 0) stringResource(
            R.string.iptv_manual_recording_default_name_day, channel.name,
            SimpleDateFormat("EEE", Locale.getDefault()).format(Date(startMs())), timeFmt.format(Date(startMs()))
        ) else stringResource(R.string.iptv_manual_recording_default_name, channel.name, timeFmt.format(Date(startMs())))
    val name = customName?.takeIf { it.isNotBlank() } ?: defaultName

    val first = remember { FocusRequester() }
    val keywordButton = remember { FocusRequester() }
    var enteringKeyword by remember { mutableStateOf(false) }
    var restoreKeywordFocus by remember { mutableStateOf(false) }
    if (enteringKeyword) {
        KeywordRecordingDialog(
            channelName = channel.name,
            onKeyword = onKeyword,
            onAdded = onDismiss,
            onDismiss = {
                enteringKeyword = false
                restoreKeywordFocus = true
            }
        )
        return
    }

    LiveDialog(onDismiss = onDismiss, width = 520.dp) {
        LiveText(stringResource(R.string.iptv_manual_rec_schedule_a_recording), size = LiveType.Large, weight = FontWeight.Bold, modifier = Modifier.spokenHeading())
        if (com.nuvio.tv.mobile.keyHintsShown) LiveText(stringResource(R.string.iptv_manual_rec_change_the_highlighted_setting), color = NuvioTheme.colors.TextSecondary, size = LiveType.Body)
        Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ValueRow(
                stringResource(R.string.iptv_manual_recording_channel),
                stringResource(R.string.iptv_manual_recording_channel_label, channel.number, channel.name),
                onChange = null, onClick = {}
            )
            ValueRow(
                stringResource(R.string.iptv_manual_recording_repeat), repeatLabel(),
                onChange = { d -> repeat = Math.floorMod(repeat + d, REPEATS.size); problem = null },
                onClick = {
                    if (REPEATS[repeat] == R.string.iptv_manual_recording_repeat_custom) pickingDays = true
                    else { repeat = (repeat + 1) % REPEATS.size; problem = null }
                }
            )
            // Repeating: it starts on the next day picked, so there's no day to choose.
            if (repeat == 0) ValueRow(
                stringResource(R.string.iptv_mr_day), dayLabel(dayOffset),
                modifier = Modifier.focusRequester(first),
                onChange = { d -> dayOffset = (dayOffset + d).coerceIn(0, 7); problem = null },
                onClick = { dayOffset = (dayOffset + 1) % 8; problem = null }
            )
            ValueRow(
                stringResource(R.string.iptv_manual_rec_start_time), timeFmt.format(Date(startMs())),
                onChange = { d -> minuteOfDay = Math.floorMod(minuteOfDay + d * 5, 24 * 60); problem = null },
                onClick = { editing = "time" }
            )
            ValueRow(
                stringResource(R.string.iptv_mr_length), lengthLabel(lengthMin),
                onChange = { d -> lengthMin = (lengthMin + d * 30).coerceIn(30, 8 * 60) },
                onClick = { lengthMin = if (lengthMin >= 8 * 60) 30 else lengthMin + 30 }
            )
            ValueRow(stringResource(R.string.iptv_mr_name), name, onChange = null, onClick = { editing = "name" })
        }
        Spacer(Modifier.height(6.dp))
        LiveText(
            stringResource(R.string.iptv_mr_ends_at, timeFmt.format(Date(startMs() + lengthMin * 60_000L))) +
                if (repeat != 0) " " + stringResource(R.string.iptv_mr_repeat_note) else "",
            color = NuvioTheme.colors.TextSecondary, size = LiveType.Body, maxLines = 3
        )
        problem?.let {
            Spacer(Modifier.height(4.dp))
            LiveText(it, color = NuvioTheme.colors.Error, size = LiveType.Body, maxLines = 2)
        }
        Spacer(Modifier.height(12.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LiveFocusRow(onClick = {
                val days = repeatDays()
                if (repeat != 0) {
                    if (days.isEmpty()) problem = pickDayError
                    else {
                        // The first airing: today's time if it's still to come, else the next day picked.
                        val start = nextAiring(System.currentTimeMillis(), minuteOfDay, days)
                        onSchedule(name, start, start + lengthMin * 60_000L, days)
                    }
                } else {
                    val start = startMs()
                    val stop = start + lengthMin * 60_000L
                    if (stop <= System.currentTimeMillis()) {
                        problem = timePassedError
                    } else onSchedule(name, start, stop, emptySet())
                }
            }) { f -> LiveText(stringResource(R.string.iptv_manual_rec_schedule), color = focusedTextColor(f)) }
            LiveFocusRow(onClick = onDismiss) { f -> LiveText(stringResource(R.string.iptv_manual_rec_cancel), color = focusedTextColor(f)) }
            LiveFocusRow(modifier = Modifier.focusRequester(keywordButton), onClick = { enteringKeyword = true }) { focused ->
                LiveText(stringResource(R.string.iptv_keyword_recording_dialog_title), color = focusedTextColor(focused))
            }
        }
    }
    LaunchedEffect(Unit) {
        delay(60)
        runCatching { (if (restoreKeywordFocus) keywordButton else first).requestFocus() }
    }

    if (pickingDays) RepeatDaysPicker(
        selected = customDays,
        onToggle = { d -> customDays = if (d in customDays) customDays - d else customDays + d; problem = null },
        onDone = { pickingDays = false }
    )

    when (editing) {
        "time" -> TextInputDialog(
            title = stringResource(R.string.iptv_manual_rec_start_time),
            initial = timeFmt.format(Date(startMs())),
            hint = if (use24h) "20:30" else "8:30 PM",
            confirmLabel = stringResource(R.string.iptv_mr_set),
            onDismiss = { editing = null },
            onConfirm = { text ->
                parseTime(text)?.let { minuteOfDay = it; problem = null }
                    ?: run { problem = badTimeError.format(text) }
                editing = null
            }
        )
        "name" -> TextInputDialog(
            title = stringResource(R.string.iptv_manual_rec_recording_name),
            initial = customName ?: "",
            hint = defaultName,
            confirmLabel = stringResource(R.string.iptv_mr_set),
            onDismiss = { editing = null },
            onConfirm = { text -> customName = text.trim().ifBlank { null }; editing = null }
        )
    }
}

@Composable
private fun KeywordRecordingDialog(
    channelName: String,
    onKeyword: suspend (String) -> KeywordRecordingResult,
    onAdded: () -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<Int?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val field = remember { FocusRequester() }
    val saveButton = remember { FocusRequester() }
    val cancelButton = remember { FocusRequester() }
    val addedMessage = stringResource(R.string.iptv_keyword_recording_dialog_added)

    fun save() {
        if (saving) return
        val term = text.trim()
        if (term.isEmpty()) {
            problem = R.string.iptv_keyword_recording_dialog_invalid
            return
        }
        saving = true
        problem = null
        keyboard?.hide()
        scope.launch {
            problem = try {
                when (onKeyword(term)) {
                    KeywordRecordingResult.ADDED -> {
                        LiveTvNotice.show(addedMessage)
                        onAdded()
                        return@launch
                    }
                    KeywordRecordingResult.ALREADY_EXISTS -> R.string.iptv_keyword_recording_dialog_duplicate
                    KeywordRecordingResult.INVALID -> R.string.iptv_keyword_recording_dialog_invalid
                }
            } catch (e: CancellationException) {
                saving = false
                throw e
            } catch (_: Exception) {
                R.string.iptv_keyword_recording_dialog_save_failed
            }
            saving = false
        }
    }

    LiveDialog(onDismiss = { if (!saving) onDismiss() }) {
        LiveText(stringResource(R.string.iptv_keyword_recording_dialog_title), size = LiveType.Large, weight = FontWeight.Bold, modifier = Modifier.spokenHeading())
        LiveText(channelName, size = LiveType.Title, color = NuvioTheme.colors.TextSecondary)
        Spacer(Modifier.height(8.dp))
        LiveText(
            stringResource(R.string.iptv_keyword_recording_dialog_description),
            size = LiveType.Body, color = NuvioTheme.colors.TextSecondary, maxLines = 3
        )
        Spacer(Modifier.height(12.dp))
        // Down leaves the text editor instead of moving the cursor.
        Box(Modifier.onPreviewKeyEvent { event ->
            if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) {
                saveButton.requestFocus()
                true
            } else false
        }) {
            LiveTextField(
                value = text,
                onValueChange = { if (!saving) { text = it; problem = null } },
                hint = stringResource(R.string.iptv_keyword_recording_dialog_hint),
                focusRequester = field,
                onDone = ::save
            )
        }
        problem?.let {
            Spacer(Modifier.height(8.dp))
            LiveText(stringResource(it), color = NuvioTheme.colors.Error, size = LiveType.Body, maxLines = 3)
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LiveFocusRow(modifier = Modifier.focusRequester(saveButton).focusProperties {
                up = field; right = cancelButton
            }, onClick = ::save) { focused ->
                LiveText(stringResource(if (saving) R.string.action_saving else R.string.action_save), color = focusedTextColor(focused))
            }
            LiveFocusRow(modifier = Modifier.focusRequester(cancelButton).focusProperties {
                up = field; left = saveButton
            }, onClick = { if (!saving) onDismiss() }) { focused ->
                LiveText(stringResource(R.string.action_cancel), color = focusedTextColor(focused))
            }
        }
    }
    LaunchedEffect(Unit) { delay(80); runCatching { field.requestFocus() } }
}

private val REPEATS = listOf(
    R.string.iptv_manual_recording_repeat_never,
    R.string.iptv_manual_recording_repeat_every_day,
    R.string.iptv_manual_recording_repeat_weekdays,
    R.string.iptv_manual_recording_repeat_weekends,
    R.string.iptv_manual_recording_repeat_custom
)

/** The next start at [minuteOfDay] on one of [days], from [now] on. */
private fun nextAiring(now: Long, minuteOfDay: Int, days: Set<Int>): Long {
    for (ahead in 0..7) {
        val c = Calendar.getInstance().apply {
            timeInMillis = now
            add(Calendar.DAY_OF_YEAR, ahead)
            set(Calendar.HOUR_OF_DAY, minuteOfDay / 60); set(Calendar.MINUTE, minuteOfDay % 60)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        if (c.get(Calendar.DAY_OF_WEEK) in days && c.timeInMillis > now) return c.timeInMillis
    }
    return now
}

/** Picking the days a recording repeats on: OK ticks a day. */
@Composable
private fun RepeatDaysPicker(selected: Set<Int>, onToggle: (Int) -> Unit, onDone: () -> Unit) {
    val first = remember { FocusRequester() }
    val names = remember { java.text.DateFormatSymbols.getInstance().weekdays }
    LiveDialog(onDismiss = onDone, width = 420.dp) {
        LiveText(stringResource(R.string.iptv_manual_rec_repeat_on), size = LiveType.Large, weight = FontWeight.Bold, modifier = Modifier.spokenHeading())
        if (com.nuvio.tv.mobile.keyHintsShown) LiveText(stringResource(R.string.iptv_manual_rec_ok_ticks_a_day), color = NuvioTheme.colors.TextSecondary, size = LiveType.Body)
        Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            // Monday first, Sunday last.
            listOf(2, 3, 4, 5, 6, 7, 1).forEachIndexed { i, d ->
                MenuItem(
                    (if (d in selected) "✓  " else "     ") + names[d],
                    if (i == 0) Modifier.focusRequester(first) else Modifier
                ) { onToggle(d) }
            }
            Spacer(Modifier.height(6.dp))
            MenuItem(stringResource(R.string.iptv_menu_done), onClick = onDone)
        }
    }
    LaunchedEffect(Unit) { delay(60); runCatching { first.requestFocus() } }
}

/** "8:30 PM", "8.30pm", "20:30", "2030", "8pm" → minutes after midnight. */
private fun parseTime(raw: String): Int? {
    val t = raw.trim().lowercase(Locale.US).replace(".", ":").replace(" ", "")
    val pm = t.endsWith("pm") || t.endsWith("p")
    val am = t.endsWith("am") || t.endsWith("a")
    val digits = t.removeSuffix("pm").removeSuffix("am").removeSuffix("p").removeSuffix("a")
    val (h, m) = when {
        ':' in digits -> digits.substringBefore(':').toIntOrNull() to digits.substringAfter(':').toIntOrNull()
        digits.length in 3..4 -> digits.dropLast(2).toIntOrNull() to digits.takeLast(2).toIntOrNull()
        else -> digits.toIntOrNull() to 0
    }
    var hour = h ?: return null
    val minute = m ?: return null
    if (minute !in 0..59) return null
    if (pm || am) {
        if (hour !in 1..12) return null
        if (hour == 12) hour = 0
        if (pm) hour += 12
    } else if (hour !in 0..23) return null
    return hour * 60 + minute
}

/** One setting: its name on the left, the value on the right; ◀ ▶ change it. */
@Composable
private fun ValueRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    onChange: ((Int) -> Unit)?,
    onClick: () -> Unit
) {
    LiveFocusRow(
        modifier = modifier
            .fillMaxWidth()
            .spokenStep(onChange)
            .onPreviewKeyEvent { e ->
                if (onChange == null || e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key) {
                    Key.DirectionLeft -> { onChange(-1); true }
                    Key.DirectionRight -> { onChange(1); true }
                    else -> false
                }
            },
        onClick = onClick
    ) { f ->
        val arrows = onChange != null && (f || com.nuvio.tv.mobile.rememberIsPhoneDevice())
        LiveText(label, color = focusedTextColor(f).copy(alpha = 0.75f), size = LiveType.Title, modifier = Modifier.width(120.dp))
        LiveText(
            (if (arrows) "◀  " else "") + value + (if (arrows) "  ▶" else ""),
            color = focusedTextColor(f), size = LiveType.Title, weight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f, fill = onChange == null || !com.nuvio.tv.mobile.rememberIsPhoneDevice())
                .then(if (onChange != null) Modifier.mobileStepTap(onChange) else Modifier)
        )
    }
}

/**
 * Picking the channel for a new recording from the Recordings screen: your favorites, then
 * channels you watched recently. Any other channel: long-press it in the guide.
 */
@Composable
internal fun ManualRecordingChannelPicker(
    channels: List<LiveChannel>,
    onPick: (LiveChannel) -> Unit,
    onDismiss: () -> Unit
) {
    val first = remember { FocusRequester() }
    LiveDialog(onDismiss = onDismiss, width = 520.dp) {
        LiveText(stringResource(R.string.iptv_manual_rec_new_recording), size = LiveType.Large, weight = FontWeight.Bold, modifier = Modifier.spokenHeading())
        LiveText(
            stringResource(R.string.iptv_manual_rec_your_favorites_and_recent_channels_for_any_other),
            color = NuvioTheme.colors.TextSecondary, size = LiveType.Body, maxLines = 3
        )
        Spacer(Modifier.height(12.dp))
        if (channels.isEmpty()) {
            LiveText(stringResource(R.string.iptv_manual_rec_no_favorites_or_recent_channels_yet), color = NuvioTheme.colors.TextSecondary)
            Spacer(Modifier.height(8.dp))
            MenuItem(stringResource(R.string.iptv_menu_close), Modifier.focusRequester(first), onDismiss)
        } else {
            LazyColumn(modifier = Modifier.heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(channels, key = { it.key }) { ch ->
                    MenuItem(
                        stringResource(R.string.iptv_manual_recording_channel_label, ch.number, ch.name),
                        if (ch.key == channels.first().key) Modifier.focusRequester(first) else Modifier
                    ) { onPick(ch) }
                }
            }
        }
    }
    LaunchedEffect(Unit) { delay(60); runCatching { first.requestFocus() } }
}
