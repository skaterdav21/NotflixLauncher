@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.record

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.map
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.livetv.ui.liveCorner
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Scheduled: a heading for each day ("Today · Sat 21 Nov"), then that day's shows in time order.
 * Left and Right jump to the previous or next day.
 */
@Composable
internal fun ScheduledByDay(
    schedules: List<RecordingSchedule>,
    posterOf: (RecordingSchedule) -> String?,
    channelLine: (RecordingSchedule) -> String,
    noteOf: (RecordingSchedule) -> String?,
    badgeOf: (RecordingSchedule) -> String?,
    use24h: Boolean,
    firstModifier: Modifier,
    onClick: (RecordingSchedule) -> Unit
) {
    val days = remember(schedules) {
        schedules.sortedBy { it.startMs }.groupBy { dayStartOf(it.startMs) }.toList()
    }
    // Where each day's heading sits in the list, and the highlight for its first show.
    val headerIndex = remember(days) {
        var i = 0
        days.map { (_, list) -> i.also { i += 1 + list.size } }
    }
    val dayReqs = remember(days.size) { List(days.size) { FocusRequester() } }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val time = remember(use24h) { SimpleDateFormat(if (use24h) "HH:mm" else "h:mm a", Locale.getDefault()) }
    fun jumpTo(day: Int) {
        if (day !in days.indices) return
        scope.launch {
            runCatching { listState.animateScrollToItem(headerIndex[day]) }
            kotlinx.coroutines.delay(60)
            runCatching { dayReqs[day].requestFocus() }
        }
    }
    LazyColumn(
        state = listState,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(top = 4.dp, bottom = 40.dp)
    ) {
        days.forEachIndexed { d, (dayStart, list) ->
            item(key = "day:$dayStart") {
                LiveText(
                    dayHeading(androidx.compose.ui.platform.LocalContext.current, dayStart),
                    size = 15.sp,
                    weight = FontWeight.Bold,
                    color = NuvioTheme.colors.TextSecondary,
                    modifier = Modifier.padding(top = if (d == 0) 0.dp else 14.dp, bottom = 2.dp)
                )
            }
            items(list, key = { it.id }) { s ->
                val isFirstOfDay = s.id == list.first().id
                ScheduleRow(
                    s = s,
                    poster = posterOf(s),
                    times = time.format(Date(s.startMs)) + " – " + time.format(Date(s.stopMs)),
                    channel = channelLine(s),
                    note = noteOf(s),
                    ruleBadge = badgeOf(s),
                    modifier = Modifier
                        .then(if (isFirstOfDay) Modifier.focusRequester(dayReqs[d]) else Modifier)
                        .then(if (d == 0 && isFirstOfDay) firstModifier else Modifier)
                        .onPreviewKeyEvent { e ->
                            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (e.key) {
                                Key.DirectionRight -> { jumpTo(d + 1); true }
                                Key.DirectionLeft -> { jumpTo(d - 1); true }
                                else -> false
                            }
                        },
                    onClick = { onClick(s) }
                )
            }
        }
    }
}

/** One show set to record: poster, title, time, channel, and rule badge when applicable. */
@Composable
private fun ScheduleRow(
    s: RecordingSchedule,
    poster: String?,
    times: String,
    channel: String,
    note: String?,
    ruleBadge: String?,
    modifier: Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val colors = NuvioTheme.colors
    val shape = RoundedCornerShape(liveCorner())
    val (bg, ring) = cardColors(focused)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bg)
            .border(2.dp, ring, shape)
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.Menu) { onClick(); true } else false
            }
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
                onLongClick = onClick
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PosterThumb(poster, s.channel.logo, "", Modifier.width(44.dp).aspectRatio(2f / 3f))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            LiveText(s.title + (s.episode?.let { "  ·  $it" } ?: ""), size = 16.sp, weight = FontWeight.SemiBold, marquee = focused)
            LiveText("$times · $channel", size = 13.sp, color = colors.TextSecondary)
            note?.let { LiveText(it, size = 12.sp, color = colors.TextTertiary) }
        }
        if (ruleBadge != null) {
            Spacer(Modifier.width(12.dp))
            Box(
                Modifier.clip(RoundedCornerShape(50)).background(colors.Secondary.copy(alpha = 0.16f))
                    .padding(horizontal = 10.dp, vertical = 3.dp)
            ) { LiveText(ruleBadge, size = 12.sp, weight = FontWeight.SemiBold, color = colors.TextSecondary) }
        }
    }
}

/** Midnight (local time) of the day [ms] falls on. */
private fun dayStartOf(ms: Long): Long = java.util.Calendar.getInstance().apply {
    timeInMillis = ms
    set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
    set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
}.timeInMillis

/** "Today · Sat 21 Nov", "Tomorrow · Sun 22 Nov", else "Friday 27 Nov". */
private fun dayHeading(c: android.content.Context, dayStart: Long): String {
    val noon = dayStart + 12 * 3_600_000L
    val date = SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(Date(noon))
    return when (dayOffset(noon)) {
        0L -> c.getString(R.string.iptv_recui_today_date, date)
        1L -> c.getString(R.string.iptv_recui_tomorrow_date, date)
        else -> SimpleDateFormat("EEEE d MMM", Locale.getDefault()).format(Date(noon))
    }
}
