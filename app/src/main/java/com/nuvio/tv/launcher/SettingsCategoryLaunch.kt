package com.nuvio.tv.launcher

import androidx.navigation.NavHostController
import com.nuvio.tv.ui.navigation.Screen
import com.nuvio.tv.ui.screens.settings.PlaybackSection
import com.nuvio.tv.ui.screens.settings.SettingsCategory
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * A page asking Settings to open on one of its own sections (the nuTube page's gear goes to Settings → nuTube).
 * SettingsScreen takes the request when it composes and clears it.
 */
internal object SettingsCategoryLaunch {
    val pending = MutableStateFlow<SettingsCategory?>(null)

    /** The section of [pending]'s page to open and land on (Playback's Downloads), if any. */
    var pendingSection: PlaybackSection? = null

    private const val OPENED_OVER = "settings_opened_over_page"

    /**
     * Opens Settings on top of the page you're on (nuTube's gear, Home's Launcher settings), so Back returns to it.
     * Marked, so leaving for another section takes it off that page again: see [leaveSettingsOpenedOverPage].
     */
    fun openOver(navController: NavHostController, category: SettingsCategory?) {
        if (category != null) pending.value = category
        navController.navigate(Screen.Settings.route) { launchSingleTop = true }
        navController.currentBackStackEntry?.savedStateHandle?.set(OPENED_OVER, true)
    }

    /**
     * Before the side menu switches section: Settings opened over a page is closed first, so the page keeps its own
     * place. Otherwise coming back to nuTube (or Home) later reopened Settings, as part of where you'd left it.
     */
    fun leaveSettingsOpenedOverPage(navController: NavHostController) {
        val entry = navController.currentBackStackEntry ?: return
        if (entry.destination.route == Screen.Settings.route && entry.savedStateHandle.get<Boolean>(OPENED_OVER) == true) {
            navController.popBackStack()
        }
    }
}
