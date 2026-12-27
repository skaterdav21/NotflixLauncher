package com.nuvio.tv.ui.screens.home

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import com.nuvio.tv.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** The profile whose picture is Home's settings button, or a button beside it; [onSwitch] goes to the profile picker. */
data class HomeProfile(
    val name: String,
    val colorHex: String,
    val avatarImageUrl: String?,
    val onSwitch: () -> Unit
)

/** Set by `MainActivity` when there is more than one profile; null leaves the gear, as there is nothing to switch to. */
val LocalHomeProfile = compositionLocalOf<HomeProfile?> { null }

/**
 * What sits at the top right of Home, in its stock order, left to right. [hiddenBy] is the switch that takes it away
 * ([LauncherClockVisibility]); null: it always shows.
 */
internal enum class HomeTopBarItem(@StringRes val labelRes: Int, val hiddenBy: LauncherClockVisibility.Spot? = null) {
    NOW_PLAYING(R.string.home_top_bar_now_playing, LauncherClockVisibility.Spot.HOME_NOW_PLAYING),
    VPN(R.string.home_top_bar_vpn, LauncherClockVisibility.Spot.HOME_VPN_BADGE),
    TV_INPUTS(R.string.profile_tv_inputs_label, LauncherClockVisibility.Spot.HOME_TV_INPUTS),
    WEATHER(R.string.home_top_bar_weather, LauncherClockVisibility.Spot.HOME_WEATHER),
    NOTIFICATIONS(R.string.top_bar_notifications, LauncherClockVisibility.Spot.NOTIFICATIONS_BUTTON),
    PROFILE(R.string.home_top_bar_profile, LauncherClockVisibility.Spot.HOME_PROFILE),
    SETTINGS(R.string.home_top_bar_profile_settings),
    CLOCK(R.string.home_top_bar_clock, LauncherClockVisibility.Spot.HOME_CLOCK);

    /** Plain text on the page, with no button around it. */
    val isText: Boolean get() = this == CLOCK || this == WEATHER
}

/**
 * The order of Home's top bar (Settings → Launcher → Quick Settings Bar → Arrange Your Info Bar), stored in the same file as
 * [LauncherClockVisibility] so Settings Sync carries it to the other TVs.
 */
internal object HomeTopBarOrder {
    private const val PREFS = "launcher_clock"
    /** New in 1.2.6 with a new stock order; a bar from before is carried over ([InfoBarCarryOver]). */
    const val KEY = "info_bar_order"
    private val _order = MutableStateFlow<List<HomeTopBarItem>?>(null)
    val flow: StateFlow<List<HomeTopBarItem>?> = _order

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .also { InfoBarCarryOver.run(context, it) }

    fun get(context: Context): List<HomeTopBarItem> =
        _order.value ?: parseStoredOrder(prefs(context).getString(KEY, null), HomeTopBarItem.entries).also { _order.value = it }

    fun set(context: Context, order: List<HomeTopBarItem>) {
        prefs(context).edit().putString(KEY, order.joinToString(",") { it.name }).apply()
        _order.value = order
    }

    /** Settings Sync wrote this from another TV: read it again. */
    fun reload(context: Context) { _order.value = null; get(context) }
}

/** [stock] in the [stored] order (names split by commas), each once: unknown names are dropped, missing ones go after their stock neighbour. */
internal fun <T : Enum<T>> parseStoredOrder(stored: String?, stock: List<T>): List<T> {
    val order = stored.orEmpty().split(',')
        .mapNotNull { name -> stock.firstOrNull { it.name == name } }
        .distinct().toMutableList()
    stock.forEachIndexed { i, item ->
        if (item !in order) order.add(if (i == 0) 0 else order.indexOf(stock[i - 1]) + 1, item)
    }
    return order
}

/** The top bar's order, as a Composable value that follows Settings. */
@Composable
internal fun rememberHomeTopBarOrder(): List<HomeTopBarItem> {
    val context = LocalContext.current
    val order by HomeTopBarOrder.flow.collectAsState()
    return order ?: HomeTopBarOrder.get(context)
}
