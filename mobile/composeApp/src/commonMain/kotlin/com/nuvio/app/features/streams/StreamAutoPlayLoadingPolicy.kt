package com.nuvio.app.features.streams

import com.notflix.mobile.streams.StreamAutoPlayPriorityRule
import com.nuvio.app.features.player.PlayerSettingsUiState

internal fun StreamsUiState.shouldShowAutoPlayLoading(
    expectedRequestToken: String,
    settings: PlayerSettingsUiState,
    manualSelection: Boolean,
): Boolean =
    if (requestToken == expectedRequestToken && autoPlayDecided) {
        showDirectAutoPlayOverlay
    } else {
        !manualSelection && StreamAutoPlayPolicy.isEffectivelyEnabled(settings)
    }

internal fun StreamsUiState.shouldUseLandscapeAutoPlayLoading(
    expectedRequestToken: String,
    settings: PlayerSettingsUiState,
    manualSelection: Boolean,
): Boolean =
    !manualSelection &&
        settings.streamAutoPlayMode != StreamAutoPlayMode.MANUAL &&
        requestToken == expectedRequestToken &&
        autoPlayDecided &&
        isDirectAutoPlayFlow &&
        showDirectAutoPlayOverlay

internal fun List<AddonStreamGroup>.areAutoPlaySourcesLoaded(
    source: StreamAutoPlaySource,
    installedAddonIds: Set<String>,
    priorityRules: List<StreamAutoPlayPriorityRule> = emptyList(),
): Boolean = none { group ->
    group.isLoading &&
        (priorityRules.isEmpty() || priorityRules.any { rule ->
            rule.addonName.isNullOrBlank() || rule.addonName == group.addonName
        }) &&
        when (source) {
            StreamAutoPlaySource.ALL_SOURCES -> true
            StreamAutoPlaySource.INSTALLED_ADDONS_ONLY -> group.addonId in installedAddonIds
            StreamAutoPlaySource.ENABLED_PLUGINS_ONLY -> group.addonId !in installedAddonIds
        }
}

internal fun mayAutoPlayBeforeSourcesLoad(mode: StreamAutoPlayMode, timeoutSeconds: Int): Boolean =
    timeoutSeconds <= 0 ||
        (mode != StreamAutoPlayMode.PRIORITY_LIST && timeoutSeconds == Int.MAX_VALUE)
