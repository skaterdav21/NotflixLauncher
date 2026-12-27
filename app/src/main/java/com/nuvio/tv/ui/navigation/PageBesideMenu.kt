package com.nuvio.tv.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.tv.classicSidebarOffset
import com.nuvio.tv.mobile.rememberIsMobileView
import com.nuvio.tv.ui.theme.NuvioTheme

/** How far in most pages start their content by themselves: Settings, nuTube, Music and the redesigned pages. */
internal val PAGE_START_MARGIN = 28.dp

/** The same for Home, Search, Library and Apps. */
internal val HOME_MARGIN = 48.dp

/**
 * The room to leave for the side menu on a page that starts its content [margin] in by itself, so every page's content
 * starts at the same place beside the menu. [inset] is the shared one (LocalRootContentInset, LocalForkPageInset),
 * which a phone's pages keep.
 */
@Composable
internal fun insetForMargin(inset: Dp, margin: Dp): Dp =
    if (rememberIsMobileView()) inset
    else inset - (margin - PAGE_START_MARGIN) * (inset / classicSidebarOffset())

/**
 * A page moved aside by [inset] for the older side menu. Where the theme floats the menu as a pill, the page's paint and
 * artwork still run under it (Modifier.pageBackground, Modifier.underSideMenu).
 */
@Composable
internal fun PageBesideMenu(inset: Dp, content: @Composable () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(
        com.nuvio.tv.ui.components.LocalPageUnderMenu provides
            if (NuvioTheme.skin.sideMenuPill) com.nuvio.tv.ui.components.LocalPageUnderMenu.current + inset else 0.dp
    ) {
        Box(modifier = Modifier.padding(start = inset)) { content() }
    }
}
