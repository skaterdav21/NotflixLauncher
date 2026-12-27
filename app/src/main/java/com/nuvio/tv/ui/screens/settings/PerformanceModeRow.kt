package com.nuvio.tv.ui.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.core.performance.PerformanceMode
import com.nuvio.tv.core.performance.PerformanceMode.Setting
import com.nuvio.tv.ui.components.NuvioMenuDialog
import com.nuvio.tv.ui.components.NuvioMenuRow

/** Advanced › Performance Mode: Automatic, On or Off, and what Automatic has settled on. */
@Composable
internal fun PerformanceModeRow() {
    val setting by PerformanceMode.setting.collectAsState()
    val active by PerformanceMode.active.collectAsState()
    var choosing by remember { mutableStateOf(false) }
    SettingsActionRow(
        title = stringResource(R.string.performance_mode),
        subtitle = stringResource(R.string.performance_mode_desc),
        value = stringResource(
            when (setting) {
                Setting.ON -> R.string.performance_mode_on
                Setting.OFF -> R.string.performance_mode_off
                Setting.AUTOMATIC -> if (active) R.string.performance_mode_automatic_on else R.string.performance_mode_automatic_off
            }
        ),
        onClick = { choosing = true }
    )
    if (!choosing) return
    NuvioMenuDialog(
        title = stringResource(R.string.performance_mode),
        onDismiss = { choosing = false },
        suppressFirstKeyUp = false
    ) {
        fun choose(setting: Setting) {
            PerformanceMode.set(setting)
            choosing = false
        }
        NuvioMenuRow(
            label = stringResource(R.string.performance_mode_automatic),
            description = stringResource(R.string.performance_mode_automatic_desc),
            onClick = { choose(Setting.AUTOMATIC) }
        )
        NuvioMenuRow(label = stringResource(R.string.performance_mode_on), onClick = { choose(Setting.ON) })
        NuvioMenuRow(label = stringResource(R.string.performance_mode_off), onClick = { choose(Setting.OFF) })
    }
}
