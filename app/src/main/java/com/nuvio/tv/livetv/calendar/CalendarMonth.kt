package com.nuvio.tv.livetv.calendar

import com.nuvio.tv.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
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
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/** Nuvio's month: day cells this wide apart, small posters this size stacked in them. */
private val CELL_GAP = 6.dp
private val ART_W = 16.dp
private val ART_H = 24.dp
private val ART_STEP = 11.dp
private val PANEL_W = 340.dp

/**
 * The month (Nuvio's Calendar layout): the month's days as a grid on the left, each with small
 * pictures of what's out that day (and dots for what's in your guide, recording or set to remind
 * you), and the highlighted day's list on the right. OK on a day goes to its list; Left from the
 * list goes back to the day.
 */
@Composable
internal fun MonthView(
    entries: List<CalendarEntry>,
    use24h: Boolean,
    now: Long,
    firstFocus: FocusRequester,
    reset: Int,
    /** The card (or day) to come back to: its month and day are shown again. */
    restore: String? = null,
    status: (CalendarEntry) -> CalendarLiveStatus,
    onOpen: (CalendarEntry) -> Unit,
    onOptions: (CalendarEntry) -> Unit
) {
    val today = LocalDate.now()
    val locale = remember { java.util.Locale.getDefault() }
    val firstDow = remember(locale) { java.time.temporal.WeekFields.of(locale).firstDayOfWeek }
    val restoredDay = remember {
        restore?.let { k ->
            entries.firstOrNull { it.key == k }?.day
                ?: k.takeIf { it.startsWith("day|") }?.let { runCatching { LocalDate.parse(it.removePrefix("day|")) }.getOrNull() }
        }
    }
    // The month and day you were on stay when you go to a game or a show and come back.
    var shown by rememberSaveable { mutableStateOf(restoredDay?.let { YearMonth.from(it) } ?: YearMonth.now()) }
    var selected by rememberSaveable { mutableStateOf(restoredDay ?: today) }
    val cellFocus = remember { HashMap<LocalDate, FocusRequester>() }
    fun cell(day: LocalDate) = cellFocus.getOrPut(day) { FocusRequester() }
    val panelFocus = remember { FocusRequester() }
    var pendingFocus by remember { mutableStateOf<LocalDate?>(null) }
    // Back: this month, today.
    LaunchedEffect(reset) {
        if (reset == 0) return@LaunchedEffect
        shown = YearMonth.now()
        selected = today
        delay(80)
        runCatching { firstFocus.requestFocus() }
    }
    LaunchedEffect(pendingFocus, shown) {
        val d = pendingFocus ?: return@LaunchedEffect
        delay(60)
        runCatching { cell(d).requestFocus() }
        pendingFocus = null
    }
    val byDay = remember(entries) {
        // Shows and movies first in each day, then games.
        entries.distinctBy { it.key }.groupBy { it.day }.mapValues { (_, l) -> l.sortedBy { it.kind == CalendarKind.GAME } }
    }
    fun showMonth(m: YearMonth, focus: LocalDate?) {
        shown = m
        selected = focus ?: if (m == YearMonth.now()) today else m.atDay(1)
        pendingFocus = focus
    }
    val list = byDay[selected].orEmpty()
    val next = remember(byDay, selected) { byDay.keys.filter { it.isAfter(selected) }.minOrNull() }
    Row(
        Modifier.fillMaxSize().padding(start = 56.dp, end = 32.dp, bottom = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Column(Modifier.weight(1f).fillMaxHeight()) {
            // ‹ December 2026 ›                                  Today
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Pill("‹", false) { showMonth(shown.minusMonths(1), null) }
                LiveText(
                    shown.format(DateTimeFormatter.ofPattern("MMMM yyyy", locale)), size = 18.sp, weight = FontWeight.SemiBold,
                    align = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.widthIn(min = 180.dp).padding(horizontal = 8.dp)
                )
                Pill("›", false) { showMonth(shown.plusMonths(1), null) }
                Spacer(Modifier.weight(1f))
                Pill(stringResource(R.string.iptv_calendar_ui_today), false) { showMonth(YearMonth.now(), today) }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CELL_GAP)) {
                for (d in 0 until 7) {
                    LiveText(
                        firstDow.plus(d.toLong()).getDisplayName(java.time.format.TextStyle.SHORT, locale).uppercase(locale),
                        size = 10.sp, weight = FontWeight.SemiBold, color = NuvioTheme.colors.TextSecondary,
                        modifier = Modifier.weight(1f).padding(start = 4.dp)
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            // Always six weeks, like Nuvio's (the grid doesn't jump in size between months).
            val firstDay = shown.atDay(1)
            val start = firstDay.minusDays(((firstDay.dayOfWeek.value - firstDow.value + 7) % 7).toLong())
            // Coming into the days from above (the filters or the month buttons) lands on the day
            // you were on (or today / the 1st), not whichever day sits under the button: that
            // could be a faded day from the month before, which would switch the month.
            Column(
                Modifier.weight(1f).fillMaxWidth()
                    .focusProperties {
                        onEnter = {
                            if (requestedFocusDirection != FocusDirection.Enter) {
                                val target = when {
                                    YearMonth.from(selected) == shown -> selected
                                    shown == YearMonth.now() -> today
                                    else -> shown.atDay(1)
                                }
                                runCatching { cell(target).requestFocus(FocusDirection.Enter) }
                            }
                        }
                    }
                    .focusGroup(),
                verticalArrangement = Arrangement.spacedBy(CELL_GAP)
            ) {
                for (w in 0 until 6) {
                    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CELL_GAP)) {
                        for (d in 0 until 7) {
                            val day = start.plusDays((w * 7 + d).toLong())
                            val dayList = byDay[day].orEmpty()
                            DayCell(
                                day = day,
                                inMonth = day.month == shown.month,
                                today = day == today,
                                selected = day == selected,
                                entries = dayList,
                                statuses = { dayList.map(status) },
                                modifier = Modifier.weight(1f).fillMaxHeight()
                                    .focusRequester(cell(day))
                                    .then(if (day == today && shown == YearMonth.now()) Modifier.focusRequester(firstFocus).homeMark() else Modifier)
                                    .cardFocus(dayKey(day)),
                                onFocus = {
                                    selected = day
                                    // A day from the month before or after: that month comes up.
                                    if (day.month != shown.month) showMonth(YearMonth.from(day), day)
                                },
                                onClick = { if (dayList.isNotEmpty()) runCatching { panelFocus.requestFocus() } }
                            )
                        }
                    }
                }
            }
        }
        DayPanel(
            day = selected,
            today = today,
            entries = list,
            next = next,
            use24h = use24h,
            now = now,
            firstFocus = panelFocus,
            status = status,
            onBackToGrid = { runCatching { cell(selected).requestFocus() } },
            onJump = { d -> if (YearMonth.from(d) == shown) { selected = d; runCatching { cell(d).requestFocus() } } else showMonth(YearMonth.from(d), d) },
            onOpen = onOpen,
            onOptions = onOptions,
            modifier = Modifier.width(PANEL_W).fillMaxHeight()
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DayCell(
    day: LocalDate,
    inMonth: Boolean,
    today: Boolean,
    selected: Boolean,
    entries: List<CalendarEntry>,
    statuses: () -> List<CalendarLiveStatus>,
    modifier: Modifier,
    onFocus: () -> Unit,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val theme = NuvioTheme.colors
    val accent = NuvioTheme.focusRing.solidColor
    val shape = RoundedCornerShape(10.dp)
    val bg = when {
        focused -> theme.FocusBackground
        !inMonth -> Color.Transparent
        entries.isNotEmpty() -> theme.BackgroundCard
        else -> theme.BackgroundCard.copy(alpha = 0.45f)
    }
    val st = statuses()
    val inGuide = entries.any { it.guide != null }
    val recording = st.any { it.recording || it.series }
    val reminder = st.any { it.reminder || it.waitRecord || it.waitRemind }
    Box(
        modifier
            .graphicsLayer { val s = if (focused) 1.06f else 1f; scaleX = s; scaleY = s }
            .clip(shape)
            .background(bg)
            .border(
                when { focused -> 2.dp; selected -> 1.5.dp; else -> 0.dp },
                when { focused -> NuvioTheme.colors.FocusRing; selected -> accent.copy(alpha = 0.7f); else -> Color.Transparent },
                shape
            )
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocus() }
            .combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(5.dp)
    ) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (inMonth) 1f else 0.4f }) {
            // The day; today in a filled circle in the theme's accent.
            if (today) {
                Box(Modifier.size(22.dp).clip(RoundedCornerShape(50)).background(accent), contentAlignment = Alignment.Center) {
                    LiveText(day.dayOfMonth.toString(), size = 11.sp, weight = FontWeight.Bold, color = theme.Background)
                }
            } else {
                LiveText(
                    day.dayOfMonth.toString(), size = 12.sp,
                    weight = if (entries.isNotEmpty()) FontWeight.Bold else FontWeight.Medium,
                    color = if (entries.isNotEmpty()) theme.TextPrimary else theme.TextSecondary,
                    modifier = Modifier.padding(start = 2.dp)
                )
            }
            // In your guide · recording · reminder.
            Row(Modifier.align(Alignment.TopEnd).padding(top = 3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                if (inGuide) Box(Modifier.size(6.dp).clip(RoundedCornerShape(50)).background(theme.Secondary))
                if (recording) Box(Modifier.size(6.dp).clip(RoundedCornerShape(50)).background(LIVE_RED))
                if (reminder) Box(Modifier.size(6.dp).clip(RoundedCornerShape(50)).border(1.5.dp, Color(0xFFFFD27A), RoundedCornerShape(50)))
            }
            if (entries.isNotEmpty()) ArtStack(entries, Modifier.align(Alignment.BottomStart))
        }
    }
}

