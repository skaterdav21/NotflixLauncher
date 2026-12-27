package com.nuvio.tv.mobile

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.view.InputDevice
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext

/**
 * The mobile version is the same app shown in a portrait view. The TV screens are the one UI; in portrait a few
 * screens change at the edges by asking [MobileMode.isMobileView] (the idea MyListsTV uses). Turn the device to
 * landscape and the normal layout is back. A TV never rotates, so it never gets the mobile view.
 * Hooks into other files are listed in README.md.
 */
object MobileMode {
    /**
     * The view (true: the phone's, false: the sideways one) kept while a phone plays full screen, null otherwise.
     * Turning the screen for a video must not swap the whole layout and lose the player, whichever way the phone
     * was held when it started. Set and ended by [MobileOrientationHold].
     */
    var heldView by androidx.compose.runtime.mutableStateOf<Boolean?>(null)

    /** A full-screen player is keeping the view ([heldView]). */
    val hold: Boolean get() = heldView != null

    /** True while the mobile scaffold is on screen. Code outside Compose asks this (a context can lag a rotation). */
    @Volatile
    var scaffoldShown: Boolean = false

    /** A phone, held either way ([rememberIsPhoneDevice]), for code outside Compose. Set as the app is drawn. */
    @Volatile
    var phoneDevice: Boolean = false

    /** The player is up and playing on a phone: leaving the app (home button) shrinks it to a picture-in-picture window instead of pausing. */
    @Volatile
    var pipReady: Boolean = false

    /** Goes back to the profile picker; set by MainActivity so Settings can offer "Switch profile". */
    @Volatile
    var switchProfile: (() -> Unit)? = null

    /**
     * A full-screen player just closed and the phone is turning back upright: [heldView] stays and the screen is
     * covered (MobileRotationCover) until it has, so the app isn't seen sideways, or turning, on the way.
     */
    var turningBack by androidx.compose.runtime.mutableStateOf(false)

    /** [rememberIsPhoneDevice] outside Compose (a view model): a phone or tablet. */
    fun isPhoneDevice(c: Context): Boolean {
        val config = c.resources.configuration
        return isHandheld(
            isTv = (config.uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION,
            shortSideDp = config.smallestScreenWidthDp,
            touchTablet = { hasTouchscreen(c) }
        )
    }

    /**
     * A phone by its size, a tablet by its real touchscreen: many TV boxes run a tablet's Android, call themselves no
     * TV and even claim touch, but have no touchscreen connected.
     */
    internal fun isHandheld(isTv: Boolean, shortSideDp: Int, touchTablet: () -> Boolean): Boolean =
        !isTv && shortSideDp > 0 && (shortSideDp < TABLET_DP || touchTablet()) // 0: the size is not known

    /** Whether a touchscreen is connected, looked up once; a test sets it. */
    internal var touchscreen: Boolean? = null

    private fun hasTouchscreen(c: Context): Boolean = touchscreen ?: (
        !c.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) &&
            InputDevice.getDeviceIds().any { InputDevice.getDevice(it)?.supportsSource(InputDevice.SOURCE_TOUCHSCREEN) == true }
        ).also { touchscreen = it }

    /** The screen is taller than it is wide: show the mobile view. */
    fun isMobileView(c: Context): Boolean = heldView ?: (c.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT)
}

/** [MobileMode.isMobileView] for the current composition; follows a rotation (the Activity handles the change itself). */
@Composable
fun rememberIsMobileView(): Boolean {
    val upright = LocalConfiguration.current.orientation == Configuration.ORIENTATION_PORTRAIT
    return MobileMode.heldView ?: upright
}

/**
 * Whether the page is short of room: a phone held either way, or a tablet held upright. A tablet held sideways has a
 * TV's room and gets the TV's sizes, with touch. For sizes and what is left out; [rememberIsPhoneDevice] is for touch.
 */
@Composable
fun rememberIsCompact(): Boolean {
    val mobile = rememberIsMobileView()
    return rememberIsPhoneDevice() && (mobile || LocalConfiguration.current.smallestScreenWidthDp < TABLET_DP)
}

/** Multiview is offered on a TV and a tablet held sideways: a phone, or a tablet upright, is too small for several pictures. */
@Composable
fun rememberMultiviewOffered(): Boolean = !rememberIsCompact()

/** From this short side up it is a tablet. */
internal const val TABLET_DP = 600

/**
 * The device is a phone or a tablet, whichever way it is held; the player runs in landscape on one and still needs touch.
 * Never a TV: most 1080p TV boxes report a 540dp short side, under the 600dp phone line.
 */
@Composable
fun rememberIsPhoneDevice(): Boolean {
    val config = LocalConfiguration.current
    val context = LocalContext.current
    return remember(config, context) { MobileMode.isPhoneDevice(context) }
}
