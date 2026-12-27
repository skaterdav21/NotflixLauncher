package com.nuvio.tv.ui.screens.settings

import com.nuvio.tv.ui.theme.NuvioTheme

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Reorder
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.R
import com.nuvio.tv.ui.appearance.LocalNotflixPresentation
import com.nuvio.tv.ui.screens.addon.QrCodeOverlay

@Composable
fun LayoutSettingsScreen(
    viewModel: LayoutSettingsViewModel = hiltViewModel(),
    onBackPress: () -> Unit
) {
    BackHandler { onBackPress() }

    SettingsStandaloneScaffold(
        title = stringResource(R.string.layout_title),
        subtitle = stringResource(R.string.layout_subtitle)
    ) {
        LayoutSettingsContent(viewModel = viewModel)
    }
}

@Composable
internal fun LayoutSettingsContent(
    viewModel: LayoutSettingsViewModel = hiltViewModel(),
    initialFocusRequester: FocusRequester? = null,
    essentialMode: Boolean = false,
    sectionOverride: LayoutSection? = null,
    embeddedDetailRows: Boolean = false,
    onNavigateToCatalogOrder: (() -> Unit)? = null,
    onNavigateToCollections: (() -> Unit)? = null
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val streamBadgeUiState by viewModel.streamBadgeUiState.collectAsStateWithLifecycle()
    val customPosterQrState by viewModel.customPosterQrState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val notflixAppearance = LocalNotflixPresentation.current.active
    val sections = sectionOverride?.let { listOf(it) } ?: visibleLayoutSections(
        essentialMode = essentialMode,
        focusedPosterHasOptions = uiState.focusedPosterHasOptions() && !com.nuvio.tv.mobile.rememberIsPhoneDevice(), // Nothing is highlighted on a touch screen
        notflixAppearance = notflixAppearance
    )
    val jump = LocalSettingsSearchJump.current
    var expandedSections by rememberSaveable(essentialMode, jump?.destination?.section) {
        mutableStateOf(listOfNotNull(jump?.destination?.section ?: LayoutSection.HOME_LAYOUT.name.takeIf { essentialMode }))
    }
    // The Home Content row that opened another screen: focus goes back to it, not to the first section.
    var returnRow by rememberSaveable { mutableStateOf<String?>(null) }
    var leaving by remember { mutableStateOf(false) } // Not kept, so it is false again on the way back
    val returnFocus = returnRow?.takeIf { LayoutSection.HOME_CONTENT.name in expandedSections }?.let { initialFocusRequester }
    val homeRows: @Composable () -> Unit = {
        @Composable
        fun HomeRow(key: String, title: Int, subtitle: Int, icon: ImageVector, open: () -> Unit) = SettingsActionRow(
            title = stringResource(title),
            subtitle = stringResource(subtitle),
            onClick = { returnRow = key; leaving = true; open() },
            leadingIcon = icon,
            modifier = (if (returnFocus != null && returnRow == key) Modifier.focusRequester(returnFocus) else Modifier)
                .onFocusChanged { if (it.isFocused && !leaving && returnRow == key) returnRow = null }
        )
        onNavigateToCatalogOrder?.let {
            HomeRow("rows", R.string.settings_home_screen_rows, R.string.settings_home_screen_rows_subtitle, Icons.Default.Reorder, it)
        }
        onNavigateToCollections?.let {
            HomeRow("collections", R.string.collections_card_title, R.string.collections_card_subtitle, Icons.Default.FolderOpen, it)
        }
    }
    val customPosterQrFocusRequester = remember { FocusRequester() }
    val streamBadgeQrFocusRequester = remember { FocusRequester() }

    if (embeddedDetailRows) {
        LayoutDetailPageSection(uiState, viewModel::onEvent)
        return
    }

    LaunchedEffect(streamBadgeUiState.serverError) {
        val error = streamBadgeUiState.serverError ?: return@LaunchedEffect
        Toast.makeText(context, error, Toast.LENGTH_SHORT).show()
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        SettingsDetailHeader(
            // A phone shows one title: the name the page has in the list, beside the back arrow
            title = stringResource(if (com.nuvio.tv.mobile.rememberIsMobileView()) R.string.settings_layout else R.string.layout_title),
            subtitle = stringResource(
                if (essentialMode) R.string.layout_selection_subtitle else R.string.layout_subtitle
            )
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            SettingsGroupCard(modifier = Modifier.fillMaxSize()) {
                val listState = rememberSettingsSearchListState()
                Box(modifier = Modifier.fillMaxSize()) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize().settingsArrowRoom(listState),
                        contentPadding = PaddingValues(bottom = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
                    ) {
                        items(items = sections, key = { it.name }) { section ->
                            val expanded = sectionOverride != null || section.name in expandedSections
                            if (sectionOverride != null) {
                                Column(verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
                                    if (section == LayoutSection.HOME_CONTENT) homeRows()
                                    LayoutSectionContent(
                                        section = section,
                                        uiState = uiState,
                                        streamBadgeUiState = streamBadgeUiState,
                                        viewModel = viewModel,
                                        customPosterQrFocusRequester = customPosterQrFocusRequester,
                                        streamBadgeQrFocusRequester = streamBadgeQrFocusRequester
                                    )
                                }
                            } else {
                                SettingsCollapsibleSection(
                                    title = stringResource(section.title),
                                    description = stringResource(section.description),
                                    icon = section.icon,
                                    expanded = expanded,
                                    onToggle = {
                                        expandedSections = if (expanded) {
                                            expandedSections - section.name
                                        } else {
                                            expandedSections + section.name
                                        }
                                    },
                                    focusRequester = if (section == sections.first() && returnFocus == null) initialFocusRequester else null,
                                    modifier = Modifier.testTag(LayoutSettingsTestTags.section(section))
                                ) {
                                    if (section == LayoutSection.HOME_CONTENT) homeRows()
                                    LayoutSectionContent(
                                        section = section,
                                        uiState = uiState,
                                        streamBadgeUiState = streamBadgeUiState,
                                        viewModel = viewModel,
                                        customPosterQrFocusRequester = customPosterQrFocusRequester,
                                        streamBadgeQrFocusRequester = streamBadgeQrFocusRequester
                                    )
                                }
                            }
                        }
                    }
                    SettingsVerticalScrollIndicators(state = listState)
                }
            }

        if (streamBadgeUiState.isQrModeActive) {
            QrCodeOverlay(
                qrBitmap = streamBadgeUiState.qrCodeBitmap,
                serverUrl = streamBadgeUiState.serverUrl,
                instruction = stringResource(R.string.stream_badge_qr_instruction),
                onClose = {
                    streamBadgeQrFocusRequester.requestFocus()
                    viewModel.stopStreamBadgeQrMode()
                },
                qrSize = 168.dp,
                modifier = Modifier.clip(settingsGroupShape())
            )
        }

        if (customPosterQrState.isActive) {
            QrCodeOverlay(
                qrBitmap = customPosterQrState.qrCodeBitmap,
                serverUrl = customPosterQrState.serverUrl,
                instruction = stringResource(R.string.custom_poster_qr_instruction),
                onClose = {
                    customPosterQrFocusRequester.requestFocus()
                    viewModel.stopCustomPosterQrMode()
                },
                qrSize = 168.dp,
                modifier = Modifier.clip(settingsGroupShape())
            )
        }
        }
    }
}

