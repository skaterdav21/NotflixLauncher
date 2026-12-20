package com.nuvio.tv.data.local

import androidx.datastore.preferences.core.edit

suspend fun PlayerSettingsDataStore.setMpvHardwareDecodeMode(mode: MpvHardwareDecodeMode) {
    store().edit { prefs ->
        prefs[mpvHardwareDecodeModeKey] = mode.name
    }
}
suspend fun PlayerSettingsDataStore.setMpvHi10pGnextSoftwareFallbackEnabled(enabled: Boolean) {
    store().edit { prefs ->
        prefs[mpvHi10pGnextSoftwareFallbackEnabledKey] = enabled
    }
}
/**
 * Set the libass render type
 */
suspend fun PlayerSettingsDataStore.setLibassRenderType(renderType: LibassRenderType) {
    store().edit { prefs ->
        prefs[libassRenderTypeKey] = renderType.name
    }
}
/**
 * Set the libass subtitle render scale (resolution reduction for performance).
 */
suspend fun PlayerSettingsDataStore.setLibassRenderScale(scale: LibassRenderScale) {
    store().edit { prefs ->
        prefs[libassRenderScaleKey] = scale.name
    }
}
/**
 * Set the libass subtitle render mode (video effect vs overlay).
 */
suspend fun PlayerSettingsDataStore.setLibassRenderMode(mode: LibassRenderMode) {
    store().edit { prefs ->
        prefs[libassRenderModeKey] = mode.name
    }
}
// Dolby Vision setters (libdovi conversion)
suspend fun PlayerSettingsDataStore.setDv5ToDv81Enabled(enabled: Boolean) { store().edit { it[dv5ToDv81EnabledKey] = enabled } }
suspend fun PlayerSettingsDataStore.setDv7ToDv81PreserveMappingEnabled(enabled: Boolean) { store().edit { it[dv7ToDv81PreserveMappingEnabledKey] = enabled } }
suspend fun PlayerSettingsDataStore.setDv7HandlingMode(mode: Dv7HandlingMode) { store().edit { it[dv7HandlingModeKey] = mode.name } }
suspend fun PlayerSettingsDataStore.setDv7LibdoviModeOverride(mode: Int) { store().edit { it[dv7LibdoviModeOverrideKey] = mode.coerceIn(-1, 4) } }
suspend fun PlayerSettingsDataStore.setStripHdr10PlusSei(enabled: Boolean) { store().edit { it[stripHdr10PlusSeiKey] = enabled } }
suspend fun PlayerSettingsDataStore.setExoChaptersEnabled(enabled: Boolean) { store().edit { it[exoChaptersEnabledKey] = enabled } }
suspend fun PlayerSettingsDataStore.setChapterTitleEnabled(enabled: Boolean) { store().edit { it[chapterTitleEnabledKey] = enabled } }
