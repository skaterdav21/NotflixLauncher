package com.nuvio.tv.livetv.sports

import com.nuvio.tv.livetv.mui.MuiGamePanelCard
import com.nuvio.tv.ui.theme.NuvioColors

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.tv.R
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.mobile.mobileTapBeside
import com.nuvio.tv.mobile.mobileTapWithin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.nuvio.tv.livetv.ui.spokenCursor
import com.nuvio.tv.ui.util.spokenHeading

/*
 * The game panel over the video: while a live game plays full screen, its live table, events
 * (goals, cards, substitutions), stats, line-ups and top players, without leaving the game. It
 * slides over the right of the picture; the video keeps playing. Opened from the play bar's Game
 * button or the Games list in Quick Channels (see LiveTvPlayerScreen).
 *
 * Remote: ◀ ▶ between the tabs, ▼ ▲ through the tab (and down to "Open full game page"), OK on
 * that button opens the game's page, Back closes.
 */

/** Tab keys the panel can be opened on. */
internal object GamePanelTab {
    const val TABLE = "table"
    const val EVENTS = "events"
}

/**
 * One tab: [content] is shown whole, [rows] (long lists) a screenful at a time, so only the rows on
 * screen are built.
 */
private class PanelTab(
    val key: String,
    val label: String,
    val rows: (LazyListScope.() -> Unit)? = null,
    val content: @Composable () -> Unit = {}
)

