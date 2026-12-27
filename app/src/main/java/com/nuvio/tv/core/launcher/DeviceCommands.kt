package com.nuvio.tv.core.launcher

/** What a button on the phone setup page does on this TV. Each runs over the TV's own Wireless debugging. */
enum class DeviceAction(val id: String) {
    /** Make this app the Home app (`cmd package set-home-activity`). */
    MAKE_HOME("make-home"),

    /** Turn on this app's accessibility service so the Home button always opens it. */
    ENABLE_OVERRIDE("enable-override"),

    /** Report which launcher the Home button opens right now. */
    CHECK_HOME("check-home"),

    /** Let this launcher read notifications, for the bell at the top right of Home. */
    ENABLE_NOTIFICATIONS("enable-notifications"),

    /** Stop Android limiting this app in the background (standby bucket, background restrictions, Doze), so recordings, guide updates and sync run on time. */
    KEEP_RUNNING("keep-running"),

    /** Pre-compile the app (`speed-profile`), which about halves its start-up time on a slow box. Lost on every update; the app repeats it after one. */
    OPTIMIZE_SPEED("optimize-speed"),

    /** FLauncher's way: turn off the Google TV launcher so only this launcher is left. Optional and risky; see the warning on the setup page. */
    DISABLE_STOCK("disable-stock"),

    /** Remove the Google TV launcher for this user. Unlike [DISABLE_STOCK] it stays gone after a restart. Optional and riskier. */
    UNINSTALL_STOCK("uninstall-stock"),

    /** Turn the stock launcher (and Google TV's setup service) back on. Undoes [DISABLE_STOCK] and [UNINSTALL_STOCK]. */
    ENABLE_STOCK("enable-stock"),

    /** Google's setup screen has taken Home because the stock launcher is off: finish the job safely, or undo it. */
    FIX_HOME("fix-home"),

    /** Point the Home button back at the launcher the TV came with. */
    RESTORE_ORIGINAL("restore-original");

    companion object {
        fun fromId(id: String?): DeviceAction? = entries.firstOrNull { it.id == id }
    }
}

/**
 * The exact shell commands behind each [DeviceAction], with no Android dependencies so they can be
 * tested. They are the standard ones from FLauncher's and ArcLauncher's setup guides.
 */
object DeviceCommands {
    const val GOOGLE_TV_LAUNCHER = "com.google.android.apps.tv.launcherx"
    const val GOOGLE_TV_SETUP_FALLBACK = "com.google.android.tungsten.setupwraith"
    /**
     * Google TV's first-run setup app. Its recovery screen is a Home app that Android ranks above every launcher
     * people install (priority 1, theirs is always 0), so with the stock launcher off Home is a black screen that
     * keeps restarting (TCL, Xiaomi).
     */
    val SETUP_FALLBACKS = listOf(GOOGLE_TV_SETUP_FALLBACK, "com.google.android.setupwraith")
    const val HOME_QUERY = "-c android.intent.category.HOME -a android.intent.action.MAIN"

    fun setHome(component: String) = "cmd package set-home-activity $component"
    /** Grants the notification-listener access that normally needs a trip through Settings. */
    fun allowNotificationListener(component: String) = "cmd notification allow_listener $component"
    /**
     * Keeps Android from limiting [pkg] in the background: the "active" standby bucket, the two background
     * app-ops, and the Doze exemption. Scheduled recordings, guide and playlist updates and Drive sync depend on it
     * when the TV has been idle or in standby. Each one is harmless on a TV that doesn't support it.
     */
    fun keepRunning(pkg: String) = listOf(
        "am set-standby-bucket $pkg active",
        "cmd appops set $pkg RUN_IN_BACKGROUND allow",
        "cmd appops set $pkg RUN_ANY_IN_BACKGROUND allow",
        "dumpsys deviceidle whitelist +$pkg"
    )
    /**
     * Compiles [pkg] ahead of time from its own profile. Android leaves a freshly installed app uncompiled until the TV
     * has been idle and charging for a while, which on a TV is rare; measured on a TiVo Stream 4K this took the launcher's
     * start from about 2.1 s to 1.1 s. `speed-profile` was faster than `speed` there, and smaller. An update undoes it.
     */
    // Not forced (-f): Android skips it when the app is already compiled this way, so a TV that is (#111) isn't
    // recompiled for a minute at every standby.
    fun optimizeSpeed(pkg: String) = "cmd package compile -m speed-profile $pkg"
    /**
     * Fire TV: alarms fire with no minimum delay, so [FireTvHomeCover] can start the launcher from an alarm the moment
     * Home is pressed (Android holds every other launch for 5 seconds). Android 11 and older read the global setting,
     * 12 and later device_config. [fireAlarmDefault] undoes it.
     */
    val fireAlarmNow = listOf(
        "settings put global alarm_manager_constants min_futurity=0",
        "device_config put alarm_manager min_futurity 0"
    )
    val fireAlarmDefault = listOf(
        "settings delete global alarm_manager_constants",
        "device_config delete alarm_manager min_futurity"
    )
    /** The command that lists the Doze-exempt apps, to check [keepRunning] took. */
    val listDozeWhitelist = "dumpsys deviceidle whitelist"
    val resolveHome = "cmd package resolve-activity $HOME_QUERY"
    val listHomes = "cmd package query-activities $HOME_QUERY"
    /** Stock launchers seen on Google TV / Android TV. Nuvio's takeover needs the stock one to stay enabled. */
    val STOCK_LAUNCHERS = listOf(GOOGLE_TV_LAUNCHER, "com.google.android.tvlauncher", "com.google.android.leanbacklauncher")
    val roleHolders = "cmd role get-role-holders --user 0 android.app.role.HOME"

