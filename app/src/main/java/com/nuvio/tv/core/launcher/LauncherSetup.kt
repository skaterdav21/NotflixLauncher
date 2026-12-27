package com.nuvio.tv.core.launcher

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings

/** Prefer the system HOME role; accessibility is only a fallback for locked-down TV firmware. */
internal object LauncherSetup {
    // Check the actual HOME resolver rather than trusting the role dialog's result: some TV
    // firmware can report a successful request without changing where HOME is dispatched.
    fun isDefaultHome(context: Context): Boolean = homePackage(context) == context.packageName

    /** The app Android opens for Home right now (its chooser counts as one). */
    fun homePackage(context: Context): String? = runCatching {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
    }.getOrNull()

    /** The system's HOME role is held by this app (what `cmd role get-role-holders` reports). */
    fun isHomeRoleHeld(context: Context): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && runCatching {
        context.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_HOME) == true
    }.getOrDefault(false)

    /**
     * "Home app" as the user sees it: this app holds the Home role, or the resolver already points at
     * it. Google TV can keep opening its own launcher even while we hold the role, so this alone does
     * not mean the Home button works; see [homeWorks].
     */
    fun homeAppSet(context: Context): Boolean = isHomeRoleHeld(context) || isDefaultHome(context)

    /** Home opens this launcher: dispatched to us natively, or taken over by the running accessibility override. */
    fun homeWorks(context: Context): Boolean = isDefaultHome(context) || (accessibilityFallbackAllowed(context) &&
        LauncherAccessibilityService.isServiceEnabled(context) && LauncherAccessibilityService.isOperational.value)

    /**
     * Android 13+ "restricted settings": for an app that was not installed from a store, the system
     * refuses to enable its accessibility service. The switch can look normal, show the confirm
     * dialog, and then silently stay off, and Android TV has no "Allow restricted settings" menu.
     * True = blocked, false = allowed, null = can't tell. The phone/ADB setup grants it for the user.
     */
    fun restrictedSettingsBlocked(context: Context): Boolean? {
        if (Build.VERSION.SDK_INT < 33) return false
        return runCatching {
            val ops = context.getSystemService(android.app.AppOpsManager::class.java) ?: return@runCatching null
            val mode = ops.unsafeCheckOpNoThrow(
                "android:access_restricted_settings", android.os.Process.myUid(), context.packageName
            )
            // On a Chromecast with Google TV (Android 14) `appops get` said "deny" while this check did not
            // report it as blocked, so the reading is logged to tell the two apart. See overrideAttemptFailed.
            android.util.Log.i("LauncherSetup", "restricted-settings op mode=$mode")
            mode == android.app.AppOpsManager.MODE_ERRORED || mode == android.app.AppOpsManager.MODE_IGNORED
        }.getOrNull()
    }

    // The app-op reading above is not reliable on every firmware, so also go by what happened: the user was
    // sent to Android's accessibility screen to turn the override on, came back, and it is still off.
    private const val OVERRIDE_ATTEMPT_AT = "override_attempt_at"

    fun markOverrideAttempt(context: Context) {
        preferences(context).edit().putLong(OVERRIDE_ATTEMPT_AT, System.currentTimeMillis()).apply()
    }

    fun overrideAttemptFailed(context: Context): Boolean {
        val prefs = preferences(context)
        val at = prefs.getLong(OVERRIDE_ATTEMPT_AT, 0L)
        if (at == 0L) return false
        // "On" means switched on AND bound: the watchdog can write the setting back while Android still refuses
        // to start the service (seen after an update), and that is not a working override.
        if (LauncherAccessibilityService.isServiceEnabled(context) && LauncherAccessibilityService.isOperational.value) {
            prefs.edit().putLong(OVERRIDE_ATTEMPT_AT, 0L).apply()
            return false
        }
        return System.currentTimeMillis() - at > 5_000L
    }

    // After a trip to a system settings screen (accessibility, notification access) the user has to find
    // their way back. We note that we sent them, and bring the launcher to the front as soon as the
    // thing they went to turn on is on.
    private const val AWAITING_SETTINGS_AT = "awaiting_settings_at"

    fun markAwaitingSettings(context: Context) {
        preferences(context).edit().putLong(AWAITING_SETTINGS_AT, System.currentTimeMillis()).apply()
    }

    /** True once (and clears the note) if the user was recently sent to a settings screen. */
    fun consumeAwaitingSettings(context: Context): Boolean {
        val prefs = preferences(context)
        val at = prefs.getLong(AWAITING_SETTINGS_AT, 0L)
        if (at == 0L) return false
        prefs.edit().remove(AWAITING_SETTINGS_AT).apply()
        return System.currentTimeMillis() - at < 10 * 60 * 1000L
    }

    /** Brings the launcher's window back in front of whatever (Settings, the stock launcher) is showing. */
    fun bringToFront(context: Context) {
        val app = context.applicationContext
        fun front() {
            runCatching {
                app.startActivity(
                    Intent(app, com.nuvio.tv.MainActivity::class.java).addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                    )
                )
            }
        }
        front()
        // Google TV starts its own home screen a moment after the Home role changes, which lands on top
        // of us (seen on Chromecast with Google TV). Look again twice and take the screen back if needed.
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        longArrayOf(800L, 2_000L).forEach { delay ->
            handler.postDelayed({ if (!HomeForegroundDelivery.isResumed) front() }, delay)
        }
    }

    fun handlesHome(context: Context): Boolean {
        observeNativeHome(context, isDefaultHome(context))
        return homeWorks(context)
    }

    private const val NATIVE_HOME_OBSERVED = "native_home_observed"

    /** This app has been the TV's Home app before (so losing that after an update is a loss, not a choice). */
    fun wasNativeHome(context: Context): Boolean = preferences(context).getBoolean(NATIVE_HOME_OBSERVED, false)

    internal fun observeNativeHome(context: Context, isDefault: Boolean) {
        if (isDefault && !preferences(context).getBoolean(NATIVE_HOME_OBSERVED, false)) {
            preferences(context).edit().putBoolean(NATIVE_HOME_OBSERVED, true).apply()
        }
    }

    // After native HOME has been selected, respect a subsequent choice of a different default launcher.
    // Explicitly selecting the existing Home override action opts back into the authorized fallback.
    // Still holding the Home role means nobody chose another: the TV's own launcher came back (some TVs turn it on
    // again at a restart) and outranks this app, so the override has to take over again.
    internal fun accessibilityFallbackAllowed(context: Context): Boolean = !wasNativeHome(context) || isHomeRoleHeld(context)

    private const val STOCK_OFF = "stock_launcher_off"

    /** The TV's own launcher was turned off or removed from this app. */
    fun stockTurnedOff(context: Context): Boolean = preferences(context).getBoolean(STOCK_OFF, false)

    fun setStockTurnedOff(context: Context, off: Boolean) = preferences(context).edit().putBoolean(STOCK_OFF, off).apply()

    internal fun allowAccessibilityFallback(context: Context) {
        preferences(context).edit().putBoolean(NATIVE_HOME_OBSERVED, false).apply()
    }

    /** A phone or tablet is never asked to become the launcher. */
    private fun isPhone(context: Context): Boolean = com.nuvio.tv.mobile.MobileMode.isPhoneDevice(context)

    internal const val AUTO_REQUEST_ATTEMPTED = "auto_home_request_attempted"
    internal const val REQUEST_FAILED = "native_home_request_failed"

    internal fun preferences(context: Context) =
        context.getSharedPreferences("launcher_capabilities", Context.MODE_PRIVATE)

    /** At most one automatic native dialog per installation. Manual retries remain available. */
    fun takeAutomaticRoleRequest(context: Context): Intent? {
        if (isPhone(context)) return null // A phone is not offered the launcher role
        val capabilities = LauncherCapabilities.detect(context)
        val prefs = preferences(context)
        if (capabilities.isDefaultHome || capabilities.accessibilityEnabled || capabilities.homeRoleHeld) {
            // Don't surprise an established user later if they deliberately choose another launcher.
            prefs.edit().putBoolean(AUTO_REQUEST_ATTEMPTED, true).apply()
            return null
        }
        if (!HomeCapabilityPolicy.shouldRequestNativeHome(
                attempted = prefs.getBoolean(AUTO_REQUEST_ATTEMPTED, false),
                defaultHome = capabilities.isDefaultHome,
                roleAvailable = capabilities.homeRoleAvailable,
                roleHeld = capabilities.homeRoleHeld,
                accessibilityEnabled = capabilities.accessibilityEnabled
            )) return null
        // Persist before creating/launching, including failures and process death in the dialog.
        if (!prefs.edit().putBoolean(AUTO_REQUEST_ATTEMPTED, true).commit()) return null
        return createHomeRoleRequest(context).also {
            if (it == null) recordRoleRequestResult(context, launchFailed = true)
        }
    }

    private const val ROLE_OFFER_PENDING = "home_role_offer_pending"
    private const val ROLE_OFFER_COUNT = "home_role_offer_count"
    private const val MAX_ROLE_OFFERS = 2

    /**
     * Called after an app update (no UI available): remember to offer the native HOME role the next
     * time Nuvio is in front. Capped so a user who declines is not nagged on every update.
     */
    fun markRoleOfferAfterUpdate(context: Context) {
        if (isPhone(context)) return // Fork
        val prefs = preferences(context)
        if (prefs.getInt(ROLE_OFFER_COUNT, 0) >= MAX_ROLE_OFFERS) return
        if (!accessibilityFallbackAllowed(context) || isDefaultHome(context)) return
        prefs.edit().putBoolean(ROLE_OFFER_PENDING, true).apply()
    }

    /** Returns the role request to launch (once per pending offer), or null. */
    fun takePendingRoleOffer(context: Context): Intent? {
        if (isPhone(context)) return null // Fork
        val prefs = preferences(context)
        if (!prefs.getBoolean(ROLE_OFFER_PENDING, false)) return null
        val count = prefs.getInt(ROLE_OFFER_COUNT, 0)
        if (!prefs.edit().putBoolean(ROLE_OFFER_PENDING, false).putInt(ROLE_OFFER_COUNT, count + 1).commit()) {
            return null
        }
        if (isDefaultHome(context)) return null
        return createHomeRoleRequest(context)
    }

    fun recordRoleRequestResult(context: Context, launchFailed: Boolean = false) {
        // A denial/no change is not proof of a firmware restriction. Only record thrown failures.
        preferences(context).edit().putBoolean(REQUEST_FAILED, launchFailed).apply()
    }

    /** The caller must launch this for a result, without NEW_TASK, so denial is observable. */
    fun createHomeRoleRequest(context: Context): Intent? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return runCatching {
            context.getSystemService(RoleManager::class.java)?.let(::createHomeRoleRequest)
        }.getOrNull()
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
    internal fun createHomeRoleRequest(roles: RoleManager): Intent? {
        if (!roles.isRoleAvailable(RoleManager.ROLE_HOME) || roles.isRoleHeld(RoleManager.ROLE_HOME)) {
            return null
        }
        return roles.createRequestRoleIntent(RoleManager.ROLE_HOME)
    }

    /** Try directly: package-visibility filtering is not a reason to skip system settings. */
    fun openHomeSettings(context: Context): Boolean = runCatching {
        context.startActivity(
            Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.isSuccess
}
