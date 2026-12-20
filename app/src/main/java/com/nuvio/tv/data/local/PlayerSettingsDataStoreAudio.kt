package com.nuvio.tv.data.local

import androidx.datastore.preferences.core.edit
import com.nuvio.tv.data.local.PlayerSettingsDataStore.Companion.AUDIO_AMPLIFICATION_DB_MAX
import com.nuvio.tv.data.local.PlayerSettingsDataStore.Companion.AUDIO_AMPLIFICATION_DB_MIN
import com.nuvio.tv.data.local.PlayerSettingsDataStore.Companion.CENTER_MIX_LEVEL_DB_MAX
import com.nuvio.tv.data.local.PlayerSettingsDataStore.Companion.CENTER_MIX_LEVEL_DB_MIN

suspend fun PlayerSettingsDataStore.setPlayerPreference(preference: PlayerPreference) {
    store().edit { prefs ->
        prefs[playerPreferenceKey] = preference.name
    }
}
suspend fun PlayerSettingsDataStore.setInternalPlayerEngine(engine: InternalPlayerEngine) {
    store().edit { prefs ->
        prefs[internalPlayerEngineKey] = engine.name
    }
}
suspend fun PlayerSettingsDataStore.setDecoderPriority(priority: Int) {
    store().edit { prefs ->
        prefs[decoderPriorityKey] = priority.coerceIn(0, 2)
    }
}
suspend fun PlayerSettingsDataStore.setDownmixEnabled(enabled: Boolean) {
    store().edit { prefs ->
        prefs[downmixEnabledKey] = enabled
    }
}
suspend fun PlayerSettingsDataStore.setAudioOutputChannels(channels: AudioOutputChannels) {
    store().edit { prefs ->
        prefs[downmixEnabledKey] = true
        prefs[audioOutputChannelsKey] = channels.settingValue
    }
}
suspend fun PlayerSettingsDataStore.setMaintainOriginalAudioOnDownmix(enabled: Boolean) {
    store().edit { prefs ->
        prefs[downmixEnabledKey] = true
        prefs[maintainOriginalAudioOnDownmixKey] = enabled
    }
}
suspend fun PlayerSettingsDataStore.setDownmixLfeLevel(level: DownmixLfeLevel) {
    store().edit { prefs ->
        prefs[downmixLfeLevelKey] = level.settingValue
    }
}
suspend fun PlayerSettingsDataStore.setTunnelingEnabled(enabled: Boolean) {
    store().edit { prefs ->
        prefs[tunnelingEnabledKey] = enabled
    }
}
suspend fun PlayerSettingsDataStore.setForceOpticalPassthrough(enabled: Boolean) {
    store().edit { prefs ->
        prefs[forceOpticalPassthroughKey] = enabled
    }
}
suspend fun PlayerSettingsDataStore.setSkipSilence(enabled: Boolean) {
    store().edit { prefs ->
        prefs[skipSilenceKey] = enabled
    }
}
suspend fun PlayerSettingsDataStore.setNightMode(mode: NightMode) {
    store().edit { prefs ->
        prefs[nightModeKey] = mode.settingValue
    }
}
suspend fun PlayerSettingsDataStore.setAudioAmplificationDb(db: Int) {
    store().edit { prefs ->
        prefs[audioAmplificationDbKey] = db.coerceIn(
            AUDIO_AMPLIFICATION_DB_MIN,
            AUDIO_AMPLIFICATION_DB_MAX
        )
    }
}
suspend fun PlayerSettingsDataStore.setCenterMixLevelDb(db: Int) {
    store().edit { prefs ->
        prefs[centerMixLevelDbKey] = db.coerceIn(
            CENTER_MIX_LEVEL_DB_MIN,
            CENTER_MIX_LEVEL_DB_MAX
        )
    }
}
suspend fun PlayerSettingsDataStore.setPersistAudioAmplification(
    enabled: Boolean,
    dbToPersist: Int? = null,
    centerMixDbToPersist: Int? = null
) {
    store().edit { prefs ->
        prefs[persistAudioAmplificationKey] = enabled
        if (enabled && dbToPersist != null) {
            prefs[audioAmplificationDbKey] = dbToPersist.coerceIn(
                AUDIO_AMPLIFICATION_DB_MIN,
                AUDIO_AMPLIFICATION_DB_MAX
            )
        }
        if (enabled && centerMixDbToPersist != null) {
            prefs[centerMixLevelDbKey] = centerMixDbToPersist.coerceIn(
                CENTER_MIX_LEVEL_DB_MIN,
                CENTER_MIX_LEVEL_DB_MAX
            )
        }
    }
}
suspend fun PlayerSettingsDataStore.setRememberVideoZoom(enabled: Boolean) {
    store().edit { prefs ->
        prefs[rememberVideoZoomKey] = enabled
    }
}
suspend fun PlayerSettingsDataStore.setRememberAudioDelayPerDevice(enabled: Boolean) {
    store().edit { prefs ->
        prefs[rememberAudioDelayPerDeviceKey] = enabled
    }
}
suspend fun PlayerSettingsDataStore.setPreferredAudioLanguage(language: String) {
    store().edit { it[preferredAudioLanguageKey] = normalizeSelectableLanguageCode(language.ifBlank { AudioLanguageOption.DEVICE }) }
}
suspend fun PlayerSettingsDataStore.setNotflixPlayerButtons(ids: List<String>, profileId: Int = profileManager.activeProfileId.value) {
    val normalized = com.nuvio.tv.domain.model.NotflixPlayerActions.normalize(ids)
    store(profileId).edit { it[notflixPlayerButtonsKey] = normalized.joinToString(",") }
}

fun PlayerSettingsDataStore.activeProfileId(): Int = profileManager.activeProfileId.value

suspend fun PlayerSettingsDataStore.setSecondaryPreferredAudioLanguage(language: String?) {
    store().edit { prefs ->
        val normalizedLanguage = language?.takeIf { it.isNotBlank() }?.let(::normalizeSecondaryAudioLanguageCode)
        if (normalizedLanguage != null) prefs[secondaryPreferredAudioLanguageKey] = normalizedLanguage
        else prefs.remove(secondaryPreferredAudioLanguageKey)
    }
}
