package com.nuvio.tv.mobile

import android.content.Context
import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration

/**
 * The mobile version is the same app shown in a portrait view. The TV screens are the one UI; in portrait a few
 * screens change at the edges by asking [MobileMode.isMobileView] (the idea MyListsTV uses). Turn the device to
 * landscape and the normal layout is back. A TV never rotates, so it never gets the mobile view.
 * Hooks into other files are listed in README.md.
 */
object MobileMode {
    /** Set while a phone plays full screen in landscape: the phone layout stays (turning the screen must not swap the whole layout and lose the player). */
    var hold by androidx.compose.runtime.mutableStateOf(false)

    /** True while the mobile scaffold is on screen. Code outside Compose asks this (a context can lag a rotation). */
    @Volatile
    var scaffoldShown: Boolean = false

    /** Goes back to the profile picker; set by MainActivity so Settings can offer "Switch profile". */
    /** The player is up and playing on a phone: leaving the app (home button) shrinks it to a picture-in-picture window instead of pausing. */
    @Volatile
    var pipReady: Boolean = false

    @Volatile
    var switchProfile: (() -> Unit)? = null

    /** The screen is taller than it is wide: show the mobile view. */
    fun isMobileView(c: Context): Boolean = hold || c.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
}

/** [MobileMode.isMobileView] for the current composition; follows a rotation (the Activity handles the change itself). */
@Composable
fun rememberIsMobileView(): Boolean = MobileMode.hold || LocalConfiguration.current.orientation == Configuration.ORIENTATION_PORTRAIT

/**
 * The device is a phone (small screen), whichever way it is held; the player runs in landscape on one and still needs touch.
 * Never a TV: most 1080p TV boxes report a 540dp short side, under the 600dp phone line.
 */
@Composable
fun rememberIsPhoneDevice(): Boolean {
    val c = LocalConfiguration.current
    return (c.uiMode and Configuration.UI_MODE_TYPE_MASK) != Configuration.UI_MODE_TYPE_TELEVISION &&
        c.smallestScreenWidthDp < 600
}
