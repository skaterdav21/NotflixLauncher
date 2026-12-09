package com.nuvio.tv.ui.screens.settings

internal enum class SettingsRailGroup {
    YOU,
    LOOK,
    WATCH,
    SERVICES,
    SYSTEM
}

internal enum class SettingsCategory(val group: SettingsRailGroup) {
    ACCOUNT(SettingsRailGroup.YOU),
    PROFILES(SettingsRailGroup.YOU),
    WATCH_PARTY(SettingsRailGroup.YOU),
    APPEARANCE(SettingsRailGroup.LOOK),
    LAYOUT(SettingsRailGroup.LOOK),
    SIDE_MENU(SettingsRailGroup.LOOK), // Live TV fork
    CONTENT_DISCOVERY(SettingsRailGroup.WATCH),
    PLAYBACK(SettingsRailGroup.WATCH),
    /** Saved and downloaded titles: the library itself, and what a download keeps with it. */
    LIBRARY(SettingsRailGroup.WATCH),
    LIVE_TV(SettingsRailGroup.WATCH), // Live TV fork
    ON_DEMAND(SettingsRailGroup.WATCH), // Live TV fork
    SPORTS(SettingsRailGroup.WATCH), // Live TV fork
    YOUTUBE(SettingsRailGroup.WATCH), // YouTube fork
    CALENDAR(SettingsRailGroup.WATCH), // Live TV fork
    VPN(SettingsRailGroup.WATCH),
    INTEGRATION(SettingsRailGroup.SERVICES),
    TRACKING(SettingsRailGroup.SERVICES),
    DEFAULT_LAUNCHER(SettingsRailGroup.SYSTEM), // Launcher
    REMOTE_BUTTONS(SettingsRailGroup.SYSTEM), // Launcher
    ADVANCED(SettingsRailGroup.SYSTEM),
    ABOUT(SettingsRailGroup.SYSTEM),
    DEBUG(SettingsRailGroup.SYSTEM),
    EXPERIENCE(SettingsRailGroup.SYSTEM)
}

internal fun visibleSettingsCategories(
    isPrimaryProfile: Boolean,
    isEssentialMode: Boolean,
    isDebugBuild: Boolean,
    isWatchPartyAvailable: Boolean = false,
    isLayoutAvailable: Boolean = true
): List<SettingsCategory> = SettingsCategory.entries.filter { category ->
    when (category) {
        SettingsCategory.ACCOUNT,
        SettingsCategory.PROFILES -> isPrimaryProfile
        SettingsCategory.WATCH_PARTY -> isWatchPartyAvailable
        SettingsCategory.DEBUG -> isDebugBuild && !isEssentialMode
        // M60 PARTE 1: with the Notflix appearance Design can stay without sections; then the
        // category is hidden too.
        SettingsCategory.LAYOUT -> isLayoutAvailable
        SettingsCategory.EXPERIENCE -> false
        else -> true
    }
}

internal fun List<SettingsCategory>.startsNewGroup(index: Int): Boolean =
    index > 0 && this[index - 1].group != this[index].group
