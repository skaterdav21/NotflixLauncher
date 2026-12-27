package com.nuvio.tv.mobile

import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation.NamedNavArgument
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDeepLink
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.nuvio.tv.LocalOpenSidebar
import com.nuvio.tv.ui.theme.NuvioTheme

/**
 * Pages without the bottom bar: those that fill the screen, lead straight into a video, or come before the app.
 * Every other page has it: when the pages that have it were listed, Discover, title pages and more missed out.
 */
private val routesWithoutBar = routesHoldingLandscape + setOf(
    "stream", "profile_selection", "experience_mode_selection", "auth_sign_in", "auth_qr_sign_in",
)

/** The height of the Back button above a page ([MobileBackButton]). */
internal val MOBILE_BACK_ROW = 44.dp

/** The page's name without what is passed to it: "detail" for "detail/{itemId}?...". */
internal fun baseOf(route: String): String = route.substringBefore('?').substringBefore('/')

/** The bottom bar shows on this page ([routesWithoutBar]). */
internal fun hasBottomBar(route: String?): Boolean = route != null && baseOf(route) !in routesWithoutBar

/**
 * The room the phone's bottom bar takes on the pages that have it ([hasBottomBar]). Also the status bar's room
 * ([top]), and whether Live TV fills the screen ([fullScreen]: no room for either).
 */
class MobileBarRoom(val height: Dp, val top: Dp = 0.dp, val fullScreen: Boolean = false)

/** Set by [MobileScaffold]; null on a TV and on a sideways phone, which have no bottom bar. */
val LocalMobileBarRoom = compositionLocalOf<MobileBarRoom?> { null }

/**
 * A page of the app (used in place of Navigation's `composable`). On a phone each page leaves its own room for the
 * bottom bar: when the bar gave the room, opening a title made Home taller while it faded out, and its title and
 * button dropped onto the rows. The status bar's room is left here too, but for [routesBehindStatusBar], so a page's
 * background can be drawn up into it ([behindStatusBar], [pageBackground]), also while pages fade into each other.
 */
internal fun NavGraphBuilder.mobilePage(
    route: String,
    arguments: List<NamedNavArgument> = emptyList(),
    deepLinks: List<NavDeepLink> = emptyList(),
    content: @Composable AnimatedContentScope.(NavBackStackEntry) -> Unit,
) = composable(route, arguments, deepLinks) { entry ->
    val page = this
    val bar = LocalMobileBarRoom.current
    val room = bar?.takeIf { hasBottomBar(route) }
    // Eased when Live TV fills the screen, so the page doesn't jump.
    val share by animateFloatAsState(if (bar?.fullScreen == true) 0f else 1f, tween(300), label = "statusBarRoom") // theme-check: ok: an animation's debug name, never shown
    val clear = bar != null && baseOf(route) !in routesBehindStatusBar
    val status = if (bar != null && clear) bar.top * share else 0.dp
    val inner = remember { MobileInnerPages() }
    val nav = LocalPhoneNav.current
    val opened = rememberOpenedFromPage(route, entry)
    // Not over a video, which has its own, nor on a page left with the phone's back gesture.
    val back = nav != null && (bar == null || baseOf(route) !in routesWithoutBackRow) && (opened || inner.open > 0) && inner.filling == 0 && !MobileMode.hold && bar?.fullScreen != true
    // Where the menu's pill shows, the Back button stands beside it, in the page's own top row.
    val pillAlways = rememberMenuPillAlways()
    val pillPage = rememberPillShows(route, entry)
    val beside = pillAlways && pillPage
    val backEnd = remember { mutableIntStateOf(0) }
    val inLine = back && !beside && inner.beside && bar != null
    val top = status + if (back && !beside && !inLine) MOBILE_BACK_ROW else 0.dp
    // Back from a page opened over another returns to that one; some menu pages opened the side menu instead.
    val menu = LocalOpenSidebar.current
    val leave: () -> Unit = if (opened && nav != null) { { nav.popBackStack() } } else menu
    val topPx = rememberUpdatedState(with(LocalDensity.current) { top.roundToPx() })
    val statusBarRoom = remember { { topPx.value } }
    // One Box either way: with the page in an if and an else, turning the phone (no bar sideways) made it again
    // from nothing, on its first tab. Without the bar it changes nothing about the page's size.
    Box(
        (if (room != null) Modifier.fillMaxSize().padding(top = status, bottom = room.height) else Modifier.padding(top = status))
            // Pages that keep clear by themselves (statusBarsPadding) don't do it twice.
            .then(if (clear && bar?.fullScreen == false) Modifier.consumeWindowInsets(WindowInsets.statusBars) else Modifier)
            .then(if (room != null) Modifier.consumeWindowInsets(PaddingValues(bottom = room.height)) else Modifier),
        propagateMinConstraints = room == null
    ) {
        Box(Modifier.padding(top = top - status), propagateMinConstraints = room == null) {
            CompositionLocalProvider(
                LocalStatusBarRoom provides statusBarRoom, LocalMobileInnerPages provides inner, LocalOpenSidebar provides leave,
                LocalBackBesidePill provides backEnd, LocalBackInTopLine provides inLine,
                LocalPageHasPill provides (pillPage && (pillAlways || route != "search")) // A TV has none on Search
            ) { page.content(entry) }
        }
        if (back) Box { MobileBackButton(if (beside) Modifier.backBesidePill(backEnd) else if (inLine) Modifier.padding(top = NuvioTheme.spacing.sm) else Modifier, onPicture = inLine) } // Its own size, whatever the page's
    }
}
