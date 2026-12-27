@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.mobile.mobileScrollX
import com.nuvio.tv.ui.theme.NuvioTheme

import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.data.local.SubtitleStyleSettings
import com.nuvio.tv.domain.model.Subtitle
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.screens.player.autosync.AutoSyncPreferences
import com.nuvio.tv.ui.screens.player.autosync.AutoSyncStatusIndicator
import com.nuvio.tv.ui.util.spokenHeading

internal const val SubtitleOffLanguageKey = "__off__"
internal const val SubtitleUnknownLanguageKey = "__unknown__"
internal const val SubtitleFocusTag = "SubtitleFocus"

internal const val RailFadeDurationMs = 120

@Composable
internal fun SubtitleSelectionOverlay(
    visible: Boolean,
    internalTracks: List<TrackInfo>,
    selectedInternalIndex: Int,
    addonSubtitles: List<Subtitle>,
    selectedAddonSubtitle: Subtitle?,
    subtitleStyle: SubtitleStyleSettings,
    isEditingHdrStyle: Boolean = false,
    subtitleDelayMs: Int,
    installedSubtitleAddonOrder: List<String>,
    isLoadingAddons: Boolean,
    useLibass: Boolean = false,
    isUsingMpv: Boolean = false,
    onInternalTrackSelected: (Int) -> Unit,
    onAddonSubtitleSelected: (Subtitle) -> Unit,
    onDisableSubtitles: () -> Unit,
    isSyncPanelOpen: Boolean = false,
    onOpenSyncPanel: () -> Unit = {},
    onEvent: (PlayerEvent) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onSwitchToAudio: (() -> Unit)? = null,
    // Dual subtitles (SubtitleSlots.kt): the Subtitle 1 / Subtitle 2 tabs, and Subtitle 2's own Style column.
    header: (@Composable () -> Unit)? = null,
    styleRail: (@Composable (listState: LazyListState, onMoveLeft: () -> Unit, requesters: Map<String, androidx.compose.ui.focus.FocusRequester>, onFocused: (String) -> Unit) -> Unit)? = null,
    defaultStyleKey: String = StyleFocusKey.DelaySet,
    showAutoSync: Boolean = true
) {
    val autoSyncEnabled by AutoSyncPreferences.enabled.collectAsState()
    val combinedTabs = com.nuvio.tv.ui.appearance.LocalNotflixPresentation.current.active && onSwitchToAudio != null
    val noneLabel = stringResource(R.string.subtitle_none)
    val unknownLabel = stringResource(R.string.subtitle_language_unknown)
    val builtInLabel = stringResource(R.string.subtitle_built_in)
    val forcedLabel = stringResource(R.string.sub_forced_lang)
    var persistedStyleFocusKey by rememberSaveable { mutableStateOf<String?>(null) }
    val sessionPreferredLanguage = remember(visible) { subtitleStyle.preferredLanguage }
    val sessionSecondaryPreferredLanguage = remember(visible) { subtitleStyle.secondaryPreferredLanguage }
    val sessionShowOnlyPreferredLanguages = remember(visible) { subtitleStyle.filtersToPreferredLanguages }
    val sessionSelectedInternalIndex = remember(visible) { selectedInternalIndex }
    val sessionInternalTracks = remember(visible) { internalTracks.map(TrackInfo::copy) }
    val sessionAddonSubtitles = remember(visible, addonSubtitles) { addonSubtitles.map(Subtitle::copy) }
    val sessionSelectedAddonSubtitle = remember(visible) { selectedAddonSubtitle?.copy() }
    val sessionInstalledSubtitleAddonOrder = remember(visible) { installedSubtitleAddonOrder.toList() }
    val sessionIsLoadingAddons = isLoadingAddons
    val sessionSelectedSubtitleLanguageKey = remember(visible) {
        selectedSubtitleLanguageKey(
            internalTracks = sessionInternalTracks,
            selectedInternalIndex = sessionSelectedInternalIndex,
            selectedAddonSubtitle = sessionSelectedAddonSubtitle
        )
    }
    val languageItems = remember(visible, sessionAddonSubtitles) {
        buildSubtitleLanguageRailItems(
            internalTracks = sessionInternalTracks,
            addonSubtitles = sessionAddonSubtitles,
            preferredLanguage = sessionPreferredLanguage,
            secondaryPreferredLanguage = sessionSecondaryPreferredLanguage,
            showOnlyPreferredLanguages = sessionShowOnlyPreferredLanguages,
            currentLanguageKey = sessionSelectedSubtitleLanguageKey,
            noneLabel = noneLabel,
            unknownLabel = unknownLabel
        )
    }
    val sessionInitialLanguageKey = remember(visible, languageItems, sessionSelectedSubtitleLanguageKey) {
        sessionSelectedSubtitleLanguageKey.takeIf { key -> languageItems.any { it.key == key } }
            ?: languageItems.firstOrNull { it.key != SubtitleOffLanguageKey }?.key
            ?: SubtitleOffLanguageKey
    }
    val sessionInitialSelectedOptionId = remember(
        visible,
        sessionInitialLanguageKey,
        sessionSelectedSubtitleLanguageKey
    ) {
        val optionId = selectedSubtitleOptionId(
            internalTracks = sessionInternalTracks,
            selectedInternalIndex = sessionSelectedInternalIndex,
            selectedAddonSubtitle = sessionSelectedAddonSubtitle
        )
        optionId.takeIf { sessionInitialLanguageKey == sessionSelectedSubtitleLanguageKey }
    }
    fun buildSessionOptions(languageKey: String, activeSelectedOptionId: String?): List<SubtitleOptionRailItem> {
        return buildSubtitleOptionRailItems(
            selectedLanguageKey = languageKey,
            internalTracks = sessionInternalTracks,
            addonSubtitles = sessionAddonSubtitles,
            installedAddonOrder = sessionInstalledSubtitleAddonOrder,
            selectedOptionId = activeSelectedOptionId,
            builtInLabel = builtInLabel,
            forcedLabel = forcedLabel,
            unknownLabel = unknownLabel
        )
    }

    val sessionInitialSubtitleOptions = remember(
        visible,
        sessionInitialLanguageKey,
        sessionInitialSelectedOptionId,
        sessionInternalTracks,
        sessionAddonSubtitles,
        sessionInstalledSubtitleAddonOrder
    ) {
        buildSessionOptions(sessionInitialLanguageKey, sessionInitialSelectedOptionId)
    }
    val sessionInitialOptionTargetId = remember(visible) {
        sessionInitialSelectedOptionId
            ?.takeIf { id -> sessionInitialSubtitleOptions.any { it.id == id } }
            ?: sessionInitialSubtitleOptions.firstOrNull()?.id
    }
    var selectedLanguageKey by remember(visible) {
        mutableStateOf(sessionInitialLanguageKey)
    }
    var selectedOptionId by remember(visible) {
        mutableStateOf(sessionInitialSelectedOptionId)
    }
    val subtitleOptions = remember(
        selectedLanguageKey,
        selectedOptionId,
        sessionInternalTracks,
        sessionAddonSubtitles,
        sessionInstalledSubtitleAddonOrder
    ) {
        if (selectedLanguageKey == sessionInitialLanguageKey && selectedOptionId == sessionInitialSelectedOptionId) {
            sessionInitialSubtitleOptions
        } else {
            buildSessionOptions(selectedLanguageKey, selectedOptionId)
        }
    }
    var lastFocusedLanguageKey by remember(visible) {
        mutableStateOf(sessionInitialLanguageKey.takeIf { key -> languageItems.any { it.key == key } })
    }
    var optionFocusMemory by remember(visible) {
        mutableStateOf<Map<String, String>>(
            sessionInitialOptionTargetId
                ?.let { mapOf(sessionInitialLanguageKey to it) }
                ?: emptyMap()
        )
    }
    var optionEntryLanguageKey by remember(visible) { mutableStateOf(sessionInitialLanguageKey) }
    var styleEntryOptionId by remember(visible) { mutableStateOf(sessionInitialOptionTargetId) }
    var activeRail by remember(visible) { mutableStateOf<OverlayFocusRail?>(null) }
    var activeOptionFocusId by remember(visible) { mutableStateOf<String?>(sessionInitialOptionTargetId) }
    var activeStyleFocusKey by remember(visible) { mutableStateOf<String?>(null) }
    var lastStyleFocusKey by remember(visible) { mutableStateOf(persistedStyleFocusKey) }
    var revealStyleRail by remember(visible) {
        mutableStateOf(sessionInitialSelectedOptionId != null)
    }
    var languageFocusToken by remember(visible) { mutableStateOf(0) }
    var optionFocusToken by remember(visible) { mutableStateOf(0) }
    var styleFocusToken by remember(visible) { mutableStateOf(0) }
    var pendingLanguageFocusKey by remember(visible) { mutableStateOf<String?>(null) }
    var pendingOptionFocusId by remember(visible) { mutableStateOf<String?>(null) }
    var pendingOptionFocusLanguageKey by remember(visible) { mutableStateOf<String?>(null) }
    var pendingStyleFocusKey by remember(visible) { mutableStateOf<String?>(null) }
    val overlaySessionKey = remember(visible) { Any() }
    val languageInitialVisibleIndex = remember(visible, languageItems, sessionInitialLanguageKey) {
        preferredVisibleStartIndex(languageItems.indexOfFirst { it.key == sessionInitialLanguageKey })
    }
    val optionInitialVisibleIndex = remember(visible, sessionInitialSubtitleOptions, sessionInitialSelectedOptionId) {
        preferredVisibleStartIndex(sessionInitialSubtitleOptions.indexOfFirst { it.id == sessionInitialSelectedOptionId })
    }
    val languageListState = remember(overlaySessionKey) {
        LazyListState(firstVisibleItemIndex = languageInitialVisibleIndex)
    }
    val optionListState = remember(overlaySessionKey) {
        LazyListState(firstVisibleItemIndex = optionInitialVisibleIndex)
    }
    val styleListState = remember(overlaySessionKey) {
        LazyListState(firstVisibleItemIndex = 0)
    }
    val languageItemRequesters = rememberFocusRequesterMap(languageItems.map { it.key })
    val optionItemRequesters = rememberFocusRequesterMap(subtitleOptions.map { it.id })
    var syncPanelWasOpen by remember(visible) { mutableStateOf(false) }
    LaunchedEffect(isSyncPanelOpen) {
        if (isSyncPanelOpen) {
            syncPanelWasOpen = true
        } else if (syncPanelWasOpen) {
            syncPanelWasOpen = false
            withFrameNanos { }
            val targetId = activeOptionFocusId ?: selectedOptionId
            runCatching { targetId?.let { optionItemRequesters[it]?.requestFocus() } }
        }
    }
    val styleRequesters = rememberStyleFocusRequesters()
    val optionRailVisible = selectedLanguageKey != SubtitleOffLanguageKey
    val styleRailVisible = optionRailVisible && (revealStyleRail || subtitleOptions.any { it.isSelected })
    val optionTargetId: String? = remember(subtitleOptions, optionFocusMemory, selectedLanguageKey, selectedOptionId) {
        selectedOptionId?.takeIf { id -> subtitleOptions.any { it.id == id } }
            ?: optionFocusMemory[selectedLanguageKey]?.takeIf { id -> subtitleOptions.any { it.id == id } }
            ?: subtitleOptions.firstOrNull()?.id
    }
    val styleTargetKey = remember(lastStyleFocusKey) {
        lastStyleFocusKey ?: defaultStyleKey
    }
    val isAssTrackActive = remember(
        useLibass,
        isUsingMpv,
        subtitleOptions,
        selectedOptionId,
        sessionInternalTracks,
        sessionSelectedInternalIndex,
        sessionSelectedAddonSubtitle
    ) {
        if (!useLibass && !isUsingMpv) return@remember false
        val selectedOption = subtitleOptions.firstOrNull { it.id == selectedOptionId }
        val isAss = when (selectedOption?.kind) {
            SubtitleOptionKind.INTERNAL, SubtitleOptionKind.ADDON -> selectedOption.formatBadge == "ASS"
            null -> sessionSelectedAddonSubtitle?.subtitleFormatBadge()?.let { it == "ASS" }
                ?: (sessionInternalTracks.getOrNull(sessionSelectedInternalIndex)?.subtitleFormatBadge() == "ASS")
        }
        isAss && (isUsingMpv || useLibass)
    }
    val supportsAssStyleCustomization = isAssTrackActive && isUsingMpv
    val isStyleDisabledByLibass = isAssTrackActive && !(supportsAssStyleCustomization && subtitleStyle.customizeAss)

    fun requestLanguageFocus(targetKey: String?) {
        val resolvedKey = targetKey
            ?.takeIf { key -> languageItems.any { it.key == key } }
            ?: languageItems.firstOrNull()?.key
            ?: return
        pendingLanguageFocusKey = resolvedKey
        languageFocusToken += 1
    }

    fun requestOptionFocus(
        targetId: String?,
        languageKey: String = selectedLanguageKey,
        reason: String
    ) {
        val resolvedId = targetId ?: subtitleOptions.firstOrNull()?.id
            ?: return
        if (pendingOptionFocusId == resolvedId && pendingOptionFocusLanguageKey == languageKey) {
            Log.d(
                SubtitleFocusTag,
                "option_restore_skip reason=duplicate_pending source=$reason language=$languageKey id=$resolvedId"
            )
            return
        }
        if (
            activeRail == OverlayFocusRail.OPTION &&
            languageKey == selectedLanguageKey &&
            activeOptionFocusId == resolvedId
        ) {
            Log.d(
                SubtitleFocusTag,
                "option_restore_skip reason=already_focused source=$reason language=$languageKey id=$resolvedId"
            )
            return
        }
        pendingOptionFocusId = resolvedId
        pendingOptionFocusLanguageKey = languageKey
        Log.d(
            SubtitleFocusTag,
            "option_restore_schedule source=$reason language=$languageKey id=$resolvedId"
        )
        optionFocusToken += 1
    }

    fun requestStyleFocus(targetKey: String?, reason: String) {
        val requestedKey = targetKey ?: defaultStyleKey
        val resolvedKey = when {
            requestedKey == StyleFocusKey.CustomizeAss && !supportsAssStyleCustomization -> {
                StyleFocusKey.FontSizeDecrease
            }
            isStyleDisabledByLibass && !requestedKey.isAssAlwaysEnabledFocusKey(supportsAssStyleCustomization) -> {
                if (supportsAssStyleCustomization) StyleFocusKey.CustomizeAss else StyleFocusKey.FontSizeDecrease
            }
            requestedKey.startsWith("${StyleFocusKey.OutlineColorPrefix}:") && !subtitleStyle.outlineEnabled -> {
                StyleFocusKey.OutlineToggle
            }
            requestedKey.isHdrBrightnessFocusKey() && !isEditingHdrStyle -> StyleFocusKey.OpacityDecrease
            else -> requestedKey
        }.takeIf { key -> styleRequesters.containsKey(key) } ?: defaultStyleKey
        if (
            pendingStyleFocusKey == resolvedKey &&
            activeRail == OverlayFocusRail.STYLE &&
            activeStyleFocusKey == resolvedKey
        ) {
            Log.d(
                SubtitleFocusTag,
                "style_focus_skip reason=already_focused source=$reason key=$resolvedKey"
            )
            return
        }
        pendingStyleFocusKey = resolvedKey
        Log.d(
            SubtitleFocusTag,
            "style_focus_schedule source=$reason key=$resolvedKey"
        )
        styleFocusToken += 1
    }

    fun moveFocusToLanguageRail() {
        requestLanguageFocus(optionEntryLanguageKey)
    }

    fun moveFocusToOptionRail() {
        optionEntryLanguageKey = lastFocusedLanguageKey ?: selectedLanguageKey
        requestOptionFocus(
            targetId = optionTargetId,
            languageKey = selectedLanguageKey,
            reason = "language_to_option"
        )
    }

    fun moveFocusBackToOptionRail() {
        val targetId = styleEntryOptionId?.takeIf { id -> subtitleOptions.any { it.id == id } }
            ?: optionTargetId
        requestOptionFocus(
            targetId = targetId,
            languageKey = selectedLanguageKey,
            reason = "style_to_option"
        )
    }

    fun moveFocusToStyleRail() {
        styleEntryOptionId = optionFocusMemory[selectedLanguageKey]?.takeIf { id ->
            subtitleOptions.any { it.id == id }
        } ?: selectedOptionId?.takeIf { id ->
            subtitleOptions.any { it.id == id }
        } ?: subtitleOptions.firstOrNull()?.id
        revealStyleRail = true
        requestStyleFocus(targetKey = styleTargetKey, reason = "option_to_style")
    }

    PlayerOverlayScaffold(
        visible = visible,
        onDismiss = onDismiss,
        modifier = modifier,
        captureKeys = false,
        contentPadding = PaddingValues(start = 52.dp, end = 52.dp, top = 36.dp, bottom = 76.dp)
    ) {
        LaunchedEffect(visible, combinedTabs) {
            if (!visible || combinedTabs) return@LaunchedEffect
            if (sessionInitialLanguageKey != SubtitleOffLanguageKey && sessionInitialSelectedOptionId != null) {
                Log.d(
                    SubtitleFocusTag,
                    "overlay_open focus=option selectedLanguage=$sessionInitialLanguageKey selectedOption=$sessionInitialSelectedOptionId showStyle=true"
                )
                requestOptionFocus(
                    targetId = sessionInitialSelectedOptionId,
                    languageKey = sessionInitialLanguageKey,
                    reason = "overlay_open"
                )
            } else {
                Log.d(
                    SubtitleFocusTag,
                    "overlay_open focus=language selectedLanguage=$sessionInitialLanguageKey showOption=${sessionInitialLanguageKey != SubtitleOffLanguageKey} showStyle=${sessionInitialSelectedOptionId != null}"
                )
                requestLanguageFocus(sessionInitialLanguageKey)
            }
        }

        LaunchedEffect(visible, sessionInitialLanguageKey, languageItems) {
            if (!visible) return@LaunchedEffect
            val targetIndex = languageItems.indexOfFirst { it.key == sessionInitialLanguageKey }
            if (targetIndex >= 0) {
                languageListState.scrollItemIntoView(targetIndex)
            }
        }

        LaunchedEffect(visible, selectedOptionId) {
            if (visible && selectedOptionId != null) {
                revealStyleRail = true
            }
        }

        LaunchedEffect(visible, styleRailVisible, styleFocusToken) {
            if (!visible || !styleRailVisible || styleFocusToken <= 0) return@LaunchedEffect
            val targetKey = pendingStyleFocusKey ?: return@LaunchedEffect
            val requester = styleRequesters[targetKey] ?: run {
                pendingStyleFocusKey = null
                return@LaunchedEffect
            }
            val targetIndex = styleListIndexForFocusKey(
                focusKey = targetKey,
                hasHdrBrightnessItem = isEditingHdrStyle,
                hasCustomizeAssItem = supportsAssStyleCustomization
            )
            repeat(8) { attempt ->
                styleListState.scrollItemIntoView(targetIndex)
                Log.d(
                    SubtitleFocusTag,
                    "style_focus_request attempt=$attempt key=$targetKey activeRail=$activeRail activeStyleKey=$activeStyleFocusKey"
                )
                requester.requestFocusAfterFrames(frames = if (attempt == 0) 2 else 1)
                if (activeRail == OverlayFocusRail.STYLE && activeStyleFocusKey == targetKey) {
                    Log.d(
                        SubtitleFocusTag,
                        "style_focus_complete attempt=$attempt key=$targetKey"
                    )
                    pendingStyleFocusKey = null
                    return@LaunchedEffect
                }
            }
            Log.d(
                SubtitleFocusTag,
                "style_focus_timeout key=$targetKey activeStyleKey=$activeStyleFocusKey"
            )
            pendingStyleFocusKey = null
        }

        Column(verticalArrangement = Arrangement.Bottom) {
            if (com.nuvio.tv.ui.appearance.LocalNotflixPresentation.current.active && onSwitchToAudio != null) {
                NotflixAudioSubtitleTabs(audioSelected = false, onAudio = onSwitchToAudio, onSubtitles = {})
            }
            Text(
                text = stringResource(R.string.subtitle_dialog_title),
                style = MaterialTheme.typography.headlineMedium,
                color = Color.White,
                modifier = Modifier.spokenHeading().padding(bottom = NuvioTheme.spacing.md)
            )
            header?.invoke()

            Row(modifier = Modifier.mobileScrollX(), horizontalArrangement = Arrangement.spacedBy(14.dp)) { // Scrolls sideways in the mobile view
                SubtitleLanguageRail(
                    items = languageItems,
                    selectedLanguageKey = selectedLanguageKey,
                    listState = languageListState,
                    itemFocusRequesters = languageItemRequesters,
                    focusTargetKey = pendingLanguageFocusKey,
                    focusToken = languageFocusToken,
                    onFocusRequestConsumed = {
                        pendingLanguageFocusKey = null
                    },
                    onMoveRight = if (optionRailVisible && subtitleOptions.isNotEmpty()) ::moveFocusToOptionRail else null,
                    onLanguageSelected = { languageKey ->
                        Log.d(
                            SubtitleFocusTag,
                            "language_select key=$languageKey previous=$selectedLanguageKey"
                        )
                        selectedLanguageKey = languageKey
                        lastFocusedLanguageKey = languageKey
                        optionEntryLanguageKey = languageKey
                        activeRail = OverlayFocusRail.LANGUAGE
                        if (languageKey == SubtitleOffLanguageKey) {
                            selectedOptionId = null
                            revealStyleRail = false
                            onDisableSubtitles()
                        } else {
                            val nextOptions = buildSessionOptions(languageKey, selectedOptionId)
                            val nextSelectedId = selectedOptionId?.takeIf { id ->
                                nextOptions.any { it.id == id }
                            }
                            val nextTargetId = nextSelectedId
                                ?: optionFocusMemory[languageKey]?.takeIf { id ->
                                    nextOptions.any { it.id == id }
                                }
                                ?: nextOptions.firstOrNull()?.id
                            if (nextTargetId != null) {
                                optionFocusMemory = optionFocusMemory + (languageKey to nextTargetId)
                            }
                            revealStyleRail = nextSelectedId != null
                            requestOptionFocus(
                                targetId = nextTargetId,
                                languageKey = languageKey,
                                reason = "language_select"
                            )
                        }
                    },
                    onLanguageFocused = { key ->
                        lastFocusedLanguageKey = key
                        optionEntryLanguageKey = key
                        activeRail = OverlayFocusRail.LANGUAGE
                        activeStyleFocusKey = null
                    }
                )

                RailFadeIn(visible = optionRailVisible) {
                    SubtitleOptionsRail(
                        selectedLanguageKey = selectedLanguageKey,
                        options = subtitleOptions,
                        hasAvailableLanguages = languageItems.size > 1,
                        isLoadingAddons = sessionIsLoadingAddons,
                        listState = optionListState,
                        itemFocusRequesters = optionItemRequesters,
                        focusTargetId = pendingOptionFocusId,
                        focusLanguageKey = pendingOptionFocusLanguageKey,
                        focusToken = optionFocusToken,
                        onFocusRequestConsumed = {
                            pendingOptionFocusId = null
                            pendingOptionFocusLanguageKey = null
                        },
                        onOptionFocused = {
                            optionFocusMemory = optionFocusMemory + (selectedLanguageKey to it)
                            styleEntryOptionId = it
                            activeOptionFocusId = it
                            activeRail = OverlayFocusRail.OPTION
                            activeStyleFocusKey = null
                        },
                        onMoveLeft = ::moveFocusToLanguageRail,
                        onMoveRight = ::moveFocusToStyleRail,
                        onInternalTrackSelected = { optionId, trackIndex ->
                            selectedOptionId = optionId
                            optionFocusMemory = optionFocusMemory + (selectedLanguageKey to optionId)
                            styleEntryOptionId = optionId
                            activeOptionFocusId = optionId
                            activeRail = OverlayFocusRail.OPTION
                            onInternalTrackSelected(trackIndex)
                            revealStyleRail = true
                        },
                        onAddonSubtitleSelected = { optionId, subtitle ->
                            selectedOptionId = optionId
                            optionFocusMemory = optionFocusMemory + (selectedLanguageKey to optionId)
                            styleEntryOptionId = optionId
                            activeOptionFocusId = optionId
                            activeRail = OverlayFocusRail.OPTION
                            onAddonSubtitleSelected(subtitle)
                            revealStyleRail = true
                        },
                        onOptionLongPressed = { optionId ->
                            activeOptionFocusId = optionId
                            activeRail = OverlayFocusRail.OPTION
                            val isSelectedAddon = optionId == selectedOptionId &&
                                subtitleOptions.firstOrNull { it.id == optionId }?.addonSubtitle != null
                            if (isSelectedAddon && autoSyncEnabled) {
                                onOpenSyncPanel()
                            }
                        }
                    )
                }

                val onStyleFocused: (String) -> Unit = {
                    activeRail = OverlayFocusRail.STYLE
                    activeStyleFocusKey = it
                    pendingStyleFocusKey = null
                    lastStyleFocusKey = it
                    persistedStyleFocusKey = it
                }
                RailFadeIn(visible = styleRailVisible) {
                    if (styleRail != null) styleRail(styleListState, ::moveFocusBackToOptionRail, styleRequesters, onStyleFocused) else SubtitleStyleRail(
                        subtitleStyle = subtitleStyle,
                        isEditingHdrStyle = isEditingHdrStyle,
                        subtitleDelayMs = subtitleDelayMs,
                        listState = styleListState,
                        onMoveLeft = ::moveFocusBackToOptionRail,
                        focusRequesters = styleRequesters,
                        onStyleFocused = onStyleFocused,
                        onEvent = onEvent,
                        isStyleDisabledByLibass = isStyleDisabledByLibass,
                        supportsAssStyleCustomization = supportsAssStyleCustomization
                    )
                }
            }
        }

        if (showAutoSync) AutoSyncStatusIndicator(
            subtitleUrl = selectedAddonSubtitle?.url,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .offset(y = 40.dp)
        )
    }
}

internal suspend fun androidx.compose.foundation.lazy.LazyListState.scrollItemIntoView(
    targetIndex: Int,
    contextItemsBefore: Int = 1
) {
    if (layoutInfo.visibleItemsInfo.any { it.index == targetIndex }) return
    scrollToItem((targetIndex - contextItemsBefore).coerceAtLeast(0))
}
