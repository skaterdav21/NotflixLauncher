package com.nuvio.tv.ui.screens.home

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.livetv.sports.GameState
import com.nuvio.tv.livetv.sports.SportsEvent
import com.nuvio.tv.livetv.sports.SportsFollows
import com.nuvio.tv.livetv.sports.SportsRepository
import com.nuvio.tv.livetv.sports.TeamLogo
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Launcher: your followed teams' score in Home's top bar, in Now Playing's spot (HomeTopBarPlayingSlot). A live game
 * (several rotate), otherwise yesterday's or today's final, or a game later today. OK opens the game in Sports;
 * holding OK hides it.
 */

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface HomeSportsEntryPoint {
    fun sportsRepository(): SportsRepository
}

/** The Settings → Launcher switches (both on by default) and the games dismissed with a held OK. */
object HomeSportsScores {
    private const val PREFS = "launcher_home_sports"
    private const val KEY_ON = "card_on_home"
    private const val KEY_DISMISSED = "dismissed"
    private const val KEY_QUIET_WATCHED = "no_alerts_watching"
    private const val KEEP_DISMISSED = 40

    @Volatile private var loaded = false
    private val _on = MutableStateFlow(true)
    private val _dismissed = MutableStateFlow<List<String>>(emptyList())
    private val _quietWatched = MutableStateFlow(true)

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun load(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val p = prefs(context)
            _on.value = p.getBoolean(KEY_ON, true)
            _quietWatched.value = p.getBoolean(KEY_QUIET_WATCHED, true)
            _dismissed.value = p.getString(KEY_DISMISSED, "").orEmpty().split(',').filter { it.isNotBlank() }
            loaded = true
        }
    }

    fun enabled(context: Context): StateFlow<Boolean> { load(context); return _on.asStateFlow() }

    fun setEnabled(context: Context, on: Boolean) {
        load(context)
        _on.value = on
        prefs(context).edit().putBoolean(KEY_ON, on).apply()
    }

    /** No scoring alert for the game on the Live TV channel playing (LauncherWatchedGameAlerts). */
    fun quietWatched(context: Context): StateFlow<Boolean> { load(context); return _quietWatched.asStateFlow() }

    fun setQuietWatched(context: Context, on: Boolean) {
        load(context)
        _quietWatched.value = on
        prefs(context).edit().putBoolean(KEY_QUIET_WATCHED, on).apply()
    }

    internal fun dismissed(context: Context): StateFlow<List<String>> { load(context); return _dismissed.asStateFlow() }

    internal fun dismiss(context: Context, eventId: String) {
        load(context)
        val list = (_dismissed.value - eventId + eventId).takeLast(KEEP_DISMISSED)
        _dismissed.value = list
        prefs(context).edit().putString(KEY_DISMISSED, list.joinToString(",")).apply()
    }
}

/** The key a held OK hides: the game in its current state, so a hidden upcoming game still shows once it's live. */
internal fun homeDismissKey(ev: SportsEvent) = "${ev.id}:${ev.state.name}"

/**
 * Live games of a followed team (newest first). Otherwise one game: a final from yesterday or today, or (once that's
 * hidden) a game later today. Nothing further back or ahead, so the spot stays clear most of the time.
 * Team games only: two sides.
 */
internal fun pickHomeGames(
    events: List<SportsEvent>,
    follows: SportsFollows,
    dismissed: Collection<String>,
    now: Long = System.currentTimeMillis()
): List<SportsEvent> {
    val mine = events.filter { ev ->
        ev.away != null && ev.home != null && (ev.state == GameState.LIVE || homeDismissKey(ev) !in dismissed) &&
            ev.sides.any { follows.followsTeam(ev.leagueId, it.team.id) }
    }
    val live = mine.filter { it.state == GameState.LIVE }.sortedByDescending { it.startMs }
    if (live.isNotEmpty()) return live
    val today = dayStart(now, 0)
    val lastFinal = mine.filter { it.state == GameState.POST && it.hasScore && it.startMs >= dayStart(now, -1) && it.startMs < dayStart(now, 1) }
        .maxByOrNull { it.startMs }
    val laterToday = mine.filter { it.state == GameState.PRE && it.startMs >= today && it.startMs < dayStart(now, 1) }
        .minByOrNull { it.startMs }
    return listOfNotNull(lastFinal ?: laterToday)
}

