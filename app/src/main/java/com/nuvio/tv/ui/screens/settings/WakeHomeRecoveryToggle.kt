package com.nuvio.tv.ui.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.core.launcher.WakeHomeRecovery

/** Settings -> Launcher: Wake-up Recovery (see [WakeHomeRecovery]). On by default on TCL TVs. */
@Composable
internal fun WakeHomeRecoveryToggle() {
    val context = LocalContext.current
    var on by remember { mutableStateOf(WakeHomeRecovery.enabled(context)) }
    SettingsToggleRow(
        title = stringResource(R.string.launcher_settings_wake_recovery),
        subtitle = stringResource(R.string.launcher_settings_wake_recovery_desc),
        checked = on,
        onToggle = {
            on = !on
            WakeHomeRecovery.setEnabled(context, on)
        }
    )
}
