package com.nuvio.tv.core.launcher

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.MainActivity
import com.nuvio.tv.R

/**
 * Safe mode for a start-up crash loop. As the Home app, Nuvio is opened again each time it closes, so a crash
 * soon after start repeats forever with no way into Settings (crashes close it silently). When it has gone
 * [DEATHS] times in a row before the person used it, Home opens [LauncherSafeModeActivity] instead.
 *
 * A start counts as fine once Home has been on screen for [SETTLE_MS] or the person leaves it (onPause), so being
 * closed in the background (Android short of memory) never counts. A new version starts counting again.
 */
object LauncherSafeMode {
    private const val PREFS = "launcher_safe_mode"
    private const val KEY_PENDING = "pending"
    private const val KEY_DEATHS = "deaths"
    private const val KEY_VERSION = "version"
    private const val DEATHS = 3
    private const val SETTLE_MS = 90_000L

    @Volatile private var counted = false

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** First thing in MainActivity.onCreate: true when it opened safe mode instead (the activity has finished). */
    fun redirect(activity: Activity): Boolean {
        val p = prefs(activity)
        if (!counted) {
            counted = true
            if (p.getInt(KEY_VERSION, -1) != BuildConfig.VERSION_CODE) {
                p.edit().clear().putInt(KEY_VERSION, BuildConfig.VERSION_CODE).commit()
            }
            val deaths = if (p.getBoolean(KEY_PENDING, false)) p.getInt(KEY_DEATHS, 0) + 1 else 0
            p.edit().putBoolean(KEY_PENDING, true).putInt(KEY_DEATHS, deaths).commit()
            val app = activity.applicationContext
            if (deaths < DEATHS) Handler(Looper.getMainLooper()).postDelayed({ started(app) }, SETTLE_MS)
        }
        if (p.getInt(KEY_DEATHS, 0) < DEATHS) return false
        activity.startActivity(Intent(activity, LauncherSafeModeActivity::class.java))
        activity.finish()
        return true
    }

    /** Home was used (or stayed up): this start went fine. */
    fun started(context: Context) {
        val p = prefs(context)
        if (p.getBoolean(KEY_PENDING, false) && p.getInt(KEY_DEATHS, 0) < DEATHS) {
            p.edit().putBoolean(KEY_PENDING, false).putInt(KEY_DEATHS, 0).apply()
        }
    }

    /** Leaves safe mode: the next start is an ordinary one, and counted again. */
    internal fun reset(context: Context) {
        prefs(context).edit().putBoolean(KEY_PENDING, false).putInt(KEY_DEATHS, 0).commit()
        counted = false
    }
}

/** Plain views only (no Compose, Hilt or app data), so it opens even when the app's start-up is what fails. */
class LauncherSafeModeActivity : Activity() {
    override fun getResources(): android.content.res.Resources = com.nuvio.tv.core.util.LanguagePacks.attach(this, super.getResources())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (resources.displayMetrics.density * 32).toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(pad, pad, pad, pad)
            setBackgroundColor(0xFF0F0F12.toInt())
        }
        fun text(id: Int, size: Float) = TextView(this).apply {
            setText(id)
            textSize = size
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, pad / 2)
        }
        fun button(id: Int, onClick: () -> Unit) = Button(this).apply {
            setText(id)
            isAllCaps = false
            setOnClickListener { runCatching(onClick) }
        }
        column.addView(text(R.string.launcher_safe_mode_title, 26f))
        column.addView(text(R.string.launcher_safe_mode_body, 16f))
        val tryAgain = button(R.string.launcher_safe_mode_try_again) { openHome() }
        column.addView(tryAgain)
        column.addView(button(R.string.launcher_safe_mode_clear_guide) {
            // The guide is a cache, read again from the provider: the usual suspect in a start-up crash.
            deleteDatabase("livetv_guide2.db")
            deleteDatabase("livetv_posters.db")
            openHome()
        })
        column.addView(button(R.string.launcher_safe_mode_crash_report) {
            com.nuvio.tv.livetv.crash.CrashCatcher.openLastReport(this)
        })
        column.addView(button(R.string.launcher_safe_mode_tv_settings) {
            startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        })
        setContentView(column, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        tryAgain.requestFocus()
    }

    private fun openHome() {
        LauncherSafeMode.reset(this)
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        finish()
    }
}
