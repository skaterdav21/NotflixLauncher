@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.record

import com.nuvio.tv.ui.util.spokenHeading
import coil3.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import com.nuvio.tv.livetv.mui.muiGlowRoom
import com.nuvio.tv.livetv.mui.muiGlowPadding
import com.nuvio.tv.livetv.mui.MuiText
import com.nuvio.tv.livetv.mui.MuiLogo
import com.nuvio.tv.livetv.mui.MuiFocusBox
import com.nuvio.tv.livetv.mui.Mui
import com.nuvio.tv.ui.components.skinCard
import com.nuvio.tv.ui.components.pageCardShape
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.nuvio.tv.R
import com.nuvio.tv.ui.util.datePattern
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.map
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
        Modifier.fillMaxSize().muiGlowRoom(),
        state = listState,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = muiGlowPadding(bottom = 40.dp)
    ) {
        days.forEachIndexed { d, (dayStart, list) ->
            item(key = "day:$dayStart") {
                MuiText(
                    dayHeading(androidx.compose.ui.platform.LocalContext.current, dayStart), size = 16, strong = true,
                    modifier = Modifier.spokenHeading().padding(start = 2.dp, top = if (d == 0) 0.dp else 10.dp, bottom = 2.dp),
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
                                // On the first day Left leaves the list: that opens the side menu.
                                Key.DirectionLeft -> if (d > 0) { jumpTo(d - 1); true } else false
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
    val shape = pageCardShape(14.dp)
    MuiFocusBox(
        modifier.fillMaxWidth().onPreviewKeyEvent { e ->
            if (e.type == KeyEventType.KeyDown && e.key == Key.Menu) { onClick(); true } else false
        },
        shape = shape, row = true, onLong = onClick, onClick = onClick,
    ) { focused ->
        Row(
            Modifier.fillMaxWidth().skinCard(shape, if (focused) Color.Transparent else Mui.Card).padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(Modifier.width(48.dp).height(72.dp).clip(RoundedCornerShape(NuvioTheme.radii.sm)).background(Mui.LogoBg), contentAlignment = Alignment.Center) {
                if (poster != null) AsyncImage(model = poster, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                else MuiLogo(s.channel.logo, height = 28.dp, name = s.channel.name)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                MuiText(listOfNotNull(s.title, s.episode).joinToString(" · "), size = 16, strong = true, marquee = focused)
                MuiText("$times · $channel", size = 13, color = Mui.Text.copy(alpha = 0.9f))
                note?.let { MuiText(it, size = 12, color = Mui.Dim) }
            }
            if (ruleBadge != null) Box(Modifier.skinCard(RoundedCornerShape(NuvioTheme.radii.xs), Mui.Raised).padding(horizontal = 7.dp, vertical = 3.dp)) {
                MuiText(ruleBadge, size = 11, strong = true)
            }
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
    val date = SimpleDateFormat(datePattern("EEEdMMM"), Locale.getDefault()).format(Date(noon))
    return when (dayOffset(noon)) {
        0L -> c.getString(R.string.iptv_recui_today_date, date)
        1L -> c.getString(R.string.iptv_recui_tomorrow_date, date)
        else -> SimpleDateFormat(datePattern("EEEEdMMM"), Locale.getDefault()).format(Date(noon))
    }
}
