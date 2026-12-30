package com.nuvio.tv.core.launcher

import android.content.Context
import android.view.KeyEvent
import com.nuvio.tv.core.ui.SoftUiSounds
import com.nuvio.tv.ui.navigation.Screen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * A soft tick when the D-pad moves focus (Settings → Launcher, on unless turned off). Compose consumes a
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

    private const val VOLUME = 0.7f
    /** A held arrow ticks quieter, and at most this often, so scrolling never turns into a rattle. */
    private const val HELD_VOLUME = 0.4f
    private const val HELD_GAP_MS = 110L
    private var lastTickAt = 0L

    private val _enabled = MutableStateFlow(true)
    private var loaded = false

    /** The current Navigation route, set by `LauncherNavigationEffects`. */
    @Volatile
    var route: String? = null

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun enabled(context: Context): StateFlow<Boolean> {
        if (!loaded) { _enabled.value = prefs(context).getBoolean(KEY_ON, true); loaded = true }
        return _enabled.asStateFlow()
    }

    fun setEnabled(context: Context, on: Boolean) {
        enabled(context); _enabled.value = on; prefs(context).edit().putBoolean(KEY_ON, on).apply()
    }

    /** How loud this press ticks, or null when a held arrow should stay quiet this time. */
    internal fun volumeFor(held: Boolean, sinceLastMs: Long): Float? = when {
        !held -> VOLUME
        sinceLastMs < HELD_GAP_MS -> null
        else -> HELD_VOLUME
    }

    /** After the activity dispatched [event]; [handled] is whether something consumed it. */
    fun onKeyDispatched(context: Context, event: KeyEvent, handled: Boolean) {
        if (!handled || event.action != KeyEvent.ACTION_DOWN || !enabled(context).value) return
        if (event.keyCode !in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT) return
        val r = route
        if (r != null && playbackRoutes.any { r == it || r.startsWith("$it/") || r.startsWith("$it?") }) return
        val volume = volumeFor(held = event.repeatCount > 0, sinceLastMs = event.eventTime - lastTickAt) ?: return
        lastTickAt = event.eventTime
        SoftUiSounds.play(context, SoftUiSounds.Tone.MOVE, volume)
    }
}
