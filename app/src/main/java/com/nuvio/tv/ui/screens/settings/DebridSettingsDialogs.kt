@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.settings

import com.nuvio.tv.mobile.mobileTap
import com.nuvio.tv.ui.theme.NuvioTheme
import android.view.KeyEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextDirection
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import com.nuvio.tv.R
import com.nuvio.tv.core.debrid.DebridProvider
import com.nuvio.tv.ui.components.NuvioDialog

@Composable
internal fun prepareCountLabel(limit: Int): String {
    return if (limit == 1) {
        stringResource(R.string.debrid_prepare_count_one)
    } else {
        stringResource(R.string.debrid_prepare_count_many, limit)
    }
}

@Composable
internal fun DebridPrepareCountDialog(
    selectedLimit: Int,
    onLimitSelected: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val options = listOf(1, 2, 3, 5)

    SettingsSingleChoiceDialog(
        title = stringResource(R.string.debrid_prepare_stream_count),
        subtitle = stringResource(R.string.debrid_prepare_stream_count_warning),
        options = options.map { limit ->
            SettingsPickerOption(limit, prepareCountLabel(limit))
        },
        selectedValue = selectedLimit,
        onOptionSelected = onLimitSelected,
        onDismiss = onDismiss,
        width = 420.dp,
        maxHeight = 280.dp
    )
}

@Composable
internal fun DebridResolverProviderDialog(
    providers: List<DebridProvider>,
    selectedProviderId: String?,
    onSelected: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val selected = selectedProviderId ?: providers.firstOrNull()?.id.orEmpty()

    SettingsSingleChoiceDialog(
        title = stringResource(R.string.debrid_resolve_with),
        subtitle = stringResource(R.string.debrid_resolve_with_description),
        options = providers.map { provider ->
            SettingsPickerOption(provider.id, provider.displayName)
        },
        selectedValue = selected,
        onOptionSelected = onSelected,
        onDismiss = onDismiss,
        width = 420.dp,
        maxHeight = 280.dp
    )
}

@Composable
internal fun DebridMaxResultsDialog(
    selectedValue: Int,
    onSelected: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val options = listOf(0, 5, 10, 20, 50)

    SettingsSingleChoiceDialog(
        title = stringResource(R.string.debrid_stream_max_results_title),
        options = options.map { value ->
            SettingsPickerOption(value, streamMaxResultsLabel(value))
        },
        selectedValue = selectedValue,
        onOptionSelected = onSelected,
        onDismiss = onDismiss,
        width = 420.dp,
        maxHeight = 360.dp
    )
}

@Composable
internal fun DebridSortModeDialog(
    selectedValue: DebridSortProfile,
    onSelected: (DebridSortProfile) -> Unit,
    onDismiss: () -> Unit
) {
    val options = listOf(
        DebridSortProfile.ORIGINAL,
        DebridSortProfile.BEST_QUALITY,
        DebridSortProfile.LARGEST,
        DebridSortProfile.SMALLEST,
        DebridSortProfile.AUDIO,
        DebridSortProfile.LANGUAGE
    )

    SettingsSingleChoiceDialog(
        title = stringResource(R.string.debrid_stream_sort_title),
        options = options.map { value ->
            SettingsPickerOption(value, sortProfileLabel(value))
        },
        selectedValue = selectedValue,
        onOptionSelected = onSelected,
        onDismiss = onDismiss,
        width = 460.dp,
        maxHeight = 420.dp
    )
}

@Composable
internal fun DebridSizeRangeDialog(
    selectedValue: Pair<Int, Int>,
    onSelected: (Pair<Int, Int>) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val options = listOf(
        0 to 0,
        0 to 5,
        0 to 10,
        5 to 20,
        10 to 50,
        20 to 100
    )

    SettingsSingleChoiceDialog(
        title = stringResource(R.string.debrid_stream_size_range_title),
        options = options.map { value ->
            SettingsPickerOption(value, sizeRangeLabel(value.first, value.second, context))
        },
        selectedValue = selectedValue,
        onOptionSelected = onSelected,
        onDismiss = onDismiss,
        width = 420.dp,
        maxHeight = 320.dp
    )
}

@Composable
internal fun <T> DebridMultiChoiceDialog(
    title: String,
    selectedValues: List<T>,
    values: List<T>,
    label: (T) -> String,
    onSelected: (List<T>) -> Unit,
    onDismiss: () -> Unit
) {
    SettingsMultiChoiceDialog(
        title = title,
        options = values.map { value -> SettingsPickerOption(value, label(value)) },
        selectedValues = selectedValues,
        onValuesSelected = onSelected,
        onDismiss = onDismiss,
        width = 560.dp,
        maxHeight = 420.dp
    )
}

@Composable
internal fun DebridTextListDialog(
    title: String,
    selectedValues: List<String>,
    onSelected: (List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    var value by remember(selectedValues) { mutableStateOf(selectedValues.joinToString("\n")) }
    val inputFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val submit = {
        focusManager.clearFocus()
        keyboardController?.hide()
        onSelected(value.split('\n', ',').map { it.trim() }.filter { it.isNotBlank() }.distinct())
    }

    LaunchedEffect(Unit) {
        inputFocusRequester.requestFocus()
    }

    NuvioDialog(
        onDismiss = onDismiss,
        title = title,
        subtitle = stringResource(R.string.debrid_stream_release_groups_input_subtitle),
        width = 560.dp,
        suppressFirstKeyUp = false
    ) {
        Card(
            onClick = { inputFocusRequester.requestFocus() },
            modifier = Modifier.mobileTap(onClick = { inputFocusRequester.requestFocus() }).fillMaxWidth(),
            colors = CardDefaults.colors(
                containerColor = NuvioTheme.colors.BackgroundElevated,
                focusedContainerColor = NuvioTheme.colors.BackgroundElevated
            ),
            shape = CardDefaults.shape(RoundedCornerShape(10.dp)),
            scale = CardDefaults.scale(focusedScale = 1f)
        ) {
            Box(modifier = Modifier.padding(14.dp)) {
                BasicTextField(
                    value = value,
                    onValueChange = { value = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp)
                        .focusRequester(inputFocusRequester)
                        .onKeyEvent { event ->
                            val native = event.nativeKeyEvent
                            if ((native.keyCode == KeyEvent.KEYCODE_ENTER || native.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) &&
                                native.action == KeyEvent.ACTION_DOWN
                            ) {
                                submit()
                                true
                            } else {
                                false
                            }
                        },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = NuvioTheme.colors.TextPrimary,
                                            textDirection = TextDirection.Content),
                    cursorBrush = SolidColor(NuvioTheme.colors.Primary)
                )
            }
        }

        SettingsDialogActionRow {
            SettingsDialogActionButton(
                text = stringResource(R.string.action_clear),
                onClick = { value = "" }
            )
            SettingsDialogActionButton(
                text = stringResource(R.string.action_save),
                onClick = { submit() },
                primary = true
            )
        }
    }
}
