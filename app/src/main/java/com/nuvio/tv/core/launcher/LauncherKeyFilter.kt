package com.nuvio.tv.core.launcher

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context

/**
 * "Leave Remote Buttons to the TV" (Settings → Launcher → Advanced Launcher Options), off unless turned on.
 *
 * To see remote buttons the Home button override has Android route every key through it (it can't ask for Home
 * alone). Some TVs (Hisense Google TV) then lose the held-down repeats of their volume buttons, and the app can't put
 * them back there: holding volume moved it one step. With this on, the override asks for no keys at all and catches
 * Home by the TV's own home screen coming up instead (as on Fire TV), so the TV keeps all its buttons. Outside Nuvio
 * that costs the Button Mapper's buttons, the Apps and Settings buttons and Home's double press.
 */
object LauncherKeyFilter {
    private const val PREFS = "launcher_key_filter"
    private const val KEY_LEAVE_KEYS = "leave_keys_to_tv"

    fun leavesKeysToTv(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_LEAVE_KEYS, false)

    fun setLeavesKeysToTv(context: Context, leave: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_LEAVE_KEYS, leave).apply()
        // Takes effect on the running override at once, no restart.
        LauncherAccessibilityService.applyKeyFilter()
    }

    /** The service's flags: key filtering unless the user left the buttons to the TV. */
    fun serviceFlags(context: Context): Int =
        if (leavesKeysToTv(context)) {
            AccessibilityServiceInfo.DEFAULT
        } else {
            AccessibilityServiceInfo.DEFAULT or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
        }
}
