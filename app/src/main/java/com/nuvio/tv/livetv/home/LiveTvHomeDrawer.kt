package com.nuvio.tv.livetv.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import com.nuvio.tv.R
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.mobile.mobileTap
import com.nuvio.tv.ui.screens.home.HERO_SLIDE_MS
import com.nuvio.tv.ui.screens.home.HeroLanding
import com.nuvio.tv.ui.screens.home.HomeTopBarFocus
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.tryRequestFocus
import kotlinx.coroutines.flow.first

private const val OPEN_MS = 280
private const val CLOSE_MS = 220

/** Where a closed row waits: off the page, so a phone's touches never land on it. */
private const val PARKED_Y = -100_000

/**
 * The Live TV row on Home, tucked away above the first row (Continue Watching) until Up is pressed there.
 *
 * It is a drawer beside the page's list, not a row in it: always built at its full size, it never scrolls away,
 * changes the list's height, or has to be waited for. It is open or closed, and every way in or out is a key
 * press handled in one place, in the same frame:
 *  - Up from the row under it: [openFromBelow].
 *  - Down: the highlight goes to that row. The page's rows getting the highlight, however it got there, closes it.
 *  - Up: on to whatever is above (see [LiveTvHomeDrawerHost]). The top bar and the side menu leave it open, so
 *    coming back from them returns to the channel you were on ([focusIfOpen]).
 */
object LiveTvHomeDrawer {
    var open by mutableStateOf(false)
        private set

    /** There is a row to open (it is turned on and has channels): the hint pill shows. */
    var available by mutableStateOf(false)
        internal set

    /** The row's height: Home's full-screen hero moves up by it. */
    var heightPx by mutableIntStateOf(0)
        internal set

    /** Nuvio's update banner is showing above the page (set by MainActivity): Up from the row goes to it. */
    var updateBannerShown by mutableStateOf(false)

    /** Puts the highlight on the row: its first channel, or the one last highlighted. Set by the row itself. */
    internal var focusRow: ((fromStart: Boolean) -> Boolean)? = null

    /** Up from the row under the drawer: opens it with the highlight on its first channel. False when there is none. */
    fun openFromBelow(): Boolean {
        if (!available) return false
        open = true // first: a closed row's cards can't take the highlight
        if (focusRow?.invoke(true) == true) return true
        open = false
        return false
    }

    /** Back from the top bar or the side menu: true when the drawer was left open and took the highlight. */
    fun focusIfOpen(): Boolean = open && focusRow?.invoke(false) == true

    /** Phone: a tap on the hint opens it (nothing takes a highlight by touch). */
    internal fun openByTouch() { open = available }

    fun close() { open = false }
}

/** On the row right under the drawer: Up opens it. */
fun Modifier.upOpensLiveTvDrawer(enabled: () -> Boolean): Modifier = onPreviewKeyEvent {
    it.type == KeyEventType.KeyDown && it.key == Key.DirectionUp && enabled() && LiveTvHomeDrawer.openFromBelow()
}

/** Marks the top row's title: the "Live TV ▲" hint goes right after it. */
val LocalLiveTvHintHere = staticCompositionLocalOf { false }

/**
 * The hint next to the top row's title (or in its place when titles are off): a small pill
 * saying Live TV is one press of Up away. Shown while the drawer is closed.
 */
@Composable
fun LiveTvHomeHint(modifier: Modifier = Modifier) {
    if (!LocalLiveTvHintHere.current) return
    AnimatedVisibility(
        visible = LiveTvHomeDrawer.available && !LiveTvHomeDrawer.open,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier
    ) {
        val shape = RoundedCornerShape(50)
        Row(
            modifier = Modifier
                .padding(start = 12.dp)
                .mobileTap(onClick = { LiveTvHomeDrawer.openByTouch() }) // A phone has no Up key
                .clip(shape)
                .background(NuvioTheme.colors.TextPrimary.copy(alpha = 0.10f))
                .border(1.dp, NuvioTheme.colors.TextPrimary.copy(alpha = 0.18f), shape)
                .padding(start = 8.dp, end = 9.dp, top = 3.dp, bottom = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(Color(0xFFE24B4A))) // theme-check: ok: the "live" red dot
            Spacer(Modifier.width(6.dp))
            LiveText(stringResource(R.string.iptv_home_row_live_tv), size = MaterialTheme.typography.labelMedium.fontSize, weight = FontWeight.Medium, color = NuvioTheme.colors.TextPrimary)
            Spacer(Modifier.width(4.dp))
            Icon(
                Icons.Default.KeyboardArrowUp, contentDescription = null,
                tint = NuvioTheme.colors.TextSecondary, modifier = Modifier.size(14.dp)
            )
        }
    }
}

