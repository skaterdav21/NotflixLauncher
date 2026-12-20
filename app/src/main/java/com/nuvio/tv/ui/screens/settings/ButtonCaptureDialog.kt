@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.settings

import com.nuvio.tv.mobile.mobileTap
import com.nuvio.tv.R
import androidx.compose.ui.res.stringResource
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SettingsRemote
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.core.apps.InstalledApp
import com.nuvio.tv.core.launcher.ButtonAction
import com.nuvio.tv.core.launcher.ButtonCaptureState
import com.nuvio.tv.core.launcher.ButtonMapping
import com.nuvio.tv.core.launcher.ButtonMappingScope
import com.nuvio.tv.core.launcher.ButtonPressType
import com.nuvio.tv.core.launcher.CapturedButtonInfo
import com.nuvio.tv.core.launcher.RemoteButtonCatalog
import com.nuvio.tv.core.launcher.RemoteButtonDescriptor
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.theme.NuvioTheme

/**
 * Dialog for adding a new remote button mapping by capturing a physical key press (or selecting
 * from known remote buttons), inspecting its availability in Nuvio and globally, and configuring
 * its Single, Double, and Long press actions before saving.
 */
@Composable
internal fun ButtonCaptureDialog(
    captureState: ButtonCaptureState,
    existingMappings: List<ButtonMapping>,
    installedApps: List<InstalledApp>,
    onPhysicalKeyEvent: (AndroidKeyEvent) -> Boolean,
    onRetryCapture: () -> Unit,
    onSelectKnownButton: (Int) -> Unit,
    onConfirmSave: (ButtonMapping) -> Unit,
    onRefreshApps: () -> Unit,
    onCancel: () -> Unit
) {
    var showKnownButtonPicker by remember { mutableStateOf(false) }

    when (captureState) {
        ButtonCaptureState.Idle,
        is ButtonCaptureState.Listening -> {
            val remainingSeconds = (captureState as? ButtonCaptureState.Listening)?.remainingSeconds ?: 10
            val cancelFocusRequester = remember { FocusRequester() }
            LaunchedEffect(Unit) {
                cancelFocusRequester.requestFocusAfterFrames()
            }

            if (showKnownButtonPicker) {
                KnownRemoteButtonPickerDialog(
                    onSelectButton = { keyCode ->
                        showKnownButtonPicker = false
                        onSelectKnownButton(keyCode)
                    },
                    onDismiss = { showKnownButtonPicker = false }
                )
            } else {
                NuvioDialog(
                    onDismiss = onCancel,
                    title = stringResource(R.string.button_mapper_add_button),
                    subtitle = stringResource(R.string.button_mapper_press_the_physical_remote_button_you_want_to),
                    width = 560.dp,
                    suppressFirstKeyUp = false
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .onPreviewKeyEvent { keyEvent ->
                                onPhysicalKeyEvent(keyEvent.nativeKeyEvent)
                            },
                        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(NuvioTheme.radii.md))
                                .background(NuvioTheme.colors.BackgroundCard)
                                .border(
                                    NuvioTheme.spacing.hairline,
                                    NuvioTheme.colors.Border,
                                    RoundedCornerShape(NuvioTheme.radii.md)
                                )
                                .padding(NuvioTheme.spacing.lg),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.SettingsRemote,
                                    contentDescription = null,
                                    tint = NuvioTheme.colors.FocusRing,
                                    modifier = Modifier.size(36.dp)
                                )
                                Text(
                                    text = stringResource(R.string.button_mapper_x_listening, remainingSeconds),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = NuvioTheme.colors.TextPrimary
                                )
                                Text(
                                    text = stringResource(R.string.button_mapper_d_pad_ok_and_back_navigate_this_dialog),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = NuvioTheme.colors.TextSecondary
                                )
                            }
                        }

                        DialogOptionCard(
                            title = stringResource(R.string.button_mapper_choose_from_known_remote_buttons),
                            subtitle = stringResource(R.string.button_mapper_select_home_back_menu_media_netflix_youtube_guide),
                            onClick = { showKnownButtonPicker = true }
                        )

                        DialogOptionCard(
                            title = stringResource(R.string.button_mapper_cancel),
                            subtitle = stringResource(R.string.button_mapper_close_without_adding_a_button_mapping),
                            modifier = Modifier.focusRequester(cancelFocusRequester),
                            onClick = onCancel
                        )
                    }
                }
            }
        }

        ButtonCaptureState.TimedOut -> {
            val retryFocusRequester = remember { FocusRequester() }
            LaunchedEffect(Unit) {
                retryFocusRequester.requestFocusAfterFrames()
            }

            if (showKnownButtonPicker) {
                KnownRemoteButtonPickerDialog(
                    onSelectButton = { keyCode ->
                        showKnownButtonPicker = false
                        onSelectKnownButton(keyCode)
                    },
                    onDismiss = { showKnownButtonPicker = false }
                )
            } else {
                NuvioDialog(
                    onDismiss = onCancel,
                    title = stringResource(R.string.button_mapper_no_button_detected),
                    subtitle = stringResource(R.string.button_mapper_no_key_event_was_received_before_the_capture),
                    width = 560.dp
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(NuvioTheme.radii.md))
                                .background(NuvioTheme.colors.BackgroundCard)
                                .border(
                                    NuvioTheme.spacing.hairline,
                                    NuvioTheme.colors.Border,
                                    RoundedCornerShape(NuvioTheme.radii.md)
                                )
                                .padding(NuvioTheme.spacing.md)
                        ) {
                            Text(
                                text = stringResource(R.string.button_mapper_if_you_pressed_a_branded_shortcut_button_your),
                                style = MaterialTheme.typography.bodySmall,
                                color = NuvioTheme.colors.TextSecondary
                            )
                        }

                        DialogOptionCard(
                            title = stringResource(R.string.button_mapper_try_detecting_again),
                            subtitle = stringResource(R.string.button_mapper_start_another_10_second_button_capture_window),
                            modifier = Modifier.focusRequester(retryFocusRequester),
                            onClick = onRetryCapture
                        )

                        DialogOptionCard(
                            title = stringResource(R.string.button_mapper_choose_from_known_remote_buttons),
                            subtitle = stringResource(R.string.button_mapper_pick_a_standard_android_tv_remote_button_from),
                            onClick = { showKnownButtonPicker = true }
                        )

                        DialogOptionCard(
                            title = stringResource(R.string.button_mapper_cancel),
                            subtitle = stringResource(R.string.button_mapper_return_to_button_mapper),
                            onClick = onCancel
                        )
                    }
                }
            }
        }

        is ButtonCaptureState.Captured -> {
            CapturedButtonConfigurationDialog(
                info = captureState.info,
                existingMapping = existingMappings.firstOrNull { it.keyCode == captureState.info.keyCode },
                installedApps = installedApps,
                onRetryCapture = onRetryCapture,
                onConfirmSave = onConfirmSave,
                onRefreshApps = onRefreshApps,
                onCancel = onCancel
            )
        }
    }
}

