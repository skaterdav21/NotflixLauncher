package com.nuvio.tv.mobile

import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import com.nuvio.tv.R
import com.nuvio.tv.ui.theme.NuvioTheme

/*
 * A phone has no Back key, so every page opened from another one has a Back button above it, and so has a page inside
 * a page (a nuTube channel, a game). It does what the phone's own back gesture does. Not on [routesWithoutBackRow].
 */

/** The app's page stack, on a phone only ([AppPages]); null on a TV, which has the Back key. */
internal val LocalPhoneNav = staticCompositionLocalOf<NavHostController?> { null }

/** Counts what a page is showing: pages inside it that need the Back button, and things that fill the screen. */
internal class MobileInnerPages {
    var open by mutableIntStateOf(0)
    var filling by mutableIntStateOf(0)
    /** Its top line leaves the start free: the Back button stands in it instead of above it. */
    var beside by mutableStateOf(false)
}

internal val LocalMobileInnerPages = compositionLocalOf<MobileInnerPages?> { null }

/** Put where a page shows a page of its own that Back leaves: a phone gets the Back button above it while [open]. */
@Composable
internal fun MobileInnerPage(open: Boolean = true, beside: Boolean = false) {
    val pages = LocalMobileInnerPages.current ?: return
    SideEffect { pages.beside = beside }
    if (open) DisposableEffect(pages) {
        pages.open++
        onDispose { pages.open-- }
    }
}

/** The Back button stands in the page's own top line now, which starts after it ([BACK_IN_LINE]). */
internal val LocalBackInTopLine = compositionLocalOf { false }

/** Where a page's top line starts while the Back button is in it. */
internal val BACK_IN_LINE = 56.dp

/** Put in a player drawn inside a page, which has its own Back button: no Back button above it. */
@Composable
internal fun MobileFillsPage() {
    val pages = LocalMobileInnerPages.current ?: return
    DisposableEffect(pages) {
        pages.filling++
        onDispose { pages.filling-- }
    }
}

/** Pages with a Back button of their own, or that aren't left with Back. */
private val routesWithOwnBack = routesHoldingLandscape + setOf(
    "home", "detail", "stream", "folder_detail", "catalog_see_all", "settings",
    "profile_selection", "experience_mode_selection", "layout_selection",
)

/** Upright, these have no Back button: a picture fills the top of the page, and the phone's back gesture leaves it (John, Dec 25). */
internal val routesWithoutBackRow = setOf("discover")

/** The menu's pages: reached with the bottom bar or the side menu, they only have a Back button over another page. */
private val menuRoutes = setOf(
    "home", "search", "discover", "library", "youtube", "music", "apps", "downloads", "live_tv", "recordings",
    "on_demand", "sports", "calendar", "settings",
)

/** The page [route] was opened from another one ([previous]; [start]: the app's first page) and has no Back of its own. */
internal fun needsBackButton(route: String, previous: String?, start: String?): Boolean {
    val base = baseOf(route)
    if (base in routesWithOwnBack) return false
    return base !in menuRoutes || (previous != null && previous != start)
}

/** The side menu's pill shows on [route], opened from [previous]: on the menu's pages, but for Recordings opened from the guide. */
internal fun pillShowsOn(route: String, previous: String?): Boolean {
    val base = baseOf(route)
    return (base in menuRoutes || base == "discover_mixes") && !(base == "recordings" && previous == "live_tv")
}

/** [pillShowsOn] for the page in [entry], as it was when it opened. */
@Composable
internal fun rememberPillShows(route: String, entry: NavBackStackEntry): Boolean {
    val nav = LocalPhoneNav.current
    return rememberSaveable(entry.id) { pillShowsOn(route, nav?.previousBackStackEntry?.destination?.route) }
}

/** [needsBackButton] for the page in [entry], as it was when it opened. Always false on a TV. */
@Composable
internal fun rememberOpenedFromPage(route: String, entry: NavBackStackEntry): Boolean {
    val nav = LocalPhoneNav.current
    val opened = rememberSaveable(entry.id) {
        nav != null && needsBackButton(route, nav.previousBackStackEntry?.destination?.route, nav.graph.startDestinationRoute)
    }
    return opened && nav != null
}

/** The Back button itself: the same as the phone's back gesture. */
@Composable
internal fun MobileBackButton(modifier: Modifier = Modifier, onPicture: Boolean = false) {
    val back = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher ?: return
    Box(
        modifier.padding(start = NuvioTheme.spacing.sm).size(MOBILE_BACK_ROW).clip(CircleShape)
            // Readable on any picture, as on a video (MobilePlayerButtons).
            .then(if (onPicture) Modifier.background(NuvioTheme.colors.Background.copy(alpha = 0.45f)) else Modifier)
            .clickable(role = Role.Button) { back.onBackPressed() },
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back), tint = NuvioTheme.colors.TextPrimary) }
}