@Composable
internal fun LiveGamePanel(
    game: SportsEvent,
    vm: SportsWatchViewModel,
    background: Color,
    onOpenGamePage: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    /** The channel playing, for the Modern look's "video keeps playing" line. */
    channelName: String = ""
) {
    val settings by vm.settings.collectAsState()
    val events by vm.events.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val league = SportsCatalog.league(game.leagueId)
    val sport = league?.sport
    val latest = rememberUpdatedState(game)

    // The game's details, asked again every 30 seconds while the panel is open (the summary is
    // shared with the game page's, see SportsRepository.summaryFor). With Score Delay on, the
    // details are held back until they're as old as the delay: the tabs show straight away with
    // "catching up" in them ([held]), and the panel looks again as soon as they're due.
    var extras by remember(game.id) { mutableStateOf<GameExtras?>(null) }
    var held by remember(game.id) { mutableStateOf<GameExtras?>(null) }
    var plays by remember(game.id) { mutableStateOf<List<ScoringPlay>>(emptyList()) }
    LaunchedEffect(game.id) {
        while (true) {
            var next = 30_000L
            runCatching { vm.heldExtras(latest.value) }.getOrNull()?.let { h ->
                h.shown?.let { extras = it }
                held = if (h.shown == null && extras == null) h.waiting else null
                if (h.shown == null && h.readyInMs > 0) next = (h.readyInMs + 1_000L).coerceIn(2_000L, 30_000L)
            }
            runCatching { vm.scoringPlays(latest.value) }.getOrNull()?.let { plays = it }
            if (latest.value.state != GameState.LIVE) break
            delay(next)
        }
    }

    // The league table: asked again when a game of the league finishes (so the result is in the
    // table and not only in the live part), and when the copy we have is over ten minutes old.
    var table by remember(game.leagueId) { mutableStateOf<Standings?>(null) }
    val finished = events.count { it.leagueId == game.leagueId && it.state == GameState.POST }
    LaunchedEffect(game.leagueId, finished) {
        if (!SportsLiveTable.supports(sport, StandingsKind.TABLE)) return@LaunchedEffect
        val have = runCatching { vm.table(game.leagueId) }.getOrNull()
        table = have
        if (have != null && System.currentTimeMillis() - have.fetchedAt > 10 * 60_000L) {
            runCatching { vm.table(game.leagueId, force = true) }.getOrNull()?.let { table = it }
        }
    }
    val live = remember(table, events, game) {
        table?.takeIf { SportsLiveTable.supports(sport, it.kind) }?.let { SportsLiveTable.build(it, events, game, context) }
    }

    val home = game.home?.team
    val away = game.away?.team
    // Held back by Score Delay: the tabs this game will have, each saying it's catching up.
    val catchingUp = extras == null && held != null
    val extrasTabs = gameExtrasTabs(game, extras ?: held, settings, inPanel = true)
    val tabs = buildList {
        if (!settings.hideScores && live != null) add(PanelTab(GamePanelTab.TABLE, sportsText(R.string.sportsui_live_table)) { LiveTableView(live, game.leagueId) })
        val moments = extras?.moments.orEmpty()
        val incidents = extras?.incidents.orEmpty()
        if (!settings.hideScores && (moments.isNotEmpty() || incidents.isNotEmpty() || plays.isNotEmpty()))
            add(PanelTab(GamePanelTab.EVENTS, sportsText(R.string.sportsui_events), rows = { eventRows(moments, incidents, plays, home, away) }))
        extrasTabs.forEach { (label, panel) ->
            // The live table already is the table; Events has its own tab here.
            if (panel.key == "table" && live != null || panel.key == "events") return@forEach
            add(PanelTab(panel.key, label) { if (catchingUp) CatchingUp() else panel.content() })
        }
    }

    var tabIndex by remember(game.id) { mutableIntStateOf(0) }
    LaunchedEffect(tabs.size) {
        if (tabIndex > tabs.lastIndex) tabIndex = 0
    }
    val shown = tabs.getOrNull(tabIndex)

    // Where the remote is: the tabs (0), the tab's contents (1), the button under them (2).
    var zone by remember { mutableIntStateOf(0) }
    val list = rememberLazyListState()
    fun scrolls() = list.canScrollForward || list.canScrollBackward
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        for (wait in longArrayOf(40, 120, 300)) { delay(wait); runCatching { focus.requestFocus() } }
    }
    BackHandler { onClose() }

    fun moveTab(by: Int) {
        if (tabs.isEmpty()) return
        val next = (tabIndex + by).coerceIn(0, tabs.lastIndex)
        if (next != tabIndex) { tabIndex = next; scope.launch { list.scrollToItem(0) } }
    }

    val keys = Modifier
            .focusRequester(focus)
            .spokenCursor(if (zone == 2) sportsText(R.string.sportsui_open_full_page) else shown?.label)
            .onPreviewKeyEvent { e ->
                val isOk = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                // The player handles remote Back on preview. Keep BackHandler for system Back.
                if (e.key == Key.Back || e.key == Key.Escape) return@onPreviewKeyEvent false
                if (isOk) {
                    if (e.type == KeyEventType.KeyUp && zone == 2) onOpenGamePage()
                    return@onPreviewKeyEvent true
                }
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent true
                when (e.key) {
                    Key.DirectionLeft -> if (zone != 2) moveTab(-1)
                    Key.DirectionRight -> if (zone != 2) moveTab(1)
                    Key.DirectionDown -> when (zone) {
                        0 -> zone = if (scrolls()) 1 else 2
                        1 -> if (list.canScrollForward) scope.launch { list.animateScrollBy(180f) } else zone = 2
                        else -> Unit
                    }
                    Key.DirectionUp -> when (zone) {
                        2 -> zone = if (scrolls()) 1 else 0
                        1 -> if (list.canScrollBackward) scope.launch { list.animateScrollBy(-180f) } else zone = 0
                        else -> Unit
                    }
                    else -> Unit
                }
                true
            }
            .focusable()

    com.nuvio.tv.livetv.mui.MuiTheme {
        com.nuvio.tv.livetv.mui.MuiScale {
            Box(Modifier.fillMaxSize().mobileTapBeside(onClose)) {
                MuiGamePanelCard(
                    game = game, sport = sport, hideScores = settings.hideScores,
                    tabLabels = tabs.map { it.label }, tabIndex = tabIndex, zone = zone, keys = Modifier.mobileTapWithin().then(keys),
                    channelName = channelName, onTab = { zone = 0; moveTab(it - tabIndex) }, onFullPage = onOpenGamePage,
                    body = {
                        val rows = shown?.rows
                        LazyColumn(state = list, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(4.dp)) {
                            when {
                                rows != null -> rows()
                                shown != null -> item(key = "tab:" + shown.key) { Column(Modifier.fillMaxWidth()) { shown.content() } }
                                extras == null && tabs.isEmpty() -> item(key = "loading") { LiveText(stringResource(R.string.iptv_sports_loading_game_details), color = SportsLook.Dim, size = 13.sp) }
                                else -> item(key = "nothing") { LiveText(stringResource(R.string.iptv_sports_nothing_more_game), color = SportsLook.Dim, size = 13.sp) }
                            }
                        }
                    }
                )
            }
        }
    }
}

