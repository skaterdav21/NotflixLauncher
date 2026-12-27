@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.settings

import com.nuvio.tv.ui.components.skinFocusFill
import com.nuvio.tv.ui.theme.NuvioTheme

import android.view.KeyEvent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.NuvioDialog
import androidx.compose.foundation.BorderStroke
import com.nuvio.tv.ui.components.NuvioActionButton
import com.nuvio.tv.ui.components.NuvioRowCard
import com.nuvio.tv.ui.components.skinShape
import com.nuvio.tv.ui.util.textBoxKeys

@Composable
fun AnimeSkipSettingsContent(
    viewModel: AnimeSkipSettingsViewModel = hiltViewModel(),
    initialFocusRequester: FocusRequester? = null
) {
    val clientId by viewModel.clientId.collectAsStateWithLifecycle()
    val enabled by viewModel.enabled.collectAsStateWithLifecycle()
    var showDialog by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SettingsDetailHeader(
            title = stringResource(R.string.animeskip_title),
            subtitle = stringResource(R.string.animeskip_subtitle)
        )

        SettingsGroupCard(
            modifier = Modifier.fillMaxWidth().weight(1f)
        ) {
            val animeSkipListState = rememberLazyListState()
            Box(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                state = animeSkipListState,
                modifier = Modifier.fillMaxSize().settingsArrowRoom(animeSkipListState),
                contentPadding = PaddingValues(bottom = NuvioTheme.spacing.sm),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item(key = "animeskip_enabled") {
                    SettingsToggleRow(
                        title = stringResource(R.string.animeskip_enable_title),
                        subtitle = stringResource(R.string.animeskip_enable_subtitle),
                        checked = enabled,
                        onToggle = { viewModel.setEnabled(!enabled) },
                        modifier = Modifier
                            .padding(top = NuvioTheme.spacing.xxs)
                            .then(
                                if (initialFocusRequester != null) {
                            Modifier.focusRequester(initialFocusRequester)
                        } else {
                            Modifier
                        })
                    )
                }
                item(key = "animeskip_client_id") {
                    SettingsActionRow(
                        title = stringResource(R.string.animeskip_client_id_title),
                        subtitle = stringResource(R.string.animeskip_client_id_subtitle),
                        value = maskClientId(clientId, stringResource(R.string.mdblist_not_set)),
                        onClick = { showDialog = true },
                        enabled = enabled,
                        modifier = Modifier
                    )
                }
            }
            SettingsVerticalScrollIndicators(state = animeSkipListState)
            }
        }
    }

    if (showDialog) {
        AnimeSkipClientIdDialog(
            currentValue = clientId,
            viewModel = viewModel,
            onSaved = { showDialog = false },
            onClear = { viewModel.validateAndSave("") {}; showDialog = false },
            onDismiss = { showDialog = false }
        )
    }
}

@Composable
private fun AnimeSkipClientIdDialog(
    currentValue: String,
    viewModel: AnimeSkipSettingsViewModel,
    onSaved: () -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    var value by remember(currentValue) { mutableStateOf(currentValue) }
    var isInputFocused by remember { mutableStateOf(false) }
    val inputFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val validating by viewModel.validating.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val invalidClientIdMsg = stringResource(R.string.animeskip_invalid_client_id)

    LaunchedEffect(Unit) {
        viewModel.validationError.collect {
            Toast.makeText(context, invalidClientIdMsg, Toast.LENGTH_SHORT).show()
        }
    }

    NuvioDialog(
        onDismiss = onDismiss,
        title = stringResource(R.string.animeskip_dialog_title),
        subtitle = stringResource(R.string.animeskip_dialog_subtitle),
        width = 700.dp
    ) {
        NuvioRowCard(
            onClick = { inputFocusRequester.requestFocus() },
            modifier = Modifier.fillMaxWidth().onFocusChanged { isInputFocused = it.isFocused || it.hasFocus },
            shape = skinShape(NuvioTheme.skin.parts.overlayCorner),
            fill = NuvioTheme.colors.BackgroundElevated,
            focusFill = skinFocusFill(NuvioTheme.colors.BackgroundElevated), // theme-check: ok: Classic gains the ring only
            edge = BorderStroke(NuvioTheme.spacing.hairline, NuvioTheme.colors.Border)
        ) {
            Box(modifier = Modifier.padding(horizontal = 14.dp, vertical = NuvioTheme.spacing.md)) {
                BasicTextField(
                    value = value,
                    onValueChange = { value = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(inputFocusRequester)
                        .onKeyEvent { event ->
                            event.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_CENTER &&
                                event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN
                        }
                        .textBoxKeys(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { keyboardController?.hide() }),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = NuvioTheme.colors.TextPrimary,
                        textDirection = TextDirection.Content
                    ),
                    cursorBrush = SolidColor(
                        if (isInputFocused) NuvioTheme.colors.Primary
                        else androidx.compose.ui.graphics.Color.Transparent
                    ),
                    decorationBox = { innerTextField ->
                        if (value.isBlank()) {
                            Text(
                                text = stringResource(R.string.animeskip_dialog_placeholder),
                                style = MaterialTheme.typography.bodyMedium,
                                color = NuvioTheme.colors.TextTertiary
                            )
                        }
                        innerTextField()
                    }
                )
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            NuvioActionButton(text = stringResource(R.string.action_cancel), onClick = onDismiss)
            Spacer(modifier = Modifier.width(NuvioTheme.spacing.sm))
            NuvioActionButton(text = stringResource(R.string.action_clear), onClick = onClear)
            Spacer(modifier = Modifier.width(NuvioTheme.spacing.sm))
            NuvioActionButton(
                text = if (validating) stringResource(R.string.action_saving) else stringResource(R.string.action_save),
                onClick = { if (!validating) viewModel.validateAndSave(value, onSaved) },
                selected = true
            )
        }
    }
}

private fun maskClientId(key: String, notSetLabel: String): String {
    val trimmed = key.trim()
    if (trimmed.isBlank()) return notSetLabel
    return if (trimmed.length <= 4) "••••" else "••••••${trimmed.takeLast(4)}"
}
