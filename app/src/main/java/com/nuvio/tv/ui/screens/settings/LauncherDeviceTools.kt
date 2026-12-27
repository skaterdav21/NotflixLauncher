package com.nuvio.tv.ui.screens.settings

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Tv
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.launcher.DebuggingStatus
import com.nuvio.tv.core.launcher.DeviceAction
import com.nuvio.tv.core.launcher.HomeKeeper
import com.nuvio.tv.core.launcher.LauncherSelfSetup
import com.nuvio.tv.core.launcher.LocalAdbSetup
import com.nuvio.tv.core.launcher.friendlyError
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.components.NuvioMenuDialog
import com.nuvio.tv.ui.components.NuvioMenuRow
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private class DeviceTool(val action: DeviceAction, val label: Int, val description: Int, val icon: ImageVector, val confirm: Int? = null)

private val TOOLS = listOf(
    DeviceTool(DeviceAction.CHECK_HOME, R.string.launcher_tool_check_home, R.string.launcher_tool_check_home_desc, Icons.Default.Home),
    DeviceTool(DeviceAction.RESTORE_ORIGINAL, R.string.launcher_tool_restore, R.string.launcher_tool_restore_desc, Icons.Default.Restore)
)

/** Only on Google TV and the Shield, which keep taking Home back. */
private val STOCK_TOOLS = listOf(
    DeviceTool(
        DeviceAction.DISABLE_STOCK, R.string.launcher_tool_disable_stock, R.string.launcher_tool_stock_off_desc,
        Icons.Default.Tv, R.string.launcher_tool_stock_off_confirm
    ),
    DeviceTool(
        DeviceAction.UNINSTALL_STOCK, R.string.launcher_tool_uninstall_stock, R.string.launcher_tool_uninstall_stock_desc,
        Icons.Default.Tv, R.string.launcher_tool_stock_remove_confirm
    ),
    DeviceTool(DeviceAction.ENABLE_STOCK, R.string.launcher_tool_enable_stock, R.string.launcher_tool_enable_stock_desc, Icons.Default.Tv)
)

/**
 * Settings → Launcher → Advanced Launcher Options: the launcher tools that were on the phone page's More options (check Home,
 * go back to the TV's own launcher, and on Google TV and the Shield turn that launcher off, remove it or turn it back
 * on), run on this TV through its own debugging connection ([setup]). They need the phone setup to have paired once.
 */
@Composable
internal fun LauncherDeviceTools(setup: LocalAdbSetup) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tools = remember {
        TOOLS + if (DebuggingStatus.ownLauncherTools(context)) STOCK_TOOLS else emptyList()
    }
    var confirming by remember { mutableStateOf<DeviceTool?>(null) }
    // The tool that ran, and what it said (null while it runs).
    var result by remember { mutableStateOf<Pair<DeviceTool, String?>?>(null) }

    fun run(tool: DeviceTool) {
        result = tool to null
        scope.launch { result = tool to runDeviceTool(context, setup, tool.action) }
    }

    tools.forEach { tool ->
        PageRow(
            label = stringResource(tool.label),
            icon = tool.icon,
            description = stringResource(tool.description),
            chevron = true,
            onClick = { if (tool.confirm != null) confirming = tool else run(tool) }
        )
    }

    confirming?.let { tool ->
        NuvioMenuDialog(
            title = stringResource(tool.label),
            subtitle = tool.confirm?.let { stringResource(it) },
            onDismiss = { confirming = null },
            suppressFirstKeyUp = false
        ) {
            NuvioMenuRow(label = stringResource(R.string.launcher_tool_confirm), onClick = { confirming = null; run(tool) })
            NuvioMenuRow(label = stringResource(R.string.launcher_tool_cancel), onClick = { confirming = null })
        }
    }
    result?.let { (tool, message) ->
        NuvioDialog(onDismiss = { if (message != null) result = null }, title = stringResource(tool.label)) {
            Text(
                message ?: stringResource(R.string.launcher_tool_working),
                style = MaterialTheme.typography.bodyMedium,
                color = NuvioTheme.colors.TextPrimary
            )
        }
    }
}

/** Runs one launcher tool on this TV and says how it went, in words for the user. */
internal suspend fun runDeviceTool(context: Context, setup: LocalAdbSetup, action: DeviceAction): String {
    val outcome = withTimeoutOrNull(RUN_TIMEOUT_MS) { HomeKeeper.withWirelessDebugging(context) { setup.run(action, null) } }
        ?: Result.failure(IllegalStateException("timed out"))
    return outcome.getOrElse {
        friendlyError(context, it) +
            if (LauncherSelfSetup.wasSetUpFromPhone(context)) "" else "\n\n" + context.getString(R.string.launcher_tool_needs_pairing)
    }
}

/** Long enough for the TV's "Allow debugging?" prompt to be answered on the remote. */
private const val RUN_TIMEOUT_MS = 120_000L
