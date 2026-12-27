@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.settings

import com.nuvio.tv.ui.theme.NuvioTheme

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.debrid.DebridProviderAuthMethod
import com.nuvio.tv.core.debrid.DebridProviders
import com.nuvio.tv.core.debrid.resolvesStreams
import com.nuvio.tv.domain.model.DebridStreamAudioChannel
import com.nuvio.tv.domain.model.DebridStreamAudioTag
import com.nuvio.tv.domain.model.DebridStreamEncode
import com.nuvio.tv.domain.model.DebridStreamLanguage
import com.nuvio.tv.domain.model.DebridStreamQuality
import com.nuvio.tv.domain.model.DebridStreamResolution
import com.nuvio.tv.domain.model.DebridStreamVisualTag
import com.nuvio.tv.ui.screens.addon.QrCodeOverlay
import kotlinx.coroutines.launch

@Composable
fun DebridSettingsContent(
    viewModel: DebridSettingsViewModel = hiltViewModel(),
    initialFocusRequester: FocusRequester? = null
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    // The first two rows are gated on a connected provider and cannot take focus without one,
    // so the entry requester goes to the first row that can accept it. Left on a gated row the
    // request is declined, focus stays on the category rail, and the next press walks the rail
    // instead of entering these options.
    //
    // The last of the three is the first account row, which is ungated and so always takes the
    // request. That rests on DebridProviders.visible() having something in it: it filters a fixed
    // list on a compile time flag, so it is empty only if every provider is hidden at once, and
    // this screen has nothing to show at all in that case.
    val entryOnCloudLibrary = uiState.hasCloudLibraryProvider
    val entryOnDebridToggle = !entryOnCloudLibrary && uiState.hasResolverProvider
    // The first visible account row, which is always enabled whatever is connected, so it is the
    // one row that can always take the entry requester.
    val entryOnFirstAccount = !entryOnCloudLibrary && !entryOnDebridToggle
    var activeApiKeyDialog by remember { mutableStateOf<String?>(null) }
    var activeDeviceAuthDialog by remember { mutableStateOf<String?>(null) }
    var activeStreamPicker by remember { mutableStateOf<DebridStreamPicker?>(null) }
    var showResolverPicker by remember { mutableStateOf(false) }
    var showPrepareCountDialog by remember { mutableStateOf(false) }
    val formatterFocusRequester = remember { FocusRequester() }
    val context = LocalContext.current
    val activeResolverProvider = uiState.activeResolverProvider

    LaunchedEffect(uiState.serverError) {
        val error = uiState.serverError ?: return@LaunchedEffect
        Toast.makeText(context, error, Toast.LENGTH_SHORT).show()
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        SettingsDetailHeader(
            title = stringResource(R.string.debrid_title),
            subtitle = stringResource(R.string.debrid_subtitle)
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            SettingsGroupCard(modifier = Modifier.fillMaxSize()) {
                val state = rememberLazyListState()
                Box(modifier = Modifier.fillMaxSize()) {
                    LazyColumn(
                        state = state,
                        modifier = Modifier.fillMaxSize().settingsArrowRoom(state).scrollToTopOnUp(state),
                        contentPadding = PaddingValues(bottom = NuvioTheme.spacing.sm),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item(key = "debrid_notice") {
                            DebridInfoText(text = stringResource(R.string.debrid_experimental_notice))
                        }

                        item(key = "debrid_cloud_library") {
                            SettingsToggleRow(
                                title = stringResource(R.string.debrid_cloud_library),
                                subtitle = stringResource(R.string.debrid_cloud_library_description),
                                checked = uiState.canUseCloudLibrary,
                                onToggle = { viewModel.setCloudLibraryEnabled(!uiState.cloudLibraryEnabled) },
                                modifier = Modifier
                                    .padding(top = NuvioTheme.spacing.xxs)
                                    .then(
                                        if (initialFocusRequester != null && entryOnCloudLibrary) {
                                            Modifier.focusRequester(initialFocusRequester)
                                        } else {
                                            Modifier
                                        }
                                    ),
                                enabled = uiState.hasCloudLibraryProvider
                            )
                        }

                        item(key = "debrid_enabled") {
                            SettingsToggleRow(
                                title = stringResource(R.string.debrid_enable_title),
                                subtitle = stringResource(R.string.debrid_enable_subtitle),
                                checked = uiState.canResolvePlayableLinks,
                                onToggle = { viewModel.onEvent(DebridSettingsEvent.ToggleEnabled(!uiState.enabled)) },
                                modifier = if (initialFocusRequester != null && entryOnDebridToggle) {
                                    Modifier.focusRequester(initialFocusRequester)
                                } else {
                                    Modifier
                                },
                                enabled = uiState.hasResolverProvider
                            )
                        }

                        if (uiState.canResolvePlayableLinks && uiState.resolverProviders.size > 1 && activeResolverProvider != null) {
                            item(key = "debrid_resolve_with") {
                                SettingsActionRow(
                                    title = stringResource(R.string.debrid_resolve_with),
                                    subtitle = stringResource(R.string.debrid_resolve_with_description),
                                    value = activeResolverProvider.displayName,
                                    onClick = { showResolverPicker = true },
                                    enabled = true
                                )
                            }
                        }

                        if (!uiState.hasAnyApiKey) {
                            item(key = "debrid_add_key_first") {
                                DebridInfoText(text = stringResource(R.string.debrid_add_key_first))
                            }
                        }

                        item(key = "debrid_account_section") {
                            SettingsSectionLabel(text = stringResource(R.string.debrid_section_account))
                        }

                        DebridProviders.visible().forEachIndexed { providerIndex, provider ->
                            item(key = "debrid_${provider.id}_api_key") {
                                SettingsActionRow(
                                    title = provider.displayName,
                                    subtitle = if (!provider.resolvesStreams) {
                                        stringResource(R.string.debrid_provider_cloud_description, provider.displayName)
                                    } else if (provider.authMethod == DebridProviderAuthMethod.DeviceCode) {
                                        stringResource(R.string.debrid_provider_device_description, provider.displayName)
                                    } else {
                                        stringResource(R.string.debrid_provider_description, provider.displayName)
                                    },
                                    value = providerCredentialStatus(
                                        provider = provider,
                                        credential = uiState.apiKeyFor(provider.id),
                                        notSetLabel = stringResource(R.string.debrid_not_set),
                                        connectedLabel = stringResource(R.string.debrid_connected)
                                    ),
                                    onClick = {
                                        when (provider.authMethod) {
                                            DebridProviderAuthMethod.DeviceCode -> activeDeviceAuthDialog = provider.id
                                            DebridProviderAuthMethod.ApiKey -> activeApiKeyDialog = provider.id
                                        }
                                    },
                                    modifier = if (
                                        initialFocusRequester != null &&
                                        entryOnFirstAccount &&
                                        providerIndex == 0
                                    ) {
                                        Modifier.focusRequester(initialFocusRequester)
                                    } else {
                                        Modifier
                                    },
                                    enabled = true
                                )
                            }
                        }

                        if (uiState.canResolvePlayableLinks) {
                            item(key = "debrid_instant_section") {
                                SettingsSectionLabel(text = stringResource(R.string.debrid_section_instant_playback))
                            }

                            item(key = "debrid_prepare_links") {
                                val prepareEnabled = uiState.instantPlaybackPreparationLimit > 0
                                SettingsToggleRow(
                                    title = stringResource(R.string.debrid_prepare_instant_playback),
                                    subtitle = stringResource(R.string.debrid_prepare_instant_playback_description),
                                    checked = prepareEnabled,
                                    onToggle = { viewModel.setInstantPlaybackPreparationEnabled(!prepareEnabled) },
                                    enabled = true
                                )
                            }

                            if (uiState.instantPlaybackPreparationLimit > 0) {
                                item(key = "debrid_prepare_count") {
                                    SettingsActionRow(
                                        title = stringResource(R.string.debrid_prepare_stream_count),
                                        subtitle = null,
                                        value = prepareCountLabel(uiState.instantPlaybackPreparationLimit),
                                        onClick = { showPrepareCountDialog = true },
                                        enabled = true
                                    )
                                }
                            }
                        }

                        item(key = "debrid_formatting_section") {
                            SettingsSectionLabel(text = stringResource(R.string.debrid_section_formatting))
                        }

                        item(key = "debrid_formatter") {
                            SettingsActionRow(
                                title = stringResource(R.string.debrid_formatter_title),
                                subtitle = stringResource(R.string.debrid_formatter_subtitle),
                                value = stringResource(R.string.debrid_formatter_configure),
                                onClick = { viewModel.startFormatterQrMode() },
                                modifier = Modifier.focusRequester(formatterFocusRequester),
                                // Built-in Usenet results can use these templates too, without Debrid.
                                enabled = true
                            )
                        }

                        item(key = "debrid_format_server_results") {
                            SettingsToggleRow(
                                title = stringResource(R.string.debrid_format_server_results),
                                subtitle = stringResource(R.string.debrid_format_server_results_description),
                                checked = uiState.formatServerResults,
                                onToggle = { viewModel.setFormatServerResults(!uiState.formatServerResults) }
                            )
                        }

                        item(key = "debrid_formatter_reset") {
                            SettingsActionRow(
                                title = stringResource(R.string.debrid_formatter_reset_title),
                                subtitle = stringResource(R.string.debrid_formatter_reset_subtitle),
                                value = stringResource(R.string.layout_reset_default),
                                onClick = { viewModel.resetFormatterTemplates() },
                                enabled = true
                            )
                        }

                        if (uiState.canResolvePlayableLinks) {
                            item(key = "debrid_filters_section") {
                                SettingsSectionLabel(text = stringResource(R.string.debrid_section_filters))
                            }

                            item(key = "debrid_max_results") {
                                SettingsActionRow(
                                    title = stringResource(R.string.debrid_stream_max_results_title),
                                    subtitle = stringResource(R.string.debrid_stream_max_results_subtitle),
                                    value = streamMaxResultsLabel(uiState.streamPreferences.maxResults),
                                    onClick = { activeStreamPicker = DebridStreamPicker.MAX_RESULTS },
                                    enabled = true
                                )
                            }

                            item(key = "debrid_sort_mode") {
                                SettingsActionRow(
                                    title = stringResource(R.string.debrid_stream_sort_title),
                                    subtitle = stringResource(R.string.debrid_stream_sort_subtitle),
                                    value = sortProfileLabel(uiState.streamPreferences.sortCriteria),
                                    onClick = { activeStreamPicker = DebridStreamPicker.SORT_MODE },
                                    enabled = true
                                )
                            }

                            item(key = "debrid_per_resolution_limit") {
                                SettingsActionRow(
                                    title = stringResource(R.string.debrid_stream_per_resolution_limit_title),
                                    subtitle = stringResource(R.string.debrid_stream_per_resolution_limit_subtitle),
                                    value = streamMaxResultsLabel(uiState.streamPreferences.maxPerResolution),
                                    onClick = { activeStreamPicker = DebridStreamPicker.MAX_PER_RESOLUTION },
                                    enabled = true
                                )
                            }

                            item(key = "debrid_per_quality_limit") {
                                SettingsActionRow(
                                    title = stringResource(R.string.debrid_stream_per_quality_limit_title),
                                    subtitle = stringResource(R.string.debrid_stream_per_quality_limit_subtitle),
                                    value = streamMaxResultsLabel(uiState.streamPreferences.maxPerQuality),
                                    onClick = { activeStreamPicker = DebridStreamPicker.MAX_PER_QUALITY },
                                    enabled = true
                                )
                            }

                            item(key = "debrid_size_range") {
                                SettingsActionRow(
                                    title = stringResource(R.string.debrid_stream_size_range_title),
                                    subtitle = stringResource(R.string.debrid_stream_size_range_subtitle),
                                    value = sizeRangeLabel(uiState.streamPreferences, context),
                                    onClick = { activeStreamPicker = DebridStreamPicker.SIZE_RANGE },
                                    enabled = true
                                )
                            }

                            debridRuleRows(uiState.streamPreferences, context) { picker, title, subtitle, value ->
                                item(key = "debrid_rule_${picker.name}") {
                                    SettingsActionRow(
                                        title = title,
                                        subtitle = subtitle,
                                        value = value,
                                        onClick = { activeStreamPicker = picker },
                                        enabled = true
                                    )
                                }
                            }
                        }
                    }
                    SettingsVerticalScrollIndicators(state = state)
                }
            }

            if (uiState.isFormatterQrModeActive) {
                QrCodeOverlay(
                    qrBitmap = uiState.formatterQrCodeBitmap,
                    serverUrl = uiState.formatterServerUrl,
                    instruction = stringResource(R.string.debrid_formatter_qr_instruction),
                    onClose = {
                        formatterFocusRequester.requestFocus()
                        viewModel.stopFormatterQrMode()
                    },
                    modifier = Modifier.clip(settingsGroupShape())
                )
            }
        }
    }

    activeApiKeyDialog?.let { providerId ->
        DebridProviders.byId(providerId)?.let { provider ->
            DebridApiKeyDialog(
                title = stringResource(R.string.debrid_api_key_dialog_title, provider.displayName),
                subtitle = stringResource(R.string.debrid_api_key_dialog_subtitle, provider.displayName),
                placeholder = stringResource(R.string.debrid_api_key_dialog_placeholder, provider.displayName),
                currentValue = uiState.apiKeyFor(provider.id),
                viewModel = viewModel,
                onSave = { value, onSaved -> viewModel.validateAndSaveProviderApiKey(provider.id, value, onSaved) },
                onSaved = { activeApiKeyDialog = null },
                onClear = {
                    viewModel.validateAndSaveProviderApiKey(provider.id, "") {}
                    activeApiKeyDialog = null
                },
                onDismiss = { activeApiKeyDialog = null }
            )
        }
    }

    activeDeviceAuthDialog?.let { providerId ->
        DebridProviders.byId(providerId)?.let { provider ->
            DebridDeviceAuthDialog(
                provider = provider,
                currentValue = uiState.apiKeyFor(provider.id),
                viewModel = viewModel,
                onConnected = { token -> viewModel.saveProviderCredential(provider.id, token) },
                onDisconnect = { viewModel.saveProviderCredential(provider.id, "") },
                onDismiss = { activeDeviceAuthDialog = null }
            )
        }
    }

    if (showResolverPicker) {
        DebridResolverProviderDialog(
            providers = uiState.resolverProviders,
            selectedProviderId = uiState.activeResolverProvider?.id,
            onSelected = { providerId ->
                viewModel.setPreferredResolverProviderId(providerId)
                showResolverPicker = false
            },
            onDismiss = { showResolverPicker = false }
        )
    }

    when (activeStreamPicker) {
        DebridStreamPicker.MAX_RESULTS -> DebridMaxResultsDialog(
            selectedValue = uiState.streamPreferences.maxResults,
            onSelected = { value ->
                viewModel.setStreamPreferences(uiState.streamPreferences.copy(maxResults = value))
                activeStreamPicker = null
            },
            onDismiss = { activeStreamPicker = null }
        )
        DebridStreamPicker.MAX_PER_RESOLUTION -> DebridMaxResultsDialog(
            selectedValue = uiState.streamPreferences.maxPerResolution,
            onSelected = { value ->
                viewModel.setStreamPreferences(uiState.streamPreferences.copy(maxPerResolution = value))
                activeStreamPicker = null
            },
            onDismiss = { activeStreamPicker = null }
        )
        DebridStreamPicker.MAX_PER_QUALITY -> DebridMaxResultsDialog(
            selectedValue = uiState.streamPreferences.maxPerQuality,
            onSelected = { value ->
                viewModel.setStreamPreferences(uiState.streamPreferences.copy(maxPerQuality = value))
                activeStreamPicker = null
            },
            onDismiss = { activeStreamPicker = null }
        )
        DebridStreamPicker.SORT_MODE -> DebridSortModeDialog(
            selectedValue = sortProfileFor(uiState.streamPreferences.sortCriteria),
            onSelected = { value ->
                viewModel.setStreamPreferences(uiState.streamPreferences.copy(sortCriteria = sortCriteriaForProfile(value)))
                activeStreamPicker = null
            },
            onDismiss = { activeStreamPicker = null }
        )
        DebridStreamPicker.SIZE_RANGE -> DebridSizeRangeDialog(
            selectedValue = uiState.streamPreferences.sizeMinGb to uiState.streamPreferences.sizeMaxGb,
            onSelected = { value ->
                viewModel.setStreamPreferences(uiState.streamPreferences.copy(sizeMinGb = value.first, sizeMaxGb = value.second))
                activeStreamPicker = null
            },
            onDismiss = { activeStreamPicker = null }
        )
        DebridStreamPicker.PREFERRED_RESOLUTIONS -> DebridMultiChoiceDialog(
            title = stringResource(R.string.debrid_stream_resolutions_preferred),
            selectedValues = uiState.streamPreferences.preferredResolutions,
            values = DebridStreamResolution.defaultOrder,
            label = { it.label },
            onSelected = { value ->
                viewModel.setStreamPreferences(uiState.streamPreferences.copy(preferredResolutions = value.ifEmpty { DebridStreamResolution.defaultOrder }))
                activeStreamPicker = null
            },
            onDismiss = { activeStreamPicker = null }
        )
        DebridStreamPicker.REQUIRED_RESOLUTIONS -> DebridMultiChoiceDialog(
            title = stringResource(R.string.debrid_stream_resolutions_required),
            selectedValues = uiState.streamPreferences.requiredResolutions,
            values = DebridStreamResolution.defaultOrder,
            label = { it.label },
            onSelected = { value ->
                viewModel.setStreamPreferences(uiState.streamPreferences.copy(requiredResolutions = value))
                activeStreamPicker = null
            },
            onDismiss = { activeStreamPicker = null }
        )
        DebridStreamPicker.EXCLUDED_RESOLUTIONS -> DebridMultiChoiceDialog(
            title = stringResource(R.string.debrid_stream_resolutions_excluded),
            selectedValues = uiState.streamPreferences.excludedResolutions,
            values = DebridStreamResolution.defaultOrder,
            label = { it.label },
            onSelected = { value ->
                viewModel.setStreamPreferences(uiState.streamPreferences.copy(excludedResolutions = value))
                activeStreamPicker = null
            },
            onDismiss = { activeStreamPicker = null }
        )
        DebridStreamPicker.PREFERRED_QUALITIES -> DebridMultiChoiceDialog(
            title = stringResource(R.string.debrid_stream_qualities_preferred),
            selectedValues = uiState.streamPreferences.preferredQualities,
            values = DebridStreamQuality.defaultOrder,
            label = { it.label },
            onSelected = { value ->
                viewModel.setStreamPreferences(uiState.streamPreferences.copy(preferredQualities = value.ifEmpty { DebridStreamQuality.defaultOrder }))
                activeStreamPicker = null
            },
            onDismiss = { activeStreamPicker = null }
        )
        DebridStreamPicker.REQUIRED_QUALITIES -> DebridMultiChoiceDialog(
            title = stringResource(R.string.debrid_stream_qualities_required),
            selectedValues = uiState.streamPreferences.requiredQualities,
            values = DebridStreamQuality.defaultOrder,
            label = { it.label },
            onSelected = { value ->
                viewModel.setStreamPreferences(uiState.streamPreferences.copy(requiredQualities = value))
                activeStreamPicker = null
            },
            onDismiss = { activeStreamPicker = null }
        )
        DebridStreamPicker.EXCLUDED_QUALITIES -> DebridMultiChoiceDialog(
            title = stringResource(R.string.debrid_stream_qualities_excluded),
            selectedValues = uiState.streamPreferences.excludedQualities,
            values = DebridStreamQuality.defaultOrder,
            label = { it.label },
            onSelected = { value ->
                viewModel.setStreamPreferences(uiState.streamPreferences.copy(excludedQualities = value))
                activeStreamPicker = null
            },
            onDismiss = { activeStreamPicker = null }
        )
        DebridStreamPicker.PREFERRED_VISUAL_TAGS -> DebridMultiChoiceDialog(
            title = stringResource(R.string.debrid_stream_visual_tags_preferred),
            selectedValues = uiState.streamPreferences.preferredVisualTags,
            values = DebridStreamVisualTag.defaultOrder,
            label = { it.label },
            onSelected = { value ->
                viewModel.setStreamPreferences(uiState.streamPreferences.copy(preferredVisualTags = value.ifEmpty { DebridStreamVisualTag.defaultOrder }))
                activeStreamPicker = null
            },
            onDismiss = { activeStreamPicker = null }
        )
        DebridStreamPicker.REQUIRED_VISUAL_TAGS -> DebridMultiChoiceDialog(
            title = stringResource(R.string.debrid_stream_visual_tags_required),
            selectedValues = uiState.streamPreferences.requiredVisualTags,
            values = DebridStreamVisualTag.defaultOrder,
            label = { it.label },
            onSelected = { value ->
                viewModel.setStreamPreferences(uiState.streamPreferences.copy(requiredVisualTags = value))
                activeStreamPicker = null
            },
            onDismiss = { activeStreamPicker = null }
        )
        DebridStreamPicker.EXCLUDED_VISUAL_TAGS -> DebridMultiChoiceDialog(
            title = stringResource(R.string.debrid_stream_visual_tags_excluded),
            selectedValues = uiState.streamPreferences.excludedVisualTags,
            values = DebridStreamVisualTag.defaultOrder,
            label = { it.label },
            onSelected = { value ->
                viewModel.setStreamPreferences(uiState.streamPreferences.copy(excludedVisualTags = value))
                activeStreamPicker = null
            },
            onDismiss = { activeStreamPicker = null }
        )
        DebridStreamPicker.PREFERRED_AUDIO_TAGS -> DebridMultiChoiceDialog(
            title = stringResource(R.string.debrid_stream_audio_tags_preferred),
            selectedValues = uiState.streamPreferences.preferredAudioTags,
            values = DebridStreamAudioTag.defaultOrder,
            label = { it.label },
            onSelected = { value ->
                viewModel.setStreamPreferences(uiState.streamPreferences.copy(preferredAudioTags = value.ifEmpty { DebridStreamAudioTag.defaultOrder }))
                activeStreamPicker = null
            },
            onDismiss = { activeStreamPicker = null }
        )
        DebridStreamPicker.REQUIRED_AUDIO_TAGS -> DebridMultiChoiceDialog(
            title = stringResource(R.string.debrid_stream_audio_tags_required),
            selectedValues = uiState.streamPreferences.requiredAudioTags,
            values = DebridStreamAudioTag.defaultOrder,
            label = { it.label },
            onSelected = { value ->
                viewModel.setStreamPreferences(uiState.streamPreferences.copy(requiredAudioTags = value))
                activeStreamPicker = null
            },
            onDismiss = { activeStreamPicker = null }
        )
        DebridStreamPicker.EXCLUDED_AUDIO_TAGS -> DebridMultiChoiceDialog(
            title = stringResource(R.string.debrid_stream_audio_tags_excluded),
            selectedValues = uiState.streamPreferences.excludedAudioTags,
            values = DebridStreamAudioTag.defaultOrder,
            label = { it.label },
            onSelected = { value ->
                viewModel.setStreamPreferences(uiState.streamPreferences.copy(excludedAudioTags = value))
                activeStreamPicker = null
            },
            onDismiss = { activeStreamPicker = null }
        )
        DebridStreamPicker.PREFERRED_AUDIO_CHANNELS -> DebridMultiChoiceDialog(
            title = stringResource(R.string.debrid_stream_channels_preferred),
            selectedValues = uiState.streamPreferences.preferredAudioChannels,
            values = DebridStreamAudioChannel.defaultOrder,
            label = { it.label },
            onSelected = { value ->
                viewModel.setStreamPreferences(uiState.streamPreferences.copy(preferredAudioChannels = value.ifEmpty { DebridStreamAudioChannel.defaultOrder }))
                activeStreamPicker = null
            },
            onDismiss = { activeStreamPicker = null }
        )
        DebridStreamPicker.REQUIRED_AUDIO_CHANNELS -> DebridMultiChoiceDialog(
            title = stringResource(R.string.debrid_stream_channels_required),
            selectedValues = uiState.streamPreferences.requiredAudioChannels,
            values = DebridStreamAudioChannel.defaultOrder,
            label = { it.label },
            onSelected = { value ->
                viewModel.setStreamPreferences(uiState.streamPreferences.copy(requiredAudioChannels = value))
                activeStreamPicker = null
            },
            onDismiss = { activeStreamPicker = null }
        )
        DebridStreamPicker.EXCLUDED_AUDIO_CHANNELS -> DebridMultiChoiceDialog(
            title = stringResource(R.string.debrid_stream_channels_excluded),
            selectedValues = uiState.streamPreferences.excludedAudioChannels,
            values = DebridStreamAudioChannel.defaultOrder,
            label = { it.label },
            onSelected = { value ->
                viewModel.setStreamPreferences(uiState.streamPreferences.copy(excludedAudioChannels = value))
                activeStreamPicker = null
            },
            onDismiss = { activeStreamPicker = null }
        )
        DebridStreamPicker.PREFERRED_ENCODES -> DebridMultiChoiceDialog(
            title = stringResource(R.string.debrid_stream_encodes_preferred),
            selectedValues = uiState.streamPreferences.preferredEncodes,
            values = DebridStreamEncode.defaultOrder,
            label = { it.label },
            onSelected = { value ->
                viewModel.setStreamPreferences(uiState.streamPreferences.copy(preferredEncodes = value.ifEmpty { DebridStreamEncode.defaultOrder }))
                activeStreamPicker = null
            },
            onDismiss = { activeStreamPicker = null }
        )
        DebridStreamPicker.REQUIRED_ENCODES -> DebridMultiChoiceDialog(
            title = stringResource(R.string.debrid_stream_encodes_required),
            selectedValues = uiState.streamPreferences.requiredEncodes,
            values = DebridStreamEncode.defaultOrder,
            label = { it.label },
            onSelected = { value ->
                viewModel.setStreamPreferences(uiState.streamPreferences.copy(requiredEncodes = value))
                activeStreamPicker = null
            },
            onDismiss = { activeStreamPicker = null }
        )
        DebridStreamPicker.EXCLUDED_ENCODES -> DebridMultiChoiceDialog(
            title = stringResource(R.string.debrid_stream_encodes_excluded),
            selectedValues = uiState.streamPreferences.excludedEncodes,
            values = DebridStreamEncode.defaultOrder,
            label = { it.label },
            onSelected = { value ->
                viewModel.setStreamPreferences(uiState.streamPreferences.copy(excludedEncodes = value))
                activeStreamPicker = null
            },
            onDismiss = { activeStreamPicker = null }
        )
        DebridStreamPicker.PREFERRED_LANGUAGES -> DebridMultiChoiceDialog(
            title = stringResource(R.string.debrid_stream_languages_preferred),
            selectedValues = uiState.streamPreferences.preferredLanguages,
            values = DebridStreamLanguage.entries,
            label = { it.label },
            onSelected = { value ->
                viewModel.setStreamPreferences(uiState.streamPreferences.copy(preferredLanguages = value))
                activeStreamPicker = null
            },
            onDismiss = { activeStreamPicker = null }
        )
        DebridStreamPicker.REQUIRED_LANGUAGES -> DebridMultiChoiceDialog(
            title = stringResource(R.string.debrid_stream_languages_required),
            selectedValues = uiState.streamPreferences.requiredLanguages,
            values = DebridStreamLanguage.entries,
            label = { it.label },
            onSelected = { value ->
                viewModel.setStreamPreferences(uiState.streamPreferences.copy(requiredLanguages = value))
                activeStreamPicker = null
            },
            onDismiss = { activeStreamPicker = null }
        )
        DebridStreamPicker.EXCLUDED_LANGUAGES -> DebridMultiChoiceDialog(
            title = stringResource(R.string.debrid_stream_languages_excluded),
            selectedValues = uiState.streamPreferences.excludedLanguages,
            values = DebridStreamLanguage.entries,
            label = { it.label },
            onSelected = { value ->
                viewModel.setStreamPreferences(uiState.streamPreferences.copy(excludedLanguages = value))
                activeStreamPicker = null
            },
            onDismiss = { activeStreamPicker = null }
        )
        DebridStreamPicker.REQUIRED_RELEASE_GROUPS -> DebridTextListDialog(
            title = stringResource(R.string.debrid_stream_release_groups_required),
            selectedValues = uiState.streamPreferences.requiredReleaseGroups,
            onSelected = { value ->
                viewModel.setStreamPreferences(uiState.streamPreferences.copy(requiredReleaseGroups = value))
                activeStreamPicker = null
            },
            onDismiss = { activeStreamPicker = null }
        )
        DebridStreamPicker.EXCLUDED_RELEASE_GROUPS -> DebridTextListDialog(
            title = stringResource(R.string.debrid_stream_release_groups_excluded),
            selectedValues = uiState.streamPreferences.excludedReleaseGroups,
            onSelected = { value ->
                viewModel.setStreamPreferences(uiState.streamPreferences.copy(excludedReleaseGroups = value))
                activeStreamPicker = null
            },
            onDismiss = { activeStreamPicker = null }
        )
        null -> Unit
    }

    if (showPrepareCountDialog) {
        DebridPrepareCountDialog(
            selectedLimit = uiState.instantPlaybackPreparationLimit,
            onLimitSelected = { limit ->
                viewModel.setInstantPlaybackPreparationLimit(limit)
                showPrepareCountDialog = false
            },
            onDismiss = { showPrepareCountDialog = false }
        )
    }

}

