package com.nuvio.tv.core.launcher

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What a tile of the gear panel over another app opens in Nuvio (GearPanelActivity asks, LauncherHost opens it). */
enum class GearPanelTarget { SETTINGS, LIBRARY, WATCH_PARTY, SCREENSAVER }

/**
 * A remote button mapped to "Open Apps" opens the gear panel straight to its installed apps, over Home.
 * LauncherHost asks here; Home's overlays open the panel when they see it (also when Home is only now opening).
 */
object GearPanelRequest {
    enum class Opens { MENU, APPS }
    private val _pending = MutableStateFlow<Opens?>(null)
    val pending: StateFlow<Opens?> = _pending.asStateFlow()

    fun openApps() { _pending.value = Opens.APPS }
    /** The panel itself, as Google TV's quick settings: the remote's Settings button, or Home held on Home. */
    fun openMenu() { _pending.value = Opens.MENU }
    fun consume() { _pending.value = null }
}
