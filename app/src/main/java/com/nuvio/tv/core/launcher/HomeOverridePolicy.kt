package com.nuvio.tv.core.launcher

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.util.Log
import android.view.KeyEvent
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@EntryPoint
@InstallIn(SingletonComponent::class)
interface HomeOverrideEntryPoint {
    fun buttonMappingDataStore(): ButtonMappingDataStore
}

/**
 * When the Home-button override (the accessibility service) is pure overhead.
 *
 * With this launcher as the system's Home app, Android sends Home (and the Apps button) to it directly and the
 * service ignores both; its other jobs are holding Home (the gear panel, which Android gives no app a way to see)
 * and remote buttons mapped to work outside the app. Merely being enabled
 * costs a lot: Compose keeps an accessibility tree up to date for any running service, measured at about 38% of
 * main-thread time while scrolling Home (PERFORMANCE_PLAN.md). So on such a TV the service switches itself off,
 * and the watchdog stops switching it back on. Both only act once the button mappings have been read.
 */
internal object HomeOverridePolicy {
    private const val TAG = "HomeOverridePolicy"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Null until the saved mappings are read: unknown counts as "needed". */
    @Volatile private var mappedButtonsNeed: Boolean? = null
    @Volatile private var watching = false

    /** Follows the saved button mappings; when one starts needing the service, the watchdog turns it back on. */
    fun start(context: Context) {
        if (watching) return
        watching = true
        val app = context.applicationContext
        scope.launch {
            runCatching {
                EntryPointAccessors.fromApplication(app, HomeOverrideEntryPoint::class.java)
                    .buttonMappingDataStore().state
                    .map(::needsService)
                    .distinctUntilChanged()
                    .collect { needed ->
                        mappedButtonsNeed = needed
                        if (needed) withContext(Dispatchers.Main) { AccessibilityWatchdog.ensureEnabled(app) }
                    }
            }.onFailure {
                // Can't tell: keep the service, as before this policy existed.
                mappedButtonsNeed = true
                Log.w(TAG, "Could not read the button mappings", it)
            }
        }
    }

    /** Whether a mapped button needs the service, or null while the mappings are still being read. */
    fun buttonsNeedService(): Boolean? = mappedButtonsNeed

    /** True when the override does nothing on this TV. */
    fun unneeded(context: Context): Boolean =
        mappedButtonsNeed == false && LauncherSetup.isDefaultHome(context) && !WakeHomeRecovery.enabled(context) // Wake-up Recovery needs it

    /**
     * Called when the service connects. Only switches off where the app can switch it back on by itself
     * (WRITE_SECURE_SETTINGS), so losing the Home app later never leaves the TV without a way back.
     */
    fun switchOffIfUnneeded(service: AccessibilityService) {
        start(service)
        scope.launch {
            // The mappings are read at start; give that a moment instead of acting on "unknown".
            repeat(10) { if (mappedButtonsNeed == null) kotlinx.coroutines.delay(300) }
            if (!AccessibilityWatchdog.canWriteSecureSettings(service) || !unneeded(service)) return@launch
            Log.i(TAG, "This launcher is the Home app and no button needs the service: switching it off")
            withContext(Dispatchers.Main) { runCatching { service.disableSelf() } }
        }
    }

    internal fun needsService(state: ButtonMapperPersistedState): Boolean {
        // Home as it comes out of the box, holding it included.
        if (!state.masterEnabled || !state.homeCustomizationEnabled) return true
        return state.mappings.any { m ->
            if (!m.enabled) false
            else if (m.keyCode == KeyEvent.KEYCODE_HOME) {
                m.longAction != ButtonAction.None || (m.scope.allowsGlobal() && !m.hasFactoryHomeTaps())
            } else {
                m.scope.allowsGlobal() && m.hasAnyAssignedAction()
            }
        }
    }
}