// ------------------------------------------------------------------ live table

@Composable
private fun LiveTableView(t: LiveTable, leagueId: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
        LiveText(
            if (t.liveGames > 0) sportsText(R.string.sportsui_if_ended_now, t.title) else t.title,
            color = SportsLook.Dim, size = SportsType.Small, weight = FontWeight.Bold, modifier = Modifier.weight(1f)
        )
        if (t.liveGames > 0) LiveText(sportsText(R.string.sportsui_places_moved), color = SportsLook.Dim, size = SportsType.Small)
    }
    Spacer(Modifier.height(6.dp))
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        LiveText("#", color = SportsLook.Dim, size = SportsType.Tiny, weight = FontWeight.Black, modifier = Modifier.width(24.dp))
        Spacer(Modifier.width(18.dp))
        LiveText(sportsText(R.string.sportsui_col_team), color = SportsLook.Dim, size = SportsType.Tiny, weight = FontWeight.Black, modifier = Modifier.weight(1f))
        listOf("P", "GD", "PTS").forEach {
            LiveText(it, color = SportsLook.Dim, size = SportsType.Tiny, weight = FontWeight.Black, modifier = Modifier.width(38.dp), align = TextAlign.End)
        }
    }
    Spacer(Modifier.height(2.dp))
    t.rows.forEach { r ->
        Row(
            Modifier.fillMaxWidth().height(32.dp).clip(RoundedCornerShape(6.dp))
                .background(if (r.mine) NuvioColors.TextPrimary.copy(alpha = 0.12f) else Color.Transparent),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // The place's zone (Champions League, relegation…) as a thin edge.
            Box(Modifier.width(3.dp).fillMaxHeight().background(r.zone?.let { Color(it.color) } ?: Color.Transparent))
            Spacer(Modifier.width(3.dp))
            LiveText(r.pos.toString(), color = NuvioColors.TextPrimary, size = SportsType.Small, weight = FontWeight.Bold, modifier = Modifier.width(24.dp))
            val (arrow, ink) = when {
                r.move > 0 -> "▲" to SportsLook.Score
                r.move < 0 -> "▼" to SportsLook.Bad
                else -> "–" to SportsLook.Faint
            }
            LiveText(arrow, color = ink, size = SportsType.Tiny, weight = FontWeight.Black, modifier = Modifier.width(18.dp))
            TeamLogo(TeamInfo(leagueId, r.id, r.name, r.name, r.abbr, null, r.color, null, r.logo), 20.dp)
            Spacer(Modifier.width(8.dp))
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                LiveText(r.name, color = NuvioColors.TextPrimary, size = SportsType.Small, weight = if (r.mine) FontWeight.ExtraBold else FontWeight.Medium,
                    modifier = Modifier.weight(1f, fill = false))
                r.liveScore?.let { sc ->
                    Spacer(Modifier.width(6.dp))
                    SportsBadge(sc, SportsLook.Score, SportsLook.Ink)
                }
            }
            LiveText(r.played.toString(), color = SportsLook.Soft, size = SportsType.Small, modifier = Modifier.width(38.dp), align = TextAlign.End)
            LiveText(if (r.goalDiff > 0) "+${r.goalDiff}" else r.goalDiff.toString(), color = SportsLook.Soft, size = SportsType.Small,
                modifier = Modifier.width(38.dp), align = TextAlign.End)
            LiveText(r.points.toString(), color = NuvioColors.TextPrimary, size = SportsType.Small, weight = FontWeight.Black,
                modifier = Modifier.width(38.dp).padding(end = 4.dp), align = TextAlign.End)
        }
    }
}

// ------------------------------------------------------------------ events