/** Midnight (local time) [days] from the day of [now]. */
private fun dayStart(now: Long, days: Int): Long = java.util.Calendar.getInstance().apply {
    timeInMillis = now
    set(java.util.Calendar.HOUR_OF_DAY, 0)
    set(java.util.Calendar.MINUTE, 0)
    set(java.util.Calendar.SECOND, 0)
    set(java.util.Calendar.MILLISECOND, 0)
    add(java.util.Calendar.DAY_OF_YEAR, days)
}.timeInMillis

/** Whether Home's sports card is on screen: Sports' own scoring alerts then stay hidden (LauncherWatchedGameAlerts). */
internal object HomeSportsTicker {
    val showing = kotlinx.coroutines.flow.MutableStateFlow(false)
}

/** A goal on a live card: which game, whether the away side scored, its score before, and when (ms). */
internal class HomeGoal(val gameId: String, val away: Boolean, val from: String, val atMs: Long, val followedScorer: String? = null)

/** What the card shows now, a count that goes up when a live game's score changes (that game then shows), and that goal. */
internal class HomeSportsState(val game: SportsEvent?, val scoreChanges: Int, val goal: HomeGoal?)

@Composable
internal fun rememberHomeSportsState(): HomeSportsState {
    val context = LocalContext.current
    val repo = remember {
        EntryPointAccessors.fromApplication(context.applicationContext, HomeSportsEntryPoint::class.java).sportsRepository()
    }
    val on by remember { HomeSportsScores.enabled(context) }.collectAsStateWithLifecycle()
    val dismissed by remember { HomeSportsScores.dismissed(context) }.collectAsStateWithLifecycle()
    val events by repo.events.collectAsStateWithLifecycle()
    val follows by repo.follows.collectAsStateWithLifecycle()
    // Which day it is, so yesterday's final drops off after midnight even with no new scores.
    var day by remember { mutableIntStateOf(java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_YEAR)) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            day = java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_YEAR)
        }
    }
    // Sports' Hide Scores (watching later) leaves only games still to come. Score Delay is already in repo.events.
    val hideScores by remember { repo.settings.map { it.hideScores } }.collectAsStateWithLifecycle(false)
    val games = remember(on, events, follows, dismissed, day, hideScores) {
        if (!on || follows.teams.isEmpty()) emptyList()
        else pickHomeGames(if (hideScores) events.filter { it.state == GameState.PRE } else events, follows, dismissed)
    }

    // Several live games take turns.
    var index by remember { mutableIntStateOf(0) }
    LaunchedEffect(games.map { it.id }) {
        index = 0
        while (games.size > 1) {
            delay(ROTATE_MS)
            index = (index + 1) % games.size
        }
    }

    // A live score change: count it and put that game on the card.
    var changes by remember { mutableIntStateOf(0) }
    var goal by remember { mutableStateOf<HomeGoal?>(null) }
    val lastScores = remember { HashMap<String, Pair<String?, String?>>() }
    LaunchedEffect(games) {
        for ((i, g) in games.withIndex()) {
            if (g.state != GameState.LIVE) continue
            val now = g.away?.score to g.home?.score
            val before = lastScores.put(g.id, now)
            if (before != null && before != now) {
                index = i
                changes++
                val away = before.first != now.first
                val scorer = (if (away) g.away else g.home)?.team
                val followed = scorer?.takeIf { follows.followsTeam(g.leagueId, it.id) }?.name
                goal = HomeGoal(g.id, away, (if (away) before.first else before.second).orEmpty(), System.currentTimeMillis(), followed)
            }
        }
    }

    // Scores update every 10 s instead of 30 s while a live game is on the card and Home is on screen.
    if (games.any { it.state == GameState.LIVE }) {
        LifecycleStartEffect(repo) {
            repo.setViewing(true)
            onStopOrDispose { repo.setViewing(false) }
        }
    }
    return HomeSportsState(games.getOrNull(index.coerceIn(0, (games.size - 1).coerceAtLeast(0))), changes, goal)
}

