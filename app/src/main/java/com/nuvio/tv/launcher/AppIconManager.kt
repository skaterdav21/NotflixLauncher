package com.nuvio.tv.launcher

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.nuvio.tv.domain.model.AppIconOption
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

data class AppIconSettingsState(
    val selected: AppIconOption = AppIconOption.ORIGINAL,
    val pending: AppIconOption? = null,
    val changeFailed: Boolean = false,
    /** The word LAUNCHER in the start-up animation takes the icon's colours (off, the default: white). */
    val launcherFollowsColour: Boolean = true
)

@Singleton
class AppIconManager @Inject constructor(
    @param:ApplicationContext private val context: Context
) {
    private val launcherClasses = mapOf(
        AppIconOption.ORIGINAL to "com.nuvio.tv.launcher.AppIconDefault",
        AppIconOption.ARCTIC_BLUE to "com.nuvio.tv.launcher.AppIconArcticBlue",
        AppIconOption.EMERALD to "com.nuvio.tv.launcher.AppIconEmerald",
        AppIconOption.ROSE_GOLD to "com.nuvio.tv.launcher.AppIconRoseGold",
        AppIconOption.COPPER to "com.nuvio.tv.launcher.AppIconCopper",
        AppIconOption.GRAPHITE to "com.nuvio.tv.launcher.AppIconGraphite"
    )

    // Old "+ IPTV" entries from Nuvio+IPTV. No longer offered; kept in the manifest only so anyone still on
    // one is moved back to the matching plain icon (see normalizeLauncherEntries). Remove after 1.3.0.
    private val iptvClasses = mapOf(
        AppIconOption.ORIGINAL to "com.nuvio.tv.livetv.branding.IptvIconDefault",
        AppIconOption.ARCTIC_BLUE to "com.nuvio.tv.livetv.branding.IptvIconArcticBlue",
        AppIconOption.EMERALD to "com.nuvio.tv.livetv.branding.IptvIconEmerald",
        AppIconOption.ROSE_GOLD to "com.nuvio.tv.livetv.branding.IptvIconRoseGold",
        AppIconOption.COPPER to "com.nuvio.tv.livetv.branding.IptvIconCopper",
        AppIconOption.GRAPHITE to "com.nuvio.tv.livetv.branding.IptvIconGraphite"
    )
    private val brandingPrefs = context.getSharedPreferences(AppIconSplash.PREFS, Context.MODE_PRIVATE)
    private fun allClasses() = launcherClasses.values + iptvClasses.values
    private fun classFor(option: AppIconOption) = launcherClasses.getValue(option)

    private val _state = MutableStateFlow(AppIconSettingsState())
    val state: StateFlow<AppIconSettingsState> = _state.asStateFlow()

    init {
        normalizeLauncherEntries()
        val option = currentOption()
        brandingPrefs.edit().putString("color", option.name).apply() // The splash reads it at start-up.
        _state.value = AppIconSettingsState(
            selected = option,
            launcherFollowsColour = brandingPrefs.getBoolean(AppIconSplash.KEY_LAUNCHER_FOLLOWS_COLOUR, true)
        )
    }

    /** The word LAUNCHER in the start-up animation: white (off) or in the icon's colours (on). */
    fun setLauncherFollowsColour(enabled: Boolean) {
        brandingPrefs.edit().putBoolean(AppIconSplash.KEY_LAUNCHER_FOLLOWS_COLOUR, enabled).apply()
        _state.value = _state.value.copy(launcherFollowsColour = enabled)
    }

    /** Exactly one launcher entry enabled: the chosen color. Moves anyone on an old "+ IPTV" entry to the plain one. */
    private fun normalizeLauncherEntries() {
        val pm = context.packageManager
        val enabled = allClasses().filter { isEnabled(pm, it) }
        val option = currentOption()
        val wanted = classFor(option)
        if (enabled == listOf(wanted)) return
        activate(option)
    }

    private fun isEnabled(pm: PackageManager, className: String): Boolean {
        val setting = runCatching { pm.getComponentEnabledSetting(component(className)) }
            .getOrDefault(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
        return setting == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
            // The one entry the manifest enables by default.
            (setting == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && className == launcherClasses.getValue(AppIconOption.ORIGINAL))
    }

    fun select(option: AppIconOption): Boolean {
        val current = _state.value
        if (current.pending != null || current.selected == option) return false

        _state.value = current.copy(pending = option, changeFailed = false)
        val changed = activate(option)
        _state.value = if (changed) {
            brandingPrefs.edit().putString("color", option.name).apply()
            AppIconSettingsState(selected = option, launcherFollowsColour = current.launcherFollowsColour)
        } else {
            current.copy(changeFailed = true)
        }
        return changed
    }

    fun clearFailure() {
        val current = _state.value
        if (!current.changeFailed) return
        _state.value = current.copy(changeFailed = false)
    }

    private fun currentOption(): AppIconOption {
        val packageManager = context.packageManager
        // The color in use, whichever of the two styles it's in.
        val explicitlyEnabled = (iptvClasses.entries + launcherClasses.entries).firstOrNull { (_, className) ->
            packageManager.getComponentEnabledSetting(component(className)) ==
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        }
        if (explicitlyEnabled != null) return explicitlyEnabled.key
        return AppIconOption.ORIGINAL
    }

    private fun activate(option: AppIconOption): Boolean {
        val selectedClass = classFor(option)
        val packageManager = context.packageManager
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.setComponentEnabledSettings(
                    allClasses().map { className ->
                        PackageManager.ComponentEnabledSetting(
                            component(className),
                            if (className == selectedClass) {
                                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                            } else {
                                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                            },
                            PackageManager.DONT_KILL_APP
                        )
                    }
                )
            } else {
                packageManager.setComponentEnabledSetting(
                    component(selectedClass),
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP
                )
                allClasses()
                    .filterNot { it == selectedClass }
                    .forEach { className ->
                        packageManager.setComponentEnabledSetting(
                            component(className),
                            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                            PackageManager.DONT_KILL_APP
                        )
                    }
            }
        }.isSuccess
    }

    private fun component(className: String): ComponentName =
        ComponentName(context.packageName, className)
}
