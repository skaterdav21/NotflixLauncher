package com.nuvio.tv.core.media

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.nuvio.tv.core.launcher.AndroidButtonActionPlatformBridge
import com.nuvio.tv.music.InAppMusic
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * The one sleep timer, for everything that plays: Music, radio, Live TV, films, nuTube and other apps. The gear
 * panel's tile, Music and Live TV all set this same one. An alarm ends it, so it also works when Android has closed
 * Nuvio behind another app. Main thread only.
 */
object SleepTimer {
    /** Running until [endsAt] (elapsedRealtime), set for [minutes]. */
    data class Running(val minutes: Int, val endsAt: Long)

    /** The lengths to choose from, in minutes. */
    val OPTIONS = listOf(15, 30, 45, 60, 90, 120)

    private const val TAG = "SleepTimer"
    private const val PREFS = "launcher_sleep_timer"
    private const val KEY_MINUTES = "minutes"
    private const val KEY_ENDS_AT = "ends_at"
    /** An alarm later than this waited for a sleeping TV to wake up: what plays by then was just started. */
    internal const val LATE_MS = 60_000L

    private val _running = MutableStateFlow<Running?>(null)
    private var loaded = false

    private val _fired = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** The time is up: sent just before everything is paused. */
    val fired: SharedFlow<Unit> = _fired.asSharedFlow()

    /** The timer now, or null when it's off. */
    fun running(context: Context): StateFlow<Running?> {
        if (!loaded) {
            loaded = true
            val prefs = prefs(context)
            // No alarm any more (the TV restarted): what was saved is over.
            _running.value = if (alarm(context, PendingIntent.FLAG_NO_CREATE) == null) null
            else Running(prefs.getInt(KEY_MINUTES, 0), prefs.getLong(KEY_ENDS_AT, 0L)).takeIf { it.minutes > 0 }
        }
        return _running
    }

    /** Starts (over) at [minutes]; null switches it off. */
    fun set(context: Context, minutes: Int?) {
        loaded = true
        if (minutes == null) return clear(context)
        val timer = Running(minutes, SystemClock.elapsedRealtime() + minutes * 60_000L)
        prefs(context).edit().putInt(KEY_MINUTES, minutes).putLong(KEY_ENDS_AT, timer.endsAt).apply()
        _running.value = timer
        val alarms = context.getSystemService(AlarmManager::class.java)
        val pending = alarm(context, PendingIntent.FLAG_UPDATE_CURRENT) ?: return
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()
        // Not a wake-up alarm: a TV that is asleep plays nothing.
        if (exact) alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME, timer.endsAt, pending)
        else alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME, timer.endsAt, pending)
    }

    private fun clear(context: Context) {
        alarm(context, PendingIntent.FLAG_NO_CREATE)?.let {
            context.getSystemService(AlarmManager::class.java).cancel(it)
            it.cancel()
        }
        prefs(context).edit().clear().apply()
        _running.value = null
    }

    internal fun onAlarm(context: Context) {
        val timer = running(context).value ?: return
        clear(context)
        val late = SystemClock.elapsedRealtime() - timer.endsAt
        if (late > LATE_MS) return
        Log.i(TAG, "Time is up: pausing everything")
        _fired.tryEmit(Unit)
        NowPlaying.dropResume()
        InAppMusic.pauseForVideo()
        pauseOthers(context)
    }

    /**
     * Films, nuTube and other apps. Pause as the remote sends it reaches the player used last; taking the sound for a
     * moment pauses the rest, since a player that loses it for good doesn't carry on by itself. Android 15 can refuse
     * the second while another app is in front.
     */
    private fun pauseOthers(context: Context) {
        AndroidButtonActionPlatformBridge(context).dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE)
        val audio = context.getSystemService(AudioManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                .build()
            audio.requestAudioFocus(request)
            audio.abandonAudioFocusRequest(request)
        } else {
            @Suppress("DEPRECATION")
            audio.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
            @Suppress("DEPRECATION")
            audio.abandonAudioFocus(null)
        }
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun alarm(context: Context, flag: Int): PendingIntent? = PendingIntent.getBroadcast(
        context.applicationContext, 0, Intent(context.applicationContext, SleepTimerReceiver::class.java),
        flag or PendingIntent.FLAG_IMMUTABLE
    )

    /** Whole minutes left, the last one counting as 1. */
    internal fun minutesLeft(endsAt: Long, now: Long): Int = (((endsAt - now).coerceAtLeast(1L) + 59_999L) / 60_000L).toInt()
}

/** The alarm that ends [SleepTimer]. */
class SleepTimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = SleepTimer.onAlarm(context)
}

/** Minutes left on the sleep timer, kept up to date, or null when it's off. */
@Composable
fun rememberSleepTimerMinutesLeft(): Int? {
    val context = LocalContext.current
    val timer = SleepTimer.running(context).collectAsState().value ?: return null
    var now by remember(timer) { mutableStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(timer) {
        while (true) {
            // To the moment the number changes.
            delay((timer.endsAt - now).coerceAtLeast(1L).let { (it - 1) % 60_000L + 1 })
            now = SystemClock.elapsedRealtime()
        }
    }
    return SleepTimer.minutesLeft(timer.endsAt, now)
}
