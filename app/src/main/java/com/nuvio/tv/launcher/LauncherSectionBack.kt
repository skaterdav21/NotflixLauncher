package com.nuvio.tv.launcher

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.nuvio.tv.LocalOpenSidebar
import com.nuvio.tv.LocalSidebarExpanded
import com.nuvio.tv.livetv.ui.LiveTvSearchBridge
import com.nuvio.tv.ui.navigation.Screen

/** The menu pages that have no Back handling of their own, so Back used to fall through to Home. */
private val MENU_ON_BACK = setOf(
    Screen.Search.route, Screen.Library.route, Screen.Discover.route, Screen.Apps.route
)

/**
 * Back on Search, Library, Discover and Apps opens the side menu, as it already does on Live TV, On Demand, Sports,
 * nuTube and Music. The page's own Back steps (Search moving back to its field, say) still come first. Search
 * opened from the guide or On Demand keeps going back there, and Discover opened from another page while it is off the
 * menu goes back to that (DiscoverNavGraph). Called by Nuvio One's root page wrapper for menu pages.
 */
@Composable
fun LauncherSectionBack(route: String) {
    if (route !in MENU_ON_BACK) return
    val searchOrigin by LiveTvSearchBridge.origin.collectAsState()
    val fromMenu = route != Screen.Search.route || searchOrigin == LiveTvSearchBridge.HOME
    val openSidebar = LocalOpenSidebar.current
    BackHandler(enabled = fromMenu && !LocalSidebarExpanded.current) { openSidebar() }
}
