package com.nuvio.tv.core.launcher

import android.content.Context
import android.os.Build
import android.provider.Settings
import java.net.InetSocketAddress
import java.net.Socket

/** Which kind of TV this is, for the setup steps' menu paths. */
internal enum class TvFamily { GOOGLE_TV, SHIELD, FIRE_TV, ANDROID_TV }

/**
 * What the phone setup needs to know about this TV's debugging switches, read without ADB. Lets the phone page move
 * on by itself as the user flips each switch, instead of asking them to press "Next".
 */
internal object DebuggingStatus {
    /** Network debugging (Shield, Fire TV, older TVs) listens here: no pairing code, the TV asks "Allow?" instead. */
    const val NETWORK_DEBUGGING_PORT = 5555
    /** Android's global setting for the Wireless debugging switch. */
    const val WIRELESS_DEBUGGING = "adb_wifi_enabled"

    fun family(context: Context): TvFamily = when {
        Build.MANUFACTURER.equals("NVIDIA", ignoreCase = true) -> TvFamily.SHIELD
        Build.MANUFACTURER.equals("Amazon", ignoreCase = true) -> TvFamily.FIRE_TV
        installed(context, DeviceCommands.GOOGLE_TV_LAUNCHER) -> TvFamily.GOOGLE_TV
        else -> TvFamily.ANDROID_TV
    }

    /**
     * The TV has (or had) a launcher of its own that keeps taking Home. A removed one no longer counts for [family],
     * and its tools must stay in reach to bring it back.
     */
    fun ownLauncherTools(context: Context): Boolean =
        family(context).let { it == TvFamily.GOOGLE_TV || it == TvFamily.SHIELD } ||
            DeviceCommands.SETUP_FALLBACKS.any { installed(context, it) } || LauncherSetup.stockTurnedOff(context)

    /**
     * The TV keeps sending Home to its own launcher whoever holds Android's Home role (Shield, Google TV), so asking for
     * the role only bounces the user out to that launcher. Setup goes straight to the Home button override there.
     */
    fun homeRoleIgnored(context: Context): Boolean = family(context).let { it == TvFamily.SHIELD || it == TvFamily.GOOGLE_TV }

    /** Wireless debugging (pairing code) exists from Android 11; the Shield and Fire TV only offer network debugging. */
    fun usesWirelessDebugging(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && family(context).let { it != TvFamily.SHIELD && it != TvFamily.FIRE_TV }

    fun developerOptionsOn(context: Context): Boolean =
        global(context, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED) == 1

    /** Wireless debugging is on. Some Android versions don't let apps read this; then the network announcement tells. */
    fun wirelessDebuggingOn(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && global(context, WIRELESS_DEBUGGING) == 1

    /** Network debugging is on: its port answers on this TV. Blocking (up to [timeoutMs]); call off the main thread. */
    fun networkDebuggingOpen(timeoutMs: Int = 300): Boolean = runCatching {
        Socket().use { it.connect(InetSocketAddress("127.0.0.1", NETWORK_DEBUGGING_PORT), timeoutMs) }
        true
    }.getOrDefault(false)

    /** Where to switch things on, as one short line per step, for this kind of TV. */
    fun developerOptionsPath(context: Context): String = when (family(context)) {
        TvFamily.GOOGLE_TV -> "Settings → System → About. Press OK on Android TV OS build 7 times."
        TvFamily.SHIELD -> "Settings → Device Preferences → About. Press OK on Build 7 times."
        TvFamily.FIRE_TV -> "Settings → My Fire TV → About. Press OK on your device's name 7 times."
        TvFamily.ANDROID_TV -> "Settings → Device Preferences → About. Press OK on Build 7 times."
    }

    fun debuggingName(context: Context): String = when {
        usesWirelessDebugging(context) -> "Wireless debugging"
        family(context) == TvFamily.FIRE_TV -> "ADB debugging"
        else -> "Network debugging"
    }

    fun debuggingPath(context: Context): String = when (family(context)) {
        TvFamily.GOOGLE_TV -> "Settings → System → Developer options → ${debuggingName(context)}: On."
        TvFamily.FIRE_TV -> "Settings → My Fire TV → Developer options → ADB debugging: On."
        TvFamily.SHIELD, TvFamily.ANDROID_TV -> "Settings → Device Preferences → Developer options → ${debuggingName(context)}: On."
    }

    private fun global(context: Context, key: String): Int =
        runCatching { Settings.Global.getInt(context.contentResolver, key, 0) }.getOrDefault(0)

    private fun installed(context: Context, pkg: String): Boolean = runCatching {
        context.packageManager.getPackageInfo(pkg, 0); true
    }.getOrDefault(false)
}