/**
 * A Home page's list with the Live TV drawer over it. Opening slides the row under the drawer ([anchorTop]) and
 * everything below it down by the drawer's height; what is above that row stays put. The slide is drawing only:
 * the list is never scrolled, measured or recomposed for it.
 *
 * @param enabled the drawer belongs on this page ([rememberLiveTvHomeRowOn]).
 * @param anchorTop the top of the row it opens above, in px from the top of the list; null while it is off screen.
 * @param rowAbove whether the list has something focusable above that row (a hero, or rows moved over it).
 * @param focusRows puts the highlight back on the list, on the row it was last on.
 * @param row the drawer's content.
 * @param rows the page's list, which must apply the modifier it is given first.
 */
@Composable
fun LiveTvHomeDrawerHost(
    enabled: Boolean,
    anchorTop: () -> Int?,
    rowAbove: () -> Boolean,
    focusRows: () -> Boolean,
    modifier: Modifier = Modifier,
    row: @Composable () -> Unit,
    rows: @Composable (Modifier) -> Unit
) {
    val drawer = LiveTvHomeDrawer
    val open = enabled && drawer.open
    val progress = animateFloatAsState(
        targetValue = if (open) 1f else 0f,
        // With the full-screen hero the whole page slides: one movement.
        animationSpec = tween(if (HeroLanding.attached) HERO_SLIDE_MS else if (open) OPEN_MS else CLOSE_MS),
        label = "liveTvDrawer" // theme-check: ok: animation debug label, not shown
    )
    val latestAnchorTop by rememberUpdatedState(anchorTop)
    val latestFocusRows by rememberUpdatedState(focusRows)
    val focusManager = LocalFocusManager.current
    val moving by remember { derivedStateOf { progress.value > 0f } }

    Box(modifier = modifier) {
        rows(
            Modifier
                .onFocusChanged { if (it.hasFocus) drawer.close() }
                .slidDownFrom({ latestAnchorTop() ?: 0 }) { progress.value * drawerPush(drawer.heightPx, latestAnchorTop()) }
        )
        if (enabled) {
            Box(
                modifier = Modifier
                    .onSizeChanged { drawer.heightPx = it.height }
                    .offset { IntOffset(0, if (open || moving) (latestAnchorTop() ?: 0).coerceAtLeast(0) else PARKED_Y) }
                    .graphicsLayer { alpha = progress.value }
                    .onPreviewKeyEvent { event ->
                        when {
                            event.type != KeyEventType.KeyDown -> false
                            event.key == Key.DirectionDown -> { latestFocusRows(); true }
                            event.key == Key.DirectionUp -> {
                                // A held Up stops here instead of running on into the top bar.
                                event.nativeKeyEvent.repeatCount > 0 || leaveUpward(rowAbove(), latestFocusRows, focusManager)
                            }
                            else -> false
                        }
                    }
            ) { row() }
            DisposableEffect(Unit) { onDispose { drawer.close() } }
            // Scrolled away under it (touch): nothing left to be above of.
            LaunchedEffect(open) {
                if (!open) return@LaunchedEffect
                snapshotFlow { latestAnchorTop() }.first { it == null }
                drawer.close()
            }
        }
    }
}

/**
 * Up from the drawer: the list's own row or hero above it, the full-screen hero, an update banner, or the top bar.
 * True when the press was handled; the banner is left to the ordinary "move up".
 */
private fun leaveUpward(rowAbove: Boolean, focusRows: () -> Boolean, focusManager: FocusManager): Boolean {
    when {
        // From the row under the drawer the list knows its own way up, and scrolls there.
        rowAbove -> if (focusRows()) focusManager.moveFocus(FocusDirection.Up)
        HeroLanding.focusHero() -> Unit
        LiveTvHomeDrawer.updateBannerShown -> return false
        HomeTopBarFocus.attached -> HomeTopBarFocus.requester.tryRequestFocus()
    }
    return true
}

/** How far the rows move for a drawer of [height] px: more when the row under it starts above the page's top edge. */
internal fun drawerPush(height: Int, anchorTop: Int?): Int = height - (anchorTop ?: 0).coerceAtMost(0)

/**
 * Draws everything from [top] down [by] px lower and leaves what is above [top] where it is. The whole list is
 * moved, so touches still land on what they show, and the part above is drawn back in its place.
 */
private fun Modifier.slidDownFrom(top: () -> Int, by: () -> Float): Modifier = this
    .clipToBounds()
    .graphicsLayer { translationY = by() }
    .drawWithContent {
        val shift = by()
        if (shift <= 0f) {
            drawContent()
        } else {
            val edge = top().coerceAtLeast(0).toFloat()
            clipRect(top = edge) { this@drawWithContent.drawContent() }
            if (edge > 0f) {
                translate(top = -shift) { clipRect(bottom = edge) { this@drawWithContent.drawContent() } }
            }
        }
    }