@Composable
private fun DebridInfoText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = NuvioTheme.colors.TextSecondary,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = NuvioTheme.spacing.sm)
    )
}

internal enum class DebridStreamPicker {
    MAX_RESULTS,
    MAX_PER_RESOLUTION,
    MAX_PER_QUALITY,
    SORT_MODE,
    SIZE_RANGE,
    PREFERRED_RESOLUTIONS,
    REQUIRED_RESOLUTIONS,
    EXCLUDED_RESOLUTIONS,
    PREFERRED_QUALITIES,
    REQUIRED_QUALITIES,
    EXCLUDED_QUALITIES,
    PREFERRED_VISUAL_TAGS,
    REQUIRED_VISUAL_TAGS,
    EXCLUDED_VISUAL_TAGS,
    PREFERRED_AUDIO_TAGS,
    REQUIRED_AUDIO_TAGS,
    EXCLUDED_AUDIO_TAGS,
    PREFERRED_AUDIO_CHANNELS,
    REQUIRED_AUDIO_CHANNELS,
    EXCLUDED_AUDIO_CHANNELS,
    PREFERRED_ENCODES,
    REQUIRED_ENCODES,
    EXCLUDED_ENCODES,
    PREFERRED_LANGUAGES,
    REQUIRED_LANGUAGES,
    EXCLUDED_LANGUAGES,
    REQUIRED_RELEASE_GROUPS,
    EXCLUDED_RELEASE_GROUPS
}

/** Up with no selectable row above (they're greyed out without an account) scrolls [state] back to its top. */
@Composable
private fun Modifier.scrollToTopOnUp(state: LazyListState): Modifier {
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    var listHasFocus by remember { mutableStateOf(false) }
    return onFocusChanged { listHasFocus = it.hasFocus }.onKeyEvent { event ->
        if (event.key != Key.DirectionUp || event.type != KeyEventType.KeyDown || !state.canScrollBackward) return@onKeyEvent false
        if (!focusManager.moveFocus(FocusDirection.Up) || !listHasFocus) scope.launch { state.animateScrollToItem(0) }
        true
    }
}
