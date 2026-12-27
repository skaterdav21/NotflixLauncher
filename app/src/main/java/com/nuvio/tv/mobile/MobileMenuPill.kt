package com.nuvio.tv.mobile

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.IntState
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.nuvio.tv.livetv.mui.MuiChrome
import com.nuvio.tv.livetv.mui.NavChrome
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlin.math.roundToInt

/**
 * A phone or tablet held sideways always has the floating pill to tap for the side menu, whatever the menu's settings:
 * a swipe from the edge is Android's Back there, and the older menu closes as soon as the highlight, which touch never
 * gives it, is gone. Upright there is the bottom bar.
 */
@Composable
internal fun rememberMenuPillAlways(): Boolean = rememberIsPhoneDevice() && !rememberUprightLayout()

/** Whether the menu's pill shows on this page at all ([mobilePage]): the one of the page before is still there while they swap. */
internal val LocalPageHasPill = compositionLocalOf { true }

/** The menu's pill is on this page: always on a phone or tablet held sideways, on a TV with Modern Sidebar on. */
@Composable
private fun rememberPillHere(): Boolean = (rememberMenuPillAlways() || MuiChrome.reserveNavPill) && LocalPageHasPill.current

/** Where the Back button beside the menu's pill ends, in px from the screen's start; 0 without one ([mobilePage]). */
internal val LocalBackBesidePill = compositionLocalOf<IntState?> { null }

/** The Back button of a page opened from another one, beside the menu's pill; the page's top row starts after [end]. */
@Composable
internal fun Modifier.backBesidePill(end: MutableIntState): Modifier {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    DisposableEffect(end) { onDispose { end.intValue = 0 } }
    return besideMenuPill(0.dp, gap = 0.dp).onGloballyPositioned { end.intValue = it.startInRoot(rtl) + it.size.width }
}

/** How far this is from the side of the screen that lines start on. */
private fun LayoutCoordinates.startInRoot(rtl: Boolean): Int {
    val x = positionInRoot().x.roundToInt()
    return if (rtl) findRootCoordinates().size.width - x - size.width else x
}

/**
 * A page's top row where the menu's pill shows: it starts after the menu's pill and its middle is level with the
 * pill's, as on Music and Live TV. What comes under the row starts below the pill. [top]: how far down the page the row is
 * without it. The pill's size is kept while the menu is open, so the row doesn't move under it.
 */
@Composable
internal fun Modifier.besideMenuPill(top: Dp, gap: Dp = NuvioTheme.spacing.sm): Modifier {
    if (!rememberPillHere()) return this
    val pill = remember { IntArray(3) } // Its end, middle and bottom
    val back = LocalBackBesidePill.current
    var rowStart by remember { mutableIntStateOf(0) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    return this
        .onGloballyPositioned { rowStart = it.startInRoot(rtl) }
        .layout { measurable, constraints ->
            val end = NavChrome.pillEndPx.intValue
            val middle = NavChrome.pillCenterYPx.intValue
            val bottom = NavChrome.pillBottomPx.intValue
            if (end > 0) { pill[0] = end; pill[1] = middle; pill[2] = bottom }
            val inset = maxOf(pill[0], back?.intValue ?: 0) + gap.roundToPx() - rowStart
            if (pill[0] == 0 || inset <= 0) {
                val row = measurable.measure(constraints)
                return@layout layout(row.width, row.height) { row.placeRelative(0, 0) }
            }
            val row = measurable.measure(constraints.copy(
                minWidth = (constraints.minWidth - inset).coerceAtLeast(0),
                maxWidth = if (constraints.hasBoundedWidth) (constraints.maxWidth - inset).coerceAtLeast(0) else constraints.maxWidth
            ))
            val y = pill[1] - top.roundToPx() - row.height / 2
            layout(row.width + inset, maxOf(y + row.height, pill[2] - top.roundToPx(), 0)) { row.placeRelative(inset, y) }
        }
}

/** Where a page without a top row starts: below the menu's pill when it has one, else [usual]. */
@Composable
internal fun underMenuPill(usual: Dp): Dp = if (rememberPillHere()) maxOf(usual, 68.dp) else usual

/** The side menu to draw, from the settings [modern] and [collapsed] (hidden until opened), in that order. */
@Composable
internal fun menuLook(modern: Boolean, collapsed: Boolean): Pair<Boolean, Boolean> =
    if (rememberMenuPillAlways()) true to false else modern to collapsed

/** Sideways: the app keeps clear of Android's taskbar and navigation buttons, which took the taps on what was under them. */
@Composable
internal fun besideSystemButtons(): Modifier =
    if (rememberMenuPillAlways()) Modifier.windowInsetsPadding(systemButtons()) else Modifier

/** How much of the screen's height [besideSystemButtons] leaves out. */
@Composable
internal fun systemButtonsHeight(): Dp =
    if (rememberMenuPillAlways()) systemButtons().asPaddingValues().calculateBottomPadding() else 0.dp

/** Empty with gesture navigation: its thin bar lets taps through. */
@Composable
private fun systemButtons(): WindowInsets = WindowInsets.tappableElement.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
