package com.nuvio.tv.ui.screens.profile

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

/**
 * After the idle limit (15 minutes unless the user changed it in Settings -> Profile; see [ProfileIdleStore])
 * with no remote or touch input, the app returns to the profile picker.
 * Fork file; MainActivity calls [touch] on every input and shows [ProfileIdleReturn] next to its
 * existing "switch profile" action.
 *
 * It never fires while something is playing (video, Live TV or music: [AudioManager.isMusicActive]), so
 * a movie watched without touching the remote is left alone, and the clock only runs while the app is
 * on screen, so coming back from another app or an external player starts a fresh 15 minutes.
 */
object ProfileIdle {
    private const val CHECK_EVERY_MS = 20_000L

    @Volatile
    private var lastInputAt = SystemClock.elapsedRealtime()

    fun touch() {
        lastInputAt = SystemClock.elapsedRealtime()
    }

    internal fun idleFor(): Long = SystemClock.elapsedRealtime() - lastInputAt

    internal fun checkEveryMs() = CHECK_EVERY_MS
}

/** The saved idle limit, in minutes. 0 means never. */
object ProfileIdleStore {
    private const val PREFS = "launcher_profile_idle"
    private const val KEY = "minutes"
    private const val KEY_STANDBY = "on_standby"
    const val DEFAULT_MINUTES = 15
    val OPTIONS_MINUTES = listOf(0, 5, 10, 15, 30, 60, 120) // Off first

    private val _minutes = kotlinx.coroutines.flow.MutableStateFlow(-1)
    val minutes: kotlinx.coroutines.flow.StateFlow<Int> = _minutes

    fun get(context: Context): Int {
        if (_minutes.value < 0) {
            _minutes.value = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY, DEFAULT_MINUTES)
        }
        return _minutes.value
    }

    private val _onStandby = kotlinx.coroutines.flow.MutableStateFlow<Boolean?>(null)
    /** "Return to Profile Picker on Standby": the picker as soon as the TV goes off (owner, Dec 20). Off by default. */
    val onStandby: kotlinx.coroutines.flow.StateFlow<Boolean?> = _onStandby

    fun onStandby(context: Context): Boolean = _onStandby.value
        ?: context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_STANDBY, false)
            .also { _onStandby.value = it }

    fun setOnStandby(context: Context, on: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_STANDBY, on).apply()
        _onStandby.value = on
    }

    /** Settings Sync wrote this from another TV: read it again. */
    fun reload(context: Context) { _minutes.value = -1; get(context); _onStandby.value = null; onStandby(context) }

    fun set(context: Context, minutes: Int) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY, minutes).apply()
        _minutes.value = minutes
    }
}

/**
 * [enabled] is true when there is a picker to go back to (several profiles, or a PIN). Never with "Remember last
 * profile" on: that setting means the user doesn't want the picker, and the screensaver plays no sound, so its
 * posters used to count as idle and drop them on the picker.
 */
@Composable
fun ProfileIdleReturn(enabled: Boolean, screensaverShowing: Boolean = false, onIdle: () -> Unit) {
    val context = LocalContext.current
    val rememberLastProfile by remember {
        dagger.hilt.android.EntryPointAccessors.fromApplication(
            context.applicationContext, com.nuvio.tv.livetv.startup.LiveTvStartupEntryPoint::class.java
        ).profileManager().rememberLastProfileEnabled
    }.collectAsState()
    if (!enabled || rememberLastProfile) return
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val onIdleNow by rememberUpdatedState(onIdle)
    // The screensaver isn't interrupted by the picker: time up while it shows means the picker comes when it's woken.
    val saverShowing by rememberUpdatedState(screensaverShowing)
    var dueAfterSaver by remember { mutableStateOf(false) }
    LaunchedEffect(screensaverShowing) {
        if (!screensaverShowing && dueAfterSaver) {
            dueAfterSaver = false
            ProfileIdle.touch()
            onIdleNow()
        }
    }
    // The TV going to standby: the picker is already up when it wakes, if they asked for that.
    LaunchedEffect(Unit) {
        com.nuvio.tv.core.launcher.StartPageReturn.screenOn.collect { on ->
            if (!on && ProfileIdleStore.onStandby(context)) {
                ProfileIdle.touch()
                dueAfterSaver = false
                onIdleNow()
            }
        }
    }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            ProfileIdle.touch()
            while (true) {
                delay(ProfileIdle.checkEveryMs())
                val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                if (audio?.isMusicActive == true) {
                    ProfileIdle.touch()
                } else {
                    val limitMinutes = ProfileIdleStore.get(context)
                    if (saverShowing) {
                        if (limitMinutes > 0 && ProfileIdle.idleFor() >= limitMinutes * 60_000L) dueAfterSaver = true
                    } else if (limitMinutes > 0 && ProfileIdle.idleFor() >= limitMinutes * 60_000L) {
                        ProfileIdle.touch()
                        onIdleNow()
                    }
                }
            }
        }
    }
}
