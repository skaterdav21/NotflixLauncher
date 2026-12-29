package com.nuvio.tv.data.local

import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.map

suspend fun PlayerSettingsDataStore.setPauseOverlayEnabled(enabled: Boolean) {
    store().edit { prefs ->
        prefs[pauseOverlayEnabledKey] = enabled
    }
}
suspend fun PlayerSettingsDataStore.setPauseScreenPartEnabled(part: PauseScreenPart, enabled: Boolean) {
    store().edit { prefs ->
        prefs[part.key] = enabled
    }
}
suspend fun PlayerSettingsDataStore.setOsdClockEnabled(enabled: Boolean) {
    store().edit { prefs ->
        prefs[osdClockEnabledKey] = enabled
    }
}
suspend fun PlayerSettingsDataStore.setSkipIntroEnabled(enabled: Boolean) {
    store().edit { prefs ->
        prefs[skipIntroEnabledKey] = enabled
    }
}
suspend fun PlayerSettingsDataStore.setParentalGuideEnabled(enabled: Boolean) {
    store().edit { prefs ->
        prefs[parentalGuideEnabledKey] = enabled
    }
}
suspend fun PlayerSettingsDataStore.setAutoSkipSegmentTypeEnabled(segmentType: AutoSkipSegmentType, enabled: Boolean) {
    store().edit { prefs ->
        val current = prefs[autoSkipSegmentTypesKey]
            ?.mapNotNull(AutoSkipSegmentType::fromStoredValue)
            ?.toSet()
            ?: emptySet()
        val updated = if (enabled) current + segmentType else current - segmentType
        prefs[autoSkipSegmentTypesKey] = updated.map { it.storedValue }.toSet()
    }
}
suspend fun PlayerSettingsDataStore.setLoadingOverlayEnabled(enabled: Boolean) {
    store().edit { prefs ->
        prefs[loadingOverlayEnabledKey] = enabled
    }
}
suspend fun PlayerSettingsDataStore.setShowPlayerLoadingStatus(enabled: Boolean) {
    store().edit { prefs ->
        prefs[showPlayerLoadingStatusKey] = enabled
    }
}
suspend fun PlayerSettingsDataStore.setPlaybackIssueReportsEnabled(enabled: Boolean) {
    store().edit { prefs ->
        prefs[playbackIssueReportsEnabledKey] = enabled
    }
}
suspend fun PlayerSettingsDataStore.setFrameRateMatchingMode(mode: FrameRateMatchingMode) {
    store().edit { prefs ->
        prefs[frameRateMatchingModeKey] = mode.name
        prefs[frameRateMatchingKey] = mode != FrameRateMatchingMode.OFF
    }
}
suspend fun PlayerSettingsDataStore.setEnableBufferLogs(enabled: Boolean) {
    store().edit { prefs ->
        prefs[enableBufferLogsKey] = enabled
    }
}
suspend fun PlayerSettingsDataStore.setResolutionMatchingEnabled(enabled: Boolean) {
    store().edit { prefs ->
        prefs[resolutionMatchingEnabledKey] = enabled
    }
}
suspend fun PlayerSettingsDataStore.setFrameRateMatching(enabled: Boolean) {
    setFrameRateMatchingMode(
        if (enabled) FrameRateMatchingMode.START_STOP else FrameRateMatchingMode.OFF
    )
}
