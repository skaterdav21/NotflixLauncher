package com.nuvio.tv.ui.screens.addon

import com.nuvio.tv.ui.components.NuvioRowButton
import com.nuvio.tv.ui.components.NuvioActionButton
import com.nuvio.tv.ui.components.skinRestFill
import com.nuvio.tv.ui.components.pageBackground
import com.nuvio.tv.ui.components.skinControlRing
import com.nuvio.tv.ui.components.skinFocusFill
import com.nuvio.tv.ui.theme.NuvioTheme

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.ExperienceMode
import com.nuvio.tv.ui.components.TvReorderList
import com.nuvio.tv.ui.screens.settings.SettingsVerticalScrollIndicators
import com.nuvio.tv.ui.screens.settings.settingsArrowRoom
import com.nuvio.tv.ui.components.TrackingAddonConsentDialog
import com.nuvio.tv.ui.components.LoadingIndicator
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.settings.BuiltInUsenetNoticeDialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.platform.LocalLifecycleOwner
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDirection
import com.nuvio.tv.R
import com.nuvio.tv.ui.util.spokenHeading
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import com.nuvio.tv.ui.util.textBoxKeys

private sealed interface AddonExperienceModeState {
    data object Loading : AddonExperienceModeState
    data class Loaded(val mode: ExperienceMode?) : AddonExperienceModeState
}

private sealed interface AddonRow {
    val key: String

    data class Installed(val addon: Addon) : AddonRow {
        override val key: String get() = addon.baseUrl
    }

    data class BuiltInUsenet(val usenet: BuiltInUsenetRow) : AddonRow {
        override val key: String get() = BUILT_IN_USENET_KEY
    }
}

private sealed interface AddonDeleteFocusRestore {
    data class Cancel(val addonUrl: String) : AddonDeleteFocusRestore
    data class AfterDelete(
        val deletedUrl: String,
        val deletedIndex: Int,
        val targetAddonUrl: String?
    ) : AddonDeleteFocusRestore
}

internal fun resolvePostDeleteTargetAddonUrl(
    addonsBeforeDelete: List<Addon>,
    deletedUrl: String
): String? {
    val deletedIndex = addonsBeforeDelete.indexOfFirst { it.baseUrl == deletedUrl }
    return resolveSurvivingPostDeleteAddonUrl(
        addons = addonsBeforeDelete,
        deletedUrl = deletedUrl,
        preferredTargetUrl = null,
        deletedIndex = deletedIndex
    )
}

internal fun resolveSurvivingPostDeleteAddonUrl(
    addons: List<Addon>,
    deletedUrl: String,
    preferredTargetUrl: String?,
    deletedIndex: Int
): String? {
    val surviving = addons.filterNot { it.baseUrl == deletedUrl }
    if (surviving.isEmpty()) return null
    preferredTargetUrl
        ?.takeIf { target -> surviving.any { it.baseUrl == target } }
        ?.let { return it }
    val fallbackIndex = if (deletedIndex >= 0) {
        deletedIndex.coerceIn(0, surviving.lastIndex)
    } else {
        0
    }
    return surviving[fallbackIndex].baseUrl
}

