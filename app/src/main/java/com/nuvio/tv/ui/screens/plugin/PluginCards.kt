@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.plugin

import com.nuvio.tv.ui.components.NuvioSwitch
import com.nuvio.tv.ui.components.skinFocusFill
import com.nuvio.tv.ui.theme.NuvioTheme
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import com.nuvio.tv.ui.components.LoadingIndicator
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.NuvioRowCard
import com.nuvio.tv.ui.components.skinCard
import com.nuvio.tv.ui.screens.settings.SettingsSecondaryCardRadius
import com.nuvio.tv.ui.components.NuvioRowButton
import com.nuvio.tv.ui.components.skinControlShape
import com.nuvio.tv.ui.util.textBoxKeys

@Composable
internal fun PluginStreamGroupingCard(
    groupStreamsByRepository: Boolean,
    isReadOnly: Boolean,
    focusRequester: FocusRequester,
    onGroupStreamsByRepositoryChange: (Boolean) -> Unit
) {
    if (com.nuvio.tv.ui.appearance.LocalNotflixPresentation.current.active) {
        com.nuvio.tv.ui.screens.settings.SettingsToggleRow(
            title = stringResource(R.string.plugin_group_by_repository_title),
            subtitle = stringResource(R.string.plugin_group_by_repository_subtitle),
            checked = groupStreamsByRepository,
            onToggle = {
                if (!isReadOnly) onGroupStreamsByRepositoryChange(!groupStreamsByRepository)
            },
            enabled = !isReadOnly
        )
        return
    }
    NuvioRowCard(
        onClick = {
            if (!isReadOnly) {
                onGroupStreamsByRepositoryChange(!groupStreamsByRepository)
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focusRequester)
            .semantics {
                role = Role.Switch
                toggleableState = if (groupStreamsByRepository) ToggleableState.On else ToggleableState.Off
            },
        lift = true
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.plugin_group_by_repository_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = NuvioTheme.colors.TextPrimary
                )
                Spacer(modifier = Modifier.height(NuvioTheme.spacing.xs))
                Text(
                    text = stringResource(R.string.plugin_group_by_repository_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = NuvioTheme.colors.TextSecondary
                )
            }

            Spacer(modifier = Modifier.width(NuvioTheme.spacing.lg))

            NuvioSwitch(groupStreamsByRepository)
        }
    }
}

@Composable
internal fun PluginsEnabledCard(
    pluginsEnabled: Boolean,
    isReadOnly: Boolean,
    onPluginsEnabledChange: (Boolean) -> Unit
) {
    if (com.nuvio.tv.ui.appearance.LocalNotflixPresentation.current.active) {
        com.nuvio.tv.ui.screens.settings.SettingsToggleRow(
            title = stringResource(R.string.plugin_enable_plugins_title),
            subtitle = stringResource(R.string.plugin_enable_plugins_subtitle),
            checked = pluginsEnabled,
            onToggle = {
                if (!isReadOnly) onPluginsEnabledChange(!pluginsEnabled)
            },
            enabled = !isReadOnly
        )
        return
    }
    NuvioRowCard(
        onClick = {
            if (!isReadOnly) {
                onPluginsEnabledChange(!pluginsEnabled)
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .semantics {
                role = Role.Switch
                toggleableState = if (pluginsEnabled) ToggleableState.On else ToggleableState.Off
            },
        lift = true
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.plugin_enable_plugins_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = NuvioTheme.colors.TextPrimary
                )
                Spacer(modifier = Modifier.height(NuvioTheme.spacing.xs))
                Text(
                    text = stringResource(R.string.plugin_enable_plugins_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = NuvioTheme.colors.TextSecondary
                )
            }

            Spacer(modifier = Modifier.width(NuvioTheme.spacing.lg))

            NuvioSwitch(pluginsEnabled)
        }
    }
}