@Composable
private fun CapturedButtonConfigurationDialog(
    info: CapturedButtonInfo,
    existingMapping: ButtonMapping?,
    installedApps: List<InstalledApp>,
    onRetryCapture: () -> Unit,
    onConfirmSave: (ButtonMapping) -> Unit,
    onRefreshApps: () -> Unit,
    onCancel: () -> Unit
) {
    val initialDraft = remember(info.keyCode, existingMapping) {
        existingMapping ?: if (info.keyCode == AndroidKeyEvent.KEYCODE_HOME) {
            ButtonMapping.defaultHomeMapping()
        } else {
            ButtonMapping(
                keyCode = info.keyCode,
                displayName = info.descriptor.displayName,
                singleAction = ButtonAction.None,
                doubleAction = ButtonAction.None,
                longAction = ButtonAction.None,
                enabled = true,
                scope = ButtonMappingScope.FOREGROUND_AND_GLOBAL
            )
        }
    }

    var draftMapping by remember(info.keyCode) { mutableStateOf(initialDraft) }
    var editingPressType by remember { mutableStateOf<ButtonPressType?>(null) }
    val primaryFocusRequester = remember { FocusRequester() }

    LaunchedEffect(info.keyCode) {
        primaryFocusRequester.requestFocusAfterFrames()
    }

    val activePressType = editingPressType
    if (activePressType != null) {
        ButtonActionPickerDialog(
            buttonName = draftMapping.displayName,
            pressType = activePressType,
            currentAction = draftMapping.actionFor(activePressType),
            keyCode = draftMapping.keyCode,
            installedApps = installedApps,
            onSelectAction = { chosen ->
                val resolved = if (chosen == ButtonAction.RestoreDefault) {
                    ButtonMapping.defaultActionFor(draftMapping.keyCode, activePressType)
                } else {
                    chosen
                }
                draftMapping = draftMapping.withAction(activePressType, resolved)
                editingPressType = null
            },
            onRefreshApps = onRefreshApps,
            onDismiss = { editingPressType = null }
        )
        return
    }

    NuvioDialog(
        onDismiss = onCancel,
        title = if (info.isSystemReserved) stringResource(R.string.button_mapper_x_system_reserved_button) else stringResource(R.string.button_mapper_x_configure, draftMapping.displayName),
        subtitle = stringResource(R.string.button_mapper_x_key_code_category, info.keyCodeLabel, formatCategoryName(info.descriptor.category)),
        width = 600.dp
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
        ) {
            // Capability & diagnostic summary box
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(NuvioTheme.radii.md))
                    .background(NuvioTheme.colors.BackgroundCard)
                    .border(
                        NuvioTheme.spacing.hairline,
                        NuvioTheme.colors.Border,
                        RoundedCornerShape(NuvioTheme.radii.md)
                    )
                    .padding(NuvioTheme.spacing.md)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.button_mapper_x_status, formatCapabilityBadge(info.capabilityStatus)),
                        style = MaterialTheme.typography.labelLarge,
                        color = NuvioTheme.colors.TextPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = stringResource(
                            R.string.button_mapper_x_availability,
                            if (info.availableInNuvio) stringResource(R.string.button_mapper_x_yes) else stringResource(R.string.button_mapper_x_unverified),
                            if (info.availableGlobally) stringResource(R.string.button_mapper_x_yes) else stringResource(R.string.button_mapper_x_needs_support)
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = NuvioTheme.colors.TextSecondary
                    )
                    info.descriptor.note?.let { note ->
                        Text(
                            text = note,
                            style = MaterialTheme.typography.bodySmall,
                            color = NuvioTheme.colors.TextSecondary
                        )
                    }
                }
            }

            if (info.isSystemReserved) {
                Text(
                    text = stringResource(R.string.button_mapper_volume_power_and_d_pad_navigation_keys_remain),
                    style = MaterialTheme.typography.bodyMedium,
                    color = NuvioTheme.colors.TextSecondary
                )
                DialogOptionCard(
                    title = stringResource(R.string.button_mapper_detect_another_button),
                    subtitle = stringResource(R.string.button_mapper_press_a_different_remote_button),
                    modifier = Modifier.focusRequester(primaryFocusRequester),
                    onClick = onRetryCapture
                )
                DialogOptionCard(
                    title = stringResource(R.string.button_mapper_cancel),
                    subtitle = stringResource(R.string.button_mapper_close_without_saving),
                    onClick = onCancel
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 340.dp),
                    verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs),
                    contentPadding = PaddingValues(vertical = 2.dp)
                ) {
                    item {
                        DialogOptionCard(
                            title = stringResource(R.string.button_mapper_single_click),
                            subtitle = formatButtonActionLabel(draftMapping.singleAction, installedApps),
                            trailing = stringResource(R.string.button_mapper_x_edit),
                            modifier = Modifier.focusRequester(primaryFocusRequester),
                            onClick = { editingPressType = ButtonPressType.SINGLE_PRESS }
                        )
                    }
                    item {
                        DialogOptionCard(
                            title = stringResource(R.string.button_mapper_double_click),
                            subtitle = formatButtonActionLabel(draftMapping.doubleAction, installedApps),
                            trailing = stringResource(R.string.button_mapper_x_edit),
                            onClick = { editingPressType = ButtonPressType.DOUBLE_PRESS }
                        )
                    }
                    item {
                        DialogOptionCard(
                            title = stringResource(R.string.button_mapper_long_press),
                            subtitle = formatButtonActionLabel(draftMapping.longAction, installedApps),
                            trailing = stringResource(R.string.button_mapper_x_edit),
                            onClick = { editingPressType = ButtonPressType.LONG_PRESS }
                        )
                    }
                    item {
                        DialogOptionCard(
                            title = stringResource(R.string.button_mapper_save_mapping),
                            subtitle = stringResource(R.string.button_mapper_x_save_assignments, draftMapping.displayName),
                            trailing = stringResource(R.string.button_mapper_x_confirm),
                            highlighted = true,
                            onClick = { onConfirmSave(draftMapping) }
                        )
                    }
                    item {
                        DialogOptionCard(
                            title = stringResource(R.string.button_mapper_detect_another_button),
                            subtitle = stringResource(R.string.button_mapper_listen_for_a_different_physical_button_press),
                            onClick = onRetryCapture
                        )
                    }
                    item {
                        DialogOptionCard(
                            title = stringResource(R.string.button_mapper_cancel),
                            subtitle = stringResource(R.string.button_mapper_discard_changes_and_close),
                            onClick = onCancel
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun KnownRemoteButtonPickerDialog(
    onSelectButton: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val firstFocusRequester = remember { FocusRequester() }
    val groupedButtons = remember {
        RemoteButtonCatalog.knownButtons.groupBy { it.category }
    }

    LaunchedEffect(Unit) {
        firstFocusRequester.requestFocusAfterFrames()
    }

    NuvioDialog(
        onDismiss = onDismiss,
        title = stringResource(R.string.button_mapper_select_remote_button),
        subtitle = stringResource(R.string.button_mapper_choose_a_supported_remote_button_category),
        width = 580.dp
    ) {
        var attachedFirstFocus = false
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 380.dp),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs),
            contentPadding = PaddingValues(vertical = 4.dp)
        ) {
            groupedButtons.forEach { (category, buttons) ->
                item(key = "header_${category.name}") {
                    Text(
                        text = formatCategoryName(category),
                        style = MaterialTheme.typography.labelMedium,
                        color = NuvioTheme.colors.TextSecondary,
                        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                    )
                }
                items(
                    items = buttons,
                    key = { descriptor: RemoteButtonDescriptor -> descriptor.keyCode }
                ) { descriptor ->
                    val modifier = if (!attachedFirstFocus) {
                        attachedFirstFocus = true
                        Modifier.focusRequester(firstFocusRequester)
                    } else {
                        Modifier
                    }
                    DialogOptionCard(
                        title = descriptor.displayName,
                        subtitle = descriptor.note ?: stringResource(R.string.button_mapper_x_key_code, descriptor.keyCode),
                        trailing = "#${descriptor.keyCode}",
                        modifier = modifier,
                        onClick = { onSelectButton(descriptor.keyCode) }
                    )
                }
            }
        }
    }
}

