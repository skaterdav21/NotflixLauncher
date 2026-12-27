package com.nuvio.tv.core.launcher

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import com.nuvio.tv.MainActivity

/**
 * Wake-up Recovery (Settings -> Launcher, on by default on TCL TVs). From Aperture's TCL fix (Dec 20, commit 2ced72b):
 * on a TCL Google TV with its own launcher turned off, Home could be on screen after standby with the remote doing
 * nothing until Home was pressed again, and the TV's setup recovery screen could come up instead of the Home app.
 *
 * The Home helper (the accessibility service) normally switches itself off once Nuvio is the Home app; with this on it
 * stays, and after each wake looks at 400, 1,200 and 2,500 ms. If the TV's own home screen is in front, it starts Nuvio
 * as Home (ACTION_MAIN + CATEGORY_HOME, as Android does). If an app was playing when the TV went to sleep and a home
 * screen (the TV's or Nuvio's) comes up over it within five seconds of waking, that app is brought back once instead,
 * so waking never interrupts what was on. A remote key in that time cancels it. Pop-ups never count as a screen.
 */
internal class WakeHomeRecovery(private val service: AccessibilityService, private val goHome: () -> Unit) {
    private val handler = Handler(Looper.getMainLooper())
    private var foregroundApp: String? = null
    private var sleeping = false
    private var appAtSleep: String? = null
    private var restoreUntil = 0L
    private var stockHomeInFront = false
    private var attached = false
    private val check = Runnable { reclaim() }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    sleeping = true
                    appAtSleep = foregroundApp
                    restoreUntil = 0L
                    handler.removeCallbacks(check)
                    return
                }
                Intent.ACTION_SCREEN_ON -> {
                    sleeping = false
                    if (appAtSleep != null) restoreUntil = SystemClock.elapsedRealtime() + RESTORE_WINDOW_MS
                }
            }
            if (!sleeping) schedule()
        }
    }

    fun attach() {
        if (attached) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_DREAMING_STOPPED)
        }
        attached = runCatching {
            ContextCompat.registerReceiver(service, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }.isSuccess
    }

    fun detach() {
        handler.removeCallbacks(check)
        if (attached) runCatching { service.unregisterReceiver(receiver) }
        attached = false
    }

    /** Every window change, before the service's own handling. */
    fun onWindow(pkg: String, cls: String) {
        if (sleeping) return
        // Pop-ups (volume bar, dialogs, keyboards) say nothing about which screen the TV is on.
        if (pkg == "android" || pkg == "com.android.systemui" || cls.startsWith("android.")) return
        val stockHome = isStockHome(pkg, cls)
        val homeWindow = stockHome || (pkg == service.packageName && cls == MainActivity::class.java.name)
        if (homeWindow && enabled(service) && restorePreviousApp()) return
        when {
            homeWindow -> foregroundApp = null
            pkg != service.packageName && pkg !in DeviceCommands.SETUP_FALLBACKS -> {
                if (pkg != appAtSleep) clearWakeTarget()
                foregroundApp = pkg
            }
        }
        stockHomeInFront = stockHome
    }

    /** The user moving around after waking: whatever is on screen now is what they want. */
    fun onKey(event: KeyEvent) {
        if (!sleeping && event.action == KeyEvent.ACTION_DOWN && event.keyCode in NAVIGATION_KEYS) clearWakeTarget()
    }

    private fun schedule() {
        handler.removeCallbacks(check)
        CHECKS_MS.forEach { handler.postDelayed(check, it) }
    }

    private fun reclaim() {
        if (sleeping || !enabled(service) || HomeForegroundDelivery.isResumed || !stockHomeInFront) return
        Log.i(TAG, "Wake: the TV's own home screen is in front")
        if (!restorePreviousApp()) {
            clearWakeTarget()
            goHome()
        }
    }

    /** Brings the app that was on at sleep back once, without clearing its task (it keeps its place). */
    private fun restorePreviousApp(): Boolean {
        val pkg = appAtSleep ?: return false
        val inTime = SystemClock.elapsedRealtime() < restoreUntil
        clearWakeTarget()
        if (!inTime) return false
        val pm = service.packageManager
        val launch = pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg) ?: return false
        return runCatching {
            launch.flags = Intent.FLAG_ACTIVITY_NEW_TASK
            service.startActivity(launch)
            handler.removeCallbacks(check)
            stockHomeInFront = false
            Log.i(TAG, "Wake: brought $pkg back over the home screen")
            true
        }.getOrDefault(false)
    }

    private fun clearWakeTarget() {
        appAtSleep = null
        restoreUntil = 0L
    }

    companion object {
        private const val TAG = "WakeHomeRecovery"
        private const val PREFS = "wake_home_recovery"
        private const val KEY_ON = "on"
        private const val RESTORE_WINDOW_MS = 5_000L
        private val CHECKS_MS = listOf(400L, 1_200L, 2_500L)
        private val NAVIGATION_KEYS = setOf(
            KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN
        )

        /** The TV's own home *screen* only: not its apps list, settings or quick-settings panel. */
        private fun isStockHome(pkg: String, cls: String): Boolean = when (pkg) {
            "com.google.android.apps.tv.launcherx" -> cls.endsWith("HomeActivity")
            "com.google.android.tvlauncher", "com.google.android.leanbacklauncher" -> cls.contains("MainActivity") || cls.contains("HomeActivity")
            else -> false
        }

        /** On by default on TCL TVs, where the problem was seen; off elsewhere unless turned on. */
        fun enabled(context: Context): Boolean =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ON, isTcl())

        fun setEnabled(context: Context, on: Boolean) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ON, on).apply()
            // The helper has to be running for this to work: switch it back on where the app may.
            if (on) AccessibilityWatchdog.ensureEnabled(context)
        }

        private fun isTcl(): Boolean =
            listOf(Build.MANUFACTURER, Build.BRAND).any { it.orEmpty().contains("tcl", ignoreCase = true) }
    }
}
