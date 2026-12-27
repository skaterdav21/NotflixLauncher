package com.nuvio.tv.ui.screens.home

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.tv.ui.screens.home.LauncherClockVisibility.Spot

/**
 * Home's top bar got a new stock look in 1.2.6, saved under new names ("info_bar_…"). It is for new installs: whoever
 * had the app before keeps the bar they had (owner, Dec 23), arranged or not. Their bar is written under the new names
 * once, so every later change and Settings Sync only know those.
 */
internal object InfoBarCarryOver {
    private const val OLD_ORDER = "top_bar_order"

    /** On this TV only, never synced: whether the app was here before the new look. */
    private const val DEVICE_PREFS = "info_bar_carry_over"
    private const val HAD_OLD_BAR = "had_old_bar"

    /** The stock order before 1.2.6. */
    private val oldStock = listOf(
        HomeTopBarItem.NOW_PLAYING, HomeTopBarItem.VPN, HomeTopBarItem.TV_INPUTS, HomeTopBarItem.NOTIFICATIONS,
        HomeTopBarItem.PROFILE, HomeTopBarItem.SETTINGS, HomeTopBarItem.CLOCK, HomeTopBarItem.WEATHER
    )

    /** The switches under their names before 1.2.6; everything showed unless switched off. */
    private val oldKeys = mapOf(
        Spot.HOME_CLOCK to "hide_home_clock",
        Spot.HOME_WEATHER to "hide_home_weather",
        Spot.NOTIFICATIONS_BUTTON to "hide_notifications_button",
        Spot.HOME_VPN_BADGE to "hide_home_vpn_badge",
        Spot.HOME_NOW_PLAYING to "hide_home_now_playing",
        Spot.HOME_TV_INPUTS to "hide_home_tv_inputs",
        Spot.PROFILE_AS_SETTINGS to "separate_home_profile",
        Spot.HOME_PROFILE to "hide_home_profile"
    )

    /** Call before the bar is read from [prefs]. Does nothing once the bar is saved under its new names. */
    fun run(context: Context, prefs: SharedPreferences) {
        if (prefs.contains(HomeTopBarOrder.KEY) || oldKeys.keys.any { prefs.contains(it.key) }) return
        // Old names here can also come from another TV that hasn't updated yet.
        val arranged = prefs.contains(OLD_ORDER) || oldKeys.values.any { prefs.contains(it) }
        if (!hadOldBar(context) && !arranged) return
        val order = parseStoredOrder(prefs.getString(OLD_ORDER, null), oldStock)
        val edit = prefs.edit().putString(HomeTopBarOrder.KEY, order.joinToString(",") { it.name })
        oldKeys.forEach { (spot, old) -> edit.putBoolean(spot.key, prefs.getBoolean(old, false)) }
        edit.apply()
    }

    /** Answered once, on the first run with the new look: an app that was updated by then had the old one. */
    private fun hadOldBar(context: Context): Boolean {
        val device = context.applicationContext.getSharedPreferences(DEVICE_PREFS, Context.MODE_PRIVATE)
        if (!device.contains(HAD_OLD_BAR)) {
            val updated = runCatching {
                context.packageManager.getPackageInfo(context.packageName, 0).run { lastUpdateTime > firstInstallTime }
            }.getOrDefault(false)
            device.edit().putBoolean(HAD_OLD_BAR, updated).apply()
        }
        return device.getBoolean(HAD_OLD_BAR, false)
    }
}