/**
 * Categorized action picker dialog for assigning an action to Single Click, Double Click, or Long Press.
 */
@Composable
internal fun ButtonActionPickerDialog(
    buttonName: String,
    pressType: ButtonPressType,
    currentAction: ButtonAction,
    keyCode: Int,
    installedApps: List<InstalledApp>,
    onSelectAction: (ButtonAction) -> Unit,
    onRefreshApps: () -> Unit,
    onDismiss: () -> Unit
) {
    var showAppPicker by remember { mutableStateOf(false) }
    val firstFocusRequester = remember { FocusRequester() }

    LaunchedEffect(showAppPicker) {
        if (!showAppPicker) {
            firstFocusRequester.requestFocusAfterFrames()
        }
    }

    if (showAppPicker) {
        InstalledAppSelectorDialog(
            installedApps = installedApps,
            selectedPackageName = (currentAction as? ButtonAction.LaunchApp)?.packageName,
            onSelectApp = { app ->
                showAppPicker = false
                onSelectAction(
                    ButtonAction.LaunchApp(
                        packageName = app.packageName,
                        appLabel = app.label
                    )
                )
            },
            onRefreshApps = onRefreshApps,
            onDismiss = { showAppPicker = false }
        )
        return
    }

    val pressTitle = when (pressType) {
        ButtonPressType.SINGLE_PRESS -> stringResource(R.string.button_mapper_single_click)
        ButtonPressType.DOUBLE_PRESS -> stringResource(R.string.button_mapper_double_click)
        ButtonPressType.LONG_PRESS -> stringResource(R.string.button_mapper_long_press)
    }

    val defaultAction = remember(keyCode, pressType) {
        ButtonMapping.defaultActionFor(keyCode, pressType)
    }

    NuvioDialog(
        onDismiss = onDismiss,
        title = "$buttonName — $pressTitle",
        subtitle = stringResource(R.string.button_mapper_select_an_action_for_this_button_gesture),
        width = 600.dp
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 390.dp),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs),
            contentPadding = PaddingValues(vertical = 4.dp)
        ) {
            // Other (Do Nothing / Restore Default)
            item(key = "cat_other") {
                CategorySectionLabel(stringResource(R.string.button_mapper_x_sec_other))
            }
            item(key = "act_none") {
                DialogOptionCard(
                    title = stringResource(R.string.button_mapper_do_nothing_not_assigned),
                    subtitle = stringResource(R.string.button_mapper_leave_this_press_type_unassigned),
                    selected = currentAction == ButtonAction.None,
                    modifier = Modifier.focusRequester(firstFocusRequester),
                    onClick = { onSelectAction(ButtonAction.None) }
                )
            }
            item(key = "act_restore_default") {
                DialogOptionCard(
                    title = stringResource(R.string.button_mapper_restore_default),
                    subtitle = stringResource(R.string.button_mapper_x_reset_to_default, formatButtonActionLabel(defaultAction, installedApps)),
                    onClick = { onSelectAction(ButtonAction.RestoreDefault) }
                )
            }

            // Nuvio Navigation
            item(key = "cat_nuvio_nav") {
                CategorySectionLabel(stringResource(R.string.button_mapper_x_sec_nuvio_navigation))
            }
            item(key = "act_top_home") {
                DialogOptionCard(
                    title = stringResource(R.string.button_mapper_go_to_top_of_home),
                    subtitle = stringResource(R.string.button_mapper_navigate_to_the_nuvio_home_screen_and_scroll),
                    selected = currentAction == ButtonAction.GoToTopOfHome,
                    onClick = { onSelectAction(ButtonAction.GoToTopOfHome) }
                )
            }
            item(key = "act_open_home") {
                DialogOptionCard(
                    title = stringResource(R.string.button_mapper_open_home),
                    subtitle = stringResource(R.string.button_mapper_open_the_nuvio_home_screen),
                    selected = currentAction == ButtonAction.OpenHome,
                    onClick = { onSelectAction(ButtonAction.OpenHome) }
                )
            }
            item(key = "act_search") {
                DialogOptionCard(
                    title = stringResource(R.string.button_mapper_search),
                    subtitle = stringResource(R.string.button_mapper_open_nuvio_search),
                    selected = currentAction == ButtonAction.OpenSearch,
                    onClick = { onSelectAction(ButtonAction.OpenSearch) }
                )
            }
            item(key = "act_library") {
                DialogOptionCard(
                    title = stringResource(R.string.quick_settings_library),
                    subtitle = stringResource(R.string.button_mapper_open_nuvio_library),
                    selected = currentAction == ButtonAction.OpenLibrary,
                    onClick = { onSelectAction(ButtonAction.OpenLibrary) }
                )
            }
            item(key = "act_settings") {
                DialogOptionCard(
                    title = stringResource(R.string.top_bar_settings),
                    subtitle = stringResource(R.string.button_mapper_open_nuvio_settings),
                    selected = currentAction == ButtonAction.OpenSettings,
                    onClick = { onSelectAction(ButtonAction.OpenSettings) }
                )
            }

            pageActionOptions(currentAction, onSelectAction)

            // Profiles
            item(key = "cat_profiles") {
                CategorySectionLabel(stringResource(R.string.button_mapper_x_sec_profiles))
            }
            item(key = "act_profile_switcher") {
                DialogOptionCard(
                    title = stringResource(R.string.button_mapper_open_profile_switcher),
                    subtitle = stringResource(R.string.button_mapper_switch_between_nuvio_user_profiles),
                    selected = currentAction == ButtonAction.OpenProfileSwitcher,
                    onClick = { onSelectAction(ButtonAction.OpenProfileSwitcher) }
                )
            }

            // Launcher
            item(key = "cat_launcher") {
                CategorySectionLabel(stringResource(R.string.button_mapper_x_sec_launcher))
            }
            item(key = "act_open_apps") {
                DialogOptionCard(
                    title = stringResource(R.string.button_mapper_go_to_apps_row),
                    subtitle = stringResource(R.string.button_mapper_go_to_the_apps_row_on_the_home),
                    selected = currentAction == ButtonAction.OpenApps,
                    onClick = { onSelectAction(ButtonAction.OpenApps) }
                )
            }
            item(key = "act_open_app_drawer") {
                DialogOptionCard(
                    title = stringResource(R.string.button_mapper_open_app_drawer),
                    subtitle = stringResource(R.string.button_mapper_open_the_apps_page_from_the_side_menu),
                    selected = currentAction == ButtonAction.OpenAppDrawer,
                    onClick = { onSelectAction(ButtonAction.OpenAppDrawer) }
                )
            }
            gearMenuActionOptions(currentAction, onSelectAction)

            // Live TV
            item(key = "cat_live_tv") {
                CategorySectionLabel(stringResource(R.string.button_mapper_x_sec_live_tv))
            }
            item(key = "act_live_tv") {
                DialogOptionCard(
                    title = stringResource(R.string.button_mapper_open_live_tv),
                    subtitle = stringResource(R.string.button_mapper_open_nuvio_live_tv_channels),
                    selected = currentAction == ButtonAction.OpenLiveTv,
                    onClick = { onSelectAction(ButtonAction.OpenLiveTv) }
                )
            }
            item(key = "act_tv_guide") {
                DialogOptionCard(
                    title = stringResource(R.string.button_mapper_open_tv_guide),
                    subtitle = stringResource(R.string.button_mapper_open_the_nuvio_live_tv_epg_guide),
                    selected = currentAction == ButtonAction.OpenTvGuide,
                    onClick = { onSelectAction(ButtonAction.OpenTvGuide) }
                )
            }

            // Applications
            item(key = "cat_applications") {
                CategorySectionLabel(stringResource(R.string.button_mapper_x_sec_applications))
            }
            item(key = "act_launch_app") {
                val appSubtitle = if (currentAction is ButtonAction.LaunchApp) {
                    stringResource(R.string.button_mapper_x_currently_selected, formatButtonActionLabel(currentAction, installedApps))
                } else {
                    stringResource(R.string.button_mapper_x_choose_any_app)
                }
                DialogOptionCard(
                    title = stringResource(R.string.button_mapper_launch_installed_application),
                    subtitle = appSubtitle,
                    selected = currentAction is ButtonAction.LaunchApp,
                    trailing = stringResource(R.string.button_mapper_x_browse),
                    onClick = {
                        onRefreshApps()
                        showAppPicker = true
                    }
                )
            }

            // Media
            item(key = "cat_media") {
                CategorySectionLabel(stringResource(R.string.button_mapper_x_sec_media))
            }
            item(key = "act_media_play_pause") {
                DialogOptionCard(
                    title = stringResource(R.string.button_mapper_play_pause),
                    subtitle = stringResource(R.string.button_mapper_send_play_pause_to_the_active_media_session),
                    selected = currentAction == ButtonAction.MediaPlayPause,
                    onClick = { onSelectAction(ButtonAction.MediaPlayPause) }
                )
            }
            item(key = "act_media_rewind") {
                DialogOptionCard(
                    title = stringResource(R.string.button_mapper_rewind),
                    subtitle = stringResource(R.string.button_mapper_send_rewind_to_the_active_media_session),
                    selected = currentAction == ButtonAction.MediaRewind,
                    onClick = { onSelectAction(ButtonAction.MediaRewind) }
                )
            }
            item(key = "act_media_ff") {
                DialogOptionCard(
                    title = stringResource(R.string.button_mapper_fast_forward),
                    subtitle = stringResource(R.string.button_mapper_send_fast_forward_to_the_active_media_session),
                    selected = currentAction == ButtonAction.MediaFastForward,
                    onClick = { onSelectAction(ButtonAction.MediaFastForward) }
                )
            }
            item(key = "act_media_prev") {
                DialogOptionCard(
                    title = stringResource(R.string.button_mapper_previous),
                    subtitle = stringResource(R.string.button_mapper_send_previous_track_to_the_active_media_session),
                    selected = currentAction == ButtonAction.MediaPrevious,
                    onClick = { onSelectAction(ButtonAction.MediaPrevious) }
                )
            }
            item(key = "act_media_next") {
                DialogOptionCard(
                    title = stringResource(R.string.now_playing_next),
                    subtitle = stringResource(R.string.button_mapper_send_next_track_to_the_active_media_session),
                    selected = currentAction == ButtonAction.MediaNext,
                    onClick = { onSelectAction(ButtonAction.MediaNext) }
                )
            }
            item(key = "act_media_stop") {
                DialogOptionCard(
                    title = stringResource(R.string.button_mapper_stop),
                    subtitle = stringResource(R.string.button_mapper_send_stop_to_the_active_media_session),
                    selected = currentAction == ButtonAction.MediaStop,
                    onClick = { onSelectAction(ButtonAction.MediaStop) }
                )
            }
            nowPlayingActionOptions(currentAction, onSelectAction)

            // Android
            item(key = "cat_android") {
                CategorySectionLabel(stringResource(R.string.button_mapper_x_sec_android))
            }
            item(key = "act_android_settings") {
                DialogOptionCard(
                    title = stringResource(R.string.button_mapper_open_android_settings),
                    subtitle = stringResource(R.string.button_mapper_open_the_device_s_system_settings_menu),
                    selected = currentAction == ButtonAction.OpenAndroidSettings,
                    onClick = { onSelectAction(ButtonAction.OpenAndroidSettings) }
                )
            }
            item(key = "act_display_settings") {
                DialogOptionCard(
                    title = stringResource(R.string.button_mapper_open_display_settings),
                    subtitle = stringResource(R.string.button_mapper_open_android_display_sound_settings),
                    selected = currentAction == ButtonAction.OpenDisplaySettings,
                    onClick = { onSelectAction(ButtonAction.OpenDisplaySettings) }
                )
            }
        }
    }
}