@Composable
internal fun EventsView(moments: List<GameMoment>, incidents: List<MatchIncident>, plays: List<ScoringPlay>, home: TeamInfo?, away: TeamInfo?) {
    if (moments.isNotEmpty()) {
        EventsHeading(sportsText(R.string.sportsui_newest_first))
        withExtraMoments(moments, incidents, home?.id).asReversed().forEach { m -> MomentRow(m, if (m.home == true) home else if (m.home == false) away else null) }
        return
    }
    // Hockey, basketball, baseball and the rest: what the feed reports (scores, penalties, subs…).
    if (incidents.isNotEmpty()) {
        EventsHeading(sportsText(R.string.sportsui_newest_first))
        incidents.asReversed().take(MAX_EVENT_ROWS).forEach { i -> IncidentRow(i, teamOf(i, home, away)) }
        return
    }
    // Other sports: the scoring plays (touchdowns, goals, runs…), newest first.
    EventsHeading(sportsText(R.string.sportsui_scoring_newest_first))
    plays.asReversed().forEach { p -> PlayRow(p) }
}

/**
 * The game panel's Events tab as list rows, newest first, the same as [EventsView]. Each row is
 * keyed by its place counted from the oldest, so a refresh that adds new plays only builds those.
 */
private fun LazyListScope.eventRows(moments: List<GameMoment>, incidents: List<MatchIncident>, plays: List<ScoringPlay>, home: TeamInfo?, away: TeamInfo?) {
    if (moments.isNotEmpty()) {
        val rows = withExtraMoments(moments, incidents, home?.id)
        item(key = "ev:head") { EventsHeading(sportsText(R.string.sportsui_newest_first)) }
        items(rows.size, key = { "ev:m" + (rows.size - 1 - it) }) { i ->
            val m = rows[rows.size - 1 - i]
            MomentRow(m, if (m.home == true) home else if (m.home == false) away else null)
        }
        return
    }
    if (incidents.isNotEmpty()) {
        val rows = incidents.takeLast(MAX_EVENT_ROWS)
        item(key = "ev:head") { EventsHeading(sportsText(R.string.sportsui_newest_first)) }
        items(rows.size, key = { "ev:i" + (incidents.size - 1 - it) }) { i -> rows[rows.size - 1 - i].let { IncidentRow(it, teamOf(it, home, away)) } }
        return
    }
    item(key = "ev:head") { EventsHeading(sportsText(R.string.sportsui_scoring_newest_first)) }
    items(plays.size, key = { "ev:p" + (plays.size - 1 - it) }) { i -> PlayRow(plays[plays.size - 1 - i]) }
}

private fun teamOf(i: MatchIncident, home: TeamInfo?, away: TeamInfo?): TeamInfo? =
    when (i.teamId) { null -> null; home?.id -> home; away?.id -> away; else -> null }

@Composable
private fun EventsHeading(text: String) {
    LiveText(text, color = SportsLook.Dim, size = SportsType.Small, weight = FontWeight.Bold, modifier = Modifier.spokenHeading().padding(start = 6.dp, end = 6.dp, bottom = 4.dp))
}

@Composable
private fun PlayRow(p: ScoringPlay) {
    val text = when (p.textCode) {
        "goal" -> stringResource(R.string.iptv_sports_moment_goal)
        "score" -> stringResource(R.string.iptv_sports_play_score)
        else -> p.text
    } + (p.assist?.let { " " + stringResource(R.string.iptv_sports_moment_assist, it) } ?: "") +
        (if (p.unassisted) " " + stringResource(R.string.iptv_sports_moment_unassisted) else "")
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        LiveText(p.clock, color = Color(0xFFC9CCD6), size = 11.sp, weight = FontWeight.Bold, modifier = Modifier.width(74.dp))
        LiveText(p.teamAbbr.orEmpty(), color = Color.White, size = 11.sp, weight = FontWeight.Black, modifier = Modifier.width(44.dp))
        LiveText(text, color = Color.White, size = 12.sp, maxLines = 2, modifier = Modifier.weight(1f))
        if (p.awayScore != null && p.homeScore != null) {
            Spacer(Modifier.width(6.dp))
            LiveText("${p.awayScore}–${p.homeScore}", color = NuvioColors.TextPrimary, size = SportsType.Small, weight = FontWeight.Black)
        }
    }
}

