package com.nuvio.tv.core.launcher

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Launcher: a remote button mapped to "Open Apps" opens the gear panel straight to its installed apps, over Home.
 * LauncherHost asks here; Home's overlays open the panel when they see it (also when Home is only now opening).
 */
object GearPanelRequest {
    private val _pending = MutableStateFlow(false)
    val pending: StateFlow<Boolean> = _pending.asStateFlow()

    fun openApps() { _pending.value = true }
    fun consume() { _pending.value = false }
}
