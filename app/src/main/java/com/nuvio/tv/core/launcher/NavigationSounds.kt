package com.nuvio.tv.core.launcher

import android.content.Context
import android.media.AudioManager
import android.view.KeyEvent
import com.nuvio.tv.ui.navigation.Screen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * A system click when the D-pad moves focus (Settings → Launcher, off by default). Compose consumes a
 * D-pad press only when it moves focus, so a consumed press clicks and one at a row's edge stays silent.
 * Silent on the player screens, where the D-pad seeks or changes channel.
 */
object NavigationSounds {
    private const val PREFS = "launcher_navigation_sounds"
    private const val KEY_ON = "enabled"
    private val playbackRoutes = listOf(
        Screen.Player.route.substringBefore('/'),
        Screen.LiveTvPlayer.route,
        Screen.LiveTvMultiview.route,
        Screen.SportsMultiview.route,
    )

    private val _enabled = MutableStateFlow(false)
    private var loaded = false

    /** The current Navigation route, set by `LauncherNavigationEffects`. */
    @Volatile
    var route: String? = null

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun enabled(context: Context): StateFlow<Boolean> {
        if (!loaded) { _enabled.value = prefs(context).getBoolean(KEY_ON, false); loaded = true }
        return _enabled.asStateFlow()
    }

    fun setEnabled(context: Context, on: Boolean) {
        enabled(context); _enabled.value = on; prefs(context).edit().putBoolean(KEY_ON, on).apply()
    }

    /** After the activity dispatched [event]; [handled] is whether something consumed it. */
    fun onKeyDispatched(context: Context, event: KeyEvent, handled: Boolean) {
        if (!handled || event.action != KeyEvent.ACTION_DOWN || !enabled(context).value) return
        val effect = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> AudioManager.FX_FOCUS_NAVIGATION_LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> AudioManager.FX_FOCUS_NAVIGATION_RIGHT
            KeyEvent.KEYCODE_DPAD_UP -> AudioManager.FX_FOCUS_NAVIGATION_UP
            KeyEvent.KEYCODE_DPAD_DOWN -> AudioManager.FX_FOCUS_NAVIGATION_DOWN
            else -> return
        }
        val r = route
        if (r != null && playbackRoutes.any { r == it || r.startsWith("$it/") || r.startsWith("$it?") }) return
        // The volume overload plays even when the TV's own "touch sounds" are off: this switch is the user's choice.
        (context.getSystemService(Context.AUDIO_SERVICE) as AudioManager).playSoundEffect(effect, -1f)
    }
}