/** A tab held back by Score Delay: its details show once they're as old as the delay. */
@Composable
private fun CatchingUp() {
    LiveText(
        sportsText(R.string.sportsui_catching_up),
        color = SportsLook.Dim, size = SportsType.Body, modifier = Modifier.padding(6.dp)
    )
}

@Composable
private fun MomentRow(m: GameMoment, team: TeamInfo?) {
    if (m.kind == MomentKind.BREAK) {
        val breakText = when (m.breakCode) {
            "halftime" -> stringResource(R.string.iptv_sports_break_halftime)
            "second_half" -> stringResource(R.string.iptv_sports_break_second_half)
            "extra_time" -> stringResource(R.string.iptv_sports_break_extra_time)
            "penalties" -> stringResource(R.string.iptv_sports_break_penalties)
            "full_time" -> stringResource(R.string.iptv_sports_break_full_time)
            else -> m.title
        }
        LiveText(
            breakText.uppercase(), color = SportsLook.Dim, size = 10.sp, weight = FontWeight.Black,
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), align = TextAlign.Center
        )
        return
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
            .background(if (m.kind == MomentKind.GOAL) Color.White.copy(alpha = 0.05f) else Color.Transparent)
            .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LiveText(m.clock, color = Color(0xFFC9CCD6), size = 12.sp, weight = FontWeight.Bold, modifier = Modifier.width(52.dp))
        Box(Modifier.width(46.dp), contentAlignment = Alignment.CenterStart) {
            when (m.kind) {
                MomentKind.GOAL -> SportsBadge(stringResource(R.string.iptv_sports_badge_goal), Color(0xFFE8EEFC), Color(0xFF16243F))
                MomentKind.SUB -> SportsBadge(stringResource(R.string.iptv_sports_badge_sub), Color(0xFF2A3448), Color(0xFFC9D0DC))
                MomentKind.YELLOW -> Box(Modifier.padding(start = 12.dp).size(width = 13.dp, height = 18.dp).clip(RoundedCornerShape(2.dp)).background(Color(0xFFF2C230)))
                MomentKind.RED -> Box(Modifier.padding(start = 12.dp).size(width = 13.dp, height = 18.dp).clip(RoundedCornerShape(2.dp)).background(Color(0xFFE5483C)))
                MomentKind.INJURY -> SportsBadge(stringResource(R.string.iptv_sports_badge_inj), Color(0xFF4A2A2E), Color(0xFFF0B8B8))
                MomentKind.TACTIC -> SportsBadge(stringResource(R.string.iptv_sports_badge_tac), Color(0xFF2A3448), Color(0xFFC9D0DC))
                MomentKind.BREAK -> Unit
            }
        }
        if (team != null) { TeamLogo(team, 20.dp); Spacer(Modifier.width(8.dp)) }
        Column(Modifier.weight(1f)) {
            val title = when (m.titleCode) {
                "goal" -> stringResource(R.string.iptv_sports_moment_goal)
                "substitution" -> stringResource(R.string.iptv_sports_moment_substitution)
                else -> m.title
            }
            LiveText(title, color = Color.White, size = 13.sp, weight = if (m.kind == MomentKind.GOAL) FontWeight.ExtraBold else FontWeight.SemiBold)
            val detail = listOfNotNull(
                if (m.ownGoal) stringResource(R.string.iptv_sports_moment_own_goal) else null,
                m.assist?.let { stringResource(R.string.iptv_sports_moment_assist, it) },
                m.offPlayer?.let { stringResource(R.string.iptv_sports_moment_off, it) },
                m.detail
            ).joinToString(" · ").ifBlank { null }
            detail?.let { LiveText(it, color = SportsLook.Dim, size = 11.sp) }
        }
    }
}

/**
 * Football and rugby: ESPN's key events, plus the injuries and tactical changes only the wider
 * match feed reports, each put in at its minute.
 */
