package com.nuvio.tv.ui.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import com.nuvio.tv.launcher.NowPlayingControl
import com.nuvio.tv.launcher.NowPlayingControls
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames

/** Which buttons the Now Playing card has, on Home and in the gear panel. */
@Composable
internal fun NowPlayingControlsDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val shown by remember { NowPlayingControls.shown(context) }.collectAsState()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocusAfterFrames() }
    NuvioDialog(
        onDismiss = onDismiss,
        title = stringResource(R.string.launcher_settings_now_playing_controls),
        subtitle = stringResource(R.string.launcher_settings_now_playing_controls_desc),
        width = 560.dp
    ) {
        NowPlayingControl.entries.forEachIndexed { index, control ->
            SettingsToggleRow(
                title = stringResource(control.labelRes),
                subtitle = null,
                checked = control in shown,
                onToggle = { NowPlayingControls.setShown(context, control, control !in shown) },
                modifier = if (index == 0) Modifier.focusRequester(focus) else Modifier
            )
        }
    }
}