@Composable
internal fun AddRepositoryInline(
    url: String,
    onUrlChange: (String) -> Unit,
    onConfirm: () -> Unit,
    isLoading: Boolean
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val textFieldFocusRequester = remember { FocusRequester() }
    var isEditing by remember { mutableStateOf(false) }

    // When isEditing changes to true, focus the text field and show keyboard
    LaunchedEffect(isEditing) {
        if (isEditing) {
            textFieldFocusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    Box(modifier = Modifier.fillMaxWidth().skinCard(RoundedCornerShape(NuvioTheme.radii.md), NuvioTheme.colors.BackgroundCard)) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(
                text = stringResource(R.string.plugin_add_repository),
                style = MaterialTheme.typography.titleMedium,
                color = NuvioTheme.colors.TextPrimary
            )
            Spacer(modifier = Modifier.height(NuvioTheme.spacing.md))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Surface always stays in the tree for stable D-pad focus
                NuvioRowCard(
                    onClick = { isEditing = true },
                    modifier = Modifier.weight(1f),
                    fill = NuvioTheme.colors.BackgroundElevated,
                    focusFill = skinFocusFill(NuvioTheme.colors.BackgroundElevated), // theme-check: ok: Classic gains the ring only
                    edge = BorderStroke(NuvioTheme.spacing.hairline, NuvioTheme.colors.Border)
                ) {
                    Box(modifier = Modifier.padding(NuvioTheme.spacing.md)) {
                        BasicTextField(
                            value = url,
                            onValueChange = onUrlChange,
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
                                keyboardType = KeyboardType.Text,
                                imeAction = ImeAction.Done,
                                autoCorrectEnabled = false
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    onConfirm()
                                    isEditing = false
                                    keyboardController?.hide()
                                    focusManager.clearFocus(force = true)
                                }
                            ),
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                color = NuvioTheme.colors.TextPrimary,
                                textDirection = TextDirection.Content
                            ),
                            cursorBrush = SolidColor(if (isEditing) NuvioTheme.colors.Primary else Color.Transparent),
                            decorationBox = { innerTextField ->
                                if (url.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.plugin_url_or_short_code_placeholder),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = NuvioTheme.colors.TextTertiary
                                    )
                                }
                                innerTextField()
                            }
                        )
                    }
                }

                NuvioRowButton(
                    onClick = {
                        onConfirm()
                        isEditing = false
                        keyboardController?.hide()
                        focusManager.clearFocus(force = true)
                    },
                    modifier = Modifier
                        .focusProperties { end = FocusRequester.Cancel }
                        .semantics { role = Role.Button },
                    enabled = !isLoading && url.isNotBlank(),
                    strong = true,
                    shape = skinControlShape()
                ) {
                    if (isLoading) {
                        LoadingIndicator(modifier = Modifier.size(18.dp))
                    } else {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = stringResource(R.string.cd_add),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(NuvioTheme.spacing.sm))
                    Text(stringResource(R.string.plugin_add_btn))
                }
            }
        }
    }
}

@Composable
internal fun ManageFromPhoneCard(
    onClick: () -> Unit,
    focusRequester: FocusRequester
) {
    if (com.nuvio.tv.mobile.rememberIsMobileView()) return // The phone cannot scan its own QR code
    var isFocused by remember { mutableStateOf(false) }

    NuvioRowCard(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focusRequester)
            .onFocusChanged { isFocused = it.isFocused }
            .semantics { role = Role.Button },
        shape = RoundedCornerShape(SettingsSecondaryCardRadius),
        lift = true
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.QrCode2,
                    contentDescription = null,
                    modifier = Modifier.size(28.dp),
                    tint = if (isFocused) NuvioTheme.colors.Secondary else NuvioTheme.colors.TextSecondary
                )
                Spacer(modifier = Modifier.width(NuvioTheme.spacing.lg))
                Column {
                    Text(
                        text = stringResource(R.string.plugin_manage_from_phone_title),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = NuvioTheme.colors.TextPrimary
                    )
                    Text(
                        text = stringResource(R.string.plugin_manage_from_phone_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = NuvioTheme.colors.TextSecondary
                    )
                }
            }
            Icon(
                imageVector = Icons.Default.PhoneAndroid,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = NuvioTheme.colors.TextSecondary
            )
        }
    }
}
