package com.nuvio.tv.core.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first

/**
 * Whether another app is on screen in front of the launcher. Nuvio One's keep-up-to-date work was written for an app
 * people close; a launcher stays alive behind every other app, so that work waits here while something else is
 * watched, the same way it already waits for Nuvio's own player. While the TV is in standby nothing is on screen,
 * so the work is free to run then.
 */
object LauncherInFront {
    private val activityStarted = MutableStateFlow(true)
    private val screenOn = MutableStateFlow(true)

    /** False while the TV is in standby. */
    val screenIsOn: StateFlow<Boolean> = screenOn

    /** Whether the launcher is what's on screen: it turns true when someone comes back to it or wakes the TV. */
    val onScreen: Flow<Boolean> = combine(activityStarted, screenOn) { started, on -> started && on }.distinctUntilChanged()

    /** Waits while another app is in front of the launcher (and the screen is on). */
    suspend fun await() {
        if (activityStarted.value || !screenOn.value) return
        combine(activityStarted, screenOn) { started, on -> started || !on }.first { it }
    }

    /** Called once by [LauncherHost] when the activity is created. */
    internal fun observe(activity: ComponentActivity) {
        activity.lifecycle.addObserver(LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> activityStarted.value = true
                Lifecycle.Event.ON_STOP -> activityStarted.value = false
                else -> Unit
            }
        })
        if (screenReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                screenOn.value = intent.action != Intent.ACTION_SCREEN_OFF
                if (!screenOn.value) com.nuvio.tv.core.media.NowPlaying.onScreenOff()
                StartPageReturn.screenChanged(screenOn.value) // Fork: waking keeps the page you were on
                if (screenOn.value) WakeFocusRescue.check(WakeFocusRescue.AFTER_SCREEN_ON_MS)
            }
        }
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON) }
        runCatching { activity.applicationContext.registerReceiver(receiver, filter) }
            .onSuccess { screenReceiver = receiver }
    }

    private var screenReceiver: BroadcastReceiver? = null
}
