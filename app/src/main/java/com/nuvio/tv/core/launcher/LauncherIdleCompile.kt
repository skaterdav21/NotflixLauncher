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
 * The speed-up compile. The setup's last screen can run it at once ([runNow]) and waits for it; Home is covered by
 * "Getting things set up" ([covering]) if it's still going there: run while the launcher was in use, it took
 * every core for about a minute. After an update it waits until the TV goes to standby. Remembered across restarts
 * ([arm] at app start); retried at the next standby if it fails. A partial wake lock keeps the TV awake meanwhile.
 */
object LauncherIdleCompile {
    private const val TAG = "LauncherIdleCompile"
    private const val PREFS = "launcher_idle_compile"
    private const val KEY_PENDING = "pending"
    private const val KEY_FAILS = "fails"
    /** Standbys in a row it may fail at before it stops trying until the next update or setup (#111). */
    private const val MAX_FAILS = 3

    @Volatile private var receiver: BroadcastReceiver? = null
    private val runningState = kotlinx.coroutines.flow.MutableStateFlow(false)
    /** The compile is going. */
    val running: kotlinx.coroutines.flow.StateFlow<Boolean> = runningState
    private val coveringState = kotlinx.coroutines.flow.MutableStateFlow(false)
    /** The compile chosen in the setup is still going: Home shows "Getting things set up" over everything. Never for one begun at standby: waking the TV must not find it locked (#111). */
    val covering: kotlinx.coroutines.flow.StateFlow<Boolean> = coveringState

    /** Compiles now instead of at standby (the setup's last screen, after [request]). */
    fun runNow(context: Context) {
        val app = context.applicationContext
        if (!app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_PENDING, false)) return
        disarm(app)
        run(app, cover = true)
    }

    /** Asks for the compile at the next standby. */
    fun request(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_PENDING, true).putInt(KEY_FAILS, 0).apply()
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

    private fun run(app: Context, cover: Boolean = false) {
        val setup = runCatching { LocalAdbSetupFactory.create(app) }.getOrNull() ?: run { arm(app); return } // retry at standby
        if (!runningState.compareAndSet(false, true)) return
        coveringState.value = cover
        val power = app.getSystemService(PowerManager::class.java)
        val wake = power?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nuvio:idle-compile")?.apply { acquire(7 * 60_000L) }
        CoroutineScope(Dispatchers.Default).launch {
            try {
                val result = withTimeoutOrNull(6 * 60_000L) /* the command's own wait is 5 min */ { setup.run(DeviceAction.OPTIMIZE_SPEED, null) }
                Log.i(TAG, "Compile at standby: ${result?.fold({ it }, { "failed: ${it.message}" }) ?: "timed out"}")
                val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                if (result?.isSuccess == true) {
                    prefs.edit().putBoolean(KEY_PENDING, false).putInt(KEY_FAILS, 0).apply()
                } else {
                    val fails = prefs.getInt(KEY_FAILS, 0) + 1
                    if (fails >= MAX_FAILS) {
                        // Give up until the next update: a TV that never answers mustn't show "Getting things set up" at every wake.
                        prefs.edit().putBoolean(KEY_PENDING, false).putInt(KEY_FAILS, 0).apply()
                        Log.i(TAG, "Compile at standby: failed $fails times in a row, not trying again until the next update")
                    } else {
                        prefs.edit().putInt(KEY_FAILS, fails).apply()
                        arm(app) // try again at the next standby
                    }
                }
            } finally {
                coveringState.value = false
                runningState.value = false
                runCatching { if (wake?.isHeld == true) wake.release() }
            }
        }
    }
}
