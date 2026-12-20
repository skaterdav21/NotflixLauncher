package com.nuvio.tv.core.launcher

import android.accessibilityservice.AccessibilityService
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.WindowManager
import androidx.core.content.ContextCompat
import com.nuvio.tv.MainActivity

/**
 * Home on Fire TV, where Amazon's launcher keeps the Home role and the Home key never reaches an accessibility
 * service. Ideas from FireFrame (Amazon's own Home broadcast, the instant cover) and dumbtv (launching from an alarm).
 * 1. Amazon's launcher sends [HOME_PRESSED] for every press, before its window shows; its window event is the backup.
 * 2. A blank accessibility overlay covers Amazon's home at once: overlays aren't held back like app launches.
 * 3. Android holds app launches for 5 seconds after Home, but not one fired by an alarm (system_server starts it).
 *    Setup sets the alarm delay to 0 ([DeviceCommands.fireAlarmNow]). Fire OS 8 only lets an app with a visible
 *    window start an activity, so the alarm is set once the cover has drawn.
 * 4. The cover goes once Nuvio is in front, or after [MAX_COVER_MS] in any case, so it can never stick.
 */
internal class FireTvHomeCover(private val service: AccessibilityService) {
    private val handler = Handler(Looper.getMainLooper())
    private val windows = service.getSystemService(WindowManager::class.java)
    private var cover: View? = null
    private var shownAt = 0L
    /** Amazon's Settings opens by starting Amazon's home first: that window is not a Home press. */
    private var settingsUntil = 0L

    private val homePressed = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (LauncherSetup.accessibilityFallbackAllowed(service)) show()
        }
    }

    fun attach() {
        runCatching {
            ContextCompat.registerReceiver(service, homePressed, IntentFilter(HOME_PRESSED), ContextCompat.RECEIVER_EXPORTED)
        }.onFailure { Log.w(TAG, "No Home broadcast; window events only", it) }
    }

    fun detach() {
        runCatching { service.unregisterReceiver(homePressed) }
        handler.removeCallbacksAndMessages(null)
        hide()
    }

    /** A window came up: Amazon's home is covered and replaced, Amazon's Settings is left alone. */
    fun onWindow(pkg: String) {
        val now = SystemClock.uptimeMillis()
        if (pkg == AMAZON_SETTINGS) {
            settingsUntil = now + SETTINGS_GRACE_MS
            hide()
        } else if (pkg == AMAZON_LAUNCHER && now > settingsUntil) {
            show()
        }
    }

    private fun show() {
        if (cover != null) return
        val view = View(service).apply { setBackgroundColor(android.graphics.Color.BLACK) }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.OPAQUE
        )
        if (runCatching { windows?.addView(view, params) }.isFailure || windows == null) {
            launchByAlarm()
            return
        }
        cover = view
        shownAt = SystemClock.uptimeMillis()
        // Launch once the cover is on screen (Fire OS 8 wants a visible window), then wait for Nuvio to be in front.
        view.post { launchByAlarm(); handler.post(watch) }
    }

    private val watch = object : Runnable {
        override fun run() {
            val waited = SystemClock.uptimeMillis() - shownAt
            when {
                cover == null -> Unit
                // One more frame so Nuvio has drawn before the cover lifts.
                HomeForegroundDelivery.isResumed -> handler.postDelayed({ hide() }, FRAME_MS)
                waited > MAX_COVER_MS -> hide()
                else -> handler.postDelayed(this, POLL_MS)
            }
        }
    }

    private fun hide() {
        handler.removeCallbacks(watch)
        cover?.let { runCatching { windows?.removeView(it) } }
        cover = null
    }

    private fun launchByAlarm() {
        val pressedAt = SystemClock.uptimeMillis()
        // Already in front: Home just goes to the home page, as on other TVs.
        if (HomeForegroundDelivery.deliver(pressedAt)) return
        val intent = Intent(service, MainActivity::class.java).apply {
            putExtra(LauncherHomeRequest.EXTRA_GO_HOME, true)
            putExtra(LauncherHomeRequest.EXTRA_HOME_PRESS_UPTIME_MS, pressedAt)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val pending = PendingIntent.getActivity(service, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val alarms = service.getSystemService(AlarmManager::class.java)
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms?.canScheduleExactAlarms() == true
        runCatching {
            if (exact) alarms!!.setExact(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime(), pending)
            else alarms!!.set(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime(), pending)
        }.onFailure {
            // No alarm: a plain start still gets there, after Android's 5-second hold.
            runCatching { service.startActivity(intent) }
        }
    }

    companion object {
        private const val TAG = "FireTvHomeCover"
        const val AMAZON_LAUNCHER = "com.amazon.tv.launcher"
        private const val AMAZON_SETTINGS = "com.amazon.tv.settings.v2"
        private const val HOME_PRESSED = "com.amazon.tv.launcher.HOME_PRESSED"
        private const val SETTINGS_GRACE_MS = 3_000L
        private const val MAX_COVER_MS = 6_000L
        private const val POLL_MS = 50L
        private const val FRAME_MS = 100L

        /** Only Fire TVs get the cover; every other TV keeps the takeover as it was. */
        fun forThisTv(service: AccessibilityService): FireTvHomeCover? =
            if (DebuggingStatus.family(service) == TvFamily.FIRE_TV) FireTvHomeCover(service) else null
    }
}
