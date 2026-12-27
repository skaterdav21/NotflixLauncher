package com.nuvio.tv.ui.screens.home

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import com.nuvio.tv.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** The gear panel's tiles, in their stock order. */
internal enum class HomeQuickTile(@StringRes val labelRes: Int) {
    APPS(R.string.apps_title),
    NUVIO_SETTINGS(R.string.home_drawer_nuvio_settings),
    LIBRARY(R.string.quick_settings_library),
    CAMERAS(R.string.cameras_title),
    /** Pauses everything that plays after a while ([com.nuvio.tv.core.media.SleepTimer]). */
    SLEEP_TIMER(R.string.music_settings_sleep_timer),
    /** Only while Watch Party is available. */
    WATCH_PARTY(R.string.party_title),
    SCREENSAVER(R.string.quick_settings_screensaver),
    NETWORK(R.string.quick_settings_network),
    BLUETOOTH(R.string.quick_settings_bluetooth),
    DISPLAY(R.string.quick_settings_display),
    /** Only while the TV has inputs and their button in the top bar is hidden. */
    TV_INPUTS(R.string.profile_tv_inputs_label),
    AUDIO_OUTPUT(R.string.quick_settings_audio_output),
    ACCESSIBILITY(R.string.quick_settings_accessibility),
    GOOGLE_HOME(R.string.quick_settings_google_home)
}

/**
 * The order of the gear panel's tiles and which are hidden (hold OK on a tile; Settings → Launcher → Quick Settings
 * Bar → Hidden Tiles brings them back). Stored with [HomeTopBarOrder] so Settings Sync carries it to the other TVs.
 */
internal object HomeQuickTiles {
    data class State(val order: List<HomeQuickTile>, val hidden: Set<HomeQuickTile>)

    private const val PREFS = "launcher_clock"
    private const val KEY_ORDER = "panel_tile_order"
    private const val KEY_HIDDEN = "panel_hidden_tiles"
    private val _state = MutableStateFlow<State?>(null)
    val flow: StateFlow<State?> = _state

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun get(context: Context): State = _state.value ?: State(
        order = parseStoredOrder(prefs(context).getString(KEY_ORDER, null), HomeQuickTile.entries),
        hidden = prefs(context).getString(KEY_HIDDEN, null).orEmpty().split(',')
            .mapNotNull { name -> HomeQuickTile.entries.firstOrNull { it.name == name } }.toSet()
    ).also { _state.value = it }

    /** Moves [tile] by [step] places among the tiles on screen ([visible]), stepping over the hidden ones between them. */
    fun move(context: Context, tile: HomeQuickTile, step: Int, visible: List<HomeQuickTile>) {
        val target = visible.getOrNull(visible.indexOf(tile) + step) ?: return
        if (target == tile) return
        val order = get(context).order - tile
        val at = order.indexOf(target) + if (step > 0) 1 else 0
        save(context, get(context).copy(order = order.take(at) + tile + order.drop(at)))
    }

    fun setHidden(context: Context, tile: HomeQuickTile, hidden: Boolean) {
        val now = get(context)
        save(context, now.copy(hidden = if (hidden) now.hidden + tile else now.hidden - tile))
    }

    private fun save(context: Context, state: State) {
        prefs(context).edit()
            .putString(KEY_ORDER, state.order.joinToString(",") { it.name })
            .putString(KEY_HIDDEN, state.hidden.joinToString(",") { it.name })
            .apply()
        _state.value = state
    }

    /** Settings Sync wrote this from another TV: read it again. */
    fun reload(context: Context) { _state.value = null; get(context) }
}

/** The tiles' order and the hidden ones, as a Composable value that follows changes. */
@Composable
internal fun rememberHomeQuickTiles(): HomeQuickTiles.State {
    val context = LocalContext.current
    val state by HomeQuickTiles.flow.collectAsState()
    return state ?: HomeQuickTiles.get(context)
}
