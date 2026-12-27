package com.nuvio.tv.mobile

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.tv.domain.model.DiscoverLocation
import com.nuvio.tv.livetv.model.LiveTvSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import org.json.JSONObject

/** A phone's own menu: which pages are in it, their order, the opening page and the pinned apps. */
internal data class OwnMenu(
    val order: String = "",
    val hidden: String = "",
    val openOn: String = "HOME",
    val liveTv: Boolean = true,
    val onDemand: Boolean = true,
    val onDemandInMenu: Boolean = true,
    val recordings: Boolean = true,
    val calendar: Boolean = false,
    val line: Boolean = true,
    val fit: Boolean = true,
    val sports: Boolean = true,
    val discover: String = DiscoverLocation.IN_SEARCH.name,
    /** As InstalledApps keeps them. */
    val pinned: String = "",
) {
    /** [s] with this menu. */
    fun over(s: LiveTvSettings) = s.copy(
        sideMenuOrder = order, sideMenuHidden = hidden, openOn = openOn, showInSidebar = liveTv, onDemandEnabled = onDemand,
        onDemandInSidebar = onDemandInMenu, recordingsInSidebar = recordings, calendarInMenu = calendar,
        sideMenuLine = line, sideMenuFit = fit,
    )

    /** This menu with the choices in [s]; what [LiveTvSettings] doesn't hold stays. */
    fun from(s: LiveTvSettings) = copy(
        order = s.sideMenuOrder, hidden = s.sideMenuHidden, openOn = s.openOn, liveTv = s.showInSidebar, onDemand = s.onDemandEnabled,
        onDemandInMenu = s.onDemandInSidebar, recordings = s.recordingsInSidebar, calendar = s.calendarInMenu,
        line = s.sideMenuLine, fit = s.sideMenuFit,
    )

    fun encode(): String = JSONObject()
        .put("order", order).put("hidden", hidden).put("openOn", openOn).put("liveTv", liveTv).put("onDemand", onDemand)
        .put("onDemandInMenu", onDemandInMenu).put("recordings", recordings).put("calendar", calendar).put("line", line)
        .put("fit", fit).put("sports", sports).put("discover", discover).put("pinned", pinned).toString()

    companion object {
        fun decode(text: String?): OwnMenu? = runCatching {
            val o = JSONObject(text ?: return null)
            val d = OwnMenu()
            OwnMenu(
                order = o.optString("order", d.order), hidden = o.optString("hidden", d.hidden), openOn = o.optString("openOn", d.openOn),
                liveTv = o.optBoolean("liveTv", d.liveTv), onDemand = o.optBoolean("onDemand", d.onDemand),
                onDemandInMenu = o.optBoolean("onDemandInMenu", d.onDemandInMenu), recordings = o.optBoolean("recordings", d.recordings),
                calendar = o.optBoolean("calendar", d.calendar), line = o.optBoolean("line", d.line), fit = o.optBoolean("fit", d.fit),
                sports = o.optBoolean("sports", d.sports), discover = o.optString("discover", d.discover), pinned = o.optString("pinned", d.pinned),
            )
        }.getOrNull()
    }
}

/**
 * Settings › Sidebar › "Sync Sidebar With TV", off (phones only): the profile in use has its own menu on this
 * phone. It lies over the synced settings and is never synced itself. The launcher's menu keeps arriving underneath,
 * untouched, so switching back on only drops this copy. No copy for a profile: it follows the launcher.
 */
internal object PhoneOwnMenu {
    private const val PREFS = "phone_own_menu"
    private var prefs: SharedPreferences? = null
    private val menus = MutableStateFlow<Map<Int, OwnMenu>>(emptyMap())
    val state: StateFlow<Map<Int, OwnMenu>> = menus

    fun init(context: Context) {
        val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = saved
        menus.value = saved.all.mapNotNull { (key, value) ->
            val id = key.toIntOrNull() ?: return@mapNotNull null
            OwnMenu.decode(value as? String)?.let { id to it }
        }.toMap()
    }

    fun of(profile: Int): OwnMenu? = menus.value[profile]

    /** Starts [profile]'s own menu as [menu]. */
    @Synchronized
    fun start(profile: Int, menu: OwnMenu) {
        menus.value += profile to menu
        prefs?.edit()?.putString(profile.toString(), menu.encode())?.apply()
    }

    /** Changes [profile]'s own menu; false when it follows the launcher (nothing changed here). */
    @Synchronized
    fun edit(profile: Int, change: (OwnMenu) -> OwnMenu): Boolean {
        val now = of(profile) ?: return false
        val next = change(now)
        if (next != now) start(profile, next)
        return true
    }

    /** Back to the launcher's menu (or the profile is gone). */
    @Synchronized
    fun drop(profile: Int) {
        menus.value -= profile
        prefs?.edit()?.remove(profile.toString())?.apply()
    }

    fun over(s: LiveTvSettings, profile: Int): LiveTvSettings = of(profile)?.over(s) ?: s

    /** Saves [next]'s menu as [profile]'s own, and gives back [next] with [shared]'s menu for the synced settings. */
    fun split(next: LiveTvSettings, shared: LiveTvSettings, profile: Int): LiveTvSettings =
        if (edit(profile) { it.from(next) }) OwnMenu().from(shared).over(next) else next

    /** [shared], or what [own] picks from the own menu of the profile in use. */
    fun <T> choose(shared: Flow<T>, profile: Flow<Int>, own: (OwnMenu) -> T): Flow<T> =
        combine(shared, profile, state) { value, id, all -> all[id]?.let(own) ?: value }
}
