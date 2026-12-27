package com.nuvio.tv

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.semantics.contentDescription
import androidx.navigation.NavHostController
import androidx.tv.material3.Icon
import com.nuvio.tv.ui.navigation.Screen
import com.nuvio.tv.ui.util.rememberRawSvgPainter
import android.view.ViewTreeObserver
import com.nuvio.tv.livetv.record.LiveTvRecordingService
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Movie
import com.nuvio.tv.mediaextras.LocalMediaAccess
import com.nuvio.tv.mediaextras.rememberMediaAccess
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.colorResource
import com.nuvio.tv.ui.components.StartupSplashScreen
import androidx.core.view.doOnAttach
import androidx.lifecycle.Lifecycle
import kotlin.math.roundToInt

@Composable
internal fun SidebarFocusRecoveryEffect(
    drawerItems: List<DrawerItem>,
    selectedDrawerRoute: String?,
    drawerItemFocusRequesters: Map<String, FocusRequester>,
    sidebarOwnsFocus: Boolean,
    sidebarHasFocus: Boolean
) {
    val menuHasFocus by rememberUpdatedState(sidebarHasFocus)
    LaunchedEffect(drawerItems, sidebarOwnsFocus, selectedDrawerRoute, sidebarHasFocus) {
        if (!sidebarOwnsFocus) {
            return@LaunchedEffect
        }
        val selectedVisible = selectedDrawerRoute != null && drawerItems.any { it.route == selectedDrawerRoute }
        if (selectedVisible && sidebarHasFocus) {
            return@LaunchedEffect
        }
        val targetRoute = if (selectedVisible) selectedDrawerRoute else drawerItems.firstOrNull()?.route
        val requester = targetRoute?.let { drawerItemFocusRequesters[it] } ?: return@LaunchedEffect
        // Asking is not enough: the page behind can take the highlight back in the same frame (Left, Right,
        // Left pressed quickly), which left the menu open and deaf to the remote. Done once it still has it.
        var asked = false
        repeat(SIDEBAR_FOCUS_RECOVERY_ATTEMPTS) {
            repeat(2) { withFrameNanos { } }
            if (asked && menuHasFocus) return@LaunchedEffect
            asked = runCatching { requester.requestFocus() }.getOrDefault(false)
        }
    }
}

/** The side menu's Radio entry: not a page of its own but Music's Radio tab. */
internal const val RADIO_MENU_ROUTE = "radio_menu_entry"

internal fun navigateToDrawerRoute(
    navController: NavHostController,
    currentRoute: String?,
    targetRoute: String,
    resetSearch: Boolean = false
) {
    if (targetRoute == RADIO_MENU_ROUTE) {
        com.nuvio.tv.music.MusicLaunch.openRadio()
        navigateToDrawerRoute(navController, currentRoute, Screen.Music.route)
        return
    }
    // nuTube playing in the background as audio: its page opens on that video again.
    if (targetRoute == Screen.YouTube.route && com.nuvio.tv.youtube.NuTubeBackground.reopenFromMenu()) return
    // Search picked from the side menu always shows everything, even when the
    // search screen on top was opened from the guide or On Demand (their limited scope).
    if (targetRoute == Screen.Search.route) {
        com.nuvio.tv.livetv.ui.LiveTvSearchBridge.origin.value = com.nuvio.tv.livetv.ui.LiveTvSearchBridge.HOME
    }
    if (currentRoute == targetRoute) {
        if (targetRoute == Screen.Home.route) {
            // Scroll Home to top by clearing saved focus/scroll state on the ViewModel.
            val homeEntry = try {
                navController.getBackStackEntry(Screen.Home.route)
            } catch (_: IllegalArgumentException) {
                // "home" not yet on the back stack (e.g. nav graph not fully initialized).
                return
            }
            val homeViewModel = androidx.lifecycle.ViewModelProvider(homeEntry)[com.nuvio.tv.ui.screens.home.HomeViewModel::class.java]
            homeViewModel.requestScrollToTop()
        }
        return
    }
    // Live TV fork: leaving from a search that was opened on top of a page (On Demand, the guide) puts the search
    // away first. The menu saves the page's whole stack, so the search would otherwise come back with the page
    // instead of the page itself.
    if (currentRoute == Screen.Search.route) {
        navController.popBackStack(Screen.Search.route, inclusive = true)
    }
    // The same for NuTube and Music opened on top of another page (a saved video or song from Downloads, Integrations
    // from Settings): otherwise that page would come back showing NuTube or Music the next time it's picked. Opened
    // from the menu (straight above the start page) they keep their saved state as before.
    if (currentRoute == Screen.YouTube.route || currentRoute == Screen.Music.route) {
        val below = navController.previousBackStackEntry?.destination?.id
        if (below != null && below != navController.graph.startDestinationId) {
            navController.popBackStack(currentRoute, inclusive = true)
        }
    }
    com.nuvio.tv.launcher.SettingsCategoryLaunch.leaveSettingsOpenedOverPage(navController)
    try {
        if (resetSearch && currentRoute == Screen.Search.route) {
            val searchEntry = navController.getBackStackEntry(Screen.Search.route)
            androidx.lifecycle.ViewModelProvider(searchEntry)[com.nuvio.tv.ui.screens.search.SearchViewModel::class.java]
                .clearNotflixQuery()
        }
        // The page is already open, under one opened from it (Search from Live TV): back to it. Restoring it, as below,
        // brought that other page straight back, so Live TV couldn't be reached from its own Search.
        val home = navController.graph.startDestinationRoute
        if (targetRoute != home && navController.popBackStack(targetRoute, inclusive = false)) return
        navController.navigate(targetRoute) {
            popUpTo(navController.graph.startDestinationId) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
        // Coming back from another page: not to a menu page that was left open over this one.
        if (targetRoute != home && navController.currentDestination?.route in MENU_PAGES_OPENED_OVER_OTHERS - targetRoute) {
            navController.popBackStack(targetRoute, inclusive = false)
        }
    } catch (e: IllegalArgumentException) {
        Log.w("NuvioNavigation", "Route not found in nav graph: $targetRoute", e)
    }
}

/** Discover, and Discover opened on its Channels. */
internal val DISCOVER_PAGES = setOf(Screen.Discover.route, Screen.DiscoverMixes.route)

/** Menu pages other pages open too: Live TV has a Search, a Recordings and a Settings button, Search has Discover. */
private val MENU_PAGES_OPENED_OVER_OTHERS =
    setOf(Screen.Search.route, Screen.Recordings.route, Screen.Settings.route) + DISCOVER_PAGES

internal fun isBlockedContentKey(key: Key): Boolean {
    return key == Key.DirectionUp ||
        key == Key.DirectionDown ||
        key == Key.DirectionLeft ||
        key == Key.DirectionRight ||
        key == Key.DirectionCenter ||
        key == Key.Enter
}

@Composable
internal fun DrawerItemIcon(
    iconRes: Int?,
    icon: ImageVector?,
    modifier: Modifier = Modifier,
    tint: Color = androidx.tv.material3.LocalContentColor.current,
    brush: Brush? = null
) {
    val iconModifier = if (brush == null) {
        modifier
    } else {
        modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithCache {
                onDrawWithContent {
                    drawContent()
                    drawRect(brush = brush, blendMode = BlendMode.SrcIn)
                }
            }
    }
    val iconTint = if (brush == null) tint else Color.White
    when {
        icon != null -> Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = iconModifier
        )

        iconRes != null -> Icon(
            painter = rememberRawSvgPainter(iconRes),
            contentDescription = null,
            tint = iconTint,
            modifier = iconModifier
        )
    }
}