/** Up to three small pictures of a day's releases stacked side by side (a game: its two colours), then "+2". */
@Composable
private fun ArtStack(entries: List<CalendarEntry>, modifier: Modifier = Modifier) {
    val shown = entries.take(3)
    val more = entries.size - shown.size
    val shape = RoundedCornerShape(3.dp)
    val outline = NuvioTheme.colors.Background
    Row(modifier, verticalAlignment = Alignment.Bottom) {
        Box(Modifier.width(ART_W + ART_STEP * (shown.size - 1)).height(ART_H)) {
            shown.forEachIndexed { i, e ->
                Box(
                    Modifier.offset(x = ART_STEP * i).size(ART_W, ART_H).clip(shape)
                        .background(NuvioTheme.colors.BackgroundElevated).border(1.dp, outline, shape)
                ) {
                    if (e.kind == CalendarKind.GAME && e.teams.size == 2) {
                        Column(Modifier.fillMaxSize()) {
                            e.teams.forEach { t ->
                                Box(Modifier.weight(1f).fillMaxWidth().background(t.color?.let { Color(it).copy(alpha = 1f) } ?: NoTeamColor))
                            }
                        }
                    } else {
                        val art = if (e.spoiler) e.poster ?: e.background else e.poster ?: e.background ?: e.episodeImage
                        if (art != null) coil3.compose.AsyncImage(model = art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }
        if (more > 0) LiveText("+$more", size = 10.sp, color = NuvioTheme.colors.TextSecondary, modifier = Modifier.padding(start = 3.dp))
    }
}

/**
 * The highlighted day's list, to the right of the month: the date, how many, and each release as a
 * row (picture, name, episode, and what it is to Live TV). Left goes back to the day in the grid.
 */
@Composable
private fun DayPanel(
    day: LocalDate,
    today: LocalDate,
    entries: List<CalendarEntry>,
    next: LocalDate?,
    use24h: Boolean,
    now: Long,
    firstFocus: FocusRequester,
    status: (CalendarEntry) -> CalendarLiveStatus,
    onBackToGrid: () -> Unit,
    onJump: (LocalDate) -> Unit,
    onOpen: (CalendarEntry) -> Unit,
    onOptions: (CalendarEntry) -> Unit,
    modifier: Modifier = Modifier
) {
    val theme = NuvioTheme.colors
    val locale = java.util.Locale.getDefault()
    val listState = remember(day) { LazyListState() }
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(theme.BackgroundCard.copy(alpha = 0.6f))
            .padding(14.dp)
            .onPreviewKeyEvent { k ->
                if (k.nativeKeyEvent.keyCode != android.view.KeyEvent.KEYCODE_DPAD_LEFT) return@onPreviewKeyEvent false
                if (k.type == KeyEventType.KeyUp) onBackToGrid()
                true
            }
    ) {
        LiveText(day.format(DateTimeFormatter.ofPattern("EEEE, MMMM d", locale)), size = 17.sp, weight = FontWeight.SemiBold)
        val count = if (entries.isEmpty()) stringResource(R.string.iptv_calendar_ui_nothing_on_day)
            else androidx.compose.ui.res.pluralStringResource(R.plurals.iptv_calendar_ui_on_your_calendar, entries.size, entries.size)
        LiveText(
            when (ChronoUnit.DAYS.between(today, day)) {
                0L -> stringResource(R.string.iptv_calendar_ui_day_count, stringResource(R.string.iptv_calendar_day_today), count)
                1L -> stringResource(R.string.iptv_calendar_ui_day_count, stringResource(R.string.iptv_calendar_day_tomorrow), count)
                -1L -> stringResource(R.string.iptv_calendar_ui_day_count, stringResource(R.string.iptv_calendar_day_yesterday), count)
                else -> count
            },
            size = 12.sp, color = if (day == today) NuvioTheme.focusRing.solidColor else theme.TextSecondary
        )
        Spacer(Modifier.height(10.dp))
        if (entries.isEmpty()) {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                LiveText(stringResource(R.string.iptv_calendar_nothing_airing), size = 14.sp, color = theme.TextSecondary)
                if (next != null) {
                    Spacer(Modifier.height(14.dp))
                    Pill(stringResource(R.string.calendar_next_airing, next.format(DateTimeFormatter.ofPattern(if (next.year == today.year) "EEE MMM d" else "EEE MMM d yyyy", locale))), false,
                        Modifier.focusRequester(firstFocus)) { onJump(next) }
                }
            }
        } else {
            LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxSize()) {
                itemsIndexed(entries, key = { _, e -> e.key }) { i, e ->
                    PanelRow(
                        e = e, use24h = use24h, now = now, st = status(e),
                        modifier = (if (i == 0) Modifier.focusRequester(firstFocus) else Modifier).cardFocus(e.key),
                        onClick = { onOpen(e) }, onLongClick = { onOptions(e) }
                    )
                }
            }
        }
    }
}

/** A row in the day's list: picture, name, the episode (or league, or release), then its tags and Live TV marks. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PanelRow(
    e: CalendarEntry,
    use24h: Boolean,
    now: Long,
    st: CalendarLiveStatus,
    modifier: Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val theme = NuvioTheme.colors
    val shape = RoundedCornerShape(10.dp)
    val airMs = e.airMs
    val onNow = e.live || (airMs != null && now in airMs until airMs + (e.runtimeMin ?: 30) * 60_000L)
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (focused) theme.FocusBackground else Color.Transparent)
            .focusRing(focused, shape)
            .onFocusChanged { focused = it.isFocused }
            .combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick, onLongClick = onLongClick)
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(Modifier.width(96.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(6.dp)).background(theme.BackgroundElevated)) {
            if (e.kind == CalendarKind.GAME && e.teams.size == 2) {
                GameArt(e, use24h, big = false, standalone = false, modifier = Modifier.fillMaxSize())
            } else {
                val art = if (e.spoiler) e.background ?: e.poster else e.episodeImage ?: e.background ?: e.poster
                if (art != null) coil3.compose.AsyncImage(model = art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            LiveText(
                if (e.kind == CalendarKind.GAME && e.teams.size == 2) e.teams.joinToString(" vs ") { it.name } else e.title,
                size = 13.sp, weight = FontWeight.SemiBold, marquee = focused
            )
            LiveText(
                when (e.kind) {
                    CalendarKind.GAME -> listOfNotNull(e.note ?: e.league, cardTime(e, use24h), e.score).joinToString(" · ")
                    CalendarKind.MOVIE -> listOfNotNull(cardTime(e, use24h), e.note).joinToString(" · ")
                    else -> listOfNotNull(
                        e.episodeCode, seasonDrop(e), if (e.spoiler) null else e.episodeTitle,
                        cardTime(e, use24h).takeIf { airMs != null || e.streaming }
                    ).joinToString(" · ")
                },
                size = 11.sp, color = theme.TextSecondary, marquee = focused
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (onNow) LiveTag(stringResource(R.string.iptv_gx_tag_live), LIVE_RED, Color.White)
                e.tags.firstOrNull { it != CalendarTag.ON_TV }?.let { TagChip(it) }
                (e.guide?.channelName)?.let { LiveTag(stringResource(R.string.iptv_calendar_on_my_tv, it).uppercase().take(26), theme.Secondary.copy(alpha = 0.22f), theme.TextPrimary) }
                if (st != CalendarLiveStatus()) LiveBadges(st, compact = true)
            }
        }
    }
}

// -------------------------------------------------------------------- posters (Airing Today, Following)