@Composable
private fun LayoutSectionContent(
    section: LayoutSection,
    uiState: LayoutSettingsUiState,
    streamBadgeUiState: StreamBadgeSettingsUiState,
    viewModel: LayoutSettingsViewModel,
    customPosterQrFocusRequester: FocusRequester,
    streamBadgeQrFocusRequester: FocusRequester
) {
    val onEvent: (LayoutSettingsEvent) -> Unit = viewModel::onEvent
    when (section) {
        LayoutSection.HOME_LAYOUT -> LayoutHomeLayoutSection(uiState, onEvent)
        LayoutSection.HOME_CONTENT -> LayoutHomeContentSection(uiState, onEvent)
        LayoutSection.CONTINUE_WATCHING -> LayoutContinueWatchingSection(uiState, onEvent)
        LayoutSection.FOCUSED_POSTER -> LayoutFocusedPosterSection(uiState, onEvent)
        LayoutSection.POSTER_CARD -> LayoutPosterCardSection(uiState, onEvent)
        LayoutSection.CARD_DEPTH -> LayoutCardDepthSection(uiState, onEvent)
        LayoutSection.CUSTOM_POSTERS -> LayoutCustomPosterSection(
            uiState = uiState,
            onEvent = onEvent,
            onConfigureViaPhone = viewModel::startCustomPosterQrMode,
            focusRequester = customPosterQrFocusRequester
        )
        LayoutSection.DETAIL_PAGE -> LayoutDetailPageSection(uiState, onEvent)
        LayoutSection.STREAMS -> LayoutStreamsSection(
            streamBadgeUiState = streamBadgeUiState,
            onShowFileSizeBadgesChange = viewModel::setShowFileSizeBadges,
            onShowAddonLogoChange = viewModel::setShowAddonLogo,
            onBadgePlacementSelected = viewModel::setStreamBadgePlacement,
            onConfigureBadges = viewModel::startStreamBadgeQrMode,
            onShowInPlayerChange = viewModel::setShowBadgesInPlayer,
            onPlayerBadgeSourceSelected = viewModel::setPlayerBadgeSource,
            configureBadgesFocusRequester = streamBadgeQrFocusRequester
        )
    }
}
