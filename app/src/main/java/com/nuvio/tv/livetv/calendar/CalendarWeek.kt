package com.nuvio.tv.livetv.calendar

import com.nuvio.tv.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.tv.livetv.ui.LIVE_RED
import com.nuvio.tv.livetv.ui.LiveTag
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

@Composable
internal fun WeekView(
    entries: List<CalendarEntry>,
    use24h: Boolean,
    now: Long,
    firstFocus: FocusRequester,
    reset: Int,
    /** The card to come back to: its week is shown, its day's column scrolled to it. */
    restore: String? = null,
    status: (CalendarEntry) -> CalendarLiveStatus,
    onOpen: (CalendarEntry) -> Unit,
    onOptions: (CalendarEntry) -> Unit
) {
    val today = LocalDate.now()
    // Weeks start on the day they do where you are (Sunday in the US), like Nuvio's month.
    val firstDow = remember { java.time.temporal.WeekFields.of(java.util.Locale.getDefault()).firstDayOfWeek }
    fun weekOf(day: LocalDate) = day.with(java.time.temporal.TemporalAdjusters.previousOrSame(firstDow))
    val thisWeek = weekOf(today)
    val restored = remember { restore?.let { k -> entries.firstOrNull { it.key == k } } }
    // The week you were looking at stays when you go to a game or a show and come back.
    var start by rememberSaveable { mutableStateOf(restored?.let { weekOf(it.day) } ?: thisWeek) }
    val byDay = rememberCalendarWeekDays(entries, start)
    val columnStates = remember {
        List(7) { d ->
            val at = restored?.takeIf { weekOf(it.day) == start && ChronoUnit.DAYS.between(start, it.day).toInt() == d }
                ?.let { r -> byDay[r.day].orEmpty().indexOfFirst { it.key == r.key } }
            LazyListState((at ?: 0).coerceAtLeast(0))
        }
    }
    val prevWeekFocus = remember { FocusRequester() }
    // Back: this week, today.
    LaunchedEffect(reset) {
        if (reset == 0) return@LaunchedEffect
        start = thisWeek
        columnStates.forEach { runCatching { it.scrollToItem(0) } }
        delay(80)
        runCatching { firstFocus.requestFocus() }
    }
    var focusedEntry by remember { mutableStateOf(restored) }
    Column(Modifier.fillMaxSize().padding(start = com.nuvio.tv.mobile.mobileDp(64.dp, 12.dp), end = com.nuvio.tv.mobile.mobileDp(32.dp, 12.dp))) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LiveText(
                start.format(DateTimeFormatter.ofPattern("MMM d")) + " – " + start.plusDays(6).format(DateTimeFormatter.ofPattern("MMM d")),
                size = 20.sp, weight = FontWeight.ExtraBold
            )
            Spacer(Modifier.width(10.dp))
            LiveText(
                when (start) { thisWeek -> stringResource(R.string.iptv_calendar_ui_this_week); thisWeek.plusWeeks(1) -> stringResource(R.string.iptv_calendar_ui_next_week); thisWeek.minusWeeks(1) -> stringResource(R.string.iptv_calendar_ui_last_week); else -> "" },
                size = 13.sp, color = NuvioTheme.colors.TextSecondary
            )
            Spacer(Modifier.weight(1f))
            Pill(stringResource(R.string.iptv_calendar_ui_week_back), false, Modifier.focusRequester(prevWeekFocus)) { start = start.minusWeeks(1) }
            Spacer(Modifier.width(6.dp))
            if (start != thisWeek) {
                // This button goes away once you're on this week: the highlight moves to ‹ Week
                // first instead of being lost.
                Pill(stringResource(R.string.iptv_calendar_ui_this_week), false) { runCatching { prevWeekFocus.requestFocus() }; start = thisWeek }
                Spacer(Modifier.width(6.dp))
            }
            Pill(stringResource(R.string.iptv_calendar_ui_week_forward), false) { start = start.plusWeeks(1) }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (d in 0 until 7) {
                val day = start.plusDays(d.toLong())
                val list = byDay[day].orEmpty()
                val isToday = day == today
                Column(
                    Modifier.weight(1f).fillMaxHeight()
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isToday) NuvioTheme.colors.Secondary.copy(alpha = 0.12f) else Color.Transparent)
                ) {
                    Row(Modifier.padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.Bottom) {
                        LiveText(
                            day.format(DateTimeFormatter.ofPattern("EEE")).uppercase(), size = 12.sp, weight = FontWeight.Bold,
                            color = if (isToday) NuvioTheme.colors.Secondary else NuvioTheme.colors.TextSecondary
                        )
                        Spacer(Modifier.width(5.dp))
                        LiveText(
                            day.dayOfMonth.toString(), size = 16.sp, weight = FontWeight.ExtraBold,
                            color = if (day.isBefore(today)) NuvioTheme.colors.TextSecondary else NuvioTheme.colors.TextPrimary
                        )
                    }
                    if (list.isEmpty()) {
                        LiveText("—", size = 13.sp, color = NuvioTheme.colors.TextSecondary.copy(alpha = 0.5f), modifier = Modifier.padding(horizontal = 8.dp))
                    } else {
                        LazyColumn(
                            // Down at the bottom of a day stays there (no sliding into the next day).
                            modifier = Modifier.keepFocusIn(down = true),
                            state = columnStates[d],
                            contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 40.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            itemsIndexed(list, key = { _, e -> e.key }) { i, e ->
                                MiniCard(
                                    e = e, use24h = use24h, now = now, st = status(e),
                                    modifier = (if (i == 0 && (isToday || (start != thisWeek && d == 0))) Modifier.focusRequester(firstFocus).homeMark() else Modifier).cardFocus(e.key),
                                    onFocus = { focusedEntry = e },
                                    onClick = { onOpen(e) }, onLongClick = { onOptions(e) }
                                )
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        DetailBar(focusedEntry, focusedEntry?.let(status), use24h, now, Modifier.padding(bottom = 10.dp))
    }
}

/**
 * The bar under the week: what the highlighted entry is, when and where, and what OK does.
 * (The columns stay short and readable; the details live here, not in tiny text on each card.)
 */
@Composable
private fun DetailBar(e: CalendarEntry?, st: CalendarLiveStatus?, use24h: Boolean, now: Long, modifier: Modifier = Modifier) {
    val theme = NuvioTheme.colors
    Row(
        modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(12.dp)).background(theme.BackgroundElevated).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (e == null) {
            LiveText(stringResource(R.string.iptv_calendar_highlight_something_to_see_its_details_here), size = 14.sp, color = theme.TextSecondary)
            return@Row
        }
        val airMs = e.airMs
        val onNow = e.live || (airMs != null && now in airMs until airMs + (e.runtimeMin ?: 30) * 60_000L)
        Box(Modifier.size(width = 96.dp, height = 54.dp).clip(RoundedCornerShape(8.dp)).background(theme.BackgroundCard)) {
            if (e.kind == CalendarKind.GAME && e.teams.size == 2) {
                GameArt(e, use24h, big = false, standalone = false, modifier = Modifier.fillMaxSize())
            } else {
                val art = if (e.spoiler) e.background ?: e.poster else e.episodeImage ?: e.background ?: e.poster
                if (art != null) coil3.compose.AsyncImage(model = art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                LiveText(e.title, size = 16.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f, fill = false))
                if (onNow) LiveTag(stringResource(R.string.iptv_gx_tag_live), LIVE_RED, Color.White)
                else e.tags.firstOrNull()?.let { TagChip(it) }
                if (st != null && st != CalendarLiveStatus()) LiveBadges(st, compact = true)
            }
            LiveText(
                listOfNotNull(entryLine(e, use24h, androidx.compose.ui.platform.LocalContext.current), e.runtimeMin?.let { stringResource(R.string.iptv_calendar_minutes, it) }).joinToString(" · "),
                size = 13.sp, color = theme.TextSecondary
            )
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            LiveText(
                when {
                    e.kind == CalendarKind.GAME -> stringResource(R.string.iptv_cx_ok_sports)
                    e.guide != null -> stringResource(R.string.iptv_cx_ok_live)
                    else -> stringResource(R.string.iptv_cx_ok_show)
                },
                size = 12.sp, color = theme.TextSecondary
            )
            LiveText(stringResource(com.nuvio.tv.mobile.touchHint(R.string.iptv_calendar_hold_ok_more_options, R.string.iptv_calendar_hold_more_touch)), size = 12.sp, color = theme.TextSecondary)
        }
    }
}

/** A small card for the week's columns: the picture, then the name and episode. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MiniCard(
    e: CalendarEntry,
    use24h: Boolean,
    now: Long,
    st: CalendarLiveStatus,
    modifier: Modifier,
    onFocus: () -> Unit = {},
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(9.dp)
    val game = e.kind == CalendarKind.GAME && e.teams.size == 2
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Box(
            modifier
                .graphicsLayer { val s = if (focused) FOCUS_SCALE else 1f; scaleX = s; scaleY = s }
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(shape)
                .background(NuvioTheme.colors.BackgroundCard)
                .focusRing(focused, shape)
                .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocus() }
                .combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick, onLongClick = onLongClick)
        ) {
            if (game) {
                GameArt(e, use24h, big = false, modifier = Modifier.fillMaxSize())
            } else {
                val art = if (e.spoiler) e.background ?: e.poster else e.episodeImage ?: e.background ?: e.poster
                if (art != null) coil3.compose.AsyncImage(model = art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            Row(Modifier.align(Alignment.TopStart).padding(5.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                LiveTag(cardTime(e, use24h), Color.Black.copy(alpha = 0.78f), Color.White)
                if (st.recording || st.series) LiveTag("●", LIVE_RED, Color.White)
            }
            val airMs = e.airMs
            if (e.live || (airMs != null && now in airMs until airMs + (e.runtimeMin ?: 30) * 60_000L)) {
                Box(Modifier.align(Alignment.TopEnd).padding(5.dp)) { LiveTag(stringResource(R.string.iptv_gx_tag_live), LIVE_RED, Color.White) }
            }
        }
        LiveText(
            if (game) e.teams.joinToString(" vs ") { it.abbr ?: it.name } else e.title, size = 13.sp, weight = FontWeight.Bold,
            color = NuvioTheme.colors.TextPrimary, marquee = focused
        )
        LiveText(
            when (e.kind) {
                CalendarKind.GAME -> listOfNotNull(e.league, e.note).joinToString(" · ")
                CalendarKind.MOVIE -> e.note ?: stringResource(R.string.iptv_calendar_ui_movie)
                else -> listOfNotNull(e.episodeCode, e.guide?.channelName ?: e.network).joinToString(" · ")
            },
            size = 11.sp, color = NuvioTheme.colors.TextSecondary
        )
    }
}

// -------------------------------------------------------------------- the month