internal fun withExtraMoments(moments: List<GameMoment>, incidents: List<MatchIncident>, homeId: String?): List<GameMoment> {
    val extra = incidents.mapNotNull { i ->
        val kind = when (i.kind) {
            MatchIncidentKind.INJURY -> MomentKind.INJURY
            MatchIncidentKind.TACTICAL_CHANGE -> MomentKind.TACTIC
            else -> return@mapNotNull null
        }
        GameMoment(i.clock, kind, i.teamId?.let { it == homeId }, i.text)
    }
    if (extra.isEmpty()) return moments
    val out = moments.toMutableList()
    for (m in extra) {
        val at = minuteOf(m.clock)
        if (at == null) { out += m; continue }
        val index = out.indexOfFirst { o -> (minuteOf(o.clock) ?: return@indexOfFirst false) > at }
        if (index < 0) out += m else out.add(index, m)
    }
    return out
}

/** "67'" → 67.0, "45'+2'" → 45.02; null when there's no minute (breaks). */
private val MINUTE = Regex("""(\d{1,3})\s*['’]?\s*(?:\+\s*(\d{1,2}))?""")

private fun minuteOf(clock: String): Double? {
    val m = MINUTE.find(clock) ?: return null
    return m.groupValues[1].toDouble() + (m.groupValues[2].toIntOrNull() ?: 0) / 100.0
}

@Composable
private fun IncidentRow(i: MatchIncident, team: TeamInfo?) {
    val scored = i.kind == MatchIncidentKind.SCORE
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
            .background(if (scored) SportsLook.Score.copy(alpha = 0.10f) else Color.Transparent)
            .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LiveText(i.clock, color = SportsLook.Soft, size = SportsType.Small, weight = FontWeight.Bold, maxLines = 1, modifier = Modifier.width(64.dp))
        Box(Modifier.width(46.dp), contentAlignment = Alignment.CenterStart) {
            when (i.kind) {
                MatchIncidentKind.SCORE -> SportsBadge(sportsText(R.string.sportsui_badge_score), SportsLook.Score, SportsLook.Ink)
                MatchIncidentKind.SUBSTITUTION -> SportsBadge(sportsText(R.string.sportsui_badge_sub), SportsLook.QuietBadge, SportsLook.QuietBadgeInk)
                MatchIncidentKind.INJURY -> SportsBadge(sportsText(R.string.sportsui_badge_inj), SportsLook.InjuryBadge, SportsLook.InjuryBadgeInk)
                MatchIncidentKind.TACTICAL_CHANGE -> SportsBadge(sportsText(R.string.sportsui_badge_tac), SportsLook.QuietBadge, SportsLook.QuietBadgeInk)
                MatchIncidentKind.YELLOW_CARD -> Box(Modifier.padding(start = 12.dp).size(width = 13.dp, height = 18.dp).clip(RoundedCornerShape(2.dp)).background(SportsLook.YellowCard))
                MatchIncidentKind.RED_CARD -> Box(Modifier.padding(start = 12.dp).size(width = 13.dp, height = 18.dp).clip(RoundedCornerShape(2.dp)).background(SportsLook.RedCard))
                MatchIncidentKind.CARD -> Box(Modifier.padding(start = 12.dp).size(width = 13.dp, height = 18.dp).clip(RoundedCornerShape(2.dp)).background(SportsLook.OtherCard))
            }
        }
        if (team != null) { TeamLogo(team, 20.dp); Spacer(Modifier.width(8.dp)) }
        else if (i.teamAbbr != null) LiveText(i.teamAbbr, color = NuvioColors.TextPrimary, size = SportsType.Small, weight = FontWeight.Black, modifier = Modifier.width(44.dp))
        LiveText(i.text, color = NuvioColors.TextPrimary, size = SportsType.Small, weight = if (scored) FontWeight.ExtraBold else FontWeight.SemiBold, maxLines = 2, modifier = Modifier.weight(1f))
        if (i.awayScore != null && i.homeScore != null) {
            Spacer(Modifier.width(6.dp))
            LiveText("${i.awayScore}–${i.homeScore}", color = NuvioColors.TextPrimary, size = SportsType.Small, weight = FontWeight.Black)
        }
    }
}

// Basketball feeds list every basket; the panel shows the latest ones.
private const val MAX_EVENT_ROWS = 60