private const val ROTATE_MS = 8_000L

/**
 * The card: both teams' logos, names (small, grey) and scores, and Live with the clock (red) or Final. A fresh [goal]
 * for this game lights the card with a yellow glow, and the scorer's figure grows, rolls up to the new score and settles.
 */
@Composable
internal fun HomeSportsCardBody(
    ev: SportsEvent,
    focusRequester: FocusRequester,
    goal: HomeGoal?,
    onOpen: () -> Unit,
    onDismiss: () -> Unit
) {
    val away = ev.away ?: return
    val home = ev.home ?: return
    val live = ev.state == GameState.LIVE
    val fresh = goal?.takeIf { it.gameId == ev.id && live && System.currentTimeMillis() - it.atMs < GOAL_FRESH_MS }
    val glow = remember(fresh) { Animatable(0f) }
    val pop = remember(fresh) { Animatable(0f) }
    val roll = remember(fresh) { Animatable(if (fresh == null) 1f else 0f) }
    val banner = remember(fresh) { Animatable(0f) }
    LaunchedEffect(fresh) {
        if (fresh == null) return@LaunchedEffect
        delay(GOAL_DELAY_MS) // let the card land first
        launch { glow.animateTo(1f, tween(350)) }
        // Your team: "SABRES SCORE!" slides down over the card and back up, then the score rolls.
        if (fresh.followedScorer != null) {
            banner.animateTo(1f, tween(250))
            delay(1_300)
            banner.animateTo(0f, tween(250))
        }
        pop.animateTo(1f, tween(300))
        roll.animateTo(1f, tween(400))
        delay(150)
        pop.animateTo(0f, tween(400))
        delay(400)
        glow.animateTo(0f, tween(800))
    }
    val shape = RoundedCornerShape(10.dp)
    Box(contentAlignment = Alignment.Center) {
        Row(
            modifier = Modifier
                .height(36.dp)
                .drawBehind {
                    val g = glow.value
                    if (g <= 0f) return@drawBehind
                    // A soft glow: a few widening, fading outlines round the card.
                    for ((i, a) in GLOW_ALPHAS.withIndex()) {
                        val o = (2 + i * 3).dp.toPx()
                        drawRoundRect(
                            color = GoalYellow.copy(alpha = a * g),
                            topLeft = Offset(-o, -o),
                            size = Size(size.width + 2 * o, size.height + 2 * o),
                            cornerRadius = CornerRadius(10.dp.toPx() + o),
                            style = Stroke(width = 3.dp.toPx())
                        )
                    }
                }
                .clip(shape)
                .background(Color.Black.copy(alpha = 0.35f))
                .border(BorderStroke(1.dp, lerp(Color.White.copy(alpha = 0.12f), GoalYellow.copy(alpha = 0.75f), glow.value)), shape)
                .padding(3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            NowPlayingCardButton(
                onClick = onOpen,
                onLongClick = onDismiss,
                modifier = Modifier.fillMaxHeight().focusRequester(focusRequester)
            ) {
                Row(
                    modifier = Modifier.fillMaxHeight().padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val upcoming = ev.state == GameState.PRE
                    val ended = ev.state == GameState.POST
                    TeamLogo(away.team, 20.dp)
                    TeamScore(
                        abbr = away.team.abbr, score = away.score.takeUnless { upcoming }, scoreFirst = false,
                        lose = ended && home.winner && !away.winner,
                        rollFrom = fresh?.takeIf { it.away }?.from, pop = pop.value, roll = roll.value, glow = glow.value
                    )
                    Text(if (upcoming) "@" else "–", color = Color.White.copy(alpha = 0.5f), fontSize = 13.sp)
                    TeamScore(
                        abbr = home.team.abbr, score = home.score.takeUnless { upcoming }, scoreFirst = true,
                        lose = ended && away.winner && !home.winner,
                        rollFrom = fresh?.takeUnless { it.away }?.from, pop = pop.value, roll = roll.value, glow = glow.value
                    )
                    TeamLogo(home.team, 20.dp)
                    Text(
                        text = if (upcoming) {
                            startText(LocalContext.current, ev)
                        } else if (live) {
                            listOfNotNull(stringResource(R.string.launcher_home_sports_live), ev.status?.takeIf { it.isNotBlank() })
                                .joinToString(" · ")
                        } else {
                            ev.status?.takeIf { it.isNotBlank() } ?: stringResource(R.string.launcher_home_sports_final)
                        },
                        color = if (live) Color(0xFFFF5A5A) else Color.White.copy(alpha = 0.7f),
                        fontSize = 11.sp,
                        style = androidx.tv.material3.LocalTextStyle.current.copy(shadow = topBarTextStyle().shadow), // reads on bright art, like the clock
                        maxLines = 1,
                        modifier = Modifier.padding(start = 2.dp)
                    )
                }
            }
        }
        val scorer = fresh?.followedScorer
        if (scorer != null && banner.value > 0f) {
            Box(
                modifier = Modifier
                    .height(18.dp)
                    .graphicsLayer { alpha = banner.value; translationY = -(1f - banner.value) * size.height }
                    .background(GoalYellow, RoundedCornerShape(9.dp))
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    stringResource(R.string.launcher_home_sports_team_scores, scorer.uppercase()),
                    color = Color(0xFF0B0C10),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.04.em,
                    maxLines = 1
                )
            }
        }
    }
}

