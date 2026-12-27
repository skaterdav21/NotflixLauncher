package com.nuvio.tv.data.local

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import kotlin.math.roundToInt

suspend fun PlayerSettingsDataStore.setStreamAutoPlayMode(mode: StreamAutoPlayMode) {
    store().edit { prefs ->
        prefs[streamAutoPlayModeKey] = mode.name
    }
}
suspend fun PlayerSettingsDataStore.setStreamListSort(sort: StreamListSort) {
    store().edit { prefs -> prefs[streamListSortKey] = sort.name }
}
suspend fun PlayerSettingsDataStore.setStreamQualityRules(rules: com.nuvio.tv.domain.model.DebridStreamPreferences) {
    store().edit { prefs -> prefs[streamQualityRulesKey] = com.nuvio.tv.core.player.QualityRulesJson.encode(rules) }
}
suspend fun PlayerSettingsDataStore.setStreamLowQualityGroups(value: com.nuvio.tv.core.player.LowQualityGroups) {
    store().edit { prefs -> prefs[streamLowQualityGroupsKey] = value.name }
}
/** Back to the recommended Quality rules. */
suspend fun PlayerSettingsDataStore.resetStreamQualityRules() {
    store().edit { prefs ->
        prefs.remove(streamQualityRulesKey)
        prefs.remove(streamLowQualityGroupsKey)
    }
}
suspend fun PlayerSettingsDataStore.setStreamAutoPlaySource(source: StreamAutoPlaySource) {
    store().edit { prefs ->
        prefs[streamAutoPlaySourceKey] = source.name
    }
}
suspend fun PlayerSettingsDataStore.setStreamAutoPlaySelectedAddons(addons: Set<String>) {
    store().edit { prefs ->
        prefs[streamAutoPlaySelectedAddonsKey] = addons
    }
}
suspend fun PlayerSettingsDataStore.setStreamAutoPlaySelectedPlugins(plugins: Set<String>) {
    store().edit { prefs ->
        prefs[streamAutoPlaySelectedPluginsKey] = plugins
    }
}
suspend fun PlayerSettingsDataStore.setStreamAutoPlayRegex(regex: String) {
    store().edit { prefs ->
        prefs[streamAutoPlayRegexKey] = regex.trim()
    }
}
suspend fun PlayerSettingsDataStore.setStreamAutoPlayPriorityConfig(config: StreamAutoPlayPriorityConfig) {
    store().edit { prefs ->
        prefs[streamAutoPlayPriorityConfigKey] = encodeStreamAutoPlayPriorityConfig(config)
    }
}

/** The saved config wins; older installs only have the pair list, which is read exactly as before. */
internal fun PlayerSettingsDataStore.priorityRulesFrom(prefs: androidx.datastore.preferences.core.Preferences): List<StreamAutoPlayPriorityRule> =
    decodeStreamAutoPlayPriorityConfig(prefs[streamAutoPlayPriorityConfigKey])?.toRules()
        ?: decodeStreamAutoPlayPriorityList(prefs[streamAutoPlayPriorityListKey])

internal fun PlayerSettingsDataStore.priorityConfigFrom(prefs: androidx.datastore.preferences.core.Preferences): StreamAutoPlayPriorityConfig =
    decodeStreamAutoPlayPriorityConfig(prefs[streamAutoPlayPriorityConfigKey])
        ?: StreamAutoPlayPriorityConfig.fromRules(decodeStreamAutoPlayPriorityList(prefs[streamAutoPlayPriorityListKey]))

