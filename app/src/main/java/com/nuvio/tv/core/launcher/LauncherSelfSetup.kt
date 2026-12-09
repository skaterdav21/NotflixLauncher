package com.nuvio.tv.core.launcher

import android.content.Context

internal data class LauncherSelfSetupStatus(
    val secureSettingsGranted: Boolean,
    val isDefaultHome: Boolean,
    val accessibilityEnabled: Boolean,
    val watchdogOptedIn: Boolean
)

/** Shared finishing step and status for the on-device setup flow. */
internal object LauncherSelfSetup {
    /** Call after the grants succeed: opts in to the watchdog and enables the service right away. */
    fun finish(context: Context) {
        if (!AccessibilityWatchdog.canWriteSecureSettings(context)) return
        AccessibilityWatchdog.setOptIn(context, true)
    }

    private const val SET_UP_FROM_PHONE = "set_up_from_phone"

    /** The phone setup paired with this TV and ran: updates repeat the compile and background settings by themselves. */
    fun markSetUpFromPhone(context: Context) {
        LauncherSetup.preferences(context).edit().putBoolean(SET_UP_FROM_PHONE, true).apply()
    }

    /** Also true for TVs set up before this flag existed (they opted in to the watchdog). */
    fun wasSetUpFromPhone(context: Context): Boolean =
        LauncherSetup.preferences(context).getBoolean(SET_UP_FROM_PHONE, false) || AccessibilityWatchdog.isOptedIn(context)

    fun status(context: Context) = LauncherSelfSetupStatus(
        secureSettingsGranted = AccessibilityWatchdog.canWriteSecureSettings(context),
        isDefaultHome = LauncherSetup.isDefaultHome(context),
        accessibilityEnabled = LauncherAccessibilityService.isServiceEnabled(context),
        watchdogOptedIn = AccessibilityWatchdog.isOptedIn(context)
    )
}
