package com.nuvio.tv.core.apps

import android.content.Context
import com.nuvio.tv.core.profile.ActiveProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Launcher: whether the Apps row shows on Home, for each profile on its own (Settings → Launcher → Apps row).
 * Hiding rows in Content & Discovery isn't enough: a profile that uses the main profile's add-ons also shares its row
 * order and hidden rows, so only the main profile could hide the Apps row there.
 */
object AppsRowVisibility {
    private const val PREFS = "launcher_apps_row"
    private const val KEY = "shown_on_home"

    private val _changes = MutableStateFlow(0)
    /** Ticks on every change, for code that rebuilds Home's rows. */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    fun shown(context: Context, profileId: Int = ActiveProfile.id): Boolean =
        !com.nuvio.tv.mobile.MobileMode.scaffoldShown && // Fork: no Apps row in the mobile view
            ActiveProfile.prefsFor(context, PREFS, profileId).getBoolean(KEY, true)

    /** Fork: re-read [shown] (the mobile view hides the row, and the view changes with the screen's orientation). */
    fun refresh() { _changes.value++ }

    fun set(context: Context, shown: Boolean, profileId: Int = ActiveProfile.id) {
        ActiveProfile.prefsFor(context, PREFS, profileId).edit().putBoolean(KEY, shown).apply()
        _changes.value++
    }
}
