package com.nuvio.tv.core.launcher

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * A remote button mapped to "Open Apps" opens the gear panel straight to its installed apps, over Home.
 * LauncherHost asks here; Home's overlays open the panel when they see it (also when Home is only now opening).
 */
object GearPanelRequest {
    enum class Opens { MENU, APPS }
    private val _pending = MutableStateFlow<Opens?>(null)
    val pending: StateFlow<Opens?> = _pending.asStateFlow()

    fun openApps() { _pending.value = Opens.APPS }
    /** The remote's Settings button (see LauncherAccessibilityService): the panel itself, as Google TV's quick settings. */
    fun openMenu() { _pending.value = Opens.MENU }
    fun consume() { _pending.value = null }
}