private val GoalYellow = Color(0xFFFFD54A)
private val GLOW_ALPHAS = floatArrayOf(0.45f, 0.25f, 0.12f, 0.05f)
private const val GOAL_DELAY_MS = 450L
private const val GOAL_FRESH_MS = 4_000L

/** The start time ("7:00 PM"): upcoming games on the card are always today. */
private fun startText(context: Context, ev: SportsEvent): String =
    if (!ev.hasTime) "" else android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(ev.startMs))

/** A team's name (small, grey) and score (larger, white), the score after the name for the away side. */
@Composable
private fun TeamScore(abbr: String, score: String?, scoreFirst: Boolean, lose: Boolean, rollFrom: String?, pop: Float, roll: Float, glow: Float) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        val name = @Composable {
            // Nudged down so its capitals sit centred on the larger figures beside it.
            Text(abbr, color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.04.em, maxLines = 1, modifier = Modifier.offset(y = 1.dp))
        }
        if (!scoreFirst) name()
        if (score != null) {
            val color = lerp(if (lose) Color.White.copy(alpha = 0.72f) else Color.White, GoalYellow, if (rollFrom != null) 0.7f * glow else 0f)
            val weight = if (lose) FontWeight.SemiBold else FontWeight.Bold
            val p = if (rollFrom != null) pop else 0f
            Box(Modifier.graphicsLayer { scaleX = 1f + 0.32f * p; scaleY = 1f + 0.32f * p }.clipToBounds()) {
                if (rollFrom != null && roll < 1f) {
                    Text(rollFrom, color = color, fontSize = 14.sp, fontWeight = weight, maxLines = 1, modifier = Modifier.graphicsLayer { translationY = -roll * size.height })
                    Text(score, color = color, fontSize = 14.sp, fontWeight = weight, maxLines = 1, modifier = Modifier.graphicsLayer { translationY = (1f - roll) * size.height })
                } else {
                    Text(score, color = color, fontSize = 14.sp, fontWeight = weight, maxLines = 1)
                }
            }
        }
        if (scoreFirst) name()
    }
}