suspend fun PlayerSettingsDataStore.setPostPlayRecommendationsEnabled(enabled: Boolean) {
    store().edit { prefs ->
        prefs[postPlayRecommendationsEnabledKey] = enabled
    }
}
suspend fun PlayerSettingsDataStore.setPostPlayMovieThresholdPercent(percent: Int) {
    store().edit { prefs ->
        prefs[postPlayMovieThresholdPercentKey] = percent.coerceIn(
            PlayerSettings.MIN_POST_PLAY_MOVIE_THRESHOLD_PERCENT,
            PlayerSettings.MAX_POST_PLAY_MOVIE_THRESHOLD_PERCENT
        )
    }
}
suspend fun PlayerSettingsDataStore.setStreamAutoPlayNextEpisodeEnabled(enabled: Boolean) {
    store().edit { prefs ->
        prefs[streamAutoPlayNextEpisodeEnabledKey] = enabled
    }
}
suspend fun PlayerSettingsDataStore.setStreamAutoPlayNextEpisodeFallbackEnabled(enabled: Boolean) {
    store().edit { prefs ->
        prefs[streamAutoPlayNextEpisodeFallbackEnabledKey] = enabled
    }
}
suspend fun PlayerSettingsDataStore.setStreamAutoPlayFallbackOnFailure(enabled: Boolean) {
    store().edit { prefs ->
        prefs[streamAutoPlayFallbackOnFailureKey] = enabled
    }
}
suspend fun PlayerSettingsDataStore.setStreamAutoPlayFallbackMaxSources(count: Int) {
    store().edit { prefs ->
        prefs[streamAutoPlayFallbackMaxSourcesKey] = count.coerceIn(
            PlayerSettings.MIN_SOURCE_FALLBACK_MAX_SOURCES,
            PlayerSettings.MAX_SOURCE_FALLBACK_MAX_SOURCES
        )
    }
}
suspend fun PlayerSettingsDataStore.setStreamAutoPlayFallbackStartupTimeoutSeconds(seconds: Int) {
    store().edit { prefs ->
        prefs[streamAutoPlayFallbackStartupTimeoutSecondsKey] = seconds.coerceIn(
            PlayerSettings.MIN_SOURCE_STARTUP_TIMEOUT_SECONDS,
            PlayerSettings.MAX_SOURCE_STARTUP_TIMEOUT_SECONDS
        )
    }
}
suspend fun PlayerSettingsDataStore.setStreamAutoPlayPreferBingeGroupForNextEpisode(enabled: Boolean) {
    store().edit { prefs ->
        prefs[streamAutoPlayPreferBingeGroupForNextEpisodeKey] = enabled
    }
}
suspend fun PlayerSettingsDataStore.setStreamAutoPlayReuseBingeGroup(enabled: Boolean) {
    store().edit { prefs ->
        prefs[streamAutoPlayReuseBingeGroupKey] = enabled
    }
}
suspend fun PlayerSettingsDataStore.setStreamAutoPlayTimeoutSeconds(seconds: Int) {
    store().edit { prefs ->
        prefs[streamAutoPlayTimeoutSecondsKey] = PlayerSettings.applyLegacyTimeoutSentinelMigration(seconds)
    }
}
suspend fun PlayerSettingsDataStore.setPreloadNextEpisodeSources(enabled: Boolean) {
    store().edit { prefs ->
        prefs[preloadNextEpisodeSourcesKey] = enabled
    }
}
suspend fun PlayerSettingsDataStore.setBestMatch(enabled: Boolean) {
    store().edit { prefs -> prefs[bestMatchKey] = enabled }
}
suspend fun PlayerSettingsDataStore.setSwitchSourcesThatStop(enabled: Boolean) {
    store().edit { prefs -> prefs[switchSourcesThatStopKey] = enabled }
}
suspend fun PlayerSettingsDataStore.setLoadBeforePlay(enabled: Boolean) {
    store().edit { prefs -> prefs[loadBeforePlayKey] = enabled }
}
suspend fun PlayerSettingsDataStore.setStillWatchingEnabled(enabled: Boolean) {
    store().edit { prefs ->
        prefs[stillWatchingEnabledKey] = enabled
    }
}
suspend fun PlayerSettingsDataStore.setStillWatchingEpisodeThreshold(threshold: Int) {
    store().edit { prefs ->
        prefs[stillWatchingEpisodeThresholdKey] = threshold.coerceIn(
            PlayerSettings.MIN_STILL_WATCHING_EPISODE_THRESHOLD,
            PlayerSettings.MAX_STILL_WATCHING_EPISODE_THRESHOLD
        )
    }
}
suspend fun PlayerSettingsDataStore.setNextEpisodeThresholdMode(mode: NextEpisodeThresholdMode) {
    store().edit { prefs ->
        prefs[nextEpisodeThresholdModeKey] = mode.name
    }
}
suspend fun PlayerSettingsDataStore.setNextEpisodeThresholdPercent(percent: Float) {
    store().edit { prefs ->
        prefs[nextEpisodeThresholdPercentKey] = normalizeHalfStep(
            value = percent,
            min = 80f,
            max = 100f
        )
    }
}
suspend fun PlayerSettingsDataStore.setNextEpisodeThresholdMinutesBeforeEnd(minutes: Float) {
    store().edit { prefs ->
        prefs[nextEpisodeThresholdMinutesBeforeEndKey] = normalizeHalfStep(
            value = minutes,
            min = 0f,
            max = 3.5f
        )
    }
}
internal fun PlayerSettingsDataStore.normalizeHalfStep(value: Float, min: Float, max: Float): Float {
    return (value.coerceIn(min, max) * 2f).roundToInt() / 2f
}
suspend fun PlayerSettingsDataStore.setStreamReuseLastLinkEnabled(enabled: Boolean) {
    store().edit { prefs ->
        prefs[streamReuseLastLinkEnabledKey] = enabled
    }
}
suspend fun PlayerSettingsDataStore.setStreamReuseLastLinkCacheHours(hours: Int) {
    store().edit { prefs ->
        prefs[streamReuseLastLinkCacheHoursKey] = hours.coerceIn(1, 168)
    }
}
suspend fun PlayerSettingsDataStore.setExternalPlayerForwardSubtitles(enabled: Boolean) {
    store().edit { prefs ->
        prefs[externalPlayerForwardSubtitlesKey] = enabled
    }
}
suspend fun PlayerSettingsDataStore.setExternalPlayerSendSkipSegments(enabled: Boolean) {
    store().edit { prefs ->
        prefs[externalPlayerSendSkipSegmentsKey] = enabled
    }
}
suspend fun PlayerSettingsDataStore.setSubtitleOrganizationMode(mode: SubtitleOrganizationMode) {
    store().edit { prefs ->
        prefs[subtitleOrganizationModeKey] = mode.name
    }
}
suspend fun PlayerSettingsDataStore.setResizeMode(mode: Int) {
    store().edit { prefs ->
        prefs[resizeModeKey] = mode.coerceIn(0, 4)
    }
}
