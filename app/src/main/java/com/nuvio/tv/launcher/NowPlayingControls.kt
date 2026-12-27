package com.nuvio.tv.launcher

import android.content.Context
import androidx.annotation.StringRes
import com.nuvio.tv.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The buttons the Now Playing card can have, in their order on it. */
enum class NowPlayingControl(@StringRes val labelRes: Int, val onByDefault: Boolean = true) {
    PREVIOUS(R.string.now_playing_previous, onByDefault = false),
    PLAY(R.string.now_playing_control_play),
    NEXT(R.string.now_playing_next),
    FAVORITE(R.string.now_playing_control_favorite)
}

/** Which buttons the Now Playing card has, on Home and in the gear panel (Settings > Launcher > Now Playing). */
object NowPlayingControls {
    // LauncherNowPlayingSettings' store, so Settings Sync carries it.
    private const val PREFS = "launcher_now_playing"
    private const val KEY = "card_controls"
    private val DEFAULT = NowPlayingControl.entries.filterTo(mutableSetOf()) { it.onByDefault }.toSet()
    @Volatile private var loaded = false
    private val _shown = MutableStateFlow(DEFAULT)

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun shown(context: Context): StateFlow<Set<NowPlayingControl>> {
        if (!loaded) reload(context)
        return _shown.asStateFlow()
    }

    fun setShown(context: Context, control: NowPlayingControl, on: Boolean) {
        val now = shown(context).value
        val next = if (on) now + control else now - control
        prefs(context).edit().putString(KEY, next.joinToString(",") { it.name }).apply()
        set(next)
    }

    /** Settings Sync wrote this from another TV: read it again. */
    fun reload(context: Context) = set(
        prefs(context).getString(KEY, null)?.split(",")?.let { saved -> NowPlayingControl.entries.filter { it.name in saved }.toSet() } ?: DEFAULT
    )

    private fun set(controls: Set<NowPlayingControl>) {
        _shown.value = controls
        loaded = true
    }
}
