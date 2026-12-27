package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.ui.theme.NuvioTheme
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import com.nuvio.tv.core.media.NowPlaying
import com.nuvio.tv.livetv.sports.GameState
import com.nuvio.tv.livetv.sports.SportsEvent
import kotlinx.coroutines.delay

/**
 * The top bar's first spot holds Now Playing and the followed teams' score (HomeSportsCard) like a small
 * vertical carousel. With only one of them it simply shows. With both, the one that started last shows (a game going
 * live, or music starting), the other behind a small arrow. Up on Now Playing pushes it up out of the spot and rolls the score in from below (with a down arrow), Down rolls them back. A live score
 * change brings the score in for a few seconds, unless the remote is on this spot. Several live games cross-fade; a
 * final or game to come hidden with a held OK shrinks and fades away at once; live games can't be hidden.
 */
@Composable
fun HomeTopBarPlayingSlot() {
    val context = LocalContext.current
    val sports = rememberHomeSportsState()
    val cardOn by remember { com.nuvio.tv.launcher.LauncherNowPlayingSettings.cardOnHome(context) }.collectAsStateWithLifecycle()
    val playing by NowPlaying.card.collectAsStateWithLifecycle()
    val nowShown = playing != null && cardOn
    val openGame = com.nuvio.tv.livetv.home.LocalLiveTvHomeActions.current.openGame

    var upShown by remember { mutableStateOf(false) }
    var flashing by remember { mutableStateOf(false) }
    var slotFocused by remember { mutableStateOf(false) }
    // After a held OK hides a game, it stays (invisible, holding the remote) until OK is let go, and that release is
    // swallowed: otherwise it would press what's next, like Now Playing's song button.
    var releasing by remember { mutableStateOf(false) }
    // Just let go after hiding a game: what goes shrinks and fades instead of rolling.
    var justHid by remember { mutableStateOf(false) }
    LaunchedEffect(justHid) {
        if (justHid) {
            delay(700)
            justHid = false
        }
    }
    var lastGame by remember { mutableStateOf<SportsEvent?>(null) }
    LaunchedEffect(sports.game, releasing) { if (sports.game != null && !releasing) lastGame = sports.game }

    LaunchedEffect(sports.scoreChanges) {
        if (sports.scoreChanges == 0 || slotFocused) return@LaunchedEffect
        flashing = true
        delay(FLASH_MS)
        flashing = false
    }
    LaunchedEffect(releasing) {
        if (releasing) {
            delay(8_000) // safety: never keep the card for good
            releasing = false
        }
    }
    val game = if (releasing) lastGame else sports.game
    LaunchedEffect(game == null) { if (game == null) upShown = false }
    // Whatever started last takes the spot: a game going live (or already live) shows over Now Playing, and music
    // starting during a live game brings Now Playing back. Up/Down still switch.
    val live = sports.game?.state == GameState.LIVE
    LaunchedEffect(live) { upShown = live }
    val musicOn = playing != null
    var musicWasOn by remember { mutableStateOf(musicOn) }
    LaunchedEffect(musicOn) {
        if (musicOn && !musicWasOn) upShown = false
        musicWasOn = musicOn
    }
    val showSports = game != null && (!nowShown || upShown || flashing)
    // While the card is on Home, Sports' own scoring alerts stay hidden there: the card shows the goal itself.
    LifecycleStartEffect(game != null) {
        HomeSportsTicker.showing.value = game != null
        onStopOrDispose { HomeSportsTicker.showing.value = false }
    }

    val sportsFocus = remember { FocusRequester() }
    val playingFocus = remember { FocusRequester() }
    // The remote stays on this spot when it switches.
    LaunchedEffect(showSports) {
        if (!slotFocused) return@LaunchedEffect
        withFrameNanos { }
        runCatching { if (showSports) sportsFocus.requestFocus() else playingFocus.requestFocus() }
    }
    // Live games taking turns: the remote moves to the game fading in.
    LaunchedEffect(game?.id) {
        if (!slotFocused || !showSports) return@LaunchedEffect
        withFrameNanos { }
        runCatching { sportsFocus.requestFocus() }
    }

    Box(
        modifier = Modifier
            .onFocusChanged { slotFocused = it.hasFocus }
            .onPreviewKeyEvent { event ->
                val ok = event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter
                if (releasing && ok && event.type == KeyEventType.KeyUp) {
                    releasing = false
                    justHid = true
                    return@onPreviewKeyEvent true // the release of the hold presses nothing
                }
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when {
                    event.key == Key.DirectionUp && nowShown && game != null && !showSports -> { upShown = true; true }
                    event.key == Key.DirectionDown && nowShown && showSports -> { upShown = false; flashing = false; true }
                    else -> false
                }
            }
    ) {
        val transition = updateTransition(showSports, label = "topBarPlayingSlot")
        transition.AnimatedContent(
            // Clipped top and bottom only while it rolls, from its first frame (isRunning turns on a frame late, which
            // showed the incoming card outside the spot for a frame), so the goal glow can spill out at rest.
            modifier = Modifier.drawWithContent {
                if (transition.currentState == transition.targetState && !transition.isRunning) {
                    drawContent()
                } else {
                    clipRect(left = -size.width, right = size.width * 2, top = 0f, bottom = size.height) { this@drawWithContent.drawContent() }
                }
            },
            transitionSpec = {
                // Carousel: the score rolls in from below as Now Playing is pushed up, and back again.
                val dir = if (targetState) 1 else -1
                val change = if (justHid) {
                    hideTransform()
                } else {
                    (slideInVertically(tween(ROLL_MS)) { dir * it } + fadeIn(tween(ROLL_MS), initialAlpha = 0.5f))
                        .togetherWith(slideOutVertically(tween(ROLL_MS)) { -dir * it } + fadeOut(tween(ROLL_MS), targetAlpha = 0.5f))
                }
                change.using(SizeTransform(clip = false))
            },
            contentAlignment = Alignment.CenterEnd
        ) { sportsShown ->
            val shown = (if (releasing) null else sports.game) ?: lastGame
            if (sportsShown && shown != null) {
                AnimatedContent(
                    targetState = shown,
                    contentKey = { it.id },
                    transitionSpec = {
                        (if (justHid) hideTransform() else fadeIn(tween(450)).togetherWith(fadeOut(tween(450))))
                            .using(SizeTransform(clip = false))
                    },
                    contentAlignment = Alignment.CenterEnd,
                    label = "topBarSportsGame"
                ) { ev ->
                    // A hidden game shrinks and fades at once; it stays (invisible, keeping the remote) until OK is let go.
                    val gone by animateFloatAsState(if (releasing && ev.id == lastGame?.id) 0f else 1f, tween(320), label = "homeSportsHide")
                    Box(Modifier.graphicsLayer { alpha = gone; scaleX = 0.86f + 0.14f * gone; scaleY = scaleX }) {
                        HomeSportsCardBody(
                            ev = ev,
                            focusRequester = sportsFocus,
                            goal = sports.goal,
                            onOpen = { openGame(ev.id) },
                            // Live games stay, like music: only finals and games to come can be hidden.
                            onDismiss = {
                                if (ev.state != GameState.LIVE) {
                                    releasing = true
                                    upShown = false
                                    HomeSportsScores.dismiss(context, homeDismissKey(ev))
                                }
                            }
                        )
                    }
                }
            } else {
                HomeNowPlayingCard(focusRequester = playingFocus)
            }
        }
        // Which way the other card is: a small arrow above Now Playing, below the score.
        if (nowShown && game != null) {
            Icon(
                imageVector = if (showSports) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowUp,
                contentDescription = null,
                tint = NuvioTheme.skin.overlayInk.copy(alpha = 0.55f),
                modifier = Modifier
                    .size(14.dp)
                    .align(if (showSports) Alignment.BottomCenter else Alignment.TopCenter)
                    .offset(y = if (showSports) 13.dp else (-13).dp)
            )
        }
    }
}

private const val FLASH_MS = 6_000L
private const val ROLL_MS = 340

/** After a hidden game (already shrunk and faded while OK was held): what's next fades in. */
private fun hideTransform() =
    (fadeIn(tween(300)) + scaleIn(tween(300), initialScale = 0.96f)).togetherWith(fadeOut(tween(1)))