    /** The package `cmd role get-role-holders` names, or null for empty or error output. */
    fun roleHolder(output: String): String? =
        output.lineSequence().map { it.trim() }
            .firstOrNull { it.isNotEmpty() && !it.startsWith("Error", true) && !it.startsWith("Exception", true) }
            ?.substringBefore(':')?.trim()?.takeIf { ' ' !in it }

    /**
     * Turns off the stock launchers (a TV without one just reports it unknown), with Google TV's setup apps in
     * [setupApps] first: the other way round, Android hands Home to setup's recovery screen. [StockLauncherSwitch]
     * runs these with the checks they need. A disable can be undone by the TV at the next restart (Chromecast);
     * [remove] takes the apps away for this user only, which stays. [enableStock] undoes both.
     */
    fun stockOff(remove: Boolean, setupApps: List<String> = listOf(GOOGLE_TV_SETUP_FALLBACK)): List<String> =
        (setupApps + STOCK_LAUNCHERS).map { if (remove) "pm uninstall --user 0 $it" else "pm disable-user --user 0 $it" }

    /** Turns the stock launchers and Google TV's setup app back on. Harmless if they already are. */
    val enableStock = (STOCK_LAUNCHERS + GOOGLE_TV_SETUP_FALLBACK).let { apps ->
        apps.map { "cmd package install-existing --user 0 $it" } + apps.map { "pm enable $it" }
    }

    /** Which apps saved this TV's Wi-Fi networks: turning such an app off deletes its networks. */
    const val WIFI_OWNERS =
        "dumpsys wifi | sed -n '/Configured networks Begin/,/Configured networks End/p' | grep -oE 'Configured networks Begin|cname=[^ ]*'"

    /** From [WIFI_OWNERS]: whether Google's setup app saved a network; null when the TV didn't list them. */
    fun setupOwnsWifi(output: String): Boolean? = when {
        SETUP_FALLBACKS.any { "cname=$it" in output } -> true
        "Configured networks Begin" in output -> false
        else -> null
    }

    /** The Google setup apps offering a Home screen, from [listHomes] output. */
    fun setupHomes(queryOutput: String): List<String> {
        val packages = queryOutput.lineSequence().map { it.trim() }.filter { it.startsWith("packageName=") }
            .map { it.removePrefix("packageName=") }.toSet()
        return SETUP_FALLBACKS.filter { it in packages }
    }

    /**
     * `enabled_accessibility_services` with [service] added (kept if the list already has it), as one
     * colon-separated value the way Android stores it.
     */
    fun withAccessibilityService(current: String?, service: String): String {
        val existing = current?.trim().orEmpty()
        if (existing.isEmpty() || existing == "null") return service
        val parts = existing.split(':').filter { it.isNotBlank() }
        return if (service in parts) existing else (parts + service).joinToString(":")
    }

    /**
     * `enabled_accessibility_services` without [service] (and its short form), other services kept; null when nothing
     * would be left, which is written as an empty value.
     */
    fun withoutAccessibilityService(current: String?, service: String, shortForm: String): String? {
        val parts = current?.trim().orEmpty().takeUnless { it == "null" }.orEmpty()
            .split(':').filter { it.isNotBlank() && it != service && it != shortForm }
        return parts.joinToString(":").ifEmpty { null }
    }

    /**
     * The first Home activity in `cmd package query-activities` output that does not belong to
     * [ownPackage], as `package/activity`; null when this app is the only launcher (Google's setup screen and
     * Android's own placeholder aren't launchers to go back to).
     */
    fun otherHomeComponent(queryOutput: String, ownPackage: String): String? {
        var name: String? = null
        for (line in queryOutput.lineSequence()) {
            val t = line.trim()
            when {
                t.startsWith("name=") -> name = t.removePrefix("name=").trim()
                t.startsWith("packageName=") -> {
                    val pkg = t.removePrefix("packageName=").trim()
                    val activity = name
                    name = null
                    if (pkg != ownPackage && pkg.isNotEmpty() && pkg !in SETUP_FALLBACKS &&
                        !activity.isNullOrEmpty() && !activity.endsWith("FallbackHome")
                    ) {
                        return "$pkg/$activity"
                    }
                }
            }
        }
        return null
    }

    /** `packageName=` of the resolved Home activity in `resolve-activity` output, for the status line. */
    fun resolvedHomePackage(resolveOutput: String): String? =
        resolveOutput.lineSequence().map { it.trim() }
            .firstOrNull { it.startsWith("packageName=") }?.removePrefix("packageName=")?.trim()?.takeIf { it.isNotEmpty() }
}