@OptIn(ExperimentalTvMaterial3Api::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun AddonManagerScreen(
    viewModel: AddonManagerViewModel = hiltViewModel(),
    showBuiltInHeader: Boolean = true,
    onBackPress: () -> Unit = {},
    onNavigateToCatalogOrder: () -> Unit = {},
    onNavigateToCollections: () -> Unit = {},
    catalogOrderReturnToken: Int = 0
) {
    // Notflix look: Notflix's own add-on screen (same view model, same saved add-on order).
    if (com.nuvio.tv.ui.appearance.LocalNotflixPresentation.current.active) {
        NotflixAddonManagerScreen(
            viewModel = viewModel,
            showBuiltInHeader = showBuiltInHeader,
            onBackPress = onBackPress,
            onNavigateToCatalogOrder = onNavigateToCatalogOrder,
            onNavigateToCollections = onNavigateToCollections,
            catalogOrderReturnToken = catalogOrderReturnToken
        )
        return
    }
    val uiState by viewModel.uiState.collectAsState()
    val addonToggleFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    val addonRemoveFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    fun toggleFocusRequesterFor(baseUrl: String): FocusRequester =
        addonToggleFocusRequesters.getOrPut(baseUrl) { FocusRequester() }
    fun removeFocusRequesterFor(baseUrl: String): FocusRequester =
        addonRemoveFocusRequesters.getOrPut(baseUrl) { FocusRequester() }
    val refreshAddonsFocusRequester = remember { FocusRequester() }
    val experienceModeState by remember(viewModel) {
        viewModel.experienceMode.map<ExperienceMode?, AddonExperienceModeState> {
            AddonExperienceModeState.Loaded(it)
        }
    }.collectAsState(initial = AddonExperienceModeState.Loading)
    val experienceMode = (experienceModeState as? AddonExperienceModeState.Loaded)?.mode
    if (experienceModeState is AddonExperienceModeState.Loading) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pageBackground(),
            contentAlignment = Alignment.Center
        ) {
            LoadingIndicator()
        }
        return
    }
    val isEssential = experienceMode == ExperienceMode.ESSENTIAL
    val webConfigMode = viewModel.webConfigMode(experienceMode ?: ExperienceMode.ADVANCED)
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()
    val surfaceFocusRequester = remember { FocusRequester() }
    val manageFromPhoneFocusRequester = remember { FocusRequester() }
    val installButtonFocusRequester = remember { FocusRequester() }
    val textFieldFocusRequester = remember { FocusRequester() }
    val deleteDialogFocusRequester = remember { FocusRequester() }
    var isEditing by remember { mutableStateOf(false) }
    var addonUrlPendingDeletion by remember { mutableStateOf<String?>(null) }
    var usenetNotice by remember { mutableStateOf(false) }
    var pendingDeleteFocusRestore by remember { mutableStateOf<AddonDeleteFocusRestore?>(null) }
    var restoreManageFromPhoneFocus by remember { mutableStateOf(false) }
    var hasHandledInitialFocusState by remember { mutableStateOf(false) }
    val latestUiState by rememberUpdatedState(uiState)
    val latestIsEditing by rememberUpdatedState(isEditing)
    val manageFromPhoneSubtitle = if (webConfigMode == com.nuvio.tv.core.server.AddonWebConfigMode.COLLECTIONS_ONLY) {
        stringResource(R.string.addon_manage_collections_from_phone_subtitle)
    } else {
        stringResource(R.string.addon_manage_from_phone_subtitle)
    }
    val qrInstruction = if (webConfigMode == com.nuvio.tv.core.server.AddonWebConfigMode.COLLECTIONS_ONLY) {
        stringResource(R.string.addon_qr_collections_scan_instruction)
    } else {
        stringResource(R.string.addon_qr_scan_instruction)
    }

    BackHandler { onBackPress() }

    val defaultRefreshAddonsSubtitle = stringResource(R.string.addon_refresh_default_subtitle)
    val refreshedAddonsSubtitle = stringResource(R.string.addon_refresh_done_subtitle)
    var refreshAddonsSubtitle by remember(defaultRefreshAddonsSubtitle) {
        mutableStateOf(defaultRefreshAddonsSubtitle)
    }

    LaunchedEffect(refreshAddonsSubtitle) {
        if (refreshAddonsSubtitle != defaultRefreshAddonsSubtitle) {
            delay(5_000)
            refreshAddonsSubtitle = defaultRefreshAddonsSubtitle
        }
    }

    // When isEditing changes to true, focus the text field and show keyboard
    LaunchedEffect(isEditing) {
        if (isEditing) {
            textFieldFocusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    val requestInputBarFocus = {
        coroutineScope.launch {
            repeat(2) { withFrameNanos { } }
            if (pendingDeleteFocusRestore == null &&
                !uiState.isQrModeActive &&
                uiState.pendingChange == null &&
                !isEditing &&
                addonUrlPendingDeletion == null
            ) {
                runCatching { surfaceFocusRequester.requestFocus() }
            }
        }
    }

    val requestManageFromPhoneFocus = {
        coroutineScope.launch {
            repeat(2) { withFrameNanos { } }
            if (pendingDeleteFocusRestore == null &&
                restoreManageFromPhoneFocus &&
                !uiState.isQrModeActive &&
                uiState.pendingChange == null &&
                !isEditing &&
                addonUrlPendingDeletion == null
            ) {
                runCatching { manageFromPhoneFocusRequester.requestFocus() }
            }
        }
    }

    LaunchedEffect(uiState.isQrModeActive, uiState.pendingChange) {
        if (uiState.isQrModeActive) {
            restoreManageFromPhoneFocus = true
        }
        if (!hasHandledInitialFocusState) {
            hasHandledInitialFocusState = true
            return@LaunchedEffect
        }
        if (pendingDeleteFocusRestore == null &&
            !uiState.isQrModeActive &&
            uiState.pendingChange == null &&
            !isEditing &&
            addonUrlPendingDeletion == null
        ) {
            if (restoreManageFromPhoneFocus) {
                requestManageFromPhoneFocus()
            } else {
                requestInputBarFocus()
            }
        }
    }

    LaunchedEffect(pendingDeleteFocusRestore, addonUrlPendingDeletion) {
        val restore = pendingDeleteFocusRestore ?: return@LaunchedEffect
        if (addonUrlPendingDeletion != null) return@LaunchedEffect
        if (restore is AddonDeleteFocusRestore.AfterDelete) {
            withTimeoutOrNull(600) {
                snapshotFlow { latestUiState.installedAddons }
                    .first { addons -> addons.none { it.baseUrl == restore.deletedUrl } }
            }
        }
        repeat(2) { withFrameNanos { } }
        val currentState = latestUiState
        if (addonUrlPendingDeletion == null &&
            !currentState.isQrModeActive &&
            currentState.pendingChange == null &&
            !latestIsEditing
        ) {
            val addons = currentState.installedAddons
            val targetRequester = when (restore) {
                is AddonDeleteFocusRestore.Cancel -> {
                    if (addons.any { it.baseUrl == restore.addonUrl }) {
                        removeFocusRequesterFor(restore.addonUrl)
                    } else {
                        currentState.addonOrderKeys.firstOrNull()?.let(::toggleFocusRequesterFor)
                            ?: refreshAddonsFocusRequester
                    }
                }
                is AddonDeleteFocusRestore.AfterDelete -> {
                    if (addons.any { it.baseUrl == restore.deletedUrl }) {
                        removeFocusRequesterFor(restore.deletedUrl)
                    } else {
                        resolveSurvivingPostDeleteAddonUrl(
                            addons = addons,
                            deletedUrl = restore.deletedUrl,
                            preferredTargetUrl = restore.targetAddonUrl,
                            deletedIndex = restore.deletedIndex
                        )?.let(::toggleFocusRequesterFor)
                            ?: currentState.builtInUsenet?.let { toggleFocusRequesterFor(BUILT_IN_USENET_KEY) }
                            ?: refreshAddonsFocusRequester
                    }
                }
            }
            runCatching { targetRequester.requestFocus() }
        }
        if (pendingDeleteFocusRestore == restore) {
            pendingDeleteFocusRestore = null
        }
    }

    LaunchedEffect(addonUrlPendingDeletion) {
        if (addonUrlPendingDeletion != null) {
            repeat(2) { withFrameNanos { } }
            runCatching { deleteDialogFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(uiState.transientMessage) {
        if (uiState.transientMessage != null) {
            delay(3200)
            viewModel.clearTransientMessage()
        }
    }

    DisposableEffect(
        lifecycleOwner,
        uiState.isQrModeActive,
        uiState.pendingChange,
        addonUrlPendingDeletion
    ) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (
                    restoreManageFromPhoneFocus &&
                    !uiState.isQrModeActive &&
                    uiState.pendingChange == null &&
                    !isEditing &&
                    addonUrlPendingDeletion == null
                ) {
                    requestManageFromPhoneFocus()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(Unit) {
        onDispose { viewModel.stopQrMode() }
    }

    val deleteRestoreFallback = when (val restore = pendingDeleteFocusRestore) {
        is AddonDeleteFocusRestore.Cancel ->
            restore.addonUrl
                .takeIf { url -> uiState.installedAddons.any { it.baseUrl == url } }
                ?.let(::removeFocusRequesterFor)
        is AddonDeleteFocusRestore.AfterDelete ->
            resolveSurvivingPostDeleteAddonUrl(
                addons = uiState.installedAddons,
                deletedUrl = restore.deletedUrl,
                preferredTargetUrl = restore.targetAddonUrl,
                deletedIndex = restore.deletedIndex
            )?.let(::toggleFocusRequesterFor)
                ?: uiState.builtInUsenet?.let { toggleFocusRequesterFor(BUILT_IN_USENET_KEY) }
                ?: refreshAddonsFocusRequester
        null -> null
    }

    val addonOrderScrollState = rememberScrollState()
    val addonOrderKeys = uiState.addonOrderKeys
    val addonsByUrl = remember(uiState.installedAddons) { uiState.installedAddons.associateBy { it.baseUrl } }
    val addonRows = addonOrderKeys.mapNotNull { key ->
        if (key == BUILT_IN_USENET_KEY) {
            uiState.builtInUsenet?.let(AddonRow::BuiltInUsenet)
        } else {
            addonsByUrl[key]?.let(AddonRow::Installed)
        }
    }
    val addonOrderMovingIndex = uiState.movingAddonKey?.let(addonOrderKeys::indexOf) ?: -1
    val canReorderAddons = !viewModel.isReadOnly && !isEssential && addonOrderKeys.size > 1

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pageBackground()
    ) {
        TvReorderList(
            items = addonRows,
            key = { it.key },
            canMove = { canReorderAddons && uiState.movingAddonKey == null },
            movingKey = uiState.movingAddonKey,
            onStartMove = viewModel::enterAddonMoveMode,
            onMoveBy = viewModel::moveAddonDuringDrag,
            onConfirmMove = { viewModel.confirmAddonMove() },
            onCancelMove = viewModel::cancelAddonMove,
            modifier = Modifier
                .fillMaxSize()
                .focusRestorer(deleteRestoreFallback ?: surfaceFocusRequester).settingsArrowRoom(addonOrderScrollState),
            scrollState = addonOrderScrollState,
            contentPadding = PaddingValues(horizontal = if (com.nuvio.tv.mobile.rememberIsCompact()) NuvioTheme.spacing.lg else 36.dp, vertical = 28.dp),
            header = {
                Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Text(
                text = stringResource(R.string.addon_title),
                style = MaterialTheme.typography.headlineMedium,
                color = if (showBuiltInHeader) NuvioTheme.colors.TextPrimary else Color.Transparent,
                modifier = Modifier.spokenHeading()
            )

            if (viewModel.isReadOnly) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = skinRestFill(Color(0xFF1A3A5C))),
                        shape = RoundedCornerShape(NuvioTheme.radii.md)
                    ) {
                        Text(
                            text = stringResource(R.string.addon_readonly_notice),
                            style = MaterialTheme.typography.bodyMedium,
                            color = NuvioTheme.colors.TextSecondary,
                            modifier = androidx.compose.ui.Modifier.padding(NuvioTheme.spacing.lg)
                        )
                    }
            }

            if (!viewModel.isReadOnly) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateContentSize(),
                        colors = CardDefaults.cardColors(containerColor = NuvioTheme.colors.BackgroundCard),
                        shape = RoundedCornerShape(NuvioTheme.radii.md)
                    ) {
                        Column(modifier = Modifier.padding(20.dp)) {
                            Text(
                                text = stringResource(R.string.addon_install_title),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, textDirection = TextDirection.Content),
                                color = NuvioTheme.colors.TextPrimary,
                            )
                            Spacer(modifier = Modifier.height(NuvioTheme.spacing.md))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // Surface always stays in the tree for stable D-pad focus
                                Surface(
                                    onClick = { isEditing = true },
                                    modifier = Modifier
                                        .weight(1f)
                                        .focusRequester(surfaceFocusRequester),
                                    colors = ClickableSurfaceDefaults.colors(
                                        containerColor = NuvioTheme.colors.BackgroundElevated,
                                        focusedContainerColor = skinFocusFill(NuvioTheme.colors.BackgroundElevated)
                                    ),
                                    border = ClickableSurfaceDefaults.border(
                                        border = Border(
                                            border = BorderStroke(NuvioTheme.spacing.hairline, NuvioTheme.colors.Border),
                                            shape = RoundedCornerShape(NuvioTheme.radii.md)
                                        ),
                                        focusedBorder = Border(
                                            border = skinControlRing(NuvioTheme.spacing.xxs),
                                            shape = RoundedCornerShape(NuvioTheme.radii.md)
                                        )
                                    ),
                                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(NuvioTheme.radii.md)),
                                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1f)
                                ) {
                                    Box(modifier = Modifier.padding(NuvioTheme.spacing.md)) {
                                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                            BasicTextField(
                                                value = uiState.installUrl,
                                                onValueChange = viewModel::onInstallUrlChange,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .focusRequester(textFieldFocusRequester)
                                                    .onFocusChanged {
                                                        if (!it.isFocused && isEditing) {
                                                            isEditing = false
                                                            keyboardController?.hide()
                                                        }
                                                    }
                                                    .textBoxKeys(),
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(
                                                    keyboardType = KeyboardType.Uri,
                                                    imeAction = ImeAction.Done
                                                ),
                                                keyboardActions = KeyboardActions(
                                                    onDone = {
                                                        viewModel.installAddon()
                                                        isEditing = false
                                                        keyboardController?.hide()
                                                        installButtonFocusRequester.requestFocus()
                                                    }
                                                ),
                                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                                    color = NuvioTheme.colors.TextPrimary,
                                                textDirection = TextDirection.Content
                                                ),
                                                cursorBrush = SolidColor(if (isEditing) NuvioTheme.colors.Primary else Color.Transparent),
                                                decorationBox = { innerTextField ->
                                                    if (uiState.installUrl.isEmpty()) {
                                                        Text(
                                                            text = stringResource(R.string.addon_install_placeholder),
                                                            style = MaterialTheme.typography.bodyMedium,
                                                            color = NuvioTheme.colors.TextTertiary
                                                        )
                                                    }
                                                    innerTextField()
                                                }
                                            )
                                        }
                                    }
                                }

                                NuvioRowButton(
                                    onClick = {
                                        viewModel.installAddon()
                                        isEditing = false
                                        keyboardController?.hide()
                                        installButtonFocusRequester.requestFocus()
                                    },
                                    enabled = !uiState.isInstalling,
                                    modifier = Modifier
                                        .focusRequester(installButtonFocusRequester)
                                        .semantics { role = Role.Button },
                                    ink = NuvioTheme.colors.TextPrimary,
                                    classicRing = false
                                ) {
                                    Text(text = if (uiState.isInstalling) stringResource(R.string.addon_installing) else stringResource(R.string.addon_install_btn))
                                }
                            }

                            AnimatedVisibility(visible = uiState.error != null) {
                                Text(
                                    text = uiState.error.orEmpty(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = NuvioTheme.colors.Error,
                                    modifier = Modifier.padding(top = 10.dp)
                                )
                            }
                        }
                    }

            }

                    ManageFromPhoneCard(
                    subtitle = manageFromPhoneSubtitle,
                    onClick = { viewModel.startQrMode(webConfigMode) },
                    focusRequester = manageFromPhoneFocusRequester,
                    onFocusChanged = { isFocused ->
                        if (
                            !isFocused &&
                            !uiState.isQrModeActive &&
                            uiState.pendingChange == null
                        ) {
                            restoreManageFromPhoneFocus = false
                        }
                    }
                )

                    val firstAddonToggleRequester = if (!viewModel.isReadOnly) {
                        addonOrderKeys.firstOrNull()?.let(::toggleFocusRequesterFor)
                    } else {
                        null
                    }
                    RefreshAddonsEntryCard(
                        subtitle = refreshAddonsSubtitle,
                        onClick = {
                            viewModel.requestAddonSyncNow()
                            refreshAddonsSubtitle = refreshedAddonsSubtitle
                        },
                        modifier = Modifier
                            .focusRequester(refreshAddonsFocusRequester)
                            .then(
                                if (firstAddonToggleRequester != null) {
                                    Modifier.focusProperties {
                                        down = firstAddonToggleRequester
                                    }
                                } else {
                                    Modifier
                                }
                            )
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.addon_installed_section),
                            style = MaterialTheme.typography.titleLarge.copy(textDirection = TextDirection.Content),
                            color = NuvioTheme.colors.TextPrimary,
                            modifier = Modifier.spokenHeading(),
                        )
                        Spacer(modifier = Modifier.width(NuvioTheme.spacing.md))
                        if (uiState.isLoading && uiState.installedAddons.isEmpty()) {
                            LoadingIndicator(modifier = Modifier.height(NuvioTheme.spacing.xl))
                        }
                    }

                    if (addonOrderKeys.isEmpty() && !uiState.isLoading) {
                        Text(
                            text = stringResource(R.string.addon_empty),
                            style = MaterialTheme.typography.bodyLarge,
                            color = NuvioTheme.colors.TextSecondary
                        )
                    }
                    Spacer(modifier = Modifier.height(20.dp))
                }
            },
        ) { row, isMoving, onStartMove, onConfirmMove ->
            val key = row.key
            val actionsEnabled = uiState.movingAddonKey == null || isMoving
            val toggleFocusRequester = if (viewModel.isReadOnly) null else toggleFocusRequesterFor(key)
            when (row) {
                is AddonRow.BuiltInUsenet -> BuiltInUsenetCard(
                    enabled = row.usenet.enabled,
                    customName = row.usenet.customName,
                    isMoving = isMoving,
                    canMove = canReorderAddons,
                    actionsEnabled = actionsEnabled,
                    onStartMove = onStartMove,
                    onConfirmMove = onConfirmMove,
                    onEnabledChange = { enabled ->
                        if (enabled && !row.usenet.firstUseAccepted) usenetNotice = true
                        else viewModel.setBuiltInUsenetEnabled(enabled)
                    },
                    isReadOnly = viewModel.isReadOnly,
                    showReorder = !isEssential,
                    toggleFocusRequester = toggleFocusRequester
                )
                is AddonRow.Installed -> AddonCard(
                    addon = row.addon,
                    isMoving = isMoving,
                    canMove = canReorderAddons,
                    actionsEnabled = actionsEnabled,
                    onStartMove = onStartMove,
                    onConfirmMove = onConfirmMove,
                    onRemove = {
                        pendingDeleteFocusRestore = null
                        addonUrlPendingDeletion = key
                    },
                    onEnabledChange = { enabled -> viewModel.setAddonEnabled(key, enabled) },
                    isReadOnly = viewModel.isReadOnly,
                    showReorder = !isEssential,
                    toggleFocusRequester = toggleFocusRequester,
                    removeFocusRequester = if (viewModel.isReadOnly) null else removeFocusRequesterFor(key)
                )
            }
        }

        SettingsVerticalScrollIndicators(
            state = addonOrderScrollState,
            suppressBackward = addonOrderMovingIndex == 0,
            suppressForward = addonOrderMovingIndex >= 0 &&
                addonOrderMovingIndex == addonOrderKeys.lastIndex,
            forceBackward = addonOrderMovingIndex > 0,
            forceForward = addonOrderMovingIndex in 0 until addonOrderKeys.lastIndex
        )

        if (uiState.isQrModeActive || uiState.pendingChange != null) {
            if (uiState.isQrModeActive) {
                QrCodeOverlay(
                    qrBitmap = uiState.qrCodeBitmap,
                    serverUrl = uiState.serverUrl,
                    instruction = qrInstruction,
                    onClose = viewModel::stopQrMode,
                    hasPendingChange = uiState.pendingChange != null
                )
            }

            uiState.pendingChange?.let { pending ->
                ConfirmAddonChangesDialog(
                    pendingChange = pending,
                    onConfirm = { viewModel.confirmPendingChange() },
                    onReject = viewModel::rejectPendingChange
                )
                if (pending.awaitingTrackingConsent) {
                    TrackingAddonConsentDialog(
                        addonName = pending.trackingAddonNames.orEmpty().joinToString(", "),
                        onInstall = { viewModel.confirmPendingChange(trackingConsentGiven = true) },
                        onDismiss = viewModel::dismissPendingTrackingConsent
                    )
                }
            }
        }

        if (usenetNotice) {
            BuiltInUsenetNoticeDialog(
                onTurnOn = {
                    viewModel.setBuiltInUsenetEnabled(true)
                    usenetNotice = false
                },
                onDismiss = { usenetNotice = false }
            )
        }

        addonUrlPendingDeletion?.let { addonUrl ->
            val dismissDeleteDialog = {
                addonUrlPendingDeletion = null
                pendingDeleteFocusRestore = AddonDeleteFocusRestore.Cancel(addonUrl)
            }
            NuvioDialog(
                onDismiss = dismissDeleteDialog,
                title = stringResource(R.string.addon_delete_confirm_title),
                subtitle = stringResource(R.string.addon_delete_confirm_message),
                suppressFirstKeyUp = false
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md, Alignment.End)
                ) {
                    NuvioActionButton(
                        text = stringResource(R.string.addon_delete_no),
                        onClick = dismissDeleteDialog,
                        modifier = Modifier
                            .focusRequester(deleteDialogFocusRequester)
                    )
                    NuvioActionButton(
                        text = stringResource(R.string.addon_delete_yes),
                        onClick = {
                            val currentAddons = uiState.installedAddons
                            val deletedIndex = currentAddons.indexOfFirst { it.baseUrl == addonUrl }
                            val targetAddonUrl = resolvePostDeleteTargetAddonUrl(currentAddons, addonUrl)
                            pendingDeleteFocusRestore = AddonDeleteFocusRestore.AfterDelete(
                                deletedUrl = addonUrl,
                                deletedIndex = deletedIndex,
                                targetAddonUrl = targetAddonUrl
                            )
                            viewModel.removeAddon(addonUrl)
                            addonUrlPendingDeletion = null
                        }
                    )
                }
            }
        }

        AddonMessageOverlay(
            message = uiState.transientMessage,
            isError = uiState.transientMessageIsError
        )
    }
}