/**
 * Installed application selector dialog with app icon, app name, package name, search/filter field,
 * and refresh action.
 */
@Composable
internal fun InstalledAppSelectorDialog(
    installedApps: List<InstalledApp>,
    selectedPackageName: String?,
    onSelectApp: (InstalledApp) -> Unit,
    onRefreshApps: () -> Unit,
    onDismiss: () -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    val filteredApps = remember(installedApps, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) {
            installedApps
        } else {
            installedApps.filter { app ->
                app.label.lowercase().contains(q) ||
                    app.packageName.lowercase().contains(q)
            }
        }
    }
    val listFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        onRefreshApps()
        listFocusRequester.requestFocusAfterFrames()
    }

    NuvioDialog(
        onDismiss = onDismiss,
        title = stringResource(R.string.button_mapper_select_application),
        subtitle = stringResource(R.string.button_mapper_choose_an_installed_application_to_launch_when_this),
        width = 600.dp
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
        ) {
            // Search & Refresh bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                var searchFocused by remember { mutableStateOf(false) }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(NuvioTheme.radii.md))
                        .background(NuvioTheme.colors.BackgroundCard)
                        .border(
                            width = if (searchFocused) 2.dp else NuvioTheme.spacing.hairline,
                            color = if (searchFocused) NuvioTheme.colors.FocusRing else NuvioTheme.colors.Border,
                            shape = RoundedCornerShape(NuvioTheme.radii.md)
                        )
                        .onFocusChanged { searchFocused = it.isFocused }
                        .padding(horizontal = NuvioTheme.spacing.md, vertical = 10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            tint = NuvioTheme.colors.TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Box(modifier = Modifier.weight(1f)) {
                            if (searchQuery.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.button_mapper_search_apps_by_name_or_package),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = NuvioTheme.colors.TextSecondary
                                )
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                    color = NuvioTheme.colors.TextPrimary
                                ),
                                cursorBrush = SolidColor(NuvioTheme.colors.FocusRing),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                Card(
                    onClick = onRefreshApps,
                    colors = CardDefaults.colors(
                        containerColor = NuvioTheme.colors.BackgroundCard,
                        focusedContainerColor = NuvioTheme.colors.FocusBackground
                    ),
                    border = CardDefaults.border(
                        border = Border(
                            border = BorderStroke(NuvioTheme.spacing.hairline, NuvioTheme.colors.Border),
                            shape = RoundedCornerShape(NuvioTheme.radii.md)
                        ),
                        focusedBorder = Border(
                            border = BorderStroke(2.dp, NuvioTheme.colors.FocusRing),
                            shape = RoundedCornerShape(NuvioTheme.radii.md)
                        )
                    ),
                    shape = CardDefaults.shape(RoundedCornerShape(NuvioTheme.radii.md)),
                    scale = CardDefaults.scale(focusedScale = 1f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = stringResource(R.string.button_mapper_x_refresh_apps),
                            tint = NuvioTheme.colors.TextPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.button_mapper_refresh),
                            style = MaterialTheme.typography.labelMedium,
                            color = NuvioTheme.colors.TextPrimary
                        )
                    }
                }
            }

            if (filteredApps.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = NuvioTheme.spacing.lg),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (installedApps.isEmpty()) {
                            stringResource(R.string.button_mapper_x_loading_apps)
                        } else {
                            stringResource(R.string.button_mapper_x_no_apps_match, searchQuery)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = NuvioTheme.colors.TextSecondary
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs),
                    contentPadding = PaddingValues(vertical = 4.dp)
                ) {
                    items(
                        items = filteredApps,
                        key = { app: InstalledApp -> app.packageName }
                    ) { app ->
                        val isFirst = app.packageName == filteredApps.first().packageName
                        val isSelected = app.packageName == selectedPackageName
                        InstalledAppOptionRow(
                            app = app,
                            selected = isSelected,
                            modifier = if (isFirst) Modifier.focusRequester(listFocusRequester) else Modifier,
                            onClick = { onSelectApp(app) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InstalledAppOptionRow(
    app: InstalledApp,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val iconBitmap by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, app.packageName) {
        value = withContext(Dispatchers.Default) {
            runCatching {
                context.packageManager.getApplicationIcon(app.packageName).toBitmap(72, 72)
                    .asImageBitmap()
            }.getOrNull()
        }
    }
    Card(
        onClick = onClick,
        modifier = modifier.mobileTap(onClick = { onClick() }).fillMaxWidth(),
        colors = CardDefaults.colors(
            containerColor = NuvioTheme.colors.BackgroundCard,
            focusedContainerColor = NuvioTheme.colors.FocusBackground
        ),
        border = CardDefaults.border(
            border = Border(
                border = BorderStroke(NuvioTheme.spacing.hairline, NuvioTheme.colors.Border),
                shape = RoundedCornerShape(NuvioTheme.radii.md)
            ),
            focusedBorder = Border(
                border = BorderStroke(2.dp, NuvioTheme.colors.FocusRing),
                shape = RoundedCornerShape(NuvioTheme.radii.md)
            )
        ),
        shape = CardDefaults.shape(RoundedCornerShape(NuvioTheme.radii.md)),
        scale = CardDefaults.scale(focusedScale = 1f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = NuvioTheme.spacing.md, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(NuvioTheme.colors.Surface),
                contentAlignment = Alignment.Center
            ) {
                val icon = iconBitmap
                if (icon != null) {
                    Image(
                        bitmap = icon,
                        contentDescription = app.label,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(36.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Apps,
                        contentDescription = null,
                        tint = NuvioTheme.colors.TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = app.label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (selected) NuvioTheme.colors.FocusRing else NuvioTheme.colors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = app.packageName,
                    style = MaterialTheme.typography.bodySmall,
                    color = NuvioTheme.colors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (selected) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = NuvioTheme.colors.FocusRing,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
internal fun ConfirmButtonMapperActionDialog(
    title: String,
    message: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val cancelFocusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        cancelFocusRequester.requestFocusAfterFrames()
    }

    NuvioDialog(
        onDismiss = onDismiss,
        title = title,
        subtitle = message,
        width = 520.dp
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
        ) {
            DialogOptionCard(
                title = confirmText,
                subtitle = stringResource(R.string.button_mapper_confirm_this_operation),
                highlighted = true,
                onClick = onConfirm
            )
            DialogOptionCard(
                title = stringResource(R.string.button_mapper_cancel),
                subtitle = stringResource(R.string.button_mapper_keep_current_configuration),
                modifier = Modifier.focusRequester(cancelFocusRequester),
                onClick = onDismiss
            )
        }
    }
}

@Composable
internal fun CategorySectionLabel(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        color = NuvioTheme.colors.TextSecondary,
        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
    )
}

@Composable
internal fun DialogOptionCard(
    title: String,
    subtitle: String? = null,
    trailing: String? = null,
    selected: Boolean = false,
    highlighted: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = modifier.mobileTap(onClick = { onClick() }).fillMaxWidth(),
        colors = CardDefaults.colors(
            containerColor = NuvioTheme.colors.BackgroundCard,
            focusedContainerColor = NuvioTheme.colors.FocusBackground
        ),
        border = CardDefaults.border(
            border = Border(
                border = BorderStroke(
                    NuvioTheme.spacing.hairline,
                    if (highlighted) NuvioTheme.colors.FocusRing else NuvioTheme.colors.Border
                ),
                shape = RoundedCornerShape(NuvioTheme.radii.md)
            ),
            focusedBorder = Border(
                border = BorderStroke(2.dp, NuvioTheme.colors.FocusRing),
                shape = RoundedCornerShape(NuvioTheme.radii.md)
            )
        ),
        shape = CardDefaults.shape(RoundedCornerShape(NuvioTheme.radii.md)),
        scale = CardDefaults.scale(focusedScale = 1f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = NuvioTheme.spacing.md, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (selected || highlighted) {
                        NuvioTheme.colors.FocusRing
                    } else {
                        NuvioTheme.colors.TextPrimary
                    }
                )
                if (!subtitle.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = NuvioTheme.colors.TextSecondary
                    )
                }
            }
            if (!trailing.isNullOrBlank()) {
                Text(
                    text = trailing,
                    style = MaterialTheme.typography.labelMedium,
                    color = NuvioTheme.colors.TextSecondary
                )
            }
            if (selected) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = NuvioTheme.colors.FocusRing,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
