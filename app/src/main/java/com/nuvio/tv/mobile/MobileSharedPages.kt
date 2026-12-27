package com.nuvio.tv.mobile

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.navigation.NavHostController
import com.nuvio.tv.ui.navigation.NuvioNavHost

/** The app's pages as one piece that moves between the upright and the sideways layout; null on a TV. */
internal val LocalPhonePages = staticCompositionLocalOf<(@Composable (AppPagesSetup) -> Unit)?> { null }

internal data class AppPagesSetup(
    val navController: NavHostController,
    val startDestination: String,
    val hideBuiltInHeaders: Boolean,
    val discoverInMenu: Boolean
)

/**
 * Upright, a phone has the bottom bar; sideways, the side menu. Each used to build the pages again, so turning the
 * phone threw away what was open (the Sports tab, a settings sub-page, a window). Now the same pages move across.
 * Between here and a page, nothing may be drawn in an if upright and an else sideways: see [mobilePage].
 */
@Composable
internal fun rememberPhonePages(): (@Composable (AppPagesSetup) -> Unit)? {
    if (!rememberIsPhoneDevice()) return null
    return remember { movableContentOf { setup: AppPagesSetup -> Pages(setup) } }
}

/** The pages, for whichever layout is showing. */
@Composable
internal fun AppPages(navController: NavHostController, startDestination: String, hideBuiltInHeaders: Boolean, discoverInMenu: Boolean) {
    val setup = AppPagesSetup(navController, startDestination, hideBuiltInHeaders, discoverInMenu)
    val phone = rememberIsPhoneDevice()
    CompositionLocalProvider(LocalPhoneNav provides navController.takeIf { phone }) { LocalPhonePages.current?.invoke(setup) ?: Pages(setup) }
}

@Composable
private fun Pages(setup: AppPagesSetup) =
    NuvioNavHost(setup.navController, setup.startDestination, setup.hideBuiltInHeaders, setup.discoverInMenu)
