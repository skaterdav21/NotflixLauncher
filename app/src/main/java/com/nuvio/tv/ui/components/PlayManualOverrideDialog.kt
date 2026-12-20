package com.nuvio.tv.ui.components


import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R

/** Play's long-hold menu (details page, shuffle, next-up): Play Manually and Start from Beginning, in the menu look. */
@Composable
fun PlayManualOverrideDialog(
    title: String,
    subtitle: String?,
    onDismiss: () -> Unit,
    showPlayManually: Boolean = true,
    onPlayManually: () -> Unit,
    showStartFromBeginning: Boolean = false,
    onStartFromBeginning: () -> Unit = {}
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    NuvioMenuDialog(title = title, subtitle = subtitle, onDismiss = onDismiss) {
        if (showPlayManually) {
            NuvioMenuRow(stringResource(R.string.play_manually), onClick = onPlayManually, modifier = Modifier.focusRequester(first))
        }
        if (showStartFromBeginning) {
            NuvioMenuRow(
                stringResource(R.string.cw_action_start_from_beginning), onClick = onStartFromBeginning,
                modifier = if (!showPlayManually) Modifier.focusRequester(first) else Modifier
            )
        }
    }
}
