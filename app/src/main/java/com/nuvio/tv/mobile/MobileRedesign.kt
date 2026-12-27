package com.nuvio.tv.mobile

import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.LocalConfiguration
import com.nuvio.tv.livetv.sports.SportsLaunch
import com.nuvio.tv.livetv.ui.ModernLook
import kotlin.math.abs

/*
 * The redesigned pages (`livetv/mui`) are drawn for a TV's width. A phone held sideways gets them, with its finger
 * doing what the remote does; held upright it gets the same pages with what sits side by side put one under the other
 * ([RedesignedPage]). Only Live TV has a page of its own there (the guide's list), on the same view model.
 */

/** Live TV: whether the redesigned page is the one to draw: always on a TV, sideways only on a phone. */
@Composable
internal fun redesignedPage(): Boolean {
    val wanted = ModernLook.on && !rememberIsMobileView()
    // Turning moves all the pages to the other layout ([rememberPhonePages]), and moving a redesigned page crashed
    // ("LayoutNode should be attached to an owner"). So only the phone's own page is ever moved: sideways, the
    // redesigned one comes after the move; upright, it goes first and [rememberUprightLayout] follows.
    return if (rememberIsPhoneDevice()) rememberOnLate(wanted, MOVE_FRAMES) else wanted
}

/** Whether the pages go in the upright phone's layout, with the bottom bar. */
@Composable
internal fun rememberUprightLayout(): Boolean {
    val upright = rememberIsMobileView()
    if (!rememberIsPhoneDevice()) return upright
    // A moment late both ways: the redesigned pages have gone by then.
    var layout by remember { mutableStateOf(upright) }
    LaunchedEffect(upright) {
        if (layout != upright) repeat(2) { withFrameNanos {} }
        layout = upright
    }
    return layout
}

/**
 * A redesigned page whichever way a phone is held (all but Live TV, which has its own upright). It can't be moved to the
 * other layout (see [redesignedPage]), so it is away while the phone turns, and what it remembers (the tab, the day) is
 * kept meanwhile.
 */
@Composable
internal fun RedesignedPage(key: String, page: @Composable () -> Unit) {
    val kept = rememberSaveableStateHolder()
    if (rememberTurnDone()) kept.SaveableStateProvider(key) { page() }
}

/** [RedesignedPage] for Sports, which also goes on with the game that was open. */
@Composable
internal fun SportsPageHolder(page: @Composable () -> Unit) {
    MobileSportsTurn.Carry(rememberTurnDone())
    RedesignedPage("sports", page)
}

/** False from the moment a phone is turned until its pages have moved to the other layout. */
@Composable
private fun rememberTurnDone(): Boolean {
    if (!rememberIsPhoneDevice()) return true
    val view = rememberIsMobileView()
    var laidOut by remember { mutableStateOf(view) }
    LaunchedEffect(view) {
        if (laidOut != view) repeat(MOVE_FRAMES) { withFrameNanos {} }
        laidOut = view
    }
    return laidOut == view
}

/** [on], but it turns on only [frames] later, once what goes with it has been drawn; off is at once. */
@Composable
private fun rememberOnLate(on: Boolean, frames: Int): Boolean {
    var late by remember { mutableStateOf(on) }
    LaunchedEffect(on) {
        if (on) repeat(frames) { withFrameNanos {} }
        late = on
    }
    return on && late
}

/**
 * Phone: while the screen is turning, the page of the way it was held is laid out once in the new shape, cramped or cut
 * off, before the page for the new way takes over. Nothing is drawn until the page and the screen agree again.
 */
@Composable
internal fun Modifier.hiddenWhileTurning(): Modifier {
    if (!rememberIsPhoneDevice()) return this
    val screen = LocalConfiguration.current
    val madeFor = screen.screenWidthDp * screen.densityDpi / 160f
    // The page for the new way comes a moment after the turn ([rememberOnLate]); the old one isn't shown in between.
    var settled by remember { mutableStateOf(screen.orientation) }
    LaunchedEffect(screen.orientation) {
        if (settled != screen.orientation) repeat(TURN_FRAMES) { withFrameNanos {} }
        settled = screen.orientation
    }
    return drawWithContent { if (settled == screen.orientation && abs(size.width - madeFor) < madeFor * TURNED) drawContent() }
}

/** A turn changes the width by far more than this; a cutout or a system bar by less. */
private const val TURNED = 0.25f
private const val TURN_FRAMES = 6

/** The pages have moved by then ([rememberUprightLayout] waits 2). */
private const val MOVE_FRAMES = 4

/** Smaller than this and the redesign's text and buttons are too small for a phone. */
private const val SIDEWAYS_MIN = 0.72f
private const val UPRIGHT = 0.88f

/**
 * How big the redesign is drawn on a phone; null on a TV, which fits the whole design. Fitted to its height too, as
 * on a TV, a sideways phone's text was about half its size: only the width counts there, and the pages scroll.
 */
@Composable
internal fun mobileMuiFactor(widthDp: Float, designWidthDp: Float): Float? = when {
    !rememberIsCompact() -> null
    rememberIsMobileView() -> UPRIGHT
    else -> (widthDp / designWidthDp).coerceIn(SIDEWAYS_MIN, 1f)
}

/** The game open on the Sports page, for the page drawn after the phone is turned. */
internal object MobileSportsTurn {
    private var open: String? = null
    private var from: SportsLaunch.Origin? = null

    /** The page says which game it has open; leaving the page forgets it. */
    @Composable
    fun Opened(eventId: String?, origin: SportsLaunch.Origin?) {
        if (!rememberIsPhoneDevice()) return
        SideEffect {
            open = eventId
            from = origin
        }
    }

    /** Call where the page is drawn or not: after a turn, the page about to be drawn opens on that game. */
    @Composable
    fun Carry(shown: Boolean) {
        val phone = rememberIsPhoneDevice()
        val drawn = remember { booleanArrayOf(shown) }
        remember(shown) {
            if (drawn[0] != shown) {
                drawn[0] = shown
                if (phone) open?.let { SportsLaunch.openEvent(it, from) }
            }
            true
        }
    }
}
