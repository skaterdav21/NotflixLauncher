package com.nuvio.tv.core.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Launcher: the speed-up compile (after the phone setup, and again after each update) waits until the TV goes to
 * standby. Run straight away it took every core for about a minute just when the user was starting to use the
 * launcher, making those first minutes laggy. Remembered across restarts ([arm] at app start); retried at the next
 * standby if it fails. A partial wake lock keeps the TV awake for the few minutes it takes.
 */
object LauncherIdleCompile {
    private const val TAG = "LauncherIdleCompile"
    private const val PREFS = "launcher_idle_compile"
    private const val KEY_PENDING = "pending"

    @Volatile private var receiver: BroadcastReceiver? = null

    /** Asks for the compile at the next standby. */
    fun request(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_PENDING, true).apply()
        arm(context)
    }

    /** Listens for standby if a compile is waiting. Called at app start. */
    @Synchronized
    fun arm(context: Context) {
        val app = context.applicationContext
        if (receiver != null || !app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_PENDING, false)) return
        val listener = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                disarm(app)
                run(app)
            }
        }
        receiver = listener
        runCatching { app.registerReceiver(listener, IntentFilter(Intent.ACTION_SCREEN_OFF)) }.onFailure { receiver = null }
    }

    @Synchronized
    private fun disarm(app: Context) {
        receiver?.let { runCatching { app.unregisterReceiver(it) } }
        receiver = null
    }

    private fun run(app: Context) {
        val setup = runCatching { LocalAdbSetupFactory.create(app) }.getOrNull() ?: return
        val power = app.getSystemService(PowerManager::class.java)
        val wake = power?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nuvio:idle-compile")?.apply { acquire(6 * 60_000L) }
        CoroutineScope(Dispatchers.Default).launch {
            try {
                val result = withTimeoutOrNull(5 * 60_000L) { setup.run(DeviceAction.OPTIMIZE_SPEED, null) }
                Log.i(TAG, "Compile at standby: ${result?.fold({ it }, { "failed: ${it.message}" }) ?: "timed out"}")
                if (result?.isSuccess == true) {
                    app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_PENDING, false).apply()
                } else {
                    arm(app) // try again at the next standby
                }
            } finally {
                runCatching { if (wake?.isHeld == true) wake.release() }
            }
        }
    }
}
